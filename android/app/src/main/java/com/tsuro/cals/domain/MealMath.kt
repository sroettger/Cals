package com.tsuro.cals.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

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
        val f = if (grams > 0) g / grams else 0.0
        return copy(grams = g, kcal = kcal * f, proteinG = proteinG * f, carbsG = carbsG * f, fatG = fatG * f, fiberG = fiberG * f)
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
)

/** An AI disambiguation question for hidden calories (oil, sauce, fat %). Deltas are relative to the default option. */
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
    @SerialName("portion_pct") val portionPct: Int = 100,
    val drink: DrinkInfo = DrinkInfo(),
    @SerialName("coach_note") val coachNote: String? = null,
    val confidence: Double = 0.0,
    val source: String = "text",
)

object MealMath {
    /**
     * Totals for a draft: catalog items use the deterministic USDA table (macros + micros), unknown items
     * use AI macros only. Chip deltas and the "ate X%" portion are applied on top.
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
            sum = sum
                .plus(Nutrient.KCAL, opt.kcalDelta)
                .plus(Nutrient.PROTEIN, opt.proteinDelta)
                .plus(Nutrient.CARBS, opt.carbsDelta)
                .plus(Nutrient.FAT, opt.fatDelta)
        }
        sum = sum.with(Nutrient.WATER, if (beverageMl > 0) beverageMl else draft.drink.waterMl)
        if (!catalogCaffeine) sum = sum.with(Nutrient.CAFFEINE, draft.drink.caffeineMg)

        val factor = draft.portionPct.coerceIn(0, 200) / 100.0
        return clampNonNegative(sum.scaled(factor))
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
}
