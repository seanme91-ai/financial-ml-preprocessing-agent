package com.seananalytics.app.data

enum class MacroPcaTimeRange(val label: String, val months: Int?) {
    Y3("3Y", 36),
    Y5("5Y", 60),
    Y10("10Y", 120),
    MAX("MAX", null)
}

enum class MacroRegressionMode(val label: String) {
    STRUCTURAL("Structural OLS"),
    PREDICTIVE("Predictive (t→t+1)")
}

enum class MacroAssetFilter(val label: String) {
    ALL("All (40)"),
    EQUITIES("Equities"),
    BONDS_RATES("Bonds & Rates"),
    COMMODITIES("Commodities"),
    FX("FX")
}

data class MacroHeadline(
    val pc1Hat: Double,
    val pc1Pred: Double,
    val pc1StructAr1: Double,
    val pc1Regime: String,
    val pc2Hat: Double,
    val pc2Pred: Double,
    val pc2StructAr1: Double,
    val pc2Regime: String,
    val macroStance: String
)

data class LatestMacroSnapshot(
    val gmMinusGy: Double,
    val gM: Double,
    val gY: Double,
    val fiscalDefGdp: Double,
    val dFiscalGdp: Double,
    val tradeBalGdp: Double,
    val dTradeGdp: Double,
    val cpiYoy: Double,
    val dCpiYoy: Double,
    val ppiYoy: Double,
    val real10yDfii10: Double,
    val dReal10y: Double,
    val real10yClev: Double,
    val capexGdp: Double,
    val dCapexGdp: Double
)

data class RegressionParam(
    val name: String,
    val beta: Double,
    val tHac: Double,
    val pHac: Double,
    val sig: String,
    val stdBeta: Double
)

data class RegressionModelSummary(
    val modelId: String,
    val equation: String,
    val nObs: Int,
    val r2Pct: Double,
    val adjR2Pct: Double,
    val fStat: Double,
    val fPval: Double,
    val dw: Double,
    val quarterlyR2Pct: Double,
    val params: List<RegressionParam>
)

data class AssetForecastItem(
    val asset: String,
    val slug: String,
    val assetClass: String,
    val unit: String,
    val l1: Double,
    val l2: Double,
    val signalZ: Double,
    val pc1Move: Double,
    val pc2Move: Double,
    val macroMove: Double,
    val totalMove: Double,
    val oosHit: Double?,
    val stance: String
)

data class ScenarioFactorInfo(
    val dpc1: Double,
    val dpc2: Double,
    val desc: String
)

data class OosSummary(
    val nMonths: Int,
    val start: String,
    val end: String,
    val pc1HitPct: Double,
    val pc2HitPct: Double,
    val meanRankIc: Double,
    val lsAnnRet: Double,
    val lsSharpe: Double,
    val lsMaxDd: Double,
    val loAnnRet: Double,
    val ewAnnRet: Double
)

data class MacroPcaDataset(
    val generatedAt: String,
    val latestMonth: String,
    val sampleMonths: Int,
    val headline: MacroHeadline,
    val latestMacro: LatestMacroSnapshot,
    val eq1: RegressionModelSummary,
    val eq2: RegressionModelSummary,
    val eq1Pred: RegressionModelSummary,
    val eq2Pred: RegressionModelSummary,
    val dates: List<String>,
    val pc1Series: Map<String, List<Double?>>,
    val pc2Series: Map<String, List<Double?>>,
    val macroSeries: Map<String, List<Double?>>,
    val scenarioFactors: Map<String, ScenarioFactorInfo>,
    val scenarioViews: Map<String, List<AssetForecastItem>>,
    val oosSummary: OosSummary,
    val oosDates: List<String>,
    val oosSeries: Map<String, List<Double?>>,
    val sourceLabel: String = "Live GitHub"
)

object MacroPcaSlicer {

    fun sliceMonthlyWindow(
        dates: List<String>,
        seriesMap: Map<String, List<Double?>>,
        orderedKeys: List<String>,
        timeRange: MacroPcaTimeRange,
        excludedIds: Set<String>
    ): Pair<List<String>, List<ChartLineSeries>> {
        val total = dates.size
        if (total == 0) return emptyList<String>() to emptyList()
        val points = timeRange.months?.coerceAtLeast(6)
        val startIdx = if (points == null) 0 else (total - points).coerceAtLeast(0)
        val slicedDates = dates.subList(startIdx, total)

        val lines = orderedKeys.mapIndexed { idx, key ->
            val raw = seriesMap[key]
            val slicedVals = if (raw != null && raw.size == total) {
                raw.subList(startIdx, total)
            } else {
                List(slicedDates.size) { null }
            }
            val latest = slicedVals.lastOrNull { it != null && it.isFinite() }
            ChartLineSeries(
                id = key,
                label = key,
                colorIndex = idx,
                values = slicedVals,
                latestValue = latest,
                isVisible = key !in excludedIds
            )
        }
        return slicedDates to lines
    }

    fun filterAssets(
        items: List<AssetForecastItem>,
        filter: MacroAssetFilter
    ): List<AssetForecastItem> = when (filter) {
        MacroAssetFilter.ALL -> items
        MacroAssetFilter.EQUITIES -> items.filter { it.assetClass.contains("Equity", ignoreCase = true) }
        MacroAssetFilter.BONDS_RATES -> items.filter {
            it.assetClass.contains("Fixed Income", ignoreCase = true) ||
                it.assetClass.contains("Yield", ignoreCase = true) ||
                it.assetClass.contains("Rate", ignoreCase = true)
        }
        MacroAssetFilter.COMMODITIES -> items.filter { it.assetClass.contains("Commodity", ignoreCase = true) }
        MacroAssetFilter.FX -> items.filter { it.assetClass.contains("FX", ignoreCase = true) }
    }
}
