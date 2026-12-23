package com.seananalytics.app

import com.seananalytics.app.data.CountryEconomyMetric
import com.seananalytics.app.data.EconChartMetric
import com.seananalytics.app.data.EconNewsItem
import com.seananalytics.app.data.EconPillarScore
import com.seananalytics.app.data.EconRegionFilter
import com.seananalytics.app.data.EconSortMode
import com.seananalytics.app.data.EconTimeRange
import com.seananalytics.app.data.EconTimeSeriesData
import com.seananalytics.app.data.GlobalEconomyHelper
import com.seananalytics.app.data.MalaysiaInterbankRates
import com.seananalytics.app.data.MalaysiaIpiData
import com.seananalytics.app.data.MalaysiaLaborData
import com.seananalytics.app.data.MalaysiaMonthlyCpi
import com.seananalytics.app.data.MalaysiaQuarterlyGdp
import com.seananalytics.app.data.MalaysiaSpotlightData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalEconomyTest {

    private fun sampleCountry(
        code: String,
        name: String,
        region: String,
        group: String,
        health: Double,
        gdp: Double,
        cpi: Double,
        realRate: Double,
        debt: Double
    ): CountryEconomyMetric = CountryEconomyMetric(
        code = code,
        name = name,
        shortName = name,
        flag = "",
        region = region,
        group = group,
        currency = "USD",
        centralBank = "CB",
        policyRateName = "Rate",
        healthScore = health,
        healthRank = 1,
        cycleKey = "Goldilocks_Expansion",
        cycleLabel = "Goldilocks Expansion",
        pillars = listOf(EconPillarScore("growth", "Growth", health, 25)),
        gdpGrowthYoy = gdp,
        gdpPrevYoy = gdp - 0.2,
        gdpAsOf = "2026-Q3",
        gdpNominalTUsd = 1.0,
        gdpPerCapitaUsd = 20000,
        cpiYoy = cpi,
        cpi12mChg = -0.2,
        cpiAsOf = "2026-11",
        unemploymentPct = 3.2,
        unemploymentAsOf = "2026-10",
        policyRatePct = cpi + realRate,
        policyRate12mChg = 0.0,
        policyAsOf = "2026-11",
        realPolicyRatePct = realRate,
        policyStance = "Neutral",
        yield2y = 3.0,
        yield10y = 3.8,
        yield2s10sBps = 80.0,
        spreadVsUs10yBps = -50.0,
        currentAccountGdp = 2.5,
        fiscalBalanceGdp = -3.0,
        govDebtGdp = debt,
        govDebtAsOf = "2026-Q2",
        privateCreditGdp = 140.0,
        creditGapPp = -4.0,
        propertyYoyPct = 1.0,
        reerIndex = 104.0,
        reer12mPct = 1.2,
        exportsGdp = 65.0,
        gfcfGdp = 24.0,
        manufacturingGdp = 22.0,
        reservesUsdB = 115.0,
        reservesMonths = 5.4,
        equityName = "Index",
        equityTicker = "^IDX",
        equityPrice = 1500.0,
        equityRet1m = 1.0,
        equityRet3m = 3.0,
        equityRet1y = 8.0,
        equityRetYtd = 7.0,
        equityDrawdown52w = -4.0,
        equityAbove200d = true,
        etfTicker = "ETF",
        etfPe = 15.0,
        etfDivYieldPct = 3.0,
        fxQuoteLabel = "USD/MYR",
        fxSpot = 4.17,
        fxRet1m = 0.2,
        fxRet3m = -0.5,
        fxRet1y = -2.0,
        fxRetYtd = -1.5,
        strengths = listOf("Strong growth"),
        risks = listOf("External trade"),
        policyOutlook = "Balanced policy stance."
    )

    @Test
    fun buildComparisonChartRebasesEquitiesAndPreservesRawCpi() {
        val wkDates = (1..60).map { i -> "2025-01-${(i % 28 + 1).toString().padStart(2, '0')}" }
        val cpiDates = (1..36).map { i ->
            val yr = 2024 + (i - 1) / 12
            val mo = ((i - 1) % 12) + 1
            "$yr-${mo.toString().padStart(2, '0')}-01"
        }
        val ts = EconTimeSeriesData(
            weeklyDates = wkDates,
            equityIndices = mapOf(
                "MY" to (1..60).map { 1400.0 + it * 5.0 },
                "US" to (1..60).map { 5000.0 + it * 20.0 }
            ),
            fxStrength = mapOf("MY" to (1..60).map { 0.22 + it * 0.0005 }),
            cpiDates = cpiDates,
            cpiYoy = mapOf(
                "MY" to (1..36).map { 1.5 + it * 0.02 },
                "US" to (1..36).map { 3.0 + it * 0.01 }
            ),
            policyDates = cpiDates,
            policyRates = mapOf("MY" to List(36) { 2.75 }),
            reerDates = cpiDates,
            reer = mapOf("MY" to List(36) { 105.0 }),
            gdpDates = listOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31"),
            gdpGrowth = mapOf("MY" to listOf(8.9, 3.6, 5.1, 5.5))
        )

        val (eqDates, eqLines) = GlobalEconomyHelper.buildComparisonChart(
            ts = ts,
            metric = EconChartMetric.EQUITY_INDEX,
            timeRange = EconTimeRange.Y1,
            selectedCountryCodes = setOf("MY")
        )
        assertEquals(52, eqDates.size)
        val myEq = eqLines.first { it.id == "MY" }
        val usEq = eqLines.first { it.id == "US" }
        assertTrue(myEq.isVisible)
        assertFalse(usEq.isVisible)
        assertEquals(100.0, myEq.values.first() ?: 0.0, 1e-6)
        assertTrue((myEq.latestValue ?: 0.0) > 100.0)

        val (cDates, cpiLines) = GlobalEconomyHelper.buildComparisonChart(
            ts = ts,
            metric = EconChartMetric.CPI_YOY,
            timeRange = EconTimeRange.Y1,
            selectedCountryCodes = setOf("MY", "US")
        )
        assertEquals(12, cDates.size)
        val myCpi = cpiLines.first { it.id == "MY" }
        assertTrue((myCpi.latestValue ?: 0.0) in 1.0..5.0)
    }

    @Test
    fun filterAndSortCountriesRespectsAseanAndMetricOrder() {
        val sample = listOf(
            sampleCountry("MY", "Malaysia", "ASEAN", "EM", health = 74.1, gdp = 5.5, cpi = 1.85, realRate = 0.9, debt = 65.4),
            sampleCountry("SG", "Singapore", "ASEAN", "DM", health = 73.9, gdp = 5.0, cpi = 2.2, realRate = -0.7, debt = 160.2),
            sampleCountry("US", "United States", "Americas", "DM", health = 64.5, gdp = 2.2, cpi = 3.74, realRate = 0.14, debt = 115.4)
        )

        val aseanOnly = GlobalEconomyHelper.filterCountries(sample, EconRegionFilter.ASEAN)
        assertEquals(listOf("MY", "SG"), aseanOnly.map { it.code })

        val byLowestDebt = GlobalEconomyHelper.filterAndSortCountries(sample, EconRegionFilter.ALL, EconSortMode.DEBT_ASC)
        assertEquals(listOf("MY", "US", "SG"), byLowestDebt.map { it.code })

        val byLowestCpi = GlobalEconomyHelper.filterAndSortCountries(sample, EconRegionFilter.ALL, EconSortMode.CPI_ASC)
        assertEquals(listOf("MY", "SG", "US"), byLowestCpi.map { it.code })

        val byGdp = GlobalEconomyHelper.filterAndSortCountries(sample, EconRegionFilter.ALL, EconSortMode.GDP_DESC)
        assertEquals(listOf("MY", "SG", "US"), byGdp.map { it.code })
    }

    @Test
    fun malaysiaChartsAndNewsFilterWorkCleanly() {
        val sp = MalaysiaSpotlightData(
            oprRate = 2.75,
            oprDate = "2026-11-05",
            oprLastChangeBps = 0,
            interbank = MalaysiaInterbankRates("2026-12-22", 2.75, 2.89, 3.02),
            bnmFxDate = "2026-12-22",
            bnmFx = emptyList(),
            latestGdpQuarter = "2026-Q3",
            latestGdpYoy = 5.5,
            latestGdpQoq = 4.8,
            gdpQuarterly = listOf(
                MalaysiaQuarterlyGdp("2026-04-01", "2026-Q2", 4.9, 1.2, 446.0),
                MalaysiaQuarterlyGdp("2026-07-01", "2026-Q3", 5.5, 4.8, 467.4)
            ),
            supplyQuarter = "2026-Q3",
            supplySectors = emptyList(),
            demandComponents = emptyList(),
            latestCpiMonth = "2026-11",
            latestHeadlineCpiYoy = 1.85,
            latestCoreCpiYoy = 1.63,
            cpiMonthly = listOf(
                MalaysiaMonthlyCpi("2026-10", 1.92, 1.70),
                MalaysiaMonthlyCpi("2026-11", 1.85, 1.63)
            ),
            labor = MalaysiaLaborData("2026-10", 3.0, 71.0, 16.89, 516.7),
            ipi = MalaysiaIpiData("2026-10", 6.2, 2.0),
            tradeMonth = "2026-11",
            tradeExportsRmB = 236.9,
            tradeImportsRmB = 194.9,
            tradeBalanceRmB = 42.0,
            tradeExportsYoyPct = 75.4,
            tradeMonthly = emptyList(),
            tradeSitc = emptyList(),
            commodityDrivers = emptyList(),
            reservesUsdB = 115.0,
            bisCreditGap = -4.8
        )

        val (gDates, gSeries) = GlobalEconomyHelper.buildMalaysiaGdpChart(sp)
        assertEquals(2, gDates.size)
        assertEquals(2, gSeries.size)
        assertEquals(5.5, gSeries[0].latestValue ?: 0.0, 1e-6)

        val (cDates, cSeries) = GlobalEconomyHelper.buildMalaysiaCpiChart(sp)
        assertEquals(2, cDates.size)
        assertEquals(1.85, cSeries[0].latestValue ?: 0.0, 1e-6)
        assertEquals(1.63, cSeries[1].latestValue ?: 0.0, 1e-6)

        val news = listOf(
            EconNewsItem("BNM holds OPR at 2.75%", "FMT", "2026-12-22", "Malaysia", "Central Banks", "neutral", "https://example.com/1"),
            EconNewsItem("US CPI rises", "CNBC", "2026-12-22", "US", "Inflation & Prices", "risk", "https://example.com/2")
        )
        assertEquals(2, GlobalEconomyHelper.filterNews(news, "All").size)
        assertEquals(1, GlobalEconomyHelper.filterNews(news, "Malaysia").size)
    }
}
