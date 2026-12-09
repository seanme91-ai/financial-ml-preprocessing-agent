package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class CommodityPcaRepository(private val context: Context) {

    companion object {
        const val REMOTE_PCA_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/commodity_pca.json"
        private const val CACHE_FILENAME = "commodity_pca_cache.json"
        private const val FALLBACK_ASSET = "commodity_pca_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<CommodityPcaDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            // 1. Live GitHub data branch
            runCatching {
                val text = fetchUrl(REMOTE_PCA_URL)
                val parsed = mergeFallbackLoadingsIfMissing(parseDataset(text, sourceLabel = "Live GitHub"))
                cacheFile.writeText(text, Charsets.UTF_8)
                parsed
            }.onSuccess { return@withContext Result.success(it) }

            // 2. Local offline cache
            if (!forceRefresh || cacheFile.exists()) {
                runCatching {
                    if (cacheFile.exists()) {
                        mergeFallbackLoadingsIfMissing(
                            parseDataset(cacheFile.readText(Charsets.UTF_8), sourceLabel = "Cached (Offline)")
                        )
                    } else {
                        null
                    }
                }.getOrNull()?.let { return@withContext Result.success(it) }
            }

            // 3. Bundled fallback asset
            runCatching {
                val text = context.assets.open(FALLBACK_ASSET).bufferedReader().use { it.readText() }
                parseDataset(text, sourceLabel = "Bundled Snapshot")
            }
        }

    private fun mergeFallbackLoadingsIfMissing(dataset: CommodityPcaDataset): CommodityPcaDataset {
        val missingAny = dataset.panels.values.any { it.fullLoadingAssets.isEmpty() || it.fullLoadings.isEmpty() }
        if (!missingAny) return dataset
        val fallback = runCatching {
            val text = context.assets.open(FALLBACK_ASSET).bufferedReader().use { it.readText() }
            parseDataset(text, sourceLabel = "Bundled Snapshot")
        }.getOrNull() ?: return dataset

        val patchedPanels = dataset.panels.mapValues { (k, panel) ->
            if (panel.fullLoadingAssets.isNotEmpty() && panel.fullLoadings.isNotEmpty()) {
                panel
            } else {
                val fb = fallback.panels[k]
                if (fb != null) {
                    panel.copy(
                        fullLoadingAssets = fb.fullLoadingAssets,
                        fullLoadings = fb.fullLoadings
                    )
                } else {
                    panel
                }
            }
        }
        return dataset.copy(panels = patchedPanels)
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

    private fun parseDataset(jsonText: String, sourceLabel: String): CommodityPcaDataset {
        val root = JSONObject(jsonText)
        val generatedAt = root.optString("generated_at", "")
        val latestDate = root.optString("latest_date", "")
        val rollingWindow = root.optInt("rolling_window", 252)

        val ar3Dates = parseStringList(root.getJSONArray("ar3_dates"))
        val ar3Series = parseSeriesMap(root.getJSONObject("ar3_series"))

        val panelsObj = root.getJSONObject("panels")
        val panelsMap = LinkedHashMap<String, CommodityPcaPanel>()
        val keys = panelsObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val pObj = panelsObj.getJSONObject(key)
            val varArr = pObj.optJSONArray("pc_var_exp_pct")
            val varList = ArrayList<Double>()
            if (varArr != null) {
                for (i in 0 until varArr.length()) {
                    varList.add(varArr.optDouble(i, 0.0))
                }
            }
            val latestAr3 = if (pObj.isNull("latest_ar3")) null else pObj.optDouble("latest_ar3", Double.NaN).takeIf { it.isFinite() }
            val latestAr3Z = if (pObj.isNull("latest_ar3_z")) null else pObj.optDouble("latest_ar3_z", Double.NaN).takeIf { it.isFinite() }

            val fullAssetsArr = pObj.optJSONArray("full_loading_assets")
            val fullLoadObj = pObj.optJSONObject("full_loadings")

            panelsMap[key] = CommodityPcaPanel(
                key = key,
                title = pObj.optString("title", key),
                subtitle = pObj.optString("subtitle", ""),
                rollDates = parseStringList(pObj.getJSONArray("roll_dates")),
                loadingAssets = parseStringList(pObj.getJSONArray("loading_assets")),
                defaultVisibleAssets = parseStringList(pObj.getJSONArray("default_visible_assets")),
                pc1Loadings = parseSeriesMap(pObj.getJSONObject("pc1_loadings")),
                pc2Loadings = parseSeriesMap(pObj.getJSONObject("pc2_loadings")),
                scoreDates = parseStringList(pObj.getJSONArray("score_dates")),
                scores = parseSeriesMap(pObj.getJSONObject("scores")),
                fullLoadingAssets = if (fullAssetsArr != null) parseStringList(fullAssetsArr) else emptyList(),
                fullLoadings = if (fullLoadObj != null) parseSeriesMap(fullLoadObj) else emptyMap(),
                pcVarExpPct = varList,
                pcThemes = parseStringList(pObj.optJSONArray("pc_themes") ?: JSONArray()),
                latestAr3 = latestAr3,
                latestAr3Z = latestAr3Z,
                latestRegime = pObj.optString("latest_regime", "Normal")
            )
        }

        return CommodityPcaDataset(
            generatedAt = generatedAt,
            latestDate = latestDate,
            rollingWindow = rollingWindow,
            ar3Dates = ar3Dates,
            ar3Series = ar3Series,
            panels = panelsMap,
            sourceLabel = sourceLabel
        )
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
