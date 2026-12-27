package com.seananalytics.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object PortfolioAnalyticsEngine {

    private val OCC_OPTION_REGEX = Regex("^([A-Z0-9]+?)(\\d{6})([CP])(\\d+)$")
    private val SHEET_ID_REGEX = Regex("/spreadsheets/d/([a-zA-Z0-9_-]{20,})")
    private val BARE_SHEET_ID_REGEX = Regex("^[a-zA-Z0-9_-]{20,}$")

    private val DATE_FORMATTERS = listOf(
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

    private val DEFAULT_FX_TO_MYR = mapOf(
        "MYR" to 1.0,
        "USD" to 4.05,
        "CNH" to 0.59,
        "CNY" to 0.59,
        "HKD" to 0.52,
        "SGD" to 3.12
    )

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
                        if (currentRow.any { it.isNotBlank() }) {
                            rows.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotBlank() }) {
                            rows.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow.toList())
            }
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

    fun analyzeCsv(
        csvText: String,
        sourceLabel: String,
        syncedAt: String,
        externalFxToMyr: Map<String, Double> = emptyMap(),
        referenceDate: LocalDate? = null
    ): PortfolioSnapshot {
        val grid = parseCsvToGrid(csvText)
        return analyzeGrid(
            grid = grid,
            sourceLabel = sourceLabel,
            syncedAt = syncedAt,
            externalFxToMyr = externalFxToMyr,
            referenceDate = referenceDate
        )
    }

    fun analyzeGrid(
        grid: List<List<String>>,
        sourceLabel: String,
        syncedAt: String,
        externalFxToMyr: Map<String, Double> = emptyMap(),
        referenceDate: LocalDate? = null
    ): PortfolioSnapshot {
        if (grid.size < 2) {
            throw IllegalArgumentException("Spreadsheet has no transaction rows (expected header + data rows).")
        }

        val headerRow = grid[0].map { it.trim().removePrefix("\uFEFF").lowercase(Locale.US) }
        val colType = findCol(headerRow, listOf("type", "transaction type", "action"))
        val colSymbol = findCol(headerRow, listOf("symbol", "ticker", "code"))
        val colName = findCol(headerRow, listOf("name", "description", "security"))
        val colAmount = findCol(headerRow, listOf("fee", "amount", "cashflow", "net amount"))
        val colBalance = findCol(headerRow, listOf("balance", "cash balance", "running balance"))
        val colCurrency = findCol(headerRow, listOf("currency", "ccy"))
        val colTime = findCol(headerRow, listOf("creation time", "time", "date", "timestamp", "trade time"))

        if (colType < 0 || colAmount < 0 || colCurrency < 0 || colTime < 0) {
            throw IllegalArgumentException(
                "Missing required columns. Expected Type, Symbol, Name, Fee/Amount, Balance, Currency, Creation Time."
            )
        }

        val dataRows = grid.subList(1, grid.size)
        val rawRowCount = dataRows.size

        // Detect file ordering (Moomoo exports newest-first; also handle oldest-first seamlessly)
        val firstTs = dataRows.firstNotNullOfOrNull { row ->
            parseTimestamp(row.getOrNull(colTime).orEmpty())
        }
        val lastTs = dataRows.asReversed().firstNotNullOfOrNull { row ->
            parseTimestamp(row.getOrNull(colTime).orEmpty())
        }
        val isDescendingSource = firstTs != null && lastTs != null && firstTs.isAfter(lastTs)

        data class IndexedParsed(
            val sourceOrder: Int,
            val tx: PortfolioTransaction
        )

        val seenFingerprints = HashSet<String>(rawRowCount * 2)
        val parsedList = ArrayList<IndexedParsed>(rawRowCount)
        var duplicatesRemoved = 0

        for (idx in dataRows.indices) {
            val row = dataRows[idx]
            val type = row.getOrNull(colType)?.trim().orEmpty()
            val timeRaw = row.getOrNull(colTime)?.trim().orEmpty()
            val currency = row.getOrNull(colCurrency)?.trim()?.uppercase(Locale.US).orEmpty()
            val amount = parseNumber(row.getOrNull(colAmount))
            if (type.isEmpty() || timeRaw.isEmpty() || currency.isEmpty() || amount == null) continue

            val timestamp = parseTimestamp(timeRaw) ?: continue
            val rawSym = row.getOrNull(colSymbol)?.trim().orEmpty()
            val cleanSym = if (rawSym == "--") "" else rawSym
            val rawName = row.getOrNull(colName)?.trim().orEmpty()
            val cleanName = if (rawName == "--") "" else rawName
            val balance = if (colBalance >= 0) parseNumber(row.getOrNull(colBalance)) else null

            val amtCents = (amount * 100.0).roundToLong()
            val balCents = balance?.let { (it * 100.0).roundToLong() } ?: Long.MIN_VALUE
            val fingerprint = "$timeRaw|$currency|$type|$cleanSym|$amtCents|$balCents"
            if (!seenFingerprints.add(fingerprint)) {
                duplicatesRemoved++
                continue
            }

            val optInfo = parseOptionSymbol(cleanSym)
            val underlying = optInfo?.underlying ?: cleanSym
            val category = classifyTransaction(type, amount)
            val dateIso = timestamp.toLocalDate().toString()
            val ym = dateIso.substring(0, 7)

            parsedList.add(
                IndexedParsed(
                    sourceOrder = if (isDescendingSource) (rawRowCount - idx) else idx,
                    tx = PortfolioTransaction(
                        id = idx,
                        type = type,
                        category = category,
                        symbol = cleanSym,
                        underlying = underlying,
                        name = cleanName,
                        amount = amount,
                        balance = balance,
                        currency = currency,
                        creationTimeRaw = timeRaw,
                        timestamp = timestamp,
                        dateIso = dateIso,
                        yearMonth = ym,
                        optionInfo = optInfo
                    )
                )
            )
        }

        if (parsedList.isEmpty()) {
            throw IllegalArgumentException("No valid transactions found after parsing $rawRowCount rows.")
        }

        // Chronological ascending order (oldest -> newest), preserving exact intra-minute sequence
        val chron = parsedList
            .sortedWith { a, b ->
                val cmp = a.tx.timestamp.compareTo(b.tx.timestamp)
                if (cmp != 0) cmp else a.sourceOrder.compareTo(b.sourceOrder)
            }
            .mapIndexed { i, item -> item.tx.copy(id = i + 1) }

        val firstDate = chron.first().dateIso
        val latestDate = chron.last().dateIso
        val latestLocalDate = chron.last().timestamp.toLocalDate()
        val today = LocalDate.now()
        val evalDate = referenceDate ?: if (latestLocalDate.isAfter(today)) latestLocalDate else today

        // 1. Resolve FX rates (MYR per 1 unit of currency)
        val (fxRatesToMyr, fxSourceLabel) = resolveFxRates(chron, externalFxToMyr)
        fun toMyr(amount: Double, currency: String): Double =
            amount * (fxRatesToMyr[currency] ?: DEFAULT_FX_TO_MYR[currency] ?: 1.0)

        // 2. Per-Currency Account Summaries
        val byCcy = chron.groupBy { it.currency }
        val currencyOrder = listOf("MYR", "USD", "CNH", "HKD", "SGD")
        val orderedCurrencies = byCcy.keys.sortedWith(
            compareBy<String> { c -> currencyOrder.indexOf(c).let { if (it < 0) 99 else it } }.thenBy { it }
        )

        val currencySummaries = orderedCurrencies.map { ccy ->
            val list = byCcy[ccy].orEmpty()
            val fx = fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0
            val cashBal = list.asReversed().firstNotNullOfOrNull { it.balance } ?: list.sumOf { it.amount }
            var dep = 0.0
            var wd = 0.0
            var fxFlow = 0.0
            var xfer = 0.0
            var eqBuy = 0.0
            var eqSell = 0.0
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
                    TransactionCategory.INTERNAL_TRANSFER -> xfer += tx.amount
                    TransactionCategory.EQUITY_BUY, TransactionCategory.ASSIGNMENT_BUY -> {
                        eqBuy += tx.amount
                        turnover += abs(tx.amount)
                        tradeCnt++
                    }
                    TransactionCategory.EQUITY_SELL, TransactionCategory.ASSIGNMENT_SELL -> {
                        eqSell += tx.amount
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
                }
            }
            val bps = if (turnover > 0.0) (abs(execFee) / turnover) * 10_000.0 else 0.0
            CurrencyAccountSummary(
                currency = ccy,
                fxToMyr = fx,
                cashBalance = cashBal,
                cashBalanceMyr = cashBal * fx,
                deposits = dep,
                withdrawals = wd,
                fxNetInflow = fxFlow,
                internalTransfers = xfer,
                equityBuys = eqBuy,
                equitySells = eqSell,
                optionsNet = optNet,
                grossDividends = grossDiv,
                withholdingTax = tax,
                executionFees = execFee,
                accountFees = acctFee,
                interestExpense = intr,
                grossTurnover = turnover,
                tradeCount = tradeCnt,
                transactionCount = list.size,
                effectiveFeeBps = bps
            )
        }

        // 3. Options Desk Summary
        val optionsDesk = buildOptionsDesk(chron, evalDate)
        val activeOptionsByUnderlying = optionsDesk.openContracts.groupBy { it.underlying }

        // 4. Underlying Campaign Attribution
        val underlyings = buildUnderlyings(chron, fxRatesToMyr, activeOptionsByUnderlying)

        // 5. Strategy Buckets
        val totalTurnoverMyr = currencySummaries.sumOf { it.grossTurnover * it.fxToMyr }
        val strategyBuckets = underlyings
            .groupBy { it.strategyBucket }
            .map { (bucket, list) ->
                val turnMyr = list.sumOf { it.grossTurnoverMyr }
                StrategyBucketSummary(
                    bucket = bucket,
                    underlyingCount = list.size,
                    tradeCount = list.sumOf { it.totalTradeCount },
                    deployedMyr = list.sumOf { it.deployedCapitalMyr },
                    turnoverMyr = turnMyr,
                    incomeMyr = list.sumOf { it.totalIncomeMyr },
                    feesMyr = list.sumOf { it.totalFeesMyr },
                    netCashflowMyr = list.sumOf { it.netCashflowMyr },
                    turnoverSharePct = if (totalTurnoverMyr > 0.0) (turnMyr / totalTurnoverMyr) * 100.0 else 0.0
                )
            }
            .sortedByDescending { it.turnoverMyr }

        // 6. Monthly Time-Series
        val monthlyMetrics = buildMonthlyMetrics(chron, fxRatesToMyr)

        // 7. Trading Cadence & Timing
        val cadence = buildCadence(chron, monthlyMetrics, fxRatesToMyr, totalTurnoverMyr)

        // 8. Global Account Totals in MYR
        val totalDepositsMyr = currencySummaries.sumOf { it.deposits * it.fxToMyr }
        val totalWithdrawalsMyr = currencySummaries.sumOf { it.withdrawals * it.fxToMyr }
        val netFundedMyr = totalDepositsMyr + totalWithdrawalsMyr
        val totalCashMyr = currencySummaries.sumOf { it.cashBalanceMyr }
        val totalDeployedMyr = underlyings.sumOf { it.deployedCapitalMyr }
        val totalNetOptionsMyr = currencySummaries.sumOf { it.optionsNet * it.fxToMyr }
        val totalGrossDividendsMyr = currencySummaries.sumOf { it.grossDividends * it.fxToMyr }
        val totalWithholdingTaxMyr = currencySummaries.sumOf { it.withholdingTax * it.fxToMyr }
        val totalNetDividendsMyr = totalGrossDividendsMyr + totalWithholdingTaxMyr
        val totalExecutionFeesMyr = currencySummaries.sumOf { it.executionFees * it.fxToMyr }
        val totalAccountFeesMyr = currencySummaries.sumOf { it.accountFees * it.fxToMyr }
        val totalInterestExpenseMyr = currencySummaries.sumOf { it.interestExpense * it.fxToMyr }
        val totalFrictionMyr = totalExecutionFeesMyr + totalAccountFeesMyr + totalInterestExpenseMyr + totalWithholdingTaxMyr
        val totalTradeCount = currencySummaries.sumOf { it.tradeCount }
        val overallBps = if (totalTurnoverMyr > 0.0) (abs(totalExecutionFeesMyr) / totalTurnoverMyr) * 10_000.0 else 0.0

        // 9. Automated Quantitative Insights
        val insights = buildInsights(
            netFundedMyr = netFundedMyr,
            totalCashMyr = totalCashMyr,
            totalDeployedMyr = totalDeployedMyr,
            totalFrictionMyr = totalFrictionMyr,
            totalExecutionFeesMyr = totalExecutionFeesMyr,
            totalAccountFeesMyr = totalAccountFeesMyr,
            totalInterestExpenseMyr = totalInterestExpenseMyr,
            totalGrossDividendsMyr = totalGrossDividendsMyr,
            totalWithholdingTaxMyr = totalWithholdingTaxMyr,
            totalNetDividendsMyr = totalNetDividendsMyr,
            overallBps = overallBps,
            currencies = currencySummaries,
            underlyings = underlyings,
            optionsDesk = optionsDesk,
            monthlyMetrics = monthlyMetrics,
            cadence = cadence,
            usdToMyr = fxRatesToMyr["USD"] ?: 4.05
        )

        return PortfolioSnapshot(
            sourceLabel = sourceLabel,
            syncedAt = syncedAt,
            rawRowCount = rawRowCount,
            deduplicatedRowCount = chron.size,
            duplicatesRemoved = duplicatesRemoved,
            firstDate = firstDate,
            latestDate = latestDate,
            fxRatesToMyr = fxRatesToMyr,
            fxSourceLabel = fxSourceLabel,
            totalDepositsMyr = totalDepositsMyr,
            totalWithdrawalsMyr = totalWithdrawalsMyr,
            netFundedMyr = netFundedMyr,
            totalCashMyr = totalCashMyr,
            totalDeployedMyr = totalDeployedMyr,
            totalNetOptionsMyr = totalNetOptionsMyr,
            totalNetDividendsMyr = totalNetDividendsMyr,
            totalGrossDividendsMyr = totalGrossDividendsMyr,
            totalWithholdingTaxMyr = totalWithholdingTaxMyr,
            totalExecutionFeesMyr = totalExecutionFeesMyr,
            totalAccountFeesMyr = totalAccountFeesMyr,
            totalInterestExpenseMyr = totalInterestExpenseMyr,
            totalFrictionMyr = totalFrictionMyr,
            totalTurnoverMyr = totalTurnoverMyr,
            totalTradeCount = totalTradeCount,
            effectiveOverallFeeBps = overallBps,
            currencies = currencySummaries,
            underlyings = underlyings,
            optionsDesk = optionsDesk,
            monthlyMetrics = monthlyMetrics,
            strategyBuckets = strategyBuckets,
            cadence = cadence,
            insights = insights,
            transactions = chron.asReversed() // newest-first for Ledger viewing
        )
    }

    private fun resolveFxRates(
        chron: List<PortfolioTransaction>,
        externalFxToMyr: Map<String, Double>
    ): Pair<Map<String, Double>, String> {
        val rates = LinkedHashMap<String, Double>()
        rates["MYR"] = 1.0

        // Step A: Extract implied FX rates from paired currency exchanges in the ledger (chronological -> latest wins)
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
                                crossPairs[a.currency to b.currency] = v2 / v1 // units of b per 1 a
                                crossPairs[b.currency to a.currency] = v1 / v2
                            }
                        }
                    }
                }
            }
        }

        // Fill defaults -> ledger implied -> external BNM live overrides
        for ((k, v) in DEFAULT_FX_TO_MYR) rates[k] = v
        for ((k, v) in ledgerPairs) {
            if (v.isFinite() && v > 0.0) rates[k] = v
        }

        var usedExternal = false
        for ((rawKey, v) in externalFxToMyr) {
            val k = rawKey.uppercase(Locale.US)
            if (v.isFinite() && v > 0.0) {
                rates[k] = v
                if (k == "CNY") rates["CNH"] = v
                usedExternal = true
            }
        }

        // Derive HKD via USD cross if external updated USD and HKD wasn't provided directly
        if (usedExternal && !externalFxToMyr.containsKey("HKD")) {
            val hkdPerUsd = crossPairs["USD" to "HKD"] ?: 7.80
            val usdMyr = rates["USD"] ?: 4.05
            if (hkdPerUsd in 7.5..8.1) {
                rates["HKD"] = usdMyr / hkdPerUsd
            }
        }

        val label = when {
            usedExternal && ledgerPairs.isNotEmpty() -> "BNM Live + Ledger FX"
            usedExternal -> "BNM Live FX"
            ledgerPairs.isNotEmpty() -> "Ledger Implied FX"
            else -> "Default Reference FX"
        }
        return rates to label
    }

    private fun buildOptionsDesk(
        chron: List<PortfolioTransaction>,
        evalDate: LocalDate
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
            var lastDate: String = ""
        )

        val map = LinkedHashMap<String, Acc>()
        for (tx in chron) {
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
                    if (tx.type.contains("Option", ignoreCase = true)) {
                        acc.fees += tx.amount
                    }
                }
                TransactionCategory.ASSIGNMENT_BUY, TransactionCategory.ASSIGNMENT_SELL -> {
                    acc.assigned = true
                }
                else -> Unit
            }
        }

        val contracts = map.values.map { acc ->
            val netPnl = acc.grossSold + acc.grossBought + acc.fees
            val dte = ChronoUnit.DAYS.between(evalDate, acc.info.expiryDate)
            val isOpen = dte >= 0 && acc.sellCnt != acc.buyCnt && !acc.assigned
            val openQty = abs(acc.sellCnt - acc.buyCnt).coerceAtLeast(1)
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
                isShort = acc.sellCnt > acc.buyCnt,
                isOpen = isOpen,
                daysToExpiry = dte,
                notionalExposure = acc.info.contractNotional * openQty,
                lastTradeDate = acc.lastDate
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
            openContracts = openContracts,
            allContracts = contracts.sortedByDescending { it.lastTradeDate },
            byUnderlying = byUnderlying
        )
    }

    private fun buildUnderlyings(
        chron: List<PortfolioTransaction>,
        fxRatesToMyr: Map<String, Double>,
        activeOptionsByUnderlying: Map<String, List<OptionContractSummary>>
    ): List<UnderlyingSummary> {
        val grouped = chron
            .filter { it.underlying.isNotBlank() }
            .groupBy { "${it.currency}:${it.underlying}" }

        return grouped.map { (key, list) ->
            val first = list.first()
            val ccy = first.currency
            val und = first.underlying
            val fx = fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0

            val directName = list.lastOrNull { it.symbol == und && it.name.isNotBlank() }?.name
                ?: list.lastOrNull { it.name.isNotBlank() }?.name
                ?: und

            var buyCnt = 0
            var sellCnt = 0
            var optBuyCnt = 0
            var optSellCnt = 0
            var assignCnt = 0
            var eqBuys = 0.0
            var eqSells = 0.0
            var optBuys = 0.0
            var optSells = 0.0
            var grossDiv = 0.0
            var tax = 0.0
            var fees = 0.0
            var other = 0.0
            var turnover = 0.0
            var hasMoneyMarket = false

            for (tx in list) {
                if (tx.type.contains("Fund Subscription", ignoreCase = true) ||
                    tx.type.contains("Fund Redemption", ignoreCase = true) ||
                    directName.contains("Money Market", ignoreCase = true) ||
                    directName.contains("Cash Fund", ignoreCase = true) ||
                    directName.contains("Islamic Income Fund", ignoreCase = true)
                ) {
                    hasMoneyMarket = true
                }
                when (tx.category) {
                    TransactionCategory.EQUITY_BUY -> {
                        buyCnt++
                        eqBuys += tx.amount
                        turnover += abs(tx.amount)
                    }
                    TransactionCategory.EQUITY_SELL -> {
                        sellCnt++
                        eqSells += tx.amount
                        turnover += abs(tx.amount)
                    }
                    TransactionCategory.ASSIGNMENT_BUY -> {
                        buyCnt++
                        assignCnt++
                        eqBuys += tx.amount
                        turnover += abs(tx.amount)
                    }
                    TransactionCategory.ASSIGNMENT_SELL -> {
                        sellCnt++
                        assignCnt++
                        eqSells += tx.amount
                        turnover += abs(tx.amount)
                    }
                    TransactionCategory.OPTION_BUY -> {
                        optBuyCnt++
                        optBuys += tx.amount
                        turnover += abs(tx.amount)
                    }
                    TransactionCategory.OPTION_SELL -> {
                        optSellCnt++
                        optSells += tx.amount
                        turnover += abs(tx.amount)
                    }
                    TransactionCategory.DIVIDEND_INCOME -> grossDiv += tx.amount
                    TransactionCategory.OTHER_INCOME -> other += tx.amount
                    TransactionCategory.WITHHOLDING_TAX -> tax += tx.amount
                    TransactionCategory.EXECUTION_FEE, TransactionCategory.ACCOUNT_FEE -> fees += tx.amount
                    else -> Unit
                }
            }

            val netCf = eqBuys + eqSells + optBuys + optSells + grossDiv + tax + fees + other
            val activeOptCount = if (ccy == "USD") activeOptionsByUnderlying[und]?.size ?: 0 else 0
            val eqNetOutflow = -(eqBuys + eqSells)
            val deployedNative = if (hasMoneyMarket) {
                eqNetOutflow.coerceAtLeast(0.0).let { if (it < 5.0) 0.0 else it }
            } else {
                // Only treat meaningful net buy outflow (> 5% of total buys or zero sells) as deployed basis
                if (eqNetOutflow > 10.0 && (sellCnt == 0 || eqNetOutflow > abs(eqBuys) * 0.06)) eqNetOutflow else 0.0
            }

            val status = when {
                hasMoneyMarket -> CampaignStatus.MONEY_MARKET
                activeOptCount > 0 -> CampaignStatus.ACTIVE_OPTIONS
                buyCnt == 0 && sellCnt == 0 && (optBuyCnt > 0 || optSellCnt > 0) -> CampaignStatus.OPTIONS_ONLY
                deployedNative > 0.0 -> CampaignStatus.DEPLOYED
                else -> CampaignStatus.CLOSED_OR_PROFIT
            }

            val strategyBucket = classifyStrategyBucket(
                currency = ccy,
                underlying = und,
                name = directName,
                hasMoneyMarket = hasMoneyMarket,
                hasOptions = (optBuyCnt + optSellCnt) > 0,
                hasEquity = (buyCnt + sellCnt) > 0
            )

            UnderlyingSummary(
                key = key,
                currency = ccy,
                underlying = und,
                displayName = directName,
                strategyBucket = strategyBucket,
                status = status,
                fxToMyr = fx,
                buyCount = buyCnt,
                sellCount = sellCnt,
                optionBuyCount = optBuyCnt,
                optionSellCount = optSellCnt,
                assignmentCount = assignCnt,
                equityBuys = eqBuys,
                equitySells = eqSells,
                optionBuys = optBuys,
                optionSells = optSells,
                grossDividends = grossDiv,
                withholdingTax = tax,
                totalFees = fees,
                otherIncome = other,
                netCashflow = netCf,
                grossTurnover = turnover,
                deployedCapitalNative = deployedNative,
                activeOptionCount = activeOptCount,
                firstDate = list.first().dateIso,
                lastDate = list.last().dateIso,
                recentTransactions = list.takeLast(12).asReversed()
            )
        }.sortedByDescending { it.deployedCapitalMyr }
    }

    private fun buildMonthlyMetrics(
        chron: List<PortfolioTransaction>,
        fxRatesToMyr: Map<String, Double>
    ): List<MonthlyPortfolioMetric> {
        val byMonth = chron.groupBy { it.yearMonth }
        val sortedMonths = byMonth.keys.sorted()
        val runningCashByCcy = HashMap<String, Double>()
        var cumNetFunded = 0.0
        val out = ArrayList<MonthlyPortfolioMetric>(sortedMonths.size)

        for (ym in sortedMonths) {
            val list = byMonth[ym].orEmpty()
            var trades = 0
            var depMyr = 0.0
            var wdMyr = 0.0
            var optUsd = 0.0
            var optMyr = 0.0
            var netDivMyr = 0.0
            var frictionMyr = 0.0
            var turnMyr = 0.0

            for (tx in list) {
                val fx = fxRatesToMyr[tx.currency] ?: DEFAULT_FX_TO_MYR[tx.currency] ?: 1.0
                if (tx.balance != null) {
                    runningCashByCcy[tx.currency] = tx.balance
                } else {
                    runningCashByCcy[tx.currency] = (runningCashByCcy[tx.currency] ?: 0.0) + tx.amount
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
                    TransactionCategory.DIVIDEND_INCOME, TransactionCategory.OTHER_INCOME -> {
                        netDivMyr += tx.amount * fx
                    }
                    TransactionCategory.WITHHOLDING_TAX -> {
                        netDivMyr += tx.amount * fx
                        frictionMyr += tx.amount * fx
                    }
                    TransactionCategory.EXECUTION_FEE,
                    TransactionCategory.ACCOUNT_FEE,
                    TransactionCategory.INTEREST_EXPENSE -> {
                        frictionMyr += tx.amount * fx
                    }
                    else -> Unit
                }
            }

            cumNetFunded += depMyr + wdMyr
            val endCashMyr = runningCashByCcy.entries.sumOf { (ccy, bal) ->
                bal * (fxRatesToMyr[ccy] ?: DEFAULT_FX_TO_MYR[ccy] ?: 1.0)
            }
            val estDeployed = (cumNetFunded - endCashMyr).coerceAtLeast(0.0)

            out.add(
                MonthlyPortfolioMetric(
                    yearMonth = ym,
                    tradeCount = trades,
                    depositsMyr = depMyr,
                    withdrawalsMyr = wdMyr,
                    cumulativeNetFundedMyr = cumNetFunded,
                    endCashMyr = endCashMyr,
                    estimatedDeployedMyr = estDeployed,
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
        chron: List<PortfolioTransaction>,
        monthlyMetrics: List<MonthlyPortfolioMetric>,
        fxRatesToMyr: Map<String, Double>,
        totalTurnoverMyr: Double
    ): TradingCadenceSummary {
        val executions = chron.filter { it.isExecution }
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

        var asiaMorning = 0
        var asiaAfternoon = 0
        var preUs = 0
        var usOpenPrime = 0
        var usOvernight = 0
        var leveragedTurnoverMyr = 0.0

        for (tx in executions) {
            when (tx.timestamp.hour) {
                in 8..12 -> asiaMorning++
                in 13..17 -> asiaAfternoon++
                in 18..20 -> preUs++
                in 21..23 -> usOpenPrime++
                else -> usOvernight++
            }
            if (isLeveragedOrInverse(tx.underlying, tx.name)) {
                val fx = fxRatesToMyr[tx.currency] ?: DEFAULT_FX_TO_MYR[tx.currency] ?: 1.0
                leveragedTurnoverMyr += abs(tx.amount) * fx
            }
        }

        val sessions = listOf(
            "US Open (21-24h)" to usOpenPrime,
            "Asia AM (08-12h)" to asiaMorning,
            "Asia PM (13-17h)" to asiaAfternoon,
            "US Late (00-07h)" to usOvernight,
            "Pre-US (18-20h)" to preUs
        )

        val latestMonth = monthlyMetrics.lastOrNull()
        val peakMonth = monthlyMetrics.maxByOrNull { it.tradeCount }
        val avgMonthly = if (monthlyMetrics.isNotEmpty()) {
            monthlyMetrics.sumOf { it.tradeCount }.toDouble() / monthlyMetrics.size
        } else {
            0.0
        }
        val avgTicket = if (executions.isNotEmpty()) totalTurnoverMyr / executions.size else 0.0
        val levShare = if (totalTurnoverMyr > 0.0) (leveragedTurnoverMyr / totalTurnoverMyr) * 100.0 else 0.0

        return TradingCadenceSummary(
            dayOfWeekCounts = dowCounts,
            sessionCounts = sessions,
            avgMonthlyTrades = avgMonthly,
            latestMonthTrades = latestMonth?.tradeCount ?: 0,
            latestMonthLabel = latestMonth?.yearMonth.orEmpty(),
            peakMonthTrades = peakMonth?.tradeCount ?: 0,
            peakMonthLabel = peakMonth?.yearMonth.orEmpty(),
            avgTicketMyr = avgTicket,
            leveragedEtfTurnoverSharePct = levShare
        )
    }

    private fun buildInsights(
        netFundedMyr: Double,
        totalCashMyr: Double,
        totalDeployedMyr: Double,
        totalFrictionMyr: Double,
        totalExecutionFeesMyr: Double,
        totalAccountFeesMyr: Double,
        totalInterestExpenseMyr: Double,
        totalGrossDividendsMyr: Double,
        totalWithholdingTaxMyr: Double,
        totalNetDividendsMyr: Double,
        overallBps: Double,
        currencies: List<CurrencyAccountSummary>,
        underlyings: List<UnderlyingSummary>,
        optionsDesk: OptionsDeskSummary,
        monthlyMetrics: List<MonthlyPortfolioMetric>,
        cadence: TradingCadenceSummary,
        usdToMyr: Double
    ): List<PortfolioInsight> {
        val list = ArrayList<PortfolioInsight>()

        // 1. Options Wheel Engine Performance
        if (optionsDesk.totalContracts > 0) {
            val recent2mOpt = monthlyMetrics.takeLast(2).sumOf { it.optionsNetUsd }
            val sev = when {
                optionsDesk.netOptionPnlUsd > 0 && optionsDesk.winRatePct >= 75.0 -> InsightSeverity.POSITIVE
                optionsDesk.netOptionPnlUsd > 0 -> InsightSeverity.INFO
                else -> InsightSeverity.ALERT
            }
            val callVsPut = if (optionsDesk.callsNetPnlUsd >= optionsDesk.putsNetPnlUsd) {
                "Calls (${fmtSignedUsd(optionsDesk.callsNetPnlUsd)}) lead Puts (${fmtSignedUsd(optionsDesk.putsNetPnlUsd)})"
            } else {
                "Puts (${fmtSignedUsd(optionsDesk.putsNetPnlUsd)}) lead Calls (${fmtSignedUsd(optionsDesk.callsNetPnlUsd)})"
            }
            list.add(
                PortfolioInsight(
                    id = "options_engine",
                    category = "Options",
                    severity = sev,
                    title = "Options Wheel Engine: ${String.format(Locale.US, "%.1f%%", optionsDesk.winRatePct)} Win Rate",
                    metricBadge = "${fmtSignedUsd(optionsDesk.netOptionPnlUsd)} Net",
                    detail = "${optionsDesk.closedWins}W / ${optionsDesk.closedLosses}L across ${optionsDesk.closedContractsCount} closed contracts (${optionsDesk.assignedCount} assigned). $callVsPut. Last 2 months contributed ${fmtSignedUsd(recent2mOpt)}."
                )
            )
        }

        // 2. Active Unexpired Options Exposure Radar
        if (optionsDesk.openContractsCount > 0) {
            val soonest = optionsDesk.openContracts.first()
            val putColl = optionsDesk.activePutCollateralUsd
            val usdCash = currencies.firstOrNull { it.currency == "USD" }?.cashBalance ?: 0.0
            val sev = if (soonest.daysToExpiry <= 4 || (putColl > usdCash * 1.5 && putColl > 0)) {
                InsightSeverity.WATCH
            } else {
                InsightSeverity.INFO
            }
            list.add(
                PortfolioInsight(
                    id = "open_options_radar",
                    category = "Options",
                    severity = sev,
                    title = "${optionsDesk.openContractsCount} Active Short Options — Next Expiry in ${soonest.daysToExpiry}d",
                    metricBadge = "$${fmt0(putColl)} Put Notional",
                    detail = "Soonest expiry: ${soonest.underlying} ${soonest.expiryIso} $${String.format(Locale.US, "%.2f", soonest.strike)}${if (soonest.isCall) "C" else "P"}. Short put assignment notional is $${fmt0(putColl)} vs $${fmt0(usdCash)} USD cash on hand."
                )
            )
        }

        // 3. Fee, Tax & Interest Friction Audit
        val highestBpsMarket = currencies.filter { it.grossTurnover > 5_000.0 }.maxByOrNull { it.effectiveFeeBps }
        val frictionPct = if (netFundedMyr > 0.0) abs(totalFrictionMyr) / netFundedMyr * 100.0 else 0.0
        val frictionSev = when {
            frictionPct >= 10.0 -> InsightSeverity.ALERT
            frictionPct >= 5.0 -> InsightSeverity.WATCH
            else -> InsightSeverity.INFO
        }
        val hkAcctFees = currencies.firstOrNull { it.currency == "HKD" }?.accountFees ?: 0.0
        val hkNote = if (abs(hkAcctFees) > 100.0) {
            " HK Corporate Action fees alone cost HK$${fmt0(abs(hkAcctFees))}."
        } else ""
        val intNote = if (abs(totalInterestExpenseMyr) > 50.0) {
            " Margin/debit interest added RM${fmt0(abs(totalInterestExpenseMyr))}."
        } else ""
        list.add(
            PortfolioInsight(
                id = "friction_audit",
                category = "Friction",
                severity = frictionSev,
                title = "Total Friction Drag: RM${fmt0(abs(totalFrictionMyr))} (${String.format(Locale.US, "%.1f%%", frictionPct)} of Funded)",
                metricBadge = "${String.format(Locale.US, "%.1f", overallBps)} bps Avg",
                detail = "Exec fees RM${fmt0(abs(totalExecutionFeesMyr))}, account/corp-action fees RM${fmt0(abs(totalAccountFeesMyr))}, withholding tax RM${fmt0(abs(totalWithholdingTaxMyr))}. " +
                    (highestBpsMarket?.let { "Highest execution cost: ${it.currency} at ${String.format(Locale.US, "%.1f", it.effectiveFeeBps)} bps." } ?: "") +
                    hkNote + intNote
            )
        )

        // 4. Dividend & Withholding Tax Efficiency
        if (totalGrossDividendsMyr > 100.0) {
            val usdAcc = currencies.firstOrNull { it.currency == "USD" }
            val usTaxRate = if (usdAcc != null && usdAcc.grossDividends > 10.0) {
                abs(usdAcc.withholdingTax) / usdAcc.grossDividends * 100.0
            } else 0.0
            val topDiv = underlyings.maxByOrNull { it.netDividends * it.fxToMyr }
            val topDivStr = topDiv?.let { " Top payer: ${it.underlying} (${it.currency} ${fmt0(it.netDividends)} net)." }.orEmpty()
            list.add(
                PortfolioInsight(
                    id = "dividend_income",
                    category = "Income",
                    severity = InsightSeverity.POSITIVE,
                    title = "Passive Dividends & Coupons: RM${fmt0(totalNetDividendsMyr)} Net",
                    metricBadge = if (usTaxRate > 15.0) "US Tax ${String.format(Locale.US, "%.0f%%", usTaxRate)}" else "Tax Efficient",
                    detail = "Gross distributions RM${fmt0(totalGrossDividendsMyr)} minus RM${fmt0(abs(totalWithholdingTaxMyr))} tax.$topDivStr" +
                        if (usTaxRate > 20.0) " Non-US (MYR/HKD/CNH) payouts avoid US 30% FATCA withholding." else ""
                )
            )
        }

        // 5. Leveraged ETF Share & Trading Cadence
        val recentSpike = cadence.avgMonthlyTrades > 0 && cadence.latestMonthTrades > cadence.avgMonthlyTrades * 1.4
        val topSession = cadence.sessionCounts.maxByOrNull { it.second }
        list.add(
            PortfolioInsight(
                id = "trading_cadence",
                category = "Behavior",
                severity = if (recentSpike || cadence.leveragedEtfTurnoverSharePct >= 60.0) InsightSeverity.WATCH else InsightSeverity.INFO,
                title = "Turnover Profile: ${String.format(Locale.US, "%.0f%%", cadence.leveragedEtfTurnoverSharePct)} Leveraged/Inverse ETFs",
                metricBadge = "${cadence.latestMonthTrades} Trades (${cadence.latestMonthLabel.takeLast(2)}M)",
                detail = "Avg ${String.format(Locale.US, "%.1f", cadence.avgMonthlyTrades)} trades/mo (latest ${cadence.latestMonthTrades}, peak ${cadence.peakMonthTrades} in ${cadence.peakMonthLabel}). " +
                    "Avg ticket RM${fmt0(cadence.avgTicketMyr)}; most active during ${topSession?.first ?: "US Open"} (${topSession?.second ?: 0} fills)."
            )
        )

        // 6. Capital Concentration & Cash Buffer
        val deployedList = underlyings.filter { it.deployedCapitalMyr > 0.0 }.sortedByDescending { it.deployedCapitalMyr }
        if (deployedList.isNotEmpty() && totalDeployedMyr > 0.0) {
            val top3 = deployedList.take(3)
            val top3Share = top3.sumOf { it.deployedCapitalMyr } / totalDeployedMyr * 100.0
            val cashPct = if (netFundedMyr > 0.0) totalCashMyr / netFundedMyr * 100.0 else 0.0
            val sev = when {
                top3Share >= 50.0 -> InsightSeverity.WATCH
                cashPct < 5.0 -> InsightSeverity.WATCH
                else -> InsightSeverity.INFO
            }
            list.add(
                PortfolioInsight(
                    id = "concentration_cash",
                    category = "Risk",
                    severity = sev,
                    title = "Top-3 Deployed Concentration: ${String.format(Locale.US, "%.0f%%", top3Share)} | Cash ${String.format(Locale.US, "%.1f%%", cashPct)}",
                    metricBadge = "RM${fmt0(totalCashMyr)} Cash",
                    detail = "Largest net capital deployments: ${top3.joinToString(", ") { "${it.underlying} (RM${fmt0(it.deployedCapitalMyr)})" }}. " +
                        "Dry powder totals RM${fmt0(totalCashMyr)} (~$${fmt0(totalCashMyr / usdToMyr)})."
                )
            )
        }

        // 7. Best Realized / House-Money Campaign Highlight
        val bestCampaign = underlyings
            .filter { it.status == CampaignStatus.CLOSED_OR_PROFIT || it.netCashflowMyr > 0.0 }
            .maxByOrNull { it.netCashflowMyr }
        if (bestCampaign != null && bestCampaign.netCashflowMyr > 500.0) {
            list.add(
                PortfolioInsight(
                    id = "top_winner",
                    category = "Attribution",
                    severity = InsightSeverity.POSITIVE,
                    title = "Top Cash-Generating Campaign: ${bestCampaign.underlying} (+RM${fmt0(bestCampaign.netCashflowMyr)})",
                    metricBadge = "${bestCampaign.totalTradeCount} Fills",
                    detail = "${bestCampaign.displayName} generated ${bestCampaign.currency} ${fmt0(bestCampaign.netCashflow)} net cashflow " +
                        "(options ${fmt0(bestCampaign.optionsNet)}, dividends ${fmt0(bestCampaign.netDividends)}, fees ${fmt0(bestCampaign.totalFees)})."
                )
            )
        }

        return list
    }

    private fun classifyTransaction(type: String, amount: Double): TransactionCategory {
        val t = type.lowercase(Locale.US)
        return when {
            t.contains("bank transfer deposit") || t.contains("deposit") -> TransactionCategory.DEPOSIT
            t.contains("bank transfer withdrawal") || t.contains("withdrawal") -> TransactionCategory.WITHDRAWAL
            t.contains("currency exchange") -> TransactionCategory.FX_EXCHANGE
            t.contains("money transfer") -> TransactionCategory.INTERNAL_TRANSFER
            t.contains("withholding tax") || t.contains("dividend tax") -> TransactionCategory.WITHHOLDING_TAX
            t.contains("margin") && t.contains("interest") -> TransactionCategory.INTEREST_EXPENSE
            t.contains("financing interest") || t.contains("debit interest") -> TransactionCategory.INTEREST_EXPENSE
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
            "MYR" -> {
                if (name.contains("REIT", ignoreCase = true)) "MY REITs"
                else "MY Bursa Equities"
            }
            "CNH", "CNY" -> "China A-Share ETFs"
            "HKD" -> "HK Tactical & Income ETFs"
            "SGD" -> "Singapore Equities/ETF"
            "USD" -> when {
                hasOptions && !hasEquity -> "US Pure Options"
                isLeveragedOrInverse(underlying, name) && hasOptions -> "US Leveraged + Wheel"
                isLeveragedOrInverse(underlying, name) -> "US Leveraged Tactical"
                hasOptions -> "US Core + Options"
                else -> "US Core Stocks & ETFs"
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

    internal fun parseTimestamp(raw: String): LocalDateTime? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        for (fmt in DATE_FORMATTERS) {
            val parsed = runCatching { LocalDateTime.parse(clean, fmt) }.getOrNull()
            if (parsed != null) return parsed
        }
        // Fallback: date-only string like yyyy-MM-dd
        return runCatching { LocalDate.parse(clean).atStartOfDay() }.getOrNull()
    }

    private fun fmt0(v: Double): String = String.format(Locale.US, "%,.0f", v)

    private fun fmtSignedUsd(v: Double): String {
        val sign = if (v >= 0.0) "+" else "-"
        return "$sign$${String.format(Locale.US, "%,.0f", abs(v))}"
    }

    /**
     * Compact fictional demo ledger so users can preview the Portfolio UI before connecting their private sheet.
     * Contains ZERO real personal account data.
     */
    val SAMPLE_DEMO_CSV: String = """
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
}
