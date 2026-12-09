package com.seananalytics.app

import com.seananalytics.app.data.KondratievSlicer
import com.seananalytics.app.data.KondratievTimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KondratievCycleTest {

    @Test
    fun slicesMonthlyWindowAndHonorsExclusions() {
        val dates = (1..100).map { i -> "2018-${String.format("%02d", (i % 12) + 1)}" }
        val series = mapOf(
            "Kondratiev (55y)" to List(100) { idx -> idx * 0.01 },
            "Kitchin (3.5y)" to List(100) { idx -> -idx * 0.02 }
        )

        val (outDates, lines) = KondratievSlicer.sliceMonthlyWindow(
            dates = dates,
            seriesMap = series,
            orderedKeys = listOf("Kondratiev (55y)", "Kitchin (3.5y)"),
            timeRange = KondratievTimeRange.Y5,
            excludedIds = setOf("Kitchin (3.5y)"),
            monthsPerPoint = 1
        )

        assertEquals(60, outDates.size)
        assertEquals(2, lines.size)
        assertTrue(lines[0].isVisible)
        assertFalse(lines[1].isVisible)
        assertEquals(0.99, lines[0].latestValue!!, 1e-6)
    }

    @Test
    fun slicesQuarterlyLongWaveWindowCorrectly() {
        val dates = (1..200).map { idx -> "${1975 + idx / 4}-03" }
        val series = mapOf(
            "Kondratiev PPI Wave" to List(200) { idx -> idx.toDouble() }
        )

        val (outDates, lines) = KondratievSlicer.sliceMonthlyWindow(
            dates = dates,
            seriesMap = series,
            orderedKeys = listOf("Kondratiev PPI Wave"),
            timeRange = KondratievTimeRange.Y20,
            excludedIds = emptySet(),
            monthsPerPoint = 3
        )

        assertEquals(80, outDates.size)
        assertEquals(199.0, lines[0].latestValue!!, 1e-6)
    }
}
