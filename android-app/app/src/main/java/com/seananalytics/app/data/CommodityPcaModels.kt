package com.seananalytics.app.data

enum class CommodityPcaMode(
    val key: String,
    val displayName: String,
    val shortName: String
) {
    LEVEL("levels", "PCA Level", "Level PCA"),
    RETURN("returns", "PCA Return", "Return PCA"),
    RATIO_LEVEL("ratios", "PCA Ratio Level", "Ratio Level"),
    RATIO_RETURN("ratio_returns", "PCA Ratio Return", "Ratio Return")
}

enum class PcaTimeRange(val label: String, val tradingDays: Int?) {
    Y1("1Y", 252),
    Y3("3Y", 756),
    Y5("5Y", 1260),
    Y10("10Y", 2520),
    MAX("MAX", null)
}

data class CommodityPcaPanel(
    val key: String,
    val title: String,
    val subtitle: String,
    val rollDates: List<String>,
    val loadingAssets: List<String>,
    val defaultVisibleAssets: List<String>,
    val pc1Loadings: Map<String, List<Double?>>,
    val pc2Loadings: Map<String, List<Double?>>,
    val scoreDates: List<String>,
    val scores: Map<String, List<Double?>>, // PC1, PC2, PC3
    val pcVarExpPct: List<Double>,
    val pcThemes: List<String>,
    val latestAr3: Double?,
    val latestAr3Z: Double?,
    val latestRegime: String
)

data class CommodityPcaDataset(
    val generatedAt: String,
    val latestDate: String,
    val rollingWindow: Int,
    val ar3Dates: List<String>,
    val ar3Series: Map<String, List<Double?>>, // levels, returns, ratios, ratio_returns
    val panels: Map<String, CommodityPcaPanel>,
    val sourceLabel: String = "Live GitHub"
)

data class ChartLineSeries(
    val id: String,
    val label: String,
    val colorIndex: Int,
    val values: List<Double?>,
    val latestValue: Double?,
    val isVisible: Boolean
)

object CommodityPcaSlicer {

    fun sliceWindow(
        dates: List<String>,
        seriesMap: Map<String, List<Double?>>,
        orderedKeys: List<String>,
        labelMap: Map<String, String> = emptyMap(),
        timeRange: PcaTimeRange,
        excludedIds: Set<String>
    ): Pair<List<String>, List<ChartLineSeries>> {
        val total = dates.size
        if (total == 0) return emptyList<String>() to emptyList()
        val startIdx = if (timeRange.tradingDays == null) 0 else (total - timeRange.tradingDays).coerceAtLeast(0)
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
                label = labelMap[key] ?: shortCommodityLabel(key),
                colorIndex = idx,
                values = slicedVals,
                latestValue = latest,
                isVisible = key !in excludedIds
            )
        }
        return slicedDates to lines
    }

    fun shortCommodityLabel(name: String): String = when (name) {
        "WTI Crude" -> "WTI"
        "Natural Gas" -> "NatGas"
        "Soybeans" -> "Soybeans"
        "Heating Oil / WTI" -> "HO / WTI"
        "RBOB / Heating Oil" -> "RBOB / HO"
        else -> name
    }
}
