package com.tsuro.cals.ui.sheets

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tsuro.cals.health.HealthConnectAvailability
import com.tsuro.cals.health.PermissionsRationaleActivity
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.DeckUiState
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsDanger
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsSurface

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val FOCUS_TAGS = listOf("Hypertrophy", "Strength", "Climbing / Tendons", "Running / Cardio", "Body Recomp", "Longevity")
private val CUSTOM_PRESETS = listOf(
    "Hard stool — boost soluble fiber & hydration",
    "Loose stool — gentle soluble fiber, limit greasy meals",
    "High satiety dinner on cut",
    "Lactose sensitive",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanAndSettingsSheet(
    viewModel: CalsViewModel,
    deckState: DeckUiState,
    userEmail: String?,
    hcConnected: Boolean,
    hcAvailability: HealthConnectAvailability,
    onRequestHealthConnect: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val deleteBusy by viewModel.deleteBusy.collectAsState()
    val syncing by viewModel.syncing.collectAsState()
    val weightSync by viewModel.weightSyncStatus.collectAsState()
    val profile = deckState.profile

    var sex by remember(profile) { mutableStateOf(profile?.sex ?: "male") }
    var birthYearText by remember(profile) { mutableStateOf((profile?.birthYear ?: 1992).toString()) }
    var heightText by remember(profile) { mutableStateOf((profile?.heightCm ?: 178.0).toInt().toString()) }
    var physiqueMode by remember(profile) { mutableStateOf(profile?.physiqueMode ?: "maintain") }
    var weeklyRate by remember(profile) { mutableFloatStateOf((profile?.weeklyRatePct ?: 0.5).toFloat()) }
    var trainingMask by remember(profile) { mutableIntStateOf(profile?.trainingDaysMask ?: 21) }
    var isDeloadWeek by remember(profile) { mutableStateOf(profile?.isDeloadWeek ?: false) }
    var eveningReminder by remember(profile) { mutableStateOf(profile?.eveningReminderEnabled ?: false) }

    val trainingGoals = remember(deckState.trainingGoals) {
        mutableStateListOf<String>().apply { addAll(deckState.trainingGoals) }
    }
    var customGoalsText by remember(deckState.customGoals) {
        mutableStateOf(deckState.customGoals.joinToString("\n"))
    }
    var manualWeightText by remember(deckState.checkin?.scaleWeightKg) {
        mutableStateOf(deckState.checkin?.scaleWeightKg?.let { String.format("%.1f", it) }.orEmpty())
    }
    var confirmDeleteOpen by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        eveningReminder = granted
    }

    SubViewSurface(
        title = "Plan, Goals & Settings",
        onClose = onDismiss,
        bottomBar = {
            HorizontalDivider(color = CalsBorder)
            Surface(color = CalsSurface, modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val customList = customGoalsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        viewModel.updatePlanSettings(
                            sex = sex,
                            birthYear = birthYearText.toIntOrNull() ?: 1992,
                            heightCm = heightText.toDoubleOrNull() ?: 178.0,
                            physiqueMode = physiqueMode,
                            weeklyRatePct = weeklyRate.toDouble(),
                            trainingDaysMask = trainingMask,
                            isDeloadWeek = isDeloadWeek,
                            trainingGoals = trainingGoals.toList(),
                            customGoals = customList,
                            eveningReminderEnabled = eveningReminder,
                        )
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .height(50.dp),
                ) {
                    Text("Save Plan & Settings", fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Adaptive TDEE Telemetry & Smart-Scale Sync Card
            val hcWeightGranted by viewModel.hcWeightGranted.collectAsState()
            val t = deckState.targets
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.35f)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Adaptive TDEE", fontWeight = FontWeight.SemiBold)
                        Text("${t.tdeeKcal} kcal/day", color = CalsMint, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Prior: ${t.priorTdeeKcal} kcal · Empirical: ${t.observedTdeeKcal?.let { "$it kcal" } ?: "calibrating (needs 10d logs & 7d weights)"} · Confidence ${(t.confidence * 100).toInt()}% · Trend weight ${t.trendWeightKg} kg",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                    val hcLatestKg = weightSync.latestWeightKg
                    val scaleStatusText = when {
                        hcLatestKg != null -> {
                            val src = weightSync.latestSourceLabel?.let { " via $it" }.orEmpty()
                            val whenHc = if (weightSync.latestWeightDate == deckState.selectedDate) {
                                "today"
                            } else {
                                weightSync.latestWeightDate?.toString() ?: "recent"
                            }
                            "Health Connect scale: $hcLatestKg kg$src ($whenHc · ${weightSync.recordsCount} weigh-in${if (weightSync.recordsCount == 1) "" else "s"} synced)"
                        }
                        hcWeightGranted && !weightSync.errorMessage.isNullOrBlank() ->
                            "Health Connect weight read error: ${weightSync.errorMessage}"
                        hcWeightGranted -> {
                            val win = weightSync.lookbackDaysUsed.takeIf { it > 0L } ?: 29L
                            val fallbackManual = deckState.latestScaleWeightKg?.let { " Currently using manual $it kg." }.orEmpty()
                            "Health Connect Weight permission granted, but 0 weigh-ins found in Health Connect (last ${win}d). Make sure your smart-scale app (Withings, Garmin, Fitbit, Renpho, Samsung Health, etc.) has Weight write enabled in Health Connect.$fallbackManual"
                        }
                        hcConnected ->
                            "Weight read permission is off in Health Connect. Tap Grant Weight Access below to sync your smart scale."
                        else ->
                            "Connect Health Connect below to auto-import smart-scale weight."
                    }
                    Text(
                        text = scaleStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hcLatestKg != null) CalsMint else CalsMuted,
                    )

                    if (hcLatestKg != null &&
                        deckState.latestScaleWeightKg != null &&
                        kotlin.math.abs(deckState.latestScaleWeightKg - hcLatestKg) >= 0.1
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.syncScaleNow(clearManualOverrides = true) },
                            enabled = !syncing,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Use Health Connect scale ($hcLatestKg kg) instead of manual ${deckState.latestScaleWeightKg} kg")
                        }
                    }

                    if (hcAvailability != HealthConnectAvailability.NOT_SUPPORTED) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hcWeightGranted) {
                                OutlinedButton(
                                    onClick = { viewModel.syncScaleNow() },
                                    enabled = !syncing,
                                ) {
                                    Text(if (syncing) "Syncing…" else "Sync Scale Now")
                                }
                            } else {
                                OutlinedButton(onClick = onRequestHealthConnect) {
                                    Text("Grant Weight Access")
                                }
                            }
                            TextButton(onClick = onOpenHealthConnectSettings) {
                                Text("Open Health Connect")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = manualWeightText,
                            onValueChange = { manualWeightText = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                            label = { Text("Manual weight (${deckState.selectedDate}) kg") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                manualWeightText.toDoubleOrNull()?.let { viewModel.logScaleWeight(it) }
                            },
                            enabled = manualWeightText.toDoubleOrNull() != null,
                        ) {
                            Text("Save kg")
                        }
                    }
                }
            }

            // Physique & Training Schedule
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsBorder),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Physique & Training Carb Cycling", style = MaterialTheme.typography.titleMedium)

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("cut" to "Cut", "maintain" to "Maintain", "lean_gain" to "Lean Gain").forEach { (k, label) ->
                            FilterChip(
                                selected = physiqueMode == k,
                                onClick = { physiqueMode = k },
                                label = { Text(label) },
                            )
                        }
                    }

                    if (physiqueMode != "maintain") {
                        Text(
                            text = "Weekly rate: ${String.format("%.2f", weeklyRate)}% BW / week",
                            style = MaterialTheme.typography.bodySmall,
                            color = CalsMuted,
                        )
                        Slider(
                            value = weeklyRate,
                            onValueChange = { weeklyRate = it },
                            valueRange = if (physiqueMode == "cut") 0.25f..1.0f else 0.15f..0.5f,
                        )
                    }

                    val inferred = deckState.inferredWeightsSchedule
                    if (inferred != null && inferred.trainingDaysMask != 0) {
                        val srcLabel = if (inferred.weightsSessionsCount > 0) {
                            "Weights (${inferred.weightsSessionsCount} sessions)"
                        } else {
                            "Health Connect (${inferred.totalSessionsCount} sessions)"
                        }
                        OutlinedButton(
                            onClick = {
                                trainingMask = inferred.trainingDaysMask
                                inferred.detectedGoals.forEach { g ->
                                    if (g !in trainingGoals) trainingGoals.add(g)
                                }
                                viewModel.applyInferredWeightsSchedule(inferred)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Sync days & focus from $srcLabel")
                        }
                    }

                    Text("Scheduled training days (+18–22% carbs):", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DAYS.forEachIndexed { idx, label ->
                            val bit = 1 shl idx
                            FilterChip(
                                selected = (trainingMask and bit) != 0,
                                onClick = { trainingMask = trainingMask xor bit },
                                label = { Text(label) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Deload Week", fontWeight = FontWeight.Medium)
                            Text("Trims carbs -10% while keeping recovery protein locked", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                        }
                        Switch(checked = isDeloadWeek, onCheckedChange = { isDeloadWeek = it })
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FOCUS_TAGS.forEach { tag ->
                            val active = tag in trainingGoals
                            FilterChip(
                                selected = active,
                                onClick = { if (active) trainingGoals.remove(tag) else trainingGoals.add(tag) },
                                label = { Text(tag) },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = sex == "male", onClick = { sex = "male" }, label = { Text("Male") })
                        FilterChip(selected = sex == "female", onClick = { sex = "female" }, label = { Text("Female") })
                        OutlinedTextField(
                            value = birthYearText,
                            onValueChange = { birthYearText = it.filter(Char::isDigit).take(4) },
                            label = { Text("Year") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it.filter(Char::isDigit).take(3) },
                            label = { Text("cm") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Custom Bio-Feedback Goals (prompt-only context)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsBorder),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Custom Bio-Feedback & Digestion Goals", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "One per line. Shapes AI food & ingredient advice without altering numeric safety rules.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CUSTOM_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = customGoalsText.lines().any { it.trim().equals(preset, ignoreCase = true) },
                                onClick = {
                                    val lines = customGoalsText.lines().map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                                    val idx = lines.indexOfFirst { it.equals(preset, ignoreCase = true) }
                                    if (idx >= 0) lines.removeAt(idx) else lines.add(preset)
                                    customGoalsText = lines.joinToString("\n")
                                },
                                label = { Text(preset) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = customGoalsText,
                        onValueChange = { customGoalsText = it.take(600) },
                        placeholder = { Text("e.g. stool too hard — remind me about kiwi, oats & psyllium") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Health Connect & Evening Notification
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsBorder),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Android Health Connect", fontWeight = FontWeight.Medium)
                            Text(
                                text = when {
                                    hcConnected && hcWeightGranted -> "Connected · Weight, workouts & nutrition active"
                                    hcConnected -> "Connected · Weight read permission off"
                                    hcAvailability == HealthConnectAvailability.UPDATE_REQUIRED -> "Health Connect update required"
                                    hcAvailability == HealthConnectAvailability.NOT_SUPPORTED -> "Not supported on this device"
                                    else -> "Not connected"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hcConnected && hcWeightGranted) CalsMint else CalsMuted,
                            )
                        }
                        if (hcAvailability != HealthConnectAvailability.NOT_SUPPORTED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = onRequestHealthConnect) {
                                    Text(if (hcConnected) "Permissions" else "Connect")
                                }
                                if (hcConnected) {
                                    TextButton(onClick = onOpenHealthConnectSettings) {
                                        Text("Open HC")
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Evening Hydration Reminder (20:30)", fontWeight = FontWeight.Medium)
                            Text(
                                "Optional 1-tap Low / Enough / Plenty check-in if unanswered",
                                style = MaterialTheme.typography.bodySmall,
                                color = CalsMuted,
                            )
                        }
                        Switch(
                            checked = eveningReminder,
                            onCheckedChange = { wantEnabled ->
                                if (wantEnabled &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    eveningReminder = wantEnabled
                                }
                            },
                        )
                    }
                }
            }

            // Account & Mandatory Delete Account & Data
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsBorder),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Account: ${userEmail ?: "Signed in"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                viewModel.signOut()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Sign Out")
                        }
                        TextButton(
                            onClick = {
                                CustomTabsIntent.Builder().build()
                                    .launchUrl(context, Uri.parse(PermissionsRationaleActivity.PRIVACY_POLICY_URL))
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Privacy Policy")
                        }
                    }
                    OutlinedButton(
                        onClick = { confirmDeleteOpen = true },
                        enabled = !deleteBusy,
                        border = BorderStroke(1.dp, CalsDanger.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CalsDanger),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (deleteBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Delete Account & Data")
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }

    if (confirmDeleteOpen) {
        AlertDialog(
            onDismissRequest = { confirmDeleteOpen = false },
            title = { Text("Delete Account & All Data?") },
            text = {
                Text(
                    "This permanently deletes your Cals account, profile, meal logs, favorites, daily check-ins, and on-device meal thumbnails. This action cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteOpen = false
                        viewModel.deleteAccount(onDeleted = onDismiss)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CalsDanger),
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteOpen = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
