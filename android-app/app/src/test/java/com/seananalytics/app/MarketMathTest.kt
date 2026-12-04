package com.seananalytics.app

import com.seananalytics.app.data.AssetClass
import com.seananalytics.app.data.MarketDataset
import com.seananalytics.app.data.MarketSeriesCalculator
import com.seananalytics.app.data.PriceMode
import com.seananalytics.app.data.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketMathTest {

    @Test
    fun forexInvertsEurUsdAndGbpUsdToUsdBase() {
        val ds = MarketDataset(
            generatedAt = "2026-12-04T00:00:00Z",
            latestDate = "2026-12-03",
            dates = listOf("2026-12-01", "2026-12-02", "2026-12-03"),
            series = mapOf(
                "EUR/USD" to listOf(1.0, 1.25, 1.10),
                "GBP/USD" to listOf(1.25, 1.30, 1.333333),
                "USD/JPY" to listOf(155.0, 156.0, 157.0)
            )
        )

        val (_, series) = MarketSeriesCalculator.buildWindowedSeries(
            dataset = ds,
            assetClass = AssetClass.FOREX,
            priceMode = PriceMode.ORIGINAL,
            timeRange = TimeRange.MAX,
            excludedIds = emptySet()
        )

        val usdEur = series.first { it.spec.id == "usdeur" }
        val usdGbp = series.first { it.spec.id == "usdgbp" }
        val usdJpy = series.first { it.spec.id == "usdjpy" }

        assertEquals(1.0, usdEur.plotValues[0]!!, 1e-4)
        assertEquals(0.8, usdEur.plotValues[1]!!, 1e-4)
        assertEquals(1.0 / 1.10, usdEur.plotValues[2]!!, 1e-4)

        assertEquals(0.8, usdGbp.plotValues[0]!!, 1e-4)
        assertEquals(155.0, usdJpy.plotValues[0]!!, 1e-4)
    }

    @Test
    fun standardizedIndexed100AndMasksNonPositivePrices() {
        val ds = MarketDataset(
            generatedAt = "2026-12-04T00:00:00Z",
            latestDate = "2020-04-21",
            dates = listOf("2020-04-17", "2020-04-20", "2020-04-21"),
            series = mapOf(
                "WTI Crude (USD/bbl)" to listOf(20.0, -37.63, 10.0),
                "Brent Crude (USD/bbl)" to listOf(25.0, 25.0, 30.0)
            )
        )

        val (_, series) = MarketSeriesCalculator.buildWindowedSeries(
            dataset = ds,
            assetClass = AssetClass.ENERGY,
            priceMode = PriceMode.STANDARDIZED,
            timeRange = TimeRange.MAX,
            excludedIds = setOf("brent")
        )

        val wti = series.first { it.spec.id == "wti" }
        val brent = series.first { it.spec.id == "brent" }

        assertTrue(wti.isVisible)
        assertFalse(brent.isVisible)
        assertEquals(100.0, wti.plotValues[0]!!, 1e-6)
        assertNull(wti.plotValues[1])
        assertEquals(50.0, wti.plotValues[2]!!, 1e-6)
        assertEquals(120.0, brent.plotValues[2]!!, 1e-6)
    }
}
