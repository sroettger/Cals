package com.tsuro.cals.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MealMathAndCatalogTest {
    private val catalog = UsdaNutrientCatalog.load()

    @Test
    fun catalogLoadsAndFuzzyMatchesWholeFoods() {
        assertTrue("Expected 200+ USDA whole foods, got ${catalog.foods.size}", catalog.foods.size >= 200)
        val salmon = catalog.bestMatch("Grilled Atlantic salmon fillet")
        assertNotNull(salmon)
        assertTrue(salmon!!.per100g[Nutrient.OMEGA3] > 1.0)
        assertTrue(salmon.per100g[Nutrient.B12] > 2.0)

        val hits = catalog.search("greek yogurt")
        assertTrue(hits.isNotEmpty())
    }

    @Test
    fun mealMathAppliesCatalogMicrosChipDeltasPortionAndBeverageRules() {
        val spinachKey = catalog.search("spinach").first().key
        val coffeeKey = catalog.search("coffee black").first().key

        val draft = MealDraft(
            title = "Eggs, Spinach & Coffee",
            mealType = "breakfast",
            items = listOf(
                MealItem(name = "Spinach", catalogKey = spinachKey, grams = 100.0),
                MealItem(name = "Mystery Pastry", catalogKey = null, grams = 80.0, kcal = 300.0, proteinG = 5.0, carbsG = 38.0, fatG = 14.0, fiberG = 1.5),
                MealItem(name = "Black coffee", catalogKey = coffeeKey, grams = 240.0),
            ),
            chips = listOf(
                MealChip(
                    id = "butter",
                    question = "Cooked with butter?",
                    options = listOf(
                        ChipOption(label = "No butter", kcalDelta = 0.0, fatDelta = 0.0, default = true),
                        ChipOption(label = "1 tbsp butter", kcalDelta = 100.0, fatDelta = 11.0, default = false),
                    ),
                )
            ),
            selections = mapOf("butter" to 1),
            portionPct = 50,
        )

        val totals = MealMath.totals(draft, catalog)
        // Spinach food water is NOT counted as beverage water; 240g coffee * 50% portion = 120 ml water
        assertEquals(120.0, totals[Nutrient.WATER], 1.0)
        assertTrue("Spinach contributes Vitamin K", totals[Nutrient.VIT_K] > 100.0)
        assertTrue("Coffee contributes caffeine", totals[Nutrient.CAFFEINE] > 35.0)
        // (Spinach ~23 + Pastry 300 + Coffee ~2 + Butter 100) * 0.5 ≈ 212.5 kcal
        assertEquals(212.5, totals[Nutrient.KCAL], 5.0)
    }
}
