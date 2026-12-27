package com.seananalytics.app.data

import java.time.LocalDate
import java.time.LocalDateTime

enum class PortfolioDisplayCurrency(val code: String, val symbol: String, val label: String) {
    MYR("MYR", "RM", "MYR"),
    USD("USD", "$", "USD"),
    NATIVE("NATIVE", "", "Native")
}

enum class PortfolioSectionTab(val label: String) {
    OVERVIEW("Overview"),
    HOLDINGS("Holdings"),
    OPTIONS("Options"),
    INSIGHTS("Insights"),
    TRADES("Trades")
}

enum class PortfolioSyncMode(val key: String, val label: String) {
    APPS_SCRIPT("apps_script", "Apps Script"),
    DIRECT_SHEET_CSV("direct_csv", "Sheet Link"),
    LOCAL_CSV("local_csv", "CSV File");

    companion object {
        fun fromKey(key: String?): PortfolioSyncMode =
            entries.firstOrNull { it.key == key } ?: APPS_SCRIPT
    }
}

enum class OverviewChartMode(val label: String) {
    CUMULATIVE_PNL("Cum. P&L"),
    CAPITAL_FLOW("Capital Flow"),
    INCOME_VS_FEES("Income vs Drag"),
    OPTIONS_MONTHLY("Options P&L"),
    TRADE_CADENCE("Trade Count")
}

enum class HoldingsViewMode(val label: String) {
    OPEN("Open Positions"),
    ALL_CAMPAIGNS("All & Closed")
}

enum class HoldingsSortMode(val label: String) {
    MARKET_VALUE_DESC("Market Value"),
    UNREALIZED_DESC("Best Unrl"),
    UNREALIZED_ASC("Worst Unrl"),
    TOTAL_PNL_DESC("Best Total P&L"),
    TOTAL_PNL_ASC("Worst Total P&L"),
    DAY_CHANGE_DESC("Top 1D"),
    RECENT_DESC("Most Recent")
}

enum class OptionsFilterMode(val label: String) {
    ALL("All"),
    OPEN("Open"),
    CALLS("Calls"),
    PUTS("Puts"),
    WINS("Wins"),
    LOSSES("Losses"),
    ASSIGNED("Assigned")
}

enum class TradesSubView(val label: String) {
    FILLS("Trade Fills"),
    CASH_LEDGER("Cash Ledger")
}

enum class LedgerCategoryFilter(val label: String) {
    ALL("All"),
    TRADES("Trades"),
    OPTIONS("Options"),
    DIVIDENDS("Income"),
    CASHFLOW("Deposits/FX"),
    FEES("Fees/Tax")
}

enum class FillsSideFilter(val label: String) {
    ALL("All"),
    BUY("Buys"),
    SELL("Sells"),
    WIN_EXITS("Win Exits"),
    LOSS_EXITS("Loss Exits"),
    OPTIONS("Options")
}

enum class TransactionCategory {
    EQUITY_BUY,
    EQUITY_SELL,
    ASSIGNMENT_BUY,
    ASSIGNMENT_SELL,
    OPTION_BUY,
    OPTION_SELL,
    EXECUTION_FEE,
    ACCOUNT_FEE,
    DIVIDEND_INCOME,
    WITHHOLDING_TAX,
    INTEREST_EXPENSE,
    DEPOSIT,
    WITHDRAWAL,
    FX_EXCHANGE,
    INTERNAL_TRANSFER,
    OTHER_INCOME
}

enum class InsightSeverity(val label: String) {
    POSITIVE("EDGE"),
    WATCH("WATCH"),
    ALERT("ALERT"),
    INFO("INSIGHT")
}

data class PortfolioSyncConfig(
    val mode: PortfolioSyncMode = PortfolioSyncMode.APPS_SCRIPT,
    val appsScriptUrl: String = "",
    val appsScriptToken: String = "",
    val spreadsheetInput: String = "",
    val sheetName: String = "",
    val fillsSheetName: String = "Sheet1",
    val directCsvUrl: String = "",
    val directFillsCsvUrl: String = "",
    val lastSyncedAt: String = "",
    val lastSyncSource: String = ""
) {
    val isConfigured: Boolean
        get() = when (mode) {
            PortfolioSyncMode.APPS_SCRIPT ->
                appsScriptUrl.isNotBlank() && appsScriptToken.isNotBlank() && spreadsheetInput.isNotBlank()
            PortfolioSyncMode.DIRECT_SHEET_CSV ->
                directCsvUrl.isNotBlank()
            PortfolioSyncMode.LOCAL_CSV ->
                lastSyncSource.isNotBlank()
        }
}

data class LiveQuote(
    val yahooTicker: String,
    val price: Double,
    val previousClose: Double?,
    val currency: String,
    val fetchedAt: String
) {
    val dayChangeAbs: Double get() = if (previousClose != null && previousClose > 0.0) price - previousClose else 0.0
    val dayChangePct: Double get() = if (previousClose != null && previousClose > 0.0) ((price - previousClose) / previousClose) * 100.0 else 0.0
}

data class ParsedOptionInfo(
    val rawSymbol: String,
    val underlying: String,
    val expiryDate: LocalDate,
    val isCall: Boolean,
    val strike: Double
) {
    val typeCode: String get() = if (isCall) "C" else "P"
    val contractNotional: Double get() = strike * 100.0
}

data class PortfolioTransaction(
    val id: Int,
    val type: String,
    val category: TransactionCategory,
    val symbol: String,
    val underlying: String,
    val name: String,
    val amount: Double,
    val balance: Double?,
    val currency: String,
    val creationTimeRaw: String,
    val timestamp: LocalDateTime,
    val dateIso: String,
    val yearMonth: String,
    val optionInfo: ParsedOptionInfo?
) {
    val isExecution: Boolean
        get() = category == TransactionCategory.EQUITY_BUY ||
            category == TransactionCategory.EQUITY_SELL ||
            category == TransactionCategory.ASSIGNMENT_BUY ||
            category == TransactionCategory.ASSIGNMENT_SELL ||
            category == TransactionCategory.OPTION_BUY ||
            category == TransactionCategory.OPTION_SELL

    val isFeeOrDrag: Boolean
        get() = category == TransactionCategory.EXECUTION_FEE ||
            category == TransactionCategory.ACCOUNT_FEE ||
            category == TransactionCategory.WITHHOLDING_TAX ||
            category == TransactionCategory.INTEREST_EXPENSE
}

data class TradeFillRecord(
    val id: Int,
    val symbol: String,
    val underlying: String,
    val name: String,
    val side: String,
    val isBuy: Boolean,
    val isShortSell: Boolean,
    val isOption: Boolean,
    val isExpirationZero: Boolean,
    val quantity: Double,
    val price: Double,
    val amount: Double,
    val fillTimeRaw: String,
    val timestamp: LocalDateTime,
    val dateIso: String,
    val yearMonth: String,
    val market: String,
    val currency: String,
    val optionInfo: ParsedOptionInfo?,
    // Populated by FIFO matcher on non-option Sell fills:
    val realizedPnlNative: Double? = null,
    val realizedReturnPct: Double? = null,
    val holdingDays: Double? = null
)

data class CurrencyAccountSummary(
    val currency: String,
    val marketLabel: String,
    val fxToMyr: Double,
    val cashBalance: Double,
    val cashBalanceMyr: Double,
    val holdingsMarketValueNative: Double,
    val holdingsMarketValueMyr: Double,
    val holdingsCostBasisNative: Double,
    val unrealizedPnlNative: Double,
    val unrealizedPnlMyr: Double,
    val realizedPnlNative: Double,
    val realizedPnlMyr: Double,
    val openPositionCount: Int,
    val deposits: Double,
    val withdrawals: Double,
    val fxNetInflow: Double,
    val optionsNet: Double,
    val grossDividends: Double,
    val withholdingTax: Double,
    val executionFees: Double,
    val accountFees: Double,
    val interestExpense: Double,
    val grossTurnover: Double,
    val tradeCount: Int,
    val effectiveFeeBps: Double
) {
    val netDividends: Double get() = grossDividends + withholdingTax
    val totalValueMyr: Double get() = cashBalanceMyr + holdingsMarketValueMyr
}

data class HoldingPosition(
    val key: String,
    val currency: String,
    val market: String,
    val underlying: String,
    val yahooTicker: String,
    val displayName: String,
    val strategyBucket: String,
    val fxToMyr: Double,
    val isOpen: Boolean,
    val quantity: Double,
    val avgCostNative: Double,
    val costBasisNative: Double,
    val currentPriceNative: Double,
    val isLiveQuote: Boolean,
    val dayChangePct: Double,
    val dayPnlNative: Double,
    val marketValueNative: Double,
    val unrealizedPnlNative: Double,
    val unrealizedPnlPct: Double,
    val realizedPnlNative: Double,
    val optionsNetNative: Double,
    val netDividendsNative: Double,
    val totalFeesNative: Double,
    val totalPnlNative: Double,
    val weightPctOfNav: Double,
    val buyCount: Int,
    val sellCount: Int,
    val winExits: Int,
    val lossExits: Int,
    val avgHoldDays: Double?,
    val activeOptionCount: Int,
    val splitNotes: List<String>,
    val grossTurnoverNative: Double,
    val firstDate: String,
    val lastDate: String,
    val recentFills: List<TradeFillRecord>
) {
    val marketValueMyr: Double get() = marketValueNative * fxToMyr
    val costBasisMyr: Double get() = costBasisNative * fxToMyr
    val unrealizedPnlMyr: Double get() = unrealizedPnlNative * fxToMyr
    val realizedPnlMyr: Double get() = realizedPnlNative * fxToMyr
    val dayPnlMyr: Double get() = dayPnlNative * fxToMyr
    val optionsNetMyr: Double get() = optionsNetNative * fxToMyr
    val netDividendsMyr: Double get() = netDividendsNative * fxToMyr
    val totalFeesMyr: Double get() = totalFeesNative * fxToMyr
    val totalPnlMyr: Double get() = totalPnlNative * fxToMyr
    val grossTurnoverMyr: Double get() = grossTurnoverNative * fxToMyr
    val totalTradeCount: Int get() = buyCount + sellCount
}

data class OptionContractSummary(
    val symbol: String,
    val underlying: String,
    val name: String,
    val expiryDate: LocalDate,
    val expiryIso: String,
    val isCall: Boolean,
    val strike: Double,
    val sellCount: Int,
    val buyCount: Int,
    val grossSold: Double,
    val grossBought: Double,
    val fees: Double,
    val netPnl: Double,
    val assigned: Boolean,
    val isShort: Boolean,
    val isOpen: Boolean,
    val daysToExpiry: Long,
    val notionalExposure: Double,
    val lastTradeDate: String,
    // Live market enrichment:
    val underlyingSpotPrice: Double? = null,
    val distancePctFromStrike: Double? = null, // positive = OTM cushion, negative = ITM danger
    val isItm: Boolean = false,
    val underlyingSharesHeld: Double = 0.0
) {
    val isCoveredCall: Boolean get() = isCall && isShort && underlyingSharesHeld >= 99.5
}

data class OptionUnderlyingScore(
    val underlying: String,
    val totalContracts: Int,
    val openContracts: Int,
    val closedWins: Int,
    val closedLosses: Int,
    val assignedCount: Int,
    val callsNetPnl: Double,
    val putsNetPnl: Double,
    val totalNetPnl: Double,
    val totalFees: Double
) {
    val closedCount: Int get() = closedWins + closedLosses
    val winRatePct: Double get() = if (closedCount > 0) (closedWins.toDouble() / closedCount) * 100.0 else 0.0
}

data class OptionsDeskSummary(
    val totalContracts: Int,
    val openContractsCount: Int,
    val closedContractsCount: Int,
    val closedWins: Int,
    val closedLosses: Int,
    val winRatePct: Double,
    val assignedCount: Int,
    val grossPremiumSoldUsd: Double,
    val grossBoughtBackUsd: Double,
    val optionFeesUsd: Double,
    val netOptionPnlUsd: Double,
    val callsNetPnlUsd: Double,
    val putsNetPnlUsd: Double,
    val activePutCollateralUsd: Double,
    val activeCallNotionalUsd: Double,
    val openItmCount: Int,
    val openContracts: List<OptionContractSummary>,
    val allContracts: List<OptionContractSummary>,
    val byUnderlying: List<OptionUnderlyingScore>
)

data class TradePerformanceStats(
    val hasFillData: Boolean,
    val totalClosedExits: Int,
    val winningExits: Int,
    val losingExits: Int,
    val winRatePct: Double,
    val profitFactor: Double,
    val payoffRatio: Double,
    val expectancyMyr: Double,
    val avgWinMyr: Double,
    val avgLossMyr: Double,
    val avgHoldDaysAll: Double,
    val avgHoldDaysWin: Double,
    val avgHoldDaysLoss: Double,
    val bestExitLabel: String,
    val bestExitPnlMyr: Double,
    val worstExitLabel: String,
    val worstExitPnlMyr: Double,
    val splitsDetectedCount: Int
)

data class MonthlyPortfolioMetric(
    val yearMonth: String,
    val tradeCount: Int,
    val depositsMyr: Double,
    val withdrawalsMyr: Double,
    val cumulativeNetFundedMyr: Double,
    val endCashMyr: Double,
    val realizedEquityMyr: Double,
    val cumulativeTotalRealizedMyr: Double,
    val optionsNetUsd: Double,
    val optionsNetMyr: Double,
    val netDividendsMyr: Double,
    val totalFrictionMyr: Double,
    val grossTurnoverMyr: Double
)

data class StrategyBucketSummary(
    val bucket: String,
    val openCount: Int,
    val totalCount: Int,
    val tradeCount: Int,
    val marketValueMyr: Double,
    val navSharePct: Double,
    val unrealizedPnlMyr: Double,
    val totalPnlMyr: Double,
    val turnoverMyr: Double,
    val turnoverSharePct: Double
)

data class TradingCadenceSummary(
    val dayOfWeekCounts: List<Pair<String, Int>>,
    val sessionCounts: List<Pair<String, Int>>,
    val avgMonthlyTrades: Double,
    val latestMonthTrades: Int,
    val latestMonthLabel: String,
    val peakMonthTrades: Int,
    val peakMonthLabel: String,
    val avgTicketMyr: Double,
    val leveragedEtfTurnoverSharePct: Double,
    val leveragedEtfNavSharePct: Double
)

data class PortfolioInsight(
    val id: String,
    val category: String,
    val severity: InsightSeverity,
    val title: String,
    val metricBadge: String,
    val detail: String
)

data class PortfolioSnapshot(
    val sourceLabel: String,
    val syncedAt: String,
    val hasFillData: Boolean,
    val quotesLiveCount: Int,
    val quotesTotalOpenCount: Int,
    val quotesAsOf: String,
    val rawTxCount: Int,
    val deduplicatedTxCount: Int,
    val duplicatesRemoved: Int,
    val fillsCount: Int,
    val firstDate: String,
    val latestDate: String,
    val fxRatesToMyr: Map<String, Double>,
    val fxSourceLabel: String,
    // Portfolio NAV & Return
    val totalDepositsMyr: Double,
    val totalWithdrawalsMyr: Double,
    val netFundedMyr: Double,
    val totalCashMyr: Double,
    val totalMarketValueMyr: Double,
    val totalCostBasisMyr: Double,
    val totalNavMyr: Double,
    val totalNetReturnMyr: Double,
    val totalNetReturnPct: Double,
    val todayPnlMyr: Double,
    val todayPnlPct: Double,
    // P&L Waterfall Attribution
    val equityRealizedPnlMyr: Double,
    val equityUnrealizedPnlMyr: Double,
    val totalNetOptionsMyr: Double,
    val totalNetDividendsMyr: Double,
    val totalGrossDividendsMyr: Double,
    val totalWithholdingTaxMyr: Double,
    val totalExecutionFeesMyr: Double,
    val totalAccountFeesMyr: Double,
    val totalInterestExpenseMyr: Double,
    val totalFrictionMyr: Double,
    val fxAndOtherAttributionMyr: Double,
    // Turnover & Counts
    val totalTurnoverMyr: Double,
    val totalTradeCount: Int,
    val effectiveOverallFeeBps: Double,
    // Breakdowns
    val currencies: List<CurrencyAccountSummary>,
    val holdings: List<HoldingPosition>,
    val openHoldings: List<HoldingPosition>,
    val optionsDesk: OptionsDeskSummary,
    val tradeStats: TradePerformanceStats,
    val monthlyMetrics: List<MonthlyPortfolioMetric>,
    val strategyBuckets: List<StrategyBucketSummary>,
    val cadence: TradingCadenceSummary,
    val insights: List<PortfolioInsight>,
    val fills: List<TradeFillRecord>,
    val transactions: List<PortfolioTransaction>
) {
    val usdToMyr: Double get() = fxRatesToMyr["USD"] ?: 4.10
    val cashWeightPct: Double get() = if (totalNavMyr > 0.0) (totalCashMyr / totalNavMyr * 100.0).coerceIn(0.0, 100.0) else 0.0
    val investedWeightPct: Double get() = if (totalNavMyr > 0.0) (totalMarketValueMyr / totalNavMyr * 100.0).coerceIn(0.0, 100.0) else 0.0
    val unrealizedReturnPct: Double get() = if (totalCostBasisMyr > 0.0) (equityUnrealizedPnlMyr / totalCostBasisMyr * 100.0) else 0.0
    val frictionPctOfFunded: Double get() = if (netFundedMyr > 0.0) (kotlin.math.abs(totalFrictionMyr) / netFundedMyr * 100.0) else 0.0

    fun convertFromMyr(myrValue: Double, target: PortfolioDisplayCurrency): Double =
        when (target) {
            PortfolioDisplayCurrency.MYR, PortfolioDisplayCurrency.NATIVE -> myrValue
            PortfolioDisplayCurrency.USD -> if (usdToMyr > 0.0) myrValue / usdToMyr else myrValue / 4.10
        }
}
