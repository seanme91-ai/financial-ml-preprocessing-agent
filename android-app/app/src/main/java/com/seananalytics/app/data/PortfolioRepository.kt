package com.seananalytics.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Private on-device portfolio sync & cache repository.
 *
 * Security design:
 * - Credentials (Apps Script URL, token, spreadsheet ID) are stored strictly in private device SharedPreferences.
 * - Transaction CSV cache is stored strictly in app-private internal filesDir (excluded from cloud backup).
 * - Personal portfolio data is NEVER committed to GitHub or baked into the public APK.
 */
class PortfolioRepository(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "portfolio_sync_prefs"
        private const val KEY_MODE = "sync_mode"
        private const val KEY_SCRIPT_URL = "apps_script_url"
        private const val KEY_SCRIPT_TOKEN = "apps_script_token"
        private const val KEY_SPREADSHEET_INPUT = "spreadsheet_input"
        private const val KEY_SHEET_NAME = "sheet_name"
        private const val KEY_DIRECT_CSV_URL = "direct_csv_url"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
        private const val KEY_LAST_SYNC_SOURCE = "last_sync_source"

        private const val CACHE_FILENAME = "portfolio_ledger_cache.csv"
        private const val GLOBAL_ECON_CACHE_FILENAME = "global_economy_cache.json"
        private const val GLOBAL_ECON_FALLBACK_ASSET = "global_economy_fallback.json"
        private const val APPS_SCRIPT_PAGE_SIZE = 1500
        private const val MAX_PAGES = 50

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
        directCsvUrl = prefs.getString(KEY_DIRECT_CSV_URL, "").orEmpty(),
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
            .putString(KEY_DIRECT_CSV_URL, config.directCsvUrl.trim())
            .apply()
    }

    private fun updateSyncMetadata(syncedAt: String, sourceLabel: String) {
        prefs.edit()
            .putString(KEY_LAST_SYNCED_AT, syncedAt)
            .putString(KEY_LAST_SYNC_SOURCE, sourceLabel)
            .apply()
    }

    suspend fun loadCachedSnapshot(): PortfolioSnapshot? = withContext(Dispatchers.IO) {
        val cacheFile = File(context.filesDir, CACHE_FILENAME)
        if (!cacheFile.exists() || cacheFile.length() == 0L) return@withContext null
        val cfg = loadConfig()
        val fxMap = loadBnmFxOverrides()
        runCatching {
            val csvText = cacheFile.readText(Charsets.UTF_8)
            val label = cfg.lastSyncSource.ifBlank { "Cached Ledger" }
            PortfolioAnalyticsEngine.analyzeCsv(
                csvText = csvText,
                sourceLabel = "$label (Cached)",
                syncedAt = cfg.lastSyncedAt.ifBlank { "Offline Cache" },
                externalFxToMyr = fxMap
            )
        }.getOrNull()
    }

    suspend fun loadDemoSnapshot(): PortfolioSnapshot = withContext(Dispatchers.IO) {
        val fxMap = loadBnmFxOverrides()
        PortfolioAnalyticsEngine.analyzeCsv(
            csvText = PortfolioAnalyticsEngine.SAMPLE_DEMO_CSV,
            sourceLabel = "Sample Preview (Fictional)",
            syncedAt = "Demo Mode",
            externalFxToMyr = fxMap
        )
    }

    suspend fun syncFromConfiguredSource(configOverride: PortfolioSyncConfig? = null): Result<PortfolioSnapshot> =
        withContext(Dispatchers.IO) {
            val config = configOverride?.also { saveConfig(it) } ?: loadConfig()
            val fxMap = loadBnmFxOverrides()
            val nowLabel = ZonedDateTime.now().format(SYNC_TIME_FMT)

            when (config.mode) {
                PortfolioSyncMode.APPS_SCRIPT -> runCatching {
                    val rows = fetchAllRowsViaAppsScript(
                        scriptUrl = config.appsScriptUrl.trim(),
                        token = config.appsScriptToken.trim(),
                        spreadsheetInput = config.spreadsheetInput.trim(),
                        sheetName = config.sheetName.trim()
                    )
                    val csvText = PortfolioAnalyticsEngine.serializeGridToCsv(rows)
                    val sourceLabel = "Apps Script Live"
                    val snapshot = PortfolioAnalyticsEngine.analyzeGrid(
                        grid = rows,
                        sourceLabel = sourceLabel,
                        syncedAt = nowLabel,
                        externalFxToMyr = fxMap
                    )
                    writeCacheAtomically(csvText)
                    updateSyncMetadata(nowLabel, sourceLabel)
                    snapshot
                }

                PortfolioSyncMode.DIRECT_SHEET_CSV -> runCatching {
                    val csvUrl = PortfolioAnalyticsEngine.buildDirectCsvUrl(config.directCsvUrl)
                    val csvText = fetchDirectSheetCsv(csvUrl)
                    val sourceLabel = "Google Sheet CSV"
                    val snapshot = PortfolioAnalyticsEngine.analyzeCsv(
                        csvText = csvText,
                        sourceLabel = sourceLabel,
                        syncedAt = nowLabel,
                        externalFxToMyr = fxMap
                    )
                    writeCacheAtomically(csvText)
                    updateSyncMetadata(nowLabel, sourceLabel)
                    snapshot
                }

                PortfolioSyncMode.LOCAL_CSV -> runCatching {
                    loadCachedSnapshot()
                        ?: throw IllegalStateException("No local CSV imported yet. Pick a CSV file to import.")
                }
            }
        }

    suspend fun importLocalCsvUri(uri: Uri, displayName: String? = null): Result<PortfolioSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val csvText = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                } ?: throw IllegalStateException("Unable to read selected file.")

                if (csvText.isBlank()) {
                    throw IllegalArgumentException("Selected CSV file is empty.")
                }

                val nowLabel = ZonedDateTime.now().format(SYNC_TIME_FMT)
                val sourceLabel = if (!displayName.isNullOrBlank()) "CSV: $displayName" else "Imported CSV"
                val fxMap = loadBnmFxOverrides()
                val snapshot = PortfolioAnalyticsEngine.analyzeCsv(
                    csvText = csvText,
                    sourceLabel = sourceLabel,
                    syncedAt = nowLabel,
                    externalFxToMyr = fxMap
                )

                writeCacheAtomically(csvText)
                val current = loadConfig()
                saveConfig(current.copy(mode = PortfolioSyncMode.LOCAL_CSV))
                updateSyncMetadata(nowLabel, sourceLabel)
                snapshot
            }
        }

    suspend fun clearAllLocalData() = withContext(Dispatchers.IO) {
        val cacheFile = File(context.filesDir, CACHE_FILENAME)
        if (cacheFile.exists()) cacheFile.delete()
        val tmpFile = File(context.filesDir, "$CACHE_FILENAME.tmp")
        if (tmpFile.exists()) tmpFile.delete()
        prefs.edit().clear().apply()
    }

    /**
     * Fetches all rows from Google Sheets via the user's deployed apps_script/Code.gs bridge,
     * paginating automatically beyond 1,500 rows so the ledger scales cleanly over years of trades.
     */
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
            val trimmed = bodyText.trimStart()
            if (trimmed.startsWith("<")) {
                throw IllegalStateException(
                    "Apps Script returned HTML instead of JSON. Confirm the /exec URL is deployed as Web App (Execute as: Me, Who has access: Anyone)."
                )
            }

            val resp = runCatching { JSONObject(bodyText) }.getOrElse {
                throw IllegalStateException("Invalid JSON from Apps Script: ${bodyText.take(120)}")
            }

            if (!resp.optBoolean("ok", false)) {
                val err = resp.optString("error", "Unknown Apps Script error")
                throw IllegalStateException("Apps Script error: $err")
            }

            val batchArr = resp.optJSONArray("rows") ?: JSONArray()
            val batchSize = batchArr.length()
            if (batchSize == 0) break

            for (r in 0 until batchSize) {
                val rowArr = batchArr.optJSONArray(r) ?: continue
                val cols = ArrayList<String>(rowArr.length())
                for (c in 0 until rowArr.length()) {
                    cols.add(rowArr.optString(c, ""))
                }
                allRows.add(cols)
            }

            val totalRows = resp.optInt("total_rows", allRows.size)
            if (startRow + batchSize - 1 >= totalRows || batchSize < APPS_SCRIPT_PAGE_SIZE) {
                break
            }
            startRow += batchSize
        }

        if (allRows.isEmpty()) {
            throw IllegalStateException("Google Sheet returned 0 rows.")
        }
        return allRows
    }

    /**
     * Google Apps Script Web Apps execute doPost() and respond with HTTP 302 to script.googleusercontent.com,
     * which MUST be followed with GET (not re-POSTed). Java's HttpURLConnection does not auto-follow
     * cross-host redirects reliably, so we handle them explicitly over HTTPS only.
     */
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
                if (method == "POST") {
                    conn.outputStream.use { it.write(bodyBytes) }
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        throw IllegalStateException("Redirect missing Location header from Apps Script.")
                    }
                    val nextUrl = URL(URL(currentUrl), loc)
                    if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                        throw IllegalStateException("Refusing insecure redirect to ${nextUrl.protocol}.")
                    }
                    currentUrl = nextUrl.toString()
                    // 301/302/303 after POST switches to GET (standard Apps Script echo pattern)
                    if (code == 301 || code == 302 || code == 303) {
                        method = "GET"
                    }
                } else {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        throw IllegalStateException("Apps Script HTTP $code: ${text.take(180)}")
                    }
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
                        throw IllegalStateException(
                            "This Google Sheet is private (requires sign-in). Use Apps Script Bridge mode for private sheets, or enable link sharing."
                        )
                    }
                    currentUrl = nextUrl.toString()
                } else {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        throw IllegalStateException("HTTP $code fetching Google Sheet CSV.")
                    }
                    if (text.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
                        text.trimStart().startsWith("<html", ignoreCase = true)
                    ) {
                        throw IllegalStateException(
                            "Google returned a login page instead of CSV. Use Apps Script Bridge mode for private sheets."
                        )
                    }
                    return text
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects fetching Google Sheet CSV.")
    }

    private fun writeCacheAtomically(csvText: String) {
        val cacheFile = File(context.filesDir, CACHE_FILENAME)
        val tmpFile = File(context.filesDir, "$CACHE_FILENAME.tmp")
        tmpFile.writeText(csvText, Charsets.UTF_8)
        if (!tmpFile.renameTo(cacheFile)) {
            cacheFile.writeText(csvText, Charsets.UTF_8)
            tmpFile.delete()
        }
    }

    /**
     * Reads official BNM MYR FX middle rates already fetched by Agent 10 (Global Economy tab),
     * falling back to bundled global_economy_fallback.json if live cache doesn't exist yet.
     */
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
