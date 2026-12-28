package com.seananalytics.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.CountryYieldCurve
import com.seananalytics.app.data.CurveHorizon
import com.seananalytics.app.data.CurveShape
import com.seananalytics.app.data.YIELD_DATE_PRESETS
import com.seananalytics.app.data.YieldCurveCalculator
import com.seananalytics.app.data.YieldCurveLine
import com.seananalytics.app.data.YieldCurveMode
import com.seananalytics.app.data.YieldMaturity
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
import kotlin.math.roundToInt

private val AmberFlat = Color(0xFFF59E0B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YieldCurveScreen(
    viewModel: YieldCurveViewModel,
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
                        text = "Sovereign Yield Curves",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • 7 Economies • As of ${ds.latestDate}"
                    } ?: "Loading global sovereign yield curves..."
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
                        contentDescription = "Refresh yield curves",
                        tint = ElectricBlue
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = NavySurface
            )
        )

        YieldCurveContent(viewModel = viewModel)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun YieldCurveContent(
    viewModel: YieldCurveViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val dates = state.dataset?.dates.orEmpty()
    val activeDateStr = if (dates.isNotEmpty()) {
        dates[state.selectedDateIndex.coerceIn(0, dates.lastIndex)]
    } else {
        "—"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
            // 1. Mode & Selection Controls Card
            Card(
                colors = CardDefaults.cardColors(containerColor = NavySurface),
                border = BorderStroke(1.dp, SubtleBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Compare Countries vs Historical Shift toggle
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        YieldCurveMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.mode == mode,
                                onClick = { viewModel.selectMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = YieldCurveMode.entries.size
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
                                    text = mode.label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (state.mode == YieldCurveMode.COMPARE_COUNTRIES) {
                        // Country multi-select chips
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Countries (${state.selectedCountries.size} / ${CountryYieldCurve.entries.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            if (state.selectedCountries.size < CountryYieldCurve.entries.size) {
                                TextButton(onClick = { viewModel.selectAllCountries() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = "Select all countries",
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("All", color = ElectricBlue, fontSize = 12.sp)
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CountryYieldCurve.entries.forEach { country ->
                                val selected = country in state.selectedCountries
                                val chipColor = ChartPalette[country.colorIndex % ChartPalette.size]
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.toggleCountry(country) },
                                    leadingIcon = {
                                        if (selected) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(chipColor)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Hidden",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    },
                                    trailingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Selected",
                                                tint = chipColor,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    label = {
                                        Text(
                                            text = "${country.flag} ${country.shortName}",
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = chipColor.copy(alpha = 0.16f),
                                        selectedLabelColor = TextPrimary,
                                        containerColor = NavySurfaceHigh.copy(alpha = 0.55f),
                                        labelColor = TextSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = SubtleBorder,
                                        selectedBorderColor = chipColor.copy(alpha = 0.7f)
                                    )
                                )
                            }
                        }

                        // Historical Date Scrubber + Presets
                        if (dates.size > 1) {
                            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Snapshot Date",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = activeDateStr,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = ElectricBlue
                                )
                            }

                            Slider(
                                value = state.selectedDateIndex.toFloat(),
                                onValueChange = { viewModel.selectDateIndex(it.roundToInt()) },
                                valueRange = 0f..dates.lastIndex.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = ElectricBlue,
                                    activeTrackColor = ElectricBlue,
                                    inactiveTrackColor = SubtleBorder
                                )
                            )

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(YIELD_DATE_PRESETS) { preset ->
                                    val presetIdx = YieldCurveCalculator.resolvePresetIndex(dates, preset)
                                    val isNear = kotlin.math.abs(presetIdx - state.selectedDateIndex) <= 2
                                    FilterChip(
                                        selected = isNear,
                                        onClick = { viewModel.applyPreset(preset) },
                                        label = {
                                            Text(
                                                text = preset.label,
                                                fontSize = 11.sp,
                                                fontWeight = if (isNear) FontWeight.Bold else FontWeight.Normal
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
                                            selected = isNear,
                                            borderColor = SubtleBorder,
                                            selectedBorderColor = ElectricBlue
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        // Historical Shift mode: single country selector + horizon chips
                        Text(
                            text = "Select Country",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(CountryYieldCurve.entries) { country ->
                                val selected = state.selectedHistoryCountry == country
                                val chipColor = ChartPalette[country.colorIndex % ChartPalette.size]
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.selectHistoryCountry(country) },
                                    label = {
                                        Text(
                                            text = "${country.flag} ${country.shortName}",
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = chipColor.copy(alpha = 0.22f),
                                        selectedLabelColor = TextPrimary,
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

                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))

                        Text(
                            text = "Comparison Horizons",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CurveHorizon.entries.forEach { horizon ->
                                val selected = horizon in state.enabledHorizons
                                val hColor = ChartPalette[horizon.colorIndex % ChartPalette.size]
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.toggleHorizon(horizon) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) hColor else TextSecondary.copy(alpha = 0.4f))
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = horizon.label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = hColor.copy(alpha = 0.16f),
                                        selectedLabelColor = TextPrimary,
                                        containerColor = NavySurfaceHigh.copy(alpha = 0.55f),
                                        labelColor = TextSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = SubtleBorder,
                                        selectedBorderColor = hColor.copy(alpha = 0.7f)
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // 2. Yield Curve Chart Card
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
                        Text(
                            text = if (state.mode == YieldCurveMode.COMPARE_COUNTRIES) {
                                "Global Yield Curves"
                            } else {
                                "${state.selectedHistoryCountry.flag} ${state.selectedHistoryCountry.displayName} Shift"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (state.mode == YieldCurveMode.COMPARE_COUNTRIES) {
                                activeDateStr
                            } else {
                                "Solid = Latest • Dashed = Past"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricBlue
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    when {
                        state.isLoading && state.dataset == null -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(260.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = ElectricBlue)
                            }
                        }

                        state.errorMessage != null && state.dataset == null -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(220.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = state.errorMessage ?: "Error loading yield curves",
                                        color = CoralDown,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    TextButton(onClick = { viewModel.refresh(forceRefresh = true) }) {
                                        Text("Retry", color = ElectricBlue)
                                    }
                                }
                            }
                        }

                        else -> {
                            YieldCurveChart(
                                curves = state.curves,
                                resetKey = listOf(state.mode, state.selectedDateIndex, state.selectedHistoryCountry, state.selectedCountries, state.enabledHorizons)
                            )
                        }
                    }
                }
            }

            // 3. Curve Shape & Key Spreads Diagnostics Card
            if (state.curves.isNotEmpty()) {
                CurveDiagnosticsCard(
                    curves = state.curves,
                    mode = state.mode
                )

                // 4. Full Maturity Matrix Table Card
                MaturityMatrixCard(curves = state.curves)
            }

            Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun CurveDiagnosticsCard(
    curves: List<YieldCurveLine>,
    mode: YieldCurveMode
) {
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
                text = "Curve Shape & Key Spreads",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = if (mode == YieldCurveMode.COMPARE_COUNTRIES) {
                    "2s10s slope (10Y − 2Y) & 10Y spread vs US Treasury in basis points"
                } else {
                    "2s10s slope & 10Y yield shift (Latest − Historical) in basis points"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (mode == YieldCurveMode.COMPARE_COUNTRIES) "Country" else "Horizon",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1.35f)
                )
                Text(
                    text = "10Y",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.75f)
                )
                Text(
                    text = "2s10s",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.85f)
                )
                Text(
                    text = if (mode == YieldCurveMode.COMPARE_COUNTRIES) "vs US" else "Δ10Y",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.85f)
                )
                Text(
                    text = "Shape",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.95f)
                )
            }

            HorizontalDivider(color = SubtleBorder)

            curves.forEach { curve ->
                val color = ChartPalette[curve.colorIndex % ChartPalette.size]
                val slopeColor = when {
                    curve.spread2s10sBps == null -> TextSecondary
                    curve.spread2s10sBps <= -15.0 -> CoralDown
                    curve.spread2s10sBps >= 15.0 -> EmeraldUp
                    else -> AmberFlat
                }
                val diffColor = when {
                    curve.spreadVsUs10YBps == null -> TextSecondary
                    curve.spreadVsUs10YBps >= 0.0 -> EmeraldUp
                    else -> CoralDown
                }
                val (badgeBg, badgeFg) = when (curve.shape) {
                    CurveShape.NORMAL -> EmeraldUp.copy(alpha = 0.16f) to EmeraldUp
                    CurveShape.FLAT -> AmberFlat.copy(alpha = 0.16f) to AmberFlat
                    CurveShape.INVERTED -> CoralDown.copy(alpha = 0.18f) to CoralDown
                    CurveShape.UNKNOWN -> NavySurfaceHigh to TextSecondary
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1.35f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                        Column {
                            Text(
                                text = curve.label,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            if (mode == YieldCurveMode.HISTORICAL_SHIFT) {
                                Text(
                                    text = curve.dateLabel,
                                    color = TextSecondary,
                                    fontSize = 9.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Text(
                        text = YieldCurveCalculator.formatYield(curve.yield10Y),
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.75f)
                    )

                    Text(
                        text = YieldCurveCalculator.formatBps(curve.spread2s10sBps),
                        color = slopeColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.85f)
                    )

                    Text(
                        text = YieldCurveCalculator.formatBps(curve.spreadVsUs10YBps),
                        color = diffColor,
                        fontSize = 12.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.85f)
                    )

                    Box(
                        modifier = Modifier.weight(0.95f),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = curve.shape.label,
                                color = badgeFg,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaturityMatrixCard(curves: List<YieldCurveLine>) {
    val allMaturities = YieldMaturity.entries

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
                text = "Full Maturity Matrix (%)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = "Scroll horizontally to inspect all 8 sovereign tenors (3M to 30Y)",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Curve",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(86.dp)
                    )
                    allMaturities.forEach { mat ->
                        Text(
                            text = mat.label,
                            color = ElectricBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(56.dp)
                        )
                    }
                }

                HorizontalDivider(
                    color = SubtleBorder,
                    modifier = Modifier.width(86.dp + 56.dp * allMaturities.size)
                )

                curves.forEach { curve ->
                    val color = ChartPalette[curve.colorIndex % ChartPalette.size]
                    Row(
                        modifier = Modifier.padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.width(86.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Text(
                                text = curve.label,
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                        allMaturities.forEach { mat ->
                            val v = curve.points[mat]
                            Text(
                                text = YieldCurveCalculator.formatYield(v),
                                color = if (v != null && v < 0.0) CoralDown else if (v != null) TextPrimary else TextSecondary.copy(alpha = 0.5f),
                                fontSize = 11.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.width(56.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
