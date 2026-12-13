package com.tsuro.cals.ui.sheets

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.DeckUiState
import com.tsuro.cals.ui.components.InAppCameraCapture
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsCarbs
import com.tsuro.cals.ui.theme.CalsDanger
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsFat
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsProtein
import com.tsuro.cals.ui.theme.CalsSurface

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoachAdvisorSheet(
    viewModel: CalsViewModel,
    deckState: DeckUiState,
    initialMode: String = "gap",
    onDismiss: () -> Unit,
) {
    val coachState by viewModel.coachSheet.collectAsState()
    var mode by remember { mutableStateOf(initialMode) }
    var question by remember { mutableStateOf("") }
    var photoNote by remember { mutableStateOf("") }

    LaunchedEffect(initialMode) {
        if (initialMode == "gap" && coachState.advice == null && !coachState.loading) {
            viewModel.requestCoachGap()
        }
    }

    SubViewSurface(
        title = "AI Nutrition Coach",
        onClose = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val remKcal = deckState.targets.kcal - deckState.consumedKcal
            val remP = deckState.targets.proteinG - deckState.consumedProteinG
            val remC = deckState.targets.carbsG - deckState.consumedCarbsG
            val remF = deckState.targets.fatG - deckState.consumedFatG
            Text(
                text = "Remaining today: $remKcal kcal · ${remP}g P · ${remC}g C · ${remF}g F",
                style = MaterialTheme.typography.bodySmall,
                color = CalsMuted,
            )
            val load = deckState.trainingLoad
            if (load.sessions.isNotEmpty() || load.tendonSynthesisActive) {
                val workoutLabel = buildList {
                    if (load.sessions.isNotEmpty()) {
                        add(load.sessions.joinToString(" + ") { if (it.isFromWeights) "Weights · ${it.title}" else it.title })
                    }
                    if (load.postWorkoutSession != null) add("post-workout recovery")
                    if (load.tendonSynthesisActive && !load.vitaminCCoveredForTendons) add("tendon Vit C cue")
                }.joinToString(" · ")
                if (workoutLabel.isNotEmpty()) {
                    Text(
                        text = "Training context: $workoutLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMint,
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "gap" to "Close Today's Gap",
                    "fridge" to "Scan Fridge",
                    "menu" to "Scan Menu",
                    "ask" to "Ask Coach",
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = mode == key,
                        onClick = { mode = key },
                        label = { Text(label) },
                    )
                }
            }

            when (mode) {
                "gap" -> {
                    Button(
                        onClick = { viewModel.requestCoachGap() },
                        enabled = !coachState.loading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Suggest Meals for Remaining Macros & Micros")
                    }
                }
                "fridge", "menu" -> {
                    InAppCameraCapture(
                        promptHint = if (mode == "fridge") {
                            "Snap fridge/pantry shelves (up to 5 photos · never stored)"
                        } else {
                            "Snap menu pages (up to 5 photos for macro-fitted picks)"
                        },
                        stagedPhotos = coachState.stagedPhotos,
                        processingPhotos = coachState.stagingPhotosBusy,
                        enabled = !coachState.loading,
                        analyzeButtonLabel = { count ->
                            if (count == 1) "Scan 1 Photo with Coach" else "Scan $count Photos Together"
                        },
                        onInstantCaptureFile = { file ->
                            viewModel.requestCoachFromImageFile(file, mode, photoNote)
                        },
                        onStageCapturedFile = { file ->
                            viewModel.stageCoachCapturedFile(file)
                        },
                        onStagePickedUris = { uris ->
                            viewModel.stageCoachPickedUris(uris)
                        },
                        onRemoveStagedPhoto = { id ->
                            viewModel.removeCoachStagedPhoto(id)
                        },
                        onClearStagedPhotos = {
                            viewModel.clearCoachStagedPhotos()
                        },
                        onAnalyzeStagedPhotos = {
                            viewModel.requestCoachFromStagedPhotos(mode, photoNote)
                        },
                    )
                    OutlinedTextField(
                        value = photoNote,
                        onValueChange = { photoNote = it.take(200) },
                        label = { Text("Optional note (e.g. 10 min max prep, post-workout)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                "ask" -> {
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it.take(400) },
                        label = { Text("Ask about timing, digestion, cravings, fiber…") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { viewModel.requestCoachAsk(question) },
                        enabled = !coachState.loading && question.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Ask Coach")
                    }
                }
            }

            if (coachState.loading) {
                Row(
                    modifier = Modifier.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("Coach is building tailored options…", color = CalsMuted)
                }
            }

            if (!coachState.error.isNullOrBlank()) {
                Text(
                    text = coachState.error!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            coachState.advice?.let { advice ->
                if (!advice.safetyNote.isNullOrBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = CalsDanger.copy(alpha = 0.14f)),
                        border = BorderStroke(1.dp, CalsDanger),
                    ) {
                        Text(
                            text = advice.safetyNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CalsDanger,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                Text(
                    text = advice.headline,
                    style = MaterialTheme.typography.titleMedium,
                )

                advice.options.forEach { opt ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = CalsElevated),
                        border = BorderStroke(1.dp, CalsBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = opt.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${opt.kcal} kcal",
                                    color = CalsMint,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (opt.description.isNotBlank()) {
                                Text(opt.description, style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("P ${opt.proteinG}g", color = CalsProtein, style = MaterialTheme.typography.labelMedium)
                                Text("C ${opt.carbsG}g", color = CalsCarbs, style = MaterialTheme.typography.labelMedium)
                                Text("F ${opt.fatG}g", color = CalsFat, style = MaterialTheme.typography.labelMedium)
                                Text("Fiber ${opt.fiberG}g", color = CalsMuted, style = MaterialTheme.typography.labelMedium)
                            }
                            if (opt.why.isNotBlank()) {
                                Text(opt.why, style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.logCoachOptionQuick(opt)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("+ Log This Meal")
                            }
                        }
                    }
                }

                if (advice.groceryPicks.isNotEmpty()) {
                    Text("Targeted Ingredient Picks", style = MaterialTheme.typography.titleSmall)
                    advice.groceryPicks.forEach { pick ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = CalsElevated),
                            border = BorderStroke(1.dp, CalsBorder),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(pick.ingredient, fontWeight = FontWeight.SemiBold, color = CalsMint)
                                Text(pick.reason, style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
