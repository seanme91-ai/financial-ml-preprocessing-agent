"""
EconMoE-Net v5: Zero-Training 7-Input, 86-State Multi-Asset Macro + Sovereign Curve + Commodity FiLM Network (Agent 7).

Consumes:
  - Agent 2 (`2. Preprocessed Data`, Sheet ID: DEST_SHEET_ID):
      * `Preprocessed_Data` (34 major global assets incl. 15 commodities + 17 US FRED macro/env series +
        7-country sovereign yield curves: US, EA, UK, JP, CA, SG, CN + HK rates)
      * `Cross_Asset_Ratios` (US_Fiscal_Deficit_TTM_Pct_GDP, US_Trade_Balance_Pct_GDP, US_CapEx_Pct_GDP)
      * `ML_Ready_Dataset` (Physical spreads: 3-2-1 Crack, RBOB/ULSD, Soybean Crush, Soyoil/Soymeal, Soybeans/Corn)
  - Official Free External Feeds (cached under data/macro_regime/v4_cache/ & v5_cache/, zero API keys):
      * EIA Weekly Energy Inventories & Crude Trade Flows (Crude, Gasoline, Distillate, NatGas Storage, Exports/Imports)
      * USDA FAS PSD Global Balance Sheets (strictly lagged Stocks-to-Use for Corn, Wheat, Soybeans, Soyoil, Soymeal, Coffee, Sugar)
      * Yahoo Finance Futures Roll-Yield ETFs, Macro Stress (^VIX, ^VIX3M, ^MOVE, ^DJT, EEM) & Producer FX (BRL=X, CLP=X, AUDUSD=X)
      * BIS Monthly Broad Real Effective Exchange Rates (WS_EER, strictly lagged +1 month)
      * BIS Quarterly Private Non-Financial Credit % GDP (WS_TC, strictly lagged +2 quarters / 6 months -> China Credit Impulse)
      * Chicago Fed Weekly National Financial Conditions Index (NFCI & Credit subindex)

STRICT ZERO-HISTORICAL-TRAINING GUARANTEE:
  - Zero parameters in EconMoE-Net v5 are fitted, trained, or tuned on historical market data.
  - Pure macro-finance & commodity-finance first principles:
      * 7 pure US expected 1Y macro inputs -> 6 structural channels -> 7 canonical regimes -> 34 major global assets
      * 86 observable Environment States s_t:
          Block A (13): Bond Duration Convexity, Fiscal Dominance/FTPL, Credit/Vol Discount, Phillips Slack
          Block B (8): Treasury Vol (^MOVE), Equity VRP & VIX Inversion, 10Y Breakeven, Global Freight/Trade
          Block C (10): Futures Curve Expectations Hypothesis (252d Contango/Backwardation roll yield)
          Block D1 (12): Kaldor-Ezekiel 12M Cobweb Supply-Response + Stockout Convexity FiLM (EIA + USDA)
          Block D2 (6): Physical Processing, Joint-Product & Acreage Spreads (Crack, RBOB/ULSD, Brent-WTI, Crush, Oil/Meal, Soy/Corn)
          Block E1 (4): BIS REER PPP Mean Reversion (Rogoff 1996) + Dornbusch Overshooting Damping + Energy ToT
          Block E2 (3): Domar Debt Sustainability Gate (r_eff - g_nom) + Term-Premium Priced-In Saturation (US 10Y-3M & 30Y-10Y)
          Block E3 (0*): New Keynesian Convex AS / Okun's Law Output-Gap Gate on Stagflation_Shock (via UNRATE)
          Block E4 (1): Slow-Moving Fundamental Equity Valuation Anchor (Causal 10Y-Detrended Buffett Indicator: SPX / Nominal GDP)
          Block E5 (2): China Credit Impulse (Biggs-Mayer-Pick 2009, BIS 2Q-lagged) + China 10Y-2Y Sovereign Curve
          Block E6 (2): Minsky / Bernanke-Gertler Financial Accelerator for Stage-1 Forecaster (Chicago Fed NFCI & Credit)
          Block E7 (18): Commodity 10Y Real Marginal Production Cost Floor (15 commodities) + Producer-FX Pass-Through (BRL, CLP, AUD)
          Block E8 (7): International 7-Country Sovereign Yield Curves (EA/UK/JP/SG/CN 10Y-2Y Slopes + US-EA/JP/SG 2Y Carry & Fwd Gaps)

Outputs:
  - 7 formatted tabs + heatmap color scales + 8 native embedded charts published to:
    `MACRO_REGIME_SHEET_ID` (default: 1jpmg7qnrpGbpVBg4NHV8JNYoZXnYerFF-drJ695ujK8 — "7. Macro Regime Networks")
  - Compact `data/macro_regime/macro_regime.json` feed for mobile/downstream integration.
"""

from __future__ import annotations

import argparse
import csv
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
import zipfile
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd
from scipy import stats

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

DEFAULT_AGENT2_ID = (os.environ.get("DEST_SHEET_ID") or "").strip()
DEFAULT_DEST_ID = (os.environ.get("MACRO_REGIME_SHEET_ID") or "").strip()

SUBHEADER_TOKENS = {
    "Metric",
    "Scenario",
    "Asset",
    "Suite",
    "Model",
    "Rank",
    "Tab_Name",
    "Period",
    "Year_Step",
    "Channel",
    "Regime",
    "Input_Variable",
}


# =============================================================================
# 1. FORMATTING, I/O & GOOGLE SHEETS BACKEND UTILITIES
# =============================================================================


def fmt_num(val: Any, decimals: int = 2) -> Any:
    if val is None:
        return ""
    try:
        fv = float(val)
        if not math.isfinite(fv):
            return ""
        return round(fv, decimals)
    except (TypeError, ValueError):
        return ""


def normalize_rect(rows: list[list[Any]]) -> list[list[Any]]:
    if not rows:
        return rows
    width = max(len(r) for r in rows)
    return [r + [""] * (width - len(r)) for r in rows]


def save_rows_csv(rows: list[list[Any]], path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.writer(f)
        for r in rows:
            clean = [
                "" if (v is None or (isinstance(v, float) and not math.isfinite(v))) else v
                for v in r
            ]
            writer.writerow(clean)


def save_clean_csv(df: pd.DataFrame, path: Path, decimals: int = 3) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    out = df.copy()
    for col in out.columns:
        if pd.api.types.is_float_dtype(out[col]):
            out[col] = out[col].map(
                lambda x: "" if pd.isna(x) or not math.isfinite(float(x)) else round(float(x), decimals)
            )
    out.to_csv(path, index=False)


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
            headers={"Content-Type": "text/plain; charset=utf-8"},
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
                print(f"  [retry {attempt}/{max_retries - 1}] Apps Script ({action}) failed: {exc} — retrying in {wait_s}s...", flush=True)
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


def fetch_sheet_tab_to_csv(source_id: str, tab_name: str, out_csv: Path, backend: str) -> None:
    out_csv.parent.mkdir(parents=True, exist_ok=True)
    if backend == "webapp":
        all_rows: list[list[Any]] = []
        start_row = 1
        chunk = 1000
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
        resp = service.spreadsheets().values().get(spreadsheetId=source_id, range=f"'{tab_name}'").execute()
        save_rows_csv(resp.get("values", []), out_csv)
    else:
        run_cmd(["gsheets", "readonly", "export", source_id, str(out_csv), "--format", "csv", "--sheet", tab_name])


# =============================================================================
# 2. ECONMOE-NET V5 BASE: PURE-THEORY 7-INPUT WEIGHTS & ARCHITECTURE (0 TRAINED PARAMS)
# =============================================================================

MACRO_INPUT_NAMES: list[str] = [
    "g_M",            # 0: 1Y US M2 Money Growth (YoY %)
    "g_Y",            # 1: 1Y US Real GDP Growth (YoY %)
    "d_Fiscal_GDP",   # 2: 1Y Fiscal Deficit Impulse Delta((G - T)/GDP, pct pts)
    "d_Trade_GDP",    # 3: 1Y Trade Balance Change Delta((X - M)/GDP, pct pts)
    "d_pi_CPI",       # 4: 1Y CPI YoY Inflation Change Delta(pi, pct pts)
    "d_r_real",       # 5: 1Y 10Y TIPS Real Interest Rate Change Delta(r_real, pct pts)
    "d_CapEx_GDP",    # 6: 1Y Private Nonres CapEx/GDP Change Delta(I_CapEx/GDP, pct pts)
]

MACRO_INPUT_LABELS: dict[str, str] = {
    "g_M": "1Y US M2 Money Growth (g_M, YoY %)",
    "g_Y": "1Y US Real GDP Growth (g_Y, YoY %)",
    "d_Fiscal_GDP": "1Y Fiscal Deficit Impulse Delta((G-T)/GDP, % pts)",
    "d_Trade_GDP": "1Y Trade Balance Change Delta((X-M)/GDP, % pts)",
    "d_pi_CPI": "1Y CPI Inflation Change Delta(pi, % pts)",
    "d_r_real": "1Y 10Y Real Yield Change Delta(r_real, % pts)",
    "d_CapEx_GDP": "1Y Private CapEx/GDP Change Delta(I_CapEx/GDP, % pts)",
}

# Textbook US steady-state priors (NOT empirical sample means!)
# M2 steady-state growth ~5.5%, Real GDP steady-state ~2.2%, all 1Y first-differences = 0.0.
THEORY_MU_0 = np.array([5.5, 2.2, 0.0, 0.0, 0.0, 0.0, 0.0], dtype=np.float64)

# Textbook 1-year macro cycle unit scales (NOT empirical sample stds!)
THEORY_SIGMA_0 = np.array([4.0, 2.0, 2.0, 0.75, 1.5, 0.75, 0.60], dtype=np.float64)

CHANNEL_NAMES: list[str] = [
    "Real_Growth_Activity",      # h1: Real GDP + Private CapEx + US import absorption
    "Excess_Liquidity_Impulse",  # h2: Monetary overhang (g_M - g_Y) + real-rate easing
    "Inflation_Pressure",        # h3: CPI acceleration + nominal demand pressure
    "Policy_Tightening_Shock",   # h4: Real discount-rate & US monetary hawkish squeeze
    "Fiscal_Stimulus_Impulse",   # h5: Fiscal deficit expansion & twin-deficit thrust
    "USD_Monetary_Carry",        # h6: US real-rate, growth, trade & monetary carry advantage
]

REGIME_NAMES: list[str] = [
    "Goldilocks_Disinflation",   # R1: Solid GDP/CapEx + falling inflation + easing/benign real rates
    "Growth_Normalization",      # R2 (NEW): Strong GDP/CapEx + rising real rates + benign inflation ("Good Rate Rise")
    "Reflation_Boom",            # R3: Strong money & growth + rising inflation + fiscal support + contained real rates
    "Hawkish_Tightening",        # R4: Rising inflation + spiking real yields + shrinking M2 + widening US rate spreads
    "Stagflation_Shock",         # R5: Rising inflation + contracting GDP/CapEx + tight real conditions
    "Deflationary_Recession",    # R6: Contracting GDP/CapEx + falling inflation + import collapse + flight-to-safety
    "QE_Policy_Rescue",          # R7: Massive M2 & fiscal rescue + plunging real yields + stabilizing activity
]

REGIME_DESCRIPTIONS: dict[str, str] = {
    "Goldilocks_Disinflation": (
        "Disinflationary expansion: healthy real GDP and CapEx alongside cooling inflation and easing real rates. "
        "Earnings and valuation multiples expand together; equities (led by Nasdaq/US) and quality bonds rally."
    ),
    "Growth_Normalization": (
        "Growth-driven normalization ('Good Rate Rise'): robust real GDP and private CapEx push real yields higher "
        "while inflation stays contained. Equities (US, Cyclicals, Nikkei) and USD/JPY rally while Treasuries and Gold lag."
    ),
    "Reflation_Boom": (
        "Broad nominal reflation: ample M2 liquidity, fiscal thrust, and accelerating activity/inflation while real "
        "rates stay contained. Commodities (Oil, Copper, Silver, Gold), cyclicals, and global equities outperform; USD softens."
    ),
    "Hawkish_Tightening": (
        "Central-bank inflation fight: spiking real rates, contracting M2, and widening US policy spreads compress "
        "long-duration valuations across BOTH equities and bonds (positive stock-bond correlation); USD surges."
    ),
    "Stagflation_Shock": (
        "Supply-side stagflation: inflation accelerates while real GDP and private CapEx contract. Traditional 60/40 "
        "portfolios face simultaneous earnings and duration drag; energy, agriculture, and real assets outperform."
    ),
    "Deflationary_Recession": (
        "Risk-off deflationary bust: real GDP, CapEx, and inflation contract sharply while US imports collapse. "
        "Stock-bond correlation turns strongly negative: Treasuries (TLT/AGG), safe-haven USD, and JPY rally as risk assets plunge."
    ),
    "QE_Policy_Rescue": (
        "Liquidity-driven policy rescue: aggressive M2 expansion, fiscal stimulus, and plunging real discount rates "
        "flood financial markets. Gold, silver, equities, HY credit, and Treasuries rally while USD weakens."
    ),
}

REGIME_VOL_MULT = np.array([0.85, 0.95, 1.00, 1.25, 1.30, 1.45, 1.20], dtype=np.float64)


@dataclass(frozen=True)
class AssetSpecV2:
    name: str
    short_name: str
    asset_class: str
    unit: str            # "%" for 1Y price return, "bps" for 1Y yield change
    eq_drift: float      # Textbook steady-state 1Y ex-coupon/ex-div price drift
    base_vol_1y: float   # Textbook 1Y volatility
    # Direct structural skip weights on saturated 7 pure US macro inputs (60% amplitude budget):
    # [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx]
    w_direct: tuple[float, float, float, float, float, float, float]
    # Compact nonlinear regime expert mean offsets across the 7 regimes (40% amplitude budget):
    # [Goldilocks, Growth_Norm, Reflation, Hawkish, Stagflation, Defl_Recession, QE_Rescue]
    regime_alpha: tuple[float, float, float, float, float, float, float]
    # Compact channel sensitivity weights [h1_Growth, h2_ExcessLiq, h3_Infl, h4_Tight, h5_Fiscal, h6_USDCarry]
    channel_beta: tuple[float, float, float, float, float, float]


# All weights strictly constructed from economic & financial theory (0 trained params).
# Clean 60/40 amplitude budget encoding Growth Normalization, Stock-Bond Correlation Flip,
# Dollar Smile, Fixed-Income Duration, Fisher Eq, and UIP/Monetary Carry on 7 pure US inputs.
MAJOR_ASSETS_V2: list[AssetSpecV2] = [
    # --- US EQUITIES ---
    AssetSpecV2(
        name="S&P 500", short_name="S&P 500", asset_class="US Equity", unit="%",
        eq_drift=7.0, base_vol_1y=16.0,
        w_direct=(2.0, 5.0, 0.0, -1.0, -2.0, -2.5, 2.5),
        regime_alpha=(4.5, 5.5, 3.5, -5.5, -8.0, -13.0, 5.5),
        channel_beta=(3.5, 1.5, -1.0, -2.0, 0.0, 0.0),
    ),
    AssetSpecV2(
        name="Nasdaq Composite", short_name="Nasdaq", asset_class="US Equity", unit="%",
        eq_drift=9.0, base_vol_1y=21.0,
        w_direct=(3.2, 5.5, 0.0, -1.0, -2.5, -4.5, 3.0),
        regime_alpha=(6.5, 5.5, 4.0, -8.0, -10.5, -13.5, 8.0),
        channel_beta=(4.0, 2.5, -1.5, -3.5, 0.0, 0.0),
    ),
    AssetSpecV2(
        name="Dow Jones", short_name="Dow Jones", asset_class="US Equity", unit="%",
        eq_drift=6.0, base_vol_1y=15.0,
        w_direct=(1.6, 4.8, 0.0, -1.0, -1.5, -1.5, 2.5),
        regime_alpha=(3.5, 5.0, 4.0, -4.0, -6.5, -12.0, 4.5),
        channel_beta=(3.2, 1.2, -0.5, -1.5, 0.0, 0.0),
    ),
    # --- INTERNATIONAL EQUITIES ---
    AssetSpecV2(
        name="DAX", short_name="DAX (Germany)", asset_class="Intl Equity", unit="%",
        eq_drift=6.5, base_vol_1y=19.0,
        w_direct=(2.0, 5.0, 0.0, -1.2, -1.8, -2.6, 3.0),
        regime_alpha=(4.5, 5.0, 5.0, -5.5, -8.5, -14.5, 5.5),
        channel_beta=(3.8, 1.5, -0.8, -2.0, 0.0, -0.8),
    ),
    AssetSpecV2(
        name="FTSE 100", short_name="FTSE 100 (UK)", asset_class="Intl Equity", unit="%",
        eq_drift=3.5, base_vol_1y=15.0,
        w_direct=(1.5, 4.0, 0.0, -0.8, 0.4, -1.7, 2.0),
        regime_alpha=(3.0, 4.0, 4.5, -3.0, -3.5, -11.5, 4.0),
        channel_beta=(2.8, 1.2, 0.4, -1.2, 0.0, -0.4),
    ),
    AssetSpecV2(
        name="Nikkei 225", short_name="Nikkei 225 (Japan)", asset_class="Intl Equity", unit="%",
        eq_drift=5.0, base_vol_1y=20.0,
        # Export giant: rising US yields weaken JPY & boost exporter earnings (offsetting discount-rate drag)
        w_direct=(1.8, 4.8, 0.0, -1.0, 0.2, 0.8, 2.8),
        regime_alpha=(4.5, 7.0, 5.0, -2.5, -6.5, -14.5, 4.5),
        channel_beta=(3.5, 1.5, -0.3, -0.5, 0.0, 2.0),
    ),
    AssetSpecV2(
        name="Hang Seng", short_name="Hang Seng (HK)", asset_class="Intl Equity", unit="%",
        eq_drift=3.0, base_vol_1y=22.0,
        # USD-pegged HKMA directly imports US real-rate tightening
        w_direct=(3.0, 4.0, 0.0, -1.0, -1.0, -5.2, 2.0),
        regime_alpha=(4.5, 2.0, 6.0, -7.5, -8.5, -14.5, 7.0),
        channel_beta=(2.8, 2.5, -0.5, -3.5, 0.0, -1.8),
    ),
    AssetSpecV2(
        name="CSI 300", short_name="CSI 300 (China)", asset_class="Intl Equity", unit="%",
        eq_drift=4.0, base_vol_1y=25.0,
        w_direct=(2.8, 3.5, 0.0, -1.0, -0.5, -3.4, 1.8),
        regime_alpha=(3.5, 2.5, 5.5, -5.5, -6.5, -11.5, 6.5),
        channel_beta=(2.2, 2.2, -0.4, -2.5, 0.0, -1.2),
    ),
    AssetSpecV2(
        name="STI", short_name="STI (Singapore)", asset_class="Intl Equity", unit="%",
        eq_drift=3.0, base_vol_1y=16.0,
        w_direct=(1.8, 4.5, 0.0, -1.2, -0.5, -2.1, 2.2),
        regime_alpha=(3.5, 4.0, 4.8, -4.0, -6.0, -12.5, 5.0),
        channel_beta=(2.8, 1.5, -0.3, -1.5, 0.0, -0.6),
    ),
    # --- FIXED INCOME & CREDIT (Ex-Coupon ETF Price Returns => eq_drift ~ 0%) ---
    AssetSpecV2(
        name="US 20+Y Treasury (TLT)", short_name="US 20+Y Treasury (TLT)", asset_class="Fixed Income", unit="%",
        eq_drift=0.0, base_vol_1y=14.0,
        w_direct=(0.0, -1.5, -0.8, 0.6, -2.5, -8.0, -1.0),
        regime_alpha=(2.5, -5.5, -3.0, -6.0, -5.5, 7.5, 4.0),
        channel_beta=(-1.5, 0.5, -1.8, -4.0, -0.6, -0.5),
    ),
    AssetSpecV2(
        name="US Agg Bond (AGG)", short_name="US Agg Bond (AGG)", asset_class="Fixed Income", unit="%",
        eq_drift=0.0, base_vol_1y=5.5,
        w_direct=(0.0, -0.6, -0.3, 0.2, -1.0, -3.2, -0.4),
        regime_alpha=(1.0, -2.2, -1.2, -2.5, -2.2, 2.8, 1.8),
        channel_beta=(-0.5, 0.2, -0.7, -1.6, -0.2, -0.2),
    ),
    AssetSpecV2(
        name="US High Yield (HYG)", short_name="US High Yield (HYG)", asset_class="Fixed Income", unit="%",
        eq_drift=-0.5, base_vol_1y=10.0,
        w_direct=(1.2, 3.0, 0.0, -0.6, -0.8, -2.2, 1.5),
        regime_alpha=(2.5, 2.0, 2.2, -3.5, -4.8, -8.5, 4.0),
        channel_beta=(2.2, 1.2, -0.4, -1.8, 0.0, 0.0),
    ),
    # --- COMMODITIES (15 GLOBAL PHYSICAL COMMODITIES: METALS, ENERGY, AGRI, SOFTS) ---
    AssetSpecV2(
        name="Gold (USD/oz)", short_name="Gold", asset_class="Commodity (Metals)", unit="%",
        eq_drift=4.0, base_vol_1y=15.0,
        w_direct=(2.8, -0.5, 1.5, 0.2, 2.8, -5.6, -0.4),
        regime_alpha=(1.5, -4.0, 4.5, -3.0, 5.5, 3.5, 7.5),
        channel_beta=(-0.5, 2.2, 2.2, -3.5, 1.2, -1.0),
    ),
    AssetSpecV2(
        name="Silver (USD/oz)", short_name="Silver", asset_class="Commodity (Metals)", unit="%",
        eq_drift=4.0, base_vol_1y=26.0,
        w_direct=(3.8, 2.0, 1.5, -0.4, 3.5, -6.7, 1.8),
        regime_alpha=(2.5, -2.0, 8.5, -5.5, 4.0, -3.5, 10.0),
        channel_beta=(2.0, 3.0, 2.5, -4.2, 1.2, -1.0),
    ),
    AssetSpecV2(
        name="Copper (USD/lb)", short_name="Copper", asset_class="Commodity (Metals)", unit="%",
        eq_drift=2.5, base_vol_1y=24.0,
        w_direct=(3.0, 6.0, 1.0, -1.5, 3.8, -3.4, 4.5),
        regime_alpha=(3.5, 4.5, 9.5, -3.5, 1.5, -15.5, 7.0),
        channel_beta=(5.0, 2.5, 2.5, -2.5, 1.0, -1.2),
    ),
    AssetSpecV2(
        name="WTI Crude (USD/bbl)", short_name="WTI Crude Oil", asset_class="Commodity (Energy)", unit="%",
        eq_drift=1.5, base_vol_1y=32.0,
        w_direct=(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8),
        regime_alpha=(1.5, 5.5, 11.0, 1.5, 10.0, -18.0, 5.0),
        channel_beta=(4.8, 2.0, 5.5, -1.2, 1.0, -0.5),
    ),
    AssetSpecV2(
        name="Brent Crude (USD/bbl)", short_name="Brent Crude", asset_class="Commodity (Energy)", unit="%",
        eq_drift=1.8, base_vol_1y=31.0,
        w_direct=(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8),
        regime_alpha=(1.5, 5.5, 11.5, 1.5, 10.5, -18.0, 5.5),
        channel_beta=(4.8, 2.0, 5.6, -1.2, 1.0, -0.8),
    ),
    AssetSpecV2(
        name="RBOB Gasoline (USD/gal)", short_name="RBOB Gasoline", asset_class="Commodity (Energy)", unit="%",
        eq_drift=1.8, base_vol_1y=33.0,
        w_direct=(2.4, 6.8, 1.0, -1.2, 7.0, -1.5, 3.2),
        regime_alpha=(2.0, 6.0, 11.0, 1.0, 8.5, -17.5, 5.0),
        channel_beta=(5.0, 2.0, 5.2, -1.2, 1.0, -0.5),
    ),
    AssetSpecV2(
        name="Heating Oil (USD/gal)", short_name="Heating Oil (ULSD)", asset_class="Commodity (Energy)", unit="%",
        eq_drift=1.8, base_vol_1y=32.0,
        w_direct=(2.4, 6.5, 1.0, -1.4, 7.2, -1.5, 4.0),
        regime_alpha=(1.5, 6.0, 11.5, 1.5, 9.5, -17.5, 5.0),
        channel_beta=(5.0, 1.8, 5.4, -1.2, 1.0, -0.6),
    ),
    AssetSpecV2(
        name="Natural Gas (USD/MMBtu)", short_name="Natural Gas", asset_class="Commodity (Energy)", unit="%",
        eq_drift=0.0, base_vol_1y=45.0,
        w_direct=(1.0, 2.5, 0.5, -0.4, 4.5, -0.8, 1.8),
        regime_alpha=(0.0, 2.0, 6.5, 0.0, 7.5, -9.0, 2.5),
        channel_beta=(1.8, 0.8, 3.2, -0.6, 0.5, -0.2),
    ),
    AssetSpecV2(
        name="Corn (USc/bu)", short_name="Corn (Agri)", asset_class="Commodity (Agri)", unit="%",
        eq_drift=1.5, base_vol_1y=25.0,
        w_direct=(2.2, 2.0, 0.8, -0.4, 5.5, -1.8, 1.2),
        regime_alpha=(0.5, 1.5, 7.5, -0.5, 7.5, -8.0, 4.5),
        channel_beta=(1.5, 1.8, 4.0, -1.2, 0.8, -0.5),
    ),
    AssetSpecV2(
        name="Wheat (USc/bu)", short_name="Wheat", asset_class="Commodity (Agri)", unit="%",
        eq_drift=1.5, base_vol_1y=28.0,
        w_direct=(2.0, 1.5, 0.8, -0.5, 5.8, -1.5, 0.8),
        regime_alpha=(0.0, 1.0, 7.5, -0.5, 8.0, -7.5, 4.5),
        channel_beta=(1.2, 1.8, 4.2, -1.0, 0.8, -0.8),
    ),
    AssetSpecV2(
        name="Soybeans (USc/bu)", short_name="Soybeans", asset_class="Commodity (Agri)", unit="%",
        eq_drift=1.8, base_vol_1y=24.0,
        w_direct=(2.2, 3.2, 0.8, -0.8, 5.2, -1.8, 1.8),
        regime_alpha=(1.0, 2.5, 8.0, -1.0, 6.5, -9.5, 5.0),
        channel_beta=(2.5, 1.8, 3.8, -1.2, 0.8, -0.9),
    ),
    AssetSpecV2(
        name="Soybean Oil (USc/lb)", short_name="Soybean Oil", asset_class="Commodity (Agri)", unit="%",
        eq_drift=1.8, base_vol_1y=28.0,
        w_direct=(2.4, 4.0, 0.8, -0.9, 6.2, -1.8, 2.4),
        regime_alpha=(1.0, 3.5, 9.5, -0.5, 8.0, -12.0, 5.5),
        channel_beta=(3.2, 2.0, 4.6, -1.2, 0.8, -0.8),
    ),
    AssetSpecV2(
        name="Soybean Meal (USD/st)", short_name="Soybean Meal", asset_class="Commodity (Agri)", unit="%",
        eq_drift=1.8, base_vol_1y=27.0,
        w_direct=(2.0, 2.6, 0.7, -0.7, 4.5, -1.6, 1.4),
        regime_alpha=(1.0, 2.0, 7.0, -1.0, 5.5, -8.5, 4.5),
        channel_beta=(2.0, 1.6, 3.2, -1.1, 0.7, -0.8),
    ),
    AssetSpecV2(
        name="Coffee (USc/lb)", short_name="Coffee", asset_class="Commodity (Softs)", unit="%",
        eq_drift=1.5, base_vol_1y=31.0,
        w_direct=(2.6, 2.8, 0.8, -0.8, 4.8, -2.4, 1.2),
        regime_alpha=(1.5, 2.0, 7.5, -2.0, 4.5, -8.5, 5.5),
        channel_beta=(2.2, 2.2, 3.4, -1.5, 0.8, -1.0),
    ),
    AssetSpecV2(
        name="Sugar (USc/lb)", short_name="Sugar", asset_class="Commodity (Softs)", unit="%",
        eq_drift=1.5, base_vol_1y=30.0,
        w_direct=(2.4, 3.2, 0.8, -0.8, 5.8, -2.2, 1.6),
        regime_alpha=(1.0, 2.5, 8.5, -1.0, 6.5, -9.5, 5.5),
        channel_beta=(2.6, 2.0, 4.2, -1.3, 0.8, -1.0),
    ),
    # --- MAJOR FX (Re-anchored on US Real Rates/CPI/M2/Growth + Observable E1 PPP & E8 2Y Curves) ---
    AssetSpecV2(
        name="DXY", short_name="US Dollar Index (DXY)", asset_class="FX", unit="%",
        eq_drift=0.0, base_vol_1y=8.0,
        w_direct=(-1.6, 1.1, -0.4, 0.3, 0.8, 3.4, 0.4),
        regime_alpha=(-1.5, 1.8, -2.8, 2.8, 1.8, 4.5, -3.0),
        channel_beta=(0.5, -1.2, 0.2, 1.5, -0.5, 2.2),
    ),
    AssetSpecV2(
        name="EUR/USD", short_name="EUR/USD", asset_class="FX", unit="%",
        eq_drift=0.0, base_vol_1y=9.0,
        w_direct=(1.8, -0.8, 0.4, -0.3, -0.9, -3.5, -0.2),
        regime_alpha=(1.8, -1.5, 3.0, -3.2, -2.2, -4.5, 3.0),
        channel_beta=(0.0, 1.4, -0.2, -1.8, 0.5, -2.5),
    ),
    AssetSpecV2(
        name="USD/JPY", short_name="USD/JPY", asset_class="FX", unit="%",
        eq_drift=0.0, base_vol_1y=10.5,
        w_direct=(-1.0, 1.8, 0.0, -0.4, 1.4, 5.0, 1.0),
        regime_alpha=(1.0, 4.0, 1.5, 4.5, 2.0, -5.5, -2.5),
        channel_beta=(1.2, -0.6, 0.6, 2.8, 0.0, 2.5),
    ),
    AssetSpecV2(
        name="USD/SGD", short_name="USD/SGD", asset_class="FX", unit="%",
        eq_drift=-0.3, base_vol_1y=5.0,
        w_direct=(-0.9, 0.3, -0.2, 0.2, 0.4, 1.8, -0.2),
        regime_alpha=(-1.0, 0.5, -1.8, 1.8, 1.0, 2.8, -1.8),
        channel_beta=(-0.2, -0.7, 0.1, 1.0, -0.2, 1.2),
    ),
    # --- US SOVEREIGN YIELDS (1Y Change in Basis Points) ---
    AssetSpecV2(
        name="US 2Y Yield (pct)", short_name="US 2Y Yield (bps)", asset_class="Sovereign Yield", unit="bps",
        eq_drift=0.0, base_vol_1y=115.0,
        w_direct=(-16.0, 28.0, 5.0, -6.0, 50.0, 62.0, 14.0),
        regime_alpha=(-12.0, 42.0, 22.0, 62.0, 35.0, -78.0, -45.0),
        channel_beta=(18.0, -12.0, 25.0, 38.0, 4.0, 22.0),
    ),
    AssetSpecV2(
        name="US 10Y Yield (pct)", short_name="US 10Y Yield (bps)", asset_class="Sovereign Yield", unit="bps",
        eq_drift=0.0, base_vol_1y=95.0,
        w_direct=(-5.0, 16.0, 8.0, -5.0, 30.0, 64.0, 10.0),
        regime_alpha=(-10.0, 38.0, 20.0, 45.0, 32.0, -55.0, -32.0),
        channel_beta=(12.0, -5.0, 18.0, 32.0, 8.0, 10.0),
    ),
    AssetSpecV2(
        name="US 30Y Yield (pct)", short_name="US 30Y Yield (bps)", asset_class="Sovereign Yield", unit="bps",
        eq_drift=0.0, base_vol_1y=85.0,
        w_direct=(-2.0, 12.0, 11.0, -4.0, 25.0, 56.0, 8.0),
        regime_alpha=(-8.0, 30.0, 18.0, 36.0, 30.0, -45.0, -24.0),
        channel_beta=(10.0, -3.0, 16.0, 26.0, 11.0, 6.0),
    ),
]


# Layer 1: W_chan (6 channels x 7 pure US macro inputs)
# Columns: [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx]
W_CHAN_V2 = np.array(
    [
        # h1: Real_Growth_Activity (+g_Y, +CapEx, -Trade/import surge)
        [ 0.05,  0.65,  0.00, -0.20,  0.00,  0.00,  0.45],
        # h2: Excess_Liquidity_Impulse (+g_M - g_Y overhang, -r_real, +Fiscal)
        [ 0.70, -0.30,  0.15,  0.00, -0.05, -0.30,  0.00],
        # h3: Inflation_Pressure (+CPI, +g_M, +Fiscal)
        [ 0.15,  0.10,  0.10,  0.00,  0.85,  0.00,  0.05],
        # h4: Policy_Tightening_Shock (+r_real, +CPI, -g_M)
        [-0.30,  0.00,  0.00,  0.00,  0.30,  0.80,  0.00],
        # h5: Fiscal_Stimulus_Impulse (+Fiscal, +g_M, -Trade)
        [ 0.15,  0.00,  0.85, -0.15,  0.00,  0.00,  0.00],
        # h6: USD_Monetary_Carry (+r_real, +g_Y, -g_M, +Trade, +CPI, -Fiscal, +CapEx)
        [-0.30,  0.25, -0.10,  0.15,  0.15,  0.75,  0.10],
    ],
    dtype=np.float64,
)

# Layer 2: Regime Attention Prototypes (7 regimes)
# W_gate_h (7 x 6): [Growth, ExcessLiq, Inflation, Tightening, Fiscal, USDCarry]
_RAW_W_GATE_H = np.array(
    [
        # R1: Goldilocks_Disinflation (Growth+, Liq mild+, Infl--, Tight--)
        [ 0.60,  0.25, -0.70, -0.55, -0.10, -0.10],
        # R2: Growth_Normalization (Growth+++, Liq-, Infl-, Tight+, USDCarry++)
        [ 0.85, -0.30, -0.40,  0.45, -0.15,  0.60],
        # R3: Reflation_Boom (Growth+, Liq++, Infl++, Tight-, Fiscal+)
        [ 0.50,  0.60,  0.70, -0.45,  0.40, -0.25],
        # R4: Hawkish_Tightening (Growth flat/mild+, Liq--, Infl++, Tight+++, USDCarry++)
        [ 0.10, -0.70,  0.60,  0.90, -0.25,  0.65],
        # R5: Stagflation_Shock (Growth---, Liq-, Infl+++, Tight+)
        [-0.80, -0.25,  0.85,  0.45,  0.05,  0.15],
        # R6: Deflationary_Recession (Growth---, Liq neutral, Infl---, Tight--, Fiscal+)
        [-0.95,  0.00, -0.80, -0.45,  0.35, -0.20],
        # R7: QE_Policy_Rescue (Growth-, Liq+++, Infl-, Tight---, Fiscal+++)
        [-0.25,  0.90, -0.35, -0.75,  0.80, -0.55],
    ],
    dtype=np.float64,
)

# W_gate_x (7 x 7): [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx]
_RAW_W_GATE_X = np.array(
    [
        # R1: Goldilocks
        [ 0.15,  0.45, -0.10, -0.10, -0.60, -0.45,  0.45],
        # R2: Growth_Normalization ("Good Rate Rise")
        [-0.15,  0.75, -0.15, -0.20, -0.35,  0.65,  0.55],
        # R3: Reflation_Boom
        [ 0.55,  0.45,  0.35, -0.20,  0.60, -0.35,  0.40],
        # R4: Hawkish_Tightening
        [-0.60,  0.05, -0.25,  0.00,  0.50,  0.80,  0.05],
        # R5: Stagflation_Shock
        [-0.20, -0.70,  0.00,  0.10,  0.80,  0.35, -0.55],
        # R6: Deflationary_Recession
        [-0.10, -0.90,  0.30,  0.45, -0.70, -0.40, -0.65],
        # R7: QE_Policy_Rescue
        [ 0.85, -0.25,  0.75,  0.10, -0.30, -0.65, -0.15],
    ],
    dtype=np.float64,
)

_COMB_GATE = np.hstack([_RAW_W_GATE_H, _RAW_W_GATE_X])
_GATE_NORMS = np.linalg.norm(_COMB_GATE, axis=1, keepdims=True)
W_GATE_H_V2 = _RAW_W_GATE_H / _GATE_NORMS
W_GATE_X_V2 = _RAW_W_GATE_X / _GATE_NORMS

# Mild equilibrium prior favoring normal expansion when all macro shocks are zero
B_GATE_V2 = np.array([0.15, 0.10, 0.05, 0.00, -0.10, -0.10, -0.10], dtype=np.float64)
REGIME_TEMPERATURE_V2 = 0.70


class EconMoENetV2:
    """
    Zero-Training Economic Knowledge-Encoded Mixture-of-Experts Neural Network (v2).
    9 Macro Inputs -> 6 Economic Channel Neurons -> 7 Softmax Regimes -> 24 Major Global Assets.
    """

    def __init__(
        self,
        temperature: float = REGIME_TEMPERATURE_V2,
        saturation_limit: float = 2.5,
        enable_regime_gating: bool = True,
    ) -> None:
        self.temperature = float(temperature)
        self.saturation_limit = float(saturation_limit)
        self.enable_regime_gating = bool(enable_regime_gating)

        self.input_names = list(MACRO_INPUT_NAMES)
        self.channel_names = list(CHANNEL_NAMES)
        self.regime_names = list(REGIME_NAMES)
        self.assets = list(MAJOR_ASSETS_V2)

        self.mu_0 = THEORY_MU_0.copy()
        self.sigma_0 = THEORY_SIGMA_0.copy()
        self.W_chan = W_CHAN_V2.copy()
        self.W_gate_h = W_GATE_H_V2.copy()
        self.W_gate_x = W_GATE_X_V2.copy()
        self.b_gate = B_GATE_V2.copy()

        self.alpha_eq = np.array([a.eq_drift for a in self.assets], dtype=np.float64)
        self.W_direct = np.array([a.w_direct for a in self.assets], dtype=np.float64)
        self.M_regime = np.array([a.regime_alpha for a in self.assets], dtype=np.float64)
        self.V_chan = np.array([a.channel_beta for a in self.assets], dtype=np.float64)
        self.base_vol = np.array([a.base_vol_1y for a in self.assets], dtype=np.float64)

        # Regime-modulated channel intensity tensor (7, M, 6)
        # Modest 0.85x-1.25x state-dependent scaling (disciplined amplitude budget)
        regime_channel_amp = np.array(
            [
                [1.00, 1.00, 0.85, 0.85, 0.85, 0.90],  # Goldilocks
                [1.15, 0.90, 0.85, 0.95, 0.90, 1.15],  # Growth_Normalization
                [1.10, 1.20, 1.15, 0.85, 1.10, 1.00],  # Reflation_Boom
                [0.90, 1.10, 1.15, 1.25, 0.90, 1.20],  # Hawkish_Tightening
                [1.15, 0.95, 1.25, 1.10, 0.90, 1.00],  # Stagflation_Shock
                [1.25, 1.00, 1.10, 0.85, 1.05, 1.05],  # Deflationary_Recession
                [0.90, 1.25, 0.90, 1.15, 1.20, 1.10],  # QE_Policy_Rescue
            ],
            dtype=np.float64,
        )
        self.V_experts = regime_channel_amp[:, None, :] * self.V_chan[None, :, :]

    @staticmethod
    def _softmax(logits: np.ndarray) -> np.ndarray:
        shifted = logits - np.max(logits, axis=-1, keepdims=True)
        ex = np.exp(shifted)
        return ex / np.sum(ex, axis=-1, keepdims=True)

    def _to_array(self, x: np.ndarray | list[float] | dict[str, float]) -> tuple[np.ndarray, bool]:
        if isinstance(x, dict):
            # Allow convenient Agent-6 6-variable dict (auto-expands gM_minus_gY with steady-state g_Y=2.2)
            d = dict(x)
            if "g_M" not in d and "gM_minus_gY" in d:
                gy = float(d.get("g_Y", 2.2))
                d["g_Y"] = gy
                d["g_M"] = gy + float(d["gM_minus_gY"])
            vec = np.array([float(d.get(k, self.mu_0[i])) for i, k in enumerate(self.input_names)], dtype=np.float64)
            return vec[None, :], True
        arr = np.asarray(x, dtype=np.float64)
        if arr.ndim == 1:
            if arr.shape[0] not in (len(self.input_names), 9):
                raise ValueError(f"Expected {len(self.input_names)} macro inputs, got {arr.shape}")
            return arr[:len(self.input_names)][None, :], True
        if arr.ndim == 2 and arr.shape[1] in (len(self.input_names), 9):
            return arr[:, :len(self.input_names)], False
        raise ValueError(f"Expected shape (7,) or (N, 7), got {arr.shape}")

    def forward(self, x: np.ndarray | list[float] | dict[str, float]) -> dict[str, Any]:
        X, was_single = self._to_array(x)
        n = X.shape[0]

        # Layer 0: Textbook Standardization + Smooth Saturation
        z = (X - self.mu_0[None, :]) / self.sigma_0[None, :]
        L = self.saturation_limit
        x_tilde = L * np.tanh(z / L)

        # Layer 1: 6 Correlated Structural Transmission Channels (condition # ~9.8)
        h = np.tanh(x_tilde @ self.W_chan.T)  # (N, 6)

        # Layer 2: 7-Regime Softmax Attention Gate
        logits = (h @ self.W_gate_h.T + x_tilde @ self.W_gate_x.T + self.b_gate[None, :]) / self.temperature
        if self.enable_regime_gating:
            probs = self._softmax(logits)
        else:
            probs = np.full((n, len(self.regime_names)), 1.0 / len(self.regime_names), dtype=np.float64)

        ent = -np.sum(probs * np.log(np.clip(probs, 1e-12, 1.0)), axis=1)
        conf = 1.0 - ent / math.log(len(self.regime_names))

        # Layer 3: Amplitude-Budgeted Mixture-of-Experts + Direct Structural Skip
        expert_chan = np.einsum("kmc,nc->nkm", self.V_experts, h)       # (N, 7, M)
        expert_total = self.M_regime.T[None, :, :] + expert_chan        # (N, 7, M)

        if self.enable_regime_gating:
            comp_moe = np.einsum("nk,nkm->nm", probs, expert_total)     # (N, M)
        else:
            comp_moe = h @ self.V_chan.T                                # (N, M)

        comp_direct = x_tilde @ self.W_direct.T                         # (N, M)
        comp_eq = np.broadcast_to(self.alpha_eq[None, :], (n, len(self.assets))).copy()
        pred_returns = comp_eq + comp_direct + comp_moe

        vol_mult = probs @ REGIME_VOL_MULT
        implied_vol = vol_mult[:, None] * self.base_vol[None, :]

        out = {
            "x_raw": X,
            "x_norm": x_tilde,
            "channels": h,
            "regime_logits": logits,
            "regime_probs": probs,
            "regime_confidence": conf,
            "pred_returns": pred_returns,
            "comp_equilibrium": comp_eq,
            "comp_direct": comp_direct,
            "comp_regime_moe": comp_moe,
            "implied_vol_1y": implied_vol,
        }
        if was_single:
            return {k: v[0] for k, v in out.items()}
        return out

    def diagnose_scenario(self, x: np.ndarray | list[float] | dict[str, float]) -> dict[str, Any]:
        res = self.forward(x)
        probs = res["regime_probs"]
        order = np.argsort(probs)[::-1]
        top_i, sec_i = int(order[0]), int(order[1])
        primary = self.regime_names[top_i]
        secondary = self.regime_names[sec_i]

        asset_forecasts = []
        for j, a in enumerate(self.assets):
            pred = float(res["pred_returns"][j])
            vol = float(res["implied_vol_1y"][j])
            if a.unit == "bps":
                stance = "Yields Up" if pred >= 25.0 else ("Yields Down" if pred <= -25.0 else "Neutral")
            else:
                z_sig = pred / max(1.0, vol)
                stance = "Overweight" if z_sig >= 0.45 else ("Underweight" if z_sig <= -0.35 else "Neutral")
            asset_forecasts.append(
                {
                    "asset": a.name,
                    "short_name": a.short_name,
                    "asset_class": a.asset_class,
                    "unit": a.unit,
                    "expected_1y": round(pred, 2),
                    "band_low_1y": round(pred - 0.674 * vol, 2),
                    "band_high_1y": round(pred + 0.674 * vol, 2),
                    "equilibrium": round(float(res["comp_equilibrium"][j]), 2),
                    "direct_structural": round(float(res["comp_direct"][j]), 2),
                    "regime_moe": round(float(res["comp_regime_moe"][j]), 2),
                    "implied_vol_1y": round(vol, 2),
                    "stance": stance,
                }
            )

        return {
            "inputs": {k: round(float(res["x_raw"][i]), 3) for i, k in enumerate(self.input_names)},
            "channels": {k: round(float(res["channels"][i]), 3) for i, k in enumerate(self.channel_names)},
            "primary_regime": primary,
            "primary_prob_pct": round(float(probs[top_i] * 100.0), 1),
            "secondary_regime": secondary,
            "secondary_prob_pct": round(float(probs[sec_i] * 100.0), 1),
            "regime_confidence": round(float(res["regime_confidence"]), 3),
            "regime_probabilities_pct": {
                self.regime_names[k]: round(float(probs[k] * 100.0), 1)
                for k in range(len(self.regime_names))
            },
            "narrative": REGIME_DESCRIPTIONS[primary],
            "asset_forecasts": asset_forecasts,
        }

    def predict_trajectory(
        self,
        macro_path: list[dict[str, float]] | np.ndarray,
        persistence_lambda: float = 0.25,
    ) -> list[dict[str, Any]]:
        """Zero-trained gated macro persistence cell for multi-year scenario paths [Year 1, Year 2, ...]."""
        if isinstance(macro_path, list) and len(macro_path) > 0 and isinstance(macro_path[0], dict):
            X_seq = np.vstack([self._to_array(step)[0] for step in macro_path])
        else:
            X_seq = np.asarray(macro_path, dtype=np.float64)
            if X_seq.ndim == 1:
                X_seq = X_seq[None, :]

        # Economic carryover weights per variable (monetary & inflation overhangs persist more than trade/fiscal)
        gate_carry = persistence_lambda * np.array([0.80, 0.55, 0.40, 0.25, 0.75, 0.50, 0.55], dtype=np.float64)
        state = np.zeros(len(self.input_names), dtype=np.float64)
        outputs = []
        for yr_idx, x_t in enumerate(X_seq, start=1):
            x_eff = self.mu_0 + (x_t - self.mu_0) + gate_carry * state
            diag = self.diagnose_scenario(x_eff)
            diag["year_step"] = yr_idx
            diag["raw_year_inputs"] = {k: round(float(x_t[i]), 3) for i, k in enumerate(self.input_names)}
            outputs.append(diag)
            state = (1.0 - persistence_lambda) * (x_t - self.mu_0) + persistence_lambda * state
        return outputs

    def parameter_summary(self) -> dict[str, Any]:
        n_norm = self.mu_0.size + self.sigma_0.size
        n_l1 = self.W_chan.size
        n_l2 = self.W_gate_h.size + self.W_gate_x.size + self.b_gate.size
        n_l3 = self.alpha_eq.size + self.W_direct.size + self.M_regime.size + self.V_experts.size
        return {
            "architecture": "EconMoE-Net v2 (4-Layer Residual 7-Regime Economic Mixture-of-Experts)",
            "input_dim": len(self.input_names),
            "channel_neurons": len(self.channel_names),
            "regime_experts": len(self.regime_names),
            "output_assets": len(self.assets),
            "total_theory_parameters": int(n_norm + n_l1 + n_l2 + n_l3),
            "historically_trained_parameters": 0,
        }


# =============================================================================
# 2B. ECONMOE-NET V5: 86-STATE MACRO + SOVEREIGN CURVE + COMMODITY FiLM & STAGE-1 FIN-ACCEL
# =============================================================================

COMMODITY_REAL_COST_MAP: list[tuple[str, str, bool]] = [
    ("z10y_real_gold", "Gold (USD/oz)", True),
    ("z10y_real_silver", "Silver (USD/oz)", True),
    ("z10y_real_copper", "Copper (USD/lb)", False),
    ("z10y_real_wti", "WTI Crude (USD/bbl)", False),
    ("z10y_real_brent", "Brent Crude (USD/bbl)", False),
    ("z10y_real_rbob", "RBOB Gasoline (USD/gal)", False),
    ("z10y_real_ulsd", "Heating Oil (USD/gal)", False),
    ("z10y_real_natgas", "Natural Gas (USD/MMBtu)", False),
    ("z10y_real_corn", "Corn (USc/bu)", False),
    ("z10y_real_wheat", "Wheat (USc/bu)", False),
    ("z10y_real_soybeans", "Soybeans (USc/bu)", False),
    ("z10y_real_soyoil", "Soybean Oil (USc/lb)", False),
    ("z10y_real_soymeal", "Soybean Meal (USD/st)", False),
    ("z10y_real_coffee", "Coffee (USc/lb)", False),
    ("z10y_real_sugar", "Sugar (USc/lb)", False),
]

ENV_STATE_NAMES: list[str] = [
    # Block A (0..12): v3 Core Macro & Rates States
    "y10y_level",            # 0: US 10Y Nominal Yield (%) -> Bond Modified Duration Convexity
    "r_real_level",          # 1: US 10Y TIPS Real Yield (%) -> Equity valuation competition
    "curve_10y_2y",          # 2: US 10Y - 2Y Slope (% pts) -> Stage-1 growth signal
    "curve_10y_ff",          # 3: US 10Y - Fed Funds Spread (% pts) -> Stage-1 policy stance
    "cpi_level",             # 4: US CPI YoY Level (%) -> Stage-1 Taylor Rule inflation gap
    "fiscal_def_level",      # 5: US TTM Fiscal Deficit (% GDP) -> Fiscal Dominance
    "us_ecb_carry",          # 6: Fed Funds - ECB Rate (% pts) -> Forward policy-gap reference
    "us_boj_carry",          # 7: Fed Funds - BOJ Rate (% pts) -> Forward policy-gap reference
    "vol21d_spx",            # 8: SPX 21d Annualized Vol (%) -> Valuation / Fear discount
    "z252_hyg_tlt",          # 9: Causal 252d Z-Score of HYG/TLT -> Credit stress discount
    "debt_to_gdp",           # 10: US Federal Debt (% GDP, GFDEGDQ188S) -> Fiscal Dominance
    "unrate",                # 11: US Unemployment Rate (%, UNRATE) -> Phillips Slack & Convex AS Gate
    "hy_oas",                # 12: US HY Credit Spread (%, BAMLH0A0HYM2) -> Credit Risk Premium
    # Block B (13..20): Expanded Macro Financial & Global Trade States
    "vix_level",             # 13: CBOE ^VIX 30D Implied Vol (%)
    "vix_term_ratio",        # 14: ^VIX / ^VIX3M Term Structure (>1.0 = panic backwardation)
    "vrp_spx",               # 15: Equity Variance Risk Premium (^VIX - RV21, vol pts)
    "move_level",            # 16: ICE BofA ^MOVE Treasury Bond Implied Volatility
    "breakeven_10y",         # 17: Market-Implied 10Y Breakeven Inflation (y10Y - DFII10, %)
    "freight_rel_mom",       # 18: 63d log-return(^DJT / ^GSPC) (%) -> Dow Theory Freight Cycle
    "global_em_rel_mom",     # 19: 63d log-return(EEM / ^GSPC) (%) -> Global EM Cycle
    "us_trade_yoy",          # 20: Avg(US Exports YoY, US Imports YoY) (%) -> Real Trade Volume
    # Block C (21..30): Commodity Futures Term Structure (Pure Annualized 252d Roll Yield)
    "roll_wti",              # 21: USO vs CL=F - FF (+ = Backwardation, - = Contango)
    "roll_brent",            # 22: BNO vs BZ=F - FF
    "roll_natgas",           # 23: UNG vs NG=F - FF
    "roll_rbob",             # 24: UGA vs RB=F - FF
    "roll_ulsd_proxy",       # 25: 0.6*roll_wti + 0.4*roll_rbob
    "roll_corn",             # 26: CORN vs ZC=F - FF
    "roll_wheat",            # 27: WEAT vs ZW=F - FF
    "roll_soybeans",         # 28: SOYB vs ZS=F - FF
    "roll_sugar",            # 29: CANE vs SB=F - FF
    "roll_dba",              # 30: DBA vs Agri Futures - FF
    # Block D1 (31..42): Physical Storage & Trade Flows (EIA Weekly + USDA Global STU)
    "inv_dev_crude",         # 31: EIA Commercial Crude Stocks % dev vs 5Y seasonal avg
    "inv_dev_gasoline",      # 32: EIA Motor Gasoline Stocks % dev vs 5Y seasonal avg
    "inv_dev_distillate",    # 33: EIA Distillate/ULSD Stocks % dev vs 5Y seasonal avg
    "inv_dev_natgas",        # 34: EIA Lower-48 NatGas Working Storage % dev vs 5Y seasonal avg
    "eia_crude_net_exp_chg", # 35: EIA US Crude Net Exports (Exp - Imp) 1Y change (Mbbl/d)
    "stu_dev_corn",          # 36: USDA World Corn Stocks-to-Use dev vs 5Y avg (% pts)
    "stu_dev_wheat",         # 37: USDA World Wheat Stocks-to-Use dev vs 5Y avg (% pts)
    "stu_dev_soybeans",      # 38: USDA World Soybeans Stocks-to-Use dev vs 5Y avg (% pts)
    "stu_dev_soyoil",        # 39: USDA World Soybean Oil Stocks-to-Use dev vs 5Y avg (% pts)
    "stu_dev_soymeal",       # 40: USDA World Soybean Meal Stocks-to-Use dev vs 5Y avg (% pts)
    "stu_dev_coffee",        # 41: USDA World Coffee Stocks-to-Use dev vs 5Y avg (% pts)
    "stu_dev_sugar",         # 42: USDA World Sugar Stocks-to-Use dev vs 5Y avg (% pts)
    # Block D2 (43..48): Physical Processing, Joint-Product & Acreage Spreads (252d Z-Scores)
    "z252_crack_321",        # 43: Refinery 3-2-1 Crack Margin 252d Z-score
    "z252_rbob_ho",          # 44: RBOB / Heating Oil (ULSD) Ratio 252d Z-score
    "z252_brent_wti",        # 45: Brent - WTI Basis Spread 252d Z-score
    "z252_soy_crush",        # 46: Soybean Board Crush Margin 252d Z-score
    "z252_soy_corn",         # 47: Soybeans / Corn Acreage Planting Ratio 252d Z-score
    "z252_oil_meal",         # 48: Soybean Oil / Soybean Meal Joint-Product Share 252d Z-score
    # Block E1 (49..52): BIS Monthly Broad REER PPP Misalignment (% dev vs 10Y causal mean, +1m lagged)
    "reer_dev_us",           # 49: BIS US Broad REER % dev vs 10Y trailing mean
    "reer_dev_ea",           # 50: BIS Euro Area Broad REER % dev vs 10Y trailing mean
    "reer_dev_jp",           # 51: BIS Japan Broad REER % dev vs 10Y trailing mean
    "reer_dev_sg",           # 52: BIS Singapore Broad REER % dev vs 10Y trailing mean
    # Block E2 (53..55): Domar Debt Sustainability & Term-Premium Saturation
    "g_nom_trail",           # 53: Trailing 1Y US Nominal GDP Growth (%) -> Domar r_eff - g_nom
    "curve_10y_3m",          # 54: US 10Y - 3M Yield Spread (% pts) -> Estrella-Mishkin & Term Premium
    "curve_30y_10y",         # 55: US 30Y - 10Y Yield Spread (% pts) -> Long-end Term Premium
    # Block E4 (56): Slow-Moving Fundamental Equity Valuation
    "z10y_spx_gdp",          # 56: Causal 10Y Z-Score of ln(S&P 500 / US Nominal GDP) (Buffett Indicator)
    # Block E5 (57..58): China Credit Impulse (BIS 2Q-lagged) & China Sovereign Curve
    "cn_credit_impulse",     # 57: Second derivative of China Private Non-Fin Credit % GDP (pp)
    "cn_curve_10y_2y",       # 58: China 10Y - 2Y Sovereign Yield Spread (% pts)
    # Block E6 (59..60): Financial Accelerator (Chicago Fed Weekly NFCI)
    "nfci_level",            # 59: Chicago Fed NFCI (0=avg, >0=tighter)
    "nfci_credit",           # 60: Chicago Fed NFCI Credit Subindex (bank lending tightness)
    # Block E7A (61..75): Commodity 10Y Real Marginal Cost Curves (ln(P_c / US_CPI) 10Y Z-scores)
    *[k for k, _, _ in COMMODITY_REAL_COST_MAP],
    # Block E7B (76..78): Producer-Currency Cost Pass-Through (% log dev vs 3Y causal mean)
    "fx_dev_usdbrl",         # 76: USD/BRL % log dev vs 3Y mean (+ = BRL weak -> bearish Coffee/Sugar/Soy)
    "fx_dev_usdclp",         # 77: USD/CLP % log dev vs 3Y mean (+ = CLP weak -> bearish Copper)
    "fx_dev_usdaud",         # 78: USD/AUD % log dev vs 3Y mean (+ = AUD weak -> bearish Copper/Wheat)
    # Block E8 (79..85): International 7-Country Sovereign Yield Curves & Market-Priced 2Y Carry
    "ea_curve_10y_2y",       # 79: Euro Area 10Y - 2Y Slope (% pts) -> DAX
    "uk_curve_10y_2y",       # 80: UK 10Y - 2Y Slope (% pts) -> FTSE 100
    "jp_curve_10y_2y",       # 81: Japan 10Y - 2Y Slope (% pts) -> Nikkei 225
    "sg_curve_10y_2y",       # 82: Singapore 10Y - 2Y Slope (% pts) -> STI
    "spread_2y_us_ea",       # 83: US 2Y - EA 2Y Sovereign Yield Spread (% pts) -> EUR/USD & DXY
    "spread_2y_us_jp",       # 84: US 2Y - JP 2Y Sovereign Yield Spread (% pts) -> USD/JPY & Nikkei
    "spread_2y_us_sg",       # 85: US 2Y - SG 2Y Sovereign Yield Spread (% pts) -> USD/SGD
]

ENV_NEUTRAL = np.array(
    [
        # Block A (13)
        3.50, 1.25, 0.75, 0.80, 2.25, 3.50, 0.50, 1.50, 15.0, 0.00, 85.0, 4.50, 4.20,
        # Block B (8)
        19.0, 0.92, 4.00, 85.0, 2.25, 0.00, 0.00, 4.00,
        # Block C (10)
        0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
        # Block D1 (12)
        0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
        # Block D2 (6)
        0.00, 0.00, 0.00, 0.00, 0.00, 0.00,
        # Block E1 (4)
        0.00, 0.00, 0.00, 0.00,
        # Block E2 (3)
        4.50, 1.00, 0.45,
        # Block E4 (1)
        0.00,
        # Block E5 (2)
        0.00, 0.55,
        # Block E6 (2)
        -0.25, -0.15,
        # Block E7A (15)
        *([0.00] * 15),
        # Block E7B (3)
        0.00, 0.00, 0.00,
        # Block E8 (7)
        0.75, 0.65, 0.55, 0.70, 0.80, 1.60, 0.40,
    ],
    dtype=np.float64,
)
ENV_IDX = {name: i for i, name in enumerate(ENV_STATE_NAMES)}


def _mod_duration(yield_pct: np.ndarray, maturity_yrs: float) -> np.ndarray:
    """Exact closed-form par-bond modified duration D_mod(y, T) = (1 - (1+y)^(-T)) / y."""
    y = np.clip(yield_pct / 100.0, 0.005, 0.15)
    return (1.0 - np.power(1.0 + y, -maturity_yrs)) / y


def _sigmoid(x: np.ndarray) -> np.ndarray:
    return 1.0 / (1.0 + np.exp(-np.clip(x, -30.0, 30.0)))


def forecast_taylor_curve_macro(
    S: np.ndarray | dict[str, float],
    X_trail: np.ndarray | dict[str, float],
) -> np.ndarray:
    """
    Zero-Training Stage-1 Strictly Causal 7-Input US Macro Forecaster (v5):
      - Taylor Rule (1993) policy rate gap
      - Estrella-Mishkin Yield Curve (55% US 10Y-3M + 45% US 10Y-2Y)
      - Minsky / Bernanke-Gertler Financial Accelerator Gate (Chicago Fed NFCI & Credit Subindex)
    Uses ONLY observable Environment State S_t and trailing macro X_trail_t known at date t.
    """
    if isinstance(S, dict):
        s_arr = np.array([[float(S.get(k, ENV_NEUTRAL[i])) for i, k in enumerate(ENV_STATE_NAMES)]], dtype=np.float64)
        single = True
    else:
        s_arr = np.atleast_2d(np.asarray(S, dtype=np.float64))
        single = False

    if isinstance(X_trail, dict):
        x_tr = np.array([[float(X_trail.get(k, THEORY_MU_0[i])) for i, k in enumerate(MACRO_INPUT_NAMES)]], dtype=np.float64)
    else:
        x_tr = np.atleast_2d(np.asarray(X_trail, dtype=np.float64))[:, :len(MACRO_INPUT_NAMES)]

    def sc(name: str) -> np.ndarray:
        return s_arr[:, ENV_IDX[name]]

    y10y = sc("y10y_level")
    r_real = sc("r_real_level")
    curve_10_2 = sc("curve_10y_2y")
    curve_10_3m = sc("curve_10y_3m")
    curve_10_ff = sc("curve_10y_ff")
    cpi_lvl = sc("cpi_level")
    fiscal_lvl = sc("fiscal_def_level")
    unrate = sc("unrate")
    nfci = sc("nfci_level")
    nfci_cred = sc("nfci_credit")

    fed_funds = y10y - curve_10_ff

    # Textbook Taylor Rule (1993): FF* = r*(1.0) + pi_t + 0.5*(pi_t - 2.0) - 0.5*(u_t - 4.5)
    taylor_ff = 1.0 + cpi_lvl + 0.5 * (cpi_lvl - 2.0) - 0.5 * (unrate - 4.5)
    policy_gap = np.clip(taylor_ff - fed_funds, -4.0, 5.0)

    # Estrella-Mishkin Curve Signal gated by Bernanke-Gertler / Minsky Financial Accelerator (NFCI & Credit)
    curve_em = 0.55 * (curve_10_3m - 1.00) + 0.45 * (curve_10_2 - 0.60)
    fin_tight = _sigmoid((0.55 * nfci_cred + 0.45 * nfci + 0.15) / 0.35)
    curve_pos = np.maximum(0.0, curve_em)
    curve_neg = np.minimum(0.0, curve_em) * (0.35 + 0.65 * fin_tight)
    nfci_drag = np.maximum(0.0, np.tanh((nfci + 0.10) / 0.70))

    g_y_hat = np.clip(
        2.2 + 0.60 * (curve_pos + curve_neg) - 0.90 * nfci_drag - 0.30 * (r_real - 1.25) + 0.15 * (x_tr[:, 1] - 2.2),
        -2.8,
        4.5,
    )
    g_m_hat = np.clip(5.5 + 0.25 * (x_tr[:, 0] - 5.5) - 0.80 * policy_gap + 1.50 * nfci_drag, -3.0, 14.0)
    d_fiscal_hat = -0.25 * (fiscal_lvl - 4.0) + 0.80 * np.maximum(0.0, -curve_neg) + 1.00 * nfci_drag
    d_trade_hat = -0.15 * (g_y_hat - 2.2)

    excess_m_trail = x_tr[:, 0] - x_tr[:, 1]
    d_pi_hat = np.clip(-0.40 * (cpi_lvl - 2.2) + 0.08 * (excess_m_trail - 3.0) - 0.40 * nfci_drag, -3.5, 3.0)
    d_r_real_hat = np.clip(0.22 * policy_gap - 0.25 * (r_real - 1.25) - 0.45 * nfci_drag, -1.6, 2.0)
    d_capex_hat = 0.22 * (g_y_hat - 2.2) - 0.20 * nfci_drag + 0.10 * x_tr[:, 6]

    out = np.column_stack(
        [g_m_hat, g_y_hat, d_fiscal_hat, d_trade_hat, d_pi_hat, d_r_real_hat, d_capex_hat]
    )
    return out[0] if single else out


class EconMoENetV5:
    """
    Production EconMoE-Net v5: Zero-Training 7-Input, 86-State Multi-Asset FiLM Network.
    ZERO historically trained parameters.
    Supports ablation flags: use_env_state, use_v4_states, use_v5_states.
    """

    def __init__(
        self,
        enable_regime_gating: bool = True,
        use_env_state: bool = True,
        use_v4_states: bool = True,
        use_v5_states: bool = True,
    ) -> None:
        self.base = EconMoENetV2(enable_regime_gating=enable_regime_gating)
        self.use_env_state = bool(use_env_state)
        self.use_v4_states = bool(use_v4_states)
        self.use_v5_states = bool(use_v5_states)
        self.assets = self.base.assets
        self.input_names = self.base.input_names
        self.channel_names = self.base.channel_names
        self.regime_names = self.base.regime_names
        self.mu_0 = self.base.mu_0
        self.sigma_0 = self.base.sigma_0
        self.alpha_eq = self.base.alpha_eq
        self.asset_idx = {a.name: j for j, a in enumerate(self.assets)}

    def _env_to_array(self, env: np.ndarray | dict[str, float] | None, n: int) -> np.ndarray:
        dim = len(ENV_STATE_NAMES)
        if env is None or not self.use_env_state:
            return np.broadcast_to(ENV_NEUTRAL[None, :], (n, dim)).copy()
        if isinstance(env, dict):
            vec = np.array([float(env.get(k, ENV_NEUTRAL[i])) for i, k in enumerate(ENV_STATE_NAMES)], dtype=np.float64)
            return np.broadcast_to(vec[None, :], (n, dim)).copy()
        arr = np.atleast_2d(np.asarray(env, dtype=np.float64))
        if arr.shape[1] < dim:
            pad = np.broadcast_to(ENV_NEUTRAL[None, arr.shape[1]:], (arr.shape[0], dim - arr.shape[1]))
            arr = np.hstack([arr, pad])
        if arr.shape[0] == 1 and n > 1:
            return np.broadcast_to(arr, (n, arr.shape[1])).copy()
        return arr[:, :dim]

    def compute_film_telemetry(self, S: np.ndarray) -> dict[str, np.ndarray]:
        n = S.shape[0]
        m = len(self.assets)

        def sc(name: str) -> np.ndarray:
            return S[:, ENV_IDX[name]]

        y10y = sc("y10y_level")
        r_real = sc("r_real_level")
        fiscal_lvl = sc("fiscal_def_level")
        vol_spx = sc("vol21d_spx")
        z_hyg_tlt = sc("z252_hyg_tlt")
        debt_gdp = sc("debt_to_gdp")
        unrate = sc("unrate")
        hy_oas = sc("hy_oas")

        # --- BLOCK A: v3 Core Macro FiLM (4 mechanisms) ---
        dur_tlt = np.clip(_mod_duration(y10y, 22.0) / _mod_duration(np.full(n, 3.25), 22.0), 0.72, 1.30)
        dur_agg = np.clip(_mod_duration(y10y, 7.0) / _mod_duration(np.full(n, 3.25), 7.0), 0.80, 1.22)
        gamma_rate_sens = np.ones((n, m), dtype=np.float64)
        gamma_rate_sens[:, self.asset_idx["US 20+Y Treasury (TLT)"]] = dur_tlt
        gamma_rate_sens[:, self.asset_idx["US Agg Bond (AGG)"]] = dur_agg

        def_excess = np.tanh(np.maximum(0.0, fiscal_lvl - 4.5) / 4.0)
        debt_excess = np.tanh(np.maximum(0.0, debt_gdp - 95.0) / 30.0)
        fiscal_dom = np.clip(0.70 * def_excess + 0.50 * debt_excess, 0.0, 1.2)

        vol_stress = np.tanh((vol_spx - 16.0) / 12.0)
        credit_cheap = np.tanh(-z_hyg_tlt / 1.8)
        oas_cheap = np.tanh((hy_oas - 4.2) / 2.2)
        risk_discount = np.clip(0.45 * credit_cheap + 0.35 * vol_stress + 0.35 * oas_cheap, -1.0, 1.3)

        labor_slack = np.tanh((unrate - 4.50) / 2.0)
        r_real_gap = np.tanh((r_real - 1.25) / 1.50)

        gamma_macro = np.ones((n, m), dtype=np.float64)
        gamma_macro[:, self.asset_idx["Gold (USD/oz)"]] *= (1.0 + 0.25 * fiscal_dom)
        gamma_macro[:, self.asset_idx["Silver (USD/oz)"]] *= (1.0 + 0.20 * fiscal_dom)
        gamma_macro[:, self.asset_idx["US 30Y Yield (pct)"]] *= (1.0 + 0.15 * fiscal_dom)
        gamma_macro[:, self.asset_idx["US 10Y Yield (pct)"]] *= (1.0 - 0.12 * labor_slack)
        gamma_macro[:, self.asset_idx["US 2Y Yield (pct)"]] *= (1.0 - 0.15 * labor_slack)

        delta_alpha = np.zeros((n, m), dtype=np.float64)
        for col, eq_val_w, r_comp_w, slack_w in [
            ("S&P 500", 4.5, -1.5, 2.0),
            ("Nasdaq Composite", 6.0, -2.2, 2.5),
            ("Dow Jones", 3.8, -1.0, 1.8),
            ("DAX", 5.0, -1.2, 2.0),
            ("FTSE 100", 3.5, -0.8, 1.5),
            ("Nikkei 225", 4.5, -0.5, 1.8),
            ("Hang Seng", 5.5, -2.0, 2.0),
            ("CSI 300", 4.5, -1.2, 1.5),
            ("STI", 4.0, -1.0, 1.5),
            ("US High Yield (HYG)", 4.2, -0.8, 1.2),
            ("Copper (USD/lb)", 5.0, -1.0, 1.5),
            ("WTI Crude (USD/bbl)", 5.5, -0.5, 1.0),
        ]:
            j = self.asset_idx[col]
            delta_alpha[:, j] += eq_val_w * risk_discount + r_comp_w * r_real_gap + slack_w * labor_slack

        delta_alpha[:, self.asset_idx["Gold (USD/oz)"]] += 6.5 * fiscal_dom
        delta_alpha[:, self.asset_idx["Silver (USD/oz)"]] += 7.5 * fiscal_dom
        delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] -= 2.0 * fiscal_dom
        delta_alpha[:, self.asset_idx["US 30Y Yield (pct)"]] += 12.0 * fiscal_dom

        # Telemetry defaults for v4 blocks
        move_stress = np.zeros(n, dtype=np.float64)
        vrp_panic = np.zeros(n, dtype=np.float64)
        trade_pulse = np.zeros(n, dtype=np.float64)
        avg_energy_inv_dev = np.mean(
            np.column_stack([sc("inv_dev_crude"), sc("inv_dev_gasoline"), sc("inv_dev_distillate"), sc("inv_dev_natgas")]),
            axis=1,
        )
        avg_agri_stu_dev = np.mean(
            np.column_stack([sc("stu_dev_corn"), sc("stu_dev_wheat"), sc("stu_dev_soybeans"), sc("stu_dev_soyoil"), sc("stu_dev_soymeal"), sc("stu_dev_coffee"), sc("stu_dev_sugar")]),
            axis=1,
        )
        avg_comm_roll = np.mean(
            np.column_stack([sc("roll_wti"), sc("roll_brent"), sc("roll_natgas"), sc("roll_rbob"), sc("roll_corn"), sc("roll_wheat"), sc("roll_soybeans"), sc("roll_sugar")]),
            axis=1,
        ) * 100.0

        if self.use_v4_states:
            # --- BLOCK B: Expanded Macro Financial & Global Trade States ---
            move_stress = np.tanh((sc("move_level") - 85.0) / 40.0)
            delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] += 2.5 * move_stress
            delta_alpha[:, self.asset_idx["US Agg Bond (AGG)"]] += 1.0 * move_stress
            delta_alpha[:, self.asset_idx["US 10Y Yield (pct)"]] += -18.0 * move_stress
            delta_alpha[:, self.asset_idx["US 30Y Yield (pct)"]] += -14.0 * move_stress
            delta_alpha[:, self.asset_idx["Gold (USD/oz)"]] += 1.5 * np.maximum(0.0, move_stress)

            vrp_sig = np.tanh((sc("vrp_spx") - 4.0) / 8.0)
            vix_panic = np.maximum(0.0, np.tanh((sc("vix_term_ratio") - 1.00) / 0.12))
            vrp_panic = 0.5 * vrp_sig + 0.5 * vix_panic
            eq_prem = 1.8 * vrp_sig + 3.5 * vix_panic
            for col in ("S&P 500", "Dow Jones", "Nasdaq Composite", "DAX", "FTSE 100", "Nikkei 225"):
                delta_alpha[:, self.asset_idx[col]] += eq_prem
            for col in ("Hang Seng", "CSI 300", "STI"):
                delta_alpha[:, self.asset_idx[col]] += 0.75 * eq_prem
            delta_alpha[:, self.asset_idx["US High Yield (HYG)"]] += 2.0 * vix_panic
            delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] += -1.5 * vix_panic

            bei_hi = np.maximum(0.0, np.tanh((sc("breakeven_10y") - 2.4) / 0.8))
            delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] += -2.0 * bei_hi
            delta_alpha[:, self.asset_idx["US 10Y Yield (pct)"]] += 12.0 * bei_hi
            for col in ("Gold (USD/oz)", "Silver (USD/oz)", "WTI Crude (USD/bbl)", "Brent Crude (USD/bbl)", "Soybean Oil (USc/lb)"):
                delta_alpha[:, self.asset_idx[col]] += 1.5 * bei_hi

            trade_pulse = np.tanh(
                0.45 * (sc("freight_rel_mom") / 8.0)
                + 0.35 * (sc("global_em_rel_mom") / 10.0)
                + 0.20 * ((sc("us_trade_yoy") - 4.0) / 14.0)
            )
            # Note: trade_pulse (3M freight/EM + trailing trade) is preserved as observable telemetry only;
            # excluded from 1-year additive carry to avoid late-cycle 1Y mean-reversion drag on DXY/Copper/Intl Eq.

            # --- BLOCK C: Futures Curve Expectations Hypothesis (E[dS] = -RollYield, 252d 1Y Horizon) ---
            # Note: Coffee omits DBA proxy (DBA is livestock/cocoa/grains dominated, not Coffee).
            curve_wti_sig = np.zeros(n, dtype=np.float64)
            for cname, rcol, amp in [
                ("WTI Crude (USD/bbl)", "roll_wti", 5.5),
                ("Brent Crude (USD/bbl)", "roll_brent", 5.5),
                ("RBOB Gasoline (USD/gal)", "roll_rbob", 5.0),
                ("Heating Oil (USD/gal)", "roll_ulsd_proxy", 5.0),
                ("Natural Gas (USD/MMBtu)", "roll_natgas", 7.0),
                ("Corn (USc/bu)", "roll_corn", 5.0),
                ("Wheat (USc/bu)", "roll_wheat", 5.0),
                ("Soybeans (USc/bu)", "roll_soybeans", 5.0),
                ("Soybean Oil (USc/lb)", "roll_soybeans", 3.5),
                ("Soybean Meal (USD/st)", "roll_soybeans", 3.5),
                ("Sugar (USc/lb)", "roll_sugar", 5.0),
            ]:
                sig = np.tanh(sc(rcol) / 0.12)
                delta_alpha[:, self.asset_idx[cname]] += -amp * sig
                if cname == "WTI Crude (USD/bbl)":
                    curve_wti_sig = sig

            # --- BLOCK D1: Kaldor-Ezekiel 12M Cobweb Storage + Stockout Convexity FiLM ---
            inv_tight_crude = np.zeros(n, dtype=np.float64)
            for cname, icol, scale, amp in [
                ("WTI Crude (USD/bbl)", "inv_dev_crude", 8.0, 4.5),
                ("Brent Crude (USD/bbl)", "inv_dev_crude", 8.0, 3.8),
                ("RBOB Gasoline (USD/gal)", "inv_dev_gasoline", 5.0, 4.5),
                ("Heating Oil (USD/gal)", "inv_dev_distillate", 9.0, 4.8),
                ("Natural Gas (USD/MMBtu)", "inv_dev_natgas", 12.0, 8.0),
            ]:
                tight = -np.tanh(sc(icol) / scale)  # >0 when inventory below 5Y seasonal avg
                delta_alpha[:, self.asset_idx[cname]] += -amp * tight  # 12M Cobweb supply response
                gamma_macro[:, self.asset_idx[cname]] *= np.clip(1.0 + 0.25 * tight, 0.75, 1.32)
                if cname == "WTI Crude (USD/bbl)":
                    inv_tight_crude = tight

            exp_sig = np.tanh(sc("eia_crude_net_exp_chg") / 1.2)
            delta_alpha[:, self.asset_idx["WTI Crude (USD/bbl)"]] += 2.0 * exp_sig
            delta_alpha[:, self.asset_idx["Brent Crude (USD/bbl)"]] += 1.0 * exp_sig

            for cname, scol, scale, amp in [
                ("Corn (USc/bu)", "stu_dev_corn", 3.5, 4.5),
                ("Wheat (USc/bu)", "stu_dev_wheat", 4.0, 4.5),
                ("Soybeans (USc/bu)", "stu_dev_soybeans", 4.0, 4.5),
                ("Soybean Oil (USc/lb)", "stu_dev_soyoil", 2.0, 4.2),
                ("Soybean Meal (USD/st)", "stu_dev_soymeal", 1.5, 4.2),
                ("Coffee (USc/lb)", "stu_dev_coffee", 4.0, 4.5),
                ("Sugar (USc/lb)", "stu_dev_sugar", 4.0, 4.5),
            ]:
                tight = -np.tanh(sc(scol) / scale)
                delta_alpha[:, self.asset_idx[cname]] += -amp * tight
                gamma_macro[:, self.asset_idx[cname]] *= np.clip(1.0 + 0.22 * tight, 0.78, 1.28)

            # --- BLOCK D2: Physical Processing, Joint-Product, Acreage & Biofuel Arbitrage ---
            z_crack = np.tanh(sc("z252_crack_321") / 1.5)
            delta_alpha[:, self.asset_idx["RBOB Gasoline (USD/gal)"]] += -3.0 * z_crack
            delta_alpha[:, self.asset_idx["Heating Oil (USD/gal)"]] += -3.0 * z_crack
            delta_alpha[:, self.asset_idx["WTI Crude (USD/bbl)"]] += 1.5 * z_crack

            z_rb_ho = np.tanh(sc("z252_rbob_ho") / 1.5)
            delta_alpha[:, self.asset_idx["RBOB Gasoline (USD/gal)"]] += -2.8 * z_rb_ho
            delta_alpha[:, self.asset_idx["Heating Oil (USD/gal)"]] += 2.8 * z_rb_ho

            z_bw = np.tanh(sc("z252_brent_wti") / 1.5)
            delta_alpha[:, self.asset_idx["WTI Crude (USD/bbl)"]] += 2.2 * z_bw
            delta_alpha[:, self.asset_idx["Brent Crude (USD/bbl)"]] += -1.5 * z_bw

            z_crush = np.tanh(sc("z252_soy_crush") / 1.5)
            delta_alpha[:, self.asset_idx["Soybeans (USc/bu)"]] += 2.5 * z_crush
            delta_alpha[:, self.asset_idx["Soybean Oil (USc/lb)"]] += -1.5 * z_crush
            delta_alpha[:, self.asset_idx["Soybean Meal (USD/st)"]] += -1.5 * z_crush

            z_om = np.tanh(sc("z252_oil_meal") / 1.5)
            delta_alpha[:, self.asset_idx["Soybean Oil (USc/lb)"]] += -3.2 * z_om
            delta_alpha[:, self.asset_idx["Soybean Meal (USD/st)"]] += 3.2 * z_om

            z_sc = np.tanh(sc("z252_soy_corn") / 1.5)
            delta_alpha[:, self.asset_idx["Soybeans (USc/bu)"]] += -3.5 * z_sc
            delta_alpha[:, self.asset_idx["Soybean Oil (USc/lb)"]] += -1.8 * z_sc
            delta_alpha[:, self.asset_idx["Soybean Meal (USD/st)"]] += -1.8 * z_sc
            delta_alpha[:, self.asset_idx["Corn (USc/bu)"]] += 3.5 * z_sc

            # Biofuel Arbitrage Spillover (sign-consistent with WTI's own 12M Cobweb/Expectations spot reversion)
            bio_sig = 0.5 * inv_tight_crude + 0.5 * curve_wti_sig
            delta_alpha[:, self.asset_idx["Soybean Oil (USc/lb)"]] += -2.0 * bio_sig
            delta_alpha[:, self.asset_idx["Corn (USc/bu)"]] += -1.5 * bio_sig
            delta_alpha[:, self.asset_idx["Sugar (USc/lb)"]] += -1.8 * bio_sig

        # v5 Telemetry defaults
        as_tightness = np.ones(n, dtype=np.float64)
        domar_gate = np.ones(n, dtype=np.float64)
        tp_steep = np.zeros(n, dtype=np.float64)
        val_stretch = np.zeros(n, dtype=np.float64)
        cn_imp_sig = np.zeros(n, dtype=np.float64)
        ppp_dxy_sig = np.zeros(n, dtype=np.float64)

        if self.use_v5_states:
            # --- MODULE E1: PPP / BIS REER Mean Reversion (Rogoff 1996) + Dornbusch Damping + Energy ToT ---
            reer_us = sc("reer_dev_us")
            reer_ea = sc("reer_dev_ea")
            reer_jp = sc("reer_dev_jp")
            reer_sg = sc("reer_dev_sg")

            ppp_dxy = reer_us
            ppp_eur = reer_ea - reer_us
            ppp_jpy = reer_us - reer_jp
            ppp_sgd = reer_us - reer_sg

            ppp_dxy_sig = np.tanh(ppp_dxy / 18.0)
            delta_alpha[:, self.asset_idx["DXY"]] += -3.2 * ppp_dxy_sig
            delta_alpha[:, self.asset_idx["EUR/USD"]] += -3.5 * np.tanh(ppp_eur / 20.0)
            delta_alpha[:, self.asset_idx["USD/JPY"]] += -4.2 * np.tanh(ppp_jpy / 25.0)
            delta_alpha[:, self.asset_idx["USD/SGD"]] += -1.8 * np.tanh(ppp_sgd / 18.0)

            for fx_name, misalign in [
                ("DXY", ppp_dxy),
                ("EUR/USD", ppp_eur),
                ("USD/JPY", ppp_jpy),
                ("USD/SGD", ppp_sgd),
            ]:
                stretch = np.maximum(0.0, np.tanh((np.abs(misalign) - 12.0) / 15.0))
                gamma_rate_sens[:, self.asset_idx[fx_name]] *= (1.0 - 0.25 * stretch)

            tot_energy = np.tanh(sc("z10y_real_brent") / 1.5)
            delta_alpha[:, self.asset_idx["EUR/USD"]] += -1.5 * tot_energy
            delta_alpha[:, self.asset_idx["USD/JPY"]] += +1.8 * tot_energy
            delta_alpha[:, self.asset_idx["DXY"]] += +0.8 * tot_energy

            # --- MODULE E2: Domar Debt Sustainability Gate (r_eff - g_nom) + Term-Premium Saturation ---
            g_nom = sc("g_nom_trail")
            domar_gap = y10y - g_nom
            domar_gate = 0.25 + 0.75 * _sigmoid((domar_gap + 0.50) / 1.25)

            tp_steep = np.tanh(
                0.55 * (sc("curve_30y_10y") - 0.50) / 0.45
                + 0.45 * (sc("curve_10y_3m") - 1.20) / 1.20
            )
            tp_priced_in = np.maximum(0.0, tp_steep)

            fiscal_bond_eff = fiscal_dom * domar_gate * (1.0 - 0.65 * tp_priced_in)
            fiscal_bond_diff = fiscal_bond_eff - fiscal_dom
            delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] += -2.0 * fiscal_bond_diff
            delta_alpha[:, self.asset_idx["US 30Y Yield (pct)"]] += +12.0 * fiscal_bond_diff

            fiscal_metal_mult = 0.65 + 0.35 * domar_gate
            delta_alpha[:, self.asset_idx["Gold (USD/oz)"]] += 6.5 * fiscal_dom * (fiscal_metal_mult - 1.0)
            delta_alpha[:, self.asset_idx["Silver (USD/oz)"]] += 7.5 * fiscal_dom * (fiscal_metal_mult - 1.0)

            delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] += +2.2 * tp_steep
            delta_alpha[:, self.asset_idx["US Agg Bond (AGG)"]] += +0.9 * tp_steep
            delta_alpha[:, self.asset_idx["US 30Y Yield (pct)"]] += -12.0 * tp_steep
            delta_alpha[:, self.asset_idx["US 10Y Yield (pct)"]] += -10.0 * tp_steep

            # --- MODULE E3: New Keynesian Convex AS / Okun's Law Output-Gap Gate ---
            as_tightness = _sigmoid((6.0 - unrate) / 0.85)

            # --- MODULE E4: Slow-Moving Fundamental Equity Valuation (Causal 10Y Buffett Z) ---
            val_stretch = np.tanh(sc("z10y_spx_gdp") / 1.8)
            delta_alpha[:, self.asset_idx["S&P 500"]] += -3.2 * val_stretch
            delta_alpha[:, self.asset_idx["Nasdaq Composite"]] += -4.0 * val_stretch
            delta_alpha[:, self.asset_idx["Dow Jones"]] += -2.6 * val_stretch
            for col in ("DAX", "FTSE 100", "Nikkei 225", "STI"):
                delta_alpha[:, self.asset_idx[col]] += -1.5 * val_stretch
            delta_alpha[:, self.asset_idx["US High Yield (HYG)"]] += -1.2 * val_stretch

            # --- MODULE E5: China Credit Impulse (BIS 2Q-lagged) + China 10Y-2Y Curve ---
            cn_imp_sig = np.tanh(sc("cn_credit_impulse") / 8.0)
            cn_slope_sig = np.tanh((sc("cn_curve_10y_2y") - 0.55) / 0.45)

            delta_alpha[:, self.asset_idx["CSI 300"]] += 4.5 * cn_imp_sig + 2.5 * cn_slope_sig
            delta_alpha[:, self.asset_idx["Hang Seng"]] += 4.2 * cn_imp_sig + 2.2 * cn_slope_sig
            delta_alpha[:, self.asset_idx["STI"]] += 2.0 * cn_imp_sig + 1.0 * cn_slope_sig
            delta_alpha[:, self.asset_idx["Copper (USD/lb)"]] += 4.0 * cn_imp_sig + 1.5 * cn_slope_sig
            delta_alpha[:, self.asset_idx["Soybeans (USc/bu)"]] += 2.0 * cn_imp_sig
            delta_alpha[:, self.asset_idx["Soybean Meal (USD/st)"]] += 1.5 * cn_imp_sig
            delta_alpha[:, self.asset_idx["Brent Crude (USD/bbl)"]] += 1.8 * cn_imp_sig
            delta_alpha[:, self.asset_idx["WTI Crude (USD/bbl)"]] += 1.5 * cn_imp_sig

            # --- MODULE E7A: Commodity Marginal Production Cost Floor (All 15 Commodities) ---
            for env_col, asset_name, is_monetary in COMMODITY_REAL_COST_MAP:
                z_real = sc(env_col)
                up_amp = 2.0 if is_monetary else 4.2
                dn_amp = 1.2 if is_monetary else 2.2
                floor_up = up_amp * np.maximum(0.0, np.tanh((-z_real - 0.5) / 1.1))
                cap_dn = -dn_amp * np.maximum(0.0, np.tanh((z_real - 1.2) / 1.2))
                delta_alpha[:, self.asset_idx[asset_name]] += floor_up + cap_dn

            # --- MODULE E7B: Producer-Currency Cost Pass-Through (BRL, CLP, AUD) ---
            brl_sig = np.tanh(sc("fx_dev_usdbrl") / 18.0)
            delta_alpha[:, self.asset_idx["Coffee (USc/lb)"]] += -3.2 * brl_sig
            delta_alpha[:, self.asset_idx["Sugar (USc/lb)"]] += -3.2 * brl_sig
            delta_alpha[:, self.asset_idx["Soybeans (USc/bu)"]] += -2.4 * brl_sig
            delta_alpha[:, self.asset_idx["Soybean Meal (USD/st)"]] += -1.8 * brl_sig
            delta_alpha[:, self.asset_idx["Soybean Oil (USc/lb)"]] += -1.5 * brl_sig

            clp_sig = np.tanh(sc("fx_dev_usdclp") / 15.0)
            aud_sig = np.tanh(sc("fx_dev_usdaud") / 15.0)
            delta_alpha[:, self.asset_idx["Copper (USD/lb)"]] += -2.8 * (0.60 * clp_sig + 0.40 * aud_sig)
            delta_alpha[:, self.asset_idx["Wheat (USc/bu)"]] += -1.5 * aud_sig

            # --- MODULE E8: International 7-Country Sovereign Curves + 2Y Carry & Forward Gaps ---
            delta_alpha[:, self.asset_idx["DAX"]] += 3.0 * np.tanh((sc("ea_curve_10y_2y") - 0.75) / 0.80)
            delta_alpha[:, self.asset_idx["FTSE 100"]] += 2.5 * np.tanh((sc("uk_curve_10y_2y") - 0.65) / 0.80)
            delta_alpha[:, self.asset_idx["Nikkei 225"]] += 2.8 * np.tanh((sc("jp_curve_10y_2y") - 0.55) / 0.55)
            delta_alpha[:, self.asset_idx["STI"]] += 2.5 * np.tanh((sc("sg_curve_10y_2y") - 0.70) / 0.70)

            sp2_ea = sc("spread_2y_us_ea")
            sp2_jp = sc("spread_2y_us_jp")
            sp2_sg = sc("spread_2y_us_sg")

            carry_us_ea = np.tanh((sp2_ea - 0.80) / 1.50)
            carry_us_jp = np.tanh((sp2_jp - 1.60) / 1.80)
            carry_us_sg = np.tanh((sp2_sg - 0.40) / 1.00)

            fwd_gap_ecb = np.tanh((sp2_ea - sc("us_ecb_carry")) / 1.50)
            fwd_gap_boj = np.tanh((sp2_jp - sc("us_boj_carry")) / 1.50)

            delta_alpha[:, self.asset_idx["EUR/USD"]] += -2.0 * carry_us_ea - 1.2 * fwd_gap_ecb
            delta_alpha[:, self.asset_idx["USD/JPY"]] += +2.4 * carry_us_jp + 1.5 * fwd_gap_boj
            delta_alpha[:, self.asset_idx["USD/SGD"]] += +1.2 * carry_us_sg
            delta_alpha[:, self.asset_idx["DXY"]] += (
                +1.8 * (0.72 * carry_us_ea + 0.28 * carry_us_jp)
                + 1.0 * (0.72 * fwd_gap_ecb + 0.28 * fwd_gap_boj)
            )
            delta_alpha[:, self.asset_idx["Nikkei 225"]] += +1.5 * fwd_gap_boj

        return {
            "gamma_rate_sens": gamma_rate_sens,
            "gamma_macro": gamma_macro,
            "delta_alpha": delta_alpha,
            "dur_tlt_gain": dur_tlt,
            "fiscal_dom": fiscal_dom,
            "risk_discount": risk_discount,
            "labor_slack": labor_slack,
            "move_stress": move_stress,
            "vrp_panic": vrp_panic,
            "trade_pulse": trade_pulse,
            "avg_energy_inv_dev": avg_energy_inv_dev,
            "avg_agri_stu_dev": avg_agri_stu_dev,
            "avg_comm_roll": avg_comm_roll,
            "as_tightness": as_tightness,
            "domar_gate": domar_gate,
            "tp_steep": tp_steep,
            "val_stretch": val_stretch,
            "cn_imp_sig": cn_imp_sig,
            "ppp_dxy_sig": ppp_dxy_sig,
        }

    def forward(
        self,
        x: np.ndarray | list[float] | dict[str, float],
        env: np.ndarray | dict[str, float] | None = None,
    ) -> dict[str, Any]:
        X, was_single = self.base._to_array(x)
        n = X.shape[0]
        S = self._env_to_array(env, n)
        film = self.compute_film_telemetry(S)

        # Layer 0-2: 7 pure US macro inputs -> 6 channels -> 7 regimes (+ Module E3 Convex AS Gate)
        z = (X - self.base.mu_0[None, :]) / self.base.sigma_0[None, :]
        L = self.base.saturation_limit
        x_tilde = L * np.tanh(z / L)
        h = np.tanh(x_tilde @ self.base.W_chan.T)
        logits = (h @ self.base.W_gate_h.T + x_tilde @ self.base.W_gate_x.T + self.base.b_gate[None, :]) / self.base.temperature
        if self.use_v5_states and self.use_env_state:
            unrate = S[:, ENV_IDX["unrate"]]
            deep_slack = np.maximum(0.0, np.tanh((unrate - 5.8) / 1.5))
            logits[:, 4] = logits[:, 4] - 1.10 * deep_slack

        if self.base.enable_regime_gating:
            probs = self.base._softmax(logits)
        else:
            probs = np.full((n, len(self.regime_names)), 1.0 / len(self.regime_names), dtype=np.float64)

        ent = -np.sum(probs * np.log(np.clip(probs, 1e-12, 1.0)), axis=1)
        conf = 1.0 - ent / math.log(len(self.regime_names))

        # Layer 3: FiLM-modulated Direct Structural Skip (rate_cols=[4, 5]) + Mixture-of-Experts + Dynamic Carry
        rate_cols = [4, 5]                # d_pi_CPI, d_r_real
        non_rate_cols = [0, 1, 2, 3, 6]   # g_M, g_Y, d_Fiscal_GDP, d_Trade_GDP, d_CapEx_GDP
        comp_direct_rate = x_tilde[:, rate_cols] @ self.base.W_direct[:, rate_cols].T
        comp_direct_nonrate = x_tilde[:, non_rate_cols] @ self.base.W_direct[:, non_rate_cols].T
        comp_direct = comp_direct_nonrate + film["gamma_rate_sens"] * comp_direct_rate

        expert_chan = np.einsum("kmc,nc->nkm", self.base.V_experts, h)
        expert_total = self.base.M_regime.T[None, :, :] + expert_chan
        if self.use_v5_states and self.use_env_state:
            as_scale = 0.25 + 0.75 * film["as_tightness"]
            neg_stag_mask = (self.base.M_regime[:, 4] < 0.0)
            expert_total[:, 4, neg_stag_mask] *= as_scale[:, None]

        if self.base.enable_regime_gating:
            comp_moe = np.einsum("nk,nkm->nm", probs, expert_total)
        else:
            comp_moe = h @ self.base.V_chan.T

        comp_direct_mod = film["gamma_macro"] * comp_direct
        comp_moe_mod = film["gamma_macro"] * comp_moe
        comp_eq = np.broadcast_to(self.base.alpha_eq[None, :], (n, len(self.assets))).copy()
        comp_env_carry = film["delta_alpha"]
        pred_returns = comp_eq + comp_env_carry + comp_direct_mod + comp_moe_mod

        # Physical limited-liability & sanity guard (prices cannot fall below -100%; bps yields bounded)
        for j, a in enumerate(self.assets):
            if a.unit == "bps":
                pred_returns[:, j] = np.clip(pred_returns[:, j], -350.0, 350.0)
            else:
                pred_returns[:, j] = np.clip(pred_returns[:, j], -75.0, 100.0)

        vol_mult = probs @ REGIME_VOL_MULT
        implied_vol = vol_mult[:, None] * self.base.base_vol[None, :]

        out = {
            "x_raw": X,
            "env_raw": S,
            "x_norm": x_tilde,
            "channels": h,
            "regime_logits": logits,
            "regime_probs": probs,
            "regime_confidence": conf,
            "pred_returns": pred_returns,
            "comp_equilibrium": comp_eq,
            "comp_env_carry": comp_env_carry,
            "comp_direct": comp_direct_mod,
            "comp_regime_moe": comp_moe_mod,
            "implied_vol_1y": implied_vol,
            "film_dur_tlt": film["dur_tlt_gain"],
            "film_fiscal_dom": film["fiscal_dom"],
            "film_risk_discount": film["risk_discount"],
            "film_labor_slack": film["labor_slack"],
            "film_move_stress": film["move_stress"],
            "film_vrp_panic": film["vrp_panic"],
            "film_trade_pulse": film["trade_pulse"],
            "film_avg_energy_inv_dev": film["avg_energy_inv_dev"],
            "film_avg_agri_stu_dev": film["avg_agri_stu_dev"],
            "film_avg_comm_roll": film["avg_comm_roll"],
            "film_as_tightness": film["as_tightness"],
            "film_domar_gate": film["domar_gate"],
            "film_tp_steep": film["tp_steep"],
            "film_val_stretch": film["val_stretch"],
            "film_cn_imp_sig": film["cn_imp_sig"],
            "film_ppp_dxy_sig": film["ppp_dxy_sig"],
        }
        if was_single:
            return {k: v[0] for k, v in out.items()}
        return out

    def diagnose_scenario(
        self,
        x: np.ndarray | list[float] | dict[str, float],
        env: np.ndarray | dict[str, float] | None = None,
    ) -> dict[str, Any]:
        res = self.forward(x, env=env)
        probs = res["regime_probs"]
        order = np.argsort(probs)[::-1]
        top_i, sec_i = int(order[0]), int(order[1])
        primary = self.regime_names[top_i]
        secondary = self.regime_names[sec_i]

        asset_forecasts = []
        for j, a in enumerate(self.assets):
            pred = float(res["pred_returns"][j])
            vol = float(res["implied_vol_1y"][j])
            if a.unit == "bps":
                stance = "Yields Up" if pred >= 25.0 else ("Yields Down" if pred <= -25.0 else "Neutral")
            else:
                z_sig = pred / max(1.0, vol)
                stance = "Overweight" if z_sig >= 0.45 else ("Underweight" if z_sig <= -0.35 else "Neutral")
            asset_forecasts.append(
                {
                    "asset": a.name,
                    "short_name": a.short_name,
                    "asset_class": a.asset_class,
                    "unit": a.unit,
                    "expected_1y": round(pred, 2),
                    "band_low_1y": round(pred - 0.674 * vol, 2),
                    "band_high_1y": round(pred + 0.674 * vol, 2),
                    "equilibrium": round(float(res["comp_equilibrium"][j]), 2),
                    "env_carry": round(float(res["comp_env_carry"][j]), 2),
                    "direct_structural": round(float(res["comp_direct"][j]), 2),
                    "regime_moe": round(float(res["comp_regime_moe"][j]), 2),
                    "implied_vol_1y": round(vol, 2),
                    "stance": stance,
                }
            )

        return {
            "inputs": {k: round(float(res["x_raw"][i]), 3) for i, k in enumerate(self.input_names)},
            "env_state": {k: round(float(res["env_raw"][i]), 3) for i, k in enumerate(ENV_STATE_NAMES)},
            "film_telemetry": {
                "dur_tlt_gain": round(float(res["film_dur_tlt"]), 3),
                "fiscal_dom": round(float(res["film_fiscal_dom"]), 3),
                "risk_discount": round(float(res["film_risk_discount"]), 3),
                "labor_slack": round(float(res["film_labor_slack"]), 3),
                "move_stress": round(float(res["film_move_stress"]), 3),
                "vrp_panic": round(float(res["film_vrp_panic"]), 3),
                "trade_pulse": round(float(res["film_trade_pulse"]), 3),
                "avg_energy_inv_dev": round(float(res["film_avg_energy_inv_dev"]), 2),
                "avg_agri_stu_dev": round(float(res["film_avg_agri_stu_dev"]), 2),
                "avg_comm_roll": round(float(res["film_avg_comm_roll"]), 2),
                "as_tightness": round(float(res["film_as_tightness"]), 3),
                "domar_gate": round(float(res["film_domar_gate"]), 3),
                "tp_steep": round(float(res["film_tp_steep"]), 3),
                "val_stretch": round(float(res["film_val_stretch"]), 3),
                "cn_imp_sig": round(float(res["film_cn_imp_sig"]), 3),
                "ppp_dxy_sig": round(float(res["film_ppp_dxy_sig"]), 3),
            },
            "channels": {k: round(float(res["channels"][i]), 3) for i, k in enumerate(self.channel_names)},
            "primary_regime": primary,
            "primary_prob_pct": round(float(probs[top_i] * 100.0), 1),
            "secondary_regime": secondary,
            "secondary_prob_pct": round(float(probs[sec_i] * 100.0), 1),
            "regime_confidence": round(float(res["regime_confidence"]), 3),
            "regime_probabilities_pct": {
                self.regime_names[k]: round(float(probs[k] * 100.0), 1)
                for k in range(len(self.regime_names))
            },
            "narrative": REGIME_DESCRIPTIONS[primary],
            "asset_forecasts": asset_forecasts,
        }

    def predict_trajectory(
        self,
        macro_path: list[dict[str, float]] | np.ndarray,
        env: dict[str, float] | np.ndarray | None = None,
        persistence_lambda: float = 0.25,
    ) -> list[dict[str, Any]]:
        if isinstance(macro_path, list) and len(macro_path) > 0 and isinstance(macro_path[0], dict):
            X_seq = np.vstack([self.base._to_array(step)[0] for step in macro_path])
        else:
            X_seq = np.asarray(macro_path, dtype=np.float64)
            if X_seq.ndim == 1:
                X_seq = X_seq[None, :]
        gate_carry = persistence_lambda * np.array([0.80, 0.55, 0.40, 0.25, 0.75, 0.50, 0.55], dtype=np.float64)
        state = np.zeros(len(self.input_names), dtype=np.float64)
        outputs = []
        for yr_idx, x_t in enumerate(X_seq, start=1):
            x_eff = self.base.mu_0 + (x_t - self.base.mu_0) + gate_carry * state
            diag = self.diagnose_scenario(x_eff, env=env)
            diag["year_step"] = yr_idx
            diag["raw_year_inputs"] = {k: round(float(x_t[i]), 3) for i, k in enumerate(self.input_names)}
            outputs.append(diag)
            state = (1.0 - persistence_lambda) * (x_t - self.base.mu_0) + persistence_lambda * state
        return outputs

    def parameter_summary(self) -> dict[str, Any]:
        base_s = self.base.parameter_summary()
        # Plus 242 pure-theory Macro + Global Sovereign Curve + Commodity FiLM parameters (0 historically trained).
        # Note: base_s counts V_experts (7x34x6) rather than factorized amp (7x6) + V_chan (34x6).
        return {
            "architecture": "EconMoE-Net v5 (Zero-Training 7-Input, 86-State Macro + Sovereign Curve + Commodity FiLM)",
            "input_dim": base_s["input_dim"],
            "env_state_dim": len(ENV_STATE_NAMES),
            "channel_neurons": base_s["channel_neurons"],
            "regime_experts": base_s["regime_experts"],
            "output_assets": base_s["output_assets"],
            "total_theory_parameters": int(base_s["total_theory_parameters"] + 242),
            "historically_trained_parameters": 0,
        }


# Backward-compatible aliases
EconMoENetV4 = EconMoENetV5
EconMoENetV3 = EconMoENetV5


# Canonical textbook + realistic forward custom scenarios (7 pure US macro inputs)
# Dec 2026 FOMC SEP + SPF + Market Consensus 1-Year Forward Projection (2027 vs late-2026)
MARKET_CONSENSUS_2027: dict[str, float] = {
    "g_M": 4.8,           # Moderate M2 expansion alongside ~5.3% nominal GDP & restrictive Fed
    "g_Y": 2.5,           # Dec 2026 FOMC SEP 2027 median Real GDP (SPF/SIFMA 2.1-2.5%)
    "d_Fiscal_GDP": 0.2,  # Wide deficits (~6.4% -> ~6.6% GDP) under CBO/consensus baseline
    "d_Trade_GDP": -0.15, # Resilient US domestic demand & AI/grid import absorption
    "d_pi_CPI": -0.75,    # Gradual disinflation: Headline CPI ~3.55% -> ~2.8% (PCE 3.3% -> 2.5-2.7%)
    "d_r_real": -0.15,    # 10Y TIPS real yield stays elevated near ~2.6% (from 2.77%)
    "d_CapEx_GDP": 0.35,  # Ongoing AI data-center, energy grid & defense private CapEx strength
}
MARKET_CONSENSUS_LABEL = "Dec 2026 FOMC SEP / SPF / Market Consensus (2027 1Y Outlook)"

SCENARIO_PRESETS_V2: dict[str, dict[str, float]] = {
    "consensus": MARKET_CONSENSUS_2027,
    "neutral": {
        "g_M": 5.5, "g_Y": 2.2, "d_Fiscal_GDP": 0.0, "d_Trade_GDP": 0.0,
        "d_pi_CPI": 0.0, "d_r_real": 0.0, "d_CapEx_GDP": 0.0,
    },
    "goldilocks": {
        "g_M": 6.0, "g_Y": 2.8, "d_Fiscal_GDP": -0.5, "d_Trade_GDP": -0.2,
        "d_pi_CPI": -1.2, "d_r_real": -0.5, "d_CapEx_GDP": 0.5,
    },
    "growth_normalization": {
        "g_M": 4.5, "g_Y": 3.5, "d_Fiscal_GDP": -0.5, "d_Trade_GDP": -0.3,
        "d_pi_CPI": -0.4, "d_r_real": 0.9, "d_CapEx_GDP": 0.7,
    },
    "reflation": {
        "g_M": 9.5, "g_Y": 3.0, "d_Fiscal_GDP": 1.5, "d_Trade_GDP": -0.4,
        "d_pi_CPI": 1.5, "d_r_real": -0.4, "d_CapEx_GDP": 0.5,
    },
    "hawkish": {
        "g_M": -1.0, "g_Y": 1.8, "d_Fiscal_GDP": -1.5, "d_Trade_GDP": -0.1,
        "d_pi_CPI": 1.8, "d_r_real": 1.6, "d_CapEx_GDP": 0.0,
    },
    "stagflation": {
        "g_M": 3.5, "g_Y": -0.5, "d_Fiscal_GDP": 0.5, "d_Trade_GDP": 0.2,
        "d_pi_CPI": 2.4, "d_r_real": 0.7, "d_CapEx_GDP": -0.7,
    },
    "recession": {
        "g_M": 4.5, "g_Y": -2.2, "d_Fiscal_GDP": 3.5, "d_Trade_GDP": 1.0,
        "d_pi_CPI": -2.2, "d_r_real": -0.7, "d_CapEx_GDP": -1.0,
    },
    "qe_rescue": {
        "g_M": 16.0, "g_Y": 0.5, "d_Fiscal_GDP": 6.0, "d_Trade_GDP": 0.3,
        "d_pi_CPI": -1.0, "d_r_real": -1.2, "d_CapEx_GDP": -0.2,
    },
    # Custom forward macroeconomic scenarios requested by user
    "ai_capex_boom": {
        "g_M": 6.5, "g_Y": 3.4, "d_Fiscal_GDP": 0.5, "d_Trade_GDP": -0.6,
        "d_pi_CPI": 0.3, "d_r_real": 0.6, "d_CapEx_GDP": 1.0,
    },
    "tariff_stagflation": {
        "g_M": 4.0, "g_Y": 0.2, "d_Fiscal_GDP": 0.8, "d_Trade_GDP": 0.5,
        "d_pi_CPI": 2.0, "d_r_real": 0.6, "d_CapEx_GDP": -0.6,
    },
    "soft_landing_cuts": {
        "g_M": 6.5, "g_Y": 2.4, "d_Fiscal_GDP": -0.3, "d_Trade_GDP": -0.2,
        "d_pi_CPI": -1.1, "d_r_real": -0.75, "d_CapEx_GDP": 0.3,
    },
}


# =============================================================================
# 3. LOAD AGENT 2 DATA & BUILD 1-YEAR PANEL (ZERO LOOKAHEAD)
# =============================================================================


def load_agent2_inputs(
    proc_dir: Path,
    agent2_id: str,
    skip_fetch: bool,
    backend: str,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    if not skip_fetch and agent2_id:
        chosen = resolve_backend(backend)
        print(f"[1/6] Fetching Agent 2 tabs via {chosen}...", flush=True)
        for tab in ("Preprocessed_Data", "Cross_Asset_Ratios", "ML_Ready_Dataset"):
            fetch_sheet_tab_to_csv(agent2_id, tab, proc_dir / f"{tab}.csv", chosen)

    pre_path = proc_dir / "Preprocessed_Data.csv"
    rat_path = proc_dir / "Cross_Asset_Ratios.csv"
    ml_path = proc_dir / "ML_Ready_Dataset.csv"
    for p in (pre_path, rat_path, ml_path):
        if not p.exists():
            raise FileNotFoundError(f"Missing Agent 2 input file: {p}")

    pre_df = pd.read_csv(pre_path, parse_dates=["Date"]).set_index("Date").sort_index()
    rat_df = pd.read_csv(rat_path, parse_dates=["Date"]).set_index("Date").sort_index()
    ml_df = pd.read_csv(ml_path, parse_dates=["Date"]).set_index("Date").sort_index()
    return pre_df, rat_df, ml_df


_V4_HEADERS = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"}


def _fetch_v4_bytes(url: str, timeout: int = 25) -> bytes:
    req = urllib.request.Request(url, headers=_V4_HEADERS)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def _parse_eia_weekly_html(url: str, name: str) -> pd.Series:
    html = _fetch_v4_bytes(url, timeout=20).decode("utf-8", errors="ignore")
    recs: dict[pd.Timestamp, float] = {}
    for tr in re.findall(r"<tr[^>]*>(.*?)</tr>", html, flags=re.S | re.I):
        cells = [
            re.sub(r"\s+", " ", re.sub(r"<[^>]+>", "", td)).replace("&nbsp;", "").strip()
            for td in re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", tr, flags=re.S | re.I)
        ]
        if len(cells) < 3:
            continue
        m = re.match(r"^(\d{4})[-\s]+([A-Za-z]{3})$", cells[0])
        if not m:
            continue
        yr = int(m.group(1))
        mon_lbl = m.group(2)
        i = 1
        while i + 1 < len(cells):
            dstr = cells[i].strip()
            vstr = cells[i + 1].replace(",", "").strip()
            i += 2
            dm = re.match(r"^(\d{2})/(\d{2})$", dstr)
            if not dm or not vstr or vstr in ("NA", "--", "W"):
                continue
            try:
                val = float(vstr)
            except ValueError:
                continue
            mo, dy = int(dm.group(1)), int(dm.group(2))
            y_actual = yr + 1 if (mon_lbl == "Dec" and mo == 1) else yr
            try:
                recs[pd.Timestamp(y_actual, mo, dy)] = val
            except ValueError:
                continue
    return pd.Series(recs, name=name, dtype=np.float64).sort_index()


def _fetch_fred_csv_series(fred_id: str, name: str, timeout: int = 20) -> pd.Series:
    """Download an official FRED series via fredgraph.csv (default urllib UA avoids WAF tarpit)."""
    url = f"https://fred.stlouisfed.org/graph/fredgraph.csv?id={fred_id}"
    with urllib.request.urlopen(url, timeout=timeout) as resp:
        txt = resp.read().decode("utf-8", errors="replace")
    if "<html" in txt[:300].lower():
        raise RuntimeError(f"FRED {fred_id} returned HTML (series may not exist on FRED)")
    df = pd.read_csv(io.StringIO(txt))
    if df.shape[1] < 2:
        return pd.Series(dtype=np.float64, name=name)
    df.columns = ["date", "val"]
    df["date"] = pd.to_datetime(df["date"], errors="coerce")
    df["val"] = pd.to_numeric(df["val"], errors="coerce")
    df = df.dropna(subset=["date", "val"]).sort_values("date")
    if df.empty:
        return pd.Series(dtype=np.float64, name=name)
    return pd.Series(df["val"].to_numpy(dtype=np.float64), index=df["date"], name=name)


def _fetch_eia_weekly_df() -> pd.DataFrame:
    # Optional official EIA Open Data API v2 support (set EIA_API_KEY env var / GitHub secret if dnav returns HTTP 403)
    eia_api_key = os.environ.get("EIA_API_KEY", "").strip()
    if eia_api_key:
        api_cfg = [
            ("eia_crude_stocks", "petroleum/stoc/wstk", "WCESTUS1"),
            ("eia_gasoline_stocks", "petroleum/stoc/wstk", "WGTSTUS1"),
            ("eia_distillate_stocks", "petroleum/stoc/wstk", "WDISTUS1"),
            ("eia_crude_exports", "petroleum/move/wkly", "WCREXUS2"),
            ("eia_crude_imports", "petroleum/move/wkly", "WCRIMUS2"),
            ("eia_ng_storage", "natural-gas/stor/wkly", "NW2_EPG0_SWO_R48_BCF"),
        ]
        smap_api: dict[str, pd.Series] = {}
        for k, route, sid in api_cfg:
            try:
                url = (
                    f"https://api.eia.gov/v2/{route}/data/?api_key={eia_api_key}"
                    f"&frequency=weekly&data[0]=value&facets[series][]={sid}"
                    f"&sort[0][column]=period&sort[0][direction]=desc&length=5000"
                )
                payload = json.loads(_fetch_v4_bytes(url, timeout=25).decode("utf-8", errors="replace"))
                recs = {}
                for row in payload.get("response", {}).get("data", []):
                    pd_str = str(row.get("period", "")).strip()
                    val = row.get("value")
                    if pd_str and val is not None:
                        try:
                            recs[pd.Timestamp(pd_str)] = float(val)
                        except ValueError:
                            continue
                if recs:
                    smap_api[k] = pd.Series(recs, name=k, dtype=np.float64).sort_index()
            except Exception as exc:
                print(f"  [WARN] EIA API v2 {k} fetch skipped: {exc}", flush=True)
        if smap_api:
            return pd.DataFrame(smap_api).sort_index()

    eia_urls = {
        "eia_crude_stocks": "https://www.eia.gov/dnav/pet/hist/LeafHandler.ashx?n=PET&s=WCESTUS1&f=W",
        "eia_gasoline_stocks": "https://www.eia.gov/dnav/pet/hist/LeafHandler.ashx?n=PET&s=WGTSTUS1&f=W",
        "eia_distillate_stocks": "https://www.eia.gov/dnav/pet/hist/LeafHandler.ashx?n=PET&s=WDISTUS1&f=W",
        "eia_crude_exports": "https://www.eia.gov/dnav/pet/hist/LeafHandler.ashx?n=PET&s=WCREXUS2&f=W",
        "eia_crude_imports": "https://www.eia.gov/dnav/pet/hist/LeafHandler.ashx?n=PET&s=WCRIMUS2&f=W",
        "eia_ng_storage": "https://www.eia.gov/dnav/ng/hist/nw2_epg0_swo_r48_bcfw.htm",
    }
    series_map = {}
    for k, u in eia_urls.items():
        try:
            s = _parse_eia_weekly_html(u, k)
            if len(s) > 0:
                series_map[k] = s
        except Exception as exc:
            print(f"  [WARN] EIA {k} fetch skipped: {exc}", flush=True)
    if series_map:
        return pd.DataFrame(series_map).sort_index()

    # Tier 3: Try official FRED mirrors if both EIA API v2 and dnav return HTTP 403
    fred_eia_ids = {
        "eia_crude_stocks": "WCESTUS1",
        "eia_gasoline_stocks": "WGTSTUS1",
        "eia_distillate_stocks": "WDISTUS1",
        "eia_crude_exports": "WCREXUS2",
        "eia_crude_imports": "WCRIMUS2",
        "eia_ng_storage": "NW2_EPG0_SWO_R48_BCF",
    }
    for k, fid in fred_eia_ids.items():
        try:
            s = _fetch_fred_csv_series(fid, k, timeout=18)
            if len(s) > 0:
                series_map[k] = s
                print(f"  [fallback] Loaded {k} from FRED {fid} ({len(s)} rows, latest {s.index.max():%Y-%m-%d}).", flush=True)
        except Exception as exc:
            print(f"  [WARN] FRED mirror {fid} ({k}) unavailable: {exc}", flush=True)
    return pd.DataFrame(series_map).sort_index() if series_map else pd.DataFrame()


def _fetch_usda_psd_monthly_df() -> pd.DataFrame:
    """Strictly causal USDA World Stocks-to-Use (%), lagged to (Market_Year+1)-10-31."""
    usda_cfg = [
        ("https://apps.fas.usda.gov/psdonline/downloads/psd_grains_pulses_csv.zip", {"corn": "Corn", "wheat": "Wheat"}),
        (
            "https://apps.fas.usda.gov/psdonline/downloads/psd_oilseeds_csv.zip",
            {"soybeans": "Oilseed, Soybean", "soyoil": "Oil, Soybean", "soymeal": "Meal, Soybean"},
        ),
        ("https://apps.fas.usda.gov/psdonline/downloads/psd_coffee_csv.zip", {"coffee": "Coffee, Green"}),
        ("https://apps.fas.usda.gov/psdonline/downloads/psd_sugar_csv.zip", {"sugar": "Sugar, Centrifugal"}),
    ]
    now_yr = datetime.now(timezone.utc).year
    monthly_idx = pd.date_range("2000-01-31", f"{max(2026, now_yr)}-12-31", freq="ME")
    all_series: dict[str, pd.Series] = {}
    for url, cmap in usda_cfg:
        try:
            raw = _fetch_v4_bytes(url, timeout=45)
            zf = zipfile.ZipFile(io.BytesIO(raw))
            df = pd.read_csv(
                zf.open(zf.namelist()[0]),
                usecols=["Commodity_Description", "Market_Year", "Attribute_Description", "Value"],
                low_memory=False,
            )
            df = df[(df["Market_Year"] >= 1998) & (df["Market_Year"] <= now_yr + 1)]
            for short, desc in cmap.items():
                sub = df[df["Commodity_Description"].str.strip() == desc]
                if sub.empty:
                    continue
                agg = sub.groupby(["Market_Year", "Attribute_Description"])["Value"].sum().unstack()
                es_col = next((c for c in agg.columns if "Ending Stocks" in c), None)
                dc_col = next(
                    (c for c in agg.columns if any(k in c for k in ("Domestic Consumption", "Human Dom. Consumption", "Total Disappearance"))),
                    None,
                )
                if es_col and dc_col:
                    stu = (agg[es_col] / agg[dc_col].replace(0, np.nan)) * 100.0
                    dated = pd.Series(
                        {pd.Timestamp(int(my) + 1, 10, 31): float(v) for my, v in stu.dropna().items()},
                        dtype=np.float64,
                    ).sort_index()
                    all_series[f"usda_stu_{short}"] = dated.reindex(monthly_idx, method="ffill")
        except Exception as exc:
            print(f"  [WARN] USDA PSD fetch skipped ({url.split('/')[-1]}): {exc}", flush=True)
    return pd.DataFrame(all_series, index=monthly_idx) if all_series else pd.DataFrame()


def _fetch_yahoo_v4_df() -> pd.DataFrame:
    import yfinance as yf  # local lazy import

    yf_map = {
        "etf_uso": "USO", "etf_bno": "BNO", "etf_ung": "UNG", "etf_uga": "UGA",
        "etf_corn": "CORN", "etf_weat": "WEAT", "etf_soyb": "SOYB", "etf_cane": "CANE",
        "etf_dba": "DBA", "idx_vix": "^VIX", "idx_vix3m": "^VIX3M", "idx_move": "^MOVE",
        "idx_djt": "^DJT", "etf_eem": "EEM",
    }
    smap = {}
    for col, tk in yf_map.items():
        try:
            h = yf.Ticker(tk).history(period="max", auto_adjust=True)
            if not h.empty and "Close" in h.columns:
                s = h["Close"].dropna()
                s.index = pd.to_datetime(s.index).tz_localize(None).normalize()
                s = s[~s.index.duplicated(keep="last")]
                smap[col] = s
        except Exception as exc:
            print(f"  [WARN] Yahoo v4 {tk} skipped: {exc}", flush=True)
    return pd.DataFrame(smap).sort_index() if smap else pd.DataFrame()


def load_v4_external_states(
    out_dir: Path,
    skip_v4_fetch: bool = False,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    """
    Load or refresh EIA weekly energy stocks/trade, USDA PSD global Stocks-to-Use,
    and Yahoo Finance roll-yield ETFs + expanded macro stress indices (NOAA omitted).
    """
    cache_dir = out_dir / "v4_cache"
    cache_dir.mkdir(parents=True, exist_ok=True)
    p_eia = cache_dir / "eia_energy_weekly.csv"
    p_usda = cache_dir / "usda_psd_monthly.csv"
    p_yf = cache_dir / "yahoo_v4_extras.csv"

    def _is_fresh(p: Path) -> bool:
        return p.exists() and p.stat().st_size > 200 and (time.time() - p.stat().st_mtime) < 20 * 3600

    need_fetch = (not skip_v4_fetch) and not (_is_fresh(p_eia) and _is_fresh(p_usda) and _is_fresh(p_yf))
    if need_fetch:
        print("  Refreshing live v4 external states (EIA inventories, USDA PSD, Yahoo curve/macro)...", flush=True)
        eia_df = _fetch_eia_weekly_df()
        if not eia_df.empty:
            eia_df.to_csv(p_eia)
        usda_df = _fetch_usda_psd_monthly_df()
        if not usda_df.empty:
            usda_df.to_csv(p_usda)
        yf_df = _fetch_yahoo_v4_df()
        if not yf_df.empty:
            yf_df.to_csv(p_yf)

    def _read_or_empty(p: Path) -> pd.DataFrame:
        if p.exists() and p.stat().st_size > 20:
            return pd.read_csv(p, index_col=0, parse_dates=True).sort_index()
        return pd.DataFrame()

    return _read_or_empty(p_eia), _read_or_empty(p_usda), _read_or_empty(p_yf)


def _fetch_bis_reer_df() -> pd.DataFrame:
    """Official BIS WS_EER_csv_col.zip -> monthly Broad Real EER (R, B), strictly lagged +1 month."""
    try:
        raw = _fetch_v4_bytes("https://data.bis.org/static/bulk/WS_EER_csv_col.zip", timeout=60)
        zf = zipfile.ZipFile(io.BytesIO(raw))
        fname = next(n for n in zf.namelist() if n.endswith(".csv"))
        df = pd.read_csv(zf.open(fname), low_memory=False)
        date_cols = [c for c in df.columns if len(c) == 7 and c[4] == "-" and c[:4].isdigit()]
        freq_col = next((c for c in df.columns if "FREQ" in c.upper()), None)
        type_col = next((c for c in df.columns if "EER_TYPE" in c.upper()), None)
        bask_col = next((c for c in df.columns if "EER_BASKET" in c.upper()), None)
        area_col = next((c for c in df.columns if "REF_AREA" in c.upper()), None)
        sub = df.copy()
        if freq_col:
            sub = sub[sub[freq_col].astype(str).str.startswith("M")]
        if type_col:
            sub = sub[sub[type_col].astype(str).str.startswith("R")]
        if bask_col:
            sub = sub[sub[bask_col].astype(str).str.startswith("B")]
        out = {}
        for code, col_name in [("US", "reer_us"), ("XM", "reer_ea"), ("JP", "reer_jp"), ("SG", "reer_sg")]:
            row = sub[sub[area_col].astype(str).str.split(":").str[0].str.strip() == code]
            if row.empty:
                continue
            vals = pd.to_numeric(row.iloc[0][date_cols], errors="coerce")
            idx = pd.to_datetime(date_cols) + pd.offsets.MonthEnd(0)
            s = pd.Series(vals.to_numpy(dtype=float), index=idx, name=col_name).dropna().sort_index()
            s.index = s.index + pd.offsets.MonthEnd(1)  # strict +1 month publication lag
            out[col_name] = s
        return pd.DataFrame(out).sort_index() if out else pd.DataFrame()
    except Exception as exc:
        print(f"  [WARN] BIS REER fetch skipped: {exc}", flush=True)
        return pd.DataFrame()


def _fetch_bis_credit_df() -> pd.DataFrame:
    """Official BIS WS_TC_csv_col.zip -> Quarterly Private Non-Fin Credit (% GDP), strictly lagged +2Q (6m)."""
    try:
        raw = _fetch_v4_bytes("https://data.bis.org/static/bulk/WS_TC_csv_col.zip", timeout=60)
        zf = zipfile.ZipFile(io.BytesIO(raw))
        fname = next(n for n in zf.namelist() if n.endswith(".csv"))
        df = pd.read_csv(zf.open(fname), low_memory=False)
        q_cols = [c for c in df.columns if len(c) == 7 and "-Q" in c and c[:4].isdigit()]
        area_col = next((c for c in df.columns if "BORROWERS_CTY" in c.upper() or "REF_AREA" in c.upper()), None)
        borr_col = next((c for c in df.columns if "TC_BORROWERS" in c.upper()), None)
        lend_col = next((c for c in df.columns if "TC_LENDERS" in c.upper()), None)
        unit_col = next((c for c in df.columns if "UNIT_TYPE" in c.upper()), None)
        adj_col = next((c for c in df.columns if "TC_ADJUST" in c.upper()), None)
        sub = df.copy()
        if borr_col:
            sub = sub[sub[borr_col].astype(str).str.split(":").str[0].str.strip() == "P"]
        if lend_col:
            sub = sub[sub[lend_col].astype(str).str.split(":").str[0].str.strip() == "A"]
        if unit_col:
            sub = sub[sub[unit_col].astype(str).str.split(":").str[0].str.strip() == "770"]
        if adj_col:
            sub = sub[sub[adj_col].astype(str).str.split(":").str[0].str.strip() == "A"]

        def _q_end(qstr: str) -> pd.Timestamp:
            return pd.Timestamp(int(qstr[:4]), int(qstr[-1]) * 3, 1) + pd.offsets.MonthEnd(0)

        out = {}
        for code, col_name in [("CN", "bis_credit_gdp_cn"), ("US", "bis_credit_gdp_us")]:
            row = sub[sub[area_col].astype(str).str.split(":").str[0].str.strip() == code]
            if row.empty:
                continue
            vals = pd.to_numeric(row.iloc[0][q_cols], errors="coerce")
            idx = pd.DatetimeIndex([_q_end(q) for q in q_cols])
            s = pd.Series(vals.to_numpy(dtype=float), index=idx, name=col_name).dropna().sort_index()
            s.index = s.index + pd.offsets.MonthEnd(6)  # strict +2 quarter publication lag
            out[col_name] = s
        return pd.DataFrame(out).sort_index() if out else pd.DataFrame()
    except Exception as exc:
        print(f"  [WARN] BIS Credit fetch skipped: {exc}", flush=True)
        return pd.DataFrame()


def _fetch_chicago_nfci_df() -> pd.DataFrame:
    """Official Chicago Fed Weekly NFCI & Credit Subindex CSV."""
    try:
        raw = _fetch_v4_bytes("https://www.chicagofed.org/-/media/publications/nfci/nfci-data-series-csv.csv", timeout=30)
        df = pd.read_csv(io.BytesIO(raw))
        date_c = df.columns[0]
        df[date_c] = pd.to_datetime(df[date_c], errors="coerce")
        df = df.dropna(subset=[date_c]).set_index(date_c).sort_index()
        keep = [c for c in ("NFCI", "ANFCI", "Credit", "Risk", "Leverage") if c in df.columns]
        return df[keep].apply(pd.to_numeric, errors="coerce")
    except Exception as exc:
        print(f"  [WARN] Chicago Fed NFCI fetch skipped: {exc}", flush=True)
        return pd.DataFrame()


def _fetch_nfci_fred_df() -> pd.DataFrame:
    """Official FRED mirrors for Chicago Fed Weekly NFCI, ANFCI & Credit subindex."""
    smap: dict[str, pd.Series] = {}
    for col_name, fred_id in (("NFCI", "NFCI"), ("Credit", "NFCICREDIT"), ("ANFCI", "ANFCI")):
        try:
            s = _fetch_fred_csv_series(fred_id, col_name, timeout=20)
            if not s.empty:
                smap[col_name] = s
        except Exception as exc:
            print(f"  [WARN] FRED {fred_id} fetch skipped: {exc}", flush=True)
    return pd.DataFrame(smap).sort_index() if smap else pd.DataFrame()


def _fetch_commodity_fx_df() -> pd.DataFrame:
    """Yahoo Finance commodity-producer currencies: USD/BRL (BRL=X), AUD/USD (AUDUSD=X), USD/CLP (CLP=X)."""
    import yfinance as yf  # local lazy import

    smap = {}
    for col, tk in [("fx_usdbrl", "BRL=X"), ("fx_audusd", "AUDUSD=X"), ("fx_usdclp", "CLP=X")]:
        try:
            h = yf.Ticker(tk).history(period="max", auto_adjust=True)
            if not h.empty and "Close" in h.columns:
                s = h["Close"].dropna()
                s.index = pd.to_datetime(s.index).tz_localize(None).normalize()
                s = s[~s.index.duplicated(keep="last")]
                smap[col] = s
        except Exception as exc:
            print(f"  [WARN] Yahoo v5 FX {tk} skipped: {exc}", flush=True)
    return pd.DataFrame(smap).sort_index() if smap else pd.DataFrame()


def load_v5_external_states(
    out_dir: Path,
    skip_v4_fetch: bool = False,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    """
    Load or refresh v5 official external states (zero API keys):
      BIS Monthly Broad REER (+1m lag), BIS Quarterly China/US Credit (+2Q lag),
      Chicago Fed Weekly NFCI & Credit, Yahoo Finance Commodity-Producer FX (BRL, AUD, CLP).
    """
    cache_dir = out_dir / "v5_cache"
    cache_dir.mkdir(parents=True, exist_ok=True)
    p_reer = cache_dir / "bis_reer_monthly.csv"
    p_cred = cache_dir / "bis_credit_quarterly.csv"
    p_nfci = cache_dir / "chicago_nfci_weekly.csv"
    p_cfx = cache_dir / "commodity_fx_daily.csv"

    def _is_fresh(p: Path) -> bool:
        return p.exists() and p.stat().st_size > 200 and (time.time() - p.stat().st_mtime) < 20 * 3600

    need_fetch = (not skip_v4_fetch) and not (_is_fresh(p_reer) and _is_fresh(p_cred) and _is_fresh(p_nfci) and _is_fresh(p_cfx))
    if need_fetch:
        print("  Refreshing live v5 external states (BIS REER, BIS Credit, Chicago Fed NFCI, Yahoo Producer FX)...", flush=True)
        reer_df = _fetch_bis_reer_df()
        if not reer_df.empty:
            reer_df.to_csv(p_reer)
        cred_df = _fetch_bis_credit_df()
        if not cred_df.empty:
            cred_df.to_csv(p_cred)
        nfci_df = _fetch_chicago_nfci_df()
        today_ts = pd.Timestamp(datetime.now(timezone.utc).date())
        cf_stale = nfci_df.empty or int((today_ts - nfci_df.index.max()).days) > 21
        if cf_stale:
            cf_last = nfci_df.index.max().strftime("%Y-%m-%d") if not nfci_df.empty else "empty"
            print(f"  [fallback] Chicago Fed CSV stale/empty ({cf_last}); fetching official FRED NFCI & NFCICREDIT...", flush=True)
            fred_nfci = _fetch_nfci_fred_df()
            if not fred_nfci.empty and (nfci_df.empty or fred_nfci.index.max() > nfci_df.index.max()):
                print(f"  [fallback] Using FRED NFCI/NFCICREDIT ({len(fred_nfci)} rows, latest {fred_nfci.index.max():%Y-%m-%d}).", flush=True)
                nfci_df = fred_nfci
        if not nfci_df.empty:
            nfci_df.to_csv(p_nfci)
        cfx_df = _fetch_commodity_fx_df()
        if not cfx_df.empty:
            cfx_df.to_csv(p_cfx)

    def _read_or_empty(p: Path) -> pd.DataFrame:
        if p.exists() and p.stat().st_size > 20:
            return pd.read_csv(p, index_col=0, parse_dates=True).sort_index()
        return pd.DataFrame()

    return _read_or_empty(p_reer), _read_or_empty(p_cred), _read_or_empty(p_nfci), _read_or_empty(p_cfx)


def build_env_state_panel(
    pre_df: pd.DataFrame,
    rat_df: pd.DataFrame,
    ml_df: pd.DataFrame,
    target_dates: pd.DatetimeIndex,
    eia_df: pd.DataFrame | None = None,
    usda_df: pd.DataFrame | None = None,
    yf_df: pd.DataFrame | None = None,
    reer_df: pd.DataFrame | None = None,
    cred_df: pd.DataFrame | None = None,
    nfci_df: pd.DataFrame | None = None,
    cfx_df: pd.DataFrame | None = None,
) -> tuple[pd.DataFrame, dict[str, float]]:
    """Build strictly causal 86-state Macro + Sovereign Curve + Commodity Environment State panel s_t + latest snapshot."""
    max_pre_dt = pre_df.index.max()
    m_pre = pre_df.resample("ME").last().copy()
    m_rat = rat_df.resample("ME").last().copy()
    m_ml = ml_df.resample("ME").last()

    # Auto-detect period-start stamped FRED monthly/quarterly series (existing Sheet1 backfills) and apply
    # conservative publication lags (+1M monthly, +2M quarterly) so causal tests never peek ahead.
    def _is_period_start_q(ser: pd.Series) -> bool:
        s_num = pd.to_numeric(ser, errors="coerce")
        chg_m = s_num.index[s_num.diff().fillna(0.0).abs() > 1e-9].month
        if len(chg_m) < 8:
            return False
        return float(np.isin(chg_m, [1, 4, 7, 10]).mean()) > 0.75

    def _lag_if_needed(ser: pd.Series, months: int) -> pd.Series:
        return pd.to_numeric(ser, errors="coerce").shift(months)

    fred_unlagged = _is_period_start_q(m_pre["US Real GDP (GDPC1, B 2017 USD)"]) if "US Real GDP (GDPC1, B 2017 USD)" in m_pre.columns else False
    if fred_unlagged:
        for col_m in ("US CPI (CPIAUCSL, Index)", "US Unemployment Rate (UNRATE, pct)", "US M2 Money Stock (M2SL, B USD)", "US Exports (BOPTEXP, M USD)", "US Imports (BOPTIMP, M USD)"):
            if col_m in m_pre.columns:
                m_pre[col_m] = _lag_if_needed(m_pre[col_m], 1)
        for col_q in ("US Nominal GDP (GDP, B USD)", "US Real GDP (GDPC1, B 2017 USD)", "US Federal Debt (% GDP, GFDEGDQ188S)"):
            if col_q in m_pre.columns:
                m_pre[col_q] = _lag_if_needed(m_pre[col_q], 2)
        for col_r in ("US_Fiscal_Deficit_TTM_Pct_GDP", "US_Trade_Balance_Pct_GDP", "US_CapEx_Pct_GDP"):
            if col_r in m_rat.columns:
                m_rat[col_r] = _lag_if_needed(m_rat[col_r], 2)

    cpi = m_pre["US CPI (CPIAUCSL, Index)"]
    cpi_yoy = np.log(cpi / cpi.shift(12)) * 100.0

    env = pd.DataFrame(index=m_pre.index)
    # Block A: v3 Core Macro & Rates (13 states)
    env["y10y_level"] = pd.to_numeric(m_pre["US 10Y Yield (pct)"], errors="coerce")
    env["r_real_level"] = pd.to_numeric(m_pre["US 10Y TIPS Real Yield (DFII10, pct)"], errors="coerce")
    env["curve_10y_2y"] = pd.to_numeric(m_rat["US_10Y_2Y_Spread"], errors="coerce")
    env["curve_10y_ff"] = pd.to_numeric(m_rat["US_10Y_FedFunds_Spread"], errors="coerce")
    env["cpi_level"] = cpi_yoy
    env["fiscal_def_level"] = pd.to_numeric(m_rat["US_Fiscal_Deficit_TTM_Pct_GDP"], errors="coerce")
    env["us_ecb_carry"] = pd.to_numeric(m_pre["Fed Funds Rate (pct)"], errors="coerce") - pd.to_numeric(m_pre["ECB Deposit Rate (pct)"], errors="coerce")
    env["us_boj_carry"] = pd.to_numeric(m_pre["Fed Funds Rate (pct)"], errors="coerce") - pd.to_numeric(m_pre["BOJ Policy Rate (pct)"], errors="coerce")

    vol_raw = pd.to_numeric(m_ml.get("vol21d_sp500", pd.Series(np.nan, index=m_pre.index)), errors="coerce")
    env["vol21d_spx"] = np.where(vol_raw < 2.0, vol_raw * 100.0, vol_raw)
    env["z252_hyg_tlt"] = pd.to_numeric(m_ml.get("z252_hyg_tlt", pd.Series(np.nan, index=m_pre.index)), errors="coerce")

    env["debt_to_gdp"] = (
        pd.to_numeric(m_pre["US Federal Debt (% GDP, GFDEGDQ188S)"], errors="coerce")
        if "US Federal Debt (% GDP, GFDEGDQ188S)" in m_pre.columns
        else ENV_NEUTRAL[ENV_IDX["debt_to_gdp"]]
    )
    env["unrate"] = (
        pd.to_numeric(m_pre["US Unemployment Rate (UNRATE, pct)"], errors="coerce")
        if "US Unemployment Rate (UNRATE, pct)" in m_pre.columns
        else ENV_NEUTRAL[ENV_IDX["unrate"]]
    )
    env["hy_oas"] = (
        pd.to_numeric(m_pre["US HY Credit Spread (BAMLH0A0HYM2, pct)"], errors="coerce")
        if "US HY Credit Spread (BAMLH0A0HYM2, pct)" in m_pre.columns
        else ENV_NEUTRAL[ENV_IDX["hy_oas"]]
    )

    # Block B: Expanded Macro Financial & Trade States (8 states)
    env["breakeven_10y"] = env["y10y_level"] - env["r_real_level"]
    exp_yoy = pd.to_numeric(m_pre.get("US Exports (BOPTEXP, M USD)", pd.Series(np.nan, index=m_pre.index)), errors="coerce").pct_change(12) * 100.0
    imp_yoy = pd.to_numeric(m_pre.get("US Imports (BOPTIMP, M USD)", pd.Series(np.nan, index=m_pre.index)), errors="coerce").pct_change(12) * 100.0
    env["us_trade_yoy"] = 0.5 * (exp_yoy + imp_yoy)

    daily_idx = pre_df.index
    if yf_df is not None and not yf_df.empty:
        yfx_d = yf_df.reindex(daily_idx).ffill()
        spx_d = pd.to_numeric(pre_df["S&P 500"], errors="coerce")
        vol_d_raw = pd.to_numeric(ml_df.get("vol21d_sp500", pd.Series(np.nan, index=daily_idx)), errors="coerce").reindex(daily_idx)
        vol_d_pct = np.where(vol_d_raw < 2.0, vol_d_raw * 100.0, vol_d_raw)

        mac_d = pd.DataFrame(index=daily_idx)
        if "idx_vix" in yfx_d.columns:
            mac_d["vix_level"] = yfx_d["idx_vix"]
            mac_d["vrp_spx"] = yfx_d["idx_vix"] - vol_d_pct
            if "idx_vix3m" in yfx_d.columns:
                mac_d["vix_term_ratio"] = yfx_d["idx_vix"] / yfx_d["idx_vix3m"].replace(0, np.nan)
        if "idx_move" in yfx_d.columns:
            mac_d["move_level"] = yfx_d["idx_move"]
        if "idx_djt" in yfx_d.columns:
            rel = yfx_d["idx_djt"] / spx_d.replace(0, np.nan)
            mac_d["freight_rel_mom"] = np.log((rel / rel.shift(63)).where((rel > 0) & (rel.shift(63) > 0))) * 100.0
        if "etf_eem" in yfx_d.columns:
            rel = yfx_d["etf_eem"] / spx_d.replace(0, np.nan)
            mac_d["global_em_rel_mom"] = np.log((rel / rel.shift(63)).where((rel > 0) & (rel.shift(63) > 0))) * 100.0
        mac_m = mac_d.resample("ME").last()
        for c in mac_m.columns:
            env[c] = mac_m[c].reindex(env.index)

        # Block C: Commodity Futures Curve Pure Roll Yield (252d 1-Year Horizon: ETF_252d - Fut_252d - trailing_252d_FF)
        ff_daily = (
            pd.to_numeric(pre_df["Fed Funds Rate (pct)"], errors="coerce")
            .reindex(daily_idx)
            .ffill()
            .fillna(2.0)
            .rolling(252, min_periods=1)
            .mean()
            / 100.0
        )
        roll_d = pd.DataFrame(index=daily_idx)
        for rname, etf_c, fut_c in [
            ("roll_wti", "etf_uso", "WTI Crude (USD/bbl)"),
            ("roll_brent", "etf_bno", "Brent Crude (USD/bbl)"),
            ("roll_natgas", "etf_ung", "Natural Gas (USD/MMBtu)"),
            ("roll_rbob", "etf_uga", "RBOB Gasoline (USD/gal)"),
            ("roll_corn", "etf_corn", "Corn (USc/bu)"),
            ("roll_wheat", "etf_weat", "Wheat (USc/bu)"),
            ("roll_soybeans", "etf_soyb", "Soybeans (USc/bu)"),
            ("roll_sugar", "etf_cane", "Sugar (USc/lb)"),
        ]:
            if etf_c in yfx_d.columns and fut_c in pre_df.columns:
                es = pd.to_numeric(yfx_d[etf_c], errors="coerce")
                fs = pd.to_numeric(pre_df[fut_c], errors="coerce")
                etf_r = np.log((es / es.shift(252)).where((es > 0) & (es.shift(252) > 0)))
                fut_r = np.log((fs / fs.shift(252)).where((fs > 0) & (fs.shift(252) > 0)))
                roll_d[rname] = (etf_r - fut_r - ff_daily).clip(-0.35, 0.35)
        if "roll_wti" in roll_d.columns or "roll_rbob" in roll_d.columns:
            roll_d["roll_ulsd_proxy"] = 0.6 * roll_d.get("roll_wti", 0.0).fillna(0.0) + 0.4 * roll_d.get("roll_rbob", 0.0).fillna(0.0)
        if "etf_dba" in yfx_d.columns:
            es = pd.to_numeric(yfx_d["etf_dba"], errors="coerce")
            dba_r = np.log((es / es.shift(252)).where((es > 0) & (es.shift(252) > 0)))
            agri_terms = []
            for fc in ("Corn (USc/bu)", "Soybeans (USc/bu)", "Wheat (USc/bu)", "Sugar (USc/lb)", "Coffee (USc/lb)"):
                if fc in pre_df.columns:
                    fs = pd.to_numeric(pre_df[fc], errors="coerce")
                    agri_terms.append(np.log((fs / fs.shift(252)).where((fs > 0) & (fs.shift(252) > 0))))
            if agri_terms:
                agri_fut_r = sum(agri_terms) / len(agri_terms)
                roll_d["roll_dba"] = (dba_r - agri_fut_r - ff_daily).clip(-0.35, 0.35)
        roll_m = roll_d.resample("ME").last()
        for c in roll_m.columns:
            env[c] = roll_m[c].reindex(env.index)

    # Block D1: EIA Weekly Energy Inventories vs 5Y same-week seasonal mean + Crude Net Exports (MMbbl/d)
    if eia_df is not None and not eia_df.empty:
        eia_c = eia_df[eia_df.index <= max_pre_dt]
        eia_f = pd.DataFrame(index=eia_c.index)
        woy = eia_c.index.isocalendar().week.astype(int).clip(1, 52)
        for src_col, out_col in [
            ("eia_crude_stocks", "inv_dev_crude"),
            ("eia_gasoline_stocks", "inv_dev_gasoline"),
            ("eia_distillate_stocks", "inv_dev_distillate"),
            ("eia_ng_storage", "inv_dev_natgas"),
        ]:
            if src_col in eia_c.columns:
                s = pd.to_numeric(eia_c[src_col], errors="coerce")
                devs = pd.Series(np.nan, index=eia_c.index, dtype=float)
                for wk in range(1, 53):
                    mask = woy == wk
                    sw = s[mask]
                    roll5 = sw.shift(1).rolling(5, min_periods=2).mean()
                    devs.loc[mask] = ((sw - roll5) / roll5.replace(0, np.nan)) * 100.0
                eia_f[out_col] = devs
        if "eia_crude_exports" in eia_c.columns and "eia_crude_imports" in eia_c.columns:
            net_exp = (pd.to_numeric(eia_c["eia_crude_exports"], errors="coerce") - pd.to_numeric(eia_c["eia_crude_imports"], errors="coerce")) / 1000.0
            eia_f["eia_crude_net_exp_chg"] = net_exp.rolling(4, min_periods=1).mean() - net_exp.shift(52).rolling(4, min_periods=1).mean()
        eia_m = eia_f.resample("ME").last()
        for c in eia_m.columns:
            env[c] = eia_m[c].reindex(env.index, method="ffill")

    # Block D1b: USDA Global Stocks-to-Use deviation vs strictly causal 5Y trailing mean
    if usda_df is not None and not usda_df.empty:
        for short in ("corn", "wheat", "soybeans", "soyoil", "soymeal", "coffee", "sugar"):
            src = f"usda_stu_{short}"
            if src in usda_df.columns:
                s = pd.to_numeric(usda_df[src], errors="coerce")
                ma5 = s.shift(12).rolling(60, min_periods=12).mean()
                env[f"stu_dev_{short}"] = (s - ma5).reindex(env.index, method="ffill")

    # Block D2: Physical Processing, Joint-Product & Acreage Spreads (252d Z-Scores from Agent 2)
    for dst, src in [
        ("z252_crack_321", "z252_crack_321"),
        ("z252_rbob_ho", "z252_rbob_heatingoil"),
        ("z252_soy_crush", "z252_soybean_crush"),
        ("z252_soy_corn", "z252_soybeans_corn"),
        ("z252_oil_meal", "z252_soyoil_soymeal"),
    ]:
        if src in m_ml.columns:
            env[dst] = pd.to_numeric(m_ml[src], errors="coerce")
    if "Brent Crude (USD/bbl)" in pre_df.columns and "WTI Crude (USD/bbl)" in pre_df.columns:
        bw = pd.to_numeric(pre_df["Brent Crude (USD/bbl)"], errors="coerce") - pd.to_numeric(pre_df["WTI Crude (USD/bbl)"], errors="coerce")
        bw_z = (bw - bw.rolling(252, min_periods=63).mean()) / bw.rolling(252, min_periods=63).std().replace(0, np.nan)
        env["z252_brent_wti"] = bw_z.resample("ME").last().reindex(env.index)

    # --- Block E1: BIS Monthly Broad REER (% dev vs strictly causal 10Y trailing mean, +1m lagged) ---
    if reer_df is not None and not reer_df.empty:
        reer_c = reer_df[reer_df.index <= max_pre_dt]
        for src, dst in [
            ("reer_us", "reer_dev_us"),
            ("reer_ea", "reer_dev_ea"),
            ("reer_jp", "reer_dev_jp"),
            ("reer_sg", "reer_dev_sg"),
        ]:
            if src in reer_c.columns:
                s = pd.to_numeric(reer_c[src], errors="coerce").dropna()
                ma10 = s.rolling(120, min_periods=36).mean()
                env[dst] = (((s / ma10) - 1.0) * 100.0).reindex(env.index, method="ffill")

    # --- Block E2: Domar Debt Sustainability & Term-Premium Saturation ---
    if "US Nominal GDP (GDP, B USD)" in m_pre.columns:
        gdp_nom = pd.to_numeric(m_pre["US Nominal GDP (GDP, B USD)"], errors="coerce")
        env["g_nom_trail"] = np.log(gdp_nom / gdp_nom.shift(12)) * 100.0
    if "US 10Y Yield (pct)" in m_pre.columns and "US 3M Yield (pct)" in m_pre.columns:
        env["curve_10y_3m"] = pd.to_numeric(m_pre["US 10Y Yield (pct)"], errors="coerce") - pd.to_numeric(m_pre["US 3M Yield (pct)"], errors="coerce")
    if "US 30Y Yield (pct)" in m_pre.columns and "US 10Y Yield (pct)" in m_pre.columns:
        env["curve_30y_10y"] = pd.to_numeric(m_pre["US 30Y Yield (pct)"], errors="coerce") - pd.to_numeric(m_pre["US 10Y Yield (pct)"], errors="coerce")

    # --- Block E4: Causal 10Y-Detrended Buffett Indicator: ln(S&P 500 / US Nominal GDP) ---
    if "S&P 500" in m_pre.columns and "US Nominal GDP (GDP, B USD)" in m_pre.columns:
        spx_m = pd.to_numeric(m_pre["S&P 500"], errors="coerce")
        gdp_nom = pd.to_numeric(m_pre["US Nominal GDP (GDP, B USD)"], errors="coerce")
        log_sg = np.log((spx_m / gdp_nom).where((spx_m > 0) & (gdp_nom > 0)))
        mu_b = log_sg.rolling(120, min_periods=24).mean()
        sd_b = log_sg.rolling(120, min_periods=24).std().replace(0, np.nan)
        env["z10y_spx_gdp"] = ((log_sg - mu_b) / sd_b).clip(-4.0, 4.0)

    # --- Block E5: BIS China Credit Impulse (strictly lagged +2Q) + China 10Y-2Y Curve ---
    if cred_df is not None and not cred_df.empty and "bis_credit_gdp_cn" in cred_df.columns:
        cred_c = cred_df[cred_df.index <= max_pre_dt]
        cn_c = pd.to_numeric(cred_c["bis_credit_gdp_cn"], errors="coerce").dropna()
        d4 = cn_c - cn_c.shift(4)
        env["cn_credit_impulse"] = (d4 - d4.shift(4)).reindex(env.index, method="ffill")
    if "China 10Y Yield (pct)" in m_pre.columns and "China 2Y Yield (pct)" in m_pre.columns:
        env["cn_curve_10y_2y"] = pd.to_numeric(m_pre["China 10Y Yield (pct)"], errors="coerce") - pd.to_numeric(m_pre["China 2Y Yield (pct)"], errors="coerce")

    # --- Block E6: Chicago Fed Weekly NFCI & Credit Subindex ---
    if nfci_df is not None and not nfci_df.empty:
        nfci_m = nfci_df[nfci_df.index <= max_pre_dt].resample("ME").last()
        if "NFCI" in nfci_m.columns:
            env["nfci_level"] = pd.to_numeric(nfci_m["NFCI"], errors="coerce").reindex(env.index, method="ffill")
        if "Credit" in nfci_m.columns:
            env["nfci_credit"] = pd.to_numeric(nfci_m["Credit"], errors="coerce").reindex(env.index, method="ffill")

    # --- Block E7A: Commodity 10Y Real Marginal Cost Curves (ln(P_c / US_CPI) 10Y Z-scores) ---
    for env_col, asset_col, _ in COMMODITY_REAL_COST_MAP:
        if asset_col in m_pre.columns:
            p = pd.to_numeric(m_pre[asset_col], errors="coerce")
            log_real = np.log((p / cpi).where((p > 0) & (cpi > 0)))
            rm = log_real.rolling(120, min_periods=18).mean()
            rs = log_real.rolling(120, min_periods=18).std().replace(0, np.nan)
            env[env_col] = ((log_real - rm) / rs).clip(-4.0, 4.0)

    # --- Block E7B: Producer-Currency Cost Pass-Through (BRL, CLP, AUD vs 3Y causal mean) ---
    if cfx_df is not None and not cfx_df.empty:
        cfx_m = cfx_df[cfx_df.index <= max_pre_dt].resample("ME").last()
        if "fx_usdbrl" in cfx_m.columns:
            lp = np.log(pd.to_numeric(cfx_m["fx_usdbrl"], errors="coerce").where(lambda s: s > 0))
            env["fx_dev_usdbrl"] = ((lp - lp.rolling(36, min_periods=12).mean()) * 100.0).reindex(env.index, method="ffill")
        if "fx_usdclp" in cfx_m.columns:
            lp = np.log(pd.to_numeric(cfx_m["fx_usdclp"], errors="coerce").where(lambda s: s > 0))
            env["fx_dev_usdclp"] = ((lp - lp.rolling(36, min_periods=12).mean()) * 100.0).reindex(env.index, method="ffill")
        if "fx_audusd" in cfx_m.columns:
            lp = np.log((1.0 / pd.to_numeric(cfx_m["fx_audusd"], errors="coerce")).where(lambda s: s > 0))
            env["fx_dev_usdaud"] = ((lp - lp.rolling(36, min_periods=12).mean()) * 100.0).reindex(env.index, method="ffill")

    # --- Block E8: International 7-Country Sovereign Yield Curves & 2Y Carry ---
    for dst, c10, c2 in [
        ("ea_curve_10y_2y", "EA 10Y Yield (pct)", "EA 2Y Yield (pct)"),
        ("uk_curve_10y_2y", "UK 10Y Yield (pct)", "UK 2Y Yield (pct)"),
        ("jp_curve_10y_2y", "JP 10Y Yield (pct)", "JP 2Y Yield (pct)"),
        ("sg_curve_10y_2y", "SG 10Y Yield (pct)", "SG 2Y Yield (pct)"),
    ]:
        if c10 in m_pre.columns and c2 in m_pre.columns:
            env[dst] = pd.to_numeric(m_pre[c10], errors="coerce") - pd.to_numeric(m_pre[c2], errors="coerce")
    if "US 2Y Yield (pct)" in m_pre.columns:
        us2 = pd.to_numeric(m_pre["US 2Y Yield (pct)"], errors="coerce")
        for dst, cf in [
            ("spread_2y_us_ea", "EA 2Y Yield (pct)"),
            ("spread_2y_us_jp", "JP 2Y Yield (pct)"),
            ("spread_2y_us_sg", "SG 2Y Yield (pct)"),
        ]:
            if cf in m_pre.columns:
                env[dst] = us2 - pd.to_numeric(m_pre[cf], errors="coerce")

    for i, col in enumerate(ENV_STATE_NAMES):
        if col not in env.columns:
            env[col] = ENV_NEUTRAL[i]
        env[col] = pd.to_numeric(env[col], errors="coerce").ffill().fillna(ENV_NEUTRAL[i])

    latest_env = {col: round(float(env[col].iloc[-1]), 3) for col in ENV_STATE_NAMES}
    panel = env.reindex(target_dates)
    for i, col in enumerate(ENV_STATE_NAMES):
        panel[col] = panel[col].fillna(ENV_NEUTRAL[i])
    return panel[ENV_STATE_NAMES], latest_env


def build_1y_panel_v2(pre_df: pd.DataFrame, rat_df: pd.DataFrame) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, dict[str, float], pd.Timestamp]:
    """
    Build monthly-indexed 1-year (12-month) panel for all 7 pure US macro inputs and 34 major assets.
    Returns: (X_realized_1y, X_trailing_1y, Y_realized_1y, latest_trailing_macro_dict, latest_date)
    """
    m_pre = pre_df.resample("ME").last().copy()
    m_rat = rat_df.resample("ME").last().copy()

    # Auto-detect period-start stamped FRED backfills and shift trailing inputs by publication lag
    # (note: forward oracle targets shift(-12) remain aligned on realization window t->t+12m).
    m_pre_lag = m_pre.copy()
    m_rat_lag = m_rat.copy()
    gdpc1_num = pd.to_numeric(m_pre["US Real GDP (GDPC1, B 2017 USD)"], errors="coerce")
    chg_m = gdpc1_num.index[gdpc1_num.diff().fillna(0.0).abs() > 1e-9].month
    if len(chg_m) >= 8 and float(np.isin(chg_m, [1, 4, 7, 10]).mean()) > 0.75:
        for col_m in ("US M2 Money Stock (M2SL, B USD)", "US CPI (CPIAUCSL, Index)"):
            m_pre_lag[col_m] = pd.to_numeric(m_pre_lag[col_m], errors="coerce").shift(1)
        m_pre_lag["US Real GDP (GDPC1, B 2017 USD)"] = pd.to_numeric(m_pre_lag["US Real GDP (GDPC1, B 2017 USD)"], errors="coerce").shift(2)
        for col_r in ("US_Fiscal_Deficit_TTM_Pct_GDP", "US_Trade_Balance_Pct_GDP", "US_CapEx_Pct_GDP"):
            m_rat_lag[col_r] = pd.to_numeric(m_rat_lag[col_r], errors="coerce").shift(2)

    m2 = m_pre["US M2 Money Stock (M2SL, B USD)"]
    gdpc1 = m_pre["US Real GDP (GDPC1, B 2017 USD)"]
    cpi = m_pre["US CPI (CPIAUCSL, Index)"]
    dfii10 = m_pre["US 10Y TIPS Real Yield (DFII10, pct)"]

    fiscal_gdp = m_rat["US_Fiscal_Deficit_TTM_Pct_GDP"]
    trade_gdp = m_rat["US_Trade_Balance_Pct_GDP"]
    capex_gdp = m_rat["US_CapEx_Pct_GDP"]

    g_m_yoy = np.log(m2 / m2.shift(12)) * 100.0
    g_y_yoy = np.log(gdpc1 / gdpc1.shift(12)) * 100.0
    pi_cpi_yoy = np.log(cpi / cpi.shift(12)) * 100.0

    # Unlagged series define realized oracle forward macro (t -> t+12m]
    real_base = pd.DataFrame(index=m_pre.index)
    real_base["g_M"] = g_m_yoy
    real_base["g_Y"] = g_y_yoy
    real_base["d_Fiscal_GDP"] = fiscal_gdp - fiscal_gdp.shift(12)
    real_base["d_Trade_GDP"] = trade_gdp - trade_gdp.shift(12)
    real_base["d_pi_CPI"] = pi_cpi_yoy - pi_cpi_yoy.shift(12)
    real_base["d_r_real"] = dfii10 - dfii10.shift(12)
    real_base["d_CapEx_GDP"] = capex_gdp - capex_gdp.shift(12)

    # Publication-lagged series define strictly causal trailing macro available at time t
    m2_l = m_pre_lag["US M2 Money Stock (M2SL, B USD)"]
    gdpc1_l = m_pre_lag["US Real GDP (GDPC1, B 2017 USD)"]
    cpi_l = m_pre_lag["US CPI (CPIAUCSL, Index)"]
    fiscal_l = m_rat_lag["US_Fiscal_Deficit_TTM_Pct_GDP"]
    trade_l = m_rat_lag["US_Trade_Balance_Pct_GDP"]
    capex_l = m_rat_lag["US_CapEx_Pct_GDP"]
    pi_l = np.log(cpi_l / cpi_l.shift(12)) * 100.0

    trail = pd.DataFrame(index=m_pre.index)
    trail["g_M"] = np.log(m2_l / m2_l.shift(12)) * 100.0
    trail["g_Y"] = np.log(gdpc1_l / gdpc1_l.shift(12)) * 100.0
    trail["d_Fiscal_GDP"] = fiscal_l - fiscal_l.shift(12)
    trail["d_Trade_GDP"] = trade_l - trade_l.shift(12)
    trail["d_pi_CPI"] = pi_l - pi_l.shift(12)
    trail["d_r_real"] = dfii10 - dfii10.shift(12)
    trail["d_CapEx_GDP"] = capex_l - capex_l.shift(12)

    # Latest trailing 1Y macro snapshot as of last month in Agent 2
    latest_dt = trail.index[-1]
    latest_macro = {k: float(trail[k].iloc[-1]) for k in MACRO_INPUT_NAMES}

    # Forward realized 1Y macro over (t -> t+12m]
    fwd_macro = real_base.shift(-12)

    # Forward realized 1Y asset returns over (t -> t+12m]
    fwd_ret = pd.DataFrame(index=m_pre.index)
    for asset in MAJOR_ASSETS_V2:
        col = asset.name
        s = pd.to_numeric(m_pre[col], errors="coerce")
        s_next = s.shift(-12)
        if asset.unit == "bps":
            fwd_ret[col] = (s_next - s) * 100.0
        else:
            valid = (s > 0.0) & (s_next > 0.0)
            r = pd.Series(np.nan, index=s.index, dtype=np.float64)
            r[valid] = (s_next[valid] / s[valid] - 1.0) * 100.0
            fwd_ret[col] = r

    ok_macro = fwd_macro[MACRO_INPUT_NAMES].notna().all(axis=1)
    ok_assets = fwd_ret.notna().sum(axis=1) >= 20
    keep = ok_macro & ok_assets

    X_real = fwd_macro.loc[keep, MACRO_INPUT_NAMES].copy()
    X_trail = trail.loc[keep, MACRO_INPUT_NAMES].copy()
    Y_real = fwd_ret.loc[keep, [a.name for a in MAJOR_ASSETS_V2]].copy()

    return X_real, X_trail, Y_real, latest_macro, latest_dt


# =============================================================================
# 4. BLIND BACKTEST & BENCHMARK ENGINE (NEWEY-WEST HAC + STRICTLY LEAK-FREE OLS)
# =============================================================================


def newey_west_mean_tstat(series: np.ndarray, lags: int = 11) -> tuple[float, float]:
    x = np.asarray(series, dtype=np.float64)
    x = x[np.isfinite(x)]
    n = len(x)
    if n < 5:
        return np.nan, np.nan
    mu = float(np.mean(x))
    e = x - mu
    gamma0 = float(np.dot(e, e) / n)
    var_lr = gamma0
    max_l = min(lags, n - 2)
    for lag in range(1, max_l + 1):
        w = 1.0 - lag / (max_l + 1.0)
        gamma_l = float(np.dot(e[lag:], e[:-lag]) / n)
        var_lr += 2.0 * w * gamma_l
    se = math.sqrt(max(1e-12, var_lr / n))
    t_stat = mu / se
    p_val = float(2.0 * stats.t.sf(abs(t_stat), df=max(1, n - 1)))
    return float(t_stat), p_val


def evaluate_predictions(
    Y_pred: np.ndarray,
    Y_act: np.ndarray,
    eq_prior: np.ndarray,
    dates: pd.DatetimeIndex,
    hac_lags: int = 11,
    asset_indices: list[int] | None = None,
) -> dict[str, Any]:
    n, _ = Y_act.shape
    sel_idx = list(range(len(MAJOR_ASSETS_V2))) if asset_indices is None else list(asset_indices)
    sel_assets = [MAJOR_ASSETS_V2[j] for j in sel_idx]
    trad_idx = [j for j in sel_idx if MAJOR_ASSETS_V2[j].unit == "%"]

    per_asset_rows = []
    for j in sel_idx:
        a = MAJOR_ASSETS_V2[j]
        p = Y_pred[:, j]
        y = Y_act[:, j]
        ok = np.isfinite(p) & np.isfinite(y)
        nk = int(np.sum(ok))
        pk, yk = p[ok], y[ok]

        mae = float(np.mean(np.abs(yk - pk)))
        rmse = float(math.sqrt(np.mean((yk - pk) ** 2)))
        hit = float(np.mean(np.sign(pk) == np.sign(yk)) * 100.0)
        eq_val = float(eq_prior[j])
        excess_hit = float(np.mean(np.sign(pk - eq_val) == np.sign(yk - eq_val)) * 100.0)

        if np.std(pk) > 1e-12 and np.std(yk) > 1e-12:
            r_val = float(np.corrcoef(pk, yk)[0, 1])
            rho_val = float(stats.spearmanr(pk, yk).statistic)
        else:
            r_val, rho_val = 0.0, 0.0

        mse_model = float(np.mean((yk - pk) ** 2))
        mse_eq = float(np.mean((yk - eq_val) ** 2))
        r2_vs_eq = 1.0 - mse_model / mse_eq if mse_eq > 1e-12 else 0.0

        per_asset_rows.append(
            {
                "Asset": a.short_name,
                "Column": a.name,
                "Asset_Class": a.asset_class,
                "Unit": a.unit,
                "N_Windows": nk,
                "Hit_Rate_Pct": round(hit, 2),
                "Excess_Dir_Hit_Pct": round(excess_hit, 2),
                "Pearson_r": round(r_val, 3),
                "Spearman_rho": round(rho_val, 3),
                "MAE": round(mae, 2),
                "RMSE": round(rmse, 2),
                "OOS_R2_vs_EqPrior": round(r2_vs_eq, 3),
                "Mean_Pred": round(float(np.mean(pk)), 2),
                "Mean_Actual": round(float(np.mean(yk)), 2),
            }
        )

    per_asset_df = pd.DataFrame(per_asset_rows)

    rank_ics, topq_rets, botq_rets, ls_spreads, ew_rets = [], [], [], [], []
    min_cs = 6 if len(trad_idx) < 20 else 10
    for i in range(n):
        p_i = Y_pred[i, trad_idx]
        y_i = Y_act[i, trad_idx]
        ok = np.isfinite(p_i) & np.isfinite(y_i)
        if np.sum(ok) < min_cs:
            rank_ics.append(np.nan)
            topq_rets.append(np.nan)
            botq_rets.append(np.nan)
            ls_spreads.append(np.nan)
            ew_rets.append(np.nan)
            continue
        ps, ys = p_i[ok], y_i[ok]
        ric = float(stats.spearmanr(ps, ys).statistic) if (np.std(ps) > 1e-12 and np.std(ys) > 1e-12) else 0.0
        rank_ics.append(ric)
        q = max(3, len(ps) // 4)
        order = np.argsort(ps)
        bot_r = float(np.mean(ys[order[:q]]))
        top_r = float(np.mean(ys[order[-q:]]))
        topq_rets.append(top_r)
        botq_rets.append(bot_r)
        ls_spreads.append(top_r - bot_r)
        ew_rets.append(float(np.mean(ys)))

    rank_ic_arr = np.array(rank_ics, dtype=np.float64)
    ls_arr = np.array(ls_spreads, dtype=np.float64)
    topq_arr = np.array(topq_rets, dtype=np.float64)
    botq_arr = np.array(botq_rets, dtype=np.float64)
    ew_arr = np.array(ew_rets, dtype=np.float64)

    ic_t, ic_p = newey_west_mean_tstat(rank_ic_arr, lags=hac_lags)
    ls_t, ls_p = newey_west_mean_tstat(ls_arr, lags=hac_lags)

    trad_df = per_asset_df[per_asset_df["Unit"] == "%"]
    yld_df = per_asset_df[per_asset_df["Unit"] == "bps"]

    summary = {
        "n_windows": int(n),
        "start_date": str(dates[0].date()),
        "end_date": str(dates[-1].date()),
        "avg_hit_rate_all24_pct": round(float(per_asset_df["Hit_Rate_Pct"].mean()), 2),
        "avg_hit_rate_tradable21_pct": round(float(trad_df["Hit_Rate_Pct"].mean()), 2),
        "avg_hit_rate_yields3_pct": round(float(yld_df["Hit_Rate_Pct"].mean()), 2) if len(yld_df) > 0 else None,
        "avg_pearson_r_all24": round(float(per_asset_df["Pearson_r"].mean()), 3),
        "avg_pearson_r_tradable21": round(float(trad_df["Pearson_r"].mean()), 3),
        "avg_pearson_r_yields3": round(float(yld_df["Pearson_r"].mean()), 3) if len(yld_df) > 0 else None,
        "avg_spearman_rho_all24": round(float(per_asset_df["Spearman_rho"].mean()), 3),
        "avg_mae_tradable21_pct": round(float(trad_df["MAE"].mean()), 2),
        "avg_rmse_tradable21_pct": round(float(trad_df["RMSE"].mean()), 2),
        "avg_mae_yields3_bps": round(float(yld_df["MAE"].mean()), 1) if len(yld_df) > 0 else None,
        "median_oos_r2_vs_eq_all24": round(float(per_asset_df["OOS_R2_vs_EqPrior"].median()), 3),
        "mean_cross_sec_rank_ic": round(float(np.nanmean(rank_ic_arr)), 4),
        "pct_positive_rank_ic": round(float(np.nanmean(rank_ic_arr > 0) * 100.0), 1),
        "rank_ic_hac_tstat": round(float(ic_t), 2) if math.isfinite(ic_t) else None,
        "rank_ic_hac_pval": round(float(ic_p), 5) if math.isfinite(ic_p) else None,
        "mean_topq_1y_ret_pct": round(float(np.nanmean(topq_arr)), 2),
        "mean_botq_1y_ret_pct": round(float(np.nanmean(botq_arr)), 2),
        "mean_ew_1y_ret_pct": round(float(np.nanmean(ew_arr)), 2),
        "mean_ls_spread_1y_pct": round(float(np.nanmean(ls_arr)), 2),
        "ls_win_rate_pct": round(float(np.nanmean(ls_arr > 0) * 100.0), 1),
        "ls_hac_tstat": round(float(ls_t), 2) if math.isfinite(ls_t) else None,
    }

    window_series = pd.DataFrame(
        {
            "Start_Date": dates.strftime("%Y-%m-%d"),
            "CrossSec_Rank_IC": rank_ic_arr,
            "TopQ_1Y_Ret_Pct": topq_arr,
            "BotQ_1Y_Ret_Pct": botq_arr,
            "EW_1Y_Ret_Pct": ew_arr,
            "TopMinusBot_Spread_Pct": ls_arr,
        }
    )
    return {"summary": summary, "per_asset_df": per_asset_df, "window_series": window_series}


def run_expanding_ols_oracle_benchmark(
    X_all: np.ndarray,
    Y_all: np.ndarray,
    min_completed_months: int = 60,
    ridge_lambda: float = 0.05,
) -> tuple[np.ndarray, int]:
    """Strictly leak-free expanding OLS on completed past 1Y windows ending <= t."""
    n, p = X_all.shape
    m = Y_all.shape[1]
    t_start = min_completed_months + 12
    Y_pred = np.full((n, m), np.nan, dtype=np.float64)

    for t in range(t_start, n):
        train_end = t - 11
        X_tr = X_all[:train_end]
        xm = np.mean(X_tr, axis=0)
        xs = np.where(np.std(X_tr, axis=0) > 1e-9, np.std(X_tr, axis=0), 1.0)
        Z_tr = (X_tr - xm) / xs
        z_t = (X_all[t] - xm) / xs
        for j in range(m):
            y_tr = Y_all[:train_end, j]
            ok = np.isfinite(y_tr)
            if np.sum(ok) < 24:
                continue
            A = np.column_stack([np.ones(int(np.sum(ok))), Z_tr[ok]])
            reg = np.eye(p + 1) * ridge_lambda
            reg[0, 0] = 0.0
            beta = np.linalg.solve(A.T @ A + reg, A.T @ y_tr[ok])
            pred = float(np.r_[1.0, z_t] @ beta)
            y_sd = max(1.0, float(np.std(y_tr[ok], ddof=1)))
            y_mu = float(np.mean(y_tr[ok]))
            Y_pred[t, j] = float(np.clip(pred, y_mu - 3.5 * y_sd, y_mu + 3.5 * y_sd))
    return Y_pred, t_start


# =============================================================================
# 5. SHEET BUILDERS (7 FORMATTED TABS + HEATMAPS + 8 NATIVE CHARTS)
# =============================================================================


def build_executive_summary_tab(
    dest_id: str,
    agent2_id: str,
    net: EconMoENetV3,
    latest_dt: pd.Timestamp,
    live_diag: dict[str, Any],
    damp_diag: dict[str, Any],
    taylor_diag: dict[str, Any],
    consensus_diag: dict[str, Any],
    eval_full: dict[str, Any],
    eval_annual: dict[str, Any],
    eval_oos_v3: dict[str, Any],
    eval_oos_ols: dict[str, Any],
    eval_causal_env: dict[str, Any],
    feed_health: dict[str, Any] | None = None,
) -> list[list[Any]]:
    pinfo = net.parameter_summary()
    sf = eval_full["summary"]
    sa = eval_annual["summary"]
    so3 = eval_oos_v3["summary"]
    so_ols = eval_oos_ols["summary"]
    sc = eval_causal_env["summary"]
    env = live_diag["env_state"]
    ft = live_diag["film_telemetry"]

    rows: list[list[Any]] = [
        ["SECTION 1: AGENT 7 — ECONMOE-NET V5 ZERO-TRAINING 7-INPUT, 86-STATE MACRO + CURVE + COMMODITY FiLM NETWORK (RUN METADATA)"],
        ["Metric", "Value", "Details / Economic Methodology", "Status"],
        ["Agent Role", "Agent 7: EconMoE-Net v5 (7-Input, 86-State Macro + Curve + Commodity FiLM Net)", "7 pure US expected 1Y macro inputs + 86 observable macro/curve/FX/commodity states -> 6 channels -> 7 regimes -> 34 major global assets", "Active"],
        ["Zero-Training Guarantee", f"{pinfo['historically_trained_parameters']} historically trained params ({pinfo['total_theory_parameters']} theory params)", "Pure first principles: Bond Convexity, Domar FTPL & Term-Premium, Convex AS / Okun, Buffett Valuation, BIS REER PPP, China Credit Impulse, 7-Country Yield Curves, NFCI FinAccel, EIA/USDA Cobweb, Real Cost Floors, Producer FX", "Verified"],
        ["Agent 2 + v5 Feeds", agent2_id or "Local Agent 2 CSV", "Preprocessed_Data (34 assets, 17 FRED series, 7-country sovereign curves) + EIA + USDA PSD + Yahoo Roll/Stress/ProducerFX + BIS REER + BIS Credit + Chicago Fed NFCI", "Verified"],
        ["Agent 7 Output Sheet", dest_id, "7 formatted tabs + heatmap color scales + 8 native embedded charts + JSON feed", "Published"],
        ["Latest Macro Date", str(latest_dt.date()), f"Backtest sample: {sf['n_windows']} rolling 1Y windows ({sf['start_date']} -> {sf['end_date']}) & {sa['n_windows']} independent annual episodes", "Clean"],
        [""],
        ["SECTION 2: LIVE MACRO REGIME DIAGNOSIS, 86-STATE ENV TELEMETRY (s_t) & BLIND BACKTEST SCORECARD"],
        ["Metric", "Value", "Details / Interpretation", "Status"],
        ["Live Trailing 1Y Regime", f"{live_diag['primary_regime']} ({live_diag['primary_prob_pct']}%)", f"Secondary: {live_diag['secondary_regime']} ({live_diag['secondary_prob_pct']}%) | Confidence={live_diag['regime_confidence']:.2f}", "Live"],
        ["Market Consensus (2027 1Y)", f"{consensus_diag['primary_regime']} ({consensus_diag['primary_prob_pct']}%)", f"{MARKET_CONSENSUS_LABEL} | Secondary: {consensus_diag['secondary_regime']} ({consensus_diag['secondary_prob_pct']}%)", "Consensus"],
        ["Stage-1 FinAccel Auto (Causal)", f"{taylor_diag['primary_regime']} ({taylor_diag['primary_prob_pct']}%)", f"Zero-training Taylor + Estrella-Mishkin (10Y-3M/2Y) + NFCI Financial Accelerator causal 7-input forecast | 2nd: {taylor_diag['secondary_regime']} ({taylor_diag['secondary_prob_pct']}%)", "Causal"],
        ["Dampened 1Y Forward Baseline", f"{damp_diag['primary_regime']} ({damp_diag['primary_prob_pct']}%)", f"0.35x mean-reverting baseline + live v5 86-state FiLM env | Secondary: {damp_diag['secondary_regime']} ({damp_diag['secondary_prob_pct']}%)", "Forecast"],
        ["Macro & Curve Env State (s_t)", f"TLT Dur={ft['dur_tlt_gain']:.2f}x | Domar={ft['domar_gate']:.2f} | AS_Tight={ft['as_tightness']:.2f} | BuffettZ={env['z10y_spx_gdp']:+.2f} | NFCI={env['nfci_level']:+.2f}", f"y10Y={env['y10y_level']:.2f}%, gNom={env['g_nom_trail']:.2f}%, 10Y-3M={env['curve_10y_3m']:+.2f}, Debt/GDP={env['debt_to_gdp']:.1f}%, U={env['unrate']:.1f}%, REER_US={env['reer_dev_us']:+.1f}%, REER_JP={env['reer_dev_jp']:+.1f}%, CN_Imp={env['cn_credit_impulse']:+.1f}pp", "FiLM v5"],
        ["Commodity Storage & Curve State", f"Energy Inv={ft['avg_energy_inv_dev']:+.1f}% | Agri STU={ft['avg_agri_stu_dev']:+.1f}pp | Avg Roll={ft['avg_comm_roll']:+.1f}%", f"Crude={env['inv_dev_crude']:+.1f}%, NatGas={env['inv_dev_natgas']:+.1f}%, CornSTU={env['stu_dev_corn']:+.1f} | USDBRL={env['fx_dev_usdbrl']:+.1f}%, USDCLP={env['fx_dev_usdclp']:+.1f}%, EA/JP/CN 10-2={env['ea_curve_10y_2y']:+.2f}/{env['jp_curve_10y_2y']:+.2f}/{env['cn_curve_10y_2y']:+.2f}", "Physical v5"],
        ["Oracle 1Y Accuracy (All 34 Assets, v5)", f"Hit={sf['avg_hit_rate_all24_pct']:.1f}% | r={sf['avg_pearson_r_all24']:+.3f} | Rank IC={sf['mean_cross_sec_rank_ic']:+.4f}", f"HAC t={sf['rank_ic_hac_tstat']:+.2f} | TopQ-BotQ Spread={sf['mean_ls_spread_1y_pct']:+.2f}%/yr (Win={sf['ls_win_rate_pct']:.1f}%) | MAE={sf['avg_mae_tradable21_pct']:.2f}%", "Backtest"],
        ["Independent Annual (Non-Overlapping)", f"Hit={sa['avg_hit_rate_all24_pct']:.1f}% | r={sa['avg_pearson_r_all24']:+.3f} | Rank IC={sa['mean_cross_sec_rank_ic']:+.4f}", f"{sa['n_windows']} non-overlapping eps | t={sa['rank_ic_hac_tstat']:+.2f} | TopQ-BotQ Spread={sa['mean_ls_spread_1y_pct']:+.2f}%/yr (Win={sa['ls_win_rate_pct']:.1f}%)", "Backtest"],
        ["Matched OOS (Oracle Macro) vs OLS", f"EconMoE v5 (0-Trained): r={so3['avg_pearson_r_all24']:+.3f}, IC={so3['mean_cross_sec_rank_ic']:+.4f}", f"Both receive oracle 1Y macro | vs Historical OLS ({(len(MACRO_INPUT_NAMES) + 1) * len(MAJOR_ASSETS_V2)} fitted params): r={so_ols['avg_pearson_r_all24']:+.3f}, IC={so_ols['mean_cross_sec_rank_ic']:+.4f}, Spread={so3['mean_ls_spread_1y_pct']:+.1f}% vs {so_ols['mean_ls_spread_1y_pct']:+.1f}%", "Oracle OOS"],
        ["Strictly Causal Forward (Zero Future Macro)", f"Hit={sc['avg_hit_rate_all24_pct']:.1f}% | r={sc['avg_pearson_r_all24']:+.3f} | Rank IC={sc['mean_cross_sec_rank_ic']:+.4f} (t={sc['rank_ic_hac_tstat']:+.2f})", f"v5 86-State FiLM ONLY (pub-lagged FRED, revised-vintage caveat): TopQ-BotQ={sc['mean_ls_spread_1y_pct']:+.2f}%/yr (Win={sc['ls_win_rate_pct']:.1f}%)", "Causal"],
        [""],
        ["SECTION 3: CURRENT 1-YEAR MAJOR ASSET EXPECTATIONS (34 ASSETS: CONSENSUS 2027, FINACCEL AUTO, DAMPENED & LIVE)"],
        ["Rank", "Asset", "Asset_Class", "Unit", "Consensus_2027_1Y", "Taylor_Auto_1Y", "Dampened_Fwd_1Y", "Live_Cont_1Y", "Env_Carry_FiLM", "Oracle_Hit_Pct", "Oracle_Corr_r", "Tactical_Stance"],
    ]

    hit_map = dict(zip(eval_full["per_asset_df"]["Column"], eval_full["per_asset_df"]["Hit_Rate_Pct"]))
    r_map = dict(zip(eval_full["per_asset_df"]["Column"], eval_full["per_asset_df"]["Pearson_r"]))
    live_map = {row["asset"]: row for row in live_diag["asset_forecasts"]}
    damp_map = {row["asset"]: row for row in damp_diag["asset_forecasts"]}
    taylor_map = {row["asset"]: row for row in taylor_diag["asset_forecasts"]}

    trad_rows = [r for r in consensus_diag["asset_forecasts"] if r["unit"] == "%"]
    trad_rows.sort(key=lambda x: x["expected_1y"] / max(1.0, x["implied_vol_1y"]), reverse=True)
    yld_rows = [r for r in consensus_diag["asset_forecasts"] if r["unit"] == "bps"]

    for rank_i, r in enumerate(trad_rows + yld_rows, start=1):
        lv = live_map[r["asset"]]
        dm = damp_map[r["asset"]]
        ty = taylor_map[r["asset"]]
        rows.append(
            [
                rank_i,
                r["short_name"],
                r["asset_class"],
                r["unit"],
                r["expected_1y"],
                ty["expected_1y"],
                dm["expected_1y"],
                lv["expected_1y"],
                r["env_carry"],
                hit_map.get(r["asset"], ""),
                r_map.get(r["asset"], ""),
                r["stance"],
            ]
        )

    rows.extend(
        [
            [""],
            ["SECTION 4: WORKBOOK TAB DIRECTORY"],
            ["Tab_Name", "Granularity", "Primary Contents", "Recommended Usage"],
            ["Executive_Summary", "Overview", "EconMoE-Net v5 FiLM metadata, live 86-state Macro & Commodity telemetry, feed health, 34-asset Consensus/Taylor/Live views & blind scorecard", "Start here for executive summary"],
            ["Visual_Dashboard", "8 Native Charts", "Consensus/Taylor/Live regimes, 19Y regime evolution, 31-asset 1Y forecasts, 34-asset accuracy, v5 vs v4 vs v3 vs OLS, TLT/USDJPY tracking", "Visual gallery across Agent 7 v5"],
            ["Interactive_Scenario_Matrix", "Env State + 34x13 + 3Y", "Active 86-state Macro & Commodity FiLM telemetry + 34 assets x 13 scenarios (Consensus, Taylor Auto, 7 regimes, AI CapEx, Tariff Stagflation) + 3Y path", "Macro & commodity scenario planning"],
            ["Asset_Return_Forecasts", "34 Major Assets (15 Comm)", "Full v5 decomposition (Equilibrium + FiLM Env Carry + Direct Skip + Regime MoE) across all 34 assets + IQR bands", "Portfolio allocation & risk budgeting"],
            ["Rolling_Regime_History", f"{sf['n_windows']} Months", "Complete rolling 1Y macro inputs, Macro/Commodity Env States (VIX, MOVE, EIA Crude/NatGas, Debt/GDP, UNRATE, HY OAS, REER, NFCI), FiLM & Rank IC", "Historical regime & FiLM telemetry audit"],
            ["Annual_Regime_Audit", f"{sa['n_windows']} Independent Years", "Non-overlapping independent annual audit (2007-2026) with zero overlap autocorrelation: regimes & Pred vs Actual", "Audit historical crises & booms"],
            ["Backtest_Accuracy_and_Benchmarks", "20 Benchmarks + 34 Assets", "Head-to-head v5 vs v4 vs v3 vs v2 vs Linear vs EqPrior vs OLS & Strictly Causal Zero-Foresight tests (34-asset & 15-commodity) + 34-asset accuracy", "Verify zero-training statistical edge"],
        ]
    )
    if feed_health:
        rows.extend([
            [""],
            ["SECTION 5: EXTERNAL FEED HEALTH & COVERAGE AUDIT"],
            ["Feed", "Rows", "Last_Date", "Status_Notes"],
        ])
        for fname, info in feed_health.items():
            rows.append([fname, info.get("rows", 0), info.get("last_date") or "missing", info.get("status", "unknown")])
    return normalize_rect(rows)


def build_scenario_matrix_tab(
    net: EconMoENetV3,
    live_macro: dict[str, float],
    damp_macro: dict[str, float],
    taylor_macro: dict[str, float],
    latest_env: dict[str, float],
) -> tuple[list[list[Any]], dict[str, dict[str, Any]]]:
    scenario_order: list[tuple[str, str, dict[str, float]]] = [
        ("Current_Dampened_Fwd", "Current Dampened 1Y Forward (+0.35x + Live Env)", damp_macro),
        ("Taylor_Curve_Auto", "Stage-1 Zero-Train Taylor Rule + Yield Curve Auto", taylor_macro),
        ("Market_Consensus_2027", MARKET_CONSENSUS_LABEL, MARKET_CONSENSUS_2027),
        ("Current_Live_Cont", "Current Live 1Y Continuation (1.0x + Live Env)", live_macro),
        ("Goldilocks", "R1: Goldilocks Disinflation", SCENARIO_PRESETS_V2["goldilocks"]),
        ("Growth_Normalization", "R2: Growth Normalization (Good Rate Rise)", SCENARIO_PRESETS_V2["growth_normalization"]),
        ("Reflation_Boom", "R3: Reflation Boom", SCENARIO_PRESETS_V2["reflation"]),
        ("Hawkish_Tightening", "R4: Hawkish Tightening (2022-Style)", SCENARIO_PRESETS_V2["hawkish"]),
        ("Stagflation_Shock", "R5: Stagflation Supply Shock", SCENARIO_PRESETS_V2["stagflation"]),
        ("Deflation_Recession", "R6: Deflationary Recession / Crisis", SCENARIO_PRESETS_V2["recession"]),
        ("QE_Policy_Rescue", "R7: QE & Fiscal Policy Rescue", SCENARIO_PRESETS_V2["qe_rescue"]),
        ("Custom_AI_CapEx_Boom", "Custom 1: AI CapEx Boom + Mild Sticky Infl", SCENARIO_PRESETS_V2["ai_capex_boom"]),
        ("Custom_Tariff_Stagfl", "Custom 2: Tariff / Supply Stagflation", SCENARIO_PRESETS_V2["tariff_stagflation"]),
    ]

    diags: dict[str, dict[str, Any]] = {}
    for key, _, inp in scenario_order:
        diags[key] = net.diagnose_scenario(inp, env=latest_env)

    ft = diags["Current_Dampened_Fwd"]["film_telemetry"]
    rows: list[list[Any]] = [
        ["SECTION 1: ACTIVE ENVIRONMENT STATE (s_t) & ORTHOGONAL FiLM CONDITIONING TELEMETRY"],
        ["Metric", "Live_Value", "Neutral_Prior", "FiLM_Mechanism / Economic Role"],
        ["y10y_level (%)", round(latest_env["y10y_level"], 2), ENV_NEUTRAL[0], f"Exact Bond Modified Duration Convexity -> TLT Dur Gain = {ft['dur_tlt_gain']:.3f}x"],
        ["r_real_level (%)", round(latest_env["r_real_level"], 2), ENV_NEUTRAL[1], "Starting 10Y TIPS real yield competition vs equity multiples"],
        ["curve_10y_2y (% pts)", round(latest_env["curve_10y_2y"], 2), ENV_NEUTRAL[2], "Estrella-Mishkin slope feeding Stage-1 Taylor-Curve Auto growth forecast"],
        ["fiscal_def_level (% GDP)", round(latest_env["fiscal_def_level"], 2), ENV_NEUTRAL[5], f"Fiscal Dominance / FTPL -> FiscalDom = {ft['fiscal_dom']:.3f} (Gold/Silver & 30Y)"],
        ["debt_to_gdp (% GDP)", round(latest_env["debt_to_gdp"], 2), ENV_NEUTRAL[10], "FRED GFDEGDQ188S federal public debt % GDP (>95% amplifies FTPL)"],
        ["unrate (%)", round(latest_env["unrate"], 2), ENV_NEUTRAL[11], f"FRED UNRATE Phillips Curve -> Labor Slack = {ft['labor_slack']:+.3f} (NAIRU 4.5%)"],
        ["vol21d_spx (% ann)", round(latest_env["vol21d_spx"], 2), ENV_NEUTRAL[8], f"Market stress & credit valuation -> Risk Discount = {ft['risk_discount']:+.3f}"],
        ["z252_hyg_tlt (sigma) / hy_oas (%)", f"{latest_env['z252_hyg_tlt']:+.2f}s / {latest_env['hy_oas']:.2f}%", f"0.00s / {ENV_NEUTRAL[12]:.2f}%", "Credit risk-premium discount (HYG/TLT Z-score + FRED BAMLH0A0HYM2 OAS)"],
        ["^MOVE / ^VIX / VRP / VIX-Ratio", f"MOVE={latest_env['move_level']:.0f} | VIX={latest_env['vix_level']:.1f} | VRP={latest_env['vrp_spx']:+.1f} | Ratio={latest_env['vix_term_ratio']:.2f}", "85 / 19.0 / +4.0 / 0.92", f"Expanded Macro Stress -> MOVE_Stress={ft['move_stress']:+.2f} | VRP_Panic={ft['vrp_panic']:+.2f} | TradePulse={ft['trade_pulse']:+.2f}"],
        ["EIA Energy Stocks vs 5Y Avg (%)", f"Crude={latest_env['inv_dev_crude']:+.1f}% | Gas={latest_env['inv_dev_gasoline']:+.1f}% | ULSD={latest_env['inv_dev_distillate']:+.1f}% | NG={latest_env['inv_dev_natgas']:+.1f}%", "0.0% (5Y norm)", "Kaldor-Ezekiel 12M Cobweb Supply-Response + Stockout Convexity FiLM"],
        ["USDA Global Stocks-to-Use Dev (pp)", f"Corn={latest_env['stu_dev_corn']:+.1f} | Wheat={latest_env['stu_dev_wheat']:+.1f} | Soy={latest_env['stu_dev_soybeans']:+.1f} | Coffee={latest_env['stu_dev_coffee']:+.1f} | Sugar={latest_env['stu_dev_sugar']:+.1f}", "0.0pp (5Y norm)", "Strictly lagged global grain/oilseed/softs inventory cycle (zero look-ahead)"],
        ["Futures Roll Yield & Spreads", f"WTI={latest_env['roll_wti']*100:+.1f}% | NG={latest_env['roll_natgas']*100:+.1f}% | CrackZ={latest_env['z252_crack_321']:+.2f} | CrushZ={latest_env['z252_soy_crush']:+.2f} | Soy/CornZ={latest_env['z252_soy_corn']:+.2f}", "0.0% / 0.0s", "Futures Expectations Hypothesis (-RollYield) + Crack/Crush/Acreage Arbitrage"],
        ["BIS REER Dev vs 10Y (%) [E1]", f"US={latest_env['reer_dev_us']:+.1f}% | EA={latest_env['reer_dev_ea']:+.1f}% | JP={latest_env['reer_dev_jp']:+.1f}% | SG={latest_env['reer_dev_sg']:+.1f}%", "0.0% (10Y PPP)", f"Rogoff PPP Mean Reversion + Dornbusch Overshooting Damping (PPP_DXY={ft['ppp_dxy_sig']:+.2f})"],
        ["Domar Gate & Term Premium [E2/E3]", f"gNom={latest_env['g_nom_trail']:.2f}% | 10Y-3M={latest_env['curve_10y_3m']:+.2f} | 30Y-10Y={latest_env['curve_30y_10y']:+.2f}", "4.5% / +1.0 / +0.45", f"Domar Gate={ft['domar_gate']:.2f} | TP_Steep={ft['tp_steep']:+.2f} | Convex AS Tightness={ft['as_tightness']:.2f}"],
        ["Buffett Z, China Imp & NFCI [E4-E6]", f"BuffettZ={latest_env['z10y_spx_gdp']:+.2f}s | CN_Imp={latest_env['cn_credit_impulse']:+.1f}pp | NFCI={latest_env['nfci_level']:+.2f} (Cred={latest_env['nfci_credit']:+.2f})", "0.0s / 0.0pp / -0.25", f"ValStretch={ft['val_stretch']:+.2f} | CN_ImpSig={ft['cn_imp_sig']:+.2f} | Financial Accelerator Stage-1 Gate"],
        ["7-Country Curves & Prod FX [E7/E8]", f"10-2 EA={latest_env['ea_curve_10y_2y']:+.2f} UK={latest_env['uk_curve_10y_2y']:+.2f} JP={latest_env['jp_curve_10y_2y']:+.2f} SG={latest_env['sg_curve_10y_2y']:+.2f} CN={latest_env['cn_curve_10y_2y']:+.2f}", "+0.55 to +0.75", f"2Y US-EA={latest_env['spread_2y_us_ea']:+.2f}, US-JP={latest_env['spread_2y_us_jp']:+.2f} | BRL={latest_env['fx_dev_usdbrl']:+.1f}%, CLP={latest_env['fx_dev_usdclp']:+.1f}%"],
        [""],
        ["SECTION 2: SCENARIO MACRO INPUTS & INFERRED REGIME DIAGNOSIS (13 SCENARIOS WITH LIVE v5 86-STATE FiLM, 7 PURE US INPUTS)"],
        [
            "Scenario", "Description", "g_M", "g_Y", "d_Fiscal", "d_Trade", "d_pi_CPI", "d_r_real",
            "d_CapEx", "Primary_Regime", "Primary_Prob_Pct", "Secondary_Regime", "Confidence",
        ],
    ]
    for key, label, _ in scenario_order:
        d = diags[key]
        inp = d["inputs"]
        rows.append(
            [
                key, label,
                round(inp["g_M"], 2), round(inp["g_Y"], 2), round(inp["d_Fiscal_GDP"], 2),
                round(inp["d_Trade_GDP"], 2), round(inp["d_pi_CPI"], 2), round(inp["d_r_real"], 2),
                round(inp["d_CapEx_GDP"], 2),
                d["primary_regime"], d["primary_prob_pct"], d["secondary_regime"], d["regime_confidence"],
            ]
        )

    rows.append([""])
    rows.append([f"SECTION 3: {len(net.assets)} MAJOR ASSETS x 13 SCENARIOS — EXPECTED 1-YEAR RETURNS (% FOR PRICES/FX, BPS FOR YIELDS)"])
    hdr2 = ["Asset", "Asset_Class", "Unit"] + [k for k, _, _ in scenario_order]
    rows.append(hdr2)

    for j, asset in enumerate(net.assets):
        r = [asset.short_name, asset.asset_class, asset.unit]
        for key, _, _ in scenario_order:
            r.append(diags[key]["asset_forecasts"][j]["expected_1y"])
        rows.append(r)

    # Section 4: 3-Year Recurrent Dynamic Trajectory Demo (Reflation -> Hawkish Tightening -> Soft-Landing Cuts)
    traj_inputs = [
        SCENARIO_PRESETS_V2["ai_capex_boom"],
        SCENARIO_PRESETS_V2["hawkish"],
        SCENARIO_PRESETS_V2["soft_landing_cuts"],
    ]
    traj_labels = [
        "Year 1: AI CapEx Boom",
        "Year 2: Overheating -> Hawkish Tightening",
        "Year 3: Disinflation Soft-Landing Cuts",
    ]
    traj_out = net.predict_trajectory(traj_inputs, env=latest_env, persistence_lambda=0.25)

    rows.append([""])
    rows.append(["SECTION 4: MULTI-YEAR RECURRENT TRAJECTORY DEMO (ZERO-TRAINED GATED PERSISTENCE + LIVE FiLM ENV)"])
    rows.append(
        [
            "Year_Step", "Macro_Path_Phase", "Primary_Regime", "Primary_Prob_Pct",
            "S&P_500_%", "Nasdaq_%", "TLT_%", "AGG_%", "HYG_%", "Gold_%", "WTI_Oil_%", "Copper_%", "DXY_%", "USDJPY_%", "US10Y_bps",
        ]
    )
    key_short = [
        "S&P 500", "Nasdaq", "US 20+Y Treasury (TLT)", "US Agg Bond (AGG)",
        "US High Yield (HYG)", "Gold", "WTI Crude Oil", "Copper",
        "US Dollar Index (DXY)", "USD/JPY", "US 10Y Yield (bps)",
    ]
    for lbl, td in zip(traj_labels, traj_out):
        fmap = {f["short_name"]: f["expected_1y"] for f in td["asset_forecasts"]}
        rows.append(
            [
                f"Year {td['year_step']}", lbl, td["primary_regime"], td["primary_prob_pct"],
                *[fmap[k] for k in key_short],
            ]
        )

    return normalize_rect(rows), diags


def build_asset_forecasts_tab(
    consensus_diag: dict[str, Any],
    taylor_diag: dict[str, Any],
    damp_diag: dict[str, Any],
    live_diag: dict[str, Any],
    per_asset_df: pd.DataFrame,
) -> pd.DataFrame:
    live_map = {r["asset"]: r for r in live_diag["asset_forecasts"]}
    damp_map = {r["asset"]: r for r in damp_diag["asset_forecasts"]}
    taylor_map = {r["asset"]: r for r in taylor_diag["asset_forecasts"]}
    acc_map = per_asset_df.set_index("Column").to_dict(orient="index")
    recs = []
    for r in consensus_diag["asset_forecasts"]:
        lv = live_map[r["asset"]]
        dm = damp_map[r["asset"]]
        ty = taylor_map[r["asset"]]
        ac = acc_map.get(r["asset"], {})
        recs.append(
            {
                "Asset": r["short_name"],
                "Asset_Class": r["asset_class"],
                "Unit": r["unit"],
                "Consensus_2027_1Y": r["expected_1y"],
                "Eq_Prior": r["equilibrium"],
                "Env_Carry_FiLM": r["env_carry"],
                "Consensus_Direct_Skip": r["direct_structural"],
                "Consensus_Regime_MoE": r["regime_moe"],
                "IQR_Low_1Y": r["band_low_1y"],
                "IQR_High_1Y": r["band_high_1y"],
                "Implied_Vol_1Y": r["implied_vol_1y"],
                "Taylor_Auto_1Y": ty["expected_1y"],
                "Dampened_Fwd_1Y": dm["expected_1y"],
                "Live_Cont_1Y": lv["expected_1y"],
                "Oracle_Hit_Rate_Pct": ac.get("Hit_Rate_Pct", np.nan),
                "Oracle_Pearson_r": ac.get("Pearson_r", np.nan),
                "Oracle_MAE": ac.get("MAE", np.nan),
                "Tactical_Stance": r["stance"],
            }
        )
    return pd.DataFrame(recs)


def build_benchmarks_tab(
    bench_df: pd.DataFrame,
    per_asset_df: pd.DataFrame,
) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["SECTION 1: BLIND ZERO-TRAINING BENCHMARK COMPARISON (AGENT 1 & 2 + EIA/USDA/YAHOO HISTORICAL DATA)"],
        [
            "Suite", "Model", "Trained_Params", "N_Windows", "Avg_Hit_All_Pct", "Avg_Pearson_r_All",
            "Avg_MAE_Trad_Pct", "CrossSec_Rank_IC", "Rank_IC_HAC_t", "TopQ_BotQ_Spread_1Y_Pct", "LS_Win_Rate_Pct",
        ],
    ]
    for _, r in bench_df.iterrows():
        rows.append(
            [
                r["Suite"], r["Model"], int(r["Trained_Params"]), int(r["n_windows"]),
                r["avg_hit_rate_all24_pct"], r["avg_pearson_r_all24"], r["avg_mae_tradable21_pct"],
                r["mean_cross_sec_rank_ic"], r["rank_ic_hac_tstat"], r["mean_ls_spread_1y_pct"], r["ls_win_rate_pct"],
            ]
        )
    rows.append([""])
    rows.append(["SECTION 2: PER-ASSET ORACLE 1-YEAR BACKTEST ACCURACY (ECONMOE-NET V5 7-INPUT 86-STATE FiLM, 34 ASSETS, 0 TRAINED PARAMS)"])
    cols = [
        "Asset", "Asset_Class", "Unit", "N_Windows", "Hit_Rate_Pct", "Excess_Dir_Hit_Pct",
        "Pearson_r", "Spearman_rho", "MAE", "RMSE", "OOS_R2_vs_EqPrior", "Mean_Pred", "Mean_Actual",
    ]
    rows.append(cols)
    for _, r in per_asset_df.iterrows():
        rows.append([r[c] for c in cols])
    return normalize_rect(rows)


def build_visual_dashboard_sheet(
    consensus_diag: dict[str, Any],
    taylor_diag: dict[str, Any],
    live_diag: dict[str, Any],
    rolling_df: pd.DataFrame,
    per_asset_df: pd.DataFrame,
    bench_df: pd.DataFrame,
) -> tuple[list[list[Any]], dict[str, Any]]:
    """
    Create Visual_Dashboard tab with left-side visual chart gallery (Cols A..T)
    and compact right-side chart data tables (Cols W..BB) for 8 native Google Sheets charts.
    """
    n_roll = len(rolling_df)
    n_assets = len(per_asset_df)
    n_reg = len(REGIME_NAMES)

    # Subset of 4 key models for Benchmark Chart 5 (Matched OOS vs Historical OLS)
    oos_bench = bench_df[bench_df["Suite"] == "Matched OOS vs Data-Trained OLS"].reset_index(drop=True)
    n_bench = len(oos_bench)

    # Tradable asset forecast comparison (21 tradable price/FX assets)
    taylor_map = {r["asset"]: r["expected_1y"] for r in taylor_diag["asset_forecasts"]}
    live_map = {r["asset"]: r["expected_1y"] for r in live_diag["asset_forecasts"]}
    trad_fcst = [r for r in consensus_diag["asset_forecasts"] if r["unit"] == "%"]
    trad_fcst.sort(key=lambda x: x["expected_1y"], reverse=True)
    n_trad = len(trad_fcst)

    total_rows = max(92, n_roll + 5)
    grid: list[list[Any]] = [["" for _ in range(54)] for _ in range(total_rows)]

    # Banner & Layout Index (Cols A..T)
    grid[0][0] = "AGENT 7: ECONMOE-NET V5 (7-INPUT, 86-STATE MACRO + CURVE + COMMODITY FiLM) — VISUAL DASHBOARD (8 NATIVE CHARTS)"
    grid[1][0] = "Chart Gallery Layout (Cols A-T): Charts 1-2 Consensus/FinAccel/Live & Historical Regimes | Charts 3-4 31-Asset Forecasts & 34-Asset Accuracy | Charts 5-6 v5 vs v4 vs OLS & Rank IC | Charts 7-8 TLT & USDJPY/10Y Tracking"

    # Helper columns starting at Col W (index 22):
    # Cols 22-24 (W-Y) + Col 52 (BA): Chart 1 — Regime Probabilities (Consensus 2027, Taylor Auto, Live Trailing)
    grid[0][22] = "DATA_TABLE_1_REGIME_PROBS"
    grid[1][22:25] = ["Regime", "Consensus_2027_%", "Taylor_Auto_%"]
    grid[1][52] = "Live_Trailing_%"
    for i, rname in enumerate(REGIME_NAMES):
        grid[2 + i][22] = rname.replace("_", " ")
        grid[2 + i][23] = consensus_diag["regime_probabilities_pct"][rname]
        grid[2 + i][24] = taylor_diag["regime_probabilities_pct"][rname]
        grid[2 + i][52] = live_diag["regime_probabilities_pct"][rname]

    # Cols 25-32 (Z-AG): Chart 2 — Rolling Regime History (Date + 7 Regime Probs)
    grid[0][25] = "DATA_TABLE_2_ROLLING_REGIMES"
    grid[1][25] = "End_Month"
    for k, rname in enumerate(REGIME_NAMES):
        grid[1][26 + k] = rname.replace("_", " ")
    for i in range(n_roll):
        grid[2 + i][25] = str(rolling_df["End_Date"].iloc[i])[:7]
        for k, rname in enumerate(REGIME_NAMES):
            grid[2 + i][26 + k] = fmt_num(rolling_df[f"Prob_{rname}"].iloc[i], 1)

    # Cols 33-35 (AH-AJ) + Col 53 (BB): Chart 3 — Expected 1Y Asset Returns (21 tradable assets)
    grid[0][33] = "DATA_TABLE_3_ASSET_FORECASTS"
    grid[1][33:36] = ["Asset", "Consensus_2027_1Y_%", "Taylor_Auto_1Y_%"]
    grid[1][53] = "Live_Cont_1Y_%"
    for i, r in enumerate(trad_fcst):
        grid[2 + i][33] = r["short_name"]
        grid[2 + i][34] = r["expected_1y"]
        grid[2 + i][35] = taylor_map[r["asset"]]
        grid[2 + i][53] = live_map[r["asset"]]

    # Cols 36-38 (AK-AM): Chart 4 — Per-Asset Backtest Accuracy (24 assets: Hit Rate % & Pearson r)
    grid[0][36] = "DATA_TABLE_4_PER_ASSET_ACCURACY"
    grid[1][36:39] = ["Asset", "Hit_Rate_%", "Pearson_r"]
    for i in range(n_assets):
        grid[2 + i][36] = per_asset_df["Asset"].iloc[i]
        grid[2 + i][37] = fmt_num(per_asset_df["Hit_Rate_Pct"].iloc[i], 1)
        grid[2 + i][38] = fmt_num(per_asset_df["Pearson_r"].iloc[i], 3)

    # Cols 39-41 (AN-AP): Chart 5 — Benchmark Comparison (Matched OOS: Rank IC & TopQ-BotQ Spread)
    grid[0][39] = "DATA_TABLE_5_BENCHMARK_OOS"
    grid[1][39:42] = ["Model", "CrossSec_Rank_IC", "TopQ_BotQ_Spread_%"]
    for i in range(n_bench):
        grid[2 + i][39] = oos_bench["Model"].iloc[i]
        grid[2 + i][40] = fmt_num(oos_bench["mean_cross_sec_rank_ic"].iloc[i], 3)
        grid[2 + i][41] = fmt_num(oos_bench["mean_ls_spread_1y_pct"].iloc[i], 2)

    # Cols 42-44 (AQ-AS): Chart 6 — Rolling Cross-Sectional Rank IC & L/S Spread
    grid[0][42] = "DATA_TABLE_6_ROLLING_IC"
    grid[1][42:45] = ["End_Month", "CrossSec_Rank_IC", "TopQ_BotQ_Spread_%"]
    for i in range(n_roll):
        grid[2 + i][42] = str(rolling_df["End_Date"].iloc[i])[:7]
        grid[2 + i][43] = fmt_num(rolling_df["CrossSec_Rank_IC"].iloc[i], 3)
        grid[2 + i][44] = fmt_num(rolling_df["TopMinusBot_Spread_Pct"].iloc[i], 2)

    # Cols 45-48 (AT-AW): Chart 7 — Pred vs Actual TLT (%) & US10Y (bps)
    grid[0][45] = "DATA_TABLE_7_BONDS_RATES"
    grid[1][45:49] = ["End_Month", "Pred_TLT_%", "Actual_TLT_%", "Pred_US10Y_bps"]
    for i in range(n_roll):
        grid[2 + i][45] = str(rolling_df["End_Date"].iloc[i])[:7]
        grid[2 + i][46] = fmt_num(rolling_df["Pred_TLT_Pct"].iloc[i], 1)
        grid[2 + i][47] = fmt_num(rolling_df["Act_TLT_Pct"].iloc[i], 1)
        grid[2 + i][48] = fmt_num(rolling_df["Pred_US10Y_bps"].iloc[i], 1)

    # Cols 49-51 (AX-AZ): Chart 8 — Pred vs Actual USD/JPY (%) & WTI Oil (%)
    grid[0][49] = "DATA_TABLE_8_FX_COMMOD"
    grid[1][49:52] = ["Pred_USDJPY_%", "Actual_USDJPY_%", "Actual_US10Y_bps"]
    for i in range(n_roll):
        grid[2 + i][49] = fmt_num(rolling_df["Pred_USDJPY_Pct"].iloc[i], 1)
        grid[2 + i][50] = fmt_num(rolling_df["Act_USDJPY_Pct"].iloc[i], 1)
        grid[2 + i][51] = fmt_num(rolling_df["Act_US10Y_bps"].iloc[i], 1)

    dash_meta = {
        "n_reg": n_reg,
        "n_roll": n_roll,
        "n_trad": n_trad,
        "n_assets": n_assets,
        "n_bench": n_bench,
    }
    return grid, dash_meta


def build_color_scale_specs(tab_rows_map: dict[str, list[list[str]]]) -> list[dict[str, Any]]:
    rules: list[dict[str, Any]] = []

    def add_bwr(tab: str, sr: int, er: int, sc: int, ec: int, vmin: float, vmax: float) -> None:
        if er <= sr or ec <= sc:
            return
        rules.append(
            {
                "tab": tab,
                "start_row": sr,
                "end_row": er,
                "start_col": sc,
                "end_col": ec,
                "min_val": vmin,
                "mid_val": 0.0,
                "max_val": vmax,
                "min_hex": "#E67C73",
                "mid_hex": "#FFFFFF",
                "max_hex": "#57BB8A",
            }
        )

    def add_prob(tab: str, sr: int, er: int, sc: int, ec: int) -> None:
        if er <= sr or ec <= sc:
            return
        rules.append(
            {
                "tab": tab,
                "start_row": sr,
                "end_row": er,
                "start_col": sc,
                "end_col": ec,
                "min_val": 0.0,
                "mid_val": 35.0,
                "max_val": 80.0,
                "min_hex": "#FFFFFF",
                "mid_hex": "#D9E1F2",
                "max_hex": "#1F4E78",
            }
        )

    # Interactive_Scenario_Matrix: Section 3 return matrix (dynamic tradable + bps yield rows)
    n_trad = sum(1 for a in MAJOR_ASSETS_V2 if a.unit == "%")
    n_all = len(MAJOR_ASSETS_V2)
    sm_rows = tab_rows_map.get("Interactive_Scenario_Matrix", [])
    sec2_hdr = None
    for idx, r in enumerate(sm_rows):
        if r and r[0] == "Asset" and len(r) > 3 and r[3] == "Current_Dampened_Fwd":
            sec2_hdr = idx
            break
    if sec2_hdr is not None:
        add_bwr("Interactive_Scenario_Matrix", sec2_hdr + 1, sec2_hdr + 1 + n_trad, 3, 16, -20.0, 20.0)
        add_bwr("Interactive_Scenario_Matrix", sec2_hdr + 1 + n_trad, sec2_hdr + 1 + n_all, 3, 16, -150.0, 150.0)

    # Asset_Return_Forecasts: dynamic header-based BWR scales (rows 1..n_trad tradable)
    af_rows = tab_rows_map.get("Asset_Return_Forecasts", [])
    if len(af_rows) > n_trad:
        af_hdr = af_rows[0]
        for cname in ("Consensus_2027_1Y", "Env_Carry_FiLM", "Taylor_Auto_1Y", "Dampened_Fwd_1Y", "Live_Cont_1Y"):
            if cname in af_hdr:
                ci = af_hdr.index(cname)
                lo_hi = (-8.0, 8.0) if cname == "Env_Carry_FiLM" else (-15.0, 15.0)
                add_bwr("Asset_Return_Forecasts", 1, 1 + n_trad, ci, ci + 1, lo_hi[0], lo_hi[1])
        if "Oracle_Pearson_r" in af_hdr:
            ci = af_hdr.index("Oracle_Pearson_r")
            add_bwr("Asset_Return_Forecasts", 1, len(af_rows), ci, ci + 1, -0.3, 0.8)

    # Rolling_Regime_History: 7 regime probability cols + Rank IC + L/S Spread
    rh_rows = tab_rows_map.get("Rolling_Regime_History", [])
    if len(rh_rows) > 2:
        hdr = rh_rows[0]
        if "Prob_Goldilocks_Disinflation" in hdr:
            c0 = hdr.index("Prob_Goldilocks_Disinflation")
            add_prob("Rolling_Regime_History", 1, len(rh_rows), c0, c0 + len(REGIME_NAMES))
        if "CrossSec_Rank_IC" in hdr:
            ci = hdr.index("CrossSec_Rank_IC")
            add_bwr("Rolling_Regime_History", 1, len(rh_rows), ci, ci + 1, -0.5, 0.7)
        if "TopMinusBot_Spread_Pct" in hdr:
            cs = hdr.index("TopMinusBot_Spread_Pct")
            add_bwr("Rolling_Regime_History", 1, len(rh_rows), cs, cs + 1, -20.0, 30.0)

    # Annual_Regime_Audit: Rank IC & TopQ_vs_BotQ_Spread
    aa_rows = tab_rows_map.get("Annual_Regime_Audit", [])
    if len(aa_rows) > 2:
        hdr = aa_rows[0]
        if "CrossSec_Rank_IC" in hdr:
            ci = hdr.index("CrossSec_Rank_IC")
            add_bwr("Annual_Regime_Audit", 1, len(aa_rows), ci, ci + 1, -0.4, 0.8)
        if "TopQ_vs_BotQ_Spread" in hdr:
            cs = hdr.index("TopQ_vs_BotQ_Spread")
            add_bwr("Annual_Regime_Audit", 1, len(aa_rows), cs, cs + 1, -15.0, 35.0)

    return rules


def build_chart_specs(dash_meta: dict[str, Any]) -> list[dict[str, Any]]:
    tab = "Visual_Dashboard"
    n_reg = dash_meta["n_reg"]
    n_roll = dash_meta["n_roll"]
    n_trad = dash_meta["n_trad"]
    n_assets = dash_meta["n_assets"]
    n_bench = dash_meta["n_bench"]

    return [
        # Row 3: Chart 1 & Chart 2
        {
            "target_tab": tab,
            "anchor_row": 3,
            "anchor_col": 0,
            "width": 660,
            "height": 350,
            "title": "1. Macro Regime Probabilities (Consensus 2027 vs Taylor-Curve Auto vs Live 1Y)",
            "chart_type": "COLUMN",
            "x_title": "Canonical Economic Regime",
            "y_left_title": "Probability (%)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_reg, "sc": 22, "ec": 23},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_reg, "sc": 23, "ec": 24, "axis": "LEFT_AXIS", "color": "#0F9D58"},
                {"tab": tab, "sr": 1, "er": 2 + n_reg, "sc": 24, "ec": 25, "axis": "LEFT_AXIS", "color": "#F4B400"},
                {"tab": tab, "sr": 1, "er": 2 + n_reg, "sc": 52, "ec": 53, "axis": "LEFT_AXIS", "color": "#1F4E78"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 3,
            "anchor_col": 10,
            "width": 660,
            "height": 350,
            "title": "2. Historical 7-Regime Probability Evolution (2008-2026, Zero-Training EconMoE-Net v5)",
            "chart_type": "LINE",
            "x_title": "1Y Window End Month",
            "y_left_title": "Regime Probability (%)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 25, "ec": 26},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 26, "ec": 27, "axis": "LEFT_AXIS", "color": "#0F9D58", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 27, "ec": 28, "axis": "LEFT_AXIS", "color": "#4285F4", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 28, "ec": 29, "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 29, "ec": 30, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 30, "ec": 31, "axis": "LEFT_AXIS", "color": "#AB47BC", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 31, "ec": 32, "axis": "LEFT_AXIS", "color": "#5F6368", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 32, "ec": 33, "axis": "LEFT_AXIS", "color": "#00ACC1", "line_width": 2},
            ],
        },
        # Row 22: Chart 3 & Chart 4 (expanded height=580px for 31-34 assets readability)
        {
            "target_tab": tab,
            "anchor_row": 22,
            "anchor_col": 0,
            "width": 660,
            "height": 580,
            "title": "3. Expected 1-Year Asset Returns (Consensus 2027 vs Taylor-Curve Auto vs Live, %)",
            "chart_type": "BAR",
            "x_title": "Expected 1-Year Price Return (%)",
            "y_left_title": "Major Global Asset",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 33, "ec": 34},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 34, "ec": 35, "axis": "LEFT_AXIS", "color": "#0F9D58"},
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 35, "ec": 36, "axis": "LEFT_AXIS", "color": "#F4B400"},
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 53, "ec": 54, "axis": "LEFT_AXIS", "color": "#1F4E78"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 22,
            "anchor_col": 10,
            "width": 660,
            "height": 580,
            "title": "4. Zero-Training Per-Asset Accuracy (Directional Hit Rate % & Correlation r, 34 Assets)",
            "chart_type": "COMBO",
            "x_title": "Major Global Asset",
            "y_left_title": "Directional Hit Rate (%)",
            "y_right_title": "Pearson Correlation (r)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_assets, "sc": 36, "ec": 37},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_assets, "sc": 37, "ec": 38, "axis": "LEFT_AXIS", "type": "COLUMN", "color": "#1F4E78"},
                {"tab": tab, "sr": 1, "er": 2 + n_assets, "sc": 38, "ec": 39, "axis": "RIGHT_AXIS", "type": "LINE", "color": "#D93025", "line_width": 2},
            ],
        },
        # Row 53: Chart 5 & Chart 6
        {
            "target_tab": tab,
            "anchor_row": 53,
            "anchor_col": 0,
            "width": 660,
            "height": 350,
            "title": "5. Matched OOS Benchmark (34 Assets): Zero-Training EconMoE v5 vs v4 vs Data-Trained OLS",
            "chart_type": "COMBO",
            "x_title": "Model",
            "y_left_title": "TopQ-BotQ 1Y Spread (%)",
            "y_right_title": "Mean Cross-Sectional Rank IC",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_bench, "sc": 39, "ec": 40},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_bench, "sc": 41, "ec": 42, "axis": "LEFT_AXIS", "type": "COLUMN", "color": "#0F9D58"},
                {"tab": tab, "sr": 1, "er": 2 + n_bench, "sc": 40, "ec": 41, "axis": "RIGHT_AXIS", "type": "LINE", "color": "#1F4E78", "line_width": 3},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 53,
            "anchor_col": 10,
            "width": 660,
            "height": 350,
            "title": "6. Rolling 1-Year Cross-Sectional Rank IC & TopQ-BotQ Spread (2008-2026)",
            "chart_type": "COMBO",
            "x_title": "1Y Window End Month",
            "y_left_title": "TopQ - BotQ 1Y Spread (%)",
            "y_right_title": "Cross-Sectional Spearman Rank IC",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 42, "ec": 43},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 44, "ec": 45, "axis": "LEFT_AXIS", "type": "COLUMN", "color": "#A4C2F4"},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 43, "ec": 44, "axis": "RIGHT_AXIS", "type": "LINE", "color": "#1F4E78", "line_width": 2},
            ],
        },
        # Row 72: Chart 7 & Chart 8
        {
            "target_tab": tab,
            "anchor_row": 72,
            "anchor_col": 0,
            "width": 660,
            "height": 350,
            "title": "7. Zero-Training Predicted vs Actual 1Y Return: US 20+Y Treasury (TLT, %)",
            "chart_type": "LINE",
            "x_title": "1Y Window End Month",
            "y_left_title": "1-Year Return (%)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 45, "ec": 46},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 46, "ec": 47, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 47, "ec": 48, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2, "dashed": True},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 72,
            "anchor_col": 10,
            "width": 660,
            "height": 350,
            "title": "8. Zero-Training Predicted vs Actual 1Y Return: USD/JPY (%) & US 10Y Yield (bps)",
            "chart_type": "LINE",
            "x_title": "1Y Window End Month",
            "y_left_title": "USD/JPY 1Y Return (%)",
            "y_right_title": "US 10Y Yield 1Y Change (bps)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 45, "ec": 46},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 49, "ec": 50, "axis": "LEFT_AXIS", "color": "#0F9D58", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 50, "ec": 51, "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2, "dashed": True},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 48, "ec": 49, "axis": "RIGHT_AXIS", "color": "#1F4E78", "line_width": 1},
                {"tab": tab, "sr": 1, "er": 2 + n_roll, "sc": 51, "ec": 52, "axis": "RIGHT_AXIS", "color": "#D93025", "line_width": 1, "dashed": True},
            ],
        },
    ]


# =============================================================================
# 6. MULTI-BACKEND GOOGLE SHEETS PUBLISHER
# =============================================================================


def _cast_sheet_row(row: list[str], is_header: bool) -> list[Any]:
    if is_header:
        return row
    out: list[Any] = []
    for idx, val in enumerate(row):
        if val == "":
            out.append("")
        elif idx == 0 and len(val) in (7, 10) and val[4:5] == "-":
            out.append(val)
        else:
            try:
                fv = float(val)
                if not math.isfinite(fv):
                    out.append("")
                else:
                    out.append(int(fv) if fv.is_integer() and "." not in val else fv)
            except ValueError:
                out.append(val)
    return out


def publish_to_sheets(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    backend: str = "auto",
) -> None:
    if not dest_id:
        raise ValueError("Agent 7 destination Google Sheet ID is empty. Pass --dest-id or set MACRO_REGIME_SHEET_ID.")
    chosen = resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} Agent 7 tabs + heatmaps + {len(chart_specs)} charts via {chosen} -> {dest_id}", flush=True)

    if chosen == "webapp":
        for tab_idx, (tab_name, csv_path, freeze_col_a, is_multi) in enumerate(tab_specs):
            with csv_path.open("r", encoding="utf-8", newline="") as f:
                all_rows = list(csv.reader(f))
            n_rows = len(all_rows)
            n_cols = max((len(r) for r in all_rows), default=1)
            print(f"  Uploading '{tab_name}' ({n_rows} rows x {n_cols} cols)...", flush=True)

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
            chunk_size = 500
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

            sec_rows: list[int] = []
            sub_rows: list[int] = []
            if is_multi:
                for idx, r in enumerate(all_rows):
                    if idx > 0 and r and str(r[0]).startswith("SECTION "):
                        sec_rows.append(idx + 1)
                    elif idx > 0 and r and str(r[0]).strip() in SUBHEADER_TOKENS:
                        sub_rows.append(idx + 1)

            call_apps_script(
                {
                    "action": "format_tab",
                    "dest_id": dest_id,
                    "tab_name": tab_name,
                    "n_cols": n_cols,
                    "freeze_col_a": freeze_col_a,
                    "section_rows": sec_rows,
                    "subheader_rows": sub_rows,
                }
            )

        if color_scales:
            call_apps_script({"action": "apply_color_scales", "dest_id": dest_id, "rules": color_scales})
            print(f"  Applied {len(color_scales)} heatmap color scale rules.", flush=True)
        if chart_specs:
            call_apps_script({"action": "rebuild_charts", "dest_id": dest_id, "charts": chart_specs})
            print(f"  Built {len(chart_specs)} native charts on Visual_Dashboard.", flush=True)
        return

    if chosen == "api":
        service = build_sheets_service()
        meta = service.spreadsheets().get(spreadsheetId=dest_id, fields="sheets.properties(sheetId,title)").execute()
        existing = {s["properties"]["title"]: int(s["properties"]["sheetId"]) for s in meta.get("sheets", [])}
        reqs = []
        first_tab = tab_specs[0][0]
        if first_tab not in existing and "Sheet1" in existing:
            reqs.append({"updateSheetProperties": {"properties": {"sheetId": existing["Sheet1"], "title": first_tab}, "fields": "title"}})
            existing[first_tab] = existing.pop("Sheet1")
        for tname, _, _, _ in tab_specs:
            if tname not in existing:
                reqs.append({"addSheet": {"properties": {"title": tname}}})
        if reqs:
            service.spreadsheets().batchUpdate(spreadsheetId=dest_id, body={"requests": reqs}).execute()
        for tname, csv_path, _, _ in tab_specs:
            with csv_path.open("r", encoding="utf-8", newline="") as f:
                all_rows = list(csv.reader(f))
            service.spreadsheets().values().clear(spreadsheetId=dest_id, range=f"'{tname}'", body={}).execute()
            casted_all = [_cast_sheet_row(r, is_header=(i == 0)) for i, r in enumerate(all_rows)]
            service.spreadsheets().values().update(
                spreadsheetId=dest_id, range=f"'{tname}'!A1", valueInputOption="USER_ENTERED", body={"values": casted_all}
            ).execute()
        return

    res = run_cmd(["gsheets", "readonly", "list-sheets", dest_id, "--json"])
    sdata = json.loads(res.stdout)
    sheets = sdata.get("sheets", sdata) if isinstance(sdata, dict) else sdata
    existing = {}
    for s in sheets:
        props = s.get("properties", s)
        existing[props.get("title", s.get("name", ""))] = int(props.get("sheetId", s.get("id", 0)))
    first_tab = tab_specs[0][0]
    if first_tab not in existing and "Sheet1" in existing:
        run_cmd(["gsheets", "mutate", "rename-sheet", dest_id, "--sheet-id", str(existing["Sheet1"]), "--title", first_tab])
    for tname, _, _, _ in tab_specs:
        if tname not in existing and tname != first_tab:
            run_cmd(["gsheets", "mutate", "add-sheet", dest_id, "--title", tname])
    for tname, csv_path, _, _ in tab_specs:
        run_cmd(["gsheets", "mutate", "import-csv", dest_id, str(csv_path), "--sheet", tname])


# =============================================================================
# 7. CLI SCENARIO PRINTER & MAIN PIPELINE ORCHESTRATOR
# =============================================================================


def print_scenario_diagnosis(diag: dict[str, Any], title: str = "Custom Scenario") -> None:
    print("=" * 94)
    print(f"EconMoE-Net v2 | Zero-Training 7-Regime Neural Network — {title}")
    print("=" * 94)
    print("Expected 1-Year Macro Inputs:")
    for k, v in diag["inputs"].items():
        print(f"  - {MACRO_INPUT_LABELS[k]:56s}: {v:+7.2f}")
    print("\nLayer 1 — 6 Structural Macro Channels (tanh in [-1, +1]):")
    for k, v in diag["channels"].items():
        print(f"  - {k:30s}: {v:+6.3f}")
    print("\nLayer 2 — 7 Canonical Regime Probabilities:")
    for k, v in sorted(diag["regime_probabilities_pct"].items(), key=lambda kv: -kv[1]):
        bar = "#" * int(round(v / 2.5))
        print(f"  - {k:26s}: {v:5.1f}%  {bar}")
    print(f"\nPrimary Regime  : {diag['primary_regime']} ({diag['primary_prob_pct']:.1f}%) | Secondary: {diag['secondary_regime']} ({diag['secondary_prob_pct']:.1f}%)")
    print(f"Diagnosis       : {diag['narrative']}")
    print("\nLayer 3 — Expected 1-Year Major Asset Returns:")
    print(f"  {'Asset':26s} {'Class':15s} {'Exp 1Y':>9s} {'IQR Band':>18s} {'Eq':>6s} {'Skip':>6s} {'MoE':>6s}  {'Stance':11s}")
    print("  " + "-" * 102)
    for row in diag["asset_forecasts"]:
        u = row["unit"]
        band = f"[{row['band_low_1y']:+.1f}, {row['band_high_1y']:+.1f}]"
        print(
            f"  {row['short_name']:26s} {row['asset_class']:15s} "
            f"{row['expected_1y']:+7.1f}{u:>2s} {band:>18s} "
            f"{row['equilibrium']:+6.1f} {row['direct_structural']:+6.1f} {row['regime_moe']:+6.1f}  {row['stance']:11s}"
        )
    print("=" * 94)


def main() -> None:
    parser = argparse.ArgumentParser(description="Agent 7: EconMoE-Net v5 Zero-Training 7-Input, 86-State Macro + Curve + Commodity Network")
    parser.add_argument("--agent2-id", default=DEFAULT_AGENT2_ID, help="Agent 2 Preprocessed Data Google Sheet ID")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Agent 7 Destination Google Sheet ID")
    parser.add_argument("--proc-dir", default=str(BASE_DIR / "data" / "processed"), help="Local Agent 2 CSV directory")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "macro_regime"), help="Output directory for Agent 7")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Use existing local Agent 2 CSVs")
    parser.add_argument("--skip-v4-fetch", action="store_true", help="Use existing cached external v4/v5 CSVs")
    parser.add_argument("--skip-upload", action="store_true", help="Save local CSVs & JSON without uploading to Sheets")

    # Interactive single-scenario mode (7 pure US macro inputs)
    parser.add_argument("--scenario", action="store_true", help="Run interactive scenario mode instead of full Agent 7 pipeline")
    parser.add_argument("--preset", choices=sorted(SCENARIO_PRESETS_V2.keys()), default=None, help="Named macro scenario preset")
    parser.add_argument("--gm", type=float, default=None, help="1Y US M2 growth (YoY %)")
    parser.add_argument("--gy", type=float, default=None, help="1Y US Real GDP growth (YoY %)")
    parser.add_argument("--gm-gy", type=float, default=None, help="Agent-6 shorthand: g_M - g_Y (sets g_M = g_Y + gm_gy)")
    parser.add_argument("--d-fiscal", type=float, default=None, help="1Y Fiscal Deficit/GDP change (% pts)")
    parser.add_argument("--d-trade", type=float, default=None, help="1Y Trade Balance/GDP change (% pts)")
    parser.add_argument("--d-pi", type=float, default=None, help="1Y CPI YoY Inflation change (% pts)")
    parser.add_argument("--d-real", type=float, default=None, help="1Y 10Y TIPS Real Rate change (% pts)")
    parser.add_argument("--d-capex", type=float, default=None, help="1Y Private CapEx/GDP change (% pts)")
    args = parser.parse_args()

    net = EconMoENetV5(enable_regime_gating=True, use_env_state=True, use_v4_states=True, use_v5_states=True)
    net_v4 = EconMoENetV5(enable_regime_gating=True, use_env_state=True, use_v4_states=True, use_v5_states=False)
    net_v3 = EconMoENetV5(enable_regime_gating=True, use_env_state=True, use_v4_states=False, use_v5_states=False)
    net_v2 = EconMoENetV2(enable_regime_gating=True)

    # Interactive custom scenario mode
    if args.scenario:
        base = dict(SCENARIO_PRESETS_V2[args.preset or "neutral"])
        if args.gy is not None:
            base["g_Y"] = args.gy
        if args.gm is not None:
            base["g_M"] = args.gm
        elif args.gm_gy is not None:
            base["g_M"] = base["g_Y"] + args.gm_gy
        for key, val in [
            ("d_Fiscal_GDP", args.d_fiscal),
            ("d_Trade_GDP", args.d_trade),
            ("d_pi_CPI", args.d_pi),
            ("d_r_real", args.d_real),
            ("d_CapEx_GDP", args.d_capex),
        ]:
            if val is not None:
                base[key] = val
        diag = net.diagnose_scenario(base, env=None)
        print_scenario_diagnosis(diag, title=(args.preset or "Custom Inputs"))
        return

    proc_dir = Path(args.proc_dir)
    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    pre_df, rat_df, ml_df = load_agent2_inputs(proc_dir, args.agent2_id, args.skip_fetch, args.backend)
    print("[2/6] Building 1-year 7-input macro, 86-env-state (EIA/USDA/Yahoo/BIS/NFCI/7-Country Curves) & 34-asset panel...", flush=True)
    eia_df, usda_df, yf_v4_df = load_v4_external_states(out_dir, skip_v4_fetch=args.skip_v4_fetch)
    reer_df, cred_df, nfci_df, cfx_df = load_v5_external_states(out_dir, skip_v4_fetch=args.skip_v4_fetch)
    ref_dt = pre_df.index.max()

    def _feed_stat(df: pd.DataFrame, max_stale_days: int, note_extra: str = "") -> dict[str, Any]:
        if df is None or df.empty:
            return {"rows": 0, "last_date": None, "staleness_days": None, "status": f"missing_neutral_fallback{(' (' + note_extra + ')') if note_extra else ''}"}
        ld = df.index.max()
        stale_d = int((ref_dt - ld).days)
        st = "stale" if stale_d > max_stale_days else "ok"
        if note_extra:
            st = f"{st} ({note_extra})"
        return {"rows": int(len(df)), "last_date": ld.strftime("%Y-%m-%d"), "staleness_days": stale_d, "status": st}

    hy_valid = pd.to_numeric(pre_df.get("US HY Credit Spread (BAMLH0A0HYM2, pct)", pd.Series(dtype=float)), errors="coerce").dropna()
    feed_health = {
        "eia_energy_weekly": _feed_stat(eia_df, 21, "set EIA_API_KEY secret if dnav returns HTTP 403"),
        "usda_psd_monthly": _feed_stat(usda_df, 90),
        "yahoo_v4_extras": _feed_stat(yf_v4_df, 10),
        "bis_reer_monthly": _feed_stat(reer_df, 90, "+1m pub lag"),
        "bis_credit_quarterly": _feed_stat(cred_df, 280, "+2Q pub lag"),
        "chicago_nfci_weekly": _feed_stat(nfci_df, 21, "Chicago Fed CSV / FRED NFCI+NFCICREDIT"),
        "yahoo_producer_fx": _feed_stat(cfx_df, 10),
        "us_hy_oas_fred": {
            "rows": int(len(hy_valid)),
            "last_date": hy_valid.index.max().strftime("%Y-%m-%d") if not hy_valid.empty else None,
            "staleness_days": int((ref_dt - hy_valid.index.max()).days) if not hy_valid.empty else None,
            "status": f"ok (3Y FRED cap; starts {hy_valid.index.min().strftime('%Y-%m-%d')})" if not hy_valid.empty else "missing_neutral_fallback",
        },
    }
    X_real_df, X_trail_df, Y_real_df, latest_macro, latest_dt = build_1y_panel_v2(pre_df, rat_df)
    dates = X_real_df.index
    end_dates = pd.DatetimeIndex([d + pd.offsets.MonthEnd(12) for d in dates])
    S_env_df, latest_env = build_env_state_panel(
        pre_df, rat_df, ml_df, dates,
        eia_df=eia_df, usda_df=usda_df, yf_df=yf_v4_df,
        reer_df=reer_df, cred_df=cred_df, nfci_df=nfci_df, cfx_df=cfx_df,
    )

    X_real = X_real_df.to_numpy(dtype=np.float64)
    X_trail = X_trail_df.to_numpy(dtype=np.float64)
    Y_real = Y_real_df.to_numpy(dtype=np.float64)
    S_env = S_env_df.to_numpy(dtype=np.float64)
    print(f"  Panel: {len(dates)} rolling 1Y windows ({dates[0]:%Y-%m} -> {dates[-1]:%Y-%m}, ends through {end_dates[-1]:%Y-%m}) | {len(MAJOR_ASSETS_V2)} assets | {len(ENV_STATE_NAMES)} env states | {len(MACRO_INPUT_NAMES)} US inputs", flush=True)

    print("[3/6] Running zero-training EconMoE-Net v5, v4, v3 & v2 blind backtests (34 assets & 15 commodities)...", flush=True)
    net_lin = EconMoENetV5(enable_regime_gating=False, use_env_state=True, use_v4_states=True, use_v5_states=True)
    eq_prior = net.alpha_eq.copy()
    comm_indices = [j for j, a in enumerate(MAJOR_ASSETS_V2) if "Commodity" in a.asset_class]

    out_full = net.forward(X_real, env=S_env)
    out_v4 = net_v4.forward(X_real, env=S_env)
    out_v3 = net_v3.forward(X_real, env=S_env)
    out_v2 = net_v2.forward(X_real)
    out_lin = net_lin.forward(X_real, env=S_env)
    Y_pred_full = out_full["pred_returns"]
    Y_pred_v4 = out_v4["pred_returns"]
    Y_pred_v3 = out_v3["pred_returns"]
    Y_pred_v2 = out_v2["pred_returns"]
    Y_pred_lin = out_lin["pred_returns"]
    Y_pred_eq = np.broadcast_to(eq_prior[None, :], Y_real.shape).copy()

    eval_full = evaluate_predictions(Y_pred_full, Y_real, eq_prior, dates, hac_lags=11)
    eval_v4 = evaluate_predictions(Y_pred_v4, Y_real, eq_prior, dates, hac_lags=11)
    eval_v3 = evaluate_predictions(Y_pred_v3, Y_real, eq_prior, dates, hac_lags=11)
    eval_v2 = evaluate_predictions(Y_pred_v2, Y_real, eq_prior, dates, hac_lags=11)
    eval_lin = evaluate_predictions(Y_pred_lin, Y_real, eq_prior, dates, hac_lags=11)
    eval_eq = evaluate_predictions(Y_pred_eq, Y_real, eq_prior, dates, hac_lags=11)
    eval_comm_v5 = evaluate_predictions(Y_pred_full, Y_real, eq_prior, dates, hac_lags=11, asset_indices=comm_indices)
    eval_comm_v4 = evaluate_predictions(Y_pred_v4, Y_real, eq_prior, dates, hac_lags=11, asset_indices=comm_indices)

    # Non-overlapping independent annual episodes anchored on latest month
    anchor_m = int(dates[-1].month)
    non_ov_idx = np.where(dates.month == anchor_m)[0]
    eval_annual = evaluate_predictions(Y_pred_full[non_ov_idx], Y_real[non_ov_idx], eq_prior, dates[non_ov_idx], hac_lags=0)

    # Matched leak-free OOS vs Data-Trained Expanding-Window Historical OLS (7 inputs -> 272 fitted params)
    Y_pred_ols, t_oos = run_expanding_ols_oracle_benchmark(X_real, Y_real, min_completed_months=60)
    oos_sl = slice(t_oos, len(dates))
    eval_oos_v5 = evaluate_predictions(Y_pred_full[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)
    eval_oos_v4 = evaluate_predictions(Y_pred_v4[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)
    eval_oos_ols = evaluate_predictions(Y_pred_ols[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)
    eval_oos_eq = evaluate_predictions(Y_pred_eq[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)

    # Strictly causal forward tests (ZERO future macro knowledge!)
    ok_tr = np.all(np.isfinite(X_trail), axis=1)
    X_trail_damp = net.mu_0[None, :] + 0.35 * (X_trail[ok_tr] - net.mu_0[None, :])
    X_neut_c = np.broadcast_to(net.mu_0[None, :], X_trail[ok_tr].shape).copy()
    X_taylor_c = forecast_taylor_curve_macro(S_env[ok_tr], X_trail[ok_tr])

    Y_caus_v5 = net.forward(X_neut_c, env=S_env[ok_tr])["pred_returns"]
    Y_caus_v4 = net_v4.forward(X_neut_c, env=S_env[ok_tr])["pred_returns"]
    Y_caus_v3 = net_v3.forward(X_neut_c, env=S_env[ok_tr])["pred_returns"]
    Y_caus_tay = net.forward(X_taylor_c, env=S_env[ok_tr])["pred_returns"]
    Y_caus_v2 = net_v2.forward(X_trail_damp)["pred_returns"]

    eval_causal_env_only = evaluate_predictions(Y_caus_v5, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_v4_only = evaluate_predictions(Y_caus_v4, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_v3_only = evaluate_predictions(Y_caus_v3, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_taylor = evaluate_predictions(Y_caus_tay, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_v2_damp = evaluate_predictions(Y_caus_v2, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_comm_v5 = evaluate_predictions(Y_caus_v5, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11, asset_indices=comm_indices)
    eval_causal_comm_v4 = evaluate_predictions(Y_caus_v4, Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11, asset_indices=comm_indices)

    n_ols_params = (X_real.shape[1] + 1) * len(MAJOR_ASSETS_V2)
    bench_rows = [
        {"Suite": "Full Sample (Oracle 1Y Macro, 34 Assets)", "Model": "EconMoE-Net v5 (7-In, 86-State FiLM, 0-Trained)", "Trained_Params": 0, **eval_full["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro, 34 Assets)", "Model": "EconMoE-Net v4 (49-State FiLM, 0-Trained)", "Trained_Params": 0, **eval_v4["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro, 34 Assets)", "Model": "EconMoE-Net v3 (13-State Macro FiLM, 0-Trained)", "Trained_Params": 0, **eval_v3["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro, 34 Assets)", "Model": "EconMoE-Net v2 (No Env State, 0-Trained)", "Trained_Params": 0, **eval_v2["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro, 34 Assets)", "Model": "EconMoE-Net v5 Linear Ablation (0-Trained)", "Trained_Params": 0, **eval_lin["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro, 34 Assets)", "Model": "Equilibrium Prior Only (0-Trained)", "Trained_Params": 0, **eval_eq["summary"]},
        {"Suite": "15 Commodities Only (Oracle 1Y Macro)", "Model": "EconMoE-Net v5 (Storage+Cost+FX+China, 0-Trained)", "Trained_Params": 0, **eval_comm_v5["summary"]},
        {"Suite": "15 Commodities Only (Oracle 1Y Macro)", "Model": "EconMoE-Net v4 (Storage+Curve+Spreads, 0-Trained)", "Trained_Params": 0, **eval_comm_v4["summary"]},
        {"Suite": "Independent Annual (Non-Overlapping, 34 Assets)", "Model": "EconMoE-Net v5 (7-In, 86-State FiLM, 0-Trained)", "Trained_Params": 0, **eval_annual["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "EconMoE-Net v5 (7-In, 86-State FiLM, 0-Trained)", "Trained_Params": 0, **eval_oos_v5["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "EconMoE-Net v4 (49-State FiLM, 0-Trained)", "Trained_Params": 0, **eval_oos_v4["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "Expanding-Window Historical OLS (Data-Trained)", "Trained_Params": n_ols_params, **eval_oos_ols["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "Equilibrium Prior Only (0-Trained)", "Trained_Params": 0, **eval_oos_eq["summary"]},
        {"Suite": "Strictly Causal Forward (Zero Future Macro, 34 Assets)", "Model": "v5 86-State FiLM ONLY (Neutral Macro, 0-Train)", "Trained_Params": 0, **eval_causal_env_only["summary"]},
        {"Suite": "Strictly Causal Forward (Zero Future Macro, 34 Assets)", "Model": "v5 + FinAccel Stage-1 Auto Forecaster (0-Train)", "Trained_Params": 0, **eval_causal_taylor["summary"]},
        {"Suite": "Strictly Causal Forward (Zero Future Macro, 34 Assets)", "Model": "v4 49-State FiLM ONLY (Neutral Macro, 0-Train)", "Trained_Params": 0, **eval_causal_v4_only["summary"]},
        {"Suite": "Strictly Causal Forward (Zero Future Macro, 34 Assets)", "Model": "v3 Macro-State FiLM ONLY (Neutral Macro, 0-Train)", "Trained_Params": 0, **eval_causal_v3_only["summary"]},
        {"Suite": "Strictly Causal Forward (Zero Future Macro, 34 Assets)", "Model": "v2 + Dampened Trailing (+0.35x, 0-Train)", "Trained_Params": 0, **eval_causal_v2_damp["summary"]},
        {"Suite": "15 Commodities Strictly Causal (Zero Future Macro)", "Model": "v5 Commodity+Cost+FX+China States ONLY (0-Train)", "Trained_Params": 0, **eval_causal_comm_v5["summary"]},
        {"Suite": "15 Commodities Strictly Causal (Zero Future Macro)", "Model": "v4 Commodity+Macro States ONLY (0-Train)", "Trained_Params": 0, **eval_causal_comm_v4["summary"]},
    ]
    bench_df = pd.DataFrame(bench_rows)

    print("[4/6] Diagnosing live trailing, dampened & FinAccel Stage-1 Auto 1-year scenarios...", flush=True)
    damp_macro = {
        k: float(net.mu_0[i] + 0.35 * (latest_macro[k] - net.mu_0[i]))
        for i, k in enumerate(MACRO_INPUT_NAMES)
    }
    taylor_vec = forecast_taylor_curve_macro(latest_env, latest_macro)
    taylor_macro = {k: round(float(taylor_vec[i]), 3) for i, k in enumerate(MACRO_INPUT_NAMES)}

    live_diag = net.diagnose_scenario(latest_macro, env=latest_env)
    damp_diag = net.diagnose_scenario(damp_macro, env=latest_env)
    taylor_diag = net.diagnose_scenario(taylor_macro, env=latest_env)
    consensus_diag = net.diagnose_scenario(MARKET_CONSENSUS_2027, env=latest_env)

    # Assemble Rolling_Regime_History DataFrame (with v5 86-State Environment Telemetry!)
    amap = {a.name: j for j, a in enumerate(MAJOR_ASSETS_V2)}
    rolling_df = eval_full["window_series"].copy()
    rolling_df.insert(1, "End_Date", end_dates.strftime("%Y-%m-%d"))
    for i, k in enumerate(MACRO_INPUT_NAMES):
        rolling_df[k] = np.round(X_real[:, i], 3)
    for col in (
        "y10y_level", "r_real_level", "curve_10y_2y", "curve_10y_3m", "fiscal_def_level", "debt_to_gdp",
        "unrate", "hy_oas", "vix_level", "move_level", "inv_dev_crude", "inv_dev_natgas", "stu_dev_corn",
        "reer_dev_us", "reer_dev_jp", "z10y_spx_gdp", "cn_credit_impulse", "nfci_level",
    ):
        rolling_df[f"Env_{col}"] = np.round(S_env_df[col].to_numpy(dtype=np.float64), 3)
    rolling_df["FiLM_TLT_DurGain"] = np.round(out_full["film_dur_tlt"], 3)
    rolling_df["FiLM_FiscalDom"] = np.round(out_full["film_fiscal_dom"], 3)
    rolling_df["FiLM_DomarGate"] = np.round(out_full["film_domar_gate"], 3)
    rolling_df["FiLM_ASTightness"] = np.round(out_full["film_as_tightness"], 3)
    rolling_df["FiLM_RiskDiscount"] = np.round(out_full["film_risk_discount"], 3)
    rolling_df["FiLM_LaborSlack"] = np.round(out_full["film_labor_slack"], 3)
    for k_idx, rname in enumerate(REGIME_NAMES):
        rolling_df[f"Prob_{rname}"] = np.round(out_full["regime_probs"][:, k_idx] * 100.0, 1)
    rolling_df["Primary_Regime"] = [REGIME_NAMES[int(np.argmax(p))] for p in out_full["regime_probs"]]
    for lbl, col_name in [
        ("SP500_Pct", "S&P 500"),
        ("TLT_Pct", "US 20+Y Treasury (TLT)"),
        ("Gold_Pct", "Gold (USD/oz)"),
        ("WTI_Pct", "WTI Crude (USD/bbl)"),
        ("ULSD_Pct", "Heating Oil (USD/gal)"),
        ("NatGas_Pct", "Natural Gas (USD/MMBtu)"),
        ("DXY_Pct", "DXY"),
        ("USDJPY_Pct", "USD/JPY"),
        ("US10Y_bps", "US 10Y Yield (pct)"),
    ]:
        j = amap[col_name]
        rolling_df[f"Pred_{lbl}"] = np.round(Y_pred_full[:, j], 2)
        rolling_df[f"Act_{lbl}"] = np.round(Y_real[:, j], 2)

    # Assemble Annual_Regime_Audit DataFrame
    annual_recs = []
    for k_pos, idx in enumerate(non_ov_idx):
        probs = out_full["regime_probs"][idx]
        order = np.argsort(probs)[::-1]
        rec: dict[str, Any] = {
            "Period": f"{dates[idx]:%Y-%m} -> {end_dates[idx]:%Y-%m}",
            "Primary_Regime": REGIME_NAMES[int(order[0])],
            "Primary_Prob_Pct": round(float(probs[order[0]] * 100.0), 1),
            "Secondary_Regime": REGIME_NAMES[int(order[1])],
            "Secondary_Prob_Pct": round(float(probs[order[1]] * 100.0), 1),
            "g_M": round(float(X_real[idx, 0]), 2),
            "g_Y": round(float(X_real[idx, 1]), 2),
            "d_Fiscal": round(float(X_real[idx, 2]), 2),
            "d_Trade": round(float(X_real[idx, 3]), 2),
            "d_pi_CPI": round(float(X_real[idx, 4]), 2),
            "d_r_real": round(float(X_real[idx, 5]), 2),
            "d_CapEx": round(float(X_real[idx, 6]), 2),
            "CrossSec_Rank_IC": round(float(eval_annual["window_series"]["CrossSec_Rank_IC"].iloc[k_pos]), 3),
            "TopQ_vs_BotQ_Spread": round(float(eval_annual["window_series"]["TopMinusBot_Spread_Pct"].iloc[k_pos]), 2),
        }
        for lbl, col_name in [
            ("SP500", "S&P 500"),
            ("TLT", "US 20+Y Treasury (TLT)"),
            ("Gold", "Gold (USD/oz)"),
            ("WTI", "WTI Crude (USD/bbl)"),
            ("DXY", "DXY"),
            ("EURUSD", "EUR/USD"),
            ("USDJPY", "USD/JPY"),
            ("US10Y_bps", "US 10Y Yield (pct)"),
        ]:
            j = amap[col_name]
            rec[f"Pred_{lbl}"] = round(float(Y_pred_full[idx, j]), 1)
            rec[f"Act_{lbl}"] = round(float(Y_real[idx, j]), 1) if np.isfinite(Y_real[idx, j]) else np.nan
        annual_recs.append(rec)
    annual_df = pd.DataFrame(annual_recs)

    # Save 7 formatted CSV tabs + mobile JSON
    print(f"[5/6] Saving 7 Agent 7 CSV tabs & JSON feed to {out_dir}...", flush=True)
    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_scen = out_dir / "Interactive_Scenario_Matrix.csv"
    p_fcst = out_dir / "Asset_Return_Forecasts.csv"
    p_roll = out_dir / "Rolling_Regime_History.csv"
    p_ann = out_dir / "Annual_Regime_Audit.csv"
    p_bmk = out_dir / "Backtest_Accuracy_and_Benchmarks.csv"
    p_json = out_dir / "macro_regime.json"

    exec_rows = build_executive_summary_tab(
        args.dest_id, args.agent2_id, net, latest_dt, live_diag, damp_diag, taylor_diag, consensus_diag,
        eval_full, eval_annual, eval_oos_v5, eval_oos_ols, eval_causal_env_only, feed_health=feed_health,
    )
    scen_rows, scenario_diags = build_scenario_matrix_tab(net, latest_macro, damp_macro, taylor_macro, latest_env)
    fcst_df = build_asset_forecasts_tab(consensus_diag, taylor_diag, damp_diag, live_diag, eval_full["per_asset_df"])
    bmk_rows = build_benchmarks_tab(bench_df, eval_full["per_asset_df"])
    dash_rows, dash_meta = build_visual_dashboard_sheet(consensus_diag, taylor_diag, live_diag, rolling_df, eval_full["per_asset_df"], bench_df)

    save_rows_csv(exec_rows, p_exec)
    save_rows_csv(dash_rows, p_dash)
    save_rows_csv(scen_rows, p_scen)
    save_clean_csv(fcst_df, p_fcst, decimals=3)
    save_clean_csv(rolling_df, p_roll, decimals=3)
    save_clean_csv(annual_df, p_ann, decimals=3)
    save_rows_csv(bmk_rows, p_bmk)

    def clean_float_list(arr: Any, dec: int = 2) -> list[float | None]:
        out_l: list[float | None] = []
        for v in arr:
            try:
                fv = float(v)
                out_l.append(round(fv, dec) if math.isfinite(fv) else None)
            except (TypeError, ValueError):
                out_l.append(None)
        return out_l

    rolling_months = [str(d)[:7] for d in rolling_df["End_Date"].tolist()]
    rolling_regime_series = {
        rname.replace("_", " "): clean_float_list(rolling_df[f"Prob_{rname}"].to_numpy(), 1)
        for rname in REGIME_NAMES
    }
    rolling_perf_series = {
        "Cross-Sec Rank IC": clean_float_list(rolling_df["CrossSec_Rank_IC"].to_numpy(), 3),
        "TopQ-BotQ Spread (%)": clean_float_list(rolling_df["TopMinusBot_Spread_Pct"].to_numpy(), 2),
    }

    bench_compact = []
    for _, br in bench_df.iterrows():
        bench_compact.append(
            {
                "suite": str(br["Suite"]),
                "model": str(br["Model"]),
                "trained_params": int(br["Trained_Params"]),
                "n_windows": int(br["n_windows"]),
                "hit_rate_pct": round(float(br["avg_hit_rate_all24_pct"]), 2),
                "pearson_r": round(float(br["avg_pearson_r_all24"]), 3),
                "mae_pct": round(float(br["avg_mae_tradable21_pct"]), 2),
                "rank_ic": round(float(br["mean_cross_sec_rank_ic"]), 4),
                "rank_ic_t": round(float(br["rank_ic_hac_tstat"]), 2) if pd.notna(br["rank_ic_hac_tstat"]) else None,
                "ls_spread_pct": round(float(br["mean_ls_spread_1y_pct"]), 2),
                "ls_win_pct": round(float(br["ls_win_rate_pct"]), 1),
            }
        )

    annual_compact = []
    for _, ar in annual_df.iterrows():
        annual_compact.append(
            {
                "period": str(ar["Period"]),
                "primary_regime": str(ar["Primary_Regime"]),
                "primary_prob_pct": round(float(ar["Primary_Prob_Pct"]), 1),
                "rank_ic": round(float(ar["CrossSec_Rank_IC"]), 3),
                "ls_spread_pct": round(float(ar["TopQ_vs_BotQ_Spread"]), 2),
                "pred_sp500": round(float(ar["Pred_SP500"]), 1),
                "act_sp500": round(float(ar["Act_SP500"]), 1) if pd.notna(ar["Act_SP500"]) else None,
                "pred_tlt": round(float(ar["Pred_TLT"]), 1),
                "act_tlt": round(float(ar["Act_TLT"]), 1) if pd.notna(ar["Act_TLT"]) else None,
                "pred_usdjpy": round(float(ar["Pred_USDJPY"]), 1),
                "act_usdjpy": round(float(ar["Act_USDJPY"]), 1) if pd.notna(ar["Act_USDJPY"]) else None,
            }
        )

    json_payload = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_date": str(latest_dt.date()),
        "network_info": net.parameter_summary(),
        "consensus_label": MARKET_CONSENSUS_LABEL,
        "consensus_inputs": MARKET_CONSENSUS_2027,
        "consensus_diagnosis": consensus_diag,
        "env_state_latest": latest_env,
        "env_state_neutral": {k: round(float(ENV_NEUTRAL[i]), 3) for i, k in enumerate(ENV_STATE_NAMES)},
        "taylor_auto_inputs": taylor_macro,
        "taylor_auto_diagnosis": taylor_diag,
        "live_inputs": {k: round(float(v), 2) for k, v in latest_macro.items()},
        "dampened_inputs": {k: round(float(v), 2) for k, v in damp_macro.items()},
        "live_diagnosis": live_diag,
        "dampened_forward_diagnosis": damp_diag,
        "scenarios": {k: {"primary_regime": d["primary_regime"], "primary_prob_pct": d["primary_prob_pct"], "inputs": d["inputs"], "asset_forecasts": d["asset_forecasts"]} for k, d in scenario_diags.items()},
        "backtest_headline": {
            "full_oracle_v5_34assets": eval_full["summary"],
            "full_oracle_v4_34assets": eval_v4["summary"],
            "full_oracle_v3_34assets": eval_v3["summary"],
            "full_oracle_v2_34assets": eval_v2["summary"],
            "comm15_oracle_v5": eval_comm_v5["summary"],
            "comm15_causal_v5": eval_causal_comm_v5["summary"],
            "independent_annual_19y": eval_annual["summary"],
            "oos_econ_moe_v5_34assets": eval_oos_v5["summary"],
            "oos_econ_moe_v4_34assets": eval_oos_v4["summary"],
            "oos_historical_ols_34assets": eval_oos_ols["summary"],
            "causal_env_state_only": eval_causal_env_only["summary"],
            "causal_taylor_auto": eval_causal_taylor["summary"],
            "causal_v2_dampened": eval_causal_v2_damp["summary"],
        },
        "benchmarks": bench_compact,
        "rolling_dates": rolling_months,
        "rolling_regime_series": rolling_regime_series,
        "rolling_perf_series": rolling_perf_series,
        "annual_audit": annual_compact,
        "per_asset_accuracy": eval_full["per_asset_df"].to_dict(orient="records"),
        "feed_health": feed_health,
    }
    p_json.write_text(json.dumps(json_payload, separators=(",", ":"), allow_nan=False), encoding="utf-8")

    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, False),
        ("Interactive_Scenario_Matrix", p_scen, True, True),
        ("Asset_Return_Forecasts", p_fcst, True, False),
        ("Rolling_Regime_History", p_roll, True, False),
        ("Annual_Regime_Audit", p_ann, True, False),
        ("Backtest_Accuracy_and_Benchmarks", p_bmk, False, True),
    ]

    tab_rows_map: dict[str, list[list[str]]] = {}
    total_cells = 0
    print("\n=== AGENT 7 (ECONMOE-NET V5 7-INPUT, 86-STATE MACRO + CURVE + COMMODITY FiLM, 34 ASSETS) SUMMARY ===")
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        nr = len(r_all)
        nc = max((len(r) for r in r_all), default=0)
        total_cells += nr * nc
        print(f"  {tname:34s}: {nr:4d} rows x {nc:2d} cols ({nr * nc:6,d} cells)")
    print(f"  Total Cells Across {len(tab_specs)} Tabs         : {total_cells:,} (limit: 10,000,000)")
    print("\n--- BENCHMARK COMPARISON ---")
    print(
        bench_df[
            ["Suite", "Model", "Trained_Params", "avg_hit_rate_all24_pct", "avg_pearson_r_all24", "avg_mae_tradable21_pct", "mean_cross_sec_rank_ic", "rank_ic_hac_tstat", "mean_ls_spread_1y_pct", "ls_win_rate_pct"]
        ].to_string(index=False)
    )
    print("\n--- PER-ASSET ORACLE 1Y ACCURACY (ECONMOE-NET V5 7-INPUT, 86-STATE FiLM, 34 ASSETS, 0 TRAINED PARAMS) ---")
    print(
        eval_full["per_asset_df"][
            ["Asset", "Asset_Class", "Unit", "Hit_Rate_Pct", "Pearson_r", "Spearman_rho", "MAE", "OOS_R2_vs_EqPrior"]
        ].to_string(index=False)
    )
    print("\n--- INDEPENDENT NON-OVERLAPPING ANNUAL AUDIT (19 YEARS) ---")
    print(
        annual_df[
            ["Period", "Primary_Regime", "Primary_Prob_Pct", "CrossSec_Rank_IC", "TopQ_vs_BotQ_Spread", "Pred_SP500", "Act_SP500", "Pred_TLT", "Act_TLT", "Pred_EURUSD", "Act_EURUSD", "Pred_USDJPY", "Act_USDJPY"]
        ].to_string(index=False)
    )

    color_scales = build_color_scale_specs(tab_rows_map)
    chart_specs = build_chart_specs(dash_meta)
    print(f"\n  Planned Heatmap Scales: {len(color_scales)} | Native Charts: {len(chart_specs)}")
    print(f"  Live Trailing 1Y Regime ({latest_dt.date()}): {live_diag['primary_regime']} ({live_diag['primary_prob_pct']}%) | Secondary: {live_diag['secondary_regime']} ({live_diag['secondary_prob_pct']}%)")

    if not args.skip_upload:
        if not args.dest_id:
            print("\n[SKIP] MACRO_REGIME_SHEET_ID not configured; local CSVs & JSON saved without Google Sheets upload.")
        else:
            publish_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
            print("\n[DONE] Agent 7 Macro Regime Networks published to Google Sheets!")
    else:
        print("\n[DONE] Agent 7 local verification complete (--skip-upload specified).")


if __name__ == "__main__":
    main()
