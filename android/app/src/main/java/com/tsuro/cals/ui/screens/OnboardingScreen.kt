package com.tsuro.cals.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tsuro.cals.health.HealthConnectAvailability
import com.tsuro.cals.ui.DeckUiState
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsSurface

private val DAY_LABELS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val GOAL_PRESETS = listOf("Hypertrophy", "Strength", "Climbing / Tendons", "Running / Cardio", "Body Recomp", "Longevity")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    deckState: DeckUiState,
    hcConnected: Boolean,
    hcAvailability: HealthConnectAvailability,
    onRequestHealthConnect: () -> Unit,
    onFinish: (
        sex: String,
        birthYear: Int,
        heightCm: Double,
        weightKg: Double,
        physiqueMode: String,
        weeklyRatePct: Double,
        trainingDaysMask: Int,
        trainingGoals: List<String>,
        customGoalText: String,
    ) -> Unit,
) {
    var sex by remember { mutableStateOf("male") }
    var birthYearText by remember { mutableStateOf("1992") }
    var heightText by remember { mutableStateOf("178") }
    var weightText by remember { mutableStateOf("78.0") }
    var physiqueMode by remember { mutableStateOf("maintain") }
    var weeklyRate by remember { mutableFloatStateOf(0.5f) }
    var trainingMask by remember { mutableIntStateOf(21) } // Mon/Wed/Fri
    val selectedGoals = remember { mutableStateListOf("Hypertrophy", "Strength") }
    var customGoalText by remember { mutableStateOf("") }

    // Pre-fill weight if Health Connect already provided a scale reading
    LaunchedEffect(deckState.checkin?.scaleWeightKg) {
        val hcW = deckState.checkin?.scaleWeightKg
        if (hcW != null && hcW > 30.0) {
            weightText = String.format("%.1f", hcW)
        }
    }

    // Auto-prefill recurring workout days & focus if Weights / Health Connect workout history exists
    LaunchedEffect(deckState.inferredWeightsSchedule) {
        val inferred = deckState.inferredWeightsSchedule ?: return@LaunchedEffect
        if (inferred.trainingDaysMask != 0) {
            trainingMask = inferred.trainingDaysMask
        }
        inferred.detectedGoals.forEach { g ->
            if (g !in selectedGoals) selectedGoals.add(g)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Calibrate your coach",
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = "Starts with an evidence-based prior today, then adapts automatically to your real 14-day weight & intake trend.",
            style = MaterialTheme.typography.bodyMedium,
            color = CalsMuted,
        )

        if (hcAvailability != HealthConnectAvailability.NOT_SUPPORTED) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CalsSurface),
                border = BorderStroke(1.dp, if (hcConnected) CalsMint.copy(alpha = 0.5f) else CalsBorder),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (hcConnected) "Health Connect linked" else "Two-way Health Connect (recommended)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Reads weight, workouts, steps & sleep; writes logged meals and hydration back to Android Health Connect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                    if (!hcConnected) {
                        OutlinedButton(onClick = onRequestHealthConnect) {
                            Text(
                                if (hcAvailability == HealthConnectAvailability.UPDATE_REQUIRED) {
                                    "Install / Update Health Connect"
                                } else {
                                    "Connect Health Connect"
                                }
                            )
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Baseline biometrics", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = sex == "male",
                        onClick = { sex = "male" },
                        label = { Text("Male targets") },
                    )
                    FilterChip(
                        selected = sex == "female",
                        onClick = { sex = "female" },
                        label = { Text("Female targets") },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = birthYearText,
                        onValueChange = { birthYearText = it.filter(Char::isDigit).take(4) },
                        label = { Text("Birth year") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                        label = { Text("Height (cm)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it.filter { c -> c.isDigit() || c == '.' }.take(5) },
                        label = { Text("Weight (kg)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Physique & training schedule", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "cut" to "Cut",
                        "maintain" to "Maintain",
                        "lean_gain" to "Lean Gain",
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = physiqueMode == key,
                            onClick = {
                                physiqueMode = key
                                weeklyRate = if (key == "lean_gain") 0.25f else 0.5f
                            },
                            label = { Text(label) },
                        )
                    }
                }

                if (physiqueMode != "maintain") {
                    Text(
                        text = "Weekly pace: ${String.format("%.2f", weeklyRate)}% body weight / wk",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                    Slider(
                        value = weeklyRate,
                        onValueChange = { weeklyRate = it },
                        valueRange = if (physiqueMode == "cut") 0.25f..1.0f else 0.15f..0.5f,
                    )
                }

                Text("Scheduled lifting / training days (carbs cycle higher on these days):", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DAY_LABELS.forEachIndexed { idx, label ->
                        val bit = 1 shl idx
                        val active = (trainingMask and bit) != 0
                        FilterChip(
                            selected = active,
                            onClick = { trainingMask = trainingMask xor bit },
                            label = { Text(label) },
                        )
                    }
                }

                Text("Training focus:", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GOAL_PRESETS.forEach { g ->
                        val selected = g in selectedGoals
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (selected) selectedGoals.remove(g) else selectedGoals.add(g)
                            },
                            label = { Text(g) },
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CalsSurface),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Personal bio-feedback or digestion goals (optional)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "E.g. \"stool is too hard\", \"bloated after dairy\", \"high satiety on dinner\", \"low FODMAP\". Used strictly to tailor food & ingredient advice.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
                OutlinedTextField(
                    value = customGoalText,
                    onValueChange = { customGoalText = it.take(400) },
                    placeholder = { Text("One goal per line (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        Button(
            onClick = {
                onFinish(
                    sex,
                    birthYearText.toIntOrNull() ?: 1992,
                    heightText.toDoubleOrNull() ?: 178.0,
                    weightText.toDoubleOrNull() ?: 78.0,
                    physiqueMode,
                    weeklyRate.toDouble(),
                    trainingMask,
                    selectedGoals.toList(),
                    customGoalText,
                )
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            Text("Start Tracking & Coaching", fontWeight = FontWeight.SemiBold)
        }
    }
}
