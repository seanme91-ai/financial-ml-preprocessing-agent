package com.seananalytics.app.data

enum class KondratievTimeRange(val label: String, val months: Int?) {
    Y5("5Y", 60),
    Y10("10Y", 120),
    Y20("20Y", 240),
    Y40("40Y", 480),
    MAX("MAX", null)
}

data class CycleClockItem(
    val key: String,
    val name: String,
    val cnName: String,
    val wavelength: String,
    val weightPct: Int,
    val phase: String,
    val cfZ: Double,
    val causalLevel: Double,
    val causalMom: Double,
    val monthsInPhase: Int
)

data class AssetRotationItem(
    val asset: String,
    val assetClass: String,
    val annRet: Double,
    val sharpe: Double,
    val winRate: Double,
    val stance: String
)

data class SixthWaveItem(
    val indicator: String,
    val role: String,
    val latest: Double?,
    val pctRank: Double?,
    val signal: String
)

data class SpectralSummaryItem(
    val indicator: String,
    val topPeakY: Double?,
    val kitchinPct: Double,
    val juglarPct: Double,
    val kuznetsPct: Double,
    val kondratievPct: Double
)

data class KeyMacroSnapshot(
    val usCpiYoy: Double?,
    val usPpiYoy: Double?,
    val us10y: Double?,
    val usReal10y: Double?,
    val usTcu: Double?,
    val usBusInvYoy: Double?
)

data class KondratievDataset(
    val generatedAt: String,
    val latestDate: String,
    val resonanceScore: Double,
    val resonanceRegime: String,
    val kitchinQuadrant: String,
    val macroQuadrant: String,
    val waveCoordinate: String,
    val keyMacro: KeyMacroSnapshot,
    val cycles: List<CycleClockItem>,
    val cyclesDates: List<String>,
    val cyclesSeries: Map<String, List<Double?>>,
    val resonanceDates: List<String>,
    val resonanceSeries: Map<String, List<Double?>>,
    val supercycleDates: List<String>,
    val supercycleSeries: Map<String, List<Double?>>,
    val longwaveDates: List<String>,
    val longwaveSeries: Map<String, List<Double?>>,
    val rotationViews: Map<String, List<AssetRotationItem>>,
    val sixthWaveScorecard: List<SixthWaveItem>,
    val spectralSummary: List<SpectralSummaryItem>,
    val sourceLabel: String = "Live GitHub"
)

object KondratievSlicer {

    /**
     * Slice a monthly (monthsPerPoint=1) or quarterly (monthsPerPoint=3) multi-line chart
     * cleanly to the selected KondratievTimeRange and apply series exclusion toggles.
     */
    fun sliceMonthlyWindow(
        dates: List<String>,
        seriesMap: Map<String, List<Double?>>,
        orderedKeys: List<String>,
        timeRange: KondratievTimeRange,
        excludedIds: Set<String>,
        monthsPerPoint: Int = 1
    ): Pair<List<String>, List<ChartLineSeries>> {
        val total = dates.size
        if (total == 0) return emptyList<String>() to emptyList()
        val points = timeRange.months?.let { (it / monthsPerPoint.coerceAtLeast(1)).coerceAtLeast(8) }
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
}
