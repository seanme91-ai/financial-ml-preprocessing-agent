package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MacroPcaRepository(private val context: Context) {

    companion object {
        const val REMOTE_MACRO_PCA_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/macro_pca.json"
        private const val CACHE_FILENAME = "macro_pca_cache.json"
        private const val FALLBACK_ASSET = "macro_pca_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<MacroPcaDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            // 1. Live GitHub data branch
            runCatching {
                val text = fetchUrl(REMOTE_MACRO_PCA_URL)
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

    private fun parseDataset(jsonText: String, sourceLabel: String): MacroPcaDataset {
        val root = JSONObject(jsonText)

        val hObj = root.optJSONObject("headline") ?: JSONObject()
        val headline = MacroHeadline(
            pc1Hat = hObj.optDouble("pc1_hat", 0.0),
            pc1Pred = hObj.optDouble("pc1_pred", 0.0),
            pc1StructAr1 = hObj.optDouble("pc1_struct_ar1", 0.0),
            pc1Regime = hObj.optString("pc1_regime", "Neutral"),
            pc2Hat = hObj.optDouble("pc2_hat", 0.0),
            pc2Pred = hObj.optDouble("pc2_pred", 0.0),
            pc2StructAr1 = hObj.optDouble("pc2_struct_ar1", 0.0),
            pc2Regime = hObj.optString("pc2_regime", "Neutral"),
            macroStance = hObj.optString("macro_stance", "")
        )

        val mObj = root.optJSONObject("latest_macro") ?: JSONObject()
        val latestMacro = LatestMacroSnapshot(
            gmMinusGy = mObj.optDouble("gm_minus_gy", 0.0),
            gM = mObj.optDouble("g_m", 0.0),
            gY = mObj.optDouble("g_y", 0.0),
            fiscalDefGdp = mObj.optDouble("fiscal_def_gdp", 0.0),
            dFiscalGdp = mObj.optDouble("d_fiscal_gdp", 0.0),
            tradeBalGdp = mObj.optDouble("trade_bal_gdp", 0.0),
            dTradeGdp = mObj.optDouble("d_trade_gdp", 0.0),
            cpiYoy = mObj.optDouble("cpi_yoy", 0.0),
            dCpiYoy = mObj.optDouble("d_cpi_yoy", 0.0),
            ppiYoy = mObj.optDouble("ppi_yoy", 0.0),
            real10yDfii10 = mObj.optDouble("real_10y_dfii10", 0.0),
            dReal10y = mObj.optDouble("d_real_10y", 0.0),
            real10yClev = mObj.optDouble("real_10y_clev", 0.0),
            capexGdp = mObj.optDouble("capex_gdp", 0.0),
            dCapexGdp = mObj.optDouble("d_capex_gdp", 0.0)
        )

        val eq1 = parseModelSummary(root.optJSONObject("eq1") ?: JSONObject())
        val eq2 = parseModelSummary(root.optJSONObject("eq2") ?: JSONObject())
        val eq1Pred = parseModelSummary(root.optJSONObject("eq1_pred") ?: root.optJSONObject("eq1") ?: JSONObject())
        val eq2Pred = parseModelSummary(root.optJSONObject("eq2_pred") ?: root.optJSONObject("eq2") ?: JSONObject())

        val sfObj = root.optJSONObject("scenario_factors") ?: JSONObject()
        val scenarioFactors = LinkedHashMap<String, ScenarioFactorInfo>()
        val sfKeys = sfObj.keys()
        while (sfKeys.hasNext()) {
            val k = sfKeys.next()
            val o = sfObj.getJSONObject(k)
            scenarioFactors[k] = ScenarioFactorInfo(
                dpc1 = o.optDouble("dpc1", 0.0),
                dpc2 = o.optDouble("dpc2", 0.0),
                desc = o.optString("desc", "")
            )
        }

        val svObj = root.optJSONObject("scenario_views") ?: JSONObject()
        val scenarioViews = LinkedHashMap<String, List<AssetForecastItem>>()
        val svKeys = svObj.keys()
        while (svKeys.hasNext()) {
            val k = svKeys.next()
            val arr = svObj.getJSONArray(k)
            val list = ArrayList<AssetForecastItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    AssetForecastItem(
                        asset = o.optString("asset", ""),
                        slug = o.optString("slug", ""),
                        assetClass = o.optString("asset_class", ""),
                        unit = o.optString("unit", "%"),
                        l1 = o.optDouble("l1", 0.0),
                        l2 = o.optDouble("l2", 0.0),
                        signalZ = o.optDouble("signal_z", 0.0),
                        pc1Move = o.optDouble("pc1_move", 0.0),
                        pc2Move = o.optDouble("pc2_move", 0.0),
                        macroMove = o.optDouble("macro_move", 0.0),
                        totalMove = o.optDouble("total_move", 0.0),
                        oosHit = optNullableDouble(o, "oos_hit"),
                        stance = o.optString("stance", "Neutral")
                    )
                )
            }
            scenarioViews[k] = list
        }

        val oosObj = root.optJSONObject("oos_summary") ?: JSONObject()
        val oosSummary = OosSummary(
            nMonths = oosObj.optInt("n_months", 0),
            start = oosObj.optString("start", ""),
            end = oosObj.optString("end", ""),
            pc1HitPct = oosObj.optDouble("pc1_hit_pct", 0.0),
            pc2HitPct = oosObj.optDouble("pc2_hit_pct", 0.0),
            meanRankIc = oosObj.optDouble("mean_rank_ic", 0.0),
            lsAnnRet = oosObj.optDouble("ls_ann_ret", 0.0),
            lsSharpe = oosObj.optDouble("ls_sharpe", 0.0),
            lsMaxDd = oosObj.optDouble("ls_max_dd", 0.0),
            loAnnRet = oosObj.optDouble("lo_ann_ret", 0.0),
            ewAnnRet = oosObj.optDouble("ew_ann_ret", 0.0)
        )

        return MacroPcaDataset(
            generatedAt = root.optString("generated_at", ""),
            latestMonth = root.optString("latest_month", ""),
            sampleMonths = root.optInt("sample_months", 0),
            headline = headline,
            latestMacro = latestMacro,
            eq1 = eq1,
            eq2 = eq2,
            eq1Pred = eq1Pred,
            eq2Pred = eq2Pred,
            dates = parseStringList(root.getJSONArray("dates")),
            pc1Series = parseSeriesMap(root.getJSONObject("pc1_series")),
            pc2Series = parseSeriesMap(root.getJSONObject("pc2_series")),
            macroSeries = parseSeriesMap(root.getJSONObject("macro_series")),
            scenarioFactors = scenarioFactors,
            scenarioViews = scenarioViews,
            oosSummary = oosSummary,
            oosDates = parseStringList(root.getJSONArray("oos_dates")),
            oosSeries = parseSeriesMap(root.getJSONObject("oos_series")),
            sourceLabel = sourceLabel
        )
    }

    private fun parseModelSummary(o: JSONObject): RegressionModelSummary {
        val pArr = o.optJSONArray("params") ?: JSONArray()
        val params = ArrayList<RegressionParam>(pArr.length())
        for (i in 0 until pArr.length()) {
            val p = pArr.getJSONObject(i)
            params.add(
                RegressionParam(
                    name = p.optString("name", ""),
                    beta = p.optDouble("beta", 0.0),
                    tHac = p.optDouble("t_hac", 0.0),
                    pHac = p.optDouble("p_hac", 1.0),
                    sig = p.optString("sig", ""),
                    stdBeta = p.optDouble("std_beta", 0.0)
                )
            )
        }
        return RegressionModelSummary(
            modelId = o.optString("model_id", ""),
            equation = o.optString("equation", ""),
            nObs = o.optInt("n_obs", 0),
            r2Pct = o.optDouble("r2_pct", 0.0),
            adjR2Pct = o.optDouble("adj_r2_pct", 0.0),
            fStat = o.optDouble("f_stat", 0.0),
            fPval = o.optDouble("f_pval", 1.0),
            dw = o.optDouble("dw", 2.0),
            quarterlyR2Pct = o.optDouble("quarterly_r2_pct", 0.0),
            params = params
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
