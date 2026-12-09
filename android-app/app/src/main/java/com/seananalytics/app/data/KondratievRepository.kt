package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class KondratievRepository(private val context: Context) {

    companion object {
        const val REMOTE_KONDRATIEV_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/kondratiev_cycle.json"
        private const val CACHE_FILENAME = "kondratiev_cycle_cache.json"
        private const val FALLBACK_ASSET = "kondratiev_cycle_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<KondratievDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            // 1. Live GitHub data branch
            runCatching {
                val text = fetchUrl(REMOTE_KONDRATIEV_URL)
                val parsed = parseDataset(text, sourceLabel = "Live GitHub")
                cacheFile.writeText(text, Charsets.UTF_8)
                parsed
            }.onSuccess { return@withContext Result.success(it) }

            // 2. Local offline cache
            if (!forceRefresh || cacheFile.exists()) {
                runCatching {
                    if (cacheFile.exists()) {
                        parseDataset(cacheFile.readText(Charsets.UTF_8), sourceLabel = "Cached (Offline)")
                    } else {
                        null
                    }
                }.getOrNull()?.let { return@withContext Result.success(it) }
            }

            // 3. Bundled fallback snapshot
            runCatching {
                val text = context.assets.open(FALLBACK_ASSET).bufferedReader().use { it.readText() }
                parseDataset(text, sourceLabel = "Bundled Snapshot")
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

    private fun parseDataset(jsonText: String, sourceLabel: String): KondratievDataset {
        val root = JSONObject(jsonText)

        val kmObj = root.optJSONObject("key_macro") ?: JSONObject()
        val keyMacro = KeyMacroSnapshot(
            usCpiYoy = optNullableDouble(kmObj, "us_cpi_yoy"),
            usPpiYoy = optNullableDouble(kmObj, "us_ppi_yoy"),
            us10y = optNullableDouble(kmObj, "us_10y"),
            usReal10y = optNullableDouble(kmObj, "us_real_10y"),
            usTcu = optNullableDouble(kmObj, "us_tcu"),
            usBusInvYoy = optNullableDouble(kmObj, "us_businv_yoy")
        )

        val cyclesArr = root.optJSONArray("cycles") ?: JSONArray()
        val cycles = ArrayList<CycleClockItem>(cyclesArr.length())
        for (i in 0 until cyclesArr.length()) {
            val o = cyclesArr.getJSONObject(i)
            cycles.add(
                CycleClockItem(
                    key = o.optString("key", ""),
                    name = o.optString("name", ""),
                    cnName = o.optString("cn_name", ""),
                    wavelength = o.optString("wavelength", ""),
                    weightPct = o.optInt("weight_pct", 0),
                    phase = o.optString("phase", "N/A"),
                    cfZ = o.optDouble("cf_z", 0.0),
                    causalLevel = o.optDouble("causal_level", 0.0),
                    causalMom = o.optDouble("causal_mom", 0.0),
                    monthsInPhase = o.optInt("months_in_phase", 0)
                )
            )
        }

        val rotObj = root.optJSONObject("rotation_views") ?: JSONObject()
        val rotationViews = LinkedHashMap<String, List<AssetRotationItem>>()
        val rotKeys = rotObj.keys()
        while (rotKeys.hasNext()) {
            val rk = rotKeys.next()
            val arr = rotObj.getJSONArray(rk)
            val list = ArrayList<AssetRotationItem>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                list.add(
                    AssetRotationItem(
                        asset = item.optString("asset", ""),
                        assetClass = item.optString("asset_class", ""),
                        annRet = item.optDouble("ann_ret", 0.0),
                        sharpe = item.optDouble("sharpe", 0.0),
                        winRate = item.optDouble("win_rate", 0.0),
                        stance = item.optString("stance", "Neutral")
                    )
                )
            }
            rotationViews[rk] = list
        }

        val swArr = root.optJSONArray("sixth_wave_scorecard") ?: JSONArray()
        val sixthWave = ArrayList<SixthWaveItem>(swArr.length())
        for (i in 0 until swArr.length()) {
            val o = swArr.getJSONObject(i)
            sixthWave.add(
                SixthWaveItem(
                    indicator = o.optString("indicator", ""),
                    role = o.optString("role", ""),
                    latest = optNullableDouble(o, "latest"),
                    pctRank = optNullableDouble(o, "pct_rank"),
                    signal = o.optString("signal", "")
                )
            )
        }

        val spArr = root.optJSONArray("spectral_summary") ?: JSONArray()
        val spectral = ArrayList<SpectralSummaryItem>(spArr.length())
        for (i in 0 until spArr.length()) {
            val o = spArr.getJSONObject(i)
            spectral.add(
                SpectralSummaryItem(
                    indicator = o.optString("indicator", ""),
                    topPeakY = optNullableDouble(o, "top_peak_y"),
                    kitchinPct = o.optDouble("kitchin_pct", 0.0),
                    juglarPct = o.optDouble("juglar_pct", 0.0),
                    kuznetsPct = o.optDouble("kuznets_pct", 0.0),
                    kondratievPct = o.optDouble("kondratiev_pct", 0.0)
                )
            )
        }

        return KondratievDataset(
            generatedAt = root.optString("generated_at", ""),
            latestDate = root.optString("latest_date", ""),
            resonanceScore = root.optDouble("resonance_score", 0.0),
            resonanceRegime = root.optString("resonance_regime", ""),
            kitchinQuadrant = root.optString("kitchin_quadrant", ""),
            macroQuadrant = root.optString("macro_quadrant", ""),
            waveCoordinate = root.optString("wave_coordinate", ""),
            keyMacro = keyMacro,
            cycles = cycles,
            cyclesDates = parseStringList(root.getJSONArray("cycles_dates")),
            cyclesSeries = parseSeriesMap(root.getJSONObject("cycles_series")),
            resonanceDates = parseStringList(root.getJSONArray("resonance_dates")),
            resonanceSeries = parseSeriesMap(root.getJSONObject("resonance_series")),
            supercycleDates = parseStringList(root.getJSONArray("supercycle_dates")),
            supercycleSeries = parseSeriesMap(root.getJSONObject("supercycle_series")),
            longwaveDates = parseStringList(root.getJSONArray("longwave_dates")),
            longwaveSeries = parseSeriesMap(root.getJSONObject("longwave_series")),
            rotationViews = rotationViews,
            sixthWaveScorecard = sixthWave,
            spectralSummary = spectral,
            sourceLabel = sourceLabel
        )
    }

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun parseStringList(arr: JSONArray): List<String> {
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            list.add(arr.getString(i))
        }
        return list
    }

    private fun parseSeriesMap(obj: JSONObject): Map<String, List<Double?>> {
        val map = LinkedHashMap<String, List<Double?>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.getJSONArray(k)
            val vals = ArrayList<Double?>(arr.length())
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) {
                    vals.add(null)
                } else {
                    val v = arr.optDouble(i, Double.NaN)
                    vals.add(if (v.isFinite()) v else null)
                }
            }
            map[k] = vals
        }
        return map
    }
}
