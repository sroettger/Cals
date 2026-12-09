package com.tsuro.cals.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tsuro.cals.domain.SyncedWorkoutSession
import com.tsuro.cals.domain.WEIGHTS_PACKAGE
import com.tsuro.cals.domain.WorkoutModality
import com.tsuro.cals.health.HealthConnectAvailability
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.DeckUiState
import com.tsuro.cals.ui.MealCardModel
import com.tsuro.cals.ui.sheets.CoachAdvisorSheet
import com.tsuro.cals.ui.sheets.LogMealSheet
import com.tsuro.cals.ui.sheets.MicronutrientRadarSheet
import com.tsuro.cals.ui.sheets.PlanAndSettingsSheet
import com.tsuro.cals.ui.theme.CalsBackground
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsCarbs
import com.tsuro.cals.ui.theme.CalsDanger
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsFat
import com.tsuro.cals.ui.theme.CalsFiber
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsProtein
import com.tsuro.cals.ui.theme.CalsSurface
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private enum class ActiveSheet {
    NONE,
    LOG_MEAL,
    COACH,
    RADAR,
    SETTINGS,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeckScreen(
    viewModel: CalsViewModel,
    deckState: DeckUiState,
    userEmail: String?,
    hcConnected: Boolean,
    hcAvailability: HealthConnectAvailability,
    onRequestHealthConnect: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val syncing by viewModel.syncing.collectAsState()
    val snackMsg by viewModel.snackbarMessage.collectAsState()
    val logState by viewModel.logSheet.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var coachInitialMode by remember { mutableStateOf("gap") }

    val weightsLaunchIntent = remember(context) {
        runCatching { context.packageManager.getLaunchIntentForPackage(WEIGHTS_PACKAGE) }.getOrNull()
    }

    LaunchedEffect(snackMsg) {
        val m = snackMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(m)
        viewModel.consumeSnackbar()
    }

    val hasUnsavedDraft = logState.draft != null &&
        logState.editingMealId == null &&
        logState.editingFavoriteTemplateId == null

    val load = deckState.trainingLoad
    val showWeightsTrainingCard = load.sessions.isNotEmpty() ||
        load.tendonSynthesisActive ||
        (deckState.isToday && deckState.targets.isTrainingDay && weightsLaunchIntent != null)

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = CalsBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = {
                        viewModel.prepareNewMealEntry()
                        activeSheet = ActiveSheet.LOG_MEAL
                    },
                    containerColor = CalsMint,
                    contentColor = Color(0xFF062317),
                    icon = { Icon(Icons.Outlined.AddAPhoto, contentDescription = null) },
                    text = {
                        Text(
                            if (hasUnsavedDraft) "Resume Meal" else "Log Meal",
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
            },
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    DeckTopBar(
                        deckState = deckState,
                        syncing = syncing,
                        hcConnected = hcConnected,
                        onPrevDay = { viewModel.stepDate(-1) },
                        onNextDay = { viewModel.stepDate(1) },
                        onTodayTap = { viewModel.jumpToToday() },
                        onToggleTrainingDay = { viewModel.cycleTrainingDayOverride() },
                        onRefresh = { viewModel.refreshAll() },
                        onOpenSettings = { activeSheet = ActiveSheet.SETTINGS },
                    )
                }

                if (hasUnsavedDraft) {
                    item {
                        val draft = logState.draft!!
                        val kcal = logState.liveTotals[com.tsuro.cals.domain.Nutrient.KCAL].toInt()
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.prepareNewMealEntry()
                                    activeSheet = ActiveSheet.LOG_MEAL
                                },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = CalsSurface),
                            border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.6f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Unsaved draft: ${draft.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = CalsMint,
                                    )
                                    Text(
                                        text = "$kcal kcal · Tap to finish reviewing & save",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CalsMuted,
                                    )
                                }
                                TextButton(
                                    onClick = { viewModel.discardDraft() }
                                ) {
                                    Text("Discard", color = CalsDanger)
                                }
                            }
                        }
                    }
                }

                item {
                    MacroBudgetCard(
                        deckState = deckState,
                        onOpenWeightSettings = { activeSheet = ActiveSheet.SETTINGS },
                    )
                }

                if (showWeightsTrainingCard) {
                    item {
                        WeightsTrainingCard(
                            deckState = deckState,
                            canOpenWeights = weightsLaunchIntent != null,
                            onOpenWeights = {
                                weightsLaunchIntent?.let { intent ->
                                    runCatching { context.startActivity(intent) }
                                }
                            },
                            onSolvePostWorkoutMeal = {
                                viewModel.requestCoachGap()
                                coachInitialMode = "gap"
                                activeSheet = ActiveSheet.COACH
                            },
                        )
                    }
                }

                if (deckState.showHydrationPrompt) {
                    item {
                        HydrationCheckinCard(
                            onSelect = { status -> viewModel.setHydrationStatus(status) }
                        )
                    }
                }

                item {
                    CoachAndRadarRow(
                        deckState = deckState,
                        onOpenCoach = { mode ->
                            coachInitialMode = mode
                            activeSheet = ActiveSheet.COACH
                        },
                        onOpenRadar = { activeSheet = ActiveSheet.RADAR },
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Meals", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${deckState.meals.size} logged",
                            style = MaterialTheme.typography.bodySmall,
                            color = CalsMuted,
                        )
                    }
                }

                if (deckState.meals.isEmpty()) {
                    item {
                        EmptyMealsCard(
                            onLogTap = {
                                viewModel.prepareNewMealEntry()
                                activeSheet = ActiveSheet.LOG_MEAL
                            },
                            onCoachFridgeTap = {
                                coachInitialMode = "fridge"
                                activeSheet = ActiveSheet.COACH
                            },
                        )
                    }
                } else {
                    items(deckState.meals, key = { it.entity.id }) { card ->
                        val isFavorited = deckState.favorites.any {
                            it.title.trim().equals(card.entity.title.trim(), ignoreCase = true)
                        }
                        MealTimelineCard(
                            card = card,
                            isFavorited = isFavorited,
                            onFavoriteClick = { viewModel.saveMealCardToFavorites(card) },
                            onClick = {
                                viewModel.openMealForEdit(card)
                                activeSheet = ActiveSheet.LOG_MEAL
                            },
                        )
                    }
                }
            }
        }

        when (activeSheet) {
            ActiveSheet.LOG_MEAL -> LogMealSheet(
                viewModel = viewModel,
                favorites = deckState.favorites,
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
            ActiveSheet.COACH -> CoachAdvisorSheet(
                viewModel = viewModel,
                deckState = deckState,
                initialMode = coachInitialMode,
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
            ActiveSheet.RADAR -> MicronutrientRadarSheet(
                radar = deckState.radar,
                selectedSupplements = deckState.supplementStack,
                onToggleSupplement = { viewModel.toggleSupplement(it) },
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
            ActiveSheet.SETTINGS -> PlanAndSettingsSheet(
                viewModel = viewModel,
                deckState = deckState,
                userEmail = userEmail,
                hcConnected = hcConnected,
                hcAvailability = hcAvailability,
                onRequestHealthConnect = onRequestHealthConnect,
                onOpenHealthConnectSettings = onOpenHealthConnectSettings,
                onDismiss = { activeSheet = ActiveSheet.NONE },
            )
            ActiveSheet.NONE -> Unit
        }
    }
}

@Composable
private fun DeckTopBar(
    deckState: DeckUiState,
    syncing: Boolean,
    hcConnected: Boolean,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onTodayTap: () -> Unit,
    onToggleTrainingDay: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val dateLabel = if (deckState.isToday) {
        "Today"
    } else {
        deckState.selectedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    }
    val t = deckState.targets
    val load = deckState.trainingLoad
    val dayBadgeText = when {
        t.isDeloadWeek && t.isTrainingDay -> "DELOAD · LIFT"
        t.isDeloadWeek -> "DELOAD · REST"
        t.isTrainingDay && load.primaryModality == WorkoutModality.HEAVY_LOWER_OR_VO2 ->
            if (load.hasWeightsSession) "WEIGHTS · LOWER/VO₂" else "LOWER / VO₂"
        t.isTrainingDay && load.primaryModality == WorkoutModality.CLIMBING -> "CLIMBING DAY"
        t.isTrainingDay && load.hasWeightsSession -> "WEIGHTS · LIFT"
        t.isTrainingDay -> "TRAINING DAY"
        load.primaryModality == WorkoutModality.FINGERBOARD -> "REST · FINGERS"
        load.primaryModality == WorkoutModality.RECOVERY_CARDIO -> "REST · Z2"
        else -> "REST DAY"
    }
    val dayBadgeColor = when {
        t.isTrainingDay -> CalsCarbs
        load.primaryModality == WorkoutModality.FINGERBOARD -> CalsMint
        else -> CalsMuted
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevDay) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous day")
            }
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onTodayTap),
            )
            IconButton(onClick = onNextDay, enabled = !deckState.isToday) {
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = "Next day",
                    tint = if (deckState.isToday) CalsBorder else MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = dayBadgeColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, dayBadgeColor.copy(alpha = 0.45f)),
                modifier = Modifier.clickable(onClick = onToggleTrainingDay),
            ) {
                Text(
                    text = dayBadgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = dayBadgeColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            IconButton(onClick = onRefresh) {
                Icon(
                    Icons.Outlined.Sync,
                    contentDescription = "Sync",
                    tint = when {
                        syncing -> CalsMint
                        hcConnected -> CalsMint.copy(alpha = 0.8f)
                        else -> CalsMuted
                    },
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = "Settings")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroBudgetCard(
    deckState: DeckUiState,
    onOpenWeightSettings: () -> Unit,
) {
    val t = deckState.targets
    val remKcal = t.kcal - deckState.consumedKcal
    val overBudget = remKcal < 0
    val kcalProgress = (deckState.consumedKcal.toFloat() / t.kcal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = CalsSurface),
        border = BorderStroke(1.dp, CalsBorder),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        text = if (overBudget) "${-remKcal} kcal over" else "$remKcal kcal left",
                        style = MaterialTheme.typography.headlineLarge,
                        color = if (overBudget) CalsDanger else CalsMint,
                    )
                    Text(
                        text = "${deckState.consumedKcal} / ${t.kcal} kcal · TDEE ${t.tdeeKcal}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                }
                val scaleKg = deckState.latestScaleWeightKg
                val weightBadgeText = when {
                    scaleKg != null && kotlin.math.abs(scaleKg - t.trendWeightKg) >= 0.1 ->
                        "$scaleKg kg · ${t.trendWeightKg} trend"
                    scaleKg != null ->
                        "$scaleKg kg scale"
                    else ->
                        "${t.trendWeightKg} kg est."
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CalsElevated,
                    border = BorderStroke(1.dp, CalsBorder),
                    modifier = Modifier.clickable(onClick = onOpenWeightSettings),
                ) {
                    Text(
                        text = weightBadgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (scaleKg != null) CalsMint else CalsMuted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(9.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(CalsElevated),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(kcalProgress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (overBudget) CalsDanger else CalsMint),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MacroMiniBar(
                    label = "Protein",
                    consumed = deckState.consumedProteinG,
                    target = t.proteinG,
                    color = CalsProtein,
                    modifier = Modifier.weight(1f),
                )
                MacroMiniBar(
                    label = "Carbs",
                    consumed = deckState.consumedCarbsG,
                    target = t.carbsG,
                    color = CalsCarbs,
                    modifier = Modifier.weight(1f),
                )
                MacroMiniBar(
                    label = "Fat",
                    consumed = deckState.consumedFatG,
                    target = t.fatG,
                    color = CalsFat,
                    modifier = Modifier.weight(1f),
                )
                MacroMiniBar(
                    label = "Fiber",
                    consumed = deckState.consumedFiberG,
                    target = t.fiberG,
                    color = CalsFiber,
                    modifier = Modifier.weight(1f),
                )
            }

            val ck = deckState.checkin
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Drinks ${deckState.consumedWaterMl}/${t.waterMl}ml",
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
                ck?.hydrationStatus?.let { hs ->
                    Text(
                        text = "Hydration: ${hs.replaceFirstChar(Char::uppercase)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMint,
                    )
                }
                if (ck?.scaleWeightKg != null && ck.scaleWeightKg > 0) {
                    Text(
                        text = "Scale ${ck.scaleWeightKg}kg",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMint,
                    )
                } else if (deckState.latestScaleWeightKg != null) {
                    Text(
                        text = "Scale ${deckState.latestScaleWeightKg}kg",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                }
                ck?.steps?.takeIf { it > 0 }?.let { steps ->
                    Text("$steps steps", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                }
                ck?.activeKcal?.takeIf { it > 0 }?.let { kcal ->
                    Text("Active ${kcal.roundToInt()}kcal", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                }
                ck?.sleepHours?.takeIf { it > 0 }?.let { sleep ->
                    Text(
                        text = "Sleep ${sleep}h",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sleep < 6.5) CalsCarbs else CalsMuted,
                    )
                }
                ck?.restingHrBpm?.takeIf { it > 0 }?.let { rhr ->
                    Text("RHR ${rhr}bpm", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                }
                ck?.hrvMs?.takeIf { it > 0 }?.let { hrv ->
                    Text("HRV ${hrv.toInt()}ms", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeightsTrainingCard(
    deckState: DeckUiState,
    canOpenWeights: Boolean,
    onOpenWeights: () -> Unit,
    onSolvePostWorkoutMeal: () -> Unit,
) {
    val load = deckState.trainingLoad
    val t = deckState.targets
    val borderColor = when {
        load.postWorkoutSession != null -> CalsMint.copy(alpha = 0.65f)
        load.primaryModality == WorkoutModality.HEAVY_LOWER_OR_VO2 -> CalsCarbs.copy(alpha = 0.45f)
        else -> CalsBorder
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CalsSurface),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (load.hasWeightsSession || canOpenWeights) "Weights & Training" else "Training & Recovery",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (canOpenWeights) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = CalsElevated,
                        border = BorderStroke(1.dp, CalsBorder),
                        modifier = Modifier.clickable(onClick = onOpenWeights),
                    ) {
                        Text(
                            text = "Open Weights ↗",
                            style = MaterialTheme.typography.labelMedium,
                            color = CalsMint,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (load.sessions.isEmpty() && deckState.isToday && t.isTrainingDay) {
                Text(
                    text = "Scheduled training day · Carbs boosted to ${t.carbsG}g & fluids to ${t.waterMl}ml. Your completed Weights session will appear here automatically via Health Connect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
            }

            load.sessions.forEach { session ->
                WorkoutSessionRow(session = session)
            }

            load.postWorkoutSession?.let { post ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CalsMint.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.35f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Post-workout recovery (${load.minutesSincePostWorkout}m ago)",
                            style = MaterialTheme.typography.titleSmall,
                            color = CalsMint,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Aim for ~35–40g leucine-rich protein + carbs next to refuel ${post.title}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CalsMuted,
                        )
                        OutlinedButton(
                            onClick = onSolvePostWorkoutMeal,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("Post-Workout Meal Ideas", color = CalsMint)
                        }
                    }
                }
            }

            if (load.tendonSynthesisActive) {
                val vitCInt = load.vitaminCMgToday.roundToInt()
                val covered = load.vitaminCCoveredForTendons
                val cueColor = if (covered) CalsMint else CalsCarbs
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cueColor.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, cueColor.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = if (covered) {
                            "✓ Finger & tendon synthesis covered ($vitCInt mg Vitamin C logged) · keep daily protein on target."
                        } else {
                            "Tendon / Finger Load ($vitCInt/50 mg Vitamin C today): pair ~15g collagen or protein with kiwi, citrus, berries, or bell pepper."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (covered) CalsMint else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutSessionRow(session: SyncedWorkoutSession) {
    val badgeColor = when (session.modality) {
        WorkoutModality.HEAVY_LOWER_OR_VO2 -> CalsCarbs
        WorkoutModality.UPPER_STRENGTH -> CalsProtein
        WorkoutModality.CLIMBING, WorkoutModality.FINGERBOARD -> CalsMint
        WorkoutModality.RECOVERY_CARDIO -> CalsMuted
    }
    val metaText = buildList {
        if (session.durationMin > 0) add("${session.durationMin} min")
        session.activeKcal?.takeIf { it > 0 }?.let { add("$it kcal") }
        if (session.endEpochMs > 0L) {
            val timeStr = runCatching {
                Instant.ofEpochMilli(session.endEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm"))
            }.getOrNull()
            if (timeStr != null) add(timeStr)
        }
    }.joinToString(" · ")

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CalsElevated,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (session.isFromWeights) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = CalsMint.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = "WEIGHTS",
                                style = MaterialTheme.typography.labelSmall,
                                color = CalsMint,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = session.modalityBadge(),
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
            }
            Text(
                text = session.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            session.highlights?.takeIf { it.isNotBlank() }?.let { notes ->
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
            }
        }
    }
}

@Composable
private fun MacroMiniBar(
    label: String,
    consumed: Int,
    target: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val pct = (consumed.toFloat() / target.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = CalsMuted)
        Text(
            text = "${consumed}/${target}g",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(CalsElevated),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(pct)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        }
    }
}

@Composable
private fun HydrationCheckinCard(onSelect: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CalsSurface),
        border = BorderStroke(1.dp, CalsCarbs.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Did you drink enough today?", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "One tap calibrates evening hydration without logging every glass of water.",
                style = MaterialTheme.typography.bodySmall,
                color = CalsMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("low" to "Low", "enough" to "Enough", "plenty" to "Plenty").forEach { (key, label) ->
                    FilterChip(
                        selected = false,
                        onClick = { onSelect(key) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoachAndRadarRow(
    deckState: DeckUiState,
    onOpenCoach: (String) -> Unit,
    onOpenRadar: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Proactive AI Coach card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = CalsMint, modifier = Modifier.size(18.dp))
                    Text("What should I eat next?", style = MaterialTheme.typography.titleMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "gap" to "Close Macro Gap",
                        "fridge" to "Snap Fridge",
                        "menu" to "Snap Menu",
                        "ask" to "Ask Coach",
                    ).forEach { (mode, label) ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = CalsElevated,
                            border = BorderStroke(1.dp, CalsBorder),
                            modifier = Modifier.clickable { onOpenCoach(mode) },
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }

        // 7-Day Micronutrient Radar Summary Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenRadar),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = CalsCarbs, modifier = Modifier.size(18.dp))
                        Text("7-Day Micronutrients & Stack", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Open →", style = MaterialTheme.typography.labelMedium, color = CalsMint)
                }

                val gaps = deckState.radar.topGaps.take(3)
                val summary = when {
                    deckState.radar.activeDays == 0 ->
                        "Tracks 24 vitamins, electrolytes & minerals + daily supplements."
                    gaps.isEmpty() ->
                        "All tracked micronutrients ≥85% across ${deckState.radar.activeDays} day(s)."
                    else ->
                        "Watch: " + gaps.joinToString(" · ") { "${it.nutrient.label} ${it.pctOfTarget}%" }
                }
                Text(summary, style = MaterialTheme.typography.bodySmall, color = CalsMuted)
            }
        }
    }
}

@Composable
private fun EmptyMealsCard(
    onLogTap: () -> Unit,
    onCoachFridgeTap: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onLogTap),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CalsSurface),
        border = BorderStroke(1.dp, CalsBorder),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("No meals logged yet", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Snap a plate, nutrition label, or describe your meal. Need ideas? Tap 'Snap Fridge' above and Cals will build a meal around today's budget.",
                style = MaterialTheme.typography.bodySmall,
                color = CalsMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = true, onClick = onLogTap, label = { Text("+ Log First Meal") })
                FilterChip(selected = false, onClick = onCoachFridgeTap, label = { Text("Snap Fridge") })
            }
        }
    }
}

@Composable
private fun MealTimelineCard(
    card: MealCardModel,
    isFavorited: Boolean,
    onFavoriteClick: () -> Unit,
    onClick: () -> Unit,
) {
    val m = card.entity
    val timeStr = remember(m.loggedAtEpochMs) {
        Instant.ofEpochMilli(m.loggedAtEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = CalsSurface),
        border = BorderStroke(1.dp, CalsBorder),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (card.thumbFile != null) {
                AsyncImage(
                    model = card.thumbFile,
                    contentDescription = m.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CalsElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Restaurant, contentDescription = null, tint = CalsMint)
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = m.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${m.calories.toInt()} kcal",
                        color = CalsMint,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Text(
                    text = "${m.mealType.replaceFirstChar(Char::uppercase)} · $timeStr · " +
                        "P ${m.proteinG.toInt()}g · C ${m.carbsG.toInt()}g · F ${m.fatG.toInt()}g",
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )

                if (!m.coachNote.isNullOrBlank()) {
                    Text(
                        text = m.coachNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsCarbs.copy(alpha = 0.9f),
                        maxLines = 2,
                    )
                }
            }

            IconButton(onClick = onFavoriteClick) {
                Icon(
                    imageVector = if (isFavorited) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = if (isFavorited) "Update Favorite" else "Save to Favorites",
                    tint = if (isFavorited) CalsMint else CalsMuted,
                )
            }
        }
    }
}
