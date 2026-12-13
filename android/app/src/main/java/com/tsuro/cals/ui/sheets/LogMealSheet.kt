package com.tsuro.cals.ui.sheets

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tsuro.cals.data.local.FavoriteMealEntity
import com.tsuro.cals.domain.CatalogFood
import com.tsuro.cals.domain.ChipOption
import com.tsuro.cals.domain.MealChip
import com.tsuro.cals.domain.MealDraft
import com.tsuro.cals.domain.MealItem
import com.tsuro.cals.domain.Nutrient
import com.tsuro.cals.domain.NutrientAmounts
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.components.InAppCameraCapture
import com.tsuro.cals.ui.theme.CalsBackground
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsCarbs
import com.tsuro.cals.ui.theme.CalsDanger
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsFat
import com.tsuro.cals.ui.theme.CalsForeground
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsProtein
import com.tsuro.cals.ui.theme.CalsSurface
import kotlin.math.abs
import kotlin.math.roundToInt

private val MEAL_TYPE_OPTIONS = listOf("breakfast", "lunch", "dinner", "snack")

/**
 * Full-screen scroll-safe meal capture & interactive review editor.
 *
 * Uses a full-screen Surface instead of a swipe-dismissable ModalBottomSheet so scrolling back up
 * to the top of a meal review card can NEVER drag-dismiss the card or lose analyzed meal data.
 */
@Composable
fun LogMealSheet(
    viewModel: CalsViewModel,
    favorites: List<FavoriteMealEntity>,
    onDismiss: () -> Unit,
) {
    val state by viewModel.logSheet.collectAsState()
    var showClosePrompt by remember { mutableStateOf(false) }

    val handleRequestClose = {
        when {
            state.analyzing || state.refining -> Unit // Prevent accidental back gesture mid-analysis
            state.draft != null && state.editingMealId == null && state.editingFavoriteTemplateId == null -> {
                showClosePrompt = true
            }
            else -> {
                viewModel.onLogMealModalClosed()
                onDismiss()
            }
        }
    }

    BackHandler(onBack = handleRequestClose)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = CalsBackground,
    ) {
        if (state.draft == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                TopHeaderBar(
                    title = "Log Meal",
                    onBack = handleRequestClose,
                    trailing = {
                        TextButton(
                            onClick = { viewModel.startBlankManualDraft() },
                            enabled = !state.analyzing,
                        ) {
                            Text("+ Manual USDA")
                        }
                    },
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CaptureInputStep(
                        viewModel = viewModel,
                        analyzing = state.analyzing,
                        stagingPhotosBusy = state.stagingPhotosBusy,
                        stagedPhotos = state.stagedPhotos,
                        error = state.error,
                        favorites = favorites,
                        onForceCancel = {
                            viewModel.discardDraft()
                            onDismiss()
                        },
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        } else {
            val curDraft = state.draft!!
            val hasMatchingFav = state.sourceFavoriteId != null || favorites.any {
                it.title.trim().equals(curDraft.title.trim(), ignoreCase = true)
            }
            InteractiveReviewScreen(
                viewModel = viewModel,
                draft = curDraft,
                totals = state.liveTotals,
                refining = state.refining,
                refineError = state.error,
                inMemoryPhotoCount = state.pendingUploadJpegsBase64.size,
                previewThumbs = state.pendingThumbBytesList,
                isEditingMeal = state.editingMealId != null,
                isEditingFavoriteTemplate = state.editingFavoriteTemplateId != null,
                hasMatchingFavorite = hasMatchingFav,
                onRequestClose = handleRequestClose,
                onSaved = onDismiss,
            )
        }
    }

    if (showClosePrompt) {
        AlertDialog(
            onDismissRequest = { showClosePrompt = false },
            title = { Text("Unsaved meal review") },
            text = {
                Text("Keep this analyzed meal as a draft on your home deck so you can come back to it, or discard it?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClosePrompt = false
                        onDismiss()
                    }
                ) {
                    Text("Keep Draft")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            showClosePrompt = false
                            viewModel.discardDraft()
                            onDismiss()
                        }
                    ) {
                        Text("Discard", color = CalsDanger)
                    }
                    TextButton(onClick = { showClosePrompt = false }) {
                        Text("Continue Editing")
                    }
                }
            },
        )
    }
}

@Composable
private fun TopHeaderBar(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    SubViewTopBar(
        title = title,
        onClose = onBack,
        trailing = trailing,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptureInputStep(
    viewModel: CalsViewModel,
    analyzing: Boolean,
    stagingPhotosBusy: Boolean,
    stagedPhotos: List<com.tsuro.cals.ui.components.StagedPhoto>,
    error: String?,
    favorites: List<FavoriteMealEntity>,
    onForceCancel: () -> Unit,
) {
    var inputTab by remember { mutableStateOf("photo") }
    var extraNote by remember { mutableStateOf("") }
    var textDescription by remember { mutableStateOf("") }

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
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = CalsDanger.copy(alpha = 0.14f)),
            border = BorderStroke(1.dp, CalsDanger.copy(alpha = 0.6f)),
        ) {
            Text(
                text = error,
                color = CalsDanger,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
    }

    if (analyzing) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = CalsElevated),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    Column {
                        Text(
                            text = if (stagedPhotos.size > 1) {
                                "Analyzing ${stagedPhotos.size} photos together…"
                            } else {
                                "Analyzing ingredients & portions…"
                            },
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Mapping foods to USDA micronutrient catalog",
                            style = MaterialTheme.typography.bodySmall,
                            color = CalsMuted,
                        )
                    }
                }
                TextButton(onClick = onForceCancel, modifier = Modifier.align(Alignment.End)) {
                    Text("Cancel", color = CalsMuted)
                }
            }
        }
        return
    }

    when (inputTab) {
        "photo", "label" -> {
            InAppCameraCapture(
                promptHint = if (inputTab == "photo") {
                    "Frame plate + utensils · combine up to 5 photos"
                } else {
                    "Frame front of pack + nutrition facts (up to 5 photos)"
                },
                stagedPhotos = stagedPhotos,
                processingPhotos = stagingPhotosBusy,
                analyzeButtonLabel = { count ->
                    if (count == 1) "Analyze 1 Photo" else "Analyze $count Photos Together"
                },
                onInstantCaptureFile = { file ->
                    viewModel.analyzeCapturedFile(file, inputTab, extraNote)
                },
                onStageCapturedFile = { file ->
                    viewModel.stageMealCapturedFile(file)
                },
                onStagePickedUris = { uris ->
                    viewModel.stageMealPickedUris(uris)
                },
                onRemoveStagedPhoto = { id ->
                    viewModel.removeMealStagedPhoto(id)
                },
                onClearStagedPhotos = {
                    viewModel.clearMealStagedPhotos()
                },
                onAnalyzeStagedPhotos = {
                    viewModel.analyzeStagedMealPhotos(inputTab, extraNote)
                },
            )
            OutlinedTextField(
                value = extraNote,
                onValueChange = { extraNote = it.take(250) },
                label = { Text("Optional context (e.g. 20g protein powder, cooked in butter)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        "text" -> {
            OutlinedTextField(
                value = textDescription,
                onValueChange = { textDescription = it.take(600) },
                label = { Text("What did you eat & drink?") },
                placeholder = { Text("e.g. overnight oats with 60g oats, 20g whey protein, 150ml milk, blueberries") },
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
                    text = "No favorite meals saved yet. Tap the ★ icon on any meal in your history or check 'Save to Favorites' on a meal review card.",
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
                                    .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fav.title, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "Used ${fav.useCount}× · Tap to log, pencil to edit",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CalsMuted,
                                    )
                                }
                                Row {
                                    IconButton(onClick = { viewModel.openFavoriteForTemplateEdit(fav) }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Edit Favorite", tint = CalsMint)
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteractiveReviewScreen(
    viewModel: CalsViewModel,
    draft: MealDraft,
    totals: NutrientAmounts,
    refining: Boolean,
    refineError: String?,
    inMemoryPhotoCount: Int,
    previewThumbs: List<ByteArray>,
    isEditingMeal: Boolean,
    isEditingFavoriteTemplate: Boolean,
    hasMatchingFavorite: Boolean,
    onRequestClose: () -> Unit,
    onSaved: () -> Unit,
) {
    var saveFavorite by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var aiFixText by remember { mutableStateOf("") }
    var swappingIndex by remember { mutableStateOf<Int?>(null) }
    var swapQuery by remember { mutableStateOf("") }
    var confirmRetake by remember { mutableStateOf(false) }

    val searchHits = remember(searchQuery) {
        if (searchQuery.trim().length >= 2) viewModel.catalog.search(searchQuery.trim(), limit = 8) else emptyList()
    }
    val swapHits = remember(swapQuery) {
        if (swapQuery.trim().length >= 2) viewModel.catalog.search(swapQuery.trim(), limit = 6) else emptyList()
    }

    val headerTitle = when {
        isEditingFavoriteTemplate -> "Edit Favorite"
        isEditingMeal -> "Edit Meal"
        else -> "Review Meal"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TopHeaderBar(
            title = headerTitle,
            onBack = onRequestClose,
            trailing = {
                if (!isEditingMeal && !isEditingFavoriteTemplate) {
                    TextButton(
                        onClick = { confirmRetake = true },
                        enabled = !refining,
                    ) {
                        Text("Retake", color = CalsMuted)
                    }
                }
            },
        )

        // Sticky live macro summary bar — always visible even while scrolling long ingredient lists
        Surface(
            color = CalsSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
            }
        }
        HorizontalDivider(color = CalsBorder)

        // Scrollable body — pure verticalScroll with zero sheet swipe-dismiss interference
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (previewThumbs.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        itemsIndexed(previewThumbs) { idx, bytes ->
                            AsyncImage(
                                model = bytes,
                                contentDescription = "Analyzed photo ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, CalsBorder, RoundedCornerShape(10.dp)),
                            )
                        }
                    }
                    Text(
                        text = "${previewThumbs.size} photos combined",
                        style = MaterialTheme.typography.labelMedium,
                        color = CalsMint,
                    )
                }
            }

            if (!draft.coachNote.isNullOrBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = CalsElevated),
                    border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.3f)),
                ) {
                    Text(
                        text = draft.coachNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsForeground,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Free-text AI correction card ("Tell AI what's wrong or missing")
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = CalsSurface),
                border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.38f)),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = CalsMint,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Something misidentified? Tell AI to fix it",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (inMemoryPhotoCount > 0) {
                            Text(
                                text = if (inMemoryPhotoCount > 1) {
                                    "Re-checks $inMemoryPhotoCount photos"
                                } else {
                                    "Re-checks photo"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = CalsMint,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = aiFixText,
                        onValueChange = { aiFixText = it.take(500) },
                        placeholder = {
                            Text(
                                "e.g. That's quark not sour cream, swap cheddar for 40g Gruyère, add 15g walnuts",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        enabled = !refining,
                        minLines = 1,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (!refineError.isNullOrBlank()) {
                        Text(
                            text = refineError,
                            style = MaterialTheme.typography.bodySmall,
                            color = CalsDanger,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                viewModel.refineDraftWithAi(aiFixText) {
                                    aiFixText = ""
                                    swappingIndex = null
                                }
                            },
                            enabled = !refining && aiFixText.isNotBlank(),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            if (refining) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = CalsBackground,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Fixing with AI…")
                            } else {
                                Text("Fix with AI", fontWeight = FontWeight.SemiBold)
                            }
                        }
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

            // Disambiguation chips with direct custom gram / portion editing + "Edit as Ingredient"
            draft.chips.forEach { chip ->
                DisambiguationChipCard(
                    chip = chip,
                    selectedIdx = draft.selections[chip.id] ?: chip.defaultIndex,
                    currentScale = draft.chipScales[chip.id] ?: 1.0,
                    onSelectOption = { idx ->
                        viewModel.updateDraft { cur ->
                            cur.copy(
                                selections = cur.selections + (chip.id to idx),
                                chipScales = cur.chipScales - chip.id,
                            )
                        }
                    },
                    onChangeScale = { nextScale ->
                        viewModel.updateDraft { cur ->
                            cur.copy(chipScales = cur.chipScales + (chip.id to nextScale.coerceIn(0.05, 5.0)))
                        }
                    },
                    onConvertToIngredient = {
                        viewModel.convertChipToIngredient(chip.id)
                    },
                )
            }

            // Editable ingredients with direct exact-gram typing, 1-tap Swap, & -25 / -5 / +5 / +25 steppers
            Text("Ingredients", style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                draft.items.forEachIndexed { index, item ->
                    val isSwappingThis = swappingIndex == index
                    IngredientRowCard(
                        item = item,
                        itemKey = "$index:${item.name}:${item.catalogKey}",
                        matchedFoodName = viewModel.catalog[item.catalogKey]?.name,
                        isSwapping = isSwappingThis,
                        swapQuery = if (isSwappingThis) swapQuery else "",
                        swapHits = if (isSwappingThis) swapHits else emptyList(),
                        refining = refining,
                        onToggleSwap = {
                            if (isSwappingThis) {
                                swappingIndex = null
                                swapQuery = ""
                            } else {
                                swappingIndex = index
                                swapQuery = ""
                            }
                        },
                        onSwapQueryChange = { swapQuery = it.take(70) },
                        onSwapWithCatalogFood = { food ->
                            viewModel.replaceDraftItemWithCatalogFood(index, food)
                            swappingIndex = null
                            swapQuery = ""
                        },
                        onSwapWithAi = {
                            viewModel.addOrSwapCustomIngredientWithAi(
                                description = swapQuery,
                                replaceIndex = index,
                            ) {
                                swappingIndex = null
                                swapQuery = ""
                            }
                        },
                        onGramsChanged = { newGrams ->
                            viewModel.updateDraft { cur ->
                                val updated = cur.items.toMutableList()
                                if (index in updated.indices) {
                                    updated[index] = item.withGrams(newGrams)
                                }
                                cur.copy(items = updated)
                            }
                        },
                        onRemove = {
                            if (swappingIndex == index) {
                                swappingIndex = null
                                swapQuery = ""
                            }
                            viewModel.updateDraft { cur ->
                                cur.copy(items = cur.items.filterIndexed { i, _ -> i != index })
                            }
                        },
                    )
                }
            }

            // Add ingredient search (315+ USDA catalog + instant AI fallback for any food)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it.take(70) },
                label = { Text("Add any ingredient (USDA search or custom via AI)") },
                placeholder = { Text("e.g. banana, Gruyère, Spätzle, 30g protein pudding") },
                singleLine = true,
                enabled = !refining,
                modifier = Modifier.fillMaxWidth(),
            )
            if (searchQuery.trim().length >= 2) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    searchHits.forEach { food ->
                        val defaultG = food.defaultServingGrams()
                        FilterChip(
                            selected = false,
                            onClick = {
                                viewModel.addCatalogFoodToDraft(food, grams = defaultG)
                                searchQuery = ""
                            },
                            label = { Text("+ ${food.name} (${defaultG.roundToInt()}g)") },
                        )
                    }
                    FilterChip(
                        selected = false,
                        enabled = !refining,
                        onClick = {
                            viewModel.addOrSwapCustomIngredientWithAi(
                                description = searchQuery,
                                replaceIndex = null,
                            ) {
                                searchQuery = ""
                            }
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = CalsMint,
                                modifier = Modifier.size(15.dp),
                            )
                        },
                        label = {
                            Text(
                                text = "Add \"${searchQuery.trim()}\" with AI",
                                color = CalsMint,
                            )
                        },
                    )
                }
            }

            // Ate X% Portion Slider
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Total portion eaten", style = MaterialTheme.typography.titleSmall)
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

            if (!isEditingFavoriteTemplate) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { saveFavorite = !saveFavorite },
                ) {
                    Checkbox(checked = saveFavorite, onCheckedChange = { saveFavorite = it })
                    Text(
                        text = if (hasMatchingFavorite) {
                            "Update \"${draft.title.ifBlank { "Favorite" }}\" in Favorites with these changes"
                        } else {
                            "Save to Favorites for 1-tap repeat logging"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }

        // Sticky bottom Save bar
        HorizontalDivider(color = CalsBorder)
        Surface(color = CalsSurface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isEditingMeal) {
                    OutlinedButton(
                        onClick = {
                            val id = viewModel.logSheet.value.editingMealId
                            if (id != null) viewModel.deleteMeal(id)
                            viewModel.onLogMealModalClosed()
                            onSaved()
                        },
                        border = BorderStroke(1.dp, CalsDanger.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CalsDanger),
                        modifier = Modifier.height(50.dp),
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
                        .height(50.dp),
                ) {
                    val saveLabel = when {
                        isEditingFavoriteTemplate -> "Save Favorite"
                        isEditingMeal -> "Update Meal"
                        else -> "Save Meal"
                    }
                    Text(saveLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (confirmRetake) {
        AlertDialog(
            onDismissRequest = { confirmRetake = false },
            title = { Text("Discard current review & retake?") },
            text = { Text("This will clear the current ingredients so you can snap or describe a new meal.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRetake = false
                        viewModel.discardDraft()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CalsDanger),
                ) {
                    Text("Retake")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRetake = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisambiguationChipCard(
    chip: MealChip,
    selectedIdx: Int,
    currentScale: Double,
    onSelectOption: (Int) -> Unit,
    onChangeScale: (Double) -> Unit,
    onConvertToIngredient: () -> Unit,
) {
    val activeOpt: ChipOption? = chip.options.getOrNull(selectedIdx)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CalsElevated),
        border = BorderStroke(1.dp, CalsBorder),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(chip.question, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chip.options.forEachIndexed { idx, opt ->
                    val effectiveScale = if (selectedIdx == idx) currentScale else 1.0
                    val scaledKcal = (opt.kcalDelta * effectiveScale).roundToInt()
                    val deltaTag = when {
                        scaledKcal > 0 -> " (+$scaledKcal)"
                        scaledKcal < 0 -> " ($scaledKcal)"
                        else -> ""
                    }
                    FilterChip(
                        selected = selectedIdx == idx,
                        onClick = { onSelectOption(idx) },
                        label = { Text("${opt.label}$deltaTag") },
                    )
                }
            }

            if (activeOpt != null && activeOpt.hasNonZeroDelta) {
                val baseParsed = activeOpt.parsedBaseAmount()
                HorizontalDivider(color = CalsBorder.copy(alpha = 0.6f))
                if (baseParsed != null) {
                    val (baseVal, unit) = baseParsed
                    val currentAmount = baseVal * currentScale
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Amount:", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                            StepperPill("-5") {
                                val nextAmt = (currentAmount - 5.0).coerceAtLeast(1.0)
                                onChangeScale(nextAmt / baseVal)
                            }
                            InlineGramInput(
                                grams = currentAmount,
                                resetKey = "${chip.id}:$selectedIdx",
                                unit = unit,
                                onGramsChanged = { typed ->
                                    onChangeScale(typed.coerceAtLeast(0.5) / baseVal)
                                },
                            )
                            StepperPill("+5") {
                                val nextAmt = (currentAmount + 5.0).coerceAtMost(1000.0)
                                onChangeScale(nextAmt / baseVal)
                            }
                        }

                        if (activeOpt.hasPositiveAddOnDelta) {
                            TextButton(
                                onClick = onConvertToIngredient,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("As ingredient", style = MaterialTheme.typography.labelMedium, color = CalsMint)
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Amount:", style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                            listOf(0.5 to "50%", 0.8 to "80%", 1.0 to "100%", 1.5 to "150%").forEach { (mult, lbl) ->
                                StepperPill(
                                    label = lbl,
                                    highlighted = abs(currentScale - mult) < 0.04,
                                    onClick = { onChangeScale(mult) },
                                )
                            }
                        }
                        if (activeOpt.hasPositiveAddOnDelta) {
                            TextButton(
                                onClick = onConvertToIngredient,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Edit in grams", style = MaterialTheme.typography.labelMedium, color = CalsMint)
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
private fun IngredientRowCard(
    item: MealItem,
    itemKey: String,
    matchedFoodName: String?,
    isSwapping: Boolean,
    swapQuery: String,
    swapHits: List<CatalogFood>,
    refining: Boolean,
    onToggleSwap: () -> Unit,
    onSwapQueryChange: (String) -> Unit,
    onSwapWithCatalogFood: (CatalogFood) -> Unit,
    onSwapWithAi: () -> Unit,
    onGramsChanged: (Double) -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CalsElevated),
        border = BorderStroke(1.dp, if (isSwapping) CalsMint.copy(alpha = 0.6f) else CalsBorder),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        if (matchedFoodName != null) {
                            Icon(
                                Icons.Outlined.Verified,
                                contentDescription = null,
                                tint = CalsMint,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                "USDA micros ($matchedFoodName)",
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    TextButton(
                        onClick = onToggleSwap,
                        enabled = !refining,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (isSwapping) "Cancel" else "Swap",
                            style = MaterialTheme.typography.labelMedium,
                            color = CalsMint,
                        )
                    }
                    IconButton(onClick = onRemove, enabled = !refining) {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove item", tint = CalsMuted)
                    }
                }
            }

            if (isSwapping) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = swapQuery,
                        onValueChange = onSwapQueryChange,
                        label = { Text("Replace \"${item.name}\" with…") },
                        placeholder = { Text("e.g. Skyr, Gruyère, or 40g Bündnerfleisch") },
                        singleLine = true,
                        enabled = !refining,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (swapQuery.trim().length >= 2) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            swapHits.forEach { food ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onSwapWithCatalogFood(food) },
                                    label = { Text("→ ${food.name}") },
                                )
                            }
                            FilterChip(
                                selected = false,
                                enabled = !refining,
                                onClick = onSwapWithAi,
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.AutoAwesome,
                                        contentDescription = null,
                                        tint = CalsMint,
                                        modifier = Modifier.size(15.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = "Replace with \"${swapQuery.trim()}\" via AI",
                                        color = CalsMint,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InlineGramInput(
                    grams = item.grams,
                    resetKey = itemKey,
                    unit = "g",
                    onGramsChanged = onGramsChanged,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(-25, -5, 5, 25).forEach { step ->
                        StepperPill(label = if (step > 0) "+$step" else "$step") {
                            onGramsChanged((item.grams + step).coerceAtLeast(1.0))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineGramInput(
    grams: Double,
    resetKey: String,
    unit: String,
    onGramsChanged: (Double) -> Unit,
) {
    var text by remember(resetKey) { mutableStateOf(formatAmount(grams)) }

    LaunchedEffect(grams) {
        val parsed = text.toDoubleOrNull()
        if (parsed == null || abs(parsed - grams) > 0.09) {
            if (text.isNotEmpty()) {
                text = formatAmount(grams)
            }
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .width(70.dp)
                .background(CalsSurface, RoundedCornerShape(8.dp))
                .border(1.dp, CalsMint.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicTextField(
                value = text,
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == '.' }.take(6)
                    if (cleaned.count { it == '.' } <= 1) {
                        text = cleaned
                        val v = cleaned.toDoubleOrNull()
                        if (v != null && v > 0.0) {
                            onGramsChanged(v.coerceAtMost(3000.0))
                        }
                    }
                },
                singleLine = true,
                textStyle = TextStyle(
                    color = CalsMint,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                cursorBrush = SolidColor(CalsMint),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(unit, style = MaterialTheme.typography.labelMedium, color = CalsMuted)
    }
}

@Composable
private fun StepperPill(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) CalsMint.copy(alpha = 0.2f) else CalsSurface,
        border = BorderStroke(1.dp, if (highlighted) CalsMint else CalsBorder),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlighted) CalsMint else CalsForeground,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        )
    }
}

private fun formatAmount(value: Double): String {
    val roundedInt = value.roundToInt()
    return if (abs(value - roundedInt) < 0.08) {
        roundedInt.toString()
    } else {
        String.format("%.1f", value)
    }
}
