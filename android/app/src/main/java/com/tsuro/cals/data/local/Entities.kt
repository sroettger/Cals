package com.tsuro.cals.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "user_profiles")
data class ProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String = "",
    val sex: String = "male",
    val birthYear: Int = 1992,
    val heightCm: Double = 175.0,
    val startWeightKg: Double = 75.0,
    /** "cut" | "maintain" | "lean_gain" */
    val physiqueMode: String = "maintain",
    val weeklyRatePct: Double = 0.5,
    /** JSON string array of training focus tags, e.g. ["hypertrophy","strength"] */
    val trainingGoalsJson: String = "[]",
    /** Bitmask Mon=1 .. Sun=64; 42 = Tue/Thu/Sat, 21 = Mon/Wed/Fri */
    val trainingDaysMask: Int = 21,
    val isDeloadWeek: Boolean = false,
    /** JSON string array of free-text custom bio-feedback / personal goals */
    val customGoalsJson: String = "[]",
    /** JSON string array of supplement IDs */
    val supplementStackJson: String = "[]",
    val eveningReminderEnabled: Boolean = false,
    val adaptiveTdeeKcal: Double? = null,
    val onboardingCompleted: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
    val dirty: Boolean = false,
    val mutationSeq: Long = 0L,
)

@Entity(
    tableName = "meal_logs",
    indices = [
        Index(value = ["userId", "loggedAtEpochMs"]),
        Index(value = ["userId", "dirty"]),
    ],
)
data class MealEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val loggedAtEpochMs: Long,
    /** Local calendar date YYYY-MM-DD at capture time for fast day-deck queries. */
    val dateKey: String,
    val mealType: String = "snack",
    val title: String = "Meal",
    val portionMultiplier: Double = 1.0,
    val calories: Double = 0.0,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val fiberG: Double = 0.0,
    val solubleFiberG: Double = 0.0,
    val sugarG: Double = 0.0,
    val waterMl: Double = 0.0,
    val caffeineMg: Double = 0.0,
    /** Serialized MealDraft JSON so meals can be re-opened and re-edited seamlessly. */
    val itemsJson: String = "{}",
    /** Sparse map of non-macro nutrient amounts keyed by Nutrient.csvKey. */
    val microsJson: String = "{}",
    val coachNote: String? = null,
    /** "photo" | "label" | "text" | "favorite" */
    val source: String = "text",
    val healthConnectId: String? = null,
    val deletedAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long = 0L,
    val dirty: Boolean = false,
    val mutationSeq: Long = 0L,
)

@Entity(
    tableName = "daily_checkins",
    primaryKeys = ["userId", "dateKey"],
    indices = [Index(value = ["userId", "dirty"])],
)
data class DailyCheckinEntity(
    val userId: String,
    /** YYYY-MM-DD */
    val dateKey: String,
    /** "low" | "enough" | "plenty" | null */
    val hydrationStatus: String? = null,
    val scaleWeightKg: Double? = null,
    val activeKcal: Double? = null,
    val steps: Int? = null,
    val sleepHours: Double? = null,
    val isTrainingDayOverride: Boolean? = null,
    // Local-only Health Connect telemetry (never persisted to Supabase)
    val exerciseMinutes: Int = 0,
    val workoutsJson: String = "[]",
    val restingHrBpm: Int? = null,
    val hrvMs: Double? = null,
    val updatedAtEpochMs: Long = 0L,
    val dirty: Boolean = false,
    val mutationSeq: Long = 0L,
)

@Entity(
    tableName = "favorite_meals",
    indices = [Index(value = ["userId", "dirty"])],
)
data class FavoriteMealEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    /** Serialized MealDraft JSON */
    val payloadJson: String,
    val useCount: Int = 0,
    val deletedAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long = 0L,
    val dirty: Boolean = false,
    val mutationSeq: Long = 0L,
)
