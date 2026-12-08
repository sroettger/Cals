package com.tsuro.cals.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs

/** One ingredient on the review card. Macros always correspond to the current [grams]. */
@Serializable
data class MealItem(
    val name: String,
    @SerialName("catalog_key") val catalogKey: String? = null,
    val grams: Double,
    val kcal: Double = 0.0,
    @SerialName("protein_g") val proteinG: Double = 0.0,
    @SerialName("carbs_g") val carbsG: Double = 0.0,
    @SerialName("fat_g") val fatG: Double = 0.0,
    @SerialName("fiber_g") val fiberG: Double = 0.0,
) {
    /** Returns a copy with new grams; AI-estimated macros are scaled proportionally. */
    fun withGrams(newGrams: Double): MealItem {
        val g = newGrams.coerceIn(0.0, 3000.0)
        if (grams <= 0.0) return copy(grams = g)
        val f = g / grams
        return copy(
            grams = g,
            kcal = kcal * f,
            proteinG = proteinG * f,
            carbsG = carbsG * f,
            fatG = fatG * f,
            fiberG = fiberG * f,
        )
    }
}

@Serializable
data class ChipOption(
    val label: String,
    @SerialName("kcal_delta") val kcalDelta: Double = 0.0,
    @SerialName("protein_delta") val proteinDelta: Double = 0.0,
    @SerialName("carbs_delta") val carbsDelta: Double = 0.0,
    @SerialName("fat_delta") val fatDelta: Double = 0.0,
    val default: Boolean = false,
) {
    val hasNonZeroDelta: Boolean
        get() = abs(kcalDelta) > 0.01 || abs(proteinDelta) > 0.01 || abs(carbsDelta) > 0.01 || abs(fatDelta) > 0.01

    val hasPositiveAddOnDelta: Boolean
        get() = kcalDelta > 0.5 || proteinDelta > 0.5 || carbsDelta > 0.5 || fatDelta > 0.5

    /** Extracts a base gram/ml weight from labels like "1 scoop protein (25g)" or "30 ml milk". */
    fun parsedBaseAmount(): Pair<Double, String>? {
        val match = AMOUNT_REGEX.find(label) ?: return null
        val value = match.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
        val unit = match.groupValues[2].lowercase()
        return value to unit
    }

    companion object {
        private val AMOUNT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(g|ml)\b""", RegexOption.IGNORE_CASE)
    }
}

/** An AI disambiguation question for hidden calories (oil, sauce, protein scoop, fat %). Deltas are relative to the default option. */
@Serializable
data class MealChip(
    val id: String,
    val question: String,
    val options: List<ChipOption>,
) {
    val defaultIndex: Int get() = options.indexOfFirst { it.default }.coerceAtLeast(0)
}

@Serializable
data class DrinkInfo(
    @SerialName("water_ml") val waterMl: Double = 0.0,
    @SerialName("caffeine_mg") val caffeineMg: Double = 0.0,
)

/** Everything needed to rebuild a meal on the review card; stored in `items_json` and favorites. */
@Serializable
data class MealDraft(
    val title: String = "Meal",
    @SerialName("meal_type") val mealType: String = "snack",
    val items: List<MealItem> = emptyList(),
    val chips: List<MealChip> = emptyList(),
    /** chip id -> selected option index */
    val selections: Map<String, Int> = emptyMap(),
    /** chip id -> custom multiplier applied to the selected option's deltas (e.g. 20g / 25g = 0.8) */
    @SerialName("chip_scales") val chipScales: Map<String, Double> = emptyMap(),
    @SerialName("portion_pct") val portionPct: Int = 100,
    val drink: DrinkInfo = DrinkInfo(),
    @SerialName("coach_note") val coachNote: String? = null,
    val confidence: Double = 0.0,
    val source: String = "text",
)

object MealMath {
    /**
     * Totals for a draft: catalog items use the deterministic USDA table (macros + micros), unknown items
     * use AI macros only. Scaled chip deltas and the "ate X%" portion are applied on top.
     */
    fun totals(draft: MealDraft, catalog: UsdaNutrientCatalog): NutrientAmounts {
        var sum = NutrientAmounts.ZERO
        var beverageMl = 0.0
        var catalogCaffeine = false
        for (item in draft.items) {
            val food = catalog[item.catalogKey]
            if (food != null) {
                // Food water content is not counted as drinking water; only beverages hydrate.
                sum += food.nutrientsFor(item.grams).with(Nutrient.WATER, 0.0)
                if (food.isBeverage) beverageMl += item.grams
                if (food.per100g[Nutrient.CAFFEINE] > 0) catalogCaffeine = true
            } else {
                sum += NutrientAmounts.of(
                    Nutrient.KCAL to item.kcal,
                    Nutrient.PROTEIN to item.proteinG,
                    Nutrient.CARBS to item.carbsG,
                    Nutrient.FAT to item.fatG,
                    Nutrient.FIBER to item.fiberG,
                )
            }
        }
        for (chip in draft.chips) {
            val idx = draft.selections[chip.id] ?: chip.defaultIndex
            val opt = chip.options.getOrNull(idx) ?: continue
            val scale = (draft.chipScales[chip.id] ?: 1.0).coerceIn(0.0, 5.0)
            sum = sum
                .plus(Nutrient.KCAL, opt.kcalDelta * scale)
                .plus(Nutrient.PROTEIN, opt.proteinDelta * scale)
                .plus(Nutrient.CARBS, opt.carbsDelta * scale)
                .plus(Nutrient.FAT, opt.fatDelta * scale)
        }
        sum = sum.with(Nutrient.WATER, if (beverageMl > 0) beverageMl else draft.drink.waterMl)
        if (!catalogCaffeine) sum = sum.with(Nutrient.CAFFEINE, draft.drink.caffeineMg)

        val factor = draft.portionPct.coerceIn(0, 200) / 100.0
        return clampNonNegative(sum.scaled(factor))
    }

    /**
     * Materializes a selected add-on chip option (e.g. "1 scoop protein (25g)") into an editable
     * [MealItem] row in [MealDraft.items] and removes the chip so the user can edit grams freely.
     */
    fun convertChipToIngredient(
        draft: MealDraft,
        chipId: String,
        catalog: UsdaNutrientCatalog,
    ): MealDraft {
        val chip = draft.chips.firstOrNull { it.id == chipId } ?: return draft
        val idx = draft.selections[chipId] ?: chip.defaultIndex
        val opt = chip.options.getOrNull(idx) ?: return draft
        if (!opt.hasPositiveAddOnDelta) return draft

        val scale = (draft.chipScales[chipId] ?: 1.0).coerceIn(0.1, 5.0)
        val parsedBase = opt.parsedBaseAmount()?.first
        val macroMassSum = opt.proteinDelta.coerceAtLeast(0.0) +
            opt.carbsDelta.coerceAtLeast(0.0) +
            opt.fatDelta.coerceAtLeast(0.0)
        val baseGrams = parsedBase ?: macroMassSum.takeIf { it >= 5.0 } ?: 25.0
        val effectiveGrams = (Math.round(baseGrams * scale * 10.0) / 10.0).coerceIn(1.0, 3000.0)

        val cleanName = opt.label
            .replace(Regex("""\(\s*\d+(?:\.\d+)?\s*(?:g|ml)\s*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^(?:yes,?\s*|with\s+|added\s+)""", RegexOption.IGNORE_CASE), "")
            .trim()
            .replaceFirstChar { it.uppercase() }
            .ifBlank { chip.question.trimEnd('?') }

        // Only attach a USDA catalog key if explicit grams were known so macros don't jump unexpectedly.
        val matchedCatalogKey = if (parsedBase != null) {
            (catalog.bestMatch(cleanName) ?: catalog.bestMatch("${chip.question} $cleanName"))?.key
        } else {
            null
        }

        val newItem = MealItem(
            name = cleanName,
            catalogKey = matchedCatalogKey,
            grams = effectiveGrams,
            kcal = (opt.kcalDelta * scale).coerceAtLeast(0.0),
            proteinG = (opt.proteinDelta * scale).coerceAtLeast(0.0),
            carbsG = (opt.carbsDelta * scale).coerceAtLeast(0.0),
            fatG = (opt.fatDelta * scale).coerceAtLeast(0.0),
            fiberG = 0.0,
        )

        return draft.copy(
            items = draft.items + newItem,
            chips = draft.chips.filterNot { it.id == chipId },
            selections = draft.selections - chipId,
            chipScales = draft.chipScales - chipId,
        )
    }

    private fun clampNonNegative(a: NutrientAmounts): NutrientAmounts =
        Nutrient.entries.fold(a) { acc, n -> if (acc[n] < 0) acc.with(n, 0.0) else acc }

    /** Fills missing catalog keys using fuzzy name matching against the catalog. */
    fun resolveCatalogKeys(items: List<MealItem>, catalog: UsdaNutrientCatalog): List<MealItem> =
        items.map { item ->
            when {
                catalog[item.catalogKey] != null -> item
                else -> item.copy(catalogKey = catalog.bestMatch(item.name)?.key)
            }
        }

    /**
     * Converts any active positive add-on disambiguation chips into concrete ingredient rows and
     * synchronizes catalog-backed item macros before sending [draft] to Gemini for free-text refinement.
     */
    fun materializeForRefine(draft: MealDraft, catalog: UsdaNutrientCatalog): MealDraft {
        var cur = draft
        for (chip in draft.chips) {
            val idx = cur.selections[chip.id] ?: chip.defaultIndex
            val opt = chip.options.getOrNull(idx)
            if (opt != null && opt.hasPositiveAddOnDelta) {
                cur = convertChipToIngredient(cur, chip.id, catalog)
            }
        }
        val syncedItems = cur.items.map { it ->
            val food = catalog[it.catalogKey]
            if (food != null) {
                val n = food.nutrientsFor(it.grams)
                it.copy(
                    kcal = Math.round(n[Nutrient.KCAL] * 10.0) / 10.0,
                    proteinG = Math.round(n[Nutrient.PROTEIN] * 10.0) / 10.0,
                    carbsG = Math.round(n[Nutrient.CARBS] * 10.0) / 10.0,
                    fatG = Math.round(n[Nutrient.FAT] * 10.0) / 10.0,
                    fiberG = Math.round(n[Nutrient.FIBER] * 10.0) / 10.0,
                )
            } else {
                it
            }
        }
        return cur.copy(items = syncedItems)
    }
}
