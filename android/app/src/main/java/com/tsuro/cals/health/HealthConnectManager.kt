package com.tsuro.cals.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Volume
import com.tsuro.cals.data.local.MealEntity
import com.tsuro.cals.domain.HcExerciseCategory
import com.tsuro.cals.domain.Nutrient
import com.tsuro.cals.domain.NutrientAmounts
import com.tsuro.cals.domain.SyncedWorkoutSession
import com.tsuro.cals.domain.WorkoutIntelligence
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

enum class HealthConnectAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    NOT_SUPPORTED,
}

data class DailyHealthSnapshot(
    val date: LocalDate,
    val scaleWeightKg: Double? = null,
    val steps: Int? = null,
    val activeKcal: Double? = null,
    val sleepHours: Double? = null,
    val exerciseMinutes: Int = 0,
    val workouts: List<SyncedWorkoutSession> = emptyList(),
    val restingHrBpm: Int? = null,
    val hrvMs: Double? = null,
)

/**
 * Two-way Android Health Connect bridge:
 * - Reads weight, rich exercise sessions (including sibling `com.tsuro.weights` splits, lift highlights,
 *   Beastmaker fingerboard sessions & matched active kcal), steps, active energy, sleep, resting HR, and HRV.
 * - Writes logged meals (`NutritionRecord`, including macros + vitamins/minerals) and beverages (`HydrationRecord`)
 *   keyed deterministically by `clientRecordId = meal.id` so edits/deletes never duplicate records.
 */
class HealthConnectManager(private val appContext: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    fun availability(): HealthConnectAvailability {
        val status = runCatching {
            HealthConnectClient.getSdkStatus(appContext, PROVIDER_PACKAGE)
        }.getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)

        return when (status) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
            else -> HealthConnectAvailability.NOT_SUPPORTED
        }
    }

    fun installOrOpenIntent(): Intent {
        val marketUri = Uri.parse("market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding")
        return Intent(Intent.ACTION_VIEW, marketUri).apply {
            setPackage("com.android.vending")
            putExtra("overlay", true)
            putExtra("callerId", appContext.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun permissionContract(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()

    private fun clientOrNull(): HealthConnectClient? =
        if (availability() == HealthConnectAvailability.AVAILABLE) {
            runCatching { HealthConnectClient.getOrCreate(appContext) }.getOrNull()
        } else {
            null
        }

    suspend fun grantedPermissions(): Set<String> =
        runCatching { clientOrNull()?.permissionController?.getGrantedPermissions().orEmpty() }
            .getOrDefault(emptySet())

    suspend fun hasAnyPermission(): Boolean = grantedPermissions().isNotEmpty()

    suspend fun hasWeightReadPermission(): Boolean = PERM_READ_WEIGHT in grantedPermissions()

    suspend fun readRecentDays(daysBack: Long = 28L): Map<LocalDate, DailyHealthSnapshot> {
        val client = clientOrNull() ?: return emptyMap()
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        if (granted.isEmpty()) return emptyMap()

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startDate = today.minusDays(daysBack - 1)
        val startInstant = startDate.atStartOfDay(zone).toInstant()
        val weightStartInstant = today.minusDays(maxOf(daysBack, 90L) - 1).atStartOfDay(zone).toInstant()
        val endInstant = Instant.now()
        val filter = TimeRangeFilter.between(startInstant, endInstant)
        val weightFilter = TimeRangeFilter.between(weightStartInstant, endInstant)

        val weightByDay = HashMap<LocalDate, Double>()
        if (PERM_READ_WEIGHT in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(WeightRecord::class, timeRangeFilter = weightFilter))
                for (r in res.records.sortedBy { it.time }) {
                    val d = r.time.atZone(zone).toLocalDate()
                    weightByDay[d] = Math.round(r.weight.inKilograms * 10.0) / 10.0
                }
            }
        }

        val stepsByDay = HashMap<LocalDate, Long>()
        if (PERM_READ_STEPS in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(StepsRecord::class, timeRangeFilter = filter))
                for (r in res.records) {
                    val d = r.startTime.atZone(zone).toLocalDate()
                    stepsByDay[d] = (stepsByDay[d] ?: 0L) + r.count
                }
            }
        }

        val activeKcalByDay = HashMap<LocalDate, Double>()
        val rawActiveRecords = ArrayList<ActiveCaloriesBurnedRecord>()
        if (PERM_READ_ACTIVE_KCAL in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(ActiveCaloriesBurnedRecord::class, timeRangeFilter = filter))
                for (r in res.records) {
                    rawActiveRecords += r
                    val d = r.startTime.atZone(zone).toLocalDate()
                    activeKcalByDay[d] = (activeKcalByDay[d] ?: 0.0) + r.energy.inKilocalories
                }
            }
        }

        val exerciseMinByDay = HashMap<LocalDate, Int>()
        val workoutsByDay = HashMap<LocalDate, MutableList<SyncedWorkoutSession>>()
        if (PERM_READ_EXERCISE in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, timeRangeFilter = filter))
                val seenIds = HashSet<String>()
                for (r in res.records.sortedBy { it.startTime }) {
                    val dedupKey = r.metadata.clientRecordId?.takeIf { it.isNotBlank() } ?: r.metadata.id
                    if (dedupKey.isNotBlank() && !seenIds.add(dedupKey)) continue

                    val mins = Duration.between(r.startTime, r.endTime).toMinutes().coerceAtLeast(0L).toInt()
                    if (mins < 2) continue

                    val d = r.startTime.atZone(zone).toLocalDate()
                    exerciseMinByDay[d] = (exerciseMinByDay[d] ?: 0) + mins

                    val originPkg = r.metadata.dataOrigin.packageName
                    val matchedKcal = matchSessionActiveKcal(r, originPkg, rawActiveRecords)
                    val session = WorkoutIntelligence.classifySession(
                        id = dedupKey.ifBlank { "${originPkg}_${r.startTime.toEpochMilli()}" },
                        originPackage = originPkg,
                        rawTitle = r.title,
                        rawNotes = r.notes,
                        category = mapHcExerciseType(r.exerciseType),
                        durationMin = mins,
                        activeKcal = matchedKcal,
                        startEpochMs = r.startTime.toEpochMilli(),
                        endEpochMs = r.endTime.toEpochMilli(),
                    )
                    workoutsByDay.getOrPut(d) { ArrayList() }.add(session)
                }
            }
        }

        val sleepHoursByDay = HashMap<LocalDate, Double>()
        if (PERM_READ_SLEEP in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = filter))
                for (r in res.records) {
                    // Attribute overnight sleep to the wake-up date and subtract awake stages when recorded
                    val wakeDate = r.endTime.atZone(zone).toLocalDate()
                    val totalMin = Duration.between(r.startTime, r.endTime).toMinutes().coerceAtLeast(0L)
                    val awakeMin = r.stages
                        .filter { it.stage in AWAKE_SLEEP_STAGES }
                        .sumOf { Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0L) }
                    val asleepHrs = (totalMin - awakeMin).coerceAtLeast(0L) / 60.0
                    sleepHoursByDay[wakeDate] = Math.round(((sleepHoursByDay[wakeDate] ?: 0.0) + asleepHrs) * 10.0) / 10.0
                }
            }
        }

        val rhrByDay = HashMap<LocalDate, Int>()
        if (PERM_READ_RHR in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(RestingHeartRateRecord::class, timeRangeFilter = filter))
                for (r in res.records.sortedBy { it.time }) {
                    val d = r.time.atZone(zone).toLocalDate()
                    rhrByDay[d] = r.beatsPerMinute.toInt()
                }
            }
        }

        val hrvByDay = HashMap<LocalDate, Double>()
        if (PERM_READ_HRV in granted) {
            runCatching {
                val res = client.readRecords(ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, timeRangeFilter = filter))
                for (r in res.records.sortedBy { it.time }) {
                    val d = r.time.atZone(zone).toLocalDate()
                    hrvByDay[d] = Math.round(r.heartRateVariabilityMillis * 10.0) / 10.0
                }
            }
        }

        val allDates = (weightByDay.keys + stepsByDay.keys + activeKcalByDay.keys +
            exerciseMinByDay.keys + workoutsByDay.keys + sleepHoursByDay.keys +
            rhrByDay.keys + hrvByDay.keys).toSortedSet()

        return allDates.associateWith { d ->
            DailyHealthSnapshot(
                date = d,
                scaleWeightKg = weightByDay[d],
                steps = stepsByDay[d]?.toInt(),
                activeKcal = activeKcalByDay[d]?.let { Math.round(it).toDouble() },
                sleepHours = sleepHoursByDay[d],
                exerciseMinutes = exerciseMinByDay[d] ?: 0,
                workouts = workoutsByDay[d].orEmpty(),
                restingHrBpm = rhrByDay[d],
                hrvMs = hrvByDay[d],
            )
        }
    }

    suspend fun writeMeal(meal: MealEntity): String? {
        val client = clientOrNull() ?: return null
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(meal.loggedAtEpochMs)
        val end = start.plusSeconds(900) // 15-min meal window required by IntervalRecord
        val offset = zone.rules.getOffset(start)
        val microsMap = runCatching {
            json.decodeFromString<Map<String, Double>>(meal.microsJson)
        }.getOrDefault(emptyMap())
        val micros = NutrientAmounts.fromKeyMap(microsMap)

        var writtenNutritionId: String? = null
        if (PERM_WRITE_NUTRITION in granted && (meal.calories > 0.0 || meal.proteinG > 0.0 || meal.carbsG > 0.0 || meal.fatG > 0.0)) {
            runCatching {
                val record = NutritionRecord(
                    startTime = start,
                    startZoneOffset = offset,
                    endTime = end,
                    endZoneOffset = offset,
                    metadata = Metadata.manualEntry(
                        clientRecordId = meal.id,
                        clientRecordVersion = meal.updatedAtEpochMs,
                    ),
                    name = meal.title.take(100),
                    mealType = toHcMealType(meal.mealType),
                    energy = meal.calories.takeIf { it > 0 }?.let { Energy.kilocalories(it) },
                    protein = meal.proteinG.takeIf { it > 0 }?.let { Mass.grams(it) },
                    totalCarbohydrate = meal.carbsG.takeIf { it > 0 }?.let { Mass.grams(it) },
                    totalFat = meal.fatG.takeIf { it > 0 }?.let { Mass.grams(it) },
                    dietaryFiber = meal.fiberG.takeIf { it > 0 }?.let { Mass.grams(it) },
                    sugar = meal.sugarG.takeIf { it > 0 }?.let { Mass.grams(it) },
                    caffeine = meal.caffeineMg.takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    sodium = micros[Nutrient.SODIUM].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    potassium = micros[Nutrient.POTASSIUM].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    calcium = micros[Nutrient.CALCIUM].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    magnesium = micros[Nutrient.MAGNESIUM].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    phosphorus = micros[Nutrient.PHOSPHORUS].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    iron = micros[Nutrient.IRON].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    zinc = micros[Nutrient.ZINC].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    copper = micros[Nutrient.COPPER].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    manganese = micros[Nutrient.MANGANESE].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    selenium = micros[Nutrient.SELENIUM].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                    iodine = micros[Nutrient.IODINE].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                    vitaminA = micros[Nutrient.VIT_A].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                    thiamin = micros[Nutrient.B1].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    riboflavin = micros[Nutrient.B2].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    niacin = micros[Nutrient.B3].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    vitaminB6 = micros[Nutrient.B6].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    folate = micros[Nutrient.FOLATE].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                    vitaminB12 = micros[Nutrient.B12].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                    vitaminC = micros[Nutrient.VIT_C].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    vitaminD = micros[Nutrient.VIT_D].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                    vitaminE = micros[Nutrient.VIT_E].takeIf { it > 0 }?.let { Mass.milligrams(it) },
                    vitaminK = micros[Nutrient.VIT_K].takeIf { it > 0 }?.let { Mass.micrograms(it) },
                )
                val resp = client.insertRecords(listOf(record))
                writtenNutritionId = resp.recordIdsList.firstOrNull() ?: meal.id
            }
        }

        if (PERM_WRITE_HYDRATION in granted) {
            runCatching {
                if (meal.waterMl > 0.0) {
                    val waterRec = HydrationRecord(
                        startTime = start,
                        startZoneOffset = offset,
                        endTime = start.plusSeconds(60),
                        endZoneOffset = offset,
                        volume = Volume.milliliters(meal.waterMl),
                        metadata = Metadata.manualEntry(
                            clientRecordId = "water_${meal.id}",
                            clientRecordVersion = meal.updatedAtEpochMs,
                        ),
                    )
                    client.insertRecords(listOf(waterRec))
                } else {
                    client.deleteRecords(
                        HydrationRecord::class,
                        recordIdsList = emptyList(),
                        clientRecordIdsList = listOf("water_${meal.id}"),
                    )
                }
            }
        }
        return writtenNutritionId
    }

    suspend fun deleteMeal(mealId: String) {
        val client = clientOrNull() ?: return
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        if (PERM_WRITE_NUTRITION in granted) {
            runCatching {
                client.deleteRecords(
                    NutritionRecord::class,
                    recordIdsList = emptyList(),
                    clientRecordIdsList = listOf(mealId),
                )
            }
        }
        if (PERM_WRITE_HYDRATION in granted) {
            runCatching {
                client.deleteRecords(
                    HydrationRecord::class,
                    recordIdsList = emptyList(),
                    clientRecordIdsList = listOf("water_$mealId"),
                )
            }
        }
    }

    private fun matchSessionActiveKcal(
        session: ExerciseSessionRecord,
        originPkg: String,
        activeRecords: List<ActiveCaloriesBurnedRecord>,
    ): Int? {
        if (activeRecords.isEmpty()) return null
        val sessionClientId = session.metadata.clientRecordId
        if (!sessionClientId.isNullOrBlank()) {
            val direct = activeRecords.firstOrNull {
                it.metadata.clientRecordId == "${sessionClientId}_kcal"
            }
            if (direct != null) {
                return direct.energy.inKilocalories.roundToInt().takeIf { it > 0 }
            }
        }

        val paddedStart = session.startTime.minusSeconds(120)
        val paddedEnd = session.endTime.plusSeconds(120)
        val samePkg = activeRecords.filter { r ->
            r.metadata.dataOrigin.packageName == originPkg &&
                !r.startTime.isBefore(paddedStart) &&
                !r.endTime.isAfter(paddedEnd)
        }
        if (samePkg.isNotEmpty()) {
            return samePkg.sumOf { it.energy.inKilocalories }.roundToInt().takeIf { it > 0 }
        }

        val sessionDurSec = Duration.between(session.startTime, session.endTime).seconds.coerceAtLeast(60L)
        val boundedAny = activeRecords.filter { r ->
            val recDurSec = Duration.between(r.startTime, r.endTime).seconds
            !r.startTime.isBefore(paddedStart) &&
                !r.endTime.isAfter(paddedEnd) &&
                recDurSec <= sessionDurSec + 300L
        }
        return boundedAny.takeIf { it.isNotEmpty() }
            ?.sumOf { it.energy.inKilocalories }
            ?.roundToInt()
            ?.takeIf { it > 0 }
    }

    private fun mapHcExerciseType(exerciseType: Int): HcExerciseCategory = when (exerciseType) {
        ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING -> HcExerciseCategory.CLIMBING
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> HcExerciseCategory.HIIT
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS,
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP -> HcExerciseCategory.STRENGTH
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA,
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES,
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> HcExerciseCategory.LIGHT_RECOVERY
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL,
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING,
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL,
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING,
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> HcExerciseCategory.ENDURANCE_CARDIO
        else -> HcExerciseCategory.OTHER
    }

    private fun toHcMealType(mealType: String): Int = when (mealType.lowercase()) {
        "breakfast" -> MealType.MEAL_TYPE_BREAKFAST
        "lunch" -> MealType.MEAL_TYPE_LUNCH
        "dinner" -> MealType.MEAL_TYPE_DINNER
        "snack" -> MealType.MEAL_TYPE_SNACK
        else -> MealType.MEAL_TYPE_UNKNOWN
    }

    companion object {
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

        private val AWAKE_SLEEP_STAGES: Set<Int> = setOf(
            SleepSessionRecord.STAGE_TYPE_AWAKE,
            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED,
        )

        val PERM_READ_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)
        val PERM_READ_EXERCISE = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        val PERM_READ_STEPS = HealthPermission.getReadPermission(StepsRecord::class)
        val PERM_READ_ACTIVE_KCAL = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
        val PERM_READ_SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
        val PERM_READ_RHR = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        val PERM_READ_HRV = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        val PERM_WRITE_NUTRITION = HealthPermission.getWritePermission(NutritionRecord::class)
        val PERM_WRITE_HYDRATION = HealthPermission.getWritePermission(HydrationRecord::class)

        val ALL_PERMISSIONS: Set<String> = setOf(
            PERM_READ_WEIGHT,
            PERM_READ_EXERCISE,
            PERM_READ_STEPS,
            PERM_READ_ACTIVE_KCAL,
            PERM_READ_SLEEP,
            PERM_READ_RHR,
            PERM_READ_HRV,
            PERM_WRITE_NUTRITION,
            PERM_WRITE_HYDRATION,
        )
    }
}
