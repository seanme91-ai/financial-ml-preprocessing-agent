package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MarketRepository(private val context: Context) {

    companion object {
        const val REMOTE_DATA_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/market_data.json"
        private const val CACHE_FILENAME = "market_data_cache.json"
        private const val FALLBACK_ASSET = "market_data_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<MarketDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            // 1. Try live GitHub data branch first
            runCatching {
                val jsonText = fetchUrl(REMOTE_DATA_URL)
                val parsed = parseDataset(jsonText, sourceLabel = "Live GitHub")
                val tmpFile = File(context.filesDir, "$CACHE_FILENAME.tmp")
                tmpFile.writeText(jsonText, Charsets.UTF_8)
                if (!tmpFile.renameTo(cacheFile)) {
                    cacheFile.writeText(jsonText, Charsets.UTF_8)
                    tmpFile.delete()
                }
                parsed
            }.onSuccess { return@withContext Result.success(it) }

            // 2. Fallback to locally cached live snapshot if offline
            if (!forceRefresh || cacheFile.exists()) {
                runCatching {
                    if (cacheFile.exists()) {
                        parseDataset(cacheFile.readText(Charsets.UTF_8), sourceLabel = "Cached (Offline)")
                    } else {
                        null
                    }
                }.getOrNull()?.let { return@withContext Result.success(it) }
            }

            // 3. Final fallback to bundled asset snapshot
            runCatching {
                val assetText = context.assets.open(FALLBACK_ASSET).bufferedReader().use { it.readText() }
                parseDataset(assetText, sourceLabel = "Bundled Snapshot")
            }
        }

    private fun fetchUrl(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code loading $urlString")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseDataset(jsonText: String, sourceLabel: String): MarketDataset {
        val root = JSONObject(jsonText)
        val generatedAt = root.optString("generated_at", "")
        val latestDate = root.optString("latest_date", "")

        val datesArr = root.getJSONArray("dates")
        val dates = ArrayList<String>(datesArr.length())
        for (i in 0 until datesArr.length()) {
            dates.add(datesArr.getString(i))
        }

        val seriesObj = root.getJSONObject("series")
        val seriesMap = LinkedHashMap<String, List<Double?>>()
        val keys = seriesObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val arr = seriesObj.getJSONArray(key)
            val vals = ArrayList<Double?>(arr.length())
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) {
                    vals.add(null)
                } else {
                    val v = arr.optDouble(i, Double.NaN)
                    vals.add(if (v.isFinite()) v else null)
                }
            }
            seriesMap[key] = vals
        }

        return MarketDataset(
            generatedAt = generatedAt,
            latestDate = latestDate.ifBlank { dates.lastOrNull().orEmpty() },
            dates = dates,
            series = seriesMap,
            sourceLabel = sourceLabel
        )
    }
}
