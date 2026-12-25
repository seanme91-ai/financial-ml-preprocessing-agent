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
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seananalytics.app.data.AssetClass
import com.seananalytics.app.data.ComputedAssetSeries
import com.seananalytics.app.data.MarketSeriesCalculator
import com.seananalytics.app.data.PriceMode
import com.seananalytics.app.data.TimeRange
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
fun MarketsScreen(
    viewModel: MarketsViewModel,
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
                        text = "SeanAnalytics",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.dataset?.let { ds ->
                        "${ds.sourceLabel} • As of ${ds.latestDate}"
                    } ?: "Loading latest market data..."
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
                        contentDescription = "Refresh data",
                        tint = ElectricBlue
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = NavySurface
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Controls Card: Asset Class Dropdown + Price Mode + Time Range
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
                    // 1. Asset Class Dropdown
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = "${state.selectedClass.displayName} (${state.selectedClass.assets.size} assets)",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Asset Class") },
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
                            AssetClass.entries.forEach { assetClass ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = "${assetClass.displayName} (${assetClass.assets.size})",
                                                color = TextPrimary,
                                                fontWeight = if (assetClass == state.selectedClass) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                }
                                            )
                                            Text(
                                                text = assetClass.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary
                                            )
                                        }
                                    },
                                    onClick = {
                                        viewModel.selectAssetClass(assetClass)
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // 2. Original vs Standardized (Indexed = 100) Segmented Toggle
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        PriceMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.priceMode == mode,
                                onClick = { viewModel.selectPriceMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = PriceMode.entries.size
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
                                    text = if (state.selectedClass == AssetClass.INTEREST_RATES && mode == PriceMode.STANDARDIZED) {
                                        "Change (Δ pp)"
                                    } else {
                                        mode.label
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // 3. Date Range Selector
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(TimeRange.entries) { range ->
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

            // Forex USD-base Conversion Notice
            if (state.selectedClass == AssetClass.FOREX) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ElectricBlue.copy(alpha = 0.12f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = ElectricBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "USD base currency active: EUR/USD → USD/EUR (1/x) and GBP/USD → USD/GBP (1/x). Higher value = stronger USD.",
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            // Chart Card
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
                            text = "${state.selectedClass.displayName} • ${state.priceMode.label}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = state.timeRange.label,
                            style = MaterialTheme.typography.labelMedium,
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
                                        text = state.errorMessage ?: "Error loading data",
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
                            MultiLineTimeSeriesChart(
                                dates = state.datesWindow,
                                series = state.computedSeries,
                                assetClass = state.selectedClass,
                                priceMode = state.priceMode
                            )
                        }
                    }
                }
            }

            // Asset Exclude / Include Filter Card
            if (state.computedSeries.isNotEmpty()) {
                val visibleCount = state.computedSeries.count { it.isVisible }
                val totalCount = state.computedSeries.size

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
                                    text = "Assets ($visibleCount / $totalCount shown)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Tap any asset to exclude or re-include it on the chart",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            if (visibleCount < totalCount) {
                                TextButton(onClick = { viewModel.includeAllAssets() }) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = "Show all",
                                        tint = ElectricBlue,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Show All", color = ElectricBlue, fontSize = 12.sp)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.computedSeries.forEach { assetSeries ->
                                AssetToggleChip(
                                    assetSeries = assetSeries,
                                    onToggle = { viewModel.toggleAssetVisibility(assetSeries.spec.id) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AssetToggleChip(
    assetSeries: ComputedAssetSeries,
    onToggle: () -> Unit
) {
    val lineColor = ChartPalette[assetSeries.colorIndex % ChartPalette.size]
    val latestText = MarketSeriesCalculator.formatValue(
        assetSeries.latestOriginal,
        assetSeries.spec,
        PriceMode.ORIGINAL
    )
    val changeText = if (assetSeries.spec.isRate) {
        assetSeries.periodDelta?.let { d -> String.format(java.util.Locale.US, "%+.2fpp", d) } ?: ""
    } else {
        assetSeries.periodChangePct?.let { pct -> String.format(java.util.Locale.US, "%+.1f%%", pct) } ?: ""
    }
    val changeColor = when {
        assetSeries.spec.isRate && (assetSeries.periodDelta ?: 0.0) >= 0 -> EmeraldUp
        assetSeries.spec.isRate -> CoralDown
        (assetSeries.periodChangePct ?: 0.0) >= 0 -> EmeraldUp
        else -> CoralDown
    }

    FilterChip(
        selected = assetSeries.isVisible,
        onClick = onToggle,
        leadingIcon = {
            if (assetSeries.isVisible) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(lineColor)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Excluded",
                    tint = TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        },
        trailingIcon = if (assetSeries.isVisible) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Included",
                    tint = lineColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        } else {
            null
        },
        label = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = assetSeries.spec.shortName,
                    fontWeight = if (assetSeries.isVisible) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 12.sp
                )
                Text(
                    text = latestText,
                    fontSize = 11.sp,
                    color = if (assetSeries.isVisible) TextSecondary else TextSecondary.copy(alpha = 0.6f)
                )
                if (changeText.isNotEmpty() && assetSeries.isVisible) {
                    Text(
                        text = changeText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = changeColor
                    )
                }
            }
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = lineColor.copy(alpha = 0.14f),
            selectedLabelColor = TextPrimary,
            containerColor = NavySurfaceHigh.copy(alpha = 0.55f),
            labelColor = TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = assetSeries.isVisible,
            borderColor = SubtleBorder,
            selectedBorderColor = lineColor.copy(alpha = 0.7f)
        )
    )
}
