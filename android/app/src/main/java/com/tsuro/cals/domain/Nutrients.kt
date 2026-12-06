package com.tsuro.cals.domain

/** Which daily-target section a nutrient appears in on the 7-day radar. */
enum class NutrientGroup(val label: String) {
    MACRO("Macros"),
    FIBER_OMEGA("Fiber & Omega-3"),
    ELECTROLYTES("Electrolytes"),
    MINERALS("Recovery minerals"),
    VITAMINS("Vitamins"),
    OTHER("Other"),
}

/**
 * Every nutrient tracked by Cals. [csvKey] matches the column header in `cals/usda_foods.csv`
 * and the key used in `meal_logs.micros_json`.
 *
 * [targetMale]/[targetFemale] are adult (31–50 y) RDA/AI values (NIH ODS). [upperLimit] marks nutrients
 * where the goal is to stay *below* a value (sodium, caffeine).
 */
enum class Nutrient(
    val csvKey: String,
    val label: String,
    val unit: String,
    val group: NutrientGroup,
    val targetMale: Double? = null,
    val targetFemale: Double? = null,
    val upperLimit: Double? = null,
) {
    KCAL("kcal", "Calories", "kcal", NutrientGroup.MACRO),
    PROTEIN("protein", "Protein", "g", NutrientGroup.MACRO),
    CARBS("carbs", "Carbs", "g", NutrientGroup.MACRO),
    FAT("fat", "Fat", "g", NutrientGroup.MACRO),
    FIBER("fiber", "Fiber", "g", NutrientGroup.FIBER_OMEGA, 38.0, 25.0),
    SOLUBLE_FIBER("sol_fiber", "Soluble fiber", "g", NutrientGroup.FIBER_OMEGA, 9.0, 7.0),
    SUGAR("sugar", "Sugar", "g", NutrientGroup.MACRO),
    OMEGA3("omega3", "Omega-3", "g", NutrientGroup.FIBER_OMEGA, 1.6, 1.1),
    SODIUM("sodium", "Sodium", "mg", NutrientGroup.ELECTROLYTES, 1500.0, 1500.0, upperLimit = 2300.0),
    POTASSIUM("potassium", "Potassium", "mg", NutrientGroup.ELECTROLYTES, 3400.0, 2600.0),
    MAGNESIUM("magnesium", "Magnesium", "mg", NutrientGroup.ELECTROLYTES, 420.0, 320.0),
    CALCIUM("calcium", "Calcium", "mg", NutrientGroup.ELECTROLYTES, 1000.0, 1000.0),
    PHOSPHORUS("phosphorus", "Phosphorus", "mg", NutrientGroup.MINERALS, 700.0, 700.0),
    IRON("iron", "Iron", "mg", NutrientGroup.MINERALS, 8.0, 18.0),
    ZINC("zinc", "Zinc", "mg", NutrientGroup.MINERALS, 11.0, 8.0),
    SELENIUM("selenium", "Selenium", "µg", NutrientGroup.MINERALS, 55.0, 55.0),
    COPPER("copper", "Copper", "mg", NutrientGroup.MINERALS, 0.9, 0.9),
    MANGANESE("manganese", "Manganese", "mg", NutrientGroup.MINERALS, 2.3, 1.8),
    IODINE("iodine", "Iodine", "µg", NutrientGroup.MINERALS, 150.0, 150.0),
    VIT_A("vit_a", "Vitamin A", "µg", NutrientGroup.VITAMINS, 900.0, 700.0),
    B1("b1", "Thiamin (B1)", "mg", NutrientGroup.VITAMINS, 1.2, 1.1),
    B2("b2", "Riboflavin (B2)", "mg", NutrientGroup.VITAMINS, 1.3, 1.1),
    B3("b3", "Niacin (B3)", "mg", NutrientGroup.VITAMINS, 16.0, 14.0),
    B6("b6", "Vitamin B6", "mg", NutrientGroup.VITAMINS, 1.3, 1.3),
    FOLATE("folate", "Folate", "µg", NutrientGroup.VITAMINS, 400.0, 400.0),
    B12("b12", "Vitamin B12", "µg", NutrientGroup.VITAMINS, 2.4, 2.4),
    VIT_C("vit_c", "Vitamin C", "mg", NutrientGroup.VITAMINS, 90.0, 75.0),
    VIT_D("vit_d", "Vitamin D", "µg", NutrientGroup.VITAMINS, 15.0, 15.0),
    VIT_E("vit_e", "Vitamin E", "mg", NutrientGroup.VITAMINS, 15.0, 15.0),
    VIT_K("vit_k", "Vitamin K", "µg", NutrientGroup.VITAMINS, 120.0, 90.0),
    CAFFEINE("caffeine", "Caffeine", "mg", NutrientGroup.OTHER, upperLimit = 400.0),
    WATER("water", "Water", "ml", NutrientGroup.OTHER);

    fun target(sex: String): Double? = if (sex.equals("female", ignoreCase = true)) targetFemale else targetMale

    /** Nutrients shown on the 7-day sufficiency radar. */
    val onRadar: Boolean get() = group != NutrientGroup.MACRO && group != NutrientGroup.OTHER

    companion object {
        private val byKey = entries.associateBy { it.csvKey }
        fun fromKey(key: String): Nutrient? = byKey[key]
    }
}

/** Immutable vector of nutrient amounts, indexed by [Nutrient.ordinal]. */
class NutrientAmounts private constructor(private val values: DoubleArray) {
    constructor() : this(DoubleArray(Nutrient.entries.size))

    operator fun get(n: Nutrient): Double = values[n.ordinal]

    operator fun plus(other: NutrientAmounts): NutrientAmounts =
        NutrientAmounts(DoubleArray(values.size) { values[it] + other.values[it] })

    fun scaled(factor: Double): NutrientAmounts =
        NutrientAmounts(DoubleArray(values.size) { values[it] * factor })

    fun with(n: Nutrient, value: Double): NutrientAmounts =
        NutrientAmounts(values.copyOf().also { it[n.ordinal] = value })

    fun plus(n: Nutrient, delta: Double): NutrientAmounts = with(n, get(n) + delta)

    /** Sparse map of non-zero values keyed by [Nutrient.csvKey] (for `micros_json`). */
    fun toKeyMap(includeMacros: Boolean = false): Map<String, Double> =
        Nutrient.entries
            .filter { includeMacros || it.group != NutrientGroup.MACRO }
            .mapNotNull { n -> values[n.ordinal].takeIf { it > 0.0 }?.let { n.csvKey to round3(it) } }
            .toMap()

    override fun equals(other: Any?): Boolean = other is NutrientAmounts && values.contentEquals(other.values)
    override fun hashCode(): Int = values.contentHashCode()
    override fun toString(): String = toKeyMap(includeMacros = true).toString()

    companion object {
        val ZERO = NutrientAmounts()

        fun of(vararg pairs: Pair<Nutrient, Double>): NutrientAmounts {
            val arr = DoubleArray(Nutrient.entries.size)
            for ((n, v) in pairs) arr[n.ordinal] = v
            return NutrientAmounts(arr)
        }

        fun fromKeyMap(map: Map<String, Double>): NutrientAmounts {
            val arr = DoubleArray(Nutrient.entries.size)
            for ((k, v) in map) Nutrient.fromKey(k)?.let { arr[it.ordinal] = v }
            return NutrientAmounts(arr)
        }

        internal fun fromArray(arr: DoubleArray): NutrientAmounts {
            require(arr.size == Nutrient.entries.size)
            return NutrientAmounts(arr.copyOf())
        }

        private fun round3(v: Double): Double = Math.round(v * 1000.0) / 1000.0
    }
}
