package com.seananalytics.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class GlobalEconomyRepository(private val context: Context) {

    companion object {
        const val REMOTE_GLOBAL_ECON_URL =
            "https://raw.githubusercontent.com/seanme91-ai/financial-ml-preprocessing-agent/data/global_economy.json"
        private const val CACHE_FILENAME = "global_economy_cache.json"
        private const val FALLBACK_ASSET = "global_economy_fallback.json"
    }

    suspend fun loadLatestDataset(forceRefresh: Boolean = false): Result<GlobalEconomyDataset> =
        withContext(Dispatchers.IO) {
            val cacheFile = File(context.filesDir, CACHE_FILENAME)

            runCatching {
                val text = fetchUrl(REMOTE_GLOBAL_ECON_URL)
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

    internal fun parseDataset(jsonText: String, sourceLabel: String): GlobalEconomyDataset {
        val root = JSONObject(jsonText)

        val infoObj = root.optJSONObject("model_info") ?: JSONObject()
        val modelInfo = EconModelInfo(
            agent = infoObj.optString("agent", "Agent 10 — Global & Malaysia Economic Conditions"),
            architecture = infoObj.optString("architecture", "12-Country 5-Pillar Macro Health + DOSM/BNM"),
            nCountries = infoObj.optInt("n_countries", 12),
            dataSources = infoObj.optString("data_sources", "World Bank • BIS • BNM • DOSM • Yahoo"),
            sheetId = infoObj.optString("sheet_id", "")
        )

        val ovObj = root.optJSONObject("overview") ?: JSONObject()
        val ccObj = ovObj.optJSONObject("cycle_counts") ?: JSONObject()
        val regArr = ovObj.optJSONArray("regions") ?: JSONArray()
        val regions = ArrayList<EconRegionSummary>(regArr.length())
        for (i in 0 until regArr.length()) {
            val o = regArr.getJSONObject(i)
            regions.add(
                EconRegionSummary(
                    key = o.optString("key", ""),
                    label = o.optString("label", ""),
                    nCountries = o.optInt("n_countries", 0),
                    avgHealth = o.optDouble("avg_health", 50.0),
                    avgGdpYoy = o.optDouble("avg_gdp_yoy", 0.0),
                    avgCpiYoy = o.optDouble("avg_cpi_yoy", 0.0),
                    avgEq1y = o.optDouble("avg_eq_1y", 0.0)
                )
            )
        }
        val overview = EconGlobalOverview(
            globalHealthScore = ovObj.optDouble("global_health_score", 55.0),
            globalRegimeKey = ovObj.optString("global_regime_key", "Global_Desynchronized_Cycle"),
            globalRegimeLabel = ovObj.optString("global_regime_label", "Desynchronized Macro Cycle"),
            globalGdpGrowthYoy = ovObj.optDouble("global_gdp_growth_yoy", 2.5),
            globalMedianCpiYoy = ovObj.optDouble("global_median_cpi_yoy", 2.5),
            globalAvgRealRate = ovObj.optDouble("global_avg_real_rate", 1.0),
            totalGdpTUsd = ovObj.optDouble("total_gdp_t_usd", 0.0),
            easingCount = ovObj.optInt("easing_count", 0),
            holdCount = ovObj.optInt("hold_count", 0),
            tighteningCount = ovObj.optInt("tightening_count", 0),
            cycleCounts = EconCycleCounts(
                goldilocks = ccObj.optInt("goldilocks", 0),
                reflation = ccObj.optInt("reflation", 0),
                stagflation = ccObj.optInt("stagflation", 0),
                slowdown = ccObj.optInt("slowdown", 0)
            ),
            regions = regions,
            executiveTakeaways = parseStringList(ovObj.optJSONArray("executive_takeaways"))
        )

        val cArr = root.optJSONArray("countries") ?: JSONArray()
        val countries = ArrayList<CountryEconomyMetric>(cArr.length())
        for (i in 0 until cArr.length()) {
            val o = cArr.getJSONObject(i)
            val pArr = o.optJSONArray("pillars") ?: JSONArray()
            val pillars = ArrayList<EconPillarScore>(pArr.length())
            for (j in 0 until pArr.length()) {
                val p = pArr.getJSONObject(j)
                pillars.add(
                    EconPillarScore(
                        key = p.optString("key", ""),
                        label = p.optString("label", ""),
                        score = p.optDouble("score", 50.0),
                        weightPct = p.optInt("weight_pct", 20)
                    )
                )
            }
            countries.add(
                CountryEconomyMetric(
                    code = o.optString("code", ""),
                    name = o.optString("name", ""),
                    shortName = o.optString("short_name", ""),
                    flag = o.optString("flag", ""),
                    region = o.optString("region", ""),
                    group = o.optString("group", "DM"),
                    currency = o.optString("currency", "USD"),
                    centralBank = o.optString("central_bank", ""),
                    policyRateName = o.optString("policy_rate_name", "Policy Rate"),
                    healthScore = o.optDouble("health_score", 50.0),
                    healthRank = o.optInt("health_rank", i + 1),
                    cycleKey = o.optString("cycle_key", "Slowdown_Disinflation"),
                    cycleLabel = o.optString("cycle_label", "Slowdown / Disinflation"),
                    pillars = pillars,
                    gdpGrowthYoy = optNullableDouble(o, "gdp_growth_yoy"),
                    gdpPrevYoy = optNullableDouble(o, "gdp_prev_yoy"),
                    gdpAsOf = o.optString("gdp_as_of", ""),
                    gdpNominalTUsd = optNullableDouble(o, "gdp_nominal_t_usd"),
                    gdpPerCapitaUsd = optNullableInt(o, "gdp_per_capita_usd"),
                    cpiYoy = optNullableDouble(o, "cpi_yoy"),
                    cpi12mChg = optNullableDouble(o, "cpi_12m_chg"),
                    cpiAsOf = o.optString("cpi_as_of", ""),
                    unemploymentPct = optNullableDouble(o, "unemployment_pct"),
                    unemploymentAsOf = o.optString("unemployment_as_of", ""),
                    policyRatePct = optNullableDouble(o, "policy_rate_pct"),
                    policyRate12mChg = optNullableDouble(o, "policy_rate_12m_chg"),
                    policyAsOf = o.optString("policy_as_of", ""),
                    realPolicyRatePct = optNullableDouble(o, "real_policy_rate_pct"),
                    policyStance = o.optString("policy_stance", "Neutral"),
                    yield2y = optNullableDouble(o, "yield_2y"),
                    yield10y = optNullableDouble(o, "yield_10y"),
                    yield2s10sBps = optNullableDouble(o, "yield_2s10s_bps"),
                    spreadVsUs10yBps = optNullableDouble(o, "spread_vs_us10y_bps"),
                    currentAccountGdp = optNullableDouble(o, "current_account_gdp"),
                    fiscalBalanceGdp = optNullableDouble(o, "fiscal_balance_gdp"),
                    govDebtGdp = optNullableDouble(o, "gov_debt_gdp"),
                    govDebtAsOf = o.optString("gov_debt_as_of", ""),
                    privateCreditGdp = optNullableDouble(o, "private_credit_gdp"),
                    creditGapPp = optNullableDouble(o, "credit_gap_pp"),
                    propertyYoyPct = optNullableDouble(o, "property_yoy_pct"),
                    reerIndex = optNullableDouble(o, "reer_index"),
                    reer12mPct = optNullableDouble(o, "reer_12m_pct"),
                    exportsGdp = optNullableDouble(o, "exports_gdp"),
                    gfcfGdp = optNullableDouble(o, "gfcf_gdp"),
                    manufacturingGdp = optNullableDouble(o, "manufacturing_gdp"),
                    reservesUsdB = optNullableDouble(o, "reserves_usd_b"),
                    reservesMonths = optNullableDouble(o, "reserves_months"),
                    equityName = o.optString("equity_name", ""),
                    equityTicker = o.optString("equity_ticker", ""),
                    equityPrice = optNullableDouble(o, "equity_price"),
                    equityRet1m = optNullableDouble(o, "equity_ret_1m"),
                    equityRet3m = optNullableDouble(o, "equity_ret_3m"),
                    equityRet1y = optNullableDouble(o, "equity_ret_1y"),
                    equityRetYtd = optNullableDouble(o, "equity_ret_ytd"),
                    equityDrawdown52w = optNullableDouble(o, "equity_drawdown_52w"),
                    equityAbove200d = o.optBoolean("equity_above_200d", false),
                    etfTicker = o.optString("etf_ticker", ""),
                    etfPe = optNullableDouble(o, "etf_pe"),
                    etfDivYieldPct = optNullableDouble(o, "etf_div_yield_pct"),
                    fxQuoteLabel = o.optString("fx_quote_label", ""),
                    fxSpot = optNullableDouble(o, "fx_spot"),
                    fxRet1m = optNullableDouble(o, "fx_ret_1m"),
                    fxRet3m = optNullableDouble(o, "fx_ret_3m"),
                    fxRet1y = optNullableDouble(o, "fx_ret_1y"),
                    fxRetYtd = optNullableDouble(o, "fx_ret_ytd"),
                    strengths = parseStringList(o.optJSONArray("strengths")),
                    risks = parseStringList(o.optJSONArray("risks")),
                    policyOutlook = o.optString("policy_outlook", "")
                )
            )
        }

        val mySpot = parseMalaysiaSpotlight(root.optJSONObject("malaysia_spotlight") ?: JSONObject())

        val tsObj = root.optJSONObject("time_series") ?: JSONObject()
        val timeSeries = EconTimeSeriesData(
            weeklyDates = parseStringList(tsObj.optJSONArray("weekly_dates")),
            equityIndices = parseSeriesMap(tsObj.optJSONObject("equity_indices")),
            fxStrength = parseSeriesMap(tsObj.optJSONObject("fx_strength")),
            cpiDates = parseStringList(tsObj.optJSONArray("cpi_dates")),
            cpiYoy = parseSeriesMap(tsObj.optJSONObject("cpi_yoy")),
            policyDates = parseStringList(tsObj.optJSONArray("policy_dates")),
            policyRates = parseSeriesMap(tsObj.optJSONObject("policy_rates")),
            reerDates = parseStringList(tsObj.optJSONArray("reer_dates")),
            reer = parseSeriesMap(tsObj.optJSONObject("reer")),
            gdpDates = parseStringList(tsObj.optJSONArray("gdp_dates")),
            gdpGrowth = parseSeriesMap(tsObj.optJSONObject("gdp_growth"))
        )

        val news = parseNews(root.optJSONObject("news") ?: JSONObject())

        return GlobalEconomyDataset(
            generatedAt = root.optString("generated_at", ""),
            latestDate = root.optString("latest_date", ""),
            modelInfo = modelInfo,
            overview = overview,
            countries = countries,
            malaysiaSpotlight = mySpot,
            timeSeries = timeSeries,
            news = news,
            sourceLabel = sourceLabel
        )
    }

    private fun parseMalaysiaSpotlight(sp: JSONObject): MalaysiaSpotlightData {
        val ibObj = sp.optJSONObject("interbank") ?: JSONObject()
        val interbank = MalaysiaInterbankRates(
            date = ibObj.optString("date", ""),
            overnight = optNullableDouble(ibObj, "overnight"),
            week1 = optNullableDouble(ibObj, "week_1"),
            month1 = optNullableDouble(ibObj, "month_1")
        )

        val fxArr = sp.optJSONArray("bnm_fx") ?: JSONArray()
        val bnmFx = ArrayList<MalaysiaBnmFxItem>(fxArr.length())
        for (i in 0 until fxArr.length()) {
            val o = fxArr.getJSONObject(i)
            bnmFx.add(
                MalaysiaBnmFxItem(
                    currency = o.optString("currency", ""),
                    unit = o.optInt("unit", 1),
                    pair = o.optString("pair", ""),
                    middleRate = o.optDouble("middle_rate", 0.0),
                    buyingRate = optNullableDouble(o, "buying_rate"),
                    sellingRate = optNullableDouble(o, "selling_rate"),
                    date = o.optString("date", "")
                )
            )
        }

        val gArr = sp.optJSONArray("gdp_quarterly") ?: JSONArray()
        val gdpQuarterly = ArrayList<MalaysiaQuarterlyGdp>(gArr.length())
        for (i in 0 until gArr.length()) {
            val o = gArr.getJSONObject(i)
            gdpQuarterly.add(
                MalaysiaQuarterlyGdp(
                    date = o.optString("date", ""),
                    quarter = o.optString("quarter", ""),
                    yoyPct = optNullableDouble(o, "yoy_pct"),
                    qoqPct = optNullableDouble(o, "qoq_pct"),
                    absRmB = optNullableDouble(o, "abs_rm_b")
                )
            )
        }

        fun parseSectors(arr: JSONArray?): List<MalaysiaSectorItem> {
            if (arr == null) return emptyList()
            val out = ArrayList<MalaysiaSectorItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    MalaysiaSectorItem(
                        code = o.optString("code", ""),
                        label = o.optString("label", ""),
                        yoyPct = optNullableDouble(o, "yoy_pct"),
                        qoqPct = optNullableDouble(o, "qoq_pct"),
                        sharePct = optNullableDouble(o, "share_pct"),
                        absRmB = optNullableDouble(o, "abs_rm_b")
                    )
                )
            }
            return out
        }

        val cpiArr = sp.optJSONArray("cpi_monthly") ?: JSONArray()
        val cpiMonthly = ArrayList<MalaysiaMonthlyCpi>(cpiArr.length())
        for (i in 0 until cpiArr.length()) {
            val o = cpiArr.getJSONObject(i)
            cpiMonthly.add(
                MalaysiaMonthlyCpi(
                    month = o.optString("month", ""),
                    headlineYoy = optNullableDouble(o, "headline_yoy"),
                    coreYoy = optNullableDouble(o, "core_yoy")
                )
            )
        }

        val labObj = sp.optJSONObject("labor") ?: JSONObject()
        val labor = MalaysiaLaborData(
            date = labObj.optString("date", ""),
            unemploymentRate = optNullableDouble(labObj, "unemployment_rate"),
            participationRate = optNullableDouble(labObj, "participation_rate"),
            employedMillions = optNullableDouble(labObj, "employed_millions"),
            unemployedThousands = optNullableDouble(labObj, "unemployed_thousands")
        )

        val ipiObj = sp.optJSONObject("ipi") ?: JSONObject()
        val ipi = MalaysiaIpiData(
            date = ipiObj.optString("date", ""),
            yoyPct = optNullableDouble(ipiObj, "yoy_pct"),
            momPct = optNullableDouble(ipiObj, "mom_pct")
        )

        val tmArr = sp.optJSONArray("trade_monthly") ?: JSONArray()
        val tradeMonthly = ArrayList<MalaysiaMonthlyTrade>(tmArr.length())
        for (i in 0 until tmArr.length()) {
            val o = tmArr.getJSONObject(i)
            tradeMonthly.add(
                MalaysiaMonthlyTrade(
                    month = o.optString("month", ""),
                    exportsRmB = optNullableDouble(o, "exports_rm_b"),
                    importsRmB = optNullableDouble(o, "imports_rm_b"),
                    balanceRmB = optNullableDouble(o, "balance_rm_b")
                )
            )
        }

        val tsArr = sp.optJSONArray("trade_sitc") ?: JSONArray()
        val tradeSitc = ArrayList<MalaysiaSitcTrade>(tsArr.length())
        for (i in 0 until tsArr.length()) {
            val o = tsArr.getJSONObject(i)
            tradeSitc.add(
                MalaysiaSitcTrade(
                    section = o.optString("section", ""),
                    label = o.optString("label", ""),
                    exportsRmB = optNullableDouble(o, "exports_rm_b"),
                    importsRmB = optNullableDouble(o, "imports_rm_b"),
                    balanceRmB = optNullableDouble(o, "balance_rm_b"),
                    exportSharePct = optNullableDouble(o, "export_share_pct")
                )
            )
        }

        val cdArr = sp.optJSONArray("commodity_drivers") ?: JSONArray()
        val commodityDrivers = ArrayList<MacroCommodityDriver>(cdArr.length())
        for (i in 0 until cdArr.length()) {
            val o = cdArr.getJSONObject(i)
            commodityDrivers.add(
                MacroCommodityDriver(
                    ticker = o.optString("ticker", ""),
                    label = o.optString("label", ""),
                    unit = o.optString("unit", ""),
                    price = optNullableDouble(o, "price"),
                    ret1m = optNullableDouble(o, "ret_1m"),
                    ret3m = optNullableDouble(o, "ret_3m"),
                    ret1y = optNullableDouble(o, "ret_1y"),
                    role = o.optString("role", "")
                )
            )
        }

        return MalaysiaSpotlightData(
            oprRate = optNullableDouble(sp, "opr_rate"),
            oprDate = sp.optString("opr_date", ""),
            oprLastChangeBps = sp.optInt("opr_last_change_bps", 0),
            interbank = interbank,
            bnmFxDate = sp.optString("bnm_fx_date", ""),
            bnmFx = bnmFx,
            latestGdpQuarter = sp.optString("latest_gdp_quarter", ""),
            latestGdpYoy = optNullableDouble(sp, "latest_gdp_yoy"),
            latestGdpQoq = optNullableDouble(sp, "latest_gdp_qoq"),
            gdpQuarterly = gdpQuarterly,
            supplyQuarter = sp.optString("supply_quarter", ""),
            supplySectors = parseSectors(sp.optJSONArray("supply_sectors")),
            demandComponents = parseSectors(sp.optJSONArray("demand_components")),
            latestCpiMonth = sp.optString("latest_cpi_month", ""),
            latestHeadlineCpiYoy = optNullableDouble(sp, "latest_headline_cpi_yoy"),
            latestCoreCpiYoy = optNullableDouble(sp, "latest_core_cpi_yoy"),
            cpiMonthly = cpiMonthly,
            labor = labor,
            ipi = ipi,
            tradeMonth = sp.optString("trade_month", ""),
            tradeExportsRmB = optNullableDouble(sp, "trade_exports_rm_b"),
            tradeImportsRmB = optNullableDouble(sp, "trade_imports_rm_b"),
            tradeBalanceRmB = optNullableDouble(sp, "trade_balance_rm_b"),
            tradeExportsYoyPct = optNullableDouble(sp, "trade_exports_yoy_pct"),
            tradeMonthly = tradeMonthly,
            tradeSitc = tradeSitc,
            commodityDrivers = commodityDrivers,
            reservesUsdB = optNullableDouble(sp, "reserves_usd_b"),
            bisCreditGap = optNullableDouble(sp, "bis_credit_gap")
        )
    }

    private fun parseNews(nw: JSONObject): EconNewsData {
        val fcObj = nw.optJSONObject("focus_counts") ?: JSONObject()
        val fcMap = LinkedHashMap<String, Int>()
        val keys = fcObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            fcMap[k] = fcObj.optInt(k, 0)
        }
        val scObj = nw.optJSONObject("sentiment_counts") ?: JSONObject()
        val itemsArr = nw.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<EconNewsItem>(itemsArr.length())
        for (i in 0 until itemsArr.length()) {
            val o = itemsArr.getJSONObject(i)
            items.add(
                EconNewsItem(
                    title = o.optString("title", ""),
                    source = o.optString("source", ""),
                    publishedAt = o.optString("published_at", ""),
                    focus = o.optString("focus", "Global"),
                    theme = o.optString("theme", "Markets & Fiscal"),
                    sentiment = o.optString("sentiment", "neutral"),
                    url = o.optString("url", "")
                )
            )
        }
        return EconNewsData(
            totalItems = nw.optInt("total_items", items.size),
            focusCounts = fcMap,
            positiveCount = scObj.optInt("positive", 0),
            neutralCount = scObj.optInt("neutral", 0),
            riskCount = scObj.optInt("risk", 0),
            items = items
        )
    }

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun optNullableInt(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v.toInt() else null
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) list.add(arr.optString(i, ""))
        return list
    }

    private fun parseSeriesMap(obj: JSONObject?): Map<String, List<Double?>> {
        if (obj == null) return emptyMap()
        val map = LinkedHashMap<String, List<Double?>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.optJSONArray(k) ?: continue
            val list = ArrayList<Double?>(arr.length())
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) list.add(null)
                else {
                    val v = arr.optDouble(i, Double.NaN)
                    list.add(if (v.isFinite()) v else null)
                }
            }
            map[k] = list
        }
        return map
    }
}
