package com.tsuro.cals.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tsuro.cals.data.local.FavoriteMealEntity
import com.tsuro.cals.domain.MealDraft
import com.tsuro.cals.domain.Nutrient
import com.tsuro.cals.domain.NutrientAmounts
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.components.InAppCameraCapture
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsCarbs
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsFat
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsProtein
import com.tsuro.cals.ui.theme.CalsSurface
import kotlin.math.roundToInt

private val MEAL_TYPE_OPTIONS = listOf("breakfast", "lunch", "dinner", "snack")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogMealSheet(
    viewModel: CalsViewModel,
    favorites: List<FavoriteMealEntity>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val state by viewModel.logSheet.collectAsState()

    ModalBottomSheet(
        onDismissRequest = {
            viewModel.resetLogSheet()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = CalsSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.draft == null) {
                CaptureInputStep(
                    viewModel = viewModel,
                    analyzing = state.analyzing,
                    error = state.error,
                    favorites = favorites,
                )
            } else {
                InteractiveReviewCard(
                    viewModel = viewModel,
                    draft = state.draft!!,
                    totals = state.liveTotals,
                    isEditing = state.editingMealId != null,
                    onSaved = onDismiss,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptureInputStep(
    viewModel: CalsViewModel,
    analyzing: Boolean,
    error: String?,
    favorites: List<FavoriteMealEntity>,
) {
    var inputTab by remember { mutableStateOf("photo") }
    var extraNote by remember { mutableStateOf("") }
    var textDescription by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Log Meal", style = MaterialTheme.typography.headlineSmall)
        TextButton(onClick = { viewModel.startBlankManualDraft() }) {
            Text("+ Manual USDA")
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "photo" to "Food Photo",
            "label" to "Nutrition Label",
            "text" to "Describe",
            "favorites" to "Favorites (${favorites.size})",
        ).forEach { (key, label) ->
            FilterChip(
                selected = inputTab == key,
                onClick = { inputTab = key },
                enabled = !analyzing,
                label = { Text(label) },
            )
        }
    }

    if (!error.isNullOrBlank()) {
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }

    if (analyzing) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CalsElevated),
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                Column {
                    Text("Analyzing ingredients & portions…", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Mapping foods to USDA micronutrient catalog",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                }
            }
        }
        return
    }

    when (inputTab) {
        "photo", "label" -> {
            InAppCameraCapture(
                promptHint = if (inputTab == "photo") {
                    "Frame plate + utensils for portion scale"
                } else {
                    "Frame nutrition facts panel clearly"
                },
                onCapturedFile = { file ->
                    viewModel.analyzeCapturedFile(file, inputTab, extraNote)
                },
                onPickedUri = { uri ->
                    viewModel.analyzePickedUri(uri, inputTab, extraNote)
                },
            )
            OutlinedTextField(
                value = extraNote,
                onValueChange = { extraNote = it.take(250) },
                label = { Text("Optional context (e.g. cooked in butter, 2 servings)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        "text" -> {
            OutlinedTextField(
                value = textDescription,
                onValueChange = { textDescription = it.take(600) },
                label = { Text("What did you eat & drink?") },
                placeholder = { Text("e.g. 180g grilled salmon, 200g jasmine rice, steamed broccoli, espresso") },
                minLines = 3,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { viewModel.analyzeTextDescription(textDescription) },
                enabled = textDescription.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Analyze with Coach")
            }
        }
        "favorites" -> {
            if (favorites.isEmpty()) {
                Text(
                    text = "No favorite meals saved yet. Check 'Save to Favorites' on any meal review card for one-tap logging.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CalsMuted,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    favorites.forEach { fav ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.loadFavoriteIntoDraft(fav) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = CalsElevated),
                            border = BorderStroke(1.dp, CalsBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fav.title, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Used ${fav.useCount}× · Tap to review & log",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CalsMuted,
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteFavorite(fav.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove", tint = CalsMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteractiveReviewCard(
    viewModel: CalsViewModel,
    draft: MealDraft,
    totals: NutrientAmounts,
    isEditing: Boolean,
    onSaved: () -> Unit,
) {
    var saveFavorite by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchHits = remember(searchQuery) {
        if (searchQuery.length >= 2) viewModel.catalog.search(searchQuery, limit = 5) else emptyList()
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isEditing) "Edit Meal" else "Review Meal",
            style = MaterialTheme.typography.headlineSmall,
        )
        if (!isEditing) {
            TextButton(onClick = { viewModel.resetLogSheet() }) {
                Text("Retake")
            }
        }
    }

    OutlinedTextField(
        value = draft.title,
        onValueChange = { next -> viewModel.updateDraft { it.copy(title = next.take(70)) } },
        label = { Text("Meal name") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MEAL_TYPE_OPTIONS.forEach { mt ->
            FilterChip(
                selected = draft.mealType.equals(mt, ignoreCase = true),
                onClick = { viewModel.updateDraft { it.copy(mealType = mt) } },
                label = { Text(mt.replaceFirstChar(Char::uppercase)) },
            )
        }
    }

    // Live totals banner
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CalsElevated),
        border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = "${totals[Nutrient.KCAL].roundToInt()} kcal",
                    style = MaterialTheme.typography.headlineMedium,
                    color = CalsMint,
                )
                Text(
                    text = "Fiber ${totals[Nutrient.FIBER].roundToInt()}g" +
                        (if (totals[Nutrient.WATER] > 0) " · ${totals[Nutrient.WATER].roundToInt()}ml" else "") +
                        (if (totals[Nutrient.CAFFEINE] > 0) " · ${totals[Nutrient.CAFFEINE].roundToInt()}mg caf" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("P ${totals[Nutrient.PROTEIN].roundToInt()}g", color = CalsProtein, fontWeight = FontWeight.SemiBold)
                Text("C ${totals[Nutrient.CARBS].roundToInt()}g", color = CalsCarbs, fontWeight = FontWeight.SemiBold)
                Text("F ${totals[Nutrient.FAT].roundToInt()}g", color = CalsFat, fontWeight = FontWeight.SemiBold)
            }
            if (!draft.coachNote.isNullOrBlank()) {
                Text(
                    text = draft.coachNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = CalsMuted,
                )
            }
        }
    }

    // Disambiguation chips (1-2 hidden calorie questions)
    draft.chips.forEach { chip ->
        val selectedIdx = draft.selections[chip.id] ?: chip.defaultIndex
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = CalsElevated),
            border = BorderStroke(1.dp, CalsBorder),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(chip.question, style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chip.options.forEachIndexed { idx, opt ->
                        val deltaTag = when {
                            opt.kcalDelta > 0 -> " (+${opt.kcalDelta.roundToInt()})"
                            opt.kcalDelta < 0 -> " (${opt.kcalDelta.roundToInt()})"
                            else -> ""
                        }
                        FilterChip(
                            selected = selectedIdx == idx,
                            onClick = {
                                viewModel.updateDraft { cur ->
                                    cur.copy(selections = cur.selections + (chip.id to idx))
                                }
                            },
                            label = { Text("${opt.label}$deltaTag") },
                        )
                    }
                }
            }
        }
    }

    // Editable ingredients with gram steppers
    Text("Ingredients", style = MaterialTheme.typography.titleMedium)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        draft.items.forEachIndexed { index, item ->
            val matchedFood = viewModel.catalog[item.catalogKey]
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = CalsElevated),
                border = BorderStroke(1.dp, CalsBorder),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, fontWeight = FontWeight.Medium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (matchedFood != null) {
                                    Icon(
                                        Icons.Outlined.Verified,
                                        contentDescription = null,
                                        tint = CalsMint,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        "USDA micros (${matchedFood.name})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CalsMint,
                                    )
                                } else {
                                    Text(
                                        "AI macro estimate",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CalsMuted,
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = {
                                viewModel.updateDraft { cur ->
                                    cur.copy(items = cur.items.filterIndexed { i, _ -> i != index })
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Remove item", tint = CalsMuted)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${item.grams.roundToInt()} g",
                            style = MaterialTheme.typography.titleMedium,
                            color = CalsMint,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(-25, -10, 10, 25).forEach { step ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = CalsSurface,
                                    border = BorderStroke(1.dp, CalsBorder),
                                    modifier = Modifier.clickable {
                                        viewModel.updateDraft { cur ->
                                            val updated = cur.items.toMutableList()
                                            updated[index] = item.withGrams((item.grams + step).coerceAtLeast(5.0))
                                            cur.copy(items = updated)
                                        }
                                    },
                                ) {
                                    Text(
                                        text = if (step > 0) "+$step" else "$step",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add USDA food search
    OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it.take(50) },
        label = { Text("Add USDA ingredient (e.g. olive oil, spinach, eggs)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (searchHits.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            searchHits.forEach { food ->
                FilterChip(
                    selected = false,
                    onClick = {
                        viewModel.addCatalogFoodToDraft(food, grams = if (food.category == "fat_oil") 14.0 else 100.0)
                        searchQuery = ""
                    },
                    label = { Text("+ ${food.name}") },
                )
            }
        }
    }

    // Ate X% Portion Slider
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Portion eaten", style = MaterialTheme.typography.titleSmall)
            Text("${draft.portionPct}%", color = CalsMint, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = draft.portionPct.toFloat(),
            onValueChange = { pct ->
                val snapped = ((pct / 5f).roundToInt() * 5).coerceIn(25, 150)
                viewModel.updateDraft { it.copy(portionPct = snapped) }
            },
            valueRange = 25f..150f,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(50, 75, 100, 125).forEach { pct ->
                FilterChip(
                    selected = draft.portionPct == pct,
                    onClick = { viewModel.updateDraft { it.copy(portionPct = pct) } },
                    label = { Text("$pct%") },
                )
            }
        }
    }

    if (!isEditing) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { saveFavorite = !saveFavorite },
        ) {
            Checkbox(checked = saveFavorite, onCheckedChange = { saveFavorite = it })
            Text("Save to Favorites for 1-tap repeat logging", style = MaterialTheme.typography.bodySmall)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (isEditing) {
            OutlinedButton(
                onClick = {
                    val id = viewModel.logSheet.value.editingMealId
                    if (id != null) viewModel.deleteMeal(id)
                    viewModel.resetLogSheet()
                    onSaved()
                },
                modifier = Modifier.height(52.dp),
            ) {
                Text("Delete")
            }
        }
        Button(
            onClick = { viewModel.commitDraftMeal(saveToFavorites = saveFavorite, onDone = onSaved) },
            enabled = draft.items.isNotEmpty() || totals[Nutrient.KCAL] > 0 || totals[Nutrient.WATER] > 0,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .weight(1f)
                .height(52.dp),
        ) {
            Text(if (isEditing) "Update Meal" else "Save Meal", fontWeight = FontWeight.SemiBold)
        }
    }
}
