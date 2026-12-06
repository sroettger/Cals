package com.tsuro.cals.domain

/** A daily supplement the user can toggle on; its nutrients are credited to every day of the radar window. */
data class Supplement(val id: String, val label: String, val dose: String, val daily: NutrientAmounts)

object Supplements {
    val all: List<Supplement> = listOf(
        Supplement(
            "multivitamin", "Multivitamin", "1 tablet",
            NutrientAmounts.of(
                Nutrient.VIT_A to 700.0, Nutrient.VIT_C to 80.0, Nutrient.VIT_D to 20.0, Nutrient.VIT_E to 12.0,
                Nutrient.VIT_K to 60.0, Nutrient.B1 to 1.1, Nutrient.B2 to 1.4, Nutrient.B3 to 16.0,
                Nutrient.B6 to 1.4, Nutrient.FOLATE to 400.0, Nutrient.B12 to 2.5, Nutrient.IODINE to 150.0,
                Nutrient.ZINC to 10.0, Nutrient.SELENIUM to 55.0, Nutrient.COPPER to 0.9, Nutrient.MANGANESE to 2.0,
                Nutrient.MAGNESIUM to 60.0, Nutrient.CALCIUM to 160.0, Nutrient.IRON to 8.0,
            ),
        ),
        Supplement("vitamin_d_1000", "Vitamin D3", "1000 IU", NutrientAmounts.of(Nutrient.VIT_D to 25.0)),
        Supplement("vitamin_d_2000", "Vitamin D3", "2000 IU", NutrientAmounts.of(Nutrient.VIT_D to 50.0)),
        Supplement("vitamin_d_k2", "Vitamin D3 + K2", "2000 IU + 100 µg", NutrientAmounts.of(Nutrient.VIT_D to 50.0, Nutrient.VIT_K to 100.0)),
        Supplement("omega3", "Fish / algae oil", "1 g EPA+DHA", NutrientAmounts.of(Nutrient.OMEGA3 to 1.0, Nutrient.VIT_E to 1.0)),
        Supplement("magnesium", "Magnesium", "200 mg", NutrientAmounts.of(Nutrient.MAGNESIUM to 200.0)),
        Supplement("zinc", "Zinc", "15 mg", NutrientAmounts.of(Nutrient.ZINC to 15.0)),
        Supplement("iron", "Iron", "18 mg", NutrientAmounts.of(Nutrient.IRON to 18.0)),
        Supplement("b12", "Vitamin B12", "250 µg", NutrientAmounts.of(Nutrient.B12 to 250.0)),
        Supplement("calcium", "Calcium", "500 mg", NutrientAmounts.of(Nutrient.CALCIUM to 500.0)),
        Supplement("iodine", "Iodine", "150 µg", NutrientAmounts.of(Nutrient.IODINE to 150.0)),
        Supplement("vitamin_c", "Vitamin C", "500 mg", NutrientAmounts.of(Nutrient.VIT_C to 500.0)),
        Supplement("electrolytes", "Electrolyte mix", "1 serving", NutrientAmounts.of(Nutrient.SODIUM to 500.0, Nutrient.POTASSIUM to 200.0, Nutrient.MAGNESIUM to 60.0)),
        Supplement("psyllium", "Psyllium husk", "5 g", NutrientAmounts.of(Nutrient.FIBER to 4.0, Nutrient.SOLUBLE_FIBER to 3.5)),
        Supplement("creatine", "Creatine", "5 g", NutrientAmounts.ZERO),
    )

    private val byId = all.associateBy { it.id }
    fun byId(id: String): Supplement? = byId[id]

    fun dailyCredit(ids: Collection<String>): NutrientAmounts =
        ids.mapNotNull { byId[it] }.fold(NutrientAmounts.ZERO) { acc, s -> acc + s.daily }
}
