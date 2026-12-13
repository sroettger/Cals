package com.tsuro.cals.data

import android.content.Context
import com.tsuro.cals.data.local.CalsDao
import com.tsuro.cals.data.local.DailyCheckinEntity
import com.tsuro.cals.data.local.FavoriteMealEntity
import com.tsuro.cals.data.local.MealEntity
import com.tsuro.cals.data.local.ProfileEntity
import com.tsuro.cals.data.remote.AnalyzeMealRequestDto
import com.tsuro.cals.data.remote.CoachAdviseRequestDto
import com.tsuro.cals.data.remote.CoachAdviseResponseDto
import com.tsuro.cals.data.remote.CoachContextDto
import com.tsuro.cals.data.remote.DailyCheckinDto
import com.tsuro.cals.data.remote.FavoriteMealDto
import com.tsuro.cals.data.remote.MealLogDto
import com.tsuro.cals.data.remote.SessionStore
import com.tsuro.cals.data.remote.SupabaseClient
import com.tsuro.cals.data.remote.TimestampUtil
import com.tsuro.cals.data.remote.UserProfileDto
import com.tsuro.cals.domain.MealDraft
import com.tsuro.cals.domain.MealItem
import com.tsuro.cals.domain.MealMath
import com.tsuro.cals.domain.Nutrient
import com.tsuro.cals.domain.NutrientAmounts
import com.tsuro.cals.domain.UsdaNutrientCatalog
import com.tsuro.cals.health.HealthConnectManager
import com.tsuro.cals.notifications.HydrationReminderScheduler
import com.tsuro.cals.sync.OutboxSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

class CalsRepository(
    private val appContext: Context?,
    private val dao: CalsDao,
    val supabase: SupabaseClient,
    val sessionStore: SessionStore,
    val thumbnailStore: LocalThumbnailStore?,
    val healthConnect: HealthConnectManager?,
    val catalog: UsdaNutrientCatalog,
) {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val mutationCounter = AtomicLong(System.currentTimeMillis())

    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    private fun nextSeq(): Long = mutationCounter.incrementAndGet()

    // ---- Reactive Room Flows -------------------------------------------------------------------

    fun observeProfile(userId: String): Flow<ProfileEntity?> = dao.observeProfile(userId)

    suspend fun getProfileOnce(userId: String): ProfileEntity? = dao.getProfile(userId)

    suspend fun getCheckinOnce(userId: String, dateKey: String): DailyCheckinEntity? =
        dao.getCheckin(userId, dateKey)

    fun observeMealsForDate(userId: String, date: LocalDate): Flow<List<MealEntity>> =
        dao.observeMealsForDate(userId, date.toString())

    fun observeMealsInRange(userId: String, start: LocalDate, end: LocalDate): Flow<List<MealEntity>> =
        dao.observeMealsInRange(userId, start.toString(), end.toString())

    fun observeCheckin(userId: String, date: LocalDate): Flow<DailyCheckinEntity?> =
        dao.observeCheckin(userId, date.toString())

    fun observeCheckinsInRange(userId: String, start: LocalDate, end: LocalDate): Flow<List<DailyCheckinEntity>> =
        dao.observeCheckinsInRange(userId, start.toString(), end.toString())

    fun observeFavorites(userId: String): Flow<List<FavoriteMealEntity>> =
        dao.observeFavorites(userId)

    // ---- JSON helpers --------------------------------------------------------------------------

    fun decodeStringList(rawJson: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(rawJson) }.getOrDefault(emptyList())

    fun encodeStringList(values: List<String>): String =
        json.encodeToString(values.map { it.trim() }.filter { it.isNotEmpty() }.distinct())

    fun decodeWorkouts(rawJson: String?): List<com.tsuro.cals.domain.SyncedWorkoutSession> =
        if (rawJson.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<com.tsuro.cals.domain.SyncedWorkoutSession>>(rawJson) }
                .getOrDefault(emptyList())
        }

    fun encodeWorkouts(sessions: List<com.tsuro.cals.domain.SyncedWorkoutSession>): String =
        if (sessions.isEmpty()) "[]" else json.encodeToString(sessions)

    fun decodeMealDraft(meal: MealEntity): MealDraft {
        val parsed = runCatching { json.parseToJsonElement(meal.itemsJson) }.getOrNull()
        return when (parsed) {
            is JsonObject -> runCatching {
                json.decodeFromJsonElement(MealDraft.serializer(), parsed)
            }.getOrDefault(fallbackDraftFromEntity(meal, emptyList()))
            is JsonArray -> {
                val items = runCatching {
                    json.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(MealItem.serializer()), parsed)
                }.getOrDefault(emptyList())
                fallbackDraftFromEntity(meal, items)
            }
            else -> fallbackDraftFromEntity(meal, emptyList())
        }
    }

    private fun fallbackDraftFromEntity(meal: MealEntity, items: List<MealItem>): MealDraft =
        MealDraft(
            title = meal.title,
            mealType = meal.mealType,
            items = items,
            portionPct = (meal.portionMultiplier * 100.0).toInt().coerceIn(10, 200),
            coachNote = meal.coachNote,
            source = meal.source,
        )

    fun decodeMealNutrients(meal: MealEntity): NutrientAmounts {
        val microsMap = runCatching {
            json.decodeFromString<Map<String, Double>>(meal.microsJson)
        }.getOrDefault(emptyMap())
        return NutrientAmounts.fromKeyMap(microsMap)
            .with(Nutrient.KCAL, meal.calories)
            .with(Nutrient.PROTEIN, meal.proteinG)
            .with(Nutrient.CARBS, meal.carbsG)
            .with(Nutrient.FAT, meal.fatG)
            .with(Nutrient.FIBER, meal.fiberG)
            .with(Nutrient.SOLUBLE_FIBER, meal.solubleFiberG)
            .with(Nutrient.SUGAR, meal.sugarG)
            .with(Nutrient.WATER, meal.waterMl)
            .with(Nutrient.CAFFEINE, meal.caffeineMg)
    }

    fun decodeFavoriteDraft(fav: FavoriteMealEntity): MealDraft =
        runCatching { json.decodeFromString<MealDraft>(fav.payloadJson) }
            .getOrDefault(MealDraft(title = fav.title, source = "favorite"))

    // ---- Local Mutations + Outbox --------------------------------------------------------------

    suspend fun updateProfile(transform: (ProfileEntity) -> ProfileEntity) {
        val uid = sessionStore.session.value?.userId ?: return
        val now = System.currentTimeMillis()
        val current = dao.getProfile(uid) ?: ProfileEntity(userId = uid)
        val next = transform(current).copy(
            userId = uid,
            updatedAtEpochMs = now,
            dirty = true,
            mutationSeq = nextSeq(),
        )
        dao.upsertProfile(next)
        if (appContext != null) {
            HydrationReminderScheduler.syncSchedule(appContext, next.eveningReminderEnabled)
        }
        triggerSync()
    }

    suspend fun saveMeal(
        existingId: String?,
        date: LocalDate,
        draft: MealDraft,
        pendingThumbWebp: ByteArray? = null,
    ): MealEntity? {
        val uid = sessionStore.session.value?.userId ?: return null
        val now = System.currentTimeMillis()
        val mealId = existingId ?: UUID.randomUUID().toString()
        val existing = existingId?.let { dao.getMealById(it) }

        val zone = ZoneId.systemDefault()
        val loggedAtMs = when {
            existing != null -> existing.loggedAtEpochMs
            date == LocalDate.now(zone) -> now
            else -> date.atTime(12, 30).atZone(zone).toInstant().toEpochMilli()
        }

        val resolvedItems = MealMath.resolveCatalogKeys(draft.items, catalog)
        val cleanDraft = draft.copy(items = resolvedItems)
        val totals = MealMath.totals(cleanDraft, catalog)

        if (pendingThumbWebp != null && pendingThumbWebp.isNotEmpty()) {
            thumbnailStore?.saveThumbnail(mealId, pendingThumbWebp)
        }

        val entity = MealEntity(
            id = mealId,
            userId = uid,
            loggedAtEpochMs = loggedAtMs,
            dateKey = date.toString(),
            mealType = cleanDraft.mealType,
            title = cleanDraft.title.ifBlank { "Meal" },
            portionMultiplier = (cleanDraft.portionPct.coerceIn(0, 200) / 100.0),
            calories = round1(totals[Nutrient.KCAL]),
            proteinG = round1(totals[Nutrient.PROTEIN]),
            carbsG = round1(totals[Nutrient.CARBS]),
            fatG = round1(totals[Nutrient.FAT]),
            fiberG = round1(totals[Nutrient.FIBER]),
            solubleFiberG = round1(totals[Nutrient.SOLUBLE_FIBER]),
            sugarG = round1(totals[Nutrient.SUGAR]),
            waterMl = round1(totals[Nutrient.WATER]),
            caffeineMg = round1(totals[Nutrient.CAFFEINE]),
            itemsJson = json.encodeToString(cleanDraft),
            microsJson = json.encodeToString(totals.toKeyMap(includeMacros = false)),
            coachNote = cleanDraft.coachNote,
            source = cleanDraft.source,
            healthConnectId = existing?.healthConnectId,
            deletedAtEpochMs = null,
            updatedAtEpochMs = now,
            dirty = true,
            mutationSeq = nextSeq(),
        )
        dao.upsertMeal(entity)

        bgScope.launch {
            val hcId = healthConnect?.writeMeal(entity)
            if (hcId != null && hcId != entity.healthConnectId) {
                val latest = dao.getMealById(mealId)
                if (latest != null && latest.deletedAtEpochMs == null) {
                    dao.upsertMeal(latest.copy(healthConnectId = hcId))
                }
            }
            syncWithCloud()
        }
        enqueueWorker()
        return entity
    }

    suspend fun deleteMeal(mealId: String) {
        val existing = dao.getMealById(mealId) ?: return
        val now = System.currentTimeMillis()
        dao.upsertMeal(
            existing.copy(
                deletedAtEpochMs = now,
                updatedAtEpochMs = now,
                dirty = true,
                mutationSeq = nextSeq(),
            )
        )
        thumbnailStore?.deleteThumbnail(mealId)
        bgScope.launch {
            healthConnect?.deleteMeal(mealId)
            syncWithCloud()
        }
        enqueueWorker()
    }

    /**
     * Creates a new Favorite or updates an existing active Favorite in place (matched by [existingFavoriteId]
     * or case-insensitive title) so re-favoriting or editing never creates duplicates.
     *
     * @return true if an existing favorite was updated, false if a new favorite was created.
     */
    suspend fun saveOrUpdateFavorite(draft: MealDraft, existingFavoriteId: String? = null): Boolean {
        val uid = sessionStore.session.value?.userId ?: return false
        val now = System.currentTimeMillis()
        val cleanTitle = draft.title.trim().ifBlank { "Favorite meal" }
        val resolved = draft.copy(
            title = cleanTitle,
            items = MealMath.resolveCatalogKeys(draft.items, catalog),
            source = "favorite",
        )
        val matched = existingFavoriteId
            ?.let { dao.getFavoriteById(it) }
            ?.takeIf { it.deletedAtEpochMs == null }
            ?: dao.getActiveFavorites(uid).firstOrNull {
                it.title.trim().equals(cleanTitle, ignoreCase = true)
            }

        val fav = if (matched != null) {
            matched.copy(
                title = cleanTitle,
                payloadJson = json.encodeToString(resolved),
                deletedAtEpochMs = null,
                updatedAtEpochMs = now,
                dirty = true,
                mutationSeq = nextSeq(),
            )
        } else {
            FavoriteMealEntity(
                id = UUID.randomUUID().toString(),
                userId = uid,
                title = cleanTitle,
                payloadJson = json.encodeToString(resolved),
                useCount = 1,
                deletedAtEpochMs = null,
                updatedAtEpochMs = now,
                dirty = true,
                mutationSeq = nextSeq(),
            )
        }
        dao.upsertFavorite(fav)
        triggerSync()
        return matched != null
    }

    suspend fun saveFavorite(draft: MealDraft) {
        saveOrUpdateFavorite(draft, existingFavoriteId = null)
    }

    suspend fun markFavoriteUsed(favId: String) {
        val existing = dao.getFavoriteById(favId) ?: return
        val now = System.currentTimeMillis()
        dao.upsertFavorite(
            existing.copy(
                useCount = existing.useCount + 1,
                updatedAtEpochMs = now,
                dirty = true,
                mutationSeq = nextSeq(),
            )
        )
        triggerSync()
    }

    suspend fun deleteFavorite(favId: String) {
        val existing = dao.getFavoriteById(favId) ?: return
        val now = System.currentTimeMillis()
        dao.upsertFavorite(
            existing.copy(
                deletedAtEpochMs = now,
                updatedAtEpochMs = now,
                dirty = true,
                mutationSeq = nextSeq(),
            )
        )
        triggerSync()
    }

    suspend fun setHydrationStatus(date: LocalDate, status: String?) {
        mutateCheckin(date) { it.copy(hydrationStatus = status) }
    }

    suspend fun setManualWeight(date: LocalDate, weightKg: Double) {
        val clean = Math.round(weightKg.coerceIn(30.0, 300.0) * 10.0) / 10.0
        mutateCheckin(date) { it.copy(scaleWeightKg = clean) }
    }

    suspend fun setTrainingDayOverride(date: LocalDate, isTrainingDay: Boolean?) {
        mutateCheckin(date) { it.copy(isTrainingDayOverride = isTrainingDay) }
    }

    private suspend fun mutateCheckin(
        date: LocalDate,
        transform: (DailyCheckinEntity) -> DailyCheckinEntity,
    ) {
        val uid = sessionStore.session.value?.userId ?: return
        val key = date.toString()
        val now = System.currentTimeMillis()
        val current = dao.getCheckin(uid, key) ?: DailyCheckinEntity(userId = uid, dateKey = key)
        val next = transform(current).copy(
            userId = uid,
            dateKey = key,
            updatedAtEpochMs = now,
            dirty = true,
            mutationSeq = nextSeq(),
        )
        dao.upsertCheckin(next)
        triggerSync()
    }

    // ---- Health Connect Pull -------------------------------------------------------------------

    suspend fun syncHealthConnect(clearManualOverrides: Boolean = false): Boolean {
        val uid = sessionStore.session.value?.userId ?: return false
        val hc = healthConnect ?: return false
        val snapshots = hc.readRecentDays(daysBack = 28L)
        if (snapshots.isEmpty()) return false

        val now = System.currentTimeMillis()
        var anyCloudDiff = false
        val toWrite = ArrayList<DailyCheckinEntity>()

        val hcWeightsByDateKey = snapshots.entries
            .mapNotNull { (d, snap) -> snap.scaleWeightKg?.let { d.toString() to it } }
            .toMap()

        // If Health Connect has real scale weigh-ins, remove any synthetic onboarding startWeightKg placeholder
        // sitting on a non-HC date (or clear newer manual overrides when explicitly requested by user).
        val clearedDates = HashSet<String>()
        if (hcWeightsByDateKey.isNotEmpty()) {
            val profile = dao.getProfile(uid)
            val existingWeighed = dao.getWeighedCheckins(uid)
            val hcValues = hcWeightsByDateKey.values
            val latestHcDateKey = hcWeightsByDateKey.keys.maxOrNull().orEmpty()
            for (ck in existingWeighed) {
                if (ck.dateKey in hcWeightsByDateKey) continue
                val isSyntheticOnboardingPlaceholder = profile != null &&
                    approxEq(ck.scaleWeightKg, profile.startWeightKg) &&
                    hcValues.none { approxEq(it, profile.startWeightKg) }
                val isOverridingNewerManual = clearManualOverrides && ck.dateKey > latestHcDateKey
                if (isSyntheticOnboardingPlaceholder || isOverridingNewerManual) {
                    clearedDates += ck.dateKey
                }
            }
        }

        for ((date, snap) in snapshots) {
            val key = date.toString()
            val cur = dao.getCheckin(uid, key)
            val newWeight = when {
                snap.scaleWeightKg != null -> snap.scaleWeightKg
                key in clearedDates -> null
                else -> cur?.scaleWeightKg
            }
            val newSteps = snap.steps ?: cur?.steps
            val newActive = snap.activeKcal ?: cur?.activeKcal
            val newSleep = snap.sleepHours ?: cur?.sleepHours

            val cloudChanged = cur == null ||
                !approxEq(cur.scaleWeightKg, newWeight) ||
                cur.steps != newSteps ||
                !approxEq(cur.activeKcal, newActive) ||
                !approxEq(cur.sleepHours, newSleep)

            val encodedWorkouts = encodeWorkouts(snap.workouts)
            val localTelemetryChanged = cur == null ||
                cur.exerciseMinutes != snap.exerciseMinutes ||
                cur.workoutsJson != encodedWorkouts ||
                cur.restingHrBpm != snap.restingHrBpm ||
                !approxEq(cur.hrvMs, snap.hrvMs)

            if (!cloudChanged && !localTelemetryChanged) continue

            if (cloudChanged) anyCloudDiff = true
            toWrite += (cur ?: DailyCheckinEntity(userId = uid, dateKey = key)).copy(
                scaleWeightKg = newWeight,
                steps = newSteps,
                activeKcal = newActive,
                sleepHours = newSleep,
                exerciseMinutes = snap.exerciseMinutes,
                workoutsJson = encodedWorkouts,
                restingHrBpm = snap.restingHrBpm ?: cur?.restingHrBpm,
                hrvMs = snap.hrvMs ?: cur?.hrvMs,
                updatedAtEpochMs = if (cloudChanged) now else (cur?.updatedAtEpochMs ?: now),
                dirty = (cur?.dirty == true) || cloudChanged,
                mutationSeq = if (cloudChanged) nextSeq() else (cur?.mutationSeq ?: 0L),
            )
        }

        // Also clear any clearedDates that didn't have a snapshot entry today
        for (dateKey in clearedDates) {
            if (toWrite.any { it.dateKey == dateKey }) continue
            val cur = dao.getCheckin(uid, dateKey) ?: continue
            if (cur.scaleWeightKg != null) {
                anyCloudDiff = true
                toWrite += cur.copy(
                    scaleWeightKg = null,
                    updatedAtEpochMs = now,
                    dirty = true,
                    mutationSeq = nextSeq(),
                )
            }
        }

        if (toWrite.isNotEmpty()) {
            dao.upsertCheckins(toWrite)
        }
        if (anyCloudDiff) {
            triggerSync()
        }
        return true
    }

    private fun approxEq(a: Double?, b: Double?): Boolean =
        when {
            a == null && b == null -> true
            a == null || b == null -> false
            else -> abs(a - b) < 0.05
        }

    // ---- Cloud Sync (Outbox Push + LWW Pull) ---------------------------------------------------

    fun triggerSync() {
        bgScope.launch { syncWithCloud() }
        enqueueWorker()
    }

    private fun enqueueWorker() {
        if (appContext != null) {
            OutboxSyncWorker.enqueue(appContext)
        }
    }

    suspend fun syncWithCloud(): Boolean = syncMutex.withLock {
        val uid = sessionStore.session.value?.userId ?: return@withLock false
        var allPushed = true

        // 1. Push dirty profile
        val localProfile = dao.getProfile(uid)
        if (localProfile != null && localProfile.dirty) {
            val ok = supabase.upsertProfile(toProfileDto(localProfile))
            if (ok) dao.markProfileClean(uid, localProfile.mutationSeq) else allPushed = false
        }

        // 2. Push dirty meals
        val dirtyMeals = dao.getDirtyMeals(uid)
        if (dirtyMeals.isNotEmpty()) {
            val ok = supabase.upsertMeals(dirtyMeals.map(::toMealDto))
            if (ok) {
                for (m in dirtyMeals) dao.markMealClean(m.id, m.mutationSeq)
            } else {
                allPushed = false
            }
        }

        // 3. Push dirty daily check-ins
        val dirtyCheckins = dao.getDirtyCheckins(uid)
        if (dirtyCheckins.isNotEmpty()) {
            val ok = supabase.upsertCheckins(dirtyCheckins.map(::toCheckinDto))
            if (ok) {
                for (c in dirtyCheckins) dao.markCheckinClean(uid, c.dateKey, c.mutationSeq)
            } else {
                allPushed = false
            }
        }

        // 4. Push dirty favorites
        val dirtyFavs = dao.getDirtyFavorites(uid)
        if (dirtyFavs.isNotEmpty()) {
            val ok = supabase.upsertFavorites(dirtyFavs.map(::toFavoriteDto))
            if (ok) {
                for (f in dirtyFavs) dao.markFavoriteClean(f.id, f.mutationSeq)
            } else {
                allPushed = false
            }
        }

        // 5. Pull remote changes since cursor (with 60s clock-skew overlap)
        val cursorMs = sessionStore.getSyncCursorMs(uid)
        val sinceIso = if (cursorMs > 60_000L) TimestampUtil.formatIsoUtc(cursorMs - 60_000L) else null
        var maxRemoteMs = cursorMs

        val pullOk = runCatching {
            val remoteProf = supabase.fetchProfile(uid)
            if (remoteProf != null) {
                val rMs = TimestampUtil.parseEpochMillis(remoteProf.updatedAt)
                if (rMs > maxRemoteMs) maxRemoteMs = rMs
                val cur = dao.getProfile(uid)
                if (shouldAcceptRemote(cur?.updatedAtEpochMs, cur?.dirty == true, rMs)) {
                    val merged = fromProfileDto(remoteProf)
                    dao.upsertProfile(merged)
                    if (appContext != null) {
                        HydrationReminderScheduler.syncSchedule(appContext, merged.eveningReminderEnabled)
                    }
                }
            }

            val remoteMeals = supabase.fetchMealsSince(uid, sinceIso)
            if (remoteMeals.isNotEmpty()) {
                val mergedMeals = ArrayList<MealEntity>()
                for (rm in remoteMeals) {
                    val rMs = TimestampUtil.parseEpochMillis(rm.updatedAt)
                    if (rMs > maxRemoteMs) maxRemoteMs = rMs
                    val cur = dao.getMealById(rm.id)
                    if (shouldAcceptRemote(cur?.updatedAtEpochMs, cur?.dirty == true, rMs)) {
                        mergedMeals += fromMealDto(rm)
                    }
                }
                if (mergedMeals.isNotEmpty()) dao.upsertMeals(mergedMeals)
            }

            val remoteCheckins = supabase.fetchCheckinsSince(uid, sinceIso)
            if (remoteCheckins.isNotEmpty()) {
                val mergedCheckins = ArrayList<DailyCheckinEntity>()
                for (rc in remoteCheckins) {
                    val rMs = TimestampUtil.parseEpochMillis(rc.updatedAt)
                    if (rMs > maxRemoteMs) maxRemoteMs = rMs
                    val cur = dao.getCheckin(uid, rc.dateKey)
                    if (shouldAcceptRemote(cur?.updatedAtEpochMs, cur?.dirty == true, rMs)) {
                        mergedCheckins += fromCheckinDto(rc, cur)
                    }
                }
                if (mergedCheckins.isNotEmpty()) dao.upsertCheckins(mergedCheckins)
            }

            val remoteFavs = supabase.fetchFavoritesSince(uid, sinceIso)
            if (remoteFavs.isNotEmpty()) {
                val mergedFavs = ArrayList<FavoriteMealEntity>()
                for (rf in remoteFavs) {
                    val rMs = TimestampUtil.parseEpochMillis(rf.updatedAt)
                    if (rMs > maxRemoteMs) maxRemoteMs = rMs
                    val cur = dao.getFavoriteById(rf.id)
                    if (shouldAcceptRemote(cur?.updatedAtEpochMs, cur?.dirty == true, rMs)) {
                        mergedFavs += fromFavoriteDto(rf)
                    }
                }
                if (mergedFavs.isNotEmpty()) dao.upsertFavorites(mergedFavs)
            }
        }.isSuccess

        if (pullOk && maxRemoteMs > cursorMs) {
            sessionStore.setSyncCursorMs(uid, maxRemoteMs)
        }

        allPushed && pullOk
    }

    internal fun shouldAcceptRemote(localUpdatedMs: Long?, localDirty: Boolean, remoteUpdatedMs: Long): Boolean {
        if (localUpdatedMs == null) return true
        return if (localDirty) {
            remoteUpdatedMs > localUpdatedMs
        } else {
            remoteUpdatedMs >= localUpdatedMs
        }
    }

    // ---- AI Edge Functions ---------------------------------------------------------------------

    suspend fun analyzeMealWithAi(
        mode: String,
        imageBase64: String? = null,
        text: String?,
        mealTypeHint: String?,
        context: CoachContextDto,
        currentDraft: com.tsuro.cals.data.remote.RefineDraftDto? = null,
        imagesBase64: List<String> = emptyList(),
    ): Result<MealDraft> {
        val localTime = DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(LocalDateTime.now())
        val allImages = when {
            imagesBase64.isNotEmpty() -> imagesBase64
            !imageBase64.isNullOrBlank() -> listOf(imageBase64)
            else -> emptyList()
        }
        val req = AnalyzeMealRequestDto(
            mode = mode,
            imageBase64 = if (allImages.size == 1) allImages.first() else null,
            imagesBase64 = if (allImages.size > 1) allImages else null,
            text = text,
            mealType = mealTypeHint,
            localTime = localTime,
            currentDraft = currentDraft,
            context = context,
            catalogKeys = catalog.keys,
        )
        return supabase.analyzeMeal(req).map { resp ->
            val resolved = MealMath.resolveCatalogKeys(resp.items, catalog)
            val defaultSelections = resp.chips.associate { it.id to it.defaultIndex }
            MealDraft(
                title = resp.title.ifBlank { "Meal" },
                mealType = resp.mealType,
                items = resolved,
                chips = resp.chips,
                selections = defaultSelections,
                portionPct = 100,
                drink = resp.drink,
                coachNote = resp.coachNote.ifBlank { null },
                confidence = resp.confidence,
                source = mode,
            )
        }
    }

    suspend fun refineMealWithAi(
        draft: MealDraft,
        correctionText: String,
        pendingImagesBase64: List<String>,
        context: CoachContextDto,
    ): Result<MealDraft> {
        val materialized = MealMath.materializeForRefine(draft, catalog)
        val dto = com.tsuro.cals.data.remote.RefineDraftDto(
            title = materialized.title,
            mealType = materialized.mealType,
            items = materialized.items,
            drink = materialized.drink,
        )
        return analyzeMealWithAi(
            mode = "refine",
            text = correctionText,
            mealTypeHint = materialized.mealType,
            context = context,
            currentDraft = dto,
            imagesBase64 = pendingImagesBase64,
        ).map { updated ->
            updated.copy(
                portionPct = draft.portionPct,
                source = draft.source,
            )
        }
    }

    suspend fun askCoachWithAi(
        mode: String,
        imageBase64: String? = null,
        question: String?,
        context: CoachContextDto,
        imagesBase64: List<String> = emptyList(),
    ): Result<CoachAdviseResponseDto> {
        val localTime = DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(LocalDateTime.now())
        val allImages = when {
            imagesBase64.isNotEmpty() -> imagesBase64
            !imageBase64.isNullOrBlank() -> listOf(imageBase64)
            else -> emptyList()
        }
        val req = CoachAdviseRequestDto(
            mode = mode,
            imageBase64 = if (allImages.size == 1) allImages.first() else null,
            imagesBase64 = if (allImages.size > 1) allImages else null,
            question = question,
            localTime = localTime,
            context = context,
        )
        return supabase.coachAdvise(req)
    }

    // ---- Account Deletion ----------------------------------------------------------------------

    suspend fun deleteAccountAndData(): Result<Unit> {
        val uid = sessionStore.session.value?.userId ?: return Result.failure(IllegalStateException("Not signed in"))
        val res = supabase.deleteAccount()
        if (res.isSuccess) {
            dao.clearMealsForUser(uid)
            dao.clearFavoritesForUser(uid)
            dao.clearCheckinsForUser(uid)
            dao.clearProfilesForUser(uid)
            thumbnailStore?.clearAll()
            if (appContext != null) {
                HydrationReminderScheduler.syncSchedule(appContext, false)
            }
        }
        return res
    }

    // ---- Entity <-> DTO Mappers ----------------------------------------------------------------

    private fun toProfileDto(p: ProfileEntity): UserProfileDto =
        UserProfileDto(
            userId = p.userId,
            displayName = p.displayName.ifBlank { null },
            sex = p.sex,
            birthYear = p.birthYear,
            heightCm = p.heightCm,
            startWeightKg = p.startWeightKg,
            physiqueMode = p.physiqueMode,
            weeklyRatePct = p.weeklyRatePct,
            trainingGoals = decodeStringList(p.trainingGoalsJson),
            trainingDaysMask = p.trainingDaysMask,
            isDeloadWeek = p.isDeloadWeek,
            customGoals = decodeStringList(p.customGoalsJson),
            supplementStack = decodeStringList(p.supplementStackJson),
            eveningReminderEnabled = p.eveningReminderEnabled,
            adaptiveTdeeKcal = p.adaptiveTdeeKcal,
            updatedAt = TimestampUtil.formatIsoUtc(p.updatedAtEpochMs),
        )

    private fun fromProfileDto(dto: UserProfileDto): ProfileEntity =
        ProfileEntity(
            userId = dto.userId,
            displayName = dto.displayName.orEmpty(),
            sex = dto.sex.ifBlank { "male" },
            birthYear = dto.birthYear ?: 1992,
            heightCm = dto.heightCm ?: 175.0,
            startWeightKg = dto.startWeightKg ?: 75.0,
            physiqueMode = dto.physiqueMode.ifBlank { "maintain" },
            weeklyRatePct = dto.weeklyRatePct,
            trainingGoalsJson = encodeStringList(dto.trainingGoals),
            trainingDaysMask = dto.trainingDaysMask,
            isDeloadWeek = dto.isDeloadWeek,
            customGoalsJson = encodeStringList(dto.customGoals),
            supplementStackJson = encodeStringList(dto.supplementStack),
            eveningReminderEnabled = dto.eveningReminderEnabled,
            adaptiveTdeeKcal = dto.adaptiveTdeeKcal,
            onboardingCompleted = true,
            updatedAtEpochMs = TimestampUtil.parseEpochMillis(dto.updatedAt),
            dirty = false,
            mutationSeq = 0L,
        )

    private fun toMealDto(m: MealEntity): MealLogDto {
        val itemsElem: JsonElement = runCatching { json.parseToJsonElement(m.itemsJson) }
            .getOrDefault(JsonArray(emptyList()))
        val microsMap: Map<String, Double> = runCatching {
            json.decodeFromString<Map<String, Double>>(m.microsJson)
        }.getOrDefault(emptyMap())

        return MealLogDto(
            id = m.id,
            userId = m.userId,
            loggedAt = TimestampUtil.formatIsoUtc(m.loggedAtEpochMs),
            mealType = m.mealType,
            title = m.title,
            portionMultiplier = m.portionMultiplier,
            calories = m.calories,
            proteinG = m.proteinG,
            carbsG = m.carbsG,
            fatG = m.fatG,
            fiberG = m.fiberG,
            solubleFiberG = m.solubleFiberG,
            sugarG = m.sugarG,
            waterMl = m.waterMl,
            caffeineMg = m.caffeineMg,
            itemsJson = itemsElem,
            microsJson = microsMap,
            coachNote = m.coachNote,
            source = m.source,
            healthConnectId = m.healthConnectId,
            deletedAt = m.deletedAtEpochMs?.let(TimestampUtil::formatIsoUtc),
            updatedAt = TimestampUtil.formatIsoUtc(m.updatedAtEpochMs),
        )
    }

    private fun fromMealDto(dto: MealLogDto): MealEntity {
        val loggedMs = TimestampUtil.parseEpochMillis(dto.loggedAt, System.currentTimeMillis())
        val dateKey = Instant.ofEpochMilli(loggedMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        return MealEntity(
            id = dto.id,
            userId = dto.userId,
            loggedAtEpochMs = loggedMs,
            dateKey = dateKey,
            mealType = dto.mealType ?: "snack",
            title = dto.title ?: "Meal",
            portionMultiplier = dto.portionMultiplier,
            calories = dto.calories ?: 0.0,
            proteinG = dto.proteinG ?: 0.0,
            carbsG = dto.carbsG ?: 0.0,
            fatG = dto.fatG ?: 0.0,
            fiberG = dto.fiberG ?: 0.0,
            solubleFiberG = dto.solubleFiberG ?: 0.0,
            sugarG = dto.sugarG ?: 0.0,
            waterMl = dto.waterMl ?: 0.0,
            caffeineMg = dto.caffeineMg ?: 0.0,
            itemsJson = json.encodeToString(JsonElement.serializer(), dto.itemsJson),
            microsJson = json.encodeToString(dto.microsJson),
            coachNote = dto.coachNote,
            source = dto.source ?: "text",
            healthConnectId = dto.healthConnectId,
            deletedAtEpochMs = dto.deletedAt?.let { TimestampUtil.parseEpochMillis(it) },
            updatedAtEpochMs = TimestampUtil.parseEpochMillis(dto.updatedAt),
            dirty = false,
            mutationSeq = 0L,
        )
    }

    private fun toCheckinDto(c: DailyCheckinEntity): DailyCheckinDto =
        DailyCheckinDto(
            userId = c.userId,
            dateKey = c.dateKey,
            hydrationStatus = c.hydrationStatus,
            scaleWeightKg = c.scaleWeightKg,
            activeKcal = c.activeKcal,
            steps = c.steps,
            sleepHours = c.sleepHours,
            isTrainingDayOverride = c.isTrainingDayOverride,
            updatedAt = TimestampUtil.formatIsoUtc(c.updatedAtEpochMs),
        )

    private fun fromCheckinDto(dto: DailyCheckinDto, existingLocal: DailyCheckinEntity?): DailyCheckinEntity =
        DailyCheckinEntity(
            userId = dto.userId,
            dateKey = dto.dateKey,
            hydrationStatus = dto.hydrationStatus ?: existingLocal?.hydrationStatus,
            scaleWeightKg = dto.scaleWeightKg ?: existingLocal?.scaleWeightKg,
            activeKcal = dto.activeKcal ?: existingLocal?.activeKcal,
            steps = dto.steps ?: existingLocal?.steps,
            sleepHours = dto.sleepHours ?: existingLocal?.sleepHours,
            isTrainingDayOverride = dto.isTrainingDayOverride,
            exerciseMinutes = existingLocal?.exerciseMinutes ?: 0,
            workoutsJson = existingLocal?.workoutsJson ?: "[]",
            restingHrBpm = existingLocal?.restingHrBpm,
            hrvMs = existingLocal?.hrvMs,
            updatedAtEpochMs = TimestampUtil.parseEpochMillis(dto.updatedAt),
            dirty = false,
            mutationSeq = 0L,
        )

    private fun toFavoriteDto(f: FavoriteMealEntity): FavoriteMealDto {
        val elem: JsonElement = runCatching { json.parseToJsonElement(f.payloadJson) }
            .getOrDefault(JsonObject(emptyMap()))
        return FavoriteMealDto(
            id = f.id,
            userId = f.userId,
            title = f.title,
            payloadJson = elem,
            useCount = f.useCount,
            deletedAt = f.deletedAtEpochMs?.let(TimestampUtil::formatIsoUtc),
            updatedAt = TimestampUtil.formatIsoUtc(f.updatedAtEpochMs),
        )
    }

    private fun fromFavoriteDto(dto: FavoriteMealDto): FavoriteMealEntity =
        FavoriteMealEntity(
            id = dto.id,
            userId = dto.userId,
            title = dto.title ?: "Favorite meal",
            payloadJson = json.encodeToString(JsonElement.serializer(), dto.payloadJson),
            useCount = dto.useCount,
            deletedAtEpochMs = dto.deletedAt?.let { TimestampUtil.parseEpochMillis(it) },
            updatedAtEpochMs = TimestampUtil.parseEpochMillis(dto.updatedAt),
            dirty = false,
            mutationSeq = 0L,
        )

    private fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0
}
