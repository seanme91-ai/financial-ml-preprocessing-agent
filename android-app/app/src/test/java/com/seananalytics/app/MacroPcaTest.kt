package com.seananalytics.app

import com.seananalytics.app.data.AssetForecastItem
import com.seananalytics.app.data.MacroAssetFilter
import com.seananalytics.app.data.MacroPcaSlicer
import com.seananalytics.app.data.MacroPcaTimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroPcaTest {

    @Test
    fun slicesMonthlyWindowAndHonorsExclusions() {
        val dates = (1..120).map { i -> "2016-${String.format("%02d", ((i - 1) % 12) + 1)}" }
        val series = mapOf(
            "Cum Actual PC1" to List(120) { idx -> idx * 0.5 },
            "Cum Macro-Fitted PC1" to List(120) { idx -> idx * 0.25 }
        )

        val (outDates, lines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = dates,
            seriesMap = series,
            orderedKeys = listOf("Cum Actual PC1", "Cum Macro-Fitted PC1"),
            timeRange = MacroPcaTimeRange.Y5,
            excludedIds = setOf("Cum Macro-Fitted PC1")
        )

        assertEquals(60, outDates.size)
        assertEquals(2, lines.size)
        assertTrue(lines[0].isVisible)
        assertFalse(lines[1].isVisible)
        assertEquals(59.5, lines[0].latestValue!!, 1e-6)
    }

    @Test
    fun filtersReconstructedAssetForecastsByAssetClass() {
        val items = listOf(
            AssetForecastItem("S&P 500", "sp500", "Equity (US)", "%", 0.73, 0.03, 0.5, 0.4, 0.1, 0.5, 0.8, 52.0, "Overweight"),
            AssetForecastItem("US 20+Y Treasury (TLT)", "tlt", "Fixed Income ETF", "%", -0.46, -0.76, 0.4, 0.0, 0.4, 0.4, 0.3, 49.0, "Overweight"),
            AssetForecastItem("US 10Y Yield", "us10y", "Sovereign Yield", "bps", 0.45, 0.81, -0.4, 0.0, -4.0, -4.0, -4.0, 54.0, "Yields Down"),
            AssetForecastItem("Gold", "gold", "Commodity (Metals)", "%", 0.20, -0.46, 0.24, -0.01, 0.28, 0.27, 0.78, 58.6, "Neutral"),
            AssetForecastItem("EUR/USD", "eurusd", "FX Spot", "%", 0.24, -0.28, 0.14, -0.01, 0.08, 0.08, -0.07, 58.0, "Neutral")
        )

        assertEquals(5, MacroPcaSlicer.filterAssets(items, MacroAssetFilter.ALL).size)
        assertEquals(1, MacroPcaSlicer.filterAssets(items, MacroAssetFilter.EQUITIES).size)
        assertEquals(2, MacroPcaSlicer.filterAssets(items, MacroAssetFilter.BONDS_RATES).size)
        assertEquals(1, MacroPcaSlicer.filterAssets(items, MacroAssetFilter.COMMODITIES).size)
        assertEquals(1, MacroPcaSlicer.filterAssets(items, MacroAssetFilter.FX).size)
    }
}
