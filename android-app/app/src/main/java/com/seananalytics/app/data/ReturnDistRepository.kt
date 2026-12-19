package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class ReturnDistRepository(private val context: Context) {

    companion object {
        const val REMOTE_RETURN_DIST_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/return_distribution.json"
        private const val CACHE_FILENAME = "return_distribution_cache.json"
        private const val FALLBACK_ASSET = "return_distribution_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<ReturnDistDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            runCatching {
                val text = fetchUrl(REMOTE_RETURN_DIST_URL)
                val parsed = parseDataset(text, sourceLabel = "Live GitHub")
                cacheFile.writeText(text, Charsets.UTF_8)
                parsed
            }.onSuccess { return@withContext Result.success(it) }

            if (!forceRefresh || cacheFile.exists()) {
                runCatching {
                    if (cacheFile.exists()) {
                        parseDataset(cacheFile.readText(Charsets.UTF_8), sourceLabel = "Cached (Offline)")
                    } else {
                        null
                    }
                }.getOrNull()?.let { return@withContext Result.success(it) }
            }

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

    internal fun parseDataset(jsonText: String, sourceLabel: String): ReturnDistDataset {
        val root = JSONObject(jsonText)
        val infoObj = root.optJSONObject("model_info") ?: JSONObject()
        val modelInfo = ReturnDistModelInfo(
            agent = infoObj.optString("agent", "Agent 8 — Return Distribution Network"),
            architecture = infoObj.optString("architecture", "EconMoE-Net v6.1"),
            trainedParams = infoObj.optInt("historically_trained_parameters", 0),
            nAssets = infoObj.optInt("n_assets", 34),
            nRegimes = infoObj.optInt("n_regimes", 7),
            nCubatureComponents = infoObj.optInt("n_cubature_components", 63),
            varianceConservationRatio = infoObj.optDouble("variance_conservation_ratio", 1.0),
            sheetId = infoObj.optString("sheet_id", "1dmFyhzVJy3exDBt-u-ACehhk8y02NrNcObLm_cDacMk")
        )

        val scenarioOrder = parseStringList(root.optJSONArray("scenario_order") ?: JSONArray())
        val scObj = root.optJSONObject("scenarios") ?: JSONObject()
        val scenarios = LinkedHashMap<String, ReturnDistScenario>()
        val orderedKeys = if (scenarioOrder.isNotEmpty()) scenarioOrder else {
            val keys = mutableListOf<String>()
            val it = scObj.keys()
            while (it.hasNext()) keys.add(it.next())
            keys
        }
        for (k in orderedKeys) {
            val o = scObj.optJSONObject(k) ?: continue
            scenarios[k] = parseScenario(k, o)
        }

        val bArr = root.optJSONArray("benchmarks") ?: JSONArray()
        val benchmarks = ArrayList<ReturnDistBenchmarkRow>(bArr.length())
        for (i in 0 until bArr.length()) {
            val o = bArr.getJSONObject(i)
            benchmarks.add(
                ReturnDistBenchmarkRow(
                    suite = o.optString("suite", ""),
                    model = o.optString("model", ""),
                    nllAll34 = o.optDouble("nll_all34", 0.0),
                    crpsTrad31Pct = o.optDouble("crps_trad31_pct", 0.0),
                    crpsYields3Bps = o.optDouble("crps_yields3_bps", 0.0),
                    pinballP5Trad31 = o.optDouble("pinball_p5_trad31", 0.0),
                    pinballP95Trad31 = o.optDouble("pinball_p95_trad31", 0.0),
                    tailBreachP5Pct = o.optDouble("tail_breach_p5_pct", 0.0),
                    tailBreachP95Pct = o.optDouble("tail_breach_p95_pct", 0.0),
                    cov50Pct = o.optDouble("cov_50_pct", 0.0),
                    cov90Pct = o.optDouble("cov_90_pct", 0.0),
                    avgPitKs = o.optDouble("avg_pit_ks", 0.0),
                    avgPitStd = o.optDouble("avg_pit_std", 0.0)
                )
            )
        }

        val calArr = root.optJSONArray("per_asset_calibration") ?: JSONArray()
        val calRows = ArrayList<AssetCalibrationRow>(calArr.length())
        for (i in 0 until calArr.length()) {
            val o = calArr.getJSONObject(i)
            calRows.add(
                AssetCalibrationRow(
                    asset = o.optString("Asset", ""),
                    column = o.optString("Column", ""),
                    assetClass = o.optString("Class", ""),
                    unit = o.optString("Unit", "%"),
                    envOnlyNllV5 = o.optDouble("EnvOnly_NLL_v5", 0.0),
                    envOnlyNllV61 = o.optDouble("EnvOnly_NLL_v61", 0.0),
                    envOnlyDNll = o.optDouble("EnvOnly_dNLL", 0.0),
                    envOnlyCrpsV61 = o.optDouble("EnvOnly_CRPS_v61", 0.0),
                    envOnlyCov90V61 = o.optDouble("EnvOnly_Cov90_v61", 0.0),
                    stage1DNll = o.optDouble("Stage1_dNLL", 0.0),
                    stage1DCrps = o.optDouble("Stage1_dCRPS", 0.0),
                    stage1Cov90V61 = o.optDouble("Stage1_Cov90_v61", 0.0),
                    oracleDNll = o.optDouble("Oracle_dNLL", 0.0),
                    oracleDCrps = o.optDouble("Oracle_dCRPS", 0.0),
                    oracleCov90V61 = o.optDouble("Oracle_Cov90_v61", 0.0),
                    oraclePitKsV61 = o.optDouble("Oracle_PIT_KS_v61", 0.0)
                )
            )
        }

        val fanDates = parseStringList(root.optJSONArray("historical_fan_dates") ?: JSONArray())
        val fansObj = root.optJSONObject("historical_fans") ?: JSONObject()
        val fans = LinkedHashMap<String, HistoricalFanSeries>()
        val fKeys = fansObj.keys()
        while (fKeys.hasNext()) {
            val fk = fKeys.next()
            val fo = fansObj.optJSONObject(fk) ?: continue
            fans[fk] = HistoricalFanSeries(
                key = fk,
                asset = fo.optString("asset", fk),
                shortName = fo.optString("short_name", fk),
                unit = fo.optString("unit", "%"),
                cov90Pct = fo.optDouble("cov_90_pct", 90.0),
                p5 = parseNullableDoubleList(fo.optJSONArray("p5")),
                p25 = parseNullableDoubleList(fo.optJSONArray("p25")),
                p50 = parseNullableDoubleList(fo.optJSONArray("p50")),
                p75 = parseNullableDoubleList(fo.optJSONArray("p75")),
                p95 = parseNullableDoubleList(fo.optJSONArray("p95")),
                actual = parseNullableDoubleList(fo.optJSONArray("actual"))
            )
        }

        return ReturnDistDataset(
            generatedAt = root.optString("generated_at", ""),
            latestDate = root.optString("latest_date", ""),
            modelInfo = modelInfo,
            consensusLabel = root.optString("consensus_label", "Market Consensus (2027 1Y)"),
            scenarioOrder = orderedKeys,
            scenarios = scenarios,
            benchmarks = benchmarks,
            perAssetCalibration = calRows,
            historicalFanDates = fanDates,
            historicalFans = fans,
            sourceLabel = sourceLabel
        )
    }

    private fun parseScenario(key: String, o: JSONObject): ReturnDistScenario {
        val regObj = o.optJSONObject("regime_probabilities_pct") ?: JSONObject()
        val regMap = LinkedHashMap<String, Double>()
        val rk = regObj.keys()
        while (rk.hasNext()) {
            val k = rk.next()
            regMap[k] = regObj.optDouble(k, 0.0)
        }
        val aArr = o.optJSONArray("assets") ?: JSONArray()
        val assets = ArrayList<AssetDistributionItem>(aArr.length())
        for (i in 0 until aArr.length()) {
            val ao = aArr.getJSONObject(i)
            assets.add(
                AssetDistributionItem(
                    asset = ao.optString("asset", ""),
                    shortName = ao.optString("short_name", ""),
                    assetClass = ao.optString("asset_class", ""),
                    unit = ao.optString("unit", "%"),
                    expected1y = ao.optDouble("expected_1y", 0.0),
                    medianP50 = ao.optDouble("median_p50", 0.0),
                    condVol1y = ao.optDouble("cond_vol_1y", 0.0),
                    skewQ9010 = ao.optDouble("skew_q9010", 0.0),
                    asymRatio = ao.optDouble("asym_ratio", 1.0),
                    tailNu = ao.optDouble("tail_nu", 7.0),
                    stateLam = ao.optDouble("state_lam", 0.0),
                    betweenVarShare = ao.optDouble("between_var_share", 0.0),
                    p1 = ao.optDouble("p1", -50.0),
                    p5 = ao.optDouble("p5", -25.0),
                    p10 = ao.optDouble("p10", -18.0),
                    p25 = ao.optDouble("p25", -8.0),
                    p75 = ao.optDouble("p75", 15.0),
                    p90 = ao.optDouble("p90", 28.0),
                    p95 = ao.optDouble("p95", 38.0),
                    p99 = ao.optDouble("p99", 60.0),
                    cvar5pct = ao.optDouble("cvar_5pct", -32.0),
                    probPosPct = ao.optDouble("prob_pos_pct", 50.0),
                    probDropPct = ao.optDouble("prob_drop_pct", 5.0),
                    probGainPct = ao.optDouble("prob_gain_pct", 20.0),
                    densityX = parseDoubleList(ao.optJSONArray("density_x")),
                    densityY = parseDoubleList(ao.optJSONArray("density_y"))
                )
            )
        }
        return ReturnDistScenario(
            key = key,
            label = o.optString("label", key),
            macroUncertaintyScale = o.optDouble("macro_uncertainty_scale", 0.70),
            primaryRegime = o.optString("primary_regime", ""),
            primaryProbPct = o.optDouble("primary_prob_pct", 0.0),
            secondaryRegime = o.optString("secondary_regime", ""),
            secondaryProbPct = o.optDouble("secondary_prob_pct", 0.0),
            regimeProbabilities = regMap,
            assets = assets
        )
    }

    private fun parseStringList(arr: JSONArray): List<String> {
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.getString(i))
        return list
    }

    private fun parseDoubleList(arr: JSONArray?): List<Double> {
        if (arr == null) return emptyList()
        val list = ArrayList<Double>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optDouble(i, 0.0)
            list.add(if (v.isFinite()) v else 0.0)
        }
        return list
    }

    private fun parseNullableDoubleList(arr: JSONArray?): List<Double?> {
        if (arr == null) return emptyList()
        val list = ArrayList<Double?>(arr.length())
        for (i in 0 until arr.length()) {
            if (arr.isNull(i)) list.add(null)
            else {
                val v = arr.optDouble(i, Double.NaN)
                list.add(if (v.isFinite()) v else null)
            }
        }
        return list
    }
}
