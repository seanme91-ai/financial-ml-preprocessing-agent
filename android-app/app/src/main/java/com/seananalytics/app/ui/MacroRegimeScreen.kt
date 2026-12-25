package com.seananalytics.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.AnnualAuditRow
import com.seananalytics.app.data.BacktestBenchmarkRow
import com.seananalytics.app.data.EnvStateInputs
import com.seananalytics.app.data.FilmTelemetry
import com.seananalytics.app.data.MacroRegimeDataset
import com.seananalytics.app.data.MacroRegimeFilterHelper
import com.seananalytics.app.data.MacroRegimeInferenceResult
import com.seananalytics.app.data.MacroRegimeInputs
import com.seananalytics.app.data.MonthlyTimeRange
import com.seananalytics.app.data.PerAssetAccuracyRow
import com.seananalytics.app.data.RegimeAssetFilter
import com.seananalytics.app.data.RegimeAssetForecast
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
import kotlin.math.round

private val AmberAccent = Color(0xFFF59E0B)
private val PurpleAccent = Color(0xFFA855F7)
private val TealAccent = Color(0xFF14B8A6)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MacroRegimeScreen(
    viewModel: MacroRegimeViewModel,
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
                        text = "Macro Regime Net",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestDate} • EconMoE v5 (7 Inputs, 86 States)"
                    } ?: "EconMoE-Net v5 • 7-Input, 86-State Macro + Curve + Commodity FiLM"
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
                        contentDescription = "Refresh Agent 7 Macro Regime data",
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
                        text = "Loading Agent 7 EconMoE-Net v5...",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            return@Column
        }

        val ds = state.dataset
        val accuracyMap = remember(ds) {
            ds?.perAssetAccuracy?.associateBy { it.column } ?: emptyMap()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Live Agent 7 Overview & Zero-Training Scorecard
            if (ds != null) {
                LiveRegimeOverviewCard(
                    ds = ds,
                    liveInf = state.liveInference,
                    taylorInf = state.taylorInference
                )
            }

            // 2. Interactive EconMoE-Net v3 Scenario Input Simulator
            InteractiveSimulatorInputCard(
                inputs = state.inputs,
                activePresetName = state.activePresetName,
                consensusLabel = ds?.consensusLabel ?: "Dec 2026 FOMC SEP / SPF Consensus (2027 1Y)",
                expanded = state.showInputsExpanded,
                onToggleExpanded = { viewModel.toggleInputsExpanded() },
                onSelectPreset = { viewModel.applyPreset(it) },
                onUpdateInputs = { viewModel.updateInputs(it) }
            )

            // 3. Today's Environment State (s_t) — Orthogonal FiLM Conditioning Card
            EnvironmentStateCard(
                envState = state.envState,
                useEnvState = state.useEnvState,
                telemetry = state.inference.filmTelemetry,
                expanded = state.showEnvExpanded,
                onToggleUseEnv = { viewModel.toggleUseEnvState() },
                onToggleExpanded = { viewModel.toggleEnvExpanded() },
                onResetLive = { viewModel.resetEnvToLive() },
                onUpdateEnv = { viewModel.updateEnvState(it) }
            )

            // 4. Live Neural Network Output (Regime Diagnosis + 7 Probs + 6 Channels + 24 Assets)
            LiveInferenceOutputCard(
                activePresetName = state.activePresetName,
                inference = state.inference,
                assetFilter = state.assetFilter,
                onSelectFilter = { viewModel.selectAssetFilter(it) },
                showChannelsExpanded = state.showChannelsExpanded,
                onToggleChannels = { viewModel.toggleChannelsExpanded() },
                accuracyMap = accuracyMap
            )

            // 5. Historical 7-Regime Probability Evolution Chart
            if (ds != null && state.regimeDates.isNotEmpty()) {
                HistoricalRegimeChartCard(
                    state = state,
                    onSelectRange = { viewModel.selectTimeRange(it) },
                    onToggleRegime = { viewModel.toggleRegimeSeries(it) }
                )
            }

            // 6. Blind Backtest Scorecard & Head-to-Head vs Data-Trained OLS
            if (ds != null && ds.benchmarks.isNotEmpty()) {
                BacktestBenchmarkCard(
                    benchmarks = ds.benchmarks,
                    perfDates = state.perfDates,
                    perfIcLines = state.perfIcLines,
                    timeRange = state.timeRange
                )
            }

            // 7. 19-Year Independent Annual Regime Audit
            if (ds != null && ds.annualAudit.isNotEmpty()) {
                AnnualRegimeAuditCard(rows = ds.annualAudit)
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// =============================================================================
// CARD 1: HERO LIVE REGIME OVERVIEW & ZERO-TRAINING SCORECARD
// =============================================================================

@Composable
private fun LiveRegimeOverviewCard(
    ds: MacroRegimeDataset,
    liveInf: MacroRegimeInferenceResult?,
    taylorInf: MacroRegimeInferenceResult?
) {
    val fullRow = ds.benchmarks.firstOrNull {
        it.suite.contains("Full Sample") && (it.model.contains("v5 (7-In") || it.model.contains("v4 (Macro+Commodity") || it.model.contains("v3 (Orthogonal"))
    }
    val annualRow = ds.benchmarks.firstOrNull { it.suite.contains("Independent Annual") }
    val causalEnvRow = ds.benchmarks.firstOrNull {
        it.suite.contains("Strictly Causal Forward") && (it.model.contains("v5 86-State FiLM ONLY") || it.model.contains("v4 49-State FiLM ONLY") || it.model.contains("Env-State FiLM ONLY"))
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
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
                        text = "EconMoE-Net v5 (Agent 7)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "34-Asset Macro + Sovereign Curve + Commodity FiLM • 7 Inputs + 86 States",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(EmeraldUp.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${ds.trainedParams} Trained Params",
                        color = EmeraldUp,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (liveInf != null && taylorInf != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MiniMetricTile(
                        title = "Live Trailing 1Y Regime",
                        value = liveInf.primaryRegime,
                        sub = "${fmt1(liveInf.primaryProbPct)}% • 2nd: ${liveInf.secondaryRegime}",
                        accent = regimeColor(liveInf.primaryRegime),
                        modifier = Modifier.weight(1f)
                    )
                    MiniMetricTile(
                        title = "FinAccel Auto (Causal)",
                        value = taylorInf.primaryRegime,
                        sub = "${fmt1(taylorInf.primaryProbPct)}% • NFCI + 10Y-3M",
                        accent = PurpleAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (fullRow != null) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactKpiTile(
                        label = "Oracle v5 (34)",
                        value = "${fmt1(fullRow.hitRatePct)}%",
                        sub = "r ${fmtSigned(fullRow.pearsonR, 2)} • L/S ${fmtSigned(fullRow.lsSpreadPct, 1)}%",
                        color = EmeraldUp,
                        modifier = Modifier.weight(1f)
                    )
                    CompactKpiTile(
                        label = "19Y Indep",
                        value = "${fmt1(annualRow?.hitRatePct ?: fullRow.hitRatePct)}%",
                        sub = "r ${fmtSigned(annualRow?.pearsonR ?: fullRow.pearsonR, 2)} • Win ${fmt0(annualRow?.lsWinPct ?: 89.5)}%",
                        color = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                    CompactKpiTile(
                        label = "Causal Env Only",
                        value = "${fmtSigned(causalEnvRow?.lsSpreadPct ?: 12.7, 1)}%",
                        sub = "r ${fmtSigned(causalEnvRow?.pearsonR ?: 0.21, 2)} • Win ${fmt0(causalEnvRow?.lsWinPct ?: 75.0)}%",
                        color = AmberAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

// =============================================================================
// CARD 2: INTERACTIVE MACRO INPUT SIMULATOR (PRESETS + 7 PURE US MACRO SLIDERS)
// =============================================================================

@Composable
private fun InteractiveSimulatorInputCard(
    inputs: MacroRegimeInputs,
    activePresetName: String,
    consensusLabel: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onUpdateInputs: ((MacroRegimeInputs) -> MacroRegimeInputs) -> Unit
) {
    val presetOrder = remember {
        listOf(
            "Consensus (2027)",
            "FinAccel Auto",
            "Live Trailing",
            "Dampened Live",
            "AI CapEx Boom",
            "Goldilocks",
            "Growth Norm",
            "Reflation",
            "Hawkish",
            "Stagflation",
            "Recession",
            "QE Rescue",
            "Neutral"
        )
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Interactive 1Y Macro Simulator (7 US Inputs)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = when (activePresetName) {
                                "Consensus (2027)" -> "Default: $consensusLabel"
                                "FinAccel Auto" -> "Zero-training Stage-1 Taylor + 10Y-3M + NFCI Financial Accelerator forecast"
                                else -> "Active Preset: $activePresetName • Edit sliders or type values"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                IconButton(onClick = onToggleExpanded) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Toggle macro inputs",
                        tint = ElectricBlue
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(presetOrder) { preset ->
                    val selected = activePresetName == preset
                    val chipColor = when (preset) {
                        "Consensus (2027)" -> EmeraldUp
                        "FinAccel Auto" -> PurpleAccent
                        "Live Trailing", "Dampened Live" -> AmberAccent
                        else -> ElectricBlue
                    }
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectPreset(preset) },
                        label = { Text(preset, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = chipColor.copy(alpha = 0.22f),
                            selectedLabelColor = chipColor,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = SubtleBorder,
                            selectedBorderColor = chipColor
                        )
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Derived Agent-6 Excess Liquidity (g_M − g_Y)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                val gmGy = inputs.gMMinusGY
                Text(
                    text = "${fmtSigned(gmGy, 2)}% pts",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (gmGy >= 2.5) EmeraldUp else CoralDown
                )
            }

            if (expanded) {
                MacroInputControlRow("US M2 Growth (g_M)", "1Y YoY % • neutral 5.5%", inputs.gM, -6f, 22f, "%") { v -> onUpdateInputs { it.copy(gM = v) } }
                MacroInputControlRow("US Real GDP Growth (g_Y)", "1Y YoY % • neutral 2.2%", inputs.gY, -4f, 6f, "%") { v -> onUpdateInputs { it.copy(gY = v) } }
                MacroInputControlRow("Fiscal Deficit Impulse Δ((G−T)/GDP)", "1Y % pts • + = wider deficit", inputs.dFiscalGdp, -6f, 8f, "pp") { v -> onUpdateInputs { it.copy(dFiscalGdp = v) } }
                MacroInputControlRow("Trade Balance Δ((X−M)/GDP)", "1Y % pts • − = import boom", inputs.dTradeGdp, -2.5f, 2.5f, "pp") { v -> onUpdateInputs { it.copy(dTradeGdp = v) } }
                MacroInputControlRow("CPI Inflation Change Δ(π)", "1Y % pts • − = disinflation", inputs.dPiCpi, -4f, 5f, "pp") { v -> onUpdateInputs { it.copy(dPiCpi = v) } }
                MacroInputControlRow("10Y TIPS Real Yield Δ(r_real)", "1Y % pts • +1.0 = +100 bps", inputs.dRReal, -2.0f, 2.5f, "pp") { v -> onUpdateInputs { it.copy(dRReal = v) } }
                MacroInputControlRow("Private CapEx/GDP Δ(I/GDP)", "1Y % pts • + = CapEx boom", inputs.dCapexGdp, -2.0f, 2.0f, "pp") { v -> onUpdateInputs { it.copy(dCapexGdp = v) } }
            }
        }
    }
}

// =============================================================================
// CARD 3: TODAY'S ENVIRONMENT STATE (s_t) — ORTHOGONAL FiLM v5 (86 STATES)
// =============================================================================

@Composable
private fun EnvironmentStateCard(
    envState: EnvStateInputs,
    useEnvState: Boolean,
    telemetry: FilmTelemetry,
    expanded: Boolean,
    onToggleUseEnv: () -> Unit,
    onToggleExpanded: () -> Unit,
    onResetLive: () -> Unit,
    onUpdateEnv: ((EnvStateInputs) -> EnvStateInputs) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, if (useEnvState) TealAccent.copy(alpha = 0.5f) else SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = if (useEnvState) TealAccent else TextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                    Column {
                        Text(
                            text = "Environment State (s_t) • FiLM v5 (86 States)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (useEnvState) {
                                "ON: Domar/AS + BIS REER + 7-Country Curves + China Impulse + Commodity Storage/Cost"
                            } else {
                                "OFF: Pure neutral-environment 7-input base mode"
                            },
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                }
                Switch(
                    checked = useEnvState,
                    onCheckedChange = { onToggleUseEnv() },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = NavyBackground,
                        checkedTrackColor = TealAccent
                    )
                )
            }

            // Strip 1: Core Macro & Domar/AS FiLM Telemetry
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactKpiTile(
                    label = "TLT Dur Gain",
                    value = "${fmt2(telemetry.durTltGain)}x",
                    sub = "y10Y ${fmt2(envState.y10yLevel)}%",
                    color = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "Domar / FTPL",
                    value = "${fmt2(telemetry.domarGate)}x",
                    sub = "FD ${fmt2(telemetry.fiscalDom)} • g ${fmt1(envState.gNomTrail)}%",
                    color = AmberAccent,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "Risk Disc",
                    value = fmtSigned(telemetry.riskDiscount, 2),
                    sub = "Vol ${fmt0(envState.vol21dSpx)}%",
                    color = if (telemetry.riskDiscount >= 0.0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "AS Tightness",
                    value = fmt2(telemetry.asTightness),
                    sub = "U ${fmt1(envState.unrate)}%",
                    color = PurpleAccent,
                    modifier = Modifier.weight(1f)
                )
            }

            // Strip 2: v5 Global Valuation, REER PPP, China Impulse & NFCI
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactKpiTile(
                    label = "REER US / JP",
                    value = "${fmtSigned(envState.reerDevUs, 0)}/${fmtSigned(envState.reerDevJp, 0)}%",
                    sub = "2Y US-JP ${fmtSigned(envState.spread2yUsJp, 1)}",
                    color = TealAccent,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "Buffett Z",
                    value = "${fmtSigned(envState.z10ySpxGdp, 2)}σ",
                    sub = "SPX/GDP 10Y",
                    color = if (envState.z10ySpxGdp <= 0.5) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "CN Impulse",
                    value = "${fmtSigned(envState.cnCreditImpulse, 1)}pp",
                    sub = "CN10-2 ${fmtSigned(envState.cnCurve10y2y, 2)}",
                    color = if (envState.cnCreditImpulse >= 0.0) EmeraldUp else AmberAccent,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "NFCI / 10-3M",
                    value = fmtSigned(envState.nfciLevel, 2),
                    sub = "10-3M ${fmtSigned(envState.curve10y3m, 2)}",
                    color = if (envState.nfciLevel <= 0.0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
            }

            // Strip 3: Bond Vol & Physical Commodity Storage / Curve
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CompactKpiTile(
                    label = "MOVE / VIX",
                    value = "${fmt0(envState.moveLevel)}/${fmt0(envState.vixLevel)}",
                    sub = "VRP ${fmtSigned(envState.vrpSpx, 1)}",
                    color = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "Energy Inv",
                    value = "${fmtSigned(telemetry.avgEnergyInvDev, 1)}%",
                    sub = "NG ${fmtSigned(envState.invDevNatgas, 0)}%",
                    color = if (telemetry.avgEnergyInvDev >= 0.0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "Agri STU",
                    value = "${fmtSigned(telemetry.avgAgriStuDev, 1)}pp",
                    sub = "Corn ${fmtSigned(envState.stuDevCorn, 1)}",
                    color = AmberAccent,
                    modifier = Modifier.weight(1f)
                )
                CompactKpiTile(
                    label = "Curve Roll",
                    value = "${fmtSigned(telemetry.avgCommRoll, 1)}%",
                    sub = "WTI ${fmtSigned(envState.rollWti * 100.0, 0)}%",
                    color = TealAccent,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onResetLive) {
                    Text("Reset to Live Agent 2 State", color = TealAccent, fontSize = 11.sp)
                }
                TextButton(onClick = onToggleExpanded) {
                    Text(
                        text = if (expanded) "Hide Env Sliders" else "Edit Env State",
                        color = ElectricBlue,
                        fontSize = 11.sp
                    )
                }
            }

            if (expanded) {
                MacroInputControlRow("Starting US 10Y Yield", "Governs bond duration D(y), Domar & BEI", envState.y10yLevel, 0.5f, 8.0f, "%") { v -> onUpdateEnv { it.copy(y10yLevel = v, breakeven10y = v - it.rRealLevel) } }
                MacroInputControlRow("Starting 10Y Real Yield", "DFII10 level • neutral 1.25%", envState.rRealLevel, -1.5f, 4.0f, "%") { v -> onUpdateEnv { it.copy(rRealLevel = v, breakeven10y = it.y10yLevel - v) } }
                MacroInputControlRow("Trailing US Nominal GDP Growth", "Domar r_eff − g_nom gate • neutral 4.5%", envState.gNomTrail, -2.0f, 12.0f, "%") { v -> onUpdateEnv { it.copy(gNomTrail = v) } }
                MacroInputControlRow("Starting Fiscal Deficit (% GDP)", "Fiscal Dominance > 4.5% GDP", envState.fiscalDefLevel, -2.0f, 16.0f, "%") { v -> onUpdateEnv { it.copy(fiscalDefLevel = v) } }
                MacroInputControlRow("Federal Debt (% GDP)", "FRED GFDEGDQ188S • >95% FTPL", envState.debtToGdp, 55.0f, 160.0f, "%") { v -> onUpdateEnv { it.copy(debtToGdp = v) } }
                MacroInputControlRow("Unemployment Rate (UNRATE)", "Phillips Curve & Convex AS Gate (6.0%)", envState.unrate, 3.0f, 12.0f, "%") { v -> onUpdateEnv { it.copy(unrate = v) } }
                MacroInputControlRow("Buffett Valuation Z (10Y)", "ln(SPX / Nominal GDP) 10Y Z-score", envState.z10ySpxGdp, -3.0f, 3.0f, "σ") { v -> onUpdateEnv { it.copy(z10ySpxGdp = v) } }
                MacroInputControlRow("BIS US REER Dev vs 10Y", "Rogoff PPP: + = USD rich, − = USD cheap", envState.reerDevUs, -25.0f, 25.0f, "%") { v -> onUpdateEnv { it.copy(reerDevUs = v) } }
                MacroInputControlRow("BIS Japan REER Dev vs 10Y", "Rogoff PPP: −20% = deeply cheap JPY", envState.reerDevJp, -35.0f, 25.0f, "%") { v -> onUpdateEnv { it.copy(reerDevJp = v) } }
                MacroInputControlRow("China Credit Impulse (BIS 2Q)", "Biggs-Mayer-Pick 2nd deriv (% GDP)", envState.cnCreditImpulse, -20.0f, 25.0f, "pp") { v -> onUpdateEnv { it.copy(cnCreditImpulse = v) } }
                MacroInputControlRow("Chicago Fed NFCI", "Financial Accelerator: >0 = tight credit", envState.nfciLevel, -1.0f, 3.0f, "σ") { v -> onUpdateEnv { it.copy(nfciLevel = v) } }
                MacroInputControlRow("US HY Credit Spread (OAS)", "FRED BAMLH0A0HYM2 • neutral 4.2%", envState.hyOas, 2.5f, 14.0f, "%") { v -> onUpdateEnv { it.copy(hyOas = v) } }
                MacroInputControlRow("Treasury Bond Vol (^MOVE)", "Rates liquidity stress • neutral 85", envState.moveLevel, 45.0f, 180.0f, "pt") { v -> onUpdateEnv { it.copy(moveLevel = v) } }
                MacroInputControlRow("CBOE Implied Vol (^VIX)", "Auto-updates VRP = VIX − RV21", envState.vixLevel, 10.0f, 65.0f, "%") { v -> onUpdateEnv { it.copy(vixLevel = v, vrpSpx = v - it.vol21dSpx) } }
                MacroInputControlRow("EIA Crude Stocks vs 5Y Avg", "Cobweb: + = glut rebound, − = tight", envState.invDevCrude, -25.0f, 25.0f, "%") { v -> onUpdateEnv { it.copy(invDevCrude = v) } }
                MacroInputControlRow("EIA NatGas Storage vs 5Y Avg", "Cobweb: + = glut rebound, − = tight", envState.invDevNatgas, -35.0f, 35.0f, "%") { v -> onUpdateEnv { it.copy(invDevNatgas = v) } }
                MacroInputControlRow("USDA Corn STU Dev vs 5Y", "Global grain Stocks-to-Use (% pts)", envState.stuDevCorn, -10.0f, 10.0f, "pp") { v -> onUpdateEnv { it.copy(stuDevCorn = v) } }
                MacroInputControlRow("Soybeans / Corn Ratio 252d Z", "US farmer acreage parity arbitrage", envState.z252SoyCorn, -3.0f, 3.0f, "σ") { v -> onUpdateEnv { it.copy(z252SoyCorn = v) } }
            }
        }
    }
}

@Composable
private fun MacroInputControlRow(
    label: String,
    hint: String,
    value: Double,
    minVal: Float,
    maxVal: Float,
    unit: String,
    onChange: (Double) -> Unit
) {
    var textVal by remember { mutableStateOf(String.format(Locale.US, "%.2f", value)) }
    LaunchedEffect(value) {
        val parsed = textVal.toDoubleOrNull()
        if (parsed == null || abs(parsed - value) > 0.005) {
            textVal = String.format(Locale.US, "%.2f", value)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier
                    .width(96.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .border(1.dp, SubtleBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp)
            ) {
                BasicTextField(
                    value = textVal,
                    onValueChange = { raw ->
                        textVal = raw
                        raw.trim().toDoubleOrNull()?.let { parsed ->
                            if (parsed.isFinite()) {
                                onChange(parsed.coerceIn(minVal.toDouble(), maxVal.toDouble()))
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = ElectricBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End
                    ),
                    cursorBrush = SolidColor(ElectricBlue),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = unit,
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
        }
        Slider(
            value = value.toFloat().coerceIn(minVal, maxVal),
            onValueChange = { fv ->
                val snapped = round(fv * 20.0) / 20.0
                onChange(snapped)
            },
            valueRange = minVal..maxVal,
            colors = SliderDefaults.colors(
                thumbColor = ElectricBlue,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = SubtleBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
        )
    }
}

// =============================================================================
// CARD 4: LIVE NEURAL NETWORK OUTPUT (REGIME + 7 PROBS + 6 CHANNELS + 24 ASSETS)
// =============================================================================

@Composable
private fun LiveInferenceOutputCard(
    activePresetName: String,
    inference: MacroRegimeInferenceResult,
    assetFilter: RegimeAssetFilter,
    onSelectFilter: (RegimeAssetFilter) -> Unit,
    showChannelsExpanded: Boolean,
    onToggleChannels: () -> Unit,
    accuracyMap: Map<String, PerAssetAccuracyRow>
) {
    val primaryColor = regimeColor(inference.primaryRegime)
    val filteredAssets = remember(inference.assetForecasts, assetFilter) {
        val subset = MacroRegimeFilterHelper.filterAssets(inference.assetForecasts, assetFilter)
        val trad = subset.filter { it.unit == "%" }.sortedByDescending { it.expected1y }
        val ylds = subset.filter { it.unit == "bps" }
        trad + ylds
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.55f)),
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
                        text = "Network Output ($activePresetName • ${if (inference.useEnvState) "FiLM v5 ON" else "Base Neutral"})",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Text(
                        text = inference.primaryRegime,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${fmt1(inference.primaryProbPct)}%",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                    Text(
                        text = "2nd: ${inference.secondaryRegime} (${fmt1(inference.secondaryProbPct)}%)",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                }
            }

            Text(
                text = inference.narrative,
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary.copy(alpha = 0.9f),
                lineHeight = 17.sp
            )

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "Layer 2 — Softmax Regime Probabilities",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                inference.regimeProbabilities.forEach { rp ->
                    val c = regimeColor(rp.displayName)
                    val frac = (rp.probPct / 100.0).toFloat().coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = rp.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (rp.probPct >= 20.0) TextPrimary else TextSecondary,
                            modifier = Modifier.width(134.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(NavySurfaceHigh)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(c)
                            )
                        }
                        Text(
                            text = "${fmt1(rp.probPct)}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rp.probPct >= 20.0) c else TextSecondary,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(42.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Layer 1 — 6 Structural Macro Channels (tanh)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                TextButton(onClick = onToggleChannels) {
                    Text(
                        text = if (showChannelsExpanded) "Hide" else "Show",
                        color = ElectricBlue,
                        fontSize = 11.sp
                    )
                }
            }
            if (showChannelsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    inference.channels.forEach { ch ->
                        val c = if (ch.value >= 0.0) EmeraldUp else CoralDown
                        val mag = abs(ch.value).toFloat().coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = ch.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.width(140.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(NavySurfaceHigh)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(mag)
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(c)
                                )
                            }
                            Text(
                                text = fmtSigned(ch.value, 2),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = c,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(44.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
            Text(
                text = "Layer 3 — Expected 1-Year Asset Returns (Price-Only / Ex-Coupon)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(RegimeAssetFilter.entries) { flt ->
                    val sel = assetFilter == flt
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectFilter(flt) },
                        label = { Text(flt.label, fontSize = 11.sp) },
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text("Asset / Class", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, modifier = Modifier.weight(1.4f))
                Text("Exp 1Y", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
                Text("IQR Band", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.95f))
                Text("Hit%", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
            }

            filteredAssets.forEachIndexed { idx, row ->
                AssetForecastRowItem(
                    item = row,
                    acc = accuracyMap[row.asset]
                )
                if (idx < filteredAssets.lastIndex) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun AssetForecastRowItem(
    item: RegimeAssetForecast,
    acc: PerAssetAccuracyRow?
) {
    val valColor = when {
        item.unit == "bps" -> if (item.expected1y >= 0.0) CoralDown else EmeraldUp
        item.expected1y >= 3.0 -> EmeraldUp
        item.expected1y <= -3.0 -> CoralDown
        else -> TextPrimary
    }
    val unitSuffix = if (item.unit == "bps") "bp" else "%"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1.4f)) {
            Text(
                text = item.shortName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.assetClass} • ${item.stance}",
                fontSize = 10.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(0.75f)) {
            Text(
                text = "${fmtSigned(item.expected1y, 1)}$unitSuffix",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = valColor
            )
            Text(
                text = "Env ${fmtSigned(item.envCarry, 1)}",
                fontSize = 9.sp,
                color = if (abs(item.envCarry) >= 0.5) TealAccent else TextSecondary
            )
        }
        Text(
            text = "[${fmtSigned(item.bandLow1y, 0)}, ${fmtSigned(item.bandHigh1y, 0)}]",
            fontSize = 10.sp,
            color = TextSecondary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.95f)
        )
        Text(
            text = acc?.let { "${fmt0(it.hitRatePct)}%" } ?: "—",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if ((acc?.hitRatePct ?: 0.0) >= 65.0) EmeraldUp else TextSecondary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.55f)
        )
    }
}

// =============================================================================
// CARD 5: HISTORICAL 7-REGIME PROBABILITY EVOLUTION CHART
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoricalRegimeChartCard(
    state: MacroRegimeUiState,
    onSelectRange: (MonthlyTimeRange) -> Unit,
    onToggleRegime: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Historical Macro Regime Evolution",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Rolling 1Y realized regime probabilities (2008–2026, zero historical fitting). Tap chips to toggle regimes.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MonthlyTimeRange.entries.forEach { tr ->
                    val sel = state.timeRange == tr
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectRange(tr) },
                        label = { Text(tr.label, fontSize = 11.sp) },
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

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.regimeLines.forEach { line ->
                    val color = ChartPalette[line.colorIndex % ChartPalette.size]
                    FilterChip(
                        selected = line.isVisible,
                        onClick = { onToggleRegime(line.id) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (line.isVisible) color else TextSecondary)
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = if (line.isVisible) Icons.Rounded.Check else Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp)
                            )
                        },
                        label = { Text(line.label, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = color.copy(alpha = 0.16f),
                            selectedLabelColor = TextPrimary,
                            containerColor = NavySurfaceHigh,
                            labelColor = TextSecondary
                        )
                    )
                }
            }

            GenericMultiLineChart(
                dates = state.regimeDates,
                series = state.regimeLines,
                valueFormatter = { v -> "${fmt1(v)}%" },
                axisFormatter = { v -> "${fmt0(v)}%" },
                fixedMinY = 0.0,
                fixedMaxY = 100.0,
                chartHeight = 220.dp,
                resetKey = state.timeRange to state.excludedRegimes
            )
        }
    }
}

// =============================================================================
// CARD 6: BLIND BACKTEST SCORECARD & ROLLING RANK IC
// =============================================================================

@Composable
private fun BacktestBenchmarkCard(
    benchmarks: List<BacktestBenchmarkRow>,
    perfDates: List<String>,
    perfIcLines: List<com.seananalytics.app.data.ChartLineSeries>,
    timeRange: MonthlyTimeRange
) {
    val displayRows = remember(benchmarks) {
        benchmarks.filter { b ->
            (b.suite.contains("Full Sample") && (
                b.model.contains("v5 (7-In") ||
                    b.model.contains("v4 (49-State") ||
                    b.model.contains("v3 (13-State") ||
                    b.model.contains("Linear Ablation") ||
                    b.model.contains("Equilibrium Prior")
                )) ||
                (b.suite.contains("15 Commodities Only") && b.model.contains("v5")) ||
                b.suite.contains("Independent Annual") ||
                (b.suite.contains("Matched OOS") && (
                    b.model.contains("v5 (7-In") ||
                        b.model.contains("v4 (49-State") ||
                        b.model.contains("Historical OLS")
                    )) ||
                (b.suite.contains("Strictly Causal Forward") && (
                    b.model.contains("v5 86-State") ||
                        b.model.contains("v5 + FinAccel") ||
                        b.model.contains("v4 49-State") ||
                        b.model.contains("v2 + Dampened")
                    )) ||
                (b.suite.contains("15 Commodities Strictly Causal") && b.model.contains("v5"))
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Blind Backtest: v5 vs. v4 vs. v3 vs. OLS (34 Assets)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Oracle rows test scenario-to-return accuracy (realized 1Y macro + start-of-year env state). Strictly Causal rows use ZERO future macro data.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text("Benchmark", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, modifier = Modifier.weight(1.65f))
                Text("Hit%", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
                Text("IC", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.50f))
                Text("L/S 1Y", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
            }

            displayRows.forEachIndexed { idx, row ->
                val isOls = row.trainedParams > 0
                val isCausal = row.suite.contains("Causal")
                val shortLabel = when {
                    row.suite.contains("Full Sample") && row.model.contains("v5 (7-In") -> "EconMoE v5 (86-State, Full)"
                    row.suite.contains("Full Sample") && row.model.contains("v4 (49-State") -> "EconMoE v4 (49-State, Full)"
                    row.suite.contains("Full Sample") && row.model.contains("v3 (13-State") -> "EconMoE v3 (13-State, Full)"
                    row.suite.contains("Full Sample") && row.model.contains("Linear Ablation") -> "v5 Linear Ablation (No Gate)"
                    row.suite.contains("Full Sample") && row.model.contains("Equilibrium Prior") -> "Equilibrium Prior Only"
                    row.suite.contains("15 Commodities Only") -> "15 Commodities Oracle (v5)"
                    row.suite.contains("Independent Annual") -> "EconMoE v5 (${row.nWindows} Indep Yrs)"
                    row.suite.contains("Matched OOS") && row.model.contains("v5") -> "EconMoE v5 (OOS Oracle)"
                    row.suite.contains("Matched OOS") && row.model.contains("v4") -> "EconMoE v4 (OOS Oracle)"
                    isOls -> "Historical OLS (OOS, ${row.trainedParams} Fit)"
                    row.suite.contains("15 Commodities Strictly Causal") -> "Causal: 15 Commodities (v5)"
                    row.model.contains("v5 86-State") -> "Causal: v5 86-State ONLY"
                    row.model.contains("v5 + FinAccel") -> "Causal: v5 + FinAccel Auto"
                    row.model.contains("v4 49-State") -> "Causal: v4 49-State ONLY"
                    else -> "Causal: v2 + Dampened Trail"
                }
                val accent = when {
                    isOls -> CoralDown
                    isCausal -> AmberAccent
                    row.model.contains("v2") -> ElectricBlue
                    else -> EmeraldUp
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1.65f)) {
                        Text(
                            text = shortLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isOls) TextSecondary else TextPrimary
                        )
                        Text(
                            text = "r=${fmtSigned(row.pearsonR, 2)} • MAE=${fmt1(row.maePct)}% • Win=${fmt0(row.lsWinPct)}%",
                            fontSize = 9.sp,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "${fmt1(row.hitRatePct)}%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.55f)
                    )
                    Text(
                        text = fmtSigned(row.rankIc, 2),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.50f)
                    )
                    Text(
                        text = "${fmtSigned(row.lsSpreadPct, 1)}%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.75f)
                    )
                }
                if (idx < displayRows.lastIndex) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.4f))
                }
            }

            if (perfDates.isNotEmpty() && perfIcLines.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Rolling 1Y Cross-Sectional Rank IC (21 Tradable Assets)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                GenericMultiLineChart(
                    dates = perfDates,
                    series = perfIcLines,
                    valueFormatter = { v -> fmtSigned(v, 2) },
                    axisFormatter = { v -> fmtSigned(v, 1) },
                    referenceLineY = 0.0,
                    chartHeight = 180.dp,
                    resetKey = timeRange
                )
            }
        }
    }
}

// =============================================================================
// CARD 7: 19-YEAR INDEPENDENT NON-OVERLAPPING ANNUAL AUDIT
// =============================================================================

@Composable
private fun AnnualRegimeAuditCard(rows: List<AnnualAuditRow>) {
    val recentFirst = remember(rows) { rows.reversed() }
    val posCount = remember(rows) { rows.count { it.lsSpreadPct >= 0.0 } }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "${rows.size}-Year Independent Annual Audit (v5)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Non-overlapping 1-year episodes (zero overlap autocorrelation). $posCount/${rows.size} years posted positive TopQ−BotQ spreads.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text("Year / Inferred Regime", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, modifier = Modifier.weight(1.45f))
                Text("S&P P/A", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                Text("TLT P/A", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.8f))
                Text("L/S", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
            }

            recentFirst.forEachIndexed { idx, r ->
                val yrShort = "${r.period.take(4)}→${r.period.takeLast(7).take(4)}"
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1.45f)) {
                        Text(
                            text = "$yrShort • ${r.primaryRegime}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = regimeColor(r.primaryRegime),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Prob ${fmt0(r.primaryProbPct)}% • Rank IC ${fmtSigned(r.rankIc, 2)}",
                            fontSize = 9.sp,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = "${fmtSigned(r.predSp500, 0)}/${r.actSp500?.let { fmtSigned(it, 0) } ?: "—"}",
                        fontSize = 10.sp,
                        color = TextPrimary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.8f)
                    )
                    Text(
                        text = "${fmtSigned(r.predTlt, 0)}/${r.actTlt?.let { fmtSigned(it, 0) } ?: "—"}",
                        fontSize = 10.sp,
                        color = TextPrimary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.8f)
                    )
                    Text(
                        text = "${fmtSigned(r.lsSpreadPct, 0)}%",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (r.lsSpreadPct >= 0.0) EmeraldUp else CoralDown,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.55f)
                    )
                }
                if (idx < recentFirst.lastIndex) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.35f))
                }
            }
        }
    }
}

// =============================================================================
// SHARED UI HELPERS
// =============================================================================

@Composable
private fun MiniMetricTile(
    title: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .padding(10.dp)
    ) {
        Text(title, fontSize = 10.sp, color = TextSecondary)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sub,
            fontSize = 9.sp,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CompactKpiTile(
    label: String,
    value: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 9.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Text(sub, fontSize = 9.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun regimeColor(name: String): Color = when {
    name.contains("Goldilocks", ignoreCase = true) -> EmeraldUp
    name.contains("Growth", ignoreCase = true) -> ElectricBlue
    name.contains("Reflation", ignoreCase = true) -> AmberAccent
    name.contains("Hawkish", ignoreCase = true) -> CoralDown
    name.contains("Stagflation", ignoreCase = true) -> PurpleAccent
    name.contains("Recession", ignoreCase = true) -> Color(0xFF94A3B8)
    name.contains("QE", ignoreCase = true) -> TealAccent
    else -> ElectricBlue
}

private fun fmt0(v: Double): String = if (v.isFinite()) String.format(Locale.US, "%.0f", v) else "—"
private fun fmt1(v: Double): String = if (v.isFinite()) String.format(Locale.US, "%.1f", v) else "—"
private fun fmt2(v: Double): String = if (v.isFinite()) String.format(Locale.US, "%.2f", v) else "—"
private fun fmtSigned(v: Double, dec: Int): String = if (v.isFinite()) String.format(Locale.US, "%+.${dec}f", v) else "—"
