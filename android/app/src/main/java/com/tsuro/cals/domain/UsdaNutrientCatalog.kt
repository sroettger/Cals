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
        key in setOf("psyllium_husk", "ginger_root") -> 5.0
        key in setOf("cocoa_powder", "nutritional_yeast") -> 10.0
        key in setOf("chia_seeds", "flaxseed_ground", "hemp_seeds", "cacao_nibs", "coconut_shredded", "peanut_butter_powder", "pine_nuts") -> 15.0
        key in setOf("honey", "maple_syrup", "agave_syrup", "jam", "hazelnut_spread") -> 15.0
        key in setOf("dark_chocolate", "dark_chocolate_85", "milk_chocolate") -> 25.0
        key.contains("protein") && category == "protein" -> 25.0
        key == "collagen_peptides" -> 15.0
        key in setOf("gruyere", "emmental", "cheddar", "parmesan", "brie", "feta", "cream_cheese", "mascarpone") -> 35.0
        key in setOf("halloumi", "mozzarella", "burrata", "ricotta") -> 60.0
        key in setOf("skyr", "quark_lowfat", "quark_fullfat", "cottage_cheese", "protein_pudding") || key.startsWith("greek_yogurt") -> 150.0
        key in setOf("oats_dry", "muesli", "granola", "bread_sourdough", "bread_wholegrain", "bread_rye", "bread_white", "croissant", "pita_bread", "naan_bread", "tortilla_wheat") -> 60.0
        key in setOf("crispbread_rye", "rice_cakes") -> 25.0
        key == "banana" -> 120.0
        key == "espresso" -> 60.0
        key == "flat_white" || key == "cappuccino" -> 180.0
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
            .map { it to score(q, it, allowSubstring = true) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    /** Best confident match for an AI-provided item name, or null. */
    fun bestMatch(name: String): CatalogFood? {
        val q = tokens(name)
        if (q.isEmpty()) return null
        val best = foods.maxByOrNull { score(q, it, allowSubstring = false) } ?: return null
        return best.takeIf { score(q, it, allowSubstring = false) >= 0.6 }
    }

    private fun score(q: Set<String>, food: CatalogFood, allowSubstring: Boolean): Double {
        val ft = tokens(food.name + " " + food.key.replace('_', ' '))
        if (ft.isEmpty()) return 0.0
        var hits = 0.0
        for (t in q) {
            when {
                t in ft -> hits += 1.0
                ft.any { it.startsWith(t) || (t.startsWith(it) && it.length >= 4) } -> hits += 0.72
                allowSubstring && t.length >= 3 && ft.any { it.contains(t) } -> hits += 0.45
            }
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

        private val SYNONYMS = mapOf(
            "yoghurt" to "yogurt",
            "jogurt" to "yogurt",
            "joghurt" to "yogurt",
            "cacao" to "cocoa",
            "aubergine" to "eggplant",
            "courgette" to "zucchini",
            "rocket" to "arugula",
            "rucola" to "arugula",
            "prawns" to "shrimp",
            "prawn" to "shrimp",
            "garnele" to "shrimp",
            "garnelen" to "shrimp",
            "chickpea" to "chickpeas",
            "paprika" to "pepper",
            "magerquark" to "quark",
            "rahmquark" to "quark",
            "huettenkaese" to "cottage",
            "huttenkase" to "cottage",
            "kaese" to "cheese",
            "kase" to "cheese",
            "birchermuesli" to "bircher",
            "knackebrot" to "crispbread",
            "knaeckebrot" to "crispbread",
            "spatzle" to "spaetzle",
            "knopfli" to "knoepfli",
            "marroni" to "chestnuts",
            "bundnerfleisch" to "jerky",
            "buendnerfleisch" to "jerky",
            "poulet" to "chicken",
            "haehnchen" to "chicken",
            "lachs" to "salmon",
            "haferflocken" to "oats",
            "banane" to "banana",
            "apfel" to "apple",
            "eier" to "egg",
            "ei" to "egg",
        )

        private fun normalizeAscii(s: String): String = buildString(s.length + 4) {
            for (ch in s.lowercase()) {
                when (ch) {
                    'ä' -> append("ae")
                    'ö' -> append("oe")
                    'ü' -> append("ue")
                    'ß' -> append("ss")
                    'é', 'è', 'ê', 'ë' -> append('e')
                    'à', 'á', 'â' -> append('a')
                    'ô', 'ó', 'ò' -> append('o')
                    'î', 'í', 'ì' -> append('i')
                    'û', 'ú', 'ù' -> append('u')
                    'ç' -> append('c')
                    else -> append(ch)
                }
            }
        }

        private fun tokens(s: String): Set<String> {
            val raw = normalizeAscii(s)
                .split(Regex("[^a-z0-9%]+"))
                .filter { it.length >= 2 && it !in STOP }
            val out = LinkedHashSet<String>(raw.size * 2)
            for (tok in raw) {
                out += tok
                SYNONYMS[tok]?.let { out += it }
            }
            return out
        }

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
