package com.seananalytics.app.data

enum class ReturnDistSortMode(val label: String) {
    BY_CLASS("By Class"),
    PROB_POS_DESC("Best P(>0)"),
    CVAR_WORST("Worst CVaR 5%"),
    SKEW_DESC("Most Right-Skew"),
    VOL_DESC("Highest Vol")
}

data class ReturnDistModelInfo(
    val agent: String = "Agent 8 — Return Distribution Network",
    val architecture: String = "EconMoE-Net v6.1 (7-Regime Variance-Conserving Skewed-t Mixture)",
    val trainedParams: Int = 0,
    val nAssets: Int = 34,
    val nRegimes: Int = 7,
    val nCubatureComponents: Int = 63,
    val varianceConservationRatio: Double = 1.0,
    val sheetId: String = "1dmFyhzVJy3exDBt-u-ACehhk8y02NrNcObLm_cDacMk"
)

data class AssetDistributionItem(
    val asset: String,
    val shortName: String,
    val assetClass: String,
    val unit: String,
    val expected1y: Double,
    val medianP50: Double,
    val condVol1y: Double,
    val skewQ9010: Double,
    val asymRatio: Double,
    val tailNu: Double,
    val stateLam: Double,
    val betweenVarShare: Double,
    val p1: Double,
    val p5: Double,
    val p10: Double,
    val p25: Double,
    val p75: Double,
    val p90: Double,
    val p95: Double,
    val p99: Double,
    val cvar5pct: Double,
    val probPosPct: Double,
    val probDropPct: Double,
    val probGainPct: Double,
    val densityX: List<Double>,
    val densityY: List<Double>
)

data class ReturnDistScenario(
    val key: String,
    val label: String,
    val macroUncertaintyScale: Double,
    val primaryRegime: String,
    val primaryProbPct: Double,
    val secondaryRegime: String,
    val secondaryProbPct: Double,
    val regimeProbabilities: Map<String, Double>,
    val assets: List<AssetDistributionItem>
)

data class ReturnDistBenchmarkRow(
    val suite: String,
    val model: String,
    val nllAll34: Double,
    val crpsTrad31Pct: Double,
    val crpsYields3Bps: Double,
    val pinballP5Trad31: Double,
    val pinballP95Trad31: Double,
    val tailBreachP5Pct: Double,
    val tailBreachP95Pct: Double,
    val cov50Pct: Double,
    val cov90Pct: Double,
    val avgPitKs: Double,
    val avgPitStd: Double
)

data class AssetCalibrationRow(
    val asset: String,
    val column: String,
    val assetClass: String,
    val unit: String,
    val envOnlyNllV5: Double,
    val envOnlyNllV61: Double,
    val envOnlyDNll: Double,
    val envOnlyCrpsV61: Double,
    val envOnlyCov90V61: Double,
    val stage1DNll: Double,
    val stage1DCrps: Double,
    val stage1Cov90V61: Double,
    val oracleDNll: Double,
    val oracleDCrps: Double,
    val oracleCov90V61: Double,
    val oraclePitKsV61: Double
)

data class HistoricalFanSeries(
    val key: String,
    val asset: String,
    val shortName: String,
    val unit: String,
    val cov90Pct: Double,
    val p5: List<Double?>,
    val p25: List<Double?>,
    val p50: List<Double?>,
    val p75: List<Double?>,
    val p95: List<Double?>,
    val actual: List<Double?>
)

data class ReturnDistDataset(
    val generatedAt: String,
    val latestDate: String,
    val modelInfo: ReturnDistModelInfo,
    val consensusLabel: String,
    val scenarioOrder: List<String>,
    val scenarios: Map<String, ReturnDistScenario>,
    val benchmarks: List<ReturnDistBenchmarkRow>,
    val perAssetCalibration: List<AssetCalibrationRow>,
    val historicalFanDates: List<String>,
    val historicalFans: Map<String, HistoricalFanSeries>,
    val sourceLabel: String = "Live GitHub"
)

object ReturnDistFilterHelper {

    fun filterAndSort(
        items: List<AssetDistributionItem>,
        filter: RegimeAssetFilter,
        sortMode: ReturnDistSortMode
    ): List<AssetDistributionItem> {
        val filtered = when (filter) {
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
        return when (sortMode) {
            ReturnDistSortMode.BY_CLASS -> filtered
            ReturnDistSortMode.PROB_POS_DESC -> filtered.sortedByDescending { it.probPosPct }
            ReturnDistSortMode.CVAR_WORST -> filtered.sortedBy {
                if (it.unit == "bps") it.cvar5pct / 10.0 else it.cvar5pct
            }
            ReturnDistSortMode.SKEW_DESC -> filtered.sortedByDescending { it.skewQ9010 }
            ReturnDistSortMode.VOL_DESC -> filtered.sortedByDescending {
                if (it.unit == "bps") it.condVol1y / 10.0 else it.condVol1y
            }
        }
    }

    fun isQuantileMonotone(item: AssetDistributionItem): Boolean {
        return item.cvar5pct <= item.p5 + 0.05 &&
            item.p5 <= item.p10 + 1e-6 &&
            item.p10 <= item.p25 + 1e-6 &&
            item.p25 <= item.medianP50 + 1e-6 &&
            item.medianP50 <= item.p75 + 1e-6 &&
            item.p75 <= item.p90 + 1e-6 &&
            item.p90 <= item.p95 + 1e-6
    }

    fun computeIqrWidth(item: AssetDistributionItem): Double = item.p75 - item.p25

    fun compute90RangeWidth(item: AssetDistributionItem): Double = item.p95 - item.p5
}
