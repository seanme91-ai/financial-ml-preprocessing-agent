"""
Daily Financial Market & US Macro Data Fetcher & Google Sheet Appender (Agent 1).

Fetches strict settled closing prices, yields, central bank policy rates, and
14 US macroeconomic FRED series (BOPTEXP, BOPTIMP, BOPGSTB, MTSO133FMS, MTSR133FMS,
MTSDS133FMS, GDP, GDPC1, CPIAUCSL, PPIACO, DFII10, REAINTRATREARAT10Y, M2SL, PNFI)
for the previous completed trading day (Monday-Friday, zero intraday leakage)
across all 63 global multi-asset & macro series from official/free feeds (Yahoo Finance,
US Treasury, NY Fed, ECB, BIS, HKMA, CFETS/PBOC, ChinaBond, MAS, FRED) and appends a
single daily row (stamped with that trading date, with chronological/duplicate
guard) to the 'Financial Data Updates' source Google Sheet.

Automatically detects if newly configured Yahoo Finance or FRED series are missing from
the source Google Sheet header row, downloads their full historical series, and
backfills the expanded columns in-place (strictly causally) before appending the latest daily row.

Scheduled Tue-Sat at 09:00 Asia/Singapore (01:00 UTC), after Mon-Fri US markets settle.

Usage:
    py fetch_daily_data.py --dry-run          # Fetch settled closes & print row without writing
    py fetch_daily_data.py --backend webapp   # Run via Google Apps Script bridge (GitHub Actions)
    py fetch_daily_data.py --backend gsheets  # Run locally via Antigravity gsheets CLI
"""

from __future__ import annotations

import argparse
import bisect
import csv
import gzip
import io
import json
import math
import os
import re
import shutil
import socket
import subprocess
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any

import yfinance as yf

BASE_DIR = Path(__file__).resolve().parent
SGT = timezone(timedelta(hours=8))
USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"


def load_dotenv(env_path: Path) -> None:
    if not env_path.exists():
        return
    for raw_line in env_path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        key = key.strip()
        val = val.strip().strip('"').strip("'")
        if key and key not in os.environ:
            os.environ[key] = val


load_dotenv(BASE_DIR / ".env")

# Yahoo Finance mapping for 36 market assets (plus ^TNX/^TYX as yield fallbacks)
YF_TICKER_MAP: dict[str, str] = {
    "S&P 500": "^GSPC",
    "Dow Jones": "^DJI",
    "Nasdaq Composite": "^IXIC",
    "FTSE 100": "^FTSE",
    "DAX": "^GDAXI",
    "Nikkei 225": "^N225",
    "Hang Seng": "^HSI",
    "CSI 300": "000300.SS",
    "Shanghai Composite": "000001.SS",
    "STI": "^STI",
    "US Agg Bond (AGG)": "AGG",
    "US 20+Y Treasury (TLT)": "TLT",
    "US High Yield (HYG)": "HYG",
    "Global Agg Bond (BNDX)": "BNDX",
    "Gold (USD/oz)": "GC=F",
    "Silver (USD/oz)": "SI=F",
    "WTI Crude (USD/bbl)": "CL=F",
    "Brent Crude (USD/bbl)": "BZ=F",
    "Copper (USD/lb)": "HG=F",
    "Natural Gas (USD/MMBtu)": "NG=F",
    "RBOB Gasoline (USD/gal)": "RB=F",
    "Heating Oil (USD/gal)": "HO=F",
    "Wheat (USc/bu)": "ZW=F",
    "Corn (USc/bu)": "ZC=F",
    "Soybeans (USc/bu)": "ZS=F",
    "Soybean Oil (USc/lb)": "ZL=F",
    "Soybean Meal (USD/st)": "ZM=F",
    "Coffee (USc/lb)": "KC=F",
    "Sugar (USc/lb)": "SB=F",
    "DXY": "DX-Y.NYB",
    "EUR/USD": "EURUSD=X",
    "USD/JPY": "JPY=X",
    "GBP/USD": "GBPUSD=X",
    "USD/CNY": "CNY=X",
    "USD/SGD": "SGD=X",
    "USD/MYR": "MYR=X",
}

# Official FRED US macroeconomic & real-rate series: col_name -> (fred_id, freq, decimals)
FRED_SERIES_MAP: dict[str, tuple[str, str, int]] = {
    "US Exports (BOPTEXP, M USD)": ("BOPTEXP", "M", 1),
    "US Imports (BOPTIMP, M USD)": ("BOPTIMP", "M", 1),
    "US Trade Balance (BOPGSTB, M USD)": ("BOPGSTB", "M", 1),
    "US Fed Outlays (MTSO133FMS, M USD)": ("MTSO133FMS", "M", 2),
    "US Fed Receipts (MTSR133FMS, M USD)": ("MTSR133FMS", "M", 2),
    "US Fed Surplus/Deficit (MTSDS133FMS, M USD)": ("MTSDS133FMS", "M", 2),
    "US Nominal GDP (GDP, B USD)": ("GDP", "Q", 3),
    "US Real GDP (GDPC1, B 2017 USD)": ("GDPC1", "Q", 3),
    "US CPI (CPIAUCSL, Index)": ("CPIAUCSL", "M", 3),
    "US PPI All Comm (PPIACO, Index)": ("PPIACO", "M", 3),
    "US 10Y TIPS Real Yield (DFII10, pct)": ("DFII10", "D", 2),
    "US 10Y Real Rate (REAINTRATREARAT10Y, pct)": ("REAINTRATREARAT10Y", "M", 4),
    "US M2 Money Stock (M2SL, B USD)": ("M2SL", "M", 1),
    "US Nonres CapEx (PNFI, B USD)": ("PNFI", "Q", 3),
    "US Federal Debt (% GDP, GFDEGDQ188S)": ("GFDEGDQ188S", "Q", 2),
    "US Unemployment Rate (UNRATE, pct)": ("UNRATE", "M", 2),
    "US HY Credit Spread (BAMLH0A0HYM2, pct)": ("BAMLH0A0HYM2", "D", 2),
}

# Multi-maturity sovereign yield curve columns across 7 major economies (34 new + 5 existing = 39 curve tenors)
# Existing: US 2Y/10Y/30Y, China 10Y, SG 10Y
YIELD_CURVE_NEW_COLS: list[str] = [
    # United States (adds 3M, 6M, 1Y, 5Y alongside existing 2Y, 10Y, 30Y)
    "US 3M Yield (pct)",
    "US 6M Yield (pct)",
    "US 1Y Yield (pct)",
    "US 5Y Yield (pct)",
    # Euro Area AAA Sovereign Spot Curve (ECB)
    "EA 3M Yield (pct)",
    "EA 6M Yield (pct)",
    "EA 1Y Yield (pct)",
    "EA 2Y Yield (pct)",
    "EA 5Y Yield (pct)",
    "EA 10Y Yield (pct)",
    "EA 30Y Yield (pct)",
    # United Kingdom Nominal Gilt Spot Curve (Bank of England)
    "UK 6M Yield (pct)",
    "UK 1Y Yield (pct)",
    "UK 2Y Yield (pct)",
    "UK 5Y Yield (pct)",
    "UK 10Y Yield (pct)",
    "UK 20Y Yield (pct)",
    "UK 30Y Yield (pct)",
    # Japan Government Bond Curve (Ministry of Finance Japan)
    "JP 1Y Yield (pct)",
    "JP 2Y Yield (pct)",
    "JP 5Y Yield (pct)",
    "JP 10Y Yield (pct)",
    "JP 30Y Yield (pct)",
    # China Government Bond Curve (ChinaBond / EastMoney; alongside existing China 10Y)
    "China 2Y Yield (pct)",
    "China 5Y Yield (pct)",
    "China 30Y Yield (pct)",
    # Singapore Government Securities Curve (MAS / data.gov.sg; alongside existing SG 10Y)
    "SG 1Y Yield (pct)",
    "SG 2Y Yield (pct)",
    "SG 5Y Yield (pct)",
    "SG 20Y Yield (pct)",
    # Canada Government Benchmark Bond Curve (Bank of Canada Valet)
    "CA 2Y Yield (pct)",
    "CA 5Y Yield (pct)",
    "CA 10Y Yield (pct)",
    "CA 30Y Yield (pct)",
]

# Preferred insertion anchor (insert new column immediately after anchor if missing from Sheet1)
NEW_COL_ANCHORS: dict[str, str] = {
    "RBOB Gasoline (USD/gal)": "Natural Gas (USD/MMBtu)",
    "Heating Oil (USD/gal)": "RBOB Gasoline (USD/gal)",
    "Soybean Oil (USc/lb)": "Soybeans (USc/bu)",
    "Soybean Meal (USD/st)": "Soybean Oil (USc/lb)",
    "USD/MYR": "USD/SGD",
    "US 3M Yield (pct)": "USD/MYR",
    "US 6M Yield (pct)": "US 3M Yield (pct)",
    "US 1Y Yield (pct)": "US 6M Yield (pct)",
    "US 5Y Yield (pct)": "US 2Y Yield (pct)",
    "EA 3M Yield (pct)": "US 30Y Yield (pct)",
    "EA 6M Yield (pct)": "EA 3M Yield (pct)",
    "EA 1Y Yield (pct)": "EA 6M Yield (pct)",
    "EA 2Y Yield (pct)": "EA 1Y Yield (pct)",
    "EA 5Y Yield (pct)": "EA 2Y Yield (pct)",
    "EA 10Y Yield (pct)": "EA 5Y Yield (pct)",
    "EA 30Y Yield (pct)": "EA 10Y Yield (pct)",
    "UK 6M Yield (pct)": "EA 30Y Yield (pct)",
    "UK 1Y Yield (pct)": "UK 6M Yield (pct)",
    "UK 2Y Yield (pct)": "UK 1Y Yield (pct)",
    "UK 5Y Yield (pct)": "UK 2Y Yield (pct)",
    "UK 10Y Yield (pct)": "UK 5Y Yield (pct)",
    "UK 20Y Yield (pct)": "UK 10Y Yield (pct)",
    "UK 30Y Yield (pct)": "UK 20Y Yield (pct)",
    "JP 1Y Yield (pct)": "UK 30Y Yield (pct)",
    "JP 2Y Yield (pct)": "JP 1Y Yield (pct)",
    "JP 5Y Yield (pct)": "JP 2Y Yield (pct)",
    "JP 10Y Yield (pct)": "JP 5Y Yield (pct)",
    "JP 30Y Yield (pct)": "JP 10Y Yield (pct)",
    "CA 2Y Yield (pct)": "JP 30Y Yield (pct)",
    "CA 5Y Yield (pct)": "CA 2Y Yield (pct)",
    "CA 10Y Yield (pct)": "CA 5Y Yield (pct)",
    "CA 30Y Yield (pct)": "CA 10Y Yield (pct)",
    "SG 1Y Yield (pct)": "SG SORA (pct)",
    "SG 2Y Yield (pct)": "SG 1Y Yield (pct)",
    "SG 5Y Yield (pct)": "SG 2Y Yield (pct)",
    "SG 20Y Yield (pct)": "SG 10Y Yield (pct)",
    "China 2Y Yield (pct)": "China 5Y LPR (pct)",
    "China 5Y Yield (pct)": "China 2Y Yield (pct)",
    "China 30Y Yield (pct)": "China 10Y Yield (pct)",
    "US Exports (BOPTEXP, M USD)": "China 30Y Yield (pct)",
    "US Imports (BOPTIMP, M USD)": "US Exports (BOPTEXP, M USD)",
    "US Trade Balance (BOPGSTB, M USD)": "US Imports (BOPTIMP, M USD)",
    "US Fed Outlays (MTSO133FMS, M USD)": "US Trade Balance (BOPGSTB, M USD)",
    "US Fed Receipts (MTSR133FMS, M USD)": "US Fed Outlays (MTSO133FMS, M USD)",
    "US Fed Surplus/Deficit (MTSDS133FMS, M USD)": "US Fed Receipts (MTSR133FMS, M USD)",
    "US Nominal GDP (GDP, B USD)": "US Fed Surplus/Deficit (MTSDS133FMS, M USD)",
    "US Real GDP (GDPC1, B 2017 USD)": "US Nominal GDP (GDP, B USD)",
    "US CPI (CPIAUCSL, Index)": "US Real GDP (GDPC1, B 2017 USD)",
    "US PPI All Comm (PPIACO, Index)": "US CPI (CPIAUCSL, Index)",
    "US 10Y TIPS Real Yield (DFII10, pct)": "US PPI All Comm (PPIACO, Index)",
    "US 10Y Real Rate (REAINTRATREARAT10Y, pct)": "US 10Y TIPS Real Yield (DFII10, pct)",
    "US M2 Money Stock (M2SL, B USD)": "US 10Y Real Rate (REAINTRATREARAT10Y, pct)",
    "US Nonres CapEx (PNFI, B USD)": "US M2 Money Stock (M2SL, B USD)",
    "US Federal Debt (% GDP, GFDEGDQ188S)": "US Nonres CapEx (PNFI, B USD)",
    "US Unemployment Rate (UNRATE, pct)": "US Federal Debt (% GDP, GFDEGDQ188S)",
    "US HY Credit Spread (BAMLH0A0HYM2, pct)": "US Unemployment Rate (UNRATE, pct)",
}

DECIMALS_MAP: dict[str, int] = {
    "Copper (USD/lb)": 4,
    "Natural Gas (USD/MMBtu)": 3,
    "RBOB Gasoline (USD/gal)": 4,
    "Heating Oil (USD/gal)": 4,
    "EUR/USD": 4,
    "GBP/USD": 4,
    "USD/CNY": 4,
    "USD/SGD": 4,
    "USD/MYR": 4,
    **{col: 3 for col in YIELD_CURVE_NEW_COLS},
    **{col: dec for col, (_, _, dec) in FRED_SERIES_MAP.items()},
}


def http_get_bytes(url: str, timeout: int = 20, max_retries: int = 3) -> bytes:
    last_exc: Exception | None = None
    for attempt in range(1, max_retries + 1):
        try:
            req = urllib.request.Request(
                url,
                headers={"User-Agent": USER_AGENT, "Accept-Encoding": "gzip"},
            )
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw = resp.read()
                if str(resp.headers.get("Content-Encoding", "")).lower() == "gzip":
                    return gzip.decompress(raw)
                return raw
        except urllib.error.HTTPError as exc:
            last_exc = exc
            if exc.code not in (429, 500, 502, 503, 504) or attempt == max_retries:
                raise
        except Exception as exc:
            last_exc = exc
            if attempt == max_retries:
                raise
        time.sleep(1.5 * attempt)
    raise RuntimeError(f"GET failed for {url}: {last_exc}")


def http_get_text(url: str, timeout: int = 12) -> str:
    return http_get_bytes(url, timeout=timeout).decode("utf-8", errors="replace")


# Conservative publication lag (calendar days after period-end) to avoid period-start lookahead during backfill
FRED_PUB_LAG_DAYS: dict[str, int] = {
    "US Exports (BOPTEXP, M USD)": 40,
    "US Imports (BOPTIMP, M USD)": 40,
    "US Trade Balance (BOPGSTB, M USD)": 40,
    "US Fed Outlays (MTSO133FMS, M USD)": 15,
    "US Fed Receipts (MTSR133FMS, M USD)": 15,
    "US Fed Surplus/Deficit (MTSDS133FMS, M USD)": 15,
    "US Nominal GDP (GDP, B USD)": 45,
    "US Real GDP (GDPC1, B 2017 USD)": 45,
    "US CPI (CPIAUCSL, Index)": 18,
    "US PPI All Comm (PPIACO, Index)": 18,
    "US 10Y TIPS Real Yield (DFII10, pct)": 1,
    "US 10Y Real Rate (REAINTRATREARAT10Y, pct)": 20,
    "US M2 Money Stock (M2SL, B USD)": 30,
    "US Nonres CapEx (PNFI, B USD)": 45,
    "US Federal Debt (% GDP, GFDEGDQ188S)": 60,
    "US Unemployment Rate (UNRATE, pct)": 10,
    "US HY Credit Spread (BAMLH0A0HYM2, pct)": 1,
}


def _period_end_for_fred(obs_dt: date, freq: str) -> date:
    if freq == "M":
        nxt = date(obs_dt.year + (1 if obs_dt.month == 12 else 0), 1 if obs_dt.month == 12 else obs_dt.month + 1, 1)
        return nxt - timedelta(days=1)
    if freq == "Q":
        q_end_month = ((obs_dt.month - 1) // 3 + 1) * 3
        nxt = date(obs_dt.year + (1 if q_end_month == 12 else 0), 1 if q_end_month == 12 else q_end_month + 1, 1)
        return nxt - timedelta(days=1)
    return obs_dt


def safe_float(val: Any) -> float | None:
    if val is None:
        return None
    s = str(val).strip().replace(",", "").replace("%", "")
    if not s or s.lower() in ("nan", "none", "n/a", "-", "--", "---", "."):
        return None
    try:
        fv = float(s)
        return fv if math.isfinite(fv) else None
    except ValueError:
        return None


def last_completed_trading_day(today_sgt: date) -> date:
    """Return the most recent completed Mon-Fri trading date strictly before today_sgt."""
    d = today_sgt - timedelta(days=1)
    while d.weekday() >= 5:  # 5=Saturday, 6=Sunday
        d -= timedelta(days=1)
    return d


def fetch_yfinance_all(target_date: date) -> tuple[dict[str, float], dict[str, str]]:
    """Fetch strict settled daily closes on or before target_date (zero intraday leakage)."""
    extra = {"_TNX": "^TNX", "_TYX": "^TYX"}
    all_map = {**YF_TICKER_MAP, **extra}
    tickers = list(all_map.values())
    values: dict[str, float] = {}
    dates: dict[str, str] = {}

    start_str = (target_date - timedelta(days=14)).isoformat()
    end_str = (target_date + timedelta(days=1)).isoformat()  # yfinance end is exclusive
    df = None
    last_exc: Exception | None = None
    for attempt in range(1, 4):
        try:
            df = yf.download(tickers, start=start_str, end=end_str, interval="1d", progress=False, auto_adjust=False)
            if df is not None and not df.empty:
                break
        except Exception as exc:
            last_exc = exc
        if attempt < 3:
            time.sleep(2.0 * attempt)
    if df is None or df.empty:
        print(f"  [WARN] yfinance batch download empty/failed: {last_exc}", flush=True)
        return values, dates
    closes = df["Close"] if "Close" in df else df
    for col_name, ticker in all_map.items():
        try:
            series = closes[ticker].dropna()
            # Explicit guard: exclude any bar newer than target_date
            series = series[series.index.date <= target_date]
            if len(series) > 0:
                val = safe_float(series.iloc[-1])
                if val is not None:
                    values[col_name] = val
                    dates[col_name] = series.index[-1].strftime("%Y-%m-%d")
        except Exception as exc:
            print(f"  [WARN] yfinance {col_name} ({ticker}) skipped: {exc}", flush=True)
            continue
    return values, dates


def fetch_us_treasury(target_date: date) -> dict[str, float]:
    """Official US Treasury daily yield curve CSV (3M, 6M, 1Y, 2Y, 5Y, 10Y, 30Y) on or before target_date."""
    out: dict[str, float] = {}
    best_dt: dict[str, date] = {}
    for yr in (target_date.year, target_date.year - 1):
        url = (
            f"https://home.treasury.gov/resource-center/data-chart-center/interest-rates/"
            f"daily-treasury-rates.csv/{yr}/all?type=daily_treasury_yield_curve"
            f"&field_tdr_date_value={yr}&page&_format=csv"
        )
        try:
            txt = http_get_text(url, timeout=12)
            for row in csv.DictReader(io.StringIO(txt)):
                raw_dt = str(row.get("Date", "")).strip()
                try:
                    row_dt = datetime.strptime(raw_dt, "%m/%d/%Y").date()
                except ValueError:
                    continue
                if row_dt > target_date:
                    continue
                for col, key in [
                    ("US 3M Yield (pct)", "3 Mo"),
                    ("US 6M Yield (pct)", "6 Mo"),
                    ("US 1Y Yield (pct)", "1 Yr"),
                    ("US 2Y Yield (pct)", "2 Yr"),
                    ("US 5Y Yield (pct)", "5 Yr"),
                    ("US 10Y Yield (pct)", "10 Yr"),
                    ("US 30Y Yield (pct)", "30 Yr"),
                ]:
                    v = safe_float(row.get(key))
                    if v is not None and (col not in best_dt or row_dt > best_dt[col]):
                        best_dt[col] = row_dt
                        out[col] = v
            if out:
                return out
        except Exception:
            continue
    return out


def fetch_nyfed_effr(target_date: date) -> tuple[dict[str, float], str]:
    """Official NY Fed Effective Federal Funds Rate & target range on or before target_date."""
    url = "https://markets.newyorkfed.org/api/rates/unsecured/effr/last/10.json"
    data = json.loads(http_get_text(url, timeout=10))
    best_dt = ""
    best_val: float | None = None
    best_note = ""
    tgt = target_date.isoformat()
    for rec in data.get("refRates", []):
        eff_dt = str(rec.get("effectiveDate", "")).strip()[:10]
        if not eff_dt or eff_dt > tgt:
            continue
        val = safe_float(rec.get("percentRate"))
        if val is not None and eff_dt >= best_dt:
            best_dt = eff_dt
            best_val = val
            lo = safe_float(rec.get("targetRateFrom"))
            hi = safe_float(rec.get("targetRateTo"))
            best_note = f"Fed target {lo:.2f}-{hi:.2f} pct" if (lo is not None and hi is not None) else ""
    return ({"Fed Funds Rate (pct)": best_val}, best_note) if best_val is not None else ({}, "")


def fetch_ecb_dfr(target_date: date) -> dict[str, float]:
    """Official ECB Deposit Facility Rate on or before target_date."""
    url = "https://data-api.ecb.europa.eu/service/data/FM/D.U2.EUR.4F.KR.DFR.LEV?lastNObservations=10&format=csvdata"
    txt = http_get_text(url, timeout=12)
    rows = list(csv.DictReader(io.StringIO(txt)))
    best_dt = ""
    best_val: float | None = None
    tgt = target_date.isoformat()
    for row in rows:
        tp = str(row.get("TIME_PERIOD", "")).strip()[:10]
        if not tp or tp > tgt:
            continue
        v = safe_float(row.get("OBS_VALUE"))
        if v is not None and tp >= best_dt:
            best_dt = tp
            best_val = v
    return {"ECB Deposit Rate (pct)": best_val} if best_val is not None else {}


def fetch_bis_boj(target_date: date) -> dict[str, float]:
    """Official BIS Central Bank Policy Rate for Japan (BOJ) on or before target_date."""
    url = "https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/D.JP?lastNObservations=10&format=csv"
    txt = http_get_text(url, timeout=12)
    rows = list(csv.DictReader(io.StringIO(txt)))
    best_dt = ""
    best_val: float | None = None
    tgt = target_date.isoformat()
    for row in rows:
        tp = str(row.get("TIME_PERIOD", "")).strip()[:10]
        if not tp or tp > tgt:
            continue
        v = safe_float(row.get("OBS_VALUE"))
        if v is not None and tp >= best_dt:
            best_dt = tp
            best_val = v
    return {"BOJ Policy Rate (pct)": best_val} if best_val is not None else {}


def fetch_hkma_rates(target_date: date) -> dict[str, float]:
    """Official HKMA Base Rate & 1-Month HIBOR Fixing on or before target_date."""
    out: dict[str, float] = {}
    best_dt: dict[str, str] = {}
    tgt = target_date.isoformat()
    url = (
        "https://api.hkma.gov.hk/public/market-data-and-statistics/"
        "daily-monetary-statistics/daily-figures-interbank-liquidity?pagesize=10"
    )
    data = json.loads(http_get_text(url, timeout=12))
    for rec in data.get("result", {}).get("records", []):
        dt_str = str(rec.get("end_of_date", "")).strip()[:10]
        if not dt_str or dt_str > tgt:
            continue
        for col, key in (("HK Base Rate (pct)", "disc_win_base_rate"), ("HK 1M HIBOR (pct)", "hibor_fixing_1m")):
            v = safe_float(rec.get(key))
            if v is not None and (col not in best_dt or dt_str > best_dt[col]):
                best_dt[col] = dt_str
                out[col] = v
    return out


def fetch_china_lpr(target_date: date | None = None) -> dict[str, float]:
    """Official CFETS / PBOC 1Y and 5Y Loan Prime Rates."""
    out: dict[str, float] = {}
    url = "https://www.chinamoney.com.cn/r/cms/www/chinamoney/data/currency/bk-lpr.json"
    data = json.loads(http_get_text(url, timeout=12))
    show_dt = str(data.get("data", {}).get("showDateCN", "")).strip()[:10]
    if target_date is not None and re.match(r"^\d{4}-\d{2}-\d{2}$", show_dt) and show_dt > target_date.isoformat():
        return out
    for rec in data.get("records", []):
        term = str(rec.get("termCode", "")).upper()
        val = safe_float(rec.get("shibor"))
        if val is None:
            continue
        if term == "1Y":
            out["China 1Y LPR (pct)"] = val
        elif term == "5Y":
            out["China 5Y LPR (pct)"] = val
    return out


def fetch_china_10y(target_date: date) -> dict[str, float]:
    """Official ChinaBond / EastMoney CGB Yield Curve (2Y, 5Y, 10Y, 30Y) on or before target_date."""
    out: dict[str, float] = {}
    # Primary: EastMoney ChinaBond daily Treasury yield curve (includes 2Y, 5Y, 10Y, 30Y)
    try:
        em_url = (
            "https://datacenter-web.eastmoney.com/api/data/v1/get?"
            "reportName=RPTA_WEB_TREASURYYIELD"
            "&columns=SOLAR_DATE,EMM00588704,EMM00166462,EMM00166466,EMM00166469"
            "&pageSize=15&sortColumns=SOLAR_DATE&sortTypes=-1"
        )
        data = json.loads(http_get_text(em_url, timeout=12))
        for rec in (data.get("result") or {}).get("data") or []:
            row_dt = str(rec.get("SOLAR_DATE", ""))[:10].strip()
            if row_dt and row_dt > target_date.isoformat():
                continue
            for col, key in [
                ("China 2Y Yield (pct)", "EMM00588704"),
                ("China 5Y Yield (pct)", "EMM00166462"),
                ("China 10Y Yield (pct)", "EMM00166466"),
                ("China 30Y Yield (pct)", "EMM00166469"),
            ]:
                if col not in out:
                    v = safe_float(rec.get(key))
                    if v is not None and 0.05 < v < 15.0:
                        out[col] = v
            if len(out) == 4:
                return out
    except Exception:
        pass

    # Fallback: Official ChinaBond historyQuery HTML (5Y, 10Y, 30Y)
    start_dt = target_date - timedelta(days=14)
    url = (
        f"https://yield.chinabond.com.cn/cbweb-pbc-web/pbc/historyQuery"
        f"?startDate={start_dt.isoformat()}&endDate={target_date.isoformat()}&gjqx=0&qxId=ycqx&locale=en_US"
    )
    try:
        html = http_get_text(url, timeout=12)
        rows = re.findall(r"<tr[^>]*>(.*?)</tr>", html, re.S)
        cb_best: dict[str, str] = {}
        tgt = target_date.isoformat()
        for r in rows:
            cells = [
                re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", c)).strip()
                for c in re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", r, re.S)
            ]
            if len(cells) >= 10 and "Government Bond Yield Curve" in cells[0]:
                row_dt = cells[1].strip()[:10]
                if not row_dt or row_dt > tgt:
                    continue
                for col, idx_c in [
                    ("China 5Y Yield (pct)", 6),
                    ("China 10Y Yield (pct)", 8),
                    ("China 30Y Yield (pct)", 9),
                ]:
                    v = safe_float(cells[idx_c])
                    if v is not None and 0.05 < v < 15.0 and (col not in cb_best or row_dt > cb_best[col]):
                        cb_best[col] = row_dt
                        out[col] = v
    except Exception:
        pass

    # Final fallback: CNBC CN10Y quote (only for latest live close, never historical --date backfills)
    allow_live_fb = target_date >= last_completed_trading_day(datetime.now(SGT).date())
    if allow_live_fb and "China 10Y Yield (pct)" not in out:
        try:
            cnbc_url = (
                "https://quote.cnbc.com/quote-html-webservice/restQuote/symbolType/symbol"
                "?symbols=CN10Y&requestMethod=itv&noform=1&partnerId=2&fund=1&exthrs=1&output=json&events=1"
            )
            data = json.loads(http_get_text(cnbc_url, timeout=10))
            for q in data.get("FormattedQuoteResult", {}).get("FormattedQuote", []):
                v = safe_float(q.get("last"))
                if v is not None and 0.05 < v < 15.0:
                    out["China 10Y Yield (pct)"] = v
        except Exception:
            pass
    return out


def fetch_mas_sg_10y(target_date: date) -> dict[str, float]:
    """Official MAS Daily SGS Benchmark Yield Curve (1Y, 2Y, 5Y, 10Y, 20Y) on or before target_date."""
    url = "https://eservices.mas.gov.sg/statistics/fdanet/SgsBenchmarkIssuePrices.aspx"
    html = http_get_text(url, timeout=12)
    rows = re.findall(r"<tr[^>]*>(.*?)</tr>", html, re.S)
    out: dict[str, float] = {}
    best_dt: dict[str, date] = {}
    for r in rows:
        cells = [
            re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", c)).strip()
            for c in re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", r, re.S)
        ]
        cells = [c for c in cells if c and c != "&nbsp;"]
        if len(cells) >= 13 and re.match(r"^\d{1,2}\s+[A-Za-z]{3}\s+\d{4}$", cells[0]):
            try:
                row_dt = datetime.strptime(cells[0], "%d %b %Y").date()
            except ValueError:
                continue
            if row_dt > target_date:
                continue
            # First table has yields (<20%); second table has bond prices (~100)
            v10 = safe_float(cells[8])
            if v10 is None or not (0.05 < v10 < 20.0):
                continue
            for col, idx_c in [
                ("SG 1Y Yield (pct)", 2),
                ("SG 2Y Yield (pct)", 4),
                ("SG 5Y Yield (pct)", 6),
                ("SG 10Y Yield (pct)", 8),
                ("SG 20Y Yield (pct)", 12),
            ]:
                v = safe_float(cells[idx_c])
                if v is not None and 0.05 < v < 20.0 and (col not in best_dt or row_dt > best_dt[col]):
                    best_dt[col] = row_dt
                    out[col] = v
    return out


def fetch_ecb_yield_curve(target_date: date) -> dict[str, float]:
    """Official ECB Euro Area AAA Sovereign Spot Yield Curve (3M, 6M, 1Y, 2Y, 5Y, 10Y, 30Y)."""
    tenor_map = {
        "SR_3M": "EA 3M Yield (pct)",
        "SR_6M": "EA 6M Yield (pct)",
        "SR_1Y": "EA 1Y Yield (pct)",
        "SR_2Y": "EA 2Y Yield (pct)",
        "SR_5Y": "EA 5Y Yield (pct)",
        "SR_10Y": "EA 10Y Yield (pct)",
        "SR_30Y": "EA 30Y Yield (pct)",
    }
    url = (
        "https://data-api.ecb.europa.eu/service/data/YC/"
        "B.U2.EUR.4F.G_N_A.SV_C_YM.SR_3M+SR_6M+SR_1Y+SR_2Y+SR_5Y+SR_10Y+SR_30Y"
        "?lastNObservations=10&detail=dataonly&format=csvdata"
    )
    txt = http_get_text(url, timeout=18)
    best: dict[str, tuple[str, float]] = {}
    for row in csv.DictReader(io.StringIO(txt)):
        dt_s = str(row.get("TIME_PERIOD", "")).strip()
        if not dt_s or dt_s > target_date.isoformat():
            continue
        code = str(row.get("DATA_TYPE_FM", "")).strip()
        col = tenor_map.get(code)
        val = safe_float(row.get("OBS_VALUE"))
        if col and val is not None:
            if col not in best or dt_s >= best[col][0]:
                best[col] = (dt_s, val)
    return {col: val for col, (_, val) in best.items()}


def _parse_boe_spot_xlsx(xlsx_bytes: bytes) -> dict[date, dict[str, float]]:
    """Pure-stdlib parser for Bank of England GLC Nominal XLSX ('4. spot curve' sheet)."""
    ns = {
        "m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main",
        "r": "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
        "pr": "http://schemas.openxmlformats.org/package/2006/relationships",
    }
    target_years = {
        0.5: "UK 6M Yield (pct)",
        1.0: "UK 1Y Yield (pct)",
        2.0: "UK 2Y Yield (pct)",
        5.0: "UK 5Y Yield (pct)",
        10.0: "UK 10Y Yield (pct)",
        20.0: "UK 20Y Yield (pct)",
        30.0: "UK 30Y Yield (pct)",
    }
    out: dict[date, dict[str, float]] = {}
    with zipfile.ZipFile(io.BytesIO(xlsx_bytes)) as xz:
        wb = ET.fromstring(xz.read("xl/workbook.xml"))
        rels = ET.fromstring(xz.read("xl/_rels/workbook.xml.rels"))
        rid_to_target = {
            rel.attrib["Id"]: rel.attrib["Target"].lstrip("/")
            for rel in rels.findall("pr:Relationship", ns)
        }
        sheet_path = None
        for sh in wb.findall(".//m:sheet", ns):
            name = (sh.attrib.get("name") or "").lower()
            if "spot curve" in name and "short" not in name:
                rid = sh.attrib.get("{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id")
                if rid and rid in rid_to_target:
                    tgt = rid_to_target[rid]
                    sheet_path = tgt if tgt.startswith("xl/") else f"xl/{tgt}"
                    break
        if not sheet_path or sheet_path not in xz.namelist():
            return out

        sst: list[str] = []
        if "xl/sharedStrings.xml" in xz.namelist():
            sst_root = ET.fromstring(xz.read("xl/sharedStrings.xml"))
            for si in sst_root.findall(".//m:si", ns):
                sst.append("".join(t.text or "" for t in si.findall(".//m:t", ns)))

        col_to_name: dict[str, str] = {}
        excel_epoch = date(1899, 12, 30)
        root = ET.fromstring(xz.read(sheet_path))
        for row in root.findall(".//m:sheetData/m:row", ns):
            cells_map: dict[str, str] = {}
            for c in row.findall("m:c", ns):
                ref = c.attrib.get("r", "")
                col_let = "".join(ch for ch in ref if ch.isalpha())
                t = c.attrib.get("t")
                v = c.find("m:v", ns)
                if v is None or v.text is None:
                    continue
                cells_map[col_let] = sst[int(v.text)] if t == "s" else v.text
            if not cells_map:
                continue
            first_val = cells_map.get("A", "").strip().lower()
            if first_val.startswith("years"):
                for col_let, raw_y in cells_map.items():
                    if col_let == "A":
                        continue
                    fy = safe_float(raw_y)
                    if fy is not None:
                        rounded = round(fy, 2)
                        if rounded in target_years:
                            col_to_name[col_let] = target_years[rounded]
                continue
            if not col_to_name:
                continue
            serial = safe_float(cells_map.get("A"))
            if serial is None or serial < 30000 or serial > 65000:
                continue
            dt_val = excel_epoch + timedelta(days=int(round(serial)))
            row_vals: dict[str, float] = {}
            for col_let, cname in col_to_name.items():
                fv = safe_float(cells_map.get(col_let))
                if fv is not None and -5.0 < fv < 25.0:
                    row_vals[cname] = fv
            if row_vals:
                out[dt_val] = row_vals
    return out


def fetch_boe_uk_yield_curve(target_date: date) -> dict[str, float]:
    """Official Bank of England UK Gilt Nominal Spot Curve (6M, 1Y, 2Y, 5Y, 10Y, 20Y, 30Y)."""
    out: dict[str, float] = {}
    try:
        zb = http_get_bytes(
            "https://www.bankofengland.co.uk/-/media/boe/files/statistics/yield-curves/latest-yield-curve-data.zip",
            timeout=20,
        )
        with zipfile.ZipFile(io.BytesIO(zb)) as zf:
            for name in zf.namelist():
                if "nominal" in name.lower() and name.lower().endswith(".xlsx"):
                    parsed = _parse_boe_spot_xlsx(zf.read(name))
                    valid_dts = sorted(d for d in parsed if d <= target_date)
                    if valid_dts:
                        out.update(parsed[valid_dts[-1]])
                    break
    except Exception:
        pass

    # Fallback: CNBC UK2Y/UK5Y/UK10Y/UK30Y quotes (only for live latest close, not historical --date backfills)
    allow_live_fb = target_date >= last_completed_trading_day(datetime.now(SGT).date())
    if allow_live_fb and len(out) < 4:
        try:
            cnbc_url = (
                "https://quote.cnbc.com/quote-html-webservice/restQuote/symbolType/symbol"
                "?symbols=UK2Y%7CUK5Y%7CUK10Y%7CUK30Y&requestMethod=itv&noform=1&partnerId=2&fund=1&exthrs=1&output=json&events=1"
            )
            data = json.loads(http_get_text(cnbc_url, timeout=10))
            cmap = {
                "UK2Y": "UK 2Y Yield (pct)",
                "UK5Y": "UK 5Y Yield (pct)",
                "UK10Y": "UK 10Y Yield (pct)",
                "UK30Y": "UK 30Y Yield (pct)",
            }
            for q in data.get("FormattedQuoteResult", {}).get("FormattedQuote", []):
                col = cmap.get(str(q.get("symbol", "")))
                v = safe_float(q.get("last"))
                if col and v is not None:
                    out.setdefault(col, v)
        except Exception:
            pass
    return out


def _parse_mof_jgb_csv(txt: str) -> dict[date, dict[str, float]]:
    """Parse Ministry of Finance Japan JGB daily yield curve CSV."""
    out: dict[date, dict[str, float]] = {}
    header_map: dict[str, int] = {}
    tenor_cols = {
        "1Y": "JP 1Y Yield (pct)",
        "2Y": "JP 2Y Yield (pct)",
        "5Y": "JP 5Y Yield (pct)",
        "10Y": "JP 10Y Yield (pct)",
        "30Y": "JP 30Y Yield (pct)",
    }
    for row in csv.reader(io.StringIO(txt)):
        if not row:
            continue
        first = row[0].strip()
        if first == "Date":
            header_map = {c.strip(): i for i, c in enumerate(row)}
            continue
        if not header_map or not re.match(r"^\d{4}/\d{1,2}/\d{1,2}$", first):
            continue
        try:
            dt_val = datetime.strptime(first, "%Y/%m/%d").date()
        except ValueError:
            continue
        rvals: dict[str, float] = {}
        for k, col in tenor_cols.items():
            idx = header_map.get(k)
            if idx is not None and idx < len(row):
                v = safe_float(row[idx])
                if v is not None:
                    rvals[col] = v
        if rvals:
            out[dt_val] = rvals
    return out


def fetch_mof_jp_yield_curve(target_date: date) -> dict[str, float]:
    """Official Ministry of Finance Japan JGB Yield Curve (1Y, 2Y, 5Y, 10Y, 30Y)."""
    for url in (
        "https://www.mof.go.jp/english/policy/jgbs/reference/interest_rate/jgbcme.csv",
        "https://www.mof.go.jp/english/policy/jgbs/reference/interest_rate/historical/jgbcme_all.csv",
    ):
        try:
            parsed = _parse_mof_jgb_csv(http_get_text(url, timeout=20))
            valid_dts = sorted(d for d in parsed if d <= target_date)
            if valid_dts:
                return parsed[valid_dts[-1]]
        except Exception:
            continue
    return {}


def fetch_boc_ca_yield_curve(target_date: date) -> dict[str, float]:
    """Official Bank of Canada Valet Benchmark Bond Yield Curve (2Y, 5Y, 10Y, 30Y)."""
    boc_map = {
        "BD.CDN.2YR.DQ.YLD": "CA 2Y Yield (pct)",
        "BD.CDN.5YR.DQ.YLD": "CA 5Y Yield (pct)",
        "BD.CDN.10YR.DQ.YLD": "CA 10Y Yield (pct)",
        "BD.CDN.LONG.DQ.YLD": "CA 30Y Yield (pct)",
    }
    url = (
        "https://www.bankofcanada.ca/valet/observations/"
        + ",".join(boc_map.keys())
        + "/json?recent=10"
    )
    data = json.loads(http_get_text(url, timeout=15))
    out: dict[str, float] = {}
    for obs in reversed(data.get("observations", [])):
        dt_s = str(obs.get("d", "")).strip()
        if not dt_s or dt_s > target_date.isoformat():
            continue
        for sid, col in boc_map.items():
            if col not in out and isinstance(obs.get(sid), dict):
                v = safe_float(obs[sid].get("v"))
                if v is not None:
                    out[col] = v
        if len(out) == len(boc_map):
            break
    return out


def fetch_mas_sora(target_date: date) -> dict[str, float]:
    """Official MAS Domestic Interest Rates Datastore API for SORA on or before target_date."""
    url = (
        "https://eservices.mas.gov.sg/api/action/datastore/search.json"
        "?resource_id=9a0bf149-308c-4bd2-832d-76c8e6cb47ed&limit=10&sort=end_of_day%20desc"
    )
    txt = http_get_text(url, timeout=10)
    if not txt.lstrip().startswith("{"):
        return {}
    data = json.loads(txt)
    best_dt = ""
    best_val: float | None = None
    tgt = target_date.isoformat()
    for rec in data.get("result", {}).get("records", []):
        dt_str = str(rec.get("end_of_day", "")).strip()[:10]
        if not dt_str or dt_str > tgt:
            continue
        v = safe_float(rec.get("sora"))
        if v is not None and dt_str >= best_dt:
            best_dt = dt_str
            best_val = v
    return {"SG SORA (pct)": best_val} if best_val is not None else {}


def fetch_cnbc_us_yields_fallback() -> dict[str, float]:
    """Fallback CNBC quotes for US 2Y/10Y/30Y if US Treasury CSV is unavailable."""
    out: dict[str, float] = {}
    url = (
        "https://quote.cnbc.com/quote-html-webservice/restQuote/symbolType/symbol"
        "?symbols=US2Y%7CUS10Y%7CUS30Y&requestMethod=itv&noform=1&partnerId=2&fund=1&exthrs=1&output=json&events=1"
    )
    data = json.loads(http_get_text(url, timeout=10))
    mapping = {
        "US2Y": "US 2Y Yield (pct)",
        "US10Y": "US 10Y Yield (pct)",
        "US30Y": "US 30Y Yield (pct)",
    }
    for q in data.get("FormattedQuoteResult", {}).get("FormattedQuote", []):
        col = mapping.get(str(q.get("symbol", "")))
        v = safe_float(q.get("last"))
        if col and v is not None:
            out[col] = v
    return out


def download_fred_series_points(
    fred_id: str,
    max_retries: int = 4,
    timeout: int = 25,
) -> list[tuple[date, float]]:
    """Download an official FRED series via fredgraph.csv (default urllib UA avoids WAF tarpit)."""
    url = f"https://fred.stlouisfed.org/graph/fredgraph.csv?id={fred_id}"
    last_exc: Exception | None = None
    for attempt in range(1, max_retries + 1):
        try:
            with urllib.request.urlopen(url, timeout=timeout) as resp:
                txt = resp.read().decode("utf-8", errors="replace")
            pts: list[tuple[date, float]] = []
            reader = csv.reader(io.StringIO(txt))
            next(reader, None)  # skip header
            for row in reader:
                if len(row) < 2:
                    continue
                raw_dt = row[0].strip()
                fv = safe_float(row[1])
                if fv is None or not raw_dt:
                    continue
                try:
                    pts.append((date.fromisoformat(raw_dt[:10]), fv))
                except ValueError:
                    continue
            if not pts:
                raise RuntimeError(f"FRED {fred_id} returned 0 valid observations")
            pts.sort(key=lambda x: x[0])
            return pts
        except Exception as exc:
            last_exc = exc
            if attempt < max_retries:
                time.sleep(2.0 * attempt)
    raise RuntimeError(f"FRED {fred_id} download failed after {max_retries} attempts: {last_exc}") from last_exc


def fetch_fred_all(target_date: date) -> tuple[dict[str, float], list[str]]:
    """Fetch latest strictly causal observation (obs_date <= target_date) for all configured FRED series."""
    out: dict[str, float] = {}
    warns: list[str] = []

    def _one(item: tuple[str, tuple[str, str, int]]) -> tuple[str, float | None, str | None]:
        col, (fid, _, _) = item
        try:
            pts = download_fred_series_points(fid)
            dates_only = [p[0] for p in pts]
            idx = bisect.bisect_right(dates_only, target_date) - 1
            if idx >= 0:
                return col, pts[idx][1], None
            return col, None, f"FRED_{fid}: no observation <= {target_date.isoformat()}"
        except Exception as exc:
            return col, None, f"FRED_{fid}: {exc}"

    # Gentle concurrency (2 workers) prevents FRED edge rate-limiting/timeouts
    with ThreadPoolExecutor(max_workers=2) as ex:
        for col, val, err in ex.map(_one, FRED_SERIES_MAP.items()):
            if val is not None:
                out[col] = val
            if err:
                warns.append(err)
    return out, warns


def fetch_fred_history(cols: list[str], target_dates: list[str]) -> dict[str, dict[str, float]]:
    """Download full historical FRED series and strictly causally align onto target_dates (obs_date <= d)."""
    history: dict[str, dict[str, float]] = {c: {} for c in cols}
    parsed_targets: list[tuple[str, date]] = []
    for ds in target_dates:
        try:
            parsed_targets.append((ds, date.fromisoformat(ds[:10])))
        except ValueError:
            continue

    def _one(col: str) -> tuple[str, dict[str, float], str | None]:
        fid, freq, _ = FRED_SERIES_MAP[col]
        try:
            pts = download_fred_series_points(fid)
            dates_only = [p[0] for p in pts]
            exact_map = {p[0]: p[1] for p in pts}
            col_hist: dict[str, float] = {}
            for i_row, (ds, dt_val) in enumerate(parsed_targets):
                if freq == "D":
                    if dt_val in exact_map:
                        col_hist[ds] = exact_map[dt_val]
                    elif i_row == 0:
                        # Seed very first row causally if initial date is a US bond holiday (e.g. Thanksgiving)
                        idx = bisect.bisect_right(dates_only, dt_val) - 1
                        if idx >= 0:
                            col_hist[ds] = pts[idx][1]
                else:
                    # Shift period-start FRED observations forward by conservative publication lag
                    lag_days = FRED_PUB_LAG_DAYS.get(col, 30)
                    shifted_dates = [
                        _period_end_for_fred(p[0], freq) + timedelta(days=lag_days)
                        for p in pts
                    ]
                    idx = bisect.bisect_right(shifted_dates, dt_val) - 1
                    if idx >= 0:
                        col_hist[ds] = pts[idx][1]
            return col, col_hist, None
        except Exception as exc:
            return col, {}, str(exc)

    with ThreadPoolExecutor(max_workers=2) as ex:
        for col, col_hist, err in ex.map(_one, cols):
            if err:
                print(f"  [WARN] Historical FRED fetch failed for {col}: {err}", flush=True)
            else:
                history[col] = col_hist
    return history


def fetch_yield_curve_history(cols: list[str], target_dates: list[str]) -> dict[str, dict[str, float]]:
    """Download 20-year historical daily sovereign yield curve data for any missing yield-curve columns."""
    need = set(cols)
    history: dict[str, dict[str, float]] = {c: {} for c in cols}
    parsed_targets: list[tuple[str, date]] = []
    for ds in target_dates:
        try:
            parsed_targets.append((ds, date.fromisoformat(ds[:10])))
        except ValueError:
            continue
    if not parsed_targets:
        return history

    min_yr = min(d.year for _, d in parsed_targets)
    max_yr = max(d.year for _, d in parsed_targets)
    target_set = {ds for ds, _ in parsed_targets}

    def _align_daily_causal(col: str, dt_map: dict[date, float]) -> None:
        if col not in need or not dt_map:
            return
        pts = sorted(dt_map.items())
        dts_only = [p[0] for p in pts]
        out_col: dict[str, float] = {}
        for i_row, (ds, dt_val) in enumerate(parsed_targets):
            if dt_val in dt_map:
                out_col[ds] = dt_map[dt_val]
            elif i_row == 0:
                idx = bisect.bisect_right(dts_only, dt_val) - 1
                if idx >= 0:
                    out_col[ds] = pts[idx][1]
        history[col] = out_col

    # 1. US Treasury yearly CSVs (3M, 6M, 1Y, 5Y)
    us_keys = {
        "US 3M Yield (pct)": "3 Mo",
        "US 6M Yield (pct)": "6 Mo",
        "US 1Y Yield (pct)": "1 Yr",
        "US 5Y Yield (pct)": "5 Yr",
    }
    if need & set(us_keys):
        print("  [YC-HIST] Fetching US Treasury yearly curve CSVs...", flush=True)
        us_maps: dict[str, dict[date, float]] = {c: {} for c in us_keys if c in need}

        def _fetch_us_yr(yr: int) -> list[tuple[date, dict[str, float]]]:
            u = (
                f"https://home.treasury.gov/resource-center/data-chart-center/interest-rates/"
                f"daily-treasury-rates.csv/{yr}/all?type=daily_treasury_yield_curve"
                f"&field_tdr_date_value={yr}&page&_format=csv"
            )
            res_rows: list[tuple[date, dict[str, float]]] = []
            try:
                txt = http_get_text(u, timeout=20)
                for row in csv.DictReader(io.StringIO(txt)):
                    try:
                        rdt = datetime.strptime(str(row.get("Date", "")).strip(), "%m/%d/%Y").date()
                    except ValueError:
                        continue
                    rv: dict[str, float] = {}
                    for col, key in us_keys.items():
                        if col in us_maps:
                            v = safe_float(row.get(key))
                            if v is not None:
                                rv[col] = v
                    if rv:
                        res_rows.append((rdt, rv))
            except Exception as exc:
                print(f"    [WARN] US Treasury {yr}: {exc}", flush=True)
            return res_rows

        with ThreadPoolExecutor(max_workers=6) as ex:
            for yr_rows in ex.map(_fetch_us_yr, range(min_yr, max_yr + 1)):
                for rdt, rv in yr_rows:
                    for col, v in rv.items():
                        us_maps[col][rdt] = v
        for col, dmap in us_maps.items():
            _align_daily_causal(col, dmap)

    # 2. ECB Euro Area AAA Spot Curve (single CSV call)
    ea_map = {
        "SR_3M": "EA 3M Yield (pct)",
        "SR_6M": "EA 6M Yield (pct)",
        "SR_1Y": "EA 1Y Yield (pct)",
        "SR_2Y": "EA 2Y Yield (pct)",
        "SR_5Y": "EA 5Y Yield (pct)",
        "SR_10Y": "EA 10Y Yield (pct)",
        "SR_30Y": "EA 30Y Yield (pct)",
    }
    if need & set(ea_map.values()):
        print("  [YC-HIST] Fetching ECB Euro Area AAA spot curve (2006-present)...", flush=True)
        try:
            url = (
                "https://data-api.ecb.europa.eu/service/data/YC/"
                "B.U2.EUR.4F.G_N_A.SV_C_YM.SR_3M+SR_6M+SR_1Y+SR_2Y+SR_5Y+SR_10Y+SR_30Y"
                "?startPeriod=2006-11-01&detail=dataonly&format=csvdata"
            )
            txt = http_get_text(url, timeout=60)
            ea_maps: dict[str, dict[date, float]] = {c: {} for c in ea_map.values() if c in need}
            for row in csv.DictReader(io.StringIO(txt)):
                col = ea_map.get(str(row.get("DATA_TYPE_FM", "")).strip())
                if not col or col not in ea_maps:
                    continue
                tp = str(row.get("TIME_PERIOD", "")).strip()
                v = safe_float(row.get("OBS_VALUE"))
                if tp and v is not None:
                    try:
                        ea_maps[col][date.fromisoformat(tp[:10])] = v
                    except ValueError:
                        pass
            for col, dmap in ea_maps.items():
                _align_daily_causal(col, dmap)
        except Exception as exc:
            print(f"    [WARN] ECB YC history failed: {exc}", flush=True)

    # 3. UK Bank of England GLC Nominal Spot Curve (historical zip + latest month zip)
    uk_cols = [
        "UK 6M Yield (pct)", "UK 1Y Yield (pct)", "UK 2Y Yield (pct)",
        "UK 5Y Yield (pct)", "UK 10Y Yield (pct)", "UK 20Y Yield (pct)", "UK 30Y Yield (pct)",
    ]
    if need & set(uk_cols):
        print("  [YC-HIST] Fetching Bank of England UK Gilt nominal spot curve archives...", flush=True)
        uk_maps: dict[str, dict[date, float]] = {c: {} for c in uk_cols if c in need}
        for zurl in (
            "https://www.bankofengland.co.uk/-/media/boe/files/statistics/yield-curves/glcnominalddata.zip",
            "https://www.bankofengland.co.uk/-/media/boe/files/statistics/yield-curves/latest-yield-curve-data.zip",
        ):
            try:
                zb = http_get_bytes(zurl, timeout=60)
                with zipfile.ZipFile(io.BytesIO(zb)) as zf:
                    for name in sorted(zf.namelist()):
                        lname = name.lower()
                        if not lname.endswith(".xlsx") or "nominal" not in lname:
                            continue
                        # Skip pre-2005 historical workbooks for speed
                        if any(old in lname for old in ("1979", "1985", "1990", "1995", "2000")):
                            continue
                        parsed = _parse_boe_spot_xlsx(zf.read(name))
                        for rdt, rvals in parsed.items():
                            for col, v in rvals.items():
                                if col in uk_maps:
                                    uk_maps[col][rdt] = v
            except Exception as exc:
                print(f"    [WARN] BoE zip {zurl}: {exc}", flush=True)
        for col, dmap in uk_maps.items():
            _align_daily_causal(col, dmap)

    # 4. Japan MOF JGB Yield Curve (historical + current month CSV)
    jp_cols = ["JP 1Y Yield (pct)", "JP 2Y Yield (pct)", "JP 5Y Yield (pct)", "JP 10Y Yield (pct)", "JP 30Y Yield (pct)"]
    if need & set(jp_cols):
        print("  [YC-HIST] Fetching MOF Japan JGB yield curve (2006-present)...", flush=True)
        jp_maps: dict[str, dict[date, float]] = {c: {} for c in jp_cols if c in need}
        for url in (
            "https://www.mof.go.jp/english/policy/jgbs/reference/interest_rate/historical/jgbcme_all.csv",
            "https://www.mof.go.jp/english/policy/jgbs/reference/interest_rate/jgbcme.csv",
        ):
            try:
                parsed = _parse_mof_jgb_csv(http_get_text(url, timeout=45))
                for rdt, rvals in parsed.items():
                    if rdt.year < min_yr:
                        continue
                    for col, v in rvals.items():
                        if col in jp_maps:
                            jp_maps[col][rdt] = v
            except Exception as exc:
                print(f"    [WARN] MOF JGB {url}: {exc}", flush=True)
        for col, dmap in jp_maps.items():
            _align_daily_causal(col, dmap)

    # 5. China CGB Yield Curve via EastMoney RPTA_WEB_TREASURYYIELD (2Y, 5Y, 30Y)
    cn_keys = {
        "China 2Y Yield (pct)": "EMM00588704",
        "China 5Y Yield (pct)": "EMM00166462",
        "China 30Y Yield (pct)": "EMM00166469",
    }
    if need & set(cn_keys):
        print("  [YC-HIST] Fetching ChinaBond / EastMoney CGB 2Y/5Y/30Y history...", flush=True)
        cn_maps: dict[str, dict[date, float]] = {c: {} for c in cn_keys if c in need}
        page = 1
        while True:
            try:
                url = (
                    "https://datacenter-web.eastmoney.com/api/data/v1/get?"
                    "reportName=RPTA_WEB_TREASURYYIELD"
                    "&columns=SOLAR_DATE,EMM00588704,EMM00166462,EMM00166469"
                    f"&pageSize=500&pageNumber={page}&sortColumns=SOLAR_DATE&sortTypes=-1"
                )
                obj = json.loads(http_get_text(url, timeout=25))
                res = obj.get("result") or {}
                rows = res.get("data") or []
                if not rows:
                    break
                stop = False
                for r in rows:
                    dt_s = str(r.get("SOLAR_DATE", ""))[:10]
                    if not dt_s:
                        continue
                    try:
                        rdt = date.fromisoformat(dt_s)
                    except ValueError:
                        continue
                    for col, key in cn_keys.items():
                        if col in cn_maps:
                            v = safe_float(r.get(key))
                            if v is not None and 0.05 < v < 15.0:
                                cn_maps[col][rdt] = v
                    if dt_s < "2006-11-01":
                        stop = True
                if stop or page >= (res.get("pages") or 1):
                    break
                page += 1
            except Exception as exc:
                print(f"    [WARN] EastMoney CN page {page}: {exc}", flush=True)
                break
        for col, dmap in cn_maps.items():
            _align_daily_causal(col, dmap)

    # 6. Singapore SGS Yield Curve via data.gov.sg (monthly step-filled) + live MAS latest
    sg_map = {
        "Government Securities - 1-Year Treasury Bills Yield": "SG 1Y Yield (pct)",
        "Government Securities - 2-Year Bond Yield": "SG 2Y Yield (pct)",
        "Government Securities - 5-Year Bond Yield": "SG 5Y Yield (pct)",
        "Government Securities - 20-Year Bond Yield": "SG 20Y Yield (pct)",
    }
    if need & set(sg_map.values()):
        print("  [YC-HIST] Fetching Singapore MAS / data.gov.sg SGS 1Y/2Y/5Y/20Y curve...", flush=True)
        months = {"Jan": 1, "Feb": 2, "Mar": 3, "Apr": 4, "May": 5, "Jun": 6,
                  "Jul": 7, "Aug": 8, "Sep": 9, "Oct": 10, "Nov": 11, "Dec": 12}
        sg_monthly: dict[str, dict[str, float]] = {c: {} for c in sg_map.values() if c in need}
        try:
            obj = json.loads(
                http_get_text(
                    "https://data.gov.sg/api/action/datastore_search?resource_id=d_5fe5a4bb4a1ecc4d8a56a095832e2b24&limit=50",
                    timeout=25,
                )
            )
            for rec in obj.get("result", {}).get("records", []):
                col = sg_map.get(str(rec.get("DataSeries", "")))
                if not col or col not in sg_monthly:
                    continue
                for k, v in rec.items():
                    if len(k) == 7 and k[:4].isdigit() and k[4:] in months:
                        fv = safe_float(v)
                        if fv is not None and int(k[:4]) >= 2006:
                            sg_monthly[col][f"{int(k[:4]):04d}-{months[k[4:]]:02d}"] = fv
        except Exception as exc:
            print(f"    [WARN] SG data.gov.sg failed: {exc}", flush=True)

        for col, ym_map in sg_monthly.items():
            out_col: dict[str, float] = {}
            last_v: float | None = None
            sorted_yms = sorted(ym_map.keys())
            # Apply +1 month publication lag so monthly SG average never leaks to the 1st day of the same month
            for ds, _ in parsed_targets:
                dt_obj = date.fromisoformat(ds[:10])
                prev_m_yr = dt_obj.year - (1 if dt_obj.month == 1 else 0)
                prev_m = 12 if dt_obj.month == 1 else dt_obj.month - 1
                ym_avail = f"{prev_m_yr:04d}-{prev_m:02d}"
                if ym_avail in ym_map:
                    last_v = ym_map[ym_avail]
                elif last_v is None:
                    prev_yms = [y for y in sorted_yms if y <= ym_avail]
                    if prev_yms:
                        last_v = ym_map[prev_yms[-1]]
                if last_v is not None and ds in target_set:
                    out_col[ds] = last_v
            history[col] = out_col

    # 7. Canada Bank of Canada Valet API (2Y, 5Y, 10Y, 30Y)
    ca_map = {
        "BD.CDN.2YR.DQ.YLD": "CA 2Y Yield (pct)",
        "BD.CDN.5YR.DQ.YLD": "CA 5Y Yield (pct)",
        "BD.CDN.10YR.DQ.YLD": "CA 10Y Yield (pct)",
        "BD.CDN.LONG.DQ.YLD": "CA 30Y Yield (pct)",
    }
    if need & set(ca_map.values()):
        print("  [YC-HIST] Fetching Bank of Canada GoC 2Y/5Y/10Y/30Y yield curve...", flush=True)
        try:
            url = (
                "https://www.bankofcanada.ca/valet/observations/"
                + ",".join(ca_map.keys())
                + "/json?start_date=2006-11-01"
            )
            obj = json.loads(http_get_text(url, timeout=45))
            ca_maps: dict[str, dict[date, float]] = {c: {} for c in ca_map.values() if c in need}
            for obs in obj.get("observations", []):
                dt_s = str(obs.get("d", "")).strip()
                try:
                    rdt = date.fromisoformat(dt_s)
                except ValueError:
                    continue
                for sid, col in ca_map.items():
                    if col in ca_maps and isinstance(obs.get(sid), dict):
                        v = safe_float(obs[sid].get("v"))
                        if v is not None:
                            ca_maps[col][rdt] = v
            for col, dmap in ca_maps.items():
                _align_daily_causal(col, dmap)
        except Exception as exc:
            print(f"    [WARN] BoC YC history failed: {exc}", flush=True)

    return history


def fetch_all_market_data(target_date: date) -> tuple[dict[str, float], list[str], str]:
    """Fetch strict settled closes on or before target_date for all financial, yield-curve & US macro series."""
    values: dict[str, float] = {}
    warnings: list[str] = []
    fed_note = ""

    # 1. Yahoo Finance batch (36 market assets + ^TNX/^TYX fallbacks)
    yf_vals, yf_dates = fetch_yfinance_all(target_date)
    for col in YF_TICKER_MAP:
        if col in yf_vals:
            values[col] = yf_vals[col]

    # 2. Official rate & multi-country sovereign yield curve APIs in parallel
    tasks = {
        "US_Treasury": lambda: fetch_us_treasury(target_date),
        "NYFed_EFFR": lambda: fetch_nyfed_effr(target_date),
        "ECB_DFR": lambda: fetch_ecb_dfr(target_date),
        "ECB_YC": lambda: fetch_ecb_yield_curve(target_date),
        "BOE_UK_YC": lambda: fetch_boe_uk_yield_curve(target_date),
        "MOF_JP_YC": lambda: fetch_mof_jp_yield_curve(target_date),
        "BOC_CA_YC": lambda: fetch_boc_ca_yield_curve(target_date),
        "BIS_BOJ": lambda: fetch_bis_boj(target_date),
        "HKMA": lambda: fetch_hkma_rates(target_date),
        "China_LPR": lambda: fetch_china_lpr(target_date),
        "China_YC": lambda: fetch_china_10y(target_date),
        "MAS_SG_YC": lambda: fetch_mas_sg_10y(target_date),
        "MAS_SORA": lambda: fetch_mas_sora(target_date),
    }
    with ThreadPoolExecutor(max_workers=len(tasks)) as ex:
        futures = {name: ex.submit(fn) for name, fn in tasks.items()}
        for name, fut in futures.items():
            try:
                res = fut.result()
                if name == "NYFed_EFFR":
                    r_dict, fed_note = res
                    values.update(r_dict)
                elif isinstance(res, dict):
                    values.update(res)
            except Exception as exc:
                warnings.append(f"{name}: {exc}")

    # 3. Official US Macroeconomic & Real-Rate FRED series (17 series)
    fred_vals, fred_warns = fetch_fred_all(target_date)
    values.update(fred_vals)
    warnings.extend(fred_warns)

    # Fallbacks for US yields if Treasury CSV failed
    if "US 10Y Yield (pct)" not in values and "_TNX" in yf_vals:
        values["US 10Y Yield (pct)"] = yf_vals["_TNX"]
    if "US 30Y Yield (pct)" not in values and "_TYX" in yf_vals:
        values["US 30Y Yield (pct)"] = yf_vals["_TYX"]
    allow_live_fb = target_date >= last_completed_trading_day(datetime.now(SGT).date())
    if allow_live_fb and any(k not in values for k in ("US 2Y Yield (pct)", "US 10Y Yield (pct)", "US 30Y Yield (pct)")):
        try:
            fb = fetch_cnbc_us_yields_fallback()
            for k, v in fb.items():
                values.setdefault(k, v)
        except Exception:
            pass

    latest_us_dt = yf_dates.get("S&P 500", "")
    parts = [f"Settled close {target_date.isoformat()}"]
    if latest_us_dt and latest_us_dt != target_date.isoformat():
        parts.append(f"US close {latest_us_dt}")
    if fed_note:
        parts.append(fed_note)
    return values, warnings, "; ".join(parts)


def call_apps_script(payload: dict[str, Any], timeout: int = 90, max_retries: int = 4) -> dict[str, Any]:
    url = os.environ.get("APPS_SCRIPT_URL", "").strip()
    token = os.environ.get("APPS_SCRIPT_TOKEN", "").strip()
    if not url or not token:
        raise RuntimeError("APPS_SCRIPT_URL and APPS_SCRIPT_TOKEN must both be set.")
    body = json.dumps({**payload, "token": token}).encode("utf-8")
    action = payload.get("action", "unknown")
    last_exc: Exception | None = None

    for attempt in range(1, max_retries + 1):
        req = urllib.request.Request(
            url,
            data=body,
            headers={"Content-Type": "text/plain; charset=utf-8"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw_text = resp.read().decode("utf-8", errors="replace")
            data = json.loads(raw_text)
            if not data.get("ok"):
                raise RuntimeError(f"Apps Script error: {data.get('error', data)}")
            return data
        except json.JSONDecodeError as exc:
            last_exc = RuntimeError(
                f"Apps Script returned non-JSON (check /exec deployment & access=Anyone): {raw_text[:200]}"
            )
            retryable = True
        except urllib.error.HTTPError as exc:
            err_body = exc.read().decode("utf-8", errors="replace")[:400]
            last_exc = RuntimeError(f"Apps Script HTTP {exc.code}: {err_body}")
            retryable = exc.code in (429, 500, 502, 503, 504)
        except (TimeoutError, socket.timeout, urllib.error.URLError, OSError) as exc:
            last_exc = exc
            retryable = True

        if not retryable or attempt == max_retries:
            break
        wait_s = 5 * (2 ** (attempt - 1))
        print(
            f"  [WARN] Apps Script '{action}' attempt {attempt}/{max_retries} failed ({last_exc}); "
            f"retrying in {wait_s}s...",
            flush=True,
        )
        time.sleep(wait_s)

    raise RuntimeError(f"Apps Script '{action}' failed after {max_retries} attempts: {last_exc}") from last_exc


def resolve_backend(requested: str) -> str:
    has_webapp = bool(
        os.environ.get("APPS_SCRIPT_URL", "").strip()
        and os.environ.get("APPS_SCRIPT_TOKEN", "").strip()
    )
    has_cli = shutil.which("gsheets") is not None
    if requested == "webapp":
        if not has_webapp:
            raise RuntimeError("Requested --backend webapp, but APPS_SCRIPT_URL/TOKEN not set.")
        return "webapp"
    if requested == "gsheets":
        if not has_cli:
            raise RuntimeError("Requested --backend gsheets, but gsheets CLI not on PATH.")
        return "gsheets"
    if has_webapp:
        return "webapp"
    if has_cli:
        return "gsheets"
    return "local_csv"


def run_gsheets_cmd(args: list[str]) -> str:
    resolved = shutil.which("gsheets") or "gsheets"
    res = subprocess.run([resolved, *args], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if res.returncode != 0:
        raise RuntimeError(f"gsheets failed: {res.stderr or res.stdout}")
    return res.stdout


def load_sheet_headers_and_tail(
    backend: str, source_id: str, sheet_name: str, fallback_csv: Path
) -> tuple[list[str], list[list[str]]]:
    if backend == "webapp":
        resp = call_apps_script(
            {"action": "get_tail", "source_id": source_id, "sheet_name": sheet_name, "tail_rows": 5}
        )
        return resp["headers"], resp["tail_rows"]

    if backend == "gsheets":
        hdr_out = run_gsheets_cmd(["readonly", "read", source_id, f"{sheet_name}!1:1", "--json"])
        hdr_data = json.loads(hdr_out)
        hdr_rows = hdr_data.get("values", []) if isinstance(hdr_data, dict) else hdr_data
        headers = hdr_rows[0]
        info_out = run_gsheets_cmd(["readonly", "info", source_id, "--json"])
        info_data = json.loads(info_out)
        sheets = info_data.get("sheets", []) if isinstance(info_data, dict) else info_data
        n_rows = 5250
        for s in sheets:
            props = s.get("properties", s) if isinstance(s, dict) else {}
            if props.get("title") == sheet_name or props.get("name") == sheet_name:
                grid = props.get("gridProperties", {})
                n_rows = int(grid.get("rowCount", props.get("rows", 5250)))
        start = max(2, n_rows - 15)
        tail_out = run_gsheets_cmd(["readonly", "read", source_id, f"{sheet_name}!A{start}:ZZ{n_rows}", "--json"])
        tail_data = json.loads(tail_out)
        raw_tail = tail_data.get("values", []) if isinstance(tail_data, dict) else tail_data
        rows = [r for r in raw_tail if r and str(r[0]).strip()]
        if not rows:
            all_out = run_gsheets_cmd(["readonly", "read", source_id, f"{sheet_name}!A2:ZZ{n_rows}", "--json"])
            all_data = json.loads(all_out)
            all_vals = all_data.get("values", []) if isinstance(all_data, dict) else all_data
            rows = [r for r in all_vals if r and str(r[0]).strip()]
        return headers, rows[-5:]

    # Local CSV fallback for --dry-run without network credentials
    with fallback_csv.open("r", encoding="utf-8", newline="") as f:
        all_rows = list(csv.reader(f))
    return all_rows[0], all_rows[-5:]


def format_value(col_name: str, val: float) -> float | int:
    dec = DECIMALS_MAP.get(col_name, 2)
    rounded = round(val, dec)
    return int(rounded) if rounded == int(rounded) and dec <= 2 else rounded


def build_daily_row(
    headers: list[str],
    tail_rows: list[list[str]],
    fetched: dict[str, float],
    today_str: str,
    fed_note: str,
) -> tuple[list[Any], list[str]]:
    """Assemble an aligned row matching headers exactly, carrying forward any unavailable rates."""
    # Build lookup of most recent non-empty numeric value per column from tail_rows
    prev_vals: dict[str, float] = {}
    for row in tail_rows:
        for idx, col in enumerate(headers):
            if idx < len(row):
                v = safe_float(row[idx])
                if v is not None:
                    prev_vals[col] = v

    carried: list[str] = []
    out_row: list[Any] = []
    notes_idx: int | None = None
    for idx, col in enumerate(headers):
        if col == "Date":
            out_row.append(today_str)
        elif col == "Notes":
            notes_idx = idx
            out_row.append("")
        elif col in fetched:
            out_row.append(format_value(col, fetched[col]))
        elif col in prev_vals:
            carried.append(col.replace(" (pct)", ""))
            out_row.append(format_value(col, prev_vals[col]))
        else:
            out_row.append("")
    if notes_idx is not None:
        parts = ["Auto-updated via GitHub Actions"]
        if fed_note:
            parts.append(fed_note)
        if carried:
            parts.append(f"Carried forward: {' / '.join(carried)}")
        # Keep Notes comma-free and percent-free for downstream CLI/CSV safety
        out_row[notes_idx] = "; ".join(parts).replace(",", ";").replace("%", " pct")
    return out_row, carried


def compute_expanded_headers(existing_headers: list[str], missing_cols: list[str]) -> list[str]:
    """Insert missing columns after their preferred anchors (or before Notes) while preserving order."""
    new_headers = list(existing_headers)
    for col in missing_cols:
        if col in new_headers:
            continue
        anchor = NEW_COL_ANCHORS.get(col, "")
        if anchor and anchor in new_headers:
            idx = new_headers.index(anchor) + 1
            new_headers.insert(idx, col)
        elif "Notes" in new_headers:
            idx = new_headers.index("Notes")
            new_headers.insert(idx, col)
        else:
            new_headers.append(col)
    return new_headers


def fetch_yfinance_history(cols: list[str], start_str: str, end_str: str) -> dict[str, dict[str, float]]:
    """Download historical daily settled closes for newly added Yahoo Finance columns."""
    tickers = [YF_TICKER_MAP[c] for c in cols]
    df = yf.download(tickers, start=start_str, end=end_str, interval="1d", progress=False, auto_adjust=False)
    closes = df["Close"] if "Close" in df else df
    history: dict[str, dict[str, float]] = {c: {} for c in cols}
    for col in cols:
        tkr = YF_TICKER_MAP[col]
        try:
            ser = closes[tkr] if len(tickers) > 1 else closes
            if hasattr(ser, "columns"):
                ser = ser.iloc[:, 0]
            ser = ser.dropna()
            for idx_dt, val in ser.items():
                fv = safe_float(val)
                if fv is not None:
                    history[col][idx_dt.strftime("%Y-%m-%d")] = fv
        except Exception as exc:
            print(f"  [WARN] Historical fetch failed for {col} ({tkr}): {exc}", flush=True)
    return history


def _cast_cell_for_sheet(val: Any, col_idx: int, is_header: bool, notes_idx: int) -> Any:
    if is_header or col_idx == 0 or col_idx == notes_idx:
        return "" if val is None else str(val)
    s = "" if val is None else str(val).strip()
    if s == "":
        return ""
    try:
        fv = float(s)
        if not math.isfinite(fv):
            return ""
        return int(fv) if fv.is_integer() and "." not in s else fv
    except ValueError:
        return s


def ensure_sheet_columns_backfilled(
    backend: str,
    source_id: str,
    sheet_name: str,
    headers: list[str],
    tail_rows: list[list[str]],
    dry_run: bool,
) -> tuple[list[str], list[list[str]]]:
    """If configured Yahoo Finance, FRED, or yield-curve columns are missing from Sheet1, backfill their full history in-place."""
    missing_yf = [c for c in YF_TICKER_MAP if c not in headers]
    missing_yc = [c for c in YIELD_CURVE_NEW_COLS if c not in headers]
    missing_fred = [c for c in FRED_SERIES_MAP if c not in headers]
    missing = missing_yf + missing_yc + missing_fred
    if not missing:
        return headers, tail_rows

    print(f"  [MIGRATE] Detected {len(missing)} new column(s) missing from {sheet_name}: {missing}", flush=True)
    new_headers = compute_expanded_headers(headers, missing)
    if dry_run or backend != "webapp":
        # Update headers/tail in memory for dry-run preview without modifying sheet
        old_idx = {h: i for i, h in enumerate(headers)}
        expanded_tail = [
            [r[old_idx[h]] if (h in old_idx and old_idx[h] < len(r)) else "" for h in new_headers]
            for r in tail_rows
        ]
        if not dry_run and backend != "webapp":
            print(f"  [WARN] Automatic column backfill is only supported on backend=webapp (current: {backend}).")
        return new_headers, expanded_tail

    # 1. Fetch all existing rows from source sheet via Apps Script
    all_rows: list[list[str]] = []
    start_row = 1
    chunk_rows = 1200
    while True:
        resp = call_apps_script(
            {
                "action": "fetch",
                "source_id": source_id,
                "sheet_name": sheet_name,
                "start_row": start_row,
                "num_rows": chunk_rows,
            }
        )
        batch = resp.get("rows", [])
        if not batch:
            break
        all_rows.extend(batch)
        total_rows = int(resp.get("total_rows", len(all_rows)))
        print(f"    fetched existing rows {start_row}..{start_row + len(batch) - 1} / {total_rows}", flush=True)
        if start_row + len(batch) - 1 >= total_rows or len(batch) < chunk_rows:
            break
        start_row += len(batch)

    if len(all_rows) < 2:
        return new_headers, tail_rows

    orig_headers = all_rows[0]
    data_rows = all_rows[1:]
    valid_dates = []
    for r in data_rows:
        if r and str(r[0]).strip():
            ds = str(r[0]).strip()[:10]
            try:
                date.fromisoformat(ds)
                valid_dates.append(ds)
            except ValueError:
                continue
    if not valid_dates:
        raise RuntimeError(f"No valid ISO dates found in column A of {sheet_name}; aborting migration.")
    min_dt = date.fromisoformat(min(valid_dates)) - timedelta(days=10)
    max_dt = date.fromisoformat(max(valid_dates)) + timedelta(days=2)

    hist: dict[str, dict[str, float]] = {}
    if missing_yf:
        print(f"  [MIGRATE] Downloading full Yahoo Finance history for {missing_yf} ({min_dt} .. {max_dt})...", flush=True)
        hist.update(fetch_yfinance_history(missing_yf, min_dt.isoformat(), max_dt.isoformat()))
    if missing_yc:
        print(f"  [MIGRATE] Downloading full 20-year sovereign yield curve history for {len(missing_yc)} series...", flush=True)
        hist.update(fetch_yield_curve_history(missing_yc, valid_dates))
    if missing_fred:
        print(f"  [MIGRATE] Downloading full FRED macro history for {len(missing_fred)} US series...", flush=True)
        hist.update(fetch_fred_history(missing_fred, valid_dates))
    empty_cols = [c for c in missing if len(hist.get(c, {})) == 0]
    for c in missing:
        print(f"    {c:42s}: {len(hist.get(c, {})):5d} historical obs", flush=True)
    if empty_cols:
        raise RuntimeError(
            f"Aborting {sheet_name} migration to prevent wiping source sheet or locking in blank columns: "
            f"0 historical obs fetched for {empty_cols}"
        )

    # 2. Rebuild aligned rows with newly backfilled columns
    old_idx = {h: i for i, h in enumerate(orig_headers)}
    notes_idx = new_headers.index("Notes") if "Notes" in new_headers else -1
    rebuilt: list[list[Any]] = [new_headers]
    for r in data_rows:
        dt_str = str(r[0]).strip() if r else ""
        new_r: list[Any] = []
        for c_i, h in enumerate(new_headers):
            if h in old_idx:
                raw_v = r[old_idx[h]] if old_idx[h] < len(r) else ""
                new_r.append(_cast_cell_for_sheet(raw_v, c_i, False, notes_idx))
            else:
                v = hist.get(h, {}).get(dt_str)
                new_r.append(format_value(h, v) if v is not None else "")
        rebuilt.append(new_r)

    # 3. Write expanded sheet back cleanly via Apps Script
    n_rows = len(rebuilt)
    n_cols = len(new_headers)
    print(f"  [MIGRATE] Writing expanded {sheet_name} ({n_rows} rows x {n_cols} cols) via Apps Script...", flush=True)
    call_apps_script(
        {
            "action": "prepare_tab",
            "dest_id": source_id,
            "tab_name": sheet_name,
            "rename_sheet1": False,
            "rows": n_rows,
            "cols": n_cols,
        }
    )
    write_chunk_size = 700
    for st in range(0, n_rows, write_chunk_size):
        ed = min(st + write_chunk_size, n_rows)
        call_apps_script(
            {
                "action": "write_chunk",
                "dest_id": source_id,
                "tab_name": sheet_name,
                "start_row": st + 1,
                "values": rebuilt[st:ed],
            }
        )
        print(f"    wrote rows {st + 1}..{ed} / {n_rows}", flush=True)

    call_apps_script(
        {
            "action": "format_tab",
            "dest_id": source_id,
            "tab_name": sheet_name,
            "n_cols": n_cols,
            "freeze_col_a": True,
            "section_rows": [],
            "subheader_rows": [],
        }
    )
    print(f"  [MIGRATE] Successfully expanded {sheet_name} to {n_cols} columns with full 20-year history!", flush=True)
    new_tail = [[str(x) for x in r] for r in rebuilt[-5:]]
    return new_headers, new_tail


def backfill_local_raw_csv(raw_csv: Path) -> None:
    """Backfill any missing configured Yahoo Finance or FRED columns directly into local financial_data_raw.csv."""
    with raw_csv.open("r", encoding="utf-8", newline="") as f:
        all_rows = list(csv.reader(f))
    if len(all_rows) < 2:
        raise RuntimeError(f"Local CSV {raw_csv} has insufficient rows.")
    orig_headers = all_rows[0]
    data_rows = all_rows[1:]
    missing_yf = [c for c in YF_TICKER_MAP if c not in orig_headers]
    missing_yc = [c for c in YIELD_CURVE_NEW_COLS if c not in orig_headers]
    missing_fred = [c for c in FRED_SERIES_MAP if c not in orig_headers]
    missing = missing_yf + missing_yc + missing_fred
    if not missing:
        print(f"[Agent 1] Local CSV {raw_csv.name} already has all {len(orig_headers)} columns.")
        return

    print(f"[Agent 1] Backfilling {len(missing)} column(s) into local {raw_csv.name}...")
    new_headers = compute_expanded_headers(orig_headers, missing)
    valid_dates = [str(r[0]).strip() for r in data_rows if r and str(r[0]).strip()]
    min_dt = date.fromisoformat(min(valid_dates)) - timedelta(days=10)
    max_dt = date.fromisoformat(max(valid_dates)) + timedelta(days=2)

    hist: dict[str, dict[str, float]] = {}
    if missing_yf:
        hist.update(fetch_yfinance_history(missing_yf, min_dt.isoformat(), max_dt.isoformat()))
    if missing_yc:
        hist.update(fetch_yield_curve_history(missing_yc, valid_dates))
    if missing_fred:
        hist.update(fetch_fred_history(missing_fred, valid_dates))
    for c in missing:
        print(f"  {c:44s}: {len(hist.get(c, {})):5d} obs", flush=True)

    old_idx = {h: i for i, h in enumerate(orig_headers)}
    rebuilt: list[list[Any]] = [new_headers]
    for r in data_rows:
        dt_str = str(r[0]).strip() if r else ""
        new_r: list[Any] = []
        for h in new_headers:
            if h in old_idx:
                new_r.append(r[old_idx[h]] if old_idx[h] < len(r) else "")
            else:
                v = hist.get(h, {}).get(dt_str)
                new_r.append(format_value(h, v) if v is not None else "")
        rebuilt.append(new_r)

    tmp_csv = raw_csv.with_suffix(".csv.tmp")
    with tmp_csv.open("w", encoding="utf-8", newline="") as f:
        writer = csv.writer(f)
        writer.writerows(rebuilt)
    tmp_csv.replace(raw_csv)
    print(f"[DONE] Updated {raw_csv} -> {len(rebuilt)-1} rows x {len(new_headers)} cols.")


def main() -> None:
    parser = argparse.ArgumentParser(description="Daily Financial Market Data Updater (Agent 1)")
    parser.add_argument("--source-id", default=os.environ.get("SOURCE_SHEET_ID", ""), help="Source Google Sheet ID")
    parser.add_argument("--sheet-name", default="Sheet1", help="Worksheet tab name")
    parser.add_argument("--backend", choices=["auto", "webapp", "gsheets"], default="auto")
    parser.add_argument("--date", default="", help="Override settled trading date YYYY-MM-DD (default: previous completed Mon-Fri)")
    parser.add_argument("--dry-run", action="store_true", help="Fetch and print row without appending to Google Sheet")
    parser.add_argument(
        "--backfill-local-csv",
        action="store_true",
        help="Backfill any missing Yahoo Finance / FRED columns into local --fallback-csv and exit",
    )
    parser.add_argument(
        "--fallback-csv",
        default=str(BASE_DIR / "data" / "raw" / "financial_data_raw.csv"),
        help="Local raw CSV used only when --dry-run has no sheet credentials",
    )
    args = parser.parse_args()

    if args.backfill_local_csv:
        backfill_local_raw_csv(Path(args.fallback_csv))
        return

    today_sgt = datetime.now(SGT).date()
    target_date = date.fromisoformat(args.date.strip()) if args.date.strip() else last_completed_trading_day(today_sgt)
    if target_date.weekday() >= 5:
        raise ValueError(f"--date {target_date.isoformat()} falls on a weekend; provide a Mon-Fri trading date.")
    target_str = target_date.isoformat()
    backend = resolve_backend(args.backend)

    print(f"[Agent 1] Settled previous-day close update for trading date {target_str} (today SGT: {today_sgt}) via backend={backend}")
    try:
        headers, tail_rows = load_sheet_headers_and_tail(
            backend, args.source_id, args.sheet_name, Path(args.fallback_csv)
        )
    except Exception as exc:
        if args.dry_run and backend != "local_csv" and Path(args.fallback_csv).exists():
            print(f"  [WARN] Remote header load failed in --dry-run ({exc}); falling back to local_csv.")
            backend = "local_csv"
            headers, tail_rows = load_sheet_headers_and_tail(
                backend, args.source_id, args.sheet_name, Path(args.fallback_csv)
            )
        else:
            raise
    headers, tail_rows = ensure_sheet_columns_backfilled(
        backend, args.source_id, args.sheet_name, headers, tail_rows, args.dry_run
    )
    last_date = str(tail_rows[-1][0]).strip() if tail_rows and tail_rows[-1] else ""
    print(f"  Sheet columns: {len(headers)} | Latest recorded date: {last_date}")

    if last_date and last_date >= target_str and not args.dry_run:
        print(f"  [SKIP] Latest recorded date ({last_date}) is already >= target trading date ({target_str}). Nothing to append.")
        return

    print(f"  Fetching strict settled closes (<= {target_str}) from Yahoo Finance, US Treasury, NY Fed, ECB, BIS, HKMA, CFETS, ChinaBond, MAS, FRED...")
    fetched, warnings, fed_note = fetch_all_market_data(target_date)
    print(f"  Settled series fetched: {len(fetched)} / {len(headers) - 2}")
    if warnings:
        print(f"  Non-fatal feed warnings: {warnings}")

    row, carried = build_daily_row(headers, tail_rows, fetched, target_str, fed_note)
    print(f"  Carried forward ({len(carried)}): {carried}")
    print("\n=== PREPARED SETTLED CLOSE ROW ===")
    for col, val in zip(headers, row):
        print(f"  {col:28s}: {val}")

    if args.dry_run:
        print("\n[DRY RUN] No changes written to Google Sheets.")
        return

    if backend == "webapp":
        resp = call_apps_script(
            {
                "action": "append_row",
                "source_id": args.source_id,
                "sheet_name": args.sheet_name,
                "date": target_str,
                "row": row,
            }
        )
        if resp.get("skipped"):
            print(f"\n[SKIP] {resp.get('reason')}")
        else:
            print(f"\n[DONE] Appended row {resp.get('last_row')} for {target_str} to Financial Data Updates!")
    elif backend == "gsheets":
        buf = io.StringIO()
        csv.writer(buf).writerow(row)
        run_gsheets_cmd(["mutate", "append", args.source_id, f"{args.sheet_name}!A1", buf.getvalue().strip("\r\n")])
        print(f"\n[DONE] Appended row for {target_str} via gsheets CLI!")
    else:
        raise RuntimeError("No writable Google Sheets backend configured. Set APPS_SCRIPT_URL + APPS_SCRIPT_TOKEN.")


if __name__ == "__main__":
    main()
