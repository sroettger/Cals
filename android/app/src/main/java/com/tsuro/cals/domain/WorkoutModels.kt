package com.tsuro.cals.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.roundToInt

const val WEIGHTS_PACKAGE = "com.tsuro.weights"

enum class HcExerciseCategory {
    STRENGTH,
    HIIT,
    CLIMBING,
    ENDURANCE_CARDIO,
    LIGHT_RECOVERY,
    OTHER,
}

@Serializable
enum class WorkoutModality {
    /** Heavy lower-body, full-body compounds, or 4x3m VO2max / HIIT sessions. */
    HEAVY_LOWER_OR_VO2,

    /** Upper-body strength, general lifting, or sustained endurance sessions. */
    UPPER_STRENGTH,

    /** Bouldering / sport / rock climbing sessions. */
    CLIMBING,

    /** Short neural Beastmaker / hangboard / Motherboard finger strength protocols. */
    FINGERBOARD,

    /** Zone 2 recovery spin, active recovery & core, or light aerobic work. */
    RECOVERY_CARDIO,
}

@Serializable
data class SyncedWorkoutSession(
    val id: String,
    val originPackage: String = "",
    val isFromWeights: Boolean = false,
    val title: String,
    val highlights: String? = null,
    val modality: WorkoutModality = WorkoutModality.UPPER_STRENGTH,
    val durationMin: Int = 0,
    val activeKcal: Int? = null,
    val startEpochMs: Long = 0L,
    val endEpochMs: Long = 0L,
) {
    fun modalityBadge(): String {
        val lower = title.lowercase()
        return when (modality) {
            WorkoutModality.FINGERBOARD -> "BEASTMAKER · FINGERS"
            WorkoutModality.CLIMBING -> "CLIMBING"
            WorkoutModality.RECOVERY_CARDIO -> "RECOVERY · Z2"
            WorkoutModality.HEAVY_LOWER_OR_VO2 -> when {
                (lower.contains("vo2") || lower.contains("vo₂") || lower.contains("hiit")) &&
                    (lower.contains("force") || lower.contains("lower") || lower.contains("full")) -> "COMPOUNDS · VO₂MAX"
                lower.contains("vo2") || lower.contains("vo₂") || lower.contains("hiit") -> "VO₂MAX · HIIT"
                lower.contains("full body") -> "FULL BODY"
                else -> "LOWER · POSTERIOR"
            }
            WorkoutModality.UPPER_STRENGTH -> when {
                lower.contains("upper") -> "UPPER · PULL/PUSH"
                else -> "STRENGTH"
            }
        }
    }

    fun formatForCoachPrompt(): String {
        val prefix = if (isFromWeights) "Weights" else "Workout"
        val stats = buildList {
            if (durationMin > 0) add("${durationMin}m")
            activeKcal?.takeIf { it > 0 }?.let { add("${it} kcal") }
            add(modalityBadge())
        }.joinToString(", ")
        val detail = highlights?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
        return "$prefix: $title ($stats$detail)"
    }
}

data class LoggedMealTiming(
    val loggedAtEpochMs: Long,
    val proteinG: Double,
    val carbsG: Double,
)

data class DayTrainingLoad(
    val sessions: List<SyncedWorkoutSession> = emptyList(),
    val hasWeightsSession: Boolean = false,
    val primaryModality: WorkoutModality? = null,
    /**
     * Whether today's recorded workouts should automatically promote a scheduled rest day to a
     * training day. Short neural Beastmaker finger sessions intentionally do NOT inflate full-day carbs.
     */
    val autoPromoteToTrainingDay: Boolean = false,
    /** Carb multiplier applied when the day is a training day (or modest bump for unscheduled Z2 recovery). */
    val trainingCarbMultiplier: Double = 1.18,
    val unscheduledRecoveryCarbMultiplier: Double = 1.0,
    val extraWaterMl: Int = 0,
    /** True when Beastmaker fingerboard or climbing occurred today or yesterday (connective-tissue window). */
    val tendonSynthesisActive: Boolean = false,
    val vitaminCMgToday: Double = 0.0,
    val vitaminCCoveredForTendons: Boolean = false,
    /** Completed session within the last 2.5h still awaiting a >=25g protein recovery meal. */
    val postWorkoutSession: SyncedWorkoutSession? = null,
    val minutesSincePostWorkout: Int? = null,
)

data class InferredWeightsSchedule(
    val trainingDaysMask: Int,
    val detectedGoals: List<String>,
    val weightsSessionsCount: Int,
    val totalSessionsCount: Int,
)

object WorkoutIntelligence {
    private const val POST_WORKOUT_WINDOW_MS = 150L * 60_000L // 2.5 hours
    private const val POST_WORKOUT_MIN_PROTEIN_G = 25.0
    private const val TENDON_VITAMIN_C_TARGET_MG = 50.0

    fun classifySession(
        id: String,
        originPackage: String,
        rawTitle: String?,
        rawNotes: String?,
        category: HcExerciseCategory,
        durationMin: Int,
        activeKcal: Int?,
        startEpochMs: Long,
        endEpochMs: Long,
    ): SyncedWorkoutSession {
        val trimmedTitle = rawTitle?.trim().orEmpty()
        val isWeights = originPackage == WEIGHTS_PACKAGE ||
            trimmedTitle.startsWith("Weights ·", ignoreCase = true)
        val cleanTitle = trimmedTitle
            .removePrefix("Weights ·")
            .removePrefix("weights ·")
            .trim()
            .ifBlank {
                when (category) {
                    HcExerciseCategory.CLIMBING -> "Climbing Session"
                    HcExerciseCategory.HIIT -> "Interval Training"
                    HcExerciseCategory.STRENGTH -> if (isWeights) "Weights Session" else "Strength Training"
                    HcExerciseCategory.ENDURANCE_CARDIO -> "Cardio Session"
                    HcExerciseCategory.LIGHT_RECOVERY -> "Active Recovery"
                    HcExerciseCategory.OTHER -> "Workout"
                }
            }
        val cleanNotes = rawNotes?.trim()?.takeIf { it.isNotEmpty() }?.take(360)

        val tLower = cleanTitle.lowercase()
        val nLower = cleanNotes?.lowercase().orEmpty()

        val isFinger = tLower.contains("beastmaker") ||
            tLower.contains("hangboard") ||
            tLower.contains("motherboard") ||
            tLower.contains("finger") ||
            cleanTitle.contains("🧗") ||
            nLower.contains("2h mvc") ||
            (isWeights && durationMin in 1..18 && (nLower.contains("pulls") || nLower.contains("mvc")))

        val isClimbing = !isFinger && (
            category == HcExerciseCategory.CLIMBING ||
                tLower.contains("boulder") ||
                tLower.contains("climb") ||
                tLower.contains("kletter")
            )

        val isRecovery = !isFinger && !isClimbing && (
            tLower.startsWith("recovery") ||
                tLower.contains("zone 2") ||
                tLower.contains("active recovery") ||
                category == HcExerciseCategory.LIGHT_RECOVERY
            )

        val isHeavyLowerOrVo2 = !isFinger && !isClimbing && !isRecovery && (
            category == HcExerciseCategory.HIIT ||
                tLower.contains("lower") ||
                tLower.contains("full body") ||
                tLower.contains("posterior") ||
                tLower.contains("squat") ||
                tLower.contains("hinge") ||
                tLower.contains("glute") ||
                tLower.contains("vo2") ||
                tLower.contains("vo₂") ||
                tLower.contains("hiit") ||
                tLower.contains("force compounds")
            )

        val modality = when {
            isFinger -> WorkoutModality.FINGERBOARD
            isClimbing -> WorkoutModality.CLIMBING
            isRecovery -> WorkoutModality.RECOVERY_CARDIO
            isHeavyLowerOrVo2 -> WorkoutModality.HEAVY_LOWER_OR_VO2
            category == HcExerciseCategory.ENDURANCE_CARDIO && durationMin < 30 -> WorkoutModality.RECOVERY_CARDIO
            else -> WorkoutModality.UPPER_STRENGTH
        }

        return SyncedWorkoutSession(
            id = id,
            originPackage = originPackage,
            isFromWeights = isWeights,
            title = cleanTitle,
            highlights = cleanNotes,
            modality = modality,
            durationMin = durationMin.coerceAtLeast(1),
            activeKcal = activeKcal?.takeIf { it > 0 },
            startEpochMs = startEpochMs,
            endEpochMs = endEpochMs,
        )
    }

    fun evaluateDay(
        todaySessions: List<SyncedWorkoutSession>,
        yesterdaySessions: List<SyncedWorkoutSession> = emptyList(),
        todayMeals: List<LoggedMealTiming> = emptyList(),
        vitaminCMgToday: Double = 0.0,
        isToday: Boolean = false,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): DayTrainingLoad {
        if (todaySessions.isEmpty() && yesterdaySessions.isEmpty()) {
            return DayTrainingLoad(
                vitaminCMgToday = vitaminCMgToday,
                vitaminCCoveredForTendons = vitaminCMgToday >= TENDON_VITAMIN_C_TARGET_MG,
            )
        }

        val sorted = todaySessions.sortedBy { it.startEpochMs }
        val primary = sorted.minByOrNull { modalityPriority(it.modality) }?.modality

        val hasFullSession = sorted.any { s ->
            when (s.modality) {
                WorkoutModality.HEAVY_LOWER_OR_VO2 -> s.durationMin >= 15
                WorkoutModality.UPPER_STRENGTH -> s.durationMin >= 18
                WorkoutModality.CLIMBING -> s.durationMin >= 20
                WorkoutModality.RECOVERY_CARDIO -> s.durationMin >= 35 || (s.activeKcal ?: 0) >= 240
                WorkoutModality.FINGERBOARD -> false
            }
        }

        val trainingCarbMult = when (primary) {
            WorkoutModality.HEAVY_LOWER_OR_VO2 -> 1.22
            WorkoutModality.UPPER_STRENGTH, WorkoutModality.CLIMBING -> 1.18
            WorkoutModality.RECOVERY_CARDIO -> 1.12
            WorkoutModality.FINGERBOARD, null -> 1.18
        }

        val unscheduledRecoveryMult = if (!hasFullSession && sorted.any { it.modality == WorkoutModality.RECOVERY_CARDIO }) {
            1.08
        } else {
            1.0
        }

        val extraWater = when (primary) {
            WorkoutModality.HEAVY_LOWER_OR_VO2 -> 700
            WorkoutModality.UPPER_STRENGTH, WorkoutModality.CLIMBING -> 500
            WorkoutModality.RECOVERY_CARDIO -> 400
            WorkoutModality.FINGERBOARD -> 150
            null -> 0
        }

        val tendonToday = sorted.any {
            it.modality == WorkoutModality.FINGERBOARD || it.modality == WorkoutModality.CLIMBING
        }
        val tendonYesterday = yesterdaySessions.any {
            it.modality == WorkoutModality.FINGERBOARD || it.modality == WorkoutModality.CLIMBING
        }
        val tendonActive = tendonToday || tendonYesterday

        val postSession: SyncedWorkoutSession?
        val minsSince: Int?
        if (isToday) {
            val recentMajor = sorted
                .filter { it.modality != WorkoutModality.FINGERBOARD && it.endEpochMs in 1..nowEpochMs }
                .filter { (nowEpochMs - it.endEpochMs) <= POST_WORKOUT_WINDOW_MS }
                .maxByOrNull { it.endEpochMs }

            if (recentMajor != null) {
                val proteinSince = todayMeals
                    .filter { it.loggedAtEpochMs >= recentMajor.endEpochMs - 10 * 60_000L }
                    .sumOf { it.proteinG }
                if (proteinSince < POST_WORKOUT_MIN_PROTEIN_G) {
                    postSession = recentMajor
                    minsSince = ((nowEpochMs - recentMajor.endEpochMs) / 60_000L).toInt().coerceAtLeast(1)
                } else {
                    postSession = null
                    minsSince = null
                }
            } else {
                postSession = null
                minsSince = null
            }
        } else {
            postSession = null
            minsSince = null
        }

        return DayTrainingLoad(
            sessions = sorted,
            hasWeightsSession = sorted.any { it.isFromWeights },
            primaryModality = primary,
            autoPromoteToTrainingDay = hasFullSession,
            trainingCarbMultiplier = trainingCarbMult,
            unscheduledRecoveryCarbMultiplier = unscheduledRecoveryMult,
            extraWaterMl = extraWater,
            tendonSynthesisActive = tendonActive,
            vitaminCMgToday = vitaminCMgToday,
            vitaminCCoveredForTendons = vitaminCMgToday >= TENDON_VITAMIN_C_TARGET_MG,
            postWorkoutSession = postSession,
            minutesSincePostWorkout = minsSince,
        )
    }

    /**
     * Infers the user's recurring weekly lifting/climbing schedule & training goals from 28 days of
     * Weights / Health Connect exercise history for 1-tap profile alignment.
     */
    fun inferSchedule(workoutsByDate: Map<LocalDate, List<SyncedWorkoutSession>>): InferredWeightsSchedule? {
        val allSessions = workoutsByDate.values.flatten()
        if (allSessions.isEmpty()) return null

        val majorDates = workoutsByDate.filterValues { list ->
            list.any { it.modality != WorkoutModality.FINGERBOARD && it.modality != WorkoutModality.RECOVERY_CARDIO }
        }.keys

        val datesForMask = if (majorDates.isNotEmpty()) majorDates else workoutsByDate.filterValues { it.isNotEmpty() }.keys
        if (datesForMask.isEmpty()) return null

        val countsByDow = IntArray(7)
        for (d in datesForMask) {
            countsByDow[d.dayOfWeek.value - 1]++
        }

        val hasMultiWeekSpan = datesForMask.size >= 5
        val threshold = if (hasMultiWeekSpan) 2 else 1
        var mask = 0
        for (dow in 0..6) {
            if (countsByDow[dow] >= threshold) {
                mask = mask or (1 shl dow)
            }
        }
        // Fallback if workouts shifted across different weekdays each week: pick top N weekdays matching weekly average
        if (mask == 0) {
            val avgPerWeek = ((datesForMask.size / 4.0).roundToInt()).coerceIn(2, 5)
            countsByDow.withIndex()
                .filter { it.value > 0 }
                .sortedByDescending { it.value }
                .take(avgPerWeek)
                .forEach { mask = mask or (1 shl it.index) }
        }

        val goals = LinkedHashSet<String>()
        if (allSessions.any { it.isFromWeights && it.modality != WorkoutModality.FINGERBOARD }) {
            goals += "Strength"
            goals += "Hypertrophy"
        } else if (allSessions.any { it.modality == WorkoutModality.UPPER_STRENGTH || it.modality == WorkoutModality.HEAVY_LOWER_OR_VO2 }) {
            goals += "Strength"
        }
        if (allSessions.any { it.modality == WorkoutModality.FINGERBOARD || it.modality == WorkoutModality.CLIMBING }) {
            goals += "Climbing / Tendons"
        }
        if (allSessions.any {
                val l = it.title.lowercase()
                l.contains("vo2") || l.contains("vo₂") || l.contains("hiit") || it.modality == WorkoutModality.RECOVERY_CARDIO
            }
        ) {
            goals += "Running / Cardio"
        }

        return InferredWeightsSchedule(
            trainingDaysMask = mask,
            detectedGoals = goals.toList(),
            weightsSessionsCount = allSessions.count { it.isFromWeights },
            totalSessionsCount = allSessions.size,
        )
    }

    private fun modalityPriority(m: WorkoutModality): Int = when (m) {
        WorkoutModality.HEAVY_LOWER_OR_VO2 -> 0
        WorkoutModality.UPPER_STRENGTH -> 1
        WorkoutModality.CLIMBING -> 2
        WorkoutModality.RECOVERY_CARDIO -> 3
        WorkoutModality.FINGERBOARD -> 4
    }
}
