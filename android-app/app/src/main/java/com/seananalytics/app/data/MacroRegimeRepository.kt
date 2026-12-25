package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MacroRegimeRepository(private val context: Context) {

    companion object {
        const val REMOTE_MACRO_REGIME_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/macro_regime.json"
        private const val CACHE_FILENAME = "macro_regime_cache.json"
        private const val FALLBACK_ASSET = "macro_regime_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<MacroRegimeDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            runCatching {
                val text = fetchUrl(REMOTE_MACRO_REGIME_URL)
                val parsed = parseDataset(text, sourceLabel = "Live GitHub")
                val tmpFile = File(context.filesDir, "$CACHE_FILENAME.tmp")
                tmpFile.writeText(text, Charsets.UTF_8)
                if (!tmpFile.renameTo(cacheFile)) {
                    cacheFile.writeText(text, Charsets.UTF_8)
                    tmpFile.delete()
                }
                parsed
            }.onSuccess { return@withContext Result.success(it) }

            if (!forceRefresh || cacheFile.exists()) {
                runCatching {
                    if (cacheFile.exists()) {
                        parseDataset(cacheFile.readText(Charsets.UTF_8), sourceLabel = "Cached (Offline)")
                    } else {
                        null
                    }
                }.getOrNull()?.let { return@withContext Result.success(it) }
            }

            runCatching {
                val text = context.assets.open(FALLBACK_ASSET).bufferedReader().use { it.readText() }
                parseDataset(text, sourceLabel = "Bundled Snapshot")
            }
        }

    private fun fetchUrl(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code loading $urlString")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseDataset(jsonText: String, sourceLabel: String): MacroRegimeDataset {
        val root = JSONObject(jsonText)
        val netInfo = root.optJSONObject("network_info") ?: JSONObject()

        val consensusInputs = parseInputs(root.optJSONObject("consensus_inputs"), MacroRegimeInputs())
        val liveInputs = parseInputs(
            root.optJSONObject("live_inputs") ?: root.optJSONObject("live_diagnosis")?.optJSONObject("inputs"),
            consensusInputs
        )
        val dampInputs = parseInputs(
            root.optJSONObject("dampened_inputs") ?: root.optJSONObject("dampened_forward_diagnosis")?.optJSONObject("inputs"),
            consensusInputs
        )
        val envNeutral = parseEnvState(root.optJSONObject("env_state_neutral"), EnvStateInputs.NEUTRAL)
        val envLatest = parseEnvState(root.optJSONObject("env_state_latest"), envNeutral)
        val taylorInputs = parseInputs(
            root.optJSONObject("taylor_auto_inputs"),
            EconMoENetEngine.forecastTaylorCurveMacro(envLatest, liveInputs)
        )

        val bArr = root.optJSONArray("benchmarks") ?: JSONArray()
        val benchmarks = ArrayList<BacktestBenchmarkRow>(bArr.length())
        for (i in 0 until bArr.length()) {
            val o = bArr.getJSONObject(i)
            benchmarks.add(
                BacktestBenchmarkRow(
                    suite = o.optString("suite", ""),
                    model = o.optString("model", ""),
                    trainedParams = o.optInt("trained_params", 0),
                    nWindows = o.optInt("n_windows", 0),
                    hitRatePct = o.optDouble("hit_rate_pct", 0.0),
                    pearsonR = o.optDouble("pearson_r", 0.0),
                    maePct = o.optDouble("mae_pct", 0.0),
                    rankIc = o.optDouble("rank_ic", 0.0),
                    rankIcT = optNullableDouble(o, "rank_ic_t"),
                    lsSpreadPct = o.optDouble("ls_spread_pct", 0.0),
                    lsWinPct = o.optDouble("ls_win_pct", 0.0)
                )
            )
        }

        val aArr = root.optJSONArray("annual_audit") ?: JSONArray()
        val annualAudit = ArrayList<AnnualAuditRow>(aArr.length())
        for (i in 0 until aArr.length()) {
            val o = aArr.getJSONObject(i)
            annualAudit.add(
                AnnualAuditRow(
                    period = o.optString("period", ""),
                    primaryRegime = o.optString("primary_regime", "").replace("_", " "),
                    primaryProbPct = o.optDouble("primary_prob_pct", 0.0),
                    rankIc = o.optDouble("rank_ic", 0.0),
                    lsSpreadPct = o.optDouble("ls_spread_pct", 0.0),
                    predSp500 = o.optDouble("pred_sp500", 0.0),
                    actSp500 = optNullableDouble(o, "act_sp500"),
                    predTlt = o.optDouble("pred_tlt", 0.0),
                    actTlt = optNullableDouble(o, "act_tlt"),
                    predUsdJpy = o.optDouble("pred_usdjpy", 0.0),
                    actUsdJpy = optNullableDouble(o, "act_usdjpy")
                )
            )
        }

        val pArr = root.optJSONArray("per_asset_accuracy") ?: JSONArray()
        val perAsset = ArrayList<PerAssetAccuracyRow>(pArr.length())
        for (i in 0 until pArr.length()) {
            val o = pArr.getJSONObject(i)
            perAsset.add(
                PerAssetAccuracyRow(
                    asset = o.optString("Asset", ""),
                    column = o.optString("Column", ""),
                    assetClass = o.optString("Asset_Class", ""),
                    unit = o.optString("Unit", "%"),
                    hitRatePct = o.optDouble("Hit_Rate_Pct", 0.0),
                    pearsonR = o.optDouble("Pearson_r", 0.0),
                    mae = o.optDouble("MAE", 0.0),
                    oosR2VsEq = o.optDouble("OOS_R2_vs_EqPrior", 0.0)
                )
            )
        }

        val rollingDates = parseStringList(root.optJSONArray("rolling_dates") ?: JSONArray())
        val rollingRegimeSeries = parseSeriesMap(root.optJSONObject("rolling_regime_series") ?: JSONObject())
        val rollingPerfSeries = parseSeriesMap(root.optJSONObject("rolling_perf_series") ?: JSONObject())

        return MacroRegimeDataset(
            generatedAt = root.optString("generated_at", ""),
            latestDate = root.optString("latest_date", ""),
            totalTheoryParams = netInfo.optInt("total_theory_parameters", 2334),
            trainedParams = netInfo.optInt("historically_trained_parameters", 0),
            consensusLabel = root.optString("consensus_label", "Dec 2026 FOMC SEP / SPF Consensus (2027 1Y)"),
            consensusInputs = consensusInputs,
            envStateLatest = envLatest,
            envStateNeutral = envNeutral,
            taylorAutoInputs = taylorInputs,
            liveInputs = liveInputs,
            dampenedInputs = dampInputs,
            benchmarks = benchmarks,
            rollingDates = rollingDates,
            rollingRegimeSeries = rollingRegimeSeries,
            rollingPerfSeries = rollingPerfSeries,
            annualAudit = annualAudit,
            perAssetAccuracy = perAsset,
            sourceLabel = sourceLabel
        )
    }

    private fun parseInputs(o: JSONObject?, fallback: MacroRegimeInputs): MacroRegimeInputs {
        if (o == null) return fallback
        return MacroRegimeInputs(
            gM = o.optDouble("g_M", fallback.gM),
            gY = o.optDouble("g_Y", fallback.gY),
            dFiscalGdp = o.optDouble("d_Fiscal_GDP", fallback.dFiscalGdp),
            dTradeGdp = o.optDouble("d_Trade_GDP", fallback.dTradeGdp),
            dPiCpi = o.optDouble("d_pi_CPI", fallback.dPiCpi),
            dRReal = o.optDouble("d_r_real", fallback.dRReal),
            dCapexGdp = o.optDouble("d_CapEx_GDP", fallback.dCapexGdp)
        )
    }

    private fun parseEnvState(o: JSONObject?, fallback: EnvStateInputs): EnvStateInputs {
        if (o == null) return fallback
        return EnvStateInputs(
            y10yLevel = o.optDouble("y10y_level", fallback.y10yLevel),
            rRealLevel = o.optDouble("r_real_level", fallback.rRealLevel),
            curve10y2y = o.optDouble("curve_10y_2y", fallback.curve10y2y),
            curve10yFf = o.optDouble("curve_10y_ff", fallback.curve10yFf),
            cpiLevel = o.optDouble("cpi_level", fallback.cpiLevel),
            fiscalDefLevel = o.optDouble("fiscal_def_level", fallback.fiscalDefLevel),
            usEcbCarry = o.optDouble("us_ecb_carry", fallback.usEcbCarry),
            usBojCarry = o.optDouble("us_boj_carry", fallback.usBojCarry),
            vol21dSpx = o.optDouble("vol21d_spx", fallback.vol21dSpx),
            z252HygTlt = o.optDouble("z252_hyg_tlt", fallback.z252HygTlt),
            debtToGdp = o.optDouble("debt_to_gdp", fallback.debtToGdp),
            unrate = o.optDouble("unrate", fallback.unrate),
            hyOas = o.optDouble("hy_oas", fallback.hyOas),
            vixLevel = o.optDouble("vix_level", fallback.vixLevel),
            vixTermRatio = o.optDouble("vix_term_ratio", fallback.vixTermRatio),
            vrpSpx = o.optDouble("vrp_spx", fallback.vrpSpx),
            moveLevel = o.optDouble("move_level", fallback.moveLevel),
            breakeven10y = o.optDouble("breakeven_10y", fallback.breakeven10y),
            freightRelMom = o.optDouble("freight_rel_mom", fallback.freightRelMom),
            globalEmRelMom = o.optDouble("global_em_rel_mom", fallback.globalEmRelMom),
            usTradeYoy = o.optDouble("us_trade_yoy", fallback.usTradeYoy),
            rollWti = o.optDouble("roll_wti", fallback.rollWti),
            rollBrent = o.optDouble("roll_brent", fallback.rollBrent),
            rollNatgas = o.optDouble("roll_natgas", fallback.rollNatgas),
            rollRbob = o.optDouble("roll_rbob", fallback.rollRbob),
            rollUlsdProxy = o.optDouble("roll_ulsd_proxy", fallback.rollUlsdProxy),
            rollCorn = o.optDouble("roll_corn", fallback.rollCorn),
            rollWheat = o.optDouble("roll_wheat", fallback.rollWheat),
            rollSoybeans = o.optDouble("roll_soybeans", fallback.rollSoybeans),
            rollSugar = o.optDouble("roll_sugar", fallback.rollSugar),
            rollDba = o.optDouble("roll_dba", fallback.rollDba),
            invDevCrude = o.optDouble("inv_dev_crude", fallback.invDevCrude),
            invDevGasoline = o.optDouble("inv_dev_gasoline", fallback.invDevGasoline),
            invDevDistillate = o.optDouble("inv_dev_distillate", fallback.invDevDistillate),
            invDevNatgas = o.optDouble("inv_dev_natgas", fallback.invDevNatgas),
            eiaCrudeNetExpChg = o.optDouble("eia_crude_net_exp_chg", fallback.eiaCrudeNetExpChg),
            stuDevCorn = o.optDouble("stu_dev_corn", fallback.stuDevCorn),
            stuDevWheat = o.optDouble("stu_dev_wheat", fallback.stuDevWheat),
            stuDevSoybeans = o.optDouble("stu_dev_soybeans", fallback.stuDevSoybeans),
            stuDevSoyoil = o.optDouble("stu_dev_soyoil", fallback.stuDevSoyoil),
            stuDevSoymeal = o.optDouble("stu_dev_soymeal", fallback.stuDevSoymeal),
            stuDevCoffee = o.optDouble("stu_dev_coffee", fallback.stuDevCoffee),
            stuDevSugar = o.optDouble("stu_dev_sugar", fallback.stuDevSugar),
            z252Crack321 = o.optDouble("z252_crack_321", fallback.z252Crack321),
            z252RbobHo = o.optDouble("z252_rbob_ho", fallback.z252RbobHo),
            z252BrentWti = o.optDouble("z252_brent_wti", fallback.z252BrentWti),
            z252SoyCrush = o.optDouble("z252_soy_crush", fallback.z252SoyCrush),
            z252SoyCorn = o.optDouble("z252_soy_corn", fallback.z252SoyCorn),
            z252OilMeal = o.optDouble("z252_oil_meal", fallback.z252OilMeal),
            reerDevUs = o.optDouble("reer_dev_us", fallback.reerDevUs),
            reerDevEa = o.optDouble("reer_dev_ea", fallback.reerDevEa),
            reerDevJp = o.optDouble("reer_dev_jp", fallback.reerDevJp),
            reerDevSg = o.optDouble("reer_dev_sg", fallback.reerDevSg),
            gNomTrail = o.optDouble("g_nom_trail", fallback.gNomTrail),
            curve10y3m = o.optDouble("curve_10y_3m", fallback.curve10y3m),
            curve30y10y = o.optDouble("curve_30y_10y", fallback.curve30y10y),
            z10ySpxGdp = o.optDouble("z10y_spx_gdp", fallback.z10ySpxGdp),
            cnCreditImpulse = o.optDouble("cn_credit_impulse", fallback.cnCreditImpulse),
            cnCurve10y2y = o.optDouble("cn_curve_10y_2y", fallback.cnCurve10y2y),
            nfciLevel = o.optDouble("nfci_level", fallback.nfciLevel),
            nfciCredit = o.optDouble("nfci_credit", fallback.nfciCredit),
            z10yRealGold = o.optDouble("z10y_real_gold", fallback.z10yRealGold),
            z10yRealSilver = o.optDouble("z10y_real_silver", fallback.z10yRealSilver),
            z10yRealCopper = o.optDouble("z10y_real_copper", fallback.z10yRealCopper),
            z10yRealWti = o.optDouble("z10y_real_wti", fallback.z10yRealWti),
            z10yRealBrent = o.optDouble("z10y_real_brent", fallback.z10yRealBrent),
            z10yRealRbob = o.optDouble("z10y_real_rbob", fallback.z10yRealRbob),
            z10yRealUlsd = o.optDouble("z10y_real_ulsd", fallback.z10yRealUlsd),
            z10yRealNatgas = o.optDouble("z10y_real_natgas", fallback.z10yRealNatgas),
            z10yRealCorn = o.optDouble("z10y_real_corn", fallback.z10yRealCorn),
            z10yRealWheat = o.optDouble("z10y_real_wheat", fallback.z10yRealWheat),
            z10yRealSoybeans = o.optDouble("z10y_real_soybeans", fallback.z10yRealSoybeans),
            z10yRealSoyoil = o.optDouble("z10y_real_soyoil", fallback.z10yRealSoyoil),
            z10yRealSoymeal = o.optDouble("z10y_real_soymeal", fallback.z10yRealSoymeal),
            z10yRealCoffee = o.optDouble("z10y_real_coffee", fallback.z10yRealCoffee),
            z10yRealSugar = o.optDouble("z10y_real_sugar", fallback.z10yRealSugar),
            fxDevUsdbrl = o.optDouble("fx_dev_usdbrl", fallback.fxDevUsdbrl),
            fxDevUsdclp = o.optDouble("fx_dev_usdclp", fallback.fxDevUsdclp),
            fxDevUsdaud = o.optDouble("fx_dev_usdaud", fallback.fxDevUsdaud),
            eaCurve10y2y = o.optDouble("ea_curve_10y_2y", fallback.eaCurve10y2y),
            ukCurve10y2y = o.optDouble("uk_curve_10y_2y", fallback.ukCurve10y2y),
            jpCurve10y2y = o.optDouble("jp_curve_10y_2y", fallback.jpCurve10y2y),
            sgCurve10y2y = o.optDouble("sg_curve_10y_2y", fallback.sgCurve10y2y),
            spread2yUsEa = o.optDouble("spread_2y_us_ea", fallback.spread2yUsEa),
            spread2yUsJp = o.optDouble("spread_2y_us_jp", fallback.spread2yUsJp),
            spread2yUsSg = o.optDouble("spread_2y_us_sg", fallback.spread2yUsSg)
        )
    }

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun parseStringList(arr: JSONArray): List<String> {
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.getString(i))
        return list
    }

    private fun parseSeriesMap(obj: JSONObject): Map<String, List<Double?>> {
        val map = LinkedHashMap<String, List<Double?>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.getJSONArray(k)
            val vals = ArrayList<Double?>(arr.length())
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) vals.add(null)
                else {
                    val v = arr.optDouble(i, Double.NaN)
                    vals.add(if (v.isFinite()) v else null)
                }
            }
            map[k] = vals
        }
        return map
    }
}
