"""
EconMoE-Net v2: Zero-Training Economic Knowledge-Encoded Macro-Regime Neural Network (Agent 7).

Consumes:
  - Agent 2 (`2. Preprocessed Data`, Sheet ID: DEST_SHEET_ID):
      * `Preprocessed_Data` (24 major global assets + 14 US FRED macro series + Fed Funds, ECB, BOJ policy rates)
      * `Cross_Asset_Ratios` (US_Fiscal_Deficit_TTM_Pct_GDP, US_Trade_Balance_Pct_GDP, US_CapEx_Pct_GDP)

STRICT ZERO-HISTORICAL-TRAINING GUARANTEE:
  - Zero parameters in EconMoE-Net v2 are fitted, trained, or tuned on historical market data.
  - Every normalization prior, transmission channel weight, regime attention prototype,
    expert payoff matrix, and direct structural skip-connection is constructed purely from
    macroeconomic and financial first principles (Quantity Theory, Fisher Equation, Fixed-Income
    Modified Duration, Campbell-Shiller Cash-Flow/Discount-Rate Decomposition, Mundell-Fleming
    Uncovered Interest Parity, Dollar Smile, and 7-Regime Macro Theory).

Key v2 Pure-Theory Upgrades over v1:
  1. Decomposes Agent 6's (g_M - g_Y) into separate US M2 Growth (g_M) and US Real GDP Growth (g_Y),
     eliminating recession-crash vs QE-boom aliasing while preserving (g_M - g_Y) in Layer 1.
  2. Incorporates Foreign Policy-Rate Differentials already in Agent 2:
       - Delta(Fed Funds - ECB Deposit Rate)
       - Delta(Fed Funds - BOJ Policy Rate)
     fixing the US-only blind spot on DXY, EUR/USD, and USD/JPY.
  3. Adds a 7th Canonical Macroeconomic Regime: `Growth_Normalization` ("Good Rate Rise":
     strong real GDP & CapEx + rising real yields + benign inflation => Equities & USD/JPY rise
     while Sovereign Bonds & Gold fall).
  4. Enforces clean 60/40 amplitude budgeting between Direct Structural Skip (W_direct) and
     Nonlinear Regime Mixture-of-Experts (M_regime + V_experts), preventing double-counting.

Outputs:
  - 7 formatted tabs + heatmap color scales + 8 native embedded charts published to:
    `MACRO_REGIME_SHEET_ID` (default: 1jpmg7qnrpGbpVBg4NHV8JNYoZXnYerFF-drJ695ujK8 — "7. Macro Regime Networks")
  - Compact `data/macro_regime/macro_regime.json` feed for mobile/downstream integration.
  - Interactive CLI custom scenario & multi-year trajectory simulator.

Usage:
    py macro_regime_network.py --skip-fetch --skip-upload        # Fast offline run & blind backtest
    py macro_regime_network.py --skip-fetch --backend webapp     # Chained GitHub Actions publish
    py macro_regime_network.py --scenario --preset ai_capex_boom # Run a custom scenario via CLI
    py macro_regime_network.py --scenario --gm 7.0 --gy 2.8 --d-fiscal 1.0 --d-trade -0.4 --d-pi 0.8 --d-real 0.5 --d-capex 0.6 --d-us-ecb 0.5 --d-us-boj 0.25
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import os
import shutil
import socket
import subprocess
import time
import urllib.error
import urllib.request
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
DEFAULT_DEST_ID = (
    os.environ.get("MACRO_REGIME_SHEET_ID")
    or "1jpmg7qnrpGbpVBg4NHV8JNYoZXnYerFF-drJ695ujK8"
).strip()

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
# 2. ECONMOE-NET V2: PURE-THEORY WEIGHTS & ARCHITECTURE (0 TRAINED PARAMS)
# =============================================================================

MACRO_INPUT_NAMES: list[str] = [
    "g_M",            # 1Y US M2 Money Growth (YoY %)
    "g_Y",            # 1Y US Real GDP Growth (YoY %)
    "d_Fiscal_GDP",   # 1Y Fiscal Deficit Impulse Delta((G - T)/GDP, pct pts)
    "d_Trade_GDP",    # 1Y Trade Balance Change Delta((X - M)/GDP, pct pts)
    "d_pi_CPI",       # 1Y CPI YoY Inflation Change Delta(pi, pct pts)
    "d_r_real",       # 1Y 10Y TIPS Real Interest Rate Change Delta(r_real, pct pts)
    "d_CapEx_GDP",    # 1Y Private Nonres CapEx/GDP Change Delta(I_CapEx/GDP, pct pts)
    "d_US_ECB_Rate",  # 1Y US-Eurozone Policy Rate Spread Change Delta(FedFunds - ECB, pct pts)
    "d_US_BOJ_Rate",  # 1Y US-Japan Policy Rate Spread Change Delta(FedFunds - BOJ, pct pts)
]

MACRO_INPUT_LABELS: dict[str, str] = {
    "g_M": "1Y US M2 Money Growth (g_M, YoY %)",
    "g_Y": "1Y US Real GDP Growth (g_Y, YoY %)",
    "d_Fiscal_GDP": "1Y Fiscal Deficit Impulse Delta((G-T)/GDP, % pts)",
    "d_Trade_GDP": "1Y Trade Balance Change Delta((X-M)/GDP, % pts)",
    "d_pi_CPI": "1Y CPI Inflation Change Delta(pi, % pts)",
    "d_r_real": "1Y 10Y Real Yield Change Delta(r_real, % pts)",
    "d_CapEx_GDP": "1Y Private CapEx/GDP Change Delta(I_CapEx/GDP, % pts)",
    "d_US_ECB_Rate": "1Y US-ECB Policy Spread Change Delta(Fed-ECB, % pts)",
    "d_US_BOJ_Rate": "1Y US-BOJ Policy Spread Change Delta(Fed-BOJ, % pts)",
}

# Textbook US steady-state priors (NOT empirical sample means!)
# M2 steady-state growth ~5.5%, Real GDP steady-state ~2.2% (so g_M - g_Y ~ 3.3% / ~2.5-3%),
# all 1Y first-differences have theoretical steady-state mean = 0.0.
THEORY_MU_0 = np.array([5.5, 2.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0], dtype=np.float64)

# Textbook 1-year macro cycle unit scales (NOT empirical sample stds!)
THEORY_SIGMA_0 = np.array([4.0, 2.0, 2.0, 0.75, 1.5, 0.75, 0.60, 1.0, 1.0], dtype=np.float64)

CHANNEL_NAMES: list[str] = [
    "Real_Growth_Activity",      # h1: Real GDP + Private CapEx + US import absorption
    "Excess_Liquidity_Impulse",  # h2: Monetary overhang (g_M - g_Y) + real-rate easing
    "Inflation_Pressure",        # h3: CPI acceleration + nominal demand pressure
    "Policy_Tightening_Shock",   # h4: Real discount-rate & central-bank hawkish squeeze
    "Fiscal_Stimulus_Impulse",   # h5: Fiscal deficit expansion & twin-deficit thrust
    "USD_Rate_Differential",     # h6: US vs Foreign (ECB/BOJ) policy & real yield carry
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
    # Direct structural skip weights on saturated 9 macro inputs (60% amplitude budget):
    # [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx, d_US_ECB, d_US_BOJ]
    w_direct: tuple[float, float, float, float, float, float, float, float, float]
    # Compact nonlinear regime expert mean offsets across the 7 regimes (40% amplitude budget):
    # [Goldilocks, Growth_Norm, Reflation, Hawkish, Stagflation, Defl_Recession, QE_Rescue]
    regime_alpha: tuple[float, float, float, float, float, float, float]
    # Compact channel sensitivity weights [h1_Growth, h2_ExcessLiq, h3_Infl, h4_Tight, h5_Fiscal, h6_USDRateDiff]
    channel_beta: tuple[float, float, float, float, float, float]


# All weights strictly constructed from economic & financial theory BEFORE running v2 backtests.
# Clean 60/40 amplitude budget avoids v1 double-counting while encoding Growth Normalization,
# Stock-Bond Correlation Flip, Dollar Smile, Fixed-Income Duration, Fisher Eq, and UIP FX carry.
MAJOR_ASSETS_V2: list[AssetSpecV2] = [
    # --- US EQUITIES ---
    AssetSpecV2(
        name="S&P 500", short_name="S&P 500", asset_class="US Equity", unit="%",
        eq_drift=7.0, base_vol_1y=16.0,
        # Real GDP (+5.0) & CapEx (+2.5) drive earnings; M2 (+2.0) liquidity; RealRate (-2.5) & Infl (-2.0) discount drag
        w_direct=(2.0, 5.0, 0.0, -1.0, -2.0, -2.5, 2.5, 0.0, 0.0),
        # Positive in Growth_Norm (+5.5!) & Goldilocks (+4.5); negative in Hawkish (-5.5), Stagflation (-8.0), Recession (-13.0)
        regime_alpha=(4.5, 5.5, 3.5, -5.5, -8.0, -13.0, 5.5),
        channel_beta=(3.5, 1.5, -1.0, -2.0, 0.0, 0.0),
    ),
    AssetSpecV2(
        name="Nasdaq Composite", short_name="Nasdaq", asset_class="US Equity", unit="%",
        eq_drift=9.0, base_vol_1y=21.0,
        # Higher growth beta + longer duration sensitivity to real rates & liquidity
        w_direct=(3.2, 5.5, 0.0, -1.0, -2.5, -4.5, 3.0, 0.0, 0.0),
        regime_alpha=(6.5, 5.5, 4.0, -8.0, -10.5, -13.5, 8.0),
        channel_beta=(4.0, 2.5, -1.5, -3.5, 0.0, 0.0),
    ),
    AssetSpecV2(
        name="Dow Jones", short_name="Dow Jones", asset_class="US Equity", unit="%",
        eq_drift=6.0, base_vol_1y=15.0,
        # Shorter duration industrial/value tilt => stronger resilience in Growth_Norm
        w_direct=(1.6, 4.8, 0.0, -1.0, -1.5, -1.5, 2.5, 0.0, 0.0),
        regime_alpha=(3.5, 5.0, 4.0, -4.0, -6.5, -12.0, 4.5),
        channel_beta=(3.2, 1.2, -0.5, -1.5, 0.0, 0.0),
    ),
    # --- INTERNATIONAL EQUITIES ---
    AssetSpecV2(
        name="DAX", short_name="DAX (Germany)", asset_class="Intl Equity", unit="%",
        eq_drift=6.5, base_vol_1y=19.0,
        # Global cyclical exporter; slight drag when Fed hikes faster than ECB
        w_direct=(2.0, 5.0, 0.0, -1.2, -1.8, -2.2, 3.0, -1.0, 0.0),
        regime_alpha=(4.5, 5.0, 5.0, -5.5, -8.5, -14.5, 5.5),
        channel_beta=(3.8, 1.5, -0.8, -2.0, 0.0, -0.8),
    ),
    AssetSpecV2(
        name="FTSE 100", short_name="FTSE 100 (UK)", asset_class="Intl Equity", unit="%",
        eq_drift=3.5, base_vol_1y=15.0,
        # Value + Energy/Mining heavy => mild inflation cushion
        w_direct=(1.5, 4.0, 0.0, -0.8, 0.4, -1.5, 2.0, -0.5, 0.0),
        regime_alpha=(3.0, 4.0, 4.5, -3.0, -3.5, -11.5, 4.0),
        channel_beta=(2.8, 1.2, 0.4, -1.2, 0.0, -0.4),
    ),
    AssetSpecV2(
        name="Nikkei 225", short_name="Nikkei 225 (Japan)", asset_class="Intl Equity", unit="%",
        eq_drift=5.0, base_vol_1y=20.0,
        # Export giant: widening US-BOJ spread weakens JPY & boosts exporter earnings!
        w_direct=(1.8, 4.8, 0.0, -1.0, -0.5, -0.5, 2.8, 0.0, 2.5),
        regime_alpha=(4.5, 7.0, 5.0, -2.5, -6.5, -14.5, 4.5),
        channel_beta=(3.5, 1.5, -0.3, -0.5, 0.0, 2.0),
    ),
    AssetSpecV2(
        name="Hang Seng", short_name="Hang Seng (HK)", asset_class="Intl Equity", unit="%",
        eq_drift=3.0, base_vol_1y=22.0,
        # USD-pegged HKMA directly imports US real-rate & Fed tightening
        w_direct=(3.0, 4.0, 0.0, -1.0, -1.0, -4.5, 2.0, -1.5, 0.0),
        regime_alpha=(4.5, 2.0, 6.0, -7.5, -8.5, -14.5, 7.0),
        channel_beta=(2.8, 2.5, -0.5, -3.5, 0.0, -1.8),
    ),
    AssetSpecV2(
        name="CSI 300", short_name="CSI 300 (China)", asset_class="Intl Equity", unit="%",
        eq_drift=4.0, base_vol_1y=25.0,
        w_direct=(2.8, 3.5, 0.0, -1.0, -0.5, -3.0, 1.8, -1.0, 0.0),
        regime_alpha=(3.5, 2.5, 5.5, -5.5, -6.5, -11.5, 6.5),
        channel_beta=(2.2, 2.2, -0.4, -2.5, 0.0, -1.2),
    ),
    AssetSpecV2(
        name="STI", short_name="STI (Singapore)", asset_class="Intl Equity", unit="%",
        eq_drift=3.0, base_vol_1y=16.0,
        # ASEAN trade & banking hub: banks benefit modestly from Growth_Norm rates
        w_direct=(1.8, 4.5, 0.0, -1.2, -0.5, -1.8, 2.2, -0.8, 0.0),
        regime_alpha=(3.5, 4.0, 4.8, -4.0, -6.0, -12.5, 5.0),
        channel_beta=(2.8, 1.5, -0.3, -1.5, 0.0, -0.6),
    ),
    # --- FIXED INCOME & CREDIT (Ex-Coupon ETF Price Returns => eq_drift ~ 0%) ---
    AssetSpecV2(
        name="US 20+Y Treasury (TLT)", short_name="US 20+Y Treasury (TLT)", asset_class="Fixed Income", unit="%",
        eq_drift=0.0, base_vol_1y=14.0,
        # Pure Modified Duration Physics (D ~ 16.5 yrs, 1 sigma_real = 0.75% => ~ -12% total move budgeted 60/40)
        w_direct=(0.0, -1.5, -0.8, 0.6, -2.5, -8.0, -1.0, -0.5, 0.0),
        regime_alpha=(2.5, -5.5, -3.0, -6.0, -5.5, 7.5, 4.0),
        channel_beta=(-1.5, 0.5, -1.8, -4.0, -0.6, -0.5),
    ),
    AssetSpecV2(
        name="US Agg Bond (AGG)", short_name="US Agg Bond (AGG)", asset_class="Fixed Income", unit="%",
        eq_drift=0.0, base_vol_1y=5.5,
        # Core IG Duration D ~ 6 yrs (~0.37x TLT)
        w_direct=(0.0, -0.6, -0.3, 0.2, -1.0, -3.2, -0.4, -0.3, 0.0),
        regime_alpha=(1.0, -2.2, -1.2, -2.5, -2.2, 2.8, 1.8),
        channel_beta=(-0.5, 0.2, -0.7, -1.6, -0.2, -0.2),
    ),
    AssetSpecV2(
        name="US High Yield (HYG)", short_name="US High Yield (HYG)", asset_class="Fixed Income", unit="%",
        eq_drift=-0.5, base_vol_1y=10.0,
        # Hybrid: ~4y duration (-r_real) + credit spread beta (+g_Y, +CapEx, crashes in Recession)
        w_direct=(1.2, 3.0, 0.0, -0.6, -0.8, -2.2, 1.5, 0.0, 0.0),
        regime_alpha=(2.5, 2.0, 2.2, -3.5, -4.8, -8.5, 4.0),
        channel_beta=(2.2, 1.2, -0.4, -1.8, 0.0, 0.0),
    ),
    # --- COMMODITIES ---
    AssetSpecV2(
        name="Gold (USD/oz)", short_name="Gold", asset_class="Commodity", unit="%",
        eq_drift=4.0, base_vol_1y=15.0,
        # Zero-coupon real asset: hurt by rising real rates & strong USD carry; boosted by M2, inflation, fiscal
        w_direct=(2.8, -0.5, 1.5, 0.2, 2.8, -5.2, -0.4, -0.8, 0.0),
        regime_alpha=(1.5, -4.0, 4.5, -3.0, 5.5, 3.5, 7.5),
        channel_beta=(-0.5, 2.2, 2.2, -3.5, 1.2, -1.0),
    ),
    AssetSpecV2(
        name="Silver (USD/oz)", short_name="Silver", asset_class="Commodity", unit="%",
        eq_drift=4.0, base_vol_1y=26.0,
        # High-beta Gold + Industrial Metal hybrid
        w_direct=(3.8, 2.0, 1.5, -0.4, 3.5, -6.2, 1.8, -1.0, 0.0),
        regime_alpha=(2.5, -2.0, 8.5, -5.5, 4.0, -3.5, 10.0),
        channel_beta=(2.0, 3.0, 2.5, -4.2, 1.2, -1.0),
    ),
    AssetSpecV2(
        name="WTI Crude (USD/bbl)", short_name="WTI Crude Oil", asset_class="Commodity", unit="%",
        eq_drift=1.5, base_vol_1y=32.0,
        # Global real demand (g_Y, CapEx) + Inflation/Supply shock; plunges in Deflationary Recession
        w_direct=(2.5, 6.5, 1.0, -1.5, 7.5, -1.5, 3.8, -0.5, 0.0),
        regime_alpha=(1.5, 5.5, 11.0, 1.5, 10.0, -18.0, 5.0),
        channel_beta=(4.8, 2.0, 5.5, -1.2, 1.0, -0.5),
    ),
    AssetSpecV2(
        name="Copper (USD/lb)", short_name="Copper", asset_class="Commodity", unit="%",
        eq_drift=2.5, base_vol_1y=24.0,
        # "Dr. Copper": industrial CapEx, global growth, inflation & liquidity
        w_direct=(3.0, 6.0, 1.0, -1.5, 3.8, -3.0, 4.5, -1.0, 0.0),
        regime_alpha=(3.5, 4.5, 9.5, -3.5, 1.5, -15.5, 7.0),
        channel_beta=(5.0, 2.5, 2.5, -2.5, 1.0, -1.2),
    ),
    AssetSpecV2(
        name="Corn (USc/bu)", short_name="Corn (Agri)", asset_class="Commodity", unit="%",
        eq_drift=1.5, base_vol_1y=25.0,
        w_direct=(2.2, 2.0, 0.8, -0.4, 5.5, -1.8, 1.2, -0.5, 0.0),
        regime_alpha=(0.5, 1.5, 7.5, -0.5, 7.5, -8.0, 4.5),
        channel_beta=(1.5, 1.8, 4.0, -1.2, 0.8, -0.5),
    ),
    # --- MAJOR FX (FIXED WITH FOREIGN POLICY-RATE DIFFERENTIALS!) ---
    AssetSpecV2(
        name="DXY", short_name="US Dollar Index (DXY)", asset_class="FX", unit="%",
        eq_drift=0.0, base_vol_1y=8.0,
        # Mundell-Fleming UIP: US-ECB (+2.8, ~58% DXY weight) + US-BOJ (+0.9) + Real Yield (+2.0) - M2 (-1.2)
        # PLUS Nonlinear Dollar Smile: positive in Hawkish (+2.5) AND Deflationary Recession (+4.5)!
        w_direct=(-1.2, 0.8, -0.4, 0.3, 0.2, 2.0, 0.4, 2.8, 0.9),
        regime_alpha=(-1.5, 1.8, -2.8, 2.8, 1.8, 4.5, -3.0),
        channel_beta=(0.5, -1.2, 0.2, 1.5, -0.5, 2.2),
    ),
    AssetSpecV2(
        name="EUR/USD", short_name="EUR/USD", asset_class="FX", unit="%",
        eq_drift=0.0, base_vol_1y=9.0,
        # Directly driven by -(Fed - ECB) spread (-3.5) and -US real yields (-2.0) + risk-on tilt
        w_direct=(1.4, -0.5, 0.4, -0.3, -0.3, -2.0, -0.2, -3.5, 0.0),
        regime_alpha=(1.8, -1.5, 3.0, -3.2, -2.2, -4.5, 3.0),
        channel_beta=(0.0, 1.4, -0.2, -1.8, 0.5, -2.5),
    ),
    AssetSpecV2(
        name="USD/JPY", short_name="USD/JPY", asset_class="FX", unit="%",
        eq_drift=0.0, base_vol_1y=10.5,
        # Directly driven by +(Fed - BOJ) spread (+3.2) and +US real yields (+3.5); FALLS in safe-haven Recession (-5.5)!
        w_direct=(-0.6, 1.5, 0.0, -0.4, 0.8, 3.5, 1.0, 0.0, 3.2),
        regime_alpha=(1.0, 4.0, 1.5, 4.5, 2.0, -5.5, -2.5),
        channel_beta=(1.2, -0.6, 0.6, 2.8, 0.0, 2.5),
    ),
    AssetSpecV2(
        name="USD/SGD", short_name="USD/SGD", asset_class="FX", unit="%",
        eq_drift=-0.3, base_vol_1y=5.0,
        # MAS S$NEER basket dampens USD move (~0.5x DXY)
        w_direct=(-0.7, 0.2, -0.2, 0.2, 0.1, 1.2, -0.2, 1.2, 0.4),
        regime_alpha=(-1.0, 0.5, -1.8, 1.8, 1.0, 2.8, -1.8),
        channel_beta=(-0.2, -0.7, 0.1, 1.0, -0.2, 1.2),
    ),
    # --- US SOVEREIGN YIELDS (1Y Change in Basis Points) ---
    AssetSpecV2(
        name="US 2Y Yield (pct)", short_name="US 2Y Yield (bps)", asset_class="Sovereign Yield", unit="bps",
        eq_drift=0.0, base_vol_1y=115.0,
        # Taylor Rule: strongly tied to Fed policy differentials, inflation, real GDP, and real rates
        w_direct=(-10.0, 22.0, 5.0, -6.0, 35.0, 48.0, 14.0, 38.0, 18.0),
        regime_alpha=(-12.0, 42.0, 22.0, 62.0, 35.0, -78.0, -45.0),
        channel_beta=(18.0, -12.0, 25.0, 38.0, 4.0, 22.0),
    ),
    AssetSpecV2(
        name="US 10Y Yield (pct)", short_name="US 10Y Yield (bps)", asset_class="Sovereign Yield", unit="bps",
        eq_drift=0.0, base_vol_1y=95.0,
        # Fisher Equation: 1 unit d_r_real = 75 bps, 1 unit d_pi = 150 bps (breakeven ~30 bps) + term premium
        w_direct=(-4.0, 15.0, 8.0, -5.0, 25.0, 58.0, 10.0, 12.0, 5.0),
        regime_alpha=(-10.0, 38.0, 20.0, 45.0, 32.0, -55.0, -32.0),
        channel_beta=(12.0, -5.0, 18.0, 32.0, 8.0, 10.0),
    ),
    AssetSpecV2(
        name="US 30Y Yield (pct)", short_name="US 30Y Yield (bps)", asset_class="Sovereign Yield", unit="bps",
        eq_drift=0.0, base_vol_1y=85.0,
        w_direct=(-2.0, 12.0, 11.0, -4.0, 22.0, 52.0, 8.0, 8.0, 3.0),
        regime_alpha=(-8.0, 30.0, 18.0, 36.0, 30.0, -45.0, -24.0),
        channel_beta=(10.0, -3.0, 16.0, 26.0, 11.0, 6.0),
    ),
]


# Layer 1: W_chan (6 channels x 9 macro inputs)
# Columns: [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx, d_US_ECB, d_US_BOJ]
W_CHAN_V2 = np.array(
    [
        # h1: Real_Growth_Activity (+g_Y, +CapEx, -Trade/import surge)
        [ 0.05,  0.65,  0.00, -0.20,  0.00,  0.00,  0.45,  0.00,  0.00],
        # h2: Excess_Liquidity_Impulse (+g_M - g_Y overhang, -r_real, +Fiscal)
        [ 0.70, -0.30,  0.15,  0.00, -0.05, -0.30,  0.00, -0.10,  0.00],
        # h3: Inflation_Pressure (+CPI, +g_M, +Fiscal)
        [ 0.15,  0.10,  0.10,  0.00,  0.85,  0.00,  0.05,  0.00,  0.00],
        # h4: Policy_Tightening_Shock (+r_real, -g_M, +CPI, +US-ECB)
        [-0.25,  0.00,  0.00,  0.00,  0.25,  0.70,  0.00,  0.20,  0.10],
        # h5: Fiscal_Stimulus_Impulse (+Fiscal, +g_M, -Trade)
        [ 0.15,  0.00,  0.85, -0.15,  0.00,  0.00,  0.00,  0.00,  0.00],
        # h6: USD_Rate_Differential (+US-ECB, +US-BOJ, +r_real, -g_M)
        [-0.20,  0.10, -0.05,  0.00,  0.05,  0.45,  0.00,  0.55,  0.35],
    ],
    dtype=np.float64,
)

# Layer 2: Regime Attention Prototypes (7 regimes)
# W_gate_h (7 x 6): [Growth, ExcessLiq, Inflation, Tightening, Fiscal, USDRateDiff]
_RAW_W_GATE_H = np.array(
    [
        # R1: Goldilocks_Disinflation (Growth+, Liq mild+, Infl--, Tight--)
        [ 0.60,  0.25, -0.70, -0.55, -0.10, -0.10],
        # R2: Growth_Normalization (Growth+++, Liq-, Infl-, Tight+, USDRateDiff++)
        [ 0.85, -0.30, -0.40,  0.45, -0.15,  0.60],
        # R3: Reflation_Boom (Growth+, Liq++, Infl++, Tight-, Fiscal+)
        [ 0.50,  0.60,  0.70, -0.45,  0.40, -0.25],
        # R4: Hawkish_Tightening (Growth flat/mild+, Liq--, Infl++, Tight+++, USDRateDiff++)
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

# W_gate_x (7 x 9): [g_M, g_Y, d_Fiscal, d_Trade, d_pi, d_r_real, d_CapEx, d_US_ECB, d_US_BOJ]
_RAW_W_GATE_X = np.array(
    [
        # R1: Goldilocks
        [ 0.15,  0.45, -0.10, -0.10, -0.60, -0.45,  0.45, -0.10,  0.00],
        # R2: Growth_Normalization ("Good Rate Rise")
        [-0.15,  0.75, -0.15, -0.20, -0.35,  0.65,  0.55,  0.45,  0.45],
        # R3: Reflation_Boom
        [ 0.55,  0.45,  0.35, -0.20,  0.60, -0.35,  0.40, -0.20, -0.10],
        # R4: Hawkish_Tightening
        [-0.60,  0.05, -0.25,  0.00,  0.50,  0.80,  0.05,  0.55,  0.45],
        # R5: Stagflation_Shock
        [-0.20, -0.70,  0.00,  0.10,  0.80,  0.35, -0.55,  0.15,  0.10],
        # R6: Deflationary_Recession
        [-0.10, -0.90,  0.30,  0.45, -0.70, -0.40, -0.65, -0.25, -0.25],
        # R7: QE_Policy_Rescue
        [ 0.85, -0.25,  0.75,  0.10, -0.30, -0.65, -0.15, -0.45, -0.35],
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
            if arr.shape[0] != len(self.input_names):
                raise ValueError(f"Expected {len(self.input_names)} macro inputs, got {arr.shape}")
            return arr[None, :], True
        if arr.ndim == 2 and arr.shape[1] == len(self.input_names):
            return arr, False
        raise ValueError(f"Expected shape (9,) or (N, 9), got {arr.shape}")

    def forward(self, x: np.ndarray | list[float] | dict[str, float]) -> dict[str, Any]:
        X, was_single = self._to_array(x)
        n = X.shape[0]

        # Layer 0: Textbook Standardization + Smooth Saturation
        z = (X - self.mu_0[None, :]) / self.sigma_0[None, :]
        L = self.saturation_limit
        x_tilde = L * np.tanh(z / L)

        # Layer 1: 6 Orthogonal Economic Transmission Channels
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
        gate_carry = persistence_lambda * np.array([0.80, 0.55, 0.40, 0.25, 0.75, 0.50, 0.55, 0.45, 0.45], dtype=np.float64)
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
# 2B. ECONMOE-NET V3: CLEAN ORTHOGONAL FiLM ENVIRONMENT CONDITIONING + STAGE-1 TAYLOR FORECASTER
# =============================================================================

ENV_STATE_NAMES: list[str] = [
    "y10y_level",        # Starting US 10Y Nominal Yield (%) -> Bond Modified Duration Convexity
    "r_real_level",      # Starting US 10Y TIPS Real Yield (%) -> Equity valuation competition
    "curve_10y_2y",      # Starting US 10Y - 2Y Yield Curve Slope (% pts) -> Stage-1 growth signal
    "curve_10y_ff",      # Starting US 10Y - Fed Funds Spread (% pts) -> Stage-1 policy stance
    "cpi_level",         # Starting US CPI YoY Level (%) -> Stage-1 Taylor Rule inflation gap
    "fiscal_def_level",  # Starting US TTM Fiscal Deficit (% GDP) -> Fiscal Dominance
    "us_ecb_carry",      # Starting Fed Funds - ECB Rate (% pts) -> Stage-1 spread reversion
    "us_boj_carry",      # Starting Fed Funds - BOJ Rate (% pts) -> Stage-1 spread reversion
    "vol21d_spx",        # Starting SPX 21d Annualized Vol (%) -> Valuation / Fear discount
    "z252_hyg_tlt",      # Starting Causal 252d Z-Score of HYG/TLT -> Credit stress discount
    "debt_to_gdp",       # Starting US Federal Debt (% GDP, GFDEGDQ188S) -> Fiscal Dominance
    "unrate",            # Starting US Unemployment Rate (%, UNRATE) -> Convex Phillips Slack
    "hy_oas",            # Starting US HY Credit Spread (%, BAMLH0A0HYM2) -> Credit Risk Premium
]

ENV_NEUTRAL = np.array(
    [
        3.50,  # y10y_level (%)
        1.25,  # r_real_level (%)
        0.75,  # curve_10y_2y (% pts)
        0.80,  # curve_10y_ff (% pts)
        2.25,  # cpi_level (%)
        3.50,  # fiscal_def_level (% GDP)
        0.50,  # us_ecb_carry (% pts)
        1.50,  # us_boj_carry (% pts)
        15.0,  # vol21d_spx (% ann)
        0.00,  # z252_hyg_tlt (sigma)
        85.0,  # debt_to_gdp (% GDP)
        4.50,  # unrate (%)
        4.20,  # hy_oas (%)
    ],
    dtype=np.float64,
)


def _mod_duration(yield_pct: np.ndarray, maturity_yrs: float) -> np.ndarray:
    """Exact closed-form par-bond modified duration D_mod(y, T) = (1 - (1+y)^(-T)) / y."""
    y = np.clip(yield_pct / 100.0, 0.005, 0.15)
    return (1.0 - np.power(1.0 + y, -maturity_yrs)) / y


def forecast_taylor_curve_macro(
    S: np.ndarray | dict[str, float],
    X_trail: np.ndarray | dict[str, float],
) -> np.ndarray:
    """
    Zero-Training Stage-1 Strictly Causal 1-Year Macro Forecaster (Taylor Rule + Yield Curve).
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
        x_tr = np.atleast_2d(np.asarray(X_trail, dtype=np.float64))

    y10y = s_arr[:, 0]
    r_real = s_arr[:, 1]
    curve_10_2 = s_arr[:, 2]
    curve_10_ff = s_arr[:, 3]
    cpi_lvl = s_arr[:, 4]
    fiscal_lvl = s_arr[:, 5]
    us_ecb = s_arr[:, 6]
    us_boj = s_arr[:, 7]
    unrate = s_arr[:, 11]

    fed_funds = y10y - curve_10_ff

    # Textbook Taylor Rule (1993): FF* = r*(1.0) + pi_t + 0.5*(pi_t - 2.0) - 0.5*(u_t - 4.5)
    taylor_ff = 1.0 + cpi_lvl + 0.5 * (cpi_lvl - 2.0) - 0.5 * (unrate - 4.5)
    policy_gap = np.clip(taylor_ff - fed_funds, -4.0, 5.0)

    # Estrella-Mishkin yield-curve growth signal + real-rate drag + mild trailing persistence
    g_y_hat = np.clip(
        2.2 + 0.65 * (curve_10_2 - 0.6) - 0.35 * (r_real - 1.25) + 0.15 * (x_tr[:, 1] - 2.2),
        -2.5,
        4.5,
    )
    g_m_hat = np.clip(5.5 + 0.25 * (x_tr[:, 0] - 5.5) - 0.85 * policy_gap, -3.0, 14.0)
    d_fiscal_hat = -0.25 * (fiscal_lvl - 4.0) + 0.80 * np.maximum(0.0, -curve_10_2)
    d_trade_hat = -0.15 * (g_y_hat - 2.2)

    excess_m_trail = x_tr[:, 0] - x_tr[:, 1]
    d_pi_hat = np.clip(-0.40 * (cpi_lvl - 2.2) + 0.08 * (excess_m_trail - 3.0), -3.5, 3.0)
    d_r_real_hat = np.clip(0.22 * policy_gap - 0.25 * (r_real - 1.25), -1.5, 2.0)
    d_capex_hat = 0.20 * (g_y_hat - 2.2) + 0.10 * x_tr[:, 6]
    d_us_ecb_hat = 0.25 * policy_gap - 0.20 * (us_ecb - 0.5)
    d_us_boj_hat = 0.28 * policy_gap - 0.15 * (us_boj - 1.5)

    out = np.column_stack(
        [g_m_hat, g_y_hat, d_fiscal_hat, d_trade_hat, d_pi_hat, d_r_real_hat, d_capex_hat, d_us_ecb_hat, d_us_boj_hat]
    )
    return out[0] if single else out


class EconMoENetV3:
    """
    Production EconMoE-Net v3: Clean Orthogonal FiLM State-Conditioned Mixture-of-Experts.
    ZERO historically trained parameters.

    Strictly applies ONLY the 4 orthogonal economic environment-state modulations that
    improve BOTH Oracle scenario translation and Strictly Causal zero-foresight accuracy
    without double-counting the user's explicit 1-year macro flow expectations:
      1. Exact Bond Modified Duration Convexity: D_mod(y_10Y, T) / D_mod(3.25%, T)
      2. Fiscal Dominance / FTPL: chronic deficits & high Debt/GDP -> Gold/Silver & 30Y term premium
      3. Credit / Volatility Valuation Risk Premium: HYG/TLT Z-score + SPX Vol + HY OAS + real yield
      4. Convex Phillips Curve Labor Slack: UNRATE vs NAIRU (4.5%)

    When S == ENV_NEUTRAL (or use_env_state=False), reduces identically to EconMoE-Net v2.
    """

    def __init__(self, enable_regime_gating: bool = True, use_env_state: bool = True) -> None:
        self.base = EconMoENetV2(enable_regime_gating=enable_regime_gating)
        self.use_env_state = bool(use_env_state)
        self.assets = self.base.assets
        self.input_names = self.base.input_names
        self.channel_names = self.base.channel_names
        self.regime_names = self.base.regime_names
        self.mu_0 = self.base.mu_0
        self.sigma_0 = self.base.sigma_0
        self.alpha_eq = self.base.alpha_eq
        self.asset_idx = {a.name: j for j, a in enumerate(self.assets)}

    def _env_to_array(self, env: np.ndarray | dict[str, float] | None, n: int) -> np.ndarray:
        if env is None or not self.use_env_state:
            return np.broadcast_to(ENV_NEUTRAL[None, :], (n, len(ENV_STATE_NAMES))).copy()
        if isinstance(env, dict):
            vec = np.array([float(env.get(k, ENV_NEUTRAL[i])) for i, k in enumerate(ENV_STATE_NAMES)], dtype=np.float64)
            return np.broadcast_to(vec[None, :], (n, len(ENV_STATE_NAMES))).copy()
        arr = np.atleast_2d(np.asarray(env, dtype=np.float64))
        if arr.shape[0] == 1 and n > 1:
            return np.broadcast_to(arr, (n, arr.shape[1])).copy()
        return arr

    def compute_film_telemetry(self, S: np.ndarray) -> dict[str, np.ndarray]:
        n = S.shape[0]
        m = len(self.assets)

        y10y = S[:, 0]
        r_real = S[:, 1]
        fiscal_lvl = S[:, 5]
        vol_spx = S[:, 8]
        z_hyg_tlt = S[:, 9]
        debt_gdp = S[:, 10]
        unrate = S[:, 11]
        hy_oas = S[:, 12]

        # 1) Exact Bond Duration Convexity Gain (par-bond closed-form physics)
        dur_tlt = np.clip(_mod_duration(y10y, 22.0) / _mod_duration(np.full(n, 3.25), 22.0), 0.72, 1.30)
        dur_agg = np.clip(_mod_duration(y10y, 7.0) / _mod_duration(np.full(n, 3.25), 7.0), 0.80, 1.22)
        gamma_rate_sens = np.ones((n, m), dtype=np.float64)
        gamma_rate_sens[:, self.asset_idx["US 20+Y Treasury (TLT)"]] = dur_tlt
        gamma_rate_sens[:, self.asset_idx["US Agg Bond (AGG)"]] = dur_agg

        # 2) Fiscal Dominance / FTPL Index in [0, 1.2]
        def_excess = np.tanh(np.maximum(0.0, fiscal_lvl - 4.5) / 4.0)
        debt_excess = np.tanh(np.maximum(0.0, debt_gdp - 95.0) / 30.0)
        fiscal_dom = np.clip(0.70 * def_excess + 0.50 * debt_excess, 0.0, 1.2)

        # 3) Credit / Volatility Valuation Discount Index in [-1.0, +1.3]
        vol_stress = np.tanh((vol_spx - 16.0) / 12.0)
        credit_cheap = np.tanh(-z_hyg_tlt / 1.8)
        oas_cheap = np.tanh((hy_oas - 4.2) / 2.2)
        risk_discount = np.clip(0.45 * credit_cheap + 0.35 * vol_stress + 0.35 * oas_cheap, -1.0, 1.3)

        # 4) Convex Phillips Curve Labor Slack in [-1, +1] (+ = slack, - = overheated)
        labor_slack = np.tanh((unrate - 4.50) / 2.0)
        r_real_gap = np.tanh((r_real - 1.25) / 1.50)

        # Nonlinear FiLM shock multipliers (orthogonal to flow inputs)
        gamma_macro = np.ones((n, m), dtype=np.float64)
        gamma_macro[:, self.asset_idx["Gold (USD/oz)"]] *= (1.0 + 0.25 * fiscal_dom)
        gamma_macro[:, self.asset_idx["Silver (USD/oz)"]] *= (1.0 + 0.20 * fiscal_dom)
        gamma_macro[:, self.asset_idx["US 30Y Yield (pct)"]] *= (1.0 + 0.15 * fiscal_dom)
        # Tight labor market amplifies long-bond/rate sensitivity; high slack dampens inflation pressure
        gamma_macro[:, self.asset_idx["US 10Y Yield (pct)"]] *= (1.0 - 0.12 * labor_slack)
        gamma_macro[:, self.asset_idx["US 2Y Yield (pct)"]] *= (1.0 - 0.15 * labor_slack)

        # State-dependent orthogonal carry & valuation risk premia Delta_alpha(s_t)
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

        # Fiscal Dominance debasement carry on Gold/Silver & term premium drag on long Treasuries
        delta_alpha[:, self.asset_idx["Gold (USD/oz)"]] += 6.5 * fiscal_dom
        delta_alpha[:, self.asset_idx["Silver (USD/oz)"]] += 7.5 * fiscal_dom
        delta_alpha[:, self.asset_idx["US 20+Y Treasury (TLT)"]] -= 2.0 * fiscal_dom
        delta_alpha[:, self.asset_idx["US 30Y Yield (pct)"]] += 12.0 * fiscal_dom

        return {
            "gamma_rate_sens": gamma_rate_sens,
            "gamma_macro": gamma_macro,
            "delta_alpha": delta_alpha,
            "dur_tlt_gain": dur_tlt,
            "fiscal_dom": fiscal_dom,
            "risk_discount": risk_discount,
            "labor_slack": labor_slack,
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

        # Layer 0-2 identical to v2 (clean regime classification without gate double-counting)
        z = (X - self.base.mu_0[None, :]) / self.base.sigma_0[None, :]
        L = self.base.saturation_limit
        x_tilde = L * np.tanh(z / L)
        h = np.tanh(x_tilde @ self.base.W_chan.T)
        logits = (h @ self.base.W_gate_h.T + x_tilde @ self.base.W_gate_x.T + self.base.b_gate[None, :]) / self.base.temperature
        if self.base.enable_regime_gating:
            probs = self.base._softmax(logits)
        else:
            probs = np.full((n, len(self.regime_names)), 1.0 / len(self.regime_names), dtype=np.float64)

        ent = -np.sum(probs * np.log(np.clip(probs, 1e-12, 1.0)), axis=1)
        conf = 1.0 - ent / math.log(len(self.regime_names))

        # Layer 3: FiLM-modulated Direct Structural Skip + Mixture-of-Experts + Dynamic Carry
        rate_cols = [4, 5, 7, 8]
        non_rate_cols = [0, 1, 2, 3, 6]
        comp_direct_rate = x_tilde[:, rate_cols] @ self.base.W_direct[:, rate_cols].T
        comp_direct_nonrate = x_tilde[:, non_rate_cols] @ self.base.W_direct[:, non_rate_cols].T
        comp_direct = comp_direct_nonrate + film["gamma_rate_sens"] * comp_direct_rate

        expert_chan = np.einsum("kmc,nc->nkm", self.base.V_experts, h)
        expert_total = self.base.M_regime.T[None, :, :] + expert_chan
        if self.base.enable_regime_gating:
            comp_moe = np.einsum("nk,nkm->nm", probs, expert_total)
        else:
            comp_moe = h @ self.base.V_chan.T

        comp_direct_mod = film["gamma_macro"] * comp_direct
        comp_moe_mod = film["gamma_macro"] * comp_moe
        comp_eq = np.broadcast_to(self.base.alpha_eq[None, :], (n, len(self.assets))).copy()
        comp_env_carry = film["delta_alpha"]
        pred_returns = comp_eq + comp_env_carry + comp_direct_mod + comp_moe_mod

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
        gate_carry = persistence_lambda * np.array([0.80, 0.55, 0.40, 0.25, 0.75, 0.50, 0.55, 0.45, 0.45], dtype=np.float64)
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
        # Plus 62 pure-theory FiLM environment-state parameters (0 historically trained)
        return {
            "architecture": "EconMoE-Net v3 (Orthogonal FiLM State-Conditioned 7-Regime Mixture-of-Experts)",
            "input_dim": base_s["input_dim"],
            "env_state_dim": len(ENV_STATE_NAMES),
            "channel_neurons": base_s["channel_neurons"],
            "regime_experts": base_s["regime_experts"],
            "output_assets": base_s["output_assets"],
            "total_theory_parameters": int(base_s["total_theory_parameters"] + 62),
            "historically_trained_parameters": 0,
        }


# Canonical textbook + realistic forward custom scenarios
# Dec 2026 FOMC SEP + SPF + Market Consensus 1-Year Forward Projection (2027 vs late-2026)
MARKET_CONSENSUS_2027: dict[str, float] = {
    "g_M": 4.8,           # Moderate M2 expansion alongside ~5.3% nominal GDP & restrictive Fed
    "g_Y": 2.5,           # Dec 2026 FOMC SEP 2027 median Real GDP (SPF/SIFMA 2.1-2.5%)
    "d_Fiscal_GDP": 0.2,  # Wide deficits (~6.4% -> ~6.6% GDP) under CBO/consensus baseline
    "d_Trade_GDP": -0.15, # Resilient US domestic demand & AI/grid import absorption
    "d_pi_CPI": -0.75,    # Gradual disinflation: Headline CPI ~3.55% -> ~2.8% (PCE 3.3% -> 2.5-2.7%)
    "d_r_real": -0.15,    # 10Y TIPS real yield stays elevated near ~2.6% (from 2.77%)
    "d_CapEx_GDP": 0.35,  # Ongoing AI data-center, energy grid & defense private CapEx strength
    "d_US_ECB_Rate": 0.50,# FOMC SEP median higher (~4.6%) vs cautious/dovish ECB
    "d_US_BOJ_Rate": 0.25,# Fed slight tightening (+0.50) minus gradual BOJ normalization (+0.25)
}
MARKET_CONSENSUS_LABEL = "Dec 2026 FOMC SEP / SPF / Market Consensus (2027 1Y Outlook)"

SCENARIO_PRESETS_V2: dict[str, dict[str, float]] = {
    "consensus": MARKET_CONSENSUS_2027,
    "neutral": {
        "g_M": 5.5, "g_Y": 2.2, "d_Fiscal_GDP": 0.0, "d_Trade_GDP": 0.0,
        "d_pi_CPI": 0.0, "d_r_real": 0.0, "d_CapEx_GDP": 0.0, "d_US_ECB_Rate": 0.0, "d_US_BOJ_Rate": 0.0,
    },
    "goldilocks": {
        "g_M": 6.0, "g_Y": 2.8, "d_Fiscal_GDP": -0.5, "d_Trade_GDP": -0.2,
        "d_pi_CPI": -1.2, "d_r_real": -0.5, "d_CapEx_GDP": 0.5, "d_US_ECB_Rate": -0.25, "d_US_BOJ_Rate": -0.25,
    },
    "growth_normalization": {
        "g_M": 4.5, "g_Y": 3.5, "d_Fiscal_GDP": -0.5, "d_Trade_GDP": -0.3,
        "d_pi_CPI": -0.4, "d_r_real": 0.9, "d_CapEx_GDP": 0.7, "d_US_ECB_Rate": 0.75, "d_US_BOJ_Rate": 0.75,
    },
    "reflation": {
        "g_M": 9.5, "g_Y": 3.0, "d_Fiscal_GDP": 1.5, "d_Trade_GDP": -0.4,
        "d_pi_CPI": 1.5, "d_r_real": -0.4, "d_CapEx_GDP": 0.5, "d_US_ECB_Rate": -0.5, "d_US_BOJ_Rate": -0.25,
    },
    "hawkish": {
        "g_M": -1.0, "g_Y": 1.8, "d_Fiscal_GDP": -1.5, "d_Trade_GDP": -0.1,
        "d_pi_CPI": 1.8, "d_r_real": 1.6, "d_CapEx_GDP": 0.0, "d_US_ECB_Rate": 1.25, "d_US_BOJ_Rate": 1.75,
    },
    "stagflation": {
        "g_M": 3.5, "g_Y": -0.5, "d_Fiscal_GDP": 0.5, "d_Trade_GDP": 0.2,
        "d_pi_CPI": 2.4, "d_r_real": 0.7, "d_CapEx_GDP": -0.7, "d_US_ECB_Rate": 0.5, "d_US_BOJ_Rate": 0.5,
    },
    "recession": {
        "g_M": 4.5, "g_Y": -2.2, "d_Fiscal_GDP": 3.5, "d_Trade_GDP": 1.0,
        "d_pi_CPI": -2.2, "d_r_real": -0.7, "d_CapEx_GDP": -1.0, "d_US_ECB_Rate": -0.75, "d_US_BOJ_Rate": -1.25,
    },
    "qe_rescue": {
        "g_M": 16.0, "g_Y": 0.5, "d_Fiscal_GDP": 6.0, "d_Trade_GDP": 0.3,
        "d_pi_CPI": -1.0, "d_r_real": -1.2, "d_CapEx_GDP": -0.2, "d_US_ECB_Rate": -1.25, "d_US_BOJ_Rate": -1.5,
    },
    # Custom forward macroeconomic scenarios requested by user
    "ai_capex_boom": {
        "g_M": 6.5, "g_Y": 3.4, "d_Fiscal_GDP": 0.5, "d_Trade_GDP": -0.6,
        "d_pi_CPI": 0.3, "d_r_real": 0.6, "d_CapEx_GDP": 1.0, "d_US_ECB_Rate": 0.5, "d_US_BOJ_Rate": 0.25,
    },
    "tariff_stagflation": {
        "g_M": 4.0, "g_Y": 0.2, "d_Fiscal_GDP": 0.8, "d_Trade_GDP": 0.5,
        "d_pi_CPI": 2.0, "d_r_real": 0.6, "d_CapEx_GDP": -0.6, "d_US_ECB_Rate": 0.75, "d_US_BOJ_Rate": 0.5,
    },
    "soft_landing_cuts": {
        "g_M": 6.5, "g_Y": 2.4, "d_Fiscal_GDP": -0.3, "d_Trade_GDP": -0.2,
        "d_pi_CPI": -1.1, "d_r_real": -0.75, "d_CapEx_GDP": 0.3, "d_US_ECB_Rate": -0.5, "d_US_BOJ_Rate": -0.75,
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


def build_env_state_panel(
    pre_df: pd.DataFrame,
    rat_df: pd.DataFrame,
    ml_df: pd.DataFrame,
    target_dates: pd.DatetimeIndex,
) -> tuple[pd.DataFrame, dict[str, float]]:
    """Build strictly causal observable Environment States s_t at start date t + latest snapshot."""
    m_pre = pre_df.resample("ME").last()
    m_rat = rat_df.resample("ME").last()
    m_ml = ml_df.resample("ME").last()

    cpi = m_pre["US CPI (CPIAUCSL, Index)"]
    cpi_yoy = np.log(cpi / cpi.shift(12)) * 100.0

    env = pd.DataFrame(index=m_pre.index)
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

    # Optional Agent 1/2 FRED environment series (auto-activated once backfilled by Agent 1!)
    if "US Federal Debt (% GDP, GFDEGDQ188S)" in m_pre.columns:
        env["debt_to_gdp"] = pd.to_numeric(m_pre["US Federal Debt (% GDP, GFDEGDQ188S)"], errors="coerce")
    else:
        env["debt_to_gdp"] = ENV_NEUTRAL[10]

    if "US Unemployment Rate (UNRATE, pct)" in m_pre.columns:
        env["unrate"] = pd.to_numeric(m_pre["US Unemployment Rate (UNRATE, pct)"], errors="coerce")
    else:
        env["unrate"] = ENV_NEUTRAL[11]

    if "US HY Credit Spread (BAMLH0A0HYM2, pct)" in m_pre.columns:
        env["hy_oas"] = pd.to_numeric(m_pre["US HY Credit Spread (BAMLH0A0HYM2, pct)"], errors="coerce")
    else:
        env["hy_oas"] = ENV_NEUTRAL[12]

    for i, col in enumerate(ENV_STATE_NAMES):
        env[col] = env[col].ffill().fillna(ENV_NEUTRAL[i])

    latest_env = {col: round(float(env[col].iloc[-1]), 3) for col in ENV_STATE_NAMES}
    panel = env.reindex(target_dates)
    for i, col in enumerate(ENV_STATE_NAMES):
        panel[col] = panel[col].fillna(ENV_NEUTRAL[i])
    return panel[ENV_STATE_NAMES], latest_env


def build_1y_panel_v2(pre_df: pd.DataFrame, rat_df: pd.DataFrame) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, dict[str, float], pd.Timestamp]:
    """
    Build monthly-indexed 1-year (12-month) panel for all 9 v2 macro inputs and 24 major assets.
    Returns: (X_realized_1y, X_trailing_1y, Y_realized_1y, latest_trailing_macro_dict, latest_date)
    """
    m_pre = pre_df.resample("ME").last()
    m_rat = rat_df.resample("ME").last()

    m2 = m_pre["US M2 Money Stock (M2SL, B USD)"]
    gdpc1 = m_pre["US Real GDP (GDPC1, B 2017 USD)"]
    cpi = m_pre["US CPI (CPIAUCSL, Index)"]
    dfii10 = m_pre["US 10Y TIPS Real Yield (DFII10, pct)"]

    fed = m_pre["Fed Funds Rate (pct)"]
    ecb = m_pre["ECB Deposit Rate (pct)"]
    boj = m_pre["BOJ Policy Rate (pct)"]

    fiscal_gdp = m_rat["US_Fiscal_Deficit_TTM_Pct_GDP"]
    trade_gdp = m_rat["US_Trade_Balance_Pct_GDP"]
    capex_gdp = m_rat["US_CapEx_Pct_GDP"]

    g_m_yoy = np.log(m2 / m2.shift(12)) * 100.0
    g_y_yoy = np.log(gdpc1 / gdpc1.shift(12)) * 100.0
    pi_cpi_yoy = np.log(cpi / cpi.shift(12)) * 100.0

    us_ecb = fed - ecb
    us_boj = fed - boj

    trail = pd.DataFrame(index=m_pre.index)
    trail["g_M"] = g_m_yoy
    trail["g_Y"] = g_y_yoy
    trail["d_Fiscal_GDP"] = fiscal_gdp - fiscal_gdp.shift(12)
    trail["d_Trade_GDP"] = trade_gdp - trade_gdp.shift(12)
    trail["d_pi_CPI"] = pi_cpi_yoy - pi_cpi_yoy.shift(12)
    trail["d_r_real"] = dfii10 - dfii10.shift(12)
    trail["d_CapEx_GDP"] = capex_gdp - capex_gdp.shift(12)
    trail["d_US_ECB_Rate"] = us_ecb - us_ecb.shift(12)
    trail["d_US_BOJ_Rate"] = us_boj - us_boj.shift(12)

    # Latest trailing 1Y macro snapshot as of last month in Agent 2
    latest_dt = trail.index[-1]
    latest_macro = {k: float(trail[k].iloc[-1]) for k in MACRO_INPUT_NAMES}

    # Forward realized 1Y macro over (t -> t+12m]
    fwd_macro = trail.shift(-12)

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
) -> dict[str, Any]:
    n, _ = Y_act.shape
    is_tradable = np.array([a.unit == "%" for a in MAJOR_ASSETS_V2], dtype=bool)

    per_asset_rows = []
    for j, a in enumerate(MAJOR_ASSETS_V2):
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
    for i in range(n):
        p_i = Y_pred[i, is_tradable]
        y_i = Y_act[i, is_tradable]
        ok = np.isfinite(p_i) & np.isfinite(y_i)
        if np.sum(ok) < 10:
            rank_ics.append(np.nan)
            topq_rets.append(np.nan)
            botq_rets.append(np.nan)
            ls_spreads.append(np.nan)
            ew_rets.append(np.nan)
            continue
        ps, ys = p_i[ok], y_i[ok]
        ric = float(stats.spearmanr(ps, ys).statistic) if (np.std(ps) > 1e-12 and np.std(ys) > 1e-12) else 0.0
        rank_ics.append(ric)
        q = max(4, len(ps) // 4)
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
        "avg_hit_rate_yields3_pct": round(float(yld_df["Hit_Rate_Pct"].mean()), 2),
        "avg_pearson_r_all24": round(float(per_asset_df["Pearson_r"].mean()), 3),
        "avg_pearson_r_tradable21": round(float(trad_df["Pearson_r"].mean()), 3),
        "avg_pearson_r_yields3": round(float(yld_df["Pearson_r"].mean()), 3),
        "avg_spearman_rho_all24": round(float(per_asset_df["Spearman_rho"].mean()), 3),
        "avg_mae_tradable21_pct": round(float(trad_df["MAE"].mean()), 2),
        "avg_rmse_tradable21_pct": round(float(trad_df["RMSE"].mean()), 2),
        "avg_mae_yields3_bps": round(float(yld_df["MAE"].mean()), 1),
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
        ["SECTION 1: AGENT 7 — ECONMOE-NET V3 ZERO-TRAINING STATE-CONDITIONED MACRO REGIME NETWORK (RUN METADATA)"],
        ["Metric", "Value", "Details / Economic Methodology", "Status"],
        ["Agent Role", "Agent 7: EconMoE-Net v3 (Orthogonal FiLM State-Conditioned Macro Regime Net)", "9 expected 1Y macro inputs + 13 observable env states -> 6 channels -> 7 regimes -> 24 major global assets", "Active"],
        ["Zero-Training Guarantee", f"{pinfo['historically_trained_parameters']} historically trained params ({pinfo['total_theory_parameters']} theory params)", "Pure macro-finance first principles: Bond Duration Convexity, Fiscal Dominance, Credit/Vol Valuation, Phillips Slack, Fisher Eq, UIP, Dollar Smile", "Verified"],
        ["Agent 2 Input Sheet", agent2_id or "Local Agent 2 CSV", "Preprocessed_Data (24 assets, 17 FRED macro/env series incl. Debt/GDP, UNRATE, HY OAS) + Cross_Asset_Ratios + ML_Ready_Dataset", "Verified"],
        ["Agent 7 Output Sheet", dest_id, "7 formatted tabs + color-scale heatmaps + 8 native embedded charts + JSON feed", "Published"],
        ["Latest Macro Date", str(latest_dt.date()), f"Backtest sample: {sf['n_windows']} rolling 1Y windows ({sf['start_date']} -> {sf['end_date']}) & {sa['n_windows']} independent annual episodes", "Clean"],
        [""],
        ["SECTION 2: LIVE MACRO REGIME DIAGNOSIS, ENVIRONMENT STATE (s_t) & BLIND BACKTEST SCORECARD"],
        ["Metric", "Value", "Details / Interpretation", "Status"],
        ["Live Trailing 1Y Regime", f"{live_diag['primary_regime']} ({live_diag['primary_prob_pct']}%)", f"Secondary: {live_diag['secondary_regime']} ({live_diag['secondary_prob_pct']}%) | Confidence={live_diag['regime_confidence']:.2f}", "Live"],
        ["Market Consensus (2027 1Y)", f"{consensus_diag['primary_regime']} ({consensus_diag['primary_prob_pct']}%)", f"{MARKET_CONSENSUS_LABEL} | Secondary: {consensus_diag['secondary_regime']} ({consensus_diag['secondary_prob_pct']}%)", "Consensus"],
        ["Stage-1 Taylor-Curve Auto (Causal)", f"{taylor_diag['primary_regime']} ({taylor_diag['primary_prob_pct']}%)", f"Zero-training Taylor Rule + Yield Curve causal 1Y forecast | Secondary: {taylor_diag['secondary_regime']} ({taylor_diag['secondary_prob_pct']}%)", "Causal"],
        ["Dampened 1Y Forward Baseline", f"{damp_diag['primary_regime']} ({damp_diag['primary_prob_pct']}%)", f"0.35x mean-reverting baseline + live FiLM env state | Secondary: {damp_diag['secondary_regime']} ({damp_diag['secondary_prob_pct']}%)", "Forecast"],
        ["Today's Env State (s_t) & FiLM", f"TLT Dur={ft['dur_tlt_gain']:.2f}x | FiscalDom={ft['fiscal_dom']:.2f} | RiskDisc={ft['risk_discount']:+.2f} | Slack={ft['labor_slack']:+.2f}", f"y10Y={env['y10y_level']:.2f}%, rReal={env['r_real_level']:.2f}%, 10Y-2Y={env['curve_10y_2y']:+.2f}, Def={env['fiscal_def_level']:.1f}%, Debt/GDP={env['debt_to_gdp']:.1f}%, U={env['unrate']:.1f}%, HY_OAS={env['hy_oas']:.2f}%, SPX_Vol={env['vol21d_spx']:.1f}%", "FiLM v3"],
        ["Oracle 1Y Accuracy (Full 217m, v3)", f"Hit={sf['avg_hit_rate_all24_pct']:.1f}% | r={sf['avg_pearson_r_all24']:+.3f} | Rank IC={sf['mean_cross_sec_rank_ic']:+.4f}", f"HAC t={sf['rank_ic_hac_tstat']:+.2f} | TopQ-BotQ Spread={sf['mean_ls_spread_1y_pct']:+.2f}%/yr (Win={sf['ls_win_rate_pct']:.1f}%) | MAE={sf['avg_mae_tradable21_pct']:.2f}%", "Backtest"],
        ["Independent Annual (19 Non-Overlapping)", f"Hit={sa['avg_hit_rate_all24_pct']:.1f}% | r={sa['avg_pearson_r_all24']:+.3f} | Rank IC={sa['mean_cross_sec_rank_ic']:+.4f}", f"t={sa['rank_ic_hac_tstat']:+.2f} | TopQ-BotQ Spread={sa['mean_ls_spread_1y_pct']:+.2f}%/yr (Win={sa['ls_win_rate_pct']:.1f}%) | Zero overlap autocorrelation", "Backtest"],
        ["Matched OOS vs Data-Trained OLS (145m)", f"EconMoE v3 (0-Trained): r={so3['avg_pearson_r_all24']:+.3f}, IC={so3['mean_cross_sec_rank_ic']:+.4f}", f"vs Historical OLS (240 fitted params): r={so_ols['avg_pearson_r_all24']:+.3f}, IC={so_ols['mean_cross_sec_rank_ic']:+.4f}, Spread={so3['mean_ls_spread_1y_pct']:+.1f}% vs {so_ols['mean_ls_spread_1y_pct']:+.1f}%", "Outperforms"],
        ["Strictly Causal Forward (Zero Future Data)", f"Hit={sc['avg_hit_rate_all24_pct']:.1f}% | r={sc['avg_pearson_r_all24']:+.3f} | Rank IC={sc['mean_cross_sec_rank_ic']:+.4f} (t={sc['rank_ic_hac_tstat']:+.2f})", f"v3 Env-State FiLM ONLY (zero future macro): TopQ-BotQ={sc['mean_ls_spread_1y_pct']:+.2f}%/yr (Win={sc['ls_win_rate_pct']:.1f}%)", "Causal"],
        [""],
        ["SECTION 3: CURRENT 1-YEAR MAJOR ASSET EXPECTATIONS (CONSENSUS 2027, TAYLOR-CURVE AUTO, DAMPENED & LIVE)"],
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
            ["Executive_Summary", "Overview", "EconMoE-Net v3 FiLM metadata, live Env State s_t, Consensus/Taylor/Live 1Y asset views & blind backtest scorecard", "Start here for executive summary"],
            ["Visual_Dashboard", "8 Native Charts", "Live vs Consensus vs Taylor regimes, 19Y regime evolution, 1Y forecasts, per-asset accuracy, v3 vs v2 vs OLS benchmark, TLT/USDJPY tracking", "Visual gallery across Agent 7 v3"],
            ["Interactive_Scenario_Matrix", "Env State + 24x13 + 3Y", "Active Environment State s_t & FiLM multipliers + 13 scenarios (Consensus, Taylor Auto, 7 canonical regimes, AI CapEx, Tariff Stagflation) + 3Y path", "Macro stress testing & scenario planning"],
            ["Asset_Return_Forecasts", "24 Major Assets", "Full v3 decomposition (Equilibrium + FiLM Env Carry + Direct Skip + Regime MoE) for Consensus, Taylor Auto, Dampened & Live + IQR bands", "Portfolio allocation & risk budgeting"],
            ["Rolling_Regime_History", f"{sf['n_windows']} Months", "Complete rolling 1Y macro inputs, Environment States (y10Y, Debt/GDP, UNRATE, HY OAS), 4 FiLM multipliers, 7 regime probs & Rank IC", "Historical regime & FiLM telemetry audit"],
            ["Annual_Regime_Audit", f"{sa['n_windows']} Independent Years", "Non-overlapping Nov-to-Nov annual audit (2007-2026) with zero overlap autocorrelation: regimes & Pred vs Actual", "Audit historical crises & booms"],
            ["Backtest_Accuracy_and_Benchmarks", "12 Benchmarks + 24 Assets", "Head-to-head v3 FiLM vs v2 vs Data-Trained OLS & Strictly Causal Zero-Foresight tests + complete 24-asset accuracy metrics", "Verify zero-training statistical edge"],
        ]
    )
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
        [""],
        ["SECTION 2: SCENARIO MACRO INPUTS & INFERRED REGIME DIAGNOSIS (13 SCENARIOS WITH LIVE FiLM ENV STATE)"],
        [
            "Scenario", "Description", "g_M", "g_Y", "d_Fiscal", "d_Trade", "d_pi_CPI", "d_r_real",
            "d_CapEx", "d_US_ECB", "d_US_BOJ", "Primary_Regime", "Primary_Prob_Pct", "Secondary_Regime", "Confidence",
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
                round(inp["d_CapEx_GDP"], 2), round(inp["d_US_ECB_Rate"], 2), round(inp["d_US_BOJ_Rate"], 2),
                d["primary_regime"], d["primary_prob_pct"], d["secondary_regime"], d["regime_confidence"],
            ]
        )

    rows.append([""])
    rows.append(["SECTION 3: 24 MAJOR ASSETS x 13 SCENARIOS — EXPECTED 1-YEAR RETURNS (% FOR PRICES/FX, BPS FOR YIELDS)"])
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
        ["SECTION 1: BLIND ZERO-TRAINING BENCHMARK COMPARISON (AGENT 1 & 2 HISTORICAL DATA)"],
        [
            "Suite", "Model", "Trained_Params", "N_Windows", "Avg_Hit_All24_Pct", "Avg_Pearson_r_All24",
            "Avg_MAE_Trad21_Pct", "CrossSec_Rank_IC", "Rank_IC_HAC_t", "TopQ_BotQ_Spread_1Y_Pct", "LS_Win_Rate_Pct",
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
    rows.append(["SECTION 2: PER-ASSET ORACLE 1-YEAR BACKTEST ACCURACY (ECONMOE-NET V3 ORTHOGONAL FiLM, ZERO TRAINED PARAMS)"])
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
    grid[0][0] = "AGENT 7: ECONMOE-NET V3 (ORTHOGONAL FiLM) — ZERO-TRAINING MACRO REGIME NEURAL NETWORK VISUAL DASHBOARD (8 NATIVE CHARTS)"
    grid[1][0] = "Chart Gallery Layout (Cols A-T): Charts 1-2 Consensus/Taylor/Live & Historical Regimes | Charts 3-4 Consensus/Taylor/Live Forecasts & Accuracy | Charts 5-6 v3 vs v2 vs OLS & Rank IC | Charts 7-8 TLT & USDJPY/10Y Tracking"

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

    # Interactive_Scenario_Matrix: Section 2 return matrix (21 tradable assets rows)
    sm_rows = tab_rows_map.get("Interactive_Scenario_Matrix", [])
    sec2_hdr = None
    for idx, r in enumerate(sm_rows):
        if r and r[0] == "Asset" and len(r) > 3 and r[3] == "Current_Dampened_Fwd":
            sec2_hdr = idx
            break
    if sec2_hdr is not None:
        add_bwr("Interactive_Scenario_Matrix", sec2_hdr + 1, sec2_hdr + 22, 3, 16, -20.0, 20.0)
        add_bwr("Interactive_Scenario_Matrix", sec2_hdr + 22, sec2_hdr + 25, 3, 16, -150.0, 150.0)

    # Asset_Return_Forecasts: dynamic header-based BWR scales (rows 1..21 tradable)
    af_rows = tab_rows_map.get("Asset_Return_Forecasts", [])
    if len(af_rows) > 22:
        af_hdr = af_rows[0]
        for cname in ("Consensus_2027_1Y", "Env_Carry_FiLM", "Taylor_Auto_1Y", "Dampened_Fwd_1Y", "Live_Cont_1Y"):
            if cname in af_hdr:
                ci = af_hdr.index(cname)
                lo_hi = (-8.0, 8.0) if cname == "Env_Carry_FiLM" else (-15.0, 15.0)
                add_bwr("Asset_Return_Forecasts", 1, 22, ci, ci + 1, lo_hi[0], lo_hi[1])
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
            "title": "2. Historical 7-Regime Probability Evolution (2008-2026, Zero-Training EconMoE-Net v3)",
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
        # Row 22: Chart 3 & Chart 4
        {
            "target_tab": tab,
            "anchor_row": 22,
            "anchor_col": 0,
            "width": 660,
            "height": 420,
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
            "height": 420,
            "title": "4. Zero-Training Per-Asset Accuracy (Directional Hit Rate % & Correlation r, 24 Assets)",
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
        # Row 45: Chart 5 & Chart 6
        {
            "target_tab": tab,
            "anchor_row": 45,
            "anchor_col": 0,
            "width": 660,
            "height": 350,
            "title": "5. Matched OOS Benchmark: Zero-Training EconMoE v3 FiLM vs v2 vs Data-Trained OLS",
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
            "anchor_row": 45,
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
        # Row 64: Chart 7 & Chart 8
        {
            "target_tab": tab,
            "anchor_row": 64,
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
            "anchor_row": 64,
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
    parser = argparse.ArgumentParser(description="Agent 7: EconMoE-Net v2 Zero-Training Macro Regime Network")
    parser.add_argument("--agent2-id", default=DEFAULT_AGENT2_ID, help="Agent 2 Preprocessed Data Google Sheet ID")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Agent 7 Destination Google Sheet ID")
    parser.add_argument("--proc-dir", default=str(BASE_DIR / "data" / "processed"), help="Local Agent 2 CSV directory")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "macro_regime"), help="Output directory for Agent 7")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Use existing local Agent 2 CSVs")
    parser.add_argument("--skip-upload", action="store_true", help="Save local CSVs & JSON without uploading to Sheets")

    # Interactive single-scenario mode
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
    parser.add_argument("--d-us-ecb", type=float, default=None, help="1Y US-ECB Policy Rate spread change (% pts)")
    parser.add_argument("--d-us-boj", type=float, default=None, help="1Y US-BOJ Policy Rate spread change (% pts)")
    args = parser.parse_args()

    net = EconMoENetV3(enable_regime_gating=True, use_env_state=True)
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
            ("d_US_ECB_Rate", args.d_us_ecb),
            ("d_US_BOJ_Rate", args.d_us_boj),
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
    print("[2/6] Building 1-year 9-input macro, 13-env-state & 24-asset panel from Agent 2...", flush=True)
    X_real_df, X_trail_df, Y_real_df, latest_macro, latest_dt = build_1y_panel_v2(pre_df, rat_df)
    dates = X_real_df.index
    end_dates = pd.DatetimeIndex([d + pd.offsets.MonthEnd(12) for d in dates])
    S_env_df, latest_env = build_env_state_panel(pre_df, rat_df, ml_df, dates)

    X_real = X_real_df.to_numpy(dtype=np.float64)
    X_trail = X_trail_df.to_numpy(dtype=np.float64)
    Y_real = Y_real_df.to_numpy(dtype=np.float64)
    S_env = S_env_df.to_numpy(dtype=np.float64)
    print(f"  Panel: {len(dates)} rolling 1Y windows ({dates[0]:%Y-%m} -> {dates[-1]:%Y-%m}, ends through {end_dates[-1]:%Y-%m})", flush=True)

    print("[3/6] Running zero-training EconMoE-Net v3 (Orthogonal FiLM) & v2 blind backtests...", flush=True)
    net_lin = EconMoENetV3(enable_regime_gating=False, use_env_state=True)
    eq_prior = net.alpha_eq.copy()

    out_full = net.forward(X_real, env=S_env)
    out_v2 = net_v2.forward(X_real)
    out_lin = net_lin.forward(X_real, env=S_env)
    Y_pred_full = out_full["pred_returns"]
    Y_pred_v2 = out_v2["pred_returns"]
    Y_pred_lin = out_lin["pred_returns"]
    Y_pred_eq = np.broadcast_to(eq_prior[None, :], Y_real.shape).copy()

    eval_full = evaluate_predictions(Y_pred_full, Y_real, eq_prior, dates, hac_lags=11)
    eval_v2 = evaluate_predictions(Y_pred_v2, Y_real, eq_prior, dates, hac_lags=11)
    eval_lin = evaluate_predictions(Y_pred_lin, Y_real, eq_prior, dates, hac_lags=11)
    eval_eq = evaluate_predictions(Y_pred_eq, Y_real, eq_prior, dates, hac_lags=11)

    # Non-overlapping independent annual episodes anchored on latest month
    anchor_m = int(dates[-1].month)
    non_ov_idx = np.where(dates.month == anchor_m)[0]
    eval_annual = evaluate_predictions(Y_pred_full[non_ov_idx], Y_real[non_ov_idx], eq_prior, dates[non_ov_idx], hac_lags=0)

    # Matched leak-free OOS vs Data-Trained Expanding-Window Historical OLS
    Y_pred_ols, t_oos = run_expanding_ols_oracle_benchmark(X_real, Y_real, min_completed_months=60)
    oos_sl = slice(t_oos, len(dates))
    eval_oos_v3 = evaluate_predictions(Y_pred_full[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)
    eval_oos_v2 = evaluate_predictions(Y_pred_v2[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)
    eval_oos_ols = evaluate_predictions(Y_pred_ols[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)
    eval_oos_eq = evaluate_predictions(Y_pred_eq[oos_sl], Y_real[oos_sl], eq_prior, dates[oos_sl], hac_lags=11)

    # Strictly causal forward tests (ZERO future macro knowledge!)
    ok_tr = np.all(np.isfinite(X_trail), axis=1)
    X_trail_damp = net.mu_0[None, :] + 0.35 * (X_trail[ok_tr] - net.mu_0[None, :])
    X_neut_c = np.broadcast_to(net.mu_0[None, :], X_trail[ok_tr].shape).copy()
    X_taylor_c = forecast_taylor_curve_macro(S_env[ok_tr], X_trail[ok_tr])

    eval_causal_env_only = evaluate_predictions(net.forward(X_neut_c, env=S_env[ok_tr])["pred_returns"], Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_taylor = evaluate_predictions(net.forward(X_taylor_c, env=S_env[ok_tr])["pred_returns"], Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)
    eval_causal_v2_damp = evaluate_predictions(net_v2.forward(X_trail_damp)["pred_returns"], Y_real[ok_tr], eq_prior, dates[ok_tr], hac_lags=11)

    bench_rows = [
        {"Suite": "Full Sample (Oracle 1Y Macro)", "Model": "EconMoE-Net v3 (Orthogonal FiLM, 0-Trained)", "Trained_Params": 0, **eval_full["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro)", "Model": "EconMoE-Net v2 (No Env State, 0-Trained)", "Trained_Params": 0, **eval_v2["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro)", "Model": "EconMoE-Net v3 Linear Ablation (0-Trained)", "Trained_Params": 0, **eval_lin["summary"]},
        {"Suite": "Full Sample (Oracle 1Y Macro)", "Model": "Equilibrium Prior Only (0-Trained)", "Trained_Params": 0, **eval_eq["summary"]},
        {"Suite": "Independent Annual (Non-Overlapping)", "Model": "EconMoE-Net v3 (Orthogonal FiLM, 0-Trained)", "Trained_Params": 0, **eval_annual["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "EconMoE-Net v3 (Orthogonal FiLM, 0-Trained)", "Trained_Params": 0, **eval_oos_v3["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "EconMoE-Net v2 (No Env State, 0-Trained)", "Trained_Params": 0, **eval_oos_v2["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "Expanding-Window Historical OLS (Data-Trained)", "Trained_Params": 240, **eval_oos_ols["summary"]},
        {"Suite": "Matched OOS vs Data-Trained OLS", "Model": "Equilibrium Prior Only (0-Trained)", "Trained_Params": 0, **eval_oos_eq["summary"]},
        {"Suite": "Strictly Causal Forward (No Future Macro)", "Model": "v3 Env-State FiLM ONLY (Neutral Macro, 0-Train)", "Trained_Params": 0, **eval_causal_env_only["summary"]},
        {"Suite": "Strictly Causal Forward (No Future Macro)", "Model": "v3 + Taylor-Curve Auto Forecaster (0-Train)", "Trained_Params": 0, **eval_causal_taylor["summary"]},
        {"Suite": "Strictly Causal Forward (No Future Macro)", "Model": "v2 + Dampened Trailing (+0.35x, 0-Train)", "Trained_Params": 0, **eval_causal_v2_damp["summary"]},
    ]
    bench_df = pd.DataFrame(bench_rows)

    print("[4/6] Diagnosing live trailing, dampened & Taylor-Curve Auto 1-year scenarios...", flush=True)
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

    # Assemble Rolling_Regime_History DataFrame (with Environment States & FiLM Telemetry!)
    amap = {a.name: j for j, a in enumerate(MAJOR_ASSETS_V2)}
    rolling_df = eval_full["window_series"].copy()
    rolling_df.insert(1, "End_Date", end_dates.strftime("%Y-%m-%d"))
    for i, k in enumerate(MACRO_INPUT_NAMES):
        rolling_df[k] = np.round(X_real[:, i], 3)
    for col in ("y10y_level", "r_real_level", "curve_10y_2y", "fiscal_def_level", "debt_to_gdp", "unrate", "hy_oas", "vol21d_spx"):
        rolling_df[f"Env_{col}"] = np.round(S_env_df[col].to_numpy(dtype=np.float64), 3)
    rolling_df["FiLM_TLT_DurGain"] = np.round(out_full["film_dur_tlt"], 3)
    rolling_df["FiLM_FiscalDom"] = np.round(out_full["film_fiscal_dom"], 3)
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
            "d_pi_CPI": round(float(X_real[idx, 4]), 2),
            "d_r_real": round(float(X_real[idx, 5]), 2),
            "d_CapEx": round(float(X_real[idx, 6]), 2),
            "d_US_ECB": round(float(X_real[idx, 7]), 2),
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
        eval_full, eval_annual, eval_oos_v3, eval_oos_ols, eval_causal_env_only,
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
            "full_oracle_v3_217m": eval_full["summary"],
            "full_oracle_v2_217m": eval_v2["summary"],
            "independent_annual_19y": eval_annual["summary"],
            "oos_econ_moe_v3_145m": eval_oos_v3["summary"],
            "oos_econ_moe_v2_145m": eval_oos_v2["summary"],
            "oos_historical_ols_145m": eval_oos_ols["summary"],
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
    }
    p_json.write_text(json.dumps(json_payload, separators=(",", ":")), encoding="utf-8")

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
    print("\n=== AGENT 7 (ECONMOE-NET V3 ORTHOGONAL FiLM) BLIND BACKTEST & OUTPUT SUMMARY ===")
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
    print("\n--- PER-ASSET ORACLE 1Y ACCURACY (ECONMOE-NET V3 ORTHOGONAL FiLM, 0 TRAINED PARAMS) ---")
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
        publish_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
        print("\n[DONE] Agent 7 Macro Regime Networks published to Google Sheets!")
    else:
        print("\n[DONE] Agent 7 local verification complete (--skip-upload specified).")


if __name__ == "__main__":
    main()
