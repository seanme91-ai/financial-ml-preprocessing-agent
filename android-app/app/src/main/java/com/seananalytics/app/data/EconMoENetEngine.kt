package com.seananalytics.app.data

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin 1:1 port of EconMoE-Net v3 (Zero-Training Orthogonal FiLM State-Conditioned
 * 7-Regime Economic Mixture-of-Experts Neural Network) from Agent 7 (macro_regime_network.py).
 *
 * Runs strictly on-device in <0.1ms with ZERO historically trained parameters:
 *   - 9 expected 1Y macro flow inputs -> 6 structural channels -> 7 softmax regimes
 *   - Modulated by 4 orthogonal economic environment-state mechanisms (Exact Bond Duration
 *     Convexity, Fiscal Dominance / FTPL, Credit/Vol Valuation Discount, Convex Phillips Slack)
 *   - Plus Stage-1 Zero-Training Taylor-Curve Auto Macro Forecaster from today's environment state.
 */
object EconMoENetEngine {

    private const val SATURATION_LIMIT = 2.5
    private const val TEMPERATURE = 0.70

    private val MU_0 = doubleArrayOf(5.5, 2.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    private val SIGMA_0 = doubleArrayOf(4.0, 2.0, 2.0, 0.75, 1.5, 0.75, 0.60, 1.0, 1.0)

    val CHANNEL_KEYS = listOf(
        "Real_Growth_Activity",
        "Excess_Liquidity_Impulse",
        "Inflation_Pressure",
        "Policy_Tightening_Shock",
        "Fiscal_Stimulus_Impulse",
        "USD_Rate_Differential"
    )

    val CHANNEL_LABELS = listOf(
        "Real Growth & CapEx",
        "Excess Liquidity (gM-gY)",
        "Inflation Pressure",
        "Policy Tightening",
        "Fiscal Impulse",
        "USD Rate Differential"
    )

    val REGIME_KEYS = listOf(
        "Goldilocks_Disinflation",
        "Growth_Normalization",
        "Reflation_Boom",
        "Hawkish_Tightening",
        "Stagflation_Shock",
        "Deflationary_Recession",
        "QE_Policy_Rescue"
    )

    val REGIME_LABELS = listOf(
        "Goldilocks Disinflation",
        "Growth Normalization",
        "Reflation Boom",
        "Hawkish Tightening",
        "Stagflation Shock",
        "Deflationary Recession",
        "QE Policy Rescue"
    )

    val REGIME_DESCRIPTIONS = mapOf(
        "Goldilocks_Disinflation" to "Disinflationary expansion: healthy real GDP and CapEx alongside cooling inflation and easing real rates. Earnings and multiples expand together; equities (led by Nasdaq/US) and quality bonds rally.",
        "Growth_Normalization" to "Growth-driven normalization ('Good Rate Rise'): robust real GDP and private CapEx push real yields higher while inflation stays contained. Equities (US, Cyclicals, Nikkei) and USD/JPY rally while Treasuries and Gold lag.",
        "Reflation_Boom" to "Broad nominal reflation: ample M2 liquidity, fiscal thrust, and accelerating activity/inflation while real rates stay contained. Commodities (Oil, Copper, Silver, Gold), cyclicals, and global equities outperform; USD softens.",
        "Hawkish_Tightening" to "Central-bank inflation fight: spiking real rates, contracting M2, and widening US policy spreads compress long-duration valuations across BOTH equities and bonds (positive stock-bond correlation); USD surges.",
        "Stagflation_Shock" to "Supply-side stagflation: inflation accelerates while real GDP and private CapEx contract. Traditional 60/40 portfolios face simultaneous earnings and duration drag; energy, agriculture, and real assets outperform.",
        "Deflationary_Recession" to "Risk-off deflationary bust: real GDP, CapEx, and inflation contract sharply while US imports collapse. Stock-bond correlation turns strongly negative: Treasuries (TLT/AGG), safe-haven USD, and JPY rally as risk assets plunge.",
        "QE_Policy_Rescue" to "Liquidity-driven policy rescue: aggressive M2 expansion, fiscal stimulus, and plunging real discount rates flood financial markets. Gold, silver, equities, HY credit, and Treasuries rally while USD weakens."
    )

    private val REGIME_VOL_MULT = doubleArrayOf(0.85, 0.95, 1.00, 1.25, 1.30, 1.45, 1.20)

    private val W_CHAN = arrayOf(
        doubleArrayOf( 0.05,  0.65,  0.00, -0.20,  0.00,  0.00,  0.45,  0.00,  0.00),
        doubleArrayOf( 0.70, -0.30,  0.15,  0.00, -0.05, -0.30,  0.00, -0.10,  0.00),
        doubleArrayOf( 0.15,  0.10,  0.10,  0.00,  0.85,  0.00,  0.05,  0.00,  0.00),
        doubleArrayOf(-0.25,  0.00,  0.00,  0.00,  0.25,  0.70,  0.00,  0.20,  0.10),
        doubleArrayOf( 0.15,  0.00,  0.85, -0.15,  0.00,  0.00,  0.00,  0.00,  0.00),
        doubleArrayOf(-0.20,  0.10, -0.05,  0.00,  0.05,  0.45,  0.00,  0.55,  0.35)
    )

    private val RAW_W_GATE_H = arrayOf(
        doubleArrayOf( 0.60,  0.25, -0.70, -0.55, -0.10, -0.10),
        doubleArrayOf( 0.85, -0.30, -0.40,  0.45, -0.15,  0.60),
        doubleArrayOf( 0.50,  0.60,  0.70, -0.45,  0.40, -0.25),
        doubleArrayOf( 0.10, -0.70,  0.60,  0.90, -0.25,  0.65),
        doubleArrayOf(-0.80, -0.25,  0.85,  0.45,  0.05,  0.15),
        doubleArrayOf(-0.95,  0.00, -0.80, -0.45,  0.35, -0.20),
        doubleArrayOf(-0.25,  0.90, -0.35, -0.75,  0.80, -0.55)
    )

    private val RAW_W_GATE_X = arrayOf(
        doubleArrayOf( 0.15,  0.45, -0.10, -0.10, -0.60, -0.45,  0.45, -0.10,  0.00),
        doubleArrayOf(-0.15,  0.75, -0.15, -0.20, -0.35,  0.65,  0.55,  0.45,  0.45),
        doubleArrayOf( 0.55,  0.45,  0.35, -0.20,  0.60, -0.35,  0.40, -0.20, -0.10),
        doubleArrayOf(-0.60,  0.05, -0.25,  0.00,  0.50,  0.80,  0.05,  0.55,  0.45),
        doubleArrayOf(-0.20, -0.70,  0.00,  0.10,  0.80,  0.35, -0.55,  0.15,  0.10),
        doubleArrayOf(-0.10, -0.90,  0.30,  0.45, -0.70, -0.40, -0.65, -0.25, -0.25),
        doubleArrayOf( 0.85, -0.25,  0.75,  0.10, -0.30, -0.65, -0.15, -0.45, -0.35)
    )

    private val W_GATE_H: Array<DoubleArray>
    private val W_GATE_X: Array<DoubleArray>

    init {
        W_GATE_H = Array(7) { DoubleArray(6) }
        W_GATE_X = Array(7) { DoubleArray(9) }
        for (k in 0 until 7) {
            var normSq = 0.0
            for (v in RAW_W_GATE_H[k]) normSq += v * v
            for (v in RAW_W_GATE_X[k]) normSq += v * v
            val norm = sqrt(normSq)
            for (c in 0 until 6) W_GATE_H[k][c] = RAW_W_GATE_H[k][c] / norm
            for (i in 0 until 9) W_GATE_X[k][i] = RAW_W_GATE_X[k][i] / norm
        }
    }

    private val B_GATE = doubleArrayOf(0.15, 0.10, 0.05, 0.00, -0.10, -0.10, -0.10)

    private val REGIME_CHANNEL_AMP = arrayOf(
        doubleArrayOf(1.00, 1.00, 0.85, 0.85, 0.85, 0.90),
        doubleArrayOf(1.15, 0.90, 0.85, 0.95, 0.90, 1.15),
        doubleArrayOf(1.10, 1.20, 1.15, 0.85, 1.10, 1.00),
        doubleArrayOf(0.90, 1.10, 1.15, 1.25, 0.90, 1.20),
        doubleArrayOf(1.15, 0.95, 1.25, 1.10, 0.90, 1.00),
        doubleArrayOf(1.25, 1.00, 1.10, 0.85, 1.05, 1.05),
        doubleArrayOf(0.90, 1.25, 0.90, 1.15, 1.20, 1.10)
    )

    private data class AssetWeightSpec(
        val name: String,
        val shortName: String,
        val assetClass: String,
        val unit: String,
        val eqDrift: Double,
        val baseVol1y: Double,
        val wDirect: DoubleArray,
        val regimeAlpha: DoubleArray,
        val channelBeta: DoubleArray,
        val valRiskW: Double = 0.0,
        val realCompW: Double = 0.0,
        val laborSlackW: Double = 0.0
    )

    private val ASSETS = listOf(
        AssetWeightSpec(
            "S&P 500", "S&P 500", "US Equity", "%", 7.0, 16.0,
            doubleArrayOf(2.0, 5.0, 0.0, -1.0, -2.0, -2.5, 2.5, 0.0, 0.0),
            doubleArrayOf(4.5, 5.5, 3.5, -5.5, -8.0, -13.0, 5.5),
            doubleArrayOf(3.5, 1.5, -1.0, -2.0, 0.0, 0.0),
            valRiskW = 4.5, realCompW = -1.5, laborSlackW = 2.0
        ),
        AssetWeightSpec(
            "Nasdaq Composite", "Nasdaq", "US Equity", "%", 9.0, 21.0,
            doubleArrayOf(3.2, 5.5, 0.0, -1.0, -2.5, -4.5, 3.0, 0.0, 0.0),
            doubleArrayOf(6.5, 5.5, 4.0, -8.0, -10.5, -13.5, 8.0),
            doubleArrayOf(4.0, 2.5, -1.5, -3.5, 0.0, 0.0),
            valRiskW = 6.0, realCompW = -2.2, laborSlackW = 2.5
        ),
        AssetWeightSpec(
            "Dow Jones", "Dow Jones", "US Equity", "%", 6.0, 15.0,
            doubleArrayOf(1.6, 4.8, 0.0, -1.0, -1.5, -1.5, 2.5, 0.0, 0.0),
            doubleArrayOf(3.5, 5.0, 4.0, -4.0, -6.5, -12.0, 4.5),
            doubleArrayOf(3.2, 1.2, -0.5, -1.5, 0.0, 0.0),
            valRiskW = 3.8, realCompW = -1.0, laborSlackW = 1.8
        ),
        AssetWeightSpec(
            "DAX", "DAX (Germany)", "Intl Equity", "%", 6.5, 19.0,
            doubleArrayOf(2.0, 5.0, 0.0, -1.2, -1.8, -2.2, 3.0, -1.0, 0.0),
            doubleArrayOf(4.5, 5.0, 5.0, -5.5, -8.5, -14.5, 5.5),
            doubleArrayOf(3.8, 1.5, -0.8, -2.0, 0.0, -0.8),
            valRiskW = 5.0, realCompW = -1.2, laborSlackW = 2.0
        ),
        AssetWeightSpec(
            "FTSE 100", "FTSE 100 (UK)", "Intl Equity", "%", 3.5, 15.0,
            doubleArrayOf(1.5, 4.0, 0.0, -0.8, 0.4, -1.5, 2.0, -0.5, 0.0),
            doubleArrayOf(3.0, 4.0, 4.5, -3.0, -3.5, -11.5, 4.0),
            doubleArrayOf(2.8, 1.2, 0.4, -1.2, 0.0, -0.4),
            valRiskW = 3.5, realCompW = -0.8, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "Nikkei 225", "Nikkei 225 (Japan)", "Intl Equity", "%", 5.0, 20.0,
            doubleArrayOf(1.8, 4.8, 0.0, -1.0, -0.5, -0.5, 2.8, 0.0, 2.5),
            doubleArrayOf(4.5, 7.0, 5.0, -2.5, -6.5, -14.5, 4.5),
            doubleArrayOf(3.5, 1.5, -0.3, -0.5, 0.0, 2.0),
            valRiskW = 4.5, realCompW = -0.5, laborSlackW = 1.8
        ),
        AssetWeightSpec(
            "Hang Seng", "Hang Seng (HK)", "Intl Equity", "%", 3.0, 22.0,
            doubleArrayOf(3.0, 4.0, 0.0, -1.0, -1.0, -4.5, 2.0, -1.5, 0.0),
            doubleArrayOf(4.5, 2.0, 6.0, -7.5, -8.5, -14.5, 7.0),
            doubleArrayOf(2.8, 2.5, -0.5, -3.5, 0.0, -1.8),
            valRiskW = 5.5, realCompW = -2.0, laborSlackW = 2.0
        ),
        AssetWeightSpec(
            "CSI 300", "CSI 300 (China)", "Intl Equity", "%", 4.0, 25.0,
            doubleArrayOf(2.8, 3.5, 0.0, -1.0, -0.5, -3.0, 1.8, -1.0, 0.0),
            doubleArrayOf(3.5, 2.5, 5.5, -5.5, -6.5, -11.5, 6.5),
            doubleArrayOf(2.2, 2.2, -0.4, -2.5, 0.0, -1.2),
            valRiskW = 4.5, realCompW = -1.2, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "STI", "STI (Singapore)", "Intl Equity", "%", 3.0, 16.0,
            doubleArrayOf(1.8, 4.5, 0.0, -1.2, -0.5, -1.8, 2.2, -0.8, 0.0),
            doubleArrayOf(3.5, 4.0, 4.8, -4.0, -6.0, -12.5, 5.0),
            doubleArrayOf(2.8, 1.5, -0.3, -1.5, 0.0, -0.6),
            valRiskW = 4.0, realCompW = -1.0, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "US 20+Y Treasury (TLT)", "US 20+Y Treasury (TLT)", "Fixed Income", "%", 0.0, 14.0,
            doubleArrayOf(0.0, -1.5, -0.8, 0.6, -2.5, -8.0, -1.0, -0.5, 0.0),
            doubleArrayOf(2.5, -5.5, -3.0, -6.0, -5.5, 7.5, 4.0),
            doubleArrayOf(-1.5, 0.5, -1.8, -4.0, -0.6, -0.5)
        ),
        AssetWeightSpec(
            "US Agg Bond (AGG)", "US Agg Bond (AGG)", "Fixed Income", "%", 0.0, 5.5,
            doubleArrayOf(0.0, -0.6, -0.3, 0.2, -1.0, -3.2, -0.4, -0.3, 0.0),
            doubleArrayOf(1.0, -2.2, -1.2, -2.5, -2.2, 2.8, 1.8),
            doubleArrayOf(-0.5, 0.2, -0.7, -1.6, -0.2, -0.2)
        ),
        AssetWeightSpec(
            "US High Yield (HYG)", "US High Yield (HYG)", "Fixed Income", "%", -0.5, 10.0,
            doubleArrayOf(1.2, 3.0, 0.0, -0.6, -0.8, -2.2, 1.5, 0.0, 0.0),
            doubleArrayOf(2.5, 2.0, 2.2, -3.5, -4.8, -8.5, 4.0),
            doubleArrayOf(2.2, 1.2, -0.4, -1.8, 0.0, 0.0),
            valRiskW = 4.2, realCompW = -0.8, laborSlackW = 1.2
        ),
        AssetWeightSpec(
            "Gold (USD/oz)", "Gold", "Commodity (Metals)", "%", 4.0, 15.0,
            doubleArrayOf(2.8, -0.5, 1.5, 0.2, 2.8, -5.2, -0.4, -0.8, 0.0),
            doubleArrayOf(1.5, -4.0, 4.5, -3.0, 5.5, 3.5, 7.5),
            doubleArrayOf(-0.5, 2.2, 2.2, -3.5, 1.2, -1.0)
        ),
        AssetWeightSpec(
            "Silver (USD/oz)", "Silver", "Commodity (Metals)", "%", 4.0, 26.0,
            doubleArrayOf(3.8, 2.0, 1.5, -0.4, 3.5, -6.2, 1.8, -1.0, 0.0),
            doubleArrayOf(2.5, -2.0, 8.5, -5.5, 4.0, -3.5, 10.0),
            doubleArrayOf(2.0, 3.0, 2.5, -4.2, 1.2, -1.0)
        ),
        AssetWeightSpec(
            "Copper (USD/lb)", "Copper", "Commodity (Metals)", "%", 2.5, 24.0,
            doubleArrayOf(3.0, 6.0, 1.0, -1.5, 3.8, -3.0, 4.5, -1.0, 0.0),
            doubleArrayOf(3.5, 4.5, 9.5, -3.5, 1.5, -15.5, 7.0),
            doubleArrayOf(5.0, 2.5, 2.5, -2.5, 1.0, -1.2),
            valRiskW = 5.0, realCompW = -1.0, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "WTI Crude (USD/bbl)", "WTI Crude Oil", "Commodity (Energy)", "%", 1.5, 32.0,
            doubleArrayOf(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8, -0.5, 0.0),
            doubleArrayOf(1.5, 5.5, 11.0, 1.5, 10.0, -18.0, 5.0),
            doubleArrayOf(4.8, 2.0, 5.5, -1.2, 1.0, -0.5),
            valRiskW = 5.5, realCompW = -0.5, laborSlackW = 1.0
        ),
        AssetWeightSpec(
            "Brent Crude (USD/bbl)", "Brent Crude", "Commodity (Energy)", "%", 1.8, 31.0,
            doubleArrayOf(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8, -0.8, 0.0),
            doubleArrayOf(1.5, 5.5, 11.5, 1.5, 10.5, -18.0, 5.5),
            doubleArrayOf(4.8, 2.0, 5.6, -1.2, 1.0, -0.8)
        ),
        AssetWeightSpec(
            "RBOB Gasoline (USD/gal)", "RBOB Gasoline", "Commodity (Energy)", "%", 1.8, 33.0,
            doubleArrayOf(2.4, 6.8, 1.0, -1.2, 7.0, -1.5, 3.2, -0.5, 0.0),
            doubleArrayOf(2.0, 6.0, 11.0, 1.0, 8.5, -17.5, 5.0),
            doubleArrayOf(5.0, 2.0, 5.2, -1.2, 1.0, -0.5)
        ),
        AssetWeightSpec(
            "Heating Oil (USD/gal)", "Heating Oil (ULSD)", "Commodity (Energy)", "%", 1.8, 32.0,
            doubleArrayOf(2.4, 6.5, 1.0, -1.4, 7.2, -1.5, 4.0, -0.6, 0.0),
            doubleArrayOf(1.5, 6.0, 11.5, 1.5, 9.5, -17.5, 5.0),
            doubleArrayOf(5.0, 1.8, 5.4, -1.2, 1.0, -0.6)
        ),
        AssetWeightSpec(
            "Natural Gas (USD/MMBtu)", "Natural Gas", "Commodity (Energy)", "%", 0.0, 45.0,
            doubleArrayOf(1.0, 2.5, 0.5, -0.4, 4.5, -0.8, 1.8, -0.2, 0.0),
            doubleArrayOf(0.0, 2.0, 6.5, 0.0, 7.5, -9.0, 2.5),
            doubleArrayOf(1.8, 0.8, 3.2, -0.6, 0.5, -0.2)
        ),
        AssetWeightSpec(
            "Corn (USc/bu)", "Corn (Agri)", "Commodity (Agri)", "%", 1.5, 25.0,
            doubleArrayOf(2.2, 2.0, 0.8, -0.4, 5.5, -1.8, 1.2, -0.5, 0.0),
            doubleArrayOf(0.5, 1.5, 7.5, -0.5, 7.5, -8.0, 4.5),
            doubleArrayOf(1.5, 1.8, 4.0, -1.2, 0.8, -0.5)
        ),
        AssetWeightSpec(
            "Wheat (USc/bu)", "Wheat", "Commodity (Agri)", "%", 1.5, 28.0,
            doubleArrayOf(2.0, 1.5, 0.8, -0.5, 5.8, -1.5, 0.8, -0.8, 0.0),
            doubleArrayOf(0.0, 1.0, 7.5, -0.5, 8.0, -7.5, 4.5),
            doubleArrayOf(1.2, 1.8, 4.2, -1.0, 0.8, -0.8)
        ),
        AssetWeightSpec(
            "Soybeans (USc/bu)", "Soybeans", "Commodity (Agri)", "%", 1.8, 24.0,
            doubleArrayOf(2.2, 3.2, 0.8, -0.8, 5.2, -1.8, 1.8, -0.9, 0.0),
            doubleArrayOf(1.0, 2.5, 8.0, -1.0, 6.5, -9.5, 5.0),
            doubleArrayOf(2.5, 1.8, 3.8, -1.2, 0.8, -0.9)
        ),
        AssetWeightSpec(
            "Soybean Oil (USc/lb)", "Soybean Oil", "Commodity (Agri)", "%", 1.8, 28.0,
            doubleArrayOf(2.4, 4.0, 0.8, -0.9, 6.2, -1.8, 2.4, -0.8, 0.0),
            doubleArrayOf(1.0, 3.5, 9.5, -0.5, 8.0, -12.0, 5.5),
            doubleArrayOf(3.2, 2.0, 4.6, -1.2, 0.8, -0.8)
        ),
        AssetWeightSpec(
            "Soybean Meal (USD/st)", "Soybean Meal", "Commodity (Agri)", "%", 1.8, 27.0,
            doubleArrayOf(2.0, 2.6, 0.7, -0.7, 4.5, -1.6, 1.4, -0.8, 0.0),
            doubleArrayOf(1.0, 2.0, 7.0, -1.0, 5.5, -8.5, 4.5),
            doubleArrayOf(2.0, 1.6, 3.2, -1.1, 0.7, -0.8)
        ),
        AssetWeightSpec(
            "Coffee (USc/lb)", "Coffee", "Commodity (Softs)", "%", 1.5, 31.0,
            doubleArrayOf(2.6, 2.8, 0.8, -0.8, 4.8, -2.0, 1.2, -1.0, 0.0),
            doubleArrayOf(1.5, 2.0, 7.5, -2.0, 4.5, -8.5, 5.5),
            doubleArrayOf(2.2, 2.2, 3.4, -1.5, 0.8, -1.0)
        ),
        AssetWeightSpec(
            "Sugar (USc/lb)", "Sugar", "Commodity (Softs)", "%", 1.5, 30.0,
            doubleArrayOf(2.4, 3.2, 0.8, -0.8, 5.8, -1.8, 1.6, -1.0, 0.0),
            doubleArrayOf(1.0, 2.5, 8.5, -1.0, 6.5, -9.5, 5.5),
            doubleArrayOf(2.6, 2.0, 4.2, -1.3, 0.8, -1.0)
        ),
        AssetWeightSpec(
            "DXY", "US Dollar Index (DXY)", "FX", "%", 0.0, 8.0,
            doubleArrayOf(-1.2, 0.8, -0.4, 0.3, 0.2, 2.0, 0.4, 2.8, 0.9),
            doubleArrayOf(-1.5, 1.8, -2.8, 2.8, 1.8, 4.5, -3.0),
            doubleArrayOf(0.5, -1.2, 0.2, 1.5, -0.5, 2.2)
        ),
        AssetWeightSpec(
            "EUR/USD", "EUR/USD", "FX", "%", 0.0, 9.0,
            doubleArrayOf(1.4, -0.5, 0.4, -0.3, -0.3, -2.0, -0.2, -3.5, 0.0),
            doubleArrayOf(1.8, -1.5, 3.0, -3.2, -2.2, -4.5, 3.0),
            doubleArrayOf(0.0, 1.4, -0.2, -1.8, 0.5, -2.5)
        ),
        AssetWeightSpec(
            "USD/JPY", "USD/JPY", "FX", "%", 0.0, 10.5,
            doubleArrayOf(-0.6, 1.5, 0.0, -0.4, 0.8, 3.5, 1.0, 0.0, 3.2),
            doubleArrayOf(1.0, 4.0, 1.5, 4.5, 2.0, -5.5, -2.5),
            doubleArrayOf(1.2, -0.6, 0.6, 2.8, 0.0, 2.5)
        ),
        AssetWeightSpec(
            "USD/SGD", "USD/SGD", "FX", "%", -0.3, 5.0,
            doubleArrayOf(-0.7, 0.2, -0.2, 0.2, 0.1, 1.2, -0.2, 1.2, 0.4),
            doubleArrayOf(-1.0, 0.5, -1.8, 1.8, 1.0, 2.8, -1.8),
            doubleArrayOf(-0.2, -0.7, 0.1, 1.0, -0.2, 1.2)
        ),
        AssetWeightSpec(
            "US 2Y Yield (pct)", "US 2Y Yield (bps)", "Sovereign Yield", "bps", 0.0, 115.0,
            doubleArrayOf(-10.0, 22.0, 5.0, -6.0, 35.0, 48.0, 14.0, 38.0, 18.0),
            doubleArrayOf(-12.0, 42.0, 22.0, 62.0, 35.0, -78.0, -45.0),
            doubleArrayOf(18.0, -12.0, 25.0, 38.0, 4.0, 22.0)
        ),
        AssetWeightSpec(
            "US 10Y Yield (pct)", "US 10Y Yield (bps)", "Sovereign Yield", "bps", 0.0, 95.0,
            doubleArrayOf(-4.0, 15.0, 8.0, -5.0, 25.0, 58.0, 10.0, 12.0, 5.0),
            doubleArrayOf(-10.0, 38.0, 20.0, 45.0, 32.0, -55.0, -32.0),
            doubleArrayOf(12.0, -5.0, 18.0, 32.0, 8.0, 10.0)
        ),
        AssetWeightSpec(
            "US 30Y Yield (pct)", "US 30Y Yield (bps)", "Sovereign Yield", "bps", 0.0, 85.0,
            doubleArrayOf(-2.0, 12.0, 11.0, -4.0, 22.0, 52.0, 8.0, 8.0, 3.0),
            doubleArrayOf(-8.0, 30.0, 18.0, 36.0, 30.0, -45.0, -24.0),
            doubleArrayOf(10.0, -3.0, 16.0, 26.0, 11.0, 6.0)
        )
    )

    val PRESETS: Map<String, MacroRegimeInputs> = linkedMapOf(
        "Consensus (2027)" to MacroRegimeInputs(4.8, 2.5, 0.20, -0.15, -0.75, -0.15, 0.35, 0.50, 0.25),
        "AI CapEx Boom" to MacroRegimeInputs(6.5, 3.4, 0.50, -0.60, 0.30, 0.60, 1.00, 0.50, 0.25),
        "Goldilocks" to MacroRegimeInputs(6.0, 2.8, -0.50, -0.20, -1.20, -0.50, 0.50, -0.25, -0.25),
        "Growth Norm" to MacroRegimeInputs(4.5, 3.5, -0.50, -0.30, -0.40, 0.90, 0.70, 0.75, 0.75),
        "Reflation" to MacroRegimeInputs(9.5, 3.0, 1.50, -0.40, 1.50, -0.40, 0.50, -0.50, -0.25),
        "Hawkish" to MacroRegimeInputs(-1.0, 1.8, -1.50, -0.10, 1.80, 1.60, 0.00, 1.25, 1.75),
        "Stagflation" to MacroRegimeInputs(3.5, -0.5, 0.50, 0.20, 2.40, 0.70, -0.70, 0.50, 0.50),
        "Recession" to MacroRegimeInputs(4.5, -2.2, 3.50, 1.00, -2.20, -0.70, -1.00, -0.75, -1.25),
        "QE Rescue" to MacroRegimeInputs(16.0, 0.5, 6.00, 0.30, -1.00, -1.20, -0.20, -1.25, -1.50),
        "Neutral" to MacroRegimeInputs(5.5, 2.2, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00)
    )

    private fun modDuration(yieldPct: Double, maturityYrs: Double): Double {
        val y = (yieldPct / 100.0).coerceIn(0.005, 0.15)
        return (1.0 - (1.0 + y).pow(-maturityYrs)) / y
    }

    /**
     * Stage-1 Zero-Training Strictly Causal Macro Forecaster (Taylor Rule + Yield Curve).
     */
    fun forecastTaylorCurveMacro(
        env: EnvStateInputs,
        trailing: MacroRegimeInputs
    ): MacroRegimeInputs {
        val fedFunds = env.y10yLevel - env.curve10yFf
        val taylorFf = 1.0 + env.cpiLevel + 0.5 * (env.cpiLevel - 2.0) - 0.5 * (env.unrate - 4.5)
        val policyGap = (taylorFf - fedFunds).coerceIn(-4.0, 5.0)

        val gYHat = (2.2 + 0.65 * (env.curve10y2y - 0.6) - 0.35 * (env.rRealLevel - 1.25) + 0.15 * (trailing.gY - 2.2))
            .coerceIn(-2.5, 4.5)
        val gMHat = (5.5 + 0.25 * (trailing.gM - 5.5) - 0.85 * policyGap).coerceIn(-3.0, 14.0)
        val dFiscalHat = -0.25 * (env.fiscalDefLevel - 4.0) + 0.80 * max(0.0, -env.curve10y2y)
        val dTradeHat = -0.15 * (gYHat - 2.2)

        val excessMTrail = trailing.gM - trailing.gY
        val dPiHat = (-0.40 * (env.cpiLevel - 2.2) + 0.08 * (excessMTrail - 3.0)).coerceIn(-3.5, 3.0)
        val dRRealHat = (0.22 * policyGap - 0.25 * (env.rRealLevel - 1.25)).coerceIn(-1.5, 2.0)
        val dCapexHat = 0.20 * (gYHat - 2.2) + 0.10 * trailing.dCapexGdp
        val dUsEcbHat = 0.25 * policyGap - 0.20 * (env.usEcbCarry - 0.5)
        val dUsBojHat = 0.28 * policyGap - 0.15 * (env.usBojCarry - 1.5)

        return MacroRegimeInputs(
            gM = round3(gMHat),
            gY = round3(gYHat),
            dFiscalGdp = round3(dFiscalHat),
            dTradeGdp = round3(dTradeHat),
            dPiCpi = round3(dPiHat),
            dRReal = round3(dRRealHat),
            dCapexGdp = round3(dCapexHat),
            dUsEcbRate = round3(dUsEcbHat),
            dUsBojRate = round3(dUsBojHat)
        )
    }

    fun infer(
        inputs: MacroRegimeInputs,
        envState: EnvStateInputs = EnvStateInputs.NEUTRAL,
        useEnvState: Boolean = true
    ): MacroRegimeInferenceResult {
        val xRaw = inputs.toDoubleArray()
        val effEnv = if (useEnvState) envState else EnvStateInputs.NEUTRAL

        // Orthogonal FiLM Environment-State Telemetry
        val durTltGain = if (useEnvState) {
            (modDuration(effEnv.y10yLevel, 22.0) / modDuration(3.25, 22.0)).coerceIn(0.72, 1.30)
        } else {
            1.0
        }
        val durAggGain = if (useEnvState) {
            (modDuration(effEnv.y10yLevel, 7.0) / modDuration(3.25, 7.0)).coerceIn(0.80, 1.22)
        } else {
            1.0
        }

        val fiscalDom = if (useEnvState) {
            val defExc = tanh(max(0.0, effEnv.fiscalDefLevel - 4.5) / 4.0)
            val debtExc = tanh(max(0.0, effEnv.debtToGdp - 95.0) / 30.0)
            (0.70 * defExc + 0.50 * debtExc).coerceIn(0.0, 1.2)
        } else {
            0.0
        }

        val riskDiscount = if (useEnvState) {
            val volStress = tanh((effEnv.vol21dSpx - 16.0) / 12.0)
            val creditCheap = tanh(-effEnv.z252HygTlt / 1.8)
            val oasCheap = tanh((effEnv.hyOas - 4.2) / 2.2)
            (0.45 * creditCheap + 0.35 * volStress + 0.35 * oasCheap).coerceIn(-1.0, 1.3)
        } else {
            0.0
        }

        val laborSlack = if (useEnvState) tanh((effEnv.unrate - 4.50) / 2.0) else 0.0
        val rRealGap = if (useEnvState) tanh((effEnv.rRealLevel - 1.25) / 1.50) else 0.0

        // v4 Block B: Expanded Macro Financial & Trade State signals
        val moveStress = if (useEnvState) tanh((effEnv.moveLevel - 85.0) / 40.0) else 0.0
        val vrpSig = if (useEnvState) tanh((effEnv.vrpSpx - 4.0) / 8.0) else 0.0
        val vixPanic = if (useEnvState) max(0.0, tanh((effEnv.vixTermRatio - 1.00) / 0.12)) else 0.0
        val vrpPanic = 0.5 * vrpSig + 0.5 * vixPanic
        val eqPremV4 = 1.8 * vrpSig + 3.5 * vixPanic
        val beiHi = if (useEnvState) max(0.0, tanh((effEnv.breakeven10y - 2.4) / 0.8)) else 0.0
        val tradePulse = if (useEnvState) {
            tanh(
                0.45 * (effEnv.freightRelMom / 8.0) +
                    0.35 * (effEnv.globalEmRelMom / 10.0) +
                    0.20 * ((effEnv.usTradeYoy - 4.0) / 14.0)
            )
        } else {
            0.0
        }

        // v4 Block C & D: Physical Commodity Storage, Curve & Spread signals
        val curveWtiSig = if (useEnvState) tanh(effEnv.rollWti / 0.12) else 0.0
        val invTightCrude = if (useEnvState) -tanh(effEnv.invDevCrude / 8.0) else 0.0
        val expSigCrude = if (useEnvState) tanh(effEnv.eiaCrudeNetExpChg / 1.2) else 0.0
        val zCrack = if (useEnvState) tanh(effEnv.z252Crack321 / 1.5) else 0.0
        val zRbHo = if (useEnvState) tanh(effEnv.z252RbobHo / 1.5) else 0.0
        val zBw = if (useEnvState) tanh(effEnv.z252BrentWti / 1.5) else 0.0
        val zCrush = if (useEnvState) tanh(effEnv.z252SoyCrush / 1.5) else 0.0
        val zOm = if (useEnvState) tanh(effEnv.z252OilMeal / 1.5) else 0.0
        val zSc = if (useEnvState) tanh(effEnv.z252SoyCorn / 1.5) else 0.0
        val bioSig = 0.5 * invTightCrude + 0.5 * curveWtiSig

        val avgEnergyInvDev = (effEnv.invDevCrude + effEnv.invDevGasoline + effEnv.invDevDistillate + effEnv.invDevNatgas) / 4.0
        val avgAgriStuDev = (
            effEnv.stuDevCorn + effEnv.stuDevWheat + effEnv.stuDevSoybeans +
                effEnv.stuDevSoyoil + effEnv.stuDevSoymeal + effEnv.stuDevCoffee + effEnv.stuDevSugar
            ) / 7.0
        val avgCommRoll = (
            effEnv.rollWti + effEnv.rollBrent + effEnv.rollNatgas + effEnv.rollRbob +
                effEnv.rollCorn + effEnv.rollWheat + effEnv.rollSoybeans + effEnv.rollSugar
            ) / 8.0 * 100.0

        // Layer 0: Textbook standardization + smooth economic saturation
        val xTilde = DoubleArray(9) { i ->
            val z = (xRaw[i] - MU_0[i]) / SIGMA_0[i]
            SATURATION_LIMIT * tanh(z / SATURATION_LIMIT)
        }

        // Layer 1: 6 Orthogonal Structural Economic Channel Neurons (tanh)
        val h = DoubleArray(6) { c ->
            var dot = 0.0
            for (i in 0 until 9) dot += W_CHAN[c][i] * xTilde[i]
            tanh(dot)
        }

        // Layer 2: 7-Regime Softmax Attention Gating Network
        val logits = DoubleArray(7) { k ->
            var s = B_GATE[k]
            for (c in 0 until 6) s += W_GATE_H[k][c] * h[c]
            for (i in 0 until 9) s += W_GATE_X[k][i] * xTilde[i]
            s / TEMPERATURE
        }
        val maxLogit = logits.maxOrNull() ?: 0.0
        val exps = DoubleArray(7) { k -> exp(logits[k] - maxLogit) }
        val sumExp = exps.sum()
        val probs = DoubleArray(7) { k -> exps[k] / sumExp }

        var entropy = 0.0
        for (p in probs) {
            val pc = max(p, 1e-12)
            entropy -= pc * ln(pc)
        }
        val confidence = 1.0 - entropy / ln(7.0)

        val order = (0 until 7).sortedByDescending { probs[it] }
        val topIdx = order[0]
        val secIdx = order[1]

        var volMult = 0.0
        for (k in 0 until 7) volMult += probs[k] * REGIME_VOL_MULT[k]

        val rateCols = intArrayOf(4, 5, 7, 8)
        val nonRateCols = intArrayOf(0, 1, 2, 3, 6)

        // Layer 3: Orthogonal FiLM-Modulated Mixture-of-Experts + Direct Structural Skip + Dynamic Carry
        val assetForecasts = ASSETS.map { a ->
            val gammaRate = when (a.name) {
                "US 20+Y Treasury (TLT)" -> durTltGain
                "US Agg Bond (AGG)" -> durAggGain
                else -> 1.0
            }
            var gammaMacro = 1.0
            when (a.name) {
                "Gold (USD/oz)" -> gammaMacro *= (1.0 + 0.25 * fiscalDom)
                "Silver (USD/oz)" -> gammaMacro *= (1.0 + 0.20 * fiscalDom)
                "US 30Y Yield (pct)" -> gammaMacro *= (1.0 + 0.15 * fiscalDom)
                "US 10Y Yield (pct)" -> gammaMacro *= (1.0 - 0.12 * laborSlack)
                "US 2Y Yield (pct)" -> gammaMacro *= (1.0 - 0.15 * laborSlack)
            }

            var envCarry = a.valRiskW * riskDiscount + a.realCompW * rRealGap + a.laborSlackW * laborSlack
            when (a.name) {
                "Gold (USD/oz)" -> envCarry += 6.5 * fiscalDom
                "Silver (USD/oz)" -> envCarry += 7.5 * fiscalDom
                "US 20+Y Treasury (TLT)" -> envCarry -= 2.0 * fiscalDom
                "US 30Y Yield (pct)" -> envCarry += 12.0 * fiscalDom
            }

            if (useEnvState) {
                // Block B: Expanded Macro States
                when (a.name) {
                    "US 20+Y Treasury (TLT)" -> envCarry += 2.5 * moveStress - 1.5 * vixPanic - 2.0 * beiHi
                    "US Agg Bond (AGG)" -> envCarry += 1.0 * moveStress
                    "US 10Y Yield (pct)" -> envCarry += -18.0 * moveStress + 12.0 * beiHi
                    "US 30Y Yield (pct)" -> envCarry += -14.0 * moveStress
                    "Gold (USD/oz)" -> envCarry += 1.5 * max(0.0, moveStress) + 1.5 * beiHi
                    "Silver (USD/oz)" -> envCarry += 1.5 * beiHi
                    "S&P 500", "Dow Jones", "Nasdaq Composite", "FTSE 100" -> envCarry += eqPremV4
                    "DAX", "Nikkei 225" -> envCarry += eqPremV4 + 1.8 * tradePulse
                    "Hang Seng" -> envCarry += 0.75 * eqPremV4
                    "CSI 300", "STI" -> envCarry += 0.75 * eqPremV4 + 1.8 * tradePulse
                    "US High Yield (HYG)" -> envCarry += 2.0 * vixPanic
                    "Copper (USD/lb)" -> envCarry += 2.2 * tradePulse
                    "DXY" -> envCarry += -1.0 * tradePulse
                }

                // Blocks C, D1, D2: Futures Curve Expectations, Cobweb Storage + Stockout FiLM, Physical Spreads
                when (a.name) {
                    "WTI Crude (USD/bbl)" -> {
                        val tight = invTightCrude
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += 1.5 * beiHi + 2.2 * tradePulse - 5.5 * curveWtiSig - 4.5 * tight + 2.0 * expSigCrude + 1.5 * zCrack + 2.2 * zBw
                    }
                    "Brent Crude (USD/bbl)" -> {
                        val tight = invTightCrude
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += 1.5 * beiHi + 2.2 * tradePulse - 5.5 * tanh(effEnv.rollBrent / 0.12) - 3.8 * tight + 1.0 * expSigCrude - 1.5 * zBw
                    }
                    "RBOB Gasoline (USD/gal)" -> {
                        val tight = -tanh(effEnv.invDevGasoline / 5.0)
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += -5.0 * tanh(effEnv.rollRbob / 0.12) - 4.5 * tight - 3.0 * zCrack - 2.8 * zRbHo
                    }
                    "Heating Oil (USD/gal)" -> {
                        val tight = -tanh(effEnv.invDevDistillate / 9.0)
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += 2.2 * tradePulse - 5.0 * tanh(effEnv.rollUlsdProxy / 0.12) - 4.8 * tight - 3.0 * zCrack + 2.8 * zRbHo
                    }
                    "Natural Gas (USD/MMBtu)" -> {
                        val tight = -tanh(effEnv.invDevNatgas / 12.0)
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += -7.0 * tanh(effEnv.rollNatgas / 0.12) - 8.0 * tight
                    }
                    "Corn (USc/bu)" -> {
                        val tight = -tanh(effEnv.stuDevCorn / 3.5)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -5.0 * tanh(effEnv.rollCorn / 0.12) - 4.5 * tight + 3.5 * zSc + 1.5 * bioSig
                    }
                    "Wheat (USc/bu)" -> {
                        val tight = -tanh(effEnv.stuDevWheat / 4.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -5.0 * tanh(effEnv.rollWheat / 0.12) - 4.5 * tight
                    }
                    "Soybeans (USc/bu)" -> {
                        val tight = -tanh(effEnv.stuDevSoybeans / 4.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -5.0 * tanh(effEnv.rollSoybeans / 0.12) - 4.5 * tight + 2.5 * zCrush - 3.5 * zSc
                    }
                    "Soybean Oil (USc/lb)" -> {
                        val tight = -tanh(effEnv.stuDevSoyoil / 2.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += 1.5 * beiHi - 3.5 * tanh(effEnv.rollSoybeans / 0.12) - 4.2 * tight - 1.5 * zCrush - 3.2 * zOm - 1.8 * zSc + 2.0 * bioSig
                    }
                    "Soybean Meal (USD/st)" -> {
                        val tight = -tanh(effEnv.stuDevSoymeal / 1.5)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -3.5 * tanh(effEnv.rollSoybeans / 0.12) - 4.2 * tight - 1.5 * zCrush + 3.2 * zOm - 1.8 * zSc
                    }
                    "Coffee (USc/lb)" -> {
                        val tight = -tanh(effEnv.stuDevCoffee / 4.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -4.0 * tanh(effEnv.rollDba / 0.12) - 4.5 * tight
                    }
                    "Sugar (USc/lb)" -> {
                        val tight = -tanh(effEnv.stuDevSugar / 4.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -5.0 * tanh(effEnv.rollSugar / 0.12) - 4.5 * tight + 1.8 * bioSig
                    }
                }
            }

            var directNonRate = 0.0
            for (i in nonRateCols) directNonRate += a.wDirect[i] * xTilde[i]
            var directRate = 0.0
            for (i in rateCols) directRate += a.wDirect[i] * xTilde[i]
            val compDirect = gammaMacro * (directNonRate + gammaRate * directRate)

            var compMoeRaw = 0.0
            for (k in 0 until 7) {
                var expertChan = 0.0
                for (c in 0 until 6) {
                    expertChan += REGIME_CHANNEL_AMP[k][c] * a.channelBeta[c] * h[c]
                }
                compMoeRaw += probs[k] * (a.regimeAlpha[k] + expertChan)
            }
            val compMoe = gammaMacro * compMoeRaw

            val eq = a.eqDrift
            val pred = eq + envCarry + compDirect + compMoe
            val vol = volMult * a.baseVol1y
            val stance = if (a.unit == "bps") {
                when {
                    pred >= 25.0 -> "Yields Up"
                    pred <= -25.0 -> "Yields Down"
                    else -> "Neutral"
                }
            } else {
                val zSig = pred / max(1.0, vol)
                when {
                    zSig >= 0.45 -> "Overweight"
                    zSig <= -0.35 -> "Underweight"
                    else -> "Neutral"
                }
            }

            RegimeAssetForecast(
                asset = a.name,
                shortName = a.shortName,
                assetClass = a.assetClass,
                unit = a.unit,
                expected1y = round2(pred),
                bandLow1y = round2(pred - 0.674 * vol),
                bandHigh1y = round2(pred + 0.674 * vol),
                equilibrium = round2(eq),
                envCarry = round2(envCarry),
                directStructural = round2(compDirect),
                regimeMoe = round2(compMoe),
                impliedVol1y = round2(vol),
                stance = stance
            )
        }

        val probItems = order.map { k ->
            RegimeProbabilityItem(
                key = REGIME_KEYS[k],
                displayName = REGIME_LABELS[k],
                probPct = round1(probs[k] * 100.0)
            )
        }

        val chanItems = (0 until 6).map { c ->
            ChannelActivationItem(
                key = CHANNEL_KEYS[c],
                displayName = CHANNEL_LABELS[c],
                value = round3(h[c])
            )
        }

        val primaryKey = REGIME_KEYS[topIdx]
        return MacroRegimeInferenceResult(
            inputs = inputs,
            envState = effEnv,
            useEnvState = useEnvState,
            filmTelemetry = FilmTelemetry(
                durTltGain = round3(durTltGain),
                fiscalDom = round3(fiscalDom),
                riskDiscount = round3(riskDiscount),
                laborSlack = round3(laborSlack),
                moveStress = round3(moveStress),
                vrpPanic = round3(vrpPanic),
                tradePulse = round3(tradePulse),
                avgEnergyInvDev = round2(avgEnergyInvDev),
                avgAgriStuDev = round2(avgAgriStuDev),
                avgCommRoll = round2(avgCommRoll)
            ),
            primaryRegime = REGIME_LABELS[topIdx],
            primaryProbPct = round1(probs[topIdx] * 100.0),
            secondaryRegime = REGIME_LABELS[secIdx],
            secondaryProbPct = round1(probs[secIdx] * 100.0),
            regimeConfidence = round3(confidence),
            narrative = REGIME_DESCRIPTIONS[primaryKey] ?: "",
            regimeProbabilities = probItems,
            channels = chanItems,
            assetForecasts = assetForecasts
        )
    }

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = round(v * 100.0) / 100.0
    private fun round3(v: Double): Double = round(v * 1000.0) / 1000.0
}
