package com.seananalytics.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.CampaignStatus
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.HoldingsSortMode
import com.seananalytics.app.data.HoldingsStatusFilter
import com.seananalytics.app.data.LedgerCategoryFilter
import com.seananalytics.app.data.OptionContractSummary
import com.seananalytics.app.data.OptionsFilterMode
import com.seananalytics.app.data.OverviewChartMode
import com.seananalytics.app.data.PortfolioDisplayCurrency
import com.seananalytics.app.data.PortfolioRepository
import com.seananalytics.app.data.PortfolioSectionTab
import com.seananalytics.app.data.PortfolioSnapshot
import com.seananalytics.app.data.PortfolioSyncConfig
import com.seananalytics.app.data.PortfolioSyncMode
import com.seananalytics.app.data.PortfolioTransaction
import com.seananalytics.app.data.TransactionCategory
import com.seananalytics.app.data.UnderlyingSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class PortfolioUiState(
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val errorMessage: String? = null,
    val statusBanner: String? = null,
    val config: PortfolioSyncConfig = PortfolioSyncConfig(),
    val snapshot: PortfolioSnapshot? = null,
    val isDemoData: Boolean = false,
    val showConnectDialog: Boolean = false,
    val activeSubTab: PortfolioSectionTab = PortfolioSectionTab.OVERVIEW,
    val displayCurrency: PortfolioDisplayCurrency = PortfolioDisplayCurrency.MYR,
    val overviewChartMode: OverviewChartMode = OverviewChartMode.CAPITAL_FLOW,
    val holdingsSearch: String = "",
    val holdingsCurrency: String = "All",
    val holdingsStatus: HoldingsStatusFilter = HoldingsStatusFilter.ALL,
    val holdingsSort: HoldingsSortMode = HoldingsSortMode.DEPLOYED_DESC,
    val expandedUnderlyingKey: String? = null,
    val optionsFilter: OptionsFilterMode = OptionsFilterMode.ALL,
    val optionsVisibleCount: Int = 25,
    val ledgerSearch: String = "",
    val ledgerCurrency: String = "All",
    val ledgerCategory: LedgerCategoryFilter = LedgerCategoryFilter.ALL,
    val ledgerVisibleCount: Int = 50
) {
    val availableCurrencies: List<String>
        get() = listOf("All") + (snapshot?.currencies?.map { it.currency } ?: emptyList())

    val filteredUnderlyings: List<UnderlyingSummary>
        get() {
            val list = snapshot?.underlyings ?: return emptyList()
            val q = holdingsSearch.trim().lowercase(Locale.US)
            val filtered = list.filter { u ->
                val ccyOk = holdingsCurrency == "All" || u.currency == holdingsCurrency
                val statusOk = when (holdingsStatus) {
                    HoldingsStatusFilter.ALL -> true
                    HoldingsStatusFilter.ACTIVE_OPTIONS -> u.status == CampaignStatus.ACTIVE_OPTIONS
                    HoldingsStatusFilter.DEPLOYED -> u.status == CampaignStatus.DEPLOYED || u.status == CampaignStatus.ACTIVE_OPTIONS
                    HoldingsStatusFilter.CLOSED -> u.status == CampaignStatus.CLOSED_OR_PROFIT || u.status == CampaignStatus.OPTIONS_ONLY
                }
                val qOk = q.isEmpty() ||
                    u.underlying.lowercase(Locale.US).contains(q) ||
                    u.displayName.lowercase(Locale.US).contains(q) ||
                    u.strategyBucket.lowercase(Locale.US).contains(q)
                ccyOk && statusOk && qOk
            }
            return when (holdingsSort) {
                HoldingsSortMode.DEPLOYED_DESC -> filtered.sortedByDescending { it.deployedCapitalMyr }
                HoldingsSortMode.TURNOVER_DESC -> filtered.sortedByDescending { it.grossTurnoverMyr }
                HoldingsSortMode.NET_CF_DESC -> filtered.sortedByDescending { it.netCashflowMyr }
                HoldingsSortMode.NET_CF_ASC -> filtered.sortedBy { it.netCashflowMyr }
                HoldingsSortMode.INCOME_DESC -> filtered.sortedByDescending { it.totalIncomeMyr }
                HoldingsSortMode.FEES_DESC -> filtered.sortedBy { it.totalFeesMyr } // fees are negative
                HoldingsSortMode.RECENT_DESC -> filtered.sortedByDescending { it.lastDate }
            }
        }

    val filteredOptions: List<OptionContractSummary>
        get() {
            val list = snapshot?.optionsDesk?.allContracts ?: return emptyList()
            return when (optionsFilter) {
                OptionsFilterMode.ALL -> list
                OptionsFilterMode.OPEN -> list.filter { it.isOpen }
                OptionsFilterMode.CALLS -> list.filter { it.isCall }
                OptionsFilterMode.PUTS -> list.filter { !it.isCall }
                OptionsFilterMode.WINS -> list.filter { !it.isOpen && it.netPnl > 0.0 }
                OptionsFilterMode.LOSSES -> list.filter { !it.isOpen && it.netPnl <= 0.0 }
                OptionsFilterMode.ASSIGNED -> list.filter { it.assigned }
            }
        }

    val filteredLedger: List<PortfolioTransaction>
        get() {
            val list = snapshot?.transactions ?: return emptyList()
            val q = ledgerSearch.trim().lowercase(Locale.US)
            return list.filter { tx ->
                val ccyOk = ledgerCurrency == "All" || tx.currency == ledgerCurrency
                val catOk = when (ledgerCategory) {
                    LedgerCategoryFilter.ALL -> true
                    LedgerCategoryFilter.TRADES -> tx.category == TransactionCategory.EQUITY_BUY ||
                        tx.category == TransactionCategory.EQUITY_SELL ||
                        tx.category == TransactionCategory.ASSIGNMENT_BUY ||
                        tx.category == TransactionCategory.ASSIGNMENT_SELL
                    LedgerCategoryFilter.OPTIONS -> tx.category == TransactionCategory.OPTION_BUY ||
                        tx.category == TransactionCategory.OPTION_SELL ||
                        tx.optionInfo != null
                    LedgerCategoryFilter.DIVIDENDS -> tx.category == TransactionCategory.DIVIDEND_INCOME ||
                        tx.category == TransactionCategory.OTHER_INCOME
                    LedgerCategoryFilter.CASHFLOW -> tx.category == TransactionCategory.DEPOSIT ||
                        tx.category == TransactionCategory.WITHDRAWAL ||
                        tx.category == TransactionCategory.FX_EXCHANGE ||
                        tx.category == TransactionCategory.INTERNAL_TRANSFER
                    LedgerCategoryFilter.FEES -> tx.isFeeOrDrag
                }
                val qOk = q.isEmpty() ||
                    tx.symbol.lowercase(Locale.US).contains(q) ||
                    tx.underlying.lowercase(Locale.US).contains(q) ||
                    tx.name.lowercase(Locale.US).contains(q) ||
                    tx.type.lowercase(Locale.US).contains(q) ||
                    tx.dateIso.contains(q)
                ccyOk && catOk && qOk
            }
        }

    val capitalFlowChartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val snap = snapshot ?: return emptyList<String>() to emptyList()
            val months = snap.monthlyMetrics
            if (months.isEmpty()) return emptyList<String>() to emptyList()
            val dates = months.map { "${it.yearMonth}-01" }
            val funded = months.map { snap.convertFromMyr(it.cumulativeNetFundedMyr, displayCurrency) }
            val deployed = months.map { snap.convertFromMyr(it.estimatedDeployedMyr, displayCurrency) }
            val cash = months.map { snap.convertFromMyr(it.endCashMyr, displayCurrency) }
            return dates to listOf(
                ChartLineSeries(
                    id = "funded",
                    label = "Net Funded",
                    colorIndex = 0, // ElectricBlue
                    values = funded,
                    latestValue = funded.lastOrNull(),
                    isVisible = true
                ),
                ChartLineSeries(
                    id = "deployed",
                    label = "Est. Deployed",
                    colorIndex = 1, // Amber
                    values = deployed,
                    latestValue = deployed.lastOrNull(),
                    isVisible = true
                ),
                ChartLineSeries(
                    id = "cash",
                    label = "Cash Reserve",
                    colorIndex = 2, // Emerald
                    values = cash,
                    latestValue = cash.lastOrNull(),
                    isVisible = true
                )
            )
        }
}

class PortfolioViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PortfolioRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(PortfolioUiState())
    val uiState: StateFlow<PortfolioUiState> = _uiState.asStateFlow()

    init {
        initialize()
    }

    private fun initialize() {
        viewModelScope.launch {
            val cfg = repository.loadConfig()
            val cached = repository.loadCachedSnapshot()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    config = cfg,
                    snapshot = cached,
                    isDemoData = false
                )
            }
            // Auto-refresh silently in the background when a remote source is already configured
            if (cfg.isConfigured && cfg.mode != PortfolioSyncMode.LOCAL_CSV) {
                syncNow(silentIfCached = cached != null)
            }
        }
    }

    fun syncNow(configOverride: PortfolioSyncConfig? = null, silentIfCached: Boolean = false) {
        viewModelScope.launch {
            val currentCfg = configOverride ?: _uiState.value.config
            if (!currentCfg.isConfigured && currentCfg.mode != PortfolioSyncMode.LOCAL_CSV) {
                _uiState.update { it.copy(showConnectDialog = true, errorMessage = null) }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isSyncing = true,
                    errorMessage = if (silentIfCached) it.errorMessage else null,
                    statusBanner = null
                )
            }
            repository.syncFromConfiguredSource(configOverride)
                .onSuccess { snap ->
                    val refreshedCfg = repository.loadConfig()
                    val dupNote = if (snap.duplicatesRemoved > 0) {
                        " (${snap.duplicatesRemoved} overlap duplicates skipped)"
                    } else ""
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isSyncing = false,
                            errorMessage = null,
                            statusBanner = "Synced ${snap.deduplicatedRowCount} rows$dupNote",
                            config = refreshedCfg,
                            snapshot = snap,
                            isDemoData = false,
                            showConnectDialog = false
                        )
                    }
                }
                .onFailure { err ->
                    val refreshedCfg = repository.loadConfig()
                    val msg = err.message ?: "Unable to sync portfolio spreadsheet."
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            isSyncing = false,
                            config = refreshedCfg,
                            errorMessage = if (silentIfCached && state.snapshot != null) {
                                "Offline cache shown (sync failed: $msg)"
                            } else {
                                msg
                            }
                        )
                    }
                }
        }
    }

    fun importCsvUri(uri: Uri, displayName: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, errorMessage = null, statusBanner = null) }
            repository.importLocalCsvUri(uri, displayName)
                .onSuccess { snap ->
                    val refreshedCfg = repository.loadConfig()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isSyncing = false,
                            errorMessage = null,
                            statusBanner = "Imported ${snap.deduplicatedRowCount} transactions",
                            config = refreshedCfg,
                            snapshot = snap,
                            isDemoData = false,
                            showConnectDialog = false
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isSyncing = false,
                            errorMessage = err.message ?: "Unable to parse selected CSV file."
                        )
                    }
                }
        }
    }

    fun loadDemoPreview() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val demo = repository.loadDemoSnapshot()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    snapshot = demo,
                    isDemoData = true,
                    statusBanner = null,
                    errorMessage = null
                )
            }
        }
    }

    fun clearLocalData() {
        viewModelScope.launch {
            repository.clearAllLocalData()
            _uiState.update {
                PortfolioUiState(
                    isLoading = false,
                    config = PortfolioSyncConfig(),
                    snapshot = null,
                    isDemoData = false,
                    showConnectDialog = false,
                    statusBanner = "Local portfolio cache and credentials cleared."
                )
            }
        }
    }

    fun openConnectDialog(preferredMode: PortfolioSyncMode? = null) {
        _uiState.update { state ->
            val updatedCfg = if (preferredMode != null) {
                state.config.copy(mode = preferredMode)
            } else {
                state.config
            }
            state.copy(showConnectDialog = true, config = updatedCfg, errorMessage = null)
        }
    }

    fun dismissConnectDialog() {
        _uiState.update { it.copy(showConnectDialog = false) }
    }

    fun selectSubTab(tab: PortfolioSectionTab) {
        _uiState.update { it.copy(activeSubTab = tab) }
    }

    fun cycleDisplayCurrency() {
        _uiState.update { state ->
            val next = when (state.displayCurrency) {
                PortfolioDisplayCurrency.MYR -> PortfolioDisplayCurrency.USD
                PortfolioDisplayCurrency.USD -> PortfolioDisplayCurrency.NATIVE
                PortfolioDisplayCurrency.NATIVE -> PortfolioDisplayCurrency.MYR
            }
            state.copy(displayCurrency = next)
        }
    }

    fun selectDisplayCurrency(currency: PortfolioDisplayCurrency) {
        _uiState.update { it.copy(displayCurrency = currency) }
    }

    fun selectOverviewChartMode(mode: OverviewChartMode) {
        _uiState.update { it.copy(overviewChartMode = mode) }
    }

    fun updateHoldingsSearch(query: String) {
        _uiState.update { it.copy(holdingsSearch = query) }
    }

    fun selectHoldingsCurrency(ccy: String) {
        _uiState.update { it.copy(holdingsCurrency = ccy) }
    }

    fun selectHoldingsStatus(status: HoldingsStatusFilter) {
        _uiState.update { it.copy(holdingsStatus = status) }
    }

    fun selectHoldingsSort(sort: HoldingsSortMode) {
        _uiState.update { it.copy(holdingsSort = sort) }
    }

    fun toggleUnderlyingExpanded(key: String) {
        _uiState.update { state ->
            state.copy(expandedUnderlyingKey = if (state.expandedUnderlyingKey == key) null else key)
        }
    }

    fun selectOptionsFilter(filter: OptionsFilterMode) {
        _uiState.update { it.copy(optionsFilter = filter, optionsVisibleCount = 25) }
    }

    fun showMoreOptions() {
        _uiState.update { it.copy(optionsVisibleCount = it.optionsVisibleCount + 30) }
    }

    fun updateLedgerSearch(query: String) {
        _uiState.update { it.copy(ledgerSearch = query, ledgerVisibleCount = 50) }
    }

    fun selectLedgerCurrency(ccy: String) {
        _uiState.update { it.copy(ledgerCurrency = ccy, ledgerVisibleCount = 50) }
    }

    fun selectLedgerCategory(category: LedgerCategoryFilter) {
        _uiState.update { it.copy(ledgerCategory = category, ledgerVisibleCount = 50) }
    }

    fun showMoreLedger() {
        _uiState.update { it.copy(ledgerVisibleCount = it.ledgerVisibleCount + 50) }
    }
}
