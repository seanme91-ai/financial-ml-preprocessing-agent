"""
Institutional Macro-Driven PCA Factor Regression & Cross-Asset Return Forecast Pipeline (Agent 6).

Consumes:
  - Agent 3 (`3. Data Exploration - PCA, FA, Clustering`, Sheet ID: EXPLORATION_SHEET_ID):
      * `PCA_Scores_TimeSeries` (daily standardized PC1 & PC2 scores, sign-anchored:
        PC1+ = Global Risk-On Equities; PC2+ = Rising US Rates / Duration Sell-Off)
      * `PCA_Overview_and_Loadings` (correlation loadings L1, L2 and per-asset scaling mu, sigma)
  - Agent 2 (`2. Preprocessed Data`, Sheet ID: DEST_SHEET_ID):
      * `Preprocessed_Data` & `Cross_Asset_Ratios` (all 14 US FRED macro series:
        BOPTEXP, BOPTIMP, BOPGSTB, MTSO133FMS, MTSR133FMS, MTSDS133FMS, GDP, GDPC1,
        CPIAUCSL, PPIACO, DFII10, REAINTRATREARAT10Y, M2SL, PNFI)
      * `ML_Ready_Dataset` (daily asset returns/yield diffs for OOS cross-asset evaluation)

Econometric Engine (Newey-West HAC Inference + Strictly Causal Expanding-Window OOS):
  1) Equation 1 (Global Risk-On / Liquidity Factor PC1):
       Delta PC1_t = alpha_1 + beta_11 * (g_M - g_Y)_t
                             + beta_12 * Delta((G - T) / GDP)_t
                             + beta_13 * Delta((X - M) / GDP)_t + eps_1t
  2) Equation 2 (US Rates / Inflation / Real-Rate Duration Factor PC2):
       Delta PC2_t = alpha_2 + beta_21 * Delta(pi_t)
                             + beta_22 * Delta(r_real_t)
                             + beta_23 * Delta(I_CapEx / GDP)_t + eps_2t
  3) Cross-Asset Return Reconstruction (Projection back through PCA Loadings Matrix L):
       Z_hat_{t+1} = L_1 * PC1_hat_{t+1} + L_2 * PC2_hat_{t+1}
       R_hat_{t+1} = sigma * Z_hat_{t+1}  (plus drift-adjusted total return & bps for yields)

Models Estimated & Reported:
  - Model 1A / 2A: Monthly Contemporaneous Structural OLS (Newey-West HAC)
  - Model 1B / 2B: Monthly Direct 1-Month-Ahead Predictive OLS (strictly causal t -> t+1)
  - Model 2C / 2D: Robustness Checks (Cleveland Fed REAINTRATREARAT10Y & PPIACO inflation)
  - Model 1Q / 2Q: Native Quarterly Structural OLS (aligning GDP, GDPC1, PNFI natively)
  - Strictly Causal Expanding-Window Walk-Forward OOS Backtest (60m warmup, zero lookahead)
  - 6 Single-Factor +1 sigma Macro Shocks + 4 Composite Macro Stress Scenarios across 40 assets

Outputs:
  - 7 formatted tabs + heatmap color scales + 8 native embedded charts published to:
    `MACRO_PCA_SHEET_ID` (default: 1VTuuBvqSJ_8Ao1fEvy1LOCaJTA-dArvBjb6OgL1a4d8)
  - Compact `data/macro_pca/macro_pca.json` feed for SeanAnalytics Android App (Tab 4).

Usage:
    py macro_pca_regression.py --skip-fetch --skip-upload        # Fast offline run using local CSVs
    py macro_pca_regression.py --skip-fetch --backend webapp     # Chained GitHub Actions run
    py macro_pca_regression.py --dest-id <SHEET_ID> --backend webapp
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
import tempfile
import time
import urllib.error
import urllib.request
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
DEFAULT_AGENT3_ID = (
    os.environ.get("EXPLORATION_SHEET_ID")
    or "1YRffUCadJShaM0-b6kMIu17pp1bPHNHe5R0k_8D1UBw"
).strip()
DEFAULT_DEST_ID = (
    os.environ.get("MACRO_PCA_SHEET_ID")
    or "1VTuuBvqSJ_8Ao1fEvy1LOCaJTA-dArvBjb6OgL1a4d8"
).strip()

SUBHEADER_TOKENS = {
    "Metric",
    "Model_ID",
    "Parameter",
    "Asset",
    "Scenario",
    "Tab_Name",
    "Month",
    "Date",
    "Rank",
    "Driver",
}

# =============================================================================
# 1. FORMATTING, I/O & GOOGLE SHEETS BACKEND UTILITIES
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


def fmt_sig(p_val: float) -> str:
    if not math.isfinite(p_val):
        return ""
    if p_val < 0.001:
        return "***"
    if p_val < 0.01:
        return "**"
    if p_val < 0.05:
        return "*"
    if p_val < 0.10:
        return "."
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


def save_clean_csv(df: pd.DataFrame, path: Path, decimals: int = 4) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    out = df.copy()
    for col in out.columns:
        if pd.api.types.is_float_dtype(out[col]):
            out[col] = out[col].map(lambda x: "" if pd.isna(x) or not math.isfinite(float(x)) else round(float(x), decimals))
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
        resp = (
            service.spreadsheets()
            .values()
            .get(spreadsheetId=source_id, range=f"'{tab_name}'")
            .execute()
        )
        save_rows_csv(resp.get("values", []), out_csv)
    else:
        run_cmd(["gsheets", "readonly", "export", source_id, str(out_csv), "--format", "csv", "--sheet", tab_name])


# =============================================================================
# 2. LOAD AGENT 3 PCA LOADINGS/SCORES & AGENT 2 MACRO/ASSET DATA
# =============================================================================


def parse_agent3_pca_overview(overview_csv: Path) -> pd.DataFrame:
    """
    Parse Agent 3's PCA_Overview_and_Loadings.csv cleanly to extract:
      - L1, L2 correlation loadings (Section 2 or Section 5)
      - Asset metadata (Asset, Slug, Asset_Class, Feature_Col, Unit_Type, Daily_Mean, Daily_Std)
    Works seamlessly both with upgraded Agent 3 (Section 5 present) and legacy Agent 3 (Section 2 fallback).
    """
    with overview_csv.open("r", encoding="utf-8", newline="") as f:
        rows = list(csv.reader(f))

    # Try Section 5 first (exact scaling parameters + L1/L2)
    sec5_idx = None
    sec2_idx = None
    for i, r in enumerate(rows):
        if not r:
            continue
        cell0 = str(r[0]).strip()
        if cell0.startswith("SECTION 5:"):
            sec5_idx = i
        elif cell0.startswith("SECTION 2:"):
            sec2_idx = i

    if sec5_idx is not None and sec5_idx + 2 < len(rows):
        hdr = [c.strip() for c in rows[sec5_idx + 1]]
        recs = []
        for r in rows[sec5_idx + 2 :]:
            if not r or not str(r[0]).strip() or str(r[0]).startswith("SECTION "):
                break
            rec = {hdr[j]: (r[j].strip() if j < len(r) else "") for j in range(len(hdr)) if hdr[j]}
            recs.append(rec)
        if recs:
            df = pd.DataFrame(recs)
            for c in ("Daily_Mean", "Daily_Std", "Ann_Vol_or_Std", "L1_Loading", "L2_Loading", "R2_PC1_PC2"):
                if c in df.columns:
                    df[c] = pd.to_numeric(df[c], errors="coerce")
            return df

    # Fallback: parse Section 2 correlation loadings
    if sec2_idx is None:
        raise RuntimeError(f"Could not find SECTION 2 or SECTION 5 in {overview_csv}")
    hdr = [c.strip() for c in rows[sec2_idx + 1]]
    recs = []
    for r in rows[sec2_idx + 2 :]:
        if not r or not str(r[0]).strip() or str(r[0]).startswith("SECTION "):
            break
        rec = {hdr[j]: (r[j].strip() if j < len(r) else "") for j in range(len(hdr)) if hdr[j]}
        slug = rec.get("Slug", "")
        acls = rec.get("Asset_Class", "")
        is_rate = any(k in acls for k in ("Yield", "Rate"))
        fcol = f"chg1d_{slug}" if is_rate else f"ret1d_{slug}"
        l1 = float(rec.get("PC1", 0.0))
        l2 = float(rec.get("PC2", 0.0))
        recs.append(
            {
                "Asset": rec.get("Asset", ""),
                "Slug": slug,
                "Feature_Col": fcol,
                "Asset_Class": acls,
                "Unit_Type": "Yield_Diff_PctPts" if is_rate else "Log_Return",
                "Daily_Mean": np.nan,
                "Daily_Std": np.nan,
                "Ann_Vol_or_Std": np.nan,
                "L1_Loading": l1,
                "L2_Loading": l2,
                "R2_PC1_PC2": l1 ** 2 + l2 ** 2,
            }
        )
    return pd.DataFrame(recs)


def load_inputs(
    proc_dir: Path,
    expl_dir: Path,
    agent2_id: str,
    agent3_id: str,
    skip_fetch: bool,
    backend: str,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    """Load Agent 2 & Agent 3 tables (fetching from Google Sheets unless --skip-fetch)."""
    if not skip_fetch:
        chosen = resolve_backend(backend)
        print(f"[1/6] Fetching Agent 2 & Agent 3 tabs via {chosen}...", flush=True)
        if agent2_id:
            for tab in ("Preprocessed_Data", "Cross_Asset_Ratios", "ML_Ready_Dataset"):
                fetch_sheet_tab_to_csv(agent2_id, tab, proc_dir / f"{tab}.csv", chosen)
        if agent3_id:
            for tab in ("PCA_Overview_and_Loadings", "PCA_Scores_TimeSeries"):
                fetch_sheet_tab_to_csv(agent3_id, tab, expl_dir / f"{tab}.csv", chosen)

    pre_path = proc_dir / "Preprocessed_Data.csv"
    rat_path = proc_dir / "Cross_Asset_Ratios.csv"
    ml_path = proc_dir / "ML_Ready_Dataset.csv"
    ov_path = expl_dir / "PCA_Overview_and_Loadings.csv"
    sc_path = expl_dir / "PCA_Scores_TimeSeries.csv"

    for p in (pre_path, rat_path, ml_path, ov_path, sc_path):
        if not p.exists():
            raise FileNotFoundError(f"Required input file missing: {p}")

    pre_df = pd.read_csv(pre_path, parse_dates=["Date"]).set_index("Date").sort_index()
    rat_df = pd.read_csv(rat_path, parse_dates=["Date"]).set_index("Date").sort_index()
    ml_df = pd.read_csv(ml_path, parse_dates=["Date"]).set_index("Date").sort_index()
    sc_df = pd.read_csv(sc_path, parse_dates=["Date"]).set_index("Date").sort_index()
    load_df = parse_agent3_pca_overview(ov_path)

    # Backfill Daily_Mean / Daily_Std from ML_Ready_Dataset on Agent 3's exact date range if missing
    if load_df["Daily_Std"].isna().any():
        aligned_ml = ml_df.reindex(sc_df.index)
        for idx, row in load_df.iterrows():
            fcol = row["Feature_Col"]
            if fcol in aligned_ml.columns:
                s = pd.to_numeric(aligned_ml[fcol], errors="coerce").dropna()
                if len(s) > 10:
                    load_df.at[idx, "Daily_Mean"] = float(s.mean())
                    load_df.at[idx, "Daily_Std"] = float(s.std(ddof=1))
                    load_df.at[idx, "Ann_Vol_or_Std"] = float(s.std(ddof=1) * math.sqrt(252.0))

    # Ensure PNFI (US CapEx) is available even if running against older pre_df
    if "US Nonres CapEx (PNFI, B USD)" not in pre_df.columns:
        k_cache = BASE_DIR / "data" / "kondratiev" / "fred_macro_cache.csv"
        if k_cache.exists():
            kc = pd.read_csv(k_cache, parse_dates=["Date"]).set_index("Date").sort_index()
            if "PNFI" in kc.columns:
                pnfi_aligned = kc["PNFI"].reindex(pre_df.index, method="ffill")
                pre_df["US Nonres CapEx (PNFI, B USD)"] = pnfi_aligned
                if "US Nominal GDP (GDP, B USD)" in pre_df.columns:
                    rat_df["US_CapEx_Pct_GDP"] = (pnfi_aligned / pre_df["US Nominal GDP (GDP, B USD)"]) * 100.0

    return pre_df, rat_df, ml_df, sc_df, load_df


# =============================================================================
# 3. MACRO-PCA PANEL CONSTRUCTION (MONTHLY & QUARTERLY)
# =============================================================================


def build_macro_pca_panels(
    pre_df: pd.DataFrame,
    rat_df: pd.DataFrame,
    ml_df: pd.DataFrame,
    sc_df: pd.DataFrame,
    load_df: pd.DataFrame,
) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    """
    Build clean Month-End (ME) and Quarter-End (QE) econometric panels aligning:
      - Delta PC1_t, Delta PC2_t (exact period sum of daily standardized PC scores)
      - Eq 1 Regressors: (g_M - g_Y)_t, Delta((G-T)/GDP)_t, Delta((X-M)/GDP)_t
      - Eq 2 Regressors: Delta(pi_t), Delta(r_real_t), Delta(I_CapEx/GDP)_t
      - Monthly realized asset returns for all 40 PCA assets (exact sum of daily log-returns / yield diffs)
    """
    # Daily PC scores -> monthly sum (= monthly change in cumulative PC level)
    m_pc = sc_df[["PC1", "PC2"]].resample("ME").sum()
    m_days = sc_df["PC1"].resample("ME").count().rename("Trading_Days")
    m_pc = m_pc.join(m_days)
    m_pc = m_pc[m_pc["Trading_Days"] >= 10].rename(columns={"PC1": "dPC1", "PC2": "dPC2"})

    # Monthly macro levels (last observed value in each month, strictly causal)
    m_pre = pre_df.resample("ME").last()
    m_rat = rat_df.resample("ME").last()

    m_mac = pd.DataFrame(index=m_pre.index)
    m_mac["BOPTEXP"] = m_pre["US Exports (BOPTEXP, M USD)"]
    m_mac["BOPTIMP"] = m_pre["US Imports (BOPTIMP, M USD)"]
    m_mac["BOPGSTB"] = m_pre["US Trade Balance (BOPGSTB, M USD)"]
    m_mac["MTSO133FMS"] = m_pre["US Fed Outlays (MTSO133FMS, M USD)"]
    m_mac["MTSR133FMS"] = m_pre["US Fed Receipts (MTSR133FMS, M USD)"]
    m_mac["MTSDS133FMS"] = m_pre["US Fed Surplus/Deficit (MTSDS133FMS, M USD)"]
    m_mac["GDP"] = m_pre["US Nominal GDP (GDP, B USD)"]
    m_mac["GDPC1"] = m_pre["US Real GDP (GDPC1, B 2017 USD)"]
    m_mac["CPIAUCSL"] = m_pre["US CPI (CPIAUCSL, Index)"]
    m_mac["PPIACO"] = m_pre["US PPI All Comm (PPIACO, Index)"]
    m_mac["DFII10"] = m_pre["US 10Y TIPS Real Yield (DFII10, pct)"]
    m_mac["REAINTRATREARAT10Y"] = m_pre["US 10Y Real Rate (REAINTRATREARAT10Y, pct)"]
    m_mac["M2SL"] = m_pre["US M2 Money Stock (M2SL, B USD)"]
    m_mac["PNFI"] = m_pre["US Nonres CapEx (PNFI, B USD)"]

    # Core derived macro variables (pct / pct pts)
    m_mac["g_M"] = np.log(m_mac["M2SL"] / m_mac["M2SL"].shift(12)) * 100.0
    m_mac["g_Y"] = np.log(m_mac["GDPC1"] / m_mac["GDPC1"].shift(12)) * 100.0
    m_mac["gM_minus_gY"] = m_mac["g_M"] - m_mac["g_Y"]

    # TTM Fiscal Deficit (G - T) / GDP (%): strictly causal 12-month sum of NSA outlays - receipts
    if "US_Fiscal_Deficit_TTM_Pct_GDP" in m_rat.columns:
        m_mac["Fiscal_Def_GDP"] = m_rat["US_Fiscal_Deficit_TTM_Pct_GDP"]
    else:
        def_ttm_b = (m_mac["MTSO133FMS"] - m_mac["MTSR133FMS"]).rolling(12).sum() / 1000.0
        m_mac["Fiscal_Def_GDP"] = (def_ttm_b / m_mac["GDP"]) * 100.0
    m_mac["d_Fiscal_GDP"] = m_mac["Fiscal_Def_GDP"].diff(1)

    # Annualized Trade Balance (X - M) / GDP (%)
    if "US_Trade_Balance_Pct_GDP" in m_rat.columns:
        m_mac["Trade_Bal_GDP"] = m_rat["US_Trade_Balance_Pct_GDP"]
    else:
        m_mac["Trade_Bal_GDP"] = ((m_mac["BOPGSTB"] * 12.0) / 1000.0) / m_mac["GDP"] * 100.0
    m_mac["d_Trade_GDP"] = m_mac["Trade_Bal_GDP"].diff(1)

    # Inflation (CPI YoY & PPI YoY)
    m_mac["pi_CPI"] = np.log(m_mac["CPIAUCSL"] / m_mac["CPIAUCSL"].shift(12)) * 100.0
    m_mac["pi_PPI"] = np.log(m_mac["PPIACO"] / m_mac["PPIACO"].shift(12)) * 100.0
    m_mac["d_pi_CPI"] = m_mac["pi_CPI"].diff(1)
    m_mac["d_pi_PPI"] = m_mac["pi_PPI"].diff(1)

    # Real Interest Rates (10Y TIPS DFII10 primary + Cleveland Fed model robustness)
    m_mac["d_r_real"] = m_mac["DFII10"].diff(1)
    m_mac["d_r_real_clev"] = m_mac["REAINTRATREARAT10Y"].diff(1)

    # CapEx / GDP (%)
    if "US_CapEx_Pct_GDP" in m_rat.columns:
        m_mac["CapEx_GDP"] = m_rat["US_CapEx_Pct_GDP"]
    else:
        m_mac["CapEx_GDP"] = (m_mac["PNFI"] / m_mac["GDP"]) * 100.0
    m_mac["d_CapEx_GDP"] = m_mac["CapEx_GDP"].diff(1)

    monthly_panel = m_pc.join(m_mac, how="inner").dropna(
        subset=["dPC1", "dPC2", "gM_minus_gY", "d_Fiscal_GDP", "d_Trade_GDP", "d_pi_CPI", "d_r_real", "d_CapEx_GDP"]
    )

    # Monthly realized returns for all 40 PCA assets (exact sum of daily log-returns / yield diffs)
    asset_cols = [c for c in load_df["Feature_Col"].tolist() if c in ml_df.columns]
    m_asset_ret = ml_df[asset_cols].reindex(sc_df.index).resample("ME").sum()
    m_asset_ret = m_asset_ret.reindex(monthly_panel.index)

    # Quarterly panel (native frequency of GDP, GDPC1, PNFI)
    q_pc = sc_df[["PC1", "PC2"]].resample("QE").sum()
    q_days = sc_df["PC1"].resample("QE").count().rename("Trading_Days")
    q_pc = q_pc.join(q_days)
    q_pc = q_pc[q_pc["Trading_Days"] >= 30].rename(columns={"PC1": "dPC1", "PC2": "dPC2"})

    q_pre = pre_df.resample("QE").last()
    q_rat = rat_df.resample("QE").last()
    q_mac = pd.DataFrame(index=q_pre.index)
    q_mac["g_M"] = np.log(q_pre["US M2 Money Stock (M2SL, B USD)"] / q_pre["US M2 Money Stock (M2SL, B USD)"].shift(4)) * 100.0
    q_mac["g_Y"] = np.log(q_pre["US Real GDP (GDPC1, B 2017 USD)"] / q_pre["US Real GDP (GDPC1, B 2017 USD)"].shift(4)) * 100.0
    q_mac["gM_minus_gY"] = q_mac["g_M"] - q_mac["g_Y"]
    q_mac["Fiscal_Def_GDP"] = q_rat["US_Fiscal_Deficit_TTM_Pct_GDP"]
    q_mac["d_Fiscal_GDP"] = q_mac["Fiscal_Def_GDP"].diff(1)
    q_mac["Trade_Bal_GDP"] = q_rat["US_Trade_Balance_Pct_GDP"]
    q_mac["d_Trade_GDP"] = q_mac["Trade_Bal_GDP"].diff(1)
    q_mac["pi_CPI"] = np.log(q_pre["US CPI (CPIAUCSL, Index)"] / q_pre["US CPI (CPIAUCSL, Index)"].shift(4)) * 100.0
    q_mac["d_pi_CPI"] = q_mac["pi_CPI"].diff(1)
    q_mac["d_r_real"] = q_pre["US 10Y TIPS Real Yield (DFII10, pct)"].diff(1)
    q_mac["CapEx_GDP"] = q_rat["US_CapEx_Pct_GDP"]
    q_mac["d_CapEx_GDP"] = q_mac["CapEx_GDP"].diff(1)

    quarterly_panel = q_pc.join(q_mac, how="inner").dropna(
        subset=["dPC1", "dPC2", "gM_minus_gY", "d_Fiscal_GDP", "d_Trade_GDP", "d_pi_CPI", "d_r_real", "d_CapEx_GDP"]
    )

    return monthly_panel, quarterly_panel, m_asset_ret


# =============================================================================
# 4. ECONOMETRIC ENGINE: OLS + NEWEY-WEST HAC + VIF + AR(1) PROJECTION
# =============================================================================


def fit_ols_hac(
    y: np.ndarray,
    X: np.ndarray,
    x_names: list[str],
    model_id: str,
    equation_label: str,
    hac_lags: int | None = None,
) -> dict[str, Any]:
    """
    Fit OLS with both classical and Newey-West (1987/1994) Bartlett-kernel HAC covariance,
    standardized betas, VIF multicollinearity diagnostics, F-test, Durbin-Watson, and Jarque-Bera.
    """
    y = np.asarray(y, dtype=np.float64)
    X = np.asarray(X, dtype=np.float64)
    n, p = X.shape
    X1 = np.column_stack([np.ones(n, dtype=np.float64), X])
    k = p + 1

    XtX_inv = np.linalg.pinv(X1.T @ X1)
    beta = XtX_inv @ (X1.T @ y)
    yhat = X1 @ beta
    resid = y - yhat

    rss = float(resid @ resid)
    tss = float(np.sum((y - np.mean(y)) ** 2))
    r2 = 1.0 - rss / tss if tss > 1e-12 else 0.0
    adj_r2 = 1.0 - (1.0 - r2) * (n - 1) / max(1, n - k)
    df_resid = max(1, n - k)
    s2 = rss / df_resid

    # Classical OLS covariance
    cov_ols = s2 * XtX_inv
    se_ols = np.sqrt(np.clip(np.diag(cov_ols), 1e-18, None))
    t_ols = beta / se_ols
    p_ols = 2.0 * stats.t.sf(np.abs(t_ols), df=df_resid)

    # Newey-West HAC covariance (Bartlett weights)
    L = hac_lags if hac_lags is not None else max(1, int(math.floor(4.0 * ((n / 100.0) ** (2.0 / 9.0)))))
    Xe = X1 * resid[:, None]
    S = Xe.T @ Xe
    for lag in range(1, min(L + 1, n - 1)):
        w = 1.0 - lag / (L + 1.0)
        Gamma_l = Xe[lag:].T @ Xe[:-lag]
        S = S + w * (Gamma_l + Gamma_l.T)
    # Finite-sample adjustment n / (n - k)
    cov_hac = (n / df_resid) * (XtX_inv @ S @ XtX_inv)
    se_hac = np.sqrt(np.clip(np.diag(cov_hac), 1e-18, None))
    t_hac = beta / se_hac
    p_hac = 2.0 * stats.t.sf(np.abs(t_hac), df=df_resid)

    # Standardized betas (slope * std(X_j) / std(y))
    y_std = float(np.std(y, ddof=1))
    x_stds = np.std(X, axis=0, ddof=1)
    std_betas = [0.0] + [
        float(beta[j + 1] * x_stds[j] / y_std) if y_std > 1e-12 else 0.0
        for j in range(p)
    ]

    # VIF for each regressor
    vifs = [np.nan]
    for j in range(p):
        if p == 1:
            vifs.append(1.0)
        else:
            other = np.delete(X, j, axis=1)
            O1 = np.column_stack([np.ones(n), other])
            b_o, _, _, _ = np.linalg.lstsq(O1, X[:, j], rcond=None)
            e_o = X[:, j] - O1 @ b_o
            tss_j = float(np.sum((X[:, j] - np.mean(X[:, j])) ** 2))
            r2_j = 1.0 - float(e_o @ e_o) / tss_j if tss_j > 1e-12 else 0.0
            vifs.append(1.0 / max(1e-6, 1.0 - r2_j))

    # F-statistic (overall joint significance)
    f_stat = ((r2 / max(1, p)) / ((1.0 - r2) / df_resid)) if (1.0 - r2) > 1e-12 else 0.0
    f_pval = float(stats.f.sf(f_stat, p, df_resid)) if f_stat > 0 else 1.0

    # Durbin-Watson autocorrelation test
    dw = float(np.sum(np.diff(resid) ** 2) / max(1e-12, rss))

    # Jarque-Bera residual normality test
    jb_stat, jb_pval = stats.jarque_bera(resid)

    # Hit rate (directional accuracy in-sample)
    hit_rate = float(np.mean(np.sign(y) == np.sign(yhat)) * 100.0)

    params = []
    param_names = ["Intercept (alpha)"] + x_names
    for j in range(k):
        params.append(
            {
                "name": param_names[j],
                "beta": float(beta[j]),
                "se_ols": float(se_ols[j]),
                "t_ols": float(t_ols[j]),
                "p_ols": float(p_ols[j]),
                "se_hac": float(se_hac[j]),
                "t_hac": float(t_hac[j]),
                "p_hac": float(p_hac[j]),
                "sig": fmt_sig(float(p_hac[j])),
                "std_beta": float(std_betas[j]),
                "vif": float(vifs[j]) if math.isfinite(vifs[j]) else np.nan,
            }
        )

    return {
        "model_id": model_id,
        "equation": equation_label,
        "n": n,
        "p": p,
        "hac_lags": L,
        "beta": beta,
        "yhat": yhat,
        "resid": resid,
        "r2": float(r2),
        "adj_r2": float(adj_r2),
        "rmse": float(math.sqrt(rss / n)),
        "f_stat": float(f_stat),
        "f_pval": float(f_pval),
        "dw": float(dw),
        "jb_stat": float(jb_stat),
        "jb_pval": float(jb_pval),
        "hit_rate_pct": hit_rate,
        "params": params,
        "x_names": x_names,
        "x_means": np.mean(X, axis=0),
        "x_stds": x_stds,
    }


def ar1_one_step_forecast(series: np.ndarray) -> tuple[float, float, float]:
    """Fit causal AR(1) x_{t+1} = c + phi * x_t and return (forecast, phi, long_run_mean)."""
    s = np.asarray(series, dtype=np.float64)
    s = s[np.isfinite(s)]
    if len(s) < 12:
        m = float(np.mean(s)) if len(s) else 0.0
        return m, 0.0, m
    y = s[1:]
    X1 = np.column_stack([np.ones(len(y)), s[:-1]])
    b, _, _, _ = np.linalg.lstsq(X1, y, rcond=None)
    phi = float(np.clip(b[1], -0.95, 0.95))
    c = float(b[0])
    lr_mean = float(np.mean(s))
    fcast = c + phi * float(s[-1])
    return float(fcast), phi, lr_mean


def run_expanding_oos_walkforward(
    panel: pd.DataFrame,
    m_asset_ret: pd.DataFrame,
    load_df: pd.DataFrame,
    eq1_cols: list[str],
    eq2_cols: list[str],
    min_train: int = 60,
) -> dict[str, Any]:
    """
    Strictly causal expanding-window out-of-sample (OOS) walk-forward validation.
    At each month t >= min_train, estimates Predictive Models (X_{s} -> dPC_{s+1}) using ONLY
    s in [0 .. t-1] (so target dPC_{s+1} is strictly <= t!), forecasts dPC_{t+1}, projects
    through L1 & L2 to predict all 40 asset returns R_hat_{t+1}, and evaluates against realized
    R_{t+1} (zero lookahead).
    """
    n = len(panel)
    X1_all = panel[eq1_cols].to_numpy(dtype=np.float64)
    X2_all = panel[eq2_cols].to_numpy(dtype=np.float64)
    y1_all = panel["dPC1"].to_numpy(dtype=np.float64)
    y2_all = panel["dPC2"].to_numpy(dtype=np.float64)
    dates = panel.index

    asset_cols = [c for c in load_df["Feature_Col"].tolist() if c in m_asset_ret.columns]
    sub_load = load_df[load_df["Feature_Col"].isin(asset_cols)].reset_index(drop=True)
    L1 = sub_load["L1_Loading"].to_numpy(dtype=np.float64)
    L2 = sub_load["L2_Loading"].to_numpy(dtype=np.float64)
    sig = sub_load["Daily_Std"].to_numpy(dtype=np.float64)
    is_price = (sub_load["Unit_Type"] == "Log_Return").to_numpy()
    R_real_mat = m_asset_ret[asset_cols].to_numpy(dtype=np.float64)

    oos_pc1_hat = np.full(n, np.nan)
    oos_pc2_hat = np.full(n, np.nan)
    oos_R_hat = np.full((n, len(asset_cols)), np.nan)

    oos_rows: list[dict[str, Any]] = []
    cum_ls = 1.0
    cum_ew = 1.0
    cum_lo = 1.0

    for t in range(min_train, n - 1):
        # Strictly causal training pairs: features [0..t-1] -> targets [1..t]
        A1 = np.column_stack([np.ones(t), X1_all[:t]])
        b1, _, _, _ = np.linalg.lstsq(A1, y1_all[1 : t + 1], rcond=None)
        pc1_next_hat = float(np.r_[1.0, X1_all[t]] @ b1)

        A2 = np.column_stack([np.ones(t), X2_all[:t]])
        b2, _, _, _ = np.linalg.lstsq(A2, y2_all[1 : t + 1], rcond=None)
        pc2_next_hat = float(np.r_[1.0, X2_all[t]] @ b2)

        # Clip extreme OOS forecasts at +/- 3x trailing training std for numerical stability
        s1 = max(1.0, float(np.std(y1_all[1 : t + 1], ddof=1)))
        s2 = max(1.0, float(np.std(y2_all[1 : t + 1], ddof=1)))
        pc1_next_hat = float(np.clip(pc1_next_hat, -3.0 * s1, 3.0 * s1))
        pc2_next_hat = float(np.clip(pc2_next_hat, -3.0 * s2, 3.0 * s2))

        oos_pc1_hat[t + 1] = pc1_next_hat
        oos_pc2_hat[t + 1] = pc2_next_hat

        # Reconstruct standardized & unstandardized asset return predictions for t+1
        z_hat = L1 * pc1_next_hat + L2 * pc2_next_hat
        r_hat = sig * z_hat
        oos_R_hat[t + 1] = r_hat

        # Evaluate cross-sectional Long-Short & Top-Quartile Long-Only on tradable price/FX assets
        real_next = R_real_mat[t + 1]
        valid_p = is_price & np.isfinite(real_next) & np.isfinite(z_hat)
        p_scores = z_hat[valid_p]
        p_rets = np.expm1(real_next[valid_p])  # simple monthly return from log-return

        q_n = max(4, int(len(p_scores) // 4))
        order = np.argsort(p_scores)
        bot_ret = float(np.mean(p_rets[order[:q_n]]))
        top_ret = float(np.mean(p_rets[order[-q_n:]]))
        ew_ret = float(np.mean(p_rets))
        ls_ret = 0.5 * (top_ret - bot_ret)

        cum_ls *= 1.0 + ls_ret
        cum_lo *= 1.0 + top_ret
        cum_ew *= 1.0 + ew_ret

        # Cross-sectional rank IC (Spearman) on price assets
        ic_val = float(stats.spearmanr(p_scores, p_rets).statistic) if len(p_scores) > 4 else np.nan
        if not math.isfinite(ic_val):
            ic_val = 0.0

        oos_rows.append(
            {
                "Month": dates[t + 1].strftime("%Y-%m"),
                "Date": dates[t + 1].strftime("%Y-%m-%d"),
                "Actual_dPC1": float(y1_all[t + 1]),
                "OOS_Pred_dPC1": pc1_next_hat,
                "PC1_Hit": int(np.sign(y1_all[t + 1]) == np.sign(pc1_next_hat)),
                "Actual_dPC2": float(y2_all[t + 1]),
                "OOS_Pred_dPC2": pc2_next_hat,
                "PC2_Hit": int(np.sign(y2_all[t + 1]) == np.sign(pc2_next_hat)),
                "CrossSec_Rank_IC": ic_val,
                "TopQ_Long_Ret_Pct": 100.0 * top_ret,
                "BotQ_Short_Ret_Pct": 100.0 * bot_ret,
                "LongShort_Ret_Pct": 100.0 * ls_ret,
                "EqualWeight_Ret_Pct": 100.0 * ew_ret,
                "Cum_LongShort_Idx": 100.0 * cum_ls,
                "Cum_TopQ_Long_Idx": 100.0 * cum_lo,
                "Cum_EqualWeight_Idx": 100.0 * cum_ew,
            }
        )

    oos_df = pd.DataFrame(oos_rows)

    # Per-asset OOS hit rate & IC + full-sample realized PC1+PC2 reconstruction R2
    per_asset_stats: dict[str, dict[str, float]] = {}
    valid_mask = np.isfinite(oos_pc1_hat)
    for j, fcol in enumerate(asset_cols):
        y_act = R_real_mat[valid_mask, j]
        y_prd = oos_R_hat[valid_mask, j]
        ok = np.isfinite(y_act) & np.isfinite(y_prd)
        if np.sum(ok) >= 12:
            hit = float(np.mean(np.sign(y_act[ok]) == np.sign(y_prd[ok])) * 100.0)
            corr = float(np.corrcoef(y_act[ok], y_prd[ok])[0, 1]) if np.std(y_prd[ok]) > 1e-12 else 0.0
        else:
            hit, corr = np.nan, np.nan
        # Realized monthly return variance explained by realized PC1 + PC2
        r_full = R_real_mat[:, j]
        r_pc12 = sig[j] * (L1[j] * y1_all + L2[j] * y2_all)
        ok_f = np.isfinite(r_full) & np.isfinite(r_pc12)
        if np.sum(ok_f) > 12 and np.std(r_full[ok_f]) > 1e-12:
            r_corr = float(np.corrcoef(r_full[ok_f], r_pc12[ok_f])[0, 1])
            recon_r2 = r_corr ** 2
        else:
            recon_r2 = np.nan
        per_asset_stats[fcol] = {
            "oos_hit_pct": hit,
            "oos_ic": corr,
            "monthly_pc12_r2": recon_r2,
        }

    # Summary backtest stats
    def perf_stats(ret_pct: pd.Series) -> dict[str, float]:
        r = ret_pct.to_numpy(dtype=np.float64) / 100.0
        if len(r) < 6:
            return {"ann_ret": 0.0, "ann_vol": 0.0, "sharpe": 0.0, "max_dd": 0.0, "win_rate": 0.0}
        eq = np.cumprod(1.0 + r)
        n_yr = len(r) / 12.0
        ann_ret = (eq[-1] ** (1.0 / n_yr) - 1.0) * 100.0 if eq[-1] > 0 else -100.0
        ann_vol = float(np.std(r, ddof=1) * math.sqrt(12.0) * 100.0)
        sharpe = float((np.mean(r) / max(1e-9, np.std(r, ddof=1))) * math.sqrt(12.0))
        peak = np.maximum.accumulate(np.r_[1.0, eq])
        dd = (np.r_[1.0, eq] / peak - 1.0) * 100.0
        return {
            "ann_ret": float(ann_ret),
            "ann_vol": ann_vol,
            "sharpe": sharpe,
            "max_dd": float(np.min(dd)),
            "win_rate": float(np.mean(r > 0) * 100.0),
        }

    summary = {
        "n_oos_months": len(oos_df),
        "oos_start": oos_df["Month"].iloc[0] if len(oos_df) else "",
        "oos_end": oos_df["Month"].iloc[-1] if len(oos_df) else "",
        "pc1_oos_hit_pct": float(oos_df["PC1_Hit"].mean() * 100.0) if len(oos_df) else 0.0,
        "pc2_oos_hit_pct": float(oos_df["PC2_Hit"].mean() * 100.0) if len(oos_df) else 0.0,
        "pc1_oos_corr": float(np.corrcoef(oos_df["Actual_dPC1"], oos_df["OOS_Pred_dPC1"])[0, 1]) if len(oos_df) > 5 else 0.0,
        "pc2_oos_corr": float(np.corrcoef(oos_df["Actual_dPC2"], oos_df["OOS_Pred_dPC2"])[0, 1]) if len(oos_df) > 5 else 0.0,
        "mean_rank_ic": float(oos_df["CrossSec_Rank_IC"].mean()) if len(oos_df) else 0.0,
        "ls_stats": perf_stats(oos_df["LongShort_Ret_Pct"]) if len(oos_df) else {},
        "lo_stats": perf_stats(oos_df["TopQ_Long_Ret_Pct"]) if len(oos_df) else {},
        "ew_stats": perf_stats(oos_df["EqualWeight_Ret_Pct"]) if len(oos_df) else {},
    }

    return {
        "oos_df": oos_df,
        "oos_pc1_hat": oos_pc1_hat,
        "oos_pc2_hat": oos_pc2_hat,
        "per_asset_stats": per_asset_stats,
        "summary": summary,
    }


# =============================================================================
# 5. STEP 3: CROSS-ASSET FORECAST RECONSTRUCTION & MACRO STRESS SCENARIOS
# =============================================================================


def reconstruct_asset_returns(
    load_df: pd.DataFrame,
    pc1_hat: float,
    pc2_hat: float,
    per_asset_stats: dict[str, dict[str, float]] | None = None,
    include_drift: bool = True,
    trading_days: float = 21.0,
) -> pd.DataFrame:
    """
    Project predicted factor moves (PC1_hat, PC2_hat) back through PCA loadings L1, L2:
      Z_hat = L1 * PC1_hat + L2 * PC2_hat
      Macro_Move = sigma * Z_hat  (% return for prices/FX; bps change for yields)
    """
    rows: list[dict[str, Any]] = []
    for _, r in load_df.iterrows():
        fcol = str(r["Feature_Col"])
        asset = str(r["Asset"])
        slug = str(r["Slug"])
        acls = str(r["Asset_Class"])
        utype = str(r["Unit_Type"])
        l1 = float(r["L1_Loading"])
        l2 = float(r["L2_Loading"])
        mu = float(r["Daily_Mean"]) if pd.notna(r["Daily_Mean"]) else 0.0
        sig = float(r["Daily_Std"]) if pd.notna(r["Daily_Std"]) else 0.01

        z_pc1 = l1 * pc1_hat
        z_pc2 = l2 * pc2_hat
        z_tot = z_pc1 + z_pc2

        if utype == "Yield_Diff_PctPts":
            # 1 pct pt = 100 bps
            macro_move = sig * z_tot * 100.0
            total_move = (trading_days * mu + sig * z_tot) * 100.0 if include_drift else macro_move
            pc1_move = sig * z_pc1 * 100.0
            pc2_move = sig * z_pc2 * 100.0
            unit_lbl = "bps"
            if macro_move >= 6.0:
                stance = "Yields Up (Bear Bonds)"
            elif macro_move <= -6.0:
                stance = "Yields Down (Bull Bonds)"
            else:
                stance = "Neutral"
        else:
            # Exact log-return -> simple % return
            macro_move = (math.exp(sig * z_tot) - 1.0) * 100.0
            total_move = (math.exp(trading_days * mu + sig * z_tot) - 1.0) * 100.0 if include_drift else macro_move
            pc1_move = (math.exp(sig * z_pc1) - 1.0) * 100.0
            pc2_move = (math.exp(sig * z_pc2) - 1.0) * 100.0
            unit_lbl = "%"
            if z_tot >= 0.35:
                stance = "Overweight / Bullish"
            elif z_tot <= -0.35:
                stance = "Underweight / Bearish"
            else:
                stance = "Neutral"

        st = (per_asset_stats or {}).get(fcol, {})
        rows.append(
            {
                "Asset": asset,
                "Slug": slug,
                "Feature_Col": fcol,
                "Asset_Class": acls,
                "Unit": unit_lbl,
                "L1_Loading": l1,
                "L2_Loading": l2,
                "Daily_Std": sig,
                "PC1_Contrib_Z": z_pc1,
                "PC2_Contrib_Z": z_pc2,
                "Total_Signal_Z": z_tot,
                "PC1_Macro_Move": pc1_move,
                "PC2_Macro_Move": pc2_move,
                "Expected_Macro_Move": macro_move,
                "Expected_Total_Move": total_move,
                "Monthly_PC12_R2": st.get("monthly_pc12_r2", np.nan),
                "OOS_Hit_Rate_Pct": st.get("oos_hit_pct", np.nan),
                "OOS_IC": st.get("oos_ic", np.nan),
                "Tactical_Stance": stance,
            }
        )

    df = pd.DataFrame(rows)
    return df.sort_values("Total_Signal_Z", ascending=False).reset_index(drop=True)


def build_scenario_stress_matrix(
    load_df: pd.DataFrame,
    m1_struct: dict[str, Any],
    m2_struct: dict[str, Any],
) -> tuple[pd.DataFrame, dict[str, dict[str, Any]]]:
    """
    Compute 40-asset return/yield responses to:
      - 6 single-factor +1 sigma macro shocks using Structural Models 1A & 2A
      - 4 composite macro regimes (Liquidity Reflation, Stagflation Shock,
        Real-Rate Tightening, Disinflation Goldilocks)
    """
    b1 = m1_struct["beta"]
    s1 = m1_struct["x_stds"]
    b2 = m2_struct["beta"]
    s2 = m2_struct["x_stds"]

    # Unit +1 sigma shock impact on dPC1 and dPC2 (holding intercept = 0 for pure shock delta)
    shocks: list[tuple[str, str, float, float]] = [
        ("Shock_Liq_1s", "+1s Excess Liq (gM-gY)", float(b1[1] * s1[0]), 0.0),
        ("Shock_Fiscal_1s", "+1s Fiscal Deficit Impulse", float(b1[2] * s1[1]), 0.0),
        ("Shock_Trade_1s", "+1s Trade Balance Impulse", float(b1[3] * s1[2]), 0.0),
        ("Shock_Infl_1s", "+1s CPI Inflation Shock", 0.0, float(b2[1] * s2[0])),
        ("Shock_RealRate_1s", "+1s 10Y Real Rate Shock", 0.0, float(b2[2] * s2[1])),
        ("Shock_CapEx_1s", "+1s CapEx/GDP Boom", 0.0, float(b2[3] * s2[2])),
    ]

    # 4 Composite Macro Regimes (calibrated in sigma units of the 6 macro drivers)
    # (key, label, [gM-gY, d_fiscal, d_trade], [d_pi, d_r_real, d_capex])
    regimes_spec = [
        (
            "Regime_Liquidity_Reflation",
            "Liquidity Reflation (+1.5s Liq, +1s Fiscal, -0.5s RealRate)",
            [1.5, 1.0, 0.0],
            [0.5, -0.5, 0.5],
        ),
        (
            "Regime_Stagflation_Shock",
            "Stagflation Shock (-1s Liq, +1.5s CPI, +1s RealRate, -1s CapEx)",
            [-1.0, 0.5, -0.5],
            [1.5, 1.0, -1.0],
        ),
        (
            "Regime_RealRate_Tightening",
            "Real-Rate Tightening (-1.5s Liq, -0.5s Fiscal, +1.5s RealRate)",
            [-1.5, -0.5, 0.0],
            [-0.5, 1.5, -0.5],
        ),
        (
            "Regime_Disinflation_Goldilocks",
            "Disinflation Goldilocks (+1s Liq, -1s CPI, -1s RealRate, +1s CapEx)",
            [1.0, 0.0, 0.5],
            [-1.0, -1.0, 1.0],
        ),
    ]

    regime_defs: list[tuple[str, str, float, float]] = []
    for key, desc, z1_vec, z2_vec in regimes_spec:
        dpc1_r = float(b1[1] * z1_vec[0] * s1[0] + b1[2] * z1_vec[1] * s1[1] + b1[3] * z1_vec[2] * s1[2])
        dpc2_r = float(b2[1] * z2_vec[0] * s2[0] + b2[2] * z2_vec[1] * s2[1] + b2[3] * z2_vec[2] * s2[2])
        regime_defs.append((key, desc, dpc1_r, dpc2_r))

    all_scenarios = shocks + regime_defs
    scen_meta: dict[str, dict[str, Any]] = {}
    base_cols = load_df[["Asset", "Slug", "Asset_Class", "Unit_Type", "L1_Loading", "L2_Loading", "Daily_Std"]].copy()
    base_cols["Unit"] = np.where(base_cols["Unit_Type"] == "Yield_Diff_PctPts", "bps", "%")

    out = base_cols[["Asset", "Slug", "Asset_Class", "Unit", "L1_Loading", "L2_Loading"]].copy()
    for key, desc, dpc1_s, dpc2_s in all_scenarios:
        rec = reconstruct_asset_returns(load_df, dpc1_s, dpc2_s, include_drift=False)
        move_map = dict(zip(rec["Slug"], rec["Expected_Macro_Move"]))
        out[key] = out["Slug"].map(move_map)
        scen_meta[key] = {"label": desc, "dPC1": dpc1_s, "dPC2": dpc2_s}

    return out, scen_meta


# =============================================================================
# 6. SHEET BUILDERS (7 TABS + VISUAL DASHBOARD + COLOR SCALES + CHARTS)
# =============================================================================


def build_executive_summary(
    agent2_id: str,
    agent3_id: str,
    dest_id: str,
    monthly_panel: pd.DataFrame,
    quarterly_panel: pd.DataFrame,
    models: dict[str, dict[str, Any]],
    forecast_meta: dict[str, Any],
    forecasts_df: pd.DataFrame,
    oos_res: dict[str, Any],
) -> list[list[Any]]:
    rows: list[list[Any]] = []
    m1a = models["M1A_Monthly_Struct"]
    m2a = models["M2A_Monthly_Struct"]
    m1b = models["M1B_Monthly_Pred"]
    m2b = models["M2B_Monthly_Pred"]
    m1q = models["M1Q_Quarterly_Struct"]
    m2q = models["M2Q_Quarterly_Struct"]
    oos_sum = oos_res["summary"]

    latest = monthly_panel.iloc[-1]
    latest_mo = monthly_panel.index[-1].strftime("%Y-%m")
    start_mo = monthly_panel.index[0].strftime("%Y-%m")

    rows.append(["SECTION 1: AGENT 6 MACRO-PCA FACTOR REGRESSION & FORECAST — RUN METADATA"])
    rows.append(["Metric", "Value", "Details / Methodology", "Status"])
    meta_items = [
        ("Agent Role", "Agent 6: Macro-PCA Factor Regression & Cross-Asset Return Forecasting", "Links Agent 2 US FRED Macro Data + Agent 3 PCA (PC1, PC2, L1, L2) -> Next-Month Asset Forecasts", "Active"),
        ("Agent 3 Input Sheet (PCA)", agent3_id, "Tabs: PCA_Overview_and_Loadings (L1, L2, mu, sigma) & PCA_Scores_TimeSeries (PC1, PC2)", "Verified"),
        ("Agent 2 Input Sheet (Macro)", agent2_id or "Local data/processed/", "14 US FRED macro series (BOP, MTS Fiscal, GDP, GDPC1, CPI, PPI, DFII10, Real10Y, M2SL, PNFI)", "Verified"),
        ("Agent 6 Output Sheet", dest_id, "7 formatted tabs + heatmap color scales + 8 native embedded charts + mobile JSON feed", "Published"),
        ("Monthly Sample Window", f"{len(monthly_panel)} months ({start_mo} to {latest_mo})", "Exact monthly sum of daily PC1/PC2 scores aligned with causal month-end US macro series", "Clean"),
        ("Quarterly Sample Window", f"{len(quarterly_panel)} quarters ({quarterly_panel.index[0]:%Y-Q%q} to {quarterly_panel.index[-1]:%Y-Q%q})" if False else f"{len(quarterly_panel)} quarters ({quarterly_panel.index[0]:%Y-%m} to {quarterly_panel.index[-1]:%Y-%m})", "Native quarterly alignment for GDP, GDPC1, and PNFI CapEx", "Clean"),
        ("Inference Method", "OLS + Newey-West HAC (Bartlett Kernel)", f"Monthly HAC lags={m1a['hac_lags']} | Quarterly HAC lags={m1q['hac_lags']} | Strictly causal expanding OOS ({oos_sum['n_oos_months']}m)", "Institutional"),
    ]
    for it in meta_items:
        rows.append(list(it))

    rows.append([])
    rows.append(["SECTION 2: CORE EQUATIONS, EMPIRICAL FIT & NEXT-MONTH FACTOR FORECAST"])
    rows.append(["Metric", "Value", "Details / Methodology", "Status"])
    p1a = {p["name"]: p for p in m1a["params"]}
    p2a = {p["name"]: p for p in m2a["params"]}
    eq_items = [
        (
            "Eq 1 (PC1: Global Risk-On / Liquidity)",
            f"Monthly R2 = {m1a['r2']*100:.2f}% | Quarterly R2 = {m1q['r2']*100:.2f}%",
            f"dPC1 = {p1a['Intercept (alpha)']['beta']:+.3f} + {p1a['g_M - g_Y (Excess Liq)']['beta']:+.3f}(gM-gY){p1a['g_M - g_Y (Excess Liq)']['sig']} + {p1a['Delta (G-T)/GDP (Fiscal)']['beta']:+.3f}dFiscal + {p1a['Delta (X-M)/GDP (Trade)']['beta']:+.3f}dTrade",
            "Eq 1",
        ),
        (
            "Eq 2 (PC2: US Rates / Real-Rate Duration)",
            f"Monthly R2 = {m2a['r2']*100:.2f}% | Quarterly R2 = {m2q['r2']*100:.2f}%",
            f"dPC2 = {p2a['Intercept (alpha)']['beta']:+.3f} + {p2a['Delta pi (CPI YoY)']['beta']:+.3f}dPI + {p2a['Delta r_real (DFII10)']['beta']:+.3f}dRealRate{p2a['Delta r_real (DFII10)']['sig']} + {p2a['Delta (CapEx/GDP)']['beta']:+.3f}dCapEx{p2a['Delta (CapEx/GDP)']['sig']}",
            "Eq 2",
        ),
        (
            "Next-Month PC1 Forecast (Composite)",
            f"dPC1_hat = {forecast_meta['pc1_composite']:+.3f} std-days",
            f"Direct Pred (t->t+1): {forecast_meta['pc1_pred']:+.3f} | Structural AR(1) Proj: {forecast_meta['pc1_struct_ar1']:+.3f} | Signal: {forecast_meta['pc1_regime']}",
            "Forecast",
        ),
        (
            "Next-Month PC2 Forecast (Composite)",
            f"dPC2_hat = {forecast_meta['pc2_composite']:+.3f} std-days",
            f"Direct Pred (t->t+1): {forecast_meta['pc2_pred']:+.3f} | Structural AR(1) Proj: {forecast_meta['pc2_struct_ar1']:+.3f} | Signal: {forecast_meta['pc2_regime']}",
            "Forecast",
        ),
        (
            "Latest US Macro Snapshot (" + latest_mo + ")",
            f"gM-gY={latest['gM_minus_gY']:+.2f}% | CPI={latest['pi_CPI']:.2f}% | Real10Y={latest['DFII10']:.2f}%",
            f"Fiscal Def/GDP={latest['Fiscal_Def_GDP']:.2f}% (d={latest['d_Fiscal_GDP']:+.2f}) | Trade/GDP={latest['Trade_Bal_GDP']:.2f}% (d={latest['d_Trade_GDP']:+.2f}) | CapEx/GDP={latest['CapEx_GDP']:.2f}%",
            "Macro",
        ),
        (
            "Predictive Model (Direct t -> t+1)",
            f"PC1 Pred R2={m1b['r2']*100:.2f}% | PC2 Pred R2={m2b['r2']*100:.2f}%",
            f"Strict causal expanding-window OOS ({oos_sum['oos_start']}..{oos_sum['oos_end']}, {oos_sum['n_oos_months']}m): PC1 Hit={oos_sum['pc1_oos_hit_pct']:.1f}%, PC2 Hit={oos_sum['pc2_oos_hit_pct']:.1f}%",
            "OOS",
        ),
        (
            "Cross-Asset OOS Walk-Forward Strategy",
            f"L/S Ann={oos_sum['ls_stats'].get('ann_ret', 0):+.2f}% (Sharpe {oos_sum['ls_stats'].get('sharpe', 0):+.2f})",
            f"Top-Q Long Ann={oos_sum['lo_stats'].get('ann_ret', 0):+.2f}% vs EW={oos_sum['ew_stats'].get('ann_ret', 0):+.2f}% | Mean Cross-Sec Rank IC={oos_sum['mean_rank_ic']:+.4f}",
            "Backtest",
        ),
    ]
    for it in eq_items:
        rows.append(list(it))

    # Top 5 Bullish & Top 5 Bearish Price Assets
    price_f = forecasts_df[forecasts_df["Unit"] == "%"]
    top_bull = price_f.head(5)
    top_bear = price_f.tail(5).iloc[::-1]

    rows.append([])
    rows.append(["SECTION 3: TOP CONVICTION NEXT-MONTH MACRO-PCA ASSET FORECASTS (R_hat = L1*PC1_hat + L2*PC2_hat)"])
    rows.append(["Rank", "Asset", "Asset_Class", "L1_Loading", "L2_Loading", "Total_Signal_Z", "Expected_Macro_Move_Pct", "Expected_Total_Move_Pct", "OOS_Hit_Rate_Pct", "Tactical_Stance"])
    rank = 1
    for _, r in pd.concat([top_bull, top_bear], ignore_index=True).iterrows():
        rows.append(
            [
                rank,
                r["Asset"],
                r["Asset_Class"],
                fmt_num(r["L1_Loading"], 4),
                fmt_num(r["L2_Loading"], 4),
                fmt_num(r["Total_Signal_Z"], 3),
                fmt_num(r["Expected_Macro_Move"], 2),
                fmt_num(r["Expected_Total_Move"], 2),
                fmt_num(r["OOS_Hit_Rate_Pct"], 1),
                r["Tactical_Stance"],
            ]
        )
        rank += 1

    rows.append([])
    rows.append(["SECTION 4: WORKBOOK TAB DIRECTORY"])
    rows.append(["Tab_Name", "Granularity", "Primary Contents", "Recommended Usage"])
    tab_dir = [
        ("Executive_Summary", "Overview", "Run metadata, headline Equations 1 & 2, latest US macro snapshot, next-month PC1/PC2 & top asset forecasts", "Start here for executive summary"),
        ("Visual_Dashboard", "8 Native Charts", "Actual vs Fitted PC1 & PC2, Standardized Betas, US Macro Drivers, Asset Forecast Attribution, OOS Equity Curve", "Visual gallery across all Agent 6 models"),
        ("Regression_Diagnostics", "7 HAC Models", "Monthly Structural, Monthly Predictive, Robustness (Cleveland Fed Real Rate & PPI), Quarterly Structural + VIF & DW", "Inspect statistical significance & robustness"),
        ("Macro_Factor_TimeSeries", f"{len(monthly_panel)} Months", "Monthly Delta PC1/PC2 actual vs fitted vs OOS, cumulative factor indices, 6 regressors & 14 FRED macro series", "Time-series attribution & auditing"),
        ("Asset_Return_Forecasts", f"{len(forecasts_df)} Assets", "Full 40-asset return projection R_hat = L1*PC1_hat + L2*PC2_hat with PC1/PC2 decomposition, OOS hit rates & stances", "Tactical cross-asset allocation"),
        ("Scenario_Stress_Matrix", f"{len(forecasts_df)} Assets x 10", "6 single-factor +1 sigma macro shocks + 4 composite macro regimes (Reflation, Stagflation, Tightening, Goldilocks)", "Macro stress testing & hedging"),
        ("OOS_WalkForward_Backtest", f"{oos_sum['n_oos_months']} OOS Months", "Strictly causal expanding-window OOS predictions, cross-sectional IC, Top-Q vs Bot-Q Long/Short cumulative curve", "Verify real-time predictive power"),
    ]
    for t in tab_dir:
        rows.append(list(t))

    return normalize_rect(rows)


def build_regression_diagnostics_sheet(models: dict[str, dict[str, Any]]) -> list[list[Any]]:
    rows: list[list[Any]] = []
    rows.append(["SECTION 1: MODEL SUMMARY COMPARISON TABLE (OLS + NEWEY-WEST HAC INFERENCE)"])
    rows.append(["Model_ID", "Equation_Specification", "Obs_N", "R2_Pct", "Adj_R2_Pct", "F_Stat", "F_pValue", "RMSE", "Durbin_Watson", "HAC_Lags", "InSample_Hit_Pct"])
    for mid, m in models.items():
        rows.append(
            [
                mid,
                m["equation"],
                m["n"],
                fmt_num(m["r2"] * 100.0, 2),
                fmt_num(m["adj_r2"] * 100.0, 2),
                fmt_num(m["f_stat"], 3),
                fmt_num(m["f_pval"], 5),
                fmt_num(m["rmse"], 4),
                fmt_num(m["dw"], 3),
                m["hac_lags"],
                fmt_num(m["hit_rate_pct"], 1),
            ]
        )

    rows.append([])
    rows.append(["SECTION 2: DETAILED PARAMETER ESTIMATES, NEWEY-WEST HAC t-STATS, STANDARDIZED BETAS & VIF"])
    rows.append(["Model_ID", "Parameter", "Coefficient_Beta", "StdErr_OLS", "t_Stat_OLS", "StdErr_HAC", "t_Stat_HAC", "p_Value_HAC", "Sig", "Standardized_Beta", "VIF"])
    for mid, m in models.items():
        for p in m["params"]:
            rows.append(
                [
                    mid,
                    p["name"],
                    fmt_num(p["beta"], 5),
                    fmt_num(p["se_ols"], 5),
                    fmt_num(p["t_ols"], 3),
                    fmt_num(p["se_hac"], 5),
                    fmt_num(p["t_hac"], 3),
                    fmt_num(p["p_hac"], 5),
                    p["sig"],
                    fmt_num(p["std_beta"], 4),
                    fmt_num(p["vif"], 3) if pd.notna(p["vif"]) else "",
                ]
            )

    return normalize_rect(rows)


def build_visual_dashboard_sheet(
    monthly_panel: pd.DataFrame,
    models: dict[str, dict[str, Any]],
    forecasts_df: pd.DataFrame,
    oos_res: dict[str, Any],
) -> tuple[list[list[Any]], dict[str, int]]:
    """
    Build Visual_Dashboard tab with left-side executive visual gallery space (Cols A-U)
    and compact chart-backing tables starting in Col W (col index 22) for 8 native charts.
    """
    m1a = models["M1A_Monthly_Struct"]
    m2a = models["M2A_Monthly_Struct"]
    oos_df = oos_res["oos_df"]

    n_m = len(monthly_panel)
    n_oos = len(oos_df)

    # Top 16 representative assets for bar chart of expected macro moves (8 highest + 8 lowest price assets)
    price_f = forecasts_df[forecasts_df["Unit"] == "%"].copy()
    bar_df = pd.concat([price_f.head(8), price_f.tail(8)], ignore_index=True)
    n_bar = len(bar_df)

    # Beta comparison tables (3 regressors each)
    b1_params = [p for p in m1a["params"] if p["name"] != "Intercept (alpha)"]
    b2_params = [p for p in m2a["params"] if p["name"] != "Intercept (alpha)"]

    n_rows = max(92, n_m + 3, n_oos + 3, n_bar + 3)
    # Columns W(22)..AP(41) -> 42 total cols
    n_cols = 42
    grid: list[list[Any]] = [[""] * n_cols for _ in range(n_rows)]

    # Left gallery title & chart index notes
    grid[0][0] = "AGENT 6: MACRO-PCA FACTOR REGRESSION & CROSS-ASSET FORECAST — VISUAL DASHBOARD (8 NATIVE CHARTS)"
    grid[1][0] = "Equations: dPC1 = a1 + b11(gM-gY) + b12*d((G-T)/GDP) + b13*d((X-M)/GDP)  |  dPC2 = a2 + b21*d(pi) + b22*d(r_real) + b23*d(CapEx/GDP)  |  R_hat = L1*PC1_hat + L2*PC2_hat"

    # Block A (Cols 22..26): Monthly Cum PC1 & Cum PC2 Actual vs Fitted
    grid[0][22] = "CHART DATA A: CUMULATIVE PC1 & PC2 ACTUAL VS MACRO-FITTED"
    grid[1][22] = "Month"
    grid[1][23] = "Cum_Actual_PC1"
    grid[1][24] = "Cum_Fitted_PC1"
    grid[1][25] = "Cum_Actual_PC2"
    grid[1][26] = "Cum_Fitted_PC2"
    cum_a1 = np.cumsum(monthly_panel["dPC1"].to_numpy())
    cum_f1 = np.cumsum(m1a["yhat"])
    cum_a2 = np.cumsum(monthly_panel["dPC2"].to_numpy())
    cum_f2 = np.cumsum(m2a["yhat"])
    for i in range(n_m):
        grid[2 + i][22] = monthly_panel.index[i].strftime("%Y-%m")
        grid[2 + i][23] = fmt_num(cum_a1[i], 3)
        grid[2 + i][24] = fmt_num(cum_f1[i], 3)
        grid[2 + i][25] = fmt_num(cum_a2[i], 3)
        grid[2 + i][26] = fmt_num(cum_f2[i], 3)

    # Block B (Cols 27..33): Monthly Macro Drivers Time Series (Eq 1 & Eq 2)
    grid[0][27] = "CHART DATA B: US MACRO REGRESSOR TIME SERIES"
    grid[1][27] = "Month"
    grid[1][28] = "Excess_Liq_gM_gY"
    grid[1][29] = "Fiscal_Def_PctGDP"
    grid[1][30] = "Trade_Bal_PctGDP"
    grid[1][31] = "CPI_YoY_Pct"
    grid[1][32] = "Real_10Y_DFII10"
    grid[1][33] = "CapEx_PctGDP"
    for i in range(n_m):
        r = monthly_panel.iloc[i]
        grid[2 + i][27] = monthly_panel.index[i].strftime("%Y-%m")
        grid[2 + i][28] = fmt_num(r["gM_minus_gY"], 2)
        grid[2 + i][29] = fmt_num(r["Fiscal_Def_GDP"], 2)
        grid[2 + i][30] = fmt_num(r["Trade_Bal_GDP"], 2)
        grid[2 + i][31] = fmt_num(r["pi_CPI"], 2)
        grid[2 + i][32] = fmt_num(r["DFII10"], 2)
        grid[2 + i][33] = fmt_num(r["CapEx_GDP"], 2)

    # Block C (Cols 34..37): Next-Month Reconstructed Asset Return Bar Chart
    grid[0][34] = "CHART DATA C: NEXT-MONTH EXPECTED ASSET RETURNS (PC1 vs PC2)"
    grid[1][34] = "Asset"
    grid[1][35] = "PC1_Move_Pct"
    grid[1][36] = "PC2_Move_Pct"
    grid[1][37] = "Expected_Macro_Pct"
    for i in range(n_bar):
        br = bar_df.iloc[i]
        grid[2 + i][34] = br["Asset"]
        grid[2 + i][35] = fmt_num(br["PC1_Macro_Move"], 2)
        grid[2 + i][36] = fmt_num(br["PC2_Macro_Move"], 2)
        grid[2 + i][37] = fmt_num(br["Expected_Macro_Move"], 2)

    # Block D (Cols 38..41): OOS Equity Curves + Standardized Betas (placed below row n_oos+4 if needed -> put OOS in 38..41)
    grid[0][38] = "CHART DATA D: OOS WALK-FORWARD EQUITY CURVES"
    grid[1][38] = "Month"
    grid[1][39] = "MacroPCA_LongShort"
    grid[1][40] = "TopQ_LongOnly"
    grid[1][41] = "EqualWeight_Bench"
    for i in range(n_oos):
        orow = oos_df.iloc[i]
        grid[2 + i][38] = orow["Month"]
        grid[2 + i][39] = fmt_num(orow["Cum_LongShort_Idx"], 2)
        grid[2 + i][40] = fmt_num(orow["Cum_TopQ_Long_Idx"], 2)
        grid[2 + i][41] = fmt_num(orow["Cum_EqualWeight_Idx"], 2)

    # Block E (Cols 34..37 below Block C): Standardized Betas for Eq 1 & Eq 2
    beta_start = n_bar + 5
    grid[beta_start][34] = "CHART DATA E: STANDARDIZED MACRO BETAS"
    grid[beta_start + 1][34] = "Eq1_Driver"
    grid[beta_start + 1][35] = "Eq1_Std_Beta"
    grid[beta_start + 1][36] = "Eq2_Driver"
    grid[beta_start + 1][37] = "Eq2_Std_Beta"
    for j in range(3):
        grid[beta_start + 2 + j][34] = b1_params[j]["name"]
        grid[beta_start + 2 + j][35] = fmt_num(b1_params[j]["std_beta"], 4)
        grid[beta_start + 2 + j][36] = b2_params[j]["name"]
        grid[beta_start + 2 + j][37] = fmt_num(b2_params[j]["std_beta"], 4)

    dash_meta = {
        "n_m": n_m,
        "n_bar": n_bar,
        "n_oos": n_oos,
        "beta_hdr_row": beta_start + 1,
    }
    return grid, dash_meta


def build_color_scale_specs(
    tab_rows_map: dict[str, list[list[str]]],
) -> list[dict[str, Any]]:
    rules: list[dict[str, Any]] = []

    def add_div(tab: str, sr: int, er: int, sc: int, ec: int, lo: float, mid: float, hi: float) -> None:
        if er > sr and ec > sc:
            rules.append(
                {
                    "tab": tab,
                    "start_row": sr,
                    "end_row": er,
                    "start_col": sc,
                    "end_col": ec,
                    "min_val": lo,
                    "mid_val": mid,
                    "max_val": hi,
                    "min_hex": "#E67C73",
                    "mid_hex": "#FFFFFF",
                    "max_hex": "#57BB8A",
                }
            )

    # Asset_Return_Forecasts: L1, L2, Signal Z, Macro Move, Total Move
    af = tab_rows_map.get("Asset_Return_Forecasts", [])
    if len(af) > 2:
        add_div("Asset_Return_Forecasts", 1, len(af), 5, 7, -0.8, 0.0, 0.8)   # L1, L2
        add_div("Asset_Return_Forecasts", 1, len(af), 8, 11, -1.5, 0.0, 1.5)  # Z contribs
        add_div("Asset_Return_Forecasts", 1, len(af), 13, 15, -4.0, 0.0, 4.0) # Expected moves

    # Scenario_Stress_Matrix: all 10 scenario return columns (cols 6..16)
    sm = tab_rows_map.get("Scenario_Stress_Matrix", [])
    if len(sm) > 2:
        add_div("Scenario_Stress_Matrix", 1, len(sm), 6, 16, -6.0, 0.0, 6.0)

    # Regression_Diagnostics: Standardized_Beta in Section 2
    rd = tab_rows_map.get("Regression_Diagnostics", [])
    for idx, r in enumerate(rd):
        if r and r[0] == "Model_ID" and len(r) > 9 and r[9] == "Standardized_Beta":
            add_div("Regression_Diagnostics", idx + 1, len(rd), 9, 10, -0.8, 0.0, 0.8)
            break

    return rules


def build_chart_specs(dash_meta: dict[str, int]) -> list[dict[str, Any]]:
    n_m = dash_meta["n_m"]
    n_bar = dash_meta["n_bar"]
    n_oos = dash_meta["n_oos"]
    b_hdr = dash_meta["beta_hdr_row"]
    tab = "Visual_Dashboard"

    charts: list[dict[str, Any]] = [
        # Row 3: Chart 1 & Chart 2 (Actual vs Fitted Cum PC1 and Cum PC2)
        {
            "target_tab": tab,
            "anchor_row": 3,
            "anchor_col": 0,
            "width": 660,
            "height": 360,
            "title": "1. Equation 1: Cumulative Actual PC1 vs Macro-Fitted PC1 (Risk-On / Liquidity)",
            "chart_type": "LINE",
            "x_title": "Month",
            "y_left_title": "Cumulative Standardized PC1 Score",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 22, "ec": 23},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 23, "ec": 24, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 24, "ec": 25, "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2, "dashed": True},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 3,
            "anchor_col": 10,
            "width": 660,
            "height": 360,
            "title": "2. Equation 2: Cumulative Actual PC2 vs Macro-Fitted PC2 (US Rates / Real-Rate Duration)",
            "chart_type": "LINE",
            "x_title": "Month",
            "y_left_title": "Cumulative Standardized PC2 Score",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 22, "ec": 23},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 25, "ec": 26, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 26, "ec": 27, "axis": "LEFT_AXIS", "color": "#0F9D58", "line_width": 2, "dashed": True},
            ],
        },
        # Row 22: Chart 3 & Chart 4 (Standardized Macro Betas Eq 1 & Eq 2)
        {
            "target_tab": tab,
            "anchor_row": 22,
            "anchor_col": 0,
            "width": 660,
            "height": 340,
            "title": "3. Equation 1 Standardized Macro Betas (Effect of +1 Sigma Macro Shock on dPC1)",
            "chart_type": "COLUMN",
            "x_title": "US Macro Driver",
            "y_left_title": "Standardized Beta",
            "domain": {"tab": tab, "sr": b_hdr, "er": b_hdr + 4, "sc": 34, "ec": 35},
            "series": [
                {"tab": tab, "sr": b_hdr, "er": b_hdr + 4, "sc": 35, "ec": 36, "axis": "LEFT_AXIS", "color": "#1F4E78"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 22,
            "anchor_col": 10,
            "width": 660,
            "height": 340,
            "title": "4. Equation 2 Standardized Macro Betas (Effect of +1 Sigma Macro Shock on dPC2)",
            "chart_type": "COLUMN",
            "x_title": "US Macro Driver",
            "y_left_title": "Standardized Beta",
            "domain": {"tab": tab, "sr": b_hdr, "er": b_hdr + 4, "sc": 36, "ec": 37},
            "series": [
                {"tab": tab, "sr": b_hdr, "er": b_hdr + 4, "sc": 37, "ec": 38, "axis": "LEFT_AXIS", "color": "#D93025"},
            ],
        },
        # Row 41: Chart 5 & Chart 6 (US Macro Drivers Time Series)
        {
            "target_tab": tab,
            "anchor_row": 41,
            "anchor_col": 0,
            "width": 660,
            "height": 360,
            "title": "5. Equation 1 US Macro Drivers: Excess Liquidity (gM-gY), Fiscal Deficit & Trade Balance (% GDP)",
            "chart_type": "LINE",
            "x_title": "Month",
            "y_left_title": "Percent / % of GDP",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 27, "ec": 28},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 28, "ec": 29, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 29, "ec": 30, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 30, "ec": 31, "axis": "LEFT_AXIS", "color": "#0F9D58", "line_width": 2},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 41,
            "anchor_col": 10,
            "width": 660,
            "height": 360,
            "title": "6. Equation 2 US Macro Drivers: CPI Inflation YoY (%), 10Y Real Yield (%) & CapEx (% GDP)",
            "chart_type": "LINE",
            "x_title": "Month",
            "y_left_title": "CPI YoY & 10Y Real Rate (%)",
            "y_right_title": "Nonres CapEx (% GDP)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 27, "ec": 28},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 31, "ec": 32, "axis": "LEFT_AXIS", "color": "#E67C73", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 32, "ec": 33, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_m, "sc": 33, "ec": 34, "axis": "RIGHT_AXIS", "color": "#0F9D58", "line_width": 2},
            ],
        },
        # Row 61: Chart 7 & Chart 8 (Reconstructed Asset Returns + OOS Walk-Forward Equity Curve)
        {
            "target_tab": tab,
            "anchor_row": 61,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "7. Step 3 Reconstructed Expected Returns (R_hat = L1*PC1_hat + L2*PC2_hat, Top/Bottom Assets %)",
            "chart_type": "BAR",
            "x_title": "Expected Monthly Macro Return (%)",
            "y_left_title": "Asset",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_bar, "sc": 34, "ec": 35},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_bar, "sc": 35, "ec": 36, "axis": "LEFT_AXIS", "color": "#1F4E78"},
                {"tab": tab, "sr": 1, "er": 2 + n_bar, "sc": 36, "ec": 37, "axis": "LEFT_AXIS", "color": "#E67C73"},
                {"tab": tab, "sr": 1, "er": 2 + n_bar, "sc": 37, "ec": 38, "axis": "LEFT_AXIS", "color": "#0F9D58"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 61,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": "8. Strictly Causal Walk-Forward OOS Performance (Macro-PCA Long/Short vs Top-Q vs Equal-Weight)",
            "chart_type": "LINE",
            "x_title": "OOS Month",
            "y_left_title": "Cumulative Wealth Index (Start = 100)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_oos, "sc": 38, "ec": 39},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_oos, "sc": 39, "ec": 40, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 3},
                {"tab": tab, "sr": 1, "er": 2 + n_oos, "sc": 40, "ec": 41, "axis": "LEFT_AXIS", "color": "#0F9D58", "line_width": 2},
                {"tab": tab, "sr": 1, "er": 2 + n_oos, "sc": 41, "ec": 42, "axis": "LEFT_AXIS", "color": "#9E9E9E", "line_width": 2, "dashed": True},
            ],
        },
    ]
    return charts


# =============================================================================
# 7. MOBILE JSON EXPORT (ANDROID APP TAB 4: MACRO PCA)
# =============================================================================


def build_mobile_json(
    monthly_panel: pd.DataFrame,
    models: dict[str, dict[str, Any]],
    forecast_meta: dict[str, Any],
    forecasts_df: pd.DataFrame,
    scenario_df: pd.DataFrame,
    scen_meta: dict[str, dict[str, Any]],
    oos_res: dict[str, Any],
    out_path: Path,
) -> None:
    """Export compact JSON feed (`macro_pca.json`) for SeanAnalytics Android App Tab 4."""
    m1a = models["M1A_Monthly_Struct"]
    m2a = models["M2A_Monthly_Struct"]
    m1q = models["M1Q_Quarterly_Struct"]
    m2q = models["M2Q_Quarterly_Struct"]
    oos_df = oos_res["oos_df"]
    oos_sum = oos_res["summary"]
    latest = monthly_panel.iloc[-1]

    def clean_list(arr: Any, dec: int = 3) -> list[float | None]:
        res: list[float | None] = []
        for x in arr:
            try:
                fv = float(x)
                res.append(round(fv, dec) if math.isfinite(fv) else None)
            except (TypeError, ValueError):
                res.append(None)
        return res

    def serialize_eq(m_mo: dict[str, Any], m_q: dict[str, Any]) -> dict[str, Any]:
        return {
            "model_id": m_mo["model_id"],
            "equation": m_mo["equation"],
            "n_obs": m_mo["n"],
            "r2_pct": round(m_mo["r2"] * 100.0, 2),
            "adj_r2_pct": round(m_mo["adj_r2"] * 100.0, 2),
            "f_stat": round(m_mo["f_stat"], 2),
            "f_pval": round(m_mo["f_pval"], 5),
            "dw": round(m_mo["dw"], 3),
            "quarterly_r2_pct": round(m_q["r2"] * 100.0, 2),
            "params": [
                {
                    "name": p["name"],
                    "beta": round(p["beta"], 4),
                    "t_hac": round(p["t_hac"], 2),
                    "p_hac": round(p["p_hac"], 4),
                    "sig": p["sig"],
                    "std_beta": round(p["std_beta"], 3),
                }
                for p in m_mo["params"]
            ],
        }

    months = [dt.strftime("%Y-%m") for dt in monthly_panel.index]
    cum_a1 = np.cumsum(monthly_panel["dPC1"].to_numpy())
    cum_f1 = np.cumsum(m1a["yhat"])
    cum_a2 = np.cumsum(monthly_panel["dPC2"].to_numpy())
    cum_f2 = np.cumsum(m2a["yhat"])

    # Build scenario lookup maps for Tab 4 interactive scenario switcher
    # "Base Forecast" + 4 composite macro regimes
    scenario_views: dict[str, list[dict[str, Any]]] = {}

    def make_asset_list(df_src: pd.DataFrame, move_col: str, pc1_val: float, pc2_val: float, is_base: bool) -> list[dict[str, Any]]:
        items: list[dict[str, Any]] = []
        for _, r in df_src.iterrows():
            l1 = float(r["L1_Loading"])
            l2 = float(r["L2_Loading"])
            mv = float(r[move_col]) if pd.notna(r[move_col]) else 0.0
            if is_base:
                p1_mv = float(r["PC1_Macro_Move"])
                p2_mv = float(r["PC2_Macro_Move"])
                tot_mv = float(r["Expected_Total_Move"])
                sig_z = float(r["Total_Signal_Z"])
                hit = round(float(r["OOS_Hit_Rate_Pct"]), 1) if pd.notna(r["OOS_Hit_Rate_Pct"]) else None
                stance = str(r["Tactical_Stance"])
            else:
                sig_val = float(load_sig_map.get(r["Slug"], 0.01))
                z1 = l1 * pc1_val
                z2 = l2 * pc2_val
                sig_z = z1 + z2
                if r["Unit"] == "bps":
                    p1_mv = sig_val * z1 * 100.0
                    p2_mv = sig_val * z2 * 100.0
                    stance = "Yields Up" if mv >= 6.0 else ("Yields Down" if mv <= -6.0 else "Neutral")
                else:
                    p1_mv = (math.exp(sig_val * z1) - 1.0) * 100.0
                    p2_mv = (math.exp(sig_val * z2) - 1.0) * 100.0
                    stance = "Overweight" if sig_z >= 0.35 else ("Underweight" if sig_z <= -0.35 else "Neutral")
                tot_mv = mv
                hit = hit_map.get(r["Slug"])
            items.append(
                {
                    "asset": str(r["Asset"]),
                    "slug": str(r["Slug"]),
                    "asset_class": str(r["Asset_Class"]),
                    "unit": str(r["Unit"]),
                    "l1": round(l1, 3),
                    "l2": round(l2, 3),
                    "signal_z": round(sig_z, 3),
                    "pc1_move": round(p1_mv, 2),
                    "pc2_move": round(p2_mv, 2),
                    "macro_move": round(mv, 2),
                    "total_move": round(tot_mv, 2),
                    "oos_hit": hit,
                    "stance": stance,
                }
            )
        items.sort(key=lambda x: x["signal_z"], reverse=True)
        return items

    load_sig_map = dict(zip(forecasts_df["Slug"], forecasts_df["Daily_Std"]))
    hit_map = {
        str(r["Slug"]): (round(float(r["OOS_Hit_Rate_Pct"]), 1) if pd.notna(r["OOS_Hit_Rate_Pct"]) else None)
        for _, r in forecasts_df.iterrows()
    }

    scenario_views["Base Forecast"] = make_asset_list(
        forecasts_df, "Expected_Macro_Move", forecast_meta["pc1_composite"], forecast_meta["pc2_composite"], True
    )
    regime_short_names = {
        "Regime_Liquidity_Reflation": "Liquidity Reflation",
        "Regime_Stagflation_Shock": "Stagflation Shock",
        "Regime_RealRate_Tightening": "Real-Rate Tightening",
        "Regime_Disinflation_Goldilocks": "Disinflation Goldilocks",
    }
    scenario_factors: dict[str, dict[str, Any]] = {
        "Base Forecast": {
            "dpc1": round(forecast_meta["pc1_composite"], 3),
            "dpc2": round(forecast_meta["pc2_composite"], 3),
            "desc": f"Composite next-month projection ({forecast_meta['pc1_regime']} / {forecast_meta['pc2_regime']})",
        }
    }
    for col_key, short_name in regime_short_names.items():
        if col_key in scenario_df.columns and col_key in scen_meta:
            d1 = scen_meta[col_key]["dPC1"]
            d2 = scen_meta[col_key]["dPC2"]
            scenario_views[short_name] = make_asset_list(scenario_df, col_key, d1, d2, False)
            scenario_factors[short_name] = {
                "dpc1": round(d1, 3),
                "dpc2": round(d2, 3),
                "desc": scen_meta[col_key]["label"],
            }

    payload = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_month": months[-1] if months else "",
        "sample_months": len(months),
        "headline": {
            "pc1_hat": round(forecast_meta["pc1_composite"], 3),
            "pc1_pred": round(forecast_meta["pc1_pred"], 3),
            "pc1_struct_ar1": round(forecast_meta["pc1_struct_ar1"], 3),
            "pc1_regime": forecast_meta["pc1_regime"],
            "pc2_hat": round(forecast_meta["pc2_composite"], 3),
            "pc2_pred": round(forecast_meta["pc2_pred"], 3),
            "pc2_struct_ar1": round(forecast_meta["pc2_struct_ar1"], 3),
            "pc2_regime": forecast_meta["pc2_regime"],
            "macro_stance": forecast_meta["macro_stance"],
        },
        "latest_macro": {
            "gm_minus_gy": round(float(latest["gM_minus_gY"]), 2),
            "g_m": round(float(latest["g_M"]), 2),
            "g_y": round(float(latest["g_Y"]), 2),
            "fiscal_def_gdp": round(float(latest["Fiscal_Def_GDP"]), 2),
            "d_fiscal_gdp": round(float(latest["d_Fiscal_GDP"]), 2),
            "trade_bal_gdp": round(float(latest["Trade_Bal_GDP"]), 2),
            "d_trade_gdp": round(float(latest["d_Trade_GDP"]), 2),
            "cpi_yoy": round(float(latest["pi_CPI"]), 2),
            "d_cpi_yoy": round(float(latest["d_pi_CPI"]), 2),
            "ppi_yoy": round(float(latest["pi_PPI"]), 2),
            "real_10y_dfii10": round(float(latest["DFII10"]), 2),
            "d_real_10y": round(float(latest["d_r_real"]), 2),
            "real_10y_clev": round(float(latest["REAINTRATREARAT10Y"]), 2),
            "capex_gdp": round(float(latest["CapEx_GDP"]), 2),
            "d_capex_gdp": round(float(latest["d_CapEx_GDP"]), 2),
        },
        "eq1": serialize_eq(m1a, m1q),
        "eq2": serialize_eq(m2a, m2q),
        "eq1_pred": serialize_eq(models["M1B_Monthly_Pred"], m1q),
        "eq2_pred": serialize_eq(models["M2B_Monthly_Pred"], m2q),
        "dates": months,
        "pc1_series": {
            "Cum Actual PC1": clean_list(cum_a1, 2),
            "Cum Macro-Fitted PC1": clean_list(cum_f1, 2),
            "Monthly dPC1 Actual": clean_list(monthly_panel["dPC1"].to_numpy(), 2),
            "Monthly dPC1 Fitted": clean_list(m1a["yhat"], 2),
        },
        "pc2_series": {
            "Cum Actual PC2": clean_list(cum_a2, 2),
            "Cum Macro-Fitted PC2": clean_list(cum_f2, 2),
            "Monthly dPC2 Actual": clean_list(monthly_panel["dPC2"].to_numpy(), 2),
            "Monthly dPC2 Fitted": clean_list(m2a["yhat"], 2),
        },
        "macro_series": {
            "Excess Liq (gM-gY %)": clean_list(monthly_panel["gM_minus_gY"].to_numpy(), 2),
            "Fiscal Def (% GDP)": clean_list(monthly_panel["Fiscal_Def_GDP"].to_numpy(), 2),
            "Trade Bal (% GDP)": clean_list(monthly_panel["Trade_Bal_GDP"].to_numpy(), 2),
            "CPI YoY (%)": clean_list(monthly_panel["pi_CPI"].to_numpy(), 2),
            "10Y Real Yield (%)": clean_list(monthly_panel["DFII10"].to_numpy(), 2),
            "CapEx (% GDP)": clean_list(monthly_panel["CapEx_GDP"].to_numpy(), 2),
        },
        "scenario_factors": scenario_factors,
        "scenario_views": scenario_views,
        "oos_summary": {
            "n_months": oos_sum["n_oos_months"],
            "start": oos_sum["oos_start"],
            "end": oos_sum["oos_end"],
            "pc1_hit_pct": round(oos_sum["pc1_oos_hit_pct"], 1),
            "pc2_hit_pct": round(oos_sum["pc2_oos_hit_pct"], 1),
            "mean_rank_ic": round(oos_sum["mean_rank_ic"], 4),
            "ls_ann_ret": round(oos_sum["ls_stats"].get("ann_ret", 0.0), 2),
            "ls_sharpe": round(oos_sum["ls_stats"].get("sharpe", 0.0), 2),
            "ls_max_dd": round(oos_sum["ls_stats"].get("max_dd", 0.0), 2),
            "lo_ann_ret": round(oos_sum["lo_stats"].get("ann_ret", 0.0), 2),
            "ew_ann_ret": round(oos_sum["ew_stats"].get("ann_ret", 0.0), 2),
        },
        "oos_dates": oos_df["Month"].tolist() if len(oos_df) else [],
        "oos_series": {
            "Macro-PCA Long/Short": clean_list(oos_df["Cum_LongShort_Idx"].to_numpy(), 2) if len(oos_df) else [],
            "Top-Q Long Only": clean_list(oos_df["Cum_TopQ_Long_Idx"].to_numpy(), 2) if len(oos_df) else [],
            "Equal-Weight Bench": clean_list(oos_df["Cum_EqualWeight_Idx"].to_numpy(), 2) if len(oos_df) else [],
        },
    }

    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")
    print(f"  Saved mobile JSON feed: {out_path} ({out_path.stat().st_size / 1024:.1f} KB)", flush=True)


# =============================================================================
# 8. MULTI-BACKEND GOOGLE SHEETS PUBLISHER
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
        raise ValueError("Agent 6 destination Google Sheet ID is empty. Pass --dest-id or set MACRO_PCA_SHEET_ID.")
    chosen = resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} Agent 6 tabs + heatmaps + {len(chart_specs)} charts via {chosen} -> {dest_id}", flush=True)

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

    # Google Sheets API fallback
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

    # gsheets CLI fallback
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
# 9. MAIN PIPELINE ORCHESTRATOR
# =============================================================================


def main() -> None:
    parser = argparse.ArgumentParser(description="Agent 6: Macro-Driven PCA Factor Regression & Cross-Asset Forecast")
    parser.add_argument("--agent2-id", default=DEFAULT_AGENT2_ID, help="Agent 2 Preprocessed Data Google Sheet ID")
    parser.add_argument("--agent3-id", default=DEFAULT_AGENT3_ID, help="Agent 3 Data Exploration Google Sheet ID")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Agent 6 Destination Google Sheet ID")
    parser.add_argument("--proc-dir", default=str(BASE_DIR / "data" / "processed"), help="Local Agent 2 CSV directory")
    parser.add_argument("--expl-dir", default=str(BASE_DIR / "data" / "exploration"), help="Local Agent 3 CSV directory")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "macro_pca"), help="Output directory for Agent 6")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Use existing local Agent 2 & Agent 3 CSVs")
    parser.add_argument("--skip-upload", action="store_true", help="Save local CSVs & JSON without uploading to Sheets")
    args = parser.parse_args()

    proc_dir = Path(args.proc_dir)
    expl_dir = Path(args.expl_dir)
    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    pre_df, rat_df, ml_df, sc_df, load_df = load_inputs(
        proc_dir, expl_dir, args.agent2_id, args.agent3_id, args.skip_fetch, args.backend
    )
    print(f"[2/6] Building aligned monthly & quarterly Macro-PCA panels ({len(load_df)} assets in L)...", flush=True)
    monthly_panel, quarterly_panel, m_asset_ret = build_macro_pca_panels(pre_df, rat_df, ml_df, sc_df, load_df)
    print(
        f"  Monthly panel: {len(monthly_panel)} months ({monthly_panel.index[0]:%Y-%m} to {monthly_panel.index[-1]:%Y-%m}) | "
        f"Quarterly panel: {len(quarterly_panel)} quarters",
        flush=True,
    )

    eq1_cols = ["gM_minus_gY", "d_Fiscal_GDP", "d_Trade_GDP"]
    eq1_labels = ["g_M - g_Y (Excess Liq)", "Delta (G-T)/GDP (Fiscal)", "Delta (X-M)/GDP (Trade)"]

    eq2_cols = ["d_pi_CPI", "d_r_real", "d_CapEx_GDP"]
    eq2_labels = ["Delta pi (CPI YoY)", "Delta r_real (DFII10)", "Delta (CapEx/GDP)"]

    print("[3/6] Estimating Equations 1 & 2 (OLS + Newey-West HAC, Structural, Predictive, Robustness & Quarterly)...", flush=True)
    models: dict[str, dict[str, Any]] = {}
    # Monthly Structural
    models["M1A_Monthly_Struct"] = fit_ols_hac(
        monthly_panel["dPC1"].to_numpy(),
        monthly_panel[eq1_cols].to_numpy(),
        eq1_labels,
        "M1A_Monthly_Struct",
        "dPC1_t = a1 + b11(gM-gY)_t + b12*d((G-T)/GDP)_t + b13*d((X-M)/GDP)_t",
    )
    models["M2A_Monthly_Struct"] = fit_ols_hac(
        monthly_panel["dPC2"].to_numpy(),
        monthly_panel[eq2_cols].to_numpy(),
        eq2_labels,
        "M2A_Monthly_Struct",
        "dPC2_t = a2 + b21*d(pi)_t + b22*d(r_real_DFII10)_t + b23*d(CapEx/GDP)_t",
    )
    # Monthly Direct Predictive (t -> t+1, strictly causal)
    models["M1B_Monthly_Pred"] = fit_ols_hac(
        monthly_panel["dPC1"].to_numpy()[1:],
        monthly_panel[eq1_cols].to_numpy()[:-1],
        eq1_labels,
        "M1B_Monthly_Pred",
        "dPC1_{t+1} = a1 + b11(gM-gY)_t + b12*d((G-T)/GDP)_t + b13*d((X-M)/GDP)_t",
    )
    models["M2B_Monthly_Pred"] = fit_ols_hac(
        monthly_panel["dPC2"].to_numpy()[1:],
        monthly_panel[eq2_cols].to_numpy()[:-1],
        eq2_labels,
        "M2B_Monthly_Pred",
        "dPC2_{t+1} = a2 + b21*d(pi)_t + b22*d(r_real_DFII10)_t + b23*d(CapEx/GDP)_t",
    )
    # Robustness Checks for Eq 2: Cleveland Fed Real Rate & PPIACO Inflation
    models["M2C_Robust_ClevReal"] = fit_ols_hac(
        monthly_panel["dPC2"].to_numpy(),
        monthly_panel[["d_pi_CPI", "d_r_real_clev", "d_CapEx_GDP"]].to_numpy(),
        ["Delta pi (CPI YoY)", "Delta r_real (Cleveland Fed)", "Delta (CapEx/GDP)"],
        "M2C_Robust_ClevReal",
        "dPC2_t = a2 + b21*d(pi_CPI)_t + b22*d(REAINTRATREARAT10Y)_t + b23*d(CapEx/GDP)_t",
    )
    models["M2D_Robust_PPI"] = fit_ols_hac(
        monthly_panel["dPC2"].to_numpy(),
        monthly_panel[["d_pi_PPI", "d_r_real", "d_CapEx_GDP"]].to_numpy(),
        ["Delta pi (PPI YoY)", "Delta r_real (DFII10)", "Delta (CapEx/GDP)"],
        "M2D_Robust_PPI",
        "dPC2_t = a2 + b21*d(pi_PPI)_t + b22*d(r_real_DFII10)_t + b23*d(CapEx/GDP)_t",
    )
    # Quarterly Structural (native GDP/GDPC1/PNFI cadence)
    models["M1Q_Quarterly_Struct"] = fit_ols_hac(
        quarterly_panel["dPC1"].to_numpy(),
        quarterly_panel[eq1_cols].to_numpy(),
        eq1_labels,
        "M1Q_Quarterly_Struct",
        "[Quarterly] dPC1_q = a1 + b11(gM-gY)_q + b12*d((G-T)/GDP)_q + b13*d((X-M)/GDP)_q",
    )
    models["M2Q_Quarterly_Struct"] = fit_ols_hac(
        quarterly_panel["dPC2"].to_numpy(),
        quarterly_panel[eq2_cols].to_numpy(),
        eq2_labels,
        "M2Q_Quarterly_Struct",
        "[Quarterly] dPC2_q = a2 + b21*d(pi)_q + b22*d(r_real_DFII10)_q + b23*d(CapEx/GDP)_q",
    )

    for mid in ("M1A_Monthly_Struct", "M2A_Monthly_Struct", "M1B_Monthly_Pred", "M2B_Monthly_Pred", "M1Q_Quarterly_Struct", "M2Q_Quarterly_Struct"):
        m = models[mid]
        print(f"  {mid:22s}: R2={m['r2']*100:5.2f}%, AdjR2={m['adj_r2']*100:5.2f}%, F={m['f_stat']:6.2f} (p={m['f_pval']:.4f})", flush=True)

    # Strictly causal expanding-window walk-forward OOS
    print("[4/6] Running strictly causal expanding-window OOS walk-forward backtest & Step 3 return reconstruction...", flush=True)
    oos_res = run_expanding_oos_walkforward(monthly_panel, m_asset_ret, load_df, eq1_cols, eq2_cols, min_train=60)
    oos_sum = oos_res["summary"]
    print(
        f"  OOS ({oos_sum['n_oos_months']}m): PC1 Hit={oos_sum['pc1_oos_hit_pct']:.1f}%, "
        f"PC2 Hit={oos_sum['pc2_oos_hit_pct']:.1f}%, Mean Rank IC={oos_sum['mean_rank_ic']:+.4f}, "
        f"L/S Ann={oos_sum['ls_stats'].get('ann_ret', 0):+.2f}% (Sharpe={oos_sum['ls_stats'].get('sharpe', 0):+.2f})",
        flush=True,
    )

    # Next-Month Factor Forecasts (t -> t+1)
    # 1) Direct Predictive Model evaluated at latest observable month T
    x1_latest = monthly_panel[eq1_cols].iloc[-1].to_numpy(dtype=np.float64)
    x2_latest = monthly_panel[eq2_cols].iloc[-1].to_numpy(dtype=np.float64)
    pc1_pred = float(np.r_[1.0, x1_latest] @ models["M1B_Monthly_Pred"]["beta"])
    pc2_pred = float(np.r_[1.0, x2_latest] @ models["M2B_Monthly_Pred"]["beta"])

    # 2) Structural Model evaluated at AR(1) 1-month-ahead macro projections
    x1_proj = np.array([ar1_one_step_forecast(monthly_panel[c].to_numpy())[0] for c in eq1_cols], dtype=np.float64)
    x2_proj = np.array([ar1_one_step_forecast(monthly_panel[c].to_numpy())[0] for c in eq2_cols], dtype=np.float64)
    pc1_struct_ar1 = float(np.r_[1.0, x1_proj] @ models["M1A_Monthly_Struct"]["beta"])
    pc2_struct_ar1 = float(np.r_[1.0, x2_proj] @ models["M2A_Monthly_Struct"]["beta"])

    # 3) Composite Next-Month Factor Forecast (50/50 Direct Predictive + Structural AR(1))
    pc1_comp = 0.5 * pc1_pred + 0.5 * pc1_struct_ar1
    pc2_comp = 0.5 * pc2_pred + 0.5 * pc2_struct_ar1

    pc1_regime = "Risk-On Expansion" if pc1_comp > 0.25 else ("Risk-Off Contraction" if pc1_comp < -0.25 else "Neutral Growth")
    pc2_regime = "Rising Rates / Hawkish" if pc2_comp > 0.25 else ("Falling Rates / Dovish" if pc2_comp < -0.25 else "Stable Rates")
    if pc1_comp >= 0 and pc2_comp <= 0:
        macro_stance = "Goldilocks Risk-On (Equities & Duration Supported)"
    elif pc1_comp >= 0 and pc2_comp > 0:
        macro_stance = "Reflationary Growth (Cyclicals & Commodities > Long Bonds)"
    elif pc1_comp < 0 and pc2_comp > 0:
        macro_stance = "Stagflation / Tightening (USD & Cash > Equities & Bonds)"
    else:
        macro_stance = "Deflationary Risk-Off (Long Treasuries & Gold > Equities)"

    forecast_meta = {
        "pc1_pred": pc1_pred,
        "pc1_struct_ar1": pc1_struct_ar1,
        "pc1_composite": pc1_comp,
        "pc1_regime": pc1_regime,
        "pc2_pred": pc2_pred,
        "pc2_struct_ar1": pc2_struct_ar1,
        "pc2_composite": pc2_comp,
        "pc2_regime": pc2_regime,
        "macro_stance": macro_stance,
    }

    # Step 3: Reconstruct 40-Asset Expected Returns R_hat = L1 * PC1_hat + L2 * PC2_hat
    forecasts_df = reconstruct_asset_returns(
        load_df, pc1_comp, pc2_comp, per_asset_stats=oos_res["per_asset_stats"], include_drift=True
    )
    scenario_df, scen_meta = build_scenario_stress_matrix(
        load_df, models["M1A_Monthly_Struct"], models["M2A_Monthly_Struct"]
    )

    # Assemble Macro_Factor_TimeSeries DataFrame
    ts_df = pd.DataFrame(
        {
            "Month": [dt.strftime("%Y-%m") for dt in monthly_panel.index],
            "Date": [dt.strftime("%Y-%m-%d") for dt in monthly_panel.index],
            "Trading_Days": monthly_panel["Trading_Days"].to_numpy(dtype=int),
            "Actual_dPC1": monthly_panel["dPC1"].to_numpy(),
            "Fitted_dPC1": models["M1A_Monthly_Struct"]["yhat"],
            "OOS_Pred_dPC1": oos_res["oos_pc1_hat"],
            "Cum_Actual_PC1": np.cumsum(monthly_panel["dPC1"].to_numpy()),
            "Cum_Fitted_PC1": np.cumsum(models["M1A_Monthly_Struct"]["yhat"]),
            "Actual_dPC2": monthly_panel["dPC2"].to_numpy(),
            "Fitted_dPC2": models["M2A_Monthly_Struct"]["yhat"],
            "OOS_Pred_dPC2": oos_res["oos_pc2_hat"],
            "Cum_Actual_PC2": np.cumsum(monthly_panel["dPC2"].to_numpy()),
            "Cum_Fitted_PC2": np.cumsum(models["M2A_Monthly_Struct"]["yhat"]),
            "gM_minus_gY_Pct": monthly_panel["gM_minus_gY"].to_numpy(),
            "g_M_M2_YoY_Pct": monthly_panel["g_M"].to_numpy(),
            "g_Y_RealGDP_YoY_Pct": monthly_panel["g_Y"].to_numpy(),
            "Fiscal_Def_PctGDP": monthly_panel["Fiscal_Def_GDP"].to_numpy(),
            "d_Fiscal_Def_PctGDP": monthly_panel["d_Fiscal_GDP"].to_numpy(),
            "Trade_Bal_PctGDP": monthly_panel["Trade_Bal_GDP"].to_numpy(),
            "d_Trade_Bal_PctGDP": monthly_panel["d_Trade_GDP"].to_numpy(),
            "CPI_YoY_Pct": monthly_panel["pi_CPI"].to_numpy(),
            "d_CPI_YoY_Pct": monthly_panel["d_pi_CPI"].to_numpy(),
            "PPI_YoY_Pct": monthly_panel["pi_PPI"].to_numpy(),
            "Real_10Y_DFII10_Pct": monthly_panel["DFII10"].to_numpy(),
            "d_Real_10Y_DFII10": monthly_panel["d_r_real"].to_numpy(),
            "Real_10Y_ClevFed_Pct": monthly_panel["REAINTRATREARAT10Y"].to_numpy(),
            "CapEx_PctGDP": monthly_panel["CapEx_GDP"].to_numpy(),
            "d_CapEx_PctGDP": monthly_panel["d_CapEx_GDP"].to_numpy(),
        }
    )

    # Save all 7 CSV artifacts + compact mobile JSON
    print(f"[5/6] Saving 7 analytical CSV tabs & mobile JSON to {out_dir}...", flush=True)
    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_reg = out_dir / "Regression_Diagnostics.csv"
    p_ts = out_dir / "Macro_Factor_TimeSeries.csv"
    p_fcst = out_dir / "Asset_Return_Forecasts.csv"
    p_scen = out_dir / "Scenario_Stress_Matrix.csv"
    p_oos = out_dir / "OOS_WalkForward_Backtest.csv"
    p_json = out_dir / "macro_pca.json"

    exec_rows = build_executive_summary(
        args.agent2_id, args.agent3_id, args.dest_id, monthly_panel, quarterly_panel, models, forecast_meta, forecasts_df, oos_res
    )
    dash_rows, dash_meta = build_visual_dashboard_sheet(monthly_panel, models, forecasts_df, oos_res)
    reg_rows = build_regression_diagnostics_sheet(models)

    save_rows_csv(exec_rows, p_exec)
    save_rows_csv(dash_rows, p_dash)
    save_rows_csv(reg_rows, p_reg)
    save_clean_csv(ts_df, p_ts, decimals=4)
    save_clean_csv(forecasts_df, p_fcst, decimals=4)
    save_clean_csv(scenario_df, p_scen, decimals=3)
    save_clean_csv(oos_res["oos_df"], p_oos, decimals=4)
    build_mobile_json(monthly_panel, models, forecast_meta, forecasts_df, scenario_df, scen_meta, oos_res, p_json)

    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, False),
        ("Regression_Diagnostics", p_reg, False, True),
        ("Macro_Factor_TimeSeries", p_ts, True, False),
        ("Asset_Return_Forecasts", p_fcst, True, False),
        ("Scenario_Stress_Matrix", p_scen, True, False),
        ("OOS_WalkForward_Backtest", p_oos, True, False),
    ]

    tab_rows_map: dict[str, list[list[str]]] = {}
    total_cells = 0
    print("\n=== AGENT 6 OUTPUT SUMMARY ===")
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        nr = len(r_all)
        nc = max((len(r) for r in r_all), default=0)
        total_cells += nr * nc
        print(f"  {tname:28s}: {nr:4d} rows x {nc:2d} cols ({nr * nc:6,d} cells)")
    print(f"  Total Cells Across {len(tab_specs)} Tabs   : {total_cells:,} (limit: 10,000,000)")
    print(f"  Next-Month Composite Signal : dPC1_hat={pc1_comp:+.3f} ({pc1_regime}) | dPC2_hat={pc2_comp:+.3f} ({pc2_regime})")
    print(f"  Macro Regime Stance         : {macro_stance}")

    color_scales = build_color_scale_specs(tab_rows_map)
    chart_specs = build_chart_specs(dash_meta)
    print(f"  Planned Heatmap Scales      : {len(color_scales)} | Native Charts: {len(chart_specs)}")

    if not args.skip_upload:
        publish_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
        print("\n[DONE] Agent 6 Macro-PCA Regression & Forecasts published to Google Sheets!")
    else:
        print("\n[DONE] Agent 6 local analysis complete (--skip-upload specified).")


if __name__ == "__main__":
    main()
