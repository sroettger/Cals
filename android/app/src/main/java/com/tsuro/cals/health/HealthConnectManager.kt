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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HealthConnectAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    NOT_SUPPORTED,
}

data class WeightSyncStatus(
    val availability: HealthConnectAvailability = HealthConnectAvailability.NOT_SUPPORTED,
    val anyPermissionGranted: Boolean = false,
    val weightReadGranted: Boolean = false,
    val recordsCount: Int = 0,
    val lookbackDaysUsed: Long = 0L,
    val latestWeightKg: Double? = null,
    val latestWeightEpochMs: Long? = null,
    val latestWeightDate: LocalDate? = null,
    val latestSourcePackage: String? = null,
    val latestSourceLabel: String? = null,
    val lastSyncedAtEpochMs: Long? = null,
    val errorMessage: String? = null,
)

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

    private val _weightSyncStatus = MutableStateFlow(WeightSyncStatus())
    val weightSyncStatus: StateFlow<WeightSyncStatus> = _weightSyncStatus.asStateFlow()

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

    /**
     * Ordered fallback intents to open Cals' permission page (Android 14+) or Health Connect Settings directly
     * when Android's 2-strike quota suppresses the in-app permission prompt or the user wants to check connected scale apps.
     */
    fun managePermissionsIntents(): List<Intent> {
        if (availability() == HealthConnectAvailability.UPDATE_REQUIRED) {
            return listOf(installOrOpenIntent())
        }
        val perApp = Intent(ACTION_MANAGE_HEALTH_PERMISSIONS).apply {
            putExtra(Intent.EXTRA_PACKAGE_NAME, appContext.packageName)
        }
        val general = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
        return listOf(perApp, general, installOrOpenIntent())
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

    private fun resolveSourceLabel(packageName: String?): String? {
        val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        KNOWN_SCALE_PACKAGES[pkg]?.let { return it }
        val pmLabel = runCatching {
            val info = appContext.packageManager.getApplicationInfo(pkg, 0)
            appContext.packageManager.getApplicationLabel(info).toString().trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        if (pmLabel != null) return pmLabel
        return friendlySourceLabel(pkg)
    }

    suspend fun readRecentDays(daysBack: Long = 28L): Map<LocalDate, DailyHealthSnapshot> {
        val avail = availability()
        val nowMs = System.currentTimeMillis()
        val client = clientOrNull()
        if (client == null) {
            _weightSyncStatus.value = WeightSyncStatus(
                availability = avail,
                lastSyncedAtEpochMs = nowMs,
            )
            return emptyMap()
        }
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        val hasWeightPerm = PERM_READ_WEIGHT in granted
        if (granted.isEmpty()) {
            _weightSyncStatus.value = WeightSyncStatus(
                availability = avail,
                anyPermissionGranted = false,
                weightReadGranted = false,
                lastSyncedAtEpochMs = nowMs,
            )
            return emptyMap()
        }

        val zone = ZoneId.systemDefault()
        val nowInstant = Instant.now()
        // +5 min buffer so newly synced Bluetooth scale / wearable records with minor clock skew are never missed
        val endInstant = nowInstant.plusSeconds(300)
        // Strictly < 30 * 24h from nowInstant so Health Connect never rejects reads without READ_HEALTH_DATA_HISTORY
        val safeDays = daysBack.coerceIn(1L, 29L)
        val startInstant = nowInstant.minus(Duration.ofDays(safeDays))
        val filter = TimeRangeFilter.between(startInstant, endInstant)

        val weightByDay = HashMap<LocalDate, Double>()
        if (hasWeightPerm) {
            // Try 89d first (succeeds once permissions have been held >=60d), then immediately fall back to 29d
            // (<30d Health Connect default window prior to first permission grant), then shorter windows if needed.
            val (usedDays, weightResult) = runWithLookbackFallback(WEIGHT_LOOKBACK_CANDIDATES) { lookbackDays ->
                val wStart = nowInstant.minus(Duration.ofDays(lookbackDays))
                val wFilter = TimeRangeFilter.between(wStart, endInstant)
                val collected = ArrayList<WeightRecord>()
                var token: String? = null
                var pages = 0
                do {
                    val res = client.readRecords(
                        ReadRecordsRequest(
                            recordType = WeightRecord::class,
                            timeRangeFilter = wFilter,
                            ascendingOrder = false,
                            pageToken = token,
                        )
                    )
                    collected.addAll(res.records)
                    token = res.pageToken
                    pages += 1
                } while (!token.isNullOrEmpty() && pages < 5)
                collected
            }

            weightResult.onSuccess { rawRecords ->
                val validSorted = rawRecords
                    .filter { it.weight.inKilograms in 25.0..350.0 }
                    .sortedBy { it.time }
                for (r in validSorted) {
                    val d = r.time.atZone(zone).toLocalDate()
                    weightByDay[d] = Math.round(r.weight.inKilograms * 10.0) / 10.0
                }
                val latest = validSorted.lastOrNull()
                val latestPkg = latest?.metadata?.dataOrigin?.packageName
                _weightSyncStatus.value = WeightSyncStatus(
                    availability = avail,
                    anyPermissionGranted = true,
                    weightReadGranted = true,
                    recordsCount = validSorted.size,
                    lookbackDaysUsed = usedDays,
                    latestWeightKg = latest?.let { Math.round(it.weight.inKilograms * 10.0) / 10.0 },
                    latestWeightEpochMs = latest?.time?.toEpochMilli(),
                    latestWeightDate = latest?.time?.atZone(zone)?.toLocalDate(),
                    latestSourcePackage = latestPkg,
                    latestSourceLabel = resolveSourceLabel(latestPkg),
                    lastSyncedAtEpochMs = nowMs,
                    errorMessage = null,
                )
            }.onFailure { err ->
                _weightSyncStatus.value = WeightSyncStatus(
                    availability = avail,
                    anyPermissionGranted = true,
                    weightReadGranted = true,
                    lookbackDaysUsed = usedDays,
                    lastSyncedAtEpochMs = nowMs,
                    errorMessage = err.message ?: err::class.java.simpleName,
                )
            }
        } else {
            _weightSyncStatus.value = WeightSyncStatus(
                availability = avail,
                anyPermissionGranted = true,
                weightReadGranted = false,
                lastSyncedAtEpochMs = nowMs,
            )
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
        const val ACTION_MANAGE_HEALTH_PERMISSIONS = "android.health.connect.action.MANAGE_HEALTH_PERMISSIONS"

        /**
         * Without `READ_HEALTH_DATA_HISTORY`, Android Health Connect rejects read windows starting more than
         * 30 days prior to when permission was first granted. Try 89d first (works once permissions have been
         * held >=60d), then immediately fall back to 29d (<30 * 24h from now) and shorter windows if needed.
         */
        val WEIGHT_LOOKBACK_CANDIDATES: List<Long> = listOf(89L, 29L, 14L, 7L, 2L)

        internal val KNOWN_SCALE_PACKAGES: Map<String, String> = mapOf(
            "com.withings.wiscale2" to "Withings",
            "com.garmin.android.apps.connectmobile" to "Garmin Connect",
            "com.fitbit.FitbitMobile" to "Fitbit",
            "com.sec.android.app.shealth" to "Samsung Health",
            "com.google.android.apps.fitness" to "Google Fit",
            "com.renpho.health" to "Renpho",
            "com.qingniu.renpho" to "Renpho",
            "com.eufylife.smarthome" to "EufyLife",
            "com.oceanwing.smarthome" to "EufyLife",
            "com.xiaomi.hm.health" to "Zepp",
            "com.huami.watch.hmwatchmanager" to "Zepp",
            "com.xiaomi.wearable" to "Mi Fitness",
            "com.cronometer.android.gold" to "Cronometer",
            "com.sbs.diet" to "MacroFactor",
            "com.polar.polarflow" to "Polar Flow",
            "com.oura.ring" to "Oura",
            "com.whoop.android" to "WHOOP",
            "com.qardio.android" to "Qardio",
            "com.omronhealthcare.omronconnect" to "Omron Connect",
            "com.google.android.apps.healthdata" to "Health Connect",
            "com.google.android.healthconnect.controller" to "Health Connect",
        )

        internal fun friendlySourceLabel(packageName: String?): String? {
            val pkg = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            KNOWN_SCALE_PACKAGES[pkg]?.let { return it }
            val tail = pkg.substringAfterLast('.').replace('_', ' ').trim()
            return tail.takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() } ?: pkg
        }

        internal suspend fun <T> runWithLookbackFallback(
            candidateDays: List<Long> = WEIGHT_LOOKBACK_CANDIDATES,
            block: suspend (days: Long) -> T,
        ): Pair<Long, Result<T>> {
            val windows = candidateDays.ifEmpty { listOf(29L) }
            var lastDays = windows.last()
            var lastError: Throwable? = null
            for (days in windows) {
                lastDays = days
                try {
                    return days to Result.success(block(days))
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            return lastDays to Result.failure(lastError ?: IllegalStateException("Health Connect read failed"))
        }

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
