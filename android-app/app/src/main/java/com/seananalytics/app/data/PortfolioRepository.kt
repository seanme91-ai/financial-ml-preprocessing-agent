package com.seananalytics.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Private on-device dual-tab portfolio sync, local cache, and live Yahoo quote engine.
 *
 * Security design:
 * - Credentials (Apps Script URL, token, spreadsheet ID) live strictly in private device SharedPreferences.
 * - Both cached CSVs (Transactions + Fills) and quote cache live strictly in app-private filesDir
 *   and are excluded from Android cloud backup / device transfer.
 * - Personal trades are NEVER uploaded to GitHub or bundled in the APK.
 */
class PortfolioRepository(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "portfolio_sync_prefs"
        private const val KEY_MODE = "sync_mode"
        private const val KEY_SCRIPT_URL = "apps_script_url"
        private const val KEY_SCRIPT_TOKEN = "apps_script_token"
        private const val KEY_SPREADSHEET_INPUT = "spreadsheet_input"
        private const val KEY_SHEET_NAME = "sheet_name"
        private const val KEY_FILLS_SHEET_NAME = "fills_sheet_name"
        private const val KEY_DIRECT_CSV_URL = "direct_csv_url"
        private const val KEY_DIRECT_FILLS_CSV_URL = "direct_fills_csv_url"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val KEY_LAST_SYNC_SOURCE = "last_sync_source"
        private const val KEY_QUOTES_AS_OF = "quotes_as_of"

        private const val TX_CACHE_FILENAME = "portfolio_ledger_cache.csv"
        private const val FILLS_CACHE_FILENAME = "portfolio_fills_cache.csv"
        private const val QUOTES_CACHE_FILENAME = "portfolio_quotes_cache.json"
        private const val GLOBAL_ECON_CACHE_FILENAME = "global_economy_cache.json"
        private const val GLOBAL_ECON_FALLBACK_ASSET = "global_economy_fallback.json"
        private const val APPS_SCRIPT_PAGE_SIZE = 1500
        private const val MAX_PAGES = 50

        private val FALLBACK_FILLS_TAB_NAMES = listOf("Sheet1", "Fills", "Trades", "Executions", "Orders")
        private val SYNC_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
    }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun loadConfig(): PortfolioSyncConfig = PortfolioSyncConfig(
        mode = PortfolioSyncMode.fromKey(prefs.getString(KEY_MODE, PortfolioSyncMode.APPS_SCRIPT.key)),
        appsScriptUrl = prefs.getString(KEY_SCRIPT_URL, "").orEmpty(),
        appsScriptToken = prefs.getString(KEY_SCRIPT_TOKEN, "").orEmpty(),
        spreadsheetInput = prefs.getString(KEY_SPREADSHEET_INPUT, "").orEmpty(),
        sheetName = prefs.getString(KEY_SHEET_NAME, "").orEmpty(),
        fillsSheetName = prefs.getString(KEY_FILLS_SHEET_NAME, "Sheet1") ?: "Sheet1",
        directCsvUrl = prefs.getString(KEY_DIRECT_CSV_URL, "").orEmpty(),
        directFillsCsvUrl = prefs.getString(KEY_DIRECT_FILLS_CSV_URL, "").orEmpty(),
        lastSyncedAt = prefs.getString(KEY_LAST_SYNCED_AT, "").orEmpty(),
        lastSyncSource = prefs.getString(KEY_LAST_SYNC_SOURCE, "").orEmpty()
    )

    fun saveConfig(config: PortfolioSyncConfig) {
        prefs.edit()
            .putString(KEY_MODE, config.mode.key)
            .putString(KEY_SCRIPT_URL, config.appsScriptUrl.trim())
            .putString(KEY_SCRIPT_TOKEN, config.appsScriptToken.trim())
            .putString(KEY_SPREADSHEET_INPUT, config.spreadsheetInput.trim())
            .putString(KEY_SHEET_NAME, config.sheetName.trim())
            .putString(KEY_FILLS_SHEET_NAME, config.fillsSheetName.trim().ifBlank { "Sheet1" })
            .putString(KEY_DIRECT_CSV_URL, config.directCsvUrl.trim())
            .putString(KEY_DIRECT_FILLS_CSV_URL, config.directFillsCsvUrl.trim())
            .apply()
    }

    private fun updateSyncMetadata(syncedAt: String, sourceLabel: String) {
        prefs.edit()
            .putString(KEY_LAST_SYNCED_AT, syncedAt)
            .putString(KEY_LAST_SYNC_SOURCE, sourceLabel)
            .apply()
    }

    private fun updateQuotesMetadata(quotesAsOf: String) {
        prefs.edit().putString(KEY_QUOTES_AS_OF, quotesAsOf).apply()
    }

    suspend fun loadCachedSnapshot(): PortfolioSnapshot? = withContext(Dispatchers.IO) {
        val txFile = File(context.filesDir, TX_CACHE_FILENAME)
        if (!txFile.exists() || txFile.length() == 0L) return@withContext null
        val fillsFile = File(context.filesDir, FILLS_CACHE_FILENAME)
        val cfg = loadConfig()
        val fxMap = loadBnmFxOverrides()
        val cachedQuotes = loadCachedQuotes()
        val quotesAsOf = prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()

        runCatching {
            val txCsv = txFile.readText(Charsets.UTF_8)
            val fillsCsv = if (fillsFile.exists() && fillsFile.length() > 0L) {
                fillsFile.readText(Charsets.UTF_8)
            } else null
            val label = cfg.lastSyncSource.ifBlank { "Cached Ledger" }
            PortfolioAnalyticsEngine.analyzeCsv(
                transactionsCsv = txCsv,
                fillsCsv = fillsCsv,
                sourceLabel = "$label (Cached)",
                syncedAt = cfg.lastSyncedAt.ifBlank { "Offline Cache" },
                externalFxToMyr = fxMap,
                liveQuotes = cachedQuotes,
                quotesAsOf = quotesAsOf
            )
        }.getOrNull()
    }

    suspend fun loadDemoSnapshot(): PortfolioSnapshot = withContext(Dispatchers.IO) {
        val fxMap = loadBnmFxOverrides()
        val demoQuotes = mapOf(
            "QQQM" to LiveQuote("QQQM", 214.50, 211.80, "USD", "Demo"),
            "SPY" to LiveQuote("SPY", 595.40, 592.10, "USD", "Demo"),
            "1155.KL" to LiveQuote("1155.KL", 10.65, 10.50, "MYR", "Demo")
        )
        PortfolioAnalyticsEngine.analyzeCsv(
            transactionsCsv = PortfolioAnalyticsEngine.SAMPLE_DEMO_TX_CSV,
            fillsCsv = PortfolioAnalyticsEngine.SAMPLE_DEMO_FILLS_CSV,
            sourceLabel = "Sample Preview (Fictional)",
            syncedAt = "Demo Mode",
            externalFxToMyr = fxMap,
            liveQuotes = demoQuotes,
            quotesAsOf = "Demo"
        )
    }

    suspend fun syncFromConfiguredSource(configOverride: PortfolioSyncConfig? = null): Result<PortfolioSnapshot> =
        withContext(Dispatchers.IO) {
            val config = configOverride?.also { saveConfig(it) } ?: loadConfig()
            val fxMap = loadBnmFxOverrides()
            val nowLabel = ZonedDateTime.now().format(SYNC_TIME_FMT)

            when (config.mode) {
                PortfolioSyncMode.APPS_SCRIPT -> runCatching {
                    val txRows = fetchAllRowsViaAppsScript(
                        scriptUrl = config.appsScriptUrl.trim(),
                        token = config.appsScriptToken.trim(),
                        spreadsheetInput = config.spreadsheetInput.trim(),
                        sheetName = config.sheetName.trim()
                    )
                    val fillsRows = fetchFillsTabBestEffort(
                        scriptUrl = config.appsScriptUrl.trim(),
                        token = config.appsScriptToken.trim(),
                        spreadsheetInput = config.spreadsheetInput.trim(),
                        preferredTabName = config.fillsSheetName.trim()
                    )

                    val txCsv = PortfolioAnalyticsEngine.serializeGridToCsv(txRows)
                    writeFileAtomically(TX_CACHE_FILENAME, txCsv)
                    if (fillsRows != null && fillsRows.size >= 2) {
                        writeFileAtomically(FILLS_CACHE_FILENAME, PortfolioAnalyticsEngine.serializeGridToCsv(fillsRows))
                    }

                    val sourceLabel = if (fillsRows != null && fillsRows.size >= 2) {
                        "Apps Script (2 Tabs)"
                    } else {
                        "Apps Script (Ledger)"
                    }

                    val cachedQuotes = loadCachedQuotes()
                    val prelim = PortfolioAnalyticsEngine.analyzeGrids(
                        txGrid = txRows,
                        fillsGrid = fillsRows,
                        sourceLabel = sourceLabel,
                        syncedAt = nowLabel,
                        externalFxToMyr = fxMap,
                        liveQuotes = cachedQuotes,
                        quotesAsOf = prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()
                    )

                    // Fetch fresh live Yahoo quotes for all open holdings & active short option underlyings
                    val neededTickers = PortfolioAnalyticsEngine.extractQuoteTickersNeeded(prelim)
                    val freshQuotes = if (neededTickers.isNotEmpty()) {
                        fetchYahooQuotesConcurrently(neededTickers, nowLabel)
                    } else emptyMap()

                    val mergedQuotes = LinkedHashMap<String, LiveQuote>(cachedQuotes)
                    mergedQuotes.putAll(freshQuotes)
                    val quotesTime = if (freshQuotes.isNotEmpty()) {
                        saveQuotesCache(mergedQuotes)
                        updateQuotesMetadata(nowLabel)
                        nowLabel
                    } else {
                        prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()
                    }

                    val finalSnapshot = if (freshQuotes.isNotEmpty()) {
                        PortfolioAnalyticsEngine.analyzeGrids(
                            txGrid = txRows,
                            fillsGrid = fillsRows,
                            sourceLabel = sourceLabel,
                            syncedAt = nowLabel,
                            externalFxToMyr = fxMap,
                            liveQuotes = mergedQuotes,
                            quotesAsOf = quotesTime
                        )
                    } else prelim

                    updateSyncMetadata(nowLabel, sourceLabel)
                    finalSnapshot
                }

                PortfolioSyncMode.DIRECT_SHEET_CSV -> runCatching {
                    val txCsv = fetchDirectSheetCsv(PortfolioAnalyticsEngine.buildDirectCsvUrl(config.directCsvUrl))
                    val fillsCsv = config.directFillsCsvUrl.trim().takeIf { it.isNotBlank() }?.let { raw ->
                        runCatching {
                            fetchDirectSheetCsv(PortfolioAnalyticsEngine.buildDirectCsvUrl(raw))
                        }.getOrNull()
                    }

                    writeFileAtomically(TX_CACHE_FILENAME, txCsv)
                    if (!fillsCsv.isNullOrBlank()) {
                        writeFileAtomically(FILLS_CACHE_FILENAME, fillsCsv)
                    }

                    val sourceLabel = if (!fillsCsv.isNullOrBlank()) "Google Sheet (2 Tabs)" else "Google Sheet CSV"
                    val cachedQuotes = loadCachedQuotes()
                    val prelim = PortfolioAnalyticsEngine.analyzeCsv(
                        transactionsCsv = txCsv,
                        fillsCsv = fillsCsv,
                        sourceLabel = sourceLabel,
                        syncedAt = nowLabel,
                        externalFxToMyr = fxMap,
                        liveQuotes = cachedQuotes,
                        quotesAsOf = prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()
                    )

                    val needed = PortfolioAnalyticsEngine.extractQuoteTickersNeeded(prelim)
                    val freshQuotes = if (needed.isNotEmpty()) fetchYahooQuotesConcurrently(needed, nowLabel) else emptyMap()
                    val mergedQuotes = LinkedHashMap<String, LiveQuote>(cachedQuotes).apply { putAll(freshQuotes) }
                    val quotesTime = if (freshQuotes.isNotEmpty()) {
                        saveQuotesCache(mergedQuotes)
                        updateQuotesMetadata(nowLabel)
                        nowLabel
                    } else prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()

                    val finalSnapshot = if (freshQuotes.isNotEmpty()) {
                        PortfolioAnalyticsEngine.analyzeCsv(
                            transactionsCsv = txCsv,
                            fillsCsv = fillsCsv,
                            sourceLabel = sourceLabel,
                            syncedAt = nowLabel,
                            externalFxToMyr = fxMap,
                            liveQuotes = mergedQuotes,
                            quotesAsOf = quotesTime
                        )
                    } else prelim

                    updateSyncMetadata(nowLabel, sourceLabel)
                    finalSnapshot
                }

                PortfolioSyncMode.LOCAL_CSV -> runCatching {
                    refreshLiveQuotesOnCachedData()
                        ?: throw IllegalStateException("No local CSV imported yet. Pick a CSV file to import.")
                }
            }
        }

    suspend fun refreshLiveQuotesOnCachedData(): PortfolioSnapshot? = withContext(Dispatchers.IO) {
        val txFile = File(context.filesDir, TX_CACHE_FILENAME)
        if (!txFile.exists() || txFile.length() == 0L) return@withContext null
        val fillsFile = File(context.filesDir, FILLS_CACHE_FILENAME)
        val txCsv = txFile.readText(Charsets.UTF_8)
        val fillsCsv = if (fillsFile.exists() && fillsFile.length() > 0L) fillsFile.readText(Charsets.UTF_8) else null
        val cfg = loadConfig()
        val fxMap = loadBnmFxOverrides()
        val cachedQuotes = loadCachedQuotes()
        val nowLabel = ZonedDateTime.now().format(SYNC_TIME_FMT)

        val prelim = PortfolioAnalyticsEngine.analyzeCsv(
            transactionsCsv = txCsv,
            fillsCsv = fillsCsv,
            sourceLabel = cfg.lastSyncSource.ifBlank { "Cached Ledger" },
            syncedAt = cfg.lastSyncedAt.ifBlank { nowLabel },
            externalFxToMyr = fxMap,
            liveQuotes = cachedQuotes,
            quotesAsOf = prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()
        )
        val needed = PortfolioAnalyticsEngine.extractQuoteTickersNeeded(prelim)
        val fresh = if (needed.isNotEmpty()) fetchYahooQuotesConcurrently(needed, nowLabel) else emptyMap()
        if (fresh.isEmpty()) return@withContext prelim

        val merged = LinkedHashMap<String, LiveQuote>(cachedQuotes).apply { putAll(fresh) }
        saveQuotesCache(merged)
        updateQuotesMetadata(nowLabel)

        PortfolioAnalyticsEngine.analyzeCsv(
            transactionsCsv = txCsv,
            fillsCsv = fillsCsv,
            sourceLabel = cfg.lastSyncSource.ifBlank { "Cached Ledger" },
            syncedAt = cfg.lastSyncedAt.ifBlank { nowLabel },
            externalFxToMyr = fxMap,
            liveQuotes = merged,
            quotesAsOf = nowLabel
        )
    }

    suspend fun importLocalCsvUri(uri: Uri, displayName: String? = null): Result<PortfolioSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val csvText = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                } ?: throw IllegalStateException("Unable to read selected file.")
                if (csvText.isBlank()) throw IllegalArgumentException("Selected CSV file is empty.")

                val nowLabel = ZonedDateTime.now().format(SYNC_TIME_FMT)
                val isFills = PortfolioAnalyticsEngine.isFillsCsv(csvText)

                val txFile = File(context.filesDir, TX_CACHE_FILENAME)
                val fillsFile = File(context.filesDir, FILLS_CACHE_FILENAME)

                val txCsv: String
                val fillsCsv: String?
                if (isFills) {
                    if (!txFile.exists() || txFile.length() == 0L) {
                        throw IllegalStateException("Import your Transactions Ledger CSV first, then import your Trade Fills CSV.")
                    }
                    writeFileAtomically(FILLS_CACHE_FILENAME, csvText)
                    txCsv = txFile.readText(Charsets.UTF_8)
                    fillsCsv = csvText
                } else {
                    writeFileAtomically(TX_CACHE_FILENAME, csvText)
                    txCsv = csvText
                    fillsCsv = if (fillsFile.exists() && fillsFile.length() > 0L) fillsFile.readText(Charsets.UTF_8) else null
                }

                val fxMap = loadBnmFxOverrides()
                val cachedQuotes = loadCachedQuotes()
                val sourceLabel = if (!fillsCsv.isNullOrBlank()) {
                    "Local CSV (2 Tabs)"
                } else if (!displayName.isNullOrBlank()) {
                    "CSV: $displayName"
                } else "Imported CSV"

                val prelim = PortfolioAnalyticsEngine.analyzeCsv(
                    transactionsCsv = txCsv,
                    fillsCsv = fillsCsv,
                    sourceLabel = sourceLabel,
                    syncedAt = nowLabel,
                    externalFxToMyr = fxMap,
                    liveQuotes = cachedQuotes,
                    quotesAsOf = prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()
                )

                val needed = PortfolioAnalyticsEngine.extractQuoteTickersNeeded(prelim)
                val fresh = if (needed.isNotEmpty()) fetchYahooQuotesConcurrently(needed, nowLabel) else emptyMap()
                val merged = LinkedHashMap<String, LiveQuote>(cachedQuotes).apply { putAll(fresh) }
                val quotesTime = if (fresh.isNotEmpty()) {
                    saveQuotesCache(merged)
                    updateQuotesMetadata(nowLabel)
                    nowLabel
                } else prefs.getString(KEY_QUOTES_AS_OF, "").orEmpty()

                val snapshot = if (fresh.isNotEmpty()) {
                    PortfolioAnalyticsEngine.analyzeCsv(
                        transactionsCsv = txCsv,
                        fillsCsv = fillsCsv,
                        sourceLabel = sourceLabel,
                        syncedAt = nowLabel,
                        externalFxToMyr = fxMap,
                        liveQuotes = merged,
                        quotesAsOf = quotesTime
                    )
                } else prelim

                val current = loadConfig()
                saveConfig(current.copy(mode = PortfolioSyncMode.LOCAL_CSV))
                updateSyncMetadata(nowLabel, sourceLabel)
                snapshot
            }
        }

    suspend fun clearAllLocalData() = withContext(Dispatchers.IO) {
        listOf(
            TX_CACHE_FILENAME,
            "$TX_CACHE_FILENAME.tmp",
            FILLS_CACHE_FILENAME,
            "$FILLS_CACHE_FILENAME.tmp",
            QUOTES_CACHE_FILENAME,
            "$QUOTES_CACHE_FILENAME.tmp"
        ).forEach { name ->
            val f = File(context.filesDir, name)
            if (f.exists()) f.delete()
        }
        prefs.edit().clear().apply()
    }

    // =========================================================================
    // YAHOO FINANCE CONCURRENT LIVE QUOTE FETCHER
    // =========================================================================

    private suspend fun fetchYahooQuotesConcurrently(
        tickers: List<String>,
        fetchedAtLabel: String
    ): Map<String, LiveQuote> = coroutineScope {
        val sem = Semaphore(6)
        val jobs = tickers.distinct().map { ticker ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    ticker to runCatching { fetchSingleYahooQuote(ticker, fetchedAtLabel) }.getOrNull()
                }
            }
        }
        val out = LinkedHashMap<String, LiveQuote>()
        for ((ticker, quote) in jobs.awaitAll()) {
            if (quote != null) out[ticker] = quote
        }
        out
    }

    private fun fetchSingleYahooQuote(yahooTicker: String, fetchedAtLabel: String): LiveQuote? {
        val encoded = URLEncoder.encode(yahooTicker, "UTF-8")
        val urlStr = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?range=5d&interval=1d"
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(text)
            val result = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
            val meta = result.optJSONObject("meta") ?: return null
            val price = meta.optDouble("regularMarketPrice", Double.NaN)
            if (!price.isFinite() || price <= 0.0) return null

            // Derive true 1-day previous close (avoiding 5-day chartPreviousClose distortion!)
            var prevClose: Double? = meta.optDouble("previousClose", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
            if (prevClose == null) {
                val closes = result.optJSONObject("indicators")
                    ?.optJSONArray("quote")
                    ?.optJSONObject(0)
                    ?.optJSONArray("close")
                if (closes != null && closes.length() >= 2) {
                    val validCloses = ArrayList<Double>(closes.length())
                    for (i in 0 until closes.length()) {
                        if (!closes.isNull(i)) {
                            val v = closes.optDouble(i, Double.NaN)
                            if (v.isFinite() && v > 0.0) validCloses.add(v)
                        }
                    }
                    if (validCloses.size >= 2) {
                        prevClose = validCloses[validCloses.size - 2]
                    }
                }
            }
            if (prevClose == null) {
                prevClose = meta.optDouble("chartPreviousClose", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
            }

            LiveQuote(
                yahooTicker = yahooTicker,
                price = price,
                previousClose = prevClose,
                currency = meta.optString("currency", ""),
                fetchedAt = fetchedAtLabel
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun saveQuotesCache(quotes: Map<String, LiveQuote>) {
        val root = JSONObject()
        for ((k, q) in quotes) {
            root.put(
                k,
                JSONObject().apply {
                    put("price", q.price)
                    if (q.previousClose != null) put("prev", q.previousClose)
                    put("ccy", q.currency)
                    put("at", q.fetchedAt)
                }
            )
        }
        writeFileAtomically(QUOTES_CACHE_FILENAME, root.toString())
    }

    private fun loadCachedQuotes(): Map<String, LiveQuote> {
        val f = File(context.filesDir, QUOTES_CACHE_FILENAME)
        if (!f.exists() || f.length() == 0L) return emptyMap()
        return runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val out = LinkedHashMap<String, LiveQuote>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = root.optJSONObject(k) ?: continue
                val px = o.optDouble("price", Double.NaN)
                if (!px.isFinite() || px <= 0.0) continue
                val prev = if (o.has("prev") && !o.isNull("prev")) {
                    o.optDouble("prev", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
                } else null
                out[k] = LiveQuote(
                    yahooTicker = k,
                    price = px,
                    previousClose = prev,
                    currency = o.optString("ccy", ""),
                    fetchedAt = o.optString("at", "")
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    // =========================================================================
    // GOOGLE APPS SCRIPT & DIRECT SHEET CSV TRANSPORT
    // =========================================================================

    private fun fetchFillsTabBestEffort(
        scriptUrl: String,
        token: String,
        spreadsheetInput: String,
        preferredTabName: String
    ): List<List<String>>? {
        val candidates = LinkedHashSet<String>()
        if (preferredTabName.isNotBlank()) candidates.add(preferredTabName)
        candidates.addAll(FALLBACK_FILLS_TAB_NAMES)

        for (tabName in candidates) {
            val attempt = runCatching {
                fetchAllRowsViaAppsScript(
                    scriptUrl = scriptUrl,
                    token = token,
                    spreadsheetInput = spreadsheetInput,
                    sheetName = tabName
                )
            }.getOrNull()

            if (attempt != null && attempt.size >= 2) {
                val headerLine = attempt[0].joinToString(",").lowercase(Locale.US)
                if (headerLine.contains("fill qty") || headerLine.contains("fill price") || headerLine.contains("side")) {
                    return attempt
                }
            }
        }
        return null
    }

    private fun fetchAllRowsViaAppsScript(
        scriptUrl: String,
        token: String,
        spreadsheetInput: String,
        sheetName: String
    ): List<List<String>> {
        if (!scriptUrl.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Apps Script Web App URL must start with https://")
        }
        if (token.isBlank()) {
            throw IllegalArgumentException("Apps Script API token is required.")
        }
        val sourceId = PortfolioAnalyticsEngine.extractSpreadsheetId(spreadsheetInput)
        if (sourceId.length < 15) {
            throw IllegalArgumentException("Please enter a valid Google Sheet URL or Spreadsheet ID.")
        }

        val allRows = ArrayList<List<String>>()
        var startRow = 1
        var page = 0

        while (page < MAX_PAGES) {
            page++
            val payload = JSONObject().apply {
                put("token", token)
                put("action", "fetch")
                put("source_id", sourceId)
                if (sheetName.isNotBlank()) put("sheet_name", sheetName)
                put("start_row", startRow)
                put("num_rows", APPS_SCRIPT_PAGE_SIZE)
            }

            val bodyText = postJsonFollowingAppsScriptRedirects(scriptUrl, payload.toString())
            if (bodyText.trimStart().startsWith("<")) {
                throw IllegalStateException(
                    "Apps Script returned HTML instead of JSON. Confirm the /exec URL is deployed as Web App (Execute as: Me, Who has access: Anyone)."
                )
            }

            val resp = runCatching { JSONObject(bodyText) }.getOrElse {
                throw IllegalStateException("Invalid JSON from Apps Script: ${bodyText.take(120)}")
            }

            if (!resp.optBoolean("ok", false)) {
                throw IllegalStateException("Apps Script error: ${resp.optString("error", "Unknown error")}")
            }

            val batchArr = resp.optJSONArray("rows") ?: JSONArray()
            val batchSize = batchArr.length()
            if (batchSize == 0) break

            for (r in 0 until batchSize) {
                val rowArr = batchArr.optJSONArray(r) ?: continue
                val cols = ArrayList<String>(rowArr.length())
                for (c in 0 until rowArr.length()) cols.add(rowArr.optString(c, ""))
                allRows.add(cols)
            }

            val totalRows = resp.optInt("total_rows", allRows.size)
            if (startRow + batchSize - 1 >= totalRows || batchSize < APPS_SCRIPT_PAGE_SIZE) break
            startRow += batchSize
        }

        if (allRows.isEmpty()) throw IllegalStateException("Google Sheet returned 0 rows.")
        return allRows
    }

    private fun postJsonFollowingAppsScriptRedirects(startUrl: String, jsonBody: String): String {
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        var currentUrl = startUrl
        var method = "POST"

        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                if (method == "POST") {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setFixedLengthStreamingMode(bodyBytes.size)
                }
            }
            try {
                if (method == "POST") conn.outputStream.use { it.write(bodyBytes) }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header.")
                    val nextUrl = URL(URL(currentUrl), loc)
                    if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                        throw IllegalStateException("Refusing insecure redirect to ${nextUrl.protocol}.")
                    }
                    currentUrl = nextUrl.toString()
                    if (code == 301 || code == 302 || code == 303) method = "GET"
                } else {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) throw IllegalStateException("Apps Script HTTP $code: ${text.take(180)}")
                    return text
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects calling Apps Script Web App.")
    }

    private fun fetchDirectSheetCsv(csvUrl: String): String {
        if (!csvUrl.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Sheet link must start with https://")
        }
        var currentUrl = csvUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 35_000
                setRequestProperty("Accept", "text/csv,text/plain,*/*")
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header.")
                    val nextUrl = URL(URL(currentUrl), loc)
                    if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                        throw IllegalStateException("Refusing non-HTTPS redirect.")
                    }
                    if (nextUrl.host.contains("accounts.google.com", ignoreCase = true)) {
                        throw IllegalStateException("Google Sheet is private. Use Apps Script Bridge mode or enable link sharing.")
                    }
                    currentUrl = nextUrl.toString()
                } else {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) throw IllegalStateException("HTTP $code fetching Google Sheet CSV.")
                    if (text.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
                        text.trimStart().startsWith("<html", ignoreCase = true)
                    ) {
                        throw IllegalStateException("Google returned a login page instead of CSV. Use Apps Script Bridge mode.")
                    }
                    return text
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects fetching Google Sheet CSV.")
    }

    private fun writeFileAtomically(filename: String, content: String) {
        val target = File(context.filesDir, filename)
        val tmp = File(context.filesDir, "$filename.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun loadBnmFxOverrides(): Map<String, Double> {
        val jsonText = runCatching {
            val cached = File(context.filesDir, GLOBAL_ECON_CACHE_FILENAME)
            if (cached.exists() && cached.length() > 0L) {
                cached.readText(Charsets.UTF_8)
            } else {
                context.assets.open(GLOBAL_ECON_FALLBACK_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }.getOrNull() ?: return emptyMap()

        return runCatching {
            val root = JSONObject(jsonText)
            val sp = root.optJSONObject("malaysia_spotlight") ?: return emptyMap()
            val arr = sp.optJSONArray("bnm_fx") ?: return emptyMap()
            val out = LinkedHashMap<String, Double>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ccy = o.optString("currency", "").uppercase(Locale.US)
                val unit = o.optInt("unit", 1).coerceAtLeast(1)
                val mid = o.optDouble("middle_rate", Double.NaN)
                if (ccy.isNotBlank() && mid.isFinite() && mid > 0.0) {
                    out[ccy] = mid / unit.toDouble()
                }
            }
            out
        }.getOrDefault(emptyMap())
    }
}
