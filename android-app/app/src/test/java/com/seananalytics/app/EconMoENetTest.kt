package com.seananalytics.app

import com.seananalytics.app.data.EconMoENetEngine
import com.seananalytics.app.data.MacroRegimeFilterHelper
import com.seananalytics.app.data.MacroRegimeInputs
import com.seananalytics.app.data.RegimeAssetFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EconMoENetTest {

    @Test
    fun matchesPythonReferenceOutputsAcrossScenarios() {
        // Parity checks against exact Python EconMoENetV2 outputs
        val consensus = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Consensus (2027)"))
        assertEquals("Goldilocks Disinflation", consensus.primaryRegime)
        assertEquals(33.2, consensus.primaryProbPct, 0.2)
        assertEquals(14.62, findAsset(consensus, "S&P 500"), 0.05)
        assertEquals(0.50, findAsset(consensus, "US 20+Y Treasury (TLT)"), 0.05)
        assertEquals(1.60, findAsset(consensus, "Gold"), 0.05)
        assertEquals(4.04, findAsset(consensus, "US 10Y Yield (bps)"), 0.1)

        val stagflation = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Stagflation"))
        assertEquals("Stagflation Shock", stagflation.primaryRegime)
        assertEquals(73.0, stagflation.primaryProbPct, 0.2)
        assertEquals(-22.13, findAsset(stagflation, "S&P 500"), 0.05)
        assertEquals(-18.01, findAsset(stagflation, "US 20+Y Treasury (TLT)"), 0.05)
        assertEquals(4.20, findAsset(stagflation, "Gold"), 0.05)
        assertEquals(147.54, findAsset(stagflation, "US 10Y Yield (bps)"), 0.1)

        val aiBoom = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("AI CapEx Boom"))
        assertEquals("Growth Normalization", aiBoom.primaryRegime)
        assertEquals(58.3, aiBoom.primaryProbPct, 0.2)
        assertEquals(16.48, findAsset(aiBoom, "S&P 500"), 0.05)
        assertEquals(-19.52, findAsset(aiBoom, "US 20+Y Treasury (TLT)"), 0.05)
        assertEquals(14.42, findAsset(aiBoom, "USD/JPY"), 0.05)

        val recession = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Recession"))
        assertEquals("Deflationary Recession", recession.primaryRegime)
        assertEquals(75.9, recession.primaryProbPct, 0.2)
        assertEquals(-11.27, findAsset(recession, "S&P 500"), 0.05)
        assertEquals(27.71, findAsset(recession, "US 20+Y Treasury (TLT)"), 0.05)
        assertEquals(-23.92, findAsset(recession, "USD/JPY"), 0.05)
    }

    @Test
    fun enforcesProbabilitySimplexAndEconomicInvariants() {
        for ((_, inp) in EconMoENetEngine.PRESETS) {
            val res = EconMoENetEngine.infer(inp)
            val probSum = res.regimeProbabilities.sumOf { it.probPct }
            assertTrue("Regime probabilities should sum to ~100%", abs(probSum - 100.0) <= 0.5)
            assertEquals(24, res.assetForecasts.size)
            assertEquals(6, res.channels.size)
            assertEquals(7, res.regimeProbabilities.size)
        }

        // Stock-Bond correlation flip: negative in Deflationary Recession, positive in Hawkish Tightening
        val rec = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Recession"))
        assertTrue(findAsset(rec, "S&P 500") < 0.0 && findAsset(rec, "US 20+Y Treasury (TLT)") > 0.0)

        val hawk = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Hawkish"))
        assertTrue(findAsset(hawk, "S&P 500") < 0.0 && findAsset(hawk, "US 20+Y Treasury (TLT)") < 0.0)

        // Good rate rise: Equities UP while Bonds DOWN in Growth Normalization
        val norm = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Growth Norm"))
        assertTrue(findAsset(norm, "S&P 500") > 0.0 && findAsset(norm, "US 20+Y Treasury (TLT)") < 0.0)
    }

    @Test
    fun filtersAll24MajorAssetsCleanlyByClass() {
        val res = EconMoENetEngine.infer(MacroRegimeInputs())
        assertEquals(24, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.ALL).size)
        assertEquals(9, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.EQUITIES).size)
        assertEquals(6, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.BONDS_RATES).size)
        assertEquals(5, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.COMMODITIES).size)
        assertEquals(4, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.FX).size)
    }

    private fun findAsset(res: com.seananalytics.app.data.MacroRegimeInferenceResult, shortName: String): Double {
        return res.assetForecasts.first { it.shortName == shortName }.expected1y
    }
}
