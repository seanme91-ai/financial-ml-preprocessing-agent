package com.seananalytics.app.data

enum class RegimeAssetFilter(val label: String) {
    ALL("All (34)"),
    EQUITIES("Equities"),
    BONDS_RATES("Bonds & Rates"),
    COMMODITIES("Commodities (15)"),
    ENERGY("Energy"),
    AGRI_SOFTS("Agri & Softs"),
    METALS("Metals"),
    FX("FX")
}

data class MacroRegimeInputs(
    val gM: Double = 4.8,
    val gY: Double = 2.5,
    val dFiscalGdp: Double = 0.20,
    val dTradeGdp: Double = -0.15,
    val dPiCpi: Double = -0.75,
    val dRReal: Double = -0.15,
    val dCapexGdp: Double = 0.35,
    val dUsEcbRate: Double = 0.50,
    val dUsBojRate: Double = 0.25
) {
    val gMMinusGY: Double get() = gM - gY

    fun toDoubleArray(): DoubleArray = doubleArrayOf(
        gM, gY, dFiscalGdp, dTradeGdp, dPiCpi, dRReal, dCapexGdp, dUsEcbRate, dUsBojRate
    )
}

/**
 * Observable Environment States strictly known TODAY at start date t (zero future foresight).
 * Used by EconMoE-Net v4's 49-State Macro + Physical Commodity FiLM HyperNetwork & Stage-1 Taylor-Curve Auto.
 */
data class EnvStateInputs(
    // Block A: v3 Core Macro & Rates (13)
    val y10yLevel: Double = 3.50,
    val rRealLevel: Double = 1.25,
    val curve10y2y: Double = 0.75,
    val curve10yFf: Double = 0.80,
    val cpiLevel: Double = 2.25,
    val fiscalDefLevel: Double = 3.50,
    val usEcbCarry: Double = 0.50,
    val usBojCarry: Double = 1.50,
    val vol21dSpx: Double = 15.0,
    val z252HygTlt: Double = 0.0,
    val debtToGdp: Double = 85.0,
    val unrate: Double = 4.50,
    val hyOas: Double = 4.20,
    // Block B: Expanded Macro Financial & Trade States (8)
    val vixLevel: Double = 19.0,
    val vixTermRatio: Double = 0.92,
    val vrpSpx: Double = 4.00,
    val moveLevel: Double = 85.0,
    val breakeven10y: Double = 2.25,
    val freightRelMom: Double = 0.0,
    val globalEmRelMom: Double = 0.0,
    val usTradeYoy: Double = 4.0,
    // Block C: Commodity Futures Curve Roll Yields (10)
    val rollWti: Double = 0.0,
    val rollBrent: Double = 0.0,
    val rollNatgas: Double = 0.0,
    val rollRbob: Double = 0.0,
    val rollUlsdProxy: Double = 0.0,
    val rollCorn: Double = 0.0,
    val rollWheat: Double = 0.0,
    val rollSoybeans: Double = 0.0,
    val rollSugar: Double = 0.0,
    val rollDba: Double = 0.0,
    // Block D1: Physical Storage & Trade Flows (EIA + USDA, 12)
    val invDevCrude: Double = 0.0,
    val invDevGasoline: Double = 0.0,
    val invDevDistillate: Double = 0.0,
    val invDevNatgas: Double = 0.0,
    val eiaCrudeNetExpChg: Double = 0.0,
    val stuDevCorn: Double = 0.0,
    val stuDevWheat: Double = 0.0,
    val stuDevSoybeans: Double = 0.0,
    val stuDevSoyoil: Double = 0.0,
    val stuDevSoymeal: Double = 0.0,
    val stuDevCoffee: Double = 0.0,
    val stuDevSugar: Double = 0.0,
    // Block D2: Physical Processing & Substitution Spreads (252d Z-Scores, 6)
    val z252Crack321: Double = 0.0,
    val z252RbobHo: Double = 0.0,
    val z252BrentWti: Double = 0.0,
    val z252SoyCrush: Double = 0.0,
    val z252SoyCorn: Double = 0.0,
    val z252OilMeal: Double = 0.0
) {
    companion object {
        val NEUTRAL = EnvStateInputs()
    }
}

data class FilmTelemetry(
    val durTltGain: Double = 1.0,
    val fiscalDom: Double = 0.0,
    val riskDiscount: Double = 0.0,
    val laborSlack: Double = 0.0,
    val moveStress: Double = 0.0,
    val vrpPanic: Double = 0.0,
    val tradePulse: Double = 0.0,
    val avgEnergyInvDev: Double = 0.0,
    val avgAgriStuDev: Double = 0.0,
    val avgCommRoll: Double = 0.0
)

data class RegimeProbabilityItem(
    val key: String,
    val displayName: String,
    val probPct: Double
)

data class ChannelActivationItem(
    val key: String,
    val displayName: String,
    val value: Double
)

data class RegimeAssetForecast(
    val asset: String,
    val shortName: String,
    val assetClass: String,
    val unit: String,
    val expected1y: Double,
    val bandLow1y: Double,
    val bandHigh1y: Double,
    val equilibrium: Double,
    val envCarry: Double,
    val directStructural: Double,
    val regimeMoe: Double,
    val impliedVol1y: Double,
    val stance: String
)

data class MacroRegimeInferenceResult(
    val inputs: MacroRegimeInputs,
    val envState: EnvStateInputs,
    val useEnvState: Boolean,
    val filmTelemetry: FilmTelemetry,
    val primaryRegime: String,
    val primaryProbPct: Double,
    val secondaryRegime: String,
    val secondaryProbPct: Double,
    val regimeConfidence: Double,
    val narrative: String,
    val regimeProbabilities: List<RegimeProbabilityItem>,
    val channels: List<ChannelActivationItem>,
    val assetForecasts: List<RegimeAssetForecast>
)

data class BacktestBenchmarkRow(
    val suite: String,
    val model: String,
    val trainedParams: Int,
    val nWindows: Int,
    val hitRatePct: Double,
    val pearsonR: Double,
    val maePct: Double,
    val rankIc: Double,
    val rankIcT: Double?,
    val lsSpreadPct: Double,
    val lsWinPct: Double
)

data class AnnualAuditRow(
    val period: String,
    val primaryRegime: String,
    val primaryProbPct: Double,
    val rankIc: Double,
    val lsSpreadPct: Double,
    val predSp500: Double,
    val actSp500: Double?,
    val predTlt: Double,
    val actTlt: Double?,
    val predUsdJpy: Double,
    val actUsdJpy: Double?
)

data class PerAssetAccuracyRow(
    val asset: String,
    val column: String,
    val assetClass: String,
    val unit: String,
    val hitRatePct: Double,
    val pearsonR: Double,
    val mae: Double,
    val oosR2VsEq: Double
)

data class MacroRegimeDataset(
    val generatedAt: String,
    val latestDate: String,
    val totalTheoryParams: Int,
    val trainedParams: Int,
    val consensusLabel: String,
    val consensusInputs: MacroRegimeInputs,
    val envStateLatest: EnvStateInputs,
    val envStateNeutral: EnvStateInputs,
    val taylorAutoInputs: MacroRegimeInputs,
    val liveInputs: MacroRegimeInputs,
    val dampenedInputs: MacroRegimeInputs,
    val benchmarks: List<BacktestBenchmarkRow>,
    val rollingDates: List<String>,
    val rollingRegimeSeries: Map<String, List<Double?>>,
    val rollingPerfSeries: Map<String, List<Double?>>,
    val annualAudit: List<AnnualAuditRow>,
    val perAssetAccuracy: List<PerAssetAccuracyRow>,
    val sourceLabel: String = "Live GitHub"
)

object MacroRegimeFilterHelper {
    fun filterAssets(
        items: List<RegimeAssetForecast>,
        filter: RegimeAssetFilter
    ): List<RegimeAssetForecast> = when (filter) {
        RegimeAssetFilter.ALL -> items
        RegimeAssetFilter.EQUITIES -> items.filter { it.assetClass.contains("Equity", ignoreCase = true) }
        RegimeAssetFilter.BONDS_RATES -> items.filter {
            it.assetClass.contains("Fixed Income", ignoreCase = true) ||
                it.assetClass.contains("Yield", ignoreCase = true)
        }
        RegimeAssetFilter.COMMODITIES -> items.filter { it.assetClass.contains("Commodity", ignoreCase = true) }
        RegimeAssetFilter.ENERGY -> items.filter { it.assetClass.contains("Energy", ignoreCase = true) }
        RegimeAssetFilter.AGRI_SOFTS -> items.filter {
            it.assetClass.contains("Agri", ignoreCase = true) ||
                it.assetClass.contains("Softs", ignoreCase = true)
        }
        RegimeAssetFilter.METALS -> items.filter { it.assetClass.contains("Metals", ignoreCase = true) }
        RegimeAssetFilter.FX -> items.filter { it.assetClass.contains("FX", ignoreCase = true) }
    }
}
