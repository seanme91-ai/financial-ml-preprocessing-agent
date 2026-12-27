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
    LEDGER("Ledger")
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
    CAPITAL_FLOW("Capital Flow"),
    INCOME_VS_FEES("Income vs Drag"),
    OPTIONS_MONTHLY("Options P&L"),
    TRADE_CADENCE("Trade Count")
}

enum class HoldingsStatusFilter(val label: String) {
    ALL("All"),
    ACTIVE_OPTIONS("Active Opt"),
    DEPLOYED("Deployed"),
    CLOSED("Closed/Net+")
}

enum class HoldingsSortMode(val label: String) {
    DEPLOYED_DESC("Deployed"),
    TURNOVER_DESC("Turnover"),
    NET_CF_DESC("Best Net CF"),
    NET_CF_ASC("Most Outflow"),
    INCOME_DESC("Top Income"),
    FEES_DESC("Most Fees"),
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

enum class LedgerCategoryFilter(val label: String) {
    ALL("All"),
    TRADES("Trades"),
    OPTIONS("Options"),
    DIVIDENDS("Income"),
    CASHFLOW("Deposits/FX"),
    FEES("Fees/Tax")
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

enum class CampaignStatus(val label: String) {
    ACTIVE_OPTIONS("Active Opt"),
    DEPLOYED("Deployed"),
    CLOSED_OR_PROFIT("Closed / Net+"),
    MONEY_MARKET("Cash Fund"),
    OPTIONS_ONLY("Options Only")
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
    val directCsvUrl: String = "",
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

data class ParsedOptionInfo(
    val rawSymbol: String,
    val underlying: String,
    val expiryDate: LocalDate,
    val isCall: Boolean,
    val strike: Double
) {
    val typeCode: String get() = if (isCall) "C" else "P"
    val typeLabel: String get() = if (isCall) "CALL" else "PUT"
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

data class CurrencyAccountSummary(
    val currency: String,
    val fxToMyr: Double,
    val cashBalance: Double,
    val cashBalanceMyr: Double,
    val deposits: Double,
    val withdrawals: Double,
    val fxNetInflow: Double,
    val internalTransfers: Double,
    val equityBuys: Double,
    val equitySells: Double,
    val optionsNet: Double,
    val grossDividends: Double,
    val withholdingTax: Double,
    val executionFees: Double,
    val accountFees: Double,
    val interestExpense: Double,
    val grossTurnover: Double,
    val tradeCount: Int,
    val transactionCount: Int,
    val effectiveFeeBps: Double
) {
    val netDividends: Double get() = grossDividends + withholdingTax
    val totalFriction: Double get() = executionFees + accountFees + interestExpense + withholdingTax
    val netCapitalDeployedNative: Double get() = (-(equityBuys + equitySells)).coerceAtLeast(0.0)
    val netCapitalDeployedMyr: Double get() = netCapitalDeployedNative * fxToMyr
}

data class UnderlyingSummary(
    val key: String,
    val currency: String,
    val underlying: String,
    val displayName: String,
    val strategyBucket: String,
    val status: CampaignStatus,
    val fxToMyr: Double,
    val buyCount: Int,
    val sellCount: Int,
    val optionBuyCount: Int,
    val optionSellCount: Int,
    val assignmentCount: Int,
    val equityBuys: Double,
    val equitySells: Double,
    val optionBuys: Double,
    val optionSells: Double,
    val grossDividends: Double,
    val withholdingTax: Double,
    val totalFees: Double,
    val otherIncome: Double,
    val netCashflow: Double,
    val grossTurnover: Double,
    val deployedCapitalNative: Double,
    val activeOptionCount: Int,
    val firstDate: String,
    val lastDate: String,
    val recentTransactions: List<PortfolioTransaction>
) {
    val optionsNet: Double get() = optionSells + optionBuys
    val netDividends: Double get() = grossDividends + withholdingTax + otherIncome
    val totalIncome: Double get() = optionsNet + netDividends
    val totalTradeCount: Int get() = buyCount + sellCount + optionBuyCount + optionSellCount
    val netCashflowMyr: Double get() = netCashflow * fxToMyr
    val deployedCapitalMyr: Double get() = deployedCapitalNative * fxToMyr
    val grossTurnoverMyr: Double get() = grossTurnover * fxToMyr
    val totalIncomeMyr: Double get() = totalIncome * fxToMyr
    val totalFeesMyr: Double get() = totalFees * fxToMyr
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
    val lastTradeDate: String
)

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
    val openContracts: List<OptionContractSummary>,
    val allContracts: List<OptionContractSummary>,
    val byUnderlying: List<OptionUnderlyingScore>
)

data class MonthlyPortfolioMetric(
    val yearMonth: String,
    val tradeCount: Int,
    val depositsMyr: Double,
    val withdrawalsMyr: Double,
    val cumulativeNetFundedMyr: Double,
    val endCashMyr: Double,
    val estimatedDeployedMyr: Double,
    val optionsNetUsd: Double,
    val optionsNetMyr: Double,
    val netDividendsMyr: Double,
    val totalFrictionMyr: Double,
    val grossTurnoverMyr: Double
)

data class StrategyBucketSummary(
    val bucket: String,
    val underlyingCount: Int,
    val tradeCount: Int,
    val deployedMyr: Double,
    val turnoverMyr: Double,
    val incomeMyr: Double,
    val feesMyr: Double,
    val netCashflowMyr: Double,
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
    val leveragedEtfTurnoverSharePct: Double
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
    val rawRowCount: Int,
    val deduplicatedRowCount: Int,
    val duplicatesRemoved: Int,
    val firstDate: String,
    val latestDate: String,
    val fxRatesToMyr: Map<String, Double>,
    val fxSourceLabel: String,
    val totalDepositsMyr: Double,
    val totalWithdrawalsMyr: Double,
    val netFundedMyr: Double,
    val totalCashMyr: Double,
    val totalDeployedMyr: Double,
    val totalNetOptionsMyr: Double,
    val totalNetDividendsMyr: Double,
    val totalGrossDividendsMyr: Double,
    val totalWithholdingTaxMyr: Double,
    val totalExecutionFeesMyr: Double,
    val totalAccountFeesMyr: Double,
    val totalInterestExpenseMyr: Double,
    val totalFrictionMyr: Double,
    val totalTurnoverMyr: Double,
    val totalTradeCount: Int,
    val effectiveOverallFeeBps: Double,
    val currencies: List<CurrencyAccountSummary>,
    val underlyings: List<UnderlyingSummary>,
    val optionsDesk: OptionsDeskSummary,
    val monthlyMetrics: List<MonthlyPortfolioMetric>,
    val strategyBuckets: List<StrategyBucketSummary>,
    val cadence: TradingCadenceSummary,
    val insights: List<PortfolioInsight>,
    val transactions: List<PortfolioTransaction>
) {
    val usdToMyr: Double get() = fxRatesToMyr["USD"] ?: 4.05
    val totalIncomeMyr: Double get() = totalNetOptionsMyr + totalNetDividendsMyr
    val netIncomeAfterDragMyr: Double get() = totalIncomeMyr + totalExecutionFeesMyr + totalAccountFeesMyr + totalInterestExpenseMyr
    val cashReservePct: Double
        get() = if (netFundedMyr > 0.0) (totalCashMyr / netFundedMyr * 100.0).coerceIn(0.0, 200.0) else 0.0
    val frictionPctOfFunded: Double
        get() = if (netFundedMyr > 0.0) (kotlin.math.abs(totalFrictionMyr) / netFundedMyr * 100.0) else 0.0

    fun convertFromMyr(myrValue: Double, target: PortfolioDisplayCurrency): Double =
        when (target) {
            PortfolioDisplayCurrency.MYR, PortfolioDisplayCurrency.NATIVE -> myrValue
            PortfolioDisplayCurrency.USD -> if (usdToMyr > 0.0) myrValue / usdToMyr else myrValue / 4.05
        }
}
