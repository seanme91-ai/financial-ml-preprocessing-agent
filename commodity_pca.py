"""
Institutional Commodity PCA & Systemic Regime Pipeline (Agent 4):
Consumes Agent 2's cleaned commodity outputs (`2. Preprocessed Data`: tabs
`Preprocessed_Data`, `Cross_Asset_Ratios`, and `ML_Ready_Dataset`) and runs
four separate PCA analyses + strictly causal Rolling PCA Commodity Systemic Regimes:
  1) PCA 1: Commodity Level Prices (11 daily spot/futures levels)
  2) PCA 2: Commodity Returns (11 stationary 1-day log returns — Primary Systemic Regime)
  3) PCA 3: Commodity Price Ratios (9 pure commodity-to-commodity valuation ratios)
  4) PCA 4: Commodity Price Ratio Returns (9 stationary 1-day log ratio returns)

Publishes 10 formatted analytical & visual tabs (including `Visual_Dashboard` with
10 native Google Sheets charts and heatmap color scales) to:
`4. Data Exploration - Commodity PCA` (Sheet ID: COMMODITY_PCA_SHEET_ID).

Usage:
    py commodity_pca.py --source-id <AGENT2_SHEET_ID> --dest-id <AGENT4_SHEET_ID>
    py commodity_pca.py --skip-fetch --skip-upload        # Offline local run from data/processed/
    py commodity_pca.py --skip-fetch --backend webapp     # Chained GitHub Actions run after Agent 2
    py commodity_pca.py --backend gsheets                 # Standalone local run via gsheets CLI

Requires:
    Python 3.11+, pandas, numpy, and either:
      - Google Apps Script Web App bridge (APPS_SCRIPT_URL + APPS_SCRIPT_TOKEN),
      - Google Sheets API service account (GOOGLE_SERVICE_ACCOUNT_JSON), or
      - Authenticated `gsheets` CLI on PATH (local Antigravity environment).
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
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd

BASE_DIR = Path(__file__).resolve().parent


def load_dotenv(env_path: Path) -> None:
    """Load simple KEY=VALUE pairs from a local .env file without overriding existing env vars."""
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
DEFAULT_DEST_ID = (os.environ.get("COMMODITY_PCA_SHEET_ID") or "").strip()

# =============================================================================
# 1. COMMODITY UNIVERSE METADATA (4 PANELS)
# =============================================================================

# Panel 1 & 2: 15 Daily-Traded Commodities
# (level_col, ret_col, display_name, sector, slug)
COMMODITY_SPECS: list[tuple[str, str, str, str, str]] = [
    ("Gold (USD/oz)", "ret1d_gold", "Gold", "Precious Metals", "gold"),
    ("Silver (USD/oz)", "ret1d_silver", "Silver", "Precious Metals", "silver"),
    ("WTI Crude (USD/bbl)", "ret1d_wti", "WTI Crude", "Energy (Crude)", "wti"),
    ("Brent Crude (USD/bbl)", "ret1d_brent", "Brent Crude", "Energy (Crude)", "brent"),
    ("Copper (USD/lb)", "ret1d_copper", "Copper", "Industrial Metals", "copper"),
    ("Natural Gas (USD/MMBtu)", "ret1d_natgas", "Natural Gas", "Energy (Gas)", "natgas"),
    ("RBOB Gasoline (USD/gal)", "ret1d_rbob", "RBOB Gasoline", "Energy (Refined)", "rbob"),
    ("Heating Oil (USD/gal)", "ret1d_heating_oil", "Heating Oil", "Energy (Refined)", "heating_oil"),
    ("Wheat (USc/bu)", "ret1d_wheat", "Wheat", "Agriculture (Grains)", "wheat"),
    ("Corn (USc/bu)", "ret1d_corn", "Corn", "Agriculture (Grains)", "corn"),
    ("Soybeans (USc/bu)", "ret1d_soybeans", "Soybeans", "Agriculture (Grains)", "soybeans"),
    ("Soybean Oil (USc/lb)", "ret1d_soyoil", "Soybean Oil", "Agriculture (Soy Complex)", "soyoil"),
    ("Soybean Meal (USD/st)", "ret1d_soymeal", "Soybean Meal", "Agriculture (Soy Complex)", "soymeal"),
    ("Coffee (USc/lb)", "ret1d_coffee", "Coffee", "Agriculture (Softs)", "coffee"),
    ("Sugar (USc/lb)", "ret1d_sugar", "Sugar", "Agriculture (Softs)", "sugar"),
]

# Panel 3 & 4: 13 Pure Commodity-to-Commodity Price Ratios
# (ratio_col, num_ret_col, den_ret_col, display_name, category, slug, orientation_sign)
# orientation_sign > 0 means rising ratio = cyclical/reflationary risk-on; < 0 = safe-haven defensive
RATIO_SPECS: list[tuple[str, str, str, str, str, str, float]] = [
    ("Gold_Silver_Ratio", "ret1d_gold", "ret1d_silver", "Gold / Silver", "Precious Metals RV", "gold_silver", -1.0),
    ("Copper_Gold_Ratio", "ret1d_copper", "ret1d_gold", "Copper / Gold", "Industrial vs Safe-Haven", "copper_gold", 1.0),
    ("WTI_Gold_Ratio", "ret1d_wti", "ret1d_gold", "WTI / Gold", "Energy vs Safe-Haven", "wti_gold", 1.0),
    ("Brent_WTI_Ratio", "ret1d_brent", "ret1d_wti", "Brent / WTI", "Crude Benchmark Spread", "brent_wti", 0.0),
    ("WTI_NatGas_Ratio", "ret1d_wti", "ret1d_natgas", "WTI / NatGas", "Energy BTU Parity", "wti_natgas", 0.5),
    ("RBOB_WTI_Ratio", "ret1d_rbob", "ret1d_wti", "RBOB / WTI", "Refining Crack RV", "rbob_wti", 0.5),
    ("HeatingOil_WTI_Ratio", "ret1d_heating_oil", "ret1d_wti", "Heating Oil / WTI", "Refining Crack RV", "ho_wti", 0.5),
    ("RBOB_HeatingOil_Ratio", "ret1d_rbob", "ret1d_heating_oil", "RBOB / Heating Oil", "Refined Fuel Seasonality", "rbob_ho", 0.0),
    ("Copper_WTI_Ratio", "ret1d_copper", "ret1d_wti", "Copper / WTI", "Industrial vs Fossil Cost", "copper_wti", 0.0),
    ("Soybeans_Corn_Ratio", "ret1d_soybeans", "ret1d_corn", "Soybeans / Corn", "US Planting Acreage RV", "soy_corn", 0.0),
    ("Wheat_Corn_Ratio", "ret1d_wheat", "ret1d_corn", "Wheat / Corn", "Food vs Feed Grain RV", "wheat_corn", 0.0),
    ("SoyOil_SoyMeal_Ratio", "ret1d_soyoil", "ret1d_soymeal", "SoyOil / SoyMeal", "Soy Complex Biofuel vs Feed", "soyoil_soymeal", 0.0),
    ("Coffee_Sugar_Ratio", "ret1d_coffee", "ret1d_sugar", "Coffee / Sugar", "Softs Relative Supply", "coffee_sugar", 0.0),
]

SUBHEADER_TOKENS = {
    "Metric",
    "Panel",
    "Sensitivity_Case",
    "Tab_Name",
    "Component",
    "Asset",
    "Ratio",
    "Year",
    "Rank",
    "Date",
}


# =============================================================================
# 2. FORMATTING, I/O & BACKEND UTILITIES
# =============================================================================


def fmt_num(val: float, decimals: int = 4) -> Any:
    if val is None or (isinstance(val, float) and (math.isnan(val) or math.isinf(val))):
        return ""
    return round(float(val), decimals)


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


def normalize_rect(rows: list[list[Any]]) -> list[list[Any]]:
    max_w = max((len(r) for r in rows), default=1)
    return [r + [""] * (max_w - len(r)) for r in rows]


def fetch_sheet_tab_to_csv(source_id: str, tab_name: str, out_csv: Path, backend: str) -> None:
    """Fetch a full tab from Agent 2's Google Sheet (`2. Preprocessed Data`) into a local CSV."""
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
            total = int(res.get("total_rows", len(all_rows)))
            start_row += len(rows)
            if start_row > total:
                break
        save_rows_csv(all_rows, out_csv)
        print(f"  Fetched {tab_name:22s}: {len(all_rows):5d} rows (webapp)")
    elif backend == "api":
        service = build_sheets_service()
        res = service.spreadsheets().values().get(spreadsheetId=source_id, range=f"'{tab_name}'").execute()
        rows = res.get("values", [])
        save_rows_csv(rows, out_csv)
        print(f"  Fetched {tab_name:22s}: {len(rows):5d} rows (api)")
    else:
        run_cmd(["gsheets", "readonly", "export", source_id, str(out_csv), "--format", "csv", "--sheet", tab_name])
        n_rows = sum(1 for _ in out_csv.open("r", encoding="utf-8"))
        print(f"  Fetched {tab_name:22s}: {n_rows:5d} rows (gsheets export)")


def fetch_agent2_tabs(source_id: str, processed_dir: Path, backend: str = "auto") -> None:
    chosen = resolve_backend(backend)
    print(f"[1/6] Fetching Agent 2 commodity source tabs from Google Sheet ({chosen}): {source_id}")
    for tab in ("Preprocessed_Data", "Cross_Asset_Ratios", "ML_Ready_Dataset"):
        fetch_sheet_tab_to_csv(source_id, tab, processed_dir / f"{tab}.csv", chosen)


# =============================================================================
# 3. STATISTICAL ENGINE: FULL-SAMPLE PCA & STRICTLY CAUSAL ROLLING PCA
# =============================================================================


def standardize_matrix(X: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    mu = np.mean(X, axis=0)
    sd = np.std(X, axis=0, ddof=1)
    sd_safe = np.where(sd > 1e-12, sd, 1.0)
    Z = (X - mu) / sd_safe
    return Z, mu, sd_safe


def winsorize_z(Z: np.ndarray, clip: float = 5.0) -> np.ndarray:
    return np.clip(Z, -clip, clip)


def run_parallel_analysis(n: int, p: int, n_sims: int = 200, seed: int = 42) -> np.ndarray:
    """Horn's Parallel Analysis (95th percentile eigenvalues under iid Gaussian null)."""
    rng = np.random.default_rng(seed)
    sim_evals = np.zeros((n_sims, p), dtype=np.float64)
    for s in range(n_sims):
        G = rng.standard_normal((n, p))
        R_sim = np.corrcoef(G, rowvar=False)
        ev = np.linalg.eigvalsh(R_sim)[::-1]
        sim_evals[s] = np.clip(ev, 0.0, None)
    return np.percentile(sim_evals, 95, axis=0)


def top_loading_summary(load_vec: np.ndarray, labels: list[str], sign: int = 1, k: int = 4, thresh: float = 0.15) -> str:
    items = [(labels[i], float(load_vec[i])) for i in range(len(labels)) if (load_vec[i] * sign) >= thresh]
    items.sort(key=lambda t: abs(t[1]), reverse=True)
    if not items:
        return f"None (|r| < {thresh:.2f})"
    return "; ".join(f"{name} ({val:+.2f})" for name, val in items[:k])


def infer_commodity_theme(load_vec: np.ndarray, labels: list[str], categories: list[str], panel_kind: str) -> str:
    """Generate a concise, domain-grounded economic label for a commodity principal component."""
    abs_l = np.abs(load_vec)
    order = np.argsort(abs_l)[::-1]
    top_names = [labels[i] for i in order[:3] if abs_l[i] >= 0.30]
    top_cats = [categories[i] for i in order[:4] if abs_l[i] >= 0.30]

    if not top_names:
        return "Residual / Idiosyncratic"

    if panel_kind in ("levels", "returns"):
        # Check broad-based commodity factor (>= half of commodities loading with same sign >= 0.35)
        n_pos = int(np.sum(load_vec >= 0.35))
        n_neg = int(np.sum(load_vec <= -0.35))
        if max(n_pos, n_neg) >= max(6, len(labels) // 2):
            return "Broad Commodity Supercycle (Levels)" if panel_kind == "levels" else "Broad Commodity Risk-On / Reflation"
        has_energy = any("Energy" in c for c in top_cats[:3])
        has_precious = any("Precious" in c for c in top_cats[:3])
        has_soy = any("Soy Complex" in c for c in top_cats[:3])
        has_grains = any("Grains" in c or "Soy Complex" in c for c in top_cats[:3])
        has_softs = any("Softs" in c for c in top_cats[:3])
        has_ind = any("Industrial" in c for c in top_cats[:3])
        if labels[order[0]] == "Natural Gas" and abs_l[order[0]] >= 0.65:
            return "Natural Gas Idiosyncratic / Weather"
        if has_precious and not has_grains and not has_energy:
            return "Precious Metals (Gold / Silver)"
        if has_energy and has_precious and (load_vec[order[0]] * load_vec[order[1]] < 0):
            return "Energy vs Precious Metals Rotation"
        if has_energy and not has_grains:
            return "Petroleum & Refined Energy Complex (WTI / Brent / RBOB / HO)"
        if has_soy and not has_energy and not has_precious:
            return "Agriculture Grains & Soy Complex (Soy / Oil / Meal / Corn)"
        if has_grains and not has_energy and not has_precious:
            return "Agriculture Grains (Corn / Wheat / Soy)"
        if has_softs and not has_grains and not has_energy:
            return "Soft Commodities (Coffee / Sugar)"
        if has_precious and has_ind:
            return "Precious & Industrial Metals"
        if has_grains and has_softs:
            return "Broad Agriculture & Softs"
        return f"Cross-Sector ({', '.join(top_names[:2])})"

    # Ratios / Ratio Returns panels
    top_set = set(top_names[:3])
    if {"RBOB / WTI", "Heating Oil / WTI"} & top_set:
        return "Refining Crack Margin Axis (RBOB & Heating Oil / WTI)"
    if "RBOB / Heating Oil" in top_names[:2]:
        return "Refined Fuel Seasonality (RBOB / Heating Oil)"
    if "SoyOil / SoyMeal" in top_names[:2]:
        return "Soy Complex Crush Share (SoyOil / SoyMeal)"
    if {"Copper / Gold", "WTI / Gold"} & top_set and ("Gold / Silver" in top_set or "Copper / WTI" in top_set):
        return "Cyclical Commodities vs Gold (Reflation RV)"
    if {"WTI / Gold", "Copper / WTI", "WTI / NatGas"} & top_set and len({"WTI / Gold", "Copper / WTI", "WTI / NatGas"} & top_set) >= 2:
        return "Crude Oil Relative Valuation Axis"
    if {"Soybeans / Corn", "Wheat / Corn"} & top_set:
        return "Grains Relative Value (Corn / Wheat / Soy)"
    if "Brent / WTI" in top_names[:2]:
        return "Crude Benchmark Spread (Brent vs WTI)"
    if "WTI / NatGas" in top_names[:2]:
        return "Oil-to-Gas BTU Energy Parity"
    if "Gold / Silver" in top_names[:2]:
        return "Precious Metals Risk-Aversion (Gold/Silver)"
    if "Coffee / Sugar" in top_names[:2]:
        return "Softs Relative Supply (Coffee / Sugar)"
    return f"Relative Value ({', '.join(top_names[:2])})"


def run_full_pca(
    Z: np.ndarray,
    dates: pd.Series,
    labels: list[str],
    categories: list[str],
    panel_kind: str,
    orient_weights: np.ndarray,
    pa_sims: int = 200,
) -> dict[str, Any]:
    """Correlation-matrix PCA with deterministic economic polarity, Horn PA95, and Marchenko-Pastur RMT."""
    n, p = Z.shape
    R = np.corrcoef(Z, rowvar=False)
    R = 0.5 * (R + R.T)
    np.fill_diagonal(R, 1.0)

    evals_asc, evecs_asc = np.linalg.eigh(R)
    evals = np.clip(evals_asc[::-1], 0.0, None)
    evecs = evecs_asc[:, ::-1].copy()

    # Deterministic sign orientation:
    # PC1 aligned to economic basket orient_weights; PC2..p aligned so dominant absolute loading > 0.
    if float(np.dot(evecs[:, 0], orient_weights)) < 0.0:
        evecs[:, 0] *= -1.0
    for k in range(1, p):
        dom = int(np.argmax(np.abs(evecs[:, k])))
        if evecs[dom, k] < 0.0:
            evecs[:, k] *= -1.0

    total_ev = float(np.sum(evals))
    var_exp = evals / total_ev if total_ev > 0 else np.zeros(p)
    cum_var = np.cumsum(var_exp)

    loadings = evecs * np.sqrt(evals)[None, :]
    contrib_pct = 100.0 * (evecs ** 2)
    eff_part = 1.0 / np.maximum(np.sum(evecs ** 4, axis=0), 1e-12)

    pa95 = run_parallel_analysis(n, p, n_sims=pa_sims, seed=42)
    mp_upper = (1.0 + math.sqrt(p / n)) ** 2
    mp_lower = (1.0 - math.sqrt(p / n)) ** 2

    kaiser_k = int(np.sum(evals > 1.0))
    pa_k = int(np.sum(evals > pa95))
    mp_k = int(np.sum(evals > mp_upper))
    num_rank = int(np.sum(evals > 1e-6))

    nz_p = var_exp[var_exp > 1e-12]
    eff_rank = float(np.exp(-np.sum(nz_p * np.log(nz_p))))

    # Standardized unit-variance PC scores (mask exact zero-eigenvalue nullspace cleanly)
    raw_scores = Z @ evecs
    std_scores = np.zeros_like(raw_scores)
    for k in range(p):
        if evals[k] > 1e-8:
            std_scores[:, k] = raw_scores[:, k] / math.sqrt(float(evals[k]))

    n_scores = min(5, p)
    scores_df = pd.DataFrame({"Date": dates.values})
    for k in range(n_scores):
        scores_df[f"PC{k + 1}"] = std_scores[:, k]

    themes = [infer_commodity_theme(loadings[:, k], labels, categories, panel_kind) for k in range(p)]

    return {
        "n": n,
        "p": p,
        "num_rank": num_rank,
        "corr": R,
        "evals": evals,
        "evecs": evecs,
        "loadings": loadings,
        "contrib_pct": contrib_pct,
        "eff_part": eff_part,
        "var_exp_pct": 100.0 * var_exp,
        "cum_var_pct": 100.0 * cum_var,
        "pa95": pa95,
        "mp_upper": mp_upper,
        "mp_lower": mp_lower,
        "kaiser_k": kaiser_k,
        "pa_k": pa_k,
        "mp_k": mp_k,
        "eff_rank": eff_rank,
        "ar1": float(100.0 * cum_var[0]),
        "ar2": float(100.0 * cum_var[min(1, p - 1)]),
        "ar3": float(100.0 * cum_var[min(2, p - 1)]),
        "ar5": float(100.0 * cum_var[min(4, p - 1)]),
        "themes": themes,
        "scores_df": scores_df,
    }


def run_rolling_commodity_pca(
    X_raw: np.ndarray,
    dates: pd.Series,
    labels: list[str],
    anchor_evecs: np.ndarray,
    orient_weights: np.ndarray,
    window: int = 252,
    fast_window: int = 63,
    regime_ar_k: int = 3,
) -> dict[str, Any]:
    """
    Strictly causal trailing Rolling PCA (252d slow + 63d fast, zero lookahead).
    Computes Absorption Ratios (AR1, AR2, AR3, AR5), Causal 252d AR_k Z-Score,
    Effective Rank, Subspace Drift, full PC1 loadings, cross-sector coupling,
    and Commodity Systemic Regime classification.
    """
    n, p = X_raw.shape
    n_roll = n - window + 1
    if n_roll <= 0:
        raise ValueError(f"Insufficient rows ({n}) for rolling window {window}.")

    roll_dates = dates.iloc[window - 1 :].reset_index(drop=True)
    mp_upper_slow = (1.0 + math.sqrt(p / window)) ** 2

    pc_var_pct = np.zeros((n_roll, min(5, p)), dtype=np.float64)
    ar1 = np.zeros(n_roll, dtype=np.float64)
    ar2 = np.zeros(n_roll, dtype=np.float64)
    ar3 = np.zeros(n_roll, dtype=np.float64)
    ar5 = np.zeros(n_roll, dtype=np.float64)
    eff_rank = np.zeros(n_roll, dtype=np.float64)
    kaiser_cnt = np.zeros(n_roll, dtype=np.int32)
    mp_cnt = np.zeros(n_roll, dtype=np.int32)
    pc1_drift_21d = np.full(n_roll, np.nan, dtype=np.float64)

    pc1_loadings_all = np.zeros((n_roll, p), dtype=np.float64)
    pc1_evecs_all = np.zeros((n_roll, p), dtype=np.float64)
    pc2_loadings_all = np.zeros((n_roll, p), dtype=np.float64)

    pc1_var_fast = np.zeros(n_roll, dtype=np.float64)
    ar3_fast = np.zeros(n_roll, dtype=np.float64)
    ar5_fast = np.zeros(n_roll, dtype=np.float64)

    prev_v1 = anchor_evecs[:, 0].copy()
    prev_v2 = anchor_evecs[:, 1].copy()

    for idx in range(n_roll):
        end = idx + window
        W_slow = X_raw[end - window : end]
        std_s = np.std(W_slow, axis=0, ddof=1)
        mean_s = np.mean(W_slow, axis=0)
        std_safe = np.where(std_s > 1e-12, std_s, 1.0)
        Zs = (W_slow - mean_s) / std_safe
        Rs = (Zs.T @ Zs) / (window - 1)
        Rs = 0.5 * (Rs + Rs.T)
        np.fill_diagonal(Rs, 1.0)

        ev_asc, ec_asc = np.linalg.eigh(Rs)
        ev = np.clip(ev_asc[::-1], 0.0, None)
        ec = ec_asc[:, ::-1]

        total_ev = float(np.sum(ev))
        vexp = ev / total_ev if total_ev > 0 else np.zeros(p)

        n_track = min(5, p)
        pc_var_pct[idx, :n_track] = 100.0 * vexp[:n_track]
        ar1[idx] = 100.0 * vexp[0]
        ar2[idx] = 100.0 * float(np.sum(vexp[: min(2, p)]))
        ar3[idx] = 100.0 * float(np.sum(vexp[: min(3, p)]))
        ar5[idx] = 100.0 * float(np.sum(vexp[: min(5, p)]))
        nz = vexp[vexp > 1e-12]
        eff_rank[idx] = float(np.exp(-np.sum(nz * np.log(nz))))
        kaiser_cnt[idx] = int(np.sum(ev > 1.0))
        mp_cnt[idx] = int(np.sum(ev > mp_upper_slow))

        # Polarity alignment using economic anchor basket, falling back to prior-day dot continuity
        v1 = ec[:, 0].copy()
        proj = float(np.dot(v1, orient_weights))
        if abs(proj) >= 0.08:
            if proj < 0.0:
                v1 *= -1.0
        elif float(np.dot(v1, prev_v1)) < 0.0:
            v1 *= -1.0

        v2 = ec[:, 1].copy()
        if float(np.dot(v2, prev_v2)) < 0.0:
            v2 *= -1.0

        prev_v1 = v1
        prev_v2 = v2
        pc1_evecs_all[idx] = v1
        pc1_loadings_all[idx] = v1 * math.sqrt(float(ev[0]))
        pc2_loadings_all[idx] = v2 * math.sqrt(float(ev[1]))

        if idx >= 21:
            cos_sim = abs(float(np.dot(v1, pc1_evecs_all[idx - 21])))
            pc1_drift_21d[idx] = max(0.0, 1.0 - min(1.0, cos_sim))

        # Fast (63d) strictly causal window
        W_fast = X_raw[end - fast_window : end]
        std_f = np.std(W_fast, axis=0, ddof=1)
        mean_f = np.mean(W_fast, axis=0)
        std_fs = np.where(std_f > 1e-12, std_f, 1.0)
        Zf = (W_fast - mean_f) / std_fs
        Rf = (Zf.T @ Zf) / (fast_window - 1)
        Rf = 0.5 * (Rf + Rf.T)
        np.fill_diagonal(Rf, 1.0)
        ev_f = np.clip(np.linalg.eigvalsh(Rf)[::-1], 0.0, None)
        tot_f = float(np.sum(ev_f))
        if tot_f > 0:
            pc1_var_fast[idx] = 100.0 * float(ev_f[0]) / tot_f
            ar3_fast[idx] = 100.0 * float(np.sum(ev_f[: min(3, p)])) / tot_f
            ar5_fast[idx] = 100.0 * float(np.sum(ev_f[: min(5, p)])) / tot_f

    # Strictly causal 252d rolling Z-score of primary Absorption Ratio (AR3 for p=9..11 commodity panels)
    ar_primary = pd.Series(ar3 if regime_ar_k == 3 else ar5)
    ar_mean = ar_primary.rolling(window=252, min_periods=126).mean()
    ar_std = ar_primary.rolling(window=252, min_periods=126).std(ddof=1)
    ar_z252 = (ar_primary - ar_mean) / ar_std.replace(0.0, np.nan)

    def label_regime(z_val: float) -> str:
        if pd.isna(z_val):
            return "Warmup"
        if z_val >= 1.5:
            return "Crisis / High-Coupling"
        if z_val >= 0.75:
            return "Elevated Coupling"
        if z_val <= -1.0:
            return "Dispersed / Low-Coupling"
        return "Normal"

    regimes = [label_regime(v) for v in ar_z252]

    dyn_data: dict[str, Any] = {
        "Date": roll_dates.values,
        "PC1_Var_Pct": pc_var_pct[:, 0],
        "PC2_Var_Pct": pc_var_pct[:, 1],
        "PC3_Var_Pct": pc_var_pct[:, 2],
        "PC4_Var_Pct": pc_var_pct[:, 3],
        "PC5_Var_Pct": pc_var_pct[:, 4],
        "Absorption_Ratio_Top1": ar1,
        "Absorption_Ratio_Top2": ar2,
        "Absorption_Ratio_Top3": ar3,
        "Absorption_Ratio_Top5": ar5,
        "AR3_Causal_Z252": ar_z252.values,
        "Effective_Rank_Entropy": eff_rank,
        "Kaiser_Factors_Count": kaiser_cnt,
        "MP_Signal_Factors_Count": mp_cnt,
        "PC1_Subspace_Drift_21d": pc1_drift_21d,
        "Fast63d_PC1_Var_Pct": pc1_var_fast,
        "Fast63d_AR3": ar3_fast,
        "Fast63d_AR5": ar5_fast,
    }
    for i, lbl in enumerate(labels):
        safe_lbl = lbl.replace(" / ", "_").replace(" ", "_").replace("/", "_")
        dyn_data[f"PC1_Load_{safe_lbl}"] = pc1_loadings_all[:, i]

    # Commodity cross-sector structural coupling gauges (when primary commodity labels present)
    if "WTI Crude" in labels and "Gold" in labels:
        dyn_data["Energy_Metals_PC1_Product"] = (
            pc1_loadings_all[:, labels.index("WTI Crude")] * pc1_loadings_all[:, labels.index("Gold")]
        )
    if "Copper" in labels and "Gold" in labels:
        dyn_data["Copper_Gold_PC1_Spread"] = (
            pc1_loadings_all[:, labels.index("Copper")] - pc1_loadings_all[:, labels.index("Gold")]
        )
    if "WTI Crude" in labels and "Corn" in labels:
        dyn_data["Energy_Ag_PC1_Product"] = (
            pc1_loadings_all[:, labels.index("WTI Crude")] * pc1_loadings_all[:, labels.index("Corn")]
        )
    dyn_data["Commodity_Systemic_Regime"] = regimes
    dyn_df = pd.DataFrame(dyn_data)

    # Top 12 non-overlapping historical systemic fragility peaks (min 126 trading days apart)
    stress_peaks: list[dict[str, Any]] = []
    ar_work = (ar3 if regime_ar_k == 3 else ar5).copy()
    for _ in range(12):
        best_i = int(np.argmax(ar_work))
        if ar_work[best_i] <= 0:
            break
        stress_peaks.append(
            {
                "Date": str(roll_dates.iloc[best_i]),
                "AR3_252d": float(ar3[best_i]),
                "AR5_252d": float(ar5[best_i]),
                "PC1_Var_252d": float(pc_var_pct[best_i, 0]),
                "AR3_Z252": float(ar_z252.iloc[best_i]) if pd.notna(ar_z252.iloc[best_i]) else np.nan,
                "Eff_Rank": float(eff_rank[best_i]),
                "Fast63d_AR3": float(ar3_fast[best_i]),
                "Energy_Metals_Prod": float(dyn_data["Energy_Metals_PC1_Product"][best_i])
                if "Energy_Metals_PC1_Product" in dyn_data
                else np.nan,
                "Regime": regimes[best_i],
            }
        )
        lo = max(0, best_i - 126)
        hi = min(n_roll, best_i + 127)
        ar_work[lo:hi] = -1.0
    stress_peaks.sort(key=lambda d: d["AR3_252d"], reverse=True)

    return {
        "window": window,
        "fast_window": fast_window,
        "mp_upper_slow": mp_upper_slow,
        "dynamics_df": dyn_df,
        "roll_dates": roll_dates,
        "pc1_loadings_all": pc1_loadings_all,
        "pc2_loadings_all": pc2_loadings_all,
        "stress_peaks": stress_peaks,
    }


# =============================================================================
# 4. SENSITIVITY BENCHMARKS
# =============================================================================


def run_commodity_sensitivities(
    ret_df: pd.DataFrame,
    rat_df: pd.DataFrame,
    rat_ret_df: pd.DataFrame,
    cross_df: pd.DataFrame,
) -> list[dict[str, Any]]:
    """Run 6 robustness & universe sensitivities across winsorization, spreads, collinearity, and modern regime."""
    out: list[dict[str, Any]] = []

    def eval_case(name: str, sub: pd.DataFrame, notes: str, winsor: bool = False) -> None:
        X = sub.to_numpy(dtype=np.float64)
        n, p = X.shape
        Z, _, _ = standardize_matrix(X)
        if winsor:
            Z = winsorize_z(Z, clip=5.0)
        R = np.corrcoef(Z, rowvar=False)
        R = 0.5 * (R + R.T)
        ev = np.clip(np.linalg.eigvalsh(R)[::-1], 0.0, None)
        vexp = ev / np.sum(ev)
        cum = np.cumsum(vexp)
        mp_up = (1.0 + math.sqrt(p / n)) ** 2
        nz = vexp[vexp > 1e-12]
        eff_r = float(np.exp(-np.sum(nz * np.log(nz))))
        out.append(
            {
                "Sensitivity_Case": name,
                "Rows_N": n,
                "Features_P": p,
                "Num_Rank": int(np.sum(ev > 1e-6)),
                "PC1_Var_Pct": fmt_num(100.0 * vexp[0], 2),
                "Top3_AR3_Pct": fmt_num(100.0 * cum[min(2, p - 1)], 2),
                "Top5_AR5_Pct": fmt_num(100.0 * cum[min(4, p - 1)], 2),
                "Kaiser_GT1": int(np.sum(ev > 1.0)),
                "MP_Signals": int(np.sum(ev > mp_up)),
                "Effective_Rank": fmt_num(eff_r, 2),
                "Notes": notes,
            }
        )

    ret_cols = [s[1] for s in COMMODITY_SPECS]
    rat_cols = [s[0] for s in RATIO_SPECS]
    rat_ret_cols = [f"ratio_ret1d_{s[5]}" for s in RATIO_SPECS]

    n_comm = len(ret_cols)
    n_rat = len(rat_cols)

    eval_case(
        f"A. Commodity Returns ({n_comm}) — Winsorized (+/-5 sigma)",
        ret_df[ret_cols],
        "Tests robustness to Natural Gas / Grains futures expiry-roll jumps & COVID oil outliers",
        winsor=True,
    )
    eval_case(
        f"B. Commodity Returns ex-NatGas ({n_comm - 1} Core Macro Commodities)",
        ret_df[[c for c in ret_cols if c != "ret1d_natgas"]],
        "Removes idiosyncratic US Henry Hub Natural Gas weather/storage volatility",
    )
    eval_case(
        f"C. Commodity Returns ({n_comm}) — Modern Post-2019 Regime (2019-2026)",
        ret_df.loc[ret_df["Date"] >= "2019-01-01", ret_cols],
        "COVID shock + 2022 inflation surge + Middle East energy / gold supercycle regime",
    )
    add_spreads = [c for c in ("Brent_WTI_Spread", "Crack_321_Spread", "Soybean_Crush_Spread") if c in cross_df.columns]
    if add_spreads:
        sub_sp = cross_df[["Date"] + rat_cols + add_spreads].dropna()
        eval_case(
            f"D. Commodity Ratios + Additive Margin Spreads ({len(rat_cols) + len(add_spreads)} Features)",
            sub_sp[rat_cols + add_spreads],
            f"Tests sensitivity to adding additive USD spreads ({', '.join(add_spreads)}) alongside ratios",
        )
    dep_ratio_rets = {"ratio_ret1d_copper_wti", "ratio_ret1d_rbob_ho"}
    indep_rat_rets = [c for c in rat_ret_cols if c not in dep_ratio_rets]
    eval_case(
        f"E. Full-Rank Commodity Ratio Returns ({len(indep_rat_rets)} Independent Ratios)",
        rat_ret_df[indep_rat_rets],
        f"Removes exact log-return identities ln(Copper/WTI) & ln(RBOB/HO) (exact full rank {len(indep_rat_rets)}/{len(indep_rat_rets)})",
    )
    eval_case(
        f"F. Commodity Ratio Returns ({n_rat}) — Winsorized (+/-5 sigma)",
        rat_ret_df[rat_ret_cols],
        "Controls for extreme Brent/WTI, crack & WTI/Gold spread shock days around 2020 oil collapse",
        winsor=True,
    )
    return out


# =============================================================================
# 5. SHEET TABLE BUILDERS (10 TABS)
# =============================================================================


def build_executive_summary(
    source_id: str,
    dest_id: str,
    panels: dict[str, dict[str, Any]],
    sens_rows: list[dict[str, Any]],
) -> list[list[Any]]:
    rows: list[list[Any]] = []
    p_ret = panels["returns"]
    latest_ret = p_ret["roll"]["dynamics_df"].iloc[-1]
    peak0 = p_ret["roll"]["stress_peaks"][0] if p_ret["roll"]["stress_peaks"] else {}

    rows.append(["SECTION 1: AGENT 4 COMMODITY PCA — RUN METADATA & FOUR-PANEL ARCHITECTURE"])
    rows.append(["Metric", "Value", "Details / Methodology", "Status"])
    n_comm = len(COMMODITY_SPECS)
    n_rat = len(RATIO_SPECS)
    meta_items = [
        ("Agent Role", "Agent 4: Commodity PCA & Systemic Regime Pipeline", "Runs 4 separate PCA models (Levels, Returns, Price Ratios, Ratio Returns) + Strictly Causal Rolling PCA Regimes", "Active"),
        ("Source Google Sheet ID (Agent 2)", source_id, f"Tabs: Preprocessed_Data, Cross_Asset_Ratios, ML_Ready_Dataset ({n_comm} commodities & {n_rat} pure ratios)", "Verified"),
        ("Destination Google Sheet ID (Agent 4)", dest_id, "4. Data Exploration - Commodity PCA (10 tabs incl. Visual_Dashboard, color scales & 12 charts)", "Published"),
        ("Commodity Universe (Panels 1 & 2)", f"{n_comm} Daily-Traded Commodities", "Precious (Gold, Silver), Energy (WTI, Brent, NatGas, RBOB Gasoline, Heating Oil), Industrial (Copper), Grains & Soy Complex (Wheat, Corn, Soybeans, Soybean Oil, Soybean Meal), Softs (Coffee, Sugar)", "Clean"),
        ("Commodity Ratio Universe (Panels 3 & 4)", f"{n_rat} Pure Commodity-to-Commodity Ratios", "Gold/Silver, Copper/Gold, WTI/Gold, Brent/WTI, WTI/NatGas, RBOB/WTI, Heating Oil/WTI, RBOB/Heating Oil, Copper/WTI, Soybeans/Corn, Wheat/Corn, SoyOil/SoyMeal, Coffee/Sugar", "Clean"),
        ("Primary Systemic Regime Benchmark", "Panel 2: Commodity Returns (252d & 63d Causal Rolling PCA)", f"Latest ({latest_ret['Date']}): {latest_ret['Commodity_Systemic_Regime']} | AR3={latest_ret['Absorption_Ratio_Top3']:.2f}% (Z252={latest_ret['AR3_Causal_Z252']:+.2f}) | Fast63d AR3={latest_ret['Fast63d_AR3']:.2f}%", "Causal"),
        ("Historical Peak Commodity Coupling", f"{peak0.get('Date', '')}: AR3={peak0.get('AR3_252d', 0):.2f}% (PC1={peak0.get('PC1_Var_252d', 0):.2f}%)", "Non-overlapping 252d causal Absorption Ratio peak across ~19-year commodity history", "Audited"),
        ("Methodological Caveats", "Level Non-Stationarity & Ratio Algebraic Identities", f"Panel 1/3 (Levels/Ratios) capture long-term secular trends (non-stationary); Panel 2/4 capture stationary daily risk. In Panel 4, ln(Copper/WTI) and ln(RBOB/HO) are exact linear combinations => rank {n_rat - 2}/{n_rat} (Sensitivity E).", "Documented"),
    ]
    for it in meta_items:
        rows.append(list(it))

    rows.append([])
    rows.append(["SECTION 2: FOUR-PANEL COMMODITY PCA SIDE-BY-SIDE COMPARISON & LATEST REGIME"])
    rows.append(
        [
            "Panel",
            "Data_Type",
            "Rows_N",
            "Sample_Range",
            "Features_P",
            "Num_Rank",
            "PC1_Var_Pct",
            "Top3_AR3_Pct",
            "Top5_AR5_Pct",
            "Eff_Rank",
            "PA95_Signals",
            "MP_Signals",
            "Latest_252d_AR3",
            "Latest_AR3_Z252",
            "Latest_63d_AR3",
            "Latest_Systemic_Regime",
            "Primary_PC1_Theme",
        ]
    )
    panel_order = [
        ("levels", "1. Commodity Level Prices", "Non-Stationary Levels"),
        ("returns", "2. Commodity Returns (Primary)", "Stationary 1d Log Returns"),
        ("ratios", "3. Commodity Price Ratios", "Valuation Ratio Levels"),
        ("ratio_returns", "4. Commodity Ratio Returns", "Stationary 1d Log Ratio Ret"),
    ]
    for key, title, dtype in panel_order:
        pinfo = panels[key]
        pca = pinfo["pca"]
        rd = pinfo["roll"]["dynamics_df"].iloc[-1]
        dates = pinfo["dates"]
        rows.append(
            [
                title,
                dtype,
                pca["n"],
                f"{dates.iloc[0]} to {dates.iloc[-1]}",
                pca["p"],
                pca["num_rank"],
                fmt_num(pca["ar1"], 2),
                fmt_num(pca["ar3"], 2),
                fmt_num(pca["ar5"], 2),
                fmt_num(pca["eff_rank"], 2),
                pca["pa_k"],
                pca["mp_k"],
                fmt_num(rd["Absorption_Ratio_Top3"], 2),
                fmt_num(rd["AR3_Causal_Z252"], 2),
                fmt_num(rd["Fast63d_AR3"], 2),
                rd["Commodity_Systemic_Regime"],
                pca["themes"][0],
            ]
        )

    rows.append([])
    rows.append(["SECTION 3: ROBUSTNESS & SENSITIVITY BENCHMARK ACROSS ALTERNATIVE SPECIFICATIONS"])
    sens_headers = [
        "Sensitivity_Case",
        "Rows_N",
        "Features_P",
        "Num_Rank",
        "PC1_Var_Pct",
        "Top3_AR3_Pct",
        "Top5_AR5_Pct",
        "Kaiser_GT1",
        "MP_Signals",
        "Effective_Rank",
        "Notes",
    ]
    rows.append(sens_headers)
    for sr in sens_rows:
        rows.append([sr[h] for h in sens_headers])

    rows.append([])
    rows.append(["SECTION 4: WORKBOOK TAB DIRECTORY & USAGE GUIDE"])
    rows.append(["Tab_Name", "Granularity", "Primary Contents", "Recommended Usage"])
    tab_guide = [
        ("Executive_Summary", "4-Panel Overview", "Metadata, 4-panel PCA & latest regime comparison, 6 robustness sensitivities, tab dictionary", "Start here for high-level comparison across Levels, Returns, Ratios & Ratio Returns"),
        ("Visual_Dashboard", "12 Native Charts", "Scree plots (4 panels), 4-panel variance bar chart, Rolling AR3 & Fragility Z-score, Returns & Level Prices PC1 loadings (WTI/Gold/Copper/Corn), cross-panel AR3, Cumulative Returns PC1-PC3, Level Prices Lvl_PC1-Lvl_PC3 scores, Level vs Return PC1 profile", "Executive visual gallery of all 4 commodity PCA models & systemic regime"),
        ("PCA1_Level_Prices", f"{n_comm} Commodities (Levels)", f"Scree + PA95/MP, Correlation Loadings heatmap, Eigenvectors, % Contributions, {n_comm}x{n_comm} Level Correlation Matrix", "Secular inflation supercycle & long-term price cointegration structure"),
        ("PCA2_Commodity_Returns", f"{n_comm} Commodities (Returns)", f"Scree + PA95/MP, Correlation Loadings heatmap, Eigenvectors, % Contributions, {n_comm}x{n_comm} Return Correlation Matrix", "Primary stationary daily commodity risk drivers & eigenportfolios"),
        ("PCA3_Price_Ratios", f"{n_rat} Ratios (Levels)", f"Scree + PA95/MP, Correlation Loadings heatmap, Eigenvectors, % Contributions, {n_rat}x{n_rat} Ratio Level Correlation Matrix", "Structural cross-commodity relative valuation regimes"),
        ("PCA4_Ratio_Returns", f"{n_rat} Ratios (1d Log Ret)", f"Scree + PA95/MP, Correlation Loadings heatmap, Eigenvectors, % Contributions, {n_rat}x{n_rat} Ratio Return Correlation Matrix", "Stationary daily spread-rotation & relative-value shock factors"),
        ("PCA_Scores_Levels_Returns", "~5,030 Days x 10 PCs", "Daily standardized PC1-PC5 scores for Commodity Level Prices and Commodity Returns", "Time-series factor attribution & trend/momentum visualization"),
        ("PCA_Scores_Ratios", "~5,030 Days x 10 PCs", "Daily standardized PC1-PC5 scores for Commodity Price Ratios and Ratio Returns", "Relative-value factor momentum & cross-sector rotation tracking"),
        ("Commodity_Systemic_Regime", f"~4,780 Days x {24 + n_comm} Metrics", f"Strictly causal 252d & 63d Rolling PCA for Commodity Returns + side-by-side Ratio Returns & Levels regimes + all {n_comm} PC1 loadings + Energy/Metals/Ag coupling", "Zero-lookahead commodity risk-regime monitor safe for live allocation / ML"),
        ("Regime_Snapshots_and_Peaks", "Annual + Beta Audits + Peaks", f"Annual regime table (2008-2026), Year-end & latest PC1 loading heatmaps ({n_comm} Returns & {n_rat} Ratio Returns), Top 12 historical commodity coupling peaks", "Track secular beta rotation (e.g., Gold vs WTI/Copper coupling flips)"),
    ]
    for tg in tab_guide:
        rows.append(list(tg))

    return normalize_rect(rows)


def build_single_pca_tab(
    panel_title: str,
    entity_col_name: str,
    labels: list[str],
    slugs: list[str],
    categories: list[str],
    pca_res: dict[str, Any],
) -> list[list[Any]]:
    """Build a complete 5-section analytical PCA tab (Scree, Loadings, Eigenvectors, % Contrib, Corr Matrix)."""
    rows: list[list[Any]] = []
    p = len(labels)
    evals = pca_res["evals"]
    var_pct = pca_res["var_exp_pct"]
    cum_pct = pca_res["cum_var_pct"]
    pa95 = pca_res["pa95"]
    mp_up = pca_res["mp_upper"]
    eff_part = pca_res["eff_part"]
    loadings = pca_res["loadings"]
    evecs = pca_res["evecs"]
    contrib = pca_res["contrib_pct"]
    themes = pca_res["themes"]
    R = pca_res["corr"]

    # SECTION 1: Scree Table
    rows.append([f"SECTION 1: {panel_title.upper()} — PCA SCREE TABLE, HORN PARALLEL ANALYSIS & MARCHENKO-PASTUR RMT ({p} COMPONENTS)"])
    rows.append(
        [
            "Component",
            "Eigenvalue",
            "Variance_Explained_Pct",
            "Cumulative_Variance_Pct",
            "Kaiser_Keep_GT1",
            "Parallel_Analysis_95th",
            "PA_Keep",
            "MP_Upper_Bound",
            "MP_Signal",
            "Eff_Participation_Ratio",
            "Top_Positive_Loadings",
            "Top_Negative_Loadings",
            "Economic_Theme",
        ]
    )
    for k in range(p):
        rows.append(
            [
                f"PC{k + 1}",
                fmt_num(evals[k], 4),
                fmt_num(var_pct[k], 3),
                fmt_num(cum_pct[k], 3),
                "Yes" if evals[k] > 1.0 else "No",
                fmt_num(pa95[k], 4),
                "Yes" if evals[k] > pa95[k] else "No",
                fmt_num(mp_up, 4),
                "Signal" if evals[k] > mp_up else "Noise",
                fmt_num(eff_part[k], 2),
                top_loading_summary(loadings[:, k], labels, sign=1, k=4),
                top_loading_summary(loadings[:, k], labels, sign=-1, k=4),
                themes[k],
            ]
        )

    rows.append([])
    # SECTION 2: Correlation Loadings Matrix (all PCs) & Reconstruction R2
    rows.append([f"SECTION 2: CORRELATION LOADINGS MATRIX (L = V * sqrt(lambda), PC1..PC{p}) & RECONSTRUCTION R2"])
    rows.append(
        [entity_col_name, "Slug", "Sector_Category"]
        + [f"PC{k + 1}" for k in range(p)]
        + ["R2_Top3_PCs", "R2_Top5_PCs", "Primary_PC", "Primary_Loading"]
    )
    for i in range(p):
        r2_3 = float(np.sum(loadings[i, : min(3, p)] ** 2))
        r2_5 = float(np.sum(loadings[i, : min(5, p)] ** 2))
        dom_k = int(np.argmax(np.abs(loadings[i])))
        rows.append(
            [labels[i], slugs[i], categories[i]]
            + [fmt_num(loadings[i, k], 4) for k in range(p)]
            + [fmt_num(r2_3, 4), fmt_num(r2_5, 4), f"PC{dom_k + 1}", fmt_num(loadings[i, dom_k], 4)]
        )

    rows.append([])
    # SECTION 3: Unit-Norm Eigenvector Weights
    rows.append([f"SECTION 3: ORTHONORMAL EIGENVECTOR WEIGHTS (EIGENPORTFOLIOS, sum(v^2)=1, PC1..PC{p})"])
    rows.append([entity_col_name, "Slug", "Sector_Category"] + [f"PC{k + 1}_Weight" for k in range(p)])
    for i in range(p):
        rows.append([labels[i], slugs[i], categories[i]] + [fmt_num(evecs[i, k], 4) for k in range(p)])

    rows.append([])
    # SECTION 4: Percentage Variance Contribution
    rows.append([f"SECTION 4: VARIANCE CONTRIBUTION TO EACH PC (100 * v_ij^2, columns sum to 100%, PC1..PC{p})"])
    rows.append([entity_col_name, "Slug", "Sector_Category"] + [f"PC{k + 1}_Contrib_Pct" for k in range(p)])
    for i in range(p):
        rows.append([labels[i], slugs[i], categories[i]] + [fmt_num(contrib[i, k], 2) for k in range(p)])

    rows.append([])
    # SECTION 5: Full Pearson Correlation Matrix
    rows.append([f"SECTION 5: FULL {p}x{p} PEARSON CORRELATION MATRIX ({panel_title.upper()})"])
    rows.append([entity_col_name, "Sector_Category"] + labels)
    for i in range(p):
        rows.append([labels[i], categories[i]] + [fmt_num(R[i, j], 4) for j in range(p)])

    return normalize_rect(rows)


def build_combined_scores_df(
    df_a: pd.DataFrame, prefix_a: str, df_b: pd.DataFrame, prefix_b: str
) -> pd.DataFrame:
    a = df_a.rename(columns={c: f"{prefix_a}_{c}" for c in df_a.columns if c != "Date"})
    b = df_b.rename(columns={c: f"{prefix_b}_{c}" for c in df_b.columns if c != "Date"})
    merged = pd.merge(a, b, on="Date", how="outer").sort_values("Date").reset_index(drop=True)
    return merged


def build_combined_regime_df(panels: dict[str, dict[str, Any]]) -> pd.DataFrame:
    """
    Combine Primary Commodity Returns strictly causal Rolling PCA dynamics with
    side-by-side Ratio Returns, Price Ratios, and Level Prices systemic regime columns.
    """
    base = panels["returns"]["roll"]["dynamics_df"].copy()

    # Merge complementary regimes aligned by Date
    rr = panels["ratio_returns"]["roll"]["dynamics_df"][
        ["Date", "Absorption_Ratio_Top3", "AR3_Causal_Z252", "Fast63d_AR3", "Commodity_Systemic_Regime"]
    ].rename(
        columns={
            "Absorption_Ratio_Top3": "RatioRet_AR3_252d",
            "AR3_Causal_Z252": "RatioRet_AR3_Z252",
            "Fast63d_AR3": "RatioRet_Fast63d_AR3",
            "Commodity_Systemic_Regime": "RatioRet_Systemic_Regime",
        }
    )
    lv = panels["levels"]["roll"]["dynamics_df"][
        [
            "Date",
            "Absorption_Ratio_Top3",
            "AR3_Causal_Z252",
            "PC1_Load_WTI_Crude",
            "PC1_Load_Gold",
            "PC1_Load_Copper",
            "PC1_Load_Corn",
            "Commodity_Systemic_Regime",
        ]
    ].rename(
        columns={
            "Absorption_Ratio_Top3": "Levels_AR3_252d",
            "AR3_Causal_Z252": "Levels_AR3_Z252",
            "PC1_Load_WTI_Crude": "Lvl_PC1_Load_WTI_Crude",
            "PC1_Load_Gold": "Lvl_PC1_Load_Gold",
            "PC1_Load_Copper": "Lvl_PC1_Load_Copper",
            "PC1_Load_Corn": "Lvl_PC1_Load_Corn",
            "Commodity_Systemic_Regime": "Levels_Systemic_Regime",
        }
    )
    rt = panels["ratios"]["roll"]["dynamics_df"][
        ["Date", "Absorption_Ratio_Top3", "Commodity_Systemic_Regime"]
    ].rename(
        columns={
            "Absorption_Ratio_Top3": "Ratios_AR3_252d",
            "Commodity_Systemic_Regime": "Ratios_Systemic_Regime",
        }
    )

    out = base.merge(rr, on="Date", how="left").merge(lv, on="Date", how="left").merge(rt, on="Date", how="left")
    return out


def build_regime_snapshots_sheet(panels: dict[str, dict[str, Any]]) -> list[list[Any]]:
    rows: list[list[Any]] = []
    ret_roll = panels["returns"]["roll"]
    dyn_df = ret_roll["dynamics_df"].copy()
    dyn_df["_Year"] = pd.to_datetime(dyn_df["Date"]).dt.year
    pc1_ret_all = ret_roll["pc1_loadings_all"]
    comm_labels = [s[2] for s in COMMODITY_SPECS]
    comm_sectors = [s[3] for s in COMMODITY_SPECS]

    # SECTION 1: Annual Commodity Systemic Regime Summary (Returns 252d Causal)
    rows.append(["SECTION 1: ANNUAL COMMODITY SYSTEMIC REGIME SUMMARY (RETURNS 252-DAY CAUSAL ROLLING PCA, 2008-2026)"])
    rows.append(
        [
            "Year",
            "Trading_Days",
            "Avg_PC1_Var_Pct",
            "Avg_AR3_Pct",
            "Max_AR3_Pct",
            "Avg_AR5_Pct",
            "Avg_Eff_Rank",
            "Avg_Kaiser_K",
            "Avg_MP_Signals",
            "Avg_PC1_Drift_21d",
            "Avg_WTI_PC1_Load",
            "Avg_Gold_PC1_Load",
            "Avg_Copper_PC1_Load",
            "Avg_Energy_Metals_Prod",
            "Crisis_Days_Count",
            "Dominant_Regime",
        ]
    )
    for yr, grp in dyn_df.groupby("_Year"):
        dom_reg = grp["Commodity_Systemic_Regime"].value_counts().index[0]
        crisis_d = int((grp["Commodity_Systemic_Regime"] == "Crisis / High-Coupling").sum())
        rows.append(
            [
                int(yr),
                int(len(grp)),
                fmt_num(grp["PC1_Var_Pct"].mean(), 2),
                fmt_num(grp["Absorption_Ratio_Top3"].mean(), 2),
                fmt_num(grp["Absorption_Ratio_Top3"].max(), 2),
                fmt_num(grp["Absorption_Ratio_Top5"].mean(), 2),
                fmt_num(grp["Effective_Rank_Entropy"].mean(), 2),
                fmt_num(grp["Kaiser_Factors_Count"].mean(), 2),
                fmt_num(grp["MP_Signal_Factors_Count"].mean(), 2),
                fmt_num(grp["PC1_Subspace_Drift_21d"].mean(), 4),
                fmt_num(grp["PC1_Load_WTI_Crude"].mean(), 3),
                fmt_num(grp["PC1_Load_Gold"].mean(), 3),
                fmt_num(grp["PC1_Load_Copper"].mean(), 3),
                fmt_num(grp["Energy_Metals_PC1_Product"].mean(), 3),
                crisis_d,
                dom_reg,
            ]
        )

    rows.append([])
    # SECTION 2: Year-End & Latest PC1 Loadings Across All 11 Commodity Returns
    years = sorted(dyn_df["_Year"].unique().tolist())
    yr_last_idx = {yr: int(dyn_df.index[dyn_df["_Year"] == yr][-1]) for yr in years}
    rows.append(["SECTION 2: YEAR-END & LATEST 252D ROLLING PC1 LOADINGS — 11 COMMODITY RETURNS (BETA STABILITY AUDIT)"])
    rows.append(
        ["Asset", "Sector"]
        + [f"YE_{yr}" for yr in years]
        + ["Hist_Mean", "Hist_Std", "Hist_Min", "Hist_Max", "Latest_Date_Val"]
    )
    for i in range(len(comm_labels)):
        ser = pc1_ret_all[:, i]
        rows.append(
            [comm_labels[i], comm_sectors[i]]
            + [fmt_num(pc1_ret_all[yr_last_idx[yr], i], 3) for yr in years]
            + [
                fmt_num(float(np.mean(ser)), 3),
                fmt_num(float(np.std(ser, ddof=1)), 3),
                fmt_num(float(np.min(ser)), 3),
                fmt_num(float(np.max(ser)), 3),
                fmt_num(float(ser[-1]), 3),
            ]
        )

    rows.append([])
    # SECTION 3: Year-End & Latest PC1 Loadings Across All 9 Commodity Ratio Returns
    rr_roll = panels["ratio_returns"]["roll"]
    rr_dyn = rr_roll["dynamics_df"].copy()
    rr_dyn["_Year"] = pd.to_datetime(rr_dyn["Date"]).dt.year
    rr_years = sorted(rr_dyn["_Year"].unique().tolist())
    rr_yr_last = {yr: int(rr_dyn.index[rr_dyn["_Year"] == yr][-1]) for yr in rr_years}
    pc1_rr_all = rr_roll["pc1_loadings_all"]
    rat_labels = [s[3] for s in RATIO_SPECS]
    rat_cats = [s[4] for s in RATIO_SPECS]

    rows.append(["SECTION 3: YEAR-END & LATEST 252D ROLLING PC1 LOADINGS — 9 COMMODITY RATIO RETURNS"])
    rows.append(
        ["Ratio", "Category"]
        + [f"YE_{yr}" for yr in rr_years]
        + ["Hist_Mean", "Hist_Std", "Hist_Min", "Hist_Max", "Latest_Date_Val"]
    )
    for i in range(len(rat_labels)):
        ser = pc1_rr_all[:, i]
        rows.append(
            [rat_labels[i], rat_cats[i]]
            + [fmt_num(pc1_rr_all[rr_yr_last[yr], i], 3) for yr in rr_years]
            + [
                fmt_num(float(np.mean(ser)), 3),
                fmt_num(float(np.std(ser, ddof=1)), 3),
                fmt_num(float(np.min(ser)), 3),
                fmt_num(float(np.max(ser)), 3),
                fmt_num(float(ser[-1]), 3),
            ]
        )

    rows.append([])
    # SECTION 4: Top 12 Historical Commodity Systemic Coupling Peaks
    rows.append(["SECTION 4: TOP 12 HISTORICAL COMMODITY SYSTEMIC COUPLING / FRAGILITY PEAKS (RETURNS 252D, >=126D APART)"])
    rows.append(
        [
            "Rank",
            "Peak_Date",
            "AR3_252d_Pct",
            "AR5_252d_Pct",
            "PC1_Var_252d_Pct",
            "AR3_Causal_Z252",
            "Eff_Rank_Entropy",
            "Fast63d_AR3_Pct",
            "Energy_Metals_PC1_Prod",
            "Commodity_Systemic_Regime",
        ]
    )
    for rk, pk in enumerate(ret_roll["stress_peaks"], start=1):
        rows.append(
            [
                rk,
                pk["Date"],
                fmt_num(pk["AR3_252d"], 2),
                fmt_num(pk["AR5_252d"], 2),
                fmt_num(pk["PC1_Var_252d"], 2),
                fmt_num(pk["AR3_Z252"], 2) if not math.isnan(pk["AR3_Z252"]) else "",
                fmt_num(pk["Eff_Rank"], 2),
                fmt_num(pk["Fast63d_AR3"], 2),
                fmt_num(pk["Energy_Metals_Prod"], 3) if not math.isnan(pk["Energy_Metals_Prod"]) else "",
                pk["Regime"],
            ]
        )

    return normalize_rect(rows)


def build_visual_dashboard_sheet(
    panels: dict[str, dict[str, Any]],
    combined_regime_df: pd.DataFrame,
) -> tuple[list[list[Any]], dict[str, Any]]:
    """
    Build Visual_Dashboard tab:
      - Left canvas (Cols A-U, Rows 1-125): clean 2-col x 6-row executive chart gallery (12 charts)
      - Right helper data area (Cols W-BB): weekly-sampled rolling series (Returns & Levels),
        cumulative Return PC trends, direct Level Prices Lvl_PC1-Lvl_PC3 scores, and
        4-panel summary / PC1 loading profile tables powering all 12 native charts smoothly.
    """
    # Weekly sample (every 5th trading day + final row) for crisp fast-rendering time-series charts
    n_reg = len(combined_regime_df)
    w_idxs = list(range(0, n_reg, 5))
    if w_idxs[-1] != n_reg - 1:
        w_idxs.append(n_reg - 1)
    w_reg = combined_regime_df.iloc[w_idxs].reset_index(drop=True)

    # Weekly scores table: Cumulative Returns/Ratio-Returns PC1-PC3 + direct Level Prices Lvl_PC1-Lvl_PC3
    lvl_sc = panels["levels"]["pca"]["scores_df"][["Date", "PC1", "PC2", "PC3"]].rename(
        columns={"PC1": "Lvl_PC1", "PC2": "Lvl_PC2", "PC3": "Lvl_PC3"}
    )
    ret_sc = panels["returns"]["pca"]["scores_df"][["Date", "PC1", "PC2", "PC3"]].rename(
        columns={"PC1": "Ret_PC1", "PC2": "Ret_PC2", "PC3": "Ret_PC3"}
    )
    rr_sc = panels["ratio_returns"]["pca"]["scores_df"][["Date", "PC1", "PC2", "PC3"]].rename(
        columns={"PC1": "RR_PC1", "PC2": "RR_PC2", "PC3": "RR_PC3"}
    )
    sc_m = (
        ret_sc.merge(rr_sc, on="Date", how="inner")
        .merge(lvl_sc, on="Date", how="left")
        .sort_values("Date")
        .reset_index(drop=True)
    )
    for c in ("Ret_PC1", "Ret_PC2", "Ret_PC3", "RR_PC1", "RR_PC2", "RR_PC3"):
        sc_m[c] = sc_m[c].astype(float).cumsum()
    s_idxs = list(range(0, len(sc_m), 5))
    if s_idxs[-1] != len(sc_m) - 1:
        s_idxs.append(len(sc_m) - 1)
    w_sc = sc_m.iloc[s_idxs].reset_index(drop=True)

    n_comm = len(COMMODITY_SPECS)
    n_rat = len(RATIO_SPECS)

    # 4-panel variance summary table (4 rows)
    panel_comp_rows = [
        ["Panel", "PC1_Var_Pct", "AR3_Pct", "AR5_Pct"],
        [f"1. Level Prices ({n_comm})", fmt_num(panels["levels"]["pca"]["ar1"], 2), fmt_num(panels["levels"]["pca"]["ar3"], 2), fmt_num(panels["levels"]["pca"]["ar5"], 2)],
        [f"2. Returns ({n_comm})", fmt_num(panels["returns"]["pca"]["ar1"], 2), fmt_num(panels["returns"]["pca"]["ar3"], 2), fmt_num(panels["returns"]["pca"]["ar5"], 2)],
        [f"3. Price Ratios ({n_rat})", fmt_num(panels["ratios"]["pca"]["ar1"], 2), fmt_num(panels["ratios"]["pca"]["ar3"], 2), fmt_num(panels["ratios"]["pca"]["ar5"], 2)],
        [f"4. Ratio Returns ({n_rat})", fmt_num(panels["ratio_returns"]["pca"]["ar1"], 2), fmt_num(panels["ratio_returns"]["pca"]["ar3"], 2), fmt_num(panels["ratio_returns"]["pca"]["ar5"], 2)],
    ]

    # PC1 Loading comparison: Levels vs Returns across all commodities
    lvl_load1 = panels["levels"]["pca"]["loadings"][:, 0]
    ret_load1 = panels["returns"]["pca"]["loadings"][:, 0]
    load_comp_rows = [["Commodity", "Levels_PC1_Load", "Returns_PC1_Load"]]
    for i, sp in enumerate(COMMODITY_SPECS):
        load_comp_rows.append([sp[2], fmt_num(lvl_load1[i], 3), fmt_num(ret_load1[i], 3)])

    n_rows = max(130, len(w_reg) + 5, len(w_sc) + 5)
    n_cols = 54  # Cols 0..53 (A..BB)
    grid: list[list[Any]] = [[""] * n_cols for _ in range(n_rows)]

    latest_r = combined_regime_df.iloc[-1]
    grid[0][0] = "AGENT 4: COMMODITY PCA & SYSTEMIC REGIME VISUAL DASHBOARD (12 NATIVE CHARTS)"
    grid[1][0] = (
        f"Latest ({latest_r['Date']}): Commodity Regime = {latest_r['Commodity_Systemic_Regime']} | "
        f"Returns 252d AR3 = {latest_r['Absorption_Ratio_Top3']:.2f}% (Z = {latest_r['AR3_Causal_Z252']:+.2f}) | "
        f"Fast63d AR3 = {latest_r['Fast63d_AR3']:.2f}% | EffRank = {latest_r['Effective_Rank_Entropy']:.2f} / {n_comm}"
    )

    # Helper Block A (Cols 22..37): Weekly Rolling Systemic Regime + Returns & Levels PC1 Loadings
    grid[0][22] = "CHART HELPER A: WEEKLY ROLLING COMMODITY REGIME & LOADINGS (RETURNS + LEVELS)"
    hdr_a = [
        "Date",
        "PC1_Var_Pct",
        "AR3_252d_Pct",
        "Fast63d_AR3_Pct",
        "AR3_Z252",
        "Eff_Rank",
        "Ret_WTI_PC1",
        "Ret_Gold_PC1",
        "Ret_Copper_PC1",
        "Ret_Corn_PC1",
        "RatioRet_AR3",
        "Levels_AR3",
        "Lvl_WTI_PC1",
        "Lvl_Gold_PC1",
        "Lvl_Copper_PC1",
        "Lvl_Corn_PC1",
    ]
    for j, h in enumerate(hdr_a):
        grid[1][22 + j] = h
    for i, row in w_reg.iterrows():
        r_idx = 2 + int(i)
        grid[r_idx][22] = str(row["Date"])
        grid[r_idx][23] = fmt_num(row["PC1_Var_Pct"], 2)
        grid[r_idx][24] = fmt_num(row["Absorption_Ratio_Top3"], 2)
        grid[r_idx][25] = fmt_num(row["Fast63d_AR3"], 2)
        grid[r_idx][26] = fmt_num(row["AR3_Causal_Z252"], 2)
        grid[r_idx][27] = fmt_num(row["Effective_Rank_Entropy"], 2)
        grid[r_idx][28] = fmt_num(row["PC1_Load_WTI_Crude"], 3)
        grid[r_idx][29] = fmt_num(row["PC1_Load_Gold"], 3)
        grid[r_idx][30] = fmt_num(row["PC1_Load_Copper"], 3)
        grid[r_idx][31] = fmt_num(row["PC1_Load_Corn"], 3)
        grid[r_idx][32] = fmt_num(row["RatioRet_AR3_252d"], 2)
        grid[r_idx][33] = fmt_num(row["Levels_AR3_252d"], 2)
        grid[r_idx][34] = fmt_num(row["Lvl_PC1_Load_WTI_Crude"], 3)
        grid[r_idx][35] = fmt_num(row["Lvl_PC1_Load_Gold"], 3)
        grid[r_idx][36] = fmt_num(row["Lvl_PC1_Load_Copper"], 3)
        grid[r_idx][37] = fmt_num(row["Lvl_PC1_Load_Corn"], 3)

    # Helper Block B (Cols 39..48): Weekly Cumulative Returns PC1-PC3 + Direct Level Prices Lvl_PC1-Lvl_PC3
    grid[0][39] = "CHART HELPER B: CUMULATIVE RETURN PCs & LEVEL PRICES PC SCORES (WEEKLY)"
    hdr_b = [
        "Date",
        "Ret_Cum_PC1",
        "Ret_Cum_PC2",
        "Ret_Cum_PC3",
        "RR_Cum_PC1",
        "RR_Cum_PC2",
        "RR_Cum_PC3",
        "Lvl_PC1",
        "Lvl_PC2",
        "Lvl_PC3",
    ]
    for j, h in enumerate(hdr_b):
        grid[1][39 + j] = h
    for i, row in w_sc.iterrows():
        r_idx = 2 + int(i)
        grid[r_idx][39] = str(row["Date"])
        grid[r_idx][40] = fmt_num(row["Ret_PC1"], 2)
        grid[r_idx][41] = fmt_num(row["Ret_PC2"], 2)
        grid[r_idx][42] = fmt_num(row["Ret_PC3"], 2)
        grid[r_idx][43] = fmt_num(row["RR_PC1"], 2)
        grid[r_idx][44] = fmt_num(row["RR_PC2"], 2)
        grid[r_idx][45] = fmt_num(row["RR_PC3"], 2)
        grid[r_idx][46] = fmt_num(row["Lvl_PC1"], 3)
        grid[r_idx][47] = fmt_num(row["Lvl_PC2"], 3)
        grid[r_idx][48] = fmt_num(row["Lvl_PC3"], 3)

    # Helper Block C (Cols 50..53): 4-Panel Variance Summary & PC1 Loading Comparison
    grid[0][50] = "CHART HELPER C: 4-PANEL SUMMARY & PC1 PROFILES"
    for r_off, prow in enumerate(panel_comp_rows):
        for c_off, val in enumerate(prow):
            grid[1 + r_off][50 + c_off] = val

    load_start = 8
    for r_off, lrow in enumerate(load_comp_rows):
        for c_off, val in enumerate(lrow):
            grid[load_start + r_off][50 + c_off] = val

    dash_meta = {
        "n_comm": n_comm,
        "n_rat": n_rat,
        "n_weekly_roll": len(w_reg),
        "n_weekly_scores": len(w_sc),
        "panel_comp_start": 1,
        "panel_comp_end": 1 + len(panel_comp_rows),
        "load_comp_start": load_start,
        "load_comp_end": load_start + len(load_comp_rows),
    }
    return grid, dash_meta


# =============================================================================
# 6. HEATMAP COLOR SCALES & 10 NATIVE GOOGLE SHEETS CHARTS
# =============================================================================


def _find_row_index(all_rows: list[list[str]], prefix: str, start_after: int = 0) -> int | None:
    for idx in range(start_after, len(all_rows)):
        r = all_rows[idx]
        if r and str(r[0]).strip().startswith(prefix):
            return idx
    return None


def _count_table_rows(all_rows: list[list[str]], data_start: int) -> int:
    cnt = 0
    for idx in range(data_start, len(all_rows)):
        r = all_rows[idx]
        if not r or str(r[0]).strip() == "":
            break
        cnt += 1
    return cnt


def build_color_scale_specs(tab_rows_map: dict[str, list[list[str]]]) -> list[dict[str, Any]]:
    """Build declarative conditional-formatting gradient rules across all analytical tabs."""
    specs: list[dict[str, Any]] = []

    def add_grad(
        tab: str,
        sr: int,
        er: int,
        sc: int,
        ec: int,
        min_v: float,
        max_v: float,
        min_hex: str,
        max_hex: str,
        mid_v: float | None = None,
        mid_hex: str | None = None,
    ) -> None:
        if er <= sr or ec <= sc:
            return
        specs.append(
            {
                "tab": tab,
                "start_row": sr,
                "end_row": er,
                "start_col": sc,
                "end_col": ec,
                "min_val": min_v,
                "max_val": max_v,
                "min_hex": min_hex,
                "max_hex": max_hex,
                "mid_val": mid_v,
                "mid_hex": mid_hex,
            }
        )

    # All 4 PCA tabs: Scree Eigenvalue, Loadings, R2, Eigenvectors, % Contrib, Correlation Matrix
    n_comm = len(COMMODITY_SPECS)
    n_rat = len(RATIO_SPECS)
    for tab_name, p_dim in [
        ("PCA1_Level_Prices", n_comm),
        ("PCA2_Commodity_Returns", n_comm),
        ("PCA3_Price_Ratios", n_rat),
        ("PCA4_Ratio_Returns", n_rat),
    ]:
        trows = tab_rows_map.get(tab_name, [])
        s1 = _find_row_index(trows, "SECTION 1:")
        if s1 is not None:
            n1 = _count_table_rows(trows, s1 + 2)
            add_grad(tab_name, s1 + 2, s1 + 2 + n1, 1, 2, 0.0, float(p_dim) * 0.55, "#FFFFFF", "#6FA8DC")
        s2 = _find_row_index(trows, "SECTION 2:")
        if s2 is not None:
            n2 = _count_table_rows(trows, s2 + 2)
            add_grad(tab_name, s2 + 2, s2 + 2 + n2, 3, 3 + p_dim, -0.85, 0.85, "#6BAED6", "#E67C73", 0.0, "#FFFFFF")
            add_grad(tab_name, s2 + 2, s2 + 2 + n2, 3 + p_dim, 5 + p_dim, 0.0, 1.0, "#FFFFFF", "#63BE7B")
        s3 = _find_row_index(trows, "SECTION 3:")
        if s3 is not None:
            n3 = _count_table_rows(trows, s3 + 2)
            add_grad(tab_name, s3 + 2, s3 + 2 + n3, 3, 3 + p_dim, -0.6, 0.6, "#6BAED6", "#E67C73", 0.0, "#FFFFFF")
        s4 = _find_row_index(trows, "SECTION 4:")
        if s4 is not None:
            n4 = _count_table_rows(trows, s4 + 2)
            add_grad(tab_name, s4 + 2, s4 + 2 + n4, 3, 3 + p_dim, 0.0, 35.0, "#FFFFFF", "#6FA8DC")
        s5 = _find_row_index(trows, "SECTION 5:")
        if s5 is not None:
            n5 = _count_table_rows(trows, s5 + 2)
            add_grad(tab_name, s5 + 2, s5 + 2 + n5, 2, 2 + p_dim, -1.0, 1.0, "#5B9BD5", "#E67C73", 0.0, "#FFFFFF")

    # Commodity_Systemic_Regime: AR3, AR3 Z252, Energy-Metals Product
    cr_rows = tab_rows_map.get("Commodity_Systemic_Regime", [])
    if len(cr_rows) > 2:
        hdr = cr_rows[0]
        n_cr = len(cr_rows)
        if "Absorption_Ratio_Top3" in hdr:
            c = hdr.index("Absorption_Ratio_Top3")
            add_grad("Commodity_Systemic_Regime", 1, n_cr, c, c + 1, 45.0, 72.0, "#63BE7B", "#E67C73", 58.0, "#FFFFFF")
        if "AR3_Causal_Z252" in hdr:
            c = hdr.index("AR3_Causal_Z252")
            add_grad("Commodity_Systemic_Regime", 1, n_cr, c, c + 1, -2.0, 2.5, "#63BE7B", "#E67C73", 0.0, "#FFFFFF")
        if "Energy_Metals_PC1_Product" in hdr:
            c = hdr.index("Energy_Metals_PC1_Product")
            add_grad("Commodity_Systemic_Regime", 1, n_cr, c, c + 1, -0.6, 0.7, "#6BAED6", "#E67C73", 0.0, "#FFFFFF")

    # Regime_Snapshots_and_Peaks: Annual AR3 & Energy-Metals, YE PC1 Loadings (Returns & Ratio Returns), Stress Peaks
    sn_rows = tab_rows_map.get("Regime_Snapshots_and_Peaks", [])
    sn1 = _find_row_index(sn_rows, "SECTION 1:")
    if sn1 is not None:
        n_yr = _count_table_rows(sn_rows, sn1 + 2)
        add_grad("Regime_Snapshots_and_Peaks", sn1 + 2, sn1 + 2 + n_yr, 3, 5, 48.0, 70.0, "#63BE7B", "#E67C73", 58.0, "#FFFFFF")
        add_grad("Regime_Snapshots_and_Peaks", sn1 + 2, sn1 + 2 + n_yr, 13, 14, -0.5, 0.7, "#6BAED6", "#E67C73", 0.0, "#FFFFFF")
    for sec_pref in ("SECTION 2:", "SECTION 3:"):
        s_i = _find_row_index(sn_rows, sec_pref)
        if s_i is not None:
            n_a = _count_table_rows(sn_rows, s_i + 2)
            hdr_s = sn_rows[s_i + 1]
            ye_end = next((j for j, h in enumerate(hdr_s) if h == "Hist_Mean"), len(hdr_s))
            add_grad("Regime_Snapshots_and_Peaks", s_i + 2, s_i + 2 + n_a, 2, ye_end, -0.85, 0.85, "#6BAED6", "#E67C73", 0.0, "#FFFFFF")
            lat_c = next((j for j, h in enumerate(hdr_s) if h == "Latest_Date_Val"), None)
            if lat_c is not None:
                add_grad("Regime_Snapshots_and_Peaks", s_i + 2, s_i + 2 + n_a, lat_c, lat_c + 1, -0.85, 0.85, "#6BAED6", "#E67C73", 0.0, "#FFFFFF")
    sn4 = _find_row_index(sn_rows, "SECTION 4:")
    if sn4 is not None:
        n_pk = _count_table_rows(sn_rows, sn4 + 2)
        add_grad("Regime_Snapshots_and_Peaks", sn4 + 2, sn4 + 2 + n_pk, 2, 3, 58.0, 72.0, "#FFFFFF", "#E67C73")

    return specs


def build_chart_specs(dash_meta: dict[str, Any]) -> list[dict[str, Any]]:
    """Build 12 native Google Sheets charts in a 2-column x 6-row gallery on Visual_Dashboard."""
    charts: list[dict[str, Any]] = []
    n_comm = int(dash_meta.get("n_comm", len(COMMODITY_SPECS)))
    n_rat = int(dash_meta.get("n_rat", len(RATIO_SPECS)))
    er_comm = 2 + n_comm
    er_rat = 2 + n_rat
    n_wr = dash_meta["n_weekly_roll"]
    n_ws = dash_meta["n_weekly_scores"]
    pc_sr, pc_er = dash_meta["panel_comp_start"], dash_meta["panel_comp_end"]
    lc_sr, lc_er = dash_meta["load_comp_start"], dash_meta["load_comp_end"]

    # Row 1 (Row 3): Scree Plots — Commodity Returns & Commodity Level Prices
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 3,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "1. Commodity Returns PCA Scree Plot — Eigenvalues vs Horn PA (95th) & MP Bound",
            "chart_type": "COMBO",
            "x_title": f"Principal Component (PC1–PC{n_comm})",
            "y_left_title": "Eigenvalue",
            "domain": {"tab": "PCA2_Commodity_Returns", "sr": 1, "er": er_comm, "sc": 0, "ec": 1},
            "series": [
                {"tab": "PCA2_Commodity_Returns", "sr": 1, "er": er_comm, "sc": 1, "ec": 2, "type": "COLUMN", "axis": "LEFT_AXIS", "color": "#1F4E78"},
                {"tab": "PCA2_Commodity_Returns", "sr": 1, "er": er_comm, "sc": 5, "ec": 6, "type": "LINE", "axis": "LEFT_AXIS", "color": "#E67C73", "line_width": 2},
                {"tab": "PCA2_Commodity_Returns", "sr": 1, "er": er_comm, "sc": 7, "ec": 8, "type": "LINE", "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
            ],
        }
    )
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 3,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": "2. Commodity Level Prices PCA Scree Plot — Eigenvalues vs Horn PA (95th) & MP Bound",
            "chart_type": "COMBO",
            "x_title": f"Principal Component (PC1–PC{n_comm})",
            "y_left_title": "Eigenvalue",
            "domain": {"tab": "PCA1_Level_Prices", "sr": 1, "er": er_comm, "sc": 0, "ec": 1},
            "series": [
                {"tab": "PCA1_Level_Prices", "sr": 1, "er": er_comm, "sc": 1, "ec": 2, "type": "COLUMN", "axis": "LEFT_AXIS", "color": "#2E75B6"},
                {"tab": "PCA1_Level_Prices", "sr": 1, "er": er_comm, "sc": 5, "ec": 6, "type": "LINE", "axis": "LEFT_AXIS", "color": "#E67C73", "line_width": 2},
                {"tab": "PCA1_Level_Prices", "sr": 1, "er": er_comm, "sc": 7, "ec": 8, "type": "LINE", "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
            ],
        }
    )

    # Row 2 (Row 23): Scree Plot for Ratio Returns & 4-Panel Variance Explained Comparison
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 23,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "3. Commodity Ratio Returns PCA Scree Plot — Eigenvalues vs Horn PA (95th) & MP Bound",
            "chart_type": "COMBO",
            "x_title": f"Principal Component (PC1–PC{n_rat})",
            "y_left_title": "Eigenvalue",
            "domain": {"tab": "PCA4_Ratio_Returns", "sr": 1, "er": er_rat, "sc": 0, "ec": 1},
            "series": [
                {"tab": "PCA4_Ratio_Returns", "sr": 1, "er": er_rat, "sc": 1, "ec": 2, "type": "COLUMN", "axis": "LEFT_AXIS", "color": "#38761D"},
                {"tab": "PCA4_Ratio_Returns", "sr": 1, "er": er_rat, "sc": 5, "ec": 6, "type": "LINE", "axis": "LEFT_AXIS", "color": "#E67C73", "line_width": 2},
                {"tab": "PCA4_Ratio_Returns", "sr": 1, "er": er_rat, "sc": 7, "ec": 8, "type": "LINE", "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
            ],
        }
    )
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 23,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": "4. Four-Panel Commodity PCA Comparison — PC1, Top-3 (AR3) & Top-5 (AR5) Variance (%)",
            "chart_type": "COLUMN",
            "x_title": "Commodity PCA Panel",
            "y_left_title": "Variance Explained (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": pc_sr, "er": pc_er, "sc": 50, "ec": 51},
            "series": [
                {"tab": "Visual_Dashboard", "sr": pc_sr, "er": pc_er, "sc": 51, "ec": 52, "color": "#1F4E78"},
                {"tab": "Visual_Dashboard", "sr": pc_sr, "er": pc_er, "sc": 52, "ec": 53, "color": "#5B9BD5"},
                {"tab": "Visual_Dashboard", "sr": pc_sr, "er": pc_er, "sc": 53, "ec": 54, "color": "#A9D18E"},
            ],
        }
    )

    # Row 3 (Row 43): Commodity Systemic Regime (Rolling AR3 & Fragility Z-Score vs Effective Rank)
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 43,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "5. Commodity Systemic Regime (Returns) — 252d AR3, Fast 63d AR3 & PC1 Variance (2008–2026)",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "Variance Explained (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 22, "ec": 23},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 24, "ec": 25, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 25, "ec": 26, "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 23, "ec": 24, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
            ],
        }
    )
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 43,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": f"6. Causal Commodity Fragility — 252d AR3 Z-Score vs Effective Rank (Independent Bets / {n_comm})",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "AR3 Causal Z-Score",
            "y_right_title": f"Effective Rank (out of {n_comm})",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 22, "ec": 23},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 26, "ec": 27, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 27, "ec": 28, "axis": "RIGHT_AXIS", "color": "#1F4E78", "line_width": 2},
            ],
        }
    )

    # Row 4 (Row 63): Cross-Sector Commodity PC1 Loadings (Returns) & Multi-Panel Coupling Comparison
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 63,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "7. Rolling 252d PC1 Loadings (Returns) — WTI Crude, Gold, Copper & Corn (Cross-Sector Coupling)",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "PC1 Correlation Loading (Returns)",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 22, "ec": 23},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 28, "ec": 29, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 29, "ec": 30, "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 30, "ec": 31, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 31, "ec": 32, "axis": "LEFT_AXIS", "color": "#38761D", "line_width": 2},
            ],
        }
    )
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 63,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": "8. Rolling 252d Absorption Ratio (AR3) Across Panels — Returns vs Ratio Returns vs Levels",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "Top-3 Absorption Ratio (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 22, "ec": 23},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 24, "ec": 25, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 32, "ec": 33, "axis": "LEFT_AXIS", "color": "#38761D", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 33, "ec": 34, "axis": "LEFT_AXIS", "color": "#E67C73", "line_width": 2},
            ],
        }
    )

    # Row 5 (Row 83): Cumulative Standardized PC1-PC3 Trends (Returns) & Level vs Return PC1 Loadings
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 83,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "9. Cumulative Standardized PC1–PC3 Factor Trends — Commodity Returns (2007–2026)",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "Cumulative Standardized Score",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 39, "ec": 40},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 40, "ec": 41, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 41, "ec": 42, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 42, "ec": 43, "axis": "LEFT_AXIS", "color": "#38761D", "line_width": 2},
            ],
        }
    )
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 83,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": f"10. PC1 Loading Profile — Commodity Level Prices vs Commodity Returns (All {n_comm} Commodities)",
            "chart_type": "COLUMN",
            "x_title": "Commodity",
            "y_left_title": "PC1 Correlation Loading",
            "domain": {"tab": "Visual_Dashboard", "sr": lc_sr, "er": lc_er, "sc": 50, "ec": 51},
            "series": [
                {"tab": "Visual_Dashboard", "sr": lc_sr, "er": lc_er, "sc": 51, "ec": 52, "color": "#5B9BD5"},
                {"tab": "Visual_Dashboard", "sr": lc_sr, "er": lc_er, "sc": 52, "ec": 53, "color": "#1F4E78"},
            ],
        }
    )

    # Row 6 (Row 103): Commodity Level Prices PC1-PC3 Scores & Rolling 252d Level PC1 Loadings
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 103,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "11. Commodity Level Prices PCA Scores Time Series — Lvl_PC1 to Lvl_PC3 (2007–2026)",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "Standardized Level PC Score (Z-Score)",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 39, "ec": 40},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 46, "ec": 47, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 47, "ec": 48, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_ws, "sc": 48, "ec": 49, "axis": "LEFT_AXIS", "color": "#38761D", "line_width": 2},
            ],
        }
    )
    charts.append(
        {
            "target_tab": "Visual_Dashboard",
            "anchor_row": 103,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": "12. Rolling 252d PC1 Loadings (Level Prices) — WTI Crude, Gold, Copper & Corn (Cross-Sector Coupling)",
            "chart_type": "LINE",
            "x_title": "Date",
            "y_left_title": "PC1 Correlation Loading (Level Prices)",
            "domain": {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 22, "ec": 23},
            "series": [
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 34, "ec": 35, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 35, "ec": 36, "axis": "LEFT_AXIS", "color": "#F4B400", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 36, "ec": 37, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": 1, "er": 2 + n_wr, "sc": 37, "ec": 38, "axis": "LEFT_AXIS", "color": "#38761D", "line_width": 2},
            ],
        }
    )

    return charts


# =============================================================================
# 7. GOOGLE SHEETS PUBLISHING (WEBAPP / API / GSHEETS CLI)
# =============================================================================


def _hex_to_rgb(hex_color: str) -> dict[str, float]:
    h = hex_color.lstrip("#")
    return {
        "red": int(h[0:2], 16) / 255.0,
        "green": int(h[2:4], 16) / 255.0,
        "blue": int(h[4:6], 16) / 255.0,
    }


def _cast_sheet_row(row: list[str], is_header: bool = False) -> list[Any]:
    if is_header:
        return [str(v) for v in row]
    out: list[Any] = []
    for v in row:
        s = str(v).strip()
        if s == "":
            out.append("")
            continue
        try:
            if s.isdigit() or (s.startswith("-") and s[1:].isdigit()):
                out.append(int(s))
            else:
                f = float(s)
                out.append(f if not (math.isnan(f) or math.isinf(f)) else "")
        except ValueError:
            out.append(v)
    return out


def _detect_section_rows(all_rows: list[list[str]]) -> tuple[list[int], list[int]]:
    section_rows: list[int] = []
    subheader_rows: list[int] = []
    for idx, r in enumerate(all_rows):
        if not r:
            continue
        c0 = str(r[0]).strip()
        if c0.startswith("SECTION ") or c0.startswith("AGENT 4:") or c0.startswith("CHART HELPER "):
            section_rows.append(idx)
        elif c0 in SUBHEADER_TOKENS and idx > 0:
            subheader_rows.append(idx)
    return section_rows, subheader_rows


def _make_format_request(
    sheet_id: int, sr: int, er: int, sc: int, ec: int, bg_hex: str, fg_hex: str, bold: bool = True
) -> dict[str, Any]:
    return {
        "repeatCell": {
            "range": {
                "sheetId": sheet_id,
                "startRowIndex": sr,
                "endRowIndex": er,
                "startColumnIndex": sc,
                "endColumnIndex": ec,
            },
            "cell": {
                "userEnteredFormat": {
                    "backgroundColor": _hex_to_rgb(bg_hex),
                    "textFormat": {"foregroundColor": _hex_to_rgb(fg_hex), "bold": bold},
                }
            },
            "fields": "userEnteredFormat(backgroundColor,textFormat)",
        }
    }


def _build_visual_batch_requests(
    sheet_map: dict[str, dict[str, Any]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    existing_chart_ids: list[int],
    existing_cf_counts: dict[int, int],
) -> list[dict[str, Any]]:
    reqs: list[dict[str, Any]] = []
    for cid in existing_chart_ids:
        reqs.append({"deleteEmbeddedObject": {"objectId": cid}})
    for sid, cnt in existing_cf_counts.items():
        for _ in range(cnt):
            reqs.append({"deleteConditionalFormatRule": {"sheetId": sid, "index": 0}})

    for sp in color_scales:
        if sp["tab"] not in sheet_map:
            continue
        sid = sheet_map[sp["tab"]]["sheet_id"]
        grad: dict[str, Any] = {
            "minpoint": {
                "color": _hex_to_rgb(sp["min_hex"]),
                "type": "NUMBER",
                "value": str(sp["min_val"]),
            },
            "maxpoint": {
                "color": _hex_to_rgb(sp["max_hex"]),
                "type": "NUMBER",
                "value": str(sp["max_val"]),
            },
        }
        if sp.get("mid_val") is not None and sp.get("mid_hex"):
            grad["midpoint"] = {
                "color": _hex_to_rgb(sp["mid_hex"]),
                "type": "NUMBER",
                "value": str(sp["mid_val"]),
            }
        reqs.append(
            {
                "addConditionalFormatRule": {
                    "rule": {
                        "ranges": [
                            {
                                "sheetId": sid,
                                "startRowIndex": sp["start_row"],
                                "endRowIndex": sp["end_row"],
                                "startColumnIndex": sp["start_col"],
                                "endColumnIndex": sp["end_col"],
                            }
                        ],
                        "gradientRule": grad,
                    },
                    "index": 0,
                }
            }
        )

    for sp in chart_specs:
        if sp["target_tab"] not in sheet_map or sp["domain"]["tab"] not in sheet_map:
            continue
        target_sid = sheet_map[sp["target_tab"]]["sheet_id"]
        dom_sid = sheet_map[sp["domain"]["tab"]]["sheet_id"]
        axes: list[dict[str, Any]] = [{"position": "BOTTOM_AXIS", "title": sp.get("x_title", "")}]
        if sp.get("y_left_title"):
            axes.append({"position": "LEFT_AXIS", "title": sp["y_left_title"]})
        if sp.get("y_right_title"):
            axes.append({"position": "RIGHT_AXIS", "title": sp["y_right_title"]})

        series_objs: list[dict[str, Any]] = []
        for ser in sp["series"]:
            if ser["tab"] not in sheet_map:
                continue
            s_obj: dict[str, Any] = {
                "series": {
                    "sourceRange": {
                        "sources": [
                            {
                                "sheetId": sheet_map[ser["tab"]]["sheet_id"],
                                "startRowIndex": ser["sr"],
                                "endRowIndex": ser["er"],
                                "startColumnIndex": ser["sc"],
                                "endColumnIndex": ser["ec"],
                            }
                        ]
                    }
                },
                "targetAxis": ser.get("axis", "LEFT_AXIS"),
                "color": _hex_to_rgb(ser.get("color", "#1F4E78")),
            }
            if sp["chart_type"] == "COMBO" and ser.get("type"):
                s_obj["type"] = ser["type"]
            if ser.get("line_width"):
                s_obj["lineStyle"] = {"width": ser["line_width"]}
            series_objs.append(s_obj)

        reqs.append(
            {
                "addChart": {
                    "chart": {
                        "spec": {
                            "title": sp["title"],
                            "basicChart": {
                                "chartType": sp["chart_type"],
                                "legendPosition": "BOTTOM_LEGEND",
                                "headerCount": 1,
                                "axis": axes,
                                "domains": [
                                    {
                                        "domain": {
                                            "sourceRange": {
                                                "sources": [
                                                    {
                                                        "sheetId": dom_sid,
                                                        "startRowIndex": sp["domain"]["sr"],
                                                        "endRowIndex": sp["domain"]["er"],
                                                        "startColumnIndex": sp["domain"]["sc"],
                                                        "endColumnIndex": sp["domain"]["ec"],
                                                    }
                                                ]
                                            }
                                        }
                                    }
                                ],
                                "series": series_objs,
                            },
                        },
                        "position": {
                            "overlayPosition": {
                                "anchorCell": {
                                    "sheetId": target_sid,
                                    "rowIndex": sp["anchor_row"],
                                    "columnIndex": sp["anchor_col"],
                                },
                                "offsetXPixels": 8,
                                "offsetYPixels": 6,
                                "widthPixels": sp.get("width", 660),
                                "heightPixels": sp.get("height", 380),
                            }
                        },
                    }
                }
            }
        )
    return reqs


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
        chunk_size = 500 if n_cols >= 25 else 1000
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


def publish_to_sheets_api(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
) -> None:
    service = build_sheets_service()

    def get_meta():
        meta = (
            service.spreadsheets()
            .get(
                spreadsheetId=dest_id,
                fields="sheets(properties(sheetId,title,gridProperties),charts.chartId,conditionalFormats)",
            )
            .execute()
        )
        smap = {}
        cids: list[int] = []
        cf_cnts: dict[int, int] = {}
        for s in meta.get("sheets", []):
            pr = s["properties"]
            sid = int(pr["sheetId"])
            gr = pr.get("gridProperties", {})
            smap[pr["title"]] = {"sheet_id": sid, "rows": int(gr.get("rowCount", 1000)), "cols": int(gr.get("columnCount", 26))}
            for ch in s.get("charts", []):
                if "chartId" in ch:
                    cids.append(int(ch["chartId"]))
            if s.get("conditionalFormats"):
                cf_cnts[sid] = len(s["conditionalFormats"])
        return smap, cids, cf_cnts

    sheet_map, _, _ = get_meta()
    setup_reqs: list[dict[str, Any]] = []
    first_tab = tab_specs[0][0]
    if first_tab not in sheet_map and "Sheet1" in sheet_map:
        setup_reqs.append(
            {"updateSheetProperties": {"properties": {"sheetId": sheet_map["Sheet1"]["sheet_id"], "title": first_tab}, "fields": "title"}}
        )
        sheet_map[first_tab] = sheet_map.pop("Sheet1")
    for tab_name, _, _, _ in tab_specs:
        if tab_name not in sheet_map:
            setup_reqs.append({"addSheet": {"properties": {"title": tab_name}}})
    if setup_reqs:
        service.spreadsheets().batchUpdate(spreadsheetId=dest_id, body={"requests": setup_reqs}).execute()
    sheet_map, existing_charts, existing_cfs = get_meta()

    format_reqs: list[dict[str, Any]] = []
    for tab_name, csv_path, freeze_col_a, is_multi_section in tab_specs:
        info = sheet_map[tab_name]
        sid = info["sheet_id"]
        with csv_path.open("r", encoding="utf-8", newline="") as f:
            all_rows = list(csv.reader(f))
        n_rows = len(all_rows)
        n_cols = max((len(r) for r in all_rows), default=1)
        print(f"  Uploading '{tab_name}' ({n_rows} rows x {n_cols} cols) via Sheets API...")
        if n_rows > info["rows"] or n_cols > info["cols"]:
            service.spreadsheets().batchUpdate(
                spreadsheetId=dest_id,
                body={
                    "requests": [
                        {
                            "updateSheetProperties": {
                                "properties": {
                                    "sheetId": sid,
                                    "gridProperties": {"rowCount": max(info["rows"], n_rows), "columnCount": max(info["cols"], n_cols)},
                                },
                                "fields": "gridProperties(rowCount,columnCount)",
                            }
                        }
                    ]
                },
            ).execute()
        service.spreadsheets().values().clear(spreadsheetId=dest_id, range=f"'{tab_name}'", body={}).execute()
        for start in range(0, n_rows, 1000):
            end = min(start + 1000, n_rows)
            chunk = [_cast_sheet_row(all_rows[i], is_header=(i == 0)) for i in range(start, end)]
            service.spreadsheets().values().update(
                spreadsheetId=dest_id,
                range=f"'{tab_name}'!A{start + 1}",
                valueInputOption="USER_ENTERED",
                body={"values": chunk},
            ).execute()
        format_reqs.append(_make_format_request(sid, 0, 1, 0, n_cols, "#1F4E78", "#FFFFFF", bold=True))
        format_reqs.append(
            {
                "updateSheetProperties": {
                    "properties": {"sheetId": sid, "gridProperties": {"frozenRowCount": 1, "frozenColumnCount": 1 if freeze_col_a else 0}},
                    "fields": "gridProperties(frozenRowCount,frozenColumnCount)",
                }
            }
        )
        if is_multi_section:
            sec_r, sub_r = _detect_section_rows(all_rows)
            for r0 in sec_r:
                format_reqs.append(_make_format_request(sid, r0, r0 + 1, 0, n_cols, "#1F4E78", "#FFFFFF", bold=True))
            for r0 in sub_r:
                format_reqs.append(_make_format_request(sid, r0, r0 + 1, 0, n_cols, "#D9E1F2", "#000000", bold=True))

    visual_reqs = _build_visual_batch_requests(sheet_map, color_scales, chart_specs, existing_charts, existing_cfs)
    all_reqs = format_reqs + visual_reqs
    if all_reqs:
        service.spreadsheets().batchUpdate(spreadsheetId=dest_id, body={"requests": all_reqs}).execute()


def publish_to_sheets_cli(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
) -> None:
    def get_sheet_map() -> dict[str, dict[str, Any]]:
        res = run_cmd(["gsheets", "readonly", "list-sheets", dest_id, "--json"])
        data = json.loads(res.stdout)
        sheets = data.get("sheets", data) if isinstance(data, dict) else data
        out: dict[str, dict[str, Any]] = {}
        for s in sheets:
            pr = s.get("properties", s)
            title = pr.get("title") or s.get("title") or s.get("name")
            sid = int(pr.get("sheetId", s.get("sheetId", s.get("id", 0))))
            gr = pr.get("gridProperties", {})
            out[title] = {"sheet_id": sid, "rows": int(gr.get("rowCount", 1000)), "cols": int(gr.get("columnCount", 26))}
        return out

    sheet_map = get_sheet_map()
    first_tab = tab_specs[0][0]
    if first_tab not in sheet_map and "Sheet1" in sheet_map:
        run_cmd(["gsheets", "mutate", "rename-sheet", dest_id, "--sheet-id", str(sheet_map["Sheet1"]["sheet_id"]), "--title", first_tab])
        sheet_map = get_sheet_map()
    for tab_name, _, _, _ in tab_specs:
        if tab_name not in sheet_map:
            run_cmd(["gsheets", "mutate", "add-sheet", dest_id, "--title", tab_name])
    sheet_map = get_sheet_map()
    info_res = run_cmd(["gsheets", "readonly", "info", dest_id, "--json"])
    full_meta = json.loads(info_res.stdout)
    existing_charts: list[int] = []
    existing_cfs: dict[int, int] = {}
    for s in full_meta.get("sheets", []):
        pr = s.get("properties", {})
        sid_m = int(pr.get("sheetId", 0))
        for ch in s.get("charts", []):
            if "chartId" in ch:
                existing_charts.append(int(ch["chartId"]))
        if s.get("conditionalFormats"):
            existing_cfs[sid_m] = len(s["conditionalFormats"])

    format_reqs: list[dict[str, Any]] = []
    for tab_name, csv_path, freeze_col_a, is_multi_section in tab_specs:
        info = sheet_map[tab_name]
        sid = info["sheet_id"]
        with csv_path.open("r", encoding="utf-8", newline="") as f:
            all_rows = list(csv.reader(f))
        n_rows = len(all_rows)
        n_cols = max((len(r) for r in all_rows), default=1)
        print(f"  Uploading '{tab_name}' ({n_rows} rows x {n_cols} cols) via gsheets CLI...")
        if n_rows > info["rows"] or n_cols > info["cols"]:
            req_body = {
                "requests": [
                    {
                        "updateSheetProperties": {
                            "properties": {
                                "sheetId": sid,
                                "gridProperties": {"rowCount": max(info["rows"], n_rows), "columnCount": max(info["cols"], n_cols)},
                            },
                            "fields": "gridProperties(rowCount,columnCount)",
                        }
                    }
                ]
            }
            with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as tf:
                json.dump(req_body, tf)
                tf_path = tf.name
            try:
                run_cmd(["gsheets", "mutate", "raw-batch", dest_id, "-f", tf_path])
            finally:
                os.unlink(tf_path)

        # Clear existing values cleanly
        run_cmd(["gsheets", "mutate", "clear", dest_id, f"'{tab_name}'!A1:ZZ{max(info['rows'], n_rows)}"], check=False)

        chunk_size = 1000
        ops: list[dict[str, Any]] = []
        for start in range(0, n_rows, chunk_size):
            end = min(start + chunk_size, n_rows)
            chunk = [_cast_sheet_row(all_rows[i], is_header=(i == 0)) for i in range(start, end)]
            ops.append({"op": "write", "range": f"'{tab_name}'!A{start + 1}", "data": chunk})
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as tf:
            json.dump(ops, tf)
            tf_path = tf.name
        try:
            run_cmd(["gsheets", "mutate", "batch", dest_id, "-f", tf_path])
        finally:
            os.unlink(tf_path)

        format_reqs.append(_make_format_request(sid, 0, 1, 0, n_cols, "#1F4E78", "#FFFFFF", bold=True))
        format_reqs.append(
            {
                "updateSheetProperties": {
                    "properties": {"sheetId": sid, "gridProperties": {"frozenRowCount": 1, "frozenColumnCount": 1 if freeze_col_a else 0}},
                    "fields": "gridProperties(frozenRowCount,frozenColumnCount)",
                }
            }
        )
        if is_multi_section:
            sec_r, sub_r = _detect_section_rows(all_rows)
            for r0 in sec_r:
                format_reqs.append(_make_format_request(sid, r0, r0 + 1, 0, n_cols, "#1F4E78", "#FFFFFF", bold=True))
            for r0 in sub_r:
                format_reqs.append(_make_format_request(sid, r0, r0 + 1, 0, n_cols, "#D9E1F2", "#000000", bold=True))

    visual_reqs = _build_visual_batch_requests(sheet_map, color_scales, chart_specs, existing_charts, existing_cfs)
    all_reqs = format_reqs + visual_reqs
    if all_reqs:
        print(f"  Applying formatting, {len(color_scales)} color scales & {len(chart_specs)} native charts via raw-batch...")
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as tf:
            json.dump({"requests": all_reqs}, tf)
            tf_path = tf.name
        try:
            run_cmd(["gsheets", "mutate", "raw-batch", dest_id, "-f", tf_path])
        finally:
            os.unlink(tf_path)


def publish_to_sheets(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    backend: str = "auto",
) -> None:
    if not dest_id:
        raise ValueError("Destination Google Sheet ID is empty. Pass --dest-id or set COMMODITY_PCA_SHEET_ID.")
    chosen = resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} tabs + heatmaps + charts to Sheet 4 ({chosen}): {dest_id}")
    if chosen == "webapp":
        publish_to_sheets_webapp(dest_id, tab_specs, color_scales, chart_specs)
    elif chosen == "api":
        publish_to_sheets_api(dest_id, tab_specs, color_scales, chart_specs)
    else:
        publish_to_sheets_cli(dest_id, tab_specs, color_scales, chart_specs)


# =============================================================================
# 8. MAIN ORCHESTRATOR
# =============================================================================


def save_commodity_pca_mobile_json(panels: dict[str, dict[str, Any]], path: Path) -> None:
    """
    Export compact JSON for the SeanAnalytics Android app (Tab 2: Commodity PCA):
      - Rolling 252d PC1 & PC2 loadings per panel
      - Full-sample PC1..PC3 scores time series per panel
      - Aligned Rolling 252d AR3 across all 4 panels (levels, returns, ratios, ratio_returns)
    """
    from datetime import datetime, timezone

    path.parent.mkdir(parents=True, exist_ok=True)

    core_commodities = ["WTI Crude", "Natural Gas", "Gold", "Copper", "Soybeans", "Corn"]
    core_ratios = [
        "WTI / Gold",
        "Copper / Gold",
        "WTI / NatGas",
        "Soybeans / Corn",
        "Gold / Silver",
        "Copper / WTI",
    ]

    def clean_list(arr: Any, decimals: int = 3) -> list[float | None]:
        out: list[float | None] = []
        for v in arr:
            try:
                fv = float(v)
                out.append(round(fv, decimals) if math.isfinite(fv) else None)
            except (TypeError, ValueError):
                out.append(None)
        return out

    # Build aligned AR3 date axis across all 4 panels
    ar3_frames = []
    for key in ("levels", "returns", "ratios", "ratio_returns"):
        ddf = panels[key]["roll"]["dynamics_df"][["Date", "Absorption_Ratio_Top3"]].copy()
        ddf = ddf.rename(columns={"Absorption_Ratio_Top3": key})
        ar3_frames.append(ddf)

    ar3_merged = ar3_frames[0]
    for nxt in ar3_frames[1:]:
        ar3_merged = ar3_merged.merge(nxt, on="Date", how="outer")
    ar3_merged = ar3_merged.sort_values("Date").reset_index(drop=True)

    ar3_dates = ar3_merged["Date"].astype(str).tolist()
    ar3_series = {
        key: clean_list(ar3_merged[key].to_numpy(dtype=np.float64), decimals=2)
        for key in ("levels", "returns", "ratios", "ratio_returns")
    }

    panel_titles = {
        "levels": ("PCA Level", "Commodity Level Prices"),
        "returns": ("PCA Return", "Commodity 1d Log Returns"),
        "ratios": ("PCA Ratio Level", "Commodity Price Ratios"),
        "ratio_returns": ("PCA Ratio Return", "Commodity Price Ratio 1d Log Returns"),
    }

    panels_out: dict[str, Any] = {}
    for key in ("levels", "returns", "ratios", "ratio_returns"):
        pinfo = panels[key]
        labels = pinfo["labels"]
        pca = pinfo["pca"]
        roll = pinfo["roll"]
        dyn_df = roll["dynamics_df"]
        roll_dates = [str(d) for d in roll["roll_dates"].tolist()]
        pc1_all = roll["pc1_loadings_all"]
        pc2_all = roll["pc2_loadings_all"]

        if key in ("levels", "returns"):
            selected_assets = [a for a in core_commodities if a in labels]
            default_visible = list(selected_assets)
        else:
            # Show the 6 primary ratios by default, and allow toggling the remaining ratios too
            selected_assets = [r for r in core_ratios if r in labels] + [
                r for r in labels if r not in core_ratios
            ]
            default_visible = [r for r in core_ratios if r in labels]

        pc1_map: dict[str, list[float | None]] = {}
        pc2_map: dict[str, list[float | None]] = {}
        for asset in selected_assets:
            idx = labels.index(asset)
            pc1_map[asset] = clean_list(pc1_all[:, idx], decimals=3)
            pc2_map[asset] = clean_list(pc2_all[:, idx], decimals=3)

        scores_df = pca["scores_df"]
        score_dates = scores_df["Date"].astype(str).tolist()
        scores_map = {
            f"PC{k}": clean_list(scores_df[f"PC{k}"].to_numpy(dtype=np.float64), decimals=3)
            for k in (1, 2, 3)
            if f"PC{k}" in scores_df.columns
        }
        full_load_mat = pca["loadings"]
        full_loadings_map = {
            f"PC{k}": clean_list(full_load_mat[:, k - 1], decimals=3)
            for k in (1, 2, 3)
            if k <= full_load_mat.shape[1]
        }

        lat = dyn_df.iloc[-1]
        short_title, desc_title = panel_titles[key]
        panels_out[key] = {
            "title": short_title,
            "subtitle": f"{desc_title} ({len(labels)} series)",
            "roll_dates": roll_dates,
            "loading_assets": selected_assets,
            "default_visible_assets": default_visible,
            "pc1_loadings": pc1_map,
            "pc2_loadings": pc2_map,
            "score_dates": score_dates,
            "scores": scores_map,
            "full_loading_assets": list(labels),
            "full_loadings": full_loadings_map,
            "pc_var_exp_pct": [round(float(x), 2) for x in pca["var_exp_pct"][:3]],
            "pc_themes": list(pca["themes"][:3]),
            "latest_ar3": round(float(lat["Absorption_Ratio_Top3"]), 2),
            "latest_ar3_z": round(float(lat["AR3_Causal_Z252"]), 2) if pd.notna(lat["AR3_Causal_Z252"]) else None,
            "latest_regime": str(lat["Commodity_Systemic_Regime"]),
        }

    payload = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_date": ar3_dates[-1] if ar3_dates else "",
        "rolling_window": int(panels["returns"]["roll"]["window"]),
        "ar3_dates": ar3_dates,
        "ar3_series": ar3_series,
        "panels": panels_out,
    }
    path.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Agent 4: Commodity PCA (Levels, Returns, Ratios, Ratio Returns) & Commodity Systemic Regime"
    )
    parser.add_argument(
        "--source-id",
        default=DEFAULT_SOURCE_ID,
        help="Agent 2 Google Sheet ID ('2. Preprocessed Data')",
    )
    parser.add_argument(
        "--dest-id",
        default=DEFAULT_DEST_ID,
        help="Agent 4 Destination Google Sheet ID ('4. Data Exploration - Commodity PCA')",
    )
    parser.add_argument(
        "--processed-dir",
        default=str(BASE_DIR / "data" / "processed"),
        help="Directory containing Agent 2 CSVs (Preprocessed_Data, Cross_Asset_Ratios, ML_Ready_Dataset)",
    )
    parser.add_argument(
        "--output-dir",
        default=str(BASE_DIR / "data" / "commodity_pca"),
        help="Directory for Agent 4 CSV outputs",
    )
    parser.add_argument(
        "--backend",
        choices=["auto", "webapp", "api", "gsheets"],
        default="auto",
        help="Google Sheets backend: auto, webapp, api, or gsheets",
    )
    parser.add_argument("--rolling-window", type=int, default=252, help="Primary rolling PCA window (trading days)")
    parser.add_argument("--fast-window", type=int, default=63, help="Fast rolling PCA window (trading days)")
    parser.add_argument("--pa-sims", type=int, default=200, help="Monte Carlo replications for Horn Parallel Analysis")
    parser.add_argument("--skip-fetch", action="store_true", help="Read existing local Agent 2 CSVs in data/processed/")
    parser.add_argument("--skip-upload", action="store_true", help="Save local CSVs only without uploading to Sheets")
    args = parser.parse_args()

    proc_dir = Path(args.processed_dir)
    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    if not args.skip_fetch:
        fetch_agent2_tabs(args.source_id, proc_dir, backend=args.backend)
    else:
        print(f"[1/6] Reading existing Agent 2 CSV outputs from {proc_dir}")

    for fn in ("Preprocessed_Data.csv", "Cross_Asset_Ratios.csv", "ML_Ready_Dataset.csv"):
        if not (proc_dir / fn).exists():
            raise FileNotFoundError(f"Missing {proc_dir / fn}. Run Agent 2 first or omit --skip-fetch.")

    prep_df = pd.read_csv(proc_dir / "Preprocessed_Data.csv")
    cross_df = pd.read_csv(proc_dir / "Cross_Asset_Ratios.csv")
    ml_df = pd.read_csv(proc_dir / "ML_Ready_Dataset.csv")
    for df_i in (prep_df, cross_df, ml_df):
        df_i["Date"] = df_i["Date"].astype(str).str.strip()

    # Build the 4 clean commodity data panels
    lvl_cols = [s[0] for s in COMMODITY_SPECS]
    ret_cols = [s[1] for s in COMMODITY_SPECS]
    comm_labels = [s[2] for s in COMMODITY_SPECS]
    comm_sectors = [s[3] for s in COMMODITY_SPECS]
    comm_slugs = [s[4] for s in COMMODITY_SPECS]

    rat_cols = [s[0] for s in RATIO_SPECS]
    rat_labels = [s[3] for s in RATIO_SPECS]
    rat_cats = [s[4] for s in RATIO_SPECS]
    rat_slugs = [s[5] for s in RATIO_SPECS]

    # Panel 1: Commodity Level Prices (guard WTI <= 0 outlier on 2020-04-20 for clean positive-price levels?
    # Keep strictly positive levels across all 11 commodities to align cleanly with ratios!)
    p1_df = prep_df[["Date"] + lvl_cols].copy()
    for c in lvl_cols:
        p1_df[c] = pd.to_numeric(p1_df[c], errors="coerce")
        p1_df.loc[p1_df[c] <= 0.0, c] = np.nan
    p1_df = p1_df.dropna().reset_index(drop=True)

    # Panel 2: Commodity 1d Log Returns (from Agent 2 ML_Ready_Dataset)
    p2_df = ml_df[["Date"] + ret_cols].copy()
    for c in ret_cols:
        p2_df[c] = pd.to_numeric(p2_df[c], errors="coerce")
    p2_df = p2_df.dropna().reset_index(drop=True)

    # Panel 3: Commodity Price Ratios (9 pure ratios from Cross_Asset_Ratios)
    p3_df = cross_df[["Date"] + rat_cols].copy()
    for c in rat_cols:
        p3_df[c] = pd.to_numeric(p3_df[c], errors="coerce")
        p3_df.loc[p3_df[c] <= 0.0, c] = np.nan
    p3_df = p3_df.dropna().reset_index(drop=True)

    # Panel 4: Commodity Price Ratio 1d Log Returns (exact full-precision ret1d_num - ret1d_den)
    p4_data: dict[str, Any] = {"Date": ml_df["Date"]}
    rat_ret_cols: list[str] = []
    for _, num_c, den_c, _, _, slug, _ in RATIO_SPECS:
        col_out = f"ratio_ret1d_{slug}"
        rat_ret_cols.append(col_out)
        p4_data[col_out] = pd.to_numeric(ml_df[num_c], errors="coerce") - pd.to_numeric(ml_df[den_c], errors="coerce")
    p4_df = pd.DataFrame(p4_data).dropna().reset_index(drop=True)

    # Economic polarity anchor vectors for deterministic PC1 sign orientation
    comm_orient = np.ones(len(COMMODITY_SPECS), dtype=np.float64)
    # Give NatGas lower weight in broad commodity anchor so PC1 aligns to core Oil/Metals/Grains basket
    comm_orient[comm_slugs.index("natgas")] = 0.2
    ratio_orient = np.array([s[6] for s in RATIO_SPECS], dtype=np.float64)

    panel_configs = [
        ("levels", "1. Commodity Level Prices", p1_df, lvl_cols, comm_labels, comm_sectors, comm_slugs, comm_orient),
        ("returns", "2. Commodity Returns", p2_df, ret_cols, comm_labels, comm_sectors, comm_slugs, comm_orient),
        ("ratios", "3. Commodity Price Ratios", p3_df, rat_cols, rat_labels, rat_cats, rat_slugs, ratio_orient),
        ("ratio_returns", "4. Commodity Ratio Returns", p4_df, rat_ret_cols, rat_labels, rat_cats, rat_slugs, ratio_orient),
    ]

    panels: dict[str, dict[str, Any]] = {}
    print("[2/6] Running Full-Sample PCA (Horn PA95 + Marchenko-Pastur RMT) across all 4 commodity panels...")
    for key, title, df_p, cols_p, lbls, cats, slugs, orient in panel_configs:
        X = df_p[cols_p].to_numpy(dtype=np.float64)
        Z, _, _ = standardize_matrix(X)
        pca_res = run_full_pca(Z, df_p["Date"], lbls, cats, key, orient, pa_sims=args.pa_sims)
        panels[key] = {
            "title": title,
            "df": df_p,
            "dates": df_p["Date"],
            "cols": cols_p,
            "labels": lbls,
            "categories": cats,
            "slugs": slugs,
            "X": X,
            "orient": orient,
            "pca": pca_res,
        }
        print(
            f"  {title:28s}: N={pca_res['n']:,}, p={pca_res['p']} (rank={pca_res['num_rank']}) | "
            f"PC1={pca_res['ar1']:.2f}%, AR3={pca_res['ar3']:.2f}%, AR5={pca_res['ar5']:.2f}% | "
            f"EffRank={pca_res['eff_rank']:.2f}, PA95={pca_res['pa_k']}, MP={pca_res['mp_k']}"
        )

    print(f"[3/6] Running Strictly Causal Rolling PCA ({args.rolling_window}d & {args.fast_window}d) & Commodity Systemic Regimes...")
    for key, _, _, _, lbls, _, _, orient in panel_configs:
        pinfo = panels[key]
        roll_res = run_rolling_commodity_pca(
            pinfo["X"],
            pinfo["dates"],
            lbls,
            anchor_evecs=pinfo["pca"]["evecs"],
            orient_weights=orient,
            window=args.rolling_window,
            fast_window=args.fast_window,
            regime_ar_k=3,
        )
        pinfo["roll"] = roll_res
        lat = roll_res["dynamics_df"].iloc[-1]
        print(
            f"  {pinfo['title']:28s}: Latest {lat['Date']} | AR3={lat['Absorption_Ratio_Top3']:.2f}% "
            f"(Z252={lat['AR3_Causal_Z252']:+.2f}), Fast63d={lat['Fast63d_AR3']:.2f}% -> {lat['Commodity_Systemic_Regime']}"
        )

    print("[4/6] Running 6 Robustness & Sensitivity Benchmarks...")
    sens_rows = run_commodity_sensitivities(p2_df, p3_df, p4_df, cross_df)

    print("[5/6] Building all 10 analytical & visual tabs + heatmap & chart specifications...")
    combined_regime_df = build_combined_regime_df(panels)
    scores_lvl_ret_df = build_combined_scores_df(
        panels["levels"]["pca"]["scores_df"], "Lvl", panels["returns"]["pca"]["scores_df"], "Ret"
    )
    scores_ratios_df = build_combined_scores_df(
        panels["ratios"]["pca"]["scores_df"], "RatioLvl", panels["ratio_returns"]["pca"]["scores_df"], "RatioRet"
    )

    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_pca1 = out_dir / "PCA1_Level_Prices.csv"
    p_pca2 = out_dir / "PCA2_Commodity_Returns.csv"
    p_pca3 = out_dir / "PCA3_Price_Ratios.csv"
    p_pca4 = out_dir / "PCA4_Ratio_Returns.csv"
    p_sc12 = out_dir / "PCA_Scores_Levels_Returns.csv"
    p_sc34 = out_dir / "PCA_Scores_Ratios.csv"
    p_reg = out_dir / "Commodity_Systemic_Regime.csv"
    p_snap = out_dir / "Regime_Snapshots_and_Peaks.csv"

    exec_rows = build_executive_summary(args.source_id, args.dest_id, panels, sens_rows)
    dash_rows, dash_meta = build_visual_dashboard_sheet(panels, combined_regime_df)
    pca1_rows = build_single_pca_tab("Commodity Level Prices", "Asset", comm_labels, comm_slugs, comm_sectors, panels["levels"]["pca"])
    pca2_rows = build_single_pca_tab("Commodity Returns", "Asset", comm_labels, comm_slugs, comm_sectors, panels["returns"]["pca"])
    pca3_rows = build_single_pca_tab("Commodity Price Ratios", "Ratio", rat_labels, rat_slugs, rat_cats, panels["ratios"]["pca"])
    pca4_rows = build_single_pca_tab("Commodity Ratio Returns", "Ratio", rat_labels, rat_slugs, rat_cats, panels["ratio_returns"]["pca"])
    snap_rows = build_regime_snapshots_sheet(panels)

    save_rows_csv(exec_rows, p_exec)
    save_rows_csv(dash_rows, p_dash)
    save_rows_csv(pca1_rows, p_pca1)
    save_rows_csv(pca2_rows, p_pca2)
    save_rows_csv(pca3_rows, p_pca3)
    save_rows_csv(pca4_rows, p_pca4)
    save_clean_csv(scores_lvl_ret_df, p_sc12, decimals=5)
    save_clean_csv(scores_ratios_df, p_sc34, decimals=5)
    save_clean_csv(combined_regime_df, p_reg, decimals=4)
    save_rows_csv(snap_rows, p_snap)
    p_mobile_pca = out_dir / "commodity_pca.json"
    save_commodity_pca_mobile_json(panels, p_mobile_pca)
    print(f"  Saved mobile JSON           : {p_mobile_pca.name} ({p_mobile_pca.stat().st_size / (1024 * 1024):.2f} MB)")

    # (tab_name, csv_path, freeze_col_a, is_multi_section)
    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, True),
        ("PCA1_Level_Prices", p_pca1, True, True),
        ("PCA2_Commodity_Returns", p_pca2, True, True),
        ("PCA3_Price_Ratios", p_pca3, True, True),
        ("PCA4_Ratio_Returns", p_pca4, True, True),
        ("PCA_Scores_Levels_Returns", p_sc12, True, False),
        ("PCA_Scores_Ratios", p_sc34, True, False),
        ("Commodity_Systemic_Regime", p_reg, True, False),
        ("Regime_Snapshots_and_Peaks", p_snap, True, True),
    ]

    print("\n=== AGENT 4 COMMODITY PCA OUTPUT SUMMARY ===")
    total_cells = 0
    tab_rows_map: dict[str, list[list[str]]] = {}
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        nr = len(r_all)
        nc = max((len(r) for r in r_all), default=0)
        total_cells += nr * nc
        print(f"  {tname:28s}: {nr:5d} rows x {nc:2d} cols ({nr * nc:7,d} cells)")
    print(f"  Total Cells Across {len(tab_specs)} Tabs  : {total_cells:,} (limit: 10,000,000)")

    color_scales = build_color_scale_specs(tab_rows_map)
    chart_specs = build_chart_specs(dash_meta)
    print(f"  Planned Heatmap Color Scales: {len(color_scales)} gradient rules")
    print(f"  Planned Native Charts       : {len(chart_specs)} charts on Visual_Dashboard")

    if not args.skip_upload:
        publish_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
        print(f"\n[DONE] Agent 4 Commodity PCA + Heatmaps + {len(chart_specs)} Charts published to Google Sheets!")
    else:
        print("\n[DONE] Agent 4 local Commodity PCA complete (--skip-upload specified).")


if __name__ == "__main__":
    main()
