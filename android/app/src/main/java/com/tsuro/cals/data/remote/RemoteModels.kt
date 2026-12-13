package com.tsuro.cals.data.remote

import com.tsuro.cals.domain.DrinkInfo
import com.tsuro.cals.domain.MealChip
import com.tsuro.cals.domain.MealItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

@Serializable
data class AuthUserDto(
    val id: String,
    val email: String? = null,
)

@Serializable
data class AuthTokenResponseDto(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 3600L,
    val user: AuthUserDto? = null,
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
    val msg: String? = null,
)

@Serializable
data class UserProfileDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String? = null,
    val sex: String = "male",
    @SerialName("birth_year") val birthYear: Int? = null,
    @SerialName("height_cm") val heightCm: Double? = null,
    @SerialName("start_weight_kg") val startWeightKg: Double? = null,
    @SerialName("physique_mode") val physiqueMode: String = "maintain",
    @SerialName("weekly_rate_pct") val weeklyRatePct: Double = 0.5,
    @SerialName("training_goals") val trainingGoals: List<String> = emptyList(),
    @SerialName("training_days_mask") val trainingDaysMask: Int = 21,
    @SerialName("is_deload_week") val isDeloadWeek: Boolean = false,
    @SerialName("custom_goals") val customGoals: List<String> = emptyList(),
    @SerialName("supplement_stack") val supplementStack: List<String> = emptyList(),
    @SerialName("evening_reminder_enabled") val eveningReminderEnabled: Boolean = false,
    @SerialName("adaptive_tdee_kcal") val adaptiveTdeeKcal: Double? = null,
    @SerialName("updated_at") val updatedAt: String = "1970-01-01T00:00:00Z",
)

@Serializable
data class MealLogDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("logged_at") val loggedAt: String,
    @SerialName("meal_type") val mealType: String? = "snack",
    val title: String? = "Meal",
    @SerialName("portion_multiplier") val portionMultiplier: Double = 1.0,
    val calories: Double? = 0.0,
    @SerialName("protein_g") val proteinG: Double? = 0.0,
    @SerialName("carbs_g") val carbsG: Double? = 0.0,
    @SerialName("fat_g") val fatG: Double? = 0.0,
    @SerialName("fiber_g") val fiberG: Double? = 0.0,
    @SerialName("soluble_fiber_g") val solubleFiberG: Double? = 0.0,
    @SerialName("sugar_g") val sugarG: Double? = 0.0,
    @SerialName("water_ml") val waterMl: Double? = 0.0,
    @SerialName("caffeine_mg") val caffeineMg: Double? = 0.0,
    @SerialName("items_json") val itemsJson: JsonElement = JsonArray(emptyList()),
    @SerialName("micros_json") val microsJson: Map<String, Double> = emptyMap(),
    @SerialName("coach_note") val coachNote: String? = null,
    val source: String? = "text",
    @SerialName("health_connect_id") val healthConnectId: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String = "1970-01-01T00:00:00Z",
)

@Serializable
data class DailyCheckinDto(
    @SerialName("user_id") val userId: String,
    @SerialName("date_key") val dateKey: String,
    @SerialName("hydration_status") val hydrationStatus: String? = null,
    @SerialName("scale_weight_kg") val scaleWeightKg: Double? = null,
    @SerialName("active_kcal") val activeKcal: Double? = null,
    val steps: Int? = null,
    @SerialName("sleep_hours") val sleepHours: Double? = null,
    @SerialName("is_training_day_override") val isTrainingDayOverride: Boolean? = null,
    @SerialName("updated_at") val updatedAt: String = "1970-01-01T00:00:00Z",
)

@Serializable
data class FavoriteMealDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    val title: String? = "Meal",
    @SerialName("payload_json") val payloadJson: JsonElement,
    @SerialName("use_count") val useCount: Int = 0,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String = "1970-01-01T00:00:00Z",
)

// ---- Edge Function Contracts -------------------------------------------------------------------

@Serializable
data class RemainingBudgetDto(
    val kcal: Int,
    @SerialName("protein_g") val proteinG: Int,
    @SerialName("carbs_g") val carbsG: Int,
    @SerialName("fat_g") val fatG: Int,
    @SerialName("fiber_g") val fiberG: Int,
)

@Serializable
data class MicroGapDto(
    val nutrient: String,
    @SerialName("pct_of_target") val pctOfTarget: Int,
)

@Serializable
data class CoachContextDto(
    @SerialName("physique_mode") val physiqueMode: String,
    @SerialName("training_goals") val trainingGoals: List<String> = emptyList(),
    @SerialName("is_training_day") val isTrainingDay: Boolean = false,
    @SerialName("is_deload_week") val isDeloadWeek: Boolean = false,
    val remaining: RemainingBudgetDto,
    @SerialName("custom_goals") val customGoals: List<String> = emptyList(),
    @SerialName("micro_gaps") val microGaps: List<MicroGapDto> = emptyList(),
    @SerialName("recent_meals") val recentMeals: List<String> = emptyList(),
    val supplements: List<String> = emptyList(),
    @SerialName("today_workouts") val todayWorkouts: List<String> = emptyList(),
    @SerialName("post_workout_recovery_needed") val postWorkoutRecoveryNeeded: Boolean = false,
    @SerialName("tendon_recovery_focus") val tendonRecoveryFocus: Boolean = false,
    @SerialName("recovery_biometrics") val recoveryBiometrics: String? = null,
)

@Serializable
data class RefineDraftDto(
    val title: String,
    @SerialName("meal_type") val mealType: String? = null,
    val items: List<MealItem> = emptyList(),
    val drink: DrinkInfo = DrinkInfo(),
)

@Serializable
data class AnalyzeMealRequestDto(
    /** "photo" | "label" | "text" | "refine" */
    val mode: String,
    @SerialName("image_base64") val imageBase64: String? = null,
    @SerialName("images_base64") val imagesBase64: List<String>? = null,
    val text: String? = null,
    @SerialName("meal_type") val mealType: String? = null,
    @SerialName("local_time") val localTime: String,
    @SerialName("current_draft") val currentDraft: RefineDraftDto? = null,
    val context: CoachContextDto,
    @SerialName("catalog_keys") val catalogKeys: List<String>,
)

@Serializable
data class AnalyzeMealResponseDto(
    val title: String = "Meal",
    @SerialName("meal_type") val mealType: String = "snack",
    val confidence: Double = 0.5,
    val items: List<MealItem> = emptyList(),
    val chips: List<MealChip> = emptyList(),
    val drink: DrinkInfo = DrinkInfo(),
    @SerialName("coach_note") val coachNote: String = "",
)

@Serializable
data class CoachAdviseRequestDto(
    /** "gap" | "fridge" | "menu" | "ask" */
    val mode: String,
    @SerialName("image_base64") val imageBase64: String? = null,
    @SerialName("images_base64") val imagesBase64: List<String>? = null,
    val question: String? = null,
    @SerialName("local_time") val localTime: String,
    val context: CoachContextDto,
)

@Serializable
data class CoachOptionDto(
    val title: String = "",
    val description: String = "",
    val kcal: Int = 0,
    @SerialName("protein_g") val proteinG: Int = 0,
    @SerialName("carbs_g") val carbsG: Int = 0,
    @SerialName("fat_g") val fatG: Int = 0,
    @SerialName("fiber_g") val fiberG: Int = 0,
    val why: String = "",
)

@Serializable
data class GroceryPickDto(
    val ingredient: String = "",
    val reason: String = "",
)

@Serializable
data class CoachAdviseResponseDto(
    val headline: String = "",
    val options: List<CoachOptionDto> = emptyList(),
    @SerialName("grocery_picks") val groceryPicks: List<GroceryPickDto> = emptyList(),
    @SerialName("safety_note") val safetyNote: String? = null,
)

@Serializable
data class EdgeErrorDto(
    val error: String? = null,
    val message: String? = null,
)
