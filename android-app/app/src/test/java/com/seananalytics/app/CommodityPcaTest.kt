package com.seananalytics.app

import com.seananalytics.app.data.CommodityPcaSlicer
import com.seananalytics.app.data.PcaTimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommodityPcaTest {

    @Test
    fun slicesWindowAndHonorsExclusionsForLoadingsAndAr3() {
        val dates = listOf("2026-11-17", "2026-11-18", "2026-11-19", "2026-11-20")
        val loadings = mapOf(
            "WTI Crude" to listOf(0.71, 0.72, 0.73, 0.74),
            "Natural Gas" to listOf(0.10, 0.12, 0.11, 0.09),
            "Gold" to listOf(0.55, 0.56, 0.57, 0.58)
        )

        val (outDates, lines) = CommodityPcaSlicer.sliceWindow(
            dates = dates,
            seriesMap = loadings,
            orderedKeys = listOf("WTI Crude", "Natural Gas", "Gold"),
            timeRange = PcaTimeRange.MAX,
            excludedIds = setOf("Natural Gas")
        )

        assertEquals(4, outDates.size)
        assertEquals(3, lines.size)

        val wti = lines.first { it.id == "WTI Crude" }
        val natgas = lines.first { it.id == "Natural Gas" }
        val gold = lines.first { it.id == "Gold" }

        assertEquals("WTI", wti.label)
        assertEquals("NatGas", natgas.label)
        assertTrue(wti.isVisible)
        assertFalse(natgas.isVisible)
        assertTrue(gold.isVisible)
        assertEquals(0.74, wti.latestValue!!, 1e-6)
    }
}
