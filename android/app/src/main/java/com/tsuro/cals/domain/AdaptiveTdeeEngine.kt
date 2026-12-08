package com.tsuro.cals.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

data class TdeeProfileInput(
    val sex: String = "male",
    val birthYear: Int = 1992,
    val heightCm: Double = 178.0,
    val startWeightKg: Double = 78.0,
    /** "cut" | "maintain" | "lean_gain" */
    val physiqueMode: String = "maintain",
    /** Target weekly body-weight change %, e.g. 0.5 means 0.5%/wk. */
    val weeklyRatePct: Double = 0.5,
    val trainingGoals: List<String> = emptyList(),
    /** Bitmask: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64. */
    val trainingDaysMask: Int = 42,
    val isDeloadWeek: Boolean = false,
)

data class DailyEnergyPoint(
    val date: LocalDate,
    val intakeKcal: Double = 0.0,
    val mealsCount: Int = 0,
    val scaleWeightKg: Double? = null,
)

data class DayTargets(
    val kcal: Int,
    val proteinG: Int,
    val carbsG: Int,
    val fatG: Int,
    val fiberG: Int,
    val waterMl: Int,
    val isTrainingDay: Boolean,
    val isDeloadWeek: Boolean,
    val tdeeKcal: Int,
    val priorTdeeKcal: Int,
    val observedTdeeKcal: Int?,
    /** 0.0 (pure Mifflin-St Jeor prior) .. 1.0 (full 14-day empirical confidence). */
    val confidence: Double,
    val trendWeightKg: Double,
)

/**
 * 14-day Adaptive TDEE + training-day carb-cycling engine.
 *
 * 1. Cold-start prior: Mifflin-St Jeor BMR * scheduled-training activity factor.
 * 2. Empirical TDEE: EWMA-smoothed (alpha = 0.25) scale weight slope vs average intake over a 14-day window
 *    once >=10 intake days and >=7 days of weight span exist, clamped to prior +/- 35% and blended by confidence.
 * 3. Goal delta (cut / maintain / lean_gain) + protein/fat floors + training/rest/deload carbohydrate cycling.
 */
object AdaptiveTdeeEngine {
    private const val EWMA_ALPHA = 0.25
    private const val KCAL_PER_KG = 7700.0
    private const val MIN_VALID_DAILY_KCAL = 500.0
    private const val WINDOW_DAYS = 14L

    fun isScheduledTrainingDay(date: LocalDate, mask: Int): Boolean {
        val bit = 1 shl (date.dayOfWeek.value - 1)
        return (mask and bit) != 0
    }

    fun compute(
        profile: TdeeProfileInput,
        history: List<DailyEnergyPoint>,
        forDate: LocalDate,
        isTrainingDayOverride: Boolean? = null,
        trainingLoad: DayTrainingLoad? = null,
    ): DayTargets {
        val sorted = history
            .filter { !it.date.isAfter(forDate) && !it.date.isBefore(forDate.minusDays(35)) }
            .sortedBy { it.date }
        val byDate = sorted.associateBy { it.date }

        val ewmaByDate = computeDailyEwma(sorted, forDate)
        val latestWeight = ewmaByDate[forDate]
            ?: sorted.lastOrNull { it.scaleWeightKg != null && it.scaleWeightKg > 0 }?.scaleWeightKg
            ?: profile.startWeightKg.coerceIn(35.0, 250.0)

        val cleanMask = profile.trainingDaysMask and 0x7F
        val trainingDaysPerWeek = Integer.bitCount(cleanMask)
        val restDaysPerWeek = 7 - trainingDaysPerWeek

        val age = (forDate.year - profile.birthYear).coerceIn(16, 95)
        val sexOffset = if (profile.sex.equals("female", ignoreCase = true)) -161.0 else 5.0
        val bmr = 10.0 * latestWeight.coerceIn(35.0, 250.0) +
            6.25 * profile.heightCm.coerceIn(120.0, 230.0) -
            5.0 * age + sexOffset
        val activityFactor = (1.35 + 0.05 * trainingDaysPerWeek).coerceAtMost(1.70)
        val priorTdee = (bmr * activityFactor).coerceIn(1100.0, 5500.0)

        val windowStart = forDate.minusDays(WINDOW_DAYS - 1)
        val windowPoints = (0 until WINDOW_DAYS).mapNotNull { offset ->
            byDate[windowStart.plusDays(offset)]
        }
        val validIntakeDays = windowPoints.filter {
            it.mealsCount >= 1 && it.intakeKcal >= MIN_VALID_DAILY_KCAL
        }
        val weighedDates = windowPoints
            .filter { it.scaleWeightKg != null && it.scaleWeightKg > 0 }
            .map { it.date }
        val weightSpanDays = if (weighedDates.size >= 2) {
            ChronoUnit.DAYS.between(weighedDates.first(), weighedDates.last())
        } else {
            0L
        }

        val observedTdee: Double?
        val confidence: Double
        if (validIntakeDays.size >= 10 && weightSpanDays >= 7) {
            val startEwma = ewmaByDate.getValue(weighedDates.first())
            val endEwma = ewmaByDate.getValue(weighedDates.last())
            val slopeKgPerDay = (endEwma - startEwma) / weightSpanDays.toDouble()
            val avgIntake = validIntakeDays.map { it.intakeKcal }.average()
            val rawObserved = avgIntake - slopeKgPerDay * KCAL_PER_KG
            val clampedObserved = rawObserved.coerceIn(priorTdee * 0.65, priorTdee * 1.35)
            observedTdee = clampedObserved

            val intakeConfidence = ((validIntakeDays.size - 9) / 5.0).coerceIn(0.0, 1.0)
            val spanConfidence = ((weightSpanDays - 6) / 7.0).coerceIn(0.0, 1.0)
            confidence = (intakeConfidence * spanConfidence).coerceIn(0.0, 1.0)
        } else {
            observedTdee = null
            confidence = 0.0
        }

        val blendedTdee = if (observedTdee != null) {
            priorTdee * (1.0 - confidence) + observedTdee * confidence
        } else {
            priorTdee
        }

        val baseTargetKcal = when (profile.physiqueMode.lowercase()) {
            "cut" -> {
                val rate = profile.weeklyRatePct.coerceIn(0.1, 1.5)
                val deficit = (rate / 100.0 * latestWeight * KCAL_PER_KG / 7.0)
                    .coerceAtMost(blendedTdee * 0.25)
                (blendedTdee - deficit).coerceAtLeast(1200.0)
            }
            "lean_gain" -> {
                val rate = profile.weeklyRatePct.coerceIn(0.1, 1.0)
                val surplus = (rate / 100.0 * latestWeight * KCAL_PER_KG / 7.0)
                    .coerceAtMost(blendedTdee * 0.15)
                blendedTdee + surplus
            }
            else -> blendedTdee
        }

        val hasHypertrophyGoal = profile.trainingGoals.any { g ->
            val lower = g.lowercase()
            "hypertrophy" in lower || "muscle" in lower || "strength" in lower ||
                "lifting" in lower || "climb" in lower || "tendon" in lower
        }
        val proteinPerKg = when {
            profile.physiqueMode.equals("cut", ignoreCase = true) -> 2.2
            hasHypertrophyGoal -> 2.0
            else -> 1.8
        }
        val proteinG = (latestWeight * proteinPerKg).coerceAtLeast(60.0)
        val fatG = maxOf(0.7 * latestWeight, (baseTargetKcal * 0.25) / 9.0)
        val baseCarbKcal = (baseTargetKcal - proteinG * 4.0 - fatG * 9.0).coerceAtLeast(50.0 * 4.0)
        val baseCarbsG = baseCarbKcal / 4.0

        val effectiveAutoTraining = if (trainingLoad?.autoPromoteToTrainingDay == true) true else null
        val isTrainingDay = isTrainingDayOverride
            ?: effectiveAutoTraining
            ?: isScheduledTrainingDay(forDate, cleanMask)
        val trainingCarbMult = trainingLoad?.trainingCarbMultiplier ?: 1.18
        val cycledCarbsG = if (trainingDaysPerWeek in 1..6) {
            if (isTrainingDay) {
                baseCarbsG * trainingCarbMult
            } else {
                val restReduction = (0.18 * trainingDaysPerWeek.toDouble() / restDaysPerWeek.toDouble())
                    .coerceAtMost(0.15)
                baseCarbsG * (1.0 - restReduction) * (trainingLoad?.unscheduledRecoveryCarbMultiplier ?: 1.0)
            }
        } else {
            if (isTrainingDay && trainingLoad?.primaryModality == WorkoutModality.HEAVY_LOWER_OR_VO2) {
                baseCarbsG * 1.06
            } else {
                baseCarbsG
            }
        }
        val finalCarbsG = if (profile.isDeloadWeek) cycledCarbsG * 0.90 else cycledCarbsG

        val dayKcal = proteinG * 4.0 + finalCarbsG * 4.0 + fatG * 9.0
        val fiberG = ((dayKcal / 1000.0) * 14.0).coerceIn(18.0, 50.0)
        val extraWater = maxOf(if (isTrainingDay) 500 else 0, trainingLoad?.extraWaterMl ?: 0)
        val waterMl = latestWeight * 35.0 + extraWater.toDouble()

        return DayTargets(
            kcal = dayKcal.roundToInt(),
            proteinG = proteinG.roundToInt(),
            carbsG = finalCarbsG.roundToInt(),
            fatG = fatG.roundToInt(),
            fiberG = fiberG.roundToInt(),
            waterMl = (Math.round(waterMl / 50.0) * 50L).toInt(),
            isTrainingDay = isTrainingDay,
            isDeloadWeek = profile.isDeloadWeek,
            tdeeKcal = blendedTdee.roundToInt(),
            priorTdeeKcal = priorTdee.roundToInt(),
            observedTdeeKcal = observedTdee?.roundToInt(),
            confidence = Math.round(confidence * 100.0) / 100.0,
            trendWeightKg = Math.round(latestWeight * 10.0) / 10.0,
        )
    }

    /**
     * Computes daily EWMA (alpha = 0.25) across weight history, linearly interpolating single/few-day gaps
     * between actual weigh-ins so sparse schedules (e.g. 3-4x/wk) still track smoothly.
     */
    internal fun computeDailyEwma(
        sortedPoints: List<DailyEnergyPoint>,
        upToDate: LocalDate,
    ): Map<LocalDate, Double> {
        val weighed = sortedPoints
            .filter { it.scaleWeightKg != null && it.scaleWeightKg > 0.0 }
            .map { it.date to it.scaleWeightKg!! }
        if (weighed.isEmpty()) return emptyMap()

        val out = LinkedHashMap<LocalDate, Double>()
        var ewma = weighed.first().second
        out[weighed.first().first] = ewma

        for (i in 0 until weighed.size - 1) {
            val (d0, w0) = weighed[i]
            val (d1, w1) = weighed[i + 1]
            val span = ChronoUnit.DAYS.between(d0, d1).coerceAtLeast(1L)
            for (step in 1..span) {
                val d = d0.plusDays(step)
                val interpW = w0 + (w1 - w0) * (step.toDouble() / span.toDouble())
                ewma = EWMA_ALPHA * interpW + (1.0 - EWMA_ALPHA) * ewma
                out[d] = ewma
            }
        }

        val lastWeighedDate = weighed.last().first
        if (lastWeighedDate.isBefore(upToDate)) {
            var cursor = lastWeighedDate
            while (cursor.isBefore(upToDate)) {
                cursor = cursor.plusDays(1)
                out[cursor] = ewma
            }
        }
        return out
    }
}
