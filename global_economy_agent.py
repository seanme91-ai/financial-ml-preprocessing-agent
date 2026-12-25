"""
Agent 10: Global & Malaysia Economic Conditions Intelligence Pipeline
=====================================================================
Standalone, zero-API-key, strictly causal daily macroeconomic intelligence agent
monitoring economic health, business cycle regimes, inflation & central bank policy,
external/fiscal resilience, financial markets, live Malaysia official telemetry
(DOSM + Bank Negara Malaysia), and global macro news across 12 major economies.

Major Economies Covered (12):
  - Malaysia (MY) — Flagship Spotlight (DOSM Quarterly GDP/Sectors/CPI/Jobs/IPI/Trade + BNM OPR/FX/Interbank)
  - United States (US), China (CN), Euro Area (EU), Japan (JP), India (IN),
    United Kingdom (GB), Germany (DE), Singapore (SG), Indonesia (ID),
    South Korea (KR), Australia (AU)

100% Free, Zero-API-Key Live Public Data Sources:
  1. World Bank Open Data API v2 (`api.worldbank.org`): 10Y annual Real GDP growth,
     Nominal GDP, GDP/capita, CPI, Unemployment, Current Account % GDP, Fiscal Balance,
     Exports % GDP, Fixed Investment (GFCF % GDP), FX Reserves (USD & Import Months),
     Manufacturing % GDP.
  2. Bank for International Settlements SDMX API (`stats.bis.org`): Monthly Central Bank
     Policy Rates (`WS_CBPOL`), Monthly Headline CPI (`WS_LONG_CPI`), Monthly Real Effective
     Exchange Rates (`WS_EER`), Quarterly Real Property Prices (`WS_SPP`), Quarterly
     Credit-to-GDP Gap (`WS_CREDIT_GAP`), Quarterly Gov Debt & Private Credit % GDP (`WS_TC`).
  3. Bank Negara Malaysia Official Open API (`api.bnm.gov.my`): Live OPR & MPC decision,
     Interbank Money Market Rates (O/N, 1W, 1M), Official BNM FX Rates (USD/SGD/EUR/CNY/JPY/GBP/IDR/AUD).
  4. OpenDOSM — Department of Statistics Malaysia (`api.data.gov.my`): Live Quarterly Real GDP
     (Headline + 6 Supply Sectors + 6 Expenditure Components), Monthly Headline & Core CPI,
     Monthly Labour Force (Unemployment & Participation), Monthly Industrial Production Index (IPI),
     Monthly External Trade by SITC Section (E&E Machinery, Fuels/O&G, Palm Oil/Veg Oils, Chemicals).
  5. Yahoo Finance (`yfinance`): 5Y daily national benchmark equity indices, FX rates vs USD + DXY,
     USD country ETFs & global/Malaysia export commodity drivers (Brent Crude, Copper, Gold, SOX Semis).
  6. Agent 2 Local Preprocessed Data (`data/processed/Preprocessed_Data.csv`): 7-country sovereign
     yield curves (2Y, 10Y, 2s10s slope, spread vs US 10Y) & policy benchmarks (SG SORA, Fed, ECB, BOJ, LPR).
  7. Live Global & Malaysia Macro News Radar (9 RSS feeds): CNBC Economy, Channel News Asia,
     Financial Times Global Economy, BBC Business, Free Malaysia Today Business, Malay Mail Money,
     MarketWatch, Federal Reserve Press, ECB Press.

Outputs:
  - 6 formatted CSV tabs + heatmaps + 6 native charts (optional Google Sheet `GLOBAL_ECON_SHEET_ID`)
  - Compact `data/global_economy/global_economy.json` feed published to GitHub `data` branch for
    the SeanAnalytics Android app (Tab 5: Economy).

Usage:
  py global_economy_agent.py --skip-upload --sync-android-fallback
  py global_economy_agent.py --skip-fetch --skip-upload
  py global_economy_agent.py --backend webapp
"""

from __future__ import annotations

import argparse
import csv
import email.utils
import html
import io
import json
import math
import os
import re
import shutil
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd
import yfinance as yf

import macro_regime_network as mrn

BASE_DIR = Path(__file__).resolve().parent
mrn.load_dotenv(BASE_DIR / ".env")

DEFAULT_DEST_ID = (
    os.environ.get("GLOBAL_ECON_SHEET_ID")
    or "1znxRs3bddw1tFP7ePfYYPT9KlO-0YCvMKIjG6H7GMpc"
).strip()
USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
)

SUBHEADER_TOKENS = {
    "Metric",
    "Country",
    "Code",
    "Region",
    "Sector",
    "Component",
    "SITC_Section",
    "Currency",
    "Driver",
    "Date",
    "Published",
    "Tab_Name",
    "Takeaway_#",
    "Central_Bank",
}


# =============================================================================
# 1. COUNTRY UNIVERSE, DATA SPECIFICATIONS & TAXONOMY
# =============================================================================


@dataclass(frozen=True)
class CountrySpec:
    code: str            # ISO2 / app ID (MY, US, CN, EU, JP, IN, GB, DE, SG, ID, KR, AU)
    wb_code: str         # World Bank ISO3 / aggregate code
    bis_code: str        # BIS REF_AREA code (XM for Euro Area)
    name: str
    short_name: str
    flag: str
    region: str          # ASEAN, Asia-Pacific, Americas, Europe
    group: str           # DM or EM
    currency: str
    central_bank: str
    policy_rate_name: str
    cpi_target_mid: float
    equity_ticker: str
    equity_name: str
    etf_ticker: str
    fx_ticker: str | None        # Yahoo Finance FX ticker (None for US -> uses DXY)
    fx_quote_label: str          # e.g. USD/MYR or EUR/USD
    fx_is_usd_per_local: bool    # True for EUR/USD, GBP/USD, AUD/USD; False for USD/MYR etc.
    agent2_yield_prefix: str | None  # Prefix in Agent 2 Preprocessed_Data.csv
    agent2_policy_col: str | None


COUNTRIES: list[CountrySpec] = [
    CountrySpec(
        code="MY", wb_code="MYS", bis_code="MY",
        name="Malaysia", short_name="Malaysia", flag="\U0001F1F2\U0001F1FE",
        region="ASEAN", group="EM", currency="MYR",
        central_bank="Bank Negara Malaysia (BNM)", policy_rate_name="OPR",
        cpi_target_mid=2.0,
        equity_ticker="^KLSE", equity_name="FBM KLCI", etf_ticker="EWM",
        fx_ticker="MYR=X", fx_quote_label="USD/MYR", fx_is_usd_per_local=False,
        agent2_yield_prefix=None, agent2_policy_col=None,
    ),
    CountrySpec(
        code="US", wb_code="USA", bis_code="US",
        name="United States", short_name="US", flag="\U0001F1FA\U0001F1F8",
        region="Americas", group="DM", currency="USD",
        central_bank="Federal Reserve", policy_rate_name="Fed Funds",
        cpi_target_mid=2.0,
        equity_ticker="^GSPC", equity_name="S&P 500", etf_ticker="SPY",
        fx_ticker="DX-Y.NYB", fx_quote_label="DXY Index", fx_is_usd_per_local=True,
        agent2_yield_prefix="US", agent2_policy_col="Fed Funds Rate (pct)",
    ),
    CountrySpec(
        code="CN", wb_code="CHN", bis_code="CN",
        name="China", short_name="China", flag="\U0001F1E8\U0001F1F3",
        region="Asia-Pacific", group="EM", currency="CNY",
        central_bank="PBOC", policy_rate_name="1Y LPR",
        cpi_target_mid=2.0,
        equity_ticker="000001.SS", equity_name="Shanghai Comp", etf_ticker="MCHI",
        fx_ticker="CNY=X", fx_quote_label="USD/CNY", fx_is_usd_per_local=False,
        agent2_yield_prefix="China", agent2_policy_col="China 1Y LPR (pct)",
    ),
    CountrySpec(
        code="SG", wb_code="SGP", bis_code="SG",
        name="Singapore", short_name="Singapore", flag="\U0001F1F8\U0001F1EC",
        region="ASEAN", group="DM", currency="SGD",
        central_bank="MAS", policy_rate_name="SORA",
        cpi_target_mid=2.0,
        equity_ticker="^STI", equity_name="STI", etf_ticker="EWS",
        fx_ticker="SGD=X", fx_quote_label="USD/SGD", fx_is_usd_per_local=False,
        agent2_yield_prefix="SG", agent2_policy_col="SG SORA (pct)",
    ),
    CountrySpec(
        code="EU", wb_code="EMU", bis_code="XM",
        name="Euro Area", short_name="Euro Area", flag="\U0001F1EA\U0001F1FA",
        region="Europe", group="DM", currency="EUR",
        central_bank="ECB", policy_rate_name="ECB Deposit",
        cpi_target_mid=2.0,
        equity_ticker="^STOXX50E", equity_name="Euro Stoxx 50", etf_ticker="VGK",
        fx_ticker="EURUSD=X", fx_quote_label="EUR/USD", fx_is_usd_per_local=True,
        agent2_yield_prefix="EA", agent2_policy_col="ECB Deposit Rate (pct)",
    ),
    CountrySpec(
        code="JP", wb_code="JPN", bis_code="JP",
        name="Japan", short_name="Japan", flag="\U0001F1EF\U0001F1F5",
        region="Asia-Pacific", group="DM", currency="JPY",
        central_bank="Bank of Japan (BOJ)", policy_rate_name="BOJ Rate",
        cpi_target_mid=2.0,
        equity_ticker="^N225", equity_name="Nikkei 225", etf_ticker="EWJ",
        fx_ticker="JPY=X", fx_quote_label="USD/JPY", fx_is_usd_per_local=False,
        agent2_yield_prefix="JP", agent2_policy_col="BOJ Policy Rate (pct)",
    ),
    CountrySpec(
        code="IN", wb_code="IND", bis_code="IN",
        name="India", short_name="India", flag="\U0001F1EE\U0001F1F3",
        region="Asia-Pacific", group="EM", currency="INR",
        central_bank="Reserve Bank of India (RBI)", policy_rate_name="Repo Rate",
        cpi_target_mid=4.0,
        equity_ticker="^BSESN", equity_name="BSE Sensex", etf_ticker="INDA",
        fx_ticker="INR=X", fx_quote_label="USD/INR", fx_is_usd_per_local=False,
        agent2_yield_prefix=None, agent2_policy_col=None,
    ),
    CountrySpec(
        code="ID", wb_code="IDN", bis_code="ID",
        name="Indonesia", short_name="Indonesia", flag="\U0001F1EE\U0001F1E9",
        region="ASEAN", group="EM", currency="IDR",
        central_bank="Bank Indonesia (BI)", policy_rate_name="BI Rate",
        cpi_target_mid=2.5,
        equity_ticker="^JKSE", equity_name="IDX Composite", etf_ticker="EIDO",
        fx_ticker="IDR=X", fx_quote_label="USD/IDR", fx_is_usd_per_local=False,
        agent2_yield_prefix=None, agent2_policy_col=None,
    ),
    CountrySpec(
        code="KR", wb_code="KOR", bis_code="KR",
        name="South Korea", short_name="S. Korea", flag="\U0001F1F0\U0001F1F7",
        region="Asia-Pacific", group="DM", currency="KRW",
        central_bank="Bank of Korea (BoK)", policy_rate_name="Base Rate",
        cpi_target_mid=2.0,
        equity_ticker="^KS11", equity_name="KOSPI", etf_ticker="EWY",
        fx_ticker="KRW=X", fx_quote_label="USD/KRW", fx_is_usd_per_local=False,
        agent2_yield_prefix=None, agent2_policy_col=None,
    ),
    CountrySpec(
        code="GB", wb_code="GBR", bis_code="GB",
        name="United Kingdom", short_name="UK", flag="\U0001F1EC\U0001F1E7",
        region="Europe", group="DM", currency="GBP",
        central_bank="Bank of England (BoE)", policy_rate_name="Bank Rate",
        cpi_target_mid=2.0,
        equity_ticker="^FTSE", equity_name="FTSE 100", etf_ticker="EWU",
        fx_ticker="GBPUSD=X", fx_quote_label="GBP/USD", fx_is_usd_per_local=True,
        agent2_yield_prefix="UK", agent2_policy_col=None,
    ),
    CountrySpec(
        code="DE", wb_code="DEU", bis_code="DE",
        name="Germany", short_name="Germany", flag="\U0001F1E9\U0001F1EA",
        region="Europe", group="DM", currency="EUR",
        central_bank="ECB (Eurosystem)", policy_rate_name="ECB Deposit",
        cpi_target_mid=2.0,
        equity_ticker="^GDAXI", equity_name="DAX", etf_ticker="EWG",
        fx_ticker="EURUSD=X", fx_quote_label="EUR/USD", fx_is_usd_per_local=True,
        agent2_yield_prefix="EA", agent2_policy_col="ECB Deposit Rate (pct)",
    ),
    CountrySpec(
        code="AU", wb_code="AUS", bis_code="AU",
        name="Australia", short_name="Australia", flag="\U0001F1E6\U0001F1FA",
        region="Asia-Pacific", group="DM", currency="AUD",
        central_bank="Reserve Bank of Australia (RBA)", policy_rate_name="Cash Rate",
        cpi_target_mid=2.5,
        equity_ticker="^AXJO", equity_name="ASX 200", etf_ticker="EWA",
        fx_ticker="AUDUSD=X", fx_quote_label="AUD/USD", fx_is_usd_per_local=True,
        agent2_yield_prefix=None, agent2_policy_col=None,
    ),
]

COUNTRY_BY_CODE = {c.code: c for c in COUNTRIES}
COUNTRY_BY_WB = {c.wb_code: c for c in COUNTRIES}
COUNTRY_BY_BIS = {c.bis_code: c for c in COUNTRIES}

WB_INDICATORS: dict[str, str] = {
    "gdp_growth": "NY.GDP.MKTP.KD.ZG",
    "gdp_nominal_usd": "NY.GDP.MKTP.CD",
    "gdp_per_capita": "NY.GDP.PCAP.CD",
    "cpi_yoy": "FP.CPI.TOTL.ZG",
    "unemployment": "SL.UEM.TOTL.ZS",
    "current_account_gdp": "BN.CAB.XOKA.GD.ZS",
    "gov_debt_gdp": "GC.DOD.TOTL.GD.ZS",
    "fiscal_balance_gdp": "GC.NLD.TOTL.GD.ZS",
    "exports_gdp": "NE.EXP.GNFS.ZS",
    "gfcf_gdp": "NE.GDI.FTOT.ZS",
    "reserves_usd": "FI.RES.TOTL.CD",
    "reserves_months": "FI.RES.TOTL.MO",
    "manufacturing_gdp": "NV.IND.MANF.ZS",
}

COMMODITY_DRIVERS: list[tuple[str, str, str, str]] = [
    ("BZ=F", "Brent Crude Oil", "USD/bbl", "Energy & Malaysia O&G fiscal/export revenue"),
    ("HG=F", "Copper Futures", "USD/lb", "Global industrial capex & China manufacturing cycle"),
    ("^SOX", "PHLX Semiconductor", "Index", "Global tech cycle & Malaysia/KR/TW E&E exports"),
    ("GC=F", "Gold Spot", "USD/oz", "Global inflation hedge, real rate & geopolitical gauge"),
]

DOSM_SUPPLY_LABELS: dict[str, str] = {
    "p5": "Services",
    "p3": "Manufacturing",
    "p1": "Agriculture",
    "p2": "Mining & Quarrying",
    "p4": "Construction",
    "p6": "Import Duties",
}

DOSM_DEMAND_LABELS: dict[str, str] = {
    "e1": "Private Consumption",
    "e2": "Govt Consumption",
    "e3": "Fixed Investment (GFCF)",
    "e4": "Change in Stocks",
    "e5": "Exports (G&S)",
    "e6": "Imports (G&S, less)",
}

DOSM_SITC_LABELS: dict[str, str] = {
    "7": "Machinery & E&E",
    "3": "Mineral Fuels & O&G",
    "8": "Misc Manufactured",
    "6": "Manufactured Goods",
    "5": "Chemicals",
    "4": "Palm Oil & Veg Oils",
    "0": "Food & Live Animals",
    "2": "Crude Materials",
    "9": "Other Transactions",
    "1": "Beverages & Tobacco",
}

MACRO_NEWS_FEEDS: list[tuple[str, str, str]] = [
    # (source_name, url, default_focus)
    ("Free Malaysia Today", "https://www.freemalaysiatoday.com/category/business/feed/", "Malaysia"),
    ("Malay Mail Money", "https://www.malaymail.com/feed/rss/money", "Malaysia"),
    ("CNA Business", "https://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=6936", "Asia & ASEAN"),
    ("CNBC Economy", "https://search.cnbc.com/rs/search/combinedcms/view.xml?partnerId=wrss01&id=20910258", "US"),
    ("FT Global Economy", "https://www.ft.com/global-economy?format=rss", "Global"),
    ("BBC Business", "https://feeds.bbci.co.uk/news/business/rss.xml", "Global"),
    ("MarketWatch", "https://feeds.content.dowjones.io/public/rss/mw_topstories", "US"),
    ("Federal Reserve", "https://www.federalreserve.gov/feeds/press_all.xml", "Central Banks"),
    ("ECB Press", "https://www.ecb.europa.eu/rss/press.html", "Central Banks"),
]

MACRO_RELEVANCE_KEYWORDS = (
    "economy", "economic", "gdp", "inflation", "cpi", "interest rate", "rate cut", "rate hike",
    "central bank", "fed", "federal reserve", "ecb", "boj", "bnm", "bank negara", "opr", "mas",
    "pboc", "rbi", "rba", "boe", "recession", "growth", "tariff", "trade", "export", "import",
    "ringgit", "myr", "bursa", "klci", "malaysia", "singapore", "asean", "china", "japan", "yen",
    "euro", "dollar", "bond", "yield", "treasury", "fiscal", "budget", "deficit", "debt",
    "unemployment", "jobs", "payroll", "manufacturing", "pmi", "palm oil", "semiconductor", "oil",
    "commodity", "imf", "world bank", "stimulus", "subsidy", "dosm", "indonesia", "india", "korea",
)

POSITIVE_ECON_WORDS = (
    "growth", "expand", "expands", "surge", "rebound", "boost", "strong", "resilient", "beat",
    "beats", "record", "surplus", "ease", "eases", "cooling inflation", "disinflation", "upgrade",
    "rally", "strengthens", "gains", "invest", "investment", "outperform", "recovery", "boom",
    "higher exports", "jobs gain", "optimism", "stabilises", "stabilizes",
)

RISK_ECON_WORDS = (
    "recession", "slowdown", "slump", "contraction", "shrink", "inflation surge", "tariff",
    "trade war", "deficit", "debt crisis", "downgrade", "warn", "warning", "risk", "selloff",
    "sell-off", "plunge", "tumble", "weak", "weakens", "depreciat", "stagflation", "layoff",
    "unemployment rises", "default", "crisis", "shock", "headwind", "sanction", "strain",
    "deflation", "pressure", "volatile", "hike", "hawkish",
)


# =============================================================================
# 2. NUMERIC & HTTP UTILITIES
# =============================================================================


def clamp(v: float, lo: float = 0.0, hi: float = 100.0) -> float:
    if not math.isfinite(v):
        return lo
    return max(lo, min(hi, v))


def safe_float(val: Any) -> float | None:
    if val is None:
        return None
    try:
        fv = float(val)
        return fv if math.isfinite(fv) else None
    except (TypeError, ValueError):
        return None


def r2(val: float | None, dec: int = 2) -> float | None:
    if val is None or not math.isfinite(val):
        return None
    return round(float(val), dec)


def fmt_v(val: Any, spec: str = ".1f", suffix: str = "") -> str:
    fv = safe_float(val)
    if fv is None:
        return "N/A"
    return f"{format(fv, spec)}{suffix}"


def fetch_text(
    url: str,
    timeout: int = 14,
    extra_headers: dict[str, str] | None = None,
    retries: int = 2,
) -> str:
    headers = {"User-Agent": USER_AGENT, "Accept": "*/*"}
    if extra_headers:
        headers.update(extra_headers)
    last_err: Exception | None = None
    for attempt in range(retries + 1):
        try:
            req = urllib.request.Request(url, headers=headers)
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read().decode("utf-8", errors="replace")
        except urllib.error.HTTPError as exc:
            last_err = exc
            if exc.code in (429, 500, 502, 503, 504) and attempt < retries:
                time.sleep(1.5 * (attempt + 1))
                continue
            raise
        except Exception as exc:
            last_err = exc
            if attempt < retries:
                time.sleep(1.2 * (attempt + 1))
                continue
            raise
    raise RuntimeError(f"fetch_text failed for {url}: {last_err}")


def clean_html_text(raw: str) -> str:
    txt = html.unescape(raw or "")
    txt = re.sub(r"<[^>]+>", " ", txt)
    txt = re.sub(r"\s+", " ", txt).strip()
    return txt


def iso_date_to_quarter(iso_str: str) -> str:
    if not iso_str or len(iso_str) < 7:
        return iso_str
    yr = iso_str[:4]
    mo = int(iso_str[5:7])
    q = (mo - 1) // 3 + 1
    return f"{yr}-Q{q}"


def linear_score(val: float | None, lo: float, hi: float, default: float = 50.0) -> float:
    if val is None or not math.isfinite(val):
        return default
    if abs(hi - lo) < 1e-9:
        return default
    return clamp((val - lo) / (hi - lo) * 100.0, 0.0, 100.0)


def tent_score(val: float | None, opt_lo: float, opt_hi: float, bad_lo: float, bad_hi: float, default: float = 50.0) -> float:
    """100 inside [opt_lo, opt_hi], linearly falling to 0 at bad_lo / bad_hi."""
    if val is None or not math.isfinite(val):
        return default
    if opt_lo <= val <= opt_hi:
        return 100.0
    if val < opt_lo:
        return clamp((val - bad_lo) / max(1e-6, opt_lo - bad_lo) * 100.0, 0.0, 100.0)
    return clamp((bad_hi - val) / max(1e-6, bad_hi - opt_hi) * 100.0, 0.0, 100.0)


# =============================================================================
# 3. LIVE DATA FETCHERS (WORLD BANK, BIS, BNM, DOSM, YAHOO, AGENT 2, NEWS)
# =============================================================================


def fetch_world_bank_data(cache_dir: Path, skip_fetch: bool) -> dict[str, dict[str, dict[str, float]]]:
    """
    Returns nested dict: wb[metric_key][country_code][year_str] = float.
    Fetches last 11 observations (approx 2015-2025/26) for all 12 countries in parallel.
    """
    cache_path = cache_dir / "world_bank_macro.json"
    if skip_fetch and cache_path.exists():
        data = json.loads(cache_path.read_text(encoding="utf-8"))
        print(f"  [cache] Loaded World Bank macro ({len(data)} indicators)", flush=True)
        return data

    wb_codes_str = ";".join(c.wb_code for c in COUNTRIES)
    out: dict[str, dict[str, dict[str, float]]] = {}
    if cache_path.exists():
        try:
            out = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            out = {}

    def _one(item: tuple[str, str]) -> tuple[str, dict[str, dict[str, float]] | None]:
        key, ind = item
        url = (
            f"https://api.worldbank.org/v2/country/{wb_codes_str}/indicator/{ind}"
            "?format=json&mrv=12&per_page=300"
        )
        try:
            raw = json.loads(fetch_text(url, timeout=16))
            rows = raw[1] if isinstance(raw, list) and len(raw) > 1 and raw[1] else []
            per_cty: dict[str, dict[str, float]] = {}
            for r in rows:
                wb_c = str(r.get("countryiso3code") or "")
                spec = COUNTRY_BY_WB.get(wb_c)
                if not spec:
                    continue
                val = safe_float(r.get("value"))
                yr = str(r.get("date") or "")[:4]
                if val is not None and yr.isdigit():
                    per_cty.setdefault(spec.code, {})[yr] = val
            return key, per_cty if per_cty else None
        except Exception:
            return key, None

    ok_count = 0
    with ThreadPoolExecutor(max_workers=8) as ex:
        for key, res in ex.map(_one, WB_INDICATORS.items()):
            if res is not None:
                out[key] = res
                ok_count += 1

    print(f"  World Bank API v2: {ok_count}/{len(WB_INDICATORS)} macro indicators updated", flush=True)
    if ok_count > 0:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps({k: v for k, v in out.items() if k != "_fallback_meta"}), encoding="utf-8")
    return out


def fetch_bis_data(cache_dir: Path, skip_fetch: bool) -> dict[str, dict[str, dict[str, float]]]:
    """
    Fetch official BIS SDMX monthly & quarterly macro series across all 12 economies:
      - cbpol: Monthly Central Bank Policy Rate (%) [60m]
      - cpi_yoy: Monthly Headline CPI YoY (%) [60m]
      - reer: Monthly Broad Real Effective Exchange Rate [60m]
      - spp_yoy: Quarterly Real Residential Property Prices YoY (%) [12q]
      - credit_gap: Quarterly Private Credit-to-GDP Gap (pp) [12q]
      - gov_debt_gdp: Quarterly General Government Debt (% GDP) [12q]
      - priv_credit_gdp: Quarterly Private Non-Financial Credit (% GDP) [12q]
    """
    cache_path = cache_dir / "bis_macro.json"
    if skip_fetch and cache_path.exists():
        data = json.loads(cache_path.read_text(encoding="utf-8"))
        print(f"  [cache] Loaded BIS SDMX macro ({len(data)} datasets)", flush=True)
        return data

    bis_codes = "+".join(c.bis_code for c in COUNTRIES)
    endpoints = {
        "cbpol": f"https://stats.bis.org/api/v1/data/WS_CBPOL/M.{bis_codes}?lastNObservations=66&format=csv",
        "cpi_yoy": f"https://stats.bis.org/api/v1/data/WS_LONG_CPI/M.{bis_codes}.771?lastNObservations=66&format=csv",
        "reer": f"https://stats.bis.org/api/v1/data/WS_EER/M.R.B.{bis_codes}?lastNObservations=66&format=csv",
        "spp_yoy": f"https://stats.bis.org/api/v1/data/WS_SPP/Q.{bis_codes}.R.771?lastNObservations=12&format=csv",
        "credit_gap": f"https://stats.bis.org/api/v1/data/WS_CREDIT_GAP/Q.{bis_codes}.P.A.C?lastNObservations=12&format=csv",
        "gov_debt_nom": f"https://stats.bis.org/api/v1/data/WS_TC/Q.{bis_codes}.G.A.N.770.A?lastNObservations=12&format=csv",
        "gov_debt_mkt": f"https://stats.bis.org/api/v1/data/WS_TC/Q.{bis_codes}.G.A.M.770.A?lastNObservations=12&format=csv",
        "priv_credit_gdp": f"https://stats.bis.org/api/v1/data/WS_TC/Q.{bis_codes}.P.A.M.770.A?lastNObservations=12&format=csv",
    }

    out: dict[str, dict[str, dict[str, float]]] = {}
    if cache_path.exists():
        try:
            out = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            out = {}

    def _one(item: tuple[str, str]) -> tuple[str, dict[str, dict[str, float]] | None]:
        key, url = item
        try:
            txt = fetch_text(url, timeout=22, retries=3)
            df = pd.read_csv(io.StringIO(txt))
            area_col = "REF_AREA" if "REF_AREA" in df.columns else "BORROWERS_CTY"
            if area_col not in df.columns or "TIME_PERIOD" not in df.columns or "OBS_VALUE" not in df.columns:
                return key, None
            df["OBS_VALUE"] = pd.to_numeric(df["OBS_VALUE"], errors="coerce")
            df = df.dropna(subset=["OBS_VALUE"])
            per_cty: dict[str, dict[str, float]] = {}
            for _, row in df.iterrows():
                bcode = str(row[area_col]).strip()
                spec = COUNTRY_BY_BIS.get(bcode)
                if not spec:
                    continue
                tp = str(row["TIME_PERIOD"]).strip()
                per_cty.setdefault(spec.code, {})[tp] = float(row["OBS_VALUE"])
            return key, per_cty if per_cty else None
        except Exception:
            return key, None

    ok_count = 0
    with ThreadPoolExecutor(max_workers=3) as ex:
        for key, res in ex.map(_one, endpoints.items()):
            if res is not None:
                out[key] = res
                ok_count += 1

    # Fallback hydration from bundled Android snapshot for any missing BIS dataset (full or partial outage)
    bis_fallback_keys: list[str] = []
    if ok_count < len(endpoints):
        fb_path = BASE_DIR / "android-app" / "app" / "src" / "main" / "assets" / "global_economy_fallback.json"
        if fb_path.exists():
            try:
                fb = json.loads(fb_path.read_text(encoding="utf-8"))
                fb_date = str(fb.get("generated_at") or fb.get("latest_date") or "")[:10]
                ts = fb.get("time_series") or {}
                for ts_date_k, ts_map_k, bis_k in (
                    ("cpi_dates", "cpi_yoy", "cpi_yoy"),
                    ("policy_dates", "policy_rates", "cbpol"),
                    ("reer_dates", "reer", "reer"),
                ):
                    if bis_k in out:
                        continue
                    dates = ts.get(ts_date_k) or []
                    smap = ts.get(ts_map_k) or {}
                    per_cty: dict[str, dict[str, float]] = {}
                    for cc, arr in smap.items():
                        for d_str, v in zip(dates, arr):
                            fv = safe_float(v)
                            if fv is not None and d_str:
                                per_cty.setdefault(cc, {})[str(d_str)[:7]] = fv
                    if per_cty:
                        out[bis_k] = per_cty
                        bis_fallback_keys.append(bis_k)
                for c_rec in fb.get("countries") or []:
                    cc = c_rec.get("code")
                    if not cc:
                        continue
                    for c_field, bis_k, tp_field in (
                        ("gov_debt_gdp", "gov_debt_gdp", "gov_debt_as_of"),
                        ("private_credit_gdp", "priv_credit_gdp", "gov_debt_as_of"),
                        ("credit_gap_pp", "credit_gap", "gov_debt_as_of"),
                        ("property_yoy_pct", "spp_yoy", None),
                    ):
                        if bis_k in out and cc in out[bis_k]:
                            continue
                        fv = safe_float(c_rec.get(c_field))
                        tp = str(c_rec.get(tp_field) or f"snapshot:{fb_date}") if tp_field else f"snapshot:{fb_date}"
                        if fv is not None:
                            out.setdefault(bis_k, {}).setdefault(cc, {})[tp] = fv
                            if bis_k not in bis_fallback_keys:
                                bis_fallback_keys.append(bis_k)
                if bis_fallback_keys:
                    out["_fallback_meta"] = {"used": True, "snapshot_date": fb_date, "datasets": bis_fallback_keys}
                    print(f"  [fallback] Hydrated missing BIS datasets {bis_fallback_keys} from snapshot ({fb_date}).", flush=True)
            except Exception as exc:
                print(f"  [warn] Could not hydrate BIS fallback: {exc}", flush=True)

    # Merge nominal + market gov debt into unified gov_debt_gdp (prefer nominal where present, else market)
    merged_gov: dict[str, dict[str, float]] = {}
    for c in COUNTRIES:
        nom = out.get("gov_debt_nom", {}).get(c.code, {})
        mkt = out.get("gov_debt_mkt", {}).get(c.code, {})
        if nom:
            merged_gov[c.code] = nom
        elif mkt:
            merged_gov[c.code] = mkt
    if merged_gov:
        out["gov_debt_gdp"] = merged_gov

    # Germany shares Euro Area ECB policy rate since 1999
    if "cbpol" in out and "EU" in out["cbpol"]:
        out["cbpol"]["DE"] = dict(out["cbpol"]["EU"])

    print(f"  BIS SDMX API: {ok_count}/{len(endpoints)} official datasets updated", flush=True)
    if ok_count > 0:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps({k: v for k, v in out.items() if k != "_fallback_meta"}), encoding="utf-8")
    return out


def fetch_malaysia_official_data(cache_dir: Path, skip_fetch: bool) -> dict[str, Any]:
    """
    Fetch live official Malaysia macroeconomic telemetry from:
      - Bank Negara Malaysia (api.bnm.gov.my): OPR, Interbank Rates, Official FX table
      - OpenDOSM (api.data.gov.my): Quarterly Real GDP (total, supply sectors, demand),
        Monthly Headline & Core CPI, Monthly Labor Force, Monthly IPI, Monthly External Trade by SITC.
    """
    cache_path = cache_dir / "malaysia_official.json"
    if skip_fetch and cache_path.exists():
        data = json.loads(cache_path.read_text(encoding="utf-8"))
        print("  [cache] Loaded Malaysia official telemetry (BNM + OpenDOSM)", flush=True)
        return data

    cached: dict[str, Any] = {}
    if cache_path.exists():
        try:
            cached = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            cached = {}

    bnm_hdr = {"Accept": "application/vnd.BNM.API.v1+json"}
    jobs: list[tuple[str, str, dict[str, str] | None]] = [
        ("bnm_opr", "https://api.bnm.gov.my/public/opr", bnm_hdr),
        ("bnm_ir", "https://api.bnm.gov.my/public/interest-rate", bnm_hdr),
        ("bnm_fx", "https://api.bnm.gov.my/public/exchange-rate", bnm_hdr),
        ("dosm_gdp", "https://api.data.gov.my/data-catalogue?id=gdp_qtr_real&sort=-date&limit=96", None),
        ("dosm_supply", "https://api.data.gov.my/data-catalogue?id=gdp_qtr_real_supply&sort=-date&limit=42", None),
        ("dosm_demand", "https://api.data.gov.my/data-catalogue?id=gdp_qtr_real_demand&sort=-date&limit=42", None),
        ("dosm_cpi", "https://api.data.gov.my/data-catalogue?id=cpi_headline&sort=-date&limit=48&filter=overall@division", None),
        ("dosm_cpi_core", "https://api.data.gov.my/data-catalogue?id=cpi_core&sort=-date&limit=48&filter=overall@division", None),
        ("dosm_lfs", "https://api.data.gov.my/data-catalogue?id=lfs_month&sort=-date&limit=24", None),
        ("dosm_ipi", "https://api.data.gov.my/data-catalogue?id=ipi&sort=-date&limit=60", None),
        ("dosm_trade", "https://api.data.gov.my/data-catalogue?id=trade_sitc_1d&sort=-date&limit=280", None),
    ]

    raw_res: dict[str, Any] = dict(cached)

    def _one(job: tuple[str, str, dict[str, str] | None]) -> tuple[str, Any]:
        key, url, hdr = job
        try:
            txt = fetch_text(url, timeout=16, extra_headers=hdr)
            return key, json.loads(txt)
        except Exception:
            return key, None

    ok_count = 0
    with ThreadPoolExecutor(max_workers=8) as ex:
        for key, payload in ex.map(_one, jobs):
            if payload is not None:
                raw_res[key] = payload
                ok_count += 1

    print(f"  Malaysia Official APIs (BNM + OpenDOSM): {ok_count}/{len(jobs)} live feeds updated", flush=True)
    if ok_count > 0:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps(raw_res), encoding="utf-8")
    return raw_res


def fetch_market_prices(cache_dir: Path, skip_fetch: bool) -> pd.DataFrame:
    cache_path = cache_dir / "global_market_prices.csv"
    tickers = sorted({
        *(c.equity_ticker for c in COUNTRIES),
        *(c.etf_ticker for c in COUNTRIES),
        *(c.fx_ticker for c in COUNTRIES if c.fx_ticker),
        *(t for t, _, _, _ in COMMODITY_DRIVERS),
    })

    if skip_fetch and cache_path.exists():
        df = pd.read_csv(cache_path, index_col=0, parse_dates=True)
        print(f"  [cache] Loaded market prices ({len(df)} days x {df.shape[1]} tickers)", flush=True)
        return df

    print(f"  Fetching 5Y daily prices for {len(tickers)} global equity, FX, ETF & commodity series...", flush=True)
    try:
        raw = yf.download(tickers, period="5y", progress=False, auto_adjust=True, threads=True)
        closes = raw["Close"].copy() if isinstance(raw.columns, pd.MultiIndex) else raw.copy()
        closes.index = pd.to_datetime(closes.index).tz_localize(None)
        closes = closes.sort_index()
        keep = [t for t in tickers if t in closes.columns]
        closes = closes[keep].dropna(how="all")
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        closes.to_csv(cache_path)
        print(f"  Downloaded {len(closes)} days ({closes.index[0].date()} -> {closes.index[-1].date()})", flush=True)
        return closes
    except Exception as exc:
        if cache_path.exists():
            print(f"  [warn] yfinance failed ({exc}); using cached prices.", flush=True)
            return pd.read_csv(cache_path, index_col=0, parse_dates=True)
        raise


def fetch_etf_valuations(cache_dir: Path, skip_fetch: bool) -> dict[str, dict[str, float | None]]:
    cache_path = cache_dir / "etf_valuations.json"
    if skip_fetch and cache_path.exists():
        return json.loads(cache_path.read_text(encoding="utf-8"))

    out: dict[str, dict[str, float | None]] = {}
    if cache_path.exists():
        try:
            out = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            out = {}

    def _one(spec: CountrySpec) -> tuple[str, dict[str, float | None]]:
        try:
            info = yf.Ticker(spec.etf_ticker).info or {}
            pe = safe_float(info.get("trailingPE"))
            y_frac = safe_float(info.get("yield"))
            dy_pct = safe_float(info.get("dividendYield"))
            if y_frac is not None:
                dy = y_frac * 100.0 if y_frac <= 0.25 else y_frac
            elif dy_pct is not None:
                # yfinance ETF dividendYield is normally percentage (e.g. 2.07), rarely fraction (<0.10 without yield key)
                dy = dy_pct
            else:
                dy = None
            if pe is not None and (pe <= 0 or pe > 120):
                pe = None
            if dy is not None and (dy < 0 or dy > 25):
                dy = None
            return spec.code, {"etf_pe": r2(pe, 1), "etf_div_yield_pct": r2(dy, 2)}
        except Exception:
            return spec.code, {}

    with ThreadPoolExecutor(max_workers=6) as ex:
        for code, rec in ex.map(_one, COUNTRIES):
            if rec:
                out[code] = rec

    if out:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps(out, indent=2), encoding="utf-8")
    return out


def load_agent2_sovereign_context(proc_dir: Path) -> dict[str, Any]:
    """Read sovereign yield curves & policy benchmarks from Agent 2's local Preprocessed_Data.csv."""
    ctx: dict[str, Any] = {"yields": {}, "policy": {}, "us_macro": {}}
    pre_path = proc_dir / "Preprocessed_Data.csv"
    if not pre_path.exists():
        return ctx
    try:
        pre = pd.read_csv(pre_path, parse_dates=["Date"]).set_index("Date").sort_index()
        ctx["latest_date"] = str(pre.index[-1].date())

        def _last(col: str) -> tuple[float | None, str | None]:
            if col not in pre.columns:
                return None, None
            s = pd.to_numeric(pre[col], errors="coerce").dropna()
            if s.empty:
                return None, None
            return float(s.iloc[-1]), str(s.index[-1].date())

        for prefix in ("US", "EA", "UK", "JP", "China", "SG"):
            y2, d2 = _last(f"{prefix} 2Y Yield (pct)")
            y10, d10 = _last(f"{prefix} 10Y Yield (pct)")
            ctx["yields"][prefix] = {
                "y2": r2(y2, 2),
                "y10": r2(y10, 2),
                "slope_2s10s_bps": r2((y10 - y2) * 100.0, 0) if (y10 is not None and y2 is not None) else None,
                "as_of": d10 or d2,
            }

        for col in (
            "Fed Funds Rate (pct)",
            "ECB Deposit Rate (pct)",
            "BOJ Policy Rate (pct)",
            "SG SORA (pct)",
            "China 1Y LPR (pct)",
        ):
            val, dt = _last(col)
            if val is not None:
                ctx["policy"][col] = {"value": r2(val, 2), "as_of": dt}

        if "SG SORA (pct)" in pre.columns:
            sora_m = pd.to_numeric(pre["SG SORA (pct)"], errors="coerce").dropna().resample("ME").last()
            ctx["sg_sora_monthly"] = {
                dt.strftime("%Y-%m"): round(float(v), 2)
                for dt, v in sora_m.tail(72).items()
                if math.isfinite(float(v))
            }

        u_val, u_dt = _last("US Unemployment Rate (UNRATE, pct)")
        if u_val is not None:
            ctx["us_macro"]["unemployment"] = {"value": r2(u_val, 2), "as_of": u_dt}
        d_val, d_dt = _last("US Federal Debt (% GDP, GFDEGDQ188S)")
        if d_val is not None:
            ctx["us_macro"]["gov_debt_gdp"] = {"value": r2(d_val, 1), "as_of": d_dt}
    except Exception as exc:
        print(f"  [warn] Could not read Agent 2 sovereign data: {exc}", flush=True)
    return ctx


def _kw_match(text_low: str, kw: str) -> bool:
    kw_s = kw.strip()
    if len(kw_s) <= 4 and kw_s.replace(".", "").isalpha():
        return bool(re.search(rf"\b{re.escape(kw_s)}\b", text_low))
    return kw in text_low


def _classify_news_region(text_low: str, default_focus: str) -> str:
    if any(_kw_match(text_low, k) for k in ("malaysia", "ringgit", "myr", "bnm", "bank negara", "bursa", "klci", "putrajaya", "anwar", "dosm", "opr", "petronas", "palm oil", "sarawak", "johor", "penang")):
        return "Malaysia"
    if any(_kw_match(text_low, k) for k in ("federal reserve", "fomc", "ecb", "bank of japan", "boj", "pboc", "bank of england", "rba", "rbi", "central bank", "rate cut", "rate hike")):
        return "Central Banks"
    if any(_kw_match(text_low, k) for k in ("china", "beijing", "pboc", "yuan", "renminbi", "shanghai", "csi 300", "hong kong")):
        return "China"
    if any(_kw_match(text_low, k) for k in ("singapore", "asean", "indonesia", "jakarta", "rupiah", "thailand", "vietnam", "india", "japan", "yen", "korea", "won", "australia")):
        return "Asia & ASEAN"
    if any(_kw_match(text_low, k) for k in ("euro", "europe", "germany", "uk", "britain", "sterling", "pound", "ftse", "bund", "france")):
        return "Europe"
    if any(_kw_match(text_low, k) for k in ("u.s.", "us", "wall street", "treasury", "dollar", "payroll", "white house", "tariff")):
        return "US"
    return default_focus


def _classify_news_theme(text_low: str) -> str:
    if any(_kw_match(text_low, k) for k in ("central bank", "fed", "ecb", "boj", "bnm", "opr", "interest rate", "rate cut", "rate hike", "monetary", "fomc", "pboc", "rbi")):
        return "Central Banks"
    if any(_kw_match(text_low, k) for k in ("inflation", "cpi", "ppi", "price", "deflation", "cost of living", "subsidy")):
        return "Inflation & Prices"
    if any(_kw_match(text_low, k) for k in ("gdp", "growth", "recession", "economy", "economic", "pmi", "manufacturing", "jobs", "unemployment", "payroll")):
        return "Growth & Activity"
    if any(_kw_match(text_low, k) for k in ("tariff", "trade", "export", "import", "ringgit", "dollar", "yen", "yuan", "currency", "fx", "forex", "exchange rate")):
        return "Trade & FX"
    if any(_kw_match(text_low, k) for k in ("oil", "brent", "palm oil", "copper", "gold", "semiconductor", "energy", "commodity", "opec")):
        return "Commodities & Trade"
    return "Markets & Fiscal"


def _classify_news_sentiment(text_low: str) -> str:
    pos = sum(1 for w in POSITIVE_ECON_WORDS if w in text_low)
    neg = sum(1 for w in RISK_ECON_WORDS if w in text_low)
    if neg > pos:
        return "risk"
    if pos > neg:
        return "positive"
    return "neutral"


def _parse_pub_date(raw: str) -> str:
    fallback_dt = (datetime.now(timezone.utc) - timedelta(days=7)).strftime("%Y-%m-%d")
    if not raw:
        return fallback_dt
    try:
        dt = email.utils.parsedate_to_datetime(raw)
        if dt:
            return dt.astimezone(timezone.utc).strftime("%Y-%m-%d")
    except Exception:
        pass
    m = re.search(r"(\d{4}-\d{2}-\d{2})", raw)
    return m.group(1) if m else fallback_dt


def fetch_macro_news(cache_dir: Path, skip_fetch: bool) -> dict[str, Any]:
    cache_path = cache_dir / "macro_news.json"
    if skip_fetch and cache_path.exists():
        return json.loads(cache_path.read_text(encoding="utf-8"))

    def _one(feed: tuple[str, str, str]) -> list[dict[str, Any]]:
        source, url, default_focus = feed
        items: list[dict[str, Any]] = []
        try:
            xml_txt = fetch_text(url, timeout=12)
            root = ET.fromstring(xml_txt)
            # Support RSS <item> and Atom <entry>
            entries = root.findall(".//item")
            is_atom = False
            if not entries:
                entries = root.findall(".//{http://www.w3.org/2005/Atom}entry")
                is_atom = True
            for el in entries[:25]:
                if is_atom:
                    title = clean_html_text(el.findtext("{http://www.w3.org/2005/Atom}title") or "")
                    link_el = el.find("{http://www.w3.org/2005/Atom}link")
                    link = link_el.attrib.get("href", "") if link_el is not None else ""
                    pub = el.findtext("{http://www.w3.org/2005/Atom}updated") or el.findtext("{http://www.w3.org/2005/Atom}published") or ""
                    desc = clean_html_text(el.findtext("{http://www.w3.org/2005/Atom}summary") or "")
                else:
                    title = clean_html_text(el.findtext("title") or "")
                    link = (el.findtext("link") or "").strip()
                    pub = el.findtext("pubDate") or el.findtext("{http://purl.org/dc/elements/1.1/}date") or ""
                    desc = clean_html_text(el.findtext("description") or "")
                if not title or len(title) < 15:
                    continue
                low = f"{title} {desc}".lower()
                # Keep central bank feeds unconditionally; filter general news for macro relevance
                if source not in ("Federal Reserve", "ECB Press", "CNBC Economy", "FT Global Economy"):
                    if not any(kw in low for kw in MACRO_RELEVANCE_KEYWORDS):
                        continue
                region_tag = _classify_news_region(low, default_focus)
                theme = _classify_news_theme(low)
                sent = _classify_news_sentiment(low)
                items.append({
                    "title": title[:160],
                    "source": source,
                    "published_at": _parse_pub_date(pub),
                    "focus": region_tag,
                    "theme": theme,
                    "sentiment": sent,
                    "url": link,
                })
                if len(items) >= 10:
                    break
        except Exception:
            return []
        return items

    all_items: list[dict[str, Any]] = []
    with ThreadPoolExecutor(max_workers=8) as ex:
        for chunk in ex.map(_one, MACRO_NEWS_FEEDS):
            all_items.extend(chunk)

    # Deduplicate by normalized title prefix & sort newest first, keeping strong Malaysia representation
    seen: set[str] = set()
    deduped: list[dict[str, Any]] = []
    all_items.sort(key=lambda x: x["published_at"], reverse=True)
    for it in all_items:
        key = re.sub(r"[^a-z0-9]", "", it["title"].lower())[:48]
        if key in seen:
            continue
        seen.add(key)
        deduped.append(it)

    # Keep up to 48 high-signal headlines (ensuring Malaysia, Central Banks & Global balance)
    my_items = [x for x in deduped if x["focus"] == "Malaysia"][:14]
    other_items = [x for x in deduped if x["focus"] != "Malaysia"][:34]
    combined = sorted(my_items + other_items, key=lambda x: x["published_at"], reverse=True)

    focus_counts = Counter(x["focus"] for x in combined)
    sent_counts = Counter(x["sentiment"] for x in combined)
    news_payload = {
        "total_items": len(combined),
        "focus_counts": dict(focus_counts),
        "sentiment_counts": {
            "positive": int(sent_counts.get("positive", 0)),
            "neutral": int(sent_counts.get("neutral", 0)),
            "risk": int(sent_counts.get("risk", 0)),
        },
        "items": combined,
    }
    if combined:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps(news_payload, indent=2), encoding="utf-8")
        print(f"  Live Macro & Malaysia News: {len(combined)} headlines ({focus_counts.get('Malaysia', 0)} Malaysia)", flush=True)
    elif cache_path.exists():
        return json.loads(cache_path.read_text(encoding="utf-8"))
    return news_payload


# =============================================================================
# 4. MALAYSIA OFFICIAL TELEMETRY PARSER (DOSM + BNM)
# =============================================================================


def parse_malaysia_spotlight(
    my_raw: dict[str, Any],
    prices: pd.DataFrame,
    wb: dict[str, dict[str, dict[str, float]]],
    bis: dict[str, dict[str, dict[str, float]]],
) -> dict[str, Any]:
    """Assemble structured high-frequency Malaysia official analysis from DOSM & BNM."""
    # 1. BNM OPR & Interbank Money Market
    opr_data = (my_raw.get("bnm_opr") or {}).get("data") or {}
    opr_rate = safe_float(opr_data.get("new_opr_level"))
    opr_date = str(opr_data.get("date") or "")[:10]
    opr_change = safe_float(opr_data.get("change_in_opr"))

    ir_rows = (my_raw.get("bnm_ir") or {}).get("data") or []
    ir_overall = next((r for r in ir_rows if r.get("product") == "overall"), ir_rows[0] if ir_rows else {})
    interbank = {
        "date": str(ir_overall.get("date") or "")[:10],
        "overnight": r2(safe_float(ir_overall.get("overnight")), 2),
        "week_1": r2(safe_float(ir_overall.get("1_week")), 2),
        "month_1": r2(safe_float(ir_overall.get("1_month")), 2),
    }

    # 2. BNM Official FX Crosses
    fx_keep = ["USD", "SGD", "EUR", "CNY", "JPY", "GBP", "IDR", "AUD", "KRW"]
    bnm_fx_rows = (my_raw.get("bnm_fx") or {}).get("data") or []
    bnm_fx_list: list[dict[str, Any]] = []
    fx_by_ccy = {str(r.get("currency_code") or "").upper(): r for r in bnm_fx_rows}
    bnm_fx_date = ""
    for ccy in fx_keep:
        rec = fx_by_ccy.get(ccy)
        if not rec:
            continue
        rate_obj = rec.get("rate") or {}
        mid = safe_float(rate_obj.get("middle_rate"))
        buy = safe_float(rate_obj.get("buying_rate"))
        sell = safe_float(rate_obj.get("selling_rate"))
        unit = int(rec.get("unit") or 1)
        dt = str(rate_obj.get("date") or "")[:10]
        if dt and not bnm_fx_date:
            bnm_fx_date = dt
        if mid is not None:
            bnm_fx_list.append({
                "currency": ccy,
                "unit": unit,
                "pair": f"{unit} {ccy}/MYR" if unit != 1 else f"{ccy}/MYR",
                "middle_rate": r2(mid, 4),
                "buying_rate": r2(buy, 4),
                "selling_rate": r2(sell, 4),
                "date": dt,
            })

    # 3. DOSM Quarterly Real GDP (Last 16 Quarters)
    gdp_raw = my_raw.get("dosm_gdp") or []
    gdp_by_date: dict[str, dict[str, float]] = {}
    for r in gdp_raw:
        dt = str(r.get("date") or "")[:10]
        ser = str(r.get("series") or "")
        val = safe_float(r.get("value"))
        if dt and val is not None:
            gdp_by_date.setdefault(dt, {})[ser] = val
    gdp_dates_sorted = sorted(gdp_by_date.keys())[-16:]
    gdp_qtr_series: list[dict[str, Any]] = []
    for dt in gdp_dates_sorted:
        d = gdp_by_date[dt]
        gdp_qtr_series.append({
            "date": dt,
            "quarter": iso_date_to_quarter(dt),
            "yoy_pct": r2(d.get("growth_yoy"), 1),
            "qoq_pct": r2(d.get("growth_qoq"), 1),
            "abs_rm_b": r2(d["abs"] / 1000.0, 1) if "abs" in d else None,
        })
    latest_gdp_qtr = gdp_qtr_series[-1] if gdp_qtr_series else {}

    # 4. DOSM Supply Sectors (Latest Quarter)
    sup_raw = my_raw.get("dosm_supply") or []
    latest_sup_date = max((str(r.get("date") or "")[:10] for r in sup_raw), default="")
    sup_map: dict[str, dict[str, float]] = {}
    for r in sup_raw:
        if str(r.get("date") or "")[:10] != latest_sup_date:
            continue
        sec = str(r.get("sector") or "")
        ser = str(r.get("series") or "")
        val = safe_float(r.get("value"))
        if sec and val is not None:
            sup_map.setdefault(sec, {})[ser] = val
    total_abs = sup_map.get("p0", {}).get("abs") or 1.0
    supply_sectors: list[dict[str, Any]] = []
    for code, label in DOSM_SUPPLY_LABELS.items():
        d = sup_map.get(code, {})
        if not d:
            continue
        share = (d["abs"] / total_abs * 100.0) if "abs" in d and total_abs > 0 else None
        supply_sectors.append({
            "code": code,
            "label": label,
            "yoy_pct": r2(d.get("growth_yoy"), 1),
            "qoq_pct": r2(d.get("growth_qoq"), 1),
            "share_pct": r2(share, 1),
            "abs_rm_b": r2(d["abs"] / 1000.0, 1) if "abs" in d else None,
        })
    supply_sectors.sort(key=lambda x: x["share_pct"] or 0.0, reverse=True)

    # 5. DOSM Demand / Expenditure Components (Latest Quarter)
    dem_raw = my_raw.get("dosm_demand") or []
    latest_dem_date = max((str(r.get("date") or "")[:10] for r in dem_raw), default="")
    dem_map: dict[str, dict[str, float]] = {}
    for r in dem_raw:
        if str(r.get("date") or "")[:10] != latest_dem_date:
            continue
        tp = str(r.get("type") or "")
        ser = str(r.get("series") or "")
        val = safe_float(r.get("value"))
        if tp and val is not None:
            dem_map.setdefault(tp, {})[ser] = val
    dem_total = dem_map.get("e0", {}).get("abs") or total_abs
    demand_components: list[dict[str, Any]] = []
    for code, label in DOSM_DEMAND_LABELS.items():
        d = dem_map.get(code, {})
        if not d:
            continue
        share = (d["abs"] / dem_total * 100.0) if "abs" in d and dem_total > 0 else None
        # Imports subtract from GDP in expenditure identity (C + G + I + dS + X - M = GDP)
        if code == "e6" and share is not None:
            share = -share
        demand_components.append({
            "code": code,
            "label": label,
            "yoy_pct": r2(d.get("growth_yoy"), 1),
            "qoq_pct": r2(d.get("growth_qoq"), 1),
            "share_pct": r2(share, 1),
            "abs_rm_b": r2((-d["abs"] if code == "e6" else d["abs"]) / 1000.0, 1) if "abs" in d else None,
        })

    # 6. DOSM Monthly Headline & Core CPI YoY (Computed causally from official index)
    def _cpi_yoy_map(rows: list[dict[str, Any]]) -> dict[str, float]:
        idx_map: dict[str, float] = {}
        for r in rows:
            if str(r.get("division") or "overall") != "overall":
                continue
            dt = str(r.get("date") or "")[:7]
            val = safe_float(r.get("index"))
            if dt and val is not None and val > 0:
                idx_map[dt] = val
        yoy: dict[str, float] = {}
        for dt, cur in sorted(idx_map.items()):
            yr, mo = int(dt[:4]), dt[5:7]
            prev_dt = f"{yr - 1}-{mo}"
            prev = idx_map.get(prev_dt)
            if prev and prev > 0:
                yoy[dt] = round(((cur / prev) - 1.0) * 100.0, 2)
        return yoy

    cpi_head_yoy = _cpi_yoy_map(my_raw.get("dosm_cpi") or [])
    cpi_core_yoy = _cpi_yoy_map(my_raw.get("dosm_cpi_core") or [])
    cpi_months = sorted(set(cpi_head_yoy.keys()) | set(cpi_core_yoy.keys()))[-24:]
    cpi_monthly_series = [
        {
            "month": m,
            "headline_yoy": cpi_head_yoy.get(m),
            "core_yoy": cpi_core_yoy.get(m),
        }
        for m in cpi_months
    ]
    latest_cpi_month = cpi_months[-1] if cpi_months else ""
    latest_head_cpi = cpi_head_yoy.get(latest_cpi_month)
    latest_core_cpi = cpi_core_yoy.get(latest_cpi_month)

    # 7. DOSM Monthly Labor Force
    lfs_raw = sorted((my_raw.get("dosm_lfs") or []), key=lambda x: str(x.get("date") or ""))
    latest_lfs = lfs_raw[-1] if lfs_raw else {}
    labor = {
        "date": str(latest_lfs.get("date") or "")[:7],
        "unemployment_rate": r2(safe_float(latest_lfs.get("u_rate")), 1),
        "participation_rate": r2(safe_float(latest_lfs.get("p_rate")), 1),
        "employed_millions": r2(safe_float(latest_lfs.get("lf_employed")) / 1000.0, 2)
        if safe_float(latest_lfs.get("lf_employed")) is not None else None,
        "unemployed_thousands": r2(safe_float(latest_lfs.get("lf_unemployed")), 1),
    }

    # 8. DOSM Monthly Industrial Production Index (IPI)
    ipi_raw = my_raw.get("dosm_ipi") or []
    ipi_yoy_rows = sorted(
        [r for r in ipi_raw if str(r.get("series") or "") == "growth_yoy"],
        key=lambda x: str(x.get("date") or ""),
    )
    ipi_mom_rows = sorted(
        [r for r in ipi_raw if str(r.get("series") or "") == "growth_mom"],
        key=lambda x: str(x.get("date") or ""),
    )
    latest_ipi_yoy = ipi_yoy_rows[-1] if ipi_yoy_rows else {}
    ipi_yoy_dt = str(latest_ipi_yoy.get("date") or "")[:10]
    latest_ipi_mom = next(
        (r for r in reversed(ipi_mom_rows) if str(r.get("date") or "")[:10] == ipi_yoy_dt),
        {},
    )
    ipi = {
        "date": ipi_yoy_dt[:7],
        "yoy_pct": r2(safe_float(latest_ipi_yoy.get("index")), 1),
        "mom_pct": r2(safe_float(latest_ipi_mom.get("index")), 1),
    }

    # 9. DOSM Monthly External Trade (Overall + SITC Sections)
    trade_raw = my_raw.get("dosm_trade") or []
    overall_by_month: dict[str, dict[str, float]] = {}
    sitc_by_month: dict[str, dict[str, dict[str, float]]] = {}
    for r in trade_raw:
        m = str(r.get("date") or "")[:7]
        sec = str(r.get("section") or "")
        exp = safe_float(r.get("exports"))
        imp = safe_float(r.get("imports"))
        if not m or exp is None or imp is None:
            continue
        if sec == "overall":
            overall_by_month[m] = {"exports": exp / 1e9, "imports": imp / 1e9, "balance": (exp - imp) / 1e9}
        else:
            sitc_by_month.setdefault(m, {})[sec] = {"exports": exp / 1e9, "imports": imp / 1e9, "balance": (exp - imp) / 1e9}

    trade_months = sorted(overall_by_month.keys())[-18:]
    trade_monthly_series = [
        {
            "month": m,
            "exports_rm_b": r2(overall_by_month[m]["exports"], 1),
            "imports_rm_b": r2(overall_by_month[m]["imports"], 1),
            "balance_rm_b": r2(overall_by_month[m]["balance"], 1),
        }
        for m in trade_months
    ]
    latest_trade_month = trade_months[-1] if trade_months else ""
    latest_trade_tot = overall_by_month.get(latest_trade_month, {})
    prev_yr_trade_m = f"{int(latest_trade_month[:4]) - 1}-{latest_trade_month[5:7]}" if len(latest_trade_month) == 7 else ""
    prev_yr_exp = overall_by_month.get(prev_yr_trade_m, {}).get("exports")
    exp_yoy_pct = (
        ((latest_trade_tot["exports"] / prev_yr_exp) - 1.0) * 100.0
        if (latest_trade_tot.get("exports") and prev_yr_exp and prev_yr_exp > 0)
        else None
    )

    sitc_latest = sitc_by_month.get(latest_trade_month, {})
    tot_exp_b = latest_trade_tot.get("exports") or 1.0
    trade_sitc_list: list[dict[str, Any]] = []
    for sec, vals in sitc_latest.items():
        if sec not in DOSM_SITC_LABELS:
            continue
        trade_sitc_list.append({
            "section": sec,
            "label": DOSM_SITC_LABELS[sec],
            "exports_rm_b": r2(vals["exports"], 1),
            "imports_rm_b": r2(vals["imports"], 1),
            "balance_rm_b": r2(vals["balance"], 1),
            "export_share_pct": r2(vals["exports"] / tot_exp_b * 100.0, 1),
        })
    trade_sitc_list.sort(key=lambda x: x["exports_rm_b"] or 0.0, reverse=True)

    # 10. Global Export Commodity / Tech Drivers for Malaysia
    commodity_list: list[dict[str, Any]] = []
    for ticker, label, unit, role in COMMODITY_DRIVERS:
        if ticker in prices.columns:
            s = prices[ticker].dropna()
            if len(s) >= 22:
                cur = float(s.iloc[-1])
                r1m = ((cur / float(s.iloc[-22])) - 1.0) * 100.0 if len(s) >= 22 else None
                r3m = ((cur / float(s.iloc[-64])) - 1.0) * 100.0 if len(s) >= 64 else None
                r1y = ((cur / float(s.iloc[-253])) - 1.0) * 100.0 if len(s) >= 253 else None
                commodity_list.append({
                    "ticker": ticker,
                    "label": label,
                    "unit": unit,
                    "price": r2(cur, 2),
                    "ret_1m": r2(r1m, 1),
                    "ret_3m": r2(r3m, 1),
                    "ret_1y": r2(r1y, 1),
                    "role": role,
                })

    return {
        "opr_rate": r2(opr_rate, 2),
        "opr_date": opr_date,
        "opr_last_change_bps": int(round(opr_change * 100)) if opr_change is not None else 0,
        "interbank": interbank,
        "bnm_fx_date": bnm_fx_date,
        "bnm_fx": bnm_fx_list,
        "latest_gdp_quarter": latest_gdp_qtr.get("quarter", ""),
        "latest_gdp_yoy": latest_gdp_qtr.get("yoy_pct"),
        "latest_gdp_qoq": latest_gdp_qtr.get("qoq_pct"),
        "gdp_quarterly": gdp_qtr_series,
        "supply_quarter": iso_date_to_quarter(latest_sup_date) if latest_sup_date else "",
        "supply_sectors": supply_sectors,
        "demand_components": demand_components,
        "latest_cpi_month": latest_cpi_month,
        "latest_headline_cpi_yoy": r2(latest_head_cpi, 2),
        "latest_core_cpi_yoy": r2(latest_core_cpi, 2),
        "cpi_monthly": cpi_monthly_series,
        "labor": labor,
        "ipi": ipi,
        "trade_month": latest_trade_month,
        "trade_exports_rm_b": r2(latest_trade_tot.get("exports"), 1),
        "trade_imports_rm_b": r2(latest_trade_tot.get("imports"), 1),
        "trade_balance_rm_b": r2(latest_trade_tot.get("balance"), 1),
        "trade_exports_yoy_pct": r2(exp_yoy_pct, 1),
        "trade_monthly": trade_monthly_series,
        "trade_sitc": trade_sitc_list[:7],
        "commodity_drivers": commodity_list,
        "reserves_usd_b": r2(_latest_kv(wb.get("reserves_usd", {}).get("MY", {}))[0] / 1e9, 1)
        if _latest_kv(wb.get("reserves_usd", {}).get("MY", {}))[0] is not None else None,
        "bis_credit_gap": r2(_latest_kv(bis.get("credit_gap", {}).get("MY", {}))[0], 1),
    }


def _latest_kv(d: dict[str, float] | None) -> tuple[float | None, str]:
    if not d:
        return None, ""
    k = max(d.keys())
    return safe_float(d[k]), str(k)


def _prev_kv(d: dict[str, float] | None, steps_back: int = 1) -> float | None:
    if not d or len(d) <= steps_back:
        return None
    keys = sorted(d.keys())
    return safe_float(d[keys[-1 - steps_back]])


def _lookup_prev_year_month(d: dict[str, float] | None, ref_ym: str) -> float | None:
    """Calendar-accurate 12-month-prior lookup (YYYY-MM -> (YYYY-1)-MM) without positional gap drift."""
    if not d or len(ref_ym) < 7 or ref_ym[4] != "-":
        return None
    try:
        yr, mo = int(ref_ym[:4]), ref_ym[5:7]
    except ValueError:
        return None
    target = f"{yr - 1:04d}-{mo}"
    return safe_float(d.get(target))


# =============================================================================
# 5. CORE MACRO ANALYTICS & SCORING ENGINE (ALL 12 ECONOMIES)
# =============================================================================


def _compute_price_stats(series: pd.Series, invert_for_fx: bool = False) -> dict[str, Any]:
    s = series.dropna()
    if len(s) < 5:
        return {}
    cur = float(s.iloc[-1])

    def _ret(days: int) -> float | None:
        if len(s) <= days:
            return None
        base = float(s.iloc[-1 - days])
        if base <= 0 or cur <= 0:
            return None
        if invert_for_fx:
            # Local currency appreciation vs USD when USD/Local falls
            return ((base / cur) - 1.0) * 100.0
        return ((cur / base) - 1.0) * 100.0

    # YTD return
    cur_yr = s.index[-1].year
    prev_yr_s = s[s.index.year < cur_yr]
    ytd = None
    if len(prev_yr_s) > 0:
        base_ytd = float(prev_yr_s.iloc[-1])
        if base_ytd > 0 and cur > 0:
            ytd = (((base_ytd / cur) - 1.0) * 100.0) if invert_for_fx else (((cur / base_ytd) - 1.0) * 100.0)

    sma200 = float(s.tail(200).mean()) if len(s) >= 200 else float(s.mean())
    sma50 = float(s.tail(50).mean()) if len(s) >= 50 else float(s.mean())
    hi52 = float(s.tail(252).max())
    dd52 = ((cur / hi52) - 1.0) * 100.0 if hi52 > 0 else 0.0
    rets = np.log(s / s.shift(1)).dropna()
    vol63 = float(rets.tail(63).std() * math.sqrt(252) * 100.0) if len(rets) >= 20 else None

    return {
        "latest": cur,
        "as_of": str(s.index[-1].date()),
        "ret_1w": r2(_ret(5), 2),
        "ret_1m": r2(_ret(21), 2),
        "ret_3m": r2(_ret(63), 2),
        "ret_1y": r2(_ret(252), 2),
        "ret_ytd": r2(ytd, 2),
        "above_50d": bool(cur >= sma50),
        "above_200d": bool(cur >= sma200),
        "drawdown_52w": r2(dd52, 1),
        "vol_63d": r2(vol63, 1),
    }


def _classify_business_cycle(gdp_yoy: float | None, cpi_yoy: float | None, group: str) -> tuple[str, str]:
    if gdp_yoy is None or cpi_yoy is None:
        return "Data_Missing", "Data Missing"
    g = gdp_yoy
    p = cpi_yoy
    # Structural growth hurdle: EM economies grow faster structurally than DM
    g_mid = 3.5 if group == "EM" else 1.8
    p_mid = 3.0
    if g >= g_mid and p < p_mid:
        return "Goldilocks_Expansion", "Goldilocks Expansion"
    if g >= g_mid and p >= p_mid:
        return "Reflation_Overheating", "Reflation / Overheating"
    if g < g_mid and p >= p_mid:
        return "Stagflation_Pressure", "Stagflation Pressure"
    return "Slowdown_Disinflation", "Slowdown / Disinflation"


def _classify_policy_stance(real_rate: float | None, rate_chg_12m: float | None) -> str:
    if real_rate is None:
        return "Neutral"
    dir_txt = ""
    if rate_chg_12m is not None:
        if rate_chg_12m <= -0.25:
            dir_txt = " (Easing)"
        elif rate_chg_12m >= 0.25:
            dir_txt = " (Tightening)"
        else:
            dir_txt = " (On Hold)"
    if real_rate >= 1.75:
        return f"Restrictive{dir_txt}"
    if real_rate <= 0.0:
        return f"Accommodative{dir_txt}"
    return f"Neutral{dir_txt}"


def _build_country_narrative(
    spec: CountrySpec,
    rec: dict[str, Any],
    my_spot: dict[str, Any] | None,
) -> tuple[list[str], list[str], str]:
    strengths: list[str] = []
    risks: list[str] = []

    gdp = rec["gdp_growth_yoy"]
    cpi = rec["cpi_yoy"]
    unemp = rec["unemployment_pct"]
    pol = rec["policy_rate_pct"]
    real_r = rec["real_policy_rate_pct"]
    ca = rec["current_account_gdp"]
    debt = rec["gov_debt_gdp"]
    res_mo = rec["reserves_months"]
    eq1y = rec["equity_ret_1y"]
    fx1y = rec["fx_ret_1y"]
    prop = rec["property_yoy_pct"]
    cgap = rec["credit_gap_pp"]
    y2s10s = rec["yield_2s10s_bps"]

    # Growth signals
    if gdp is not None:
        if (spec.group == "EM" and gdp >= 4.5) or (spec.group == "DM" and gdp >= 2.2):
            strengths.append(f"Strong real GDP momentum at {gdp:+.1f}% YoY ({rec['gdp_as_of']}), outpacing {spec.group} trend.")
        elif gdp < 1.0:
            risks.append(f"Sluggish real GDP growth ({gdp:+.1f}% YoY, {rec['gdp_as_of']}) limits domestic earnings momentum.")

    # Malaysia-specific live official sector & trade strength
    if spec.code == "MY" and my_spot:
        ipi_yoy = (my_spot.get("ipi") or {}).get("yoy_pct")
        tr_bal = my_spot.get("trade_balance_rm_b")
        if ipi_yoy is not None and ipi_yoy >= 3.0:
            strengths.append(f"DOSM industrial output expanding briskly (+{ipi_yoy:.1f}% YoY) led by E&E manufacturing & investment.")
        if tr_bal is not None and tr_bal > 0:
            strengths.append(f"External trade surplus remains sturdy (+RM {tr_bal:.1f}B in {my_spot.get('trade_month')}), anchored by E&E & commodities.")

    # Inflation signals
    if cpi is not None:
        if 1.0 <= cpi <= spec.cpi_target_mid + 0.8:
            strengths.append(f"Well-anchored headline inflation ({cpi:.2f}% YoY as of {rec['cpi_as_of']}), preserving household purchasing power.")
        elif cpi >= 3.5:
            risks.append(f"Sticky inflation at {cpi:.2f}% YoY ({rec['cpi_as_of']}) constrains {spec.central_bank} room to ease.")
        elif cpi < 0.8:
            risks.append(f"Near-deflationary CPI ({cpi:.2f}% YoY) signals soft domestic demand and pricing power headwinds.")

    # Labor
    if unemp is not None:
        if unemp <= 3.6:
            strengths.append(f"Tight labor market with unemployment at just {unemp:.1f}% supporting domestic consumption.")
        elif unemp >= 5.5:
            risks.append(f"Elevated unemployment ({unemp:.1f}%) weighs on household income and labor utilization.")

    # External & FX
    if ca is not None:
        if ca >= 2.0:
            strengths.append(f"Healthy external current account surplus (+{ca:.1f}% of GDP) insulates currency stability.")
        elif ca <= -2.0:
            risks.append(f"Current account deficit ({ca:+.1f}% of GDP) increases reliance on foreign capital inflows.")
    if fx1y is not None:
        if spec.code == "US":
            if fx1y >= 3.0:
                strengths.append(f"DXY Index strengthened {fx1y:+.1f}% YoY (broad USD basket), easing imported inflation pressure.")
            elif fx1y <= -5.0:
                risks.append(f"DXY Index weakened {fx1y:+.1f}% YoY (broad USD basket), adding import-price pressure.")
        else:
            if fx1y >= 3.0:
                strengths.append(f"{spec.currency} appreciated {fx1y:+.1f}% vs USD over 1Y, easing imported inflation pressure.")
            elif fx1y <= -5.0:
                risks.append(f"{spec.currency} weakened {fx1y:+.1f}% vs USD over 1Y, raising external funding & import costs.")

    # Debt, Property & Credit
    if debt is not None and debt >= 100.0:
        risks.append(f"Elevated general government debt ({debt:.0f}% of GDP) raises long-end fiscal sensitivity.")
    elif debt is not None and debt <= 65.0 and len(strengths) < 3:
        strengths.append(f"Manageable sovereign debt profile ({debt:.0f}% of GDP) preserves medium-term fiscal buffer.")

    if prop is not None and prop <= -2.5:
        risks.append(f"Real residential property prices contracting ({prop:+.1f}% YoY), weighing on household wealth & credit.")
    if cgap is not None and cgap >= 5.0:
        risks.append(f"Positive BIS credit-to-GDP gap ({cgap:+.1f} pp) flags elevated private leverage build-up.")
    if res_mo is not None and res_mo >= 5.0 and len(strengths) < 3:
        strengths.append(f"Ample FX reserve coverage ({res_mo:.1f} months of imports) provides strong external shock buffer.")
    if eq1y is not None and eq1y >= 12.0 and len(strengths) < 3:
        strengths.append(f"{spec.equity_name} rallied {eq1y:+.1f}% YoY, confirming supportive risk appetite and earnings expectations.")
    elif eq1y is not None and eq1y <= -5.0 and len(risks) < 3:
        risks.append(f"{spec.equity_name} down {eq1y:+.1f}% YoY, reflecting cautious investor positioning.")
    if y2s10s is not None and y2s10s < -10.0 and len(risks) < 3:
        risks.append(f"Inverted sovereign 2s10s curve ({y2s10s:+.0f} bps) signals tight front-end financial conditions.")

    # Ensure at least 2 strengths and 1 risk via balanced fallback observations
    if len(strengths) < 2 and rec["gfcf_gdp"] is not None:
        strengths.append(f"Gross fixed capital formation stands at {rec['gfcf_gdp']:.1f}% of GDP, supporting productive capacity.")
    if len(risks) < 2 and rec["private_credit_gdp"] is not None and rec["private_credit_gdp"] > 140.0:
        risks.append(f"High private-sector leverage ({rec['private_credit_gdp']:.0f}% of GDP) heightens sensitivity to interest rates.")
    if not risks:
        risks.append("Global trade policy uncertainty and US dollar/Treasury yield swings remain key external watchpoints.")

    # Policy Outlook sentence
    if pol is not None and real_r is not None:
        stance = rec["policy_stance"]
        chg12 = rec["policy_rate_12m_chg"]
        chg_str = f" ({chg12:+.2f}pp YoY)" if chg12 is not None else ""
        cb_lbl = spec.central_bank
        rate_lbl = spec.policy_rate_name
        # Avoid stuttering e.g. "ECB ECB Deposit" or "Bank of Japan (BOJ) BOJ Rate"
        if rate_lbl.lower().startswith(cb_lbl.lower().split()[0]):
            full_rate_lbl = f"{cb_lbl} {rate_lbl.split(' ', 1)[1]}" if " " in rate_lbl else rate_lbl
        elif "(BOJ)" in cb_lbl and rate_lbl.startswith("BOJ "):
            full_rate_lbl = f"{cb_lbl} {rate_lbl[4:]}"
        else:
            full_rate_lbl = f"{cb_lbl} {rate_lbl}"
        stance_clean = stance.lower().replace(" (", ", ").rstrip(")")
        if real_r >= 1.5:
            outlook = (
                f"{full_rate_lbl} at {pol:.2f}%{chg_str} — "
                f"{stance_clean} with +{real_r:.2f}% real rate, giving ample buffer to stay patient or ease if growth cools."
            )
        elif real_r <= 0.0:
            outlook = (
                f"{full_rate_lbl} at {pol:.2f}%{chg_str} sits below inflation "
                f"({real_r:+.2f}% real rate), keeping monetary stance {stance_clean} to support activity while monitoring CPI/FX."
            )
        else:
            outlook = (
                f"{full_rate_lbl} at {pol:.2f}%{chg_str} yields a balanced "
                f"{real_r:+.2f}% real rate ({stance_clean}), aligned with macro stability and FX defense."
            )
    else:
        outlook = f"{spec.central_bank} maintains data-dependent policy balancing growth momentum, CPI, and FX stability."

    return strengths[:3], risks[:3], outlook


def compute_global_economy_analytics(
    wb: dict[str, dict[str, dict[str, float]]],
    bis: dict[str, dict[str, dict[str, float]]],
    my_raw: dict[str, Any],
    prices: pd.DataFrame,
    etf_vals: dict[str, dict[str, float | None]],
    agent2_ctx: dict[str, Any],
    news: dict[str, Any],
) -> dict[str, Any]:
    my_spot = parse_malaysia_spotlight(my_raw, prices, wb, bis)
    latest_mkt_date = str(prices.index[-1].date()) if len(prices) > 0 else datetime.now(timezone.utc).strftime("%Y-%m-%d")

    # Fill Singapore monthly SORA history from Agent 2 so all 12 economies have full policy rate series
    sg_sora_m = agent2_ctx.get("sg_sora_monthly") or {}
    if sg_sora_m:
        bis.setdefault("cbpol", {})["SG"] = dict(sg_sora_m)

    us_y10 = (agent2_ctx.get("yields", {}).get("US") or {}).get("y10")
    country_records: list[dict[str, Any]] = []

    for spec in COUNTRIES:
        code = spec.code
        # --- Macro levels (World Bank + BIS + Agent 2 + DOSM/BNM overrides) ---
        wb_gdp, wb_gdp_yr = _latest_kv(wb.get("gdp_growth", {}).get(code))
        wb_gdp_prev = _prev_kv(wb.get("gdp_growth", {}).get(code), 1)
        gdp_yoy = wb_gdp
        gdp_as_of = wb_gdp_yr
        if code == "MY" and my_spot.get("latest_gdp_yoy") is not None:
            gdp_yoy = my_spot["latest_gdp_yoy"]
            gdp_as_of = my_spot["latest_gdp_quarter"] or wb_gdp_yr
            q_ser = my_spot.get("gdp_quarterly") or []
            if len(q_ser) >= 5 and q_ser[-5].get("yoy_pct") is not None:
                wb_gdp_prev = q_ser[-5]["yoy_pct"]

        gdp_nom, _ = _latest_kv(wb.get("gdp_nominal_usd", {}).get(code))
        gdp_pcap, _ = _latest_kv(wb.get("gdp_per_capita", {}).get(code))

        # CPI YoY: prefer DOSM for MY, BIS monthly for all, WB fallback (calendar-exact 12M delta)
        bis_cpi_dict = bis.get("cpi_yoy", {}).get(code, {})
        bis_cpi, bis_cpi_m = _latest_kv(bis_cpi_dict)
        wb_cpi, wb_cpi_yr = _latest_kv(wb.get("cpi_yoy", {}).get(code))

        cpi_yoy = bis_cpi if bis_cpi is not None else wb_cpi
        cpi_as_of = bis_cpi_m if bis_cpi is not None else wb_cpi_yr
        cpi_prev12 = _lookup_prev_year_month(bis_cpi_dict, bis_cpi_m) if bis_cpi is not None else None
        if code == "MY" and my_spot.get("latest_headline_cpi_yoy") is not None:
            my_m_map = {x["month"]: x["headline_yoy"] for x in (my_spot.get("cpi_monthly") or []) if x.get("headline_yoy") is not None}
            cpi_yoy = my_spot["latest_headline_cpi_yoy"]
            cpi_as_of = my_spot["latest_cpi_month"] or cpi_as_of
            my_prev = _lookup_prev_year_month(my_m_map, cpi_as_of)
            cpi_prev12 = my_prev if my_prev is not None else _lookup_prev_year_month(bis_cpi_dict, cpi_as_of)
        cpi_12m_chg = (cpi_yoy - cpi_prev12) if (cpi_yoy is not None and cpi_prev12 is not None) else None

        # Unemployment
        unemp, unemp_as_of = _latest_kv(wb.get("unemployment", {}).get(code))
        if code == "MY" and (my_spot.get("labor") or {}).get("unemployment_rate") is not None:
            unemp = my_spot["labor"]["unemployment_rate"]
            unemp_as_of = my_spot["labor"]["date"] or unemp_as_of
        elif code == "US" and (agent2_ctx.get("us_macro", {}).get("unemployment") or {}).get("value") is not None:
            unemp = agent2_ctx["us_macro"]["unemployment"]["value"]
            unemp_as_of = agent2_ctx["us_macro"]["unemployment"]["as_of"][:7]

        # Policy Rate
        bis_pol_dict = bis.get("cbpol", {}).get(code, {})
        pol_rate, pol_as_of = _latest_kv(bis_pol_dict)
        if code == "MY" and my_spot.get("opr_rate") is not None:
            pol_rate = my_spot["opr_rate"]
            pol_as_of = my_spot["opr_date"][:7] if my_spot.get("opr_date") else pol_as_of
        elif spec.agent2_policy_col and spec.agent2_policy_col in agent2_ctx.get("policy", {}):
            a2p = agent2_ctx["policy"][spec.agent2_policy_col]
            if pol_rate is None or code == "SG":
                pol_rate = a2p["value"]
                pol_as_of = (a2p.get("as_of") or "")[:7]
        pol_prev12 = _lookup_prev_year_month(bis_pol_dict, pol_as_of)
        pol_12m_chg = (pol_rate - pol_prev12) if (pol_rate is not None and pol_prev12 is not None) else None
        real_pol_rate = (pol_rate - cpi_yoy) if (pol_rate is not None and cpi_yoy is not None) else None
        pol_stance = _classify_policy_stance(real_pol_rate, pol_12m_chg)

        # Yields from Agent 2
        y_info = agent2_ctx.get("yields", {}).get(spec.agent2_yield_prefix or "", {})
        y2 = y_info.get("y2")
        y10 = y_info.get("y10")
        slope_2s10s = y_info.get("slope_2s10s_bps")
        spread_vs_us10 = r2((y10 - us_y10) * 100.0, 0) if (code != "US" and y10 is not None and us_y10 is not None) else None

        # BIS Balance-Sheet / External / Housing
        reer_dict = bis.get("reer", {}).get(code, {})
        reer_val, reer_as_of = _latest_kv(reer_dict)
        reer_prev12 = _lookup_prev_year_month(reer_dict, reer_as_of)
        reer_12m_pct = (((reer_val / reer_prev12) - 1.0) * 100.0) if (reer_val and reer_prev12 and reer_prev12 > 0) else None
        prop_yoy, prop_as_of = _latest_kv(bis.get("spp_yoy", {}).get(code))
        cgap, cgap_as_of = _latest_kv(bis.get("credit_gap", {}).get(code))
        priv_cred, _ = _latest_kv(bis.get("priv_credit_gdp", {}).get(code))
        bis_gov_debt, gov_debt_as_of = _latest_kv(bis.get("gov_debt_gdp", {}).get(code))
        wb_gov_debt, wb_debt_yr = _latest_kv(wb.get("gov_debt_gdp", {}).get(code))
        gov_debt = bis_gov_debt if bis_gov_debt is not None else wb_gov_debt
        if bis_gov_debt is None:
            gov_debt_as_of = wb_debt_yr

        # World Bank External & Structural
        ca_gdp, ca_yr = _latest_kv(wb.get("current_account_gdp", {}).get(code))
        fiscal_gdp, _ = _latest_kv(wb.get("fiscal_balance_gdp", {}).get(code))
        exports_gdp, _ = _latest_kv(wb.get("exports_gdp", {}).get(code))
        gfcf_gdp, _ = _latest_kv(wb.get("gfcf_gdp", {}).get(code))
        reserves_usd, _ = _latest_kv(wb.get("reserves_usd", {}).get(code))
        reserves_mo, _ = _latest_kv(wb.get("reserves_months", {}).get(code))
        manuf_gdp, _ = _latest_kv(wb.get("manufacturing_gdp", {}).get(code))

        # Market Prices: Equity & FX
        eq_stats = _compute_price_stats(prices[spec.equity_ticker], invert_for_fx=False) if spec.equity_ticker in prices.columns else {}
        fx_stats = (
            _compute_price_stats(prices[spec.fx_ticker], invert_for_fx=not spec.fx_is_usd_per_local)
            if (spec.fx_ticker and spec.fx_ticker in prices.columns)
            else {}
        )
        ev = etf_vals.get(code, {})

        # --- 5-PILLAR ECONOMIC HEALTH SCORING (0-100) ---
        # Pillar 1: Growth & Activity (25%)
        g_lo, g_hi = (0.0, 7.5) if spec.group == "EM" else (-0.5, 4.0)
        s_gdp = linear_score(gdp_yoy, g_lo, g_hi, 50.0)
        s_gfcf = linear_score(gfcf_gdp, 14.0, 36.0, 50.0)
        s_unemp = linear_score(-unemp if unemp is not None else None, -9.0, -2.0, 55.0)
        p_growth = 0.55 * s_gdp + 0.25 * s_unemp + 0.20 * s_gfcf
        if code == "MY" and (my_spot.get("ipi") or {}).get("yoy_pct") is not None:
            p_growth = 0.80 * p_growth + 0.20 * linear_score(my_spot["ipi"]["yoy_pct"], -4.0, 10.0, 55.0)

        # Pillar 2: Price Stability (20%)
        opt_lo = max(0.8, spec.cpi_target_mid - 0.6)
        opt_hi = spec.cpi_target_mid + 0.7
        s_cpi_lvl = tent_score(cpi_yoy, opt_lo, opt_hi, bad_lo=-1.0, bad_hi=opt_hi + 4.5, default=55.0)
        s_cpi_mom = tent_score(cpi_12m_chg, -1.2, 0.5, bad_lo=-4.0, bad_hi=2.8, default=60.0)
        p_inflation = 0.75 * s_cpi_lvl + 0.25 * s_cpi_mom

        # Pillar 3: Monetary & Financial Stability (20%)
        s_real = tent_score(real_pol_rate, 0.5, 2.5, bad_lo=-3.0, bad_hi=6.0, default=55.0)
        s_cgap = tent_score(cgap, -12.0, 4.0, bad_lo=-30.0, bad_hi=16.0, default=65.0)
        s_prop = tent_score(prop_yoy, -1.0, 4.5, bad_lo=-10.0, bad_hi=12.0, default=60.0)
        s_curve = linear_score(slope_2s10s, -80.0, 120.0, 58.0)
        p_monetary = 0.35 * s_real + 0.30 * s_cgap + 0.20 * s_prop + 0.15 * s_curve

        # Pillar 4: External & FX Resilience (20%)
        s_ca = linear_score(ca_gdp, -4.5, 6.5, 55.0)
        s_fx = linear_score(fx_stats.get("ret_1y"), -12.0, 10.0, 52.0)
        s_res = linear_score(reserves_mo, 1.5, 9.0, 58.0)
        s_reer = tent_score(reer_12m_pct, -4.0, 5.0, bad_lo=-15.0, bad_hi=15.0, default=60.0)
        # Reserve currency economies (US, EU, GB, JP) rely less on import-month FX reserves
        if code in ("US", "EU", "GB", "JP", "DE"):
            p_external = 0.40 * s_ca + 0.35 * s_fx + 0.25 * s_reer
        else:
            p_external = 0.35 * s_ca + 0.25 * s_fx + 0.25 * s_res + 0.15 * s_reer

        # Pillar 5: Markets & Fiscal Cushion (15%)
        s_eq1y = linear_score(eq_stats.get("ret_1y"), -15.0, 35.0, 52.0)
        s_eq_tr = 75.0 if eq_stats.get("above_200d") else 30.0
        s_debt = linear_score(-gov_debt if gov_debt is not None else None, -180.0, -35.0, 55.0)
        s_fisc = linear_score(fiscal_gdp, -7.5, 1.5, 52.0)
        p_fiscal_mkt = 0.35 * s_eq1y + 0.15 * s_eq_tr + 0.30 * s_debt + 0.20 * s_fisc

        composite = clamp(
            0.25 * p_growth
            + 0.20 * p_inflation
            + 0.20 * p_monetary
            + 0.20 * p_external
            + 0.15 * p_fiscal_mkt,
            0.0,
            100.0,
        )

        cycle_key, cycle_label = _classify_business_cycle(gdp_yoy, cpi_yoy, spec.group)

        rec: dict[str, Any] = {
            "code": code,
            "name": spec.name,
            "short_name": spec.short_name,
            "flag": spec.flag,
            "region": spec.region,
            "group": spec.group,
            "currency": spec.currency,
            "central_bank": spec.central_bank,
            "policy_rate_name": spec.policy_rate_name,
            "health_score": r2(composite, 1),
            "cycle_key": cycle_key,
            "cycle_label": cycle_label,
            "pillars": [
                {"key": "growth", "label": "Growth & Labor", "score": r2(p_growth, 1), "weight_pct": 25},
                {"key": "inflation", "label": "Price Stability", "score": r2(p_inflation, 1), "weight_pct": 20},
                {"key": "monetary", "label": "Monetary & Credit", "score": r2(p_monetary, 1), "weight_pct": 20},
                {"key": "external", "label": "External & FX", "score": r2(p_external, 1), "weight_pct": 20},
                {"key": "fiscal_mkt", "label": "Markets & Fiscal", "score": r2(p_fiscal_mkt, 1), "weight_pct": 15},
            ],
            "gdp_growth_yoy": r2(gdp_yoy, 2),
            "gdp_prev_yoy": r2(wb_gdp_prev, 2),
            "gdp_as_of": gdp_as_of,
            "gdp_nominal_t_usd": r2(gdp_nom / 1e12, 2) if gdp_nom is not None else None,
            "gdp_per_capita_usd": int(round(gdp_pcap)) if gdp_pcap is not None else None,
            "cpi_yoy": r2(cpi_yoy, 2),
            "cpi_12m_chg": r2(cpi_12m_chg, 2),
            "cpi_as_of": cpi_as_of,
            "unemployment_pct": r2(unemp, 1),
            "unemployment_as_of": unemp_as_of,
            "policy_rate_pct": r2(pol_rate, 2),
            "policy_rate_12m_chg": r2(pol_12m_chg, 2),
            "policy_as_of": pol_as_of,
            "real_policy_rate_pct": r2(real_pol_rate, 2),
            "policy_stance": pol_stance,
            "yield_2y": y2,
            "yield_10y": y10,
            "yield_2s10s_bps": slope_2s10s,
            "spread_vs_us10y_bps": spread_vs_us10,
            "current_account_gdp": r2(ca_gdp, 2),
            "fiscal_balance_gdp": r2(fiscal_gdp, 2),
            "gov_debt_gdp": r2(gov_debt, 1),
            "gov_debt_as_of": gov_debt_as_of,
            "private_credit_gdp": r2(priv_cred, 1),
            "credit_gap_pp": r2(cgap, 1),
            "property_yoy_pct": r2(prop_yoy, 1),
            "reer_index": r2(reer_val, 1),
            "reer_12m_pct": r2(reer_12m_pct, 1),
            "exports_gdp": r2(exports_gdp, 1),
            "gfcf_gdp": r2(gfcf_gdp, 1),
            "manufacturing_gdp": r2(manuf_gdp, 1),
            "reserves_usd_b": r2(reserves_usd / 1e9, 1) if reserves_usd is not None else None,
            "reserves_months": r2(reserves_mo, 1),
            "equity_name": spec.equity_name,
            "equity_ticker": spec.equity_ticker,
            "equity_price": r2(eq_stats.get("latest"), 2),
            "equity_ret_1m": eq_stats.get("ret_1m"),
            "equity_ret_3m": eq_stats.get("ret_3m"),
            "equity_ret_1y": eq_stats.get("ret_1y"),
            "equity_ret_ytd": eq_stats.get("ret_ytd"),
            "equity_drawdown_52w": eq_stats.get("drawdown_52w"),
            "equity_above_200d": bool(eq_stats.get("above_200d", False)),
            "etf_ticker": spec.etf_ticker,
            "etf_pe": ev.get("etf_pe"),
            "etf_div_yield_pct": ev.get("etf_div_yield_pct"),
            "fx_quote_label": spec.fx_quote_label,
            "fx_spot": r2(fx_stats.get("latest"), 4 if code not in ("JP", "ID", "KR") else 2),
            "fx_ret_1m": fx_stats.get("ret_1m"),
            "fx_ret_3m": fx_stats.get("ret_3m"),
            "fx_ret_1y": fx_stats.get("ret_1y"),
            "fx_ret_ytd": fx_stats.get("ret_ytd"),
        }
        strengths, risks, outlook = _build_country_narrative(spec, rec, my_spot if code == "MY" else None)
        rec["strengths"] = strengths
        rec["risks"] = risks
        rec["policy_outlook"] = outlook
        country_records.append(rec)

    # Assign health rank (1 = highest)
    ranked = sorted(country_records, key=lambda x: x["health_score"] or 0.0, reverse=True)
    rank_map = {r["code"]: idx + 1 for idx, r in enumerate(ranked)}
    for r in country_records:
        r["health_rank"] = rank_map[r["code"]]

    # --- GLOBAL & REGIONAL OVERVIEW ---
    # Exclude Germany from GDP-weighted global sum to avoid double-counting inside Euro Area
    non_dup = [r for r in country_records if r["code"] != "DE"]
    weights = [max(0.1, r["gdp_nominal_t_usd"] or 0.5) for r in non_dup]
    w_sum = sum(weights)

    def _wavg(field: str) -> float:
        num, den = 0.0, 0.0
        for r, w in zip(non_dup, weights):
            v = r.get(field)
            if v is not None:
                num += v * w
                den += w
        return num / den if den > 0 else 0.0

    global_health = _wavg("health_score")
    global_gdp_growth = _wavg("gdp_growth_yoy")
    cpi_vals = [r["cpi_yoy"] for r in non_dup if r["cpi_yoy"] is not None]
    real_vals = [r["real_policy_rate_pct"] for r in non_dup if r["real_policy_rate_pct"] is not None]
    global_median_cpi = float(np.median(cpi_vals)) if cpi_vals else 2.5
    global_avg_real_rate = float(np.mean(real_vals)) if real_vals else 1.0
    easing_n = sum(1 for r in non_dup if r["policy_rate_12m_chg"] is not None and r["policy_rate_12m_chg"] <= -0.20)
    tightening_n = sum(1 for r in non_dup if r["policy_rate_12m_chg"] is not None and r["policy_rate_12m_chg"] >= 0.20)
    hold_n = sum(1 for r in non_dup if r["policy_rate_12m_chg"] is not None and -0.20 < r["policy_rate_12m_chg"] < 0.20)

    cycle_counts = Counter(r["cycle_key"] for r in country_records)
    if global_health >= 65.0 and global_median_cpi < 3.0:
        g_regime_key, g_regime_label = "Global_Resilient_Expansion", "Resilient Global Expansion"
    elif global_median_cpi >= 3.0 and global_gdp_growth >= 2.2:
        g_regime_key, g_regime_label = "Global_Reflation_Divergence", "Divergent Reflation & Sticky CPI"
    elif global_median_cpi >= 3.0:
        g_regime_key, g_regime_label = "Global_Stagflation_Watch", "Late-Cycle Stagflation Watch"
    else:
        g_regime_key, g_regime_label = "Global_Desynchronized_Cycle", "Desynchronized Macro Cycle"

    # Regional Aggregates
    region_specs = [
        ("ASEAN", "ASEAN (MY • SG • ID)", ["MY", "SG", "ID"]),
        ("Asia-Pacific", "Asia-Pacific (CN • JP • IN • KR • AU)", ["CN", "JP", "IN", "KR", "AU"]),
        ("Americas", "United States", ["US"]),
        ("Europe", "Europe (EU • GB, excl. DE dup)", ["EU", "GB"]),
    ]
    def _safe_mean(vals: list[float | None]) -> float | None:
        clean = [v for v in vals if v is not None]
        return float(np.mean(clean)) if clean else None
    regions_out: list[dict[str, Any]] = []
    rec_by_code = {r["code"]: r for r in country_records}
    for rkey, rlabel, members in region_specs:
        m_recs = [rec_by_code[m] for m in members if m in rec_by_code]
        if not m_recs:
            continue
        regions_out.append({
            "key": rkey,
            "label": rlabel,
            "n_countries": len(m_recs),
            "avg_health": r2(_safe_mean([x["health_score"] for x in m_recs]), 1),
            "avg_gdp_yoy": r2(_safe_mean([x["gdp_growth_yoy"] for x in m_recs]), 2),
            "avg_cpi_yoy": r2(_safe_mean([x["cpi_yoy"] for x in m_recs]), 2),
            "avg_eq_1y": r2(_safe_mean([x["equity_ret_1y"] for x in m_recs]), 1),
        })

    # Executive Takeaways (Strictly data-driven from live numbers; None-safe)
    my_r = rec_by_code["MY"]
    us_r = rec_by_code["US"]
    cn_r = rec_by_code["CN"]
    sg_r = rec_by_code["SG"]
    id_r = rec_by_code["ID"]
    top_r = ranked[0]
    bot_r = ranked[-1]
    real_range_str = (
        f"real policy rates range from {min(real_vals):+.2f}% to {max(real_vals):+.2f}%."
        if real_vals
        else "central bank real rate spreads remain dispersed across DM and EM."
    )
    takeaways = [
        (
            f"Malaysia ({fmt_v(my_r['health_score'], '.1f')}/100, Rank #{my_r['health_rank']}/12) sits in {my_r['cycle_label']}: "
            f"DOSM {my_r['gdp_as_of']} Real GDP grew {fmt_v(my_r['gdp_growth_yoy'], '+.1f', '%')} YoY with benign {fmt_v(my_r['cpi_yoy'], '.2f', '%')} CPI, "
            f"BNM OPR at {fmt_v(my_r['policy_rate_pct'], '.2f', '%')} ({fmt_v(my_r['real_policy_rate_pct'], '+.2f', '%')} real), "
            f"and USD/MYR at {fmt_v(my_r['fx_spot'], '.4f')} ({fmt_v(my_r['fx_ret_1y'], '+.1f', '%')} 1Y)."
        ),
        (
            f"Global Macro Pulse is {global_health:.1f}/100 ({g_regime_label}): GDP-weighted growth across major economies "
            f"stands at {global_gdp_growth:+.2f}% YoY with median CPI at {global_median_cpi:.2f}% and avg real policy rate {global_avg_real_rate:+.2f}%."
        ),
        (
            f"Top macro health leader is {top_r['flag']} {top_r['name']} ({fmt_v(top_r['health_score'], '.1f')}/100, "
            f"GDP {fmt_v(top_r['gdp_growth_yoy'], '+.1f', '%')}, CPI {fmt_v(top_r['cpi_yoy'], '.2f', '%')}), "
            f"while {bot_r['flag']} {bot_r['name']} ({fmt_v(bot_r['health_score'], '.1f')}/100, "
            f"GDP {fmt_v(bot_r['gdp_growth_yoy'], '+.1f', '%')}, CPI {fmt_v(bot_r['cpi_yoy'], '.2f', '%')}) faces the steepest cycle headwinds."
        ),
        (
            f"US vs China divergence: US GDP {fmt_v(us_r['gdp_growth_yoy'], '+.1f', '%')} / CPI {fmt_v(us_r['cpi_yoy'], '.2f', '%')} / Fed {fmt_v(us_r['policy_rate_pct'], '.2f', '%')} "
            f"vs China GDP {fmt_v(cn_r['gdp_growth_yoy'], '+.1f', '%')} / CPI {fmt_v(cn_r['cpi_yoy'], '.2f', '%')} / PBOC {fmt_v(cn_r['policy_rate_pct'], '.2f', '%')} — driving Asia-Pacific FX & trade reallocation."
        ),
        (
            f"ASEAN Peer Check: Malaysia ({fmt_v(my_r['health_score'], '.1f')}) vs Singapore ({fmt_v(sg_r['health_score'], '.1f')}, "
            f"GDP {fmt_v(sg_r['gdp_growth_yoy'], '+.1f', '%')}, SORA {fmt_v(sg_r['policy_rate_pct'], '.2f', '%')}) "
            f"& Indonesia ({fmt_v(id_r['health_score'], '.1f')}, GDP {fmt_v(id_r['gdp_growth_yoy'], '+.1f', '%')}, BI {fmt_v(id_r['policy_rate_pct'], '.2f', '%')})."
        ),
        (
            f"Global Central Bank Policy Split: {easing_n} easing, {hold_n} on hold, {tightening_n} tightening over the past 12M; "
            f"{real_range_str}"
        ),
    ]

    # --- COMPARATIVE MULTI-COUNTRY TIME SERIES ---
    # A) Weekly 5Y Equity Indices & FX Strength vs USD (cap trailing W-FRI label to latest market date)
    weekly = prices.resample("W-FRI").last().ffill(limit=2).tail(262)
    wk_dates = [str(d.date()) for d in weekly.index]
    if wk_dates and wk_dates[-1] > latest_mkt_date:
        wk_dates[-1] = latest_mkt_date
    eq_series: dict[str, list[float | None]] = {}
    fx_series: dict[str, list[float | None]] = {}
    for spec in COUNTRIES:
        # Equity
        if spec.equity_ticker in weekly.columns:
            s = weekly[spec.equity_ticker]
            eq_series[spec.code] = [r2(safe_float(v), 2) for v in s.tolist()]
        # FX strength indexed (higher = local currency stronger vs USD)
        if spec.fx_ticker and spec.fx_ticker in weekly.columns:
            s = weekly[spec.fx_ticker]
            vals: list[float | None] = []
            for v in s.tolist():
                fv = safe_float(v)
                if fv is None or fv <= 0:
                    vals.append(None)
                else:
                    vals.append(r2(fv if spec.fx_is_usd_per_local else (1.0 / fv), 6))
            fx_series[spec.code] = vals

    # B) Monthly 5Y BIS CPI YoY, Policy Rate, and REER
    def _build_monthly_panel(bis_key: str) -> tuple[list[str], dict[str, list[float | None]]]:
        src = bis.get(bis_key, {})
        all_m_set = {m for c_dict in src.values() for m in c_dict.keys() if len(m) == 7 and m[4] == "-"}
        my_m_map: dict[str, float] = {}
        if bis_key == "cpi_yoy" and my_spot.get("cpi_monthly"):
            my_m_map = {x["month"]: x["headline_yoy"] for x in my_spot["cpi_monthly"] if x.get("headline_yoy") is not None}
            all_m_set |= set(my_m_map.keys())
        all_m = sorted(all_m_set)[-60:]
        panel: dict[str, list[float | None]] = {}
        for spec in COUNTRIES:
            cd = src.get(spec.code, {})
            # Carry forward last value up to 2 months for slight publication lag across countries
            row: list[float | None] = []
            last_v: float | None = None
            stale = 0
            for m in all_m:
                if m in cd:
                    last_v = safe_float(cd[m])
                    stale = 0
                    row.append(r2(last_v, 2))
                elif last_v is not None and stale < 2:
                    stale += 1
                    row.append(r2(last_v, 2))
                else:
                    row.append(None)
            panel[spec.code] = row
        # Overlay DOSM latest monthly CPI for Malaysia if fresher
        if bis_key == "cpi_yoy" and my_m_map:
            for idx, m in enumerate(all_m):
                if m in my_m_map:
                    panel["MY"][idx] = r2(my_m_map[m], 2)
        return [f"{m}-01" for m in all_m], panel

    cpi_dates, cpi_panel = _build_monthly_panel("cpi_yoy")
    pol_dates, pol_panel = _build_monthly_panel("cbpol")
    reer_dates, reer_panel = _build_monthly_panel("reer")

    # C) Annual 10Y Real GDP Growth % (World Bank annual panel)
    wb_gdp_all = wb.get("gdp_growth", {})
    all_yrs = sorted({y for cd in wb_gdp_all.values() for y in cd.keys()})[-10:]
    gdp_panel: dict[str, list[float | None]] = {}
    for spec in COUNTRIES:
        cd = wb_gdp_all.get(spec.code, {})
        gdp_panel[spec.code] = [r2(safe_float(cd.get(y)), 2) for y in all_yrs]
    gdp_dates = [f"{y}-12-31" for y in all_yrs]

    # Global overview object
    overview = {
        "global_health_score": r2(global_health, 1),
        "global_regime_key": g_regime_key,
        "global_regime_label": g_regime_label,
        "global_gdp_growth_yoy": r2(global_gdp_growth, 2),
        "global_median_cpi_yoy": r2(global_median_cpi, 2),
        "global_avg_real_rate": r2(global_avg_real_rate, 2),
        "total_gdp_t_usd": r2(w_sum, 1),
        "easing_count": easing_n,
        "hold_count": hold_n,
        "tightening_count": tightening_n,
        "cycle_counts": {
            "goldilocks": int(cycle_counts.get("Goldilocks_Expansion", 0)),
            "reflation": int(cycle_counts.get("Reflation_Overheating", 0)),
            "stagflation": int(cycle_counts.get("Stagflation_Pressure", 0)),
            "slowdown": int(cycle_counts.get("Slowdown_Disinflation", 0)),
        },
        "regions": regions_out,
        "executive_takeaways": takeaways,
    }

    fb_meta = bis.get("_fallback_meta") or {}
    bis_fallback_used = bool(fb_meta.get("used"))
    data_warnings: list[str] = []
    if bis_fallback_used:
        data_warnings.append(
            f"BIS SDMX outage fallback active for {fb_meta.get('datasets', [])} (snapshot {fb_meta.get('snapshot_date', 'unknown')})."
        )

    return {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_date": latest_mkt_date,
        "model_info": {
            "agent": "Agent 10 — Global & Malaysia Economic Conditions",
            "architecture": "12-Country 5-Pillar Macro Health + Business Cycle + DOSM/BNM Live Telemetry",
            "n_countries": len(COUNTRIES),
            "data_sources": "World Bank • BIS SDMX • BNM • OpenDOSM • Yahoo Finance • Agent 2 Yields • Macro News",
            "sheet_id": DEFAULT_DEST_ID,
            "bis_fallback_used": bis_fallback_used,
            "data_warnings": data_warnings,
        },
        "overview": overview,
        "countries": country_records,
        "malaysia_spotlight": my_spot,
        "time_series": {
            "weekly_dates": wk_dates,
            "equity_indices": eq_series,
            "fx_strength": fx_series,
            "cpi_dates": cpi_dates,
            "cpi_yoy": cpi_panel,
            "policy_dates": pol_dates,
            "policy_rates": pol_panel,
            "reer_dates": reer_dates,
            "reer": reer_panel,
            "gdp_dates": gdp_dates,
            "gdp_growth": gdp_panel,
        },
        "news": news,
    }


# =============================================================================
# 6. CSV & GOOGLE SHEETS TAB BUILDERS (6 TABS + HEATMAPS + 6 CHARTS)
# =============================================================================


def build_executive_summary_tab(payload: dict[str, Any], dest_id: str) -> list[list[Any]]:
    ov = payload["overview"]
    my = next(c for c in payload["countries"] if c["code"] == "MY")
    rows: list[list[Any]] = [
        ["Agent 10 — Global & Malaysia Economic Conditions Intelligence (Executive Summary)", "", "", "", "", ""],
        ["Generated_UTC", payload["generated_at"], "Latest_Market_Date", payload["latest_date"], "Sheet_ID", dest_id or "Local/GitHub JSON"],
        [],
        ["SECTION 1: GLOBAL & MALAYSIA MACRO PULSE", "", "", "", "", ""],
        ["Metric", "Value", "Context / Regime", "Benchmark / Detail", "", ""],
        ["Global Economic Health Score (0-100)", ov["global_health_score"], ov["global_regime_label"], f"GDP-Weighted ({ov['total_gdp_t_usd']}T USD across 12 economies)", "", ""],
        ["Malaysia Economic Health Score (0-100)", my["health_score"], f"Rank #{my['health_rank']}/12 ({my['cycle_label']})", f"DOSM {my['gdp_as_of']} GDP {fmt_v(my['gdp_growth_yoy'], '+.1f', '%')} | CPI {fmt_v(my['cpi_yoy'], '.2f', '%')} | OPR {fmt_v(my['policy_rate_pct'], '.2f', '%')}", "", ""],
        ["Global GDP-Weighted Growth (YoY %)", ov["global_gdp_growth_yoy"], "Major Economies", "World Bank + Live DOSM", "", ""],
        ["Global Median CPI Inflation (YoY %)", ov["global_median_cpi_yoy"], "Monthly BIS/DOSM", f"Avg Real Policy Rate: {ov['global_avg_real_rate']:+.2f}%", "", ""],
        ["Central Bank Stance Split (12M)", f"{ov['easing_count']} Easing / {ov['hold_count']} Hold / {ov['tightening_count']} Tightening", "Monetary Cycle", "BIS WS_CBPOL + BNM + Agent 2", "", ""],
        [],
        ["SECTION 2: REGIONAL MACRO BREAKDOWN", "", "", "", "", ""],
        ["Region", "Countries", "Avg_Health_Score", "Avg_GDP_YoY_Pct", "Avg_CPI_YoY_Pct", "Avg_Equity_1Y_Pct"],
    ]
    for reg in ov["regions"]:
        rows.append([reg["label"], reg["n_countries"], reg["avg_health"], reg["avg_gdp_yoy"], reg["avg_cpi_yoy"], reg["avg_eq_1y"]])

    rows.extend([[], ["SECTION 3: EXECUTIVE GLOBAL & MALAYSIA TAKEAWAYS", "", "", "", "", ""], ["Takeaway_#", "Macro Intelligence Signal", "", "", "", ""]])
    for idx, tk in enumerate(ov["executive_takeaways"], start=1):
        rows.append([idx, tk, "", "", "", ""])
    return mrn.normalize_rect(rows)


def build_country_scorecards_tab(payload: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["Agent 10 — 12-Country Macroeconomic Scorecards & Markets", "", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        [f"As of {payload['latest_date']} | Sources: World Bank, BIS SDMX, BNM, OpenDOSM, Yahoo Finance, Agent 2", "", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        [
            "Code", "Country", "Region", "Rank", "Health_Score", "Business_Cycle",
            "GDP_YoY_Pct", "CPI_YoY_Pct", "Unemp_Pct", "Policy_Rate_Pct", "Real_Rate_Pct",
            "Curr_Acct_GDP", "Gov_Debt_GDP", "Equity_1Y_Pct", "FX_1Y_Pct", "Property_YoY_Pct",
        ],
    ]
    for c in sorted(payload["countries"], key=lambda x: x["health_rank"]):
        rows.append([
            c["code"], c["name"], c["region"], c["health_rank"], c["health_score"], c["cycle_label"],
            c["gdp_growth_yoy"], c["cpi_yoy"], c["unemployment_pct"], c["policy_rate_pct"], c["real_policy_rate_pct"],
            c["current_account_gdp"], c["gov_debt_gdp"], c["equity_ret_1y"], c["fx_ret_1y"], c["property_yoy_pct"],
        ])
    return mrn.normalize_rect(rows)


def build_malaysia_deep_dive_tab(payload: dict[str, Any]) -> list[list[Any]]:
    sp = payload["malaysia_spotlight"]
    rows: list[list[Any]] = [
        ["Agent 10 — Malaysia Official Macroeconomic Deep-Dive (DOSM + Bank Negara Malaysia)", "", "", "", "", ""],
        [f"OPR: {sp.get('opr_rate')}% ({sp.get('opr_date')}) | GDP {sp.get('latest_gdp_quarter')}: {sp.get('latest_gdp_yoy')}% | CPI {sp.get('latest_cpi_month')}: {sp.get('latest_headline_cpi_yoy')}%", "", "", "", "", ""],
        [],
        ["SECTION 1: MALAYSIA GDP BY SUPPLY SECTOR (DOSM)", "", "", "", "", ""],
        ["Sector", "Share_of_GDP_Pct", "YoY_Growth_Pct", "QoQ_Growth_Pct", "Real_RM_Billion", "Quarter"],
    ]
    for s in sp.get("supply_sectors", []):
        rows.append([s["label"], s["share_pct"], s["yoy_pct"], s["qoq_pct"], s["abs_rm_b"], sp.get("supply_quarter")])

    rows.extend([[], ["SECTION 2: MALAYSIA GDP BY EXPENDITURE (DOSM)", "", "", "", "", ""], ["Component", "Share_of_GDP_Pct", "YoY_Growth_Pct", "QoQ_Growth_Pct", "Real_RM_Billion", "Quarter"]])
    for d in sp.get("demand_components", []):
        rows.append([d["label"], d["share_pct"], d["yoy_pct"], d["qoq_pct"], d["abs_rm_b"], sp.get("supply_quarter")])

    rows.extend([[], [f"SECTION 3: MALAYSIA EXTERNAL TRADE BY SITC ({sp.get('trade_month')})", "", "", "", "", ""], ["SITC_Section", "Exports_RM_B", "Imports_RM_B", "Balance_RM_B", "Export_Share_Pct", "Month"]])
    for t in sp.get("trade_sitc", []):
        rows.append([t["label"], t["exports_rm_b"], t["imports_rm_b"], t["balance_rm_b"], t["export_share_pct"], sp.get("trade_month")])

    rows.extend([[], [f"SECTION 4: BANK NEGARA MALAYSIA OFFICIAL FX RATES ({sp.get('bnm_fx_date')})", "", "", "", "", ""], ["Currency", "Pair", "Middle_Rate", "Buying_Rate", "Selling_Rate", "Date"]])
    for fx in sp.get("bnm_fx", []):
        rows.append([fx["currency"], fx["pair"], fx["middle_rate"], fx["buying_rate"], fx["selling_rate"], fx["date"]])

    rows.extend([[], ["SECTION 5: MALAYSIA EXPORT COMMODITY & TECH DRIVERS", "", "", "", "", ""], ["Driver", "Price", "Unit", "1M_Pct", "3M_Pct", "1Y_Pct"]])
    for cd in sp.get("commodity_drivers", []):
        rows.append([cd["label"], cd["price"], cd["unit"], cd["ret_1m"], cd["ret_3m"], cd["ret_1y"]])
    return mrn.normalize_rect(rows)


def build_time_series_df(payload: dict[str, Any]) -> pd.DataFrame:
    ts = payload["time_series"]
    rows = []
    cpi_dates = ts["cpi_dates"]
    pol_dates = ts["policy_dates"]
    all_months = sorted({d[:7] for d in cpi_dates} | {d[:7] for d in pol_dates})
    cpi_idx = {d[:7]: i for i, d in enumerate(cpi_dates)}
    pol_idx = {d[:7]: i for i, d in enumerate(pol_dates)}
    for ym in all_months:
        rec: dict[str, Any] = {"Date": f"{ym}-01"}
        ci = cpi_idx.get(ym)
        pi = pol_idx.get(ym)
        for c in COUNTRIES:
            c_arr = ts["cpi_yoy"].get(c.code, [])
            p_arr = ts["policy_rates"].get(c.code, [])
            rec[f"CPI_{c.code}"] = c_arr[ci] if (ci is not None and ci < len(c_arr)) else None
            rec[f"Policy_{c.code}"] = p_arr[pi] if (pi is not None and pi < len(p_arr)) else None
        rows.append(rec)
    return pd.DataFrame(rows)


def build_central_banks_news_tab(payload: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["Agent 10 — Global Central Banks, Policy Stance & Live Macro News", "", "", "", "", ""],
        [f"As of {payload['latest_date']}", "", "", "", "", ""],
        [],
        ["SECTION 1: CENTRAL BANK POLICY MATRIX", "", "", "", "", ""],
        ["Central_Bank", "Country", "Rate_Pct", "12M_Chg_pp", "Real_Rate_Pct", "Stance"],
    ]
    for c in payload["countries"]:
        rows.append([c["central_bank"], c["name"], c["policy_rate_pct"], c["policy_rate_12m_chg"], c["real_policy_rate_pct"], c["policy_stance"]])

    rows.extend([[], ["SECTION 2: LIVE GLOBAL & MALAYSIA MACRO NEWS RADAR", "", "", "", "", ""], ["Published", "Source", "Focus", "Sentiment", "Headline", "URL"]])
    for n in payload["news"].get("items", []):
        rows.append([n["published_at"], n["source"], n["focus"], n["sentiment"].upper(), n["title"], n["url"]])
    return mrn.normalize_rect(rows)


def build_visual_dashboard_tab(payload: dict[str, Any]) -> tuple[list[list[Any]], dict[str, Any]]:
    """Build compact plotting tables for 6 native embedded Google Sheets charts on Visual_Dashboard."""
    rows: list[list[Any]] = [
        ["Agent 10 — Global & Malaysia Economic Conditions Visual Dashboard (6 Native Charts)", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        [f"As of {payload['latest_date']} | Global Health: {payload['overview']['global_health_score']}/100 ({payload['overview']['global_regime_label']})", "", "", "", "", "", "", "", "", "", "", "", "", ""],
    ]
    # Reserve rows 3..64 for 3x2 chart grid, then place clean chart backing tables starting at row 66 (0-indexed 65)
    while len(rows) < 65:
        rows.append([""] * 14)
    meta: dict[str, Any] = {}

    # Table 1: 12-Country Health Score, GDP Growth, CPI Inflation, Real Policy Rate (cols A..E)
    t1_sr = len(rows)
    rows.append(["Country", "Health_Score", "GDP_YoY_Pct", "CPI_YoY_Pct", "Real_Policy_Rate"])
    for c in sorted(payload["countries"], key=lambda x: x["health_rank"]):
        rows.append([c["short_name"], c["health_score"], c["gdp_growth_yoy"], c["cpi_yoy"], c["real_policy_rate_pct"]])
    meta["t1"] = (t1_sr, len(rows))
    rows.append([])

    # Table 2: Malaysia Quarterly Real GDP Trajectory (16Q DOSM, cols A..C)
    t2_sr = len(rows)
    rows.append(["Malaysia_Quarter", "GDP_YoY_Pct", "GDP_QoQ_Pct"])
    for q in payload["malaysia_spotlight"].get("gdp_quarterly", []):
        rows.append([q["quarter"], q["yoy_pct"], q["qoq_pct"]])
    meta["t2"] = (t2_sr, len(rows))
    rows.append([])

    # Table 3: Malaysia Supply Sectors & Demand Growth YoY % (DOSM, cols A..B)
    t3_sr = len(rows)
    rows.append(["Malaysia_Sector_Driver", "YoY_Growth_Pct"])
    for s in payload["malaysia_spotlight"].get("supply_sectors", []):
        rows.append([f"Supply: {s['label']}", s["yoy_pct"]])
    for d in payload["malaysia_spotlight"].get("demand_components", []):
        rows.append([f"Demand: {d['label']}", d["yoy_pct"]])
    meta["t3"] = (t3_sr, len(rows))
    rows.append([])

    # Table 4: 5Y Monthly CPI & Policy Rates for Key Benchmarks (MY, US, CN, SG, EU, JP; cols A..M)
    ts = payload["time_series"]
    cpi_dates = ts.get("cpi_dates", [])
    pol_dates = ts.get("policy_dates", [])
    key_ctys = ["MY", "US", "CN", "SG", "EU", "JP"]
    t4_sr = len(rows)
    rows.append([
        "Month",
        "CPI_MY", "CPI_US", "CPI_CN", "CPI_SG", "CPI_EU", "CPI_JP",
        "Rate_MY", "Rate_US", "Rate_CN", "Rate_SG", "Rate_EU", "Rate_JP",
    ])
    cpi_idx = {d[:7]: i for i, d in enumerate(cpi_dates)}
    pol_idx = {d[:7]: i for i, d in enumerate(pol_dates)}
    all_months = sorted(set(cpi_idx.keys()) | set(pol_idx.keys()))[-60:]
    for ym in all_months:
        rec: list[Any] = [ym]
        ci = cpi_idx.get(ym)
        pi = pol_idx.get(ym)
        for cc in key_ctys:
            arr = ts.get("cpi_yoy", {}).get(cc, [])
            rec.append(arr[ci] if (ci is not None and ci < len(arr) and arr[ci] is not None) else "")
        for cc in key_ctys:
            arr = ts.get("policy_rates", {}).get(cc, [])
            rec.append(arr[pi] if (pi is not None and pi < len(arr) and arr[pi] is not None) else "")
        rows.append(rec)
    meta["t4"] = (t4_sr, len(rows))

    return mrn.normalize_rect(rows), meta


def build_color_scale_specs(tab_rows_map: dict[str, list[list[str]]]) -> list[dict[str, Any]]:
    rules: list[dict[str, Any]] = []

    def add_rg(tab: str, sr: int, er: int, sc: int, ec: int, vmin: float, vmid: float, vmax: float) -> None:
        if er > sr:
            rules.append({
                "tab": tab, "start_row": sr, "end_row": er, "start_col": sc, "end_col": ec,
                "min_val": vmin, "mid_val": vmid, "max_val": vmax,
                "min_hex": "#F8696B", "mid_hex": "#FFFFFF", "max_hex": "#63BE7B",
            })

    def add_risk(tab: str, sr: int, er: int, sc: int, ec: int, vmin: float, vmid: float, vmax: float) -> None:
        if er > sr:
            rules.append({
                "tab": tab, "start_row": sr, "end_row": er, "start_col": sc, "end_col": ec,
                "min_val": vmin, "mid_val": vmid, "max_val": vmax,
                "min_hex": "#63BE7B", "mid_hex": "#FFEB84", "max_hex": "#F8696B",
            })

    sc = tab_rows_map.get("Country_Scorecards", [])
    if len(sc) > 3:
        n_end = len(sc)
        # Col E (4): Health_Score
        add_rg("Country_Scorecards", 3, n_end, 4, 5, 45.0, 65.0, 80.0)
        # Col G (6): GDP_YoY_Pct
        add_rg("Country_Scorecards", 3, n_end, 6, 7, 0.0, 2.5, 6.0)
        # Col H (7): CPI_YoY_Pct (higher = inflation pressure)
        add_risk("Country_Scorecards", 3, n_end, 7, 8, 1.5, 2.8, 5.0)
        # Col K (10): Real_Rate_Pct
        add_rg("Country_Scorecards", 3, n_end, 10, 11, -1.5, 1.0, 3.0)
        # Col L (11): Curr_Acct_GDP
        add_rg("Country_Scorecards", 3, n_end, 11, 12, -4.0, 0.0, 6.0)
        # Col M (12): Gov_Debt_GDP (higher = fiscal risk)
        add_risk("Country_Scorecards", 3, n_end, 12, 13, 45.0, 85.0, 160.0)
        # Cols N..P (13..16): Equity_1Y, FX_1Y, Property_YoY
        add_rg("Country_Scorecards", 3, n_end, 13, 16, -15.0, 0.0, 25.0)

    my_rows = tab_rows_map.get("Malaysia_Deep_Dive", [])
    if my_rows:
        # Highlight Supply Sectors YoY % (col C = 2)
        s1 = next((i for i, r in enumerate(my_rows) if r and r[0] == "Sector"), None)
        s2 = next((i for i, r in enumerate(my_rows) if r and r[0] == "Component"), None)
        s3 = next((i for i, r in enumerate(my_rows) if r and r[0] == "SITC_Section"), None)
        if s1 is not None and s2 is not None and s2 - 2 > s1 + 1:
            add_rg("Malaysia_Deep_Dive", s1 + 1, s2 - 2, 2, 4, -6.0, 2.0, 10.0)
        if s2 is not None and s3 is not None and s3 - 2 > s2 + 1:
            add_rg("Malaysia_Deep_Dive", s2 + 1, s3 - 2, 2, 4, -5.0, 3.0, 15.0)

    return rules


def build_chart_specs(meta: dict[str, Any]) -> list[dict[str, Any]]:
    t1_sr, t1_er = meta["t1"]
    t2_sr, t2_er = meta["t2"]
    t3_sr, t3_er = meta["t3"]
    t4_sr, t4_er = meta["t4"]

    return [
        # Row 1 Left: 12-Country Economic Health Ranking
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 2, "anchor_col": 0,
            "chart_type": "BAR", "title": "Global Economic Health Score Ranking (12 Major Economies, 0-100)",
            "width": 660, "height": 360, "x_title": "Composite Health Score (0-100)",
            "domain": {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 1, "ec": 2, "color": "#1F4E78"},
            ],
        },
        # Row 1 Right: Real GDP Growth vs Headline CPI Inflation by Country
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 2, "anchor_col": 7,
            "chart_type": "COLUMN", "title": "Real GDP Growth vs Headline CPI Inflation (%) — 12 Economies",
            "width": 660, "height": 360, "y_left_title": "YoY (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 2, "ec": 3, "color": "#22C55E"},
                {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 3, "ec": 4, "color": "#F59E0B"},
            ],
        },
        # Row 2 Left: Malaysia Quarterly Real GDP Trajectory (DOSM)
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 22, "anchor_col": 0,
            "chart_type": "LINE", "title": "Malaysia Quarterly Real GDP Trajectory — YoY & QoQ % (DOSM)",
            "width": 660, "height": 360, "x_title": "Quarter", "y_left_title": "Growth (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t2_sr, "er": t2_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t2_sr, "er": t2_er, "sc": 1, "ec": 2, "color": "#22C55E", "line_width": 3},
                {"tab": "Visual_Dashboard", "sr": t2_sr, "er": t2_er, "sc": 2, "ec": 3, "color": "#38BDF8", "line_width": 2, "dashed": True},
            ],
        },
        # Row 2 Right: Malaysia Supply Sectors & Demand Drivers YoY %
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 22, "anchor_col": 7,
            "chart_type": "BAR", "title": "Malaysia GDP Supply Sectors & Demand Components (YoY % — DOSM)",
            "width": 660, "height": 360, "x_title": "YoY Growth (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t3_sr, "er": t3_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t3_sr, "er": t3_er, "sc": 1, "ec": 2, "color": "#0EA5E9"},
            ],
        },
        # Row 3 Left: Cross-Country Monthly CPI Inflation (MY, US, CN, SG, EU, JP)
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 42, "anchor_col": 0,
            "chart_type": "LINE", "title": "Monthly Headline CPI Inflation (%) — MY, US, CN, SG, EU & JP (5Y)",
            "width": 660, "height": 360, "x_title": "Month", "y_left_title": "CPI YoY (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 1, "ec": 2, "color": "#22C55E", "line_width": 3},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 2, "ec": 3, "color": "#38BDF8", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 3, "ec": 4, "color": "#F43F5E", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 4, "ec": 5, "color": "#14B8A6", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 5, "ec": 6, "color": "#F59E0B", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 6, "ec": 7, "color": "#A855F7", "line_width": 2},
            ],
        },
        # Row 3 Right: Cross-Country Central Bank Policy Rates (MY OPR, Fed, PBOC, SORA, ECB, BOJ)
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 42, "anchor_col": 7,
            "chart_type": "LINE", "title": "Central Bank Policy Rates (%) — MY OPR, Fed, PBOC, SORA, ECB & BOJ (5Y)",
            "width": 660, "height": 360, "x_title": "Month", "y_left_title": "Policy Rate (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 7, "ec": 8, "color": "#22C55E", "line_width": 3},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 8, "ec": 9, "color": "#38BDF8", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 9, "ec": 10, "color": "#F43F5E", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 10, "ec": 11, "color": "#14B8A6", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 11, "ec": 12, "color": "#F59E0B", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 12, "ec": 13, "color": "#A855F7", "line_width": 2},
            ],
        },
    ]


def publish_agent10_to_sheets(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    backend: str = "auto",
) -> None:
    if not dest_id:
        raise ValueError("Agent 10 destination Google Sheet ID is empty. Pass --dest-id or set GLOBAL_ECON_SHEET_ID.")
    chosen = mrn.resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} Agent 10 tabs + heatmaps + {len(chart_specs)} charts via {chosen} -> {dest_id}", flush=True)
    if chosen == "webapp":
        for tab_idx, (tab_name, csv_path, freeze_col_a, is_multi) in enumerate(tab_specs):
            with csv_path.open("r", encoding="utf-8", newline="") as f:
                all_rows = list(csv.reader(f))
            n_rows = len(all_rows)
            n_cols = max((len(r) for r in all_rows), default=1)
            print(f"  Uploading '{tab_name}' ({n_rows} rows x {n_cols} cols)...", flush=True)
            mrn.call_apps_script({
                "action": "prepare_tab", "dest_id": dest_id, "tab_name": tab_name,
                "rename_sheet1": tab_idx == 0, "rows": n_rows, "cols": n_cols,
            })
            for start in range(0, n_rows, 500):
                end = min(start + 500, n_rows)
                chunk = []
                for i in range(start, end):
                    casted = mrn._cast_sheet_row(all_rows[i], is_header=(i == 0))
                    if len(casted) < n_cols:
                        casted = casted + [""] * (n_cols - len(casted))
                    chunk.append(casted)
                mrn.call_apps_script({
                    "action": "write_chunk", "dest_id": dest_id, "tab_name": tab_name,
                    "start_row": start + 1, "values": chunk,
                })
            sec_rows, sub_rows = [], []
            if is_multi:
                for idx, r in enumerate(all_rows):
                    if idx > 0 and r and str(r[0]).startswith("SECTION "):
                        sec_rows.append(idx + 1)
                    elif idx > 0 and r and str(r[0]).strip() in SUBHEADER_TOKENS:
                        sub_rows.append(idx + 1)
            mrn.call_apps_script({
                "action": "format_tab", "dest_id": dest_id, "tab_name": tab_name,
                "n_cols": n_cols, "freeze_col_a": freeze_col_a,
                "section_rows": sec_rows, "subheader_rows": sub_rows,
            })
        if color_scales:
            mrn.call_apps_script({"action": "apply_color_scales", "dest_id": dest_id, "rules": color_scales})
            print(f"  Applied {len(color_scales)} heatmap color scale rules.", flush=True)
        if chart_specs:
            mrn.call_apps_script({"action": "rebuild_charts", "dest_id": dest_id, "charts": chart_specs})
            print(f"  Built {len(chart_specs)} native charts on Visual_Dashboard.", flush=True)
        return

    mrn.publish_to_sheets(dest_id, tab_specs, color_scales, chart_specs, backend=chosen)


# =============================================================================
# 7. MAIN ORCHESTRATOR
# =============================================================================


def main() -> None:
    parser = argparse.ArgumentParser(description="Agent 10: Global & Malaysia Economic Conditions Intelligence")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Optional Agent 10 Destination Google Sheet ID")
    parser.add_argument("--proc-dir", default=str(BASE_DIR / "data" / "processed"), help="Local Agent 2 CSV directory")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "global_economy"), help="Output directory for Agent 10")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Run strictly from cached data")
    parser.add_argument("--skip-upload", action="store_true", help="Write local CSVs & JSON without uploading to Sheets")
    parser.add_argument("--sync-android-fallback", action="store_true", help="Copy global_economy.json into android-app assets")
    args = parser.parse_args()

    out_dir = Path(args.output_dir)
    cache_dir = out_dir / "cache"
    out_dir.mkdir(parents=True, exist_ok=True)
    cache_dir.mkdir(parents=True, exist_ok=True)

    print("[1/6] Fetching World Bank & BIS SDMX official macroeconomic data (12 economies)...", flush=True)
    wb = fetch_world_bank_data(cache_dir, skip_fetch=args.skip_fetch)
    bis = fetch_bis_data(cache_dir, skip_fetch=args.skip_fetch)

    print("[2/6] Fetching live Malaysia official telemetry (Bank Negara Malaysia + OpenDOSM)...", flush=True)
    my_raw = fetch_malaysia_official_data(cache_dir, skip_fetch=args.skip_fetch)

    print("[3/6] Fetching 5Y global equity, FX, ETF & commodity market data + Agent 2 yields...", flush=True)
    prices = fetch_market_prices(cache_dir, skip_fetch=args.skip_fetch)
    etf_vals = fetch_etf_valuations(cache_dir, skip_fetch=args.skip_fetch)
    agent2_ctx = load_agent2_sovereign_context(Path(args.proc_dir))
    news = fetch_macro_news(cache_dir, skip_fetch=args.skip_fetch)

    print("[4/6] Computing 12-country 5-pillar Economic Health Scores, Cycles & Malaysia Deep-Dive...", flush=True)
    payload = compute_global_economy_analytics(wb, bis, my_raw, prices, etf_vals, agent2_ctx, news)
    if args.dest_id:
        payload["model_info"]["sheet_id"] = args.dest_id

    print(f"[5/6] Writing 6 CSV tabs & mobile JSON feed to {out_dir}...", flush=True)
    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_sc = out_dir / "Country_Scorecards.csv"
    p_my = out_dir / "Malaysia_Deep_Dive.csv"
    p_ts = out_dir / "Global_Macro_TimeSeries.csv"
    p_cb = out_dir / "Central_Banks_and_News.csv"
    p_json = out_dir / "global_economy.json"

    exec_rows = build_executive_summary_tab(payload, args.dest_id)
    dash_rows, dash_meta = build_visual_dashboard_tab(payload)
    sc_rows = build_country_scorecards_tab(payload)
    my_rows = build_malaysia_deep_dive_tab(payload)
    ts_df = build_time_series_df(payload)
    cb_rows = build_central_banks_news_tab(payload)

    mrn.save_rows_csv(exec_rows, p_exec)
    mrn.save_rows_csv(dash_rows, p_dash)
    mrn.save_rows_csv(sc_rows, p_sc)
    mrn.save_rows_csv(my_rows, p_my)
    mrn.save_clean_csv(ts_df, p_ts, decimals=2)
    mrn.save_rows_csv(cb_rows, p_cb)

    p_json.write_text(json.dumps(payload, separators=(",", ":"), allow_nan=False), encoding="utf-8")

    if args.sync_android_fallback:
        fb_path = BASE_DIR / "android-app" / "app" / "src" / "main" / "assets" / "global_economy_fallback.json"
        fb_path.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(p_json, fb_path)
        print(f"  Synced bundled Android fallback asset -> {fb_path} ({fb_path.stat().st_size / 1024:.1f} KB)", flush=True)

    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, False),
        ("Country_Scorecards", p_sc, True, False),
        ("Malaysia_Deep_Dive", p_my, False, True),
        ("Global_Macro_TimeSeries", p_ts, True, False),
        ("Central_Banks_and_News", p_cb, False, True),
    ]

    ov = payload["overview"]
    my = next(c for c in payload["countries"] if c["code"] == "MY")
    tab_rows_map: dict[str, list[list[str]]] = {}
    print("\n=== AGENT 10 (GLOBAL & MALAYSIA ECONOMIC CONDITIONS) SUMMARY ===", flush=True)
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        print(f"  - {tname:26s}: {len(r_all):4d} rows x {max((len(r) for r in r_all), default=0):2d} cols", flush=True)
    print(f"  - Mobile JSON feed          : {p_json.stat().st_size / 1024:.1f} KB", flush=True)
    print(f"  - Global Health Score       : {ov['global_health_score']:.1f}/100 ({ov['global_regime_label']})", flush=True)
    print(f"  - Malaysia Spotlight        : #{my['health_rank']}/12 ({fmt_v(my['health_score'], '.1f')}/100) | {my['cycle_label']} | GDP {fmt_v(my['gdp_growth_yoy'], '+.1f', '%')} | CPI {fmt_v(my['cpi_yoy'], '.2f', '%')} | OPR {fmt_v(my['policy_rate_pct'], '.2f', '%')}", flush=True)
    print("  - Top 5 Health Ranking      :", ", ".join(f"{c['code']}({c['health_score']})" for c in sorted(payload["countries"], key=lambda x: x["health_rank"])[:5]), flush=True)

    if not args.skip_upload:
        if not args.dest_id:
            print("[6/6] Skipping Google Sheets upload: GLOBAL_ECON_SHEET_ID not configured yet.", flush=True)
        else:
            color_scales = build_color_scale_specs(tab_rows_map)
            chart_specs = build_chart_specs(dash_meta)
            publish_agent10_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
            print(f"Successfully published Agent 10 (6 tabs + heatmaps + {len(chart_specs)} charts) to Google Sheet: {args.dest_id}", flush=True)
    else:
        print("[6/6] --skip-upload specified; local CSVs & JSON written without Google Sheets upload.", flush=True)


if __name__ == "__main__":
    main()
