package com.seananalytics.app

import com.seananalytics.app.data.AiChartMode
import com.seananalytics.app.data.AiLayerFilter
import com.seananalytics.app.data.AiNewsItem
import com.seananalytics.app.data.AiTickerMetric
import com.seananalytics.app.data.AiTickerSortMode
import com.seananalytics.app.data.AiTimeRange
import com.seananalytics.app.data.AiTimeSeriesData
import com.seananalytics.app.data.AiTrendsHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTrendsTest {

    private val sampleTickers = listOf(
        AiTickerMetric(
            ticker = "NVDA",
            name = "NVIDIA",
            layerKey = "compute",
            layerLabel = "Compute & Silicon",
            isEtf = false,
            price = 185.0,
            ret1w = 3.2,
            ret1m = 8.4,
            ret3m = 14.5,
            ret6m = 32.0,
            ret1y = 68.5,
            retYtd = 54.0,
            alphaSp5001y = 58.0,
            above50d = true,
            above200d = true,
            drawdown52w = -6.2,
            vol63d = 38.0,
            mcapBUsd = 4200.0,
            fwdPe = 24.5,
            trailingPe = 34.0,
            revGrowthPct = 78.0,
            opMarginPct = 62.0
        ),
        AiTickerMetric(
            ticker = "PLTR",
            name = "Palantir",
            layerKey = "software",
            layerLabel = "AI Software & Enterprise",
            isEtf = false,
            price = 204.2,
            ret1w = -1.5,
            ret1m = -4.2,
            ret3m = 22.1,
            ret6m = 45.0,
            ret1y = 95.0,
            retYtd = 80.0,
            alphaSp5001y = 84.5,
            above50d = true,
            above200d = true,
            drawdown52w = -12.0,
            vol63d = 52.0,
            mcapBUsd = 410.0,
            fwdPe = 88.0,
            trailingPe = 130.0,
            revGrowthPct = 42.0,
            opMarginPct = 28.0
        ),
        AiTickerMetric(
            ticker = "BABA",
            name = "Alibaba",
            layerKey = "china_ai",
            layerLabel = "China AI & Tech",
            isEtf = false,
            price = 92.0,
            ret1w = -2.0,
            ret1m = -8.5,
            ret3m = -15.0,
            ret6m = -10.0,
            ret1y = -18.0,
            retYtd = -14.0,
            alphaSp5001y = -28.5,
            above50d = false,
            above200d = false,
            drawdown52w = -34.5,
            vol63d = 35.0,
            mcapBUsd = 220.0,
            fwdPe = 9.8,
            trailingPe = 12.1,
            revGrowthPct = 8.5,
            opMarginPct = 15.0
        )
    )

    @Test
    fun buildChartSeriesSlicesAndRebasesCleanlyTo100() {
        val dates = (1..20).map { i -> "2026-01-${i.toString().padStart(2, '0')}" }
        val computeVals = (1..20).map { i -> 200.0 + i * 10.0 }
        val sp500Vals = (1..20).map { i -> 150.0 + i * 2.0 }
        val ratioVals = (1..20).map { i -> 120.0 + i * 5.0 }

        val ts = AiTimeSeriesData(
            dates = dates,
            layerIndices = mapOf("compute" to computeVals, "sp500" to sp500Vals),
            ratios = mapOf("compute_vs_software" to ratioVals)
        )

        val (slicedDates, layerLines) = AiTrendsHelper.buildChartSeries(
            ts = ts,
            mode = AiChartMode.LAYERS,
            timeRange = AiTimeRange.M3,
            excludedIds = setOf("sp500"),
            rebaseTo100 = true
        )
        assertEquals(13, slicedDates.size)
        val compLine = layerLines.first { it.id == "compute" }
        val spLine = layerLines.first { it.id == "sp500" }
        assertTrue(compLine.isVisible)
        assertFalse(spLine.isVisible)
        assertEquals(100.0, compLine.values.first() ?: 0.0, 1e-6)
        assertTrue((compLine.latestValue ?: 0.0) > 100.0)

        val (_, ratioLines) = AiTrendsHelper.buildChartSeries(
            ts = ts,
            mode = AiChartMode.RATIOS,
            timeRange = AiTimeRange.ALL,
            excludedIds = emptySet(),
            rebaseTo100 = true
        )
        val csRatio = ratioLines.first { it.id == "compute_vs_software" }
        assertEquals(20, csRatio.values.size)
        assertEquals(100.0, csRatio.values.first() ?: 0.0, 1e-6)
    }

    @Test
    fun filterAndSortTickersRespectLayerAndSortOrder() {
        val computeOnly = AiTrendsHelper.filterAndSortTickers(
            sampleTickers,
            AiLayerFilter.COMPUTE,
            AiTickerSortMode.BY_LAYER
        )
        assertEquals(listOf("NVDA"), computeOnly.map { it.ticker })

        val by1y = AiTrendsHelper.filterAndSortTickers(
            sampleTickers,
            AiLayerFilter.ALL,
            AiTickerSortMode.RET_1Y_DESC
        )
        assertEquals(listOf("PLTR", "NVDA", "BABA"), by1y.map { it.ticker })

        val byCheapestPe = AiTrendsHelper.filterAndSortTickers(
            sampleTickers,
            AiLayerFilter.ALL,
            AiTickerSortMode.FWD_PE_ASC
        )
        assertEquals(listOf("BABA", "NVDA", "PLTR"), byCheapestPe.map { it.ticker })

        val byRevGrowth = AiTrendsHelper.filterAndSortTickers(
            sampleTickers,
            AiLayerFilter.ALL,
            AiTickerSortMode.REV_GROWTH_DESC
        )
        assertEquals(listOf("NVDA", "PLTR", "BABA"), byRevGrowth.map { it.ticker })

        val byWorstDd = AiTrendsHelper.filterAndSortTickers(
            sampleTickers,
            AiLayerFilter.ALL,
            AiTickerSortMode.DRAWDOWN_WORST
        )
        assertEquals(listOf("BABA", "PLTR", "NVDA"), byWorstDd.map { it.ticker })
    }

    @Test
    fun filterNewsFiltersByThemeCaseInsensitively() {
        val news = listOf(
            AiNewsItem("Next GPU Cluster", "NVIDIA", "2026-12-20", "Chips & Compute", "bullish", "https://example.com/1"),
            AiNewsItem("New Agent Release", "OpenAI", "2026-12-19", "Frontier Models", "bullish", "https://example.com/2")
        )
        assertEquals(2, AiTrendsHelper.filterNews(news, "All").size)
        val chips = AiTrendsHelper.filterNews(news, "Chips & Compute")
        assertEquals(1, chips.size)
        assertEquals("Next GPU Cluster", chips.first().title)
    }
}
