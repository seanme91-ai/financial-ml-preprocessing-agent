"""
Institutional Kondratiev & Multi-Cycle Analysis Pipeline (Agent 5 — 康波涛动周期).

Implements Zhou Jintao's *Tao Dong Zhou Qi Lun* (周金涛《涛动周期论》) four-cycle nested
framework by fusing:
  1) Agents 1 & 2 daily 49-asset & 55-ratio global market dataset (2006-2026)
  2) 27 long-horizon FRED macroeconomic series (1854/1913-2026):
     PPI All Commodities (1913+), Industrial Production (1919+), CPI (1947+),
     GDP/CapEx/Residential Investment/Productivity (1947+), 10Y Yield (1953+),
     Fed Funds (1954+), Housing Starts & M2 (1959+), Capacity Utilization & CFNAI (1967+),
     Mortgage Rate (1971+), Yield Curve (1976+), Real 10Y Rate (1982+),
     Case-Shiller Home Prices (1987+), Business Inventories / IS-Ratio / New Orders /
     IMF Global Commodity & Copper Indices (1992+), and NBER Recessions (1854+).
  3) World Bank global macro series (World, US, China GDP growth, Fixed Capital Formation, CPI, 1961+)
  4) Yahoo Finance long-horizon monthly market proxies (^GSPC, ^IXIC, ^SOX, XLK, XLI, VNQ, XHB, GC=F)

Econometric Engine:
  - Exact Christiano-Fitzgerald (2003) asymmetric bandpass filter for:
      * Kondratiev Wave (康波周期, 40-65y / 480-780m)
      * Kuznets Real Estate Wave (库兹涅茨/房地产周期, 15-22y / 180-264m)
      * Juglar CapEx Wave (朱格拉/产能周期, 7-12y / 84-144m)
      * Kitchin Inventory Wave (基钦/库存周期, 2.5-4.5y / 30-54m)
  - Strictly causal real-time cycle position, velocity, 4-quadrant phase clock
    (Recovery 复苏 / Prosperity 繁荣 / Recession 衰退 / Depression 萧条),
    Kitchin 4-quadrant inventory clock, and Four-Cycle Resonance Index (-100 to +100).
  - Empirical FFT spectral periodogram validation across all 4 wavelength bands.
  - Commodity Super-Cycle & 6th Kondratiev (AI / Semiconductors / Energy) Transition Tracker.
  - 24-asset cross-cycle performance backtest & tactical allocation matrix using Agents 1 & 2 data.

Outputs:
  - 9 formatted tabs + gradient heatmaps + 10 native embedded Google Sheets charts
    published to the user's Kondratiev Google Sheet (KONDRATIEV_SHEET_ID).
  - Compact `data/kondratiev/kondratiev_cycle.json` feed for SeanAnalytics Android App (Tab 3).

Usage:
    py kondratiev_cycle.py --skip-fetch --skip-upload        # Fast offline run using local CSVs & cache
    py kondratiev_cycle.py --skip-fetch --backend webapp     # Chained GitHub Actions run after Agent 2
    py kondratiev_cycle.py --dest-id <SHEET_ID> --backend webapp
"""

from __future__ import annotations

import argparse
import csv
import io
import json
import math
import os
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd

BASE_DIR = Path(__file__).resolve().parent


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

DEFAULT_SOURCE_ID = (os.environ.get("DEST_SHEET_ID") or "").strip()
DEFAULT_DEST_ID = (
    os.environ.get("KONDRATIEV_SHEET_ID")
    or "1r4Chmp7tailKs4lUPyMwUNvJwD_Mo9G1-i943oMU_RM"
).strip()

# =============================================================================
# 1. EXTERNAL DATA CATALOG (FRED, WORLD BANK, YAHOO FINANCE)
# =============================================================================

# (fred_id, label, category, cycle_role, freq_hint)
FRED_SPECS: list[tuple[str, str, str, str, str]] = [
    ("PPIACO", "US PPI All Commodities", "Inflation / Commodities", "Kondratiev Long Wave (1913+)", "M"),
    ("CPIAUCSL", "US Consumer Price Index (CPI)", "Inflation / Prices", "Kondratiev Long Wave (1947+)", "M"),
    ("GS10", "US 10-Year Treasury Yield (%)", "Interest Rates", "Kondratiev Rate Super-Cycle", "M"),
    ("FEDFUNDS", "US Effective Fed Funds Rate (%)", "Monetary Policy", "Kondratiev / Liquidity", "M"),
    ("REAINTRATREARAT10Y", "US 10Y Real Interest Rate (%)", "Real Rates", "Kondratiev / Gold Valuation", "M"),
    ("INDPRO", "US Industrial Production Index", "Real Activity", "Kondratiev / Juglar / Kitchin (1919+)", "M"),
    ("USREC", "NBER US Recession Indicator", "Business Cycle", "Historical Recession Dating (1854+)", "M"),
    ("GDP", "US Nominal GDP (SAAR)", "Macro Output", "Denominator for CapEx & Housing % GDP", "Q"),
    ("OPHNFB", "US Nonfarm Labor Productivity", "Innovation / Supply", "Kondratiev Tech Paradigm Wave", "Q"),
    ("HOUST", "US Housing Starts (SAAR)", "Real Estate", "Kuznets Real Estate Cycle (~20y)", "M"),
    ("PRFI", "US Private Residential Investment", "Real Estate", "Kuznets Construction % GDP", "Q"),
    ("MSPUS", "US Median House Sales Price", "Real Estate", "Kuznets Long Home Price Wave (1963+)", "Q"),
    ("CSUSHPISA", "Case-Shiller US National Home Price", "Real Estate", "Kuznets Home Price Momentum (1987+)", "M"),
    ("MORTGAGE30US", "US 30Y Fixed Mortgage Rate (%)", "Real Estate Financing", "Kuznets Financing Tightness", "W"),
    ("TCU", "US Capacity Utilization: Total Ind (%)", "Capacity / CapEx", "Juglar Capacity Cycle (~10y)", "M"),
    ("PNFI", "US Private Nonresidential CapEx", "Capacity / CapEx", "Juglar Equipment & CapEx % GDP", "Q"),
    ("UNRATE", "US Unemployment Rate (%)", "Labor Market", "Juglar Slack & Cycle Peak", "M"),
    ("BAA10Y", "Moody's BAA-10Y Credit Spread (%)", "Credit Cycle", "Juglar Financial Stress", "D"),
    ("DCOILWTICO", "WTI Crude Oil Spot (FRED)", "Energy / Commodities", "Commodity Super-Cycle (1986+)", "D"),
    ("PALLFNFINDEXM", "IMF Global All-Commodities Index", "Global Commodities", "Global Commodity Super-Cycle", "M"),
    ("PCOPPUSDM", "IMF Global Copper Price (USD/mt)", "Industrial Metals", "Global Industrial CapEx & Kitchin", "M"),
    ("BUSINV", "US Total Business Inventories", "Inventories", "Kitchin Inventory Cycle (~3.5y)", "M"),
    ("ISRATIO", "US Inventories-to-Sales Ratio", "Inventories", "Kitchin Overhang / Restock Gauge", "M"),
    ("AMTMNO", "US Manufacturers New Orders", "Demand / Orders", "Kitchin Leading Demand", "M"),
    ("CFNAI", "Chicago Fed National Activity Index", "Macro Activity", "Kitchin Coincident Growth", "M"),
    ("M2SL", "US M2 Money Stock", "Liquidity", "Global Credit / Reflation Impulse", "M"),
    ("T10Y2Y", "US 10Y-2Y Treasury Yield Spread (%)", "Yield Curve", "Recession / Kitchin Lead Indicator", "D"),
]

# World Bank indicators (annual, 1961+)
WB_SPECS: list[tuple[str, str, str]] = [
    ("NY.GDP.MKTP.KD.ZG", "Real_GDP_Growth_Pct", "Real GDP Growth (%)"),
    ("NE.GDI.FTOT.ZS", "Gross_Fixed_CapForm_PctGDP", "Gross Fixed Capital Formation (% GDP)"),
    ("FP.CPI.TOTL.ZG", "Inflation_CPI_Pct", "Consumer Price Inflation (%)"),
]
WB_COUNTRIES = ["WLD", "USA", "CHN"]

# Yahoo Finance long-horizon monthly benchmarks (1985-2026)
YF_LONG_SPECS: list[tuple[str, str, str]] = [
    ("^GSPC", "SP500_Long", "S&P 500 Index (Long Monthly)"),
    ("^IXIC", "Nasdaq_Long", "Nasdaq Composite (Long Monthly)"),
    ("^SOX", "SOX_Semis", "PHLX Semiconductor Index (6th Wave AI Proxy)"),
    ("XLK", "XLK_Tech", "US Tech Select Sector ETF"),
    ("XLI", "XLI_Industrials", "US Industrials ETF (Juglar Proxy)"),
    ("VNQ", "VNQ_REIT", "US Real Estate REIT ETF (Kuznets Proxy)"),
    ("XHB", "XHB_Homebuilders", "US Homebuilders ETF (Kuznets Proxy)"),
    ("GC=F", "Gold_Long", "Gold Futures (Long Monthly)"),
]

# Representative 24 Agent 1 & 2 assets for Cross-Cycle Rotation Backtest
# (col_name, display_label, asset_class, is_rate_yield)
BACKTEST_ASSETS: list[tuple[str, str, str, bool]] = [
    ("S&P 500", "S&P 500", "US Equities", False),
    ("Nasdaq Composite", "Nasdaq", "US Tech / Growth", False),
    ("Dow Jones", "Dow Jones", "US Cyclical Equities", False),
    ("DAX", "DAX (Germany)", "Europe Equities", False),
    ("FTSE 100", "FTSE 100 (UK)", "Europe Equities", False),
    ("Nikkei 225", "Nikkei 225", "Japan Equities", False),
    ("Hang Seng", "Hang Seng (HK)", "China/HK Equities", False),
    ("CSI 300", "CSI 300 (China)", "China Onshore Equities", False),
    ("STI", "STI (Singapore)", "ASEAN Equities", False),
    ("Gold (USD/oz)", "Gold", "Precious Metals", False),
    ("Silver (USD/oz)", "Silver", "Precious Metals", False),
    ("Copper (USD/lb)", "Copper", "Industrial Metals", False),
    ("WTI Crude (USD/bbl)", "WTI Crude", "Energy", False),
    ("Natural Gas (USD/MMBtu)", "Natural Gas", "Energy", False),
    ("Wheat (USc/bu)", "Wheat", "Agriculture", False),
    ("Soybeans (USc/bu)", "Soybeans", "Agriculture", False),
    ("US 20+Y Treasury (TLT)", "US 20Y+ Treasury (TLT)", "Duration Bonds", False),
    ("US Agg Bond (AGG)", "US Agg Bond (AGG)", "Investment Grade Bonds", False),
    ("US High Yield (HYG)", "US High Yield (HYG)", "Credit / High Yield", False),
    ("DXY", "US Dollar Index (DXY)", "FX / Safe-Haven", False),
    ("USD/JPY", "USD/JPY", "FX / Carry", False),
    ("USD/CNY", "USD/CNY", "FX / China Macro", False),
    ("USD/SGD", "USD/SGD", "FX / ASEAN", False),
    ("US 10Y Yield (pct)", "US 10Y Yield (bps/yr)", "Rates (Yield Chg)", True),
]

SUBHEADER_TOKENS = {
    "Metric",
    "Cycle",
    "Wave_No",
    "Indicator",
    "Series_ID",
    "Asset",
    "Regime",
    "Tab_Name",
    "Date",
    "Period_Years",
    "Trough_Date",
}

# =============================================================================
# 2. FORMATTING, I/O & BACKEND UTILITIES
# =============================================================================


def fmt_num(val: Any, decimals: int = 4) -> Any:
    if val is None:
        return ""
    try:
        fv = float(val)
        if not math.isfinite(fv):
            return ""
        return round(fv, decimals)
    except (TypeError, ValueError):
        return ""


def run_cmd(cmd: list[str], check: bool = True) -> subprocess.CompletedProcess[str]:
    exe = shutil.which(cmd[0]) or cmd[0]
    res = subprocess.run([exe] + cmd[1:], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and res.returncode != 0:
        raise RuntimeError(
            f"Command failed ({res.returncode}): {' '.join(cmd[:6])}\nSTDOUT: {res.stdout[:400]}\nSTDERR: {res.stderr[:400]}"
        )
    return res


def call_apps_script(payload: dict[str, Any], max_retries: int = 4) -> dict[str, Any]:
    url = os.environ.get("APPS_SCRIPT_URL", "").strip()
    token = os.environ.get("APPS_SCRIPT_TOKEN", "").strip()
    if not url or not token:
        raise RuntimeError("APPS_SCRIPT_URL and APPS_SCRIPT_TOKEN must be set for webapp backend.")
    body = json.dumps({**payload, "token": token}).encode("utf-8")
    action = payload.get("action", "unknown")
    last_err: Exception | None = None
    for attempt in range(1, max_retries + 1):
        req = urllib.request.Request(
            url,
            data=body,
            headers={"Content-Type": "application/json", "Accept": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=240) as resp:
                raw = resp.read().decode("utf-8", errors="replace")
            try:
                data = json.loads(raw)
            except json.JSONDecodeError as je:
                raise RuntimeError(f"Non-JSON Apps Script response ({action}): {raw[:260]}") from je
            if not data.get("ok"):
                raise RuntimeError(f"Apps Script error ({action}): {data.get('error', data)}")
            return data
        except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError, socket.timeout, RuntimeError) as exc:
            last_err = exc
            if "Unknown action" in str(exc):
                raise
            if attempt < max_retries:
                wait_s = 3 * (2 ** (attempt - 1))
                print(f"  [retry {attempt}/{max_retries - 1}] Apps Script ({action}) failed: {exc} — retrying in {wait_s}s...")
                time.sleep(wait_s)
    raise RuntimeError(f"Apps Script ({action}) failed after {max_retries} attempts: {last_err}")


def resolve_backend(requested: str) -> str:
    if requested != "auto":
        return requested
    if os.environ.get("APPS_SCRIPT_URL") and os.environ.get("APPS_SCRIPT_TOKEN"):
        return "webapp"
    if os.environ.get("GOOGLE_SERVICE_ACCOUNT_JSON") or os.environ.get("GOOGLE_APPLICATION_CREDENTIALS"):
        return "api"
    if shutil.which("gsheets"):
        return "gsheets"
    return "webapp"


def build_sheets_service():
    from google.oauth2 import service_account  # type: ignore
    from googleapiclient.discovery import build  # type: ignore

    scopes = ["https://www.googleapis.com/auth/spreadsheets"]
    raw_sa = os.environ.get("GOOGLE_SERVICE_ACCOUNT_JSON", "").strip()
    if raw_sa:
        if raw_sa.startswith("{"):
            creds = service_account.Credentials.from_service_account_info(json.loads(raw_sa), scopes=scopes)
        else:
            creds = service_account.Credentials.from_service_account_file(raw_sa, scopes=scopes)
    else:
        sa_path = os.environ.get("GOOGLE_APPLICATION_CREDENTIALS", "").strip()
        creds = service_account.Credentials.from_service_account_file(sa_path, scopes=scopes)
    return build("sheets", "v4", credentials=creds, cache_discovery=False)


def save_rows_csv(rows: list[list[Any]], path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.writer(f)
        for r in rows:
            writer.writerow(r)


def save_clean_csv(df: pd.DataFrame, path: Path, decimals: int = 4) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    out = df.copy()
    for col in out.columns:
        if pd.api.types.is_float_dtype(out[col]):
            out[col] = out[col].map(lambda x: "" if pd.isna(x) else round(float(x), decimals))
    out.to_csv(path, index=False)


def fetch_sheet_tab_to_csv(source_id: str, tab_name: str, out_csv: Path, backend: str) -> None:
    out_csv.parent.mkdir(parents=True, exist_ok=True)
    if backend == "webapp":
        all_rows: list[list[Any]] = []
        start_row = 1
        chunk = 1200
        while True:
            res = call_apps_script(
                {
                    "action": "fetch",
                    "source_id": source_id,
                    "sheet_name": tab_name,
                    "start_row": start_row,
                    "num_rows": chunk,
                }
            )
            rows = res.get("rows", [])
            if not rows:
                break
            all_rows.extend(rows)
            total = int(res.get("total_rows", 0))
            start_row += len(rows)
            if start_row > total or len(rows) < chunk:
                break
        save_rows_csv(all_rows, out_csv)
    elif backend == "api":
        service = build_sheets_service()
        resp = (
            service.spreadsheets()
            .values()
            .get(spreadsheetId=source_id, range=f"'{tab_name}'")
            .execute()
        )
        save_rows_csv(resp.get("values", []), out_csv)
    else:
        run_cmd(["gsheets", "readonly", "export", source_id, str(out_csv), "--format", "csv", "--sheet", tab_name])


def fetch_agent2_tabs(source_id: str, proc_dir: Path, backend: str) -> None:
    if not source_id:
        raise ValueError("Agent 2 source Google Sheet ID is empty. Pass --source-id or use --skip-fetch.")
    chosen = resolve_backend(backend)
    print(f"[1/6] Fetching Agent 2 tabs from Google Sheet ({chosen}): {source_id}")
    for tab in ("Preprocessed_Data", "Cross_Asset_Ratios", "ML_Ready_Dataset"):
        fetch_sheet_tab_to_csv(source_id, tab, proc_dir / f"{tab}.csv", chosen)


# =============================================================================
# 3. EXTERNAL LONG-HORIZON MACRO & MARKET DATA DOWNLOADERS
# =============================================================================


def download_fred_series(series_id: str, max_retries: int = 3) -> pd.Series:
    """Download a single FRED series via fredgraph.csv (default urllib UA avoids WAF tarpit)."""
    url = f"https://fred.stlouisfed.org/graph/fredgraph.csv?id={series_id}"
    last_err: Exception | None = None
    for attempt in range(1, max_retries + 1):
        try:
            with urllib.request.urlopen(url, timeout=20) as resp:
                raw = resp.read()
            df = pd.read_csv(io.BytesIO(raw))
            df.columns = ["date", "value"]
            df["date"] = pd.to_datetime(df["date"], errors="coerce")
            df["value"] = pd.to_numeric(df["value"], errors="coerce")
            df = df.dropna(subset=["date", "value"]).sort_values("date")
            s = pd.Series(df["value"].to_numpy(dtype=np.float64), index=df["date"], name=series_id)
            return s
        except Exception as exc:
            last_err = exc
            if attempt < max_retries:
                time.sleep(1.5 * attempt)
    raise RuntimeError(f"FRED fetch failed for {series_id}: {last_err}")


def fetch_or_load_fred_monthly(cache_path: Path, skip_external: bool = False) -> tuple[pd.DataFrame, list[dict[str, Any]]]:
    """Download 27 long-horizon FRED series and align to Month-End (ME) frequency."""
    catalog: list[dict[str, Any]] = []
    if skip_external and cache_path.exists():
        print(f"  Loading cached FRED macro panel from {cache_path.name}")
        df = pd.read_csv(cache_path)
        df["Date"] = pd.to_datetime(df["Date"])
        df = df.set_index("Date").sort_index()
        for sid, label, cat, role, freq in FRED_SPECS:
            if sid in df.columns:
                valid = df[sid].dropna()
                catalog.append({
                    "series_id": sid, "source": "FRED (Cached)", "label": label,
                    "category": cat, "role": role, "freq": freq,
                    "start": str(valid.index[0])[:10] if len(valid) else "",
                    "end": str(valid.index[-1])[:10] if len(valid) else "",
                    "obs": len(valid),
                    "latest": float(valid.iloc[-1]) if len(valid) else np.nan,
                })
        return df, catalog

    print(f"  Downloading {len(FRED_SPECS)} long-horizon macroeconomic series from FRED (1854-2026)...")
    monthly_dict: dict[str, pd.Series] = {}
    for sid, label, cat, role, freq in FRED_SPECS:
        try:
            s = download_fred_series(sid)
            # Resample to Month-End cleanly: mean for daily/weekly rates/prices, last for monthly/quarterly
            if freq in ("D", "W"):
                sm = s.resample("ME").mean()
            elif freq == "Q":
                # Convert quarterly timestamp to month-end and causally forward-fill within the quarter (limit=2)
                sm = s.resample("ME").last().ffill(limit=2)
            else:
                sm = s.resample("ME").last()
            monthly_dict[sid] = sm
            valid = sm.dropna()
            catalog.append({
                "series_id": sid, "source": "FRED", "label": label,
                "category": cat, "role": role, "freq": freq,
                "start": str(valid.index[0])[:10] if len(valid) else "",
                "end": str(valid.index[-1])[:10] if len(valid) else "",
                "obs": len(valid),
                "latest": float(valid.iloc[-1]) if len(valid) else np.nan,
            })
        except Exception as exc:
            print(f"    [WARN] FRED {sid} unavailable: {exc}")
            catalog.append({
                "series_id": sid, "source": "FRED (Failed)", "label": label,
                "category": cat, "role": role, "freq": freq,
                "start": "", "end": "", "obs": 0, "latest": np.nan,
            })

    if not monthly_dict:
        if cache_path.exists():
            print("  [WARN] All live FRED calls failed; falling back to local cache.")
            return fetch_or_load_fred_monthly(cache_path, skip_external=True)
        raise RuntimeError("Failed to download any FRED macro series and no cache exists.")

    df_fred = pd.DataFrame(monthly_dict).sort_index()
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    out = df_fred.reset_index().rename(columns={"index": "Date", "date": "Date"})
    out["Date"] = pd.to_datetime(out["Date"]).dt.strftime("%Y-%m-%d")
    out.to_csv(cache_path, index=False)
    print(f"  Saved FRED macro panel: {df_fred.shape[0]} months x {df_fred.shape[1]} series ({str(df_fred.index[0])[:10]} to {str(df_fred.index[-1])[:10]})")
    return df_fred, catalog


def fetch_or_load_worldbank(cache_path: Path, skip_external: bool = False) -> tuple[pd.DataFrame, list[dict[str, Any]]]:
    """Download World Bank annual global/US/China macro series (1961-2025/26)."""
    catalog: list[dict[str, Any]] = []
    if skip_external and cache_path.exists():
        print(f"  Loading cached World Bank macro panel from {cache_path.name}")
        df = pd.read_csv(cache_path)
        df["Year"] = pd.to_numeric(df["Year"], errors="coerce").astype(int)
        df = df.set_index("Year").sort_index()
        for col in df.columns:
            valid = df[col].dropna()
            catalog.append({
                "series_id": col, "source": "World Bank (Cached)", "label": col.replace("_", " "),
                "category": "Global Macro", "role": "Global / US / China Secular Cycle", "freq": "A",
                "start": str(int(valid.index[0])) if len(valid) else "",
                "end": str(int(valid.index[-1])) if len(valid) else "",
                "obs": len(valid),
                "latest": float(valid.iloc[-1]) if len(valid) else np.nan,
            })
        return df, catalog

    print("  Downloading World Bank global/US/China macro series (GDP Growth, CapEx % GDP, CPI)...")
    frames: dict[str, dict[int, float]] = {}
    countries_str = ";".join(WB_COUNTRIES)
    for wb_code, slug, desc in WB_SPECS:
        url = f"https://api.worldbank.org/v2/country/{countries_str}/indicator/{wb_code}?format=json&per_page=1000"
        try:
            with urllib.request.urlopen(url, timeout=20) as resp:
                payload = json.loads(resp.read().decode("utf-8", errors="replace"))
            rows = payload[1] if isinstance(payload, list) and len(payload) > 1 and isinstance(payload[1], list) else []
            for item in rows:
                iso3 = item.get("countryiso3code") or (item.get("country") or {}).get("id")
                yr = item.get("date")
                val = item.get("value")
                if iso3 in WB_COUNTRIES and yr is not None and val is not None:
                    col = f"WB_{iso3}_{slug}"
                    frames.setdefault(col, {})[int(yr)] = float(val)
        except Exception as exc:
            print(f"    [WARN] World Bank {wb_code} unavailable: {exc}")

    if not frames:
        if cache_path.exists():
            return fetch_or_load_worldbank(cache_path, skip_external=True)
        return pd.DataFrame(), catalog

    df_wb = pd.DataFrame(frames).sort_index()
    df_wb.index.name = "Year"
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    df_wb.reset_index().to_csv(cache_path, index=False)
    for col in df_wb.columns:
        valid = df_wb[col].dropna()
        catalog.append({
            "series_id": col, "source": "World Bank API", "label": col.replace("_", " "),
            "category": "Global Macro", "role": "Global / US / China Secular Cycle", "freq": "A",
            "start": str(int(valid.index[0])) if len(valid) else "",
            "end": str(int(valid.index[-1])) if len(valid) else "",
            "obs": len(valid),
            "latest": float(valid.iloc[-1]) if len(valid) else np.nan,
        })
    print(f"  Saved World Bank panel: {df_wb.shape[0]} years x {df_wb.shape[1]} series ({df_wb.index[0]} to {df_wb.index[-1]})")
    return df_wb, catalog


def fetch_or_load_yf_long_monthly(cache_path: Path, skip_external: bool = False) -> tuple[pd.DataFrame, list[dict[str, Any]]]:
    """Download long-horizon monthly Yahoo Finance market indices (S&P 500, Nasdaq, SOX Semis, REITs, etc.)."""
    catalog: list[dict[str, Any]] = []
    if skip_external and cache_path.exists():
        print(f"  Loading cached Yahoo Finance long-horizon panel from {cache_path.name}")
        df = pd.read_csv(cache_path)
        df["Date"] = pd.to_datetime(df["Date"])
        df = df.set_index("Date").sort_index()
        for ticker, col, desc in YF_LONG_SPECS:
            if col in df.columns:
                valid = df[col].dropna()
                catalog.append({
                    "series_id": ticker, "source": "Yahoo Finance (Cached)", "label": desc,
                    "category": "Long-Horizon Markets", "role": "6th Wave Tech / Real Estate / Equity Proxy", "freq": "M",
                    "start": str(valid.index[0])[:10] if len(valid) else "",
                    "end": str(valid.index[-1])[:10] if len(valid) else "",
                    "obs": len(valid),
                    "latest": float(valid.iloc[-1]) if len(valid) else np.nan,
                })
        return df, catalog

    print(f"  Downloading {len(YF_LONG_SPECS)} long-horizon monthly market series from Yahoo Finance (1985-2026)...")
    import yfinance as yf  # type: ignore

    series_map: dict[str, pd.Series] = {}
    for ticker, col, desc in YF_LONG_SPECS:
        try:
            raw = yf.download(ticker, start="1950-01-01", interval="1mo", progress=False, auto_adjust=True)
            if raw is None or raw.empty:
                continue
            close = raw["Close"]
            if isinstance(close, pd.DataFrame):
                close = close.iloc[:, 0]
            close = pd.to_numeric(close, errors="coerce").dropna()
            close.index = pd.to_datetime(close.index).tz_localize(None)
            # Resample to Month-End (drop partial current month if it's incomplete? keep latest closed month-end)
            sm = close.resample("ME").last()
            series_map[col] = sm
            valid = sm.dropna()
            catalog.append({
                "series_id": ticker, "source": "Yahoo Finance", "label": desc,
                "category": "Long-Horizon Markets", "role": "6th Wave Tech / Real Estate / Equity Proxy", "freq": "M",
                "start": str(valid.index[0])[:10] if len(valid) else "",
                "end": str(valid.index[-1])[:10] if len(valid) else "",
                "obs": len(valid),
                "latest": float(valid.iloc[-1]) if len(valid) else np.nan,
            })
        except Exception as exc:
            print(f"    [WARN] Yahoo {ticker} unavailable: {exc}")

    if not series_map:
        if cache_path.exists():
            return fetch_or_load_yf_long_monthly(cache_path, skip_external=True)
        return pd.DataFrame(), catalog

    df_yf = pd.DataFrame(series_map).sort_index()
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    out = df_yf.reset_index().rename(columns={"index": "Date"})
    out["Date"] = pd.to_datetime(out["Date"]).dt.strftime("%Y-%m-%d")
    out.to_csv(cache_path, index=False)
    print(f"  Saved Yahoo Finance long panel: {df_yf.shape[0]} months x {df_yf.shape[1]} series ({str(df_yf.index[0])[:10]} to {str(df_yf.index[-1])[:10]})")
    return df_yf, catalog


# =============================================================================
# 4. SIGNAL PROCESSING & ECONOMETRIC CYCLE EXTRACTION
# =============================================================================


def cf_bandpass_filter(y: np.ndarray, low: float, high: float, drift: bool = True) -> np.ndarray:
    """
    Exact Christiano-Fitzgerald (2003) asymmetric random-walk bandpass filter.
    Extracts cyclical fluctuations with periods between `low` and `high` observations
    without sacrificing start/end observations (unlike symmetric Baxter-King).
    NaNs are interpolated internally and masked back at output.
    """
    arr = np.asarray(y, dtype=np.float64)
    n = len(arr)
    out = np.full(n, np.nan, dtype=np.float64)
    valid_mask = np.isfinite(arr)
    if valid_mask.sum() < max(24, int(low)):
        return out

    first_idx = int(np.argmax(valid_mask))
    last_idx = n - 1 - int(np.argmax(valid_mask[::-1]))
    sub = arr[first_idx : last_idx + 1].copy()
    m = len(sub)
    if m < 16:
        return out

    # Linearly interpolate any isolated interior gaps
    idx = np.arange(m, dtype=np.float64)
    fin = np.isfinite(sub)
    if not fin.all():
        sub = np.interp(idx, idx[fin], sub[fin])

    if drift:
        slope = (sub[-1] - sub[0]) / max(1, m - 1)
        sub = sub - (sub[0] + slope * idx)
    else:
        sub = sub - np.mean(sub)

    a = 2.0 * math.pi / float(high)
    b = 2.0 * math.pi / float(low)
    j = np.arange(1, m, dtype=np.float64)
    B = np.empty(m, dtype=np.float64)
    B[0] = (b - a) / math.pi
    B[1:] = (np.sin(j * b) - np.sin(j * a)) / (math.pi * j)

    # Precompute cumulative sums of B for exact endpoint adjustments
    # For observation t (0-indexed):
    # c_t = B_0 x_t + sum_{k=1}^{t} B_k x_{t-k} + sum_{k=1}^{m-1-t} B_k x_{t+k}
    #       + B_tilde_end(t) x_{m-1} + B_tilde_start(t) x_0
    # Wait: Christiano-Fitzgerald boundary weights ensure weights sum to 0 (unit-root neutrality):
    #   b_hat_{t, m-1-t} = -0.5 * B_0 - sum_{k=1}^{m-2-t} B_k   (for t < m-1)
    #   b_hat_{t, t}     = -0.5 * B_0 - sum_{k=1}^{t-1} B_k     (for t > 0)
    cumsum_B = np.cumsum(B)  # cumsum_B[k] = B[0] + B[1] + ... + B[k]

    cyc = np.zeros(m, dtype=np.float64)
    for t in range(m):
        val = B[0] * sub[t]
        # Interior backward terms k = 1 .. t-1
        if t > 1:
            val += float(np.dot(B[1:t], sub[t - 1 : 0 : -1]))
        # Interior forward terms k = 1 .. m-2-t
        fwd_max = m - 1 - t
        if fwd_max > 1:
            val += float(np.dot(B[1:fwd_max], sub[t + 1 : m - 1]))
        # Endpoint weights (Christiano & Fitzgerald 2003 eq. 10)
        if t > 0:
            # sum_{k=1}^{t-1} B_k = cumsum_B[t-1] - B[0]
            w_start = -0.5 * B[0] - (cumsum_B[t - 1] - B[0])
            val += w_start * sub[0]
        if t < m - 1:
            w_end = -0.5 * B[0] - (cumsum_B[m - 2 - t] - B[0])
            val += w_end * sub[m - 1]
        cyc[t] = val

    out[first_idx : last_idx + 1] = cyc
    out[~valid_mask] = np.nan
    return out


def causal_zscore(s: pd.Series, window: int, min_periods: int = 24) -> pd.Series:
    """Strictly causal trailing rolling Z-score (zero lookahead)."""
    mean = s.rolling(window=window, min_periods=min_periods).mean()
    std = s.rolling(window=window, min_periods=min_periods).std(ddof=0)
    z = (s - mean) / std.replace(0.0, np.nan)
    return z.clip(-4.0, 4.0)


def causal_band_signal(s: pd.Series, fast_span: int, slow_span: int) -> pd.Series:
    """
    Strictly causal real-time cycle oscillator (difference of two causal EWMAs).
    Acts as a causal one-sided bandpass proxy with zero future leakage.
    """
    ema_fast = s.ewm(span=fast_span, min_periods=max(6, fast_span // 2), adjust=False).mean()
    ema_slow = s.ewm(span=slow_span, min_periods=max(12, slow_span // 2), adjust=False).mean()
    return ema_fast - ema_slow


def classify_four_phase(level: float, momentum: float) -> str:
    """Zhou Jintao 4-phase economic clock mapping from (Level, Momentum)."""
    if not (math.isfinite(level) and math.isfinite(momentum)):
        return "N/A"
    if level < 0.0 and momentum >= 0.0:
        return "Recovery (复苏期)"
    if level >= 0.0 and momentum >= 0.0:
        return "Prosperity (繁荣期)"
    if level >= 0.0 and momentum < 0.0:
        return "Recession (衰退期)"
    return "Depression (萧条期)"


def classify_kitchin_quadrant(demand_mom: float, inv_mom: float) -> str:
    """Zhou Jintao Kitchin 4-Quadrant Inventory Cycle (库存四象限)."""
    if not (math.isfinite(demand_mom) and math.isfinite(inv_mom)):
        return "N/A"
    if demand_mom >= 0.0 and inv_mom < 0.0:
        return "Passive Destocking (被动去库存)"
    if demand_mom >= 0.0 and inv_mom >= 0.0:
        return "Active Restocking (主动补库存)"
    if demand_mom < 0.0 and inv_mom >= 0.0:
        return "Passive Restocking (被动补库存)"
    return "Active Destocking (主动去库存)"


def classify_resonance_regime(res_score: float, k_phase: str, inflation_z: float) -> str:
    """Classify Four-Cycle Resonance Score (-100 to +100) into 5 actionable macro regimes."""
    if not math.isfinite(res_score):
        return "N/A"
    if res_score >= 30.0:
        return "Multi-Cycle Expansion (多周期共振扩张)"
    if res_score <= -30.0:
        return "Multi-Cycle Winter (康波萧条共振底)"
    if math.isfinite(inflation_z) and inflation_z >= 0.65 and res_score < 20.0:
        return "Late Reflation / Stagflation (滞胀与商品高位)"
    if "Recovery" in k_phase or res_score >= 0.0:
        return "Early Wave Recovery (周期筑底复苏)"
    return "Broad Slowdown / Destocking (下行去库期)"


def compute_fft_spectral_profile(series: pd.Series, name: str, target_cycle: str) -> dict[str, Any]:
    """Compute detrended Hann-windowed FFT periodogram and energy share across 4 cycle bands."""
    s = series.dropna().copy()
    n = len(s)
    if n < 120:
        return {
            "indicator": name, "target_cycle": target_cycle, "years": round(n / 12.0, 1),
            "top1_period_y": np.nan, "top2_period_y": np.nan, "top3_period_y": np.nan,
            "kitchin_pct": np.nan, "juglar_pct": np.nan, "kuznets_pct": np.nan, "kondratiev_pct": np.nan,
            "other_pct": np.nan, "spectrum": [],
        }

    vals = s.to_numpy(dtype=np.float64)
    # Remove linear trend & standardize
    t = np.arange(n, dtype=np.float64)
    slope, intercept = np.polyfit(t, vals, 1)
    detrended = vals - (slope * t + intercept)
    detrended = (detrended - detrended.mean()) / (detrended.std() + 1e-12)

    # Zero-pad to 4x length for clean frequency resolution of long Kondratiev periods
    window = np.hanning(n)
    xw = detrended * window
    nfft = max(2048, int(2 ** math.ceil(math.log2(n * 4))))
    spec = np.fft.rfft(xw, n=nfft)
    power = (np.abs(spec) ** 2) / n
    freqs = np.fft.rfftfreq(nfft, d=1.0 / 12.0)  # cycles per year

    # Exclude DC (freq=0) and ultra-high noise (< 1.5y) and ultra-low (> 80y)
    valid = (freqs >= 1.0 / 80.0) & (freqs <= 1.0 / 1.5)
    f_v = freqs[valid]
    p_v = power[valid]
    periods_y = 1.0 / f_v
    total_p = float(p_v.sum()) + 1e-12

    def band_share(lo_y: float, hi_y: float) -> float:
        mask = (periods_y >= lo_y) & (periods_y <= hi_y)
        return 100.0 * float(p_v[mask].sum()) / total_p

    kitchin_pct = band_share(2.0, 4.5)
    juglar_pct = band_share(7.0, 12.0)
    kuznets_pct = band_share(15.0, 22.0)
    kondratiev_pct = band_share(40.0, 65.0)
    other_pct = max(0.0, 100.0 - (kitchin_pct + juglar_pct + kuznets_pct + kondratiev_pct))

    # Find distinct local spectral peaks (separated by at least 20% in period)
    peaks: list[tuple[float, float]] = []
    for i in range(1, len(p_v) - 1):
        if p_v[i] > p_v[i - 1] and p_v[i] > p_v[i + 1]:
            peaks.append((float(p_v[i]), float(periods_y[i])))
    peaks.sort(key=lambda x: x[0], reverse=True)
    chosen_peaks: list[float] = []
    for _, per in peaks:
        if all(abs(per - cp) / max(per, cp) > 0.20 for cp in chosen_peaks):
            chosen_peaks.append(per)
        if len(chosen_peaks) == 3:
            break
    while len(chosen_peaks) < 3:
        chosen_peaks.append(np.nan)

    # Sample spectrum on a clean log-spaced period grid (2y to 65y) for charting
    grid_periods = [2.0, 2.5, 3.0, 3.5, 4.0, 4.5, 5.5, 7.0, 8.5, 10.0, 12.0, 15.0, 18.0, 20.0, 22.0, 28.0, 35.0, 42.0, 50.0, 55.0, 60.0, 65.0]
    spec_grid: list[tuple[float, float]] = []
    for gp in grid_periods:
        idx_near = int(np.argmin(np.abs(periods_y - gp)))
        spec_grid.append((gp, 100.0 * float(p_v[idx_near]) / float(p_v.max() + 1e-12)))

    return {
        "indicator": name,
        "target_cycle": target_cycle,
        "years": round(n / 12.0, 1),
        "top1_period_y": chosen_peaks[0],
        "top2_period_y": chosen_peaks[1],
        "top3_period_y": chosen_peaks[2],
        "kitchin_pct": kitchin_pct,
        "juglar_pct": juglar_pct,
        "kuznets_pct": kuznets_pct,
        "kondratiev_pct": kondratiev_pct,
        "other_pct": other_pct,
        "spectrum": spec_grid,
    }


def detect_wave_turning_points(s: pd.Series, min_sep_months: int) -> list[dict[str, Any]]:
    """Identify alternating major cycle troughs and peaks for historical chronology."""
    clean = s.dropna()
    if len(clean) < min_sep_months:
        return []
    vals = clean.to_numpy(dtype=np.float64)
    dates = clean.index
    half = max(6, min_sep_months // 2)
    pts: list[dict[str, Any]] = []
    for i in range(half, len(vals) - half):
        win = vals[i - half : i + half + 1]
        if vals[i] == np.max(win):
            pts.append({"date": str(dates[i])[:7], "type": "Peak", "val": float(vals[i]), "idx": i})
        elif vals[i] == np.min(win):
            pts.append({"date": str(dates[i])[:7], "type": "Trough", "val": float(vals[i]), "idx": i})

    # Enforce alternating Peak/Trough
    filtered: list[dict[str, Any]] = []
    for pt in pts:
        if not filtered:
            filtered.append(pt)
        elif filtered[-1]["type"] == pt["type"]:
            if (pt["type"] == "Peak" and pt["val"] > filtered[-1]["val"]) or (
                pt["type"] == "Trough" and pt["val"] < filtered[-1]["val"]
            ):
                filtered[-1] = pt
        else:
            filtered.append(pt)
    return filtered


# =============================================================================
# 5. CORE KONDRATIEV FOUR-CYCLE ENGINE
# =============================================================================


def build_cycle_engine(
    fred_df: pd.DataFrame,
    wb_df: pd.DataFrame,
    yf_df: pd.DataFrame,
    prep_df: pd.DataFrame,
    cross_df: pd.DataFrame,
) -> dict[str, Any]:
    """
    Fuse FRED (1913-2026), World Bank (1961-2025/26), Yahoo Finance (1985-2026),
    and Agents 1 & 2 (2006-2026) into the complete 康波涛动周期 quantitative model.
    """
    # Convert Agents 1 & 2 daily dataframes to Month-End (ME)
    p_daily = prep_df.copy()
    p_daily["Date"] = pd.to_datetime(p_daily["Date"], errors="coerce")
    p_daily = p_daily.dropna(subset=["Date"]).set_index("Date").sort_index()
    for c in p_daily.columns:
        p_daily[c] = pd.to_numeric(p_daily[c], errors="coerce")
    prep_m = p_daily.resample("ME").last()

    c_daily = cross_df.copy()
    c_daily["Date"] = pd.to_datetime(c_daily["Date"], errors="coerce")
    c_daily = c_daily.dropna(subset=["Date"]).set_index("Date").sort_index()
    for c in c_daily.columns:
        c_daily[c] = pd.to_numeric(c_daily[c], errors="coerce")
    cross_m = c_daily.resample("ME").last()

    # Build unified Month-End index from 1913-01-31 to latest completed calendar month-end
    all_ends = [fred_df.index.max(), prep_m.index.max()]
    if not yf_df.empty:
        all_ends.append(yf_df.index.max())
    now_utc = pd.Timestamp.now(tz="UTC").tz_localize(None)
    last_completed_me = (now_utc.replace(day=1) - pd.Timedelta(days=1)).normalize()
    max_dt = min(max(d for d in all_ends if pd.notna(d)), last_completed_me)
    master_idx = pd.date_range("1913-01-31", max_dt, freq="ME")

    m = pd.DataFrame(index=master_idx)
    m.index.name = "Date"

    # Join FRED columns (causally forward-fill up to 3 months for release lags like Q3 GDP / Oct CPI)
    for col in fred_df.columns:
        m[col] = fred_df[col].reindex(master_idx).ffill(limit=3)

    # Join Yahoo Finance long-horizon monthly series
    if not yf_df.empty:
        for col in yf_df.columns:
            m[col] = yf_df[col].reindex(master_idx).ffill(limit=2)

    # Splice Agent 2 daily-resampled monthly benchmarks onto Yahoo long series where newer/cleaner
    if "S&P 500" in prep_m.columns:
        sp_a2 = prep_m["S&P 500"].reindex(master_idx)
        m["SP500_Merged"] = sp_a2.combine_first(m.get("SP500_Long", pd.Series(index=master_idx, dtype=float)))
    else:
        m["SP500_Merged"] = m.get("SP500_Long", pd.Series(index=master_idx, dtype=float))

    if "Nasdaq Composite" in prep_m.columns:
        nq_a2 = prep_m["Nasdaq Composite"].reindex(master_idx)
        m["Nasdaq_Merged"] = nq_a2.combine_first(m.get("Nasdaq_Long", pd.Series(index=master_idx, dtype=float)))
    else:
        m["Nasdaq_Merged"] = m.get("Nasdaq_Long", pd.Series(index=master_idx, dtype=float))

    if "Gold (USD/oz)" in prep_m.columns:
        g_a2 = prep_m["Gold (USD/oz)"].reindex(master_idx)
        m["Gold_Merged"] = g_a2.combine_first(m.get("Gold_Long", pd.Series(index=master_idx, dtype=float)))
    else:
        m["Gold_Merged"] = m.get("Gold_Long", pd.Series(index=master_idx, dtype=float))

    if "Copper (USD/lb)" in prep_m.columns:
        m["Copper_A2"] = prep_m["Copper (USD/lb)"].reindex(master_idx)
    if "WTI Crude (USD/bbl)" in prep_m.columns:
        wti_a2 = prep_m["WTI Crude (USD/bbl)"].reindex(master_idx)
        m["WTI_Merged"] = wti_a2.combine_first(m.get("DCOILWTICO", pd.Series(index=master_idx, dtype=float)))
    else:
        m["WTI_Merged"] = m.get("DCOILWTICO", pd.Series(index=master_idx, dtype=float))

    # Key Agent 2 cross-asset & China/Asia macro series
    for col in ("Copper_Gold_Ratio", "SP500_Gold_Ratio", "Nasdaq_SP500_Ratio", "HYG_TLT_Ratio", "US_10Y_2Y_Spread", "US_CN_10Y_Spread"):
        if col in cross_m.columns:
            m[f"A2_{col}"] = cross_m[col].reindex(master_idx)
    for col in ("China 10Y Yield (pct)", "China 5Y LPR (pct)", "USD/CNY", "CSI 300", "Hang Seng", "DXY", "US 10Y Yield (pct)"):
        if col in prep_m.columns:
            m[f"A2_{col}"] = prep_m[col].reindex(master_idx)

    # Expand World Bank annual series onto monthly grid (step-filled strictly causally from year-end)
    if not wb_df.empty:
        for col in wb_df.columns:
            s_ann = pd.Series(
                wb_df[col].to_numpy(dtype=np.float64),
                index=pd.to_datetime([f"{int(y)}-12-31" for y in wb_df.index]),
            )
            m[col] = s_ann.reindex(master_idx).ffill(limit=18)

    # -------------------------------------------------------------------------
    # Derived Macro Transformations (YoY %, Ratios, Real Levels)
    # -------------------------------------------------------------------------
    def yoy(s: pd.Series) -> pd.Series:
        return 100.0 * (s / s.shift(12) - 1.0)

    m["PPI_YoY"] = yoy(m["PPIACO"])
    m["CPI_YoY"] = yoy(m["CPIAUCSL"])
    m["INDPRO_YoY"] = yoy(m["INDPRO"])
    m["HOUST_YoY"] = yoy(m["HOUST"])
    m["M2_YoY"] = yoy(m["M2SL"])
    m["BUSINV_YoY"] = yoy(m["BUSINV"])
    m["AMTMNO_YoY"] = yoy(m["AMTMNO"])
    m["Productivity_YoY"] = yoy(m["OPHNFB"])
    m["CS_HomePrice_YoY"] = yoy(m["CSUSHPISA"])
    m["MSPUS_HomePrice_YoY"] = yoy(m["MSPUS"])
    m["HomePrice_YoY"] = m["CS_HomePrice_YoY"].combine_first(m["MSPUS_HomePrice_YoY"])
    m["IMF_Comm_YoY"] = yoy(m["PALLFNFINDEXM"])
    m["IMF_Copper_YoY"] = yoy(m["PCOPPUSDM"])

    # Real rates & ratios
    m["Real_10Y_Proxy"] = m["GS10"] - m["CPI_YoY"]
    m["Real_10Y_Best"] = m["REAINTRATREARAT10Y"].combine_first(m["Real_10Y_Proxy"])
    m["Yield_Curve_10Y_FF"] = m["GS10"] - m["FEDFUNDS"]
    m["Yield_Curve_Best"] = m["T10Y2Y"].combine_first(m["Yield_Curve_10Y_FF"])

    # CapEx & Residential Investment share of GDP (%)
    m["CapEx_Pct_GDP"] = 100.0 * m["PNFI"] / m["GDP"]
    m["ResInv_Pct_GDP"] = 100.0 * m["PRFI"] / m["GDP"]

    # Commodity Super-Cycle & 6th Kondratiev Tech/AI Ratios
    # Real Commodity Price Index = 100 * (PPIACO / CPIAUCSL) normalized to 2000-01 = 100
    raw_real_comm = m["PPIACO"] / m["CPIAUCSL"]
    base_2000 = raw_real_comm.loc["2000-01-31"] if "2000-01-31" in raw_real_comm.index and pd.notna(raw_real_comm.loc["2000-01-31"]) else raw_real_comm.dropna().iloc[-1]
    m["Real_Commodity_Index"] = 100.0 * raw_real_comm / float(base_2000)

    # Gold / S&P 500 Ratio (Kondratiev Hard Asset vs Financial Asset Pendulum)
    m["Gold_SP500_Ratio"] = m["Gold_Merged"] / m["SP500_Merged"]
    # Real Gold (USD/oz deflated by CPI, indexed to 2000=100)
    raw_real_gold = m["Gold_Merged"] / m["CPIAUCSL"]
    g_base = raw_real_gold.dropna().iloc[0] if len(raw_real_gold.dropna()) else 1.0
    m["Real_Gold_Index"] = 100.0 * raw_real_gold / float(g_base)

    # Copper / Gold (scaled x1000) — splice Agent 2 exact ratio + IMF Copper/Gold proxy
    imf_cg = (m["PCOPPUSDM"] / 2204.62) / m["Gold_Merged"]
    m["Copper_Gold_Merged"] = m.get("A2_Copper_Gold_Ratio", pd.Series(index=master_idx, dtype=float)).combine_first(imf_cg) * 1000.0

    # Tech Innovation Wave Ratios (6th Kondratiev AI/Compute Leaders)
    m["SOX_SP500_Ratio"] = m.get("SOX_Semis", pd.Series(index=master_idx, dtype=float)) / m["SP500_Merged"]
    m["Nasdaq_SP500_Merged"] = m["Nasdaq_Merged"] / m["SP500_Merged"]
    m["REIT_SP500_Ratio"] = m.get("VNQ_REIT", pd.Series(index=master_idx, dtype=float)) / m["SP500_Merged"]

    # -------------------------------------------------------------------------
    # A. 100-YEAR KONDRATIEV SUPER-WAVE (1914-2026, PPIACO & INDPRO)
    # -------------------------------------------------------------------------
    # Smooth PPI YoY & INDPRO YoY with 36m centered/causal transforms + exact CF bandpass (40-65y)
    m["PPI_YoY_Clipped"] = m["PPI_YoY"].clip(-25.0, 35.0)
    m["INDPRO_YoY_Clipped"] = m["INDPRO_YoY"].clip(-25.0, 35.0)
    m["CF_Kondratiev_PPI_100Y"] = cf_bandpass_filter(m["PPI_YoY_Clipped"].to_numpy(), low=480, high=780, drift=True)
    m["CF_Kondratiev_INDPRO_100Y"] = cf_bandpass_filter(m["INDPRO_YoY_Clipped"].to_numpy(), low=480, high=780, drift=True)

    # Standardize each 100Y Kondratiev component over its full century span
    def std_full(s: pd.Series) -> pd.Series:
        mu = s.mean(skipna=True)
        sd = s.std(skipna=True)
        return (s - mu) / (sd if pd.notna(sd) and sd > 1e-12 else 1.0)

    # -------------------------------------------------------------------------
    # B. FOUR-CYCLE COMPOSITE INPUTS & EXACT CHRISTIANO-FITZGERALD BANDPASS (1954-2026)
    # -------------------------------------------------------------------------
    # 1. Kondratiev Composite Raw Signal (Price, Commodity & Rate Super-Cycle, 1954-2026):
    #    Equal-weight blend of standardized PPI_YoY, CPI_YoY, GS10, and Real_Commodity_Index
    k_inputs = pd.DataFrame({
        "ppi": std_full(m["PPI_YoY"].loc["1954-01-31":].clip(-20, 30)),
        "cpi": std_full(m["CPI_YoY"].loc["1954-01-31":].clip(-5, 20)),
        "gs10": std_full(m["GS10"].loc["1954-01-31":]),
        "rcomm": std_full(m["Real_Commodity_Index"].loc["1954-01-31":]),
    }).reindex(master_idx)
    m["Kondratiev_Raw_Composite"] = k_inputs.mean(axis=1)
    # Extend pre-1954 using PPI_YoY_Clipped standardized
    pre54_k = std_full(m["PPI_YoY_Clipped"])
    m["Kondratiev_Raw_Full"] = m["Kondratiev_Raw_Composite"].combine_first(pre54_k)
    m["CF_Kondratiev"] = std_full(pd.Series(
        cf_bandpass_filter(m["Kondratiev_Raw_Full"].to_numpy(), low=480, high=780, drift=True),
        index=master_idx,
    ))

    # 2. Kuznets Real Estate Cycle (~18-20y, 180-264m, 1954-2026):
    #    Blend of ResInv_Pct_GDP, HOUST_YoY, HomePrice_YoY, and inverted MORTGAGE30US
    kuz_inputs = pd.DataFrame({
        "res_gdp": std_full(m["ResInv_Pct_GDP"].loc["1954-01-31":]),
        "houst": std_full(m["HOUST_YoY"].loc["1959-01-31":].clip(-50, 70)),
        "homepx": std_full(m["HomePrice_YoY"].loc["1964-01-31":].clip(-25, 30)),
        "neg_mort": -std_full(m["MORTGAGE30US"].loc["1971-04-30":]),
    }).reindex(master_idx)
    m["Kuznets_Raw_Composite"] = kuz_inputs.mean(axis=1)
    m["CF_Kuznets"] = std_full(pd.Series(
        cf_bandpass_filter(m["Kuznets_Raw_Composite"].to_numpy(), low=180, high=264, drift=True),
        index=master_idx,
    ))

    # 3. Juglar CapEx & Capacity Cycle (~9-10y, 84-144m, 1954-2026):
    #    Blend of CapEx_Pct_GDP, TCU (Capacity Utilization), INDPRO_YoY, inverted UNRATE, inverted BAA10Y
    jug_inputs = pd.DataFrame({
        "capex": std_full(m["CapEx_Pct_GDP"].loc["1954-01-31":]),
        "tcu": std_full(m["TCU"].loc["1967-01-31":]),
        "indpro": std_full(m["INDPRO_YoY"].loc["1954-01-31":].clip(-20, 25)),
        "neg_unemp": -std_full(m["UNRATE"].loc["1954-01-31":]),
        "neg_baa": -std_full(m["BAA10Y"].loc["1986-01-31":]),
    }).reindex(master_idx)
    m["Juglar_Raw_Composite"] = jug_inputs.mean(axis=1)
    m["CF_Juglar"] = std_full(pd.Series(
        cf_bandpass_filter(m["Juglar_Raw_Composite"].to_numpy(), low=84, high=144, drift=True),
        index=master_idx,
    ))

    # 4. Kitchin Inventory Cycle (~3.3-4y, 30-54m, 1954-2026):
    #    Demand/Production + Inventory momentum composite
    kit_inputs = pd.DataFrame({
        "indpro": std_full(m["INDPRO_YoY"].loc["1954-01-31":].clip(-20, 25)),
        "cfnai": std_full(m["CFNAI"].loc["1967-03-31":].clip(-5, 5)),
        "businv": std_full(m["BUSINV_YoY"].loc["1993-01-31":].clip(-15, 25)),
        "orders": std_full(m["AMTMNO_YoY"].loc["1993-02-28":].clip(-25, 35)),
        "neg_is": -std_full(m["ISRATIO"].loc["1992-01-31":].diff(12)),
        "copper": std_full(yoy(m["Copper_Gold_Merged"]).clip(-60, 80)),
    }).reindex(master_idx)
    m["Kitchin_Raw_Composite"] = kit_inputs.mean(axis=1)
    m = m.copy()  # De-fragment DataFrame before adding causal indicators
    m["CF_Kitchin"] = std_full(pd.Series(
        cf_bandpass_filter(m["Kitchin_Raw_Composite"].to_numpy(), low=30, high=54, drift=True),
        index=master_idx,
    ))

    # -------------------------------------------------------------------------
    # C. STRICTLY CAUSAL REAL-TIME CYCLE PHASE ENGINE (ZERO LOOKAHEAD!)
    # -------------------------------------------------------------------------
    # Each cycle uses strictly one-sided trailing EMA bandpass + trailing Z-score (past-only!)
    # Kondratiev causal: 60m EMA vs 360m EMA (captures ~30-60y long-wave position causally)
    k_c_raw = causal_band_signal(m["Kondratiev_Raw_Full"], fast_span=48, slow_span=300)
    m["Causal_Kondratiev_Level"] = causal_zscore(k_c_raw, window=480, min_periods=120)
    m["Causal_Kondratiev_Mom"] = m["Causal_Kondratiev_Level"] - m["Causal_Kondratiev_Level"].shift(18)

    # Kuznets causal: 24m EMA vs 144m EMA (~15-20y real estate wave causally)
    kuz_c_raw = causal_band_signal(m["Kuznets_Raw_Composite"], fast_span=24, slow_span=144)
    m["Causal_Kuznets_Level"] = causal_zscore(kuz_c_raw, window=240, min_periods=60)
    m["Causal_Kuznets_Mom"] = m["Causal_Kuznets_Level"] - m["Causal_Kuznets_Level"].shift(12)

    # Juglar causal: 12m EMA vs 72m EMA (~8-10y CapEx wave causally)
    jug_c_raw = causal_band_signal(m["Juglar_Raw_Composite"], fast_span=12, slow_span=72)
    m["Causal_Juglar_Level"] = causal_zscore(jug_c_raw, window=144, min_periods=48)
    m["Causal_Juglar_Mom"] = m["Causal_Juglar_Level"] - m["Causal_Juglar_Level"].shift(9)

    # Kitchin causal: 5m EMA vs 27m EMA (~3.5y inventory wave causally)
    kit_c_raw = causal_band_signal(m["Kitchin_Raw_Composite"], fast_span=5, slow_span=27)
    m["Causal_Kitchin_Level"] = causal_zscore(kit_c_raw, window=72, min_periods=24)
    m["Causal_Kitchin_Mom"] = m["Causal_Kitchin_Level"] - m["Causal_Kitchin_Level"].shift(4)

    # Kitchin 4-Quadrant Inventory Clock (Demand vs Inventory, strictly causal!)
    demand_blend = pd.DataFrame({
        "indpro": causal_zscore(m["INDPRO_YoY"].clip(-20, 25), window=120, min_periods=24),
        "ppi": causal_zscore(m["PPI_YoY"].clip(-20, 30), window=120, min_periods=24),
        "cfnai": causal_zscore(m["CFNAI"].clip(-5, 5), window=120, min_periods=24),
        "orders": causal_zscore(m["AMTMNO_YoY"].clip(-25, 35), window=120, min_periods=24),
    }).mean(axis=1)
    inv_blend = pd.DataFrame({
        "businv": causal_zscore(m["BUSINV_YoY"].clip(-15, 25), window=120, min_periods=24),
        "isratio": causal_zscore(m["ISRATIO"].diff(12), window=120, min_periods=24),
    }).mean(axis=1)
    # Pre-1993 fallback for inventory proxy: lagged INDPRO_YoY (6m lag mirrors inventory accumulation)
    inv_fallback = causal_zscore(m["INDPRO_YoY"].shift(6).clip(-20, 25), window=120, min_periods=24)
    m["Kitchin_Demand_Z"] = demand_blend.ewm(span=4, adjust=False).mean()
    m["Kitchin_Inventory_Z"] = inv_blend.combine_first(inv_fallback).ewm(span=4, adjust=False).mean()
    m["Kitchin_Demand_Mom"] = m["Kitchin_Demand_Z"] - m["Kitchin_Demand_Z"].shift(4)
    m["Kitchin_Inventory_Mom"] = m["Kitchin_Inventory_Z"] - m["Kitchin_Inventory_Z"].shift(4)

    # Inflation & Growth causal Z-scores (for Macro Quadrant & Stagflation detection)
    m["Causal_Inflation_Z"] = causal_zscore(m["CPI_YoY"].clip(-5, 20), window=120, min_periods=24)
    m["Causal_Growth_Z"] = causal_zscore(m["INDPRO_YoY"].clip(-20, 25), window=120, min_periods=24)

    # Four-Cycle Phase Strings & Resonance Score (-100 to +100)
    m["Phase_Kondratiev"] = [
        classify_four_phase(lv, mo)
        for lv, mo in zip(m["Causal_Kondratiev_Level"], m["Causal_Kondratiev_Mom"])
    ]
    m["Phase_Kuznets"] = [
        classify_four_phase(lv, mo)
        for lv, mo in zip(m["Causal_Kuznets_Level"], m["Causal_Kuznets_Mom"])
    ]
    m["Phase_Juglar"] = [
        classify_four_phase(lv, mo)
        for lv, mo in zip(m["Causal_Juglar_Level"], m["Causal_Juglar_Mom"])
    ]
    m["Phase_Kitchin"] = [
        classify_four_phase(lv, mo)
        for lv, mo in zip(m["Causal_Kitchin_Level"], m["Causal_Kitchin_Mom"])
    ]
    m["Kitchin_Inventory_Quadrant"] = [
        classify_kitchin_quadrant(dm, im)
        for dm, im in zip(m["Kitchin_Demand_Mom"], m["Kitchin_Inventory_Mom"])
    ]

    # Directional cycle score combines Level (55%) + Momentum direction (45%) so Recovery gets constructive lift
    def dir_score(lv: pd.Series, mo: pd.Series) -> pd.Series:
        return (0.55 * lv.clip(-2.5, 2.5) + 0.45 * (mo * 1.5).clip(-2.5, 2.5)) / 1.5

    s_kon = dir_score(m["Causal_Kondratiev_Level"], m["Causal_Kondratiev_Mom"])
    s_kuz = dir_score(m["Causal_Kuznets_Level"], m["Causal_Kuznets_Mom"])
    s_jug = dir_score(m["Causal_Juglar_Level"], m["Causal_Juglar_Mom"])
    s_kit = dir_score(m["Causal_Kitchin_Level"], m["Causal_Kitchin_Mom"])

    # Weighted Zhou Jintao Resonance (Kondratiev 40%, Kuznets 25%, Juglar 20%, Kitchin 15%)
    w_num = (
        0.40 * s_kon.fillna(0.0)
        + 0.25 * s_kuz.fillna(0.0)
        + 0.20 * s_jug.fillna(0.0)
        + 0.15 * s_kit.fillna(0.0)
    )
    w_den = (
        0.40 * s_kon.notna().astype(float)
        + 0.25 * s_kuz.notna().astype(float)
        + 0.20 * s_jug.notna().astype(float)
        + 0.15 * s_kit.notna().astype(float)
    ).replace(0.0, np.nan)
    raw_res = w_num / w_den
    m["Four_Cycle_Resonance"] = 100.0 * np.tanh(raw_res * 0.85)

    m["Resonance_Regime"] = [
        classify_resonance_regime(rs, kp, iz)
        for rs, kp, iz in zip(m["Four_Cycle_Resonance"], m["Phase_Kondratiev"], m["Causal_Inflation_Z"])
    ]

    # -------------------------------------------------------------------------
    # D. EMPIRICAL SPECTRAL VALIDATION (FFT PERIODOGRAM)
    # -------------------------------------------------------------------------
    spectral_targets = [
        (m["PPI_YoY_Clipped"], "US PPI All Commodities YoY (1914-2026)", "Kondratiev (~55y) + Kitchin"),
        (m["INDPRO_YoY_Clipped"], "US Industrial Production YoY (1920-2026)", "Juglar (~10y) + Kitchin (~3.5y)"),
        (m["CPI_YoY"].clip(-5, 20), "US CPI Inflation YoY (1948-2026)", "Kondratiev (~55y)"),
        (m["GS10"], "US 10Y Treasury Yield (1953-2026)", "Kondratiev Rate Wave (~55y)"),
        (m["ResInv_Pct_GDP"], "US Residential Investment % GDP (1947-2026)", "Kuznets Real Estate (~18-20y)"),
        (m["HOUST_YoY"].clip(-50, 70), "US Housing Starts YoY (1960-2026)", "Kuznets + Juglar"),
        (m["TCU"], "US Capacity Utilization (1967-2026)", "Juglar CapEx (~9-10y)"),
        (m["BUSINV_YoY"].clip(-15, 25), "US Business Inventories YoY (1993-2026)", "Kitchin Inventory (~3.5y)"),
    ]
    spectral_profiles = [compute_fft_spectral_profile(s, nm, tc) for s, nm, tc in spectral_targets]

    # Turning point chronologies for the 4 bandpass waves
    turning_points = {
        "Kondratiev": detect_wave_turning_points(m["CF_Kondratiev"].loc["1914-01-31":], min_sep_months=180),
        "Kuznets": detect_wave_turning_points(m["CF_Kuznets"].loc["1954-01-31":], min_sep_months=72),
        "Juglar": detect_wave_turning_points(m["CF_Juglar"].loc["1954-01-31":], min_sep_months=36),
        "Kitchin": detect_wave_turning_points(m["CF_Kitchin"].loc["1990-01-31":], min_sep_months=14),
    }

    # -------------------------------------------------------------------------
    # E. CROSS-ASSET ROTATION BACKTEST (AGENTS 1 & 2, 2007-2026, STRICTLY CAUSAL)
    # -------------------------------------------------------------------------
    # IMPORTANT: Align regime at month-end t with forward 1-month return over (t, t+1] -> ZERO lookahead!
    a2_idx = prep_m.index.intersection(m.index)
    a2_aligned = prep_m.loc[a2_idx].copy()
    reg_aligned = m.loc[a2_idx, ["Resonance_Regime", "Kitchin_Inventory_Quadrant", "Four_Cycle_Resonance", "Causal_Inflation_Z", "Causal_Growth_Z"]].copy()

    # Macro 4-Quadrant (Growth vs Inflation)
    def macro_quad(g: float, inf: float) -> str:
        if not (math.isfinite(g) and math.isfinite(inf)):
            return "N/A"
        if g >= 0 and inf < 0.0:
            return "Disinflationary Boom (复苏繁荣)"
        if g >= 0 and inf >= 0.0:
            return "Reflation / Overheat (再通胀过热)"
        if g < 0 and inf >= 0.0:
            return "Stagflation (类滞胀)"
        return "Deflationary Bust (通缩衰退)"

    reg_aligned["Macro_Quad"] = [
        macro_quad(g, inf) for g, inf in zip(reg_aligned["Causal_Growth_Z"], reg_aligned["Causal_Inflation_Z"])
    ]

    # Forward 1-month return (t -> t+1) attributed strictly to regime observed at t
    fwd_rets: dict[str, pd.Series] = {}
    for col, label, aclass, is_rate in BACKTEST_ASSETS:
        if col not in a2_aligned.columns:
            continue
        s = a2_aligned[col]
        if is_rate:
            # Forward monthly change in bps (next month minus current month)
            fwd_rets[label] = (s.shift(-1) - s) * 100.0
        else:
            # Forward simple monthly return (guard negative WTI)
            s_pos = s.where(s > 0.0)
            fwd_rets[label] = s_pos.shift(-1) / s_pos - 1.0

    def summarize_regime_backtest(regime_series: pd.Series, group_name: str) -> list[dict[str, Any]]:
        rows: list[dict[str, Any]] = []
        valid_regimes = [r for r in regime_series.dropna().unique().tolist() if r != "N/A"]
        for reg in sorted(valid_regimes):
            mask = regime_series == reg
            n_months = int(mask.sum())
            if n_months < 4:
                continue
            for col, label, aclass, is_rate in BACKTEST_ASSETS:
                if label not in fwd_rets:
                    continue
                r_sub = fwd_rets[label][mask].dropna()
                if len(r_sub) < 4:
                    continue
                if is_rate:
                    ann_ret = float(r_sub.mean() * 12.0)  # bps/yr
                    ann_vol = float(r_sub.std(ddof=1) * math.sqrt(12.0))
                    sharpe = ann_ret / ann_vol if ann_vol > 1e-9 else 0.0
                    win_rate = 100.0 * float((r_sub > 0).mean())
                else:
                    ann_ret = float(((1.0 + r_sub.mean()) ** 12 - 1.0) * 100.0)
                    ann_vol = float(r_sub.std(ddof=1) * math.sqrt(12.0) * 100.0)
                    sharpe = (float(r_sub.mean()) * 12.0) / (float(r_sub.std(ddof=1)) * math.sqrt(12.0) + 1e-12)
                    win_rate = 100.0 * float((r_sub > 0).mean())
                rows.append({
                    "group": group_name,
                    "regime": reg,
                    "months": int(len(r_sub)),
                    "asset": label,
                    "asset_class": aclass,
                    "is_rate": is_rate,
                    "ann_ret_pct": ann_ret,
                    "ann_vol_pct": ann_vol,
                    "sharpe": sharpe,
                    "win_rate_pct": win_rate,
                })
        return rows

    bt_resonance = summarize_regime_backtest(reg_aligned["Resonance_Regime"], "Four-Cycle Resonance")
    bt_kitchin = summarize_regime_backtest(reg_aligned["Kitchin_Inventory_Quadrant"], "Kitchin Inventory")
    bt_macro = summarize_regime_backtest(reg_aligned["Macro_Quad"], "Inflation-Growth Quadrant")

    # Compute current-regime tactical playbook (ranking non-rate assets by composite Sharpe + Return in latest regimes)
    latest_dt = m.loc[m["Four_Cycle_Resonance"].notna()].index[-1]
    latest_row = m.loc[latest_dt]
    latest_res_regime = str(latest_row["Resonance_Regime"])
    latest_kit_quad = str(latest_row["Kitchin_Inventory_Quadrant"])
    latest_macro_quad = str(reg_aligned["Macro_Quad"].dropna().iloc[-1])

    # Build blended allocation score per asset across the 3 active regimes
    res_map = {r["asset"]: r for r in bt_resonance if r["regime"] == latest_res_regime and not r["is_rate"]}
    kit_map = {r["asset"]: r for r in bt_kitchin if r["regime"] == latest_kit_quad and not r["is_rate"]}
    mac_map = {r["asset"]: r for r in bt_macro if r["regime"] == latest_macro_quad and not r["is_rate"]}

    allocation_rows: list[dict[str, Any]] = []
    for _, label, aclass, is_rate in BACKTEST_ASSETS:
        if is_rate:
            continue
        r1, r2, r3 = res_map.get(label), kit_map.get(label), mac_map.get(label)
        sharpes = [x["sharpe"] for x in (r1, r2, r3) if x is not None]
        rets = [x["ann_ret_pct"] for x in (r1, r2, r3) if x is not None]
        vols = [x["ann_vol_pct"] for x in (r1, r2, r3) if x is not None]
        wins = [x["win_rate_pct"] for x in (r1, r2, r3) if x is not None]
        if not sharpes:
            continue
        blended_sharpe = float(np.mean(sharpes))
        blended_ret = float(np.mean(rets))
        blended_vol = float(np.mean(vols))
        blended_win = float(np.mean(wins))
        if blended_sharpe >= 0.65:
            stance = "Overweight (超配)"
        elif blended_sharpe >= 0.20:
            stance = "Constructive (标配偏多)"
        elif blended_sharpe >= -0.10:
            stance = "Neutral (中性)"
        else:
            stance = "Underweight (低配)"
        allocation_rows.append({
            "asset": label,
            "asset_class": aclass,
            "res_ret": r1["ann_ret_pct"] if r1 else np.nan,
            "res_sharpe": r1["sharpe"] if r1 else np.nan,
            "kit_ret": r2["ann_ret_pct"] if r2 else np.nan,
            "kit_sharpe": r2["sharpe"] if r2 else np.nan,
            "mac_ret": r3["ann_ret_pct"] if r3 else np.nan,
            "blended_ret": blended_ret,
            "blended_vol": blended_vol,
            "blended_sharpe": blended_sharpe,
            "blended_win": blended_win,
            "stance": stance,
        })
    allocation_rows.sort(key=lambda x: x["blended_sharpe"], reverse=True)

    # Count consecutive months in each cycle's current phase
    def months_in_current_phase(phase_col: str) -> int:
        s = m.loc[:latest_dt, phase_col].dropna()
        if s.empty:
            return 0
        cur = s.iloc[-1]
        cnt = 0
        for v in reversed(s.tolist()):
            if v == cur:
                cnt += 1
            else:
                break
        return cnt

    cycle_summary = [
        {
            "key": "kondratiev",
            "name": "Kondratiev Wave (康波周期)",
            "short_name": "Kondratiev (55y)",
            "cn_name": "康波周期",
            "wavelength": "50–60 Years (avg ~55y)",
            "weight_pct": 40,
            "cf_val": float(latest_row["CF_Kondratiev"]) if pd.notna(latest_row["CF_Kondratiev"]) else np.nan,
            "causal_level": float(latest_row["Causal_Kondratiev_Level"]),
            "causal_mom": float(latest_row["Causal_Kondratiev_Mom"]),
            "phase": str(latest_row["Phase_Kondratiev"]),
            "months_in_phase": months_in_current_phase("Phase_Kondratiev"),
            "drivers": "US PPI/CPI Secular Trend, 10Y Yield Super-Cycle, Real Commodities, AI/Productivity Wave",
        },
        {
            "key": "kuznets",
            "name": "Kuznets Real Estate Cycle (库兹涅茨周期)",
            "short_name": "Kuznets (20y)",
            "cn_name": "房地产周期",
            "wavelength": "18–20 Years (avg ~18.6y)",
            "weight_pct": 25,
            "cf_val": float(latest_row["CF_Kuznets"]) if pd.notna(latest_row["CF_Kuznets"]) else np.nan,
            "causal_level": float(latest_row["Causal_Kuznets_Level"]),
            "causal_mom": float(latest_row["Causal_Kuznets_Mom"]),
            "phase": str(latest_row["Phase_Kuznets"]),
            "months_in_phase": months_in_current_phase("Phase_Kuznets"),
            "drivers": "Residential Inv % GDP, Housing Starts YoY, Case-Shiller Home Prices, 30Y Mortgage Rate",
        },
        {
            "key": "juglar",
            "name": "Juglar CapEx Cycle (朱格拉周期)",
            "short_name": "Juglar (10y)",
            "cn_name": "产能周期",
            "wavelength": "8–11 Years (avg ~9.5y)",
            "weight_pct": 20,
            "cf_val": float(latest_row["CF_Juglar"]) if pd.notna(latest_row["CF_Juglar"]) else np.nan,
            "causal_level": float(latest_row["Causal_Juglar_Level"]),
            "causal_mom": float(latest_row["Causal_Juglar_Mom"]),
            "phase": str(latest_row["Phase_Juglar"]),
            "months_in_phase": months_in_current_phase("Phase_Juglar"),
            "drivers": "Nonres CapEx % GDP, Capacity Utilization (TCU), Industrial Prod, Unemployment, BAA Spread",
        },
        {
            "key": "kitchin",
            "name": "Kitchin Inventory Cycle (基钦周期)",
            "short_name": "Kitchin (3.5y)",
            "cn_name": "库存周期",
            "wavelength": "3–4 Years (avg ~40m)",
            "weight_pct": 15,
            "cf_val": float(latest_row["CF_Kitchin"]) if pd.notna(latest_row["CF_Kitchin"]) else np.nan,
            "causal_level": float(latest_row["Causal_Kitchin_Level"]),
            "causal_mom": float(latest_row["Causal_Kitchin_Mom"]),
            "phase": str(latest_row["Phase_Kitchin"]),
            "months_in_phase": months_in_current_phase("Phase_Kitchin"),
            "drivers": "Business Inventories YoY, Inv/Sales Ratio, Mfg New Orders, CFNAI, Copper/Gold Ratio",
        },
    ]

    # 6th Kondratiev Leading Transition Scorecard (latest values + historical percentile since 1995)
    def pct_rank(series: pd.Series, since: str = "1995-01-31") -> float:
        sub = series.loc[since:].dropna()
        if len(sub) < 12:
            return np.nan
        cur = float(sub.iloc[-1])
        return 100.0 * float((sub <= cur).mean())

    def latest_val(series: pd.Series) -> float:
        sub = series.dropna()
        return float(sub.iloc[-1]) if len(sub) else np.nan

    sixth_wave_scorecard = [
        {
            "indicator": "PHLX Semis / S&P 500 (SOX/SPX)",
            "role": "6th Wave AI & Compute Leadership",
            "latest": latest_val(m["SOX_SP500_Ratio"]),
            "pct_rank": pct_rank(m["SOX_SP500_Ratio"], "1995-01-31"),
            "signal": "Secular Tech Wave Expansion" if (pct_rank(m["SOX_SP500_Ratio"]) or 0) > 75 else "Consolidating",
        },
        {
            "indicator": "Nasdaq / S&P 500 Ratio",
            "role": "Innovation vs Old-Economy Premium",
            "latest": latest_val(m["Nasdaq_SP500_Merged"]),
            "pct_rank": pct_rank(m["Nasdaq_SP500_Merged"], "1985-01-31"),
            "signal": "High Innovation Concentration" if (pct_rank(m["Nasdaq_SP500_Merged"]) or 0) > 75 else "Balanced",
        },
        {
            "indicator": "US Nonres CapEx % GDP (PNFI/GDP)",
            "role": "AI Infrastructure & Juglar CapEx Wave",
            "latest": latest_val(m["CapEx_Pct_GDP"]),
            "pct_rank": pct_rank(m["CapEx_Pct_GDP"], "1960-01-31"),
            "signal": "CapEx Upcycle Active" if (pct_rank(m["CapEx_Pct_GDP"]) or 0) > 65 else "Subdued CapEx",
        },
        {
            "indicator": "US Labor Productivity YoY (%)",
            "role": "Kondratiev General-Purpose Tech Payoff",
            "latest": latest_val(m["Productivity_YoY"]),
            "pct_rank": pct_rank(m["Productivity_YoY"], "1960-01-31"),
            "signal": "Productivity Inflection Up" if (latest_val(m["Productivity_YoY"]) or 0) >= 2.0 else "Moderate Trend",
        },
        {
            "indicator": "Real Commodity Index (PPI/CPI, 2000=100)",
            "role": "Commodity Super-Cycle / Supply Floor",
            "latest": latest_val(m["Real_Commodity_Index"]),
            "pct_rank": pct_rank(m["Real_Commodity_Index"], "1960-01-31"),
            "signal": "Elevated Real Hard Assets" if (pct_rank(m["Real_Commodity_Index"], "1960-01-31") or 0) > 60 else "Secular Base Building",
        },
        {
            "indicator": "Gold / S&P 500 Ratio",
            "role": "Kondratiev Winter Hedge vs Equity Boom",
            "latest": latest_val(m["Gold_SP500_Ratio"]),
            "pct_rank": pct_rank(m["Gold_SP500_Ratio"], "2000-01-31"),
            "signal": "Hard-Asset Re-Rating" if (pct_rank(m["Gold_SP500_Ratio"], "2000-01-31") or 0) > 60 else "Equities Dominant",
        },
        {
            "indicator": "Copper / Gold Ratio (x1000)",
            "role": "Industrial Demand vs Monetary Hedge",
            "latest": latest_val(m["Copper_Gold_Merged"]),
            "pct_rank": pct_rank(m["Copper_Gold_Merged"], "2000-01-31"),
            "signal": "Defensive / Monetary Hedge Bid" if (pct_rank(m["Copper_Gold_Merged"], "2000-01-31") or 50) < 35 else "Cyclical Growth Bid",
        },
        {
            "indicator": "US 10Y Real Interest Rate (%)",
            "role": "Kondratiev Cost of Capital Regime",
            "latest": latest_val(m["Real_10Y_Best"]),
            "pct_rank": pct_rank(m["Real_10Y_Best"], "1982-01-31"),
            "signal": "Positive Real Rate Regime" if (latest_val(m["Real_10Y_Best"]) or 0) > 1.2 else "Accommodative Real Rates",
        },
        {
            "indicator": "US-China 10Y Yield Spread (%)",
            "role": "G2 Cycle Divergence (Agent 2)",
            "latest": latest_val(m.get("A2_US_CN_10Y_Spread", pd.Series(dtype=float))),
            "pct_rank": pct_rank(m.get("A2_US_CN_10Y_Spread", pd.Series(dtype=float)), "2007-01-31"),
            "signal": "Wide US-CN Policy Divergence" if (latest_val(m.get("A2_US_CN_10Y_Spread", pd.Series(dtype=float))) or 0) > 1.5 else "Converging G2 Cycles",
        },
        {
            "indicator": "US Residential Inv % GDP (PRFI/GDP)",
            "role": "Kuznets Real Estate Cycle Gauge",
            "latest": latest_val(m["ResInv_Pct_GDP"]),
            "pct_rank": pct_rank(m["ResInv_Pct_GDP"], "1960-01-31"),
            "signal": "Below-Trend Housing Supply" if (pct_rank(m["ResInv_Pct_GDP"], "1960-01-31") or 50) < 40 else "Healthy Construction",
        },
    ]

    return {
        "master": m,
        "latest_date": str(latest_dt)[:10],
        "latest_row": latest_row,
        "latest_res_regime": latest_res_regime,
        "latest_kit_quad": latest_kit_quad,
        "latest_macro_quad": latest_macro_quad,
        "cycle_summary": cycle_summary,
        "spectral_profiles": spectral_profiles,
        "turning_points": turning_points,
        "bt_resonance": bt_resonance,
        "bt_kitchin": bt_kitchin,
        "bt_macro": bt_macro,
        "allocation_rows": allocation_rows,
        "sixth_wave_scorecard": sixth_wave_scorecard,
        "wb_df": wb_df,
    }


# =============================================================================
# 6. SHEET BUILDERS (9 INSTITUTIONAL TABS + HEATMAPS + 10 NATIVE CHARTS)
# =============================================================================


def build_executive_summary(
    source_id: str,
    dest_id: str,
    eng: dict[str, Any],
    ext_catalog: list[dict[str, Any]],
) -> list[list[Any]]:
    lr = eng["latest_row"]
    res_score = float(lr["Four_Cycle_Resonance"])
    top_ow = [r["asset"] for r in eng["allocation_rows"][:5]]
    top_uw = [r["asset"] for r in eng["allocation_rows"][-4:]]

    rows: list[list[Any]] = [
        ["AGENT 5: KONDRATIEV & FOUR-CYCLE NESTED MACRO ANALYSIS (康波涛动周期量化引擎)", "", "", "", "", "", ""],
        ["Run_Timestamp_UTC", datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC"), "Latest_Data_Month", eng["latest_date"], "Framework", "Zhou Jintao 4-Cycle Nesting (周金涛涛动周期论)", ""],
        ["Agent2_Source_Sheet", source_id or "Local data/processed/", "Agent5_Dest_Sheet", dest_id, "External_Series_Added", f"{len(ext_catalog)} (FRED + World Bank + Yahoo)", ""],
        [],
        ["1. EXECUTIVE CYCLE POSITIONING SNAPSHOT (当前四周期共振坐标)", "", "", "", "", "", ""],
        ["Metric", "Current_Value", "Phase_or_Regime", "Signal_Interpretation", "Zhou_Jintao_Coordinate", "", ""],
        [
            "Four-Cycle Resonance Score (-100..+100)",
            fmt_num(res_score, 1),
            eng["latest_res_regime"],
            "Weighted composite: Kondratiev 40% + Kuznets 25% + Juglar 20% + Kitchin 15%",
            "5th Kondratiev Depression -> 6th Kondratiev (AI/Energy) Recovery Transition (2025-2030)",
            "", "",
        ],
        [
            "Kitchin Inventory Quadrant (库存周期四象限)",
            f"DemandMom {fmt_num(lr['Kitchin_Demand_Mom'], 2)} | InvMom {fmt_num(lr['Kitchin_Inventory_Mom'], 2)}",
            eng["latest_kit_quad"],
            "Short-cycle 3.3-4y tactical rhythm governing quarterly equity/commodity swings",
            "Active Restocking/Passive Destocking favors risk & metals; Active Destocking favors bonds/gold",
            "", "",
        ],
        [
            "Inflation-Growth Macro Quadrant",
            f"GrowthZ {fmt_num(lr['Causal_Growth_Z'], 2)} | InflZ {fmt_num(lr['Causal_Inflation_Z'], 2)}",
            eng["latest_macro_quad"],
            f"US CPI YoY={fmt_num(lr['CPI_YoY'], 2)}%, PPI YoY={fmt_num(lr['PPI_YoY'], 2)}%, US 10Y={fmt_num(lr['GS10'], 2)}%, Real 10Y={fmt_num(lr['Real_10Y_Best'], 2)}%",
            "Positive real rates + elevated hard-asset floor marks secular Kondratiev regime inflection",
            "", "",
        ],
        [
            "Top Tactical Overweights (Active Regimes)",
            ", ".join(top_ow),
            "Overweight (超配)",
            "Highest blended historical Sharpe across current Resonance + Kitchin + Macro regimes (2007-2026)",
            "Barbell: 6th Wave Tech/AI leaders + Real/Precious Hard Assets",
            "", "",
        ],
        [
            "Top Tactical Underweights (Active Regimes)",
            ", ".join(top_uw),
            "Underweight (低配)",
            "Lowest blended historical risk-adjusted return in current cycle configuration",
            "Avoid crowding into lagging rate-sensitive or low-Sharpe segments",
            "", "",
        ],
        [],
        ["2. FOUR NESTED CYCLES SCORECARD (康波 / 库兹涅茨 / 朱格拉 / 基钦四周期诊断)", "", "", "", "", "", ""],
        ["Cycle", "Wavelength", "Weight_%", "CF_Bandpass_Z", "Causal_Level_Z", "Causal_Momentum", "Current_Phase"],
    ]

    for c in eng["cycle_summary"]:
        rows.append([
            c["name"],
            c["wavelength"],
            c["weight_pct"],
            fmt_num(c["cf_val"], 3),
            fmt_num(c["causal_level"], 3),
            fmt_num(c["causal_mom"], 3),
            c["phase"],
        ])

    rows.extend([
        [],
        ["3. SIXTH KONDRATIEV TRANSITION SCORECARD (第六轮康波 AI/大宗商品/中美分化追踪)", "", "", "", "", "", ""],
        ["Indicator", "Cycle_Role", "Latest_Value", "Historical_Pct_Rank", "Diagnostic_Signal", "", ""],
    ])
    for s in eng["sixth_wave_scorecard"]:
        rows.append([
            s["indicator"],
            s["role"],
            fmt_num(s["latest"], 3),
            fmt_num(s["pct_rank"], 1),
            s["signal"],
            "", "",
        ])

    rows.extend([
        [],
        ["4. ANALYTICAL TAB DIRECTORY", "", "", "", "", "", ""],
        ["Tab_Name", "Primary_Purpose", "Key_Method_or_Source", "", "", "", ""],
        ["Executive_Summary", "Executive 康波涛动周期 snapshot, 4-cycle scorecard & tactical asset stance", "Synthesized across Agents 1-2 + FRED + World Bank + Yahoo Finance", "", "", "", ""],
        ["Visual_Dashboard", "10 native embedded Google Sheets charts covering 100Y Kondratiev to 2026 Asset Rotation", "Auto-built native Google Sheets charts & chart data tables", "", "", "", ""],
        ["Cycle_Clock_and_Diagnosis", "Detailed 4-cycle diagnostics, 5+1 Historical Kondratiev Waves & 6th Wave AI Scorecard", "Zhou Jintao Chronology + Causal Clock + Historical Trough/Peak Dating", "", "", "", ""],
        ["Four_Cycles_TimeSeries", "Monthly 1954-2026 master series: CF bandpass, causal scores, phases & Resonance (-100..+100)", "Christiano-Fitzgerald (2003) Bandpass + Strictly Causal EWMA Engine", "", "", "", ""],
        ["LongWave_100Y_History", "Century-scale 1914-2026 Kondratiev price & industrial wave + Global/US/China GDP", "FRED PPIACO (1913+), INDPRO (1919+), USREC (1854+) + World Bank", "", "", "", ""],
        ["Spectral_Cycle_Validation", "Empirical FFT periodogram proving Kitchin/Juglar/Kuznets/Kondratiev wavelengths in data", "Hann-windowed zero-padded FFT spectral power density", "", "", "", ""],
        ["Commodity_and_Tech_Supercycle", "Bridge between Agent 1-2/4 commodities, hard-asset ratios & 6th Wave Tech/Semiconductors", "Real Commodity Index, Gold/SPX, Copper/Gold, SOX/SPX, US-China 10Y", "", "", "", ""],
        ["Asset_Rotation_Backtest", "Zero-lookahead forward return backtest of 24 Agent 1-2 assets by Resonance/Kitchin/Macro", "2007-2026 monthly forward returns, volatility, Sharpe & win rate", "", "", "", ""],
        ["External_Data_Catalog", "Full lineage & quality audit of all newly downloaded external macro & market datasets", "27 FRED + 9 World Bank + 8 Yahoo Finance long-horizon series", "", "", "", ""],
    ])
    return rows


def build_cycle_clock_tab(eng: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["CYCLE CLOCK & HISTORICAL KONDRATIEV CHRONOLOGY (四周期时钟与康波历史坐标)", "", "", "", "", "", "", ""],
        [],
        ["1. DETAILED FOUR-CYCLE REAL-TIME DIAGNOSTICS (ZERO LOOKAHEAD CAUSAL CLOCK)", "", "", "", "", "", "", ""],
        ["Cycle", "Wavelength", "Weight_%", "CF_Bandpass_Z", "Causal_Level_Z", "Causal_Momentum", "Months_In_Phase", "Core_Economic_Drivers"],
    ]
    for c in eng["cycle_summary"]:
        rows.append([
            c["name"],
            c["wavelength"],
            c["weight_pct"],
            fmt_num(c["cf_val"], 3),
            fmt_num(c["causal_level"], 3),
            fmt_num(c["causal_mom"], 3),
            c["months_in_phase"],
            c["drivers"],
        ])

    rows.extend([
        [],
        ["2. HISTORICAL KONDRATIEV LONG WAVES CHRONOLOGY (1782–2030+, ZHOU JINTAO FRAMEWORK)", "", "", "", "", "", "", ""],
        ["Wave_No", "Dominant_Tech_Paradigm", "Recovery_Spring", "Prosperity_Summer", "Recession_Autumn", "Depression_Winter", "Span_Years", "Signature_Asset_&_Macro_Lesson"],
        ["1st Wave", "Steam Engine & Textile Mechanization", "1782–1792", "1792–1815", "1815–1825", "1825–1845", "63y", "UK industrial hegemony; Napoleonic commodity spike then 30y deflation"],
        ["2nd Wave", "Railroads, Bessemer Steel & Steamships", "1845–1856", "1856–1873", "1873–1882", "1882–1892", "47y", "US/Europe rail boom; 1873 Long Depression; Gold standard discipline"],
        ["3rd Wave", "Electricity, Chemicals & Internal Combustion", "1892–1903", "1903–1920", "1920–1929", "1929–1948", "56y", "Roaring 20s -> 1929 Depression; Commodities & Gold bottomed in 1930s"],
        ["4th Wave", "Automobiles, Oil, Petrochemicals & Postwar", "1948–1957", "1957–1966", "1966–1973", "1973–1982", "34–42y*", "1970s Oil Stagflation; Gold/Commodities surged 10x; 10Y Yield peaked 15.8% in 1981"],
        ["5th Wave", "Information Tech (ICT), PC, Internet & Mobile", "1982–1991", "1991–2004", "2004–2015", "2015–2025/26", "~44–50y", "40y bond bull market (1981-2020); 2001-2011 China commodity super-cycle; 2018-2025 Depression/Inflation reset"],
        ["6th Wave (Emerging)", "AI, Autonomous Robotics, Clean Energy & BioTech", "2026–2035 (Est)", "2035–2048 (Est)", "2048–2058 (Est)", "2058–2070 (Est)", "~50–55y", "AI CapEx + Electrification/Copper/Grid bottleneck + Multipolar Gold/Hard-Asset monetary floor"],
    ])

    rows.extend([
        [],
        ["3. EMPIRICALLY DETECTED TURNING POINTS FROM CF BANDPASS WAVES (HISTORICAL DATING)", "", "", "", "", "", "", ""],
        ["Cycle", "Turning_Type", "Date", "Bandpass_Z", "Macro_Context", "", "", ""],
    ])
    for cname in ("Kondratiev", "Kuznets", "Juglar", "Kitchin"):
        pts = eng["turning_points"].get(cname, [])[-12:]
        for pt in pts:
            rows.append([
                cname,
                pt["type"],
                pt["date"],
                fmt_num(pt["val"], 3),
                f"Detected {cname} bandpass {pt['type'].lower()}",
                "", "", "",
            ])
    return rows


def build_four_cycles_timeseries_df(eng: dict[str, Any]) -> pd.DataFrame:
    m = eng["master"].loc["1954-01-31":].copy()
    out = pd.DataFrame({
        "Date": m.index.strftime("%Y-%m-%d"),
        "CF_Kondratiev": m["CF_Kondratiev"],
        "CF_Kuznets": m["CF_Kuznets"],
        "CF_Juglar": m["CF_Juglar"],
        "CF_Kitchin": m["CF_Kitchin"],
        "Causal_Kondratiev_Z": m["Causal_Kondratiev_Level"],
        "Causal_Kuznets_Z": m["Causal_Kuznets_Level"],
        "Causal_Juglar_Z": m["Causal_Juglar_Level"],
        "Causal_Kitchin_Z": m["Causal_Kitchin_Level"],
        "Four_Cycle_Resonance": m["Four_Cycle_Resonance"],
        "Phase_Kondratiev": m["Phase_Kondratiev"],
        "Phase_Kuznets": m["Phase_Kuznets"],
        "Phase_Juglar": m["Phase_Juglar"],
        "Phase_Kitchin": m["Phase_Kitchin"],
        "Kitchin_Inventory_Quadrant": m["Kitchin_Inventory_Quadrant"],
        "Resonance_Regime": m["Resonance_Regime"],
        "US_CPI_YoY": m["CPI_YoY"],
        "US_PPI_YoY": m["PPI_YoY"],
        "US_10Y_Yield": m["GS10"],
        "US_Real_10Y": m["Real_10Y_Best"],
        "US_INDPRO_YoY": m["INDPRO_YoY"],
        "US_TCU_Pct": m["TCU"],
        "US_CapEx_PctGDP": m["CapEx_Pct_GDP"],
        "US_ResInv_PctGDP": m["ResInv_Pct_GDP"],
        "US_HOUST_YoY": m["HOUST_YoY"],
        "US_HomePrice_YoY": m["HomePrice_YoY"],
        "US_BUSINV_YoY": m["BUSINV_YoY"],
        "US_ISRATIO": m["ISRATIO"],
        "US_CFNAI": m["CFNAI"],
        "US_M2_YoY": m["M2_YoY"],
        "US_YieldCurve": m["Yield_Curve_Best"],
        "NBER_Recession": m["USREC"],
    }).reset_index(drop=True)
    return out


def build_longwave_100y_df(eng: dict[str, Any]) -> pd.DataFrame:
    m = eng["master"].loc["1914-01-31":].copy()
    cols = {
        "Date": m.index.strftime("%Y-%m-%d"),
        "US_PPI_Commodities": m["PPIACO"],
        "US_PPI_YoY_Pct": m["PPI_YoY_Clipped"],
        "CF_Kondratiev_PPI_Wave": m["CF_Kondratiev_PPI_100Y"],
        "US_INDPRO": m["INDPRO"],
        "US_INDPRO_YoY_Pct": m["INDPRO_YoY_Clipped"],
        "CF_Kondratiev_INDPRO_Wave": m["CF_Kondratiev_INDPRO_100Y"],
        "CF_Kondratiev_Composite_Z": m["CF_Kondratiev"],
        "US_CPI_YoY_Pct": m["CPI_YoY"],
        "US_10Y_Yield_Pct": m["GS10"],
        "Real_Commodity_Index": m["Real_Commodity_Index"],
        "NBER_Recession": m["USREC"],
    }
    for wb_col in ("WB_WLD_Real_GDP_Growth_Pct", "WB_USA_Real_GDP_Growth_Pct", "WB_CHN_Real_GDP_Growth_Pct", "WB_CHN_Gross_Fixed_CapForm_PctGDP"):
        if wb_col in m.columns:
            cols[wb_col] = m[wb_col]
    return pd.DataFrame(cols).reset_index(drop=True)


def build_spectral_tab(eng: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["EMPIRICAL FFT SPECTRAL PERIODOGRAM VALIDATION (四周期波长频谱实证检验)", "", "", "", "", "", "", "", "", ""],
        ["Methodology", "Hann-windowed, linearly detrended, 4x zero-padded FFT spectral density measuring % variance energy inside theoretical Zhou Jintao / Schumpeter frequency bands.", "", "", "", "", "", "", "", ""],
        [],
        ["1. SPECTRAL BAND ENERGY DECOMPOSITION ACROSS 8 LONG-HORIZON MACRO SERIES", "", "", "", "", "", "", "", "", ""],
        ["Indicator", "Target_Cycle", "Span_Yrs", "Top1_Peak_Y", "Top2_Peak_Y", "Top3_Peak_Y", "Kitchin_2_4.5y_%", "Juglar_7_12y_%", "Kuznets_15_22y_%", "Kondratiev_40_65y_%"],
    ]
    for sp in eng["spectral_profiles"]:
        rows.append([
            sp["indicator"],
            sp["target_cycle"],
            sp["years"],
            fmt_num(sp["top1_period_y"], 1),
            fmt_num(sp["top2_period_y"], 1),
            fmt_num(sp["top3_period_y"], 1),
            fmt_num(sp["kitchin_pct"], 1),
            fmt_num(sp["juglar_pct"], 1),
            fmt_num(sp["kuznets_pct"], 1),
            fmt_num(sp["kondratiev_pct"], 1),
        ])

    # Section 2: Normalized Periodogram Grid (Period_Years vs Normalized Power 0..100 for top 4 indicators)
    rows.extend([
        [],
        ["2. NORMALIZED SPECTRAL POWER CURVE BY WAVELENGTH (0-100 SCALE FOR CHARTING)", "", "", "", "", "", "", "", "", ""],
        ["Period_Years", "Cycle_Band", "PPI_100Y_Power", "INDPRO_100Y_Power", "ResInv_GDP_Power", "TCU_Juglar_Power", "", "", "", ""],
    ])
    p_ppi = dict(eng["spectral_profiles"][0]["spectrum"])
    p_ip = dict(eng["spectral_profiles"][1]["spectrum"])
    p_res = dict(eng["spectral_profiles"][4]["spectrum"])
    p_tcu = dict(eng["spectral_profiles"][6]["spectrum"])
    for per, _ in eng["spectral_profiles"][0]["spectrum"]:
        if 2.0 <= per <= 4.5:
            band = "Kitchin (2-4.5y)"
        elif 7.0 <= per <= 12.0:
            band = "Juglar (7-12y)"
        elif 15.0 <= per <= 22.0:
            band = "Kuznets (15-22y)"
        elif 40.0 <= per <= 65.0:
            band = "Kondratiev (40-65y)"
        else:
            band = "Inter-Band"
        rows.append([
            per,
            band,
            fmt_num(p_ppi.get(per), 1),
            fmt_num(p_ip.get(per), 1),
            fmt_num(p_res.get(per), 1),
            fmt_num(p_tcu.get(per), 1),
            "", "", "", "",
        ])
    return rows


def build_commodity_tech_df(eng: dict[str, Any]) -> pd.DataFrame:
    m = eng["master"].loc["1985-01-31":].copy()
    def norm_z(s: pd.Series) -> pd.Series:
        return (s - s.mean(skipna=True)) / (s.std(skipna=True) + 1e-12)

    out = pd.DataFrame({
        "Date": m.index.strftime("%Y-%m-%d"),
        "Real_Commodity_Index": m["Real_Commodity_Index"],
        "IMF_Global_Comm_YoY": m["IMF_Comm_YoY"],
        "Gold_USD": m["Gold_Merged"],
        "Real_Gold_Index": m["Real_Gold_Index"],
        "Gold_SP500_Ratio": m["Gold_SP500_Ratio"],
        "Copper_Gold_x1000": m["Copper_Gold_Merged"],
        "WTI_Crude_USD": m["WTI_Merged"],
        "SP500": m["SP500_Merged"],
        "Nasdaq_SP500_Ratio": m["Nasdaq_SP500_Merged"],
        "SOX_SP500_Ratio": m["SOX_SP500_Ratio"],
        "REIT_SP500_Ratio": m["REIT_SP500_Ratio"],
        "US_CapEx_PctGDP": m["CapEx_Pct_GDP"],
        "US_Productivity_YoY": m["Productivity_YoY"],
        "US_Real_10Y": m["Real_10Y_Best"],
        "A2_US_CN_10Y_Spread": m.get("A2_US_CN_10Y_Spread", np.nan),
        "A2_China_10Y_Yield": m.get("A2_China 10Y Yield (pct)", np.nan),
        "A2_USD_CNY": m.get("A2_USD/CNY", np.nan),
        "A2_CSI300": m.get("A2_CSI 300", np.nan),
        "A2_HangSeng": m.get("A2_Hang Seng", np.nan),
        "Z_Real_Commodity": norm_z(m["Real_Commodity_Index"]),
        "Z_Gold_SP500": norm_z(m["Gold_SP500_Ratio"]),
        "Z_Copper_Gold": norm_z(m["Copper_Gold_Merged"]),
        "Z_SOX_SP500": norm_z(m["SOX_SP500_Ratio"]),
    }).reset_index(drop=True)
    return out


def build_asset_rotation_tab(eng: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["CROSS-CYCLE ASSET ROTATION BACKTEST & TACTICAL PLAYBOOK (AGENTS 1 & 2, 2007-2026)", "", "", "", "", "", "", "", "", "", ""],
        ["Strictly Causal Alignment", "Cycle regime observed at month-end t predicts forward 1-month asset return (t -> t+1). Zero lookahead bias.", "", "", "", "", "", "", "", "", ""],
        ["Active Regimes As Of " + eng["latest_date"], f"Resonance: {eng['latest_res_regime']} | Kitchin: {eng['latest_kit_quad']} | Macro: {eng['latest_macro_quad']}", "", "", "", "", "", "", "", "", ""],
        [],
        ["1. CURRENT CYCLE TACTICAL ALLOCATION PLAYBOOK (RANKED BY BLENDED SHARPE ACROSS ACTIVE REGIMES)", "", "", "", "", "", "", "", "", "", ""],
        ["Asset", "Asset_Class", "Resonance_Ret_%", "Resonance_Sharpe", "Kitchin_Ret_%", "Kitchin_Sharpe", "Macro_Ret_%", "Blended_Ret_%", "Blended_Vol_%", "Blended_Sharpe", "Tactical_Stance"],
    ]
    for r in eng["allocation_rows"]:
        rows.append([
            r["asset"],
            r["asset_class"],
            fmt_num(r["res_ret"], 1),
            fmt_num(r["res_sharpe"], 2),
            fmt_num(r["kit_ret"], 1),
            fmt_num(r["kit_sharpe"], 2),
            fmt_num(r["mac_ret"], 1),
            fmt_num(r["blended_ret"], 1),
            fmt_num(r["blended_vol"], 1),
            fmt_num(r["blended_sharpe"], 2),
            r["stance"],
        ])

    for sec_idx, (title, bt_list) in enumerate(
        [
            ("2. PERFORMANCE BY FOUR-CYCLE RESONANCE REGIME (2007-2026)", eng["bt_resonance"]),
            ("3. PERFORMANCE BY KITCHIN INVENTORY 4-QUADRANT (2007-2026)", eng["bt_kitchin"]),
            ("4. PERFORMANCE BY INFLATION-GROWTH MACRO QUADRANT (2007-2026)", eng["bt_macro"]),
        ],
        start=2,
    ):
        rows.extend([
            [],
            [title, "", "", "", "", "", "", "", "", "", ""],
            ["Regime", "Months", "Asset", "Asset_Class", "Ann_Return_%", "Ann_Vol_%", "Sharpe_Ratio", "Win_Rate_%", "", "", ""],
        ])
        sorted_bt = sorted(bt_list, key=lambda x: (x["regime"], -x["sharpe"]))
        for r in sorted_bt:
            rows.append([
                r["regime"],
                r["months"],
                r["asset"],
                r["asset_class"],
                fmt_num(r["ann_ret_pct"], 1),
                fmt_num(r["ann_vol_pct"], 1),
                fmt_num(r["sharpe"], 2),
                fmt_num(r["win_rate_pct"], 1),
                "", "", "",
            ])
    return rows


def build_external_catalog_tab(ext_catalog: list[dict[str, Any]], prep_df: pd.DataFrame) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["DATA LINEAGE & EXTERNAL DATA ACQUISITION CATALOG (AGENT 5)", "", "", "", "", "", "", "", ""],
        ["Summary", f"Fuses Agent 1 & 2 ({len(prep_df.columns) - 1} daily assets, {len(prep_df):,} trading days) with {len(ext_catalog)} newly downloaded FRED, World Bank & Yahoo Finance series.", "", "", "", "", "", "", ""],
        [],
        ["1. NEWLY DOWNLOADED EXTERNAL MACRO & LONG-HORIZON MARKET SERIES", "", "", "", "", "", "", "", ""],
        ["Series_ID", "Source", "Indicator_Label", "Category", "Cycle_Role", "Freq", "Start_Date", "End_Date", "Latest_Value"],
    ]
    for item in ext_catalog:
        rows.append([
            item["series_id"],
            item["source"],
            item["label"],
            item["category"],
            item["role"],
            item["freq"],
            item["start"],
            item["end"],
            fmt_num(item["latest"], 3),
        ])
    return rows


def build_visual_dashboard(
    eng: dict[str, Any],
    four_df: pd.DataFrame,
    long_df: pd.DataFrame,
    comm_df: pd.DataFrame,
    spectral_rows: list[list[Any]],
) -> tuple[list[list[Any]], dict[str, Any]]:
    """
    Build `Visual_Dashboard` with clean chart-staging summary blocks + exact metadata
    for 10 native embedded Google Sheets charts (anchored cleanly in a 2-column gallery).
    """
    rows: list[list[Any]] = [
        ["AGENT 5 VISUAL DASHBOARD: 康波涛动周期 (10 NATIVE EMBEDDED CHARTS)", "", "", "", "", "", "", "", "", ""],
        ["Layout Guide", "10 native charts arranged in 5 rows x 2 columns below. Scroll right/down or inspect source tabs for full monthly precision.", "", "", "", "", "", "", "", ""],
    ]
    # Reserve rows 3..108 for the 5x2 chart gallery (each chart ~20 rows tall)
    for _ in range(106):
        rows.append([""] * 10)

    meta: dict[str, Any] = {}

    # Staging Table A (row 110+): Current Regime Asset Rotation Returns (for Chart 10)
    rows.append(["STAGING TABLE A: CURRENT CYCLE TACTICAL ASSET RETURNS & SHARPE (CHART 10 SOURCE)", "", "", "", "", "", "", "", "", ""])
    a_hdr_row = len(rows)  # 0-based header row
    rows.append(["Asset", "Blended_Ret_%", "Blended_Sharpe", "Resonance_Ret_%", "Kitchin_Ret_%", "", "", "", "", ""])
    top_alloc = eng["allocation_rows"][:14]
    for r in top_alloc:
        rows.append([
            r["asset"],
            fmt_num(r["blended_ret"], 1),
            fmt_num(r["blended_sharpe"], 2),
            fmt_num(r["res_ret"], 1),
            fmt_num(r["kit_ret"], 1),
            "", "", "", "", "",
        ])
    meta["alloc_sr"] = a_hdr_row
    meta["alloc_er"] = len(rows)

    rows.append([])
    # Staging Table B: Resonance vs S&P 500 & Gold (indexed 2007=100) for Chart 3
    rows.append(["STAGING TABLE B: FOUR-CYCLE RESONANCE VS S&P 500 & GOLD (2007-2026, CHART 3 SOURCE)", "", "", "", "", "", "", "", "", ""])
    b_hdr_row = len(rows)
    rows.append(["Date", "Four_Cycle_Resonance", "SP500_LogIdx", "Gold_LogIdx", "", "", "", "", "", ""])
    m07 = eng["master"].loc["2007-01-31":].copy()
    sp0 = float(m07["SP500_Merged"].dropna().iloc[0])
    g0 = float(m07["Gold_Merged"].dropna().iloc[0])
    for dt, r in m07.iterrows():
        sp_idx = 100.0 * math.log(float(r["SP500_Merged"]) / sp0) if pd.notna(r["SP500_Merged"]) and r["SP500_Merged"] > 0 else np.nan
        g_idx = 100.0 * math.log(float(r["Gold_Merged"]) / g0) if pd.notna(r["Gold_Merged"]) and r["Gold_Merged"] > 0 else np.nan
        rows.append([
            dt.strftime("%Y-%m"),
            fmt_num(r["Four_Cycle_Resonance"], 1),
            fmt_num(sp_idx, 1),
            fmt_num(g_idx, 1),
            "", "", "", "", "", "",
        ])
    meta["res_sr"] = b_hdr_row
    meta["res_er"] = len(rows)

    # Record row counts of main time-series tabs for chart references
    meta["long_rows"] = len(long_df) + 1  # +1 header
    meta["four_rows"] = len(four_df) + 1
    # Find index of 1970-01 and 1993-01 in four_df
    four_dates = four_df["Date"].tolist()
    meta["four_1970_sr"] = next((i + 1 for i, d in enumerate(four_dates) if d >= "1970-01"), 1)
    meta["four_1993_sr"] = next((i + 1 for i, d in enumerate(four_dates) if d >= "1993-01"), 1)
    meta["comm_rows"] = len(comm_df) + 1
    meta["comm_1995_sr"] = next((i + 1 for i, d in enumerate(comm_df["Date"].tolist()) if d >= "1995-01"), 1)

    # Locate Section 2 header in Spectral_Cycle_Validation
    spec_hdr = 0
    for idx, r in enumerate(spectral_rows):
        if r and r[0] == "Period_Years":
            spec_hdr = idx
            break
    meta["spec_sr"] = spec_hdr
    meta["spec_er"] = len(spectral_rows)

    return rows, meta


def build_chart_specs(meta: dict[str, Any]) -> list[dict[str, Any]]:
    """Define 10 native embedded Google Sheets charts anchored in a 5x2 grid on Visual_Dashboard."""
    # Column indices in LongWave_100Y_History:
    # 0=Date, 1=PPI, 2=PPI_YoY, 3=CF_Kondratiev_PPI, 4=INDPRO, 5=INDPRO_YoY, 6=CF_Kondratiev_INDPRO, 7=CF_Kondratiev_Comp
    # Column indices in Four_Cycles_TimeSeries:
    # 0=Date, 1=CF_Kon, 2=CF_Kuz, 3=CF_Jug, 4=CF_Kit, 9=Resonance, 16=CPI_YoY, 17=PPI_YoY, 18=10Y, 19=Real10Y,
    # 21=TCU, 22=CapEx_PctGDP, 23=ResInv_PctGDP, 24=HOUST_YoY, 26=BUSINV_YoY, 28=CFNAI
    # Column indices in Commodity_and_Tech_Supercycle:
    # 0=Date, 1=Real_Comm, 5=Gold_SP500, 6=Copper_Gold, 9=Nasdaq_SP500, 10=SOX_SP500, 12=CapEx, 13=Prod,
    # 20=Z_Real_Comm, 21=Z_Gold_SP500, 22=Z_Copper_Gold, 23=Z_SOX_SP500
    charts: list[dict[str, Any]] = [
        # Row 1 Left: 100-Year Kondratiev Price & Industrial Super-Wave
        {
            "target_tab": "Visual_Dashboard",
            "title": "1. 100-Year Kondratiev Super-Wave (1914–2026): PPI Commodities & Industrial Production",
            "chart_type": "LINE",
            "anchor_row": 2,
            "anchor_col": 0,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Bandpass Cycle / Z-Score",
            "domain": {"tab": "LongWave_100Y_History", "sr": 0, "er": meta["long_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "LongWave_100Y_History", "sr": 0, "er": meta["long_rows"], "sc": 3, "ec": 4, "color": "#C00000", "line_width": 2},
                {"tab": "LongWave_100Y_History", "sr": 0, "er": meta["long_rows"], "sc": 6, "ec": 7, "color": "#1F4E78", "line_width": 2},
                {"tab": "LongWave_100Y_History", "sr": 0, "er": meta["long_rows"], "sc": 7, "ec": 8, "color": "#E67E22", "line_width": 2, "dashed": True},
            ],
        },
        # Row 1 Right: Four Nested Cycles Overlay (1954-2026)
        {
            "target_tab": "Visual_Dashboard",
            "title": "2. Four Nested Economic Cycles (1954–2026): Kondratiev, Kuznets, Juglar & Kitchin",
            "chart_type": "LINE",
            "anchor_row": 2,
            "anchor_col": 8,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Standardized Bandpass (Z)",
            "domain": {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 1, "ec": 2, "color": "#C00000", "line_width": 3},
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 2, "ec": 3, "color": "#E67E22", "line_width": 2},
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 3, "ec": 4, "color": "#1F4E78", "line_width": 2},
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 4, "ec": 5, "color": "#2E7D32", "line_width": 1},
            ],
        },
        # Row 2 Left: Four-Cycle Resonance Score vs S&P 500 & Gold (2007-2026)
        {
            "target_tab": "Visual_Dashboard",
            "title": "3. Causal Four-Cycle Resonance (-100..+100) vs S&P 500 & Gold Log-Index (2007–2026)",
            "chart_type": "LINE",
            "anchor_row": 23,
            "anchor_col": 0,
            "width": 650,
            "height": 370,
            "x_title": "Date",
            "y_left_title": "Resonance (-100..+100)",
            "y_right_title": "Cumulative Log Return x100",
            "domain": {"tab": "Visual_Dashboard", "sr": meta["res_sr"], "er": meta["res_er"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": meta["res_sr"], "er": meta["res_er"], "sc": 1, "ec": 2, "color": "#1F4E78", "line_width": 2, "axis": "LEFT_AXIS"},
                {"tab": "Visual_Dashboard", "sr": meta["res_sr"], "er": meta["res_er"], "sc": 2, "ec": 3, "color": "#2E7D32", "line_width": 2, "axis": "RIGHT_AXIS"},
                {"tab": "Visual_Dashboard", "sr": meta["res_sr"], "er": meta["res_er"], "sc": 3, "ec": 4, "color": "#D4AF37", "line_width": 2, "axis": "RIGHT_AXIS"},
            ],
        },
        # Row 2 Right: Kuznets Real Estate Cycle (1954-2026)
        {
            "target_tab": "Visual_Dashboard",
            "title": "4. Kuznets Real Estate Cycle (~20y): Bandpass vs Residential Inv % GDP",
            "chart_type": "LINE",
            "anchor_row": 23,
            "anchor_col": 8,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Kuznets Bandpass (Z)",
            "y_right_title": "ResInv % GDP",
            "domain": {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 2, "ec": 3, "color": "#E67E22", "line_width": 2, "axis": "LEFT_AXIS"},
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 23, "ec": 24, "color": "#1F4E78", "line_width": 2, "axis": "RIGHT_AXIS"},
            ],
        },
        # Row 3 Left: Juglar CapEx & Capacity Cycle
        {
            "target_tab": "Visual_Dashboard",
            "title": "5. Juglar CapEx & Capacity Cycle (~10y): Bandpass vs Capacity Utilization & CapEx % GDP",
            "chart_type": "LINE",
            "anchor_row": 44,
            "anchor_col": 0,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Juglar Bandpass (Z)",
            "y_right_title": "CapEx % GDP",
            "domain": {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 3, "ec": 4, "color": "#1F4E78", "line_width": 2, "axis": "LEFT_AXIS"},
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 22, "ec": 23, "color": "#8E44AD", "line_width": 2, "axis": "RIGHT_AXIS"},
            ],
        },
        # Row 3 Right: Kitchin Inventory Cycle
        {
            "target_tab": "Visual_Dashboard",
            "title": "6. Kitchin Inventory Cycle (~3.5y): Bandpass vs Business Inventories YoY & CFNAI",
            "chart_type": "LINE",
            "anchor_row": 44,
            "anchor_col": 8,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Kitchin Bandpass (Z)",
            "y_right_title": "Business Inventories YoY (%)",
            "domain": {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 4, "ec": 5, "color": "#2E7D32", "line_width": 2, "axis": "LEFT_AXIS"},
                {"tab": "Four_Cycles_TimeSeries", "sr": 0, "er": meta["four_rows"], "sc": 26, "ec": 27, "color": "#C00000", "line_width": 2, "axis": "RIGHT_AXIS"},
            ],
        },
        # Row 4 Left: Commodity Super-Cycle & Hard Asset Ratios (1985-2026)
        {
            "target_tab": "Visual_Dashboard",
            "title": "7. Commodity Super-Cycle & Hard Assets (1985–2026): Real Commodities, Gold/SPX & Copper/Gold (Z)",
            "chart_type": "LINE",
            "anchor_row": 65,
            "anchor_col": 0,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Standardized Z-Score",
            "domain": {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 20, "ec": 21, "color": "#E67E22", "line_width": 2},
                {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 21, "ec": 22, "color": "#D4AF37", "line_width": 2},
                {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 22, "ec": 23, "color": "#1F4E78", "line_width": 2},
            ],
        },
        # Row 4 Right: 6th Kondratiev AI/Semiconductor Leadership vs Hard Assets
        {
            "target_tab": "Visual_Dashboard",
            "title": "8. 6th Kondratiev Transition (1985–2026): Semis/SPX (AI Wave) vs Real Commodities & Real 10Y",
            "chart_type": "LINE",
            "anchor_row": 65,
            "anchor_col": 8,
            "width": 650,
            "height": 370,
            "x_title": "Year",
            "y_left_title": "Standardized Z-Score",
            "y_right_title": "US Real 10Y (%)",
            "domain": {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 23, "ec": 24, "color": "#8E44AD", "line_width": 2, "axis": "LEFT_AXIS"},
                {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 20, "ec": 21, "color": "#E67E22", "line_width": 2, "axis": "LEFT_AXIS"},
                {"tab": "Commodity_and_Tech_Supercycle", "sr": 0, "er": meta["comm_rows"], "sc": 14, "ec": 15, "color": "#C00000", "line_width": 2, "axis": "RIGHT_AXIS"},
            ],
        },
        # Row 5 Left: Empirical FFT Spectral Periodogram
        {
            "target_tab": "Visual_Dashboard",
            "title": "9. Empirical FFT Spectral Power by Wavelength (Proving 3.5y / 10y / 20y / 55y Cycles)",
            "chart_type": "COLUMN",
            "anchor_row": 86,
            "anchor_col": 0,
            "width": 650,
            "height": 370,
            "x_title": "Cycle Wavelength (Years)",
            "y_left_title": "Normalized Spectral Power (0–100)",
            "domain": {"tab": "Spectral_Cycle_Validation", "sr": meta["spec_sr"], "er": meta["spec_er"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Spectral_Cycle_Validation", "sr": meta["spec_sr"], "er": meta["spec_er"], "sc": 2, "ec": 3, "color": "#C00000"},
                {"tab": "Spectral_Cycle_Validation", "sr": meta["spec_sr"], "er": meta["spec_er"], "sc": 3, "ec": 4, "color": "#1F4E78"},
                {"tab": "Spectral_Cycle_Validation", "sr": meta["spec_sr"], "er": meta["spec_er"], "sc": 4, "ec": 5, "color": "#E67E22"},
            ],
        },
        # Row 5 Right: Tactical Asset Allocation Returns in Current Cycle
        {
            "target_tab": "Visual_Dashboard",
            "title": "10. Top Global Assets Annualized Return (%) in Active Cycle Regimes (Agent 1-2, 2007–2026)",
            "chart_type": "BAR",
            "anchor_row": 86,
            "anchor_col": 8,
            "width": 650,
            "height": 370,
            "x_title": "Annualized Return (%)",
            "y_left_title": "Asset",
            "domain": {"tab": "Visual_Dashboard", "sr": meta["alloc_sr"], "er": meta["alloc_er"], "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": meta["alloc_sr"], "er": meta["alloc_er"], "sc": 1, "ec": 2, "color": "#2E7D32"},
                {"tab": "Visual_Dashboard", "sr": meta["alloc_sr"], "er": meta["alloc_er"], "sc": 3, "ec": 4, "color": "#1F4E78"},
            ],
        },
    ]
    return charts


def build_color_scale_specs(tab_rows_map: dict[str, list[list[str]]]) -> list[dict[str, Any]]:
    rules: list[dict[str, Any]] = []

    # 1. Four_Cycles_TimeSeries: CF bandpass Z columns (1..4) and Resonance Score (9)
    fc = tab_rows_map.get("Four_Cycles_TimeSeries", [])
    if len(fc) > 2:
        rules.append({
            "tab": "Four_Cycles_TimeSeries",
            "start_row": 1, "end_row": len(fc), "start_col": 1, "end_col": 5,
            "min_val": -2.0, "min_hex": "#E67C73",
            "mid_val": 0.0, "mid_hex": "#FFFFFF",
            "max_val": 2.0, "max_hex": "#57BB8A",
        })
        rules.append({
            "tab": "Four_Cycles_TimeSeries",
            "start_row": 1, "end_row": len(fc), "start_col": 9, "end_col": 10,
            "min_val": -60.0, "min_hex": "#E67C73",
            "mid_val": 0.0, "mid_hex": "#FFFFFF",
            "max_val": 60.0, "max_hex": "#57BB8A",
        })

    # 2. Asset_Rotation_Backtest: Section 1 blended return & Sharpe
    ar = tab_rows_map.get("Asset_Rotation_Backtest", [])
    s1_start = None
    s1_end = None
    for i, r in enumerate(ar):
        if r and r[0] == "Asset" and len(r) >= 10 and r[9] == "Blended_Sharpe":
            s1_start = i + 1
        elif s1_start is not None and s1_end is None and (not r or not r[0]):
            s1_end = i
            break
    if s1_start is not None and s1_end is not None and s1_end > s1_start:
        rules.append({
            "tab": "Asset_Rotation_Backtest",
            "start_row": s1_start, "end_row": s1_end, "start_col": 7, "end_col": 8,
            "min_val": -10.0, "min_hex": "#E67C73",
            "mid_val": 5.0, "mid_hex": "#FFFFFF",
            "max_val": 20.0, "max_hex": "#57BB8A",
        })
        rules.append({
            "tab": "Asset_Rotation_Backtest",
            "start_row": s1_start, "end_row": s1_end, "start_col": 9, "end_col": 10,
            "min_val": -0.5, "min_hex": "#E67C73",
            "mid_val": 0.25, "mid_hex": "#FFFFFF",
            "max_val": 1.2, "max_hex": "#57BB8A",
        })

    # 3. Spectral_Cycle_Validation: band energy shares (cols 6..9)
    sp = tab_rows_map.get("Spectral_Cycle_Validation", [])
    sp_start = None
    sp_end = None
    for i, r in enumerate(sp):
        if r and r[0] == "Indicator":
            sp_start = i + 1
        elif sp_start is not None and sp_end is None and (not r or not r[0]):
            sp_end = i
            break
    if sp_start is not None and sp_end is not None and sp_end > sp_start:
        rules.append({
            "tab": "Spectral_Cycle_Validation",
            "start_row": sp_start, "end_row": sp_end, "start_col": 6, "end_col": 10,
            "min_val": 0.0, "min_hex": "#FFFFFF",
            "mid_val": 20.0, "mid_hex": "#FFF2CC",
            "max_val": 50.0, "max_hex": "#57BB8A",
        })

    return rules


# =============================================================================
# 7. GOOGLE SHEETS PUBLISHER (WEBAPP / API / GSHEETS CLI)
# =============================================================================


def _cast_sheet_row(row: list[str], is_header: bool = False) -> list[Any]:
    if is_header:
        return list(row)
    out: list[Any] = []
    for cell in row:
        s = str(cell)
        if not s:
            out.append("")
            continue
        if len(s) >= 7 and s[4:5] == "-" and s[:4].isdigit():
            out.append(s)
            continue
        try:
            fv = float(s)
            if math.isfinite(fv):
                out.append(int(fv) if fv.is_integer() and "." not in s else fv)
                continue
        except ValueError:
            pass
        out.append(s)
    return out


def _detect_section_rows(all_rows: list[list[str]]) -> tuple[list[int], list[int]]:
    sec_rows: list[int] = []
    sub_rows: list[int] = []
    for i in range(1, len(all_rows)):
        r = all_rows[i]
        c0 = (r[0] if r else "").strip()
        if not c0:
            continue
        if c0 in SUBHEADER_TOKENS:
            sub_rows.append(i)
        elif (
            (len(c0) >= 3 and c0[0].isdigit() and c0[1] == ".")
            or c0.startswith("STAGING TABLE ")
        ):
            sec_rows.append(i)
    return sec_rows, sub_rows


def publish_to_sheets_webapp(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
) -> None:
    for tab_idx, (tab_name, csv_path, freeze_col_a, is_multi_section) in enumerate(tab_specs):
        with csv_path.open("r", encoding="utf-8", newline="") as f:
            all_rows = list(csv.reader(f))
        n_rows = len(all_rows)
        n_cols = max((len(r) for r in all_rows), default=1)
        print(f"  Uploading '{tab_name}' ({n_rows} rows x {n_cols} cols) via Apps Script...")
        call_apps_script(
            {
                "action": "prepare_tab",
                "dest_id": dest_id,
                "tab_name": tab_name,
                "rename_sheet1": tab_idx == 0,
                "rows": n_rows,
                "cols": n_cols,
            }
        )
        chunk_size = 500 if n_cols >= 20 else 1000
        for start in range(0, n_rows, chunk_size):
            end = min(start + chunk_size, n_rows)
            chunk = []
            for i in range(start, end):
                casted = _cast_sheet_row(all_rows[i], is_header=(i == 0))
                if len(casted) < n_cols:
                    casted = casted + [""] * (n_cols - len(casted))
                chunk.append(casted)
            call_apps_script(
                {
                    "action": "write_chunk",
                    "dest_id": dest_id,
                    "tab_name": tab_name,
                    "start_row": start + 1,
                    "values": chunk,
                }
            )
            print(f"    wrote rows {start + 1}..{end} / {n_rows}")

        section_rows: list[int] = []
        subheader_rows: list[int] = []
        if is_multi_section:
            sec0, sub0 = _detect_section_rows(all_rows)
            section_rows = [i + 1 for i in sec0]
            subheader_rows = [i + 1 for i in sub0]
        call_apps_script(
            {
                "action": "format_tab",
                "dest_id": dest_id,
                "tab_name": tab_name,
                "n_cols": n_cols,
                "freeze_col_a": freeze_col_a,
                "section_rows": section_rows,
                "subheader_rows": subheader_rows,
            }
        )

    print(f"  Applying {len(color_scales)} heatmap color scales via Apps Script...")
    call_apps_script({"action": "apply_color_scales", "dest_id": dest_id, "rules": color_scales})
    print(f"  Building {len(chart_specs)} native charts via Apps Script...")
    call_apps_script({"action": "rebuild_charts", "dest_id": dest_id, "charts": chart_specs})


def publish_to_sheets(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    backend: str = "auto",
) -> None:
    if not dest_id:
        raise ValueError("Destination Google Sheet ID is empty. Pass --dest-id or set KONDRATIEV_SHEET_ID.")
    chosen = resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} tabs + heatmaps + {len(chart_specs)} charts to Agent 5 Sheet ({chosen}): {dest_id}")
    if chosen == "webapp":
        publish_to_sheets_webapp(dest_id, tab_specs, color_scales, chart_specs)
    else:
        raise RuntimeError(
            f"Backend '{chosen}' requires APPS_SCRIPT_URL + APPS_SCRIPT_TOKEN (webapp) for full chart/heatmap publishing."
        )


# =============================================================================
# 8. MOBILE JSON EXPORT FOR SEANANALYTICS ANDROID APP (TAB 3: KONDRATIEV)
# =============================================================================


def save_kondratiev_mobile_json(eng: dict[str, Any], path: Path) -> None:
    """
    Export compact JSON (~250-400 KB) for SeanAnalytics Android App (Tab 3: Kondratiev / 康波周期):
      - Hero resonance score, active regimes, 4-cycle nested clock cards
      - Monthly 4-cycle CF bandpass waves (1954-2026)
      - Monthly Resonance + Kitchin Demand & Inventory Momentum (1970-2026)
      - Monthly Hard-Asset & 6th Wave Tech/AI Super-Cycle series (1985-2026)
      - Century-scale 100Y Kondratiev PPI & Industrial waves (1914-2026, quarterly sampled for crisp rendering)
      - Asset Rotation matrix across Current Blended + 4 key regimes
      - 6th Kondratiev Scorecard & Empirical Spectral Validation summary
    """
    path.parent.mkdir(parents=True, exist_ok=True)
    m = eng["master"]
    lr = eng["latest_row"]

    def clean_list(arr: Any, decimals: int = 3) -> list[float | None]:
        out: list[float | None] = []
        for v in arr:
            try:
                fv = float(v)
                out.append(round(fv, decimals) if math.isfinite(fv) else None)
            except (TypeError, ValueError):
                out.append(None)
        return out

    # 1. Four Nested Cycles (1954-2026 monthly)
    m54 = m.loc["1954-01-31":]
    cycles_dates = [d.strftime("%Y-%m") for d in m54.index]
    cycles_series = {
        "Kondratiev (55y)": clean_list(m54["CF_Kondratiev"], 3),
        "Kuznets (20y)": clean_list(m54["CF_Kuznets"], 3),
        "Juglar (10y)": clean_list(m54["CF_Juglar"], 3),
        "Kitchin (3.5y)": clean_list(m54["CF_Kitchin"], 3),
    }

    # 2. Resonance & Kitchin Clock (1970-2026 monthly)
    m70 = m.loc["1970-01-31":]
    res_dates = [d.strftime("%Y-%m") for d in m70.index]
    res_series = {
        "Resonance (-100..+100)": clean_list(m70["Four_Cycle_Resonance"], 1),
        "Kitchin Demand (x25)": clean_list(m70["Kitchin_Demand_Z"] * 25.0, 1),
        "Kitchin Inventory (x25)": clean_list(m70["Kitchin_Inventory_Z"] * 25.0, 1),
    }

    # 3. Commodity Super-Cycle & 6th Wave AI/Tech Trackers (1985-2026 monthly, standardized Z)
    m85 = m.loc["1985-01-31":]
    def z_norm(s: pd.Series) -> pd.Series:
        return (s - s.mean(skipna=True)) / (s.std(skipna=True) + 1e-12)

    super_dates = [d.strftime("%Y-%m") for d in m85.index]
    super_series = {
        "Real Commodity (Z)": clean_list(z_norm(m85["Real_Commodity_Index"]), 2),
        "Gold / SPX (Z)": clean_list(z_norm(m85["Gold_SP500_Ratio"]), 2),
        "Copper / Gold (Z)": clean_list(z_norm(m85["Copper_Gold_Merged"]), 2),
        "SOX Semis / SPX (Z)": clean_list(z_norm(m85["SOX_SP500_Ratio"]), 2),
        "US Real 10Y (%)": clean_list(m85["Real_10Y_Best"], 2),
    }

    # 4. 100-Year Kondratiev Price & Output Super-Wave (1914-2026, quarterly endpoints for clean mobile plot)
    m14 = m.loc["1914-01-31":].iloc[::3]
    long_dates = [d.strftime("%Y-%m") for d in m14.index]
    long_series = {
        "Kondratiev PPI Wave": clean_list(m14["CF_Kondratiev_PPI_100Y"], 2),
        "Kondratiev INDPRO Wave": clean_list(m14["CF_Kondratiev_INDPRO_100Y"], 2),
        "US PPI YoY (%)": clean_list(m14["PPI_YoY_Clipped"], 1),
    }

    # 5. Asset Rotation Tables (Current Blended + Kitchin 4 Quadrants)
    rotation_views: dict[str, list[dict[str, Any]]] = {}
    rotation_views["Current Cycle"] = [
        {
            "asset": r["asset"],
            "asset_class": r["asset_class"],
            "ann_ret": round(float(r["blended_ret"]), 1),
            "sharpe": round(float(r["blended_sharpe"]), 2),
            "win_rate": round(float(r["blended_win"]), 0),
            "stance": r["stance"],
        }
        for r in eng["allocation_rows"][:14]
    ]
    for q_key, q_match in [
        ("Active Restock", "Active Restocking"),
        ("Passive Destock", "Passive Destocking"),
        ("Passive Restock", "Passive Restocking"),
        ("Active Destock", "Active Destocking"),
    ]:
        sub = [r for r in eng["bt_kitchin"] if q_match in r["regime"] and not r["is_rate"]]
        sub.sort(key=lambda x: x["sharpe"], reverse=True)
        rotation_views[q_key] = [
            {
                "asset": r["asset"],
                "asset_class": r["asset_class"],
                "ann_ret": round(float(r["ann_ret_pct"]), 1),
                "sharpe": round(float(r["sharpe"]), 2),
                "win_rate": round(float(r["win_rate_pct"]), 0),
                "stance": "Overweight (超配)" if r["sharpe"] >= 0.65 else ("Neutral (中性)" if r["sharpe"] >= 0.0 else "Underweight (低配)"),
            }
            for r in sub[:12]
        ]

    payload = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_date": eng["latest_date"],
        "resonance_score": round(float(lr["Four_Cycle_Resonance"]), 1),
        "resonance_regime": eng["latest_res_regime"],
        "kitchin_quadrant": eng["latest_kit_quad"],
        "macro_quadrant": eng["latest_macro_quad"],
        "wave_coordinate": "5th Wave Depression -> 6th Wave (AI/Energy) Recovery Transition",
        "key_macro": {
            "us_cpi_yoy": fmt_num(lr["CPI_YoY"], 2),
            "us_ppi_yoy": fmt_num(lr["PPI_YoY"], 2),
            "us_10y": fmt_num(lr["GS10"], 2),
            "us_real_10y": fmt_num(lr["Real_10Y_Best"], 2),
            "us_tcu": fmt_num(lr["TCU"], 1),
            "us_businv_yoy": fmt_num(lr["BUSINV_YoY"], 2),
        },
        "cycles": [
            {
                "key": c["key"],
                "name": c["short_name"],
                "cn_name": c["cn_name"],
                "wavelength": c["wavelength"],
                "weight_pct": c["weight_pct"],
                "phase": c["phase"],
                "cf_z": round(float(c["cf_val"]), 2) if math.isfinite(c["cf_val"]) else 0.0,
                "causal_level": round(float(c["causal_level"]), 2) if math.isfinite(c["causal_level"]) else 0.0,
                "causal_mom": round(float(c["causal_mom"]), 2) if math.isfinite(c["causal_mom"]) else 0.0,
                "months_in_phase": int(c["months_in_phase"]),
            }
            for c in eng["cycle_summary"]
        ],
        "cycles_dates": cycles_dates,
        "cycles_series": cycles_series,
        "resonance_dates": res_dates,
        "resonance_series": res_series,
        "supercycle_dates": super_dates,
        "supercycle_series": super_series,
        "longwave_dates": long_dates,
        "longwave_series": long_series,
        "rotation_views": rotation_views,
        "sixth_wave_scorecard": [
            {
                "indicator": s["indicator"],
                "role": s["role"],
                "latest": round(float(s["latest"]), 2) if pd.notna(s["latest"]) and math.isfinite(s["latest"]) else None,
                "pct_rank": round(float(s["pct_rank"]), 0) if pd.notna(s["pct_rank"]) and math.isfinite(s["pct_rank"]) else None,
                "signal": s["signal"],
            }
            for s in eng["sixth_wave_scorecard"]
        ],
        "spectral_summary": [
            {
                "indicator": sp["indicator"].split(" (")[0],
                "top_peak_y": round(float(sp["top1_period_y"]), 1) if pd.notna(sp["top1_period_y"]) and math.isfinite(sp["top1_period_y"]) else None,
                "kitchin_pct": round(float(sp["kitchin_pct"]), 1) if pd.notna(sp["kitchin_pct"]) else 0.0,
                "juglar_pct": round(float(sp["juglar_pct"]), 1) if pd.notna(sp["juglar_pct"]) else 0.0,
                "kuznets_pct": round(float(sp["kuznets_pct"]), 1) if pd.notna(sp["kuznets_pct"]) else 0.0,
                "kondratiev_pct": round(float(sp["kondratiev_pct"]), 1) if pd.notna(sp["kondratiev_pct"]) else 0.0,
            }
            for sp in eng["spectral_profiles"][:6]
        ],
    }

    path.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")


# =============================================================================
# 9. MAIN ORCHESTRATOR
# =============================================================================


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Agent 5: Kondratiev & Multi-Cycle Analysis (康波涛动周期) + Sheet Publisher + Mobile JSON"
    )
    parser.add_argument("--source-id", default=DEFAULT_SOURCE_ID, help="Agent 2 Google Sheet ID ('2. Preprocessed Data')")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Agent 5 Kondratiev Destination Google Sheet ID")
    parser.add_argument("--processed-dir", default=str(BASE_DIR / "data" / "processed"), help="Agent 2 local CSV directory")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "kondratiev"), help="Agent 5 output directory")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Read existing local Agent 2 CSVs in data/processed/")
    parser.add_argument("--skip-external-fetch", action="store_true", help="Reuse cached external macro CSVs if available")
    parser.add_argument("--skip-upload", action="store_true", help="Save local CSVs & JSON only without uploading to Sheets")
    args = parser.parse_args()

    proc_dir = Path(args.processed_dir)
    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    if not args.skip_fetch:
        fetch_agent2_tabs(args.source_id, proc_dir, backend=args.backend)
    else:
        print(f"[1/6] Reading existing Agent 2 CSV outputs from {proc_dir}")

    for fn in ("Preprocessed_Data.csv", "Cross_Asset_Ratios.csv"):
        if not (proc_dir / fn).exists():
            raise FileNotFoundError(f"Missing {proc_dir / fn}. Run Agent 2 first or omit --skip-fetch.")

    prep_df = pd.read_csv(proc_dir / "Preprocessed_Data.csv")
    cross_df = pd.read_csv(proc_dir / "Cross_Asset_Ratios.csv")

    print("[2/6] Acquiring external long-horizon macro & market data (FRED + World Bank + Yahoo Finance)...")
    fred_df, fred_cat = fetch_or_load_fred_monthly(out_dir / "fred_macro_cache.csv", skip_external=args.skip_external_fetch)
    wb_df, wb_cat = fetch_or_load_worldbank(out_dir / "worldbank_macro_cache.csv", skip_external=args.skip_external_fetch)
    yf_df, yf_cat = fetch_or_load_yf_long_monthly(out_dir / "yf_monthly_cache.csv", skip_external=args.skip_external_fetch)
    ext_catalog = fred_cat + wb_cat + yf_cat

    print("[3/6] Running 康波涛动周期 Engine (Christiano-Fitzgerald Bandpass + Strictly Causal 4-Cycle Clock + FFT)...")
    eng = build_cycle_engine(fred_df, wb_df, yf_df, prep_df, cross_df)
    print(
        f"  Latest Month: {eng['latest_date']} | Resonance: {eng['latest_row']['Four_Cycle_Resonance']:+.1f} "
        f"({eng['latest_res_regime']}) | Kitchin: {eng['latest_kit_quad']}"
    )
    for c in eng["cycle_summary"]:
        print(
            f"    - {c['short_name']:18s}: Phase={c['phase']:22s} | CF_Z={c['cf_val']:+.2f} | "
            f"Causal_Lv={c['causal_level']:+.2f} | Mom={c['causal_mom']:+.2f} ({c['months_in_phase']}m)"
        )

    print("[4/6] Building all 9 analytical tabs, heatmaps, 10 native chart specs & mobile JSON...")
    four_df = build_four_cycles_timeseries_df(eng)
    long_df = build_longwave_100y_df(eng)
    comm_df = build_commodity_tech_df(eng)

    exec_rows = build_executive_summary(args.source_id, args.dest_id, eng, ext_catalog)
    clock_rows = build_cycle_clock_tab(eng)
    spectral_rows = build_spectral_tab(eng)
    rotation_rows = build_asset_rotation_tab(eng)
    catalog_rows = build_external_catalog_tab(ext_catalog, prep_df)
    dash_rows, dash_meta = build_visual_dashboard(eng, four_df, long_df, comm_df, spectral_rows)

    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_clock = out_dir / "Cycle_Clock_and_Diagnosis.csv"
    p_four = out_dir / "Four_Cycles_TimeSeries.csv"
    p_long = out_dir / "LongWave_100Y_History.csv"
    p_spec = out_dir / "Spectral_Cycle_Validation.csv"
    p_comm = out_dir / "Commodity_and_Tech_Supercycle.csv"
    p_rot = out_dir / "Asset_Rotation_Backtest.csv"
    p_cat = out_dir / "External_Data_Catalog.csv"

    save_rows_csv(exec_rows, p_exec)
    save_rows_csv(dash_rows, p_dash)
    save_rows_csv(clock_rows, p_clock)
    save_clean_csv(four_df, p_four, decimals=4)
    save_clean_csv(long_df, p_long, decimals=4)
    save_rows_csv(spectral_rows, p_spec)
    save_clean_csv(comm_df, p_comm, decimals=4)
    save_rows_csv(rotation_rows, p_rot)
    save_rows_csv(catalog_rows, p_cat)

    p_mobile = out_dir / "kondratiev_cycle.json"
    save_kondratiev_mobile_json(eng, p_mobile)
    print(f"  Saved mobile JSON: {p_mobile.name} ({p_mobile.stat().st_size / 1024:.1f} KB)")

    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, True),
        ("Cycle_Clock_and_Diagnosis", p_clock, False, True),
        ("Four_Cycles_TimeSeries", p_four, True, False),
        ("LongWave_100Y_History", p_long, True, False),
        ("Spectral_Cycle_Validation", p_spec, False, True),
        ("Commodity_and_Tech_Supercycle", p_comm, True, False),
        ("Asset_Rotation_Backtest", p_rot, False, True),
        ("External_Data_Catalog", p_cat, False, True),
    ]

    print("\n[5/6] === AGENT 5 KONDRATIEV CYCLE OUTPUT SUMMARY ===")
    total_cells = 0
    tab_rows_map: dict[str, list[list[str]]] = {}
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        nr = len(r_all)
        nc = max((len(r) for r in r_all), default=0)
        total_cells += nr * nc
        print(f"  {tname:30s}: {nr:5d} rows x {nc:2d} cols ({nr * nc:7,d} cells)")
    print(f"  Total Cells Across {len(tab_specs)} Tabs   : {total_cells:,} (limit: 10,000,000)")

    color_scales = build_color_scale_specs(tab_rows_map)
    chart_specs = build_chart_specs(dash_meta)
    print(f"  Planned Heatmap Color Scales : {len(color_scales)} gradient rules")
    print(f"  Planned Native Charts        : {len(chart_specs)} charts on Visual_Dashboard")

    if not args.skip_upload:
        publish_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
        print(f"\n[DONE] Agent 5 康波涛动周期 Analysis + Heatmaps + {len(chart_specs)} Charts published to Google Sheets!")
    else:
        print("\n[DONE] Agent 5 local Kondratiev analysis complete (--skip-upload specified).")


if __name__ == "__main__":
    main()
