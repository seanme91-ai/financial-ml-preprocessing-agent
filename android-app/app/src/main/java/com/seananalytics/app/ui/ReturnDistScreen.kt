package com.seananalytics.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.AssetCalibrationRow
import com.seananalytics.app.data.AssetDistributionItem
import com.seananalytics.app.data.MonthlyTimeRange
import com.seananalytics.app.data.RegimeAssetFilter
import com.seananalytics.app.data.ReturnDistBenchmarkRow
import com.seananalytics.app.data.ReturnDistDataset
import com.seananalytics.app.data.ReturnDistScenario
import com.seananalytics.app.data.ReturnDistSortMode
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

private val AmberAccent = Color(0xFFF59E0B)
private val PurpleAccent = Color(0xFFA855F7)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReturnDistScreen(
    viewModel: ReturnDistViewModel,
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
                        text = "Return Distribution",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestDate} • Agent 8 v6.1 (0 Trained)"
                    } ?: "Agent 8 • EconMoE-Net v6.1 Skewed-t Mixture"
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            },
            actions = {
                AppUpdateIconButton(updateAvailable = updateAvailable, onClick = onUpdateClick)
                IconButton(onClick = { viewModel.refresh(forceRefresh = true) }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Agent 8 Return Distributions",
                        tint = ElectricBlue
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = NavyBackground)
        )

        if (state.isLoading && state.dataset == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ElectricBlue)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Loading Agent 8 EconMoE-Net v6.1...",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            return@Column
        }

        val ds = state.dataset
        val activeScenario = state.activeScenario
        val featuredAsset = state.featuredAsset

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.errorMessage != null) {
                Text(
                    text = state.errorMessage ?: "",
                    color = CoralDown,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            // 1. Hero Overview & Zero-Training Calibration Scorecard
            if (ds != null && activeScenario != null) {
                HeroOverviewCard(ds = ds, scenario = activeScenario)
            }

            // 2. Scenario Mode Selector (13 Macro Scenarios)
            if (ds != null && activeScenario != null) {
                ScenarioSelectorCard(
                    ds = ds,
                    selectedKey = state.selectedScenarioKey,
                    activeScenario = activeScenario,
                    onSelectScenario = { viewModel.selectScenario(it) }
                )
            }

            // 3. Interactive Skewed-t Mixture Probability Density Curve Viewer
            if (featuredAsset != null && activeScenario != null) {
                DensityViewerCard(
                    scenarioLabel = activeScenario.label,
                    featured = featuredAsset,
                    allAssets = activeScenario.assets,
                    onSelectAsset = { viewModel.selectAsset(it) }
                )
            }

            // 4. 34-Asset Return Distribution Cards (Filterable, Sortable, Interactive Box-Whisker)
            if (activeScenario != null) {
                AssetDistributionsSectionCard(
                    scenario = activeScenario,
                    items = state.filteredAssets,
                    selectedAssetKey = state.selectedAssetKey,
                    assetFilter = state.assetFilter,
                    sortMode = state.sortMode,
                    onSelectFilter = { viewModel.selectAssetFilter(it) },
                    onSelectSort = { viewModel.selectSortMode(it) },
                    onSelectAsset = { viewModel.selectAsset(it) }
                )
            }

            // 5. Historical 20-Year Strictly Causal Predictive Fan Chart
            if (ds != null && ds.historicalFans.isNotEmpty() && state.activeFan != null) {
                HistoricalFanCard(
                    ds = ds,
                    selectedFanKey = state.selectedFanKey,
                    timeRange = state.fanTimeRange,
                    onSelectFan = { viewModel.selectFanKey(it) },
                    onSelectRange = { viewModel.selectFanTimeRange(it) }
                )
            }

            // 6. Blind 20-Year Distributional Benchmarks & Per-Asset Calibration
            if (ds != null && ds.benchmarks.isNotEmpty()) {
                DistBenchmarksCard(
                    benchmarks = ds.benchmarks,
                    perAsset = ds.perAssetCalibration,
                    showPerAsset = state.showPerAssetCalExpanded,
                    onTogglePerAsset = { viewModel.togglePerAssetCalibration() }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// =============================================================================
// CARD 1: HERO OVERVIEW & CALIBRATION SCORECARD
// =============================================================================

@Composable
private fun HeroOverviewCard(
    ds: ReturnDistDataset,
    scenario: ReturnDistScenario
) {
    val env61 = ds.benchmarks.firstOrNull { it.suite == "Causal Env-Only" && it.model.contains("v6.1") }
    val orc61 = ds.benchmarks.firstOrNull { it.suite == "Oracle 1Y Macro" && it.model.contains("v6.1") }

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ECONMOE-NET V6.1 • AGENT 8",
                        color = ElectricBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "7-Regime Skewed Student-t Mixture",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmeraldUp.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${ds.modelInfo.trainedParams} TRAINED",
                        color = EmeraldUp,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "Full 1-year conditional return densities via exact Law-of-Total-Variance conservation, 4-factor structural macro cubature (${ds.modelInfo.nCubatureComponents} components), Heston/OU + VIX3M/MOVE/HAR vol, and asset-class skewness & Student-t tails.",
                color = TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KpiPill(
                    title = "Active Regime",
                    value = scenario.primaryRegime.split(" ").first(),
                    sub = "${String.format(Locale.US, "%.0f%%", scenario.primaryProbPct)} • u=${String.format(Locale.US, "%.2f", scenario.macroUncertaintyScale)}",
                    valueColor = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
                KpiPill(
                    title = "Env-Only NLL",
                    value = env61?.let { String.format(Locale.US, "%.3f", it.nllAll34) } ?: "--",
                    sub = env61?.let { "CRPS ${String.format(Locale.US, "%.2f%%", it.crpsTrad31Pct)}" } ?: "20Y Blind",
                    valueColor = EmeraldUp,
                    modifier = Modifier.weight(1f)
                )
                KpiPill(
                    title = "Oracle Cov90",
                    value = orc61?.let { String.format(Locale.US, "%.1f%%", it.cov90Pct) } ?: "--",
                    sub = orc61?.let { "PIT SD ${String.format(Locale.US, "%.3f", it.avgPitStd)}" } ?: "Target 90%",
                    valueColor = AmberAccent,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun KpiPill(
    title: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(text = title, color = TextSecondary, fontSize = 10.sp, maxLines = 1)
        Text(
            text = value,
            color = valueColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(text = sub, color = TextSecondary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// =============================================================================
// CARD 2: MACRO SCENARIO SELECTOR
// =============================================================================

@Composable
private fun ScenarioSelectorCard(
    ds: ReturnDistDataset,
    selectedKey: String,
    activeScenario: ReturnDistScenario,
    onSelectScenario: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Macro Scenario & Uncertainty",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${activeScenario.primaryRegime} (${String.format(Locale.US, "%.0f%%", activeScenario.primaryProbPct)})",
                    color = ElectricBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ds.scenarioOrder) { key ->
                    val sc = ds.scenarios[key] ?: return@items
                    val selected = key == selectedKey
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectScenario(key) },
                        label = {
                            Text(
                                text = sc.label,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (selected) ElectricBlue else SubtleBorder)
                    )
                }
            }
        }
    }
}

// =============================================================================
// CARD 3: INTERACTIVE SKEWED-T MIXTURE DENSITY VIEWER
// =============================================================================

@Composable
private fun DensityViewerCard(
    scenarioLabel: String,
    featured: AssetDistributionItem,
    allAssets: List<AssetDistributionItem>,
    onSelectAsset: (String) -> Unit
) {
    val quickNames = listOf(
        "S&P 500", "Nasdaq Composite", "US 20+Y Treasury (TLT)", "US High Yield (HYG)",
        "Gold (USD/oz)", "WTI Crude (USD/bbl)", "Natural Gas (USD/MMBtu)", "USD/JPY", "US 10Y Yield (pct)"
    )
    val quickItems = quickNames.mapNotNull { k -> allAssets.firstOrNull { it.asset == k } }
    val u = if (featured.unit == "bps") "bp" else "%"

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = featured.shortName,
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${featured.assetClass} • $scenarioLabel",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "P(>0) ${String.format(Locale.US, "%.1f%%", featured.probPosPct)}",
                        color = if (featured.probPosPct >= 50.0) EmeraldUp else CoralDown,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Skew ${String.format(Locale.US, "%+.2f", featured.skewQ9010)} • ν=${String.format(Locale.US, "%.1f", featured.tailNu)}",
                        color = TextSecondary,
                        fontSize = 10.5.sp
                    )
                }
            }

            // Quick asset selector pills
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(quickItems, key = { it.asset }) { item ->
                    val sel = item.asset == featured.asset
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectAsset(item.asset) },
                        label = { Text(item.shortName.substringBefore(" ("), fontSize = 10.5.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PurpleAccent.copy(alpha = 0.22f),
                            selectedLabelColor = PurpleAccent,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (sel) PurpleAccent else SubtleBorder)
                    )
                }
            }

            // Smooth Skewed-t Mixture PDF Density Canvas
            DensityCurveChart(item = featured, chartHeight = 200.dp)

            // Key Summary Metrics Grid
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniStat("Mean", "${fmtVal(featured.expected1y, featured.unit)}$u", AmberAccent, Modifier.weight(1f))
                MiniStat("Median P50", "${fmtVal(featured.medianP50, featured.unit)}$u", EmeraldUp, Modifier.weight(1f))
                MiniStat("Cond Vol", "${fmtAbs(featured.condVol1y, featured.unit)}$u", ElectricBlue, Modifier.weight(1f))
                MiniStat("CVaR 5%", "${fmtVal(featured.cvar5pct, featured.unit)}$u", CoralDown, Modifier.weight(1f))
            }

            // Complete Quantile Ribbon: P5 / P10 / P25 / P50 / P75 / P90 / P95
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                QuantileCell("P5", featured.p5, featured.unit, CoralDown)
                QuantileCell("P10", featured.p10, featured.unit, CoralDown.copy(alpha = 0.85f))
                QuantileCell("P25", featured.p25, featured.unit, TextSecondary)
                QuantileCell("P50", featured.medianP50, featured.unit, EmeraldUp)
                QuantileCell("P75", featured.p75, featured.unit, TextSecondary)
                QuantileCell("P90", featured.p90, featured.unit, ElectricBlue.copy(alpha = 0.9f))
                QuantileCell("P95", featured.p95, featured.unit, ElectricBlue)
            }

            val tailLbl = if (featured.unit == "bps") "±100bp" else "±20%"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Tail Drop (<${if (featured.unit == "bps") "-100bp" else "-20%"}): ${String.format(Locale.US, "%.1f%%", featured.probDropPct)}",
                    color = CoralDown,
                    fontSize = 10.5.sp
                )
                Text(
                    text = "Big Gain (>${if (featured.unit == "bps") "+100bp" else "+20%"}): ${String.format(Locale.US, "%.1f%%", featured.probGainPct)}",
                    color = EmeraldUp,
                    fontSize = 10.5.sp
                )
                Text(
                    text = "Asym ($tailLbl): ${String.format(Locale.US, "%.2fx", featured.asymRatio)}",
                    color = TextSecondary,
                    fontSize = 10.5.sp
                )
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, color = TextSecondary, fontSize = 9.5.sp, maxLines = 1)
        Text(text = value, color = color, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun QuantileCell(label: String, value: Double, unit: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, color = TextSecondary, fontSize = 9.sp)
        Text(
            text = if (unit == "bps") String.format(Locale.US, "%+.0f", value) else String.format(Locale.US, "%+.0f%%", value),
            color = color,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

// =============================================================================
// CARD 4: 34-ASSET RETURN DISTRIBUTION CARDS WITH BOX-AND-WHISKER BARS
// =============================================================================

@Composable
private fun AssetDistributionsSectionCard(
    scenario: ReturnDistScenario,
    items: List<AssetDistributionItem>,
    selectedAssetKey: String,
    assetFilter: RegimeAssetFilter,
    sortMode: ReturnDistSortMode,
    onSelectFilter: (RegimeAssetFilter) -> Unit,
    onSelectSort: (ReturnDistSortMode) -> Unit,
    onSelectAsset: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "34-Asset Distributions (${items.size})",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Tap asset to inspect PDF",
                    color = ElectricBlue,
                    fontSize = 10.5.sp
                )
            }

            // Asset Class Filter Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(RegimeAssetFilter.entries) { f ->
                    val sel = f == assetFilter
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectFilter(f) },
                        label = { Text(f.label, fontSize = 10.5.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.2f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (sel) ElectricBlue else SubtleBorder)
                    )
                }
            }

            // Sort Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ReturnDistSortMode.entries) { sm ->
                    val sel = sm == sortMode
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectSort(sm) },
                        label = { Text(sm.label, fontSize = 10.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AmberAccent.copy(alpha = 0.2f),
                            selectedLabelColor = AmberAccent,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (sel) AmberAccent else SubtleBorder)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            for (item in items) {
                AssetDistributionRowCard(
                    item = item,
                    isSelected = item.asset == selectedAssetKey,
                    onClick = { onSelectAsset(item.asset) }
                )
            }
        }
    }
}

@Composable
private fun AssetDistributionRowCard(
    item: AssetDistributionItem,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val u = if (item.unit == "bps") "bp" else "%"
    val borderColor = if (isSelected) ElectricBlue else SubtleBorder
    val bgColor = if (isSelected) ElectricBlue.copy(alpha = 0.08f) else NavySurfaceHigh

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isSelected) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(ElectricBlue))
                    }
                    Text(
                        text = item.shortName,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${item.assetClass} • Vol ${fmtAbs(item.condVol1y, item.unit)}$u • Skew ${String.format(Locale.US, "%+.2f", item.skewQ9010)}",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "P50 ${fmtVal(item.medianP50, item.unit)}$u",
                    color = if (item.medianP50 >= 0.0) EmeraldUp else CoralDown,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "P(>0) ${String.format(Locale.US, "%.0f%%", item.probPosPct)} • CVaR ${fmtVal(item.cvar5pct, item.unit)}$u",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
        }

        // Horizontal Box-and-Whisker Range Bar: [P5 -- [P25 | P50 | P75] -- P95] with zero tick
        BoxWhiskerBar(item = item)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("P5 ${fmtVal(item.p5, item.unit)}$u", color = CoralDown, fontSize = 9.5.sp)
            Text("IQR [${fmtVal(item.p25, item.unit)}, ${fmtVal(item.p75, item.unit)}]", color = TextSecondary, fontSize = 9.5.sp)
            Text("P95 ${fmtVal(item.p95, item.unit)}$u", color = ElectricBlue, fontSize = 9.5.sp)
        }
    }
    if (isSelected) {
        HorizontalDivider(color = borderColor.copy(alpha = 0.5f), thickness = 1.dp)
    }
}

@Composable
private fun BoxWhiskerBar(item: AssetDistributionItem) {
    // Symmetric scale per unit class so bars are visually comparable across assets
    val maxBound = if (item.unit == "bps") {
        max(220.0, max(abs(item.p5), abs(item.p95)) * 1.05)
    } else {
        max(55.0, max(abs(item.p5), abs(item.p95)) * 1.05)
    }
    val minBound = if (item.unit == "bps") -maxBound else max(-100.0, -maxBound)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
    ) {
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val span = max(1e-6, maxBound - minBound)
        fun xOf(v: Double): Float = (((v - minBound) / span).coerceIn(0.0, 1.0) * w).toFloat()

        // Background rail
        drawRoundRect(
            color = SubtleBorder.copy(alpha = 0.55f),
            topLeft = Offset(0f, cy - 2.dp.toPx()),
            size = Size(w, 4.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )

        // Zero tick
        val zx = xOf(0.0)
        drawLine(
            color = TextSecondary.copy(alpha = 0.7f),
            start = Offset(zx, 1.dp.toPx()),
            end = Offset(zx, h - 1.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )

        // P5 to P95 whisker
        val x5 = xOf(item.p5)
        val x95 = xOf(item.p95)
        drawLine(
            color = ElectricBlue.copy(alpha = 0.65f),
            start = Offset(x5, cy),
            end = Offset(x95, cy),
            strokeWidth = 2.dp.toPx()
        )
        drawCircle(color = CoralDown, radius = 2.5.dp.toPx(), center = Offset(x5, cy))
        drawCircle(color = ElectricBlue, radius = 2.5.dp.toPx(), center = Offset(x95, cy))

        // P25 to P75 IQR box
        val x25 = xOf(item.p25)
        val x75 = xOf(item.p75)
        drawRoundRect(
            color = ElectricBlue.copy(alpha = 0.40f),
            topLeft = Offset(x25, cy - 5.dp.toPx()),
            size = Size(max(2f, x75 - x25), 10.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )

        // Median P50 bar
        val x50 = xOf(item.medianP50)
        drawLine(
            color = EmeraldUp,
            start = Offset(x50, cy - 6.dp.toPx()),
            end = Offset(x50, cy + 6.dp.toPx()),
            strokeWidth = 2.2.dp.toPx()
        )

        // Mean dot
        val xMean = xOf(item.expected1y)
        drawCircle(color = AmberAccent, radius = 2.8.dp.toPx(), center = Offset(xMean, cy))
    }
}

// =============================================================================
// CARD 5: HISTORICAL 20-YEAR STRICTLY CAUSAL PREDICTIVE FAN CHART
// =============================================================================

@Composable
private fun HistoricalFanCard(
    ds: ReturnDistDataset,
    selectedFanKey: String,
    timeRange: MonthlyTimeRange,
    onSelectFan: (String) -> Unit,
    onSelectRange: (MonthlyTimeRange) -> Unit
) {
    val activeFan = ds.historicalFans[selectedFanKey] ?: ds.historicalFans.values.firstOrNull() ?: return

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Causal 20Y Predictive Fan",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${activeFan.shortName} • Zero-Lookahead Stage-1 P5/P25/P50/P75/P95 vs Actual",
                        color = TextSecondary,
                        fontSize = 10.5.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ElectricBlue.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Cov90 ${String.format(Locale.US, "%.1f%%", activeFan.cov90Pct)}",
                        color = ElectricBlue,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ds.historicalFans.keys.toList()) { fk ->
                    val f = ds.historicalFans[fk] ?: return@items
                    val sel = fk == selectedFanKey
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectFan(fk) },
                        label = { Text(f.shortName.substringBefore(" ("), fontSize = 10.5.sp, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldUp.copy(alpha = 0.20f),
                            selectedLabelColor = EmeraldUp,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (sel) EmeraldUp else SubtleBorder)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (tr in MonthlyTimeRange.entries) {
                    val sel = tr == timeRange
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectRange(tr) },
                        label = { Text(tr.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.20f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = BorderStroke(1.dp, if (sel) ElectricBlue else SubtleBorder)
                    )
                }
            }

            ReturnDistFanChart(
                dates = ds.historicalFanDates,
                fan = activeFan,
                timeRange = timeRange,
                chartHeight = 215.dp
            )
        }
    }
}

// =============================================================================
// CARD 6: BLIND 20-YEAR DISTRIBUTIONAL BENCHMARKS & PER-ASSET CALIBRATION
// =============================================================================

@Composable
private fun DistBenchmarksCard(
    benchmarks: List<ReturnDistBenchmarkRow>,
    perAsset: List<AssetCalibrationRow>,
    showPerAsset: Boolean,
    onTogglePerAsset: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Blind 20Y Proper Scoring Benchmarks",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Strictly proper scoring rules (Gneiting & Raftery 2007): lower NLL & CRPS win; target Cov90 = 90%, PIT SD = 0.289.",
                color = TextSecondary,
                fontSize = 10.5.sp
            )

            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text("Suite / Model", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.1f))
                Text("NLL", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                Text("CRPS", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
                Text("Cov90", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
            }

            val mainSuites = benchmarks.filter { !it.suite.startsWith("Annual ") }
            for (b in mainSuites) {
                val isV61 = b.model.contains("v6.1")
                val rowBg = if (isV61) EmeraldUp.copy(alpha = 0.08f) else Color.Transparent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(rowBg)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(2.1f)) {
                        Text(
                            text = b.suite,
                            color = if (isV61) EmeraldUp else TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = b.model.replace("EconMoE-Net ", ""),
                            color = TextPrimary,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%.3f", b.nllAll34),
                        color = if (isV61) EmeraldUp else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = if (isV61) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.75f)
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f%%", b.crpsTrad31Pct),
                        color = if (isV61) ElectricBlue else TextSecondary,
                        fontSize = 10.5.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.85f)
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f%%", b.cov90Pct),
                        color = TextPrimary,
                        fontSize = 10.5.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }

            if (perAsset.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder, thickness = 1.dp)
                TextButton(
                    onClick = onTogglePerAsset,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (showPerAsset) "Hide 34-Asset Calibration Breakdown" else "Show 34-Asset Calibration Breakdown (dNLL vs v5)",
                        color = ElectricBlue,
                        fontSize = 11.5.sp
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (showPerAsset) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (showPerAsset) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(NavySurfaceHigh)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text("Asset", color = TextSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.6f))
                        Text("Env dNLL", color = TextSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
                        Text("S1 dNLL", color = TextSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
                        Text("Orc C90", color = TextSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                    }
                    for (r in perAsset) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(r.asset, color = TextPrimary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.6f))
                            Text(
                                text = String.format(Locale.US, "%+.3f", r.envOnlyDNll),
                                color = if (r.envOnlyDNll < 0.0) EmeraldUp else CoralDown,
                                fontSize = 10.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.85f)
                            )
                            Text(
                                text = String.format(Locale.US, "%+.3f", r.stage1DNll),
                                color = if (r.stage1DNll < 0.0) EmeraldUp else CoralDown,
                                fontSize = 10.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.85f)
                            )
                            Text(
                                text = String.format(Locale.US, "%.0f%%", r.oracleCov90V61),
                                color = TextSecondary,
                                fontSize = 10.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.75f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun fmtVal(v: Double, unit: String): String {
    return if (unit == "bps") String.format(Locale.US, "%+.0f", v) else String.format(Locale.US, "%+.1f", v)
}

private fun fmtAbs(v: Double, unit: String): String {
    return if (unit == "bps") String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
}
