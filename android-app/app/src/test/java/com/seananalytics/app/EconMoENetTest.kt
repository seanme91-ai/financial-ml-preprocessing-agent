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

    private val liveEnvV5 = EnvStateInputs(
        y10yLevel = 4.92,
        rRealLevel = 2.77,
        curve10y2y = 0.29,
        curve10y3m = 0.60,
        curve30y10y = 0.39,
        curve10yFf = 1.04,
        cpiLevel = 3.665,
        fiscalDefLevel = 6.418,
        debtToGdp = 121.53,
        unrate = 4.0,
        hyOas = 3.25,
        vol21dSpx = 18.5,
        gNomTrail = 4.94,
        reerDevUs = 5.9,
        reerDevJp = -21.6,
        z10ySpxGdp = 1.38,
        cnCreditImpulse = -1.4,
        cnCurve10y2y = 0.35,
        nfciLevel = -0.52,
        nfciCredit = -0.04,
        spread2yUsEa = 1.60,
        spread2yUsJp = 2.80,
        fxDevUsdbrl = 3.1,
        fxDevUsdclp = 7.0
    )

    @Test
    fun matchesPythonV5ExactParityAcrossScenarios() {
        // 1) Pure 7-input neutral base mode (useEnvState = false) exact parity with Python EconMoENetV2
        val consBase = EconMoENetEngine.infer(
            EconMoENetEngine.PRESETS.getValue("Consensus (2027)"),
            liveEnvV5,
            useEnvState = false
        )
        assertEquals("Goldilocks Disinflation", consBase.primaryRegime)
        assertEquals(40.9, consBase.primaryProbPct, 0.2)
        assertEquals(15.02, findAsset(consBase, "S&P 500"), 0.05)
        assertEquals(2.88, findAsset(consBase, "US 20+Y Treasury (TLT)"), 0.05)
        assertEquals(4.29, findAsset(consBase, "Gold"), 0.05)
        assertEquals(-0.24, findAsset(consBase, "USD/JPY"), 0.05)

        // 2) Full 86-state v5 FiLM + Consensus 2027 exact parity with Python
        val consV5 = EconMoENetEngine.infer(
            EconMoENetEngine.PRESETS.getValue("Consensus (2027)"),
            liveEnvV5,
            useEnvState = true
        )
        assertEquals(0.853, consV5.filmTelemetry.durTltGain, 0.005)
        assertEquals(0.666, consV5.filmTelemetry.fiscalDom, 0.005)
        assertEquals(0.913, consV5.filmTelemetry.asTightness, 0.005)
        assertEquals(0.696, consV5.filmTelemetry.domarGate, 0.005)
        assertEquals(-0.345, consV5.filmTelemetry.tpSteep, 0.005)
        assertEquals(0.645, consV5.filmTelemetry.valStretch, 0.005)
        assertEquals(-0.173, consV5.filmTelemetry.cnImpSig, 0.005)
        assertEquals(0.317, consV5.filmTelemetry.pppDxySig, 0.005)

        assertEquals(11.01, findAsset(consV5, "S&P 500"), 0.06)
        assertEquals(0.79, findAsset(consV5, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(8.20, findAsset(consV5, "Gold"), 0.06)
        assertEquals(-0.82, findAsset(consV5, "USD/JPY"), 0.06)
        assertEquals(6.21, findAsset(consV5, "CSI 300 (China)"), 0.06)
        assertEquals(-13.03, findAsset(consV5, "US 30Y Yield (bps)"), 0.15)

        // 3) Stagflation + Live v5 Env State exact parity
        val stagV5 = EconMoENetEngine.infer(
            EconMoENetEngine.PRESETS.getValue("Stagflation"),
            liveEnvV5,
            useEnvState = true
        )
        assertEquals("Stagflation Shock", stagV5.primaryRegime)
        assertEquals(75.5, stagV5.primaryProbPct, 0.2)
        assertEquals(-25.49, findAsset(stagV5, "S&P 500"), 0.06)
        assertEquals(-17.19, findAsset(stagV5, "US 20+Y Treasury (TLT)"), 0.06)
        assertEquals(8.77, findAsset(stagV5, "Gold"), 0.06)
        assertEquals(151.64, findAsset(stagV5, "US 30Y Yield (bps)"), 0.25)

        // 4) Stage-1 Financial Accelerator Auto Forecaster exact 7-input parity
        val autoV5 = EconMoENetEngine.forecastTaylorCurveMacro(
            liveEnvV5,
            EconMoENetEngine.PRESETS.getValue("Consensus (2027)")
        )
        assertEquals(3.831, autoV5.gM, 0.01)
        assertEquals(1.654, autoV5.gY, 0.01)
        assertEquals(-0.424, autoV5.dFiscalGdp, 0.01)
        assertEquals(0.082, autoV5.dTradeGdp, 0.01)
        assertEquals(-0.642, autoV5.dPiCpi, 0.01)
        assertEquals(0.031, autoV5.dRReal, 0.01)
        assertEquals(-0.085, autoV5.dCapexGdp, 0.01)
    }

    @Test
    fun enforcesProbabilitySimplexAndV5EconomicInvariants() {
        for ((_, inp) in EconMoENetEngine.PRESETS) {
            val res = EconMoENetEngine.infer(inp, liveEnvV5, useEnvState = true)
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

        // Module E1: BIS REER PPP pulls deeply undervalued JPY (reerDevJp = -25%) stronger (lower USD/JPY)
        val cheapJpy = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL.copy(reerDevJp = -25.0), true), "USD/JPY")
        val neutJpy = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true), "USD/JPY")
        assertTrue("Undervalued JPY REER should pull USD/JPY lower via PPP", cheapJpy < neutJpy - 2.0)

        // Module E2: Domar gate dampens FTPL bond penalty when r_eff << g_nom vs r_eff > g_nom
        val zirpDebt = EnvStateInputs.NEUTRAL.copy(debtToGdp = 125.0, fiscalDefLevel = 7.0, y10yLevel = 1.5, gNomTrail = 5.5)
        val domarStress = EnvStateInputs.NEUTRAL.copy(debtToGdp = 125.0, fiscalDefLevel = 7.0, y10yLevel = 6.0, gNomTrail = 3.5)
        assertTrue(
            "Domar gate must rise when r > g vs ZIRP r << g",
            EconMoENetEngine.infer(MacroRegimeInputs(), domarStress, true).filmTelemetry.domarGate >
                EconMoENetEngine.infer(MacroRegimeInputs(), zirpDebt, true).filmTelemetry.domarGate + 0.4
        )

        // Module E3: New Keynesian Convex AS attenuates Stagflation equity crash in deep labor slack (UNRATE=9%)
        val stagTight = findAsset(EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Stagflation"), EnvStateInputs.NEUTRAL.copy(unrate = 3.6), true), "S&P 500")
        val stagSlack = findAsset(EconMoENetEngine.infer(EconMoENetEngine.PRESETS.getValue("Stagflation"), EnvStateInputs.NEUTRAL.copy(unrate = 9.0), true), "S&P 500")
        assertTrue("Deep labor slack should attenuate Stagflation equity penalty", stagSlack > stagTight + 5.0)

        // Module E5: Positive China Credit Impulse boosts CSI 300 & Copper
        val cnBoom = EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL.copy(cnCreditImpulse = 15.0), true)
        val cnNeut = EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true)
        assertTrue(
            "Positive China Credit Impulse should lift CSI 300 and Copper",
            findAsset(cnBoom, "CSI 300 (China)") > findAsset(cnNeut, "CSI 300 (China)") + 3.0 &&
                findAsset(cnBoom, "Copper") > findAsset(cnNeut, "Copper") + 2.5
        )

        // Module E7: Depressed real commodity price (z = -2.0) triggers marginal cost floor upside
        val cheapCopper = findAsset(EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL.copy(z10yRealCopper = -2.0), true), "Copper")
        assertTrue("Depressed real copper price should lift 1Y return via cost floor", cheapCopper > findAsset(cnNeut, "Copper") + 2.5)

        // Physical limited-liability bounds: extreme crash cannot fall below -75%
        val extremeCrash = EconMoENetEngine.infer(
            MacroRegimeInputs(-6.0, -4.0, -4.0, 2.5, -4.0, 2.5, -2.0),
            EnvStateInputs.NEUTRAL.copy(invDevDistillate = -35.0, rollUlsdProxy = 0.35),
            useEnvState = true
        )
        assertTrue(
            "All tradable asset forecasts must stay within [-75%, +100%]",
            extremeCrash.assetForecasts.filter { it.unit == "%" }.all { it.expected1y in -75.0..100.0 }
        )
    }

    @Test
    fun filtersAll34MajorAssetsCleanlyByClass() {
        val res = EconMoENetEngine.infer(MacroRegimeInputs(), liveEnvV5, useEnvState = true)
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
