package com.seananalytics.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CommodityPcaMode
import com.seananalytics.app.data.CommodityPcaPanel
import com.seananalytics.app.data.FullLoadingRow
import com.seananalytics.app.data.PcaTimeRange
import kotlin.math.abs
import com.seananalytics.app.ui.theme.ChartPalette
import com.seananalytics.app.ui.theme.CoralDown
import com.seananalytics.app.ui.theme.ElectricBlue
import com.seananalytics.app.ui.theme.EmeraldUp
import com.seananalytics.app.ui.theme.NavyBackground
import com.seananalytics.app.ui.theme.NavySurface
import com.seananalytics.app.ui.theme.NavySurfaceHigh
import com.seananalytics.app.ui.theme.SubtleBorder
import com.seananalytics.app.ui.theme.TextPrimary
import com.seananalytics.app.ui.theme.TextSecondary
import com.seananalytics.app.update.AppUpdateIconButton

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CommodityPcaScreen(
    viewModel: CommodityPcaViewModel,
    updateAvailable: Boolean,
    onUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    var dropdownExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "Commodity PCA",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestDate} • ${ds.rollingWindow}d Rolling"
                    } ?: "Loading Agent 4 Commodity PCA..."
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            },
            actions = {
                AppUpdateIconButton(
                    updateAvailable = updateAvailable,
                    onClick = onUpdateClick
                )
                IconButton(onClick = { viewModel.refresh(forceRefresh = true) }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh PCA data",
                        tint = ElectricBlue
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = NavySurface)
        )

        when {
            state.isLoading && state.dataset == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricBlue)
                }
                return
            }

            state.errorMessage != null && state.dataset == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.errorMessage ?: "Error loading PCA data",
                            color = CoralDown,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = { viewModel.refresh(forceRefresh = true) }) {
                            Text("Retry", color = ElectricBlue)
                        }
                    }
                }
                return
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Controls Card: PCA Panel Dropdown + Regime Badge + Time Range
            Card(
                colors = CardDefaults.cardColors(containerColor = NavySurface),
                border = BorderStroke(1.dp, SubtleBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = state.selectedMode.displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("PCA Panel") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded)
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricBlue,
                                unfocusedBorderColor = SubtleBorder,
                                focusedLabelColor = ElectricBlue,
                                unfocusedLabelColor = TextSecondary,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false },
                            containerColor = NavySurfaceHigh
                        ) {
                            CommodityPcaMode.entries.forEach { mode ->
                                val pInfo = state.dataset?.panels?.get(mode.key)
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = mode.displayName,
                                                color = TextPrimary,
                                                fontWeight = if (mode == state.selectedMode) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                }
                                            )
                                            if (pInfo != null) {
                                                Text(
                                                    text = pInfo.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        viewModel.selectMode(mode)
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Active panel regime summary banner
                    state.activePanel?.let { panel ->
                        val regimeColor = when {
                            panel.latestRegime.contains("Crisis", ignoreCase = true) -> CoralDown
                            panel.latestRegime.contains("Elevated", ignoreCase = true) -> Color(0xFFF59E0B)
                            panel.latestRegime.contains("Dispersed", ignoreCase = true) -> EmeraldUp
                            else -> ElectricBlue
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(NavySurfaceHigh)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Latest 252d AR3: ${panel.latestAr3?.let { String.format("%.1f%%", it) } ?: "—"} " +
                                        "(Z: ${panel.latestAr3Z?.let { String.format("%+.2f", it) } ?: "—"})",
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = panel.subtitle,
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(regimeColor.copy(alpha = 0.18f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = panel.latestRegime,
                                    color = regimeColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // Time Window Chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PcaTimeRange.entries) { range ->
                            val selected = state.timeRange == range
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.selectTimeRange(range) },
                                label = {
                                    Text(
                                        text = range.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 12.sp
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                                    selectedLabelColor = ElectricBlue,
                                    containerColor = NavySurfaceHigh,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = SubtleBorder,
                                    selectedBorderColor = ElectricBlue
                                )
                            )
                        }
                    }
                }
            }

            // Shared Asset Exclude / Include Filter for Charts 1 & 2 (PC1 & PC2 Loadings)
            if (state.pc1LoadingSeries.isNotEmpty()) {
                val visibleCount = state.pc1LoadingSeries.count { it.isVisible }
                val totalCount = state.pc1LoadingSeries.size

                Card(
                    colors = CardDefaults.cardColors(containerColor = NavySurface),
                    border = BorderStroke(1.dp, SubtleBorder),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "PC1 & PC2 Loading Assets ($visibleCount / $totalCount shown)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Tap any chip to exclude or include it on Charts 1 & 2",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            TextButton(onClick = { viewModel.resetLoadingAssets() }) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = "Reset",
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Reset", color = ElectricBlue, fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            state.pc1LoadingSeries.forEach { s ->
                                SeriesToggleChip(
                                    series = s,
                                    onToggle = { viewModel.toggleLoadingAsset(s.id) }
                                )
                            }
                        }
                    }
                }
            }

            // CHART 1: Rolling 252d PC1 Loadings
            PcaChartCard(
                title = "1. Rolling 252d PC1 Loadings",
                subtitle = "${state.selectedMode.displayName} • Correlation loading (-1 to +1)",
                badge = state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.loadingDates,
                    series = state.pc1LoadingSeries,
                    valueFormatter = { String.format("%+.2f", it) },
                    axisFormatter = { String.format("%.1f", it) },
                    referenceLineY = 0.0,
                    fixedMinY = -1.0,
                    fixedMaxY = 1.0,
                    resetKey = "${state.selectedMode.key}_pc1_${state.timeRange.label}"
                )
            }

            // CHART 2: Rolling 252d PC2 Loadings
            PcaChartCard(
                title = "2. Rolling 252d PC2 Loadings",
                subtitle = "${state.selectedMode.displayName} • Same selected assets (-1 to +1)",
                badge = state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.loadingDates,
                    series = state.pc2LoadingSeries,
                    valueFormatter = { String.format("%+.2f", it) },
                    axisFormatter = { String.format("%.1f", it) },
                    referenceLineY = 0.0,
                    fixedMinY = -1.0,
                    fixedMaxY = 1.0,
                    resetKey = "${state.selectedMode.key}_pc2_${state.timeRange.label}"
                )
            }

            // CHART 3: Full-Sample PCA Scores (PC1 - PC3)
            PcaChartCard(
                title = "3. Full-Sample PCA Scores (PC1 – PC3)",
                subtitle = "${state.selectedMode.displayName} • Standardized unit-variance factor scores",
                badge = state.timeRange.label
            ) {
                state.activePanel?.let { panel ->
                    if (panel.pcThemes.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            panel.pcThemes.take(3).forEachIndexed { i, theme ->
                                val pct = panel.pcVarExpPct.getOrNull(i)
                                Text(
                                    text = "PC${i + 1}${pct?.let { " (${String.format("%.1f%%", it)})" } ?: ""}: $theme",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
                GenericMultiLineChart(
                    dates = state.scoreDates,
                    series = state.scoreSeries,
                    valueFormatter = { String.format("%+.2f", it) },
                    axisFormatter = { String.format("%.1f", it) },
                    referenceLineY = 0.0,
                    resetKey = "${state.selectedMode.key}_scores_${state.timeRange.label}"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    state.scoreSeries.forEach { s ->
                        SeriesToggleChip(
                            series = s,
                            onToggle = { viewModel.toggleScorePc(s.id) }
                        )
                    }
                }

                // Full-Sample Commodity Loadings (PC1 - PC3) right inside Chart 3
                state.activePanel?.let { panel ->
                    val loadingRows = remember(panel) { panel.fullLoadingRows() }
                    if (loadingRows.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = SubtleBorder, thickness = 1.dp)
                        Spacer(modifier = Modifier.height(12.dp))
                        FullSampleLoadingsSection(
                            panel = panel,
                            rows = loadingRows
                        )
                    }
                }
            }

            // CHART 4: Rolling 252d AR3 across ALL 4 PCA Models
            PcaChartCard(
                title = "4. Rolling 252d AR3 — All 4 PCA Models",
                subtitle = "Top-3 Absorption Ratio (%): Level vs Return vs Ratio Level vs Ratio Return",
                badge = state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.ar3Dates,
                    series = state.ar3Series,
                    valueFormatter = { String.format("%.1f%%", it) },
                    axisFormatter = { String.format("%.0f%%", it) },
                    resetKey = "ar3_all_${state.timeRange.label}"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    state.ar3Series.forEach { s ->
                        SeriesToggleChip(
                            series = s,
                            onToggle = { viewModel.toggleAr3Panel(s.id) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun FullSampleLoadingsSection(
    panel: CommodityPcaPanel,
    rows: List<FullLoadingRow>
) {
    val tabs = listOf("ALL", "PC1", "PC2", "PC3")
    var selectedView by remember(panel.key) { mutableStateOf("ALL") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Full-Sample Commodity Loadings",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Text(
            text = "Correlation of each asset with full-sample PC1–PC3 (+ green, − red)",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(tabs) { tab ->
                val selected = selectedView == tab
                val label = when (tab) {
                    "ALL" -> "All 3 Table"
                    "PC1" -> "PC1${panel.pcVarExpPct.getOrNull(0)?.let { " (${String.format("%.0f%%", it)})" } ?: ""}"
                    "PC2" -> "PC2${panel.pcVarExpPct.getOrNull(1)?.let { " (${String.format("%.0f%%", it)})" } ?: ""}"
                    else -> "PC3${panel.pcVarExpPct.getOrNull(2)?.let { " (${String.format("%.0f%%", it)})" } ?: ""}"
                }
                FilterChip(
                    selected = selected,
                    onClick = { selectedView = tab },
                    label = {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                        selectedLabelColor = ElectricBlue,
                        containerColor = NavySurfaceHigh,
                        labelColor = TextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = SubtleBorder,
                        selectedBorderColor = ElectricBlue
                    )
                )
            }
        }

        if (selectedView == "ALL") {
            val sortedRows = remember(rows) {
                rows.sortedByDescending { abs(it.pc1 ?: 0.0) }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Header row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Asset",
                        modifier = Modifier.weight(1.45f),
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    listOf("PC1", "PC2", "PC3").forEach { col ->
                        Text(
                            text = col,
                            modifier = Modifier.weight(0.75f),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                HorizontalDivider(color = SubtleBorder, thickness = 0.8.dp)

                sortedRows.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = row.shortLabel,
                            modifier = Modifier
                                .weight(1.45f)
                                .padding(start = 4.dp),
                            color = TextPrimary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        LoadingHeatCell(value = row.pc1, modifier = Modifier.weight(0.75f))
                        LoadingHeatCell(value = row.pc2, modifier = Modifier.weight(0.75f))
                        LoadingHeatCell(value = row.pc3, modifier = Modifier.weight(0.75f))
                    }
                }
            }
        } else {
            val sortedRows = remember(rows, selectedView) {
                rows.sortedByDescending { abs(it.valueFor(selectedView) ?: 0.0) }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sortedRows.forEach { row ->
                    val v = row.valueFor(selectedView)
                    DivergingLoadingBarRow(label = row.shortLabel, value = v)
                }
            }
        }
    }
}

@Composable
private fun LoadingHeatCell(
    value: Double?,
    modifier: Modifier = Modifier
) {
    val mag = abs(value ?: 0.0).coerceIn(0.0, 1.0).toFloat()
    val bgColor = when {
        value == null -> Color.Transparent
        value >= 0.0 -> EmeraldUp.copy(alpha = 0.08f + 0.34f * mag)
        else -> CoralDown.copy(alpha = 0.08f + 0.34f * mag)
    }
    val txtColor = when {
        value == null -> TextSecondary
        mag >= 0.45f -> TextPrimary
        else -> TextSecondary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = value?.let { String.format("%+.2f", it) } ?: "—",
            color = txtColor,
            fontSize = 11.sp,
            fontWeight = if (mag >= 0.45f) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun DivergingLoadingBarRow(
    label: String,
    value: Double?
) {
    val v = (value ?: 0.0).coerceIn(-1.0, 1.0)
    val mag = abs(v).toFloat()
    val barColor = if (v >= 0.0) EmeraldUp else CoralDown

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            modifier = Modifier.width(86.dp),
            color = TextPrimary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        // Diverging bar centered at 0.0
        Row(
            modifier = Modifier
                .weight(1f)
                .height(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(NavyBackground),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left half (negative)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.CenterEnd
            ) {
                if (v < 0.0 && mag > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(mag)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                            .background(barColor.copy(alpha = 0.85f))
                    )
                }
            }
            // Center zero tick
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(TextSecondary.copy(alpha = 0.6f))
            )
            // Right half (positive)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.CenterStart
            ) {
                if (v > 0.0 && mag > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(mag)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                            .background(barColor.copy(alpha = 0.85f))
                    )
                }
            }
        }
        Text(
            text = value?.let { String.format("%+.2f", it) } ?: "—",
            modifier = Modifier.width(42.dp),
            color = if (mag >= 0.45f) barColor else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (mag >= 0.45f) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun PcaChartCard(
    title: String,
    subtitle: String,
    badge: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricBlue
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SeriesToggleChip(
    series: ChartLineSeries,
    onToggle: () -> Unit
) {
    val lineColor = ChartPalette[series.colorIndex % ChartPalette.size]
    FilterChip(
        selected = series.isVisible,
        onClick = onToggle,
        leadingIcon = {
            if (series.isVisible) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(lineColor)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Excluded",
                    tint = TextSecondary,
                    modifier = Modifier.size(13.dp)
                )
            }
        },
        trailingIcon = if (series.isVisible) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Included",
                    tint = lineColor,
                    modifier = Modifier.size(13.dp)
                )
            }
        } else {
            null
        },
        label = {
            Text(
                text = series.label,
                fontWeight = if (series.isVisible) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 12.sp
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = lineColor.copy(alpha = 0.14f),
            selectedLabelColor = TextPrimary,
            containerColor = NavySurfaceHigh.copy(alpha = 0.55f),
            labelColor = TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = series.isVisible,
            borderColor = SubtleBorder,
            selectedBorderColor = lineColor.copy(alpha = 0.7f)
        )
    )
}
