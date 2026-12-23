package com.seananalytics.app.data

enum class EconRegionFilter(val key: String, val label: String) {
    ALL("all", "All (12)"),
    ASEAN("ASEAN", "ASEAN"),
    APAC("Asia-Pacific", "Asia-Pacific"),
    DM("DM", "Developed"),
    EM("EM", "Emerging")
}

enum class EconChartMetric(
    val label: String,
    val shortLabel: String,
    val rebaseTo100: Boolean,
    val unitSuffix: String
) {
    CPI_YOY("CPI Inflation (%)", "CPI %", false, "%"),
    POLICY_RATE("Policy Rates (%)", "Rates %", false, "%"),
    EQUITY_INDEX("Equity Indices (=100)", "Equities", true, ""),
    FX_STRENGTH("FX vs USD (=100)", "FX vs USD", true, ""),
    REER("Real Eff. FX (REER)", "REER", false, ""),
    GDP_GROWTH("Real GDP Growth (%)", "GDP %", false, "%")
}

enum class EconTimeRange(val label: String, val years: Int?) {
    Y1("1Y", 1),
    Y3("3Y", 3),
    Y5("5Y", 5),
    ALL("MAX", null)
}

enum class EconSortMode(val label: String) {
    HEALTH_DESC("Health Score"),
    GDP_DESC("GDP Growth"),
    CPI_ASC("Lowest CPI"),
    REAL_RATE_DESC("Real Rate"),
    EQUITY_1Y_DESC("Equity 1Y"),
    FX_1Y_DESC("FX 1Y"),
    CA_DESC("Curr Acct"),
    DEBT_ASC("Lowest Debt")
}

enum class MalaysiaSubTab(val label: String) {
    GDP_SECTORS("GDP & Sectors"),
    TRADE_FX("Trade & BNM FX"),
    PRICES_JOBS("CPI, OPR & Jobs")
}

data class EconModelInfo(
    val agent: String = "Agent 10 — Global & Malaysia Economic Conditions",
    val architecture: String = "12-Country 5-Pillar Macro Health + Business Cycle + DOSM/BNM Live Telemetry",
    val nCountries: Int = 12,
    val dataSources: String = "World Bank • BIS SDMX • BNM • OpenDOSM • Yahoo Finance • Agent 2 Yields",
    val sheetId: String = ""
)

data class EconRegionSummary(
    val key: String,
    val label: String,
    val nCountries: Int,
    val avgHealth: Double,
    val avgGdpYoy: Double,
    val avgCpiYoy: Double,
    val avgEq1y: Double
)

data class EconCycleCounts(
    val goldilocks: Int = 0,
    val reflation: Int = 0,
    val stagflation: Int = 0,
    val slowdown: Int = 0
)

data class EconGlobalOverview(
    val globalHealthScore: Double,
    val globalRegimeKey: String,
    val globalRegimeLabel: String,
    val globalGdpGrowthYoy: Double,
    val globalMedianCpiYoy: Double,
    val globalAvgRealRate: Double,
    val totalGdpTUsd: Double,
    val easingCount: Int,
    val holdCount: Int,
    val tighteningCount: Int,
    val cycleCounts: EconCycleCounts,
    val regions: List<EconRegionSummary>,
    val executiveTakeaways: List<String>
)

data class EconPillarScore(
    val key: String,
    val label: String,
    val score: Double,
    val weightPct: Int
)

data class CountryEconomyMetric(
    val code: String,
    val name: String,
    val shortName: String,
    val flag: String,
    val region: String,
    val group: String,
    val currency: String,
    val centralBank: String,
    val policyRateName: String,
    val healthScore: Double,
    val healthRank: Int,
    val cycleKey: String,
    val cycleLabel: String,
    val pillars: List<EconPillarScore>,
    val gdpGrowthYoy: Double?,
    val gdpPrevYoy: Double?,
    val gdpAsOf: String,
    val gdpNominalTUsd: Double?,
    val gdpPerCapitaUsd: Int?,
    val cpiYoy: Double?,
    val cpi12mChg: Double?,
    val cpiAsOf: String,
    val unemploymentPct: Double?,
    val unemploymentAsOf: String,
    val policyRatePct: Double?,
    val policyRate12mChg: Double?,
    val policyAsOf: String,
    val realPolicyRatePct: Double?,
    val policyStance: String,
    val yield2y: Double?,
    val yield10y: Double?,
    val yield2s10sBps: Double?,
    val spreadVsUs10yBps: Double?,
    val currentAccountGdp: Double?,
    val fiscalBalanceGdp: Double?,
    val govDebtGdp: Double?,
    val govDebtAsOf: String,
    val privateCreditGdp: Double?,
    val creditGapPp: Double?,
    val propertyYoyPct: Double?,
    val reerIndex: Double?,
    val reer12mPct: Double?,
    val exportsGdp: Double?,
    val gfcfGdp: Double?,
    val manufacturingGdp: Double?,
    val reservesUsdB: Double?,
    val reservesMonths: Double?,
    val equityName: String,
    val equityTicker: String,
    val equityPrice: Double?,
    val equityRet1m: Double?,
    val equityRet3m: Double?,
    val equityRet1y: Double?,
    val equityRetYtd: Double?,
    val equityDrawdown52w: Double?,
    val equityAbove200d: Boolean,
    val etfTicker: String,
    val etfPe: Double?,
    val etfDivYieldPct: Double?,
    val fxQuoteLabel: String,
    val fxSpot: Double?,
    val fxRet1m: Double?,
    val fxRet3m: Double?,
    val fxRet1y: Double?,
    val fxRetYtd: Double?,
    val strengths: List<String>,
    val risks: List<String>,
    val policyOutlook: String
)

data class MalaysiaInterbankRates(
    val date: String,
    val overnight: Double?,
    val week1: Double?,
    val month1: Double?
)

data class MalaysiaBnmFxItem(
    val currency: String,
    val unit: Int,
    val pair: String,
    val middleRate: Double,
    val buyingRate: Double?,
    val sellingRate: Double?,
    val date: String
)

data class MalaysiaQuarterlyGdp(
    val date: String,
    val quarter: String,
    val yoyPct: Double?,
    val qoqPct: Double?,
    val absRmB: Double?
)

data class MalaysiaSectorItem(
    val code: String,
    val label: String,
    val yoyPct: Double?,
    val qoqPct: Double?,
    val sharePct: Double?,
    val absRmB: Double?
)

data class MalaysiaMonthlyCpi(
    val month: String,
    val headlineYoy: Double?,
    val coreYoy: Double?
)

data class MalaysiaLaborData(
    val date: String,
    val unemploymentRate: Double?,
    val participationRate: Double?,
    val employedMillions: Double?,
    val unemployedThousands: Double?
)

data class MalaysiaIpiData(
    val date: String,
    val yoyPct: Double?,
    val momPct: Double?
)

data class MalaysiaMonthlyTrade(
    val month: String,
    val exportsRmB: Double?,
    val importsRmB: Double?,
    val balanceRmB: Double?
)

data class MalaysiaSitcTrade(
    val section: String,
    val label: String,
    val exportsRmB: Double?,
    val importsRmB: Double?,
    val balanceRmB: Double?,
    val exportSharePct: Double?
)

data class MacroCommodityDriver(
    val ticker: String,
    val label: String,
    val unit: String,
    val price: Double?,
    val ret1m: Double?,
    val ret3m: Double?,
    val ret1y: Double?,
    val role: String
)

data class MalaysiaSpotlightData(
    val oprRate: Double?,
    val oprDate: String,
    val oprLastChangeBps: Int,
    val interbank: MalaysiaInterbankRates,
    val bnmFxDate: String,
    val bnmFx: List<MalaysiaBnmFxItem>,
    val latestGdpQuarter: String,
    val latestGdpYoy: Double?,
    val latestGdpQoq: Double?,
    val gdpQuarterly: List<MalaysiaQuarterlyGdp>,
    val supplyQuarter: String,
    val supplySectors: List<MalaysiaSectorItem>,
    val demandComponents: List<MalaysiaSectorItem>,
    val latestCpiMonth: String,
    val latestHeadlineCpiYoy: Double?,
    val latestCoreCpiYoy: Double?,
    val cpiMonthly: List<MalaysiaMonthlyCpi>,
    val labor: MalaysiaLaborData,
    val ipi: MalaysiaIpiData,
    val tradeMonth: String,
    val tradeExportsRmB: Double?,
    val tradeImportsRmB: Double?,
    val tradeBalanceRmB: Double?,
    val tradeExportsYoyPct: Double?,
    val tradeMonthly: List<MalaysiaMonthlyTrade>,
    val tradeSitc: List<MalaysiaSitcTrade>,
    val commodityDrivers: List<MacroCommodityDriver>,
    val reservesUsdB: Double?,
    val bisCreditGap: Double?
)

data class EconTimeSeriesData(
    val weeklyDates: List<String>,
    val equityIndices: Map<String, List<Double?>>,
    val fxStrength: Map<String, List<Double?>>,
    val cpiDates: List<String>,
    val cpiYoy: Map<String, List<Double?>>,
    val policyDates: List<String>,
    val policyRates: Map<String, List<Double?>>,
    val reerDates: List<String>,
    val reer: Map<String, List<Double?>>,
    val gdpDates: List<String>,
    val gdpGrowth: Map<String, List<Double?>>
)

data class EconNewsItem(
    val title: String,
    val source: String,
    val publishedAt: String,
    val focus: String,
    val theme: String,
    val sentiment: String,
    val url: String
)

data class EconNewsData(
    val totalItems: Int,
    val focusCounts: Map<String, Int>,
    val positiveCount: Int,
    val neutralCount: Int,
    val riskCount: Int,
    val items: List<EconNewsItem>
)

data class GlobalEconomyDataset(
    val generatedAt: String,
    val latestDate: String,
    val modelInfo: EconModelInfo,
    val overview: EconGlobalOverview,
    val countries: List<CountryEconomyMetric>,
    val malaysiaSpotlight: MalaysiaSpotlightData,
    val timeSeries: EconTimeSeriesData,
    val news: EconNewsData,
    val sourceLabel: String = "Live GitHub"
)

object GlobalEconomyHelper {

    val DEFAULT_CHART_COUNTRIES: Set<String> = setOf("MY", "US", "CN", "SG", "JP", "EU")

    val COUNTRY_ORDER: List<Pair<String, String>> = listOf(
        "MY" to "MY",
        "US" to "US",
        "CN" to "CN",
        "SG" to "SG",
        "EU" to "EU",
        "JP" to "JP",
        "IN" to "IN",
        "ID" to "ID",
        "KR" to "KR",
        "GB" to "UK",
        "DE" to "DE",
        "AU" to "AU"
    )

    fun buildComparisonChart(
        ts: EconTimeSeriesData,
        metric: EconChartMetric,
        timeRange: EconTimeRange,
        selectedCountryCodes: Set<String>
    ): Pair<List<String>, List<ChartLineSeries>> {
        val (dates, seriesMap, ptsPerYear) = when (metric) {
            EconChartMetric.CPI_YOY -> Triple(ts.cpiDates, ts.cpiYoy, 12)
            EconChartMetric.POLICY_RATE -> Triple(ts.policyDates, ts.policyRates, 12)
            EconChartMetric.EQUITY_INDEX -> Triple(ts.weeklyDates, ts.equityIndices, 52)
            EconChartMetric.FX_STRENGTH -> Triple(ts.weeklyDates, ts.fxStrength, 52)
            EconChartMetric.REER -> Triple(ts.reerDates, ts.reer, 12)
            EconChartMetric.GDP_GROWTH -> Triple(ts.gdpDates, ts.gdpGrowth, 1)
        }
        val total = dates.size
        if (total == 0) return emptyList<String>() to emptyList()

        val windowPts = timeRange.years?.let { yrs ->
            (yrs * ptsPerYear).coerceAtLeast(if (ptsPerYear == 1) 4 else 6)
        }
        val startIdx = if (windowPts == null) 0 else (total - windowPts).coerceAtLeast(0)
        val slicedDates = dates.subList(startIdx, total)

        val lines = COUNTRY_ORDER.mapIndexed { idx, (code, shortLbl) ->
            val raw = seriesMap[code]
            val sliced = if (raw != null && raw.size == total) {
                raw.subList(startIdx, total)
            } else {
                List(slicedDates.size) { null }
            }
            val plotted = if (metric.rebaseTo100) {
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
                id = code,
                label = shortLbl,
                colorIndex = idx,
                values = plotted,
                latestValue = latest,
                isVisible = code in selectedCountryCodes
            )
        }
        return slicedDates to lines
    }

    fun buildMalaysiaCpiChart(
        spotlight: MalaysiaSpotlightData
    ): Pair<List<String>, List<ChartLineSeries>> {
        val pts = spotlight.cpiMonthly
        if (pts.isEmpty()) return emptyList<String>() to emptyList()
        val dates = pts.map { "${it.month}-01" }
        val headVals = pts.map { it.headlineYoy }
        val coreVals = pts.map { it.coreYoy }
        val lines = listOf(
            ChartLineSeries(
                id = "my_head_cpi",
                label = "Headline CPI",
                colorIndex = 0,
                values = headVals,
                latestValue = headVals.lastOrNull { it != null && it.isFinite() },
                isVisible = true
            ),
            ChartLineSeries(
                id = "my_core_cpi",
                label = "Core CPI",
                colorIndex = 1,
                values = coreVals,
                latestValue = coreVals.lastOrNull { it != null && it.isFinite() },
                isVisible = true
            )
        )
        return dates to lines
    }

    fun buildMalaysiaGdpChart(
        spotlight: MalaysiaSpotlightData
    ): Pair<List<String>, List<ChartLineSeries>> {
        val pts = spotlight.gdpQuarterly
        if (pts.isEmpty()) return emptyList<String>() to emptyList()
        val dates = pts.map { it.date }
        val yoyVals = pts.map { it.yoyPct }
        val qoqVals = pts.map { it.qoqPct }
        val lines = listOf(
            ChartLineSeries(
                id = "my_gdp_yoy",
                label = "Real GDP YoY",
                colorIndex = 2,
                values = yoyVals,
                latestValue = yoyVals.lastOrNull { it != null && it.isFinite() },
                isVisible = true
            ),
            ChartLineSeries(
                id = "my_gdp_qoq",
                label = "QoQ %",
                colorIndex = 0,
                values = qoqVals,
                latestValue = qoqVals.lastOrNull { it != null && it.isFinite() },
                isVisible = true
            )
        )
        return dates to lines
    }

    fun filterCountries(
        countries: List<CountryEconomyMetric>,
        regionFilter: EconRegionFilter
    ): List<CountryEconomyMetric> {
        return when (regionFilter) {
            EconRegionFilter.ALL -> countries
            EconRegionFilter.ASEAN -> countries.filter { it.region == "ASEAN" }
            EconRegionFilter.APAC -> countries.filter { it.region == "Asia-Pacific" || it.region == "ASEAN" }
            EconRegionFilter.DM -> countries.filter { it.group == "DM" }
            EconRegionFilter.EM -> countries.filter { it.group == "EM" }
        }
    }

    fun filterAndSortCountries(
        countries: List<CountryEconomyMetric>,
        regionFilter: EconRegionFilter,
        sortMode: EconSortMode
    ): List<CountryEconomyMetric> {
        val filtered = filterCountries(countries, regionFilter)
        return when (sortMode) {
            EconSortMode.HEALTH_DESC -> filtered.sortedByDescending { it.healthScore }
            EconSortMode.GDP_DESC -> filtered.sortedByDescending { it.gdpGrowthYoy ?: Double.NEGATIVE_INFINITY }
            EconSortMode.CPI_ASC -> filtered.sortedBy { it.cpiYoy ?: Double.POSITIVE_INFINITY }
            EconSortMode.REAL_RATE_DESC -> filtered.sortedByDescending { it.realPolicyRatePct ?: Double.NEGATIVE_INFINITY }
            EconSortMode.EQUITY_1Y_DESC -> filtered.sortedByDescending { it.equityRet1y ?: Double.NEGATIVE_INFINITY }
            EconSortMode.FX_1Y_DESC -> filtered.sortedByDescending { it.fxRet1y ?: Double.NEGATIVE_INFINITY }
            EconSortMode.CA_DESC -> filtered.sortedByDescending { it.currentAccountGdp ?: Double.NEGATIVE_INFINITY }
            EconSortMode.DEBT_ASC -> filtered.sortedBy { it.govDebtGdp ?: Double.POSITIVE_INFINITY }
        }
    }

    fun filterNews(items: List<EconNewsItem>, focusFilter: String): List<EconNewsItem> {
        if (focusFilter == "All") return items
        return items.filter { it.focus.equals(focusFilter, ignoreCase = true) }
    }
}
