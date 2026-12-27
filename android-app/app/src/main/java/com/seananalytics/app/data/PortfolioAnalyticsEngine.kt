package com.seananalytics.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

object PortfolioAnalyticsEngine {

    private val OCC_OPTION_REGEX = Regex("^([A-Z0-9]+?)(\\d{6})([CP])(\\d+)$")
    private val SHEET_ID_REGEX = Regex("/spreadsheets/d/([a-zA-Z0-9_-]{20,})")
    private val BARE_SHEET_ID_REGEX = Regex("^[a-zA-Z0-9_-]{20,}$")
    private val FILL_TIME_TZ_REGEX = Regex("^(.+?)\\s+(ET|EST|EDT|MYT|HKT|SGT|CST|UTC|GMT|PST|PDT)$", RegexOption.IGNORE_CASE)

    private val TX_DATE_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("M/d/yy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/M/d H:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy H:mm", Locale.US)
    )

    private val FILL_DATE_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy H:mm", Locale.US)
    )

    private val DEFAULT_FX_TO_MYR = mapOf(
        "MYR" to 1.0,
        "USD" to 4.10,
        "CNH" to 0.60,
        "CNY" to 0.60,
        "HKD" to 0.53,
        "SGD" to 3.18
    )

    private val REV_SPLIT_CANDIDATES = listOf(2, 3, 4, 5, 6, 8, 10, 15, 20)
    private val FWD_SPLIT_CANDIDATES = listOf(2, 3, 4, 5, 10)

    private val LEVERAGED_KEYWORDS = listOf(
        "2x", "3x", "-2x", "-3x", "ultra", "ultrashort", "ultrapro", "inverse", "leveraged", "short "
    )

    private val KNOWN_LEVERAGED_TICKERS = setOf(
        "SBIT", "SQQQ", "TQQQ", "YINN", "YANG", "SCO", "BOIL", "KOLD", "NUGT", "GDXU",
        "SSPC", "BTCZ", "AGQ", "TMV", "EDC", "SOXL", "SOXS", "NVDL", "ANDD", "SPXU",
        "SPXL", "TNA", "KORU", "GGLL", "FAZ", "TSLQ", "07568"
    )

    fun extractSpreadsheetId(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        SHEET_ID_REGEX.find(trimmed)?.let { return it.groupValues[1] }
        if (BARE_SHEET_ID_REGEX.matches(trimmed)) return trimmed
        return trimmed
    }

    fun buildDirectCsvUrl(input: String, gid: String? = null): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("output=csv", ignoreCase = true) ||
            trimmed.contains("format=csv", ignoreCase = true) ||
            trimmed.contains("tqx=out:csv", ignoreCase = true)
        ) {
            return trimmed
        }
        val sheetId = extractSpreadsheetId(trimmed)
        if (sheetId.isEmpty()) return trimmed
        val gidMatch = Regex("[?#&]gid=(\\d+)").find(trimmed)?.groupValues?.get(1) ?: gid
        return if (!gidMatch.isNullOrBlank()) {
            "https://docs.google.com/spreadsheets/d/$sheetId/export?format=csv&gid=$gidMatch"
        } else {
            "https://docs.google.com/spreadsheets/d/$sheetId/export?format=csv"
        }
    }

    /**
     * Normalizes ticker symbols across Transactions and Fills tabs so leading-zero differences
     * (e.g., MY "262" vs "0262", HK "3416" vs "03416") reconcile 1-to-1.
     */
    fun normalizeSymbol(rawSymbol: String, currency: String): String {
        val clean = rawSymbol.trim().uppercase(Locale.US)
        if (clean.isEmpty() || clean == "--") return ""
        val isDigits = clean.all { it.isDigit() }
        return when {
            currency == "MYR" && isDigits && clean.length < 4 -> clean.padStart(4, '0')
            currency == "HKD" && isDigits && clean.length < 5 -> clean.padStart(5, '0')
            else -> clean
        }
    }

    /**
     * Maps a normalized holding symbol + currency/market to its Yahoo Finance chart API ticker.
     */
    fun toYahooTicker(symbol: String, currency: String, market: String = ""): String {
        val sym = normalizeSymbol(symbol, currency)
        if (sym.isEmpty()) return ""
        val m = market.uppercase(Locale.US)
        return when {
            currency == "MYR" || m == "MY" -> "$sym.KL"
            currency == "HKD" || m == "HK" -> {
                val stripped = sym.trimStart('0').ifEmpty { "0" }
                val four = if (stripped.length < 4) stripped.padStart(4, '0') else stripped
                "$four.HK"
            }
            currency == "CNH" || currency == "CNY" || m.contains("A-SHARE") -> {
                val suffix = if (sym.startsWith("5") || sym.startsWith("6")) ".SS" else ".SZ"
                "$sym$suffix"
            }
            currency == "SGD" || m == "SG" -> "$sym.SI"
            else -> sym.replace('.', '-')
        }
    }

    fun isFillsCsv(csvText: String): Boolean {
        val firstLine = csvText.removePrefix("\uFEFF").lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val lower = firstLine.lowercase(Locale.US)
        return lower.contains("fill qty") && lower.contains("fill price")
    }

    fun parseOptionSymbol(symbol: String): ParsedOptionInfo? {
        val clean = symbol.trim().uppercase(Locale.US)
        if (clean.length < 10) return null
        val match = OCC_OPTION_REGEX.matchEntire(clean) ?: return null
        val underlying = match.groupValues[1]
        val yymmdd = match.groupValues[2]
        val cp = match.groupValues[3]
        val strikeRaw = match.groupValues[4].toLongOrNull() ?: return null
        val year = 2000 + (yymmdd.substring(0, 2).toIntOrNull() ?: return null)
        val month = yymmdd.substring(2, 4).toIntOrNull() ?: return null
        val day = yymmdd.substring(4, 6).toIntOrNull() ?: return null
        val expiry = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return null
        return ParsedOptionInfo(
            rawSymbol = clean,
            underlying = underlying,
            expiryDate = expiry,
            isCall = cp == "C",
            strike = strikeRaw / 1000.0
        )
    }

    fun parseCsvToGrid(csvText: String): List<List<String>> {
        val text = csvText.removePrefix("\uFEFF")
        val rows = ArrayList<List<String>>()
        val currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val n = text.length

        while (i < n) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < n && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < n && text[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotBlank() }) rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotBlank() }) rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotBlank() }) rows.add(currentRow.toList())
        }
        return rows
    }

    fun serializeGridToCsv(rows: List<List<String>>): String {
        val sb = StringBuilder(rows.size * 64)
        for (row in rows) {
            for (cIdx in row.indices) {
                if (cIdx > 0) sb.append(',')
                val cell = row[cIdx]
                val needsQuotes = cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
                if (needsQuotes) {
                    sb.append('"')
                    sb.append(cell.replace("\"", "\"\""))
                    sb.append('"')
                } else {
                    sb.append(cell)
                }
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    /**
     * Collects every Yahoo Finance ticker needed to mark-to-market open holdings AND active short options.
     */
    fun extractQuoteTickersNeeded(snapshot: PortfolioSnapshot): List<String> {
        val tickers = LinkedHashSet<String>()
        for (h in snapshot.openHoldings) {
            if (h.yahooTicker.isNotBlank()) tickers.add(h.yahooTicker)
        }
        for (opt in snapshot.optionsDesk.openContracts) {
            val yt = toYahooTicker(opt.underlying, "USD", "US")
            if (yt.isNotBlank()) tickers.add(yt)
        }
        return tickers.toList()
    }

    fun analyzeCsv(
        transactionsCsv: String,
        fillsCsv: String? = null,
        sourceLabel: String,
        syncedAt: String,
        externalFxToMyr: Map<String, Double> = emptyMap(),
        liveQuotes: Map<String, LiveQuote> = emptyMap(),
        quotesAsOf: String = "",
        referenceDate: LocalDate? = null
    ): PortfolioSnapshot {
        val txGrid = parseCsvToGrid(transactionsCsv)
        val fillsGrid = fillsCsv?.takeIf { it.isNotBlank() }?.let { parseCsvToGrid(it) }
        return analyzeGrids(
            txGrid = txGrid,
            fillsGrid = fillsGrid,
            sourceLabel = sourceLabel,
            syncedAt = syncedAt,
            externalFxToMyr = externalFxToMyr,
            liveQuotes = liveQuotes,
            quotesAsOf = quotesAsOf,
            referenceDate = referenceDate
        )
    }

    fun analyzeGrids(
        txGrid: List<List<String>>,
        fillsGrid: List<List<String>>? = null,
        sourceLabel: String,
        syncedAt: String,
        externalFxToMyr: Map<String, Double> = emptyMap(),
        liveQuotes: Map<String, LiveQuote> = emptyMap(),
        quotesAsOf: String = "",
        referenceDate: LocalDate? = null
    ): PortfolioSnapshot {
        val (chronTx, rawTxCount, duplicatesRemoved) = parseTransactionsGrid(txGrid)
        val rawFillsChron = if (fillsGrid != null && fillsGrid.size >= 2) {
            parseFillsGrid(fillsGrid)
        } else {
            emptyList()
        }
        val hasFillData = rawFillsChron.isNotEmpty()

        val firstDate = chronTx.first().dateIso
        val latestTxDate = chronTx.last().timestamp.toLocalDate()
        val latestFillDate = rawFillsChron.lastOrNull()?.timestamp?.toLocalDate()
        val latestLocalDate = if (latestFillDate != null && latestFillDate.isAfter(latestTxDate)) latestFillDate else latestTxDate
        val latestDate = latestLocalDate.toString()
        val today = LocalDate.now()
        val evalDate = referenceDate ?: if (latestLocalDate.isAfter(today)) latestLocalDate else today

        // 1. Resolve FX rates (MYR per 1 unit)
        val (fxRatesToMyr, fxSourceLabel) = resolveFxRates(chronTx, externalFxToMyr)

        // 2. Run Split-Adjusted FIFO Lot Accounting on Trade Fills (when Tab 2 is present)
        val fifoResult = runFifoMatching(rawFillsChron, fxRatesToMyr)

        // 3. Build Options Desk (enriched with live spot prices & open share coverage!)
        val openQtyByUnderlyingUsd = fifoResult.bySymbol.values
            .filter { it.currency == "USD" && it.endQty > 1e-6 }
            .associate { it.symbol to it.endQty }
        val optionsDesk = buildOptionsDesk(
            chronTx = chronTx,
            fillsChron = rawFillsChron,
            evalDate = evalDate,
            liveQuotes = liveQuotes,
            openQtyByUnderlyingUsd = openQtyByUnderlyingUsd
        )
        val activeOptionsByUnderlying = optionsDesk.openContracts.groupBy { it.underlying }

        // 4. Build Unified Holdings & Campaign Attribution (Tab 1 Cash/Fees/Divs/Opts + Tab 2 Exact FIFO Lots + Live Quotes)
        val holdingsBuild = buildUnifiedHoldings(
            chronTx = chronTx,
            fifoResult = fifoResult,
            fxRatesToMyr = fxRatesToMyr,
            liveQuotes = liveQuotes,
            activeOptionsByUnderlying = activeOptionsByUnderlying
        )

        // 5. Per-Currency Account Summaries (Cash + Live Market Value + Realized/Unrealized + Fees)
        val currencySummaries = buildCurrencySummaries(
            chronTx = chronTx,
            holdings = holdingsBuild.holdings,
            fxRatesToMyr = fxRatesToMyr
        )

        // 6. Portfolio Totals & Exact P&L Attribution Waterfall
        val totalDepositsMyr = currencySummaries.sumOf { it.deposits * it.fxToMyr }
        val totalWithdrawalsMyr = currencySummaries.sumOf { it.withdrawals * it.fxToMyr }
        val netFundedMyr = totalDepositsMyr + totalWithdrawalsMyr
        val totalCashMyr = currencySummaries.sumOf { it.cashBalanceMyr }
        val totalMarketValueMyr = holdingsBuild.openHoldings.sumOf { it.marketValueMyr }
        val totalCostBasisMyr = holdingsBuild.openHoldings.sumOf { it.costBasisMyr }
        val totalNavMyr = totalCashMyr + totalMarketValueMyr
        val totalNetReturnMyr = totalNavMyr - netFundedMyr
        val totalNetReturnPct = if (netFundedMyr > 0.0) (totalNetReturnMyr / netFundedMyr) * 100.0 else 0.0
        val todayPnlMyr = holdingsBuild.openHoldings.sumOf { it.dayPnlMyr }
        val prevNavBase = (totalNavMyr - todayPnlMyr).coerceAtLeast(1.0)
        val todayPnlPct = (todayPnlMyr / prevNavBase) * 100.0

        val equityRealizedPnlMyr = holdingsBuild.holdings.sumOf { it.realizedPnlMyr }
        val equityUnrealizedPnlMyr = holdingsBuild.openHoldings.sumOf { it.unrealizedPnlMyr }
        val totalNetOptionsMyr = currencySummaries.sumOf { it.optionsNet * it.fxToMyr }
        val totalGrossDividendsMyr = currencySummaries.sumOf { it.grossDividends * it.fxToMyr }
        val totalWithholdingTaxMyr = currencySummaries.sumOf { it.withholdingTax * it.fxToMyr }
        val totalNetDividendsMyr = totalGrossDividendsMyr + totalWithholdingTaxMyr
        val totalExecutionFeesMyr = currencySummaries.sumOf { it.executionFees * it.fxToMyr }
        val totalAccountFeesMyr = currencySummaries.sumOf { it.accountFees * it.fxToMyr }
        val totalInterestExpenseMyr = currencySummaries.sumOf { it.interestExpense * it.fxToMyr }
        val totalFrictionMyr = totalExecutionFeesMyr + totalAccountFeesMyr + totalInterestExpenseMyr + totalWithholdingTaxMyr
        val componentsSumMyr = equityRealizedPnlMyr + equityUnrealizedPnlMyr + totalNetOptionsMyr +
            totalNetDividendsMyr + totalExecutionFeesMyr + totalAccountFeesMyr + totalInterestExpenseMyr
        val fxAndOtherMyr = if (hasFillData) totalNetReturnMyr - componentsSumMyr else 0.0

        val totalTurnoverMyr = currencySummaries.sumOf { it.grossTurnover * it.fxToMyr }
        val totalTradeCount = currencySummaries.sumOf { it.tradeCount }
        val overallBps = if (totalTurnoverMyr > 0.0) (abs(totalExecutionFeesMyr) / totalTurnoverMyr) * 10_000.0 else 0.0

        // Inject exact weightPctOfNav into every HoldingPosition
        val weightedHoldings = holdingsBuild.holdings.map { h ->
            val w = if (h.isOpen && totalNavMyr > 0.0) (h.marketValueMyr / totalNavMyr) * 100.0 else 0.0
            h.copy(weightPctOfNav = w)
        }
        val weightedOpen = weightedHoldings.filter { it.isOpen }.sortedByDescending { it.marketValueMyr }

        // 7. Strategy Bucket Attribution
        val strategyBuckets = weightedHoldings
            .groupBy { it.strategyBucket }
            .map { (bucket, list) ->
                val mvMyr = list.filter { it.isOpen }.sumOf { it.marketValueMyr }
                val turnMyr = list.sumOf { it.grossTurnoverMyr }
                StrategyBucketSummary(
                    bucket = bucket,
                    openCount = list.count { it.isOpen },
                    totalCount = list.size,
                    tradeCount = list.sumOf { it.totalTradeCount },
                    marketValueMyr = mvMyr,
                    navSharePct = if (totalNavMyr > 0.0) (mvMyr / totalNavMyr) * 100.0 else 0.0,
                    unrealizedPnlMyr = list.filter { it.isOpen }.sumOf { it.unrealizedPnlMyr },
                    totalPnlMyr = list.sumOf { it.totalPnlMyr },
                    turnoverMyr = turnMyr,
                    turnoverSharePct = if (totalTurnoverMyr > 0.0) (turnMyr / totalTurnoverMyr) * 100.0 else 0.0
                )
            }
            .sortedByDescending { it.marketValueMyr + it.turnoverMyr * 0.01 }

        // 8. Monthly Metrics (including monthly & cumulative realized P&L!)
        val monthlyMetrics = buildMonthlyMetrics(chronTx, fifoResult.enrichedFillsChron, fxRatesToMyr)

        // 9. Trading Cadence & Leveraged ETF Exposure
        val cadence = buildCadence(
            chronTx = chronTx,
            openHoldings = weightedOpen,
            monthlyMetrics = monthlyMetrics,
            fxRatesToMyr = fxRatesToMyr,
            totalTurnoverMyr = totalTurnoverMyr,
            totalNavMyr = totalNavMyr
        )

        // 10. Automated Quantitative Insights
        val insights = buildInsights(
            hasFillData = hasFillData,
            netFundedMyr = netFundedMyr,
            totalNavMyr = totalNavMyr,
            totalCashMyr = totalCashMyr,
            totalNetReturnMyr = totalNetReturnMyr,
            totalNetReturnPct = totalNetReturnPct,
            equityRealizedPnlMyr = equityRealizedPnlMyr,
            equityUnrealizedPnlMyr = equityUnrealizedPnlMyr,
            fxAndOtherMyr = fxAndOtherMyr,
            totalFrictionMyr = totalFrictionMyr,
            totalExecutionFeesMyr = totalExecutionFeesMyr,
            totalAccountFeesMyr = totalAccountFeesMyr,
            totalInterestExpenseMyr = totalInterestExpenseMyr,
            totalGrossDividendsMyr = totalGrossDividendsMyr,
            totalWithholdingTaxMyr = totalWithholdingTaxMyr,
            totalNetDividendsMyr = totalNetDividendsMyr,
            overallBps = overallBps,
            currencies = currencySummaries,
            holdings = weightedHoldings,
            openHoldings = weightedOpen,
            optionsDesk = optionsDesk,
            tradeStats = fifoResult.stats,
            monthlyMetrics = monthlyMetrics,
            cadence = cadence,
            usdToMyr = fxRatesToMyr["USD"] ?: 4.10
        )

        val liveQuoteHits = weightedOpen.count { it.isLiveQuote }

        return PortfolioSnapshot(
            sourceLabel = sourceLabel,
            syncedAt = syncedAt,
            hasFillData = hasFillData,
            quotesLiveCount = liveQuoteHits,
            quotesTotalOpenCount = weightedOpen.size,
            quotesAsOf = quotesAsOf,
            rawTxCount = rawTxCount,
            deduplicatedTxCount = chronTx.size,
            duplicatesRemoved = duplicatesRemoved,
            fillsCount = fifoResult.enrichedFillsChron.size,
            firstDate = firstDate,
            latestDate = latestDate,
            fxRatesToMyr = fxRatesToMyr,
            fxSourceLabel = fxSourceLabel,
            totalDepositsMyr = totalDepositsMyr,
            totalWithdrawalsMyr = totalWithdrawalsMyr,
            netFundedMyr = netFundedMyr,
            totalCashMyr = totalCashMyr,
            totalMarketValueMyr = totalMarketValueMyr,
            totalCostBasisMyr = totalCostBasisMyr,
            totalNavMyr = totalNavMyr,
            totalNetReturnMyr = totalNetReturnMyr,
            totalNetReturnPct = totalNetReturnPct,
            todayPnlMyr = todayPnlMyr,
            todayPnlPct = todayPnlPct,
            equityRealizedPnlMyr = equityRealizedPnlMyr,
            equityUnrealizedPnlMyr = equityUnrealizedPnlMyr,
            totalNetOptionsMyr = totalNetOptionsMyr,
            totalNetDividendsMyr = totalNetDividendsMyr,
            totalGrossDividendsMyr = totalGrossDividendsMyr,
            totalWithholdingTaxMyr = totalWithholdingTaxMyr,
            totalExecutionFeesMyr = totalExecutionFeesMyr,
            totalAccountFeesMyr = totalAccountFeesMyr,
            totalInterestExpenseMyr = totalInterestExpenseMyr,
            totalFrictionMyr = totalFrictionMyr,
            fxAndOtherAttributionMyr = fxAndOtherMyr,
            totalTurnoverMyr = totalTurnoverMyr,
            totalTradeCount = totalTradeCount,
            effectiveOverallFeeBps = overallBps,
            currencies = currencySummaries,
            holdings = weightedHoldings,
            openHoldings = weightedOpen,
            optionsDesk = optionsDesk,
            tradeStats = fifoResult.stats,
            monthlyMetrics = monthlyMetrics,
            strategyBuckets = strategyBuckets,
            cadence = cadence,
            insights = insights,
            fills = fifoResult.enrichedFillsChron.asReversed(), // newest-first for UI
            transactions = chronTx.asReversed()
        )
    }

    // =========================================================================
    // TAB 1 & TAB 2 PARSING
    // =========================================================================

    private data class ParsedTxResult(
        val chron: List<PortfolioTransaction>,
        val rawCount: Int,
        val duplicatesRemoved: Int
    )

    private fun parseTransactionsGrid(grid: List<List<String>>): ParsedTxResult {
        if (grid.size < 2) {
            throw IllegalArgumentException("Transactions tab has no data rows.")
        }
        val header = grid[0].map { it.trim().removePrefix("\uFEFF").lowercase(Locale.US) }
        val colType = findCol(header, listOf("type", "transaction type", "action"))
        val colSymbol = findCol(header, listOf("symbol", "ticker", "code"))
        val colName = findCol(header, listOf("name", "description", "security"))
        val colAmount = findCol(header, listOf("fee", "amount", "cashflow", "net amount"))
        val colBalance = findCol(header, listOf("balance", "cash balance", "running balance"))
        val colCurrency = findCol(header, listOf("currency", "ccy"))
        val colTime = findCol(header, listOf("creation time", "time", "date", "timestamp"))

        if (colType < 0 || colAmount < 0 || colCurrency < 0 || colTime < 0) {
            throw IllegalArgumentException(
                "Transactions tab missing required columns (expected Type, Symbol, Name, Fee, Balance, Currency, Creation Time)."
            )
        }

        val dataRows = grid.subList(1, grid.size)
        val rawRowCount = dataRows.size
        val firstTs = dataRows.firstNotNullOfOrNull { parseTxTimestamp(it.getOrNull(colTime).orEmpty()) }
        val lastTs = dataRows.asReversed().firstNotNullOfOrNull { parseTxTimestamp(it.getOrNull(colTime).orEmpty()) }
        val isDesc = firstTs != null && lastTs != null && firstTs.isAfter(lastTs)

        data class Indexed(val order: Int, val tx: PortfolioTransaction)
        val seen = HashSet<String>(rawRowCount * 2)
        val out = ArrayList<Indexed>(rawRowCount)
        var dups = 0

        for (i in dataRows.indices) {
            val row = dataRows[i]
            val type = row.getOrNull(colType)?.trim().orEmpty()
            val timeRaw = row.getOrNull(colTime)?.trim().orEmpty()
            val ccy = row.getOrNull(colCurrency)?.trim()?.uppercase(Locale.US).orEmpty()
            val amt = parseNumber(row.getOrNull(colAmount))
            if (type.isEmpty() || timeRaw.isEmpty() || ccy.isEmpty() || amt == null) continue
            val ts = parseTxTimestamp(timeRaw) ?: continue

            val rawSym = row.getOrNull(colSymbol)?.trim().orEmpty()
            val cleanSym = normalizeSymbol(rawSym, ccy)
            val rawName = row.getOrNull(colName)?.trim().orEmpty()
            val cleanName = if (rawName == "--") "" else rawName
            val bal = if (colBalance >= 0) parseNumber(row.getOrNull(colBalance)) else null

            val amtCents = (amt * 100.0).roundToLong()
            val balCents = bal?.let { (it * 100.0).roundToLong() } ?: Long.MIN_VALUE
            val fp = "$timeRaw|$ccy|$type|$cleanSym|$amtCents|$balCents"
            if (!seen.add(fp)) {
                dups++
                continue
            }

            val optInfo = parseOptionSymbol(cleanSym)
            val underlying = optInfo?.underlying ?: cleanSym
            val dateIso = ts.toLocalDate().toString()
            out.add(
                Indexed(
                    order = if (isDesc) (rawRowCount - i) else i,
                    tx = PortfolioTransaction(
                        id = i,
                        type = type,
                        category = classifyTransaction(type, amt),
                        symbol = cleanSym,
                        underlying = underlying,
                        name = cleanName,
                        amount = amt,
                        balance = bal,
                        currency = ccy,
                        creationTimeRaw = timeRaw,
                        timestamp = ts,
                        dateIso = dateIso,
                        yearMonth = dateIso.substring(0, 7),
                        optionInfo = optInfo
                    )
                )
            )
        }

        if (out.isEmpty()) {
            throw IllegalArgumentException("No valid transactions found in $rawRowCount rows.")
        }

        val chron = out.sortedWith { a, b ->
            val cmp = a.tx.timestamp.compareTo(b.tx.timestamp)
            if (cmp != 0) cmp else a.order.compareTo(b.order)
        }.mapIndexed { idx, item -> item.tx.copy(id = idx + 1) }

        return ParsedTxResult(chron, rawRowCount, dups)
    }

    private fun parseFillsGrid(grid: List<List<String>>): List<TradeFillRecord> {
        val header = grid[0].map { it.trim().removePrefix("\uFEFF").lowercase(Locale.US) }
        val colSym = findCol(header, listOf("symbol", "ticker", "code"))
        val colName = findCol(header, listOf("name", "description"))
        val colSide = findCol(header, listOf("side", "action", "direction"))
        val colQty = findCol(header, listOf("fill qty", "qty", "quantity", "shares"))
        val colPrice = findCol(header, listOf("fill price", "price", "avg price"))
        val colAmt = findCol(header, listOf("fill amount", "amount", "notional"))
        val colTime = findCol(header, listOf("fill time", "time", "execution time", "date"))
        val colMarket = findCol(header, listOf("markets", "market", "exchange"))
        val colCcy = findCol(header, listOf("currency", "ccy"))

        if (colSym < 0 || colSide < 0 || colQty < 0 || colPrice < 0 || colTime < 0) {
            return emptyList()
        }

        val dataRows = grid.subList(1, grid.size)
        val firstTs = dataRows.firstNotNullOfOrNull { parseFillTimestamp(it.getOrNull(colTime).orEmpty()) }
        val lastTs = dataRows.asReversed().firstNotNullOfOrNull { parseFillTimestamp(it.getOrNull(colTime).orEmpty()) }
        val isDesc = firstTs != null && lastTs != null && firstTs.isAfter(lastTs)

        data class IndexedFill(val order: Int, val fill: TradeFillRecord)
        val out = ArrayList<IndexedFill>(dataRows.size)
        val seenCount = HashMap<String, Int>(dataRows.size)

        for (i in dataRows.indices) {
            val row = dataRows[i]
            val sideRaw = row.getOrNull(colSide)?.trim().orEmpty()
            val timeRaw = row.getOrNull(colTime)?.trim().orEmpty()
            val ccy = row.getOrNull(colCcy)?.trim()?.uppercase(Locale.US).orEmpty().ifEmpty { "USD" }
            val sym = normalizeSymbol(row.getOrNull(colSym).orEmpty(), ccy)
            val qty = parseNumber(row.getOrNull(colQty))
            val px = parseNumber(row.getOrNull(colPrice))
            if (sym.isEmpty() || sideRaw.isEmpty() || qty == null || px == null) continue
            val ts = parseFillTimestamp(timeRaw) ?: continue

            val amt = parseNumber(row.getOrNull(colAmt)) ?: (qty * px)
            val name = row.getOrNull(colName)?.trim().orEmpty().let { if (it == "--") "" else it }
            val market = row.getOrNull(colMarket)?.trim().orEmpty()
            val optInfo = parseOptionSymbol(sym)
            val isBuy = sideRaw.equals("Buy", ignoreCase = true) || sideRaw.contains("Buy", ignoreCase = true)
            val isShort = sideRaw.contains("Short", ignoreCase = true)
            val dateIso = ts.toLocalDate().toString()

            // Note: legitimate partial fills can occur at the exact same second with identical qty/px (e.g. SUNREIT 1104 x2),
            // so we preserve all rows in fills tab rather than dropping identical-second partial executions.
            seenCount["$timeRaw|$sym"] = (seenCount["$timeRaw|$sym"] ?: 0) + 1

            out.add(
                IndexedFill(
                    order = if (isDesc) (dataRows.size - i) else i,
                    fill = TradeFillRecord(
                        id = i,
                        symbol = sym,
                        underlying = optInfo?.underlying ?: sym,
                        name = name,
                        side = sideRaw,
                        isBuy = isBuy,
                        isShortSell = isShort,
                        isOption = optInfo != null,
                        isExpirationZero = optInfo != null && px == 0.0 && amt == 0.0,
                        quantity = abs(qty),
                        price = px,
                        amount = abs(amt),
                        fillTimeRaw = timeRaw,
                        timestamp = ts,
                        dateIso = dateIso,
                        yearMonth = dateIso.substring(0, 7),
                        market = market,
                        currency = ccy,
                        optionInfo = optInfo
                    )
                )
            )
        }

        return out.sortedWith { a, b ->
            val cmp = a.fill.timestamp.compareTo(b.fill.timestamp)
            if (cmp != 0) cmp else a.order.compareTo(b.order)
        }.mapIndexed { idx, item -> item.fill.copy(id = idx + 1) }
    }

    // =========================================================================
    // SPLIT-ADJUSTED FIFO LOT ENGINE
    // =========================================================================

    private data class FifoSymbolSummary(
        val key: String,
        val currency: String,
        val market: String,
        val symbol: String,
        val name: String,
        val endQty: Double,
        val endCostBasis: Double,
        val avgCost: Double,
        val lastFillPrice: Double,
        val realizedPnl: Double,
        val buyCount: Int,
        val sellCount: Int,
        val winExits: Int,
        val lossExits: Int,
        val avgHoldDays: Double?,
        val splitNotes: List<String>,
        val firstDate: String,
        val lastDate: String,
        val fills: List<TradeFillRecord>
    )

    private data class FifoRunResult(
        val bySymbol: Map<String, FifoSymbolSummary>,
        val enrichedFillsChron: List<TradeFillRecord>,
        val stats: TradePerformanceStats
    )

    private fun runFifoMatching(
        fillsChron: List<TradeFillRecord>,
        fxRatesToMyr: Map<String, Double>
    ): FifoRunResult {
        if (fillsChron.isEmpty()) {
            return FifoRunResult(
                bySymbol = emptyMap(),
                enrichedFillsChron = emptyList(),
                stats = TradePerformanceStats(
                    hasFillData = false,
                    totalClosedExits = 0,
                    winningExits = 0,
                    losingExits = 0,
                    winRatePct = 0.0,
                    profitFactor = 0.0,
                    payoffRatio = 0.0,
                    expectancyMyr = 0.0,
                    avgWinMyr = 0.0,
                    avgLossMyr = 0.0,
                    avgHoldDaysAll = 0.0,
                    avgHoldDaysWin = 0.0,
                    avgHoldDaysLoss = 0.0,
                    bestExitLabel = "",
                    bestExitPnlMyr = 0.0,
                    worstExitLabel = "",
                    worstExitPnlMyr = 0.0,
                    splitsDetectedCount = 0
                )
            )
        }

        data class Lot(var qty: Double, val unitCost: Double, val buyTs: LocalDateTime)
        data class ClosedExit(val label: String, val pnlMyr: Double, val holdDays: Double)

        val enrichedById = HashMap<Int, TradeFillRecord>(fillsChron.size * 2)
        val nonOptionGroups = fillsChron.filter { !it.isOption }.groupBy { "${it.currency}:${it.symbol}" }
        val symbolSummaries = LinkedHashMap<String, FifoSymbolSummary>()
        val allClosedExits = ArrayList<ClosedExit>()
        var totalSplits = 0

        // Copy option fills directly into enriched map
        for (f in fillsChron) {
            if (f.isOption) enrichedById[f.id] = f
        }

        for ((key, sub) in nonOptionGroups) {
            val first = sub.first()
            val ccy = first.currency
            val fx = fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0
            val lots = ArrayList<Lot>()
            val splitNotes = ArrayList<String>()
            var prevPx: Double? = null
            var realized = 0.0
            var buyCnt = 0
            var sellCnt = 0
            var winExits = 0
            var lossExits = 0
            var holdDaysSum = 0.0
            var holdDaysCnt = 0
            val updatedSub = ArrayList<TradeFillRecord>(sub.size)

            for (idx in sub.indices) {
                val fill = sub[idx]
                val curQty = lots.sumOf { it.qty }

                // Detect & solve reverse or forward split when price jumps sharply while holding inventory
                if (prevPx != null && prevPx > 0.0 && fill.price > 0.0 && curQty > 1e-6) {
                    val ratio = fill.price / prevPx
                    if (ratio >= 2.2) {
                        val factor = solveReverseSplitFactor(sub, idx, curQty, ratio)
                        if (factor != null) {
                            val newWhole = floor(curQty / factor.toDouble())
                            var fracToDrop = curQty - newWhole * factor.toDouble()
                            val newLots = ArrayList<Lot>(lots.size)
                            for (lot in lots) {
                                var lq = lot.qty
                                if (fracToDrop > 1e-9) {
                                    val drop = minOf(lq, fracToDrop)
                                    lq -= drop
                                    fracToDrop -= drop
                                }
                                if (lq > 1e-9) {
                                    newLots.add(Lot(lq / factor.toDouble(), lot.unitCost * factor.toDouble(), lot.buyTs))
                                }
                            }
                            lots.clear()
                            lots.addAll(newLots)
                            totalSplits++
                            splitNotes.add("1:$factor rev-split (${fill.dateIso.take(7)})")
                        }
                    } else if (ratio <= 0.45) {
                        val factor = solveForwardSplitFactor(ratio)
                        if (factor != null) {
                            val newLots = lots.map { Lot(it.qty * factor.toDouble(), it.unitCost / factor.toDouble(), it.buyTs) }
                            lots.clear()
                            lots.addAll(newLots)
                            totalSplits++
                            splitNotes.add("$factor:1 split (${fill.dateIso.take(7)})")
                        }
                    }
                }

                var updatedFill = fill
                if (fill.isBuy) {
                    buyCnt++
                    lots.add(Lot(fill.quantity, fill.price, fill.timestamp))
                } else {
                    sellCnt++
                    var rem = fill.quantity
                    var exitPnl = 0.0
                    var exitCost = 0.0
                    var weightedDays = 0.0
                    var matchedQty = 0.0

                    while (rem > 1e-9 && lots.isNotEmpty()) {
                        val head = lots.first()
                        val take = minOf(rem, head.qty)
                        exitPnl += take * (fill.price - head.unitCost)
                        exitCost += take * head.unitCost
                        val days = maxOf(0.0, ChronoUnit.SECONDS.between(head.buyTs, fill.timestamp).toDouble() / 86400.0)
                        weightedDays += take * days
                        matchedQty += take
                        head.qty -= take
                        rem -= take
                        if (head.qty <= 1e-9) lots.removeAt(0)
                    }

                    // Promo / gifted fractional share sold with $0 cost basis (e.g. broker signup reward)
                    if (rem > 1e-9) {
                        exitPnl += rem * fill.price
                    }

                    realized += exitPnl
                    val avgDays = if (matchedQty > 1e-9) weightedDays / matchedQty else null
                    val retPct = if (exitCost > 1e-6) (exitPnl / exitCost) * 100.0 else null

                    if (matchedQty > 1e-9 && avgDays != null) {
                        if (exitPnl > 0.0) winExits++ else lossExits++
                        holdDaysSum += avgDays
                        holdDaysCnt++
                        allClosedExits.add(ClosedExit("${fill.symbol} (${fill.dateIso})", exitPnl * fx, avgDays))
                    }

                    updatedFill = fill.copy(
                        realizedPnlNative = exitPnl,
                        realizedReturnPct = retPct,
                        holdingDays = avgDays
                    )
                }

                if (fill.price > 0.0) prevPx = fill.price
                updatedSub.add(updatedFill)
                enrichedById[updatedFill.id] = updatedFill
            }

            val endQty = lots.sumOf { it.qty }.let { if (it < 1e-5) 0.0 else it }
            val endCost = if (endQty > 0.0) lots.sumOf { it.qty * it.unitCost } else 0.0
            val avgCost = if (endQty > 0.0) endCost / endQty else 0.0

            symbolSummaries[key] = FifoSymbolSummary(
                key = key,
                currency = ccy,
                market = first.market,
                symbol = first.symbol,
                name = sub.lastOrNull { it.name.isNotBlank() }?.name ?: first.symbol,
                endQty = endQty,
                endCostBasis = endCost,
                avgCost = avgCost,
                lastFillPrice = prevPx ?: 0.0,
                realizedPnl = realized,
                buyCount = buyCnt,
                sellCount = sellCnt,
                winExits = winExits,
                lossExits = lossExits,
                avgHoldDays = if (holdDaysCnt > 0) holdDaysSum / holdDaysCnt else null,
                splitNotes = splitNotes,
                firstDate = sub.first().dateIso,
                lastDate = sub.last().dateIso,
                fills = updatedSub
            )
        }

        val enrichedChron = fillsChron.map { enrichedById[it.id] ?: it }

        val wins = allClosedExits.filter { it.pnlMyr > 0.0 }
        val losses = allClosedExits.filter { it.pnlMyr <= 0.0 }
        val grossWin = wins.sumOf { it.pnlMyr }
        val grossLoss = abs(losses.sumOf { it.pnlMyr })
        val totalClosed = allClosedExits.size
        val winRate = if (totalClosed > 0) (wins.size.toDouble() / totalClosed) * 100.0 else 0.0
        val avgWin = if (wins.isNotEmpty()) grossWin / wins.size else 0.0
        val avgLoss = if (losses.isNotEmpty()) grossLoss / losses.size else 0.0
        val profitFactor = when {
            grossLoss > 1e-6 -> grossWin / grossLoss
            grossWin > 0.0 -> 99.9
            else -> 0.0
        }
        val payoff = if (avgLoss > 1e-6) avgWin / avgLoss else if (avgWin > 0.0) 9.9 else 0.0
        val expectancy = if (totalClosed > 0) (grossWin - grossLoss) / totalClosed else 0.0
        val best = allClosedExits.maxByOrNull { it.pnlMyr }
        val worst = allClosedExits.minByOrNull { it.pnlMyr }

        val stats = TradePerformanceStats(
            hasFillData = true,
            totalClosedExits = totalClosed,
            winningExits = wins.size,
            losingExits = losses.size,
            winRatePct = winRate,
            profitFactor = profitFactor,
            payoffRatio = payoff,
            expectancyMyr = expectancy,
            avgWinMyr = avgWin,
            avgLossMyr = avgLoss,
            avgHoldDaysAll = if (totalClosed > 0) allClosedExits.sumOf { it.holdDays } / totalClosed else 0.0,
            avgHoldDaysWin = if (wins.isNotEmpty()) wins.sumOf { it.holdDays } / wins.size else 0.0,
            avgHoldDaysLoss = if (losses.isNotEmpty()) losses.sumOf { it.holdDays } / losses.size else 0.0,
            bestExitLabel = best?.label.orEmpty(),
            bestExitPnlMyr = best?.pnlMyr ?: 0.0,
            worstExitLabel = worst?.label.orEmpty(),
            worstExitPnlMyr = worst?.pnlMyr ?: 0.0,
            splitsDetectedCount = totalSplits
        )

        return FifoRunResult(symbolSummaries, enrichedChron, stats)
    }

    /**
     * Automatically solves the exact reverse-split integer factor N (e.g., 1:4, 1:5) by forward-simulating
     * post-split share inventory: eliminates any N that produces negative inventory and prefers exact zero-hits.
     */
    private fun solveReverseSplitFactor(
        sub: List<TradeFillRecord>,
        jumpIdx: Int,
        preQty: Double,
        ratio: Double
    ): Int? {
        val candidates = REV_SPLIT_CANDIDATES.filter { n -> abs(ratio - n) / n <= 0.42 }
        if (candidates.isEmpty()) return null

        data class Scored(val zeroPenalty: Int, val ratioErr: Double, val factor: Int)
        val feasible = ArrayList<Scored>()

        for (n in candidates) {
            var q = floor(preQty / n.toDouble())
            var minQ = q
            var hitZero = false
            for (k in jumpIdx until sub.size) {
                val f = sub[k]
                q += if (f.isBuy) f.quantity else -f.quantity
                if (q < minQ) minQ = q
                if (abs(q) < 1e-4) hitZero = true
            }
            if (minQ >= -0.01) {
                feasible.add(Scored(if (hitZero) 0 else 1, abs(ratio - n) / n.toDouble(), n))
            }
        }
        return feasible.minWithOrNull(compareBy<Scored> { it.zeroPenalty }.thenBy { it.ratioErr })?.factor
            ?: candidates.minByOrNull { n -> abs(ratio - n) / n.toDouble() }
    }

    private fun solveForwardSplitFactor(ratio: Double): Int? {
        val inv = 1.0 / ratio
        val candidates = FWD_SPLIT_CANDIDATES.filter { n -> abs(inv - n) / n <= 0.40 }
        return candidates.minByOrNull { n -> abs(inv - n) / n.toDouble() }
    }

    // =========================================================================
    // UNIFIED HOLDINGS + OPTIONS + CURRENCIES + INSIGHTS
    // =========================================================================

    private data class HoldingsBuildResult(
        val holdings: List<HoldingPosition>,
        val openHoldings: List<HoldingPosition>
    )

    private fun buildUnifiedHoldings(
        chronTx: List<PortfolioTransaction>,
        fifoResult: FifoRunResult,
        fxRatesToMyr: Map<String, Double>,
        liveQuotes: Map<String, LiveQuote>,
        activeOptionsByUnderlying: Map<String, List<OptionContractSummary>>
    ): HoldingsBuildResult {
        val txByKey = chronTx
            .filter { it.underlying.isNotBlank() }
            .groupBy { "${it.currency}:${it.underlying}" }

        val allKeys = LinkedHashSet<String>()
        allKeys.addAll(fifoResult.bySymbol.keys)
        allKeys.addAll(txByKey.keys)

        val positions = ArrayList<HoldingPosition>(allKeys.size)

        for (key in allKeys) {
            val fifo = fifoResult.bySymbol[key]
            val txList = txByKey[key].orEmpty()
            val parts = key.split(":", limit = 2)
            val ccy = fifo?.currency ?: parts.firstOrNull().orEmpty()
            val und = fifo?.symbol ?: parts.getOrNull(1).orEmpty()
            if (ccy.isEmpty() || und.isEmpty()) continue

            val fx = fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0
            val market = fifo?.market?.ifBlank { inferMarketFromCurrency(ccy) } ?: inferMarketFromCurrency(ccy)
            val displayName = fifo?.name?.ifBlank { null }
                ?: txList.lastOrNull { it.symbol == und && it.name.isNotBlank() }?.name
                ?: txList.lastOrNull { it.name.isNotBlank() }?.name
                ?: und

            var optBuys = 0.0
            var optSells = 0.0
            var grossDiv = 0.0
            var tax = 0.0
            var fees = 0.0
            var otherInc = 0.0
            var txTurnover = 0.0
            var txEqBuys = 0.0
            var txEqSells = 0.0
            var txBuyCnt = 0
            var txSellCnt = 0
            var hasMoneyMarket = false

            for (tx in txList) {
                if (tx.type.contains("Fund Subscription", ignoreCase = true) ||
                    tx.type.contains("Fund Redemption", ignoreCase = true) ||
                    displayName.contains("Money Market", ignoreCase = true) ||
                    displayName.contains("Cash Fund", ignoreCase = true) ||
                    displayName.contains("Islamic Income Fund", ignoreCase = true)
                ) {
                    hasMoneyMarket = true
                }
                when (tx.category) {
                    TransactionCategory.EQUITY_BUY, TransactionCategory.ASSIGNMENT_BUY -> {
                        txEqBuys += tx.amount
                        txBuyCnt++
                        txTurnover += abs(tx.amount)
                    }
                    TransactionCategory.EQUITY_SELL, TransactionCategory.ASSIGNMENT_SELL -> {
                        txEqSells += tx.amount
                        txSellCnt++
                        txTurnover += abs(tx.amount)
                    }
                    TransactionCategory.OPTION_BUY -> {
                        optBuys += tx.amount
                        txTurnover += abs(tx.amount)
                    }
                    TransactionCategory.OPTION_SELL -> {
                        optSells += tx.amount
                        txTurnover += abs(tx.amount)
                    }
                    TransactionCategory.DIVIDEND_INCOME -> grossDiv += tx.amount
                    TransactionCategory.OTHER_INCOME -> otherInc += tx.amount
                    TransactionCategory.WITHHOLDING_TAX -> tax += tx.amount
                    TransactionCategory.EXECUTION_FEE, TransactionCategory.ACCOUNT_FEE -> fees += tx.amount
                    else -> Unit
                }
            }

            val optionsNet = optSells + optBuys
            val netDivs = grossDiv + tax + otherInc
            val yahooTicker = if (hasMoneyMarket) "" else toYahooTicker(und, ccy, market)
            val quote = if (yahooTicker.isNotBlank()) liveQuotes[yahooTicker] else null

            val qty = fifo?.endQty ?: 0.0
            val isOpen = qty > 1e-6
            val costBasis = fifo?.endCostBasis ?: 0.0
            val avgCost = fifo?.avgCost ?: 0.0
            val currentPx = when {
                quote != null && quote.price > 0.0 -> quote.price
                fifo != null && fifo.lastFillPrice > 0.0 -> fifo.lastFillPrice
                else -> 0.0
            }
            val mv = if (isOpen) qty * currentPx else 0.0
            val unrl = if (isOpen) mv - costBasis else 0.0
            val unrlPct = if (isOpen && costBasis > 1e-6) (unrl / costBasis) * 100.0 else 0.0
            val dayPnl = if (isOpen && quote != null) qty * quote.dayChangeAbs else 0.0
            val dayPct = if (isOpen && quote != null) quote.dayChangePct else 0.0

            val realizedPnl = fifo?.realizedPnl ?: run {
                // Money market or fallback when Tab 2 has no fills for this symbol
                if (hasMoneyMarket) txEqBuys + txEqSells else 0.0
            }

            val totalPnl = realizedPnl + unrl + optionsNet + netDivs + fees
            val activeOptCount = if (ccy == "USD") activeOptionsByUnderlying[und]?.size ?: 0 else 0
            val bucket = classifyStrategyBucket(
                currency = ccy,
                underlying = und,
                name = displayName,
                hasMoneyMarket = hasMoneyMarket,
                hasOptions = (optBuys != 0.0 || optSells != 0.0),
                hasEquity = (fifo != null || txBuyCnt > 0 || txSellCnt > 0)
            )

            val recentFills = (fifo?.fills ?: emptyList()).takeLast(10).asReversed()
            val firstDate = listOfNotNull(fifo?.firstDate, txList.firstOrNull()?.dateIso).minOrNull().orEmpty()
            val lastDate = listOfNotNull(fifo?.lastDate, txList.lastOrNull()?.dateIso).maxOrNull().orEmpty()

            positions.add(
                HoldingPosition(
                    key = key,
                    currency = ccy,
                    market = market,
                    underlying = und,
                    yahooTicker = yahooTicker,
                    displayName = displayName,
                    strategyBucket = bucket,
                    fxToMyr = fx,
                    isOpen = isOpen,
                    quantity = qty,
                    avgCostNative = avgCost,
                    costBasisNative = costBasis,
                    currentPriceNative = currentPx,
                    isLiveQuote = isOpen && quote != null,
                    dayChangePct = dayPct,
                    dayPnlNative = dayPnl,
                    marketValueNative = mv,
                    unrealizedPnlNative = unrl,
                    unrealizedPnlPct = unrlPct,
                    realizedPnlNative = realizedPnl,
                    optionsNetNative = optionsNet,
                    netDividendsNative = netDivs,
                    totalFeesNative = fees,
                    totalPnlNative = totalPnl,
                    weightPctOfNav = 0.0,
                    buyCount = fifo?.buyCount ?: txBuyCnt,
                    sellCount = fifo?.sellCount ?: txSellCnt,
                    winExits = fifo?.winExits ?: 0,
                    lossExits = fifo?.lossExits ?: 0,
                    avgHoldDays = fifo?.avgHoldDays,
                    activeOptionCount = activeOptCount,
                    splitNotes = fifo?.splitNotes ?: emptyList(),
                    grossTurnoverNative = txTurnover,
                    firstDate = firstDate,
                    lastDate = lastDate,
                    recentFills = recentFills
                )
            )
        }

        val open = positions.filter { it.isOpen }.sortedByDescending { it.marketValueMyr }
        val sortedAll = positions.sortedWith(
            compareByDescending<HoldingPosition> { it.isOpen }
                .thenByDescending { it.marketValueMyr }
                .thenByDescending { abs(it.totalPnlMyr) }
        )
        return HoldingsBuildResult(sortedAll, open)
    }

    private fun buildCurrencySummaries(
        chronTx: List<PortfolioTransaction>,
        holdings: List<HoldingPosition>,
        fxRatesToMyr: Map<String, Double>
    ): List<CurrencyAccountSummary> {
        val byCcyTx = chronTx.groupBy { it.currency }
        val byCcyHoldings = holdings.groupBy { it.currency }
        val order = listOf("MYR", "USD", "CNH", "HKD", "SGD")
        val keys = (byCcyTx.keys + byCcyHoldings.keys).sortedWith(
            compareBy<String> { c -> order.indexOf(c).let { if (it < 0) 99 else it } }.thenBy { it }
        )

        return keys.map { ccy ->
            val list = byCcyTx[ccy].orEmpty()
            val hList = byCcyHoldings[ccy].orEmpty()
            val openH = hList.filter { it.isOpen }
            val fx = fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0
            val cashBal = list.asReversed().firstNotNullOfOrNull { it.balance } ?: list.sumOf { it.amount }

            var dep = 0.0
            var wd = 0.0
            var fxFlow = 0.0
            var optNet = 0.0
            var grossDiv = 0.0
            var tax = 0.0
            var execFee = 0.0
            var acctFee = 0.0
            var intr = 0.0
            var turnover = 0.0
            var tradeCnt = 0

            for (tx in list) {
                when (tx.category) {
                    TransactionCategory.DEPOSIT -> dep += tx.amount
                    TransactionCategory.WITHDRAWAL -> wd += tx.amount
                    TransactionCategory.FX_EXCHANGE -> fxFlow += tx.amount
                    TransactionCategory.EQUITY_BUY,
                    TransactionCategory.EQUITY_SELL,
                    TransactionCategory.ASSIGNMENT_BUY,
                    TransactionCategory.ASSIGNMENT_SELL -> {
                        turnover += abs(tx.amount)
                        tradeCnt++
                    }
                    TransactionCategory.OPTION_BUY, TransactionCategory.OPTION_SELL -> {
                        optNet += tx.amount
                        turnover += abs(tx.amount)
                        tradeCnt++
                    }
                    TransactionCategory.DIVIDEND_INCOME, TransactionCategory.OTHER_INCOME -> grossDiv += tx.amount
                    TransactionCategory.WITHHOLDING_TAX -> tax += tx.amount
                    TransactionCategory.EXECUTION_FEE -> execFee += tx.amount
                    TransactionCategory.ACCOUNT_FEE -> acctFee += tx.amount
                    TransactionCategory.INTEREST_EXPENSE -> intr += tx.amount
                    else -> Unit
                }
            }

            val mvNative = openH.sumOf { it.marketValueNative }
            val costNative = openH.sumOf { it.costBasisNative }
            val unrlNative = openH.sumOf { it.unrealizedPnlNative }
            val realNative = hList.sumOf { it.realizedPnlNative }
            val bps = if (turnover > 0.0) (abs(execFee) / turnover) * 10_000.0 else 0.0

            CurrencyAccountSummary(
                currency = ccy,
                marketLabel = inferMarketFromCurrency(ccy),
                fxToMyr = fx,
                cashBalance = cashBal,
                cashBalanceMyr = cashBal * fx,
                holdingsMarketValueNative = mvNative,
                holdingsMarketValueMyr = mvNative * fx,
                holdingsCostBasisNative = costNative,
                unrealizedPnlNative = unrlNative,
                unrealizedPnlMyr = unrlNative * fx,
                realizedPnlNative = realNative,
                realizedPnlMyr = realNative * fx,
                openPositionCount = openH.size,
                deposits = dep,
                withdrawals = wd,
                fxNetInflow = fxFlow,
                optionsNet = optNet,
                grossDividends = grossDiv,
                withholdingTax = tax,
                executionFees = execFee,
                accountFees = acctFee,
                interestExpense = intr,
                grossTurnover = turnover,
                tradeCount = tradeCnt,
                effectiveFeeBps = bps
            )
        }
    }

    private fun buildOptionsDesk(
        chronTx: List<PortfolioTransaction>,
        fillsChron: List<TradeFillRecord>,
        evalDate: LocalDate,
        liveQuotes: Map<String, LiveQuote>,
        openQtyByUnderlyingUsd: Map<String, Double>
    ): OptionsDeskSummary {
        data class Acc(
            val info: ParsedOptionInfo,
            var name: String = "",
            var sellCnt: Int = 0,
            var buyCnt: Int = 0,
            var grossSold: Double = 0.0,
            var grossBought: Double = 0.0,
            var fees: Double = 0.0,
            var assigned: Boolean = false,
            var expiredZeroClosed: Boolean = false,
            var lastDate: String = ""
        )

        val map = LinkedHashMap<String, Acc>()
        for (tx in chronTx) {
            val info = tx.optionInfo ?: continue
            val acc = map.getOrPut(info.rawSymbol) { Acc(info = info, name = tx.name) }
            if (acc.name.isBlank() && tx.name.isNotBlank()) acc.name = tx.name
            acc.lastDate = tx.dateIso
            when (tx.category) {
                TransactionCategory.OPTION_SELL -> {
                    acc.sellCnt++
                    acc.grossSold += tx.amount
                }
                TransactionCategory.OPTION_BUY -> {
                    acc.buyCnt++
                    acc.grossBought += tx.amount
                }
                TransactionCategory.EXECUTION_FEE -> {
                    if (tx.type.contains("Option", ignoreCase = true)) acc.fees += tx.amount
                }
                TransactionCategory.ASSIGNMENT_BUY, TransactionCategory.ASSIGNMENT_SELL -> {
                    acc.assigned = true
                }
                else -> Unit
            }
        }

        // Mark explicitly expired-at-$0 options from Tab 2 fills
        for (f in fillsChron) {
            val info = f.optionInfo ?: continue
            if (f.isExpirationZero) {
                map[info.rawSymbol]?.expiredZeroClosed = true
            }
        }

        val contracts = map.values.map { acc ->
            val netPnl = acc.grossSold + acc.grossBought + acc.fees
            val dte = ChronoUnit.DAYS.between(evalDate, acc.info.expiryDate)
            val isOpen = dte >= 0 && acc.sellCnt != acc.buyCnt && !acc.assigned && !acc.expiredZeroClosed
            val isShort = acc.sellCnt > acc.buyCnt
            val openQty = abs(acc.sellCnt - acc.buyCnt).coerceAtLeast(1)

            val yt = toYahooTicker(acc.info.underlying, "USD", "US")
            val spot = liveQuotes[yt]?.price
            val distPct = if (spot != null && spot > 0.0) {
                // Positive = OTM cushion (safe for short seller), Negative = ITM (assignment risk)
                if (acc.info.isCall) ((acc.info.strike - spot) / spot) * 100.0
                else ((spot - acc.info.strike) / spot) * 100.0
            } else null
            val isItm = isOpen && distPct != null && distPct < 0.0
            val sharesHeld = openQtyByUnderlyingUsd[acc.info.underlying] ?: 0.0

            OptionContractSummary(
                symbol = acc.info.rawSymbol,
                underlying = acc.info.underlying,
                name = acc.name.ifBlank { "${acc.info.underlying} ${acc.info.expiryDate} ${acc.info.strike}${acc.info.typeCode}" },
                expiryDate = acc.info.expiryDate,
                expiryIso = acc.info.expiryDate.toString(),
                isCall = acc.info.isCall,
                strike = acc.info.strike,
                sellCount = acc.sellCnt,
                buyCount = acc.buyCnt,
                grossSold = acc.grossSold,
                grossBought = acc.grossBought,
                fees = acc.fees,
                netPnl = netPnl,
                assigned = acc.assigned,
                isShort = isShort,
                isOpen = isOpen,
                daysToExpiry = dte,
                notionalExposure = acc.info.contractNotional * openQty,
                lastTradeDate = acc.lastDate,
                underlyingSpotPrice = spot,
                distancePctFromStrike = distPct,
                isItm = isItm,
                underlyingSharesHeld = sharesHeld
            )
        }

        val openContracts = contracts
            .filter { it.isOpen }
            .sortedWith(compareBy<OptionContractSummary> { it.expiryIso }.thenBy { it.underlying })
        val closedContracts = contracts.filter { !it.isOpen }
        val closedWins = closedContracts.count { it.netPnl > 0.0 }
        val closedLosses = closedContracts.count { it.netPnl <= 0.0 }
        val winRate = if (closedContracts.isNotEmpty()) (closedWins.toDouble() / closedContracts.size) * 100.0 else 0.0

        val byUnderlying = contracts
            .groupBy { it.underlying }
            .map { (und, list) ->
                val closed = list.filter { !it.isOpen }
                OptionUnderlyingScore(
                    underlying = und,
                    totalContracts = list.size,
                    openContracts = list.count { it.isOpen },
                    closedWins = closed.count { it.netPnl > 0.0 },
                    closedLosses = closed.count { it.netPnl <= 0.0 },
                    assignedCount = list.count { it.assigned },
                    callsNetPnl = list.filter { it.isCall }.sumOf { it.netPnl },
                    putsNetPnl = list.filter { !it.isCall }.sumOf { it.netPnl },
                    totalNetPnl = list.sumOf { it.netPnl },
                    totalFees = list.sumOf { it.fees }
                )
            }
            .sortedByDescending { it.totalNetPnl }

        return OptionsDeskSummary(
            totalContracts = contracts.size,
            openContractsCount = openContracts.size,
            closedContractsCount = closedContracts.size,
            closedWins = closedWins,
            closedLosses = closedLosses,
            winRatePct = winRate,
            assignedCount = contracts.count { it.assigned },
            grossPremiumSoldUsd = contracts.sumOf { it.grossSold },
            grossBoughtBackUsd = contracts.sumOf { it.grossBought },
            optionFeesUsd = contracts.sumOf { it.fees },
            netOptionPnlUsd = contracts.sumOf { it.netPnl },
            callsNetPnlUsd = contracts.filter { it.isCall }.sumOf { it.netPnl },
            putsNetPnlUsd = contracts.filter { !it.isCall }.sumOf { it.netPnl },
            activePutCollateralUsd = openContracts.filter { !it.isCall && it.isShort }.sumOf { it.notionalExposure },
            activeCallNotionalUsd = openContracts.filter { it.isCall && it.isShort }.sumOf { it.notionalExposure },
            openItmCount = openContracts.count { it.isItm },
            openContracts = openContracts,
            allContracts = contracts.sortedByDescending { it.lastTradeDate },
            byUnderlying = byUnderlying
        )
    }

    private fun buildMonthlyMetrics(
        chronTx: List<PortfolioTransaction>,
        enrichedFills: List<TradeFillRecord>,
        fxRatesToMyr: Map<String, Double>
    ): List<MonthlyPortfolioMetric> {
        val byMonthTx = chronTx.groupBy { it.yearMonth }
        val realizedByMonth = HashMap<String, Double>()
        for (f in enrichedFills) {
            val r = f.realizedPnlNative ?: continue
            val fx = fxRatesToMyr[f.currency] ?: DEFAULT_FX_TO_MYR[f.currency] ?: 1.0
            realizedByMonth[f.yearMonth] = (realizedByMonth[f.yearMonth] ?: 0.0) + r * fx
        }

        val sortedMonths = (byMonthTx.keys + realizedByMonth.keys).sorted()
        val runningCash = HashMap<String, Double>()
        var cumFunded = 0.0
        var cumRealizedTotal = 0.0
        val out = ArrayList<MonthlyPortfolioMetric>(sortedMonths.size)

        for (ym in sortedMonths) {
            val list = byMonthTx[ym].orEmpty()
            var trades = 0
            var depMyr = 0.0
            var wdMyr = 0.0
            var optUsd = 0.0
            var optMyr = 0.0
            var netDivMyr = 0.0
            var frictionMyr = 0.0
            var feesAndIntMyr = 0.0
            var turnMyr = 0.0

            for (tx in list) {
                val fx = fxRatesToMyr[tx.currency] ?: DEFAULT_FX_TO_MYR[tx.currency] ?: 1.0
                if (tx.balance != null) {
                    runningCash[tx.currency] = tx.balance
                } else {
                    runningCash[tx.currency] = (runningCash[tx.currency] ?: 0.0) + tx.amount
                }
                if (tx.isExecution) {
                    trades++
                    turnMyr += abs(tx.amount) * fx
                }
                when (tx.category) {
                    TransactionCategory.DEPOSIT -> depMyr += tx.amount * fx
                    TransactionCategory.WITHDRAWAL -> wdMyr += tx.amount * fx
                    TransactionCategory.OPTION_BUY, TransactionCategory.OPTION_SELL -> {
                        if (tx.currency == "USD") optUsd += tx.amount
                        optMyr += tx.amount * fx
                    }
                    TransactionCategory.DIVIDEND_INCOME, TransactionCategory.OTHER_INCOME -> netDivMyr += tx.amount * fx
                    TransactionCategory.WITHHOLDING_TAX -> {
                        netDivMyr += tx.amount * fx
                        frictionMyr += tx.amount * fx
                    }
                    TransactionCategory.EXECUTION_FEE,
                    TransactionCategory.ACCOUNT_FEE,
                    TransactionCategory.INTEREST_EXPENSE -> {
                        frictionMyr += tx.amount * fx
                        feesAndIntMyr += tx.amount * fx
                    }
                    else -> Unit
                }
            }

            cumFunded += depMyr + wdMyr
            val realEqMyr = realizedByMonth[ym] ?: 0.0
            cumRealizedTotal += realEqMyr + optMyr + netDivMyr + feesAndIntMyr
            val endCashMyr = runningCash.entries.sumOf { (ccy, bal) ->
                bal * (fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0)
            }

            out.add(
                MonthlyPortfolioMetric(
                    yearMonth = ym,
                    tradeCount = trades,
                    depositsMyr = depMyr,
                    withdrawalsMyr = wdMyr,
                    cumulativeNetFundedMyr = cumFunded,
                    endCashMyr = endCashMyr,
                    realizedEquityMyr = realEqMyr,
                    cumulativeTotalRealizedMyr = cumRealizedTotal,
                    optionsNetUsd = optUsd,
                    optionsNetMyr = optMyr,
                    netDividendsMyr = netDivMyr,
                    totalFrictionMyr = frictionMyr,
                    grossTurnoverMyr = turnMyr
                )
            )
        }
        return out
    }

    private fun buildCadence(
        chronTx: List<PortfolioTransaction>,
        openHoldings: List<HoldingPosition>,
        monthlyMetrics: List<MonthlyPortfolioMetric>,
        fxRatesToMyr: Map<String, Double>,
        totalTurnoverMyr: Double,
        totalNavMyr: Double
    ): TradingCadenceSummary {
        val executions = chronTx.filter { it.isExecution }
        val dowOrder = listOf(
            DayOfWeek.MONDAY to "Mon",
            DayOfWeek.TUESDAY to "Tue",
            DayOfWeek.WEDNESDAY to "Wed",
            DayOfWeek.THURSDAY to "Thu",
            DayOfWeek.FRIDAY to "Fri",
            DayOfWeek.SATURDAY to "Sat",
            DayOfWeek.SUNDAY to "Sun"
        )
        val dowCounts = dowOrder
            .map { (dow, label) -> label to executions.count { it.timestamp.dayOfWeek == dow } }
            .filter { it.second > 0 || it.first in listOf("Mon", "Tue", "Wed", "Thu", "Fri") }

        var asiaAm = 0
        var asiaPm = 0
        var preUs = 0
        var usOpen = 0
        var usLate = 0
        var levTurnoverMyr = 0.0

        for (tx in executions) {
            when (tx.timestamp.hour) {
                in 8..12 -> asiaAm++
                in 13..17 -> asiaPm++
                in 18..20 -> preUs++
                in 21..23 -> usOpen++
                else -> usLate++
            }
            if (isLeveragedOrInverse(tx.underlying, tx.name)) {
                val fx = fxRatesToMyr[tx.currency] ?: DEFAULT_FX_TO_MYR[tx.currency] ?: 1.0
                levTurnoverMyr += abs(tx.amount) * fx
            }
        }

        val levNavMyr = openHoldings
            .filter { isLeveragedOrInverse(it.underlying, it.displayName) }
            .sumOf { it.marketValueMyr }
        val levNavPct = if (totalNavMyr > 0.0) (levNavMyr / totalNavMyr) * 100.0 else 0.0

        val latest = monthlyMetrics.lastOrNull()
        val peak = monthlyMetrics.maxByOrNull { it.tradeCount }
        val avgMonthly = if (monthlyMetrics.isNotEmpty()) monthlyMetrics.sumOf { it.tradeCount }.toDouble() / monthlyMetrics.size else 0.0
        val avgTicket = if (executions.isNotEmpty()) totalTurnoverMyr / executions.size else 0.0
        val levTurnPct = if (totalTurnoverMyr > 0.0) (levTurnoverMyr / totalTurnoverMyr) * 100.0 else 0.0

        return TradingCadenceSummary(
            dayOfWeekCounts = dowCounts,
            sessionCounts = listOf(
                "US Open (21-24h)" to usOpen,
                "Asia AM (08-12h)" to asiaAm,
                "Asia PM (13-17h)" to asiaPm,
                "US Late (00-07h)" to usLate,
                "Pre-US (18-20h)" to preUs
            ),
            avgMonthlyTrades = avgMonthly,
            latestMonthTrades = latest?.tradeCount ?: 0,
            latestMonthLabel = latest?.yearMonth.orEmpty(),
            peakMonthTrades = peak?.tradeCount ?: 0,
            peakMonthLabel = peak?.yearMonth.orEmpty(),
            avgTicketMyr = avgTicket,
            leveragedEtfTurnoverSharePct = levTurnPct,
            leveragedEtfNavSharePct = levNavPct
        )
    }

    private fun buildInsights(
        hasFillData: Boolean,
        netFundedMyr: Double,
        totalNavMyr: Double,
        totalCashMyr: Double,
        totalNetReturnMyr: Double,
        totalNetReturnPct: Double,
        equityRealizedPnlMyr: Double,
        equityUnrealizedPnlMyr: Double,
        fxAndOtherMyr: Double,
        totalFrictionMyr: Double,
        totalExecutionFeesMyr: Double,
        totalAccountFeesMyr: Double,
        totalInterestExpenseMyr: Double,
        totalGrossDividendsMyr: Double,
        totalWithholdingTaxMyr: Double,
        totalNetDividendsMyr: Double,
        overallBps: Double,
        currencies: List<CurrencyAccountSummary>,
        holdings: List<HoldingPosition>,
        openHoldings: List<HoldingPosition>,
        optionsDesk: OptionsDeskSummary,
        tradeStats: TradePerformanceStats,
        monthlyMetrics: List<MonthlyPortfolioMetric>,
        cadence: TradingCadenceSummary,
        usdToMyr: Double
    ): List<PortfolioInsight> {
        val list = ArrayList<PortfolioInsight>()

        // 1. Live Portfolio Total Return & Driver Attribution
        if (hasFillData && netFundedMyr > 0.0) {
            val sev = when {
                totalNetReturnPct >= 10.0 -> InsightSeverity.POSITIVE
                totalNetReturnPct >= 0.0 -> InsightSeverity.INFO
                else -> InsightSeverity.ALERT
            }
            val fxNote = if (fxAndOtherMyr < -1_000.0) {
                " MYR strengthening created ~RM${fmt0(abs(fxAndOtherMyr))} FX translation headwind."
            } else if (fxAndOtherMyr > 1_000.0) {
                " FX tailwind added +RM${fmt0(fxAndOtherMyr)}."
            } else ""
            list.add(
                PortfolioInsight(
                    id = "nav_total_return",
                    category = "Performance",
                    severity = sev,
                    title = "Total Portfolio Return: ${fmtSignedMyr(totalNetReturnMyr)} (${String.format(Locale.US, "%+.1f%%", totalNetReturnPct)})",
                    metricBadge = "NAV RM${fmt0(totalNavMyr)}",
                    detail = "Equity realized ${fmtSignedMyr(equityRealizedPnlMyr)}, open unrealized ${fmtSignedMyr(equityUnrealizedPnlMyr)}, options & net dividends +RM${fmt0(totalNetDividendsMyr + optionsDesk.netOptionPnlUsd * usdToMyr)}.$fxNote"
                )
            )
        }

        // 2. Live ITM Options Assignment Radar (highest urgency if any ITM!)
        if (optionsDesk.openContractsCount > 0) {
            val itmList = optionsDesk.openContracts.filter { it.isItm }
            val soonest = optionsDesk.openContracts.first()
            val usdCash = currencies.firstOrNull { it.currency == "USD" }?.cashBalance ?: 0.0
            if (itmList.isNotEmpty()) {
                val itmStr = itmList.take(3).joinToString(", ") { c ->
                    val cov = if (c.isCall) (if (c.isCoveredCall) " covered" else " (${c.underlyingSharesHeld.toInt()}sh)") else ""
                    "${c.underlying} $${String.format(Locale.US, "%.2f", c.strike)}${if (c.isCall) "C" else "P"} (${String.format(Locale.US, "%.1f%%", abs(c.distancePctFromStrike ?: 0.0))} ITM$cov)"
                }
                list.add(
                    PortfolioInsight(
                        id = "itm_options_alert",
                        category = "Options",
                        severity = InsightSeverity.ALERT,
                        title = "${itmList.size} Active Option${if (itmList.size > 1) "s" else ""} Currently In-The-Money",
                        metricBadge = "Next Exp ${soonest.daysToExpiry}d",
                        detail = "$itmStr. Short put collateral is $${fmt0(optionsDesk.activePutCollateralUsd)} vs $${fmt0(usdCash)} USD cash."
                    )
                )
            } else {
                list.add(
                    PortfolioInsight(
                        id = "open_options_radar",
                        category = "Options",
                        severity = if (soonest.daysToExpiry <= 4) InsightSeverity.WATCH else InsightSeverity.INFO,
                        title = "${optionsDesk.openContractsCount} Active Short Options — All OTM (Next Exp ${soonest.daysToExpiry}d)",
                        metricBadge = "$${fmt0(optionsDesk.activePutCollateralUsd)} Put Risk",
                        detail = "Next expiry: ${soonest.underlying} ${soonest.expiryIso} $${String.format(Locale.US, "%.2f", soonest.strike)}${if (soonest.isCall) "C" else "P"}. USD cash reserve is $${fmt0(usdCash)}."
                    )
                )
            }
        }

        // 3. Equity Trading Edge (Win Rate, Profit Factor, Expectancy & Disposition Effect)
        if (tradeStats.hasFillData && tradeStats.totalClosedExits >= 5) {
            val sev = when {
                tradeStats.profitFactor >= 1.35 && tradeStats.expectancyMyr > 0 -> InsightSeverity.POSITIVE
                tradeStats.profitFactor >= 1.0 -> InsightSeverity.INFO
                else -> InsightSeverity.ALERT
            }
            val dispNote = if (tradeStats.avgHoldDaysLoss > tradeStats.avgHoldDaysWin * 1.35) {
                " Watch disposition effect: losers held ${String.format(Locale.US, "%.0fd", tradeStats.avgHoldDaysLoss)} vs winners ${String.format(Locale.US, "%.0fd", tradeStats.avgHoldDaysWin)}."
            } else {
                " Balanced holding discipline: winners ${String.format(Locale.US, "%.0fd", tradeStats.avgHoldDaysWin)} vs losers ${String.format(Locale.US, "%.0fd", tradeStats.avgHoldDaysLoss)}."
            }
            list.add(
                PortfolioInsight(
                    id = "trade_edge",
                    category = "Trading Edge",
                    severity = sev,
                    title = "Equity Trade Edge: ${String.format(Locale.US, "%.1f%%", tradeStats.winRatePct)} WR • ${String.format(Locale.US, "%.2f", tradeStats.profitFactor)} Profit Factor",
                    metricBadge = "${fmtSignedMyr(tradeStats.expectancyMyr)} / Exit",
                    detail = "${tradeStats.winningExits}W / ${tradeStats.losingExits}L across ${tradeStats.totalClosedExits} closed FIFO exits. Avg win +RM${fmt0(tradeStats.avgWinMyr)} vs avg loss -RM${fmt0(tradeStats.avgLossMyr)} (${String.format(Locale.US, "%.2fx", tradeStats.payoffRatio)} payoff).$dispNote"
                )
            )
        }

        // 4. Options Wheel Win Rate & Income Momentum
        if (optionsDesk.totalContracts > 0) {
            val recent2m = monthlyMetrics.takeLast(2).sumOf { it.optionsNetUsd }
            list.add(
                PortfolioInsight(
                    id = "options_engine",
                    category = "Options",
                    severity = if (optionsDesk.netOptionPnlUsd > 0 && optionsDesk.winRatePct >= 75.0) InsightSeverity.POSITIVE else InsightSeverity.INFO,
                    title = "Options Wheel Engine: ${String.format(Locale.US, "%.1f%%", optionsDesk.winRatePct)} Win Rate (${fmtSignedUsd(optionsDesk.netOptionPnlUsd)})",
                    metricBadge = "${optionsDesk.closedWins}W / ${optionsDesk.closedLosses}L",
                    detail = "Calls ${fmtSignedUsd(optionsDesk.callsNetPnlUsd)} vs Puts ${fmtSignedUsd(optionsDesk.putsNetPnlUsd)} across ${optionsDesk.closedContractsCount} closed contracts (${optionsDesk.assignedCount} assigned). Last 2M added ${fmtSignedUsd(recent2m)}."
                )
            )
        }

        // 5. Open Unrealized Drawdown / Concentration Watch
        if (openHoldings.isNotEmpty()) {
            val worstOpen = openHoldings.minByOrNull { it.unrealizedPnlMyr }
            val bestOpen = openHoldings.maxByOrNull { it.unrealizedPnlMyr }
            val top5Share = openHoldings.take(5).sumOf { it.weightPctOfNav }
            if (worstOpen != null && worstOpen.unrealizedPnlPct <= -10.0) {
                val cnhUnrl = currencies.firstOrNull { it.currency == "CNH" }?.unrealizedPnlMyr ?: 0.0
                val cnhNote = if (cnhUnrl < -2_000.0) " China A-Share ETFs account for ${fmtSignedMyr(cnhUnrl)} unrealized." else ""
                list.add(
                    PortfolioInsight(
                        id = "open_drawdown_watch",
                        category = "Risk",
                        severity = InsightSeverity.WATCH,
                        title = "Largest Open Drag: ${worstOpen.underlying} (${String.format(Locale.US, "%.1f%%", worstOpen.unrealizedPnlPct)})",
                        metricBadge = fmtSignedMyr(worstOpen.unrealizedPnlMyr),
                        detail = "${worstOpen.displayName} is ${fmtSignedMyr(worstOpen.unrealizedPnlMyr)} below avg cost, while best open winner is ${bestOpen?.underlying ?: "—"} (${fmtSignedMyr(bestOpen?.unrealizedPnlMyr ?: 0.0)}).$cnhNote Top-5 holdings represent ${String.format(Locale.US, "%.0f%%", top5Share)} of NAV."
                    )
                )
            }
        }

        // 6. Leveraged ETF NAV & Turnover Risk
        if (cadence.leveragedEtfNavSharePct >= 15.0 || cadence.leveragedEtfTurnoverSharePct >= 45.0) {
            list.add(
                PortfolioInsight(
                    id = "leveraged_exposure",
                    category = "Allocation",
                    severity = if (cadence.leveragedEtfNavSharePct >= 30.0) InsightSeverity.WATCH else InsightSeverity.INFO,
                    title = "Leveraged/Inverse ETFs: ${String.format(Locale.US, "%.0f%%", cadence.leveragedEtfNavSharePct)} of NAV • ${String.format(Locale.US, "%.0f%%", cadence.leveragedEtfTurnoverSharePct)} of Turnover",
                    metricBadge = "${tradeStats.splitsDetectedCount} Splits Adj.",
                    detail = "Active tactical trading averages ${String.format(Locale.US, "%.1f", cadence.avgMonthlyTrades)} fills/mo (latest ${cadence.latestMonthTrades}, peak ${cadence.peakMonthTrades}). Volatility decay & reverse splits make active profit-taking and covered calls critical."
                )
            )
        }

        // 7. Fee, Tax & Interest Friction Audit
        val highestBps = currencies.filter { it.grossTurnover > 5_000.0 }.maxByOrNull { it.effectiveFeeBps }
        val frictionPct = if (netFundedMyr > 0.0) abs(totalFrictionMyr) / netFundedMyr * 100.0 else 0.0
        list.add(
            PortfolioInsight(
                id = "friction_audit",
                category = "Friction",
                severity = if (frictionPct >= 6.0) InsightSeverity.WATCH else InsightSeverity.INFO,
                title = "Total Friction Drag: RM${fmt0(abs(totalFrictionMyr))} (${String.format(Locale.US, "%.1f%%", frictionPct)} of Funded)",
                metricBadge = "${String.format(Locale.US, "%.1f", overallBps)} bps Avg",
                detail = "Exec fees RM${fmt0(abs(totalExecutionFeesMyr))}, corp/portfolio fees RM${fmt0(abs(totalAccountFeesMyr))}, tax RM${fmt0(abs(totalWithholdingTaxMyr))}, interest RM${fmt0(abs(totalInterestExpenseMyr))}. " +
                    (highestBps?.let { "Costliest market: ${it.currency} at ${String.format(Locale.US, "%.1f", it.effectiveFeeBps)} bps." }.orEmpty())
            )
        )

        // 8. Best & Worst Overall Campaign (True Total P&L)
        val bestCamp = holdings.maxByOrNull { it.totalPnlMyr }
        val worstCamp = holdings.minByOrNull { it.totalPnlMyr }
        if (bestCamp != null && bestCamp.totalPnlMyr > 500.0) {
            list.add(
                PortfolioInsight(
                    id = "best_worst_campaign",
                    category = "Attribution",
                    severity = InsightSeverity.POSITIVE,
                    title = "Top All-In Winner: ${bestCamp.underlying} (${fmtSignedMyr(bestCamp.totalPnlMyr)})",
                    metricBadge = "Cash ${String.format(Locale.US, "%.1f%%", if (totalNavMyr > 0) totalCashMyr / totalNavMyr * 100.0 else 0.0)}",
                    detail = "${bestCamp.displayName} leads all-in P&L (realized + unrealized + options + divs − fees). Largest all-in drag: ${worstCamp?.underlying ?: "—"} (${fmtSignedMyr(worstCamp?.totalPnlMyr ?: 0.0)})."
                )
            )
        }

        // 9. Passive Dividend Efficiency
        if (totalGrossDividendsMyr > 100.0) {
            val usdAcc = currencies.firstOrNull { it.currency == "USD" }
            val usTaxPct = if (usdAcc != null && usdAcc.grossDividends > 10.0) abs(usdAcc.withholdingTax) / usdAcc.grossDividends * 100.0 else 0.0
            list.add(
                PortfolioInsight(
                    id = "div_efficiency",
                    category = "Income",
                    severity = InsightSeverity.POSITIVE,
                    title = "Net Dividends & Coupons: +RM${fmt0(totalNetDividendsMyr)}",
                    metricBadge = if (usTaxPct > 15.0) "US Tax ${String.format(Locale.US, "%.0f%%", usTaxPct)}" else "Low Tax",
                    detail = "Gross distributions RM${fmt0(totalGrossDividendsMyr)} minus RM${fmt0(abs(totalWithholdingTaxMyr))} withholding tax. MYR, HKD & CNH income avoids US 30% FATCA withholding."
                )
            )
        }

        return list
    }

    private fun resolveFxRates(
        chron: List<PortfolioTransaction>,
        externalFxToMyr: Map<String, Double>
    ): Pair<Map<String, Double>, String> {
        val rates = LinkedHashMap<String, Double>()
        rates["MYR"] = 1.0

        val ledgerPairs = LinkedHashMap<String, Double>()
        val crossPairs = LinkedHashMap<Pair<String, String>, Double>()
        val fxGroups = chron
            .filter { it.category == TransactionCategory.FX_EXCHANGE }
            .groupBy { it.creationTimeRaw to it.type }

        for ((_, grp) in fxGroups) {
            if (grp.size == 2) {
                val a = grp[0]
                val b = grp[1]
                if (a.currency != b.currency && a.amount * b.amount < 0.0) {
                    val v1 = abs(a.amount)
                    val v2 = abs(b.amount)
                    if (v1 > 1e-6 && v2 > 1e-6) {
                        when {
                            a.currency == "MYR" -> ledgerPairs[b.currency] = v1 / v2
                            b.currency == "MYR" -> ledgerPairs[a.currency] = v2 / v1
                            else -> {
                                crossPairs[a.currency to b.currency] = v2 / v1
                                crossPairs[b.currency to a.currency] = v1 / v2
                            }
                        }
                    }
                }
            }
        }

        for ((k, v) in DEFAULT_FX_TO_MYR) rates[k] = v
        for ((k, v) in ledgerPairs) if (v.isFinite() && v > 0.0) rates[k] = v

        var usedExternal = false
        for ((rawKey, v) in externalFxToMyr) {
            val k = rawKey.uppercase(Locale.US)
            if (v.isFinite() && v > 0.0) {
                rates[k] = v
                if (k == "CNY") rates["CNH"] = v
                usedExternal = true
            }
        }

        if (usedExternal && !externalFxToMyr.containsKey("HKD")) {
            val hkdPerUsd = crossPairs["USD" to "HKD"] ?: 7.80
            val usdMyr = rates["USD"] ?: 4.10
            if (hkdPerUsd in 7.5..8.1) rates["HKD"] = usdMyr / hkdPerUsd
        }

        val label = when {
            usedExternal && ledgerPairs.isNotEmpty() -> "BNM Live + Ledger FX"
            usedExternal -> "BNM Live FX"
            ledgerPairs.isNotEmpty() -> "Ledger Implied FX"
            else -> "Reference FX"
        }
        return rates to label
    }

    private fun inferMarketFromCurrency(ccy: String): String = when (ccy.uppercase(Locale.US)) {
        "MYR" -> "MY"
        "USD" -> "US"
        "CNH", "CNY" -> "A-Shares"
        "HKD" -> "HK"
        "SGD" -> "SG"
        else -> ccy
    }

    private fun classifyTransaction(type: String, amount: Double): TransactionCategory {
        val t = type.lowercase(Locale.US)
        return when {
            t.contains("bank transfer deposit") || t.contains("deposit") -> TransactionCategory.DEPOSIT
            t.contains("bank transfer withdrawal") || t.contains("withdrawal") -> TransactionCategory.WITHDRAWAL
            t.contains("currency exchange") -> TransactionCategory.FX_EXCHANGE
            t.contains("money transfer") -> TransactionCategory.INTERNAL_TRANSFER
            t.contains("withholding tax") || t.contains("dividend tax") -> TransactionCategory.WITHHOLDING_TAX
            (t.contains("margin") || t.contains("financing") || t.contains("debit")) && t.contains("interest") -> TransactionCategory.INTEREST_EXPENSE
            t.contains("portfolio fee") || t.contains("corporate action") -> TransactionCategory.ACCOUNT_FEE
            t.contains("fee") || t.contains("commission") || t.contains("stamp") -> TransactionCategory.EXECUTION_FEE
            t.contains("option") && t.contains("buy") -> TransactionCategory.OPTION_BUY
            t.contains("option") && t.contains("sell") -> TransactionCategory.OPTION_SELL
            (t.contains("assign") || t.contains("exercise")) && t.contains("buy") -> TransactionCategory.ASSIGNMENT_BUY
            (t.contains("assign") || t.contains("exercise")) && t.contains("sell") -> TransactionCategory.ASSIGNMENT_SELL
            t.contains("buy") || t.contains("subscription") -> TransactionCategory.EQUITY_BUY
            t.contains("sell") || t.contains("redemption") -> TransactionCategory.EQUITY_SELL
            t.contains("dividend") || t.contains("coupon") -> TransactionCategory.DIVIDEND_INCOME
            t.contains("cash in lieu") || t.contains("others") -> TransactionCategory.OTHER_INCOME
            amount < 0 -> TransactionCategory.EXECUTION_FEE
            else -> TransactionCategory.OTHER_INCOME
        }
    }

    private fun isLeveragedOrInverse(underlying: String, name: String): Boolean {
        if (underlying.uppercase(Locale.US) in KNOWN_LEVERAGED_TICKERS) return true
        val lower = name.lowercase(Locale.US)
        return LEVERAGED_KEYWORDS.any { lower.contains(it) }
    }

    private fun classifyStrategyBucket(
        currency: String,
        underlying: String,
        name: String,
        hasMoneyMarket: Boolean,
        hasOptions: Boolean,
        hasEquity: Boolean
    ): String {
        if (hasMoneyMarket) return "Cash & Money Market"
        return when (currency) {
            "MYR" -> if (name.contains("REIT", ignoreCase = true)) "MY REITs" else "MY Bursa Equities"
            "CNH", "CNY" -> "China A-Share ETFs"
            "HKD" -> "HK Tactical & Income ETFs"
            "SGD" -> "Singapore Equities/ETF"
            "USD" -> when {
                hasOptions && !hasEquity -> "US Pure Options"
                isLeveragedOrInverse(underlying, name) && hasOptions -> "US Leveraged + Wheel"
                isLeveragedOrInverse(underlying, name) -> "US Leveraged Tactical"
                hasOptions -> "US Core + Options"
                else -> "US Core & Commodities"
            }
            else -> "$currency Securities"
        }
    }

    private fun findCol(headers: List<String>, candidates: List<String>): Int {
        for (cand in candidates) {
            val exact = headers.indexOfFirst { it == cand }
            if (exact >= 0) return exact
        }
        for (cand in candidates) {
            val partial = headers.indexOfFirst { it.contains(cand) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun parseNumber(raw: String?): Double? {
        val clean = raw?.trim()?.replace(",", "")?.replace("$", "")?.trim().orEmpty()
        if (clean.isEmpty() || clean == "--" || clean == "-") return null
        return clean.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    internal fun parseTxTimestamp(raw: String): LocalDateTime? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        for (fmt in TX_DATE_FORMATTERS) {
            val parsed = runCatching { LocalDateTime.parse(clean, fmt) }.getOrNull()
            if (parsed != null) return parsed
        }
        return runCatching { LocalDate.parse(clean).atStartOfDay() }.getOrNull()
    }

    internal fun parseFillTimestamp(raw: String): LocalDateTime? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val stripped = FILL_TIME_TZ_REGEX.matchEntire(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
        for (fmt in FILL_DATE_FORMATTERS) {
            val parsed = runCatching { LocalDateTime.parse(stripped, fmt) }.getOrNull()
            if (parsed != null) return parsed
        }
        return parseTxTimestamp(stripped)
    }

    private fun fmt0(v: Double): String = String.format(Locale.US, "%,.0f", v)

    private fun fmtSignedMyr(v: Double): String =
        "${if (v >= 0.0) "+" else "-"}RM${String.format(Locale.US, "%,.0f", abs(v))}"

    private fun fmtSignedUsd(v: Double): String =
        "${if (v >= 0.0) "+" else "-"}$${String.format(Locale.US, "%,.0f", abs(v))}"

    /** Fictional sample Transactions & Fills CSVs for zero-data UI preview. Contains ZERO real user data. */
    val SAMPLE_DEMO_TX_CSV: String = """
        Type,Symbol,Name,Fee,Balance,Currency,Creation Time
        ETFs Buy Fee,QQQM,Invesco NASDAQ 100 ETF,-1.50,"4,198.50",USD,12/20/26 22:45
        ETFs Buy Execution,QQQM,Invesco NASDAQ 100 ETF,-1200.00,"4,200.00",USD,12/20/26 22:45
        Option Sell Fee,QQQM270115C220000,QQQM 270115 220.00C,-1.25,"5,400.00",USD,12/18/26 23:10
        Option Sell Execution,QQQM270115C220000,QQQM 270115 220.00C,145.00,"5,401.25",USD,12/18/26 23:10
        Option Sell Fee,SPY270108P580000,SPY 270108 580.00P,-1.25,"5,256.25",USD,12/15/26 22:30
        Option Sell Execution,SPY270108P580000,SPY 270108 580.00P,210.00,"5,257.50",USD,12/15/26 22:30
        Dividend,1155,DEMO BANK,180.00,"2,680.00",MYR,12/10/26 11:00
        FATCA Withholding Tax,SPY,SPDR S&P 500 ETF,-9.00,"5,047.50",USD,12/05/26 16:40
        Cash Dividend,SPY,SPDR S&P 500 ETF,30.00,"5,056.50",USD,12/05/26 16:40
        Option Sell Fee,SPY261120P570000,SPY 261120 570.00P,-1.25,"5,026.50",USD,11/05/26 22:50
        Option Sell Execution,SPY261120P570000,SPY 261120 570.00P,185.00,"5,027.75",USD,11/05/26 22:50
        ETFs Sell Fee,SPY,SPDR S&P 500 ETF,-2.25,"4,842.75",USD,10/22/26 22:15
        ETFs Sell Execution,SPY,SPDR S&P 500 ETF,3200.00,"4,845.00",USD,10/22/26 22:15
        ETFs Buy Fee,SPY,SPDR S&P 500 ETF,-2.10,"1,645.00",USD,09/10/26 22:10
        ETFs Buy Execution,SPY,SPDR S&P 500 ETF,-2950.00,"1,647.10",USD,09/10/26 22:10
        Stock Buy Fee,1155,DEMO BANK,-8.50,"2,500.00",MYR,08/14/26 10:15
        Stock Buy Execution,1155,DEMO BANK,-6500.00,"2,508.50",MYR,08/14/26 10:15
        Currency Exchange,--,--,4597.10,"4,597.10",USD,08/02/26 09:30
        Currency Exchange,--,--,-19000.00,"9,008.50",MYR,08/02/26 09:30
        Bank Transfer Deposits,--,--,28008.50,"28,008.50",MYR,08/01/26 09:00
    """.trimIndent()

    val SAMPLE_DEMO_FILLS_CSV: String = """
        Symbol,Name,Side,Fill Qty,Fill Price,Fill Amount,Fill Time,Markets,Currency,Counterparty
        QQQM,Invesco NASDAQ 100 ETF,Buy,6,200.00,1200.00,"Dec 20, 2026 09:45:00 ET",US,USD,
        QQQM270115C220000,QQQM 270115 220.00C,Short Sell,1,1.45,145.00,"Dec 18, 2026 10:10:00 ET",US,USD,
        SPY270108P580000,SPY 270108 580.00P,Short Sell,1,2.10,210.00,"Dec 15, 2026 09:30:00 ET",US,USD,
        SPY261120P570000,SPY 261120 570.00P,Buy,1,0,0,"Nov 21, 2026 01:05:00 ET",US,USD,
        SPY261120P570000,SPY 261120 570.00P,Short Sell,1,1.85,185.00,"Nov 5, 2026 09:50:00 ET",US,USD,
        SPY,SPDR S&P 500 ETF,Sell,5,640.00,3200.00,"Oct 22, 2026 09:15:00 ET",US,USD,
        SPY,SPDR S&P 500 ETF,Buy,5,590.00,2950.00,"Sep 10, 2026 09:10:00 ET",US,USD,
        1155,DEMO BANK,Buy,650,10.00,6500.00,"Aug 14, 2026 10:15:00 MYT",MY,MYR,
    """.trimIndent()
}
