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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.AssetRotationItem
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CycleClockItem
import com.seananalytics.app.data.KondratievDataset
import com.seananalytics.app.data.KondratievTimeRange
import com.seananalytics.app.data.SixthWaveItem
import com.seananalytics.app.data.SpectralSummaryItem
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
import kotlin.math.abs

private val AmberAccent = Color(0xFFF59E0B)
private val PurpleAccent = Color(0xFFA855F7)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KondratievScreen(
    viewModel: KondratievViewModel,
    updateAvailable: Boolean,
    onUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = "康波周期 Kondratiev",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestDate} • 4-Cycle Nesting"
                    } ?: "Loading Agent 5 Kondratiev Cycle..."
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
                        contentDescription = "Refresh Kondratiev data",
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
                            text = state.errorMessage ?: "Error loading Kondratiev data",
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

        val ds = state.dataset ?: return

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Hero Four-Cycle Resonance & Coordinate Card
            ResonanceHeroCard(ds = ds)

            // 2. Four Nested Cycle Clocks (2x2 Grid)
            if (ds.cycles.isNotEmpty()) {
                FourCycleClockGrid(cycles = ds.cycles)
            }

            // 3. Time Range Selector Chips
            Card(
                colors = CardDefaults.cardColors(containerColor = NavySurface),
                border = BorderStroke(1.dp, SubtleBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Chart Window",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(KondratievTimeRange.entries) { range ->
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

            // 4. CHART 1: Four Nested Cycles Overlay (CF Bandpass)
            KondratievChartCard(
                title = "1. 四周期嵌套波浪 Four Nested Cycles",
                subtitle = "Christiano-Fitzgerald bandpass (Z): 康波 55y • 库兹涅茨 20y • 朱格拉 10y • 基钦 3.5y",
                badge = state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.cyclesDates,
                    series = state.cyclesLines,
                    valueFormatter = { String.format("%+.2f", it) },
                    axisFormatter = { String.format("%.1f", it) },
                    referenceLineY = 0.0,
                    resetKey = "kon_4cyc_${state.timeRange.label}"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    state.cyclesLines.forEach { s ->
                        KondratievToggleChip(series = s, onToggle = { viewModel.toggleCycleSeries(s.id) })
                    }
                }
            }

            // 5. CHART 2: Four-Cycle Resonance & Kitchin Demand/Inventory
            KondratievChartCard(
                title = "2. 四周期共振指数 & 基钦库存周期",
                subtitle = "Strictly causal Resonance (-100..+100) vs Kitchin Demand & Inventory Momentum",
                badge = state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.resonanceDates,
                    series = state.resonanceLines,
                    valueFormatter = { String.format("%+.1f", it) },
                    axisFormatter = { String.format("%.0f", it) },
                    referenceLineY = 0.0,
                    resetKey = "kon_res_${state.timeRange.label}"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    state.resonanceLines.forEach { s ->
                        KondratievToggleChip(series = s, onToggle = { viewModel.toggleResonanceSeries(s.id) })
                    }
                }
            }

            // 6. CHART 3: Commodity Super-Cycle & 6th Wave AI/Tech Trackers
            KondratievChartCard(
                title = "3. 商品产能周期 & 第六轮康波科技浪潮",
                subtitle = "Real Commodities, Gold/SPX, Copper/Gold & SOX Semis/SPX (Standardized Z)",
                badge = state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.superDates,
                    series = state.superLines,
                    valueFormatter = { String.format("%+.2f", it) },
                    axisFormatter = { String.format("%.1f", it) },
                    referenceLineY = 0.0,
                    resetKey = "kon_sup_${state.timeRange.label}"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    state.superLines.forEach { s ->
                        KondratievToggleChip(series = s, onToggle = { viewModel.toggleSuperSeries(s.id) })
                    }
                }
            }

            // 7. CHART 4: 100-Year Kondratiev Price & Output Super-Wave
            KondratievChartCard(
                title = "4. 百年康波价格与工业长波 (1914–2026)",
                subtitle = "FRED PPI All Commodities (113y) & Industrial Production (107y) Kondratiev Bandpass",
                badge = if (state.timeRange == KondratievTimeRange.Y5 || state.timeRange == KondratievTimeRange.Y10) "100Y" else state.timeRange.label
            ) {
                GenericMultiLineChart(
                    dates = state.longDates,
                    series = state.longLines,
                    valueFormatter = { String.format("%+.2f", it) },
                    axisFormatter = { String.format("%.1f", it) },
                    referenceLineY = 0.0,
                    resetKey = "kon_100y_${state.timeRange.label}"
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    state.longLines.forEach { s ->
                        KondratievToggleChip(series = s, onToggle = { viewModel.toggleLongSeries(s.id) })
                    }
                }
            }

            // 8. Tactical Asset Rotation & Allocation Playbook (Agents 1 & 2 Backtest)
            if (ds.rotationViews.isNotEmpty()) {
                AssetRotationPlaybookCard(
                    rotationViews = ds.rotationViews,
                    selectedView = state.selectedRotationView,
                    onSelectView = { viewModel.selectRotationView(it) }
                )
            }

            // 9. 6th Kondratiev Transition Scorecard
            if (ds.sixthWaveScorecard.isNotEmpty()) {
                SixthWaveScorecardCard(items = ds.sixthWaveScorecard)
            }

            // 10. Empirical FFT Spectral Cycle Validation
            if (ds.spectralSummary.isNotEmpty()) {
                SpectralValidationCard(items = ds.spectralSummary)
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResonanceHeroCard(ds: KondratievDataset) {
    val scoreColor = when {
        ds.resonanceScore >= 25.0 -> EmeraldUp
        ds.resonanceScore <= -25.0 -> CoralDown
        ds.resonanceScore >= 0.0 -> ElectricBlue
        else -> AmberAccent
    }
    val progress = ((ds.resonanceScore + 100.0) / 200.0).coerceIn(0.0, 1.0).toFloat()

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "四周期共振指数 Four-Cycle Resonance",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = ds.resonanceRegime,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scoreColor
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(scoreColor.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = String.format("%+.1f", ds.resonanceScore),
                        color = scoreColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // Resonance Gauge Bar (-100 to +100)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(NavySurfaceHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(scoreColor)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("-100 康波萧条底", color = TextSecondary, fontSize = 10.sp)
                    Text("0 中性", color = TextSecondary, fontSize = 10.sp)
                    Text("+100 多周期共振扩张", color = TextSecondary, fontSize = 10.sp)
                }
            }

            // Regime badges: Kitchin + Macro + Coordinate
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(label = "基钦: ${ds.kitchinQuadrant}", color = ElectricBlue)
                StatusPill(label = "宏观: ${ds.macroQuadrant}", color = AmberAccent)
            }

            Text(
                text = "康波坐标: ${ds.waveCoordinate}",
                color = TextSecondary,
                fontSize = 11.sp
            )

            // Key Live Macro Strip
            HorizontalDivider(color = SubtleBorder, thickness = 0.8.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MacroMiniMetric("US CPI", ds.keyMacro.usCpiYoy?.let { String.format("%.1f%%", it) } ?: "—")
                MacroMiniMetric("US PPI", ds.keyMacro.usPpiYoy?.let { String.format("%.1f%%", it) } ?: "—")
                MacroMiniMetric("US 10Y", ds.keyMacro.us10y?.let { String.format("%.2f%%", it) } ?: "—")
                MacroMiniMetric("Real 10Y", ds.keyMacro.usReal10y?.let { String.format("%.2f%%", it) } ?: "—")
                MacroMiniMetric("TCU", ds.keyMacro.usTcu?.let { String.format("%.1f%%", it) } ?: "—")
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MacroMiniMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = TextSecondary, fontSize = 10.sp)
        Text(text = value, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FourCycleClockGrid(cycles: List<CycleClockItem>) {
    val rows = cycles.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { cycle ->
                    CycleClockCard(
                        item = cycle,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CycleClockCard(
    item: CycleClockItem,
    modifier: Modifier = Modifier
) {
    val phaseColor = when {
        item.phase.contains("Prosperity", ignoreCase = true) -> EmeraldUp
        item.phase.contains("Recovery", ignoreCase = true) -> ElectricBlue
        item.phase.contains("Recession", ignoreCase = true) -> AmberAccent
        item.phase.contains("Depression", ignoreCase = true) -> CoralDown
        else -> TextSecondary
    }
    val arrow = if (item.causalMom >= 0.0) "▲" else "▼"

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, phaseColor.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.cnName,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${item.weightPct}%",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
            Text(
                text = item.name,
                color = TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(phaseColor.copy(alpha = 0.16f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "$arrow ${item.phase}",
                    color = phaseColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "CF ${String.format("%+.2f", item.cfZ)}",
                    color = TextPrimary,
                    fontSize = 10.sp
                )
                Text(
                    text = "Mom ${String.format("%+.2f", item.causalMom)}",
                    color = if (item.causalMom >= 0) EmeraldUp else CoralDown,
                    fontSize = 10.sp
                )
                Text(
                    text = "${item.monthsInPhase}m",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun AssetRotationPlaybookCard(
    rotationViews: Map<String, List<AssetRotationItem>>,
    selectedView: String,
    onSelectView: (String) -> Unit
) {
    val activeRows = rotationViews[selectedView].orEmpty()

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "5. 大类资产涛动配置矩阵 Asset Rotation",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = "Causal forward returns across Agent 1–2 global assets (2007–2026) ranked by Sharpe",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(rotationViews.keys.toList()) { key ->
                    val selected = key == selectedView
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectView(key) },
                        label = {
                            Text(
                                text = key,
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

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Asset", modifier = Modifier.weight(1.6f), color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text("Ann Ret", modifier = Modifier.weight(0.75f), color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    Text("Sharpe", modifier = Modifier.weight(0.65f), color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    Text("Stance", modifier = Modifier.weight(0.95f), color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                }
                HorizontalDivider(color = SubtleBorder, thickness = 0.8.dp)

                activeRows.forEach { row ->
                    val retColor = if (row.annRet >= 0) EmeraldUp else CoralDown
                    val stanceColor = when {
                        row.stance.contains("Overweight", ignoreCase = true) -> EmeraldUp
                        row.stance.contains("Constructive", ignoreCase = true) -> ElectricBlue
                        row.stance.contains("Underweight", ignoreCase = true) -> CoralDown
                        else -> TextSecondary
                    }
                    val shortStance = when {
                        row.stance.contains("Overweight", ignoreCase = true) -> "超配 OW"
                        row.stance.contains("Constructive", ignoreCase = true) -> "偏多 +"
                        row.stance.contains("Underweight", ignoreCase = true) -> "低配 UW"
                        else -> "中性 N"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.6f)) {
                            Text(
                                text = row.asset,
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = row.assetClass,
                                color = TextSecondary,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = String.format("%+.1f%%", row.annRet),
                            modifier = Modifier.weight(0.75f),
                            color = retColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = String.format("%+.2f", row.sharpe),
                            modifier = Modifier.weight(0.65f),
                            color = if (abs(row.sharpe) >= 0.5) retColor else TextPrimary,
                            fontSize = 11.sp,
                            textAlign = TextAlign.End
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.95f)
                                .padding(start = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(stanceColor.copy(alpha = 0.16f))
                                .padding(vertical = 3.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = shortStance,
                                color = stanceColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SixthWaveScorecardCard(items: List<SixthWaveItem>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "6. 第六轮康波领先指标 Scorecard",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = "Historical percentile rank tracking AI CapEx, Hard Assets & US-China divergence",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            items.forEach { item ->
                val pct = (item.pctRank ?: 50.0).coerceIn(0.0, 100.0)
                val barColor = when {
                    pct >= 80.0 -> PurpleAccent
                    pct >= 55.0 -> EmeraldUp
                    pct <= 25.0 -> CoralDown
                    else -> ElectricBlue
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(NavySurfaceHigh)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.indicator,
                            modifier = Modifier.weight(1f),
                            color = TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${item.latest?.let { String.format("%.2f", it) } ?: "—"} (${pct.toInt()}%ile)",
                            color = barColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(NavyBackground)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((pct / 100.0).toFloat())
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(barColor)
                        )
                    }
                    Text(
                        text = "${item.signal} • ${item.role}",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SpectralValidationCard(items: List<SpectralSummaryItem>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "7. 频谱周期实证检验 FFT Spectral Proof",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = "% variance energy in Kitchin (3.5y), Juglar (10y), Kuznets (20y) & Kondratiev (55y) bands",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                    Text("Series", modifier = Modifier.weight(1.7f), color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    Text("Peak", modifier = Modifier.weight(0.55f), color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    Text("Kit", modifier = Modifier.weight(0.5f), color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    Text("Jug", modifier = Modifier.weight(0.5f), color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    Text("Kuz", modifier = Modifier.weight(0.5f), color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                    Text("Kon", modifier = Modifier.weight(0.5f), color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                }
                HorizontalDivider(color = SubtleBorder, thickness = 0.8.dp)

                items.forEach { sp ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sp.indicator,
                            modifier = Modifier.weight(1.7f),
                            color = TextPrimary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = sp.topPeakY?.let { String.format("%.1fy", it) } ?: "—",
                            modifier = Modifier.weight(0.55f),
                            color = ElectricBlue,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = String.format("%.0f%%", sp.kitchinPct),
                            modifier = Modifier.weight(0.5f),
                            color = if (sp.kitchinPct >= 25.0) EmeraldUp else TextSecondary,
                            fontSize = 10.sp,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = String.format("%.0f%%", sp.juglarPct),
                            modifier = Modifier.weight(0.5f),
                            color = if (sp.juglarPct >= 20.0) ElectricBlue else TextSecondary,
                            fontSize = 10.sp,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = String.format("%.0f%%", sp.kuznetsPct),
                            modifier = Modifier.weight(0.5f),
                            color = if (sp.kuznetsPct >= 10.0) AmberAccent else TextSecondary,
                            fontSize = 10.sp,
                            textAlign = TextAlign.End
                        )
                        Text(
                            text = String.format("%.0f%%", sp.kondratievPct),
                            modifier = Modifier.weight(0.5f),
                            color = if (sp.kondratievPct >= 15.0) CoralDown else TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = if (sp.kondratievPct >= 15.0) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KondratievChartCard(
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
private fun KondratievToggleChip(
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
                fontSize = 11.sp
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
