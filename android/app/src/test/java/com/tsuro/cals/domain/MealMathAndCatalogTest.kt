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

    @Test
    fun chipGramScalingAndConversionToIngredient_handles25gTo20gScoop() {
        val scoopOpt = ChipOption(
            label = "Yes, 1 scoop whey protein (25g)",
            kcalDelta = 100.0,
            proteinDelta = 20.0,
            carbsDelta = 2.0,
            fatDelta = 1.5,
            default = false,
        )
        val parsed = scoopOpt.parsedBaseAmount()
        assertNotNull(parsed)
        assertEquals(25.0, parsed!!.first, 0.01)
        assertEquals("g", parsed.second)

        val draft = MealDraft(
            title = "Overnight Oats",
            mealType = "breakfast",
            items = listOf(
                MealItem(name = "Rolled oats", catalogKey = null, grams = 60.0, kcal = 228.0, proteinG = 8.0, carbsG = 40.0, fatG = 4.0, fiberG = 6.0),
            ),
            chips = listOf(
                MealChip(
                    id = "protein_scoop",
                    question = "Protein scoop mixed in?",
                    options = listOf(
                        ChipOption(label = "No protein powder", default = true),
                        scoopOpt,
                    ),
                )
            ),
            selections = mapOf("protein_scoop" to 1),
            // User adjusts 25g -> 20g (scale = 0.8)
            chipScales = mapOf("protein_scoop" to (20.0 / 25.0)),
        )

        val scaledTotals = MealMath.totals(draft, catalog)
        // Base 228 kcal + 100 * 0.8 = 308 kcal; Base 8g P + 20 * 0.8 = 24g P
        assertEquals(308.0, scaledTotals[Nutrient.KCAL], 0.5)
        assertEquals(24.0, scaledTotals[Nutrient.PROTEIN], 0.5)

        // Converting the chip materializes a 20g ingredient row and removes the chip
        val converted = MealMath.convertChipToIngredient(draft, "protein_scoop", catalog)
        assertTrue(converted.chips.isEmpty())
        assertEquals(2, converted.items.size)
        assertEquals(20.0, converted.items.last().grams, 0.01)
    }
}
