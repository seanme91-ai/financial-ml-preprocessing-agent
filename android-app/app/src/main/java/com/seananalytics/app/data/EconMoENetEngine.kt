package com.seananalytics.app.data

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin 1:1 port of EconMoE-Net v5 (Zero-Training 7-Input, 86-State Multi-Asset Macro +
 * Global Sovereign Curve + Physical Commodity FiLM Network) from Agent 7 (macro_regime_network.py).
 *
 * Runs strictly on-device in <0.1ms with ZERO historically trained parameters:
 *   - 7 pure US expected 1Y macro inputs -> 6 structural channels -> 7 softmax regimes
 *   - Modulated by 86 observable environment states across Blocks A-E8:
 *       A: Bond Duration Convexity, Fiscal Dominance/FTPL, Credit/Vol Discount, Phillips Slack
 *       B: ^MOVE Bond Vol, Equity VRP & VIX Term Inversion, 10Y Breakeven, Global Freight/Trade
 *       C: Futures Curve Expectations Hypothesis (252d Roll Yield)
 *       D1/D2: EIA/USDA 12M Cobweb Storage + Stockout FiLM + Physical Spreads (Crack/Crush/Soy-Corn/Biofuel)
 *       E1: BIS REER PPP Mean Reversion + Dornbusch Overshooting Damping + Energy ToT
 *       E2: Domar Debt Sustainability Gate (r_eff - g_nom) + Term-Premium Saturation (US 10Y-3M & 30Y-10Y)
 *       E3: New Keynesian Convex AS / Okun's Law Output-Gap Gate on Stagflation_Shock
 *       E4: Causal 10Y-Detrended Buffett Indicator (SPX / Nominal GDP)
 *       E5: China Credit Impulse (BIS 2Q-lagged) + China 10Y-2Y Curve
 *       E6: Minsky / Bernanke-Gertler Financial Accelerator for Stage-1 Forecaster (Chicago Fed NFCI)
 *       E7: 15 Commodity 10Y Real Marginal Cost Floors + Producer-FX Pass-Through (BRL, CLP, AUD)
 *       E8: International 7-Country Sovereign Yield Curves (EA/UK/JP/SG/CN 10Y-2Y + 2Y Carry & Fwd Gaps)
 */
object EconMoENetEngine {

    private const val SATURATION_LIMIT = 2.5
    private const val TEMPERATURE = 0.70

    private val MU_0 = doubleArrayOf(5.5, 2.2, 0.0, 0.0, 0.0, 0.0, 0.0)
    private val SIGMA_0 = doubleArrayOf(4.0, 2.0, 2.0, 0.75, 1.5, 0.75, 0.60)

    val CHANNEL_KEYS = listOf(
        "Real_Growth_Activity",
        "Excess_Liquidity_Impulse",
        "Inflation_Pressure",
        "Policy_Tightening_Shock",
        "Fiscal_Stimulus_Impulse",
        "USD_Monetary_Carry"
    )

    val CHANNEL_LABELS = listOf(
        "Real Growth & CapEx",
        "Excess Liquidity (gM-gY)",
        "Inflation Pressure",
        "Policy Tightening",
        "Fiscal Impulse",
        "USD Monetary Carry"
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
        "Hawkish_Tightening" to "Central-bank inflation fight: spiking real rates, contracting M2, and rising inflation compress long-duration valuations across BOTH equities and bonds (positive stock-bond correlation); USD surges.",
        "Stagflation_Shock" to "Supply-side stagflation: inflation accelerates while real GDP and private CapEx contract. Traditional 60/40 portfolios face simultaneous earnings and duration drag; energy, agriculture, and real assets outperform.",
        "Deflationary_Recession" to "Risk-off deflationary bust: real GDP, CapEx, and inflation contract sharply while US imports collapse. Stock-bond correlation turns strongly negative: Treasuries (TLT/AGG), safe-haven USD, and JPY rally as risk assets plunge.",
        "QE_Policy_Rescue" to "Liquidity-driven policy rescue: aggressive M2 expansion, fiscal stimulus, and plunging real discount rates flood financial markets. Gold, silver, equities, HY credit, and Treasuries rally while USD weakens."
    )

    private val REGIME_VOL_MULT = doubleArrayOf(0.85, 0.95, 1.00, 1.25, 1.30, 1.45, 1.20)

    // Layer 1: 6 channels x 7 pure US macro inputs [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx]
    private val W_CHAN = arrayOf(
        doubleArrayOf( 0.05,  0.65,  0.00, -0.20,  0.00,  0.00,  0.45),
        doubleArrayOf( 0.70, -0.30,  0.15,  0.00, -0.05, -0.30,  0.00),
        doubleArrayOf( 0.15,  0.10,  0.10,  0.00,  0.85,  0.00,  0.05),
        doubleArrayOf(-0.30,  0.00,  0.00,  0.00,  0.30,  0.80,  0.00),
        doubleArrayOf( 0.15,  0.00,  0.85, -0.15,  0.00,  0.00,  0.00),
        doubleArrayOf(-0.30,  0.25, -0.10,  0.15,  0.15,  0.75,  0.10)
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
        doubleArrayOf( 0.15,  0.45, -0.10, -0.10, -0.60, -0.45,  0.45),
        doubleArrayOf(-0.15,  0.75, -0.15, -0.20, -0.35,  0.65,  0.55),
        doubleArrayOf( 0.55,  0.45,  0.35, -0.20,  0.60, -0.35,  0.40),
        doubleArrayOf(-0.60,  0.05, -0.25,  0.00,  0.50,  0.80,  0.05),
        doubleArrayOf(-0.20, -0.70,  0.00,  0.10,  0.80,  0.35, -0.55),
        doubleArrayOf(-0.10, -0.90,  0.30,  0.45, -0.70, -0.40, -0.65),
        doubleArrayOf( 0.85, -0.25,  0.75,  0.10, -0.30, -0.65, -0.15)
    )

    private val W_GATE_H: Array<DoubleArray>
    private val W_GATE_X: Array<DoubleArray>

    init {
        W_GATE_H = Array(7) { DoubleArray(6) }
        W_GATE_X = Array(7) { DoubleArray(7) }
        for (k in 0 until 7) {
            var normSq = 0.0
            for (v in RAW_W_GATE_H[k]) normSq += v * v
            for (v in RAW_W_GATE_X[k]) normSq += v * v
            val norm = sqrt(normSq)
            for (c in 0 until 6) W_GATE_H[k][c] = RAW_W_GATE_H[k][c] / norm
            for (i in 0 until 7) W_GATE_X[k][i] = RAW_W_GATE_X[k][i] / norm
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
            doubleArrayOf(2.0, 5.0, 0.0, -1.0, -2.0, -2.5, 2.5),
            doubleArrayOf(4.5, 5.5, 3.5, -5.5, -8.0, -13.0, 5.5),
            doubleArrayOf(3.5, 1.5, -1.0, -2.0, 0.0, 0.0),
            valRiskW = 4.5, realCompW = -1.5, laborSlackW = 2.0
        ),
        AssetWeightSpec(
            "Nasdaq Composite", "Nasdaq", "US Equity", "%", 9.0, 21.0,
            doubleArrayOf(3.2, 5.5, 0.0, -1.0, -2.5, -4.5, 3.0),
            doubleArrayOf(6.5, 5.5, 4.0, -8.0, -10.5, -13.5, 8.0),
            doubleArrayOf(4.0, 2.5, -1.5, -3.5, 0.0, 0.0),
            valRiskW = 6.0, realCompW = -2.2, laborSlackW = 2.5
        ),
        AssetWeightSpec(
            "Dow Jones", "Dow Jones", "US Equity", "%", 6.0, 15.0,
            doubleArrayOf(1.6, 4.8, 0.0, -1.0, -1.5, -1.5, 2.5),
            doubleArrayOf(3.5, 5.0, 4.0, -4.0, -6.5, -12.0, 4.5),
            doubleArrayOf(3.2, 1.2, -0.5, -1.5, 0.0, 0.0),
            valRiskW = 3.8, realCompW = -1.0, laborSlackW = 1.8
        ),
        AssetWeightSpec(
            "DAX", "DAX (Germany)", "Intl Equity", "%", 6.5, 19.0,
            doubleArrayOf(2.0, 5.0, 0.0, -1.2, -1.8, -2.6, 3.0),
            doubleArrayOf(4.5, 5.0, 5.0, -5.5, -8.5, -14.5, 5.5),
            doubleArrayOf(3.8, 1.5, -0.8, -2.0, 0.0, -0.8),
            valRiskW = 5.0, realCompW = -1.2, laborSlackW = 2.0
        ),
        AssetWeightSpec(
            "FTSE 100", "FTSE 100 (UK)", "Intl Equity", "%", 3.5, 15.0,
            doubleArrayOf(1.5, 4.0, 0.0, -0.8, 0.4, -1.7, 2.0),
            doubleArrayOf(3.0, 4.0, 4.5, -3.0, -3.5, -11.5, 4.0),
            doubleArrayOf(2.8, 1.2, 0.4, -1.2, 0.0, -0.4),
            valRiskW = 3.5, realCompW = -0.8, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "Nikkei 225", "Nikkei 225 (Japan)", "Intl Equity", "%", 5.0, 20.0,
            doubleArrayOf(1.8, 4.8, 0.0, -1.0, 0.2, 0.8, 2.8),
            doubleArrayOf(4.5, 7.0, 5.0, -2.5, -6.5, -14.5, 4.5),
            doubleArrayOf(3.5, 1.5, -0.3, -0.5, 0.0, 2.0),
            valRiskW = 4.5, realCompW = -0.5, laborSlackW = 1.8
        ),
        AssetWeightSpec(
            "Hang Seng", "Hang Seng (HK)", "Intl Equity", "%", 3.0, 22.0,
            doubleArrayOf(3.0, 4.0, 0.0, -1.0, -1.0, -5.2, 2.0),
            doubleArrayOf(4.5, 2.0, 6.0, -7.5, -8.5, -14.5, 7.0),
            doubleArrayOf(2.8, 2.5, -0.5, -3.5, 0.0, -1.8),
            valRiskW = 5.5, realCompW = -2.0, laborSlackW = 2.0
        ),
        AssetWeightSpec(
            "CSI 300", "CSI 300 (China)", "Intl Equity", "%", 4.0, 25.0,
            doubleArrayOf(2.8, 3.5, 0.0, -1.0, -0.5, -3.4, 1.8),
            doubleArrayOf(3.5, 2.5, 5.5, -5.5, -6.5, -11.5, 6.5),
            doubleArrayOf(2.2, 2.2, -0.4, -2.5, 0.0, -1.2),
            valRiskW = 4.5, realCompW = -1.2, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "STI", "STI (Singapore)", "Intl Equity", "%", 3.0, 16.0,
            doubleArrayOf(1.8, 4.5, 0.0, -1.2, -0.5, -2.1, 2.2),
            doubleArrayOf(3.5, 4.0, 4.8, -4.0, -6.0, -12.5, 5.0),
            doubleArrayOf(2.8, 1.5, -0.3, -1.5, 0.0, -0.6),
            valRiskW = 4.0, realCompW = -1.0, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "US 20+Y Treasury (TLT)", "US 20+Y Treasury (TLT)", "Fixed Income", "%", 0.0, 14.0,
            doubleArrayOf(0.0, -1.5, -0.8, 0.6, -2.5, -8.0, -1.0),
            doubleArrayOf(2.5, -5.5, -3.0, -6.0, -5.5, 7.5, 4.0),
            doubleArrayOf(-1.5, 0.5, -1.8, -4.0, -0.6, -0.5)
        ),
        AssetWeightSpec(
            "US Agg Bond (AGG)", "US Agg Bond (AGG)", "Fixed Income", "%", 0.0, 5.5,
            doubleArrayOf(0.0, -0.6, -0.3, 0.2, -1.0, -3.2, -0.4),
            doubleArrayOf(1.0, -2.2, -1.2, -2.5, -2.2, 2.8, 1.8),
            doubleArrayOf(-0.5, 0.2, -0.7, -1.6, -0.2, -0.2)
        ),
        AssetWeightSpec(
            "US High Yield (HYG)", "US High Yield (HYG)", "Fixed Income", "%", -0.5, 10.0,
            doubleArrayOf(1.2, 3.0, 0.0, -0.6, -0.8, -2.2, 1.5),
            doubleArrayOf(2.5, 2.0, 2.2, -3.5, -4.8, -8.5, 4.0),
            doubleArrayOf(2.2, 1.2, -0.4, -1.8, 0.0, 0.0),
            valRiskW = 4.2, realCompW = -0.8, laborSlackW = 1.2
        ),
        AssetWeightSpec(
            "Gold (USD/oz)", "Gold", "Commodity (Metals)", "%", 4.0, 15.0,
            doubleArrayOf(2.8, -0.5, 1.5, 0.2, 2.8, -5.6, -0.4),
            doubleArrayOf(1.5, -4.0, 4.5, -3.0, 5.5, 3.5, 7.5),
            doubleArrayOf(-0.5, 2.2, 2.2, -3.5, 1.2, -1.0)
        ),
        AssetWeightSpec(
            "Silver (USD/oz)", "Silver", "Commodity (Metals)", "%", 4.0, 26.0,
            doubleArrayOf(3.8, 2.0, 1.5, -0.4, 3.5, -6.7, 1.8),
            doubleArrayOf(2.5, -2.0, 8.5, -5.5, 4.0, -3.5, 10.0),
            doubleArrayOf(2.0, 3.0, 2.5, -4.2, 1.2, -1.0)
        ),
        AssetWeightSpec(
            "Copper (USD/lb)", "Copper", "Commodity (Metals)", "%", 2.5, 24.0,
            doubleArrayOf(3.0, 6.0, 1.0, -1.5, 3.8, -3.4, 4.5),
            doubleArrayOf(3.5, 4.5, 9.5, -3.5, 1.5, -15.5, 7.0),
            doubleArrayOf(5.0, 2.5, 2.5, -2.5, 1.0, -1.2),
            valRiskW = 5.0, realCompW = -1.0, laborSlackW = 1.5
        ),
        AssetWeightSpec(
            "WTI Crude (USD/bbl)", "WTI Crude Oil", "Commodity (Energy)", "%", 1.5, 32.0,
            doubleArrayOf(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8),
            doubleArrayOf(1.5, 5.5, 11.0, 1.5, 10.0, -18.0, 5.0),
            doubleArrayOf(4.8, 2.0, 5.5, -1.2, 1.0, -0.5),
            valRiskW = 5.5, realCompW = -0.5, laborSlackW = 1.0
        ),
        AssetWeightSpec(
            "Brent Crude (USD/bbl)", "Brent Crude", "Commodity (Energy)", "%", 1.8, 31.0,
            doubleArrayOf(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8),
            doubleArrayOf(1.5, 5.5, 11.5, 1.5, 10.5, -18.0, 5.5),
            doubleArrayOf(4.8, 2.0, 5.6, -1.2, 1.0, -0.8)
        ),
        AssetWeightSpec(
            "RBOB Gasoline (USD/gal)", "RBOB Gasoline", "Commodity (Energy)", "%", 1.8, 33.0,
            doubleArrayOf(2.4, 6.8, 1.0, -1.2, 7.0, -1.5, 3.2),
            doubleArrayOf(2.0, 6.0, 11.0, 1.0, 8.5, -17.5, 5.0),
            doubleArrayOf(5.0, 2.0, 5.2, -1.2, 1.0, -0.5)
        ),
        AssetWeightSpec(
            "Heating Oil (USD/gal)", "Heating Oil (ULSD)", "Commodity (Energy)", "%", 1.8, 32.0,
            doubleArrayOf(2.4, 6.5, 1.0, -1.4, 7.2, -1.5, 4.0),
            doubleArrayOf(1.5, 6.0, 11.5, 1.5, 9.5, -17.5, 5.0),
            doubleArrayOf(5.0, 1.8, 5.4, -1.2, 1.0, -0.6)
        ),
        AssetWeightSpec(
            "Natural Gas (USD/MMBtu)", "Natural Gas", "Commodity (Energy)", "%", 0.0, 45.0,
            doubleArrayOf(1.0, 2.5, 0.5, -0.4, 4.5, -0.8, 1.8),
            doubleArrayOf(0.0, 2.0, 6.5, 0.0, 7.5, -9.0, 2.5),
            doubleArrayOf(1.8, 0.8, 3.2, -0.6, 0.5, -0.2)
        ),
        AssetWeightSpec(
            "Corn (USc/bu)", "Corn (Agri)", "Commodity (Agri)", "%", 1.5, 25.0,
            doubleArrayOf(2.2, 2.0, 0.8, -0.4, 5.5, -1.8, 1.2),
            doubleArrayOf(0.5, 1.5, 7.5, -0.5, 7.5, -8.0, 4.5),
            doubleArrayOf(1.5, 1.8, 4.0, -1.2, 0.8, -0.5)
        ),
        AssetWeightSpec(
            "Wheat (USc/bu)", "Wheat", "Commodity (Agri)", "%", 1.5, 28.0,
            doubleArrayOf(2.0, 1.5, 0.8, -0.5, 5.8, -1.5, 0.8),
            doubleArrayOf(0.0, 1.0, 7.5, -0.5, 8.0, -7.5, 4.5),
            doubleArrayOf(1.2, 1.8, 4.2, -1.0, 0.8, -0.8)
        ),
        AssetWeightSpec(
            "Soybeans (USc/bu)", "Soybeans", "Commodity (Agri)", "%", 1.8, 24.0,
            doubleArrayOf(2.2, 3.2, 0.8, -0.8, 5.2, -1.8, 1.8),
            doubleArrayOf(1.0, 2.5, 8.0, -1.0, 6.5, -9.5, 5.0),
            doubleArrayOf(2.5, 1.8, 3.8, -1.2, 0.8, -0.9)
        ),
        AssetWeightSpec(
            "Soybean Oil (USc/lb)", "Soybean Oil", "Commodity (Agri)", "%", 1.8, 28.0,
            doubleArrayOf(2.4, 4.0, 0.8, -0.9, 6.2, -1.8, 2.4),
            doubleArrayOf(1.0, 3.5, 9.5, -0.5, 8.0, -12.0, 5.5),
            doubleArrayOf(3.2, 2.0, 4.6, -1.2, 0.8, -0.8)
        ),
        AssetWeightSpec(
            "Soybean Meal (USD/st)", "Soybean Meal", "Commodity (Agri)", "%", 1.8, 27.0,
            doubleArrayOf(2.0, 2.6, 0.7, -0.7, 4.5, -1.6, 1.4),
            doubleArrayOf(1.0, 2.0, 7.0, -1.0, 5.5, -8.5, 4.5),
            doubleArrayOf(2.0, 1.6, 3.2, -1.1, 0.7, -0.8)
        ),
        AssetWeightSpec(
            "Coffee (USc/lb)", "Coffee", "Commodity (Softs)", "%", 1.5, 31.0,
            doubleArrayOf(2.6, 2.8, 0.8, -0.8, 4.8, -2.4, 1.2),
            doubleArrayOf(1.5, 2.0, 7.5, -2.0, 4.5, -8.5, 5.5),
            doubleArrayOf(2.2, 2.2, 3.4, -1.5, 0.8, -1.0)
        ),
        AssetWeightSpec(
            "Sugar (USc/lb)", "Sugar", "Commodity (Softs)", "%", 1.5, 30.0,
            doubleArrayOf(2.4, 3.2, 0.8, -0.8, 5.8, -2.2, 1.6),
            doubleArrayOf(1.0, 2.5, 8.5, -1.0, 6.5, -9.5, 5.5),
            doubleArrayOf(2.6, 2.0, 4.2, -1.3, 0.8, -1.0)
        ),
        AssetWeightSpec(
            "DXY", "US Dollar Index (DXY)", "FX", "%", 0.0, 8.0,
            doubleArrayOf(-1.6, 1.1, -0.4, 0.3, 0.8, 3.4, 0.4),
            doubleArrayOf(-1.5, 1.8, -2.8, 2.8, 1.8, 4.5, -3.0),
            doubleArrayOf(0.5, -1.2, 0.2, 1.5, -0.5, 2.2)
        ),
        AssetWeightSpec(
            "EUR/USD", "EUR/USD", "FX", "%", 0.0, 9.0,
            doubleArrayOf(1.8, -0.8, 0.4, -0.3, -0.9, -3.5, -0.2),
            doubleArrayOf(1.8, -1.5, 3.0, -3.2, -2.2, -4.5, 3.0),
            doubleArrayOf(0.0, 1.4, -0.2, -1.8, 0.5, -2.5)
        ),
        AssetWeightSpec(
            "USD/JPY", "USD/JPY", "FX", "%", 0.0, 10.5,
            doubleArrayOf(-1.0, 1.8, 0.0, -0.4, 1.4, 5.0, 1.0),
            doubleArrayOf(1.0, 4.0, 1.5, 4.5, 2.0, -5.5, -2.5),
            doubleArrayOf(1.2, -0.6, 0.6, 2.8, 0.0, 2.5)
        ),
        AssetWeightSpec(
            "USD/SGD", "USD/SGD", "FX", "%", -0.3, 5.0,
            doubleArrayOf(-0.9, 0.3, -0.2, 0.2, 0.4, 1.8, -0.2),
            doubleArrayOf(-1.0, 0.5, -1.8, 1.8, 1.0, 2.8, -1.8),
            doubleArrayOf(-0.2, -0.7, 0.1, 1.0, -0.2, 1.2)
        ),
        AssetWeightSpec(
            "US 2Y Yield (pct)", "US 2Y Yield (bps)", "Sovereign Yield", "bps", 0.0, 115.0,
            doubleArrayOf(-16.0, 28.0, 5.0, -6.0, 50.0, 62.0, 14.0),
            doubleArrayOf(-12.0, 42.0, 22.0, 62.0, 35.0, -78.0, -45.0),
            doubleArrayOf(18.0, -12.0, 25.0, 38.0, 4.0, 22.0)
        ),
        AssetWeightSpec(
            "US 10Y Yield (pct)", "US 10Y Yield (bps)", "Sovereign Yield", "bps", 0.0, 95.0,
            doubleArrayOf(-5.0, 16.0, 8.0, -5.0, 30.0, 64.0, 10.0),
            doubleArrayOf(-10.0, 38.0, 20.0, 45.0, 32.0, -55.0, -32.0),
            doubleArrayOf(12.0, -5.0, 18.0, 32.0, 8.0, 10.0)
        ),
        AssetWeightSpec(
            "US 30Y Yield (pct)", "US 30Y Yield (bps)", "Sovereign Yield", "bps", 0.0, 85.0,
            doubleArrayOf(-2.0, 12.0, 11.0, -4.0, 25.0, 56.0, 8.0),
            doubleArrayOf(-8.0, 30.0, 18.0, 36.0, 30.0, -45.0, -24.0),
            doubleArrayOf(10.0, -3.0, 16.0, 26.0, 11.0, 6.0)
        )
    )

    val PRESETS: Map<String, MacroRegimeInputs> = linkedMapOf(
        "Consensus (2027)" to MacroRegimeInputs(4.8, 2.5, 0.20, -0.15, -0.75, -0.15, 0.35),
        "AI CapEx Boom" to MacroRegimeInputs(6.5, 3.4, 0.50, -0.60, 0.30, 0.60, 1.00),
        "Goldilocks" to MacroRegimeInputs(6.0, 2.8, -0.50, -0.20, -1.20, -0.50, 0.50),
        "Growth Norm" to MacroRegimeInputs(4.5, 3.5, -0.50, -0.30, -0.40, 0.90, 0.70),
        "Reflation" to MacroRegimeInputs(9.5, 3.0, 1.50, -0.40, 1.50, -0.40, 0.50),
        "Hawkish" to MacroRegimeInputs(-1.0, 1.8, -1.50, -0.10, 1.80, 1.60, 0.00),
        "Stagflation" to MacroRegimeInputs(3.5, -0.5, 0.50, 0.20, 2.40, 0.70, -0.70),
        "Recession" to MacroRegimeInputs(4.5, -2.2, 3.50, 1.00, -2.20, -0.70, -1.00),
        "QE Rescue" to MacroRegimeInputs(16.0, 0.5, 6.00, 0.30, -1.00, -1.20, -0.20),
        "Neutral" to MacroRegimeInputs(5.5, 2.2, 0.00, 0.00, 0.00, 0.00, 0.00)
    )

    private fun modDuration(yieldPct: Double, maturityYrs: Double): Double {
        val y = (yieldPct / 100.0).coerceIn(0.005, 0.15)
        return (1.0 - (1.0 + y).pow(-maturityYrs)) / y
    }

    private fun sigmoid(x: Double): Double = 1.0 / (1.0 + exp(-x.coerceIn(-30.0, 30.0)))

    /**
     * Stage-1 Zero-Training Strictly Causal 7-Input US Macro Forecaster (v5 Financial Accelerator):
     * Taylor Rule + Estrella-Mishkin (10Y-3M & 10Y-2Y) + Minsky/Bernanke-Gertler NFCI Gate.
     */
    fun forecastTaylorCurveMacro(
        env: EnvStateInputs,
        trailing: MacroRegimeInputs
    ): MacroRegimeInputs {
        val fedFunds = env.y10yLevel - env.curve10yFf
        val taylorFf = 1.0 + env.cpiLevel + 0.5 * (env.cpiLevel - 2.0) - 0.5 * (env.unrate - 4.5)
        val policyGap = (taylorFf - fedFunds).coerceIn(-4.0, 5.0)

        val curveEm = 0.55 * (env.curve10y3m - 1.00) + 0.45 * (env.curve10y2y - 0.60)
        val finTight = sigmoid((0.55 * env.nfciCredit + 0.45 * env.nfciLevel + 0.15) / 0.35)
        val curvePos = max(0.0, curveEm)
        val curveNeg = min(0.0, curveEm) * (0.35 + 0.65 * finTight)
        val nfciDrag = max(0.0, tanh((env.nfciLevel + 0.10) / 0.70))

        val gYHat = (2.2 + 0.60 * (curvePos + curveNeg) - 0.90 * nfciDrag - 0.30 * (env.rRealLevel - 1.25) + 0.15 * (trailing.gY - 2.2))
            .coerceIn(-2.8, 4.5)
        val gMHat = (5.5 + 0.25 * (trailing.gM - 5.5) - 0.80 * policyGap + 1.50 * nfciDrag).coerceIn(-3.0, 14.0)
        val dFiscalHat = -0.25 * (env.fiscalDefLevel - 4.0) + 0.80 * max(0.0, -curveNeg) + 1.00 * nfciDrag
        val dTradeHat = -0.15 * (gYHat - 2.2)

        val excessMTrail = trailing.gM - trailing.gY
        val dPiHat = (-0.40 * (env.cpiLevel - 2.2) + 0.08 * (excessMTrail - 3.0) - 0.40 * nfciDrag).coerceIn(-3.5, 3.0)
        val dRRealHat = (0.22 * policyGap - 0.25 * (env.rRealLevel - 1.25) - 0.45 * nfciDrag).coerceIn(-1.6, 2.0)
        val dCapexHat = 0.22 * (gYHat - 2.2) - 0.20 * nfciDrag + 0.10 * trailing.dCapexGdp

        return MacroRegimeInputs(
            gM = round3(gMHat),
            gY = round3(gYHat),
            dFiscalGdp = round3(dFiscalHat),
            dTradeGdp = round3(dTradeHat),
            dPiCpi = round3(dPiHat),
            dRReal = round3(dRRealHat),
            dCapexGdp = round3(dCapexHat)
        )
    }

    private fun realCostCarry(zReal: Double, isMonetary: Boolean): Double {
        val upAmp = if (isMonetary) 2.0 else 4.2
        val dnAmp = if (isMonetary) 1.2 else 2.2
        val floorUp = upAmp * max(0.0, tanh((-zReal - 0.5) / 1.1))
        val capDn = -dnAmp * max(0.0, tanh((zReal - 1.2) / 1.2))
        return floorUp + capDn
    }

    fun infer(
        inputs: MacroRegimeInputs,
        envState: EnvStateInputs = EnvStateInputs.NEUTRAL,
        useEnvState: Boolean = true
    ): MacroRegimeInferenceResult {
        val xRaw = inputs.toDoubleArray()
        val effEnv = if (useEnvState) envState else EnvStateInputs.NEUTRAL

        // --- Block A: Core Macro FiLM ---
        val durTltGain = if (useEnvState) {
            (modDuration(effEnv.y10yLevel, 22.0) / modDuration(3.25, 22.0)).coerceIn(0.72, 1.30)
        } else 1.0
        val durAggGain = if (useEnvState) {
            (modDuration(effEnv.y10yLevel, 7.0) / modDuration(3.25, 7.0)).coerceIn(0.80, 1.22)
        } else 1.0

        val fiscalDom = if (useEnvState) {
            val defExc = tanh(max(0.0, effEnv.fiscalDefLevel - 4.5) / 4.0)
            val debtExc = tanh(max(0.0, effEnv.debtToGdp - 95.0) / 30.0)
            (0.70 * defExc + 0.50 * debtExc).coerceIn(0.0, 1.2)
        } else 0.0

        val riskDiscount = if (useEnvState) {
            val volStress = tanh((effEnv.vol21dSpx - 16.0) / 12.0)
            val creditCheap = tanh(-effEnv.z252HygTlt / 1.8)
            val oasCheap = tanh((effEnv.hyOas - 4.2) / 2.2)
            (0.45 * creditCheap + 0.35 * volStress + 0.35 * oasCheap).coerceIn(-1.0, 1.3)
        } else 0.0

        val laborSlack = if (useEnvState) tanh((effEnv.unrate - 4.50) / 2.0) else 0.0
        val rRealGap = if (useEnvState) tanh((effEnv.rRealLevel - 1.25) / 1.50) else 0.0

        // --- Block B: Expanded Macro Financial & Trade States ---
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
        } else 0.0

        // --- Blocks C, D1, D2: Physical Commodity Storage, Curve & Spreads ---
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

        // --- Blocks E1-E8: EconMoE-Net v5 Theory Modules ---
        val pppDxy = if (useEnvState) effEnv.reerDevUs else 0.0
        val pppEur = if (useEnvState) effEnv.reerDevEa - effEnv.reerDevUs else 0.0
        val pppJpy = if (useEnvState) effEnv.reerDevUs - effEnv.reerDevJp else 0.0
        val pppSgd = if (useEnvState) effEnv.reerDevUs - effEnv.reerDevSg else 0.0
        val pppDxySig = tanh(pppDxy / 18.0)
        val totEnergy = if (useEnvState) tanh(effEnv.z10yRealBrent / 1.5) else 0.0

        val domarGap = effEnv.y10yLevel - effEnv.gNomTrail
        val domarGate = if (useEnvState) 0.25 + 0.75 * sigmoid((domarGap + 0.50) / 1.25) else 1.0
        val tpSteep = if (useEnvState) {
            tanh(0.55 * (effEnv.curve30y10y - 0.50) / 0.45 + 0.45 * (effEnv.curve10y3m - 1.20) / 1.20)
        } else 0.0
        val tpPricedIn = max(0.0, tpSteep)
        val fiscalBondDiff = fiscalDom * domarGate * (1.0 - 0.65 * tpPricedIn) - fiscalDom
        val fiscalMetalMult = 0.65 + 0.35 * domarGate

        val asTightness = if (useEnvState) sigmoid((6.0 - effEnv.unrate) / 0.85) else 1.0
        val valStretch = if (useEnvState) tanh(effEnv.z10ySpxGdp / 1.8) else 0.0
        val cnImpSig = if (useEnvState) tanh(effEnv.cnCreditImpulse / 8.0) else 0.0
        val cnSlopeSig = if (useEnvState) tanh((effEnv.cnCurve10y2y - 0.55) / 0.45) else 0.0

        val brlSig = if (useEnvState) tanh(effEnv.fxDevUsdbrl / 18.0) else 0.0
        val clpSig = if (useEnvState) tanh(effEnv.fxDevUsdclp / 15.0) else 0.0
        val audSig = if (useEnvState) tanh(effEnv.fxDevUsdaud / 15.0) else 0.0

        val eaSlopeSig = if (useEnvState) tanh((effEnv.eaCurve10y2y - 0.75) / 0.80) else 0.0
        val ukSlopeSig = if (useEnvState) tanh((effEnv.ukCurve10y2y - 0.65) / 0.80) else 0.0
        val jpSlopeSig = if (useEnvState) tanh((effEnv.jpCurve10y2y - 0.55) / 0.55) else 0.0
        val sgSlopeSig = if (useEnvState) tanh((effEnv.sgCurve10y2y - 0.70) / 0.70) else 0.0

        val carryUsEa = if (useEnvState) tanh((effEnv.spread2yUsEa - 0.80) / 1.50) else 0.0
        val carryUsJp = if (useEnvState) tanh((effEnv.spread2yUsJp - 1.60) / 1.80) else 0.0
        val carryUsSg = if (useEnvState) tanh((effEnv.spread2yUsSg - 0.40) / 1.00) else 0.0
        val fwdGapEcb = if (useEnvState) tanh((effEnv.spread2yUsEa - effEnv.usEcbCarry) / 1.50) else 0.0
        val fwdGapBoj = if (useEnvState) tanh((effEnv.spread2yUsJp - effEnv.usBojCarry) / 1.50) else 0.0

        // Layer 0: Textbook standardization + smooth saturation (7 pure US inputs)
        val xTilde = DoubleArray(7) { i ->
            val z = (xRaw[i] - MU_0[i]) / SIGMA_0[i]
            SATURATION_LIMIT * tanh(z / SATURATION_LIMIT)
        }

        // Layer 1: 6 Orthogonal Structural Economic Channel Neurons (tanh)
        val h = DoubleArray(6) { c ->
            var dot = 0.0
            for (i in 0 until 7) dot += W_CHAN[c][i] * xTilde[i]
            tanh(dot)
        }

        // Layer 2: 7-Regime Softmax Attention Gate + Module E3 Convex AS Gate on Stagflation_Shock (k=4)
        val logits = DoubleArray(7) { k ->
            var s = B_GATE[k]
            for (c in 0 until 6) s += W_GATE_H[k][c] * h[c]
            for (i in 0 until 7) s += W_GATE_X[k][i] * xTilde[i]
            s / TEMPERATURE
        }
        if (useEnvState) {
            val deepSlack = max(0.0, tanh((effEnv.unrate - 5.8) / 1.5))
            logits[4] -= 1.10 * deepSlack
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

        val rateCols = intArrayOf(4, 5)
        val nonRateCols = intArrayOf(0, 1, 2, 3, 6)
        val asScale = if (useEnvState) 0.25 + 0.75 * asTightness else 1.0

        // Layer 3: Orthogonal FiLM-Modulated Mixture-of-Experts + Direct Structural Skip + Dynamic Carry
        val assetForecasts = ASSETS.map { a ->
            var gammaRate = when (a.name) {
                "US 20+Y Treasury (TLT)" -> durTltGain
                "US Agg Bond (AGG)" -> durAggGain
                else -> 1.0
            }
            if (useEnvState) {
                when (a.name) {
                    "DXY" -> gammaRate *= (1.0 - 0.25 * max(0.0, tanh((abs(pppDxy) - 12.0) / 15.0)))
                    "EUR/USD" -> gammaRate *= (1.0 - 0.25 * max(0.0, tanh((abs(pppEur) - 12.0) / 15.0)))
                    "USD/JPY" -> gammaRate *= (1.0 - 0.25 * max(0.0, tanh((abs(pppJpy) - 12.0) / 15.0)))
                    "USD/SGD" -> gammaRate *= (1.0 - 0.25 * max(0.0, tanh((abs(pppSgd) - 12.0) / 15.0)))
                }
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
                // Block B: Expanded Macro Financial States
                when (a.name) {
                    "US 20+Y Treasury (TLT)" -> envCarry += 2.5 * moveStress - 1.5 * vixPanic - 2.0 * beiHi
                    "US Agg Bond (AGG)" -> envCarry += 1.0 * moveStress
                    "US 10Y Yield (pct)" -> envCarry += -18.0 * moveStress + 12.0 * beiHi
                    "US 30Y Yield (pct)" -> envCarry += -14.0 * moveStress
                    "Gold (USD/oz)" -> envCarry += 1.5 * max(0.0, moveStress) + 1.5 * beiHi
                    "Silver (USD/oz)" -> envCarry += 1.5 * beiHi
                    "S&P 500", "Dow Jones", "Nasdaq Composite", "FTSE 100", "DAX", "Nikkei 225" -> envCarry += eqPremV4
                    "Hang Seng", "CSI 300", "STI" -> envCarry += 0.75 * eqPremV4
                    "US High Yield (HYG)" -> envCarry += 2.0 * vixPanic
                }

                // Blocks C, D1, D2: Futures Curve Expectations, Cobweb Storage + Stockout FiLM, Physical Spreads
                when (a.name) {
                    "WTI Crude (USD/bbl)" -> {
                        val tight = invTightCrude
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += 1.5 * beiHi - 5.5 * curveWtiSig - 4.5 * tight + 2.0 * expSigCrude + 1.5 * zCrack + 2.2 * zBw
                    }
                    "Brent Crude (USD/bbl)" -> {
                        val tight = invTightCrude
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += 1.5 * beiHi - 5.5 * tanh(effEnv.rollBrent / 0.12) - 3.8 * tight + 1.0 * expSigCrude - 1.5 * zBw
                    }
                    "RBOB Gasoline (USD/gal)" -> {
                        val tight = -tanh(effEnv.invDevGasoline / 5.0)
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += -5.0 * tanh(effEnv.rollRbob / 0.12) - 4.5 * tight - 3.0 * zCrack - 2.8 * zRbHo
                    }
                    "Heating Oil (USD/gal)" -> {
                        val tight = -tanh(effEnv.invDevDistillate / 9.0)
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += -5.0 * tanh(effEnv.rollUlsdProxy / 0.12) - 4.8 * tight - 3.0 * zCrack + 2.8 * zRbHo
                    }
                    "Natural Gas (USD/MMBtu)" -> {
                        val tight = -tanh(effEnv.invDevNatgas / 12.0)
                        gammaMacro *= (1.0 + 0.25 * tight).coerceIn(0.75, 1.32)
                        envCarry += -7.0 * tanh(effEnv.rollNatgas / 0.12) - 8.0 * tight
                    }
                    "Corn (USc/bu)" -> {
                        val tight = -tanh(effEnv.stuDevCorn / 3.5)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -5.0 * tanh(effEnv.rollCorn / 0.12) - 4.5 * tight + 3.5 * zSc - 1.5 * bioSig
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
                        envCarry += 1.5 * beiHi - 3.5 * tanh(effEnv.rollSoybeans / 0.12) - 4.2 * tight - 1.5 * zCrush - 3.2 * zOm - 1.8 * zSc - 2.0 * bioSig
                    }
                    "Soybean Meal (USD/st)" -> {
                        val tight = -tanh(effEnv.stuDevSoymeal / 1.5)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -3.5 * tanh(effEnv.rollSoybeans / 0.12) - 4.2 * tight - 1.5 * zCrush + 3.2 * zOm - 1.8 * zSc
                    }
                    "Coffee (USc/lb)" -> {
                        val tight = -tanh(effEnv.stuDevCoffee / 4.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -4.5 * tight
                    }
                    "Sugar (USc/lb)" -> {
                        val tight = -tanh(effEnv.stuDevSugar / 4.0)
                        gammaMacro *= (1.0 + 0.22 * tight).coerceIn(0.78, 1.28)
                        envCarry += -5.0 * tanh(effEnv.rollSugar / 0.12) - 4.5 * tight - 1.8 * bioSig
                    }
                }

                // Blocks E1-E8: EconMoE-Net v5 Theory Modules
                when (a.name) {
                    // E1 + E8: FX PPP/REER + Energy ToT + 2Y Sovereign Carry & Forward Policy Gaps
                    "DXY" -> envCarry += -3.2 * pppDxySig + 0.8 * totEnergy + 1.8 * (0.72 * carryUsEa + 0.28 * carryUsJp) + 1.0 * (0.72 * fwdGapEcb + 0.28 * fwdGapBoj)
                    "EUR/USD" -> envCarry += -3.5 * tanh(pppEur / 20.0) - 1.5 * totEnergy - 2.0 * carryUsEa - 1.2 * fwdGapEcb
                    "USD/JPY" -> envCarry += -4.2 * tanh(pppJpy / 25.0) + 1.8 * totEnergy + 2.4 * carryUsJp + 1.5 * fwdGapBoj
                    "USD/SGD" -> envCarry += -1.8 * tanh(pppSgd / 18.0) + 1.2 * carryUsSg
                    // E2: Domar Gate & Term-Premium Saturation on Fixed Income & Sovereign Yields
                    "US 20+Y Treasury (TLT)" -> envCarry += -2.0 * fiscalBondDiff + 2.2 * tpSteep
                    "US Agg Bond (AGG)" -> envCarry += 0.9 * tpSteep
                    "US 10Y Yield (pct)" -> envCarry += -10.0 * tpSteep
                    "US 30Y Yield (pct)" -> envCarry += 12.0 * fiscalBondDiff - 12.0 * tpSteep
                    // E4 + E5 + E8: Equities Valuation Anchor, China Credit Impulse & Local Curves
                    "S&P 500" -> envCarry += -3.2 * valStretch
                    "Nasdaq Composite" -> envCarry += -4.0 * valStretch
                    "Dow Jones" -> envCarry += -2.6 * valStretch
                    "DAX" -> envCarry += -1.5 * valStretch + 3.0 * eaSlopeSig
                    "FTSE 100" -> envCarry += -1.5 * valStretch + 2.5 * ukSlopeSig
                    "Nikkei 225" -> envCarry += -1.5 * valStretch + 2.8 * jpSlopeSig + 1.5 * fwdGapBoj
                    "STI" -> envCarry += -1.5 * valStretch + 2.0 * cnImpSig + 1.0 * cnSlopeSig + 2.5 * sgSlopeSig
                    "CSI 300" -> envCarry += 4.5 * cnImpSig + 2.5 * cnSlopeSig
                    "Hang Seng" -> envCarry += 4.2 * cnImpSig + 2.2 * cnSlopeSig
                    "US High Yield (HYG)" -> envCarry += -1.2 * valStretch
                    // E2 + E5 + E7A/B: Commodities Real Cost Floors + China Impulse + Producer FX
                    "Gold (USD/oz)" -> envCarry += 6.5 * fiscalDom * (fiscalMetalMult - 1.0) + realCostCarry(effEnv.z10yRealGold, true)
                    "Silver (USD/oz)" -> envCarry += 7.5 * fiscalDom * (fiscalMetalMult - 1.0) + realCostCarry(effEnv.z10yRealSilver, true)
                    "Copper (USD/lb)" -> envCarry += 4.0 * cnImpSig + 1.5 * cnSlopeSig + realCostCarry(effEnv.z10yRealCopper, false) - 2.8 * (0.60 * clpSig + 0.40 * audSig)
                    "WTI Crude (USD/bbl)" -> envCarry += 1.5 * cnImpSig + realCostCarry(effEnv.z10yRealWti, false)
                    "Brent Crude (USD/bbl)" -> envCarry += 1.8 * cnImpSig + realCostCarry(effEnv.z10yRealBrent, false)
                    "RBOB Gasoline (USD/gal)" -> envCarry += realCostCarry(effEnv.z10yRealRbob, false)
                    "Heating Oil (USD/gal)" -> envCarry += realCostCarry(effEnv.z10yRealUlsd, false)
                    "Natural Gas (USD/MMBtu)" -> envCarry += realCostCarry(effEnv.z10yRealNatgas, false)
                    "Corn (USc/bu)" -> envCarry += realCostCarry(effEnv.z10yRealCorn, false)
                    "Wheat (USc/bu)" -> envCarry += realCostCarry(effEnv.z10yRealWheat, false) - 1.5 * audSig
                    "Soybeans (USc/bu)" -> envCarry += 2.0 * cnImpSig + realCostCarry(effEnv.z10yRealSoybeans, false) - 2.4 * brlSig
                    "Soybean Oil (USc/lb)" -> envCarry += realCostCarry(effEnv.z10yRealSoyoil, false) - 1.5 * brlSig
                    "Soybean Meal (USD/st)" -> envCarry += 1.5 * cnImpSig + realCostCarry(effEnv.z10yRealSoymeal, false) - 1.8 * brlSig
                    "Coffee (USc/lb)" -> envCarry += realCostCarry(effEnv.z10yRealCoffee, false) - 3.2 * brlSig
                    "Sugar (USc/lb)" -> envCarry += realCostCarry(effEnv.z10yRealSugar, false) - 3.2 * brlSig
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
                var expertTot = a.regimeAlpha[k] + expertChan
                if (useEnvState && k == 4 && a.regimeAlpha[4] < 0.0) {
                    expertTot *= asScale
                }
                compMoeRaw += probs[k] * expertTot
            }
            val compMoe = gammaMacro * compMoeRaw

            val eq = a.eqDrift
            val predRaw = eq + envCarry + compDirect + compMoe
            val pred = if (a.unit == "bps") {
                predRaw.coerceIn(-350.0, 350.0)
            } else {
                predRaw.coerceIn(-75.0, 100.0)
            }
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
                avgCommRoll = round2(avgCommRoll),
                asTightness = round3(asTightness),
                domarGate = round3(domarGate),
                tpSteep = round3(tpSteep),
                valStretch = round3(valStretch),
                cnImpSig = round3(cnImpSig),
                pppDxySig = round3(pppDxySig)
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
