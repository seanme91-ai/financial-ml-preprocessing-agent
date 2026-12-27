package com.seananalytics.app

import com.seananalytics.app.data.LiveQuote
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
    fun extractSpreadsheetIdNormalizeTickersAndMapYahooSymbols() {
        val fullUrl = "https://docs.google.com/spreadsheets/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789/edit?usp=drivesdk#gid=51695525"
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789", PortfolioAnalyticsEngine.extractSpreadsheetId(fullUrl))
        assertEquals(
            "https://docs.google.com/spreadsheets/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123456789/export?format=csv&gid=51695525",
            PortfolioAnalyticsEngine.buildDirectCsvUrl(fullUrl)
        )

        // Leading-zero normalization between Transactions and Sheet1
        assertEquals("0262", PortfolioAnalyticsEngine.normalizeSymbol("262", "MYR"))
        assertEquals("03416", PortfolioAnalyticsEngine.normalizeSymbol("3416", "HKD"))
        assertEquals("07568", PortfolioAnalyticsEngine.normalizeSymbol("7568", "HKD"))
        assertEquals("510300", PortfolioAnalyticsEngine.normalizeSymbol("510300", "CNH"))

        // Yahoo Finance symbol mapping across all 5 markets
        assertEquals("0262.KL", PortfolioAnalyticsEngine.toYahooTicker("262", "MYR", "MY"))
        assertEquals("1155.KL", PortfolioAnalyticsEngine.toYahooTicker("1155", "MYR", "MY"))
        assertEquals("3416.HK", PortfolioAnalyticsEngine.toYahooTicker("03416", "HKD", "HK"))
        assertEquals("510300.SS", PortfolioAnalyticsEngine.toYahooTicker("510300", "CNH", "A-Shares"))
        assertEquals("000001.SZ", PortfolioAnalyticsEngine.toYahooTicker("000001", "CNH", "A-Shares"))
        assertEquals("ES3.SI", PortfolioAnalyticsEngine.toYahooTicker("ES3", "SGD", "SG"))
        assertEquals("BRK-B", PortfolioAnalyticsEngine.toYahooTicker("BRK.B", "USD", "US"))
    }

    @Test
    fun parseOptionSymbolHandlesVariedStrikeWidthsAndTypes() {
        val call = PortfolioAnalyticsEngine.parseOptionSymbol("NVDL270108C11000")
        assertNotNull(call)
        assertEquals("NVDL", call!!.underlying)
        assertEquals(LocalDate.of(2027, 1, 8), call.expiryDate)
        assertTrue(call.isCall)
        assertEquals(11.0, call.strike, 1e-6)

        val fractionalPut = PortfolioAnalyticsEngine.parseOptionSymbol("GGLL270115P58150")
        assertNotNull(fractionalPut)
        assertEquals("GGLL", fractionalPut!!.underlying)
        assertFalse(fractionalPut.isCall)
        assertEquals(58.15, fractionalPut.strike, 1e-6)

        assertNull(PortfolioAnalyticsEngine.parseOptionSymbol("SPY"))
    }

    @Test
    fun automaticReverseSplitSolverResolvesExactFactorAndFractionalShares() {
        // Simulates a 1-for-5 reverse split where price jumps 5.8x (closer to 6 than 5!),
        // verifying the solver eliminates 1:6 because post-split sells of 26 shares would go negative.
        val txCsv = """
            Type,Symbol,Name,Fee,Balance,Currency,Creation Time
            ETFs Sell Execution,DEMO3X,Demo 3X ETF,2080.00,"2,080.00",USD,11/25/25 22:00
            ETFs Buy Execution,DEMO3X,Demo 3X ETF,-1820.00,"0.00",USD,11/04/25 22:00
            Bank Transfer Deposits,--,--,1820.00,"1,820.00",USD,11/01/25 09:00
        """.trimIndent()
        val fillsCsv = """
            Symbol,Name,Side,Fill Qty,Fill Price,Fill Amount,Fill Time,Markets,Currency,Counterparty
            DEMO3X,Demo 3X ETF,Sell,26,80.00,2080.00,"Nov 25, 2025 10:00:00 ET",US,USD,
            DEMO3X,Demo 3X ETF,Buy,130,14.00,1820.00,"Nov 4, 2025 10:00:00 ET",US,USD,
        """.trimIndent()

        val snap = PortfolioAnalyticsEngine.analyzeCsv(
            transactionsCsv = txCsv,
            fillsCsv = fillsCsv,
            sourceLabel = "SplitTest",
            syncedAt = "2026-12-27",
            referenceDate = LocalDate.of(2026, 12, 27)
        )

        val h = snap.holdings.first { it.underlying == "DEMO3X" }
        assertFalse("Position should close cleanly to 0 shares after 1:5 split", h.isOpen)
        assertEquals(0.0, h.quantity, 1e-6)
        assertEquals(260.0, h.realizedPnlNative, 1e-4) // 26 * (80 - 70) = +260
        assertEquals(1, snap.tradeStats.splitsDetectedCount)
        assertTrue(h.splitNotes.any { it.contains("1:5") })
    }

    @Test
    fun dualTabNavFifoPnlLiveQuotesAndItmOptionsReconcile() {
        val quotes = mapOf(
            // QQQM live $225 vs short $220C -> ITM by ~2.2%!
            "QQQM" to LiveQuote("QQQM", 225.00, 220.00, "USD", "2026-12-27"),
            // SPY live $595 vs short $580P -> OTM ~2.5% safe
            "SPY" to LiveQuote("SPY", 595.00, 590.00, "USD", "2026-12-27"),
            "1155.KL" to LiveQuote("1155.KL", 11.00, 10.50, "MYR", "2026-12-27")
        )

        val snap = PortfolioAnalyticsEngine.analyzeCsv(
            transactionsCsv = PortfolioAnalyticsEngine.SAMPLE_DEMO_TX_CSV,
            fillsCsv = PortfolioAnalyticsEngine.SAMPLE_DEMO_FILLS_CSV,
            sourceLabel = "DualTest",
            syncedAt = "2026-12-27",
            externalFxToMyr = mapOf("USD" to 4.10),
            liveQuotes = quotes,
            quotesAsOf = "2026-12-27",
            referenceDate = LocalDate.of(2026, 12, 27)
        )

        assertTrue(snap.hasFillData)
        assertEquals(2, snap.openHoldings.size) // QQQM (6 sh) + 1155 (650 sh); SPY closed (5 buy - 5 sell)
        assertEquals(2, snap.quotesLiveCount)

        // Open holding QQQM: 6 sh @ avg $200, live $225 => MV $1,350, Unrl +$150 (+12.5%), 1D +$30
        val qqqm = snap.openHoldings.first { it.underlying == "QQQM" }
        assertEquals(6.0, qqqm.quantity, 1e-6)
        assertEquals(200.0, qqqm.avgCostNative, 1e-6)
        assertEquals(1350.0, qqqm.marketValueNative, 1e-4)
        assertEquals(150.0, qqqm.unrealizedPnlNative, 1e-4)
        assertEquals(30.0, qqqm.dayPnlNative, 1e-4)

        // Closed SPY: bought 5 @ 590, sold 5 @ 640 => FIFO realized +$250
        val spy = snap.holdings.first { it.underlying == "SPY" }
        assertFalse(spy.isOpen)
        assertEquals(250.0, spy.realizedPnlNative, 1e-4)

        // Trade journal stats: 1 winning closed equity exit (+$250 * 4.10 = +RM 1,025)
        assertEquals(1, snap.tradeStats.totalClosedExits)
        assertEquals(100.0, snap.tradeStats.winRatePct, 1e-6)
        assertEquals(1025.0, snap.tradeStats.expectancyMyr, 1e-4)

        // Options desk: QQQM 220C is ITM at spot $225; SPY 580P is OTM at spot $595; SPY 261120P closed
        assertEquals(2, snap.optionsDesk.openContractsCount)
        assertEquals(1, snap.optionsDesk.openItmCount)
        val qqqmCall = snap.optionsDesk.openContracts.first { it.underlying == "QQQM" }
        assertTrue(qqqmCall.isItm)
        assertFalse(qqqmCall.isCoveredCall) // only 6 shares held, needs 100
        val spyPut = snap.optionsDesk.openContracts.first { it.underlying == "SPY" }
        assertFalse(spyPut.isItm)
        assertTrue((spyPut.distancePctFromStrike ?: 0.0) > 2.0)

        // Total NAV = Cash (2680 + 4198.50*4.10) + MV (650*11 + 6*225*4.10)
        val expectedCashMyr = 2680.0 + 4198.50 * 4.10
        val expectedMvMyr = 7150.0 + 1350.0 * 4.10
        assertEquals(expectedCashMyr + expectedMvMyr, snap.totalNavMyr, 1e-3)
        assertEquals(snap.totalNavMyr / 4.10, snap.convertFromMyr(snap.totalNavMyr, PortfolioDisplayCurrency.USD), 1e-3)
        assertTrue(PortfolioAnalyticsEngine.isFillsCsv(PortfolioAnalyticsEngine.SAMPLE_DEMO_FILLS_CSV))
        assertFalse(PortfolioAnalyticsEngine.isFillsCsv(PortfolioAnalyticsEngine.SAMPLE_DEMO_TX_CSV))
    }

    @Test
    fun promoGiftedFractionalSellDoesNotCreateFakeShortPosition() {
        val txCsv = """
            Type,Symbol,Name,Fee,Balance,Currency,Creation Time
            Stock Sell Execution,AAPL,Apple,235.70,"235.70",USD,05/10/25 22:00
        """.trimIndent()
        val fillsCsv = """
            Symbol,Name,Side,Fill Qty,Fill Price,Fill Amount,Fill Time,Markets,Currency,Counterparty
            AAPL,Apple,Sell,1.16,203.19,235.70,"May 10, 2025 10:00:00 ET",US,USD,
        """.trimIndent()

        val snap = PortfolioAnalyticsEngine.analyzeCsv(
            transactionsCsv = txCsv,
            fillsCsv = fillsCsv,
            sourceLabel = "PromoTest",
            syncedAt = "2026-12-27"
        )
        assertTrue(snap.openHoldings.isEmpty())
        val aapl = snap.holdings.first { it.underlying == "AAPL" }
        assertFalse(aapl.isOpen)
        assertEquals(0.0, aapl.quantity, 1e-6)
        assertEquals(235.70, aapl.realizedPnlNative, 0.05)
    }
}
