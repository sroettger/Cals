package com.tsuro.cals.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WorkoutIntelligenceTest {

    @Test
    fun classifiesWeightsSplitsFingerboardAndClimbingAccurately() {
        val lower = WorkoutIntelligence.classifySession(
            id = "sess_1",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · Lower, Posterior & Shoulders",
            rawNotes = "Leg Press: 3×8 @ 160kg · Hip Thrust: 3×10 @ 110kg",
            category = HcExerciseCategory.STRENGTH,
            durationMin = 44,
            activeKcal = 285,
            startEpochMs = 1_000_000L,
            endEpochMs = 3_640_000L,
        )
        assertTrue(lower.isFromWeights)
        assertEquals("Lower, Posterior & Shoulders", lower.title)
        assertEquals(WorkoutModality.HEAVY_LOWER_OR_VO2, lower.modality)
        assertEquals("LOWER · POSTERIOR", lower.modalityBadge())
        assertTrue(lower.formatForCoachPrompt().contains("285 kcal"))

        val vo2 = WorkoutIntelligence.classifySession(
            id = "sess_2",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · Force Compounds & VO₂max",
            rawNotes = "Pull-Up: 3×8 · 4×3m VO₂max",
            category = HcExerciseCategory.HIIT,
            durationMin = 48,
            activeKcal = 390,
            startEpochMs = 1_000_000L,
            endEpochMs = 3_880_000L,
        )
        assertEquals(WorkoutModality.HEAVY_LOWER_OR_VO2, vo2.modality)
        assertEquals("COMPOUNDS · VO₂MAX", vo2.modalityBadge())

        val upper = WorkoutIntelligence.classifySession(
            id = "sess_3",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · Upper Pull, Push & Core",
            rawNotes = "Lat Pulldown: 3×10 @ 63kg",
            category = HcExerciseCategory.STRENGTH,
            durationMin = 42,
            activeKcal = 250,
            startEpochMs = 1_000_000L,
            endEpochMs = 3_520_000L,
        )
        assertEquals(WorkoutModality.UPPER_STRENGTH, upper.modality)
        assertEquals("UPPER · PULL/PUSH", upper.modalityBadge())

        val finger = WorkoutIntelligence.classifySession(
            id = "hb_1",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · 🧗 Max 1-Arm · Beastmaker 2000",
            rawNotes = "Max 1-Arm: 6 pulls · 2H MVC 81 kg",
            category = HcExerciseCategory.STRENGTH,
            durationMin = 8,
            activeKcal = 25,
            startEpochMs = 1_000_000L,
            endEpochMs = 1_480_000L,
        )
        assertEquals(WorkoutModality.FINGERBOARD, finger.modality)
        assertEquals("BEASTMAKER · FINGERS", finger.modalityBadge())

        val recovery = WorkoutIntelligence.classifySession(
            id = "rec_1",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · Recovery · Cardio & Core",
            rawNotes = null,
            category = HcExerciseCategory.ENDURANCE_CARDIO,
            durationMin = 28,
            activeKcal = 175,
            startEpochMs = 1_000_000L,
            endEpochMs = 2_680_000L,
        )
        assertEquals(WorkoutModality.RECOVERY_CARDIO, recovery.modality)
    }

    @Test
    fun beastmakerOnRestDayTriggersTendonCueWithoutInflatingFullDayTrainingCarbs() {
        val restTuesday = LocalDate.of(2026, 12, 8) // Tuesday; mask 21 = Mon/Wed/Fri
        val profile = TdeeProfileInput(
            sex = "male",
            birthYear = 1992,
            heightCm = 178.0,
            startWeightKg = 70.0,
            physiqueMode = "maintain",
            trainingDaysMask = 21,
        )
        val finger = WorkoutIntelligence.classifySession(
            id = "hb_1",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · 🧗 Submax Daily · Beastmaker 2000",
            rawNotes = "Submax Daily: 6 pulls · 2H MVC 78.5 kg",
            category = HcExerciseCategory.STRENGTH,
            durationMin = 7,
            activeKcal = 20,
            startEpochMs = 1_000_000L,
            endEpochMs = 1_420_000L,
        )

        val loadLowVitC = WorkoutIntelligence.evaluateDay(
            todaySessions = listOf(finger),
            vitaminCMgToday = 18.0,
            isToday = true,
            nowEpochMs = 2_000_000L,
        )
        assertFalse("Fingerboard-only session should not promote rest day to full carb surplus", loadLowVitC.autoPromoteToTrainingDay)
        assertTrue(loadLowVitC.tendonSynthesisActive)
        assertFalse(loadLowVitC.vitaminCCoveredForTendons)

        val pureRestTargets = AdaptiveTdeeEngine.compute(profile, emptyList(), restTuesday)
        val fingerRestTargets = AdaptiveTdeeEngine.compute(profile, emptyList(), restTuesday, trainingLoad = loadLowVitC)
        assertFalse(fingerRestTargets.isTrainingDay)
        assertEquals(pureRestTargets.carbsG, fingerRestTargets.carbsG)

        val loadHighVitC = WorkoutIntelligence.evaluateDay(
            todaySessions = listOf(finger),
            vitaminCMgToday = 65.0,
            isToday = true,
            nowEpochMs = 2_000_000L,
        )
        assertTrue(loadHighVitC.vitaminCCoveredForTendons)
    }

    @Test
    fun heavyLowerBoostsCarbsAndHydrationAndTracksPostWorkoutRecoveryWindow() {
        val wednesday = LocalDate.of(2026, 12, 9) // Scheduled training day in mask 21
        val profile = TdeeProfileInput(
            sex = "male",
            birthYear = 1992,
            heightCm = 178.0,
            startWeightKg = 70.0,
            physiqueMode = "maintain",
            trainingDaysMask = 21,
        )

        val endMs = 1_700_000_000_000L
        val lower = WorkoutIntelligence.classifySession(
            id = "sess_low",
            originPackage = WEIGHTS_PACKAGE,
            rawTitle = "Weights · Lower, Posterior & Shoulders",
            rawNotes = "Leg Press: 3×8 @ 160kg",
            category = HcExerciseCategory.STRENGTH,
            durationMin = 45,
            activeKcal = 300,
            startEpochMs = endMs - 45 * 60_000L,
            endEpochMs = endMs,
        )

        val loadBeforeMeal = WorkoutIntelligence.evaluateDay(
            todaySessions = listOf(lower),
            todayMeals = emptyList(),
            isToday = true,
            nowEpochMs = endMs + 40 * 60_000L, // 40 min post-workout
        )
        assertNotNull(loadBeforeMeal.postWorkoutSession)
        assertEquals(40, loadBeforeMeal.minutesSincePostWorkout)

        // Logging a 38g protein post-workout meal closes the post-workout alert
        val loadAfterMeal = WorkoutIntelligence.evaluateDay(
            todaySessions = listOf(lower),
            todayMeals = listOf(LoggedMealTiming(loggedAtEpochMs = endMs + 25 * 60_000L, proteinG = 38.0, carbsG = 65.0)),
            isToday = true,
            nowEpochMs = endMs + 40 * 60_000L,
        )
        assertNull(loadAfterMeal.postWorkoutSession)

        val standardTrainingTargets = AdaptiveTdeeEngine.compute(profile, emptyList(), wednesday)
        val heavyLowerTargets = AdaptiveTdeeEngine.compute(profile, emptyList(), wednesday, trainingLoad = loadBeforeMeal)
        assertTrue("Heavy lower/VO2 session should boost carbs higher than generic +18%", heavyLowerTargets.carbsG > standardTrainingTargets.carbsG)
        assertTrue("Heavy lower/VO2 session should add +700ml hydration vs +500ml default", heavyLowerTargets.waterMl >= standardTrainingTargets.waterMl + 200)
    }

    @Test
    fun inferScheduleReconstructsRecurringWeightsWeekdaysAndGoals() {
        val baseMon = LocalDate.of(2026, 11, 23) // Monday
        val workoutsByDate = linkedMapOf<LocalDate, List<SyncedWorkoutSession>>()
        // 3 weeks of Mon / Wed / Fri Weights workouts + Beastmaker finger sessions
        for (wk in 0..2) {
            val mon = baseMon.plusWeeks(wk.toLong())
            val wed = mon.plusDays(2)
            val fri = mon.plusDays(4)
            workoutsByDate[mon] = listOf(
                WorkoutIntelligence.classifySession("m$wk", WEIGHTS_PACKAGE, "Weights · Upper Pull, Push & Core", null, HcExerciseCategory.STRENGTH, 42, 240, 1L, 2L)
            )
            workoutsByDate[wed] = listOf(
                WorkoutIntelligence.classifySession("w$wk", WEIGHTS_PACKAGE, "Weights · Lower, Posterior & Shoulders", null, HcExerciseCategory.STRENGTH, 45, 290, 1L, 2L)
            )
            workoutsByDate[fri] = listOf(
                WorkoutIntelligence.classifySession("f$wk", WEIGHTS_PACKAGE, "Weights · Force Compounds & VO₂max", null, HcExerciseCategory.HIIT, 46, 360, 1L, 2L),
                WorkoutIntelligence.classifySession("hb$wk", WEIGHTS_PACKAGE, "Weights · 🧗 Max 1-Arm · Beastmaker 2000", null, HcExerciseCategory.STRENGTH, 8, 25, 3L, 4L),
            )
        }

        val inferred = WorkoutIntelligence.inferSchedule(workoutsByDate)
        assertNotNull(inferred)
        // Mon (1) + Wed (4) + Fri (16) = 21
        assertEquals(21, inferred!!.trainingDaysMask)
        assertTrue("Strength" in inferred.detectedGoals)
        assertTrue("Hypertrophy" in inferred.detectedGoals)
        assertTrue("Climbing / Tendons" in inferred.detectedGoals)
        assertTrue("Running / Cardio" in inferred.detectedGoals)
        assertEquals(12, inferred.weightsSessionsCount)
    }
}
