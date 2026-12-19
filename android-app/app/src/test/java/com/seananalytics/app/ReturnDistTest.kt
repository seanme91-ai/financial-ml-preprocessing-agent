package com.seananalytics.app

import com.seananalytics.app.data.AssetDistributionItem
import com.seananalytics.app.data.RegimeAssetFilter
import com.seananalytics.app.data.ReturnDistFilterHelper
import com.seananalytics.app.data.ReturnDistSortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReturnDistTest {

    private val sampleItems = listOf(
        AssetDistributionItem(
            asset = "S&P 500",
            shortName = "S&P 500",
            assetClass = "US Equity",
            unit = "%",
            expected1y = 16.3,
            medianP50 = 14.6,
            condVol1y = 17.8,
            skewQ9010 = -0.02,
            asymRatio = 0.96,
            tailNu = 7.0,
            stateLam = -0.18,
            betweenVarShare = 24.5,
            p1 = -35.0,
            p5 = -18.7,
            p10 = -11.0,
            p25 = 1.5,
            p75 = 27.0,
            p90 = 39.1,
            p95 = 49.7,
            p99 = 72.0,
            cvar5pct = -30.6,
            probPosPct = 76.8,
            probDropPct = 4.4,
            probGainPct = 36.2,
            densityX = listOf(-35.0, 0.0, 14.6, 49.7, 72.0),
            densityY = listOf(0.02, 0.55, 1.0, 0.14, 0.01)
        ),
        AssetDistributionItem(
            asset = "Natural Gas (USD/MMBtu)",
            shortName = "Natural Gas",
            assetClass = "Commodity (Energy)",
            unit = "%",
            expected1y = 4.3,
            medianP50 = -6.5,
            condVol1y = 50.4,
            skewQ9010 = 0.25,
            asymRatio = 1.67,
            tailNu = 5.0,
            stateLam = 0.12,
            betweenVarShare = 14.2,
            p1 = -74.0,
            p5 = -58.8,
            p10 = -48.0,
            p25 = -29.3,
            p75 = 22.4,
            p90 = 62.9,
            p95 = 103.3,
            p99 = 190.0,
            cvar5pct = -75.1,
            probPosPct = 42.9,
            probDropPct = 35.0,
            probGainPct = 26.8,
            densityX = listOf(-74.0, -6.5, 4.3, 103.3, 190.0),
            densityY = listOf(0.02, 1.0, 0.92, 0.08, 0.01)
        ),
        AssetDistributionItem(
            asset = "US 10Y Yield (pct)",
            shortName = "US 10Y Yield (bps)",
            assetClass = "Sovereign Yield",
            unit = "bps",
            expected1y = -30.5,
            medianP50 = -16.9,
            condVol1y = 83.0,
            skewQ9010 = -0.02,
            asymRatio = 0.95,
            tailNu = 7.0,
            stateLam = -0.15,
            betweenVarShare = 31.0,
            p1 = -260.0,
            p5 = -160.9,
            p10 = -123.0,
            p25 = -69.4,
            p75 = 35.7,
            p90 = 84.2,
            p95 = 116.2,
            p99 = 210.0,
            cvar5pct = -216.4,
            probPosPct = 40.7,
            probDropPct = 15.1,
            probGainPct = 7.2,
            densityX = listOf(-260.0, -16.9, 0.0, 116.2, 210.0),
            densityY = listOf(0.02, 1.0, 0.95, 0.12, 0.01)
        )
    )

    @Test
    fun quantilesAndCvarAreStrictlyMonotone() {
        for (item in sampleItems) {
            assertTrue("Expected monotone quantiles for ${item.asset}", ReturnDistFilterHelper.isQuantileMonotone(item))
            assertTrue(ReturnDistFilterHelper.computeIqrWidth(item) > 0.0)
            assertTrue(
                ReturnDistFilterHelper.compute90RangeWidth(item) >
                    ReturnDistFilterHelper.computeIqrWidth(item)
            )
        }
        val broken = sampleItems.first().copy(cvar5pct = 10.0)
        assertFalse(ReturnDistFilterHelper.isQuantileMonotone(broken))
    }

    @Test
    fun filterAndSortBehaveCorrectlyAcrossAssetClasses() {
        val equities = ReturnDistFilterHelper.filterAndSort(
            sampleItems, RegimeAssetFilter.EQUITIES, ReturnDistSortMode.BY_CLASS
        )
        assertEquals(listOf("S&P 500"), equities.map { it.asset })

        val bondsRates = ReturnDistFilterHelper.filterAndSort(
            sampleItems, RegimeAssetFilter.BONDS_RATES, ReturnDistSortMode.BY_CLASS
        )
        assertEquals(listOf("US 10Y Yield (pct)"), bondsRates.map { it.asset })

        val byProbPos = ReturnDistFilterHelper.filterAndSort(
            sampleItems, RegimeAssetFilter.ALL, ReturnDistSortMode.PROB_POS_DESC
        )
        assertEquals("S&P 500", byProbPos.first().asset)

        val bySkew = ReturnDistFilterHelper.filterAndSort(
            sampleItems, RegimeAssetFilter.ALL, ReturnDistSortMode.SKEW_DESC
        )
        assertEquals("Natural Gas (USD/MMBtu)", bySkew.first().asset)

        val byCvar = ReturnDistFilterHelper.filterAndSort(
            sampleItems, RegimeAssetFilter.ALL, ReturnDistSortMode.CVAR_WORST
        )
        assertEquals("Natural Gas (USD/MMBtu)", byCvar.first().asset)
    }
}
