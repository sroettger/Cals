package com.tsuro.cals.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class AdaptiveTdeeEngineTest {
    private val baseDate = LocalDate.of(2026, 12, 6) // Sunday

    @Test
    fun coldStart_usesMifflinPriorWithZeroConfidence() {
        val profile = TdeeProfileInput(
            sex = "male",
            birthYear = 1994,
            heightCm = 180.0,
            startWeightKg = 80.0,
            physiqueMode = "maintain",
            trainingDaysMask = 21, // Mon/Wed/Fri (3 days)
        )
        val targets = AdaptiveTdeeEngine.compute(profile, emptyList(), baseDate)
        assertEquals(0.0, targets.confidence, 0.001)
        assertNull(targets.observedTdeeKcal)
        assertEquals(targets.priorTdeeKcal, targets.tdeeKcal)
        assertTrue("Reasonable prior TDEE", targets.tdeeKcal in 2400..2850)
    }

    @Test
    fun steadyWeight14Days_convergesToEmpiricalIntake() {
        val profile = TdeeProfileInput(
            sex = "male",
            birthYear = 1994,
            heightCm = 180.0,
            startWeightKg = 80.0,
            physiqueMode = "maintain",
            trainingDaysMask = 0, // no cycling so day kcal == TDEE
        )
        val history = (0L..13L).map { i ->
            DailyEnergyPoint(
                date = baseDate.minusDays(13L - i),
                intakeKcal = 2500.0,
                mealsCount = 3,
                scaleWeightKg = 80.0,
            )
        }
        val targets = AdaptiveTdeeEngine.compute(profile, history, baseDate)
        assertEquals(1.0, targets.confidence, 0.01)
        assertEquals(2500, targets.observedTdeeKcal)
        assertEquals(2500, targets.tdeeKcal)
    }

    @Test
    fun singleDayWaterSpike_isHeavilyDampedByEwma() {
        val profile = TdeeProfileInput(
            sex = "male",
            birthYear = 1994,
            heightCm = 180.0,
            startWeightKg = 80.0,
            physiqueMode = "maintain",
            trainingDaysMask = 0,
        )
        val history = (0L..13L).map { i ->
            DailyEnergyPoint(
                date = baseDate.minusDays(13L - i),
                intakeKcal = 2500.0,
                mealsCount = 3,
                // +2.0 kg salty-dinner water spike on day 10, then normal again
                scaleWeightKg = if (i == 10L) 82.0 else 80.0,
            )
        }
        val targets = AdaptiveTdeeEngine.compute(profile, history, baseDate)
        // Raw +2.0 kg shift over 13d would be 1185 kcal; EWMA alpha=0.25 damps it ~9.5x (~125 kcal)
        assertTrue(
            "Transient +2kg water spike should be damped ~9.5x by EWMA (got ${targets.tdeeKcal})",
            kotlin.math.abs(targets.tdeeKcal - 2500) < 150,
        )
    }

    @Test
    fun trainingDayCarbCycling_andDeloadWeek() {
        val monday = LocalDate.of(2026, 11, 30) // Monday (bit 0 = 1)
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        val tuesday = monday.plusDays(1)

        val profile = TdeeProfileInput(
            sex = "male",
            birthYear = 1994,
            heightCm = 180.0,
            startWeightKg = 80.0,
            physiqueMode = "cut",
            weeklyRatePct = 0.5,
            trainingGoals = listOf("Hypertrophy"),
            trainingDaysMask = 21, // Mon/Wed/Fri
            isDeloadWeek = false,
        )
        val liftTargets = AdaptiveTdeeEngine.compute(profile, emptyList(), monday)
        val restTargets = AdaptiveTdeeEngine.compute(profile, emptyList(), tuesday)
        val deloadLiftTargets = AdaptiveTdeeEngine.compute(profile.copy(isDeloadWeek = true), emptyList(), monday)

        assertTrue(liftTargets.isTrainingDay)
        assertTrue(!restTargets.isTrainingDay)
        assertTrue("Training day carbs > rest day carbs", liftTargets.carbsG > restTargets.carbsG + 35)
        assertEquals("Protein stays locked on cut (2.2 g/kg)", 176, liftTargets.proteinG)
        assertEquals("Deload keeps protein locked", liftTargets.proteinG, deloadLiftTargets.proteinG)
        assertEquals(
            "Deload reduces carbs by ~10%",
            liftTargets.carbsG * 0.90,
            deloadLiftTargets.carbsG.toDouble(),
            2.0,
        )
    }
}
