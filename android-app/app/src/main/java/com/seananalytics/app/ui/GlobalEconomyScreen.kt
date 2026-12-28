package com.seananalytics.app.ui

import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CountryEconomyMetric
import com.seananalytics.app.data.EconChartMetric
import com.seananalytics.app.data.EconNewsData
import com.seananalytics.app.data.EconNewsItem
import com.seananalytics.app.data.EconRegionFilter
import com.seananalytics.app.data.EconSortMode
import com.seananalytics.app.data.EconTimeRange
import com.seananalytics.app.data.GlobalEconomyDataset
import com.seananalytics.app.data.MalaysiaSectorItem
import com.seananalytics.app.data.MalaysiaSpotlightData
import com.seananalytics.app.data.MalaysiaSubTab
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

private val EconAmber = Color(0xFFF59E0B)
private val EconPurple = Color(0xFFA855F7)
private val EconTeal = Color(0xFF14B8A6)

private enum class EconomySubSection(val label: String) {
    MACRO("Global Macro"),
    YIELD_CURVES("Yield Curves")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalEconomyScreen(
    viewModel: GlobalEconomyViewModel,
    yieldCurveViewModel: YieldCurveViewModel,
    updateAvailable: Boolean,
    onUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val yieldState by yieldCurveViewModel.uiState.collectAsState()
    var selectedSection by rememberSaveable { mutableStateOf(EconomySubSection.MACRO) }
    val context = LocalContext.current

    fun openUrl(url: String) {
        if (url.isBlank()) return
        runCatching {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase(Locale.US)
            if (scheme != "https" && scheme != "http") return
            val intent = Intent(Intent.ACTION_VIEW, uri)
            context.startActivity(intent)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NavyBackground)
    ) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = if (selectedSection == EconomySubSection.MACRO) "Global Economy" else "Sovereign Yield Curves",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = if (selectedSection == EconomySubSection.MACRO) {
                        state.dataset?.let { ds ->
                            "${ds.sourceLabel} • As of ${ds.latestDate} • Agent 10 (12 Countries + MY)"
                        } ?: "Agent 10 • Major Economies & Malaysia Live Macro Intelligence"
                    } else {
                        yieldState.dataset?.let { ds ->
                            "${ds.sourceLabel} • 7 Economies • As of ${ds.latestDate}"
                        } ?: "Loading global sovereign yield curves..."
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            actions = {
                AppUpdateIconButton(updateAvailable = updateAvailable, onClick = onUpdateClick)
                IconButton(
                    onClick = {
                        if (selectedSection == EconomySubSection.MACRO) {
                            viewModel.refresh(forceRefresh = true)
                        } else {
                            yieldCurveViewModel.refresh(forceRefresh = true)
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = if (selectedSection == EconomySubSection.MACRO) {
                            "Refresh Agent 10 Global Economy data"
                        } else {
                            "Refresh yield curves"
                        },
                        tint = ElectricBlue
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = NavyBackground)
        )

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            EconomySubSection.entries.forEachIndexed { index, section ->
                SegmentedButton(
                    selected = selectedSection == section,
                    onClick = { selectedSection = section },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = EconomySubSection.entries.size
                    ),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = ElectricBlue.copy(alpha = 0.22f),
                        activeContentColor = ElectricBlue,
                        activeBorderColor = ElectricBlue,
                        inactiveContainerColor = NavySurfaceHigh,
                        inactiveContentColor = TextSecondary,
                        inactiveBorderColor = SubtleBorder
                    )
                ) {
                    Text(
                        text = section.label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (selectedSection == EconomySubSection.YIELD_CURVES) {
            YieldCurveContent(viewModel = yieldCurveViewModel)
            return@Column
        }

        if (state.isLoading && state.dataset == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ElectricBlue)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Loading Agent 10 Global & Malaysia Macro...",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            return@Column
        }

        val ds = state.dataset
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

            if (ds != null) {
                // 1. Global Macro Pulse Hero & Executive Brief
                GlobalMacroHeroCard(
                    ds = ds,
                    malaysia = state.malaysiaCountry,
                    showAllTakeaways = state.showAllTakeaways,
                    onSelectMalaysia = { viewModel.selectCountry("MY") },
                    onToggleTakeaways = { viewModel.toggleAllTakeaways() }
                )

                // 2. Interactive Global Business Cycle Map (Growth vs CPI 4-Quadrant Scatter)
                BusinessCycleMapCard(
                    countries = state.cycleCountries,
                    selectedCode = state.selectedCountryCode,
                    regionFilter = state.cycleRegionFilter,
                    onSelectRegion = { viewModel.selectCycleRegionFilter(it) },
                    onSelectCountry = { viewModel.selectCountry(it) }
                )

                // 3. Interactive Country Deep-Dive Profile (All 12 Countries, Malaysia default)
                state.selectedCountry?.let { activeCountry ->
                    CountryDeepDiveCard(
                        allCountries = ds.countries,
                        country = activeCountry,
                        globalMedianCpi = ds.overview.globalMedianCpiYoy,
                        globalGdpGrowth = ds.overview.globalGdpGrowthYoy,
                        onSelectCountry = { viewModel.selectCountry(it) }
                    )
                }

                // 4. Dedicated Malaysia Live Official Telemetry Spotlight (DOSM + BNM)
                val (myGdpDates, myGdpSeries) = state.malaysiaGdpChartData
                val (myCpiDates, myCpiSeries) = state.malaysiaCpiChartData
                MalaysiaSpotlightCard(
                    spotlight = ds.malaysiaSpotlight,
                    subTab = state.malaysiaSubTab,
                    gdpDates = myGdpDates,
                    gdpSeries = myGdpSeries,
                    cpiDates = myCpiDates,
                    cpiSeries = myCpiSeries,
                    onSelectSubTab = { viewModel.selectMalaysiaSubTab(it) }
                )

                // 5. Multi-Country Comparative Charts & Sortable 12-Country Leaderboard
                val (compDates, compSeries) = state.comparisonChartData
                GlobalComparisonAndLeaderboardCard(
                    metric = state.chartMetric,
                    timeRange = state.chartTimeRange,
                    dates = compDates,
                    series = compSeries,
                    leaderboard = state.leaderboardCountries,
                    selectedCountryCode = state.selectedCountryCode,
                    regionFilter = state.leaderboardRegionFilter,
                    sortMode = state.leaderboardSortMode,
                    onSelectMetric = { viewModel.selectChartMetric(it) },
                    onSelectRange = { viewModel.selectChartTimeRange(it) },
                    onToggleChartCountry = { viewModel.toggleChartCountry(it) },
                    onSelectRegionFilter = { viewModel.selectLeaderboardRegionFilter(it) },
                    onSelectSortMode = { viewModel.selectLeaderboardSortMode(it) },
                    onSelectCountry = { viewModel.selectCountry(it) }
                )

                // 6. Live Global & Malaysia Macro News & Central Bank Radar
                EconNewsRadarCard(
                    news = ds.news,
                    filteredItems = state.filteredNews,
                    selectedFocus = state.selectedNewsFocus,
                    showAllNews = state.showAllNews,
                    onSelectFocus = { viewModel.selectNewsFocus(it) },
                    onToggleShowAll = { viewModel.toggleAllNews() },
                    onOpenUrl = { openUrl(it) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// =============================================================================
// CARD 1: GLOBAL MACRO PULSE HERO & MALAYSIA OVERVIEW
// =============================================================================

@Composable
private fun GlobalMacroHeroCard(
    ds: GlobalEconomyDataset,
    malaysia: CountryEconomyMetric?,
    showAllTakeaways: Boolean,
    onSelectMalaysia: () -> Unit,
    onToggleTakeaways: () -> Unit
) {
    val ov = ds.overview
    val globalColor = healthScoreColor(ov.globalHealthScore)
    val myScore = malaysia?.healthScore ?: 70.0
    val myColor = healthScoreColor(myScore)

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
                        text = "GLOBAL ECONOMIC CONDITIONS • AGENT 10",
                        color = ElectricBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = ov.globalRegimeLabel,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(globalColor.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${ds.modelInfo.nCountries} ECONOMIES",
                        color = globalColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Dual Radial Arc Gauges: Global Pulse vs Malaysia Flagship Health
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                EconArcGaugeTile(
                    title = "Global Macro Health",
                    score = ov.globalHealthScore,
                    subtitle = "GDP-Wt • \$${String.format(Locale.US, "%.0f", ov.totalGdpTUsd)}T",
                    accent = globalColor,
                    modifier = Modifier.weight(1f)
                )
                EconArcGaugeTile(
                    title = "\uD83C\uDDF2\uD83C\uDDFE Malaysia Health",
                    score = myScore,
                    subtitle = malaysia?.let { "Rank #${it.healthRank}/12 • ${shortCycleLabel(it.cycleKey)}" } ?: "ASEAN Spotlight",
                    accent = myColor,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectMalaysia() }
                )
            }

            // 4 Quick Global KPI Tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EconKpiTile(
                    label = "Global GDP",
                    value = fmtSignedPct(ov.globalGdpGrowthYoy),
                    sub = "GDP-weighted",
                    valueColor = if (ov.globalGdpGrowthYoy >= 2.0) EmeraldUp else EconAmber,
                    modifier = Modifier.weight(1f)
                )
                EconKpiTile(
                    label = "Median CPI",
                    value = "${String.format(Locale.US, "%.2f", ov.globalMedianCpiYoy)}%",
                    sub = "Monthly BIS",
                    valueColor = cpiColor(ov.globalMedianCpiYoy),
                    modifier = Modifier.weight(1f)
                )
                EconKpiTile(
                    label = "Real Rate",
                    value = fmtSignedPct(ov.globalAvgRealRate),
                    sub = "Policy − CPI",
                    valueColor = if (ov.globalAvgRealRate >= 0.0) ElectricBlue else EconAmber,
                    modifier = Modifier.weight(1f)
                )
                EconKpiTile(
                    label = "CB Cycle",
                    value = "${ov.easingCount}/${ov.holdCount}/${ov.tighteningCount}",
                    sub = "Cut/Hold/Hike",
                    valueColor = EconPurple,
                    modifier = Modifier.weight(1f)
                )
            }

            // Regional Macro Pulse Strip (2x2)
            if (ov.regions.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Text(
                    text = "REGIONAL MACRO SNAPSHOT",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ov.regions.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { reg ->
                                val rCol = healthScoreColor(reg.avgHealth)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(NavySurfaceHigh)
                                        .padding(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = reg.key,
                                            color = TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = String.format(Locale.US, "%.1f", reg.avgHealth),
                                            color = rCol,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = "GDP ${fmtSignedPct(reg.avgGdpYoy)} • CPI ${String.format(Locale.US, "%.1f%%", reg.avgCpiYoy)}",
                                        color = TextSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "Eq 1Y ${fmtSignedPct(reg.avgEq1y)}",
                                        color = signedColor(reg.avgEq1y),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Executive Takeaways
            if (ov.executiveTakeaways.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EXECUTIVE GLOBAL & MALAYSIA BRIEF",
                        color = ElectricBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    if (ov.executiveTakeaways.size > 3) {
                        TextButton(onClick = onToggleTakeaways) {
                            Text(
                                text = if (showAllTakeaways) "Show Less" else "All ${ov.executiveTakeaways.size}",
                                color = ElectricBlue,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                val visible = if (showAllTakeaways) ov.executiveTakeaways else ov.executiveTakeaways.take(3)
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    visible.forEach { bullet ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(NavySurfaceHigh)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(ElectricBlue)
                            )
                            Text(
                                text = bullet,
                                color = TextPrimary,
                                fontSize = 11.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// CARD 2: INTERACTIVE GLOBAL BUSINESS CYCLE MAP (4-QUADRANT SCATTER)
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BusinessCycleMapCard(
    countries: List<CountryEconomyMetric>,
    selectedCode: String,
    regionFilter: EconRegionFilter,
    onSelectRegion: (EconRegionFilter) -> Unit,
    onSelectCountry: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = "Global Business Cycle Map",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Real GDP Growth (X) vs Headline CPI Inflation (Y) • Tap any dot or chip to inspect",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EconRegionFilter.entries) { rf ->
                    val sel = regionFilter == rf
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectRegion(rf) },
                        label = { Text(rf.label, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = ElectricBlue
                        )
                    )
                }
            }

            // 4-Quadrant Interactive Canvas Scatter Plot (density-scaled text)
            val axisTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 9.sp.toPx() }
            val quadTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 8.5.sp.toPx() }
            val dotTextPx = with(androidx.compose.ui.platform.LocalDensity.current) { 9.sp.toPx() }
            val axisPaint = remember(axisTextPx) {
                Paint().apply {
                    color = android.graphics.Color.parseColor("#94A3B8")
                    textSize = axisTextPx
                    isAntiAlias = true
                    textAlign = Paint.Align.CENTER
                }
            }
            val quadPaint = remember(quadTextPx) {
                Paint().apply {
                    color = android.graphics.Color.parseColor("#CBD5E1")
                    textSize = quadTextPx
                    isAntiAlias = true
                    isFakeBoldText = true
                }
            }
            val dotLabelPaint = remember(dotTextPx) {
                Paint().apply {
                    color = android.graphics.Color.parseColor("#F8FAFC")
                    textSize = dotTextPx
                    isAntiAlias = true
                    isFakeBoldText = true
                    textAlign = Paint.Align.CENTER
                }
            }

            val minGdp = -0.5
            val maxGdp = (countries.mapNotNull { it.gdpGrowthYoy }.maxOrNull() ?: 7.0).coerceAtLeast(6.5) + 1.0
            val minCpi = 0.0
            val maxCpi = (countries.mapNotNull { it.cpiYoy }.maxOrNull() ?: 5.5).coerceAtLeast(5.0) + 0.8
            val midGdpDm = 1.8
            val midGdpEm = 3.5
            val midCpi = 3.0

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(235.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavySurfaceHigh)
                    .padding(6.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(countries) {
                            val leftPad = 40.dp.toPx()
                            val rightPad = 14.dp.toPx()
                            val topPad = 16.dp.toPx()
                            val bottomPad = 26.dp.toPx()
                            val pw = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                            val ph = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                            detectTapGestures { tap ->
                                var bestCode: String? = null
                                var bestDist = 44.dp.toPx()
                                for (c in countries) {
                                    val g = c.gdpGrowthYoy ?: continue
                                    val p = c.cpiYoy ?: continue
                                    val cx = leftPad + (((g - minGdp) / (maxGdp - minGdp)).toFloat().coerceIn(0f, 1f)) * pw
                                    val cy = topPad + (((maxCpi - p) / (maxCpi - minCpi)).toFloat().coerceIn(0f, 1f)) * ph
                                    val d = hypot((tap.x - cx).toDouble(), (tap.y - cy).toDouble()).toFloat()
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestCode = c.code
                                    }
                                }
                                bestCode?.let { onSelectCountry(it) }
                            }
                        }
                ) {
                    val leftPad = 40.dp.toPx()
                    val rightPad = 14.dp.toPx()
                    val topPad = 16.dp.toPx()
                    val bottomPad = 26.dp.toPx()
                    val pw = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val ph = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                    fun gx(v: Double): Float = leftPad + (((v - minGdp) / (maxGdp - minGdp)).toFloat().coerceIn(0f, 1f)) * pw
                    fun py(v: Double): Float = topPad + (((maxCpi - v) / (maxCpi - minCpi)).toFloat().coerceIn(0f, 1f)) * ph

                    val splitX = gx(midGdpDm)
                    val splitXEm = gx(midGdpEm)
                    val splitY = py(midCpi)

                    // 4 subtle quadrant fills (DM hurdle 1.8% left boundary; EM hurdle 3.5% dashed overlay)
                    drawRect(
                        color = CoralDown.copy(alpha = 0.08f),
                        topLeft = Offset(leftPad, topPad),
                        size = Size(splitX - leftPad, splitY - topPad)
                    )
                    drawRect(
                        color = EconAmber.copy(alpha = 0.08f),
                        topLeft = Offset(splitX, topPad),
                        size = Size(leftPad + pw - splitX, splitY - topPad)
                    )
                    drawRect(
                        color = ElectricBlue.copy(alpha = 0.07f),
                        topLeft = Offset(leftPad, splitY),
                        size = Size(splitX - leftPad, topPad + ph - splitY)
                    )
                    drawRect(
                        color = EmeraldUp.copy(alpha = 0.09f),
                        topLeft = Offset(splitX, splitY),
                        size = Size(leftPad + pw - splitX, topPad + ph - splitY)
                    )

                    // Quadrant divider lines (DM 1.8% & EM 3.5% growth hurdles, 3.0% CPI hurdle)
                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    drawLine(ElectricBlue.copy(alpha = 0.65f), Offset(splitX, topPad), Offset(splitX, topPad + ph), 1.2.dp.toPx(), pathEffect = dash)
                    drawLine(EconAmber.copy(alpha = 0.65f), Offset(splitXEm, topPad), Offset(splitXEm, topPad + ph), 1.2.dp.toPx(), pathEffect = dash)
                    drawLine(SubtleBorder, Offset(leftPad, splitY), Offset(leftPad + pw, splitY), 1.2.dp.toPx(), pathEffect = dash)
                    drawContext.canvas.nativeCanvas.drawText("DM 1.8%", splitX, topPad + 11.dp.toPx(), axisPaint)
                    drawContext.canvas.nativeCanvas.drawText("EM 3.5%", splitXEm, topPad + 11.dp.toPx(), axisPaint)

                    // Outer axes
                    drawLine(SubtleBorder, Offset(leftPad, topPad), Offset(leftPad, topPad + ph), 1.dp.toPx())
                    drawLine(SubtleBorder, Offset(leftPad, topPad + ph), Offset(leftPad + pw, topPad + ph), 1.dp.toPx())

                    // Quadrant labels
                    quadPaint.textAlign = Paint.Align.LEFT
                    quadPaint.color = android.graphics.Color.parseColor("#FB7185")
                    drawContext.canvas.nativeCanvas.drawText("STAGFLATION", leftPad + 8f, topPad + 24f, quadPaint)
                    quadPaint.color = android.graphics.Color.parseColor("#38BDF8")
                    drawContext.canvas.nativeCanvas.drawText("DISINFLATION", leftPad + 8f, topPad + ph - 10f, quadPaint)
                    quadPaint.textAlign = Paint.Align.RIGHT
                    quadPaint.color = android.graphics.Color.parseColor("#F59E0B")
                    drawContext.canvas.nativeCanvas.drawText("REFLATION", leftPad + pw - 8f, topPad + 24f, quadPaint)
                    quadPaint.color = android.graphics.Color.parseColor("#22C55E")
                    drawContext.canvas.nativeCanvas.drawText("GOLDILOCKS", leftPad + pw - 8f, topPad + ph - 10f, quadPaint)

                    // Axis ticks
                    axisPaint.textAlign = Paint.Align.RIGHT
                    for (yv in listOf(0.0, 2.0, 4.0, 6.0)) {
                        if (yv in minCpi..maxCpi) {
                            drawContext.canvas.nativeCanvas.drawText(
                                "${yv.toInt()}%",
                                leftPad - 6.dp.toPx(),
                                py(yv) + 8f,
                                axisPaint
                            )
                        }
                    }
                    axisPaint.textAlign = Paint.Align.CENTER
                    for (xv in listOf(0.0, 2.0, 4.0, 6.0, 8.0)) {
                        if (xv in minGdp..maxGdp) {
                            drawContext.canvas.nativeCanvas.drawText(
                                "${xv.toInt()}%",
                                gx(xv),
                                size.height - 4.dp.toPx(),
                                axisPaint
                            )
                        }
                    }

                    // Country scatter points
                    countries.forEach { c ->
                        val g = c.gdpGrowthYoy ?: return@forEach
                        val p = c.cpiYoy ?: return@forEach
                        val cx = gx(g)
                        val cy = py(p)
                        val dotColor = cycleColor(c.cycleKey)
                        val isSelected = c.code == selectedCode
                        val isMy = c.code == "MY"

                        if (isSelected || isMy) {
                            drawCircle(
                                color = if (isSelected) ElectricBlue else EmeraldUp,
                                radius = (if (isSelected) 11.dp else 9.dp).toPx(),
                                center = Offset(cx, cy),
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                        drawCircle(
                            color = dotColor,
                            radius = (if (isSelected) 6.5.dp else 5.dp).toPx(),
                            center = Offset(cx, cy)
                        )
                        val labelY = if (cy > topPad + 30f) cy - 11.dp.toPx() else cy + 17.dp.toPx()
                        drawContext.canvas.nativeCanvas.drawText(c.code, cx, labelY, dotLabelPaint)
                    }
                }
            }

            // Quick tap chips under scatter plot
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                countries.forEach { c ->
                    val sel = c.code == selectedCode
                    val cCol = cycleColor(c.cycleKey)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) ElectricBlue.copy(alpha = 0.2f) else NavySurfaceHigh)
                            .border(
                                width = 1.dp,
                                color = if (sel) ElectricBlue else SubtleBorder,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onSelectCountry(c.code) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(cCol)
                        )
                        Text(
                            text = "${c.flag} ${c.code}",
                            color = if (sel) ElectricBlue else TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

// =============================================================================
// CARD 3: INTERACTIVE COUNTRY DEEP-DIVE PROFILE (ALL 12 COUNTRIES)
// =============================================================================

@Composable
private fun CountryDeepDiveCard(
    allCountries: List<CountryEconomyMetric>,
    country: CountryEconomyMetric,
    globalMedianCpi: Double,
    globalGdpGrowth: Double,
    onSelectCountry: (String) -> Unit
) {
    val cColor = cycleColor(country.cycleKey)
    val hColor = healthScoreColor(country.healthScore)

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "COUNTRY ECONOMIC DEEP-DIVE",
                color = ElectricBlue,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )

            // 12-Country Selector Strip (Malaysia first)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(allCountries, key = { it.code }) { item ->
                    val sel = item.code == country.code
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectCountry(item.code) },
                        label = {
                            Text(
                                text = "${item.flag} ${item.shortName}",
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.24f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = ElectricBlue
                        )
                    )
                }
            }

            // Country Identity Header + Health Score + Cycle Badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavySurfaceHigh)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "${country.flag} ${country.name}",
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val nomStr = country.gdpNominalTUsd?.let { "\$${String.format(Locale.US, "%.2f", it)}T GDP" } ?: ""
                    val pcapStr = country.gdpPerCapitaUsd?.let { "\$${String.format(Locale.US, "%,d", it)}/cap" } ?: ""
                    Text(
                        text = "${country.region} (${country.group}) • $nomStr • $pcapStr",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(cColor.copy(alpha = 0.18f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = country.cycleLabel,
                                color = cColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Rank #${country.healthRank}/12",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = String.format(Locale.US, "%.1f", country.healthScore),
                        color = hColor,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "HEALTH /100",
                        color = TextSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 5-Pillar Health Decomposition
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                country.pillars.forEach { p ->
                    val pCol = healthScoreColor(p.score)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${p.label} (${p.weightPct}%)",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f", p.score),
                                color = pCol,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        EconLinearBar(fraction = (p.score / 100.0).toFloat(), color = pCol)
                    }
                }
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))

            // 12-Metric Macro & Market Scorecard Grid (4 rows x 3 cols)
            val gdpDeltaGlobal = country.gdpGrowthYoy?.let { it - globalGdpGrowth }
            val cpiDeltaGlobal = country.cpiYoy?.let { it - globalMedianCpi }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Row 1: Growth, Inflation, Unemployment
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EconKpiTile(
                        label = "Real GDP (${country.gdpAsOf})",
                        value = country.gdpGrowthYoy?.let { fmtSignedPct(it) } ?: "—",
                        sub = gdpDeltaGlobal?.let { "vs Glob ${fmtSignedPct(it)}" } ?: "Annual YoY",
                        valueColor = country.gdpGrowthYoy?.let { if (it >= 2.0) EmeraldUp else if (it >= 0.5) EconAmber else CoralDown } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = "CPI (${country.cpiAsOf})",
                        value = country.cpiYoy?.let { "${String.format(Locale.US, "%.2f", it)}%" } ?: "—",
                        sub = cpiDeltaGlobal?.let { "vs Med ${String.format(Locale.US, "%+.1f", it)}pp" } ?: "Headline YoY",
                        valueColor = country.cpiYoy?.let { cpiColor(it) } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = "Unemployment",
                        value = country.unemploymentPct?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "—",
                        sub = country.unemploymentAsOf.ifBlank { "Labor Force" },
                        valueColor = country.unemploymentPct?.let { if (it <= 4.0) EmeraldUp else if (it <= 5.5) EconAmber else CoralDown } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Row 2: Policy Rate, Real Rate, 10Y Yield / 2s10s
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EconKpiTile(
                        label = country.policyRateName,
                        value = country.policyRatePct?.let { "${String.format(Locale.US, "%.2f", it)}%" } ?: "—",
                        sub = country.policyRate12mChg?.let { "12M ${String.format(Locale.US, "%+.2f", it)}pp" } ?: country.policyAsOf,
                        valueColor = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = "Real Policy Rate",
                        value = country.realPolicyRatePct?.let { fmtSignedPct(it) } ?: "—",
                        sub = country.policyStance.substringBefore(" ("),
                        valueColor = country.realPolicyRatePct?.let { if (it >= 0.0) EmeraldUp else EconAmber } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = if (country.yield10y != null) "10Y Sovereign" else "BIS Credit Gap",
                        value = country.yield10y?.let { "${String.format(Locale.US, "%.2f", it)}%" }
                            ?: country.creditGapPp?.let { "${String.format(Locale.US, "%+.1f", it)}pp" }
                            ?: "—",
                        sub = country.yield2s10sBps?.let { "2s10s ${String.format(Locale.US, "%+.0f", it)}bp" }
                            ?: country.privateCreditGdp?.let { "Priv ${String.format(Locale.US, "%.0f%%", it)} GDP" }
                            ?: "BIS 2026",
                        valueColor = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Row 3: External & Fiscal Balance Sheet
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EconKpiTile(
                        label = "Curr Account",
                        value = country.currentAccountGdp?.let { "${String.format(Locale.US, "%+.1f", it)}%" } ?: "—",
                        sub = country.exportsGdp?.let { "Exp ${String.format(Locale.US, "%.0f%%", it)} GDP" } ?: "% of GDP",
                        valueColor = country.currentAccountGdp?.let { signedColor(it) } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = "Gov Debt / GDP",
                        value = country.govDebtGdp?.let { "${String.format(Locale.US, "%.0f", it)}%" } ?: "—",
                        sub = country.fiscalBalanceGdp?.let { "Fisc ${String.format(Locale.US, "%+.1f%%", it)}" } ?: country.govDebtAsOf,
                        valueColor = country.govDebtGdp?.let { if (it <= 70.0) EmeraldUp else if (it <= 105.0) EconAmber else CoralDown } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = "FX Reserves",
                        value = country.reservesUsdB?.let { "\$${String.format(Locale.US, "%.0f", it)}B" } ?: "—",
                        sub = country.reservesMonths?.let { "${String.format(Locale.US, "%.1f", it)} mo imports" } ?: "World Bank",
                        valueColor = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Row 4: Financial Markets & Property
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EconKpiTile(
                        label = country.equityName,
                        value = country.equityRet1y?.let { fmtSignedPct(it) } ?: "—",
                        sub = "3M ${country.equityRet3m?.let { fmtSignedPct(it) } ?: "—"} • ${if (country.equityAbove200d) ">200d" else "<200d"}",
                        valueColor = country.equityRet1y?.let { signedColor(it) } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = country.fxQuoteLabel,
                        value = country.fxSpot?.let {
                            val dec = if (country.code in setOf("JP", "ID", "KR")) "%.1f" else "%.4f"
                            String.format(Locale.US, dec, it)
                        } ?: "—",
                        sub = "1Y FX ${country.fxRet1y?.let { fmtSignedPct(it) } ?: "—"}",
                        valueColor = country.fxRet1y?.let { signedColor(it) } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    EconKpiTile(
                        label = "Housing / REER",
                        value = country.propertyYoyPct?.let { fmtSignedPct(it) } ?: "—",
                        sub = country.reerIndex?.let { "REER ${String.format(Locale.US, "%.1f", it)}" } ?: "BIS Real Prop",
                        valueColor = country.propertyYoyPct?.let { signedColor(it) } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Policy Outlook Banner
            if (country.policyOutlook.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ElectricBlue.copy(alpha = 0.12f))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalance,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "MONETARY POLICY OUTLOOK",
                            color = ElectricBlue,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = country.policyOutlook,
                            color = TextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            // Strengths & Risks Diagnostics
            if (country.strengths.isNotEmpty() || country.risks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    country.strengths.forEach { s ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(EmeraldUp.copy(alpha = 0.10f))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TrendingUp,
                                contentDescription = null,
                                tint = EmeraldUp,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(14.dp)
                            )
                            Text(text = s, color = TextPrimary, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }
                    country.risks.forEach { rk ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CoralDown.copy(alpha = 0.10f))
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = CoralDown,
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .size(14.dp)
                            )
                            Text(text = rk, color = TextPrimary, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// CARD 4: MALAYSIA OFFICIAL LIVE TELEMETRY SPOTLIGHT (DOSM + BNM)
// =============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MalaysiaSpotlightCard(
    spotlight: MalaysiaSpotlightData,
    subTab: MalaysiaSubTab,
    gdpDates: List<String>,
    gdpSeries: List<ChartLineSeries>,
    cpiDates: List<String>,
    cpiSeries: List<ChartLineSeries>,
    onSelectSubTab: (MalaysiaSubTab) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, EmeraldUp.copy(alpha = 0.45f)),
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
                        text = "\uD83C\uDDF2\uD83C\uDDFE MALAYSIA LIVE OFFICIAL TELEMETRY",
                        color = EmeraldUp,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "DOSM & Bank Negara Malaysia",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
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
                        text = "OPR ${spotlight.oprRate?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"}",
                        color = EmeraldUp,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                MalaysiaSubTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = subTab == tab,
                        onClick = { onSelectSubTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(idx, MalaysiaSubTab.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = EmeraldUp.copy(alpha = 0.22f),
                            activeContentColor = EmeraldUp,
                            activeBorderColor = EmeraldUp,
                            inactiveContainerColor = NavySurfaceHigh,
                            inactiveContentColor = TextSecondary,
                            inactiveBorderColor = SubtleBorder
                        )
                    ) {
                        Text(text = tab.label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            when (subTab) {
                MalaysiaSubTab.GDP_SECTORS -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EconKpiTile(
                            label = "GDP ${spotlight.latestGdpQuarter}",
                            value = spotlight.latestGdpYoy?.let { fmtSignedPct(it) } ?: "—",
                            sub = "Real YoY (DOSM)",
                            valueColor = EmeraldUp,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "GDP QoQ",
                            value = spotlight.latestGdpQoq?.let { fmtSignedPct(it) } ?: "—",
                            sub = "Quarter-on-Qtr",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "IPI (${spotlight.ipi.date})",
                            value = spotlight.ipi.yoyPct?.let { fmtSignedPct(it) } ?: "—",
                            sub = "MoM ${spotlight.ipi.momPct?.let { fmtSignedPct(it) } ?: "—"}",
                            valueColor = spotlight.ipi.yoyPct?.let { signedColor(it) } ?: TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (gdpDates.isNotEmpty() && gdpSeries.isNotEmpty()) {
                        Text(
                            text = "QUARTERLY REAL GDP TRAJECTORY (16 QUARTERS • DOSM)",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        GenericMultiLineChart(
                            dates = gdpDates,
                            series = gdpSeries,
                            valueFormatter = { v -> fmtSignedPct(v) },
                            axisFormatter = { v -> String.format(Locale.US, "%.0f%%", v) },
                            referenceLineY = 0.0,
                            chartHeight = 185.dp,
                            resetKey = "my_gdp_qtr"
                        )
                    }

                    if (spotlight.supplySectors.isNotEmpty()) {
                        Text(
                            text = "SUPPLY-SIDE SECTORS (${spotlight.supplyQuarter} • SHARE & YoY %)",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spotlight.supplySectors.forEach { s ->
                                MalaysiaSectorBarRow(item = s)
                            }
                        }
                    }

                    if (spotlight.demandComponents.isNotEmpty()) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                        Text(
                            text = "DEMAND / EXPENDITURE DRIVERS (${spotlight.supplyQuarter})",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spotlight.demandComponents.forEach { d ->
                                MalaysiaSectorBarRow(item = d)
                            }
                        }
                    }
                }

                MalaysiaSubTab.TRADE_FX -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EconKpiTile(
                            label = "Exports (${spotlight.tradeMonth})",
                            value = spotlight.tradeExportsRmB?.let { "RM ${String.format(Locale.US, "%.1f", it)}B" } ?: "—",
                            sub = spotlight.tradeExportsYoyPct?.let { "YoY ${fmtSignedPct(it)}" } ?: "Monthly DOSM",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "Imports",
                            value = spotlight.tradeImportsRmB?.let { "RM ${String.format(Locale.US, "%.1f", it)}B" } ?: "—",
                            sub = "Merchandise",
                            valueColor = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "Trade Balance",
                            value = spotlight.tradeBalanceRmB?.let {
                                val sign = if (it >= 0) "+" else "-"
                                "${sign}RM ${String.format(Locale.US, "%.1f", abs(it))}B"
                            } ?: "—",
                            sub = when {
                                spotlight.tradeBalanceRmB == null -> "Monthly Balance"
                                spotlight.tradeBalanceRmB >= 0.0 -> "Monthly Surplus"
                                else -> "Monthly Deficit"
                            },
                            valueColor = spotlight.tradeBalanceRmB?.let { signedColor(it) } ?: TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (spotlight.tradeSitc.isNotEmpty()) {
                        Text(
                            text = "KEY EXPORT ENGINES BY SITC (${spotlight.tradeMonth})",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val maxExp = spotlight.tradeSitc.maxOfOrNull { it.exportsRmB ?: 0.0 }?.coerceAtLeast(1.0) ?: 100.0
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spotlight.tradeSitc.forEachIndexed { idx, t ->
                                val col = ChartPalette[idx % ChartPalette.size]
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${t.label} (${t.exportSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"})",
                                            color = TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        val balStr = t.balanceRmB?.let { String.format(Locale.US, "%+.1fB", it) } ?: ""
                                        Text(
                                            text = "RM ${t.exportsRmB?.let { String.format(Locale.US, "%.1f", it) } ?: "—"}B (Net $balStr)",
                                            color = col,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    EconLinearBar(fraction = ((t.exportsRmB ?: 0.0) / maxExp).toFloat(), color = col)
                                }
                            }
                        }
                    }

                    if (spotlight.bnmFx.isNotEmpty()) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                        Text(
                            text = "BANK NEGARA MALAYSIA OFFICIAL FX (${spotlight.bnmFxDate})",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spotlight.bnmFx.chunked(3).forEach { trio ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    trio.forEach { fx ->
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(NavySurfaceHigh)
                                                .padding(horizontal = 8.dp, vertical = 7.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(text = fx.pair, color = TextSecondary, fontSize = 9.sp, maxLines = 1)
                                            Text(
                                                text = String.format(Locale.US, "%.4f", fx.middleRate),
                                                color = TextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    repeat(3 - trio.size) { Spacer(modifier = Modifier.weight(1f)) }
                                }
                            }
                        }
                    }

                    if (spotlight.commodityDrivers.isNotEmpty()) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                        Text(
                            text = "EXTERNAL COMMODITY & TECH EXPORT DRIVERS",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spotlight.commodityDrivers.chunked(2).forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    pair.forEach { drv ->
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(9.dp))
                                                .background(NavySurfaceHigh)
                                                .padding(9.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(text = drv.label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                            Text(
                                                text = "${drv.price?.let { String.format(Locale.US, "%.2f", it) } ?: "—"} ${drv.unit}",
                                                color = ElectricBlue,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "3M ${drv.ret3m?.let { fmtSignedPct(it) } ?: "—"} • 1Y ${drv.ret1y?.let { fmtSignedPct(it) } ?: "—"}",
                                                color = drv.ret1y?.let { signedColor(it) } ?: TextSecondary,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                MalaysiaSubTab.PRICES_JOBS -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EconKpiTile(
                            label = "Headline CPI",
                            value = spotlight.latestHeadlineCpiYoy?.let { "${String.format(Locale.US, "%.2f", it)}%" } ?: "—",
                            sub = spotlight.latestCpiMonth,
                            valueColor = spotlight.latestHeadlineCpiYoy?.let { cpiColor(it) } ?: TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "Core CPI",
                            value = spotlight.latestCoreCpiYoy?.let { "${String.format(Locale.US, "%.2f", it)}%" } ?: "—",
                            sub = "Ex-volatile/admin",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "BNM OPR",
                            value = spotlight.oprRate?.let { "${String.format(Locale.US, "%.2f", it)}%" } ?: "—",
                            sub = "MPC ${spotlight.oprDate}",
                            valueColor = EmeraldUp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (cpiDates.isNotEmpty() && cpiSeries.isNotEmpty()) {
                        Text(
                            text = "MALAYSIA MONTHLY HEADLINE VS CORE CPI YoY % (DOSM)",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        GenericMultiLineChart(
                            dates = cpiDates,
                            series = cpiSeries,
                            valueFormatter = { v -> "${String.format(Locale.US, "%.2f", v)}%" },
                            axisFormatter = { v -> String.format(Locale.US, "%.1f%%", v) },
                            referenceLineY = 2.0,
                            chartHeight = 185.dp,
                            resetKey = "my_cpi_monthly"
                        )
                    }

                    // Interbank & Labor Force Strips
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EconKpiTile(
                            label = "BNM Interbank",
                            value = spotlight.interbank.month1?.let { "${String.format(Locale.US, "%.2f", it)}%" } ?: "—",
                            sub = "O/N ${spotlight.interbank.overnight?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"} • 1W ${spotlight.interbank.week1?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"}",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        EconKpiTile(
                            label = "Labor (${spotlight.labor.date})",
                            value = spotlight.labor.unemploymentRate?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "—",
                            sub = "Part ${spotlight.labor.participationRate?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"} • ${spotlight.labor.employedMillions?.let { String.format(Locale.US, "%.2fM", it) } ?: ""}",
                            valueColor = EmeraldUp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MalaysiaSectorBarRow(item: MalaysiaSectorItem) {
    val yoy = item.yoyPct
    val barCol = if (yoy == null) TextSecondary else if (yoy >= 4.0) EmeraldUp else if (yoy >= 0.0) ElectricBlue else CoralDown
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${item.label} (${item.sharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"} share)",
                color = TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (yoy != null) "YoY ${fmtSignedPct(yoy)}" else "YoY —",
                color = barCol,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        val frac = if (yoy != null) ((abs(yoy)) / 18.0).coerceIn(0.04, 1.0).toFloat() else 0f
        EconLinearBar(fraction = frac, color = barCol)
    }
}

// =============================================================================
// CARD 5: MULTI-COUNTRY COMPARATIVE CHARTS & 12-COUNTRY LEADERBOARD
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlobalComparisonAndLeaderboardCard(
    metric: EconChartMetric,
    timeRange: EconTimeRange,
    dates: List<String>,
    series: List<ChartLineSeries>,
    leaderboard: List<CountryEconomyMetric>,
    selectedCountryCode: String,
    regionFilter: EconRegionFilter,
    sortMode: EconSortMode,
    onSelectMetric: (EconChartMetric) -> Unit,
    onSelectRange: (EconTimeRange) -> Unit,
    onToggleChartCountry: (String) -> Unit,
    onSelectRegionFilter: (EconRegionFilter) -> Unit,
    onSelectSortMode: (EconSortMode) -> Unit,
    onSelectCountry: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = "Cross-Country Macro & Market Tracker",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${metric.label} • Tap countries below to compare • Drag chart to inspect",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            // Metric Selector Row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EconChartMetric.entries) { m ->
                    val sel = metric == m
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectMetric(m) },
                        label = { Text(m.shortLabel, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = ElectricBlue
                        )
                    )
                }
            }

            // Time Range Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EconTimeRange.entries) { rng ->
                    val sel = timeRange == rng
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectRange(rng) },
                        label = { Text(rng.label, fontSize = 10.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EconPurple.copy(alpha = 0.22f),
                            selectedLabelColor = EconPurple,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = EconPurple
                        )
                    )
                }
            }

            val refY = when {
                metric.rebaseTo100 -> 100.0
                metric == EconChartMetric.CPI_YOY -> 2.0
                metric == EconChartMetric.GDP_GROWTH -> 0.0
                metric == EconChartMetric.REER -> 100.0
                else -> null
            }

            GenericMultiLineChart(
                dates = dates,
                series = series,
                valueFormatter = { v ->
                    if (metric.unitSuffix == "%") "${String.format(Locale.US, "%.2f", v)}%"
                    else String.format(Locale.US, "%.1f", v)
                },
                axisFormatter = { v ->
                    if (metric.unitSuffix == "%") String.format(Locale.US, "%.1f%%", v)
                    else String.format(Locale.US, "%.0f", v)
                },
                referenceLineY = refY,
                chartHeight = 230.dp,
                resetKey = "${metric.name}_${timeRange.name}"
            )

            // Interactive Country Toggle Legend Chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                series.forEach { s ->
                    val dotColor = ChartPalette[s.colorIndex % ChartPalette.size]
                    FilterChip(
                        selected = s.isVisible,
                        onClick = { onToggleChartCountry(s.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (s.isVisible) dotColor else TextSecondary.copy(alpha = 0.4f))
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = if (s.isVisible) Icons.Rounded.Check else Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp)
                            )
                        },
                        label = {
                            val valStr = s.latestValue?.let { v ->
                                if (metric.rebaseTo100) fmtSignedPct(v - 100.0)
                                else if (metric.unitSuffix == "%") String.format(Locale.US, "%.1f%%", v)
                                else String.format(Locale.US, "%.0f", v)
                            } ?: ""
                            Text(text = "${s.label} $valStr".trim(), fontSize = 10.sp, maxLines = 1)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NavySurfaceHigh,
                            selectedLabelColor = TextPrimary,
                            selectedTrailingIconColor = ElectricBlue,
                            containerColor = NavyBackground,
                            labelColor = TextSecondary,
                            iconColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = s.isVisible,
                            borderColor = SubtleBorder,
                            selectedBorderColor = dotColor.copy(alpha = 0.7f)
                        )
                    )
                }
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))

            // Sortable 12-Country Economic Leaderboard
            Text(
                text = "12-COUNTRY ECONOMIC SCORECARD LEADERBOARD",
                color = ElectricBlue,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EconRegionFilter.entries) { rf ->
                    val sel = regionFilter == rf
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectRegionFilter(rf) },
                        label = { Text(rf.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = ElectricBlue
                        )
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(EconSortMode.entries) { sm ->
                    val sel = sortMode == sm
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectSortMode(sm) },
                        label = { Text(sm.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EconPurple.copy(alpha = 0.22f),
                            selectedLabelColor = EconPurple,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = EconPurple
                        )
                    )
                }
            }

            // Leaderboard Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Country", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.35f))
                Text("Score", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
                Text("GDP", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.60f))
                Text("CPI", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.60f))
                Text("Eq / FX 1Y", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                leaderboard.forEach { c ->
                    val isSel = c.code == selectedCountryCode
                    val hCol = healthScoreColor(c.healthScore)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isSel) ElectricBlue.copy(alpha = 0.14f) else NavySurfaceHigh)
                            .border(
                                width = if (isSel) 1.dp else 0.dp,
                                color = if (isSel) ElectricBlue else Color.Transparent,
                                shape = RoundedCornerShape(9.dp)
                            )
                            .clickable { onSelectCountry(c.code) }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.35f)) {
                            Text(
                                text = "${c.flag} ${c.shortName}",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${shortCycleLabel(c.cycleKey)} • Rate ${c.policyRatePct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—"}",
                                color = TextSecondary,
                                fontSize = 9.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%.1f", c.healthScore),
                            color = hCol,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.55f)
                        )
                        Text(
                            text = c.gdpGrowthYoy?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "—",
                            color = c.gdpGrowthYoy?.let { if (it >= 2.0) EmeraldUp else if (it >= 0.5) EconAmber else CoralDown } ?: TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.60f)
                        )
                        Text(
                            text = c.cpiYoy?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                            color = c.cpiYoy?.let { cpiColor(it) } ?: TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.60f)
                        )
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.weight(0.95f)
                        ) {
                            Text(
                                text = c.equityRet1y?.let { fmtSignedPct(it) } ?: "—",
                                color = c.equityRet1y?.let { signedColor(it) } ?: TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "FX ${c.fxRet1y?.let { fmtSignedPct(it) } ?: "—"}",
                                color = c.fxRet1y?.let { signedColor(it) } ?: TextSecondary,
                                fontSize = 9.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// CARD 6: LIVE GLOBAL & MALAYSIA MACRO NEWS & CENTRAL BANK RADAR
// =============================================================================

@Composable
private fun EconNewsRadarCard(
    news: EconNewsData,
    filteredItems: List<EconNewsItem>,
    selectedFocus: String,
    showAllNews: Boolean,
    onSelectFocus: (String) -> Unit,
    onToggleShowAll: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val focusChoices = listOf(
        "All",
        "Malaysia",
        "US",
        "China",
        "Asia & ASEAN",
        "Europe",
        "Central Banks",
        "Global"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = "Global & Malaysia Macro News Radar",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "FMT • Malay Mail • CNA • CNBC • FT • BBC • Fed • ECB",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EconSentimentPill("Constructive", news.positiveCount, EmeraldUp, Modifier.weight(1f))
                EconSentimentPill("Neutral / Data", news.neutralCount, ElectricBlue, Modifier.weight(1f))
                EconSentimentPill("Risk / Headwind", news.riskCount, CoralDown, Modifier.weight(1f))
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(focusChoices) { fc ->
                    val cnt = if (fc == "All") news.totalItems else (news.focusCounts[fc] ?: 0)
                    if (fc == "All" || cnt > 0) {
                        val sel = selectedFocus == fc
                        FilterChip(
                            selected = sel,
                            onClick = { onSelectFocus(fc) },
                            label = { Text("$fc ($cnt)", fontSize = 10.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                                selectedLabelColor = ElectricBlue,
                                containerColor = NavySurfaceHigh,
                                labelColor = TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = sel,
                                borderColor = SubtleBorder,
                                selectedBorderColor = ElectricBlue
                            )
                        )
                    }
                }
            }

            val visible = if (showAllNews) filteredItems else filteredItems.take(8)
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                visible.forEach { item ->
                    val sCol = when (item.sentiment.lowercase(Locale.US)) {
                        "positive" -> EmeraldUp
                        "risk" -> CoralDown
                        else -> ElectricBlue
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(NavySurfaceHigh)
                            .clickable { onOpenUrl(item.url) }
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(sCol)
                                )
                                Text(
                                    text = "${item.source} • ${item.focus} • ${item.publishedAt}",
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = ElectricBlue,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = item.title,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 16.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (filteredItems.size > 8) {
                TextButton(
                    onClick = onToggleShowAll,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = if (showAllNews) "Show Fewer Headlines" else "Show All ${filteredItems.size} Headlines",
                        color = ElectricBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// =============================================================================
// REUSABLE PRIMITIVES & FORMATTERS
// =============================================================================

@Composable
private fun EconArcGaugeTile(
    title: String,
    score: Double,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NavySurfaceHigh)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(text = title, color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Box(modifier = Modifier.size(82.dp), contentAlignment = Alignment.Center) {
            val sweep = ((score.coerceIn(0.0, 100.0) / 100.0) * 240.0).toFloat()
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 8.dp.toPx()
                val inset = strokePx / 2f + 2f
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                drawArc(
                    color = SubtleBorder,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accent,
                    startAngle = 150f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = String.format(Locale.US, "%.1f", score),
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(text = "/100", color = TextSecondary, fontSize = 9.sp)
            }
        }
        Text(
            text = subtitle,
            color = accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EconKpiTile(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, color = TextSecondary, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text = value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(text = sub, color = TextSecondary, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EconSentimentPill(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(text = "$count", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EconLinearBar(fraction: Float, color: Color) {
    val clamped = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(SubtleBorder.copy(alpha = 0.8f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
    }
}

private fun healthScoreColor(score: Double): Color = when {
    score >= 70.0 -> EmeraldUp
    score >= 60.0 -> ElectricBlue
    score >= 50.0 -> EconAmber
    else -> CoralDown
}

private fun cycleColor(cycleKey: String): Color = when (cycleKey) {
    "Goldilocks_Expansion" -> EmeraldUp
    "Reflation_Overheating" -> EconAmber
    "Stagflation_Pressure" -> CoralDown
    else -> ElectricBlue
}

private fun shortCycleLabel(cycleKey: String): String = when (cycleKey) {
    "Goldilocks_Expansion" -> "Goldilocks"
    "Reflation_Overheating" -> "Reflation"
    "Stagflation_Pressure" -> "Stagflation"
    else -> "Disinflation"
}

private fun cpiColor(cpi: Double): Color = when {
    cpi < 0.8 -> EconAmber
    cpi <= 2.7 -> EmeraldUp
    cpi <= 3.6 -> EconAmber
    else -> CoralDown
}

private fun signedColor(v: Double): Color = if (v >= 0.0) EmeraldUp else CoralDown

private fun fmtSignedPct(v: Double): String = String.format(Locale.US, "%+.1f%%", v)
