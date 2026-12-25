package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class AiTrendsRepository(private val context: Context) {

    companion object {
        const val REMOTE_AI_TRENDS_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/ai_trends.json"
        private const val CACHE_FILENAME = "ai_trends_cache.json"
        private const val FALLBACK_ASSET = "ai_trends_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<AiTrendsDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            runCatching {
                val text = fetchUrl(REMOTE_AI_TRENDS_URL)
                val parsed = parseDataset(text, sourceLabel = "Live GitHub")
                val tmpFile = File(context.filesDir, "$CACHE_FILENAME.tmp")
                tmpFile.writeText(text, Charsets.UTF_8)
                if (!tmpFile.renameTo(cacheFile)) {
                    cacheFile.writeText(text, Charsets.UTF_8)
                    tmpFile.delete()
                }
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

    internal fun parseDataset(jsonText: String, sourceLabel: String): AiTrendsDataset {
        val root = JSONObject(jsonText)
        val infoObj = root.optJSONObject("model_info") ?: JSONObject()
        val modelInfo = AiModelInfo(
            agent = infoObj.optString("agent", "Agent 9 — World AI Trends & Intelligence"),
            architecture = infoObj.optString("architecture", "6-Layer AI Value-Chain + CapEx Risk + Frontier Engine"),
            nTickers = infoObj.optInt("n_tickers", 36),
            nLayers = infoObj.optInt("n_layers", 6),
            dataSources = infoObj.optString("data_sources", "Yahoo Finance • arXiv • Hugging Face • GitHub • News"),
            sheetId = infoObj.optString("sheet_id", "")
        )

        val cycObj = root.optJSONObject("cycle") ?: JSONObject()
        val subArr = cycObj.optJSONArray("sub_scores") ?: JSONArray()
        val subScores = ArrayList<AiPillarScore>(subArr.length())
        for (i in 0 until subArr.length()) {
            val o = subArr.getJSONObject(i)
            subScores.add(
                AiPillarScore(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    score = o.optDouble("score", 50.0),
                    weightPct = o.optInt("weight_pct", 20),
                    summary = o.optString("summary", "")
                )
            )
        }
        val bubArr = cycObj.optJSONArray("bubble_components") ?: JSONArray()
        val bubbleComponents = ArrayList<AiBubbleComponent>(bubArr.length())
        for (i in 0 until bubArr.length()) {
            val o = bubArr.getJSONObject(i)
            bubbleComponents.add(
                AiBubbleComponent(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    valueDisplay = o.optString("value_display", "—"),
                    riskScore = o.optDouble("risk_score", 50.0),
                    note = o.optString("note", "")
                )
            )
        }
        val cycle = AiCycleOverview(
            compositeScore = cycObj.optDouble("composite_score", 50.0),
            regimeKey = cycObj.optString("regime_key", "ROI_Digestion_Consolidation"),
            regimeLabel = cycObj.optString("regime_label", "CapEx Digestion & Prove-It Phase"),
            regimeDescription = cycObj.optString("regime_description", ""),
            bubbleRiskScore = cycObj.optDouble("bubble_risk_score", 50.0),
            bubbleRiskLabel = cycObj.optString("bubble_risk_label", "Moderate"),
            subScores = subScores,
            bubbleComponents = bubbleComponents,
            executiveTakeaways = parseStringList(cycObj.optJSONArray("executive_takeaways"))
        )

        val mktObj = root.optJSONObject("market_summary") ?: JSONObject()
        val marketSummary = AiMarketSummary(
            aiComposite1m = mktObj.optDouble("ai_composite_1m", 0.0),
            aiComposite3m = mktObj.optDouble("ai_composite_3m", 0.0),
            aiComposite1y = mktObj.optDouble("ai_composite_1y", 0.0),
            aiCompositeYtd = mktObj.optDouble("ai_composite_ytd", 0.0),
            sp5001m = mktObj.optDouble("sp500_1m", 0.0),
            sp5003m = mktObj.optDouble("sp500_3m", 0.0),
            sp5001y = mktObj.optDouble("sp500_1y", 0.0),
            sp500Ytd = mktObj.optDouble("sp500_ytd", 0.0),
            alphaVsSp5003m = mktObj.optDouble("alpha_vs_sp500_3m", 0.0),
            alphaVsSp5001y = mktObj.optDouble("alpha_vs_sp500_1y", 0.0),
            breadth50dPct = mktObj.optDouble("breadth_50d_pct", 50.0),
            breadth200dPct = mktObj.optDouble("breadth_200d_pct", 50.0),
            medianFwdPe = mktObj.optDouble("median_fwd_pe", 25.0),
            medianRevGrowthPct = mktObj.optDouble("median_rev_growth_pct", 15.0),
            medianOpMarginPct = mktObj.optDouble("median_op_margin_pct", 20.0),
            totalAiMcapTUsd = mktObj.optDouble("total_ai_mcap_t_usd", 0.0),
            aiVol63d = mktObj.optDouble("ai_vol_63d", 20.0),
            leadingLayer = mktObj.optString("leading_layer", "Compute"),
            laggingLayer = mktObj.optString("lagging_layer", "Software"),
            computeVsSoftware1ySpread = mktObj.optDouble("compute_vs_software_1y_spread", 0.0),
            rotationSignal = mktObj.optString("rotation_signal", "Balanced Participation")
        )

        val layArr = root.optJSONArray("layers") ?: JSONArray()
        val layers = ArrayList<AiLayerSummary>(layArr.length())
        for (i in 0 until layArr.length()) {
            val o = layArr.getJSONObject(i)
            layers.add(
                AiLayerSummary(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    shortLabel = o.optString("short_label", ""),
                    nTickers = o.optInt("n_tickers", 0),
                    ret1w = optNullableDouble(o, "ret_1w"),
                    ret1m = optNullableDouble(o, "ret_1m"),
                    ret3m = optNullableDouble(o, "ret_3m"),
                    ret6m = optNullableDouble(o, "ret_6m"),
                    ret1y = optNullableDouble(o, "ret_1y"),
                    retYtd = optNullableDouble(o, "ret_ytd"),
                    alphaSp5003m = optNullableDouble(o, "alpha_sp500_3m"),
                    alphaSp5001y = optNullableDouble(o, "alpha_sp500_1y"),
                    breadth50dPct = o.optDouble("breadth_50d_pct", 50.0),
                    breadth200dPct = o.optDouble("breadth_200d_pct", 50.0),
                    avgDrawdown52w = o.optDouble("avg_drawdown_52w", 0.0),
                    vol63d = o.optDouble("vol_63d", 20.0),
                    medianFwdPe = optNullableDouble(o, "median_fwd_pe"),
                    medianRevGrowthPct = optNullableDouble(o, "median_rev_growth_pct"),
                    medianOpMarginPct = optNullableDouble(o, "median_op_margin_pct"),
                    totalMcapBUsd = optNullableDouble(o, "total_mcap_b_usd"),
                    leaderTicker = o.optString("leader_ticker", "—"),
                    leader1y = optNullableDouble(o, "leader_1y")
                )
            )
        }

        val tkArr = root.optJSONArray("tickers") ?: JSONArray()
        val tickers = ArrayList<AiTickerMetric>(tkArr.length())
        for (i in 0 until tkArr.length()) {
            val o = tkArr.getJSONObject(i)
            tickers.add(
                AiTickerMetric(
                    ticker = o.optString("ticker", ""),
                    name = o.optString("name", ""),
                    layerKey = o.optString("layer_key", ""),
                    layerLabel = o.optString("layer_label", ""),
                    isEtf = o.optBoolean("is_etf", false),
                    price = o.optDouble("price", 0.0),
                    ret1w = optNullableDouble(o, "ret_1w"),
                    ret1m = optNullableDouble(o, "ret_1m"),
                    ret3m = optNullableDouble(o, "ret_3m"),
                    ret6m = optNullableDouble(o, "ret_6m"),
                    ret1y = optNullableDouble(o, "ret_1y"),
                    retYtd = optNullableDouble(o, "ret_ytd"),
                    alphaSp5001y = optNullableDouble(o, "alpha_sp500_1y"),
                    above50d = o.optBoolean("above_50d", false),
                    above200d = o.optBoolean("above_200d", false),
                    drawdown52w = optNullableDouble(o, "drawdown_52w"),
                    vol63d = optNullableDouble(o, "vol_63d"),
                    mcapBUsd = optNullableDouble(o, "mcap_b_usd"),
                    fwdPe = optNullableDouble(o, "fwd_pe"),
                    trailingPe = optNullableDouble(o, "trailing_pe"),
                    revGrowthPct = optNullableDouble(o, "rev_growth_pct"),
                    opMarginPct = optNullableDouble(o, "op_margin_pct")
                )
            )
        }

        val tsObj = root.optJSONObject("time_series") ?: JSONObject()
        val timeSeries = AiTimeSeriesData(
            dates = parseStringList(tsObj.optJSONArray("dates")),
            layerIndices = parseSeriesMap(tsObj.optJSONObject("layer_indices")),
            ratios = parseSeriesMap(tsObj.optJSONObject("ratios"))
        )

        val macArr = root.optJSONArray("macro_capex") ?: JSONArray()
        val macroCapex = ArrayList<AiMacroIndicator>(macArr.length())
        for (i in 0 until macArr.length()) {
            val o = macArr.getJSONObject(i)
            macroCapex.add(
                AiMacroIndicator(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    value = optNullableDouble(o, "value"),
                    unit = o.optString("unit", ""),
                    yoyPct = optNullableDouble(o, "yoy_pct"),
                    asOf = o.optString("as_of", ""),
                    source = o.optString("source", ""),
                    signal = o.optString("signal", "")
                )
            )
        }

        val bnArr = root.optJSONArray("bottlenecks") ?: JSONArray()
        val bottlenecks = ArrayList<AiBottleneckItem>(bnArr.length())
        for (i in 0 until bnArr.length()) {
            val o = bnArr.getJSONObject(i)
            bottlenecks.add(
                AiBottleneckItem(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    score = o.optDouble("score", 50.0),
                    status = o.optString("status", "Balanced"),
                    driverMetric = o.optString("driver_metric", ""),
                    diagnosis = o.optString("diagnosis", "")
                )
            )
        }

        val roObj = root.optJSONObject("research_oss") ?: JSONObject()
        val researchOss = parseResearchOss(roObj)

        val nwObj = root.optJSONObject("news") ?: JSONObject()
        val news = parseNews(nwObj)

        return AiTrendsDataset(
            generatedAt = root.optString("generated_at", ""),
            latestDate = root.optString("latest_date", ""),
            modelInfo = modelInfo,
            cycle = cycle,
            marketSummary = marketSummary,
            layers = layers,
            tickers = tickers,
            timeSeries = timeSeries,
            macroCapex = macroCapex,
            bottlenecks = bottlenecks,
            researchOss = researchOss,
            news = news,
            sourceLabel = sourceLabel
        )
    }

    private fun parseResearchOss(ro: JSONObject): AiResearchOssData {
        val catArr = ro.optJSONArray("arxiv_categories") ?: JSONArray()
        val cats = ArrayList<ArxivCategoryStat>(catArr.length())
        for (i in 0 until catArr.length()) {
            val o = catArr.getJSONObject(i)
            cats.add(
                ArxivCategoryStat(
                    category = o.optString("category", ""),
                    label = o.optString("label", ""),
                    totalPapers = o.optInt("total_papers", 0),
                    recent30d = o.optInt("recent_30d", 0)
                )
            )
        }
        val thArr = ro.optJSONArray("arxiv_themes") ?: JSONArray()
        val themes = ArrayList<ArxivThemeStat>(thArr.length())
        for (i in 0 until thArr.length()) {
            val o = thArr.getJSONObject(i)
            themes.add(
                ArxivThemeStat(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    count = o.optInt("count", 0),
                    sharePct = o.optDouble("share_pct", 0.0)
                )
            )
        }
        val papArr = ro.optJSONArray("arxiv_papers") ?: JSONArray()
        val papers = ArrayList<ArxivPaperItem>(papArr.length())
        for (i in 0 until papArr.length()) {
            val o = papArr.getJSONObject(i)
            papers.add(
                ArxivPaperItem(
                    title = o.optString("title", ""),
                    date = o.optString("date", ""),
                    category = o.optString("category", ""),
                    themeKey = o.optString("theme_key", ""),
                    theme = o.optString("theme", ""),
                    url = o.optString("url", "")
                )
            )
        }
        val regArr = ro.optJSONArray("hf_region_share") ?: JSONArray()
        val regions = ArrayList<HfRegionShare>(regArr.length())
        for (i in 0 until regArr.length()) {
            val o = regArr.getJSONObject(i)
            regions.add(
                HfRegionShare(
                    region = o.optString("region", ""),
                    count = o.optInt("count", 0),
                    sharePct = o.optDouble("share_pct", 0.0),
                    topOrgs = o.optString("top_orgs", "")
                )
            )
        }
        val hfArr = ro.optJSONArray("hf_models") ?: JSONArray()
        val hfModels = ArrayList<HfModelItem>(hfArr.length())
        for (i in 0 until hfArr.length()) {
            val o = hfArr.getJSONObject(i)
            hfModels.add(
                HfModelItem(
                    id = o.optString("id", ""),
                    org = o.optString("org", ""),
                    region = o.optString("region", "Other"),
                    pipelineTag = o.optString("pipeline_tag", "text-generation"),
                    likes = o.optInt("likes", 0),
                    downloads = o.optInt("downloads", 0),
                    trendingScore = o.optInt("trending_score", 0),
                    url = o.optString("url", "")
                )
            )
        }
        val ghArr = ro.optJSONArray("gh_repos") ?: JSONArray()
        val ghRepos = ArrayList<GhRepoItem>(ghArr.length())
        for (i in 0 until ghArr.length()) {
            val o = ghArr.getJSONObject(i)
            ghRepos.add(
                GhRepoItem(
                    fullName = o.optString("full_name", ""),
                    stars = o.optInt("stars", 0),
                    language = o.optString("language", "Multi"),
                    category = o.optString("category", "AI"),
                    description = o.optString("description", ""),
                    pushedAt = o.optString("pushed_at", ""),
                    url = o.optString("url", "")
                )
            )
        }
        return AiResearchOssData(
            arxivTotalCsAi = ro.optInt("arxiv_total_cs_ai", 0),
            arxiv30dPapers = ro.optInt("arxiv_30d_papers", 0),
            arxiv7dPapers = ro.optInt("arxiv_7d_papers", 0),
            arxivDailyRate30d = ro.optDouble("arxiv_daily_rate_30d", 0.0),
            arxivVelocityRatio = ro.optDouble("arxiv_velocity_ratio", 1.0),
            arxivSampledCount = ro.optInt("arxiv_sampled_count", 0),
            arxivCategories = cats,
            arxivThemes = themes,
            arxivPapers = papers,
            hfTrendingCount = ro.optInt("hf_trending_count", 0),
            hfTotalTopLikes = ro.optInt("hf_total_top_likes", 0),
            hfTotalTopDownloads = ro.optInt("hf_total_top_downloads", 0),
            hfRegionShare = regions,
            hfModels = hfModels,
            ghActive30dTotal = ro.optInt("gh_active_30d_total", 0),
            ghNew90dTotal = ro.optInt("gh_new_90d_total", 0),
            ghRepos = ghRepos
        )
    }

    private fun parseNews(nw: JSONObject): AiNewsData {
        val tcObj = nw.optJSONObject("theme_counts") ?: JSONObject()
        val tcMap = LinkedHashMap<String, Int>()
        val keys = tcObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            tcMap[k] = tcObj.optInt(k, 0)
        }
        val scObj = nw.optJSONObject("sentiment_counts") ?: JSONObject()
        val itemsArr = nw.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<AiNewsItem>(itemsArr.length())
        for (i in 0 until itemsArr.length()) {
            val o = itemsArr.getJSONObject(i)
            items.add(
                AiNewsItem(
                    title = o.optString("title", ""),
                    source = o.optString("source", ""),
                    publishedAt = o.optString("published_at", ""),
                    theme = o.optString("theme", "Frontier Models"),
                    sentiment = o.optString("sentiment", "neutral"),
                    url = o.optString("url", "")
                )
            )
        }
        return AiNewsData(
            totalItems = nw.optInt("total_items", items.size),
            themeCounts = tcMap,
            bullishCount = scObj.optInt("bullish", 0),
            neutralCount = scObj.optInt("neutral", 0),
            riskCount = scObj.optInt("risk", 0),
            items = items
        )
    }

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.optString(i, ""))
        return list
    }

    private fun parseSeriesMap(obj: JSONObject?): Map<String, List<Double?>> {
        if (obj == null) return emptyMap()
        val map = LinkedHashMap<String, List<Double?>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.optJSONArray(k) ?: continue
            val list = ArrayList<Double?>(arr.length())
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) list.add(null)
                else {
                    val v = arr.optDouble(i, Double.NaN)
                    list.add(if (v.isFinite()) v else null)
                }
            }
            map[k] = list
        }
        return map
    }
}
