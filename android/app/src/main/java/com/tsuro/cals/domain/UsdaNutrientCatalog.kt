package com.tsuro.cals.domain

import java.io.InputStream

data class CatalogFood(
    val key: String,
    val name: String,
    val category: String,
    /** Nutrients per 100 g edible portion. */
    val per100g: NutrientAmounts,
) {
    fun nutrientsFor(grams: Double): NutrientAmounts = per100g.scaled(grams.coerceAtLeast(0.0) / 100.0)
    val isBeverage: Boolean get() = category == "beverage"

    /** Sensible initial serving size when manually adding an ingredient chip. */
    fun defaultServingGrams(): Double = when {
        key in setOf("matcha_powder", "cinnamon_ground", "turmeric_ground", "salt") -> 3.0
        key == "psyllium_husk" -> 5.0
        key in setOf("cocoa_powder", "nutritional_yeast") -> 10.0
        key in setOf("chia_seeds", "flaxseed_ground", "hemp_seeds", "cacao_nibs", "coconut_shredded", "peanut_butter_powder") -> 15.0
        key in setOf("honey", "maple_syrup", "agave_syrup", "jam") -> 15.0
        key.contains("protein") && category == "protein" -> 25.0
        key == "collagen_peptides" -> 15.0
        key == "oats_dry" -> 60.0
        key == "banana" -> 120.0
        key == "espresso" -> 60.0
        category == "fat_oil" -> 14.0
        category == "condiment" -> 15.0
        category == "nut_seed" -> 28.0
        category == "beverage" -> 240.0
        else -> 100.0
    }
}

/**
 * Offline whole-food nutrient table derived from USDA FoodData Central.
 *
 * Gemini only identifies foods (`catalog_key`) and estimates grams; all micronutrients are computed
 * deterministically from this table so vitamins/minerals are never hallucinated.
 */
class UsdaNutrientCatalog(foods: List<CatalogFood>) {
    private val byKey: Map<String, CatalogFood> = foods.associateBy { it.key }
    val foods: List<CatalogFood> = foods.sortedBy { it.name }
    val keys: List<String> get() = foods.map { it.key }

    operator fun get(key: String?): CatalogFood? = key?.let { byKey[it] }

    /** Token-overlap search used for manual ingredient editing and as a fallback when AI omits a key. */
    fun search(query: String, limit: Int = 8): List<CatalogFood> {
        val q = tokens(query)
        if (q.isEmpty()) return emptyList()
        return foods
            .map { it to score(q, it) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    /** Best confident match for an AI-provided item name, or null. */
    fun bestMatch(name: String): CatalogFood? {
        val q = tokens(name)
        if (q.isEmpty()) return null
        val best = foods.maxByOrNull { score(q, it) } ?: return null
        return best.takeIf { score(q, it) >= 0.6 }
    }

    private fun score(q: Set<String>, food: CatalogFood): Double {
        val ft = tokens(food.name + " " + food.key.replace('_', ' '))
        if (ft.isEmpty()) return 0.0
        var hits = 0.0
        for (t in q) {
            if (t in ft) hits += 1.0
            else if (ft.any { it.startsWith(t) || (t.startsWith(it) && it.length >= 4) }) hits += 0.6
        }
        val queryCoverage = hits / q.size
        val dice = (2.0 * hits) / (q.size + ft.size)
        return maxOf(queryCoverage, dice)
    }

    companion object {
        private const val RESOURCE = "cals/usda_foods.csv"
        private val STOP = setOf(
            "with", "and", "the", "of", "in", "a", "cooked", "raw", "fresh",
            "grilled", "roasted", "baked", "steamed", "boiled", "seared", "sauteed",
            "sliced", "diced", "chopped", "fillet", "florets", "plain", "organic",
        )

        private fun tokens(s: String): Set<String> =
            s.lowercase().split(Regex("[^a-z0-9%]+")).filter { it.length >= 2 && it !in STOP }.toSet()

        @Volatile private var cached: UsdaNutrientCatalog? = null

        /** Loads the bundled CSV from the classpath (works in the APK and in JVM unit tests). */
        fun load(): UsdaNutrientCatalog =
            cached ?: synchronized(this) {
                cached ?: run {
                    val stream = UsdaNutrientCatalog::class.java.classLoader?.getResourceAsStream(RESOURCE)
                        ?: error("Missing $RESOURCE")
                    parse(stream).also { cached = it }
                }
            }

        fun parse(stream: InputStream): UsdaNutrientCatalog {
            val lines = stream.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            val header = lines.first().split(',')
            val nutrientCols = header.drop(3).map { col ->
                Nutrient.fromKey(col) ?: error("Unknown nutrient column '$col'")
            }
            val foods = lines.drop(1).map { line ->
                val cells = line.split(',')
                require(cells.size == header.size) { "Bad catalog row: $line" }
                val arr = DoubleArray(Nutrient.entries.size)
                nutrientCols.forEachIndexed { i, n -> arr[n.ordinal] = cells[i + 3].toDouble() }
                CatalogFood(cells[0], cells[1], cells[2], NutrientAmounts.fromArray(arr))
            }
            return UsdaNutrientCatalog(foods)
        }
    }
}
