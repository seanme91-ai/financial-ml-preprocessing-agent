package com.seananalytics.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.AiBottleneckItem
import com.seananalytics.app.data.AiChartMode
import com.seananalytics.app.data.AiCycleOverview
import com.seananalytics.app.data.AiLayerFilter
import com.seananalytics.app.data.AiLayerSummary
import com.seananalytics.app.data.AiMacroIndicator
import com.seananalytics.app.data.AiMarketSummary
import com.seananalytics.app.data.AiNewsData
import com.seananalytics.app.data.AiNewsItem
import com.seananalytics.app.data.AiResearchOssData
import com.seananalytics.app.data.AiResearchSubTab
import com.seananalytics.app.data.AiTickerMetric
import com.seananalytics.app.data.AiTickerSortMode
import com.seananalytics.app.data.AiTimeRange
import com.seananalytics.app.data.AiTrendsDataset
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.HfRegionShare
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

private val AmberAccent = Color(0xFFF59E0B)
private val PurpleAccent = Color(0xFFA855F7)
private val TealAccent = Color(0xFF14B8A6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiTrendsScreen(
    viewModel: AiTrendsViewModel,
    updateAvailable: Boolean,
    onUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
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
                        text = "World AI Trends",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestDate} • Agent 9 Intelligence"
                    } ?: "Agent 9 • Global AI Cycle, Value-Chain & Frontier Radar"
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
                IconButton(onClick = { viewModel.refresh(forceRefresh = true) }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Agent 9 World AI Trends",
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
                        text = "Loading Agent 9 World AI Intelligence...",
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
                // 1. Hero World AI Cycle, Bubble/CapEx Risk & Executive Brief
                AiCycleHeroCard(
                    ds = ds,
                    showAllTakeaways = state.showAllTakeaways,
                    showBubbleDetails = state.showBubbleDetails,
                    onToggleTakeaways = { viewModel.toggleAllTakeaways() },
                    onToggleBubbleDetails = { viewModel.toggleBubbleDetails() }
                )

                // 2. Interactive AI Value-Chain Performance & Structural Rotation Chart
                val (chartDates, chartSeries) = state.chartData
                AiValueChainChartCard(
                    market = ds.marketSummary,
                    chartMode = state.chartMode,
                    timeRange = state.timeRange,
                    dates = chartDates,
                    series = chartSeries,
                    onSelectMode = { viewModel.selectChartMode(it) },
                    onSelectRange = { viewModel.selectTimeRange(it) },
                    onToggleSeries = { viewModel.toggleChartSeries(it) }
                )

                // 3. AI Value-Chain Layers & 36-Ticker Equity Screener
                AiValueChainScreenerCard(
                    layers = ds.layers,
                    activeLayerSummary = state.activeLayerSummary,
                    tickers = state.filteredTickers,
                    selectedLayerFilter = state.selectedLayerFilter,
                    sortMode = state.tickerSortMode,
                    showAllTickers = state.showAllTickers,
                    onSelectLayer = { viewModel.selectLayerFilter(it) },
                    onSelectSort = { viewModel.selectTickerSortMode(it) },
                    onToggleShowAll = { viewModel.toggleAllTickers() }
                )

                // 4. Structural Bottlenecks, Open-Weight Geopolitics & Macro CapEx
                AiBottlenecksMacroCard(
                    bottlenecks = ds.bottlenecks,
                    regionShare = ds.researchOss.hfRegionShare,
                    macroCapex = ds.macroCapex
                )

                // 5. Frontier Research (arXiv) & Open-Source Velocity (Hugging Face + GitHub)
                AiResearchOssCard(
                    data = ds.researchOss,
                    subTab = state.researchSubTab,
                    onSelectSubTab = { viewModel.selectResearchSubTab(it) },
                    onOpenUrl = { openUrl(it) }
                )

                // 6. Live World AI News & Builder Signal Radar
                AiNewsRadarCard(
                    news = ds.news,
                    filteredItems = state.filteredNews,
                    selectedTheme = state.selectedNewsTheme,
                    showAllNews = state.showAllNews,
                    onSelectTheme = { viewModel.selectNewsTheme(it) },
                    onToggleShowAll = { viewModel.toggleAllNews() },
                    onOpenUrl = { openUrl(it) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// =============================================================================
// CARD 1: HERO WORLD AI CYCLE, BUBBLE/CAPEX RISK & EXECUTIVE BRIEF
// =============================================================================

@Composable
private fun AiCycleHeroCard(
    ds: AiTrendsDataset,
    showAllTakeaways: Boolean,
    showBubbleDetails: Boolean,
    onToggleTakeaways: () -> Unit,
    onToggleBubbleDetails: () -> Unit
) {
    val cyc: AiCycleOverview = ds.cycle
    val mkt: AiMarketSummary = ds.marketSummary
    val regimeColor = aiRegimeColor(cyc.regimeKey)
    val riskColor = aiRiskColor(cyc.bubbleRiskScore)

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
                        text = "WORLD AI INTELLIGENCE • AGENT 9",
                        color = ElectricBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = cyc.regimeLabel,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(regimeColor.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${ds.modelInfo.nTickers} AI ASSETS",
                        color = regimeColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (cyc.regimeDescription.isNotBlank()) {
                Text(
                    text = cyc.regimeDescription,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }

            // Dual Radial Arc Gauges: Cycle Score vs Bubble/CapEx Risk
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ScoreGaugeTile(
                    title = "AI Cycle Score",
                    score = cyc.compositeScore,
                    subtitle = cycleBandLabel(cyc.compositeScore),
                    accent = regimeColor,
                    modifier = Modifier.weight(1f)
                )
                ScoreGaugeTile(
                    title = "Bubble & CapEx Risk",
                    score = cyc.bubbleRiskScore,
                    subtitle = cyc.bubbleRiskLabel,
                    accent = riskColor,
                    modifier = Modifier.weight(1f)
                )
            }

            // 4 Quick Market KPI Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiKpiTile(
                    label = "AI 3M",
                    value = fmtSignedPct(mkt.aiComposite3m),
                    sub = "S&P ${fmtSignedPct(mkt.sp5003m)}",
                    valueColor = signedColor(mkt.aiComposite3m),
                    modifier = Modifier.weight(1f)
                )
                AiKpiTile(
                    label = "AI 1Y",
                    value = fmtSignedPct(mkt.aiComposite1y),
                    sub = "α ${fmtSignedPct(mkt.alphaVsSp5001y)}",
                    valueColor = signedColor(mkt.aiComposite1y),
                    modifier = Modifier.weight(1f)
                )
                AiKpiTile(
                    label = "Breadth",
                    value = "${String.format(Locale.US, "%.0f%%", mkt.breadth200dPct)}",
                    sub = ">200d SMA",
                    valueColor = if (mkt.breadth200dPct >= 55.0) EmeraldUp else AmberAccent,
                    modifier = Modifier.weight(1f)
                )
                AiKpiTile(
                    label = "Med P/E",
                    value = "${String.format(Locale.US, "%.1f", mkt.medianFwdPe)}x",
                    sub = "Rev ${fmtSignedPct(mkt.medianRevGrowthPct)}",
                    valueColor = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))

            // 5 Pillar Sub-Scores
            Text(
                text = "5-PILLAR CYCLE DECOMPOSITION",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                cyc.subScores.forEach { p ->
                    val barColor = scoreBarColor(p.score)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${p.label} (${p.weightPct}%)",
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f", p.score),
                                color = barColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearMeterBar(fraction = (p.score / 100.0).toFloat(), color = barColor)
                        Text(
                            text = p.summary,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Collapsible Bubble & CapEx Risk Decomposition
            if (cyc.bubbleComponents.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(NavySurfaceHigh)
                        .clickable { onToggleBubbleDetails() }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Bubble & CapEx Risk Factors (${cyc.bubbleComponents.size})",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = if (showBubbleDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (showBubbleDetails) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NavySurfaceHigh.copy(alpha = 0.65f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        cyc.bubbleComponents.forEach { bc ->
                            val cCol = aiRiskColor(bc.riskScore)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bc.label,
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = bc.note,
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = bc.valueDisplay,
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Risk ${String.format(Locale.US, "%.0f", bc.riskScore)}",
                                        color = cCol,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Daily Executive Intelligence Brief
            if (cyc.executiveTakeaways.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EXECUTIVE AI INTELLIGENCE BRIEF",
                        color = ElectricBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    if (cyc.executiveTakeaways.size > 3) {
                        TextButton(onClick = onToggleTakeaways) {
                            Text(
                                text = if (showAllTakeaways) "Show Less" else "All ${cyc.executiveTakeaways.size}",
                                color = ElectricBlue,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
                val visibleTakeaways = if (showAllTakeaways) {
                    cyc.executiveTakeaways
                } else {
                    cyc.executiveTakeaways.take(3)
                }
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    visibleTakeaways.forEach { bullet ->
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

@Composable
private fun ScoreGaugeTile(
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
        Text(
            text = title,
            color = TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Box(
            modifier = Modifier.size(84.dp),
            contentAlignment = Alignment.Center
        ) {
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
                Text(
                    text = "/100",
                    color = TextSecondary,
                    fontSize = 9.sp
                )
            }
        }
        Text(
            text = subtitle,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

// =============================================================================
// CARD 2: INTERACTIVE AI VALUE-CHAIN & STRUCTURAL ROTATION CHART
// =============================================================================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AiValueChainChartCard(
    market: AiMarketSummary,
    chartMode: AiChartMode,
    timeRange: AiTimeRange,
    dates: List<String>,
    series: List<ChartLineSeries>,
    onSelectMode: (AiChartMode) -> Unit,
    onSelectRange: (AiTimeRange) -> Unit,
    onToggleSeries: (String) -> Unit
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
                    text = "AI Value-Chain & Rotation Tracker",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Rebased = 100 at window start • Tap or drag chart to inspect",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AiChartMode.entries.forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = chartMode == mode,
                        onClick = { onSelectMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(idx, AiChartMode.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            activeContentColor = ElectricBlue,
                            activeBorderColor = ElectricBlue,
                            inactiveContainerColor = NavySurfaceHigh,
                            inactiveContentColor = TextSecondary,
                            inactiveBorderColor = SubtleBorder
                        )
                    ) {
                        Text(text = mode.label, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AiTimeRange.entries) { range ->
                    val selected = timeRange == range
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectRange(range) },
                        label = {
                            Text(
                                text = range.label,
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

            GenericMultiLineChart(
                dates = dates,
                series = series,
                valueFormatter = { v -> String.format(Locale.US, "%.1f", v) },
                axisFormatter = { v -> String.format(Locale.US, "%.0f", v) },
                referenceLineY = 100.0,
                chartHeight = 230.dp,
                resetKey = "${chartMode.name}_${timeRange.name}"
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                series.forEach { s ->
                    val dotColor = ChartPalette[s.colorIndex % ChartPalette.size]
                    FilterChip(
                        selected = s.isVisible,
                        onClick = { onToggleSeries(s.id) },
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
                            val pct = s.latestValue?.let { it - 100.0 }
                            val txt = if (pct != null) "${s.label} ${fmtSignedPct(pct)}" else s.label
                            Text(text = txt, fontSize = 10.sp, maxLines = 1)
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

            // Rotation Signal Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElectricBlue.copy(alpha = 0.11f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Rotation Signal: ${market.rotationSignal}",
                    color = ElectricBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "3M Leader: ${market.leadingLayer} • 3M Laggard: ${market.laggingLayer} • Compute–Software 1Y Spread: ${fmtSignedPct(market.computeVsSoftware1ySpread)}",
                    color = TextPrimary,
                    fontSize = 10.sp
                )
            }
        }
    }
}

// =============================================================================
// CARD 3: AI VALUE-CHAIN LAYERS & 36-TICKER SCREENER
// =============================================================================

@Composable
private fun AiValueChainScreenerCard(
    layers: List<AiLayerSummary>,
    activeLayerSummary: AiLayerSummary?,
    tickers: List<AiTickerMetric>,
    selectedLayerFilter: AiLayerFilter,
    sortMode: AiTickerSortMode,
    showAllTickers: Boolean,
    onSelectLayer: (AiLayerFilter) -> Unit,
    onSelectSort: (AiTickerSortMode) -> Unit,
    onToggleShowAll: () -> Unit
) {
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
                        text = "AI Value-Chain Layers & Equity Screener",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Filter across 6 global AI layers • Returns, Breadth, Fwd P/E & Growth",
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            // Layer Filter Row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(AiLayerFilter.entries) { filter ->
                    val sel = selectedLayerFilter == filter
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectLayer(filter) },
                        label = {
                            Text(
                                text = filter.label,
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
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
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = ElectricBlue
                        )
                    )
                }
            }

            // Layer Scorecard Grid (when ALL) or Selected Layer Deep-Dive Strip
            if (activeLayerSummary == null && layers.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    layers.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { lyr ->
                                val targetFilter = AiLayerFilter.entries.firstOrNull { it.key == lyr.key }
                                    ?: AiLayerFilter.ALL
                                LayerMiniCard(
                                    layer = lyr,
                                    onClick = { onSelectLayer(targetFilter) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else if (activeLayerSummary != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiKpiTile(
                        label = "3M / 1Y",
                        value = activeLayerSummary.ret1y?.let { fmtSignedPct(it) } ?: "—",
                        sub = "3M ${activeLayerSummary.ret3m?.let { fmtSignedPct(it) } ?: "—"}",
                        valueColor = activeLayerSummary.ret1y?.let { signedColor(it) } ?: TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    AiKpiTile(
                        label = "Breadth",
                        value = "${String.format(Locale.US, "%.0f%%", activeLayerSummary.breadth200dPct)}",
                        sub = "50d ${String.format(Locale.US, "%.0f%%", activeLayerSummary.breadth50dPct)}",
                        valueColor = if (activeLayerSummary.breadth200dPct >= 50.0) EmeraldUp else CoralDown,
                        modifier = Modifier.weight(1f)
                    )
                    AiKpiTile(
                        label = "Fwd P/E",
                        value = activeLayerSummary.medianFwdPe?.let { "${String.format(Locale.US, "%.1f", it)}x" } ?: "—",
                        sub = activeLayerSummary.medianRevGrowthPct?.let { "Rev ${fmtSignedPct(it)}" } ?: "—",
                        valueColor = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Sort Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(AiTickerSortMode.entries) { mode ->
                    val sel = sortMode == mode
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectSort(mode) },
                        label = { Text(text = mode.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PurpleAccent.copy(alpha = 0.22f),
                            selectedLabelColor = PurpleAccent,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = sel,
                            borderColor = SubtleBorder,
                            selectedBorderColor = PurpleAccent
                        )
                    )
                }
            }

            // Screener Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Ticker / Layer", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.45f))
                Text("3M", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.65f))
                Text("1Y", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                Text("P/E • Rev", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.05f))
            }

            val displayed = if (showAllTickers) tickers else tickers.take(10)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                displayed.forEach { t ->
                    TickerScreenerRow(item = t)
                }
            }

            if (tickers.size > 10) {
                TextButton(
                    onClick = onToggleShowAll,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = if (showAllTickers) "Collapse List" else "Show All ${tickers.size} Tickers",
                        color = ElectricBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun LayerMiniCard(
    layer: AiLayerSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val r1y = layer.ret1y
    val r3m = layer.ret3m
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .clickable { onClick() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = layer.shortLabel,
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = r1y?.let { fmtSignedPct(it) } ?: "—",
                color = r1y?.let { signedColor(it) } ?: TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "3M ${r3m?.let { fmtSignedPct(it) } ?: "—"}",
                color = r3m?.let { signedColor(it) } ?: TextSecondary,
                fontSize = 10.sp
            )
            Text(
                text = layer.medianFwdPe?.let { "P/E ${String.format(Locale.US, "%.1f", it)}x" } ?: "—",
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
        Text(
            text = "Top: ${layer.leaderTicker} (${layer.leader1y?.let { fmtSignedPct(it) } ?: "—"}) • >200d ${String.format(Locale.US, "%.0f%%", layer.breadth200dPct)}",
            color = TextSecondary,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TickerScreenerRow(item: AiTickerMetric) {
    val r3m = item.ret3m
    val r1y = item.ret1y
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1.45f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (item.above200d) EmeraldUp else CoralDown)
                )
                Text(
                    text = item.ticker,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "\$${String.format(Locale.US, "%.2f", item.price)}",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
            Text(
                text = "${item.name} • DD ${item.drawdown52w?.let { fmtSignedPct(it) } ?: "—"}",
                color = TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Text(
            text = r3m?.let { fmtSignedPct(it) } ?: "—",
            color = if (r3m != null) signedColor(r3m) else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.65f)
        )

        Text(
            text = r1y?.let { fmtSignedPct(it) } ?: "—",
            color = if (r1y != null) signedColor(r1y) else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.75f)
        )

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.weight(1.05f)
        ) {
            val peTxt = item.fwdPe?.let { "${String.format(Locale.US, "%.1f", it)}x" } ?: if (item.isEtf) "ETF" else "—"
            val rgTxt = item.revGrowthPct?.let { fmtSignedPct(it) } ?: "—"
            Text(
                text = peTxt,
                color = TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Rev $rgTxt",
                color = if ((item.revGrowthPct ?: 0.0) >= 0.0) EmeraldUp else CoralDown,
                fontSize = 9.sp
            )
        }
    }
}

// =============================================================================
// CARD 4: STRUCTURAL BOTTLENECKS, US-CHINA OPEN-WEIGHT RACE & MACRO CAPEX
// =============================================================================

@Composable
private fun AiBottlenecksMacroCard(
    bottlenecks: List<AiBottleneckItem>,
    regionShare: List<HfRegionShare>,
    macroCapex: List<AiMacroIndicator>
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
                    text = "Bottlenecks, Global Race & Macro CapEx",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Structural supply constraints, US vs China open-weight parity & US investment pulse",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            // 6 Structural Bottlenecks
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bottlenecks.forEach { b ->
                    val bColor = aiRiskColor(b.score)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NavySurfaceHigh)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = b.label,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bColor.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${b.status} • ${String.format(Locale.US, "%.0f", b.score)}",
                                    color = bColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        LinearMeterBar(fraction = (b.score / 100.0).toFloat(), color = bColor)
                        Text(
                            text = b.driverMetric,
                            color = ElectricBlue,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = b.diagnosis,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            }

            // Global Open-Weight Lab Share (US vs China vs Europe vs Other)
            if (regionShare.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Text(
                    text = "OPEN-WEIGHT ORIGIN SHARE (HUGGING FACE TOP-40 TRENDING)",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(NavySurfaceHigh)
                ) {
                    regionShare.filter { it.sharePct > 0.0 }.forEach { reg ->
                        Box(
                            modifier = Modifier
                                .weight(reg.sharePct.toFloat().coerceAtLeast(1f))
                                .fillMaxSize()
                                .background(regionColor(reg.region))
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    regionShare.forEach { reg ->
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
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(regionColor(reg.region))
                                )
                                Text(
                                    text = "${reg.region}: ${String.format(Locale.US, "%.0f%%", reg.sharePct)} (${reg.count})",
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = reg.topOrgs,
                                color = TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Macro AI CapEx & Productivity Panel
            if (macroCapex.isNotEmpty()) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Text(
                    text = "MACRO AI CAPEX, SEMIS & PRODUCTIVITY TELEMETRY",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    macroCapex.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { m ->
                                MacroIndicatorTile(item = m, modifier = Modifier.weight(1f))
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroIndicatorTile(item: AiMacroIndicator, modifier: Modifier = Modifier) {
    val yoy = item.yoyPct
    val suffix = if (item.unit == "%" || item.unit == "% GDP") "pp" else "%"
    val yoyColor = when {
        item.key == "us_tips_10y" -> if ((item.value ?: 2.0) > 2.2) CoralDown else EmeraldUp
        yoy == null -> TextSecondary
        yoy >= 0.0 -> EmeraldUp
        else -> CoralDown
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = item.label,
            color = TextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = item.value?.let { "${String.format(Locale.US, "%.1f", it)} ${item.unit}" } ?: "—",
            color = TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = (yoy?.let { "1Y ${String.format(Locale.US, "%+.1f", it)}$suffix • " } ?: "") + item.signal,
            color = yoyColor,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// CARD 5: FRONTIER RESEARCH (ARXIV) & OPEN-SOURCE VELOCITY (HF + GITHUB)
// =============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiResearchOssCard(
    data: AiResearchOssData,
    subTab: AiResearchSubTab,
    onSelectSubTab: (AiResearchSubTab) -> Unit,
    onOpenUrl: (String) -> Unit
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
                    text = "Frontier Research & Open-Source Velocity",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Live arXiv AI papers, Hugging Face trending models & fast-rising GitHub repos",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AiResearchSubTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = subTab == tab,
                        onClick = { onSelectSubTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(idx, AiResearchSubTab.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            activeContentColor = ElectricBlue,
                            activeBorderColor = ElectricBlue,
                            inactiveContainerColor = NavySurfaceHigh,
                            inactiveContentColor = TextSecondary,
                            inactiveBorderColor = SubtleBorder
                        )
                    ) {
                        Text(text = tab.label, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }

            when (subTab) {
                AiResearchSubTab.ARXIV -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiKpiTile(
                            label = "30d Papers",
                            value = fmtCompactInt(data.arxiv30dPapers),
                            sub = "AI/CL/LG/CV/RO",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        AiKpiTile(
                            label = "Daily Rate",
                            value = "${String.format(Locale.US, "%.0f", data.arxivDailyRate30d)}/d",
                            sub = "7d: ${fmtCompactInt(data.arxiv7dPapers)}",
                            valueColor = PurpleAccent,
                            modifier = Modifier.weight(1f)
                        )
                        AiKpiTile(
                            label = "7d/30d Accel",
                            value = "${String.format(Locale.US, "%.2f", data.arxivVelocityRatio)}x",
                            sub = if (data.arxivVelocityRatio >= 1.0) "Accelerating" else "Steady",
                            valueColor = if (data.arxivVelocityRatio >= 1.0) EmeraldUp else AmberAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (data.arxivThemes.isNotEmpty()) {
                        Text(
                            text = "FRONTIER THEME SHARE (LATEST ${data.arxivSampledCount} PAPERS)",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val maxShare = data.arxivThemes.maxOfOrNull { it.sharePct }?.coerceAtLeast(1.0) ?: 100.0
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            data.arxivThemes.forEachIndexed { idx, th ->
                                val col = ChartPalette[idx % ChartPalette.size]
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(th.label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                        Text(
                                            text = "${String.format(Locale.US, "%.1f%%", th.sharePct)} (${th.count})",
                                            color = col,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    LinearMeterBar(fraction = (th.sharePct / maxShare).toFloat(), color = col)
                                }
                            }
                        }
                    }

                    if (data.arxivPapers.isNotEmpty()) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                        Text(
                            text = "LATEST FRONTIER ARXIV PAPERS (TAP TO OPEN)",
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            data.arxivPapers.take(8).forEach { p ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(NavySurfaceHigh)
                                        .clickable { onOpenUrl(p.url) }
                                        .padding(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${p.category} • ${p.theme} • ${p.date}",
                                            color = ElectricBlue,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = p.title,
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                AiResearchSubTab.HUGGING_FACE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiKpiTile(
                            label = "Trending",
                            value = "${data.hfTrendingCount}",
                            sub = "HF Top Models",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        AiKpiTile(
                            label = "Top Likes",
                            value = fmtCompactInt(data.hfTotalTopLikes),
                            sub = "Cumulative",
                            valueColor = AmberAccent,
                            modifier = Modifier.weight(1f)
                        )
                        AiKpiTile(
                            label = "30d DLs",
                            value = fmtCompactInt(data.hfTotalTopDownloads),
                            sub = "Top-40 Volume",
                            valueColor = EmeraldUp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        data.hfModels.take(12).forEach { m ->
                            val rCol = regionColor(m.region)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(NavySurfaceHigh)
                                    .clickable { onOpenUrl(m.url) }
                                    .padding(9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = m.id,
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${m.pipelineTag} • ♥ ${fmtCompactInt(m.likes)} • ↓ ${fmtCompactInt(m.downloads)}",
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(rCol.copy(alpha = 0.18f))
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = m.region,
                                        color = rCol,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                AiResearchSubTab.GITHUB -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiKpiTile(
                            label = "Active AI (30d)",
                            value = fmtCompactInt(data.ghActive30dTotal),
                            sub = "Pushed Repos",
                            valueColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        AiKpiTile(
                            label = "New AI (90d)",
                            value = fmtCompactInt(data.ghNew90dTotal),
                            sub = "Newly Created",
                            valueColor = EmeraldUp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        data.ghRepos.forEach { g ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(NavySurfaceHigh)
                                    .clickable { onOpenUrl(g.url) }
                                    .padding(9.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = g.fullName,
                                        color = ElectricBlue,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "★ ${fmtCompactInt(g.stars)}",
                                        color = AmberAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (g.description.isNotBlank()) {
                                    Text(
                                        text = g.description,
                                        color = TextPrimary,
                                        fontSize = 10.sp,
                                        lineHeight = 14.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${g.category} • ${g.language} • Updated ${g.pushedAt}",
                                    color = TextSecondary,
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// CARD 6: LIVE WORLD AI NEWS & SIGNAL RADAR
// =============================================================================

@Composable
private fun AiNewsRadarCard(
    news: AiNewsData,
    filteredItems: List<AiNewsItem>,
    selectedTheme: String,
    showAllNews: Boolean,
    onSelectTheme: (String) -> Unit,
    onToggleShowAll: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val themeChoices = listOf(
        "All",
        "Frontier Models",
        "Chips & Compute",
        "Power & Infra",
        "Enterprise & Market",
        "Robotics & Physical AI",
        "Policy & Geopolitics",
        "Open Source & Dev"
    )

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
                        text = "Live World AI News & Signal Radar",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "OpenAI • Google AI • NVIDIA • TechCrunch • MIT Tech Review • Verge • HN",
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Sentiment Polarity Pill Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SentimentPill(label = "Bullish / Launch", count = news.bullishCount, color = EmeraldUp, modifier = Modifier.weight(1f))
                SentimentPill(label = "Neutral / Info", count = news.neutralCount, color = ElectricBlue, modifier = Modifier.weight(1f))
                SentimentPill(label = "Risk / Headwind", count = news.riskCount, color = CoralDown, modifier = Modifier.weight(1f))
            }

            // Theme Filter Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(themeChoices) { theme ->
                    val count = if (theme == "All") news.totalItems else (news.themeCounts[theme] ?: 0)
                    if (theme == "All" || count > 0) {
                        val sel = selectedTheme == theme
                        FilterChip(
                            selected = sel,
                            onClick = { onSelectTheme(theme) },
                            label = { Text(text = "$theme ($count)", fontSize = 10.sp) },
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

            val visible = if (showAllNews) filteredItems else filteredItems.take(10)
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                visible.forEach { item ->
                    val sColor = when (item.sentiment.lowercase(Locale.US)) {
                        "bullish" -> EmeraldUp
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
                                        .background(sColor)
                                )
                                Text(
                                    text = "${item.source} • ${item.theme} • ${item.publishedAt}",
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

            if (filteredItems.size > 10) {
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
// REUSABLE UI PRIMITIVES & FORMATTERS
// =============================================================================

@Composable
private fun AiKpiTile(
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
        Text(text = label, color = TextSecondary, fontSize = 9.sp, maxLines = 1)
        Text(text = value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(
            text = sub,
            color = TextSecondary,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SentimentPill(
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
        Text(
            text = "$count",
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun LinearMeterBar(fraction: Float, color: Color) {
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

private fun aiRegimeColor(regimeKey: String): Color = when (regimeKey) {
    "Broad_Adoption_Boom" -> EmeraldUp
    "Infra_Supercycle" -> ElectricBlue
    "Overheated_CapEx_Froth" -> AmberAccent
    "AI_Winter_DeRisking" -> CoralDown
    else -> PurpleAccent
}

private fun aiRiskColor(score: Double): Color = when {
    score >= 72.0 -> CoralDown
    score >= 55.0 -> AmberAccent
    score >= 35.0 -> ElectricBlue
    else -> EmeraldUp
}

private fun scoreBarColor(score: Double): Color = when {
    score >= 68.0 -> EmeraldUp
    score >= 50.0 -> ElectricBlue
    score >= 35.0 -> AmberAccent
    else -> CoralDown
}

private fun cycleBandLabel(score: Double): String = when {
    score >= 70.0 -> "Strong Expansion"
    score >= 55.0 -> "Constructive Growth"
    score >= 40.0 -> "Consolidation"
    else -> "Contraction / Reset"
}

private fun regionColor(region: String): Color = when (region) {
    "US" -> ElectricBlue
    "China" -> CoralDown
    "Europe" -> PurpleAccent
    else -> TealAccent
}

private fun signedColor(v: Double): Color = if (v >= 0.0) EmeraldUp else CoralDown

private fun fmtSignedPct(v: Double): String = String.format(Locale.US, "%+.1f%%", v)

private fun fmtCompactInt(n: Int): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    n >= 10_000 -> String.format(Locale.US, "%.0fK", n / 1_000.0)
    n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1_000.0)
    else -> n.toString()
}
