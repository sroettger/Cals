package com.tsuro.cals.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tsuro.cals.CalsApp
import com.tsuro.cals.data.local.DailyCheckinEntity
import com.tsuro.cals.data.local.FavoriteMealEntity
import com.tsuro.cals.data.local.MealEntity
import com.tsuro.cals.data.local.ProfileEntity
import com.tsuro.cals.data.remote.AuthSession
import com.tsuro.cals.data.remote.CoachAdviseResponseDto
import com.tsuro.cals.data.remote.CoachContextDto
import com.tsuro.cals.data.remote.CoachOptionDto
import com.tsuro.cals.data.remote.MicroGapDto
import com.tsuro.cals.data.remote.RemainingBudgetDto
import com.tsuro.cals.domain.AdaptiveTdeeEngine
import com.tsuro.cals.domain.CatalogFood
import com.tsuro.cals.domain.DayTargets
import com.tsuro.cals.domain.DayTrainingLoad
import com.tsuro.cals.domain.DailyEnergyPoint
import com.tsuro.cals.domain.DrinkInfo
import com.tsuro.cals.domain.InferredWeightsSchedule
import com.tsuro.cals.domain.LoggedMealTiming
import com.tsuro.cals.domain.MealDraft
import com.tsuro.cals.domain.MealItem
import com.tsuro.cals.domain.MealMath
import com.tsuro.cals.domain.MicronutrientRadar
import com.tsuro.cals.domain.Nutrient
import com.tsuro.cals.domain.NutrientAmounts
import com.tsuro.cals.domain.RadarMealEntry
import com.tsuro.cals.domain.RadarReport
import com.tsuro.cals.domain.Supplements
import com.tsuro.cals.domain.TdeeProfileInput
import com.tsuro.cals.domain.WorkoutIntelligence
import com.tsuro.cals.health.HealthConnectAvailability
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

data class MealCardModel(
    val entity: MealEntity,
    val draft: MealDraft,
    val thumbFile: File?,
)

data class DeckUiState(
    val initialized: Boolean = false,
    val profile: ProfileEntity? = null,
    val onboardingNeeded: Boolean = false,
    val selectedDate: LocalDate = LocalDate.now(),
    val isToday: Boolean = true,
    val targets: DayTargets = AdaptiveTdeeEngine.compute(TdeeProfileInput(), emptyList(), LocalDate.now()),
    val latestScaleWeightKg: Double? = null,
    val latestScaleWeightDate: LocalDate? = null,
    val trainingLoad: DayTrainingLoad = DayTrainingLoad(),
    val inferredWeightsSchedule: InferredWeightsSchedule? = null,
    val consumedKcal: Int = 0,
    val consumedProteinG: Int = 0,
    val consumedCarbsG: Int = 0,
    val consumedFatG: Int = 0,
    val consumedFiberG: Int = 0,
    val consumedWaterMl: Int = 0,
    val consumedCaffeineMg: Int = 0,
    val meals: List<MealCardModel> = emptyList(),
    val checkin: DailyCheckinEntity? = null,
    val showHydrationPrompt: Boolean = false,
    val radar: RadarReport = RadarReport(0, emptyList(), emptyList(), emptyList(), emptyList()),
    val favorites: List<FavoriteMealEntity> = emptyList(),
    val trainingGoals: List<String> = emptyList(),
    val customGoals: List<String> = emptyList(),
    val supplementStack: List<String> = emptyList(),
)

data class LogMealUiState(
    val analyzing: Boolean = false,
    val refining: Boolean = false,
    val stagingPhotosBusy: Boolean = false,
    val stagedPhotos: List<com.tsuro.cals.ui.components.StagedPhoto> = emptyList(),
    val error: String? = null,
    val editingMealId: String? = null,
    val sourceFavoriteId: String? = null,
    val editingFavoriteTemplateId: String? = null,
    val draft: MealDraft? = null,
    val pendingThumbBytes: ByteArray? = null,
    val pendingThumbBytesList: List<ByteArray> = emptyList(),
    /** Transient in-memory JPEG base64 list kept only while reviewing a fresh capture so AI corrections can re-inspect all uploaded photos. */
    val pendingUploadJpegsBase64: List<String> = emptyList(),
    val liveTotals: NutrientAmounts = NutrientAmounts.ZERO,
)

data class CoachUiState(
    val loading: Boolean = false,
    val stagingPhotosBusy: Boolean = false,
    val stagedPhotos: List<com.tsuro.cals.ui.components.StagedPhoto> = emptyList(),
    val error: String? = null,
    val activeMode: String = "gap",
    val advice: CoachAdviseResponseDto? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CalsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as CalsApp).container
    val repo = container.repository
    val catalog = container.catalog

    val session: StateFlow<AuthSession?> = container.sessionStore.session

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    private val _authMessage = MutableStateFlow<String?>(null)
    val authMessage: StateFlow<String?> = _authMessage.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _initialCloudChecked = MutableStateFlow(false)

    private val _hcConnected = MutableStateFlow(false)
    val hcConnected: StateFlow<Boolean> = _hcConnected.asStateFlow()

    private val _hcWeightGranted = MutableStateFlow(false)
    val hcWeightGranted: StateFlow<Boolean> = _hcWeightGranted.asStateFlow()

    val weightSyncStatus: StateFlow<com.tsuro.cals.health.WeightSyncStatus> =
        container.healthConnect.weightSyncStatus

    private val _selectedDate = MutableStateFlow(LocalDate.now())
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    private val _logSheet = MutableStateFlow(LogMealUiState())
    val logSheet: StateFlow<LogMealUiState> = _logSheet.asStateFlow()

    private val _coachSheet = MutableStateFlow(CoachUiState())
    val coachSheet: StateFlow<CoachUiState> = _coachSheet.asStateFlow()

    private val _deleteBusy = MutableStateFlow(false)
    val deleteBusy: StateFlow<Boolean> = _deleteBusy.asStateFlow()

    private val _snackbarMessage = MutableStateFlow(null as String?)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    val deckState: StateFlow<DeckUiState> = combine(
        session,
        _selectedDate,
        _initialCloudChecked,
    ) { sess, date, cloudChecked -> Triple(sess, date, cloudChecked) }
        .flatMapLatest { (sess, date, cloudChecked) ->
            if (sess == null) {
                flowOf(DeckUiState(initialized = true))
            } else {
                val mealsStart = date.minusDays(34)
                val checkinsStart = date.minusDays(89)
                combine(
                    repo.observeProfile(sess.userId),
                    repo.observeMealsInRange(sess.userId, mealsStart, date),
                    repo.observeCheckinsInRange(sess.userId, checkinsStart, date),
                    repo.observeFavorites(sess.userId),
                ) { profile, meals35, checkins90, favs ->
                    buildDeckState(profile, meals35, checkins90, favs, date, cloudChecked)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeckUiState())

    init {
        restorePersistedDraft()
        viewModelScope.launch {
            session.collect { sess ->
                if (sess != null) {
                    _initialCloudChecked.value = false
                    refreshAll()
                    _initialCloudChecked.value = true
                } else {
                    _initialCloudChecked.value = false
                }
            }
        }
    }

    private fun restorePersistedDraft() {
        val raw = container.sessionStore.getPendingDraftJson() ?: return
        val draft = runCatching { repo.json.decodeFromString(MealDraft.serializer(), raw) }.getOrNull() ?: return
        _logSheet.value = LogMealUiState(
            draft = draft,
            liveTotals = MealMath.totals(draft, catalog),
        )
    }

    private fun persistPendingDraft(
        editingMealId: String?,
        draft: MealDraft?,
        editingFavoriteTemplateId: String? = null,
    ) {
        if (editingMealId != null || editingFavoriteTemplateId != null) return
        val encoded = draft?.let { runCatching { repo.json.encodeToString(MealDraft.serializer(), it) }.getOrNull() }
        container.sessionStore.savePendingDraftJson(encoded)
    }

    private fun buildDeckState(
        profile: ProfileEntity?,
        meals35: List<MealEntity>,
        checkins90: List<DailyCheckinEntity>,
        favorites: List<FavoriteMealEntity>,
        date: LocalDate,
        cloudChecked: Boolean,
    ): DeckUiState {
        val trainingGoals = profile?.let { repo.decodeStringList(it.trainingGoalsJson) }.orEmpty()
        val customGoals = profile?.let { repo.decodeStringList(it.customGoalsJson) }.orEmpty()
        val supplements = profile?.let { repo.decodeStringList(it.supplementStackJson) }.orEmpty()
        val isToday = date == LocalDate.now()

        val mealsByDate = meals35.groupBy { it.dateKey }
        val checkinsByDate = checkins90.associateBy { it.dateKey }
        val workoutWindowStart = date.minusDays(27)
        val workoutsByDate = checkins90.mapNotNull { ck ->
            val parsedDate = runCatching { LocalDate.parse(ck.dateKey) }.getOrNull() ?: return@mapNotNull null
            if (parsedDate.isBefore(workoutWindowStart)) return@mapNotNull null
            val list = repo.decodeWorkouts(ck.workoutsJson)
            if (list.isEmpty()) null else parsedDate to list
        }.toMap()

        val latestWeighed = checkins90
            .filter { it.scaleWeightKg != null && it.scaleWeightKg > 0.0 && it.dateKey <= date.toString() }
            .maxByOrNull { it.dateKey }
        val latestScaleKg = latestWeighed?.scaleWeightKg
        val latestScaleDate = latestWeighed?.dateKey?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

        val todayMealsRaw = mealsByDate[date.toString()].orEmpty()
        val todayFoodVitC = todayMealsRaw.sumOf { repo.decodeMealNutrients(it)[Nutrient.VIT_C] }
        val suppVitC = Supplements.dailyCredit(supplements)[Nutrient.VIT_C]

        val trainingLoad = WorkoutIntelligence.evaluateDay(
            todaySessions = workoutsByDate[date].orEmpty(),
            yesterdaySessions = workoutsByDate[date.minusDays(1)].orEmpty(),
            todayMeals = todayMealsRaw.map {
                LoggedMealTiming(
                    loggedAtEpochMs = it.loggedAtEpochMs,
                    proteinG = it.proteinG,
                    carbsG = it.carbsG,
                )
            },
            vitaminCMgToday = todayFoodVitC + suppVitC,
            isToday = isToday,
        )
        val inferredSchedule = WorkoutIntelligence.inferSchedule(workoutsByDate)

        val energyPoints = (0L..34L).map { offset ->
            val d = date.minusDays(34L - offset)
            val key = d.toString()
            val dayMeals = mealsByDate[key].orEmpty()
            val ck = checkinsByDate[key]
            DailyEnergyPoint(
                date = d,
                intakeKcal = dayMeals.sumOf { it.calories },
                mealsCount = dayMeals.size,
                scaleWeightKg = ck?.scaleWeightKg,
            )
        }

        val todayCheckin = checkinsByDate[date.toString()]
        val effectiveOverride = when {
            todayCheckin?.isTrainingDayOverride != null -> todayCheckin.isTrainingDayOverride
            trainingLoad.sessions.isNotEmpty() -> null // Handled by trainingLoad.autoPromoteToTrainingDay
            (todayCheckin?.exerciseMinutes ?: 0) >= 25 -> true
            else -> null
        }

        val tdeeInput = TdeeProfileInput(
            sex = profile?.sex ?: "male",
            birthYear = profile?.birthYear ?: 1992,
            heightCm = profile?.heightCm ?: 175.0,
            startWeightKg = latestScaleKg ?: profile?.startWeightKg ?: 75.0,
            physiqueMode = profile?.physiqueMode ?: "maintain",
            weeklyRatePct = profile?.weeklyRatePct ?: 0.5,
            trainingGoals = trainingGoals,
            trainingDaysMask = profile?.trainingDaysMask ?: 21,
            isDeloadWeek = profile?.isDeloadWeek ?: false,
        )
        val targets = AdaptiveTdeeEngine.compute(
            profile = tdeeInput,
            history = energyPoints,
            forDate = date,
            isTrainingDayOverride = effectiveOverride,
            trainingLoad = trainingLoad,
        )

        val mealCards = todayMealsRaw.map { entity ->
            MealCardModel(
                entity = entity,
                draft = repo.decodeMealDraft(entity),
                thumbFile = container.thumbnailStore.fileForMeal(entity.id),
            )
        }

        val radarStart = date.minusDays(6).toString()
        val radarEntries = meals35
            .filter { it.dateKey >= radarStart && it.dateKey <= date.toString() }
            .map { m ->
                val draft = repo.decodeMealDraft(m)
                RadarMealEntry(
                    date = runCatching { LocalDate.parse(m.dateKey) }.getOrDefault(date),
                    title = m.title,
                    catalogKeys = draft.items.mapNotNull { it.catalogKey },
                    nutrients = repo.decodeMealNutrients(m),
                )
            }
        val radar = MicronutrientRadar.analyze(
            sex = profile?.sex ?: "male",
            mealsInWindow = radarEntries,
            supplementIds = supplements,
            catalog = catalog,
        )

        val hasDinnerOrEvening = todayMealsRaw.any { it.mealType.equals("dinner", ignoreCase = true) } ||
            (isToday && LocalTime.now().hour >= 18 && todayMealsRaw.isNotEmpty())
        val showHydrationPrompt = todayCheckin?.hydrationStatus == null && hasDinnerOrEvening

        val onboardingNeeded = cloudChecked && (profile == null || !profile.onboardingCompleted)

        return DeckUiState(
            initialized = cloudChecked || profile != null,
            profile = profile,
            onboardingNeeded = onboardingNeeded,
            selectedDate = date,
            isToday = isToday,
            targets = targets,
            latestScaleWeightKg = latestScaleKg,
            latestScaleWeightDate = latestScaleDate,
            trainingLoad = trainingLoad,
            inferredWeightsSchedule = inferredSchedule,
            consumedKcal = todayMealsRaw.sumOf { it.calories }.roundToInt(),
            consumedProteinG = todayMealsRaw.sumOf { it.proteinG }.roundToInt(),
            consumedCarbsG = todayMealsRaw.sumOf { it.carbsG }.roundToInt(),
            consumedFatG = todayMealsRaw.sumOf { it.fatG }.roundToInt(),
            consumedFiberG = todayMealsRaw.sumOf { it.fiberG }.roundToInt(),
            consumedWaterMl = todayMealsRaw.sumOf { it.waterMl }.roundToInt(),
            consumedCaffeineMg = todayMealsRaw.sumOf { it.caffeineMg }.roundToInt(),
            meals = mealCards,
            checkin = todayCheckin,
            showHydrationPrompt = showHydrationPrompt,
            radar = radar,
            favorites = favorites,
            trainingGoals = trainingGoals,
            customGoals = customGoals,
            supplementStack = supplements,
        )
    }

    // ---- App Lifecycle & Sync ------------------------------------------------------------------

    fun onAppForegrounded() {
        if (session.value == null) return
        refreshAll()
    }

    fun refreshAll() {
        if (session.value == null) return
        viewModelScope.launch {
            _syncing.value = true
            try {
                _hcConnected.value = container.healthConnect.hasAnyPermission()
                _hcWeightGranted.value = container.healthConnect.hasWeightReadPermission()
                repo.syncHealthConnect()
                repo.syncWithCloud()
            } finally {
                _syncing.value = false
            }
        }
    }

    fun onHealthPermissionsResult() {
        viewModelScope.launch {
            _hcConnected.value = container.healthConnect.hasAnyPermission()
            _hcWeightGranted.value = container.healthConnect.hasWeightReadPermission()
            repo.syncHealthConnect()
        }
    }

    /** Explicit 1-tap scale sync with clear user-facing diagnostics. */
    fun syncScaleNow(clearManualOverrides: Boolean = false) {
        if (session.value == null) return
        viewModelScope.launch {
            _syncing.value = true
            try {
                _hcConnected.value = container.healthConnect.hasAnyPermission()
                _hcWeightGranted.value = container.healthConnect.hasWeightReadPermission()
                if (!_hcWeightGranted.value) {
                    _snackbarMessage.value = "Grant Weight read permission in Health Connect first"
                    return@launch
                }
                repo.syncHealthConnect(clearManualOverrides = clearManualOverrides)
                repo.syncWithCloud()
                val st = container.healthConnect.weightSyncStatus.value
                _snackbarMessage.value = when {
                    st.latestWeightKg != null -> {
                        val src = st.latestSourceLabel?.let { " via $it" }.orEmpty()
                        val datePart = st.latestWeightDate?.let { " ($it)" }.orEmpty()
                        "Synced ${st.latestWeightKg} kg$src$datePart · ${st.recordsCount} weigh-in${if (st.recordsCount == 1) "" else "s"}"
                    }
                    !st.errorMessage.isNullOrBlank() -> "Health Connect weight read error: ${st.errorMessage}"
                    else -> "0 weigh-ins found in Health Connect (last ${st.lookbackDaysUsed}d) — check your scale app in Health Connect"
                }
            } finally {
                _syncing.value = false
            }
        }
    }

    fun healthAvailability(): HealthConnectAvailability = container.healthConnect.availability()

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    // ---- Date Navigation -----------------------------------------------------------------------

    fun stepDate(deltaDays: Long) {
        val next = _selectedDate.value.plusDays(deltaDays)
        val today = LocalDate.now()
        _selectedDate.value = if (next.isAfter(today)) today else next
    }

    fun jumpToToday() {
        _selectedDate.value = LocalDate.now()
    }

    // ---- Auth & Firebase Test Lab Guard --------------------------------------------------------

    fun isFirebaseTestLab(): Boolean {
        val flag = runCatching {
            Settings.System.getString(getApplication<Application>().contentResolver, "firebase.test.lab")
        }.getOrNull()
        return flag == "true"
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authMessage.value = null
            repo.supabase.signInWithEmail(email, password)
                .onFailure { _authMessage.value = it.message ?: "Sign-in failed" }
            _authBusy.value = false
        }
    }

    fun signUp(email: String, password: String) {
        if (isFirebaseTestLab()) {
            _authMessage.value = "Automated sign-up is disabled in Firebase Test Lab environments."
            return
        }
        viewModelScope.launch {
            _authBusy.value = true
            _authMessage.value = null
            repo.supabase.signUpWithEmail(email, password)
                .onSuccess { signedInNow ->
                    if (!signedInNow) {
                        _authMessage.value = "Check your inbox to confirm your email, then sign in."
                    }
                }
                .onFailure { _authMessage.value = it.message ?: "Sign-up failed" }
            _authBusy.value = false
        }
    }

    fun googleOAuthUrl(): String = repo.supabase.buildGoogleOAuthUrl()

    fun onOAuthDeepLink(url: String) {
        viewModelScope.launch {
            _authBusy.value = true
            _authMessage.value = null
            repo.supabase.handleOAuthRedirect(url)
                .onFailure { _authMessage.value = it.message ?: "Google sign-in failed" }
            _authBusy.value = false
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repo.supabase.signOut()
        }
    }

    fun deleteAccount(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _deleteBusy.value = true
            repo.deleteAccountAndData()
                .onSuccess {
                    _snackbarMessage.value = "Account and data permanently deleted."
                    onDeleted()
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.message ?: "Could not delete account. Check connection and try again."
                }
            _deleteBusy.value = false
        }
    }

    // ---- Onboarding & Plan Settings ------------------------------------------------------------

    fun completeOnboarding(
        sex: String,
        birthYear: Int,
        heightCm: Double,
        weightKg: Double,
        physiqueMode: String,
        weeklyRatePct: Double,
        trainingDaysMask: Int,
        trainingGoals: List<String>,
        customGoalText: String,
    ) {
        viewModelScope.launch {
            val customList = customGoalText.lines().map { it.trim() }.filter { it.isNotEmpty() }
            repo.updateProfile { cur ->
                cur.copy(
                    sex = sex,
                    birthYear = birthYear.coerceIn(1930, LocalDate.now().year - 16),
                    heightCm = heightCm.coerceIn(120.0, 230.0),
                    startWeightKg = weightKg.coerceIn(35.0, 250.0),
                    physiqueMode = physiqueMode,
                    weeklyRatePct = weeklyRatePct,
                    trainingDaysMask = trainingDaysMask,
                    trainingGoalsJson = repo.encodeStringList(trainingGoals),
                    customGoalsJson = repo.encodeStringList(customList),
                    onboardingCompleted = true,
                )
            }
            if (container.healthConnect.weightSyncStatus.value.latestWeightKg == null) {
                repo.setManualWeight(LocalDate.now(), weightKg)
            }
        }
    }

    fun updatePlanSettings(
        sex: String,
        birthYear: Int,
        heightCm: Double,
        physiqueMode: String,
        weeklyRatePct: Double,
        trainingDaysMask: Int,
        isDeloadWeek: Boolean,
        trainingGoals: List<String>,
        customGoals: List<String>,
        eveningReminderEnabled: Boolean,
    ) {
        viewModelScope.launch {
            repo.updateProfile { cur ->
                cur.copy(
                    sex = sex,
                    birthYear = birthYear.coerceIn(1930, LocalDate.now().year - 16),
                    heightCm = heightCm.coerceIn(120.0, 230.0),
                    physiqueMode = physiqueMode,
                    weeklyRatePct = weeklyRatePct,
                    trainingDaysMask = trainingDaysMask,
                    isDeloadWeek = isDeloadWeek,
                    trainingGoalsJson = repo.encodeStringList(trainingGoals),
                    customGoalsJson = repo.encodeStringList(customGoals),
                    eveningReminderEnabled = eveningReminderEnabled,
                    onboardingCompleted = true,
                )
            }
            _snackbarMessage.value = "Plan & preferences saved"
        }
    }

    fun toggleSupplement(supplementId: String) {
        viewModelScope.launch {
            repo.updateProfile { cur ->
                val current = repo.decodeStringList(cur.supplementStackJson).toMutableSet()
                if (!current.add(supplementId)) current.remove(supplementId)
                cur.copy(supplementStackJson = repo.encodeStringList(current.toList()))
            }
        }
    }

    fun setHydrationStatus(status: String?) {
        viewModelScope.launch {
            repo.setHydrationStatus(_selectedDate.value, status)
        }
    }

    fun logScaleWeight(weightKg: Double) {
        viewModelScope.launch {
            repo.setManualWeight(_selectedDate.value, weightKg)
            _snackbarMessage.value = "Logged ${String.format("%.1f", weightKg)} kg"
        }
    }

    fun cycleTrainingDayOverride() {
        val state = deckState.value
        val nextOverride: Boolean = !state.targets.isTrainingDay
        viewModelScope.launch {
            repo.setTrainingDayOverride(state.selectedDate, nextOverride)
        }
    }

    fun applyInferredWeightsSchedule(inferred: InferredWeightsSchedule) {
        viewModelScope.launch {
            repo.updateProfile { cur ->
                val mergedGoals = (repo.decodeStringList(cur.trainingGoalsJson) + inferred.detectedGoals).distinct()
                cur.copy(
                    trainingDaysMask = inferred.trainingDaysMask,
                    trainingGoalsJson = repo.encodeStringList(mergedGoals),
                )
            }
            val daysPerWk = Integer.bitCount(inferred.trainingDaysMask and 0x7F)
            val src = if (inferred.weightsSessionsCount > 0) "Weights" else "Health Connect"
            _snackbarMessage.value = "Synced ${daysPerWk}d/wk schedule & focus from $src"
        }
    }

    // ---- Log Meal Sheet State Machine ----------------------------------------------------------

    /** Opens Log Meal while preserving any existing unsaved draft so work is never lost. */
    fun prepareNewMealEntry() {
        val st = _logSheet.value
        if (st.editingMealId != null || st.editingFavoriteTemplateId != null) {
            _logSheet.value = LogMealUiState()
            restorePersistedDraft()
        }
    }

    /** If closing an edit of an already-saved meal or favorite template without saving, clear edit state; keep new unsaved drafts safe. */
    fun onLogMealModalClosed() {
        val st = _logSheet.value
        if (st.editingMealId != null || st.editingFavoriteTemplateId != null) {
            _logSheet.value = LogMealUiState()
            restorePersistedDraft()
        }
    }

    /** Explicit user action to discard an unsaved draft (or retake photo). */
    fun discardDraft() {
        container.sessionStore.savePendingDraftJson(null)
        _logSheet.value = LogMealUiState()
    }

    fun openMealForEdit(card: MealCardModel) {
        val totals = MealMath.totals(card.draft, catalog)
        _logSheet.value = LogMealUiState(
            editingMealId = card.entity.id,
            draft = card.draft,
            pendingThumbBytes = null,
            liveTotals = totals,
        )
    }

    fun loadFavoriteIntoDraft(fav: FavoriteMealEntity) {
        val draft = repo.decodeFavoriteDraft(fav)
        val totals = MealMath.totals(draft, catalog)
        _logSheet.value = LogMealUiState(
            sourceFavoriteId = fav.id,
            draft = draft,
            liveTotals = totals,
        )
        persistPendingDraft(editingMealId = null, draft = draft)
        viewModelScope.launch { repo.markFavoriteUsed(fav.id) }
    }

    /** Opens a saved Favorite directly for editing its template ingredients/grams without logging a meal. */
    fun openFavoriteForTemplateEdit(fav: FavoriteMealEntity) {
        val draft = repo.decodeFavoriteDraft(fav)
        val totals = MealMath.totals(draft, catalog)
        _logSheet.value = LogMealUiState(
            editingFavoriteTemplateId = fav.id,
            sourceFavoriteId = fav.id,
            draft = draft,
            liveTotals = totals,
        )
    }

    /** One-tap Save / Update Favorite directly from any meal card in the history timeline. */
    fun saveMealCardToFavorites(card: MealCardModel) {
        viewModelScope.launch {
            val updatedExisting = repo.saveOrUpdateFavorite(card.draft)
            val title = card.entity.title.ifBlank { "Meal" }
            _snackbarMessage.value = if (updatedExisting) {
                "Updated \"$title\" in Favorites"
            } else {
                "Saved \"$title\" to Favorites"
            }
        }
    }

    fun startBlankManualDraft() {
        val draft = MealDraft(title = "Custom meal", mealType = inferMealTypeNow(), source = "text")
        _logSheet.value = LogMealUiState(draft = draft, liveTotals = NutrientAmounts.ZERO)
        persistPendingDraft(editingMealId = null, draft = draft)
    }

    fun analyzeCapturedFile(file: File, mode: String, extraNotes: String) {
        viewModelScope.launch {
            _logSheet.update { it.copy(analyzing = true, error = null) }
            val processed = container.thumbnailStore.processFromFile(file)
            runCatching { file.delete() }
            processed.fold(
                onSuccess = { cap ->
                    runMealAi(
                        mode = mode,
                        imagesBase64 = listOf(cap.uploadJpegBase64),
                        text = extraNotes.ifBlank { null },
                        thumbBytesList = listOf(cap.localThumbWebpBytes),
                    )
                },
                onFailure = { err ->
                    _logSheet.update { it.copy(analyzing = false, error = err.message ?: "Could not process photo") }
                },
            )
        }
    }

    fun stageMealCapturedFile(file: File) {
        viewModelScope.launch {
            _logSheet.update { it.copy(stagingPhotosBusy = true, error = null) }
            val processed = container.thumbnailStore.processFromFile(file)
            runCatching { file.delete() }
            processed.fold(
                onSuccess = { cap ->
                    _logSheet.update { cur ->
                        if (cur.stagedPhotos.size >= com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS) {
                            cur.copy(stagingPhotosBusy = false)
                        } else {
                            val item = com.tsuro.cals.ui.components.StagedPhoto(
                                id = java.util.UUID.randomUUID().toString(),
                                uploadJpegBase64 = cap.uploadJpegBase64,
                                thumbWebpBytes = cap.localThumbWebpBytes,
                            )
                            cur.copy(stagingPhotosBusy = false, stagedPhotos = cur.stagedPhotos + item)
                        }
                    }
                },
                onFailure = { err ->
                    _logSheet.update { it.copy(stagingPhotosBusy = false, error = err.message ?: "Could not process photo") }
                },
            )
        }
    }

    fun stageMealPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val existingCount = _logSheet.value.stagedPhotos.size
            val slots = (com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS - existingCount).coerceAtLeast(0)
            if (slots == 0) {
                _snackbarMessage.value = "Up to ${com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS} photos can be analyzed together"
                return@launch
            }
            if (uris.size > slots) {
                _snackbarMessage.value = "Added first $slots photo(s) (max ${com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS} per meal)"
            }
            _logSheet.update { it.copy(stagingPhotosBusy = true, error = null) }
            val added = ArrayList<com.tsuro.cals.ui.components.StagedPhoto>()
            var lastErr: String? = null
            for (uri in uris.take(slots)) {
                container.thumbnailStore.processFromUri(uri).fold(
                    onSuccess = { cap ->
                        added += com.tsuro.cals.ui.components.StagedPhoto(
                            id = java.util.UUID.randomUUID().toString(),
                            uploadJpegBase64 = cap.uploadJpegBase64,
                            thumbWebpBytes = cap.localThumbWebpBytes,
                        )
                    },
                    onFailure = { err ->
                        lastErr = err.message ?: "Could not read image"
                    },
                )
            }
            _logSheet.update { cur ->
                val merged = (cur.stagedPhotos + added).take(com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS)
                cur.copy(
                    stagingPhotosBusy = false,
                    stagedPhotos = merged,
                    error = if (added.isEmpty()) lastErr else cur.error,
                )
            }
        }
    }

    fun removeMealStagedPhoto(id: String) {
        _logSheet.update { cur -> cur.copy(stagedPhotos = cur.stagedPhotos.filterNot { it.id == id }) }
    }

    fun clearMealStagedPhotos() {
        _logSheet.update { cur -> cur.copy(stagedPhotos = emptyList()) }
    }

    fun analyzeStagedMealPhotos(mode: String, extraNotes: String) {
        val staged = _logSheet.value.stagedPhotos
        if (staged.isEmpty()) return
        viewModelScope.launch {
            _logSheet.update { it.copy(analyzing = true, error = null) }
            runMealAi(
                mode = mode,
                imagesBase64 = staged.map { it.uploadJpegBase64 },
                text = extraNotes.ifBlank { null },
                thumbBytesList = staged.map { it.thumbWebpBytes },
            )
        }
    }

    fun analyzeTextDescription(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _logSheet.update { it.copy(analyzing = true, error = null) }
            runMealAi(mode = "text", imagesBase64 = emptyList(), text = text.trim(), thumbBytesList = emptyList())
        }
    }

    private suspend fun runMealAi(
        mode: String,
        imagesBase64: List<String>,
        text: String?,
        thumbBytesList: List<ByteArray>,
    ) {
        val ctx = buildCoachContext()
        repo.analyzeMealWithAi(
            mode = mode,
            text = text,
            mealTypeHint = null,
            context = ctx,
            imagesBase64 = imagesBase64,
        ).fold(
            onSuccess = { draft ->
                val mergedThumb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    container.thumbnailStore.mergeThumbnailsWebp(thumbBytesList)
                }
                _logSheet.value = LogMealUiState(
                    analyzing = false,
                    draft = draft,
                    pendingThumbBytes = mergedThumb,
                    pendingThumbBytesList = thumbBytesList,
                    pendingUploadJpegsBase64 = imagesBase64,
                    liveTotals = MealMath.totals(draft, catalog),
                )
                persistPendingDraft(editingMealId = null, draft = draft)
            },
            onFailure = { err ->
                _logSheet.update {
                    it.copy(analyzing = false, error = err.message ?: "AI meal analysis failed")
                }
            },
        )
    }

    /**
     * Applies a free-text user correction (e.g. "That's quark not sour cream, swap cheddar for 40g Gruyere")
     * against the current draft via Gemini, re-sending all in-memory meal photos when available.
     */
    fun refineDraftWithAi(instruction: String, onSuccessClear: () -> Unit = {}) {
        val cleanInstruction = instruction.trim()
        if (cleanInstruction.isBlank()) return
        val st = _logSheet.value
        val curDraft = st.draft ?: return
        if (st.refining) return

        viewModelScope.launch {
            _logSheet.update { it.copy(refining = true, error = null) }
            val result = if (curDraft.items.isEmpty()) {
                repo.analyzeMealWithAi(
                    mode = if (st.pendingUploadJpegsBase64.isNotEmpty()) "photo" else "text",
                    text = cleanInstruction,
                    mealTypeHint = curDraft.mealType,
                    context = buildCoachContext(),
                    imagesBase64 = st.pendingUploadJpegsBase64,
                )
            } else {
                repo.refineMealWithAi(
                    draft = curDraft,
                    correctionText = cleanInstruction,
                    pendingImagesBase64 = st.pendingUploadJpegsBase64,
                    context = buildCoachContext(),
                )
            }

            result.fold(
                onSuccess = { updated ->
                    _logSheet.update { cur ->
                        cur.copy(
                            refining = false,
                            error = null,
                            draft = updated,
                            liveTotals = MealMath.totals(updated, catalog),
                        )
                    }
                    persistPendingDraft(
                        editingMealId = st.editingMealId,
                        draft = updated,
                        editingFavoriteTemplateId = st.editingFavoriteTemplateId,
                    )
                    onSuccessClear()
                },
                onFailure = { err ->
                    _logSheet.update {
                        it.copy(refining = false, error = err.message ?: "Could not apply AI correction")
                    }
                },
            )
        }
    }

    /**
     * Estimates any free-text food item via Gemini (even regional/packaged foods absent from the local USDA CSV)
     * and appends or swaps it into the current draft without altering untouched ingredients.
     */
    fun addOrSwapCustomIngredientWithAi(
        description: String,
        replaceIndex: Int? = null,
        onSuccessClear: () -> Unit = {},
    ) {
        val clean = description.trim()
        if (clean.isBlank()) return
        val st = _logSheet.value
        if (st.refining) return

        viewModelScope.launch {
            _logSheet.update { it.copy(refining = true, error = null) }
            val curDraft = _logSheet.value.draft
                ?: MealDraft(title = clean.take(50), mealType = inferMealTypeNow(), source = "text")
            val oldItem = replaceIndex?.let { curDraft.items.getOrNull(it) }
            val hasExplicitDigits = clean.any(Char::isDigit)
            val promptText = if (oldItem != null && !hasExplicitDigits) {
                "$clean (${oldItem.grams.roundToInt()} g)"
            } else {
                clean
            }

            repo.analyzeMealWithAi(
                mode = "text",
                imageBase64 = null,
                text = promptText,
                mealTypeHint = curDraft.mealType,
                context = buildCoachContext(),
            ).fold(
                onSuccess = { parsed ->
                    if (parsed.items.isEmpty()) {
                        _logSheet.update {
                            it.copy(refining = false, error = "AI could not recognize \"$clean\" as a food item")
                        }
                        return@fold
                    }
                    val nextItems = curDraft.items.toMutableList()
                    if (replaceIndex != null && replaceIndex in nextItems.indices) {
                        nextItems.removeAt(replaceIndex)
                        nextItems.addAll(replaceIndex, parsed.items)
                    } else {
                        nextItems.addAll(parsed.items)
                    }
                    val nextTitle = if (curDraft.items.isEmpty() && (curDraft.title == "Custom meal" || curDraft.title == "Meal")) {
                        parsed.title.ifBlank { parsed.items.first().name }
                    } else {
                        curDraft.title
                    }
                    val nextDrink = DrinkInfo(
                        waterMl = curDraft.drink.waterMl + parsed.drink.waterMl,
                        caffeineMg = curDraft.drink.caffeineMg + parsed.drink.caffeineMg,
                    )
                    val next = curDraft.copy(
                        title = nextTitle,
                        items = nextItems,
                        drink = nextDrink,
                    )
                    _logSheet.update {
                        it.copy(
                            refining = false,
                            error = null,
                            draft = next,
                            liveTotals = MealMath.totals(next, catalog),
                        )
                    }
                    persistPendingDraft(
                        editingMealId = st.editingMealId,
                        draft = next,
                        editingFavoriteTemplateId = st.editingFavoriteTemplateId,
                    )
                    onSuccessClear()
                },
                onFailure = { err ->
                    _logSheet.update {
                        it.copy(refining = false, error = err.message ?: "Could not estimate ingredient")
                    }
                },
            )
        }
    }

    fun replaceDraftItemWithCatalogFood(index: Int, food: CatalogFood) {
        val st = _logSheet.value
        val cur = st.draft ?: return
        val oldItem = cur.items.getOrNull(index) ?: return
        val oldCategory = catalog[oldItem.catalogKey]?.category
        val keepOldGrams = oldItem.grams in 5.0..1000.0 && (
            oldCategory == food.category ||
                food.category !in setOf("fat_oil", "condiment")
            )
        val grams = if (keepOldGrams) oldItem.grams else food.defaultServingGrams()
        val n = food.nutrientsFor(grams)
        val replacement = MealItem(
            name = food.name,
            catalogKey = food.key,
            grams = grams,
            kcal = n[Nutrient.KCAL],
            proteinG = n[Nutrient.PROTEIN],
            carbsG = n[Nutrient.CARBS],
            fatG = n[Nutrient.FAT],
            fiberG = n[Nutrient.FIBER],
        )
        updateDraft { draft ->
            val updated = draft.items.toMutableList()
            if (index in updated.indices) {
                updated[index] = replacement
            }
            draft.copy(items = updated)
        }
    }

    fun updateDraft(transform: (MealDraft) -> MealDraft) {
        val st = _logSheet.value
        val cur = st.draft ?: return
        val next = transform(cur)
        _logSheet.update {
            it.copy(draft = next, liveTotals = MealMath.totals(next, catalog))
        }
        persistPendingDraft(
            editingMealId = st.editingMealId,
            draft = next,
            editingFavoriteTemplateId = st.editingFavoriteTemplateId,
        )
    }

    fun convertChipToIngredient(chipId: String) {
        updateDraft { cur -> MealMath.convertChipToIngredient(cur, chipId, catalog) }
    }

    fun addCatalogFoodToDraft(food: CatalogFood, grams: Double = food.defaultServingGrams()) {
        val n = food.nutrientsFor(grams)
        val newItem = MealItem(
            name = food.name,
            catalogKey = food.key,
            grams = grams,
            kcal = n[Nutrient.KCAL],
            proteinG = n[Nutrient.PROTEIN],
            carbsG = n[Nutrient.CARBS],
            fatG = n[Nutrient.FAT],
            fiberG = n[Nutrient.FIBER],
        )
        val st = _logSheet.value
        val cur = st.draft ?: MealDraft(title = food.name, mealType = inferMealTypeNow(), source = "text")
        val nextItems = cur.items + newItem
        val nextTitle = if (cur.items.isEmpty() && (cur.title == "Custom meal" || cur.title == "Meal")) {
            food.name
        } else {
            cur.title
        }
        val next = cur.copy(title = nextTitle, items = nextItems)
        _logSheet.update { it.copy(draft = next, liveTotals = MealMath.totals(next, catalog)) }
        persistPendingDraft(
            editingMealId = st.editingMealId,
            draft = next,
            editingFavoriteTemplateId = st.editingFavoriteTemplateId,
        )
    }

    fun commitDraftMeal(saveToFavorites: Boolean, onDone: () -> Unit) {
        val st = _logSheet.value
        val draft = st.draft ?: return
        viewModelScope.launch {
            if (st.editingFavoriteTemplateId != null) {
                repo.saveOrUpdateFavorite(draft, existingFavoriteId = st.editingFavoriteTemplateId)
                _snackbarMessage.value = "Updated \"${draft.title.ifBlank { "Favorite" }}\" in Favorites"
                _logSheet.value = LogMealUiState()
                restorePersistedDraft()
                onDone()
                return@launch
            }

            repo.saveMeal(
                existingId = st.editingMealId,
                date = _selectedDate.value,
                draft = draft,
                pendingThumbWebp = st.pendingThumbBytes,
            )
            if (saveToFavorites) {
                repo.saveOrUpdateFavorite(draft, existingFavoriteId = st.sourceFavoriteId)
            }
            if (st.editingMealId == null) {
                container.sessionStore.savePendingDraftJson(null)
            }
            _logSheet.value = LogMealUiState()
            if (st.editingMealId != null) {
                restorePersistedDraft()
            }
            onDone()
        }
    }

    fun deleteMeal(mealId: String) {
        viewModelScope.launch {
            repo.deleteMeal(mealId)
            _snackbarMessage.value = "Meal deleted"
        }
    }

    fun deleteFavorite(favId: String) {
        viewModelScope.launch { repo.deleteFavorite(favId) }
    }

    fun logCoachOptionQuick(option: CoachOptionDto) {
        val draft = MealDraft(
            title = option.title,
            mealType = inferMealTypeNow(),
            items = MealMath.resolveCatalogKeys(
                listOf(
                    MealItem(
                        name = option.title,
                        grams = 250.0,
                        kcal = option.kcal.toDouble(),
                        proteinG = option.proteinG.toDouble(),
                        carbsG = option.carbsG.toDouble(),
                        fatG = option.fatG.toDouble(),
                        fiberG = option.fiberG.toDouble(),
                    )
                ),
                catalog,
            ),
            source = "text",
            coachNote = option.why,
        )
        viewModelScope.launch {
            repo.saveMeal(existingId = null, date = _selectedDate.value, draft = draft)
            _snackbarMessage.value = "Logged ${option.title}"
        }
    }

    // ---- Coach Advisor Sheet -------------------------------------------------------------------

    fun requestCoachGap() {
        viewModelScope.launch {
            _coachSheet.value = CoachUiState(loading = true, activeMode = "gap")
            repo.askCoachWithAi("gap", null, null, buildCoachContext()).fold(
                onSuccess = { _coachSheet.value = CoachUiState(loading = false, activeMode = "gap", advice = it) },
                onFailure = { _coachSheet.value = CoachUiState(loading = false, activeMode = "gap", error = it.message) },
            )
        }
    }

    fun requestCoachAsk(question: String) {
        if (question.isBlank()) return
        viewModelScope.launch {
            _coachSheet.value = CoachUiState(loading = true, activeMode = "ask")
            repo.askCoachWithAi("ask", null, question.trim(), buildCoachContext()).fold(
                onSuccess = { _coachSheet.value = CoachUiState(loading = false, activeMode = "ask", advice = it) },
                onFailure = { _coachSheet.value = CoachUiState(loading = false, activeMode = "ask", error = it.message) },
            )
        }
    }

    fun requestCoachFromImageFile(file: File, mode: String, note: String) {
        viewModelScope.launch {
            _coachSheet.update { it.copy(loading = true, activeMode = mode, error = null) }
            val processed = container.thumbnailStore.processFromFile(file)
            runCatching { file.delete() }
            processed.fold(
                onSuccess = { cap ->
                    // Transiently forward JPEG base64 to Gemini; fridge/menu photos are never saved as thumbnails.
                    repo.askCoachWithAi(
                        mode = mode,
                        question = note.ifBlank { null },
                        context = buildCoachContext(),
                        imagesBase64 = listOf(cap.uploadJpegBase64),
                    ).fold(
                        onSuccess = {
                            _coachSheet.value = CoachUiState(loading = false, activeMode = mode, advice = it)
                        },
                        onFailure = {
                            _coachSheet.update { cur -> cur.copy(loading = false, activeMode = mode, error = it.message) }
                        },
                    )
                },
                onFailure = { err ->
                    _coachSheet.update { cur -> cur.copy(loading = false, activeMode = mode, error = err.message) }
                },
            )
        }
    }

    fun stageCoachCapturedFile(file: File) {
        viewModelScope.launch {
            _coachSheet.update { it.copy(stagingPhotosBusy = true, error = null) }
            val processed = container.thumbnailStore.processFromFile(file)
            runCatching { file.delete() }
            processed.fold(
                onSuccess = { cap ->
                    _coachSheet.update { cur ->
                        if (cur.stagedPhotos.size >= com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS) {
                            cur.copy(stagingPhotosBusy = false)
                        } else {
                            val item = com.tsuro.cals.ui.components.StagedPhoto(
                                id = java.util.UUID.randomUUID().toString(),
                                uploadJpegBase64 = cap.uploadJpegBase64,
                                thumbWebpBytes = cap.localThumbWebpBytes,
                            )
                            cur.copy(stagingPhotosBusy = false, stagedPhotos = cur.stagedPhotos + item)
                        }
                    }
                },
                onFailure = { err ->
                    _coachSheet.update { it.copy(stagingPhotosBusy = false, error = err.message ?: "Could not process photo") }
                },
            )
        }
    }

    fun stageCoachPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val existingCount = _coachSheet.value.stagedPhotos.size
            val slots = (com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS - existingCount).coerceAtLeast(0)
            if (slots == 0) {
                _snackbarMessage.value = "Up to ${com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS} photos can be scanned together"
                return@launch
            }
            if (uris.size > slots) {
                _snackbarMessage.value = "Added first $slots photo(s) (max ${com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS})"
            }
            _coachSheet.update { it.copy(stagingPhotosBusy = true, error = null) }
            val added = ArrayList<com.tsuro.cals.ui.components.StagedPhoto>()
            var lastErr: String? = null
            for (uri in uris.take(slots)) {
                container.thumbnailStore.processFromUri(uri).fold(
                    onSuccess = { cap ->
                        added += com.tsuro.cals.ui.components.StagedPhoto(
                            id = java.util.UUID.randomUUID().toString(),
                            uploadJpegBase64 = cap.uploadJpegBase64,
                            thumbWebpBytes = cap.localThumbWebpBytes,
                        )
                    },
                    onFailure = { err ->
                        lastErr = err.message ?: "Could not read image"
                    },
                )
            }
            _coachSheet.update { cur ->
                val merged = (cur.stagedPhotos + added).take(com.tsuro.cals.ui.components.MAX_UPLOAD_PHOTOS)
                cur.copy(
                    stagingPhotosBusy = false,
                    stagedPhotos = merged,
                    error = if (added.isEmpty()) lastErr else cur.error,
                )
            }
        }
    }

    fun removeCoachStagedPhoto(id: String) {
        _coachSheet.update { cur -> cur.copy(stagedPhotos = cur.stagedPhotos.filterNot { it.id == id }) }
    }

    fun clearCoachStagedPhotos() {
        _coachSheet.update { cur -> cur.copy(stagedPhotos = emptyList()) }
    }

    fun requestCoachFromStagedPhotos(mode: String, note: String) {
        val staged = _coachSheet.value.stagedPhotos
        if (staged.isEmpty()) return
        viewModelScope.launch {
            _coachSheet.update { it.copy(loading = true, activeMode = mode, error = null) }
            repo.askCoachWithAi(
                mode = mode,
                question = note.ifBlank { null },
                context = buildCoachContext(),
                imagesBase64 = staged.map { it.uploadJpegBase64 },
            ).fold(
                onSuccess = {
                    _coachSheet.value = CoachUiState(loading = false, activeMode = mode, advice = it)
                },
                onFailure = { err ->
                    // Preserve staged photos on failure so the user can retry in 1 tap
                    _coachSheet.update { cur -> cur.copy(loading = false, activeMode = mode, error = err.message) }
                },
            )
        }
    }

    private fun buildCoachContext(): CoachContextDto {
        val d = deckState.value
        val t = d.targets
        val ck = d.checkin
        val bioParts = buildList {
            ck?.sleepHours?.takeIf { it > 0.0 }?.let { hrs ->
                val tag = if (hrs < 6.5) " (short sleep — manage hunger/caffeine)" else ""
                add("Sleep ${hrs}h$tag")
            }
            ck?.restingHrBpm?.takeIf { it > 0 }?.let { add("RHR $it bpm") }
            ck?.hrvMs?.takeIf { it > 0.0 }?.let { add("HRV ${it.toInt()} ms") }
            ck?.steps?.takeIf { it > 0 }?.let { add("$it steps") }
            ck?.activeKcal?.takeIf { it > 0.0 }?.let { add("Active ${it.toInt()} kcal") }
        }
        return CoachContextDto(
            physiqueMode = d.profile?.physiqueMode ?: "maintain",
            trainingGoals = d.trainingGoals,
            isTrainingDay = t.isTrainingDay,
            isDeloadWeek = t.isDeloadWeek,
            remaining = RemainingBudgetDto(
                kcal = t.kcal - d.consumedKcal,
                proteinG = t.proteinG - d.consumedProteinG,
                carbsG = t.carbsG - d.consumedCarbsG,
                fatG = t.fatG - d.consumedFatG,
                fiberG = t.fiberG - d.consumedFiberG,
            ),
            customGoals = d.customGoals,
            microGaps = d.radar.topGaps.take(6).map {
                MicroGapDto(nutrient = it.nutrient.label, pctOfTarget = it.pctOfTarget)
            },
            recentMeals = d.meals.takeLast(6).map { it.entity.title },
            supplements = d.supplementStack.mapNotNull { Supplements.byId(it)?.label },
            todayWorkouts = d.trainingLoad.sessions.map { it.formatForCoachPrompt() },
            postWorkoutRecoveryNeeded = d.trainingLoad.postWorkoutSession != null,
            tendonRecoveryFocus = d.trainingLoad.tendonSynthesisActive,
            recoveryBiometrics = bioParts.takeIf { it.isNotEmpty() }?.joinToString(", "),
        )
    }

    private fun inferMealTypeNow(): String {
        val h = LocalTime.now().hour
        return when {
            h in 5..10 -> "breakfast"
            h in 11..14 -> "lunch"
            h in 17..21 -> "dinner"
            else -> "snack"
        }
    }
}
