package com.seananalytics.app

import com.seananalytics.app.data.CampaignStatus
import com.seananalytics.app.data.PortfolioAnalyticsEngine
import com.seananalytics.app.data.PortfolioDisplayCurrency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PortfolioAnalyticsTest {

    @Test
    fun extractSpreadsheetIdAndBuildDirectCsvUrlWorkForAllFormats() {
        val fullUrl = "https://docs.google.com/spreadsheets/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789/edit?usp=drivesdk#gid=51695525"
        assertEquals(
            "1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789",
            PortfolioAnalyticsEngine.extractSpreadsheetId(fullUrl)
        )
        assertEquals(
            "1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789",
            PortfolioAnalyticsEngine.extractSpreadsheetId("1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789")
        )
        assertEquals(
            "https://docs.google.com/spreadsheets/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789/export?format=csv&gid=51695525",
            PortfolioAnalyticsEngine.buildDirectCsvUrl(fullUrl)
        )
        val pubCsv = "https://docs.google.com/spreadsheets/d/e/2PACX-1vTest/pub?output=csv"
        assertEquals(pubCsv, PortfolioAnalyticsEngine.buildDirectCsvUrl(pubCsv))
    }

    @Test
    fun parseOptionSymbolHandlesVariedStrikeWidthsAndTypes() {
        val call = PortfolioAnalyticsEngine.parseOptionSymbol("NVDL270108C11000")
        assertNotNull(call)
        assertEquals("NVDL", call!!.underlying)
        assertEquals(LocalDate.of(2027, 1, 8), call.expiryDate)
        assertTrue(call.isCall)
        assertEquals(11.0, call.strike, 1e-6)
        assertEquals(1100.0, call.contractNotional, 1e-6)

        val fractionalPut = PortfolioAnalyticsEngine.parseOptionSymbol("GGLL270115P58150")
        assertNotNull(fractionalPut)
        assertEquals("GGLL", fractionalPut!!.underlying)
        assertEquals(LocalDate.of(2027, 1, 15), fractionalPut.expiryDate)
        assertFalse(fractionalPut.isCall)
        assertEquals(58.15, fractionalPut.strike, 1e-6)

        val shortStrikePut = PortfolioAnalyticsEngine.parseOptionSymbol("KORU261204P4500")
        assertNotNull(shortStrikePut)
        assertEquals("KORU", shortStrikePut!!.underlying)
        assertEquals(4.5, shortStrikePut.strike, 1e-6)

        assertNull(PortfolioAnalyticsEngine.parseOptionSymbol("SPY"))
        assertNull(PortfolioAnalyticsEngine.parseOptionSymbol("510300"))
    }

    @Test
    fun parseCsvHandlesQuotedCommasBomAndDeduplicatesOverlapsWithoutDroppingPartialFills() {
        val csv = "\uFEFF" + """
            Type,Symbol,Name,Fee,Balance,Currency,Creation Time
            REITs Buy Fee,5176,SUNREIT,-12.43,"9,917.77",MYR,12/18/24 18:03
            REITs Buy Execution,5176,SUNREIT,-1104.00,"25,032.00",MYR,12/18/24 12:13
            REITs Buy Execution,5176,SUNREIT,-1104.00,"26,136.00",MYR,12/18/24 12:13
            REITs Buy Execution,5176,SUNREIT,-1104.00,"26,136.00",MYR,12/18/24 12:13
            Bank Transfer Deposits,--,--,27240.00,"27,240.00",MYR,12/17/24 09:00
        """.trimIndent()

        val snap = PortfolioAnalyticsEngine.analyzeCsv(
            csvText = csv,
            sourceLabel = "Test",
            syncedAt = "2026-12-27",
            referenceDate = LocalDate.of(2026, 12, 27)
        )

        // 5 raw rows -> 1 exact duplicate removed, both legitimate partial fills (-1104 with distinct balances) preserved
        assertEquals(5, snap.rawRowCount)
        assertEquals(4, snap.deduplicatedRowCount)
        assertEquals(1, snap.duplicatesRemoved)

        val sunreit = snap.underlyings.first { it.underlying == "5176" }
        assertEquals(2, sunreit.buyCount)
        assertEquals(-2208.0, sunreit.equityBuys, 1e-6)
        assertEquals(-12.43, sunreit.totalFees, 1e-6)
    }

    @Test
    fun fullMultiCurrencyWheelAndFxAnalyticsReconcileAccurately() {
        val snap = PortfolioAnalyticsEngine.analyzeCsv(
            csvText = PortfolioAnalyticsEngine.SAMPLE_DEMO_CSV,
            sourceLabel = "Demo",
            syncedAt = "2026-12-27",
            referenceDate = LocalDate.of(2026, 12, 27)
        )

        // Implied USD/MYR from Currency Exchange: 19,000 / 4,597.10 = 4.13304...
        val impliedUsd = snap.fxRatesToMyr["USD"] ?: 0.0
        assertEquals(19000.0 / 4597.10, impliedUsd, 1e-4)

        // Deposits & cash balances
        assertEquals(28008.50, snap.totalDepositsMyr, 1e-4)
        val myrAcc = snap.currencies.first { it.currency == "MYR" }
        val usdAcc = snap.currencies.first { it.currency == "USD" }
        assertEquals(2680.0, myrAcc.cashBalance, 1e-4)
        assertEquals(4198.50, usdAcc.cashBalance, 1e-4)

        // Options desk: 3 contracts total (2 open expiring Jan 2027, 1 closed win in Nov 2026)
        assertEquals(3, snap.optionsDesk.totalContracts)
        assertEquals(2, snap.optionsDesk.openContractsCount)
        assertEquals(1, snap.optionsDesk.closedContractsCount)
        assertEquals(1, snap.optionsDesk.closedWins)
        assertEquals(100.0, snap.optionsDesk.winRatePct, 1e-6)
        assertEquals(58000.0, snap.optionsDesk.activePutCollateralUsd, 1e-4)
        assertEquals(22000.0, snap.optionsDesk.activeCallNotionalUsd, 1e-4)

        // Underlying wheel rollup for QQQM (equity buy + open short call)
        val qqqm = snap.underlyings.first { it.underlying == "QQQM" }
        assertEquals(CampaignStatus.ACTIVE_OPTIONS, qqqm.status)
        assertEquals(1, qqqm.activeOptionCount)
        assertEquals(-1200.0, qqqm.equityBuys, 1e-4)
        assertEquals(145.0, qqqm.optionSells, 1e-4)

        // Display currency conversion MYR <-> USD
        val fundedUsd = snap.convertFromMyr(snap.netFundedMyr, PortfolioDisplayCurrency.USD)
        assertEquals(snap.netFundedMyr / impliedUsd, fundedUsd, 1e-4)

        // Insights generated cleanly
        assertTrue(snap.insights.isNotEmpty())
        assertTrue(snap.monthlyMetrics.size >= 4)
    }

    @Test
    fun bnmFxOverrideTakesPrecedenceAndGridRoundTripMatchesCsv() {
        val grid = PortfolioAnalyticsEngine.parseCsvToGrid(PortfolioAnalyticsEngine.SAMPLE_DEMO_CSV)
        val roundTripped = PortfolioAnalyticsEngine.serializeGridToCsv(grid)
        val snap = PortfolioAnalyticsEngine.analyzeCsv(
            csvText = roundTripped,
            sourceLabel = "RoundTrip",
            syncedAt = "2026-12-27",
            externalFxToMyr = mapOf("USD" to 4.175, "SGD" to 3.21, "CNY" to 0.6226),
            referenceDate = LocalDate.of(2026, 12, 27)
        )
        assertEquals(4.175, snap.fxRatesToMyr["USD"] ?: 0.0, 1e-6)
        assertEquals(0.6226, snap.fxRatesToMyr["CNH"] ?: 0.0, 1e-6)
        assertEquals("BNM Live + Ledger FX", snap.fxSourceLabel)
    }
}
