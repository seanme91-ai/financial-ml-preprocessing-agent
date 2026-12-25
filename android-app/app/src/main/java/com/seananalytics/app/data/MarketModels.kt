package com.seananalytics.app.data

import kotlin.math.abs

data class AssetSpec(
    val id: String,
    val displayName: String,
    val shortName: String,
    val sourceKey: String,
    val invertFromKey: String? = null,
    val unit: String = "",
    val decimals: Int = 2,
    val isRate: Boolean = false
)

enum class AssetClass(
    val displayName: String,
    val subtitle: String,
    val assets: List<AssetSpec>
) {
    EQUITY(
        displayName = "Equity",
        subtitle = "Global equity benchmarks (US, Europe & Asia)",
        assets = listOf(
            AssetSpec("sp500", "S&P 500", "S&P 500", "S&P 500"),
            AssetSpec("dow", "Dow Jones", "Dow", "Dow Jones"),
            AssetSpec("nasdaq", "Nasdaq Composite", "Nasdaq", "Nasdaq Composite"),
            AssetSpec("ftse100", "FTSE 100", "FTSE 100", "FTSE 100"),
            AssetSpec("dax", "DAX", "DAX", "DAX"),
            AssetSpec("nikkei225", "Nikkei 225", "Nikkei", "Nikkei 225"),
            AssetSpec("hsi", "Hang Seng", "Hang Seng", "Hang Seng"),
            AssetSpec("csi300", "CSI 300", "CSI 300", "CSI 300"),
            AssetSpec("shcomp", "Shanghai Composite", "Shanghai", "Shanghai Composite"),
            AssetSpec("sti", "STI", "STI", "STI")
        )
    ),
    BONDS(
        displayName = "Bonds",
        subtitle = "Fixed income & credit ETFs",
        assets = listOf(
            AssetSpec("agg", "US Agg Bond (AGG)", "AGG", "US Agg Bond (AGG)", unit = "USD"),
            AssetSpec("tlt", "US 20+Y Treasury (TLT)", "TLT", "US 20+Y Treasury (TLT)", unit = "USD"),
            AssetSpec("hyg", "US High Yield (HYG)", "HYG", "US High Yield (HYG)", unit = "USD"),
            AssetSpec("bndx", "Global Agg Bond (BNDX)", "BNDX", "Global Agg Bond (BNDX)", unit = "USD")
        )
    ),
    INTEREST_RATES(
        displayName = "Interest Rates",
        subtitle = "Sovereign yields & central bank policy rates (%)",
        assets = listOf(
            AssetSpec("us2y", "US 2Y Yield", "US 2Y", "US 2Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("us10y", "US 10Y Yield", "US 10Y", "US 10Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("us30y", "US 30Y Yield", "US 30Y", "US 30Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("ea10y", "Euro Area 10Y Yield", "EA 10Y", "EA 10Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("uk10y", "UK 10Y Gilt Yield", "UK 10Y", "UK 10Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("jp10y", "Japan 10Y JGB Yield", "JP 10Y", "JP 10Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("ca10y", "Canada 10Y GoC Yield", "CA 10Y", "CA 10Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("fedfunds", "Fed Funds Rate", "Fed Funds", "Fed Funds Rate (pct)", unit = "%", isRate = true),
            AssetSpec("ecb_dep", "ECB Deposit Rate", "ECB Dep", "ECB Deposit Rate (pct)", unit = "%", isRate = true),
            AssetSpec("boj_rate", "BOJ Policy Rate", "BOJ", "BOJ Policy Rate (pct)", unit = "%", isRate = true),
            AssetSpec("sg_sora", "SG SORA", "SG SORA", "SG SORA (pct)", unit = "%", isRate = true),
            AssetSpec("sg10y", "SG 10Y Yield", "SG 10Y", "SG 10Y Yield (pct)", unit = "%", isRate = true),
            AssetSpec("hk_base", "HK Base Rate", "HK Base", "HK Base Rate (pct)", unit = "%", isRate = true),
            AssetSpec("hk_hibor1m", "HK 1M HIBOR", "HK 1M HIBOR", "HK 1M HIBOR (pct)", unit = "%", isRate = true),
            AssetSpec("cn_lpr1y", "China 1Y LPR", "CN 1Y LPR", "China 1Y LPR (pct)", unit = "%", isRate = true),
            AssetSpec("cn_lpr5y", "China 5Y LPR", "CN 5Y LPR", "China 5Y LPR (pct)", unit = "%", isRate = true),
            AssetSpec("cn10y", "China 10Y Yield", "CN 10Y", "China 10Y Yield (pct)", unit = "%", isRate = true)
        )
    ),
    FOREX(
        displayName = "Forex",
        subtitle = "USD base currency (EUR/USD & GBP/USD inverted to USD/EUR & USD/GBP)",
        assets = listOf(
            AssetSpec("usdeur", "USD/EUR", "USD/EUR", "USD/EUR", invertFromKey = "EUR/USD", decimals = 4),
            AssetSpec("usdgbp", "USD/GBP", "USD/GBP", "USD/GBP", invertFromKey = "GBP/USD", decimals = 4),
            AssetSpec("usdjpy", "USD/JPY", "USD/JPY", "USD/JPY", decimals = 2),
            AssetSpec("usdcny", "USD/CNY", "USD/CNY", "USD/CNY", decimals = 4),
            AssetSpec("usdsgd", "USD/SGD", "USD/SGD", "USD/SGD", decimals = 4),
            AssetSpec("usdmyr", "USD/MYR", "USD/MYR", "USD/MYR", decimals = 4),
            AssetSpec("dxy", "US Dollar Index (DXY)", "DXY", "DXY", decimals = 2)
        )
    ),
    METAL(
        displayName = "Metal",
        subtitle = "Precious & industrial metals",
        assets = listOf(
            AssetSpec("gold", "Gold (USD/oz)", "Gold", "Gold (USD/oz)", unit = "USD/oz"),
            AssetSpec("silver", "Silver (USD/oz)", "Silver", "Silver (USD/oz)", unit = "USD/oz"),
            AssetSpec("copper", "Copper (USD/lb)", "Copper", "Copper (USD/lb)", unit = "USD/lb", decimals = 3)
        )
    ),
    AGRI(
        displayName = "Agri",
        subtitle = "Grains, oilseeds & soft commodities",
        assets = listOf(
            AssetSpec("wheat", "Wheat (USc/bu)", "Wheat", "Wheat (USc/bu)", unit = "USc/bu"),
            AssetSpec("corn", "Corn (USc/bu)", "Corn", "Corn (USc/bu)", unit = "USc/bu"),
            AssetSpec("soybeans", "Soybeans (USc/bu)", "Soybeans", "Soybeans (USc/bu)", unit = "USc/bu"),
            AssetSpec("soyoil", "Soybean Oil (USc/lb)", "Soy Oil", "Soybean Oil (USc/lb)", unit = "USc/lb"),
            AssetSpec("soymeal", "Soybean Meal (USD/st)", "Soy Meal", "Soybean Meal (USD/st)", unit = "USD/st"),
            AssetSpec("coffee", "Coffee (USc/lb)", "Coffee", "Coffee (USc/lb)", unit = "USc/lb"),
            AssetSpec("sugar", "Sugar (USc/lb)", "Sugar", "Sugar (USc/lb)", unit = "USc/lb")
        )
    ),
    ENERGY(
        displayName = "Energy",
        subtitle = "Crude oil, refined products & natural gas",
        assets = listOf(
            AssetSpec("wti", "WTI Crude (USD/bbl)", "WTI", "WTI Crude (USD/bbl)", unit = "USD/bbl"),
            AssetSpec("brent", "Brent Crude (USD/bbl)", "Brent", "Brent Crude (USD/bbl)", unit = "USD/bbl"),
            AssetSpec("natgas", "Natural Gas (USD/MMBtu)", "Nat Gas", "Natural Gas (USD/MMBtu)", unit = "USD/MMBtu", decimals = 3),
            AssetSpec("rbob", "RBOB Gasoline (USD/gal)", "RBOB Gas", "RBOB Gasoline (USD/gal)", unit = "USD/gal", decimals = 3),
            AssetSpec("heating_oil", "Heating Oil (USD/gal)", "Heat Oil", "Heating Oil (USD/gal)", unit = "USD/gal", decimals = 3)
        )
    )
}

enum class PriceMode(val label: String) {
    ORIGINAL("Original Price"),
    STANDARDIZED("Standardized (Idx=100)")
}

enum class TimeRange(val label: String, val tradingDays: Int?) {
    M1("1M", 22),
    M3("3M", 65),
    M6("6M", 130),
    Y1("1Y", 252),
    Y3("3Y", 756),
    Y5("5Y", 1260),
    MAX("MAX", null)
}

data class MarketDataset(
    val generatedAt: String,
    val latestDate: String,
    val dates: List<String>,
    val series: Map<String, List<Double?>>,
    val sourceLabel: String = "Live GitHub"
)

data class ComputedAssetSeries(
    val spec: AssetSpec,
    val colorIndex: Int,
    val originalValues: List<Double?>,
    val plotValues: List<Double?>,
    val latestOriginal: Double?,
    val latestPlotted: Double?,
    val periodChangePct: Double?,
    val periodDelta: Double?,
    val isVisible: Boolean
)

object MarketSeriesCalculator {

    /**
     * Resolve raw series for an AssetSpec.
     * For USD-base Forex pairs (USD/EUR, USD/GBP), reads pre-computed inverted key if available,
     * otherwise computes 1.0 / raw_rate directly from EUR/USD or GBP/USD.
     */
    fun resolveOriginalSeries(dataset: MarketDataset, spec: AssetSpec): List<Double?> {
        val direct = dataset.series[spec.sourceKey]
        if (direct != null && direct.size == dataset.dates.size) {
            return direct
        }
        val invertKey = spec.invertFromKey
        if (invertKey != null) {
            val baseSeries = dataset.series[invertKey]
            if (baseSeries != null && baseSeries.size == dataset.dates.size) {
                return baseSeries.map { v ->
                    if (v != null && v.isFinite() && v > 0.0) 1.0 / v else null
                }
            }
        }
        return List(dataset.dates.size) { null }
    }

    /**
     * Build windowed and optionally Indexed-to-100 series for every asset in the selected AssetClass.
     */
    fun buildWindowedSeries(
        dataset: MarketDataset,
        assetClass: AssetClass,
        priceMode: PriceMode,
        timeRange: TimeRange,
        excludedIds: Set<String>
    ): Pair<List<String>, List<ComputedAssetSeries>> {
        val total = dataset.dates.size
        if (total == 0) return emptyList<String>() to emptyList()

        val startIdx = if (timeRange.tradingDays == null) 0 else (total - timeRange.tradingDays).coerceAtLeast(0)
        val datesWindow = dataset.dates.subList(startIdx, total)

        val seriesList = assetClass.assets.mapIndexed { idx, spec ->
            val fullOrig = resolveOriginalSeries(dataset, spec)
            val windowOrig = fullOrig.subList(startIdx, total)

            val firstValid = windowOrig.firstOrNull { it != null && it.isFinite() }
            val firstPositive = windowOrig.firstOrNull { it != null && it.isFinite() && it > 0.01 }
            val latestOrig = windowOrig.lastOrNull { it != null && it.isFinite() }

            val plotVals: List<Double?> = when (priceMode) {
                PriceMode.ORIGINAL -> windowOrig
                PriceMode.STANDARDIZED -> {
                    if (spec.isRate) {
                        // Rates/yields can be 0 or negative: plot percentage-point change vs window start (Δ pp)
                        if (firstValid == null) {
                            List(windowOrig.size) { null }
                        } else {
                            windowOrig.map { v ->
                                if (v != null && v.isFinite()) v - firstValid else null
                            }
                        }
                    } else if (firstPositive == null) {
                        List(windowOrig.size) { null }
                    } else {
                        windowOrig.map { v ->
                            if (v != null && v.isFinite() && v > 0.0) {
                                (v / firstPositive) * 100.0
                            } else {
                                null
                            }
                        }
                    }
                }
            }

            val latestPlotted = plotVals.lastOrNull { it != null && it.isFinite() }
            val pctChange = if (firstPositive != null && latestOrig != null && latestOrig > 0.0) {
                ((latestOrig / firstPositive) - 1.0) * 100.0
            } else {
                null
            }
            val delta = if (firstValid != null && latestOrig != null) {
                latestOrig - firstValid
            } else {
                null
            }

            ComputedAssetSeries(
                spec = spec,
                colorIndex = idx,
                originalValues = windowOrig,
                plotValues = plotVals,
                latestOriginal = latestOrig,
                latestPlotted = latestPlotted,
                periodChangePct = pctChange,
                periodDelta = delta,
                isVisible = spec.id !in excludedIds
            )
        }

        return datesWindow to seriesList
    }

    fun formatValue(value: Double?, spec: AssetSpec, priceMode: PriceMode): String {
        if (value == null || !value.isFinite()) return "—"
        if (priceMode == PriceMode.STANDARDIZED) {
            return if (spec.isRate) {
                String.format(java.util.Locale.US, "%+.2fpp", value)
            } else {
                String.format(java.util.Locale.US, "%.1f", value)
            }
        }
        val formatted = when {
            spec.isRate -> String.format(java.util.Locale.US, "%.2f%%", value)
            spec.decimals >= 4 -> String.format(java.util.Locale.US, "%.4f", value)
            spec.decimals == 3 -> String.format(java.util.Locale.US, "%.3f", value)
            abs(value) >= 1000.0 -> String.format(java.util.Locale.US, "%,.1f", value)
            else -> String.format(java.util.Locale.US, "%.2f", value)
        }
        return formatted
    }

    fun formatAxisTick(value: Double, assetClass: AssetClass, priceMode: PriceMode): String {
        if (priceMode == PriceMode.STANDARDIZED) {
            return if (assetClass == AssetClass.INTEREST_RATES) {
                String.format(java.util.Locale.US, "%+.1fpp", value)
            } else {
                String.format(java.util.Locale.US, "%.0f", value)
            }
        }
        if (assetClass == AssetClass.INTEREST_RATES) {
            return String.format(java.util.Locale.US, "%.1f%%", value)
        }
        val a = abs(value)
        return when {
            a >= 10000.0 -> String.format(java.util.Locale.US, "%.1fk", value / 1000.0)
            a >= 1000.0 -> String.format(java.util.Locale.US, "%.2fk", value / 1000.0)
            a >= 100.0 -> String.format(java.util.Locale.US, "%.0f", value)
            a >= 10.0 -> String.format(java.util.Locale.US, "%.1f", value)
            else -> String.format(java.util.Locale.US, "%.2f", value)
        }
    }
}
