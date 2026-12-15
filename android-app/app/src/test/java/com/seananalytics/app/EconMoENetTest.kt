package com.seananalytics.app

import com.seananalytics.app.data.EconMoENetEngine
import com.seananalytics.app.data.EnvStateInputs
import com.seananalytics.app.data.MacroRegimeFilterHelper
import com.seananalytics.app.data.MacroRegimeInputs
import com.seananalytics.app.data.RegimeAssetFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EconMoENetTest {

    private val liveEnv2026 = EnvStateInputs(
        y10yLevel = 4.92,
        rRealLevel = 2.77,
        curve10y2y = 0.29,
        curve10yFf = 1.04,
        cpiLevel = 3.665,
        fiscalDefLevel = 6.418,
        usEcbCarry = 1.38,
        usBojCarry = 2.63,
        vol21dSpx = 25.86,
        z252HygTlt = -0.048,
        debtToGdp = 85.0,
        unrate = 4.5,
        hyOas = 4.2
    )

    @Test
    fun matchesPythonV3FilmAndV2BaseParityAcrossScenarios() {
        // 1) Pure v2 mode (useEnvState = false) exact parity with Python EconMoENetV2
        val consV2 = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Consensus (2027)"), liveEnv2026, useEnvState = false)
        assertEquals("Goldilocks Disinflation", consV2.primaryRegime)
        assertEquals(33.2, consV2.primaryProbPct, 0.2)
        assertEquals(14.62, findAsset(consV2, "S&P 500"), 0.05)
        assertEquals(0.50, findAsset(consV2, "US 20+Y Treasury (TLT)"), 0.05)
        assertEquals(1.60, findAsset(consV2, "Gold"), 0.05)

        // 2) Full v3 Orthogonal FiLM with Live 2026-11 Env State exact parity with Python EconMoENetV3
        val consV3 = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Consensus (2027)"), liveEnv2026, useEnvState = true)
        assertEquals(0.853, consV3.filmTelemetry.durTltGain, 0.005)
        assertEquals(0.312, consV3.filmTelemetry.fiscalDom, 0.005)
        assertEquals(0.249, consV3.filmTelemetry.riskDiscount, 0.005)
        assertEquals(14.59, findAsset(consV3, "S&P 500"), 0.06)
        assertEquals(-0.51, findAsset(consV3, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(3.44, findAsset(consV3, "Gold"), 0.06)
        assertEquals(4.56, findAsset(consV3, "WTI Crude Oil"), 0.06)
        assertEquals(3.50, findAsset(consV3, "US 30Y Yield (bps)"), 0.15)

        // 3) Stagflation + Live Env State parity
        val stagV3 = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Stagflation"), liveEnv2026, useEnvState = true)
        assertEquals("Stagflation Shock", stagV3.primaryRegime)
        assertEquals(-22.16, findAsset(stagV3, "S&P 500"), 0.06)
        assertEquals(-17.03, findAsset(stagV3, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(6.24, findAsset(stagV3, "Gold"), 0.06)
        assertEquals(138.17, findAsset(stagV3, "US 30Y Yield (bps)"), 0.25)

        // 4) Stage-1 Taylor-Curve Auto causal forecaster + v3 FiLM parity
        val taylorInp = MacroRegimeInputs(4.148, 1.468, -0.605, 0.11, -0.556, -0.024, -0.07, 0.228, 0.283)
        val taylorV3 = EconMoENetEngine.infer(taylorInp, liveEnv2026, useEnvState = true)
        assertEquals("Deflationary Recession", taylorV3.primaryRegime)
        assertEquals(0.89, findAsset(taylorV3, "S&P 500"), 0.06)
        assertEquals(1.91, findAsset(taylorV3, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(-20.49, findAsset(taylorV3, "US 30Y Yield (bps)"), 0.15)
    }

    @Test
    fun enforcesProbabilitySimplexAndEconomicInvariants() {
        for ((_, inp) in EconMoENetEngine.PRESETS) {
            val res = EconMoENetEngine.infer(inp, liveEnv2026, useEnvState = true)
            val probSum = res.regimeProbabilities.sumOf { it.probPct }
            assertTrue("Regime probabilities should sum to ~100%", abs(probSum - 100.0) <= 0.5)
            assertEquals(24, res.assetForecasts.size)
            assertEquals(6, res.channels.size)
            assertEquals(7, res.regimeProbabilities.size)
        }

        // Stock-Bond correlation flip
        val rec = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Recession"), EnvStateInputs.NEUTRAL, false)
        assertTrue(findAsset(rec, "S&P 500") < 0.0 && findAsset(rec, "US 20+Y Treasury (TLT)") > 0.0)

        val hawk = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Hawkish"), EnvStateInputs.NEUTRAL, false)
        assertTrue(findAsset(hawk, "S&P 500") < 0.0 && findAsset(hawk, "US 20+Y Treasury (TLT)") < 0.0)

        // Fiscal Dominance boosts Gold vs Neutral Env State
        val highDebtEnv = EnvStateInputs.NEUTRAL.copy(debtToGdp = 128.0, fiscalDefLevel = 7.5)
        val goldNeutral = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, false), "Gold")
        val goldFdom = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), highDebtEnv, true), "Gold")
        assertTrue("Fiscal dominance should lift expected Gold return", goldFdom > goldNeutral + 3.0)
    }

    @Test
    fun filtersAll24MajorAssetsCleanlyByClass() {
        val res = EconMoENetEngine.infer(MacroRegimeInputs(), liveEnv2026, useEnvState = true)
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
