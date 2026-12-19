package com.seananalytics.app.data

enum class MonthlyTimeRange(val label: String, val months: Int?) {
    Y3("3Y", 36),
    Y5("5Y", 60),
    Y10("10Y", 120),
    MAX("MAX", null)
}

data class ChartLineSeries(
    val id: String,
    val label: String,
    val colorIndex: Int,
    val values: List<Double?>,
    val latestValue: Double?,
    val isVisible: Boolean
)

object MonthlySeriesSlicer {

    fun sliceMonthlyWindow(
        dates: List<String>,
        seriesMap: Map<String, List<Double?>>,
        orderedKeys: List<String>,
        timeRange: MonthlyTimeRange,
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
}
