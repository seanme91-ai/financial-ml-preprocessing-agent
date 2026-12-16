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

        // 2) Full v4 Orthogonal FiLM with Live 2026-11 Macro Env State (neutral commodity states) exact parity
        val consV4 = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Consensus (2027)"), liveEnv2026, useEnvState = true)
        assertEquals(0.853, consV4.filmTelemetry.durTltGain, 0.005)
        assertEquals(0.312, consV4.filmTelemetry.fiscalDom, 0.005)
        assertEquals(0.249, consV4.filmTelemetry.riskDiscount, 0.005)
        assertEquals(14.59, findAsset(consV4, "S&P 500"), 0.06)
        assertEquals(-0.51, findAsset(consV4, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(3.44, findAsset(consV4, "Gold"), 0.06)
        assertEquals(4.56, findAsset(consV4, "WTI Crude Oil"), 0.06)
        assertEquals(3.50, findAsset(consV4, "US 30Y Yield (bps)"), 0.15)

        // 3) Stagflation + Live Env State parity
        val stagV4 = EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Stagflation"), liveEnv2026, useEnvState = true)
        assertEquals("Stagflation Shock", stagV4.primaryRegime)
        assertEquals(-22.16, findAsset(stagV4, "S&P 500"), 0.06)
        assertEquals(-17.03, findAsset(stagV4, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(6.24, findAsset(stagV4, "Gold"), 0.06)
        assertEquals(138.17, findAsset(stagV4, "US 30Y Yield (bps)"), 0.25)

        // 4) Stage-1 Taylor-Curve Auto causal forecaster + v4 FiLM parity
        val taylorInp = MacroRegimeInputs(4.148, 1.468, -0.605, 0.11, -0.556, -0.024, -0.07, 0.228, 0.283)
        val taylorV4 = EconMoENetEngine.infer(taylorInp, liveEnv2026, useEnvState = true)
        assertEquals("Deflationary Recession", taylorV4.primaryRegime)
        assertEquals(0.89, findAsset(taylorV4, "S&P 500"), 0.06)
        assertEquals(1.91, findAsset(taylorV4, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(-20.49, findAsset(taylorV4, "US 30Y Yield (bps)"), 0.15)
    }

    @Test
    fun enforcesProbabilitySimplexAndEconomicInvariants() {
        for ((_, inp) in EconMoENetEngine.PRESETS) {
            val res = EconMoENetEngine.infer(inp, liveEnv2026, useEnvState = true)
            val probSum = res.regimeProbabilities.sumOf { it.probPct }
            assertTrue("Regime probabilities should sum to ~100%", abs(probSum - 100.0) <= 0.5)
            assertEquals(34, res.assetForecasts.size)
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

        // v4 Kaldor-Ezekiel 12M Cobweb Supply Response: NatGas glut (+25% storage) raises 1Y spot rebound vs deficit (-25%)
        val ngGlut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL.copy(invDevNatgas = 25.0), true), "Natural Gas")
        val ngTight = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL.copy(invDevNatgas = -25.0), true), "Natural Gas")
        assertTrue("NatGas glut should yield higher 1Y Cobweb spot rebound than shortage", ngGlut > ngTight + 8.0)

        // v4 Soybeans/Corn Acreage Parity: High Soy/Corn Z (+2.5) boosts Corn and dampens Soybeans over 1Y
        val highRatioEnv = EnvStateInputs.NEUTRAL.copy(z252SoyCorn = 2.5)
        val soyHigh = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), highRatioEnv, true), "Soybeans")
        val soyNeut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true), "Soybeans")
        val cornHigh = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), highRatioEnv, true), "Corn (Agri)")
        val cornNeut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true), "Corn (Agri)")
        assertTrue("High Soy/Corn ratio should dampen Soybeans & lift Corn", soyHigh < soyNeut - 2.0 && cornHigh > cornNeut + 2.0)

        // v4.1 Biofuel spillover sign consistency: WTI glut (+20% crude stocks) lifts BOTH WTI and Soybean Oil over 1Y
        val crudeGlut = EnvStateInputs.NEUTRAL.copy(invDevCrude = 20.0)
        val wtiGlut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), crudeGlut, true), "WTI Crude Oil")
        val wtiNeut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true), "WTI Crude Oil")
        val oilGlut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), crudeGlut, true), "Soybean Oil")
        val oilNeut = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true), "Soybean Oil")
        assertTrue("Biofuel spillover must move sign-consistently with WTI Cobweb forecast", wtiGlut > wtiNeut + 2.0 && oilGlut > oilNeut + 0.5)

        // v4.1 Physical limited-liability bounds: extreme crash cannot fall below -75%
        val extremeCrash = EconMoENetEngine.infer(
            MacroRegimeInputs(-6.0, -4.0, -4.0, 2.5, -4.0, 2.5, -2.0, 3.0, 3.0),
            EnvStateInputs.NEUTRAL.copy(invDevDistillate = -35.0, rollUlsdProxy = 0.35),
            useEnvState = true
        )
        assertTrue("All tradable asset forecasts must stay within [-75%, +100%]", extremeCrash.assetForecasts.filter { it.unit == "%" }.all { it.expected1y in -75.0..100.0 })
    }

    @Test
    fun filtersAll34MajorAssetsCleanlyByClass() {
        val res = EconMoENetEngine.infer(MacroRegimeInputs(), liveEnv2026, useEnvState = true)
        assertEquals(34, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.ALL).size)
        assertEquals(9, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.EQUITIES).size)
        assertEquals(6, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.BONDS_RATES).size)
        assertEquals(15, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.COMMODITIES).size)
        assertEquals(5, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.ENERGY).size)
        assertEquals(7, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.AGRI_SOFTS).size)
        assertEquals(3, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.METALS).size)
        assertEquals(4, MacroRegimeFilterHelper.filterAssets(res.assetForecasts, RegimeAssetFilter.FX).size)
    }

    private fun findAsset(res: com.seananalytics.app.data.MacroRegimeInferenceResult, shortName: String): Double {
        return res.assetForecasts.first { it.shortName == shortName }.expected1y
    }
}
