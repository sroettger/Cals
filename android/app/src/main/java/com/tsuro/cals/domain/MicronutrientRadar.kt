package com.tsuro.cals.domain

import java.time.LocalDate
import kotlin.math.roundToInt

enum class NutrientStatus {
    LOW,
    BORDERLINE,
    GOOD,
    HIGH,
}

data class RadarMealEntry(
    val date: LocalDate,
    val title: String,
    val catalogKeys: List<String>,
    val nutrients: NutrientAmounts,
)

data class NutrientRadarItem(
    val nutrient: Nutrient,
    val dailyAverage: Double,
    val fromFood: Double,
    val fromSupplements: Double,
    val target: Double,
    val upperLimit: Double?,
    val pctOfTarget: Int,
    val status: NutrientStatus,
)

data class CatalogGroceryPick(
    val food: CatalogFood,
    val servingGrams: Int,
    val targetNutrient: Nutrient,
    val pctOfDailyTarget: Int,
    val reason: String,
)

data class RadarReport(
    val activeDays: Int,
    val items: List<NutrientRadarItem>,
    val topGaps: List<NutrientRadarItem>,
    val groceryPicks: List<CatalogGroceryPick>,
    val warnings: List<String>,
)

/**
 * Computes the 7-day rolling micronutrient sufficiency radar, credits the user's daily supplement stack,
 * surfaces whole-food grocery recommendations per 100 kcal, and flags absorption/upper-limit issues.
 */
object MicronutrientRadar {
    private val EXCLUDED_GROCERY_CATEGORIES = setOf("fat_oil", "sweet", "beverage", "condiment")
    private val COFFEE_TEA_KEYS = setOf(
        "coffee_black",
        "espresso",
        "latte_whole",
        "latte_oat",
        "cappuccino",
        "tea_black_green",
        "tea_black",
        "green_tea",
        "matcha_powder",
        "matcha_latte",
    )
    private val PLANT_IRON_CATEGORIES = setOf("legume", "vegetable", "grain", "nut_seed")

    fun analyze(
        sex: String,
        mealsInWindow: List<RadarMealEntry>,
        supplementIds: Collection<String>,
        catalog: UsdaNutrientCatalog,
    ): RadarReport {
        val activeDays = mealsInWindow.map { it.date }.distinct().size
        val divisor = activeDays.coerceAtLeast(1).toDouble()

        val totalFood = mealsInWindow.fold(NutrientAmounts.ZERO) { acc, m -> acc + m.nutrients }
        val avgFood = if (mealsInWindow.isEmpty()) NutrientAmounts.ZERO else totalFood.scaled(1.0 / divisor)
        val suppCredit = Supplements.dailyCredit(supplementIds)
        val combined = avgFood + suppCredit

        val items = Nutrient.entries
            .filter { it.onRadar }
            .mapNotNull { n ->
                val target = n.target(sex) ?: return@mapNotNull null
                val totalVal = combined[n]
                val pct = if (target > 0.0) ((totalVal / target) * 100.0).roundToInt() else 100
                val status = when {
                    n.upperLimit != null && totalVal > n.upperLimit -> NutrientStatus.HIGH
                    pct < 50 -> NutrientStatus.LOW
                    pct < 85 -> NutrientStatus.BORDERLINE
                    else -> NutrientStatus.GOOD
                }
                NutrientRadarItem(
                    nutrient = n,
                    dailyAverage = totalVal,
                    fromFood = avgFood[n],
                    fromSupplements = suppCredit[n],
                    target = target,
                    upperLimit = n.upperLimit,
                    pctOfTarget = pct,
                    status = status,
                )
            }

        val topGaps = items
            .filter {
                (it.status == NutrientStatus.LOW || it.status == NutrientStatus.BORDERLINE) &&
                    it.nutrient != Nutrient.SODIUM
            }
            .sortedBy { it.pctOfTarget }

        val groceryPicks = if (mealsInWindow.isEmpty()) {
            emptyList()
        } else {
            recommendGroceryFoods(sex, topGaps.take(4), catalog)
        }

        val warnings = buildWarnings(mealsInWindow, combined, catalog)

        return RadarReport(
            activeDays = activeDays,
            items = items,
            topGaps = topGaps,
            groceryPicks = groceryPicks,
            warnings = warnings,
        )
    }

    private fun recommendGroceryFoods(
        sex: String,
        gaps: List<NutrientRadarItem>,
        catalog: UsdaNutrientCatalog,
    ): List<CatalogGroceryPick> {
        if (gaps.isEmpty()) return emptyList()
        val chosenKeys = HashSet<String>()
        val picks = ArrayList<CatalogGroceryPick>(4)
        val candidates = catalog.foods.filter { it.category !in EXCLUDED_GROCERY_CATEGORIES }

        for (gap in gaps) {
            if (picks.size >= 4) break
            val target = gap.nutrient.target(sex) ?: continue
            if (target <= 0.0) continue

            val best = candidates
                .filter { it.key !in chosenKeys }
                .mapNotNull { food ->
                    val servingG = defaultServingGrams(food.category)
                    val servingNutrients = food.nutrientsFor(servingG.toDouble())
                    val amount = servingNutrients[gap.nutrient]
                    val pctTarget = (amount / target) * 100.0
                    if (pctTarget < 18.0) return@mapNotNull null
                    val servingKcal = servingNutrients[Nutrient.KCAL].coerceAtLeast(45.0)
                    val densityPer100Kcal = pctTarget / (servingKcal / 100.0)
                    Triple(food, servingG, densityPer100Kcal to pctTarget)
                }
                .maxByOrNull { it.third.first }
                ?: continue

            val (food, servingG, metrics) = best
            val pctServing = metrics.second.roundToInt()
            chosenKeys += food.key
            picks += CatalogGroceryPick(
                food = food,
                servingGrams = servingG,
                targetNutrient = gap.nutrient,
                pctOfDailyTarget = pctServing,
                reason = "${servingG}g provides ~$pctServing% of daily ${gap.nutrient.label} (${gap.pctOfTarget}% avg over 7d)",
            )
        }
        return picks
    }

    private fun defaultServingGrams(category: String): Int = when (category) {
        "nut_seed" -> 30
        "dairy" -> 170
        "protein" -> 150
        "legume" -> 150
        "grain" -> 150
        "vegetable" -> 150
        "fruit" -> 150
        else -> 120
    }

    private fun buildWarnings(
        meals: List<RadarMealEntry>,
        dailyCombined: NutrientAmounts,
        catalog: UsdaNutrientCatalog,
    ): List<String> {
        val out = ArrayList<String>()

        val sodiumUpper = Nutrient.SODIUM.upperLimit ?: 2300.0
        if (meals.isNotEmpty() && dailyCombined[Nutrient.SODIUM] > sodiumUpper) {
            out += "7-day sodium averages ${dailyCombined[Nutrient.SODIUM].roundToInt()} mg/day (above ${sodiumUpper.roundToInt()} mg limit)."
        }

        val caffeineUpper = Nutrient.CAFFEINE.upperLimit ?: 400.0
        if (meals.isNotEmpty() && dailyCombined[Nutrient.CAFFEINE] > caffeineUpper) {
            out += "Caffeine averages ${dailyCombined[Nutrient.CAFFEINE].roundToInt()} mg/day (recommended cap ~400 mg)."
        }

        // Synergy check: coffee/tea paired with non-heme (plant) iron in the same meal
        for (meal in meals) {
            val foods = meal.catalogKeys.mapNotNull { catalog[it] }
            val hasCoffeeOrTea = meal.catalogKeys.any { it in COFFEE_TEA_KEYS } ||
                meal.nutrients[Nutrient.CAFFEINE] >= 50.0
            val plantIronFood = foods.firstOrNull {
                it.category in PLANT_IRON_CATEGORIES && it.per100g[Nutrient.IRON] >= 1.8
            }
            if (hasCoffeeOrTea && plantIronFood != null) {
                out += "Coffee/tea logged with ${plantIronFood.name} — shift coffee 45 min away or add vitamin C for better plant-iron absorption."
                break
            }
        }
        return out
    }
}
