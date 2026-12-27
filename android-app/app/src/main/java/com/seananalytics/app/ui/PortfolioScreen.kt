package com.seananalytics.app.ui

import android.graphics.Paint
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.seananalytics.app.data.CampaignStatus
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CurrencyAccountSummary
import com.seananalytics.app.data.HoldingsSortMode
import com.seananalytics.app.data.HoldingsStatusFilter
import com.seananalytics.app.data.InsightSeverity
import com.seananalytics.app.data.LedgerCategoryFilter
import com.seananalytics.app.data.MonthlyPortfolioMetric
import com.seananalytics.app.data.OptionContractSummary
import com.seananalytics.app.data.OptionsDeskSummary
import com.seananalytics.app.data.OptionsFilterMode
import com.seananalytics.app.data.OverviewChartMode
import com.seananalytics.app.data.PortfolioAnalyticsEngine
import com.seananalytics.app.data.PortfolioDisplayCurrency
import com.seananalytics.app.data.PortfolioInsight
import com.seananalytics.app.data.PortfolioSectionTab
import com.seananalytics.app.data.PortfolioSnapshot
import com.seananalytics.app.data.PortfolioSyncConfig
import com.seananalytics.app.data.PortfolioSyncMode
import com.seananalytics.app.data.PortfolioTransaction
import com.seananalytics.app.data.StrategyBucketSummary
import com.seananalytics.app.data.TradingCadenceSummary
import com.seananalytics.app.data.TransactionCategory
import com.seananalytics.app.data.UnderlyingSummary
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

private val PortAmber = Color(0xFFF59E0B)
private val PortPurple = Color(0xFFA855F7)
private val PortTeal = Color(0xFF14B8A6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioScreen(
    viewModel: PortfolioViewModel,
    updateAvailable: Boolean,
    onUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val csvPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName: String? = null
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) displayName = c.getString(0)
                }
            }
            viewModel.importCsvUri(uri, displayName)
        }
    }

    if (state.showConnectDialog) {
        PortfolioConnectDialog(
            initialConfig = state.config,
            isSyncing = state.isSyncing,
            errorMessage = state.errorMessage,
            hasLocalData = state.snapshot != null && !state.isDemoData,
            onDismiss = { viewModel.dismissConnectDialog() },
            onSync = { newConfig -> viewModel.syncNow(configOverride = newConfig) },
            onPickCsv = { csvPickerLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) },
            onClearAll = { viewModel.clearLocalData() }
        )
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
                        text = "Portfolio",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val subtitle = state.snapshot?.let { snap ->
                        "${snap.sourceLabel} • ${snap.deduplicatedRowCount} rows • Thru ${snap.latestDate}"
                    } ?: "Private On-Device Trade & Portfolio Intelligence"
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
                if (state.snapshot != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ElectricBlue.copy(alpha = 0.16f))
                            .border(1.dp, ElectricBlue.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .clickable { viewModel.cycleDisplayCurrency() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = state.displayCurrency.label,
                            color = ElectricBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                IconButton(onClick = { viewModel.openConnectDialog() }) {
                    Icon(
                        imageVector = Icons.Rounded.CloudSync,
                        contentDescription = "Connect or configure Google Sheet sync",
                        tint = if (state.config.isConfigured) EmeraldUp else ElectricBlue
                    )
                }
                AppUpdateIconButton(updateAvailable = updateAvailable, onClick = onUpdateClick)
                IconButton(
                    onClick = {
                        if (state.config.isConfigured && state.config.mode != PortfolioSyncMode.LOCAL_CSV) {
                            viewModel.syncNow()
                        } else {
                            viewModel.openConnectDialog()
                        }
                    },
                    enabled = !state.isSyncing
                ) {
                    if (state.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ElectricBlue
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Sync latest trades from Google Sheet",
                            tint = ElectricBlue
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = NavyBackground)
        )

        if (state.isSyncing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = ElectricBlue,
                trackColor = NavySurfaceHigh
            )
        }

        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ElectricBlue)
            }
            return@Column
        }

        val snap = state.snapshot
        if (snap == null) {
            PortfolioOnboardingView(
                errorMessage = state.errorMessage,
                statusBanner = state.statusBanner,
                onConnectAppsScript = { viewModel.openConnectDialog(PortfolioSyncMode.APPS_SCRIPT) },
                onConnectSheetLink = { viewModel.openConnectDialog(PortfolioSyncMode.DIRECT_SHEET_CSV) },
                onImportCsv = { csvPickerLauncher.launch(arrayOf("text/*", "text/csv", "application/csv", "*/*")) },
                onPreviewDemo = { viewModel.loadDemoPreview() }
            )
            return@Column
        }

        // Sub-section navigation bar
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(PortfolioSectionTab.entries) { tab ->
                val sel = state.activeSubTab == tab
                val badge = when (tab) {
                    PortfolioSectionTab.OPTIONS -> if (snap.optionsDesk.openContractsCount > 0) " (${snap.optionsDesk.openContractsCount})" else ""
                    PortfolioSectionTab.INSIGHTS -> " (${snap.insights.size})"
                    else -> ""
                }
                FilterChip(
                    selected = sel,
                    onClick = { viewModel.selectSubTab(tab) },
                    label = {
                        Text(
                            text = "${tab.label}$badge",
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
                        selectedLabelColor = ElectricBlue,
                        containerColor = NavySurface,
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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.isDemoData) {
                DemoModeBanner(onConnectClick = { viewModel.openConnectDialog(PortfolioSyncMode.APPS_SCRIPT) })
            }
            if (state.errorMessage != null) {
                StatusMessageBanner(text = state.errorMessage ?: "", isError = true)
            } else if (state.statusBanner != null) {
                StatusMessageBanner(text = state.statusBanner ?: "", isError = false)
            }

            when (state.activeSubTab) {
                PortfolioSectionTab.OVERVIEW -> PortfolioOverviewSection(
                    snap = snap,
                    displayCurrency = state.displayCurrency,
                    chartMode = state.overviewChartMode,
                    capitalFlowData = state.capitalFlowChartData,
                    onSelectDisplayCurrency = { viewModel.selectDisplayCurrency(it) },
                    onSelectChartMode = { viewModel.selectOverviewChartMode(it) },
                    onOpenInsights = { viewModel.selectSubTab(PortfolioSectionTab.INSIGHTS) },
                    onOpenOptions = { viewModel.selectSubTab(PortfolioSectionTab.OPTIONS) },
                    onJumpToCurrency = { ccy ->
                        viewModel.selectHoldingsCurrency(ccy)
                        viewModel.selectSubTab(PortfolioSectionTab.HOLDINGS)
                    }
                )

                PortfolioSectionTab.HOLDINGS -> PortfolioHoldingsSection(
                    snap = snap,
                    underlyings = state.filteredUnderlyings,
                    displayCurrency = state.displayCurrency,
                    search = state.holdingsSearch,
                    selectedCurrency = state.holdingsCurrency,
                    availableCurrencies = state.availableCurrencies,
                    selectedStatus = state.holdingsStatus,
                    selectedSort = state.holdingsSort,
                    expandedKey = state.expandedUnderlyingKey,
                    onSearchChange = { viewModel.updateHoldingsSearch(it) },
                    onSelectCurrency = { viewModel.selectHoldingsCurrency(it) },
                    onSelectStatus = { viewModel.selectHoldingsStatus(it) },
                    onSelectSort = { viewModel.selectHoldingsSort(it) },
                    onToggleExpand = { viewModel.toggleUnderlyingExpanded(it) }
                )

                PortfolioSectionTab.OPTIONS -> PortfolioOptionsSection(
                    desk = snap.optionsDesk,
                    filteredContracts = state.filteredOptions,
                    filterMode = state.optionsFilter,
                    visibleCount = state.optionsVisibleCount,
                    onSelectFilter = { viewModel.selectOptionsFilter(it) },
                    onShowMore = { viewModel.showMoreOptions() }
                )

                PortfolioSectionTab.INSIGHTS -> PortfolioInsightsSection(
                    snap = snap,
                    displayCurrency = state.displayCurrency
                )

                PortfolioSectionTab.LEDGER -> PortfolioLedgerSection(
                    transactions = state.filteredLedger,
                    totalAllCount = snap.transactions.size,
                    search = state.ledgerSearch,
                    selectedCurrency = state.ledgerCurrency,
                    availableCurrencies = state.availableCurrencies,
                    selectedCategory = state.ledgerCategory,
                    visibleCount = state.ledgerVisibleCount,
                    onSearchChange = { viewModel.updateLedgerSearch(it) },
                    onSelectCurrency = { viewModel.selectLedgerCurrency(it) },
                    onSelectCategory = { viewModel.selectLedgerCategory(it) },
                    onShowMore = { viewModel.showMoreLedger() }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// =============================================================================
// ONBOARDING & CONNECT SHEET DIALOG
// =============================================================================

@Composable
private fun PortfolioOnboardingView(
    errorMessage: String?,
    statusBanner: String?,
    onConnectAppsScript: () -> Unit,
    onConnectSheetLink: () -> Unit,
    onImportCsv: () -> Unit,
    onPreviewDemo: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (errorMessage != null) StatusMessageBanner(text = errorMessage, isError = true)
        if (statusBanner != null) StatusMessageBanner(text = statusBanner, isError = false)

        Card(
            colors = CardDefaults.cardColors(containerColor = NavySurface),
            border = BorderStroke(1.dp, SubtleBorder),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElectricBlue.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Connect Your Portfolio Sheet",
                            color = TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Universal Account Cash & Trade Ledger",
                            color = TextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EmeraldUp.copy(alpha = 0.10f))
                        .border(1.dp, EmeraldUp.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = EmeraldUp,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp)
                    )
                    Text(
                        text = "100% Private On-Device Sync: Your Google Sheet credentials and transaction history stay strictly inside this device (excluded from cloud backup and never uploaded to public GitHub). Refresh anytime after adding new rows.",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }

                Button(
                    onClick = onConnectAppsScript,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color(0xFF042030)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Connect via Apps Script Bridge (Recommended)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onConnectSheetLink,
                        border = BorderStroke(1.dp, SubtleBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sheet CSV Link", color = TextPrimary, fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = onImportCsv,
                        border = BorderStroke(1.dp, SubtleBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = ElectricBlue, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import CSV", color = TextPrimary, fontSize = 11.sp)
                    }
                }

                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "WHAT YOU'LL GET INSTANTLY",
                        color = ElectricBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    listOf(
                        "Multi-currency dashboard (MYR / USD / CNH / HKD / SGD) with live BNM + ledger FX",
                        "Underlying campaign rollup uniting stock/ETF trades, assignments, options & dividends",
                        "Dedicated Options Wheel desk: contract win rate, Calls vs Puts, & active expiry radar",
                        "Automated fee/tax/interest friction audit, leveraged ETF turnover & cadence insights",
                        "Full searchable audit ledger with automatic overlap deduplication as you update rows"
                    ).forEach { bullet ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(ElectricBlue)
                            )
                            Text(bullet, color = TextSecondary, fontSize = 11.sp, lineHeight = 16.sp)
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = onPreviewDemo) {
                        Text("Preview UI with Fictional Sample Data", color = ElectricBlue, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PortfolioConnectDialog(
    initialConfig: PortfolioSyncConfig,
    isSyncing: Boolean,
    errorMessage: String?,
    hasLocalData: Boolean,
    onDismiss: () -> Unit,
    onSync: (PortfolioSyncConfig) -> Unit,
    onPickCsv: () -> Unit,
    onClearAll: () -> Unit
) {
    var mode by remember(initialConfig) { mutableStateOf(initialConfig.mode) }
    var scriptUrl by remember(initialConfig) { mutableStateOf(initialConfig.appsScriptUrl) }
    var scriptToken by remember(initialConfig) { mutableStateOf(initialConfig.appsScriptToken) }
    var showToken by remember { mutableStateOf(false) }
    var sheetInput by remember(initialConfig) { mutableStateOf(initialConfig.spreadsheetInput) }
    var sheetName by remember(initialConfig) { mutableStateOf(initialConfig.sheetName) }
    var directCsvUrl by remember(initialConfig) { mutableStateOf(initialConfig.directCsvUrl) }
    var confirmClear by remember { mutableStateOf(false) }

    val extractedId = remember(sheetInput) { PortfolioAnalyticsEngine.extractSpreadsheetId(sheetInput) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = ElectricBlue,
        unfocusedBorderColor = SubtleBorder,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = ElectricBlue,
        unfocusedLabelColor = TextSecondary,
        cursorColor = ElectricBlue
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = NavySurface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Portfolio Data Source",
                            color = TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Stored privately on this device only",
                            color = EmeraldUp,
                            fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    PortfolioSyncMode.entries.forEachIndexed { idx, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(idx, PortfolioSyncMode.entries.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = ElectricBlue.copy(alpha = 0.22f),
                                activeContentColor = ElectricBlue,
                                inactiveContainerColor = NavySurfaceHigh,
                                inactiveContentColor = TextSecondary,
                                activeBorderColor = ElectricBlue,
                                inactiveBorderColor = SubtleBorder
                            )
                        ) {
                            Text(m.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (errorMessage != null) {
                    StatusMessageBanner(text = errorMessage, isError = true)
                }

                when (mode) {
                    PortfolioSyncMode.APPS_SCRIPT -> {
                        Text(
                            text = "Uses your existing Code.gs Web App bridge (action: fetch) with automatic pagination. Keep your Google Sheet private.",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        OutlinedTextField(
                            value = scriptUrl,
                            onValueChange = { scriptUrl = it },
                            label = { Text("Apps Script Web App URL", fontSize = 12.sp) },
                            placeholder = { Text("https://script.google.com/macros/s/.../exec", fontSize = 11.sp) },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = scriptToken,
                            onValueChange = { scriptToken = it },
                            label = { Text("Apps Script API Token", fontSize = 12.sp) },
                            singleLine = true,
                            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showToken = !showToken }) {
                                    Icon(
                                        imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle token visibility",
                                        tint = TextSecondary
                                    )
                                }
                            },
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = sheetInput,
                            onValueChange = { sheetInput = it },
                            label = { Text("Google Sheet URL or Spreadsheet ID", fontSize = 12.sp) },
                            placeholder = { Text("Paste full docs.google.com/spreadsheets/d/... link", fontSize = 11.sp) },
                            singleLine = true,
                            supportingText = {
                                if (sheetInput.contains("spreadsheets/d/") && extractedId.isNotBlank()) {
                                    Text("Detected ID: $extractedId", color = EmeraldUp, fontSize = 10.sp)
                                }
                            },
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = sheetName,
                            onValueChange = { sheetName = it },
                            label = { Text("Tab Name (optional — blank uses 1st tab)", fontSize = 12.sp) },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    PortfolioSyncMode.DIRECT_SHEET_CSV -> {
                        Text(
                            text = "Paste your Google Sheet URL (requires 'Anyone with link can view' or File → Share → Publish to web as CSV).",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        OutlinedTextField(
                            value = directCsvUrl,
                            onValueChange = { directCsvUrl = it },
                            label = { Text("Google Sheet Link or Published CSV URL", fontSize = 12.sp) },
                            placeholder = { Text("https://docs.google.com/spreadsheets/d/...", fontSize = 11.sp) },
                            singleLine = false,
                            maxLines = 3,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    PortfolioSyncMode.LOCAL_CSV -> {
                        Text(
                            text = "Import a brokerage transactions CSV directly from your phone's Downloads or Google Drive folder. Works 100% offline.",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Button(
                            onClick = onPickCsv,
                            enabled = !isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color(0xFF042030)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Choose Transactions CSV File", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                if (mode != PortfolioSyncMode.LOCAL_CSV) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            border = BorderStroke(1.dp, SubtleBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel", color = TextSecondary, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                onSync(
                                    initialConfig.copy(
                                        mode = mode,
                                        appsScriptUrl = scriptUrl.trim(),
                                        appsScriptToken = scriptToken.trim(),
                                        spreadsheetInput = sheetInput.trim(),
                                        sheetName = sheetName.trim(),
                                        directCsvUrl = directCsvUrl.trim()
                                    )
                                )
                            },
                            enabled = !isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color(0xFF042030)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.4f)
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF042030)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Syncing...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            } else {
                                Text("Save & Sync Now", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (hasLocalData || initialConfig.isConfigured) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (confirmClear) "Tap confirm to wipe saved token & cache" else "Local credentials & cache",
                            color = if (confirmClear) CoralDown else TextSecondary,
                            fontSize = 11.sp
                        )
                        TextButton(
                            onClick = {
                                if (confirmClear) onClearAll() else confirmClear = true
                            }
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CoralDown, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (confirmClear) "Confirm Clear" else "Clear Data",
                                color = CoralDown,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// SECTION 1: OVERVIEW
// =============================================================================

@Composable
private fun PortfolioOverviewSection(
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency,
    chartMode: OverviewChartMode,
    capitalFlowData: Pair<List<String>, List<ChartLineSeries>>,
    onSelectDisplayCurrency: (PortfolioDisplayCurrency) -> Unit,
    onSelectChartMode: (OverviewChartMode) -> Unit,
    onOpenInsights: () -> Unit,
    onOpenOptions: () -> Unit,
    onJumpToCurrency: (String) -> Unit
) {
    val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR
    val funded = snap.convertFromMyr(snap.netFundedMyr, aggCcy)
    val cash = snap.convertFromMyr(snap.totalCashMyr, aggCcy)
    val deployed = snap.convertFromMyr(snap.totalDeployedMyr, aggCcy)
    val totalIncome = snap.convertFromMyr(snap.totalIncomeMyr, aggCcy)
    val totalFriction = snap.convertFromMyr(snap.totalFrictionMyr, aggCcy)
    val netIncomeAfterDrag = snap.convertFromMyr(snap.netIncomeAfterDragMyr, aggCcy)

    // Card 1: Executive Hero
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
                        text = "UNIVERSAL ACCOUNT • CASH & TRADE LEDGER",
                        color = ElectricBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = "${snap.firstDate.take(7)} → ${snap.latestDate}",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PortfolioDisplayCurrency.entries.forEach { c ->
                        val sel = displayCurrency == c
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (sel) ElectricBlue.copy(alpha = 0.22f) else NavySurfaceHigh)
                                .border(1.dp, if (sel) ElectricBlue else SubtleBorder, RoundedCornerShape(7.dp))
                                .clickable { onSelectDisplayCurrency(c) }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = c.label,
                                color = if (sel) ElectricBlue else TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Dual Primary Hero Metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HeroMetricTile(
                    label = "NET FUNDED CAPITAL",
                    value = fmtMoney(funded, aggCcy, signed = false),
                    sub = "In ${fmtCompactMoney(snap.convertFromMyr(snap.totalDepositsMyr, aggCcy), aggCcy)} • Out ${fmtCompactMoney(abs(snap.convertFromMyr(snap.totalWithdrawalsMyr, aggCcy)), aggCcy)}",
                    accent = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
                HeroMetricTile(
                    label = "TOTAL CASH RESERVE",
                    value = fmtMoney(cash, aggCcy, signed = false),
                    sub = "${String.format(Locale.US, "%.1f%%", snap.cashReservePct)} of funded • ${snap.currencies.size} ccys",
                    accent = EmeraldUp,
                    modifier = Modifier.weight(1f)
                )
            }

            // 4-Tile KPI Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallKpiTile(
                    label = "Est. Deployed",
                    value = fmtCompactMoney(deployed, aggCcy),
                    sub = "${snap.underlyings.count { it.deployedCapitalMyr > 0 }} active",
                    valueColor = PortAmber,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Opt + Div Inc",
                    value = fmtCompactMoney(totalIncome, aggCcy, signed = true),
                    sub = "Net after tax",
                    valueColor = if (totalIncome >= 0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Total Drag",
                    value = fmtCompactMoney(totalFriction, aggCcy, signed = true),
                    sub = "${String.format(Locale.US, "%.1f", snap.effectiveOverallFeeBps)} bps",
                    valueColor = CoralDown,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Net Inc-Drag",
                    value = fmtCompactMoney(netIncomeAfterDrag, aggCcy, signed = true),
                    sub = "${snap.totalTradeCount} fills",
                    valueColor = if (netIncomeAfterDrag >= 0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
            }

            // FX Reference & Ledger Note
            val fxLine = listOf("USD", "CNH", "HKD", "SGD")
                .mapNotNull { c -> snap.fxRatesToMyr[c]?.let { "$c ${String.format(Locale.US, "%.2f", it)}" } }
                .joinToString(" • ")
            Text(
                text = "${snap.fxSourceLabel}: $fxLine  |  Cash-ledger basis (no share qty in sheet)",
                color = TextSecondary,
                fontSize = 10.sp,
                lineHeight = 14.sp
            )
        }
    }

    // Card 2: Multi-Currency Wallet Grid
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
                Column {
                    Text(
                        text = "Multi-Currency Wallets",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Exact running cash balances & execution efficiency • Tap a wallet to filter holdings",
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                snap.currencies.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { acc ->
                            CurrencyWalletTile(
                                acc = acc,
                                usdToMyr = snap.usdToMyr,
                                displayCurrency = displayCurrency,
                                onClick = { onJumpToCurrency(acc.currency) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    // Card 3: Interactive Monthly Portfolio Trends Chart
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = "Portfolio Trends & Cashflow Cadence",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when (chartMode) {
                        OverviewChartMode.CAPITAL_FLOW -> "Monthly cumulative net funded capital vs deployed basis & cash reserve"
                        OverviewChartMode.INCOME_VS_FEES -> "Last 12 months: Net Options + Dividend income vs total friction drag"
                        OverviewChartMode.OPTIONS_MONTHLY -> "Last 12 months: Monthly USD net options premium cashflow"
                        OverviewChartMode.TRADE_CADENCE -> "Last 12 months: Monthly trade execution count vs historical average"
                    },
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(OverviewChartMode.entries) { m ->
                    val sel = chartMode == m
                    FilterChip(
                        selected = sel,
                        onClick = { onSelectChartMode(m) },
                        label = { Text(m.label, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) },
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

            when (chartMode) {
                OverviewChartMode.CAPITAL_FLOW -> {
                    val (dates, series) = capitalFlowData
                    GenericMultiLineChart(
                        dates = dates,
                        series = series,
                        valueFormatter = { fmtCompactMoney(it, aggCcy) },
                        axisFormatter = { fmtAxisMoney(it, aggCcy) },
                        referenceLineY = 0.0,
                        chartHeight = 220.dp,
                        resetKey = aggCcy
                    )
                }

                OverviewChartMode.INCOME_VS_FEES -> {
                    MonthlyIncomeVsDragBarChart(
                        months = snap.monthlyMetrics.takeLast(12),
                        snap = snap,
                        displayCurrency = aggCcy
                    )
                }

                OverviewChartMode.OPTIONS_MONTHLY -> {
                    MonthlySignedBarChart(
                        months = snap.monthlyMetrics.takeLast(12),
                        titleLeft = "Monthly Options Net (USD)",
                        valueSelector = { it.optionsNetUsd },
                        valueFormatter = { v -> "${if (v >= 0) "+" else "-"}$${String.format(Locale.US, "%,.0f", abs(v))}" }
                    )
                }

                OverviewChartMode.TRADE_CADENCE -> {
                    MonthlyCountBarChart(
                        months = snap.monthlyMetrics.takeLast(12),
                        avgLine = snap.cadence.avgMonthlyTrades
                    )
                }
            }
        }
    }

    // Card 4: Priority Insights Preview + Active Options Callout
    if (snap.insights.isNotEmpty()) {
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
                        text = "KEY PORTFOLIO INSIGHTS",
                        color = ElectricBlue,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Row {
                        if (snap.optionsDesk.openContractsCount > 0) {
                            TextButton(onClick = onOpenOptions) {
                                Text("Options (${snap.optionsDesk.openContractsCount})", color = PortAmber, fontSize = 11.sp)
                            }
                        }
                        TextButton(onClick = onOpenInsights) {
                            Text("All ${snap.insights.size} →", color = ElectricBlue, fontSize = 11.sp)
                        }
                    }
                }
                snap.insights.take(3).forEach { insight ->
                    InsightRowCard(insight = insight)
                }
            }
        }
    }
}

@Composable
private fun CurrencyWalletTile(
    acc: CurrencyAccountSummary,
    usdToMyr: Double,
    displayCurrency: PortfolioDisplayCurrency,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eqText = when (displayCurrency) {
        PortfolioDisplayCurrency.USD ->
            if (acc.currency == "USD") "Deployed $${fmt0(acc.netCapitalDeployedNative)}"
            else "≈ $${fmt0(acc.cashBalanceMyr / usdToMyr)} • Dep $${fmt0(acc.netCapitalDeployedMyr / usdToMyr)}"
        PortfolioDisplayCurrency.MYR ->
            if (acc.currency == "MYR") "Deployed RM${fmt0(acc.netCapitalDeployedNative)}"
            else "≈ RM${fmt0(acc.cashBalanceMyr)} • Dep RM${fmt0(acc.netCapitalDeployedMyr)}"
        PortfolioDisplayCurrency.NATIVE ->
            "Deployed ${acc.currency} ${fmt0(acc.netCapitalDeployedNative)}"
    }
    val bpsColor = when {
        acc.effectiveFeeBps >= 40.0 -> CoralDown
        acc.effectiveFeeBps >= 25.0 -> PortAmber
        else -> EmeraldUp
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = acc.currency,
                color = ElectricBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${String.format(Locale.US, "%.1f", acc.effectiveFeeBps)} bps",
                color = bpsColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = "${currencySymbol(acc.currency)}${String.format(Locale.US, "%,.2f", acc.cashBalance)}",
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = eqText,
            color = TextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${acc.tradeCount} fills • Inc ${currencySymbol(acc.currency)}${fmt0(acc.optionsNet + acc.netDividends)}",
            color = if (acc.optionsNet + acc.netDividends >= 0) EmeraldUp else CoralDown,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// SECTION 2: HOLDINGS & UNDERLYING CAMPAIGNS
// =============================================================================

@Composable
private fun PortfolioHoldingsSection(
    snap: PortfolioSnapshot,
    underlyings: List<UnderlyingSummary>,
    displayCurrency: PortfolioDisplayCurrency,
    search: String,
    selectedCurrency: String,
    availableCurrencies: List<String>,
    selectedStatus: HoldingsStatusFilter,
    selectedSort: HoldingsSortMode,
    expandedKey: String?,
    onSearchChange: (String) -> Unit,
    onSelectCurrency: (String) -> Unit,
    onSelectStatus: (HoldingsStatusFilter) -> Unit,
    onSelectSort: (HoldingsSortMode) -> Unit,
    onToggleExpand: (String) -> Unit
) {
    // Filter & Search Card
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = { Text("Search ticker, ETF name, or strategy...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricBlue,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = ElectricBlue
                ),
                modifier = Modifier.fillMaxWidth()
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(availableCurrencies) { ccy ->
                    val sel = selectedCurrency == ccy
                    CompactFilterPill(label = ccy, selected = sel, onClick = { onSelectCurrency(ccy) })
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(HoldingsStatusFilter.entries) { st ->
                    CompactFilterPill(label = st.label, selected = selectedStatus == st, onClick = { onSelectStatus(st) })
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Sort:", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(HoldingsSortMode.entries) { sm ->
                        CompactFilterPill(
                            label = sm.label,
                            selected = selectedSort == sm,
                            accent = PortAmber,
                            onClick = { onSelectSort(sm) }
                        )
                    }
                }
            }

            Text(
                text = "Showing ${underlyings.size} of ${snap.underlyings.size} underlyings • Tap any card for full lifecycle & fills",
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
    }

    if (underlyings.isEmpty()) {
        EmptyFilterCard("No underlyings match your current filters.")
        return
    }

    underlyings.forEach { u ->
        UnderlyingCampaignCard(
            u = u,
            usdToMyr = snap.usdToMyr,
            displayCurrency = displayCurrency,
            expanded = expandedKey == u.key,
            onToggle = { onToggleExpand(u.key) }
        )
    }
}

@Composable
private fun UnderlyingCampaignCard(
    u: UnderlyingSummary,
    usdToMyr: Double,
    displayCurrency: PortfolioDisplayCurrency,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    fun fmtVal(nativeVal: Double, signed: Boolean = false): String {
        return when (displayCurrency) {
            PortfolioDisplayCurrency.NATIVE -> fmtNativeMoney(nativeVal, u.currency, signed)
            PortfolioDisplayCurrency.MYR -> fmtMoney(nativeVal * u.fxToMyr, PortfolioDisplayCurrency.MYR, signed)
            PortfolioDisplayCurrency.USD -> fmtMoney((nativeVal * u.fxToMyr) / usdToMyr, PortfolioDisplayCurrency.USD, signed)
        }
    }

    val statusColor = when (u.status) {
        CampaignStatus.ACTIVE_OPTIONS -> PortAmber
        CampaignStatus.DEPLOYED -> ElectricBlue
        CampaignStatus.CLOSED_OR_PROFIT -> EmeraldUp
        CampaignStatus.MONEY_MARKET -> PortTeal
        CampaignStatus.OPTIONS_ONLY -> PortPurple
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, if (expanded) ElectricBlue.copy(alpha = 0.6f) else SubtleBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text(
                        text = u.underlying,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    PillBadge(text = u.currency, color = ElectricBlue)
                    PillBadge(
                        text = if (u.activeOptionCount > 0) "${u.activeOptionCount} Opt" else u.status.label,
                        color = statusColor
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = u.displayName,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = u.strategyBucket,
                    color = PortTeal,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // 3-Column Metrics
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Est. Deployed", color = TextSecondary, fontSize = 9.sp)
                    Text(
                        text = if (u.deployedCapitalNative > 0.0) fmtVal(u.deployedCapitalNative) else "—",
                        color = if (u.deployedCapitalNative > 0.0) PortAmber else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Income (Opt+Div)", color = TextSecondary, fontSize = 9.sp)
                    Text(
                        text = if (abs(u.totalIncome) > 0.01) fmtVal(u.totalIncome, signed = true) else "—",
                        color = if (u.totalIncome > 0.0) EmeraldUp else if (u.totalIncome < 0.0) CoralDown else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Lifecycle Net CF", color = TextSecondary, fontSize = 9.sp)
                    Text(
                        text = fmtVal(u.netCashflow, signed = true),
                        color = if (u.netCashflow >= 0.0) EmeraldUp else CoralDown,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (expanded) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    KeyValRow("Equity Buys (${u.buyCount})", fmtVal(u.equityBuys, signed = true), TextPrimary)
                    KeyValRow("Equity Sells (${u.sellCount})", fmtVal(u.equitySells, signed = true), TextPrimary)
                    if (u.optionBuyCount > 0 || u.optionSellCount > 0) {
                        KeyValRow(
                            "Options Net (S:${u.optionSellCount} / B:${u.optionBuyCount})",
                            fmtVal(u.optionsNet, signed = true),
                            if (u.optionsNet >= 0) EmeraldUp else CoralDown
                        )
                    }
                    if (u.grossDividends != 0.0 || u.withholdingTax != 0.0 || u.otherIncome != 0.0) {
                        KeyValRow(
                            "Net Dividends & Other (Tax ${fmtVal(u.withholdingTax, signed = true)})",
                            fmtVal(u.netDividends, signed = true),
                            EmeraldUp
                        )
                    }
                    KeyValRow("Execution & Account Fees", fmtVal(u.totalFees, signed = true), CoralDown)
                    KeyValRow("Gross Turnover", fmtVal(u.grossTurnover), TextSecondary)
                    KeyValRow(
                        "Activity Span",
                        "${u.firstDate} → ${u.lastDate}" + if (u.assignmentCount > 0) " • ${u.assignmentCount} Assign" else "",
                        TextSecondary
                    )
                }

                if (u.recentTransactions.isNotEmpty()) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.5f))
                    Text(
                        text = "RECENT TRANSACTIONS (${u.recentTransactions.size})",
                        color = ElectricBlue,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    u.recentTransactions.take(6).forEach { tx ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${tx.dateIso} • ${shortTxType(tx.type)}",
                                color = TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = fmtNativeMoney(tx.amount, tx.currency, signed = true),
                                color = if (tx.amount >= 0) EmeraldUp else CoralDown,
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

// =============================================================================
// SECTION 3: OPTIONS WHEEL DESK
// =============================================================================

@Composable
private fun PortfolioOptionsSection(
    desk: OptionsDeskSummary,
    filteredContracts: List<OptionContractSummary>,
    filterMode: OptionsFilterMode,
    visibleCount: Int,
    onSelectFilter: (OptionsFilterMode) -> Unit,
    onShowMore: () -> Unit
) {
    if (desk.totalContracts == 0) {
        EmptyFilterCard("No option trades recorded in this ledger yet.")
        return
    }

    // Card 1: Options Desk Hero + Win-Rate Arc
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
                Column {
                    Text(
                        text = "OPTIONS WHEEL & INCOME DESK (USD)",
                        color = PortAmber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        text = "${fmtNativeMoney(desk.netOptionPnlUsd, "USD", signed = true)} Net P&L",
                        color = if (desk.netOptionPnlUsd >= 0) EmeraldUp else CoralDown,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                PillBadge(
                    text = "${desk.openContractsCount} OPEN",
                    color = if (desk.openContractsCount > 0) PortAmber else TextSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WinRateArcGauge(
                    winRatePct = desk.winRatePct,
                    subtitle = "${desk.closedWins}W / ${desk.closedLosses}L",
                    modifier = Modifier.weight(0.9f)
                )
                Column(
                    modifier = Modifier.weight(1.3f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeyValRow("Gross Premium Sold", fmtNativeMoney(desk.grossPremiumSoldUsd, "USD", signed = true), EmeraldUp)
                    KeyValRow("Buy-to-Close / Longs", fmtNativeMoney(desk.grossBoughtBackUsd, "USD", signed = true), CoralDown)
                    KeyValRow("Option Fees", fmtNativeMoney(desk.optionFeesUsd, "USD", signed = true), CoralDown)
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.6f))
                    KeyValRow("Calls Net P&L", fmtNativeMoney(desk.callsNetPnlUsd, "USD", signed = true), if (desk.callsNetPnlUsd >= 0) EmeraldUp else CoralDown)
                    KeyValRow("Puts Net P&L", fmtNativeMoney(desk.putsNetPnlUsd, "USD", signed = true), if (desk.putsNetPnlUsd >= 0) EmeraldUp else CoralDown)
                    KeyValRow("Assignments", "${desk.assignedCount} contracts", PortPurple)
                }
            }

            if (desk.openContractsCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallKpiTile(
                        label = "Short Put Collateral",
                        value = "$${fmt0(desk.activePutCollateralUsd)}",
                        sub = "Strike × 100 max risk",
                        valueColor = PortAmber,
                        modifier = Modifier.weight(1f)
                    )
                    SmallKpiTile(
                        label = "Short Call Notional",
                        value = "$${fmt0(desk.activeCallNotionalUsd)}",
                        sub = "Covered call cap",
                        valueColor = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // Card 2: Active & Upcoming Expirations Radar
    if (desk.openContracts.isNotEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = NavySurface),
            border = BorderStroke(1.dp, PortAmber.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Active Expirations Radar (${desk.openContracts.size})",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Unexpired contracts sorted by soonest expiry • Notional = Strike × 100",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
                desk.openContracts.forEach { c ->
                    val dteColor = when {
                        c.daysToExpiry <= 3 -> CoralDown
                        c.daysToExpiry <= 7 -> PortAmber
                        else -> ElectricBlue
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NavySurfaceHigh)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(c.underlying, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                PillBadge(
                                    text = "${if (c.isShort) "SHORT " else "LONG "}${if (c.isCall) "CALL" else "PUT"}",
                                    color = if (c.isCall) ElectricBlue else PortPurple
                                )
                                PillBadge(text = "${c.daysToExpiry}d", color = dteColor)
                            }
                            Text(
                                text = "Exp ${c.expiryIso} • Strike $${String.format(Locale.US, "%.2f", c.strike)} • Notional $${fmt0(c.notionalExposure)}",
                                color = TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        Text(
                            text = fmtNativeMoney(c.netPnl, "USD", signed = true),
                            color = if (c.netPnl >= 0) EmeraldUp else CoralDown,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    // Card 3: Underlying Wheel Scoreboard
    if (desk.byUnderlying.isNotEmpty()) {
        val maxAbs = desk.byUnderlying.maxOf { abs(it.totalNetPnl) }.coerceAtLeast(1.0)
        Card(
            colors = CardDefaults.cardColors(containerColor = NavySurface),
            border = BorderStroke(1.dp, SubtleBorder),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Options P&L by Underlying",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                desk.byUnderlying.forEach { row ->
                    val frac = (abs(row.totalNetPnl) / maxAbs).toFloat().coerceIn(0.04f, 1f)
                    val barColor = if (row.totalNetPnl >= 0) EmeraldUp else CoralDown
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(row.underlying, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${row.closedWins}W/${row.closedLosses}L (${String.format(Locale.US, "%.0f%%", row.winRatePct)})" +
                                        if (row.openContracts > 0) " • ${row.openContracts} open" else "",
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            Text(
                                text = fmtNativeMoney(row.totalNetPnl, "USD", signed = true),
                                color = barColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(NavySurfaceHigh)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(barColor)
                            )
                        }
                    }
                }
            }
        }
    }

    // Card 4: Contract History
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Contract History (${filteredContracts.size})",
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(OptionsFilterMode.entries) { f ->
                    CompactFilterPill(label = f.label, selected = filterMode == f, onClick = { onSelectFilter(f) })
                }
            }
            filteredContracts.take(visibleCount).forEach { c ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(NavySurfaceHigh)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${c.underlying} $${String.format(Locale.US, "%.2f", c.strike)}${if (c.isCall) "C" else "P"}",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (c.isOpen) PillBadge("OPEN", PortAmber)
                            if (c.assigned) PillBadge("ASSIGNED", PortPurple)
                        }
                        Text(
                            text = "Exp ${c.expiryIso} • S:${c.sellCount} B:${c.buyCount} • Fee $${String.format(Locale.US, "%.2f", abs(c.fees))}",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    Text(
                        text = fmtNativeMoney(c.netPnl, "USD", signed = true),
                        color = if (c.netPnl >= 0) EmeraldUp else CoralDown,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (filteredContracts.size > visibleCount) {
                OutlinedButton(
                    onClick = onShowMore,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Show More (${filteredContracts.size - visibleCount} remaining)",
                        color = ElectricBlue,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

// =============================================================================
// SECTION 4: INSIGHTS, ATTRIBUTION, FRICTION & CADENCE
// =============================================================================

@Composable
private fun PortfolioInsightsSection(
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR

    // Card 1: Automated Quantitative Insights
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                text = "Automated Portfolio Intelligence",
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Dynamically computed from all ${snap.deduplicatedRowCount} ledger entries on every sync",
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall
            )
            snap.insights.forEach { insight ->
                InsightRowCard(insight = insight)
            }
        }
    }

    // Card 2: Strategy Bucket Attribution
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                text = "Strategy & Market Attribution",
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Turnover share, deployed capital, income & fees by strategy sleeve",
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall
            )
            snap.strategyBuckets.forEach { b ->
                StrategyBucketRow(bucket = b, snap = snap, displayCurrency = aggCcy)
            }
        }
    }

    // Card 3: Friction & Fee Efficiency Audit
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Fee, Tax & Interest Audit",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Where brokerage & tax friction is leaking returns",
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                PillBadge(
                    text = "${String.format(Locale.US, "%.1f%%", snap.frictionPctOfFunded)} of Funded",
                    color = CoralDown
                )
            }

            val totalAbsFriction = abs(snap.totalFrictionMyr).coerceAtLeast(1.0)
            val frictionComponents = listOf(
                Triple("Execution Fees", abs(snap.totalExecutionFeesMyr), CoralDown),
                Triple("Withholding Taxes", abs(snap.totalWithholdingTaxMyr), PortAmber),
                Triple("Corp Action / Portfolio Fees", abs(snap.totalAccountFeesMyr), PortPurple),
                Triple("Margin / Financing Interest", abs(snap.totalInterestExpenseMyr), ElectricBlue)
            ).filter { it.second > 0.01 }

            // Stacked friction composition bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(NavySurfaceHigh)
            ) {
                frictionComponents.forEach { (_, amt, col) ->
                    val w = (amt / totalAbsFriction).toFloat().coerceAtLeast(0.02f)
                    Box(
                        modifier = Modifier
                            .weight(w)
                            .fillMaxHeight()
                            .background(col)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                frictionComponents.forEach { (label, amtMyr, col) ->
                    val pct = (amtMyr / totalAbsFriction) * 100.0
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(col))
                            Text(label, color = TextPrimary, fontSize = 11.sp)
                        }
                        Text(
                            text = "${fmtMoney(snap.convertFromMyr(amtMyr, aggCcy), aggCcy)} (${String.format(Locale.US, "%.0f%%", pct)})",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
            Text(
                text = "EXECUTION FEE RATE BY MARKET (BASIS POINTS)",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
            val maxBps = snap.currencies.maxOfOrNull { it.effectiveFeeBps }?.coerceAtLeast(20.0) ?: 50.0
            snap.currencies.filter { it.grossTurnover > 0.0 }.sortedByDescending { it.effectiveFeeBps }.forEach { acc ->
                val frac = (acc.effectiveFeeBps / maxBps).toFloat().coerceIn(0.05f, 1f)
                val col = when {
                    acc.effectiveFeeBps >= 40.0 -> CoralDown
                    acc.effectiveFeeBps >= 25.0 -> PortAmber
                    else -> EmeraldUp
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(acc.currency, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp))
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
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(col)
                        )
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.1f", acc.effectiveFeeBps)} bps",
                        color = col,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(58.dp),
                        textAlign = TextAlign.End
                    )
                }
            }
        }
    }

    // Card 4: Trading Cadence & Session Behavior
    TradingCadenceCard(cadence = snap.cadence, snap = snap, displayCurrency = aggCcy)
}

@Composable
private fun InsightRowCard(insight: PortfolioInsight) {
    val accent = when (insight.severity) {
        InsightSeverity.POSITIVE -> EmeraldUp
        InsightSeverity.WATCH -> PortAmber
        InsightSeverity.ALERT -> CoralDown
        InsightSeverity.INFO -> ElectricBlue
    }
    val icon = when (insight.severity) {
        InsightSeverity.POSITIVE -> Icons.Rounded.CheckCircle
        InsightSeverity.WATCH, InsightSeverity.ALERT -> Icons.Rounded.Warning
        InsightSeverity.INFO -> Icons.Rounded.Info
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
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
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                Text(
                    text = "${insight.category.uppercase(Locale.US)} • ${insight.severity.label}",
                    color = accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                )
            }
            PillBadge(text = insight.metricBadge, color = accent)
        }
        Text(
            text = insight.title,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = insight.detail,
            color = TextSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}

@Composable
private fun StrategyBucketRow(
    bucket: StrategyBucketSummary,
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    val frac = (bucket.turnoverSharePct / 100.0).toFloat().coerceIn(0.03f, 1f)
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
                text = bucket.bucket,
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${String.format(Locale.US, "%.1f%%", bucket.turnoverSharePct)} vol",
                color = ElectricBlue,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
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
                    .fillMaxWidth(frac)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(ElectricBlue)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${bucket.underlyingCount} tickers • ${bucket.tradeCount} fills",
                color = TextSecondary,
                fontSize = 10.sp
            )
            Text(
                text = "Dep ${fmtCompactMoney(snap.convertFromMyr(bucket.deployedMyr, displayCurrency), displayCurrency)} • Inc ${fmtCompactMoney(snap.convertFromMyr(bucket.incomeMyr, displayCurrency), displayCurrency, signed = true)}",
                color = if (bucket.incomeMyr >= 0) EmeraldUp else TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun TradingCadenceCard(
    cadence: TradingCadenceSummary,
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Execution Behavior & Timing",
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallKpiTile(
                    label = "Avg / Month",
                    value = String.format(Locale.US, "%.1f", cadence.avgMonthlyTrades),
                    sub = "Peak ${cadence.peakMonthTrades}",
                    valueColor = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Avg Ticket",
                    value = fmtCompactMoney(snap.convertFromMyr(cadence.avgTicketMyr, displayCurrency), displayCurrency),
                    sub = "Per execution",
                    valueColor = EmeraldUp,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Lev/Inv ETF",
                    value = "${String.format(Locale.US, "%.0f%%", cadence.leveragedEtfTurnoverSharePct)}",
                    sub = "Of turnover",
                    valueColor = if (cadence.leveragedEtfTurnoverSharePct >= 55.0) PortAmber else PortTeal,
                    modifier = Modifier.weight(1f)
                )
            }

            // Day-of-week mini bar chart
            val maxDow = cadence.dayOfWeekCounts.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
            Text(
                text = "FILLS BY DAY OF WEEK",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                cadence.dayOfWeekCounts.forEach { (day, cnt) ->
                    val frac = (cnt.toFloat() / maxDow.toFloat()).coerceIn(0.06f, 1f)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(cnt.toString(), color = TextSecondary, fontSize = 9.sp)
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height((36f * frac).dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(ElectricBlue)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(day, color = TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Session timing bars
            val totalSess = cadence.sessionCounts.sumOf { it.second }.coerceAtLeast(1)
            Text(
                text = "EXECUTION SESSION (LOCAL LEDGER TIME)",
                color = TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
            cadence.sessionCounts.forEach { (sess, cnt) ->
                val pct = cnt.toDouble() / totalSess * 100.0
                val frac = (cnt.toFloat() / totalSess.toFloat()).coerceIn(0.02f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(sess, color = TextPrimary, fontSize = 10.sp, modifier = Modifier.width(108.dp), maxLines = 1)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(NavySurfaceHigh)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(PortTeal)
                        )
                    }
                    Text(
                        text = "$cnt (${String.format(Locale.US, "%.0f%%", pct)})",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        modifier = Modifier.width(62.dp),
                        textAlign = TextAlign.End
                    )
                }
            }
        }
    }
}

// =============================================================================
// SECTION 5: SEARCHABLE TRANSACTION LEDGER
// =============================================================================

@Composable
private fun PortfolioLedgerSection(
    transactions: List<PortfolioTransaction>,
    totalAllCount: Int,
    search: String,
    selectedCurrency: String,
    availableCurrencies: List<String>,
    selectedCategory: LedgerCategoryFilter,
    visibleCount: Int,
    onSearchChange: (String) -> Unit,
    onSelectCurrency: (String) -> Unit,
    onSelectCategory: (LedgerCategoryFilter) -> Unit,
    onShowMore: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = search,
                onValueChange = onSearchChange,
                placeholder = { Text("Search ticker, type, date (YYYY-MM-DD)...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricBlue,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = ElectricBlue
                ),
                modifier = Modifier.fillMaxWidth()
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(availableCurrencies) { ccy ->
                    CompactFilterPill(label = ccy, selected = selectedCurrency == ccy, onClick = { onSelectCurrency(ccy) })
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LedgerCategoryFilter.entries) { cat ->
                    CompactFilterPill(label = cat.label, selected = selectedCategory == cat, accent = PortTeal, onClick = { onSelectCategory(cat) })
                }
            }
            Text(
                text = "Matching ${transactions.size} of $totalAllCount transactions (newest first)",
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
    }

    if (transactions.isEmpty()) {
        EmptyFilterCard("No ledger rows match your search or filters.")
        return
    }

    transactions.take(visibleCount).forEach { tx ->
        val catColor = when (tx.category) {
            TransactionCategory.EQUITY_BUY, TransactionCategory.ASSIGNMENT_BUY -> ElectricBlue
            TransactionCategory.EQUITY_SELL, TransactionCategory.ASSIGNMENT_SELL -> EmeraldUp
            TransactionCategory.OPTION_SELL -> PortAmber
            TransactionCategory.OPTION_BUY -> PortPurple
            TransactionCategory.DIVIDEND_INCOME, TransactionCategory.OTHER_INCOME -> EmeraldUp
            TransactionCategory.DEPOSIT -> PortTeal
            TransactionCategory.WITHDRAWAL -> CoralDown
            TransactionCategory.FX_EXCHANGE, TransactionCategory.INTERNAL_TRANSFER -> TextSecondary
            TransactionCategory.EXECUTION_FEE,
            TransactionCategory.ACCOUNT_FEE,
            TransactionCategory.WITHHOLDING_TAX,
            TransactionCategory.INTEREST_EXPENSE -> CoralDown
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = NavySurface),
            border = BorderStroke(1.dp, SubtleBorder.copy(alpha = 0.8f)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tx.symbol.ifBlank { tx.type },
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        PillBadge(text = shortTxType(tx.type), color = catColor)
                    }
                    if (tx.name.isNotBlank() && tx.symbol.isNotBlank()) {
                        Text(
                            text = tx.name,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${tx.creationTimeRaw} • ${tx.currency}",
                        color = TextSecondary.copy(alpha = 0.85f),
                        fontSize = 9.5.sp
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = fmtNativeMoney(tx.amount, tx.currency, signed = true),
                        color = if (tx.amount >= 0) EmeraldUp else CoralDown,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    tx.balance?.let { bal ->
                        Text(
                            text = "Bal ${currencySymbol(tx.currency)}${String.format(Locale.US, "%,.2f", bal)}",
                            color = TextSecondary,
                            fontSize = 9.5.sp
                        )
                    }
                }
            }
        }
    }

    if (transactions.size > visibleCount) {
        OutlinedButton(
            onClick = onShowMore,
            border = BorderStroke(1.dp, SubtleBorder),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Load 50 More (${transactions.size - visibleCount} remaining)",
                color = ElectricBlue,
                fontSize = 12.sp
            )
        }
    }
}

// =============================================================================
// CUSTOM CANVAS CHARTS & GAUGES
// =============================================================================

@Composable
private fun MonthlyIncomeVsDragBarChart(
    months: List<MonthlyPortfolioMetric>,
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    if (months.isEmpty()) return
    val incomes = months.map { snap.convertFromMyr(it.optionsNetMyr + it.netDividendsMyr, displayCurrency) }
    val drags = months.map { abs(snap.convertFromMyr(it.totalFrictionMyr, displayCurrency)) }
    val maxVal = max(incomes.maxOfOrNull { abs(it) } ?: 1.0, drags.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
    val totalInc = incomes.sum()
    val totalDrag = drags.sum()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(NavySurfaceHigh)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(EmeraldUp))
                Text("12M Income: ${fmtCompactMoney(totalInc, displayCurrency, signed = true)}", color = EmeraldUp, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(CoralDown))
                Text("12M Drag: -${fmtCompactMoney(totalDrag, displayCurrency)}", color = CoralDown, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        val labelPx = with(LocalDensity.current) { 8.5.sp.toPx() }
        val axisPaint = remember(labelPx) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#94A3B8")
                textSize = labelPx
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .padding(8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val groupW = size.width / months.size.coerceAtLeast(1)
                val barW = (groupW * 0.34f).coerceAtLeast(4f)

                drawLine(
                    color = SubtleBorder,
                    start = Offset(0f, topPad + plotH),
                    end = Offset(size.width, topPad + plotH),
                    strokeWidth = 1.dp.toPx()
                )

                months.forEachIndexed { idx, m ->
                    val cx = groupW * idx + groupW * 0.5f
                    val incH = ((abs(incomes[idx]) / maxVal).toFloat() * plotH).coerceAtLeast(2f)
                    val dragH = ((drags[idx] / maxVal).toFloat() * plotH).coerceAtLeast(2f)

                    drawRoundRect(
                        color = if (incomes[idx] >= 0) EmeraldUp else PortAmber,
                        topLeft = Offset(cx - barW - 1.5f, topPad + plotH - incH),
                        size = Size(barW, incH),
                        cornerRadius = CornerRadius(3f, 3f)
                    )
                    drawRoundRect(
                        color = CoralDown,
                        topLeft = Offset(cx + 1.5f, topPad + plotH - dragH),
                        size = Size(barW, dragH),
                        cornerRadius = CornerRadius(3f, 3f)
                    )
                    if (months.size <= 8 || idx % 2 == 0 || idx == months.lastIndex) {
                        drawContext.canvas.nativeCanvas.drawText(
                            m.yearMonth.takeLast(2),
                            cx,
                            size.height - 4.dp.toPx(),
                            axisPaint
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlySignedBarChart(
    months: List<MonthlyPortfolioMetric>,
    titleLeft: String,
    valueSelector: (MonthlyPortfolioMetric) -> Double,
    valueFormatter: (Double) -> String
) {
    if (months.isEmpty()) return
    val vals = months.map(valueSelector)
    val maxPos = (vals.maxOrNull() ?: 0.0).coerceAtLeast(10.0)
    val minNeg = (vals.minOrNull() ?: 0.0).coerceAtMost(0.0)
    val span = (maxPos - minNeg).coerceAtLeast(1.0)
    val latest = vals.lastOrNull() ?: 0.0
    val sum12 = vals.sum()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(NavySurfaceHigh)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("$titleLeft: ${valueFormatter(sum12)}", color = if (sum12 >= 0) EmeraldUp else CoralDown, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("Latest: ${valueFormatter(latest)}", color = TextPrimary, fontSize = 11.sp)
        }

        val labelPx = with(LocalDensity.current) { 8.5.sp.toPx() }
        val axisPaint = remember(labelPx) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#94A3B8")
                textSize = labelPx
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .padding(8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val zeroY = topPad + ((maxPos / span).toFloat() * plotH)
                val groupW = size.width / months.size.coerceAtLeast(1)
                val barW = (groupW * 0.56f).coerceAtLeast(6f)

                drawLine(
                    color = TextSecondary.copy(alpha = 0.5f),
                    start = Offset(0f, zeroY),
                    end = Offset(size.width, zeroY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                )

                months.forEachIndexed { idx, m ->
                    val v = vals[idx]
                    val cx = groupW * idx + groupW * 0.5f
                    val h = ((abs(v) / span).toFloat() * plotH).coerceAtLeast(2f)
                    val topY = if (v >= 0) zeroY - h else zeroY
                    drawRoundRect(
                        color = if (v >= 0) EmeraldUp else CoralDown,
                        topLeft = Offset(cx - barW / 2f, topY),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    if (months.size <= 8 || idx % 2 == 0 || idx == months.lastIndex) {
                        drawContext.canvas.nativeCanvas.drawText(
                            m.yearMonth.takeLast(2),
                            cx,
                            size.height - 4.dp.toPx(),
                            axisPaint
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyCountBarChart(
    months: List<MonthlyPortfolioMetric>,
    avgLine: Double
) {
    if (months.isEmpty()) return
    val maxCnt = max(months.maxOfOrNull { it.tradeCount } ?: 1, avgLine.toInt() + 1).coerceAtLeast(1)
    val latest = months.lastOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(NavySurfaceHigh)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Latest (${latest?.yearMonth.orEmpty()}): ${latest?.tradeCount ?: 0} fills",
                color = ElectricBlue,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Hist Avg: ${String.format(Locale.US, "%.1f", avgLine)}/mo",
                color = PortAmber,
                fontSize = 11.sp
            )
        }

        val labelPx = with(LocalDensity.current) { 8.5.sp.toPx() }
        val axisPaint = remember(labelPx) {
            Paint().apply {
                color = android.graphics.Color.parseColor("#94A3B8")
                textSize = labelPx
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NavySurfaceHigh)
                .padding(8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val groupW = size.width / months.size.coerceAtLeast(1)
                val barW = (groupW * 0.56f).coerceAtLeast(6f)

                val avgY = topPad + plotH * (1f - (avgLine / maxCnt).toFloat().coerceIn(0f, 1f))
                drawLine(
                    color = PortAmber.copy(alpha = 0.8f),
                    start = Offset(0f, avgY),
                    end = Offset(size.width, avgY),
                    strokeWidth = 1.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f)
                )

                months.forEachIndexed { idx, m ->
                    val cx = groupW * idx + groupW * 0.5f
                    val h = ((m.tradeCount.toFloat() / maxCnt.toFloat()) * plotH).coerceAtLeast(2f)
                    drawRoundRect(
                        color = if (m.tradeCount > avgLine * 1.4) PortAmber else ElectricBlue,
                        topLeft = Offset(cx - barW / 2f, topPad + plotH - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    if (months.size <= 8 || idx % 2 == 0 || idx == months.lastIndex) {
                        drawContext.canvas.nativeCanvas.drawText(
                            m.yearMonth.takeLast(2),
                            cx,
                            size.height - 4.dp.toPx(),
                            axisPaint
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WinRateArcGauge(
    winRatePct: Double,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val accent = when {
        winRatePct >= 75.0 -> EmeraldUp
        winRatePct >= 55.0 -> PortAmber
        else -> CoralDown
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NavySurfaceHigh)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(92.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 9.dp.toPx()
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val topLeft = Offset(stroke / 2f, stroke / 2f)
                drawArc(
                    color = SubtleBorder,
                    startAngle = 140f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accent,
                    startAngle = 140f,
                    sweepAngle = (260f * (winRatePct / 100.0).toFloat().coerceIn(0f, 1f)),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${String.format(Locale.US, "%.1f", winRatePct)}%",
                    color = accent,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "WIN RATE",
                    color = TextSecondary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Text(text = subtitle, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

// =============================================================================
// SHARED UI ATOMS & FORMATTERS
// =============================================================================

@Composable
private fun DemoModeBanner(onConnectClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(PortAmber.copy(alpha = 0.14f))
            .border(1.dp, PortAmber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Viewing fictional sample data",
            color = PortAmber,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Connect Sheet →",
            color = ElectricBlue,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onConnectClick)
        )
    }
}

@Composable
private fun StatusMessageBanner(text: String, isError: Boolean) {
    val col = if (isError) CoralDown else EmeraldUp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(col.copy(alpha = 0.12f))
            .border(1.dp, col.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isError) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = col,
            modifier = Modifier.size(14.dp)
        )
        Text(text = text, color = TextPrimary, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun HeroMetricTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(NavySurfaceHigh)
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(11.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label, color = TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        Text(value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = TextSecondary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SmallKpiTile(
    label: String,
    value: String,
    sub: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(NavySurfaceHigh)
            .padding(horizontal = 7.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = TextSecondary, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = TextSecondary, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CompactFilterPill(
    label: String,
    selected: Boolean,
    accent: Color = ElectricBlue,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else NavySurfaceHigh)
            .border(1.dp, if (selected) accent else SubtleBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (selected) accent else TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun PillBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text = text, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun KeyValRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(modifier = Modifier.width(8.dp))
        Text(value, color = valueColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EmptyFilterCard(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NavySurface)
            .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(message, color = TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

private fun currencySymbol(ccy: String): String = when (ccy.uppercase(Locale.US)) {
    "MYR" -> "RM"
    "USD" -> "$"
    "HKD" -> "HK$"
    "CNH", "CNY" -> "¥"
    "SGD" -> "S$"
    else -> "$ccy "
}

private fun fmt0(v: Double): String = String.format(Locale.US, "%,.0f", v)

private fun fmtNativeMoney(v: Double, ccy: String, signed: Boolean = false): String {
    val sym = currencySymbol(ccy)
    val prefix = when {
        signed && v > 0.0 -> "+"
        v < 0.0 -> "-"
        else -> ""
    }
    return "$prefix$sym${String.format(Locale.US, "%,.2f", abs(v))}"
}

private fun fmtMoney(v: Double, ccy: PortfolioDisplayCurrency, signed: Boolean = false): String {
    val sym = if (ccy == PortfolioDisplayCurrency.USD) "$" else "RM"
    val prefix = when {
        signed && v > 0.0 -> "+"
        v < 0.0 -> "-"
        else -> ""
    }
    return "$prefix$sym${String.format(Locale.US, "%,.0f", abs(v))}"
}

private fun fmtCompactMoney(v: Double, ccy: PortfolioDisplayCurrency, signed: Boolean = false): String {
    val sym = if (ccy == PortfolioDisplayCurrency.USD) "$" else "RM"
    val prefix = when {
        signed && v > 0.0 -> "+"
        v < 0.0 -> "-"
        else -> ""
    }
    val av = abs(v)
    return when {
        av >= 1_000_000.0 -> "$prefix$sym${String.format(Locale.US, "%.2fM", av / 1_000_000.0)}"
        av >= 10_000.0 -> "$prefix$sym${String.format(Locale.US, "%.1fk", av / 1_000.0)}"
        else -> "$prefix$sym${String.format(Locale.US, "%,.0f", av)}"
    }
}

private fun fmtAxisMoney(v: Double, ccy: PortfolioDisplayCurrency): String {
    val sym = if (ccy == PortfolioDisplayCurrency.USD) "$" else "RM"
    val sign = if (v < 0) "-" else ""
    val av = abs(v)
    return when {
        av >= 1_000_000.0 -> "$sign$sym${String.format(Locale.US, "%.1fM", av / 1_000_000.0)}"
        av >= 1_000.0 -> "$sign$sym${String.format(Locale.US, "%.0fk", av / 1_000.0)}"
        else -> "$sign$sym${String.format(Locale.US, "%.0f", av)}"
    }
}

private fun shortTxType(type: String): String = when {
    type.equals("ETFs Buy Execution", ignoreCase = true) -> "ETF Buy"
    type.equals("ETFs Sell Execution", ignoreCase = true) -> "ETF Sell"
    type.equals("ETFs Buy Fee", ignoreCase = true) -> "ETF Fee"
    type.equals("ETFs Sell Fee", ignoreCase = true) -> "ETF Fee"
    type.equals("Option Sell Execution", ignoreCase = true) -> "Opt Sell"
    type.equals("Option Buy Execution", ignoreCase = true) -> "Opt Buy"
    type.equals("Option Sell Fee", ignoreCase = true) -> "Opt Fee"
    type.equals("Option Buy Fee", ignoreCase = true) -> "Opt Fee"
    type.equals("Stock Buy Execution", ignoreCase = true) -> "Stock Buy"
    type.equals("Stock Sell Execution", ignoreCase = true) -> "Stock Sell"
    type.equals("Stock Buy from Assign", ignoreCase = true) -> "Assign Buy"
    type.equals("Stock Sell from Assign", ignoreCase = true) -> "Assign Sell"
    type.equals("FATCA Withholding Tax", ignoreCase = true) -> "FATCA Tax"
    type.equals("Corporate Action Service Fee", ignoreCase = true) -> "Corp Fee"
    type.equals("Bank Transfer Deposits", ignoreCase = true) -> "Deposit"
    type.equals("Bank Transfer Withdrawals", ignoreCase = true) -> "Withdraw"
    type.equals("Auto Currency Exchange", ignoreCase = true) -> "Auto FX"
    type.equals("Currency Exchange", ignoreCase = true) -> "FX"
    type.equals("Margin/Debit Interest", ignoreCase = true) -> "Margin Int"
    else -> type
}
