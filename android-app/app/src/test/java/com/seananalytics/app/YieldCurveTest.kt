package com.seananalytics.app

import com.seananalytics.app.data.CountryYieldCurve
import com.seananalytics.app.data.CurveHorizon
import com.seananalytics.app.data.CurveShape
import com.seananalytics.app.data.DatePreset
import com.seananalytics.app.data.MarketDataset
import com.seananalytics.app.data.YieldCurveCalculator
import com.seananalytics.app.data.YieldMaturity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class YieldCurveTest {

    private fun sampleDataset(): MarketDataset {
        val dates = listOf(
            "2024-01-02",
            "2024-01-03",
            "2024-01-04",
            "2024-01-05"
        )
        val series = mapOf(
            "US 3M Yield (pct)" to listOf(5.40, 5.38, 5.36, 5.35),
            "US 2Y Yield (pct)" to listOf(4.30, 4.32, 4.35, 4.40),
            "US 5Y Yield (pct)" to listOf(3.92, 3.94, 3.96, 4.00),
            "US 10Y Yield (pct)" to listOf(3.95, 3.97, 3.99, 4.05),
            "US 30Y Yield (pct)" to listOf(4.10, 4.12, 4.14, 4.20),
            "JP 1Y Yield (pct)" to listOf(-0.05, -0.04, null, null),
            "JP 2Y Yield (pct)" to listOf(0.05, 0.06, 0.07, 0.08),
            "JP 10Y Yield (pct)" to listOf(0.62, 0.64, 0.65, 0.68),
            "EA 2Y Yield (pct)" to listOf(2.50, 2.52, 2.51, 2.55),
            "EA 10Y Yield (pct)" to listOf(2.55, 2.56, 2.58, 2.60)
        )
        return MarketDataset(
            generatedAt = "2024-01-05T00:00:00Z",
            latestDate = "2024-01-05",
            dates = dates,
            series = series
        )
    }

    @Test
    fun buildCountryComparison_computesSpreadsAndShapes() {
        val ds = sampleDataset()
        val lines = YieldCurveCalculator.buildCountryComparison(
            dataset = ds,
            dateIndex = 3,
            selectedCountries = setOf(CountryYieldCurve.US, CountryYieldCurve.JAPAN, CountryYieldCurve.EURO_AREA)
        )
        assertEquals(3, lines.size)

        val us = lines.first { it.id == "us" }
        assertEquals(4.05, us.yield10Y!!, 1e-6)
        assertEquals(-35.0, us.spread2s10sBps!!, 1e-6)
        assertEquals(-130.0, us.spread3m10yBps!!, 1e-6)
        assertNull(us.spreadVsUs10YBps)
        assertEquals(CurveShape.INVERTED, us.shape)

        val jp = lines.first { it.id == "jp" }
        // Holiday lookback recovers JP 1Y negative yield (-0.04) from 2 days prior
        assertEquals(-0.04, jp.points[YieldMaturity.Y1]!!, 1e-6)
        assertEquals(60.0, jp.spread2s10sBps!!, 1e-6)
        assertEquals(-337.0, jp.spreadVsUs10YBps!!, 1e-6)
        assertEquals(CurveShape.NORMAL, jp.shape)

        val ea = lines.first { it.id == "ea" }
        assertEquals(5.0, ea.spread2s10sBps!!, 1e-6)
        assertEquals(CurveShape.FLAT, ea.shape)
    }

    @Test
    fun buildHistoricalShift_computesDeltaVsLatest() {
        val ds = sampleDataset()
        val lines = YieldCurveCalculator.buildHistoricalShift(
            dataset = ds,
            country = CountryYieldCurve.US,
            enabledHorizons = setOf(CurveHorizon.LATEST, CurveHorizon.M1)
        )
        assertEquals(2, lines.size)
        val latest = lines.first { !it.dashed }
        val past = lines.first { it.dashed }
        assertNull(latest.spreadVsUs10YBps)
        // M1 clamps to index 0 (3.95%), Latest is 4.05% -> +10 bps
        assertNotNull(past.spreadVsUs10YBps)
        assertEquals(10.0, past.spreadVsUs10YBps!!, 1e-6)
    }

    @Test
    fun dateIndexAndFormattingHelpers_behaveDeterministically() {
        val dates = listOf("2008-10-14", "2008-10-15", "2020-03-17", "2020-03-19")
        assertEquals(1, YieldCurveCalculator.findDateIndex(dates, "2008-10-15"))
        assertEquals(2, YieldCurveCalculator.findDateIndex(dates, "2020-03-18"))
        assertEquals(3, YieldCurveCalculator.resolvePresetIndex(dates, DatePreset("Latest", tradingDaysBack = 0)))

        assertEquals(CurveShape.INVERTED, YieldCurveCalculator.classifyShape(-15.0))
        assertEquals(CurveShape.FLAT, YieldCurveCalculator.classifyShape(0.0))
        assertEquals(CurveShape.NORMAL, YieldCurveCalculator.classifyShape(15.0))
        assertEquals(CurveShape.UNKNOWN, YieldCurveCalculator.classifyShape(null))

        assertEquals("4.05%", YieldCurveCalculator.formatYield(4.05))
        assertEquals("-0.12%", YieldCurveCalculator.formatYield(-0.12))
        assertEquals("—", YieldCurveCalculator.formatYield(null))
        assertEquals("+42bp", YieldCurveCalculator.formatBps(42.4))
        assertEquals("-35bp", YieldCurveCalculator.formatBps(-35.2))
        assertEquals("0.0%", YieldCurveCalculator.formatAxisPct(-0.01))
    }
}
