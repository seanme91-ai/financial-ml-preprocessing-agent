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
import com.seananalytics.app.data.AssetForecastItem
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.MacroAssetFilter
import com.seananalytics.app.data.MacroPcaDataset
import com.seananalytics.app.data.MacroPcaSlicer
import com.seananalytics.app.data.MacroPcaTimeRange
import com.seananalytics.app.data.MacroRegressionMode
import com.seananalytics.app.data.RegressionModelSummary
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MacroPcaScreen(
    viewModel: MacroPcaViewModel,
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
                        text = "Macro PCA Forecast",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestMonth} • Agent 6 (${ds.sampleMonths}m)"
                    } ?: "Loading Agent 6 Macro PCA Regression..."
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
                        contentDescription = "Refresh Macro PCA data",
                        tint = ElectricBlue
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = NavyBackground)
        )

        when {
            state.isLoading && state.dataset == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = ElectricBlue)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Loading Agent 6 Macro-PCA Factor Model...",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            state.errorMessage != null && state.dataset == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.errorMessage ?: "Failed to load data",
                            color = CoralDown,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(onClick = { viewModel.refresh(forceRefresh = true) }) {
                            Text("Retry", color = ElectricBlue)
                        }
                    }
                }
            }

            else -> {
                val ds = state.dataset ?: return@Column
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Hero Next-Month Factor Forecast & US Macro Snapshot
                    HeroForecastCard(ds)

                    // 2. Time Range & Regression Mode Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MacroPcaTimeRange.entries.forEach { tr ->
                            FilterChip(
                                selected = state.timeRange == tr,
                                onClick = { viewModel.selectTimeRange(tr) },
                                label = { Text(tr.label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                                    selectedLabelColor = ElectricBlue,
                                    containerColor = NavySurface,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = state.timeRange == tr,
                                    borderColor = SubtleBorder,
                                    selectedBorderColor = ElectricBlue
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MacroRegressionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.regressionMode == mode,
                                onClick = { viewModel.selectRegressionMode(mode) },
                                label = { Text(mode.label, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PurpleAccent.copy(alpha = 0.22f),
                                    selectedLabelColor = PurpleAccent,
                                    containerColor = NavySurface,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = state.regressionMode == mode,
                                    borderColor = SubtleBorder,
                                    selectedBorderColor = PurpleAccent
                                )
                            )
                        }
                    }

                    // 3. Equation 1 Card: Delta PC1 (Risk-On / Liquidity)
                    val activeEq1 = if (state.regressionMode == MacroRegressionMode.STRUCTURAL) ds.eq1 else ds.eq1Pred
                    FactorRegressionCard(
                        title = "Eq 1: ΔPC1 — Global Risk-On & Liquidity",
                        formula = "ΔPC1 = α₁ + β₁₁(gM−gY) + β₁₂Δ((G−T)/GDP) + β₁₃Δ((X−M)/GDP)",
                        model = activeEq1,
                        dates = state.pc1Dates,
                        lines = state.pc1Lines,
                        isCumulative = state.pc1CumulativeMode,
                        onToggleCumulative = { viewModel.setPc1CumulativeMode(it) },
                        accentColor = ElectricBlue
                    )

                    // 4. Equation 2 Card: Delta PC2 (US Rates / Real-Rate Duration)
                    val activeEq2 = if (state.regressionMode == MacroRegressionMode.STRUCTURAL) ds.eq2 else ds.eq2Pred
                    FactorRegressionCard(
                        title = "Eq 2: ΔPC2 — US Rates, Inflation & CapEx",
                        formula = "ΔPC2 = α₂ + β₂₁Δπ + β₂₂Δr_real + β₂₃Δ(I_CapEx/GDP)",
                        model = activeEq2,
                        dates = state.pc2Dates,
                        lines = state.pc2Lines,
                        isCumulative = state.pc2CumulativeMode,
                        onToggleCumulative = { viewModel.setPc2CumulativeMode(it) },
                        accentColor = CoralDown
                    )

                    // 5. Step 3 Reconstructed Cross-Asset Return Forecasts
                    ReconstructedForecastsCard(
                        ds = ds,
                        selectedScenario = state.selectedScenario,
                        assetFilter = state.assetFilter,
                        onSelectScenario = { viewModel.selectScenario(it) },
                        onSelectFilter = { viewModel.selectAssetFilter(it) }
                    )

                    // 6. US Macro Drivers Time Series Chart
                    MacroDriversChartCard(
                        dates = state.macroDates,
                        lines = state.macroLines,
                        onToggleSeries = { viewModel.toggleMacroSeries(it) }
                    )

                    // 7. Strictly Causal Walk-Forward OOS Backtest Card
                    OosWalkForwardCard(
                        ds = ds,
                        dates = state.oosDates,
                        lines = state.oosLines,
                        onToggleSeries = { viewModel.toggleOosSeries(it) }
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroForecastCard(ds: MacroPcaDataset) {
    val hl = ds.headline
    val lm = ds.latestMacro
    val pc1Color = if (hl.pc1Hat >= 0) EmeraldUp else CoralDown
    val pc2Color = if (hl.pc2Hat >= 0) AmberAccent else ElectricBlue

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NEXT-MONTH MACRO-PCA SIGNAL",
                    color = ElectricBlue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "As of ${ds.latestMonth}",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = hl.macroStance,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FactorForecastTile(
                    label = "ΔPC1 Forecast (Risk-On)",
                    value = String.format(Locale.US, "%+.3f", hl.pc1Hat),
                    regime = hl.pc1Regime,
                    sub = String.format(Locale.US, "Pred %+.2f • AR1 %+.2f", hl.pc1Pred, hl.pc1StructAr1),
                    color = pc1Color,
                    modifier = Modifier.weight(1f)
                )
                FactorForecastTile(
                    label = "ΔPC2 Forecast (US Rates)",
                    value = String.format(Locale.US, "%+.3f", hl.pc2Hat),
                    regime = hl.pc2Regime,
                    sub = String.format(Locale.US, "Pred %+.2f • AR1 %+.2f", hl.pc2Pred, hl.pc2StructAr1),
                    color = pc2Color,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = SubtleBorder, thickness = 1.dp)

            Text(
                text = "LATEST US FRED MACRO DRIVERS (14 SERIES)",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MacroPill("gM−gY", String.format(Locale.US, "%+.2f%%", lm.gmMinusGy), if (lm.gmMinusGy >= 0) EmeraldUp else CoralDown)
                MacroPill("Fiscal/GDP", String.format(Locale.US, "%.2f%% (%+.2f)", lm.fiscalDefGdp, lm.dFiscalGdp), AmberAccent)
                MacroPill("Trade/GDP", String.format(Locale.US, "%.2f%% (%+.2f)", lm.tradeBalGdp, lm.dTradeGdp), TextPrimary)
                MacroPill("CPI YoY", String.format(Locale.US, "%.2f%% (%+.2f)", lm.cpiYoy, lm.dCpiYoy), CoralDown)
                MacroPill("10Y Real", String.format(Locale.US, "%.2f%% (%+.2f)", lm.real10yDfii10, lm.dReal10y), ElectricBlue)
                MacroPill("CapEx/GDP", String.format(Locale.US, "%.2f%% (%+.2f)", lm.capexGdp, lm.dCapexGdp), EmeraldUp)
            }
        }
    }
}

@Composable
private fun FactorForecastTile(
    label: String,
    value: String,
    regime: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NavySurfaceHigh)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(text = label, color = TextSecondary, fontSize = 10.sp)
        Text(text = value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(text = regime, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Text(text = sub, color = TextSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun MacroPill(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(text = label, color = TextSecondary, fontSize = 10.sp)
        Text(text = value, color = valueColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FactorRegressionCard(
    title: String,
    formula: String,
    model: RegressionModelSummary,
    dates: List<String>,
    lines: List<ChartLineSeries>,
    isCumulative: Boolean,
    onToggleCumulative: (Boolean) -> Unit,
    accentColor: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(16.dp),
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
                        text = title,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = formula,
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(accentColor.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "R² %.1f%%", model.r2Pct),
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Cumulative vs Monthly toggle chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = isCumulative,
                    onClick = { onToggleCumulative(true) },
                    label = { Text("Cumulative Index", fontSize = 10.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accentColor.copy(alpha = 0.2f),
                        selectedLabelColor = accentColor,
                        containerColor = NavySurfaceHigh,
                        labelColor = TextSecondary
                    )
                )
                FilterChip(
                    selected = !isCumulative,
                    onClick = { onToggleCumulative(false) },
                    label = { Text("Monthly ΔPC", fontSize = 10.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accentColor.copy(alpha = 0.2f),
                        selectedLabelColor = accentColor,
                        containerColor = NavySurfaceHigh,
                        labelColor = TextSecondary
                    )
                )
            }

            GenericMultiLineChart(
                dates = dates,
                series = lines,
                valueFormatter = { v -> String.format(Locale.US, "%+.2f", v) },
                axisFormatter = { v -> String.format(Locale.US, "%.1f", v) },
                referenceLineY = 0.0,
                chartHeight = 200.dp,
                resetKey = "${model.modelId}_$isCumulative"
            )

            // Model stats summary line
            Text(
                text = String.format(
                    Locale.US,
                    "Adj R²: %.2f%% • Quarterly R²: %.1f%% • F=%.2f (p=%.4f) • DW=%.2f • N=%d",
                    model.adjR2Pct,
                    model.quarterlyR2Pct,
                    model.fStat,
                    model.fPval,
                    model.dw,
                    model.nObs
                ),
                color = TextSecondary,
                fontSize = 10.sp
            )

            // Parameter table
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("Regressor", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.2f))
                    Text("Beta", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    Text("t(HAC)", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    Text("Std β", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
                }
                HorizontalDivider(color = SubtleBorder, thickness = 0.5.dp)
                model.params.forEach { p ->
                    val sigColor = when {
                        p.sig.contains("*") -> EmeraldUp
                        p.sig == "." -> AmberAccent
                        else -> TextSecondary
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = p.name,
                            color = TextPrimary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(2.2f)
                        )
                        Text(
                            text = String.format(Locale.US, "%+.3f", p.beta),
                            color = if (p.beta >= 0) EmeraldUp else CoralDown,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format(Locale.US, "%+.2f%s", p.tHac, p.sig),
                            color = sigColor,
                            fontSize = 11.sp,
                            fontWeight = if (p.sig.contains("*")) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (p.name.startsWith("Intercept")) "—" else String.format(Locale.US, "%+.2f", p.stdBeta),
                            color = TextPrimary,
                            fontSize = 11.sp,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReconstructedForecastsCard(
    ds: MacroPcaDataset,
    selectedScenario: String,
    assetFilter: MacroAssetFilter,
    onSelectScenario: (String) -> Unit,
    onSelectFilter: (MacroAssetFilter) -> Unit
) {
    val scenarios = ds.scenarioViews.keys.toList()
    val factorInfo = ds.scenarioFactors[selectedScenario]
    val rawItems = ds.scenarioViews[selectedScenario].orEmpty()
    val filtered = MacroPcaSlicer.filterAssets(rawItems, assetFilter)

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Step 3: Reconstructed Returns (R̂ = L₁·PC1̂ + L₂·PC2̂)",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            factorInfo?.let { info ->
                Text(
                    text = String.format(
                        Locale.US,
                        "ΔPC1̂ = %+.3f  •  ΔPC2̂ = %+.3f  |  %s",
                        info.dpc1,
                        info.dpc2,
                        info.desc
                    ),
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }

            // Scenario selector
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(scenarios) { scen ->
                    FilterChip(
                        selected = scen == selectedScenario,
                        onClick = { onSelectScenario(scen) },
                        label = { Text(scen, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            selectedLabelColor = ElectricBlue,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            // Asset Class Filter
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(MacroAssetFilter.entries) { af ->
                    FilterChip(
                        selected = af == assetFilter,
                        onClick = { onSelectFilter(af) },
                        label = { Text(af.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldUp.copy(alpha = 0.2f),
                            selectedLabelColor = EmeraldUp,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Asset / Loadings", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.1f))
                Text("PC1 / PC2", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.3f))
                Text("Macro R̂", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1.0f))
            }
            HorizontalDivider(color = SubtleBorder, thickness = 0.5.dp)

            filtered.take(20).forEach { item ->
                AssetForecastRow(item)
            }
            if (filtered.size > 20) {
                Text(
                    text = "Showing top 20 of ${filtered.size} assets by factor signal Z (filter by class to inspect all).",
                    color = TextSecondary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AssetForecastRow(item: AssetForecastItem) {
    val moveColor = when {
        item.macroMove > 0.05 -> EmeraldUp
        item.macroMove < -0.05 -> CoralDown
        else -> TextSecondary
    }
    val fmtMove = if (item.unit == "bps") {
        String.format(Locale.US, "%+.1fbp", item.macroMove)
    } else {
        String.format(Locale.US, "%+.2f%%", item.macroMove)
    }
    val fmtParts = if (item.unit == "bps") {
        String.format(Locale.US, "%+.0f / %+.0f", item.pc1Move, item.pc2Move)
    } else {
        String.format(Locale.US, "%+.2f / %+.2f", item.pc1Move, item.pc2Move)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(2.1f)) {
            Text(
                text = item.asset,
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val hitTxt = item.oosHit?.let { String.format(Locale.US, " • Hit %.0f%%", it) } ?: ""
            Text(
                text = String.format(Locale.US, "L₁=%+.2f L₂=%+.2f%s", item.l1, item.l2, hitTxt),
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
        Text(
            text = fmtParts,
            color = TextSecondary,
            fontSize = 10.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.3f)
        )
        Column(
            modifier = Modifier.weight(1.0f),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = fmtMove,
                color = moveColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = String.format(Locale.US, "Z=%+.2f", item.signalZ),
                color = TextSecondary,
                fontSize = 9.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroDriversChartCard(
    dates: List<String>,
    lines: List<ChartLineSeries>,
    onToggleSeries: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "US Macro Drivers (FRED History)",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Tap chips to toggle Excess Liquidity, Fiscal Deficit, Trade Balance, CPI, 10Y Real Yield & CapEx.",
                color = TextSecondary,
                fontSize = 10.sp
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                lines.forEach { s ->
                    val col = ChartPalette[s.colorIndex % ChartPalette.size]
                    FilterChip(
                        selected = s.isVisible,
                        onClick = { onToggleSeries(s.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (s.isVisible) col else TextSecondary.copy(alpha = 0.4f))
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = if (s.isVisible) Icons.Rounded.Check else Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp)
                            )
                        },
                        label = { Text(s.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = col.copy(alpha = 0.16f),
                            selectedLabelColor = TextPrimary,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        )
                    )
                }
            }
            GenericMultiLineChart(
                dates = dates,
                series = lines,
                valueFormatter = { v -> String.format(Locale.US, "%.2f%%", v) },
                axisFormatter = { v -> String.format(Locale.US, "%.1f", v) },
                referenceLineY = 0.0,
                chartHeight = 220.dp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OosWalkForwardCard(
    ds: MacroPcaDataset,
    dates: List<String>,
    lines: List<ChartLineSeries>,
    onToggleSeries: (String) -> Unit
) {
    val oos = ds.oosSummary
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Strictly Causal Walk-Forward OOS Backtest",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Expanding window (${oos.start} to ${oos.end}, ${oos.nMonths} months, zero lookahead)",
                color = TextSecondary,
                fontSize = 10.sp
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MacroPill("PC1 OOS Hit", String.format(Locale.US, "%.1f%%", oos.pc1HitPct), if (oos.pc1HitPct >= 50) EmeraldUp else AmberAccent)
                MacroPill("PC2 OOS Hit", String.format(Locale.US, "%.1f%%", oos.pc2HitPct), if (oos.pc2HitPct >= 50) EmeraldUp else AmberAccent)
                MacroPill("Mean Rank IC", String.format(Locale.US, "%+.4f", oos.meanRankIc), if (oos.meanRankIc > 0) EmeraldUp else CoralDown)
                MacroPill("L/S Ann", String.format(Locale.US, "%+.2f%% (SR %+.2f)", oos.lsAnnRet, oos.lsSharpe), if (oos.lsAnnRet >= 0) EmeraldUp else CoralDown)
                MacroPill("Top-Q Long", String.format(Locale.US, "%+.2f%% vs EW %+.2f%%", oos.loAnnRet, oos.ewAnnRet), ElectricBlue)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                lines.forEach { s ->
                    val col = ChartPalette[s.colorIndex % ChartPalette.size]
                    FilterChip(
                        selected = s.isVisible,
                        onClick = { onToggleSeries(s.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (s.isVisible) col else TextSecondary.copy(alpha = 0.4f))
                            )
                        },
                        label = { Text(s.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = col.copy(alpha = 0.16f),
                            selectedLabelColor = TextPrimary,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            GenericMultiLineChart(
                dates = dates,
                series = lines,
                valueFormatter = { v -> String.format(Locale.US, "%.1f", v) },
                axisFormatter = { v -> String.format(Locale.US, "%.0f", v) },
                referenceLineY = 100.0,
                chartHeight = 210.dp
            )
        }
    }
}
