package com.seananalytics.app.data

enum class AiChartMode(val label: String) {
    LAYERS("Value-Chain Layers"),
    RATIOS("Rotation Ratios")
}

enum class AiTimeRange(val label: String, val weeks: Int?) {
    M3("3M", 13),
    M6("6M", 26),
    Y1("1Y", 52),
    Y3("3Y", 156),
    ALL("ALL", null)
}

enum class AiLayerFilter(val key: String, val label: String) {
    ALL("all", "All"),
    COMPUTE("compute", "Compute"),
    HYPERSCALERS("hyperscalers", "Hyperscalers"),
    POWER_GRID("power_grid", "Power/Grid"),
    SOFTWARE("software", "Software"),
    ROBOTICS("robotics", "Robotics"),
    CHINA_AI("china_ai", "China AI")
}

enum class AiTickerSortMode(val label: String) {
    BY_LAYER("By Layer"),
    RET_1Y_DESC("1Y Return"),
    RET_3M_DESC("3M Mom"),
    RET_1M_DESC("1M Mom"),
    REV_GROWTH_DESC("Rev Growth"),
    FWD_PE_ASC("Lowest P/E"),
    DRAWDOWN_WORST("Deepest DD")
}

enum class AiResearchSubTab(val label: String) {
    ARXIV("arXiv"),
    HUGGING_FACE("Hugging Face"),
    GITHUB("GitHub")
}

data class AiModelInfo(
    val agent: String = "Agent 9 — World AI Trends & Intelligence",
    val architecture: String = "6-Layer AI Value-Chain + CapEx Risk + arXiv/HF/GitHub/News Engine",
    val nTickers: Int = 36,
    val nLayers: Int = 6,
    val dataSources: String = "Yahoo Finance • Agent 2/FRED • arXiv • Hugging Face • GitHub • Global AI News",
    val sheetId: String = "14mcHfsAA28Z3TNsHeiwLBwJyY4b096-sKnVQ5URRLSU"
)

data class AiPillarScore(
    val key: String,
    val label: String,
    val score: Double,
    val weightPct: Int,
    val summary: String
)

data class AiBubbleComponent(
    val key: String,
    val label: String,
    val valueDisplay: String,
    val riskScore: Double,
    val note: String
)

data class AiCycleOverview(
    val compositeScore: Double,
    val regimeKey: String,
    val regimeLabel: String,
    val regimeDescription: String,
    val bubbleRiskScore: Double,
    val bubbleRiskLabel: String,
    val subScores: List<AiPillarScore>,
    val bubbleComponents: List<AiBubbleComponent>,
    val executiveTakeaways: List<String>
)

data class AiMarketSummary(
    val aiComposite1m: Double,
    val aiComposite3m: Double,
    val aiComposite1y: Double,
    val aiCompositeYtd: Double,
    val sp5001m: Double,
    val sp5003m: Double,
    val sp5001y: Double,
    val sp500Ytd: Double,
    val alphaVsSp5003m: Double,
    val alphaVsSp5001y: Double,
    val breadth50dPct: Double,
    val breadth200dPct: Double,
    val medianFwdPe: Double,
    val medianRevGrowthPct: Double,
    val medianOpMarginPct: Double,
    val totalAiMcapTUsd: Double,
    val aiVol63d: Double,
    val leadingLayer: String,
    val laggingLayer: String,
    val computeVsSoftware1ySpread: Double,
    val rotationSignal: String
)

data class AiLayerSummary(
    val key: String,
    val label: String,
    val shortLabel: String,
    val nTickers: Int,
    val ret1w: Double?,
    val ret1m: Double?,
    val ret3m: Double?,
    val ret6m: Double?,
    val ret1y: Double?,
    val retYtd: Double?,
    val alphaSp5003m: Double?,
    val alphaSp5001y: Double?,
    val breadth50dPct: Double,
    val breadth200dPct: Double,
    val avgDrawdown52w: Double,
    val vol63d: Double,
    val medianFwdPe: Double?,
    val medianRevGrowthPct: Double?,
    val medianOpMarginPct: Double?,
    val totalMcapBUsd: Double?,
    val leaderTicker: String,
    val leader1y: Double?
)

data class AiTickerMetric(
    val ticker: String,
    val name: String,
    val layerKey: String,
    val layerLabel: String,
    val isEtf: Boolean,
    val price: Double,
    val ret1w: Double?,
    val ret1m: Double?,
    val ret3m: Double?,
    val ret6m: Double?,
    val ret1y: Double?,
    val retYtd: Double?,
    val alphaSp5001y: Double?,
    val above50d: Boolean,
    val above200d: Boolean,
    val drawdown52w: Double?,
    val vol63d: Double?,
    val mcapBUsd: Double?,
    val fwdPe: Double?,
    val trailingPe: Double?,
    val revGrowthPct: Double?,
    val opMarginPct: Double?
)

data class AiTimeSeriesData(
    val dates: List<String>,
    val layerIndices: Map<String, List<Double?>>,
    val ratios: Map<String, List<Double?>>
)

data class AiMacroIndicator(
    val key: String,
    val label: String,
    val value: Double?,
    val unit: String,
    val yoyPct: Double?,
    val asOf: String,
    val source: String,
    val signal: String
)

data class AiBottleneckItem(
    val key: String,
    val label: String,
    val score: Double,
    val status: String,
    val driverMetric: String,
    val diagnosis: String
)

data class ArxivCategoryStat(
    val category: String,
    val label: String,
    val totalPapers: Int,
    val recent30d: Int
)

data class ArxivThemeStat(
    val key: String,
    val label: String,
    val count: Int,
    val sharePct: Double
)

data class ArxivPaperItem(
    val title: String,
    val date: String,
    val category: String,
    val themeKey: String,
    val theme: String,
    val url: String
)

data class HfRegionShare(
    val region: String,
    val count: Int,
    val sharePct: Double,
    val topOrgs: String
)

data class HfModelItem(
    val id: String,
    val org: String,
    val region: String,
    val pipelineTag: String,
    val likes: Int,
    val downloads: Int,
    val trendingScore: Int,
    val url: String
)

data class GhRepoItem(
    val fullName: String,
    val stars: Int,
    val language: String,
    val category: String,
    val description: String,
    val pushedAt: String,
    val url: String
)

data class AiResearchOssData(
    val arxivTotalCsAi: Int,
    val arxiv30dPapers: Int,
    val arxiv7dPapers: Int,
    val arxivDailyRate30d: Double,
    val arxivVelocityRatio: Double,
    val arxivSampledCount: Int,
    val arxivCategories: List<ArxivCategoryStat>,
    val arxivThemes: List<ArxivThemeStat>,
    val arxivPapers: List<ArxivPaperItem>,
    val hfTrendingCount: Int,
    val hfTotalTopLikes: Int,
    val hfTotalTopDownloads: Int,
    val hfRegionShare: List<HfRegionShare>,
    val hfModels: List<HfModelItem>,
    val ghActive30dTotal: Int,
    val ghNew90dTotal: Int,
    val ghRepos: List<GhRepoItem>
)

data class AiNewsItem(
    val title: String,
    val source: String,
    val publishedAt: String,
    val theme: String,
    val sentiment: String,
    val url: String
)

data class AiNewsData(
    val totalItems: Int,
    val themeCounts: Map<String, Int>,
    val bullishCount: Int,
    val neutralCount: Int,
    val riskCount: Int,
    val items: List<AiNewsItem>
)

data class AiTrendsDataset(
    val generatedAt: String,
    val latestDate: String,
    val modelInfo: AiModelInfo,
    val cycle: AiCycleOverview,
    val marketSummary: AiMarketSummary,
    val layers: List<AiLayerSummary>,
    val tickers: List<AiTickerMetric>,
    val timeSeries: AiTimeSeriesData,
    val macroCapex: List<AiMacroIndicator>,
    val bottlenecks: List<AiBottleneckItem>,
    val researchOss: AiResearchOssData,
    val news: AiNewsData,
    val sourceLabel: String = "Live GitHub"
)

object AiTrendsHelper {

    val LAYER_SERIES_SPECS: List<Pair<String, String>> = listOf(
        "compute" to "Compute",
        "hyperscalers" to "Hyperscalers",
        "power_grid" to "Power/Grid",
        "software" to "Software",
        "robotics" to "Robotics",
        "china_ai" to "China AI",
        "sp500" to "S&P 500"
    )

    val RATIO_SERIES_SPECS: List<Pair<String, String>> = listOf(
        "compute_vs_software" to "Compute / Software",
        "power_vs_sp500" to "Power / S&P 500",
        "ai_vs_rsp" to "AI / Equal-Wt RSP",
        "us_vs_china_ai" to "US / China AI",
        "robotics_vs_sp500" to "Robotics / S&P 500"
    )

    fun buildChartSeries(
        ts: AiTimeSeriesData,
        mode: AiChartMode,
        timeRange: AiTimeRange,
        excludedIds: Set<String>,
        rebaseTo100: Boolean = true
    ): Pair<List<String>, List<ChartLineSeries>> {
        val total = ts.dates.size
        if (total == 0) return emptyList<String>() to emptyList()
        val windowPts = timeRange.weeks?.coerceAtLeast(6)
        val startIdx = if (windowPts == null) 0 else (total - windowPts).coerceAtLeast(0)
        val slicedDates = ts.dates.subList(startIdx, total)

        val specs = if (mode == AiChartMode.LAYERS) LAYER_SERIES_SPECS else RATIO_SERIES_SPECS
        val sourceMap = if (mode == AiChartMode.LAYERS) ts.layerIndices else ts.ratios

        val lines = specs.mapIndexed { idx, (key, label) ->
            val raw = sourceMap[key]
            val sliced = if (raw != null && raw.size == total) {
                raw.subList(startIdx, total)
            } else {
                List(slicedDates.size) { null }
            }
            val plotted = if (rebaseTo100) {
                val base = sliced.firstOrNull { it != null && it.isFinite() && it > 0.0 }
                if (base != null && base > 0.0) {
                    sliced.map { v -> if (v != null && v.isFinite()) (v / base) * 100.0 else null }
                } else {
                    sliced
                }
            } else {
                sliced
            }
            val latest = plotted.lastOrNull { it != null && it.isFinite() }
            ChartLineSeries(
                id = key,
                label = label,
                colorIndex = idx,
                values = plotted,
                latestValue = latest,
                isVisible = key !in excludedIds
            )
        }
        return slicedDates to lines
    }

    fun filterAndSortTickers(
        tickers: List<AiTickerMetric>,
        layerFilter: AiLayerFilter,
        sortMode: AiTickerSortMode
    ): List<AiTickerMetric> {
        val filtered = if (layerFilter == AiLayerFilter.ALL) {
            tickers
        } else {
            tickers.filter { it.layerKey == layerFilter.key }
        }
        return when (sortMode) {
            AiTickerSortMode.BY_LAYER -> filtered
            AiTickerSortMode.RET_1Y_DESC -> filtered.sortedByDescending { it.ret1y ?: Double.NEGATIVE_INFINITY }
            AiTickerSortMode.RET_3M_DESC -> filtered.sortedByDescending { it.ret3m ?: Double.NEGATIVE_INFINITY }
            AiTickerSortMode.RET_1M_DESC -> filtered.sortedByDescending { it.ret1m ?: Double.NEGATIVE_INFINITY }
            AiTickerSortMode.REV_GROWTH_DESC -> filtered.sortedByDescending { it.revGrowthPct ?: Double.NEGATIVE_INFINITY }
            AiTickerSortMode.FWD_PE_ASC -> filtered.sortedBy { it.fwdPe ?: Double.POSITIVE_INFINITY }
            AiTickerSortMode.DRAWDOWN_WORST -> filtered.sortedBy { it.drawdown52w ?: Double.POSITIVE_INFINITY }
        }
    }

    fun filterNews(items: List<AiNewsItem>, themeFilter: String): List<AiNewsItem> {
        if (themeFilter == "All") return items
        return items.filter { it.theme.equals(themeFilter, ignoreCase = true) }
    }
}
