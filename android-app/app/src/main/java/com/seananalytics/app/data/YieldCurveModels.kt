package com.seananalytics.app.data

import kotlin.math.abs

/**
 * Standard sovereign bond maturities along a non-linear visual X-axis (0.0..1.0)
 * so short-end maturities (3M–2Y) remain clearly readable alongside 10Y–30Y tenors.
 */
enum class YieldMaturity(
    val label: String,
    val years: Double,
    val axisPosition: Float
) {
    M3("3M", 0.25, 0.00f),
    M6("6M", 0.50, 0.14f),
    Y1("1Y", 1.0, 0.28f),
    Y2("2Y", 2.0, 0.43f),
    Y5("5Y", 5.0, 0.60f),
    Y10("10Y", 10.0, 0.76f),
    Y20("20Y", 20.0, 0.89f),
    Y30("30Y", 30.0, 1.00f)
}

/**
 * Sovereign yield curve definitions for 7 major global economies,
 * mapped directly to the preprocessed keys in market_data.json.
 */
enum class CountryYieldCurve(
    val id: String,
    val displayName: String,
    val shortName: String,
    val flag: String,
    val currency: String,
    val colorIndex: Int,
    val tenors: Map<YieldMaturity, String>
) {
    US(
        id = "us",
        displayName = "United States",
        shortName = "US",
        flag = "🇺🇸",
        currency = "USD",
        colorIndex = 0,
        tenors = linkedMapOf(
            YieldMaturity.M3 to "US 3M Yield (pct)",
            YieldMaturity.M6 to "US 6M Yield (pct)",
            YieldMaturity.Y1 to "US 1Y Yield (pct)",
            YieldMaturity.Y2 to "US 2Y Yield (pct)",
            YieldMaturity.Y5 to "US 5Y Yield (pct)",
            YieldMaturity.Y10 to "US 10Y Yield (pct)",
            YieldMaturity.Y30 to "US 30Y Yield (pct)"
        )
    ),
    EURO_AREA(
        id = "ea",
        displayName = "Euro Area (AAA)",
        shortName = "Euro",
        flag = "🇪🇺",
        currency = "EUR",
        colorIndex = 1,
        tenors = linkedMapOf(
            YieldMaturity.M3 to "EA 3M Yield (pct)",
            YieldMaturity.M6 to "EA 6M Yield (pct)",
            YieldMaturity.Y1 to "EA 1Y Yield (pct)",
            YieldMaturity.Y2 to "EA 2Y Yield (pct)",
            YieldMaturity.Y5 to "EA 5Y Yield (pct)",
            YieldMaturity.Y10 to "EA 10Y Yield (pct)",
            YieldMaturity.Y30 to "EA 30Y Yield (pct)"
        )
    ),
    UK(
        id = "uk",
        displayName = "United Kingdom",
        shortName = "UK",
        flag = "🇬🇧",
        currency = "GBP",
        colorIndex = 2,
        tenors = linkedMapOf(
            YieldMaturity.M6 to "UK 6M Yield (pct)",
            YieldMaturity.Y1 to "UK 1Y Yield (pct)",
            YieldMaturity.Y2 to "UK 2Y Yield (pct)",
            YieldMaturity.Y5 to "UK 5Y Yield (pct)",
            YieldMaturity.Y10 to "UK 10Y Yield (pct)",
            YieldMaturity.Y20 to "UK 20Y Yield (pct)",
            YieldMaturity.Y30 to "UK 30Y Yield (pct)"
        )
    ),
    JAPAN(
        id = "jp",
        displayName = "Japan (JGB)",
        shortName = "Japan",
        flag = "🇯🇵",
        currency = "JPY",
        colorIndex = 3,
        tenors = linkedMapOf(
            YieldMaturity.Y1 to "JP 1Y Yield (pct)",
            YieldMaturity.Y2 to "JP 2Y Yield (pct)",
            YieldMaturity.Y5 to "JP 5Y Yield (pct)",
            YieldMaturity.Y10 to "JP 10Y Yield (pct)",
            YieldMaturity.Y30 to "JP 30Y Yield (pct)"
        )
    ),
    CHINA(
        id = "cn",
        displayName = "China (CGB)",
        shortName = "China",
        flag = "🇨🇳",
        currency = "CNY",
        colorIndex = 4,
        tenors = linkedMapOf(
            YieldMaturity.Y2 to "China 2Y Yield (pct)",
            YieldMaturity.Y5 to "China 5Y Yield (pct)",
            YieldMaturity.Y10 to "China 10Y Yield (pct)",
            YieldMaturity.Y30 to "China 30Y Yield (pct)"
        )
    ),
    SINGAPORE(
        id = "sg",
        displayName = "Singapore (SGS)",
        shortName = "SG",
        flag = "🇸🇬",
        currency = "SGD",
        colorIndex = 5,
        tenors = linkedMapOf(
            YieldMaturity.Y1 to "SG 1Y Yield (pct)",
            YieldMaturity.Y2 to "SG 2Y Yield (pct)",
            YieldMaturity.Y5 to "SG 5Y Yield (pct)",
            YieldMaturity.Y10 to "SG 10Y Yield (pct)",
            YieldMaturity.Y20 to "SG 20Y Yield (pct)"
        )
    ),
    CANADA(
        id = "ca",
        displayName = "Canada (GoC)",
        shortName = "Canada",
        flag = "🇨🇦",
        currency = "CAD",
        colorIndex = 6,
        tenors = linkedMapOf(
            YieldMaturity.Y2 to "CA 2Y Yield (pct)",
            YieldMaturity.Y5 to "CA 5Y Yield (pct)",
            YieldMaturity.Y10 to "CA 10Y Yield (pct)",
            YieldMaturity.Y30 to "CA 30Y Yield (pct)"
        )
    )
}

enum class YieldCurveMode(val label: String) {
    COMPARE_COUNTRIES("Compare Countries"),
    HISTORICAL_SHIFT("Historical Shift")
}

enum class CurveShape(val label: String) {
    NORMAL("Normal"),
    FLAT("Flat"),
    INVERTED("Inverted"),
    UNKNOWN("—")
}

enum class CurveHorizon(
    val id: String,
    val label: String,
    val tradingDaysBack: Int,
    val colorIndex: Int,
    val dashed: Boolean
) {
    LATEST("latest", "Latest", 0, 0, false),
    M1("1m", "1M Ago", 21, 1, true),
    M3("3m", "3M Ago", 63, 2, true),
    Y1("1y", "1Y Ago", 252, 4, true),
    Y3("3y", "3Y Ago", 756, 6, true),
    Y5("5y", "5Y Ago", 1260, 3, true)
}

data class DatePreset(
    val label: String,
    val tradingDaysBack: Int? = null,
    val fixedDate: String? = null
)

val YIELD_DATE_PRESETS = listOf(
    DatePreset("Latest", tradingDaysBack = 0),
    DatePreset("1M", tradingDaysBack = 21),
    DatePreset("3M", tradingDaysBack = 63),
    DatePreset("1Y", tradingDaysBack = 252),
    DatePreset("2Y", tradingDaysBack = 504),
    DatePreset("5Y", tradingDaysBack = 1260),
    DatePreset("COVID '20", fixedDate = "2020-03-18"),
    DatePreset("GFC '08", fixedDate = "2008-10-15")
)

data class YieldCurveLine(
    val id: String,
    val label: String,
    val subLabel: String,
    val dateLabel: String,
    val colorIndex: Int,
    val dashed: Boolean,
    val points: Map<YieldMaturity, Double?>,
    val yield10Y: Double?,
    val spread2s10sBps: Double?,
    val spread3m10yBps: Double?,
    val spreadVsUs10YBps: Double?,
    val shape: CurveShape
)

object YieldCurveCalculator {

    /**
     * Resolve value at dateIndex with small causal backward lookup (up to maxLookback trading days)
     * to handle regional sovereign bond market holidays cleanly.
     */
    fun resolveYieldAt(
        dataset: MarketDataset,
        seriesKey: String,
        dateIndex: Int,
        maxLookback: Int = 5
    ): Double? {
        val values = dataset.series[seriesKey] ?: return null
        if (values.isEmpty()) return null
        val clamped = dateIndex.coerceIn(0, values.lastIndex)
        val lo = (clamped - maxLookback).coerceAtLeast(0)
        for (i in clamped downTo lo) {
            val v = values[i]
            if (v != null && v.isFinite()) return v
        }
        return null
    }

    fun classifyShape(spread2s10sBps: Double?): CurveShape {
        if (spread2s10sBps == null || !spread2s10sBps.isFinite()) return CurveShape.UNKNOWN
        return when {
            spread2s10sBps <= -15.0 -> CurveShape.INVERTED
            spread2s10sBps >= 15.0 -> CurveShape.NORMAL
            else -> CurveShape.FLAT
        }
    }

    fun findDateIndex(dates: List<String>, targetIso: String): Int {
        if (dates.isEmpty()) return 0
        var best = 0
        for (i in dates.indices) {
            if (dates[i] <= targetIso) {
                best = i
            } else {
                break
            }
        }
        return best
    }

    fun resolvePresetIndex(dates: List<String>, preset: DatePreset): Int {
        if (dates.isEmpty()) return 0
        preset.fixedDate?.let { return findDateIndex(dates, it) }
        val back = preset.tradingDaysBack ?: 0
        return (dates.lastIndex - back).coerceIn(0, dates.lastIndex)
    }

    fun buildCountryComparison(
        dataset: MarketDataset,
        dateIndex: Int,
        selectedCountries: Set<CountryYieldCurve>
    ): List<YieldCurveLine> {
        if (dataset.dates.isEmpty()) return emptyList()
        val idx = dateIndex.coerceIn(0, dataset.dates.lastIndex)
        val dateStr = dataset.dates[idx]
        val us10Y = resolveYieldAt(dataset, "US 10Y Yield (pct)", idx)

        return CountryYieldCurve.entries
            .filter { it in selectedCountries }
            .map { country ->
                val pts = linkedMapOf<YieldMaturity, Double?>()
                for ((mat, key) in country.tenors) {
                    pts[mat] = resolveYieldAt(dataset, key, idx)
                }
                val y2 = pts[YieldMaturity.Y2]
                val y3m = pts[YieldMaturity.M3]
                val y10 = pts[YieldMaturity.Y10]
                val s2s10s = if (y10 != null && y2 != null) (y10 - y2) * 100.0 else null
                val s3m10y = if (y10 != null && y3m != null) (y10 - y3m) * 100.0 else null
                val vsUs10 = if (country != CountryYieldCurve.US && y10 != null && us10Y != null) {
                    (y10 - us10Y) * 100.0
                } else {
                    null
                }
                YieldCurveLine(
                    id = country.id,
                    label = "${country.flag} ${country.shortName}",
                    subLabel = country.displayName,
                    dateLabel = dateStr,
                    colorIndex = country.colorIndex,
                    dashed = false,
                    points = pts,
                    yield10Y = y10,
                    spread2s10sBps = s2s10s,
                    spread3m10yBps = s3m10y,
                    spreadVsUs10YBps = vsUs10,
                    shape = classifyShape(s2s10s)
                )
            }
    }

    fun buildHistoricalShift(
        dataset: MarketDataset,
        country: CountryYieldCurve,
        enabledHorizons: Set<CurveHorizon>
    ): List<YieldCurveLine> {
        if (dataset.dates.isEmpty()) return emptyList()
        val lastIdx = dataset.dates.lastIndex
        val latest10Y = resolveYieldAt(dataset, country.tenors[YieldMaturity.Y10].orEmpty(), lastIdx)

        return CurveHorizon.entries
            .filter { it in enabledHorizons }
            .mapNotNull { horizon ->
                val idx = (lastIdx - horizon.tradingDaysBack).coerceIn(0, lastIdx)
                val dateStr = dataset.dates[idx]
                val pts = linkedMapOf<YieldMaturity, Double?>()
                var validCount = 0
                for ((mat, key) in country.tenors) {
                    val v = resolveYieldAt(dataset, key, idx)
                    pts[mat] = v
                    if (v != null) validCount++
                }
                if (validCount == 0) return@mapNotNull null

                val y2 = pts[YieldMaturity.Y2]
                val y3m = pts[YieldMaturity.M3]
                val y10 = pts[YieldMaturity.Y10]
                val s2s10s = if (y10 != null && y2 != null) (y10 - y2) * 100.0 else null
                val s3m10y = if (y10 != null && y3m != null) (y10 - y3m) * 100.0 else null
                val deltaVsLatestBps = if (horizon != CurveHorizon.LATEST && y10 != null && latest10Y != null) {
                    (latest10Y - y10) * 100.0
                } else {
                    null
                }
                YieldCurveLine(
                    id = "${country.id}_${horizon.id}",
                    label = horizon.label,
                    subLabel = dateStr,
                    dateLabel = dateStr,
                    colorIndex = horizon.colorIndex,
                    dashed = horizon.dashed,
                    points = pts,
                    yield10Y = y10,
                    spread2s10sBps = s2s10s,
                    spread3m10yBps = s3m10y,
                    spreadVsUs10YBps = deltaVsLatestBps,
                    shape = classifyShape(s2s10s)
                )
            }
    }

    fun formatYield(value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        return String.format(java.util.Locale.US, "%.2f%%", value)
    }

    fun formatBps(bps: Double?): String {
        if (bps == null || !bps.isFinite()) return "—"
        val rounded = kotlin.math.round(bps).toInt()
        return if (rounded >= 0) "+${rounded}bp" else "${rounded}bp"
    }

    fun formatAxisPct(value: Double): String {
        return if (abs(value) < 0.05) "0.0%" else String.format(java.util.Locale.US, "%.1f%%", value)
    }
}
