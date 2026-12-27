package com.seananalytics.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.FillsSideFilter
import com.seananalytics.app.data.HoldingPosition
import com.seananalytics.app.data.HoldingsSortMode
import com.seananalytics.app.data.HoldingsViewMode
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
import com.seananalytics.app.data.TradeFillRecord
import com.seananalytics.app.data.TradesSubView
import com.seananalytics.app.data.TransactionCategory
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
    val overviewChartMode: OverviewChartMode = OverviewChartMode.CUMULATIVE_PNL,
    // Holdings filters
    val holdingsViewMode: HoldingsViewMode = HoldingsViewMode.OPEN,
    val holdingsSearch: String = "",
    val holdingsCurrency: String = "All",
    val holdingsSort: HoldingsSortMode = HoldingsSortMode.MARKET_VALUE_DESC,
    val expandedHoldingKey: String? = null,
    // Options filters
    val optionsFilter: OptionsFilterMode = OptionsFilterMode.ALL,
    val optionsVisibleCount: Int = 25,
    // Trades (Fills + Cash Ledger) filters
    val tradesSubView: TradesSubView = TradesSubView.FILLS,
    val tradesSearch: String = "",
    val tradesCurrency: String = "All",
    val fillsSideFilter: FillsSideFilter = FillsSideFilter.ALL,
    val ledgerCategory: LedgerCategoryFilter = LedgerCategoryFilter.ALL,
    val tradesVisibleCount: Int = 50
) {
    val availableCurrencies: List<String>
        get() = listOf("All") + (snapshot?.currencies?.map { it.currency } ?: emptyList())

    val filteredHoldings: List<HoldingPosition>
        get() {
            val base = when (holdingsViewMode) {
                HoldingsViewMode.OPEN -> snapshot?.openHoldings ?: emptyList()
                HoldingsViewMode.ALL_CAMPAIGNS -> snapshot?.holdings ?: emptyList()
            }
            val q = holdingsSearch.trim().lowercase(Locale.US)
            val filtered = base.filter { h ->
                val ccyOk = holdingsCurrency == "All" || h.currency == holdingsCurrency
                val qOk = q.isEmpty() ||
                    h.underlying.lowercase(Locale.US).contains(q) ||
                    h.displayName.lowercase(Locale.US).contains(q) ||
                    h.strategyBucket.lowercase(Locale.US).contains(q)
                ccyOk && qOk
            }
            return when (holdingsSort) {
                HoldingsSortMode.MARKET_VALUE_DESC -> filtered.sortedByDescending { it.marketValueMyr }
                HoldingsSortMode.UNREALIZED_DESC -> filtered.sortedByDescending { it.unrealizedPnlMyr }
                HoldingsSortMode.UNREALIZED_ASC -> filtered.sortedBy { it.unrealizedPnlMyr }
                HoldingsSortMode.TOTAL_PNL_DESC -> filtered.sortedByDescending { it.totalPnlMyr }
                HoldingsSortMode.TOTAL_PNL_ASC -> filtered.sortedBy { it.totalPnlMyr }
                HoldingsSortMode.DAY_CHANGE_DESC -> filtered.sortedByDescending { it.dayChangePct }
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

    val filteredFills: List<TradeFillRecord>
        get() {
            val list = snapshot?.fills ?: return emptyList()
            val q = tradesSearch.trim().lowercase(Locale.US)
            return list.filter { f ->
                val ccyOk = tradesCurrency == "All" || f.currency == tradesCurrency
                val sideOk = when (fillsSideFilter) {
                    FillsSideFilter.ALL -> true
                    FillsSideFilter.BUY -> f.isBuy && !f.isOption
                    FillsSideFilter.SELL -> !f.isBuy && !f.isOption
                    FillsSideFilter.WIN_EXITS -> (f.realizedPnlNative ?: 0.0) > 0.0
                    FillsSideFilter.LOSS_EXITS -> f.realizedPnlNative != null && f.realizedPnlNative <= 0.0
                    FillsSideFilter.OPTIONS -> f.isOption
                }
                val qOk = q.isEmpty() ||
                    f.symbol.lowercase(Locale.US).contains(q) ||
                    f.underlying.lowercase(Locale.US).contains(q) ||
                    f.name.lowercase(Locale.US).contains(q) ||
                    f.dateIso.contains(q)
                ccyOk && sideOk && qOk
            }
        }

    val filteredLedger: List<PortfolioTransaction>
        get() {
            val list = snapshot?.transactions ?: return emptyList()
            val q = tradesSearch.trim().lowercase(Locale.US)
            return list.filter { tx ->
                val ccyOk = tradesCurrency == "All" || tx.currency == tradesCurrency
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

    val cumulativePnlChartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val snap = snapshot ?: return emptyList<String>() to emptyList()
            val months = snap.monthlyMetrics
            if (months.isEmpty()) return emptyList<String>() to emptyList()
            val dates = months.map { "${it.yearMonth}-01" }
            val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR

            var cumEq = 0.0
            var cumOptDiv = 0.0
            val eqList = ArrayList<Double>(months.size)
            val incList = ArrayList<Double>(months.size)
            val totalList = ArrayList<Double>(months.size)

            for (m in months) {
                cumEq += m.realizedEquityMyr
                cumOptDiv += m.optionsNetMyr + m.netDividendsMyr
                eqList.add(snap.convertFromMyr(cumEq, aggCcy))
                incList.add(snap.convertFromMyr(cumOptDiv, aggCcy))
                totalList.add(snap.convertFromMyr(m.cumulativeTotalRealizedMyr, aggCcy))
            }

            return dates to listOf(
                ChartLineSeries("total", "Net Realized", 2, totalList, totalList.lastOrNull(), true),
                ChartLineSeries("eq", "Equity FIFO", 0, eqList, eqList.lastOrNull(), true),
                ChartLineSeries("inc", "Opts + Divs", 1, incList, incList.lastOrNull(), true)
            )
        }

    val capitalFlowChartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val snap = snapshot ?: return emptyList<String>() to emptyList()
            val months = snap.monthlyMetrics
            if (months.isEmpty()) return emptyList<String>() to emptyList()
            val dates = months.map { "${it.yearMonth}-01" }
            val aggCcy = if (displayCurrency == PortfolioDisplayCurrency.USD) PortfolioDisplayCurrency.USD else PortfolioDisplayCurrency.MYR
            val funded = months.map { snap.convertFromMyr(it.cumulativeNetFundedMyr, aggCcy) }
            val cash = months.map { snap.convertFromMyr(it.endCashMyr, aggCcy) }
            return dates to listOf(
                ChartLineSeries("funded", "Net Funded", 0, funded, funded.lastOrNull(), true),
                ChartLineSeries("cash", "Cash Reserve", 2, cash, cash.lastOrNull(), true)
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
                    isDemoData = false,
                    tradesSubView = if (cached?.hasFillData == true) TradesSubView.FILLS else TradesSubView.CASH_LEDGER
                )
            }
            if (cfg.isConfigured && cfg.mode != PortfolioSyncMode.LOCAL_CSV) {
                syncNow(silentIfCached = cached != null)
            } else if (cached != null && cached.hasFillData) {
                // Silently refresh live Yahoo quotes for local CSV users too
                runCatching { repository.refreshLiveQuotesOnCachedData() }.getOrNull()?.let { updated ->
                    _uiState.update { it.copy(snapshot = updated) }
                }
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
                    val fillsNote = if (snap.hasFillData) " + ${snap.fillsCount} fills" else ""
                    val quotesNote = if (snap.quotesLiveCount > 0) " • ${snap.quotesLiveCount}/${snap.quotesTotalOpenCount} live quotes" else ""
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isSyncing = false,
                            errorMessage = null,
                            statusBanner = "Synced ${snap.deduplicatedTxCount} tx$fillsNote$quotesNote",
                            config = refreshedCfg,
                            snapshot = snap,
                            isDemoData = false,
                            showConnectDialog = false,
                            tradesSubView = if (snap.hasFillData) TradesSubView.FILLS else TradesSubView.CASH_LEDGER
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
                            } else msg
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
                    val fillsNote = if (snap.hasFillData) " + ${snap.fillsCount} fills" else ""
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isSyncing = false,
                            errorMessage = null,
                            statusBanner = "Imported ${snap.deduplicatedTxCount} tx$fillsNote",
                            config = refreshedCfg,
                            snapshot = snap,
                            isDemoData = false,
                            showConnectDialog = false,
                            tradesSubView = if (snap.hasFillData) TradesSubView.FILLS else TradesSubView.CASH_LEDGER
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
                    errorMessage = null,
                    tradesSubView = TradesSubView.FILLS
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
            val updatedCfg = if (preferredMode != null) state.config.copy(mode = preferredMode) else state.config
            state.copy(showConnectDialog = true, config = updatedCfg, errorMessage = null)
        }
    }

    fun dismissConnectDialog() = _uiState.update { it.copy(showConnectDialog = false) }
    fun selectSubTab(tab: PortfolioSectionTab) = _uiState.update { it.copy(activeSubTab = tab) }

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

    fun selectDisplayCurrency(currency: PortfolioDisplayCurrency) = _uiState.update { it.copy(displayCurrency = currency) }
    fun selectOverviewChartMode(mode: OverviewChartMode) = _uiState.update { it.copy(overviewChartMode = mode) }

    fun selectHoldingsViewMode(mode: HoldingsViewMode) = _uiState.update { state ->
        val nextSort = if (mode == HoldingsViewMode.ALL_CAMPAIGNS && state.holdingsSort == HoldingsSortMode.MARKET_VALUE_DESC) {
            HoldingsSortMode.TOTAL_PNL_DESC
        } else if (mode == HoldingsViewMode.OPEN && state.holdingsSort == HoldingsSortMode.TOTAL_PNL_DESC) {
            HoldingsSortMode.MARKET_VALUE_DESC
        } else state.holdingsSort
        state.copy(holdingsViewMode = mode, holdingsSort = nextSort)
    }

    fun updateHoldingsSearch(q: String) = _uiState.update { it.copy(holdingsSearch = q) }
    fun selectHoldingsCurrency(ccy: String) = _uiState.update { it.copy(holdingsCurrency = ccy) }
    fun selectHoldingsSort(sort: HoldingsSortMode) = _uiState.update { it.copy(holdingsSort = sort) }
    fun toggleHoldingExpanded(key: String) = _uiState.update { s ->
        s.copy(expandedHoldingKey = if (s.expandedHoldingKey == key) null else key)
    }

    fun selectOptionsFilter(filter: OptionsFilterMode) = _uiState.update { it.copy(optionsFilter = filter, optionsVisibleCount = 25) }
    fun showMoreOptions() = _uiState.update { it.copy(optionsVisibleCount = it.optionsVisibleCount + 30) }

    fun selectTradesSubView(view: TradesSubView) = _uiState.update { it.copy(tradesSubView = view, tradesVisibleCount = 50) }
    fun updateTradesSearch(q: String) = _uiState.update { it.copy(tradesSearch = q, tradesVisibleCount = 50) }
    fun selectTradesCurrency(ccy: String) = _uiState.update { it.copy(tradesCurrency = ccy, tradesVisibleCount = 50) }
    fun selectFillsSideFilter(f: FillsSideFilter) = _uiState.update { it.copy(fillsSideFilter = f, tradesVisibleCount = 50) }
    fun selectLedgerCategory(c: LedgerCategoryFilter) = _uiState.update { it.copy(ledgerCategory = c, tradesVisibleCount = 50) }
    fun showMoreTrades() = _uiState.update { it.copy(tradesVisibleCount = it.tradesVisibleCount + 50) }
}
