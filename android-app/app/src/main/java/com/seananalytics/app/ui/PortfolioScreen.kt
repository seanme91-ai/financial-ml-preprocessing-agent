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
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CurrencyAccountSummary
import com.seananalytics.app.data.FillsSideFilter
import com.seananalytics.app.data.HoldingPosition
import com.seananalytics.app.data.HoldingsSortMode
import com.seananalytics.app.data.HoldingsViewMode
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
import com.seananalytics.app.data.TradeFillRecord
import com.seananalytics.app.data.TradePerformanceStats
import com.seananalytics.app.data.TradesSubView
import com.seananalytics.app.data.TradingCadenceSummary
import com.seananalytics.app.data.TransactionCategory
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
                        val qStr = if (snap.quotesLiveCount > 0) "Live ${snap.quotesLiveCount}/${snap.quotesTotalOpenCount}" else "Last Fill Px"
                        "${snap.sourceLabel} • $qStr • ${snap.latestDate}"
                    } ?: "Private Live Portfolio, FIFO P&L & Trade Journal"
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
                        contentDescription = "Configure private Google Sheet sync",
                        tint = if (state.config.isConfigured) EmeraldUp else ElectricBlue
                    )
                }
                AppUpdateIconButton(updateAvailable = updateAvailable, onClick = onUpdateClick)
                IconButton(
                    onClick = {
                        if (state.config.isConfigured) {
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
                            contentDescription = "Sync sheet & live market quotes",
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

        // Top 5-View Navigation Bar
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(PortfolioSectionTab.entries) { tab ->
                val sel = state.activeSubTab == tab
                val badge = when (tab) {
                    PortfolioSectionTab.HOLDINGS -> if (snap.openHoldings.isNotEmpty()) " (${snap.openHoldings.size})" else ""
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
                    cumPnlData = state.cumulativePnlChartData,
                    capitalFlowData = state.capitalFlowChartData,
                    onSelectDisplayCurrency = { viewModel.selectDisplayCurrency(it) },
                    onSelectChartMode = { viewModel.selectOverviewChartMode(it) },
                    onOpenInsights = { viewModel.selectSubTab(PortfolioSectionTab.INSIGHTS) },
                    onOpenOptions = { viewModel.selectSubTab(PortfolioSectionTab.OPTIONS) },
                    onJumpToCurrency = { ccy ->
                        viewModel.selectHoldingsCurrency(ccy)
                        viewModel.selectHoldingsViewMode(HoldingsViewMode.OPEN)
                        viewModel.selectSubTab(PortfolioSectionTab.HOLDINGS)
                    }
                )

                PortfolioSectionTab.HOLDINGS -> PortfolioHoldingsSection(
                    snap = snap,
                    holdings = state.filteredHoldings,
                    viewMode = state.holdingsViewMode,
                    displayCurrency = state.displayCurrency,
                    search = state.holdingsSearch,
                    selectedCurrency = state.holdingsCurrency,
                    availableCurrencies = state.availableCurrencies,
                    selectedSort = state.holdingsSort,
                    expandedKey = state.expandedHoldingKey,
                    onSelectViewMode = { viewModel.selectHoldingsViewMode(it) },
                    onSearchChange = { viewModel.updateHoldingsSearch(it) },
                    onSelectCurrency = { viewModel.selectHoldingsCurrency(it) },
                    onSelectSort = { viewModel.selectHoldingsSort(it) },
                    onToggleExpand = { viewModel.toggleHoldingExpanded(it) }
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

                PortfolioSectionTab.TRADES -> PortfolioTradesSection(
                    snap = snap,
                    subView = state.tradesSubView,
                    fills = state.filteredFills,
                    transactions = state.filteredLedger,
                    search = state.tradesSearch,
                    selectedCurrency = state.tradesCurrency,
                    availableCurrencies = state.availableCurrencies,
                    fillsSideFilter = state.fillsSideFilter,
                    ledgerCategory = state.ledgerCategory,
                    visibleCount = state.tradesVisibleCount,
                    onSelectSubView = { viewModel.selectTradesSubView(it) },
                    onSearchChange = { viewModel.updateTradesSearch(it) },
                    onSelectCurrency = { viewModel.selectTradesCurrency(it) },
                    onSelectFillsSide = { viewModel.selectFillsSideFilter(it) },
                    onSelectLedgerCategory = { viewModel.selectLedgerCategory(it) },
                    onShowMore = { viewModel.showMoreTrades() }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

// =============================================================================
// ONBOARDING & CONNECT DIALOG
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
                            text = "Dual-Tab Transactions + Fills + Live Market Quotes",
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
                        text = "100% Private On-Device Sync: Pulls both your Transactions tab and Fills tab (Sheet1) privately via your Apps Script bridge, then marks open holdings & options to live Yahoo Finance quotes. Nothing personal is ever sent to GitHub.",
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
                        text = "POWERED BY DUAL-TAB LEDGER + TRADE FILLS",
                        color = ElectricBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    listOf(
                        "Live Total Portfolio NAV, Today's 1D Move & Exact P&L Attribution Waterfall",
                        "Automatic reverse-split solver & FIFO lot engine across US, MY, China A-Shares, HK & SG",
                        "Live Yahoo Finance quotes on all open holdings (avg cost, unrealized $ & %, portfolio weight)",
                        "Live Options Wheel Radar with ITM/OTM spot cushion & covered-call share verification",
                        "Quantitative Trade Journal: Win Rate, Profit Factor, Payoff Ratio, Expectancy & Hold Days"
                    ).forEach { bullet ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Box(modifier = Modifier.padding(top = 5.dp).size(5.dp).clip(CircleShape).background(ElectricBlue))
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
    var txTabName by remember(initialConfig) { mutableStateOf(initialConfig.sheetName) }
    var fillsTabName by remember(initialConfig) { mutableStateOf(initialConfig.fillsSheetName.ifBlank { "Sheet1" }) }
    var directCsvUrl by remember(initialConfig) { mutableStateOf(initialConfig.directCsvUrl) }
    var directFillsCsvUrl by remember(initialConfig) { mutableStateOf(initialConfig.directFillsCsvUrl) }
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
                verticalArrangement = Arrangement.spacedBy(11.dp)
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
                            text = "Private on-device config • Syncs Transactions + Fills",
                            color = EmeraldUp,
                            fontSize = 10.5.sp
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

                if (errorMessage != null) StatusMessageBanner(text = errorMessage, isError = true)

                when (mode) {
                    PortfolioSyncMode.APPS_SCRIPT -> {
                        Text(
                            text = "Fetches Tab 1 (Transactions) + Tab 2 (Fills, default Sheet1) using your existing Code.gs Web App bridge, then loads live Yahoo market quotes.",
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = txTabName,
                                onValueChange = { txTabName = it },
                                label = { Text("Ledger Tab (blank=1st)", fontSize = 11.sp) },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = fillsTabName,
                                onValueChange = { fillsTabName = it },
                                label = { Text("Fills Tab", fontSize = 11.sp) },
                                placeholder = { Text("Sheet1", fontSize = 11.sp) },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    PortfolioSyncMode.DIRECT_SHEET_CSV -> {
                        Text(
                            text = "Paste your Transactions tab URL (and optional Fills tab URL with #gid=...) from a link-shared or Published-to-Web sheet.",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        OutlinedTextField(
                            value = directCsvUrl,
                            onValueChange = { directCsvUrl = it },
                            label = { Text("Transactions Tab URL", fontSize = 12.sp) },
                            singleLine = false,
                            maxLines = 2,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = directFillsCsvUrl,
                            onValueChange = { directFillsCsvUrl = it },
                            label = { Text("Fills Tab URL with #gid=... (optional)", fontSize = 12.sp) },
                            singleLine = false,
                            maxLines = 2,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    PortfolioSyncMode.LOCAL_CSV -> {
                        Text(
                            text = "Import your Transactions CSV first, then optionally import your Fills CSV (auto-detected by headers) to unlock FIFO holdings & live quotes.",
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
                            Text("Import Transactions or Fills CSV", fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                                        sheetName = txTabName.trim(),
                                        fillsSheetName = fillsTabName.trim().ifBlank { "Sheet1" },
                                        directCsvUrl = directCsvUrl.trim(),
                                        directFillsCsvUrl = directFillsCsvUrl.trim()
                                    )
                                )
                            },
                            enabled = !isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = Color(0xFF042030)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.4f)
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF042030))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Syncing...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            } else {
                                Text("Save & Sync Both Tabs", fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                            text = if (confirmClear) "Tap confirm to wipe saved token & caches" else "Local credentials & cached tabs",
                            color = if (confirmClear) CoralDown else TextSecondary,
                            fontSize = 11.sp
                        )
                        TextButton(onClick = { if (confirmClear) onClearAll() else confirmClear = true }) {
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
// SECTION 1: OVERVIEW (LIVE NAV + WATERFALL + ALLOCATION + CHARTS)
// =============================================================================

@Composable
private fun PortfolioOverviewSection(
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency,
    chartMode: OverviewChartMode,
    cumPnlData: Pair<List<String>, List<ChartLineSeries>>,
    capitalFlowData: Pair<List<String>, List<ChartLineSeries>>,
    onSelectDisplayCurrency: (PortfolioDisplayCurrency) -> Unit,
    onSelectChartMode: (OverviewChartMode) -> Unit,
    onOpenInsights: () -> Unit,
    onOpenOptions: () -> Unit,
    onJumpToCurrency: (String) -> Unit
) {
    val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR
    val nav = snap.convertFromMyr(snap.totalNavMyr, aggCcy)
    val totalRet = snap.convertFromMyr(snap.totalNetReturnMyr, aggCcy)
    val todayPnl = snap.convertFromMyr(snap.todayPnlMyr, aggCcy)
    val mv = snap.convertFromMyr(snap.totalMarketValueMyr, aggCcy)
    val cash = snap.convertFromMyr(snap.totalCashMyr, aggCcy)
    val unrl = snap.convertFromMyr(snap.equityUnrealizedPnlMyr, aggCcy)
    val realPlusInc = snap.convertFromMyr(snap.equityRealizedPnlMyr + snap.totalNetOptionsMyr + snap.totalNetDividendsMyr, aggCcy)
    val funded = snap.convertFromMyr(snap.netFundedMyr, aggCcy)

    // Card 1: Live Portfolio NAV Hero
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (snap.quotesLiveCount > 0) EmeraldUp else PortAmber)
                    )
                    Text(
                        text = if (snap.hasFillData) "TOTAL PORTFOLIO NAV" else "NET FUNDED & CASH",
                        color = ElectricBlue,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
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

            // Big NAV Headline + Total Return & Today's 1D Pills
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = fmtMoney(if (snap.hasFillData) nav else funded, aggCcy, signed = false),
                    color = TextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
                if (snap.hasFillData) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val retColor = if (totalRet >= 0) EmeraldUp else CoralDown
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(retColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "All-Time ${fmtMoney(totalRet, aggCcy, signed = true)} (${String.format(Locale.US, "%+.1f%%", snap.totalNetReturnPct)})",
                                color = retColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (snap.quotesLiveCount > 0) {
                            val dCol = if (todayPnl >= 0) EmeraldUp else CoralDown
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(dCol.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "1D ${fmtCompactMoney(todayPnl, aggCcy, signed = true)} (${String.format(Locale.US, "%+.2f%%", snap.todayPnlPct)})",
                                    color = dCol,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // 4-Tile Core KPI Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SmallKpiTile(
                    label = "Holdings MV",
                    value = fmtCompactMoney(mv, aggCcy),
                    sub = "${snap.openHoldings.size} open • ${String.format(Locale.US, "%.0f%%", snap.investedWeightPct)}",
                    valueColor = ElectricBlue,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Cash Reserve",
                    value = fmtCompactMoney(cash, aggCcy),
                    sub = "${String.format(Locale.US, "%.1f%%", snap.cashWeightPct)} NAV",
                    valueColor = PortTeal,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Unrealized",
                    value = fmtCompactMoney(unrl, aggCcy, signed = true),
                    sub = String.format(Locale.US, "%+.1f%% cost", snap.unrealizedReturnPct),
                    valueColor = if (unrl >= 0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Real+Opt+Div",
                    value = fmtCompactMoney(realPlusInc, aggCcy, signed = true),
                    sub = "Funded ${fmtCompactMoney(funded, aggCcy)}",
                    valueColor = if (realPlusInc >= 0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
            }

            val fxLine = listOf("USD", "CNH", "HKD", "SGD")
                .mapNotNull { c -> snap.fxRatesToMyr[c]?.let { "$c ${String.format(Locale.US, "%.2f", it)}" } }
                .joinToString(" • ")
            Text(
                text = "${snap.fxSourceLabel}: $fxLine  •  ${snap.firstDate.take(7)} → ${snap.latestDate}",
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
    }

    // Card 2: Exact P&L Attribution Waterfall (only when dual-tab fills loaded)
    if (snap.hasFillData) {
        PnlWaterfallCard(snap = snap, displayCurrency = aggCcy)
    }

    // Card 3: Portfolio Allocation Bar + Multi-Currency Market Wallets
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = "Global Allocation & Currency Wallets",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Live market value + cash across markets • Tap any wallet to filter Holdings",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            // Stacked Market Allocation Bar
            if (snap.totalNavMyr > 0.0) {
                val allocSlices = buildList {
                    snap.currencies.filter { it.holdingsMarketValueMyr > 10.0 }.forEach { acc ->
                        val col = when (acc.currency) {
                            "USD" -> ElectricBlue
                            "CNH" -> CoralDown
                            "MYR" -> EmeraldUp
                            "HKD" -> PortPurple
                            else -> PortAmber
                        }
                        add(Triple("${acc.marketLabel} Eq", acc.holdingsMarketValueMyr, col))
                    }
                    if (snap.totalCashMyr > 10.0) {
                        add(Triple("Cash", snap.totalCashMyr, PortTeal))
                    }
                }
                if (allocSlices.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(NavySurfaceHigh)
                    ) {
                        allocSlices.forEach { (_, amt, col) ->
                            val w = (amt / snap.totalNavMyr).toFloat().coerceAtLeast(0.02f)
                            Box(modifier = Modifier.weight(w).fillMaxHeight().background(col))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        allocSlices.forEach { (lbl, amt, col) ->
                            val pct = (amt / snap.totalNavMyr) * 100.0
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(col))
                                Text(
                                    text = "$lbl ${String.format(Locale.US, "%.0f%%", pct)}",
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                snap.currencies.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    // Card 4: Interactive Trends Chart Card
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(
                    text = "Performance & Cashflow Trends",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when (chartMode) {
                        OverviewChartMode.CUMULATIVE_PNL -> "Cumulative realized equity FIFO + options + dividends (net of fees)"
                        OverviewChartMode.CAPITAL_FLOW -> "Monthly cumulative net funded capital vs cash reserve"
                        OverviewChartMode.INCOME_VS_FEES -> "Last 12M: Options + Dividend income vs total friction drag"
                        OverviewChartMode.OPTIONS_MONTHLY -> "Last 12M: Monthly USD options premium net cashflow"
                        OverviewChartMode.TRADE_CADENCE -> "Last 12M: Monthly execution count vs historical average"
                    },
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(OverviewChartMode.entries) { m ->
                    CompactFilterPill(label = m.label, selected = chartMode == m, onClick = { onSelectChartMode(m) })
                }
            }

            when (chartMode) {
                OverviewChartMode.CUMULATIVE_PNL -> {
                    val (dates, series) = cumPnlData
                    GenericMultiLineChart(
                        dates = dates,
                        series = series,
                        valueFormatter = { fmtCompactMoney(it, aggCcy, signed = true) },
                        axisFormatter = { fmtAxisMoney(it, aggCcy) },
                        referenceLineY = 0.0,
                        chartHeight = 220.dp,
                        resetKey = "cum_$aggCcy"
                    )
                }

                OverviewChartMode.CAPITAL_FLOW -> {
                    val (dates, series) = capitalFlowData
                    GenericMultiLineChart(
                        dates = dates,
                        series = series,
                        valueFormatter = { fmtCompactMoney(it, aggCcy) },
                        axisFormatter = { fmtAxisMoney(it, aggCcy) },
                        referenceLineY = 0.0,
                        chartHeight = 220.dp,
                        resetKey = "cap_$aggCcy"
                    )
                }

                OverviewChartMode.INCOME_VS_FEES -> MonthlyIncomeVsDragBarChart(
                    months = snap.monthlyMetrics.takeLast(12),
                    snap = snap,
                    displayCurrency = aggCcy
                )

                OverviewChartMode.OPTIONS_MONTHLY -> MonthlySignedBarChart(
                    months = snap.monthlyMetrics.takeLast(12),
                    titleLeft = "12M Options Net (USD)",
                    valueSelector = { it.optionsNetUsd },
                    valueFormatter = { v -> "${if (v >= 0) "+" else "-"}$${String.format(Locale.US, "%,.0f", abs(v))}" }
                )

                OverviewChartMode.TRADE_CADENCE -> MonthlyCountBarChart(
                    months = snap.monthlyMetrics.takeLast(12),
                    avgLine = snap.cadence.avgMonthlyTrades
                )
            }
        }
    }

    // Card 5: Top Priority Insights Teaser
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
                        text = "PRIORITY INSIGHTS & ALERTS",
                        color = ElectricBlue,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Row {
                        if (snap.optionsDesk.openItmCount > 0) {
                            TextButton(onClick = onOpenOptions) {
                                Text("${snap.optionsDesk.openItmCount} ITM Opt!", color = CoralDown, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
private fun PnlWaterfallCard(
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    val rows = listOf(
        Triple("Equity Realized (FIFO)", snap.convertFromMyr(snap.equityRealizedPnlMyr, displayCurrency), ElectricBlue),
        Triple("Equity Unrealized (Live)", snap.convertFromMyr(snap.equityUnrealizedPnlMyr, displayCurrency), PortAmber),
        Triple("Options Wheel Premium", snap.convertFromMyr(snap.totalNetOptionsMyr, displayCurrency), PortPurple),
        Triple("Net Dividends & Coupons", snap.convertFromMyr(snap.totalNetDividendsMyr, displayCurrency), EmeraldUp),
        Triple("Fees & Margin Interest", snap.convertFromMyr(snap.totalExecutionFeesMyr + snap.totalAccountFeesMyr + snap.totalInterestExpenseMyr, displayCurrency), CoralDown),
        Triple("FX Translation & Other", snap.convertFromMyr(snap.fxAndOtherAttributionMyr, displayCurrency), TextSecondary)
    )
    val maxAbs = rows.maxOf { abs(it.second) }.coerceAtLeast(1.0)
    val totalRet = snap.convertFromMyr(snap.totalNetReturnMyr, displayCurrency)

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
                Column {
                    Text(
                        text = "P&L Attribution Waterfall",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "How your ${fmtMoney(totalRet, displayCurrency, signed = true)} total return was earned",
                        color = TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                PillBadge(
                    text = String.format(Locale.US, "%+.1f%%", snap.totalNetReturnPct),
                    color = if (totalRet >= 0) EmeraldUp else CoralDown
                )
            }

            rows.forEach { (label, amt, _) ->
                val frac = (abs(amt) / maxAbs).toFloat().coerceIn(0.03f, 1f)
                val barCol = if (amt >= 0) EmeraldUp else CoralDown
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(label, color = TextPrimary, fontSize = 11.sp)
                        Text(
                            text = fmtMoney(amt, displayCurrency, signed = true),
                            color = barCol,
                            fontSize = 11.sp,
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
                                .background(barCol.copy(alpha = 0.85f))
                        )
                    }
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
    val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR
    val mvDisplay = when (displayCurrency) {
        PortfolioDisplayCurrency.NATIVE -> "${currencySymbol(acc.currency)}${fmt0(acc.holdingsMarketValueNative)}"
        PortfolioDisplayCurrency.MYR -> "RM${fmt0(acc.holdingsMarketValueMyr)}"
        PortfolioDisplayCurrency.USD -> "$${fmt0(acc.holdingsMarketValueMyr / usdToMyr)}"
    }
    val unrlDisplay = when (displayCurrency) {
        PortfolioDisplayCurrency.NATIVE -> fmtNativeMoney(acc.unrealizedPnlNative, acc.currency, signed = true)
        PortfolioDisplayCurrency.MYR -> fmtMoney(acc.unrealizedPnlMyr, PortfolioDisplayCurrency.MYR, signed = true)
        PortfolioDisplayCurrency.USD -> fmtMoney(acc.unrealizedPnlMyr / usdToMyr, PortfolioDisplayCurrency.USD, signed = true)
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
            Text("${acc.currency} • ${acc.marketLabel}", color = ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(
                text = if (acc.openPositionCount > 0) "${acc.openPositionCount} open" else "Flat",
                color = if (acc.openPositionCount > 0) EmeraldUp else TextSecondary,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Text(
            text = if (acc.holdingsMarketValueNative > 0.0) mvDisplay else "Cash ${currencySymbol(acc.currency)}${fmt0(acc.cashBalance)}",
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Cash ${currencySymbol(acc.currency)}${String.format(Locale.US, "%,.2f", acc.cashBalance)}",
            color = TextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (acc.openPositionCount > 0) "Unrl $unrlDisplay" else "Real ${fmtCompactMoney(acc.realizedPnlMyr / if (aggCcy == PortfolioDisplayCurrency.USD) usdToMyr else 1.0, aggCcy, signed = true)}",
            color = if ((if (acc.openPositionCount > 0) acc.unrealizedPnlNative else acc.realizedPnlNative) >= 0.0) EmeraldUp else CoralDown,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// SECTION 2: LIVE HOLDINGS & CAMPAIGNS
// =============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PortfolioHoldingsSection(
    snap: PortfolioSnapshot,
    holdings: List<HoldingPosition>,
    viewMode: HoldingsViewMode,
    displayCurrency: PortfolioDisplayCurrency,
    search: String,
    selectedCurrency: String,
    availableCurrencies: List<String>,
    selectedSort: HoldingsSortMode,
    expandedKey: String?,
    onSelectViewMode: (HoldingsViewMode) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCurrency: (String) -> Unit,
    onSelectSort: (HoldingsSortMode) -> Unit,
    onToggleExpand: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                HoldingsViewMode.entries.forEachIndexed { idx, m ->
                    val cnt = if (m == HoldingsViewMode.OPEN) snap.openHoldings.size else snap.holdings.size
                    SegmentedButton(
                        selected = viewMode == m,
                        onClick = { onSelectViewMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(idx, HoldingsViewMode.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            activeContentColor = ElectricBlue,
                            inactiveContainerColor = NavySurfaceHigh,
                            inactiveContentColor = TextSecondary,
                            activeBorderColor = ElectricBlue,
                            inactiveBorderColor = SubtleBorder
                        )
                    ) {
                        Text("${m.label} ($cnt)", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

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
                    CompactFilterPill(label = ccy, selected = selectedCurrency == ccy, onClick = { onSelectCurrency(ccy) })
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Sort:", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(HoldingsSortMode.entries) { sm ->
                        CompactFilterPill(label = sm.label, selected = selectedSort == sm, accent = PortAmber, onClick = { onSelectSort(sm) })
                    }
                }
            }

            Text(
                text = "Showing ${holdings.size} items • Tap any card for FIFO lots, options/dividends & fills",
                color = TextSecondary,
                fontSize = 10.sp
            )
        }
    }

    if (holdings.isEmpty()) {
        EmptyFilterCard("No holdings match your current filter.")
        return
    }

    holdings.forEach { h ->
        HoldingPositionCard(
            h = h,
            usdToMyr = snap.usdToMyr,
            displayCurrency = displayCurrency,
            expanded = expandedKey == h.key,
            onToggle = { onToggleExpand(h.key) }
        )
    }
}

@Composable
private fun HoldingPositionCard(
    h: HoldingPosition,
    usdToMyr: Double,
    displayCurrency: PortfolioDisplayCurrency,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    fun fmtVal(nativeVal: Double, signed: Boolean = false): String = when (displayCurrency) {
        PortfolioDisplayCurrency.NATIVE -> fmtNativeMoney(nativeVal, h.currency, signed)
        PortfolioDisplayCurrency.MYR -> fmtMoney(nativeVal * h.fxToMyr, PortfolioDisplayCurrency.MYR, signed)
        PortfolioDisplayCurrency.USD -> fmtMoney((nativeVal * h.fxToMyr) / usdToMyr, PortfolioDisplayCurrency.USD, signed)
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
            // Top Row: Ticker + Currency + Live Weight + Split/Option Badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (h.isOpen) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (h.isLiveQuote) EmeraldUp else PortAmber)
                        )
                    }
                    Text(h.underlying, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    PillBadge(text = h.currency, color = ElectricBlue)
                    if (h.isOpen) {
                        PillBadge(text = "${String.format(Locale.US, "%.1f%%", h.weightPctOfNav)}", color = PortTeal)
                    } else {
                        PillBadge(text = "CLOSED", color = TextSecondary)
                    }
                    if (h.activeOptionCount > 0) {
                        PillBadge(text = "${h.activeOptionCount} Opt", color = PortAmber)
                    }
                    if (h.splitNotes.isNotEmpty()) {
                        PillBadge(text = "Split Adj", color = PortPurple)
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Subtitle Row: Name + Exact Shares @ Live Price vs Avg Cost
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = h.displayName,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (h.isOpen && h.isLiveQuote) {
                    val dCol = if (h.dayChangePct >= 0) EmeraldUp else CoralDown
                    Text(
                        text = "1D ${String.format(Locale.US, "%+.2f%%", h.dayChangePct)}",
                        color = dCol,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Text(h.strategyBucket, color = PortTeal, fontSize = 10.sp)
                }
            }

            if (h.isOpen) {
                Text(
                    text = "${fmtQty(h.quantity)} sh  •  Avg ${currencySymbol(h.currency)}${fmtPrice(h.avgCostNative)}  →  ${if (h.isLiveQuote) "Live" else "Last"} ${currencySymbol(h.currency)}${fmtPrice(h.currentPriceNative)}",
                    color = TextPrimary.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // 3-Column Valuation & P&L Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(NavySurfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (h.isOpen) "Market Value" else "Realized FIFO", color = TextSecondary, fontSize = 9.sp)
                    Text(
                        text = if (h.isOpen) fmtVal(h.marketValueNative) else fmtVal(h.realizedPnlNative, signed = true),
                        color = if (h.isOpen) TextPrimary else if (h.realizedPnlNative >= 0) EmeraldUp else CoralDown,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (h.isOpen) "Unrealized P&L" else "Opt + Divs", color = TextSecondary, fontSize = 9.sp)
                    val midVal = if (h.isOpen) h.unrealizedPnlNative else (h.optionsNetNative + h.netDividendsNative)
                    val midSub = if (h.isOpen) " (${String.format(Locale.US, "%+.1f%%", h.unrealizedPnlPct)})" else ""
                    Text(
                        text = "${fmtVal(midVal, signed = true)}$midSub",
                        color = if (midVal >= 0) EmeraldUp else CoralDown,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("All-In Total P&L", color = TextSecondary, fontSize = 9.sp)
                    Text(
                        text = fmtVal(h.totalPnlNative, signed = true),
                        color = if (h.totalPnlNative >= 0) EmeraldUp else CoralDown,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (expanded) {
                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (h.isOpen) {
                        KeyValRow("Cost Basis (${fmtQty(h.quantity)} sh)", fmtVal(h.costBasisNative), TextPrimary)
                        if (h.isLiveQuote) {
                            KeyValRow("Today's 1D P&L", fmtVal(h.dayPnlNative, signed = true), if (h.dayPnlNative >= 0) EmeraldUp else CoralDown)
                        }
                    }
                    KeyValRow("Equity Realized (FIFO)", fmtVal(h.realizedPnlNative, signed = true), if (h.realizedPnlNative >= 0) EmeraldUp else CoralDown)
                    if (h.optionsNetNative != 0.0) {
                        KeyValRow("Options Net Premium", fmtVal(h.optionsNetNative, signed = true), if (h.optionsNetNative >= 0) EmeraldUp else CoralDown)
                    }
                    if (h.netDividendsNative != 0.0) {
                        KeyValRow("Net Dividends & Other", fmtVal(h.netDividendsNative, signed = true), EmeraldUp)
                    }
                    KeyValRow("Fees Paid", fmtVal(h.totalFeesNative, signed = true), CoralDown)
                    val exitsStr = if (h.winExits + h.lossExits > 0) {
                        "${h.winExits}W / ${h.lossExits}L" + (h.avgHoldDays?.let { " • Avg ${String.format(Locale.US, "%.0fd", it)}" }.orEmpty())
                    } else "B:${h.buyCount} S:${h.sellCount}"
                    KeyValRow("FIFO Exits & Hold", exitsStr, TextSecondary)
                    if (h.splitNotes.isNotEmpty()) {
                        KeyValRow("Split Adjustments", h.splitNotes.joinToString(", "), PortPurple)
                    }
                    KeyValRow("Strategy & Span", "${h.strategyBucket} • ${h.firstDate.take(7)}→${h.lastDate}", TextSecondary)
                }

                if (h.recentFills.isNotEmpty()) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.5f))
                    Text(
                        text = "RECENT FILLS (${h.recentFills.size})",
                        color = ElectricBlue,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                    h.recentFills.take(6).forEach { f ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${f.dateIso} • ${f.side} ${fmtQty(f.quantity)} @ ${fmtPrice(f.price)}",
                                color = TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (f.realizedPnlNative != null) {
                                Text(
                                    text = "P&L ${fmtNativeMoney(f.realizedPnlNative, f.currency, signed = true)}",
                                    color = if (f.realizedPnlNative >= 0) EmeraldUp else CoralDown,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            } else {
                                Text(
                                    text = fmtNativeMoney(f.amount, f.currency),
                                    color = TextPrimary,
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
}

// =============================================================================
// SECTION 3: LIVE OPTIONS WHEEL DESK (WITH SPOT MONEYNESS & COVERAGE!)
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
        EmptyFilterCard("No option contracts recorded yet.")
        return
    }

    // Card 1: Options Hero + Win-Rate Arc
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
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (desk.openItmCount > 0) PillBadge("${desk.openItmCount} ITM", CoralDown)
                    PillBadge("${desk.openContractsCount} OPEN", if (desk.openContractsCount > 0) PortAmber else TextSecondary)
                }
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
                Column(modifier = Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

    // Card 2: Live Active Expirations Radar (with Live Spot + ITM/OTM Cushion + Share Coverage!)
    if (desk.openContracts.isNotEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = NavySurface),
            border = BorderStroke(1.dp, if (desk.openItmCount > 0) CoralDown.copy(alpha = 0.55f) else PortAmber.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Live Active Expirations Radar (${desk.openContracts.size})",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Live spot moneyness (OTM safe cushion vs ITM assignment risk) & covered-call share check",
                    color = TextSecondary,
                    style = MaterialTheme.typography.labelSmall
                )
                desk.openContracts.forEach { c ->
                    val dteColor = when {
                        c.daysToExpiry <= 3 -> CoralDown
                        c.daysToExpiry <= 7 -> PortAmber
                        else -> ElectricBlue
                    }
                    val spotStr = c.underlyingSpotPrice?.let { "Spot $${fmtPrice(it)}" } ?: ""
                    val dist = c.distancePctFromStrike
                    val moneynessLabel = when {
                        dist == null -> null
                        dist < 0.0 -> "ITM ${String.format(Locale.US, "%.1f%%", abs(dist))}"
                        else -> "OTM ${String.format(Locale.US, "%.1f%%", dist)}"
                    }
                    val moneynessCol = when {
                        dist == null -> TextSecondary
                        dist < 0.0 -> CoralDown
                        dist < 5.0 -> PortAmber
                        else -> EmeraldUp
                    }
                    val covLabel = if (c.isCall && c.isShort) {
                        if (c.isCoveredCall) "Covered (${c.underlyingSharesHeld.toInt()}sh)"
                        else "Held ${c.underlyingSharesHeld.toInt()}sh"
                    } else null

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NavySurfaceHigh)
                            .border(
                                1.dp,
                                if (c.isItm) CoralDown.copy(alpha = 0.5f) else SubtleBorder.copy(alpha = 0.5f),
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(c.underlying, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                PillBadge(
                                    text = "${if (c.isShort) "SHORT " else "LONG "}${if (c.isCall) "CALL" else "PUT"}",
                                    color = if (c.isCall) ElectricBlue else PortPurple
                                )
                                PillBadge(text = "${c.daysToExpiry}d", color = dteColor)
                                if (moneynessLabel != null) PillBadge(text = moneynessLabel, color = moneynessCol)
                            }
                            Text(
                                text = fmtNativeMoney(c.netPnl, "USD", signed = true),
                                color = if (c.netPnl >= 0) EmeraldUp else CoralDown,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Exp ${c.expiryIso} • Strike $${String.format(Locale.US, "%.2f", c.strike)}" +
                                    if (spotStr.isNotBlank()) " • $spotStr" else "",
                                color = TextSecondary,
                                fontSize = 10.sp
                            )
                            Text(
                                text = covLabel ?: "Notional $${fmt0(c.notionalExposure)}",
                                color = if (c.isCall && c.isShort && !c.isCoveredCall) PortAmber else TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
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
                Text("Options P&L by Underlying", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                desk.byUnderlying.forEach { row ->
                    val frac = (abs(row.totalNetPnl) / maxAbs).toFloat().coerceIn(0.04f, 1f)
                    val barCol = if (row.totalNetPnl >= 0) EmeraldUp else CoralDown
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(row.underlying, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "${row.closedWins}W/${row.closedLosses}L (${String.format(Locale.US, "%.0f%%", row.winRatePct)})" +
                                        if (row.openContracts > 0) " • ${row.openContracts} open" else "",
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            Text(fmtNativeMoney(row.totalNetPnl, "USD", signed = true), color = barCol, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(NavySurfaceHigh)) {
                            Box(modifier = Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(barCol))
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
            Text("Contract History (${filteredContracts.size})", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${c.underlying} $${String.format(Locale.US, "%.2f", c.strike)}${if (c.isCall) "C" else "P"}",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (c.isOpen) PillBadge(if (c.isItm) "OPEN ITM" else "OPEN", if (c.isItm) CoralDown else PortAmber)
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
                OutlinedButton(onClick = onShowMore, border = BorderStroke(1.dp, SubtleBorder), modifier = Modifier.fillMaxWidth()) {
                    Text("Show More (${filteredContracts.size - visibleCount} remaining)", color = ElectricBlue, fontSize = 11.sp)
                }
            }
        }
    }
}

// =============================================================================
// SECTION 4: INSIGHTS, TRADE JOURNAL SCOREBOARD, ATTRIBUTION & FRICTION
// =============================================================================

@Composable
private fun PortfolioInsightsSection(
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR

    // Card 1: Quantitative Trade Journal Scoreboard (from FIFO closed exits!)
    if (snap.tradeStats.hasFillData && snap.tradeStats.totalClosedExits > 0) {
        TradeJournalScoreboardCard(stats = snap.tradeStats, snap = snap, displayCurrency = aggCcy)
    }

    // Card 2: Automated Portfolio Intelligence
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Automated Portfolio Intelligence", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = "Computed from ${snap.deduplicatedTxCount} ledger rows, ${snap.fillsCount} fills & ${snap.quotesLiveCount} live quotes",
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall
            )
            snap.insights.forEach { insight -> InsightRowCard(insight = insight) }
        }
    }

    // Card 3: Strategy Sleeve Attribution (Live NAV + All-In P&L + Turnover)
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Strategy Sleeve Attribution", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Live market value share, unrealized P&L & all-in campaign P&L", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            snap.strategyBuckets.forEach { b ->
                StrategyBucketRow(bucket = b, snap = snap, displayCurrency = aggCcy)
            }
        }
    }

    // Card 4: Fee, Tax & Interest Friction Audit
    FrictionAuditCard(snap = snap, displayCurrency = aggCcy)

    // Card 5: Execution Cadence & Session Timing
    TradingCadenceCard(cadence = snap.cadence, snap = snap, displayCurrency = aggCcy)
}

@Composable
private fun TradeJournalScoreboardCard(
    stats: TradePerformanceStats,
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    val expVal = snap.convertFromMyr(stats.expectancyMyr, displayCurrency)
    val avgWin = snap.convertFromMyr(stats.avgWinMyr, displayCurrency)
    val avgLoss = snap.convertFromMyr(stats.avgLossMyr, displayCurrency)
    val bestVal = snap.convertFromMyr(stats.bestExitPnlMyr, displayCurrency)
    val worstVal = snap.convertFromMyr(stats.worstExitPnlMyr, displayCurrency)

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
                    Text("EQUITY FIFO TRADE JOURNAL", color = ElectricBlue, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                    Text("${stats.totalClosedExits} Closed Exits (${stats.winningExits}W / ${stats.losingExits}L)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                if (stats.splitsDetectedCount > 0) {
                    PillBadge("${stats.splitsDetectedCount} Splits Solved", PortPurple)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallKpiTile(
                    label = "Win Rate",
                    value = "${String.format(Locale.US, "%.1f%%", stats.winRatePct)}",
                    sub = "${stats.winningExits}W / ${stats.losingExits}L",
                    valueColor = if (stats.winRatePct >= 50.0) EmeraldUp else PortAmber,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Profit Factor",
                    value = String.format(Locale.US, "%.2f", stats.profitFactor),
                    sub = "Gross W / L",
                    valueColor = if (stats.profitFactor >= 1.3) EmeraldUp else if (stats.profitFactor >= 1.0) PortAmber else CoralDown,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Payoff Ratio",
                    value = "${String.format(Locale.US, "%.2f", stats.payoffRatio)}x",
                    sub = "Avg W / Avg L",
                    valueColor = if (stats.payoffRatio >= 1.0) EmeraldUp else PortAmber,
                    modifier = Modifier.weight(1f)
                )
                SmallKpiTile(
                    label = "Expectancy",
                    value = fmtCompactMoney(expVal, displayCurrency, signed = true),
                    sub = "Per exit",
                    valueColor = if (expVal >= 0) EmeraldUp else CoralDown,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavySurfaceHigh)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                KeyValRow("Avg Winning Exit", "${fmtMoney(avgWin, displayCurrency, signed = true)} (held ${String.format(Locale.US, "%.0fd", stats.avgHoldDaysWin)})", EmeraldUp)
                KeyValRow("Avg Losing Exit", "${fmtMoney(-avgLoss, displayCurrency, signed = true)} (held ${String.format(Locale.US, "%.0fd", stats.avgHoldDaysLoss)})", CoralDown)
                if (stats.bestExitLabel.isNotBlank()) {
                    KeyValRow("Best Single Exit (${stats.bestExitLabel})", fmtMoney(bestVal, displayCurrency, signed = true), EmeraldUp)
                }
                if (stats.worstExitLabel.isNotBlank()) {
                    KeyValRow("Worst Single Exit (${stats.worstExitLabel})", fmtMoney(worstVal, displayCurrency, signed = true), CoralDown)
                }
            }
        }
    }
}

@Composable
private fun FrictionAuditCard(
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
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
                    Text("Fee, Tax & Interest Audit", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Brokerage, corp-action, FATCA & interest drag", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                PillBadge("${String.format(Locale.US, "%.1f%%", snap.frictionPctOfFunded)} Funded", CoralDown)
            }

            val totalAbsFriction = abs(snap.totalFrictionMyr).coerceAtLeast(1.0)
            val comps = listOf(
                Triple("Execution Fees", abs(snap.totalExecutionFeesMyr), CoralDown),
                Triple("Withholding Taxes", abs(snap.totalWithholdingTaxMyr), PortAmber),
                Triple("Corp Action / Portfolio Fees", abs(snap.totalAccountFeesMyr), PortPurple),
                Triple("Margin / Financing Interest", abs(snap.totalInterestExpenseMyr), ElectricBlue)
            ).filter { it.second > 0.01 }

            Row(modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(NavySurfaceHigh)) {
                comps.forEach { (_, amt, col) ->
                    Box(modifier = Modifier.weight((amt / totalAbsFriction).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(col))
                }
            }

            comps.forEach { (label, amtMyr, col) ->
                val pct = (amtMyr / totalAbsFriction) * 100.0
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(col))
                        Text(label, color = TextPrimary, fontSize = 11.sp)
                    }
                    Text(
                        text = "${fmtMoney(snap.convertFromMyr(amtMyr, displayCurrency), displayCurrency)} (${String.format(Locale.US, "%.0f%%", pct)})",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
            Text("EXECUTION COST BY MARKET (BPS)", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            val maxBps = snap.currencies.maxOfOrNull { it.effectiveFeeBps }?.coerceAtLeast(20.0) ?: 50.0
            snap.currencies.filter { it.grossTurnover > 0.0 }.sortedByDescending { it.effectiveFeeBps }.forEach { acc ->
                val frac = (acc.effectiveFeeBps / maxBps).toFloat().coerceIn(0.05f, 1f)
                val col = when {
                    acc.effectiveFeeBps >= 40.0 -> CoralDown
                    acc.effectiveFeeBps >= 25.0 -> PortAmber
                    else -> EmeraldUp
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(acc.currency, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp))
                    Box(modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(NavySurfaceHigh)) {
                        Box(modifier = Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(col))
                    }
                    Text("${String.format(Locale.US, "%.1f", acc.effectiveFeeBps)} bps", color = col, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(58.dp), textAlign = TextAlign.End)
                }
            }
        }
    }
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                Text("${insight.category.uppercase(Locale.US)} • ${insight.severity.label}", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
            }
            PillBadge(text = insight.metricBadge, color = accent)
        }
        Text(insight.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(insight.detail, color = TextSecondary, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun StrategyBucketRow(
    bucket: StrategyBucketSummary,
    snap: PortfolioSnapshot,
    displayCurrency: PortfolioDisplayCurrency
) {
    val barPct = if (bucket.navSharePct > 0.5) bucket.navSharePct else bucket.turnoverSharePct
    val frac = (barPct / 100.0).toFloat().coerceIn(0.03f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(NavySurfaceHigh)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(bucket.bucket, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = if (bucket.marketValueMyr > 10.0) "${String.format(Locale.US, "%.1f%%", bucket.navSharePct)} NAV" else "${String.format(Locale.US, "%.1f%%", bucket.turnoverSharePct)} vol",
                color = ElectricBlue,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(NavyBackground)) {
            Box(modifier = Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(ElectricBlue))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "${bucket.openCount} open / ${bucket.totalCount} total • MV ${fmtCompactMoney(snap.convertFromMyr(bucket.marketValueMyr, displayCurrency), displayCurrency)}",
                color = TextSecondary,
                fontSize = 10.sp
            )
            Text(
                text = "All-In ${fmtCompactMoney(snap.convertFromMyr(bucket.totalPnlMyr, displayCurrency), displayCurrency, signed = true)}",
                color = if (bucket.totalPnlMyr >= 0) EmeraldUp else CoralDown,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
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
            Text("Execution Behavior & Timing", color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallKpiTile("Avg / Month", String.format(Locale.US, "%.1f", cadence.avgMonthlyTrades), "Peak ${cadence.peakMonthTrades}", ElectricBlue, Modifier.weight(1f))
                SmallKpiTile("Avg Ticket", fmtCompactMoney(snap.convertFromMyr(cadence.avgTicketMyr, displayCurrency), displayCurrency), "Per fill", EmeraldUp, Modifier.weight(1f))
                SmallKpiTile("Lev ETF NAV", "${String.format(Locale.US, "%.0f%%", cadence.leveragedEtfNavSharePct)}", "${String.format(Locale.US, "%.0f%%", cadence.leveragedEtfTurnoverSharePct)} vol", if (cadence.leveragedEtfNavSharePct >= 30.0) PortAmber else PortTeal, Modifier.weight(1f))
            }

            val maxDow = cadence.dayOfWeekCounts.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
            Text("FILLS BY DAY OF WEEK", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.weight(1f)) {
                        Text(cnt.toString(), color = TextSecondary, fontSize = 9.sp)
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(modifier = Modifier.width(18.dp).height((36f * frac).dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(ElectricBlue))
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(day, color = TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            val totalSess = cadence.sessionCounts.sumOf { it.second }.coerceAtLeast(1)
            Text("EXECUTION SESSION (LEDGER TIME)", color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            cadence.sessionCounts.forEach { (sess, cnt) ->
                val pct = cnt.toDouble() / totalSess * 100.0
                val frac = (cnt.toFloat() / totalSess.toFloat()).coerceIn(0.02f, 1f)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sess, color = TextPrimary, fontSize = 10.sp, modifier = Modifier.width(108.dp), maxLines = 1)
                    Box(modifier = Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(4.dp)).background(NavySurfaceHigh)) {
                        Box(modifier = Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(PortTeal))
                    }
                    Text("$cnt (${String.format(Locale.US, "%.0f%%", pct)})", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.width(62.dp), textAlign = TextAlign.End)
                }
            }
        }
    }
}

// =============================================================================
// SECTION 5: DUAL-MODE TRADES (FIFO FILLS LOG + CASH LEDGER)
// =============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PortfolioTradesSection(
    snap: PortfolioSnapshot,
    subView: TradesSubView,
    fills: List<TradeFillRecord>,
    transactions: List<PortfolioTransaction>,
    search: String,
    selectedCurrency: String,
    availableCurrencies: List<String>,
    fillsSideFilter: FillsSideFilter,
    ledgerCategory: LedgerCategoryFilter,
    visibleCount: Int,
    onSelectSubView: (TradesSubView) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCurrency: (String) -> Unit,
    onSelectFillsSide: (FillsSideFilter) -> Unit,
    onSelectLedgerCategory: (LedgerCategoryFilter) -> Unit,
    onShowMore: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = NavySurface),
        border = BorderStroke(1.dp, SubtleBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TradesSubView.entries.forEachIndexed { idx, v ->
                    val cnt = if (v == TradesSubView.FILLS) snap.fillsCount else snap.transactions.size
                    SegmentedButton(
                        selected = subView == v,
                        onClick = { onSelectSubView(v) },
                        shape = SegmentedButtonDefaults.itemShape(idx, TradesSubView.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = ElectricBlue.copy(alpha = 0.22f),
                            activeContentColor = ElectricBlue,
                            inactiveContainerColor = NavySurfaceHigh,
                            inactiveContentColor = TextSecondary,
                            activeBorderColor = ElectricBlue,
                            inactiveBorderColor = SubtleBorder
                        )
                    ) {
                        Text("${v.label} ($cnt)", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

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

            if (subView == TradesSubView.FILLS) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(FillsSideFilter.entries) { f ->
                        CompactFilterPill(label = f.label, selected = fillsSideFilter == f, accent = PortTeal, onClick = { onSelectFillsSide(f) })
                    }
                }
                Text("Matching ${fills.size} of ${snap.fillsCount} fills (newest first)", color = TextSecondary, fontSize = 10.sp)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(LedgerCategoryFilter.entries) { cat ->
                        CompactFilterPill(label = cat.label, selected = ledgerCategory == cat, accent = PortTeal, onClick = { onSelectLedgerCategory(cat) })
                    }
                }
                Text("Matching ${transactions.size} of ${snap.transactions.size} cash rows (newest first)", color = TextSecondary, fontSize = 10.sp)
            }
        }
    }

    if (subView == TradesSubView.FILLS) {
        if (fills.isEmpty()) {
            EmptyFilterCard(
                if (snap.hasFillData) "No trade fills match your current filters."
                else "No Fills tab (Sheet1) synced yet. Open Sync Settings to configure your Fills tab."
            )
            return
        }
        fills.take(visibleCount).forEach { f ->
            val sideColor = when {
                f.isExpirationZero -> TextSecondary
                f.isShortSell -> PortAmber
                f.isBuy -> ElectricBlue
                else -> EmeraldUp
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
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(f.symbol, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            PillBadge(text = if (f.isExpirationZero) "EXPIRED" else f.side.uppercase(Locale.US), color = sideColor)
                            if (f.isOption) PillBadge("OPT", PortPurple)
                        }
                        Text(
                            text = "${fmtQty(f.quantity)} @ ${currencySymbol(f.currency)}${fmtPrice(f.price)} • ${f.market}",
                            color = TextPrimary.copy(alpha = 0.88f),
                            fontSize = 10.5.sp
                        )
                        Text(
                            text = f.fillTimeRaw,
                            color = TextSecondary,
                            fontSize = 9.5.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = fmtNativeMoney(f.amount, f.currency),
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (f.realizedPnlNative != null) {
                            val rCol = if (f.realizedPnlNative >= 0) EmeraldUp else CoralDown
                            val pctStr = f.realizedReturnPct?.let { " (${String.format(Locale.US, "%+.1f%%", it)})" }.orEmpty()
                            Text(
                                text = "${fmtNativeMoney(f.realizedPnlNative, f.currency, signed = true)}$pctStr",
                                color = rCol,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            f.holdingDays?.let { d ->
                                Text("Held ${String.format(Locale.US, "%.0fd", d)}", color = TextSecondary, fontSize = 9.sp)
                            }
                        }
                    }
                }
            }
        }
        if (fills.size > visibleCount) {
            OutlinedButton(onClick = onShowMore, border = BorderStroke(1.dp, SubtleBorder), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Load 50 More (${fills.size - visibleCount} remaining)", color = ElectricBlue, fontSize = 12.sp)
            }
        }
    } else {
        if (transactions.isEmpty()) {
            EmptyFilterCard("No cash ledger entries match your filters.")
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
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tx.symbol.ifBlank { tx.type }, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            PillBadge(text = shortTxType(tx.type), color = catColor)
                        }
                        if (tx.name.isNotBlank() && tx.symbol.isNotBlank()) {
                            Text(tx.name, color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${tx.creationTimeRaw} • ${tx.currency}", color = TextSecondary.copy(alpha = 0.85f), fontSize = 9.5.sp)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtNativeMoney(tx.amount, tx.currency, signed = true), color = if (tx.amount >= 0) EmeraldUp else CoralDown, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        tx.balance?.let { bal ->
                            Text("Bal ${currencySymbol(tx.currency)}${String.format(Locale.US, "%,.2f", bal)}", color = TextSecondary, fontSize = 9.5.sp)
                        }
                    }
                }
            }
        }
        if (transactions.size > visibleCount) {
            OutlinedButton(onClick = onShowMore, border = BorderStroke(1.dp, SubtleBorder), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Load 50 More (${transactions.size - visibleCount} remaining)", color = ElectricBlue, fontSize = 12.sp)
            }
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
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavySurfaceHigh).padding(horizontal = 10.dp, vertical = 6.dp),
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
            Paint().apply { color = android.graphics.Color.parseColor("#94A3B8"); textSize = labelPx; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        }
        Box(modifier = Modifier.fillMaxWidth().height(175.dp).clip(RoundedCornerShape(12.dp)).background(NavySurfaceHigh).padding(8.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val groupW = size.width / months.size.coerceAtLeast(1)
                val barW = (groupW * 0.34f).coerceAtLeast(4f)
                drawLine(SubtleBorder, Offset(0f, topPad + plotH), Offset(size.width, topPad + plotH), 1.dp.toPx())
                months.forEachIndexed { idx, m ->
                    val cx = groupW * idx + groupW * 0.5f
                    val incH = ((abs(incomes[idx]) / maxVal).toFloat() * plotH).coerceAtLeast(2f)
                    val dragH = ((drags[idx] / maxVal).toFloat() * plotH).coerceAtLeast(2f)
                    drawRoundRect(if (incomes[idx] >= 0) EmeraldUp else PortAmber, Offset(cx - barW - 1.5f, topPad + plotH - incH), Size(barW, incH), CornerRadius(3f, 3f))
                    drawRoundRect(CoralDown, Offset(cx + 1.5f, topPad + plotH - dragH), Size(barW, dragH), CornerRadius(3f, 3f))
                    if (months.size <= 8 || idx % 2 == 0 || idx == months.lastIndex) {
                        drawContext.canvas.nativeCanvas.drawText(m.yearMonth.takeLast(2), cx, size.height - 4.dp.toPx(), axisPaint)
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
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavySurfaceHigh).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("$titleLeft: ${valueFormatter(sum12)}", color = if (sum12 >= 0) EmeraldUp else CoralDown, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("Latest: ${valueFormatter(latest)}", color = TextPrimary, fontSize = 11.sp)
        }
        val labelPx = with(LocalDensity.current) { 8.5.sp.toPx() }
        val axisPaint = remember(labelPx) {
            Paint().apply { color = android.graphics.Color.parseColor("#94A3B8"); textSize = labelPx; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        }
        Box(modifier = Modifier.fillMaxWidth().height(175.dp).clip(RoundedCornerShape(12.dp)).background(NavySurfaceHigh).padding(8.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val zeroY = topPad + ((maxPos / span).toFloat() * plotH)
                val groupW = size.width / months.size.coerceAtLeast(1)
                val barW = (groupW * 0.56f).coerceAtLeast(6f)
                drawLine(TextSecondary.copy(alpha = 0.5f), Offset(0f, zeroY), Offset(size.width, zeroY), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f))
                months.forEachIndexed { idx, m ->
                    val v = vals[idx]
                    val cx = groupW * idx + groupW * 0.5f
                    val h = ((abs(v) / span).toFloat() * plotH).coerceAtLeast(2f)
                    val topY = if (v >= 0) zeroY - h else zeroY
                    drawRoundRect(if (v >= 0) EmeraldUp else CoralDown, Offset(cx - barW / 2f, topY), Size(barW, h), CornerRadius(4f, 4f))
                    if (months.size <= 8 || idx % 2 == 0 || idx == months.lastIndex) {
                        drawContext.canvas.nativeCanvas.drawText(m.yearMonth.takeLast(2), cx, size.height - 4.dp.toPx(), axisPaint)
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyCountBarChart(months: List<MonthlyPortfolioMetric>, avgLine: Double) {
    if (months.isEmpty()) return
    val maxCnt = max(months.maxOfOrNull { it.tradeCount } ?: 1, avgLine.toInt() + 1).coerceAtLeast(1)
    val latest = months.lastOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavySurfaceHigh).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Latest (${latest?.yearMonth.orEmpty()}): ${latest?.tradeCount ?: 0} fills", color = ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("Hist Avg: ${String.format(Locale.US, "%.1f", avgLine)}/mo", color = PortAmber, fontSize = 11.sp)
        }
        val labelPx = with(LocalDensity.current) { 8.5.sp.toPx() }
        val axisPaint = remember(labelPx) {
            Paint().apply { color = android.graphics.Color.parseColor("#94A3B8"); textSize = labelPx; isAntiAlias = true; textAlign = Paint.Align.CENTER }
        }
        Box(modifier = Modifier.fillMaxWidth().height(175.dp).clip(RoundedCornerShape(12.dp)).background(NavySurfaceHigh).padding(8.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val topPad = 10.dp.toPx()
                val bottomPad = 20.dp.toPx()
                val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val groupW = size.width / months.size.coerceAtLeast(1)
                val barW = (groupW * 0.56f).coerceAtLeast(6f)
                val avgY = topPad + plotH * (1f - (avgLine / maxCnt).toFloat().coerceIn(0f, 1f))
                drawLine(PortAmber.copy(alpha = 0.8f), Offset(0f, avgY), Offset(size.width, avgY), 1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f))
                months.forEachIndexed { idx, m ->
                    val cx = groupW * idx + groupW * 0.5f
                    val h = ((m.tradeCount.toFloat() / maxCnt.toFloat()) * plotH).coerceAtLeast(2f)
                    drawRoundRect(if (m.tradeCount > avgLine * 1.4) PortAmber else ElectricBlue, Offset(cx - barW / 2f, topPad + plotH - h), Size(barW, h), CornerRadius(4f, 4f))
                    if (months.size <= 8 || idx % 2 == 0 || idx == months.lastIndex) {
                        drawContext.canvas.nativeCanvas.drawText(m.yearMonth.takeLast(2), cx, size.height - 4.dp.toPx(), axisPaint)
                    }
                }
            }
        }
    }
}

@Composable
private fun WinRateArcGauge(winRatePct: Double, subtitle: String, modifier: Modifier = Modifier) {
    val accent = when {
        winRatePct >= 75.0 -> EmeraldUp
        winRatePct >= 55.0 -> PortAmber
        else -> CoralDown
    }
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(NavySurfaceHigh).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(92.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 9.dp.toPx()
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val topLeft = Offset(stroke / 2f, stroke / 2f)
                drawArc(SubtleBorder, 140f, 260f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                drawArc(accent, 140f, (260f * (winRatePct / 100.0).toFloat().coerceIn(0f, 1f)), false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${String.format(Locale.US, "%.1f", winRatePct)}%", color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("WIN RATE", color = TextSecondary, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(subtitle, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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
        Text("Viewing fictional sample data", color = PortAmber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text("Connect Sheet →", color = ElectricBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onConnectClick))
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
        Icon(if (isError) Icons.Rounded.Warning else Icons.Rounded.CheckCircle, contentDescription = null, tint = col, modifier = Modifier.size(14.dp))
        Text(text, color = TextPrimary, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun SmallKpiTile(label: String, value: String, sub: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(9.dp)).background(NavySurfaceHigh).padding(horizontal = 7.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = TextSecondary, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = TextSecondary, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CompactFilterPill(label: String, selected: Boolean, accent: Color = ElectricBlue, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else NavySurfaceHigh)
            .border(1.dp, if (selected) accent else SubtleBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(label, color = if (selected) accent else TextSecondary, fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun PillBadge(text: String, color: Color) {
    Box(modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(text, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun KeyValRow(label: String, value: String, valueColor: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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

private fun fmtQty(q: Double): String =
    if (abs(q - q.toLong().toDouble()) < 1e-4) String.format(Locale.US, "%,d", q.toLong())
    else String.format(Locale.US, "%,.2f", q)

private fun fmtPrice(p: Double): String = when {
    p >= 100.0 -> String.format(Locale.US, "%,.2f", p)
    p >= 1.0 -> String.format(Locale.US, "%.2f", p)
    else -> String.format(Locale.US, "%.3f", p)
}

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
