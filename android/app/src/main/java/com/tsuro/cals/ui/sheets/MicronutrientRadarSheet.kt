package com.tsuro.cals.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tsuro.cals.domain.NutrientGroup
import com.tsuro.cals.domain.NutrientRadarItem
import com.tsuro.cals.domain.NutrientStatus
import com.tsuro.cals.domain.RadarReport
import com.tsuro.cals.domain.Supplements
import com.tsuro.cals.ui.theme.CalsBorder
import com.tsuro.cals.ui.theme.CalsDanger
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsMuted
import com.tsuro.cals.ui.theme.CalsSurface
import com.tsuro.cals.ui.theme.CalsWarning

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MicronutrientRadarSheet(
    radar: RadarReport,
    selectedSupplements: List<String>,
    onToggleSupplement: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != androidx.compose.material3.SheetValue.Hidden },
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = CalsSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("7-Day Micronutrient Radar", style = MaterialTheme.typography.headlineSmall)
                androidx.compose.material3.IconButton(onClick = onDismiss) {
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.Outlined.Close,
                        contentDescription = "Close",
                    )
                }
            }
            Text(
                text = if (radar.activeDays == 0) {
                    "Log meals over the week to track 24 vitamins, minerals, electrolytes, fiber & omega-3 from our deterministic USDA food table."
                } else {
                    "Rolling daily average across ${radar.activeDays} logged day(s) in the last 7 days + your daily supplement stack."
                },
                style = MaterialTheme.typography.bodySmall,
                color = CalsMuted,
            )

            radar.warnings.forEach { warn ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = CalsWarning.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, CalsWarning.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text = warn,
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsWarning,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (radar.groceryPicks.isNotEmpty()) {
                Text("Whole-Food Picks to Close Top Gaps", style = MaterialTheme.typography.titleMedium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    radar.groceryPicks.forEach { pick ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = CalsElevated),
                            border = BorderStroke(1.dp, CalsBorder),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(pick.food.name, fontWeight = FontWeight.SemiBold, color = CalsMint)
                                    Text(
                                        text = "+${pick.pctOfDailyTarget}% ${pick.targetNutrient.label}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CalsMint,
                                    )
                                }
                                Text(pick.reason, style = MaterialTheme.typography.bodySmall, color = CalsMuted)
                            }
                        }
                    }
                }
            }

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
                    Text("Daily Supplement Stack", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Toggle supplements you take daily so Cals credits them and won't nag you about covered micros.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CalsMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Supplements.all.forEach { supp ->
                            val active = supp.id in selectedSupplements
                            FilterChip(
                                selected = active,
                                onClick = { onToggleSupplement(supp.id) },
                                label = { Text("${supp.label} (${supp.dose})") },
                            )
                        }
                    }
                }
            }

            val grouped = radar.items.groupBy { it.nutrient.group }
            listOf(
                NutrientGroup.FIBER_OMEGA,
                NutrientGroup.ELECTROLYTES,
                NutrientGroup.MINERALS,
                NutrientGroup.VITAMINS,
            ).forEach { group ->
                val list = grouped[group].orEmpty()
                if (list.isNotEmpty()) {
                    Text(group.label, style = MaterialTheme.typography.titleMedium)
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
                            list.forEach { item ->
                                NutrientBarRow(item)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun NutrientBarRow(item: NutrientRadarItem) {
    val barColor = when (item.status) {
        NutrientStatus.GOOD -> CalsMint
        NutrientStatus.BORDERLINE -> CalsWarning
        NutrientStatus.LOW -> CalsMuted
        NutrientStatus.HIGH -> CalsDanger
    }
    val progress = (item.pctOfTarget / 100f).coerceIn(0.03f, 1f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(item.nutrient.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val avgStr = if (item.target >= 50) {
                "${item.dailyAverage.toInt()} / ${item.target.toInt()} ${item.nutrient.unit}"
            } else {
                "${String.format("%.1f", item.dailyAverage)} / ${String.format("%.1f", item.target)} ${item.nutrient.unit}"
            }
            Text(
                text = "$avgStr · ${item.pctOfTarget}%",
                style = MaterialTheme.typography.bodySmall,
                color = barColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(CalsSurface),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(barColor),
            )
        }
    }
}
