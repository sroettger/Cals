package com.tsuro.cals.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MicronutrientRadarTest {
    private val catalog = UsdaNutrientCatalog.load()

    @Test
    fun sevenDayDeficitsSupplementCreditsSodiumHighAndSynergyWarning() {
        val d0 = LocalDate.of(2026, 12, 6)
        val lentils = catalog["lentils_cooked"] ?: catalog.search("lentils").first()
        val coffee = catalog["coffee_black"] ?: catalog.search("coffee black").first()

        // High-sodium low-vitamin-D meal with coffee + plant iron (lentils) in the same meal
        val mealNutrients = lentils.nutrientsFor(200.0) +
            coffee.nutrientsFor(300.0) +
            NutrientAmounts.of(Nutrient.SODIUM to 2800.0, Nutrient.KCAL to 600.0)

        val entries = listOf(
            RadarMealEntry(
                date = d0,
                title = "Lentil bowl & coffee",
                catalogKeys = listOf(lentils.key, coffee.key),
                nutrients = mealNutrients,
            )
        )

        val withoutSupp = MicronutrientRadar.analyze("male", entries, emptyList(), catalog)
        val vitDBefore = withoutSupp.items.first { it.nutrient == Nutrient.VIT_D }
        assertEquals(NutrientStatus.LOW, vitDBefore.status)

        val sodiumItem = withoutSupp.items.first { it.nutrient == Nutrient.SODIUM }
        assertEquals(NutrientStatus.HIGH, sodiumItem.status)
        assertTrue(withoutSupp.warnings.any { it.contains("sodium", ignoreCase = true) })
        assertTrue(withoutSupp.warnings.any { it.contains("Coffee/tea", ignoreCase = true) })
        assertTrue("Grocery picks should exclude oils/sweets/beverages", withoutSupp.groceryPicks.all {
            it.food.category !in setOf("fat_oil", "sweet", "beverage", "condiment")
        })

        // Toggling Vitamin D3 2000 IU supplement covers Vitamin D
        val withSupp = MicronutrientRadar.analyze("male", entries, listOf("vitamin_d_2000"), catalog)
        val vitDAfter = withSupp.items.first { it.nutrient == Nutrient.VIT_D }
        assertEquals(NutrientStatus.GOOD, vitDAfter.status)
    }
}
