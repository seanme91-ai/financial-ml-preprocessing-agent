"""
Agent 8: EconMoE-Net v6.1 Zero-Training Return Distribution Network
===================================================================
Standalone distributional agent built strictly on top of Agent 7's EconMoE-Net v5
(read-only import of macro_regime_network.py — Agent 7 is untouched).

STRICT ZERO-HISTORICAL-TRAINING GUARANTEE:
  - 0 parameters fitted, trained, or tuned on historical asset returns.
  - Preserves EconMoE-Net v5's exact expected 1-year returns while generating full
    first-principles conditional 1-year predictive distributions p(R_{j,t+1} | X, S_t)
    across all 34 global assets (31 price assets in log-return space + 3 US yields in bps):
      1. 7-Regime Hansen (1994) Skewed Student-t Mixture (exact mean=0, var=1 kernel)
      2. Exact Law-of-Total-Variance Conservation (Var_within + Var_between == V_target)
      3. 4-Factor Structural Macro Shock Cubature (Blanchard-Quah 1989 / Stroud 1971, 9x7=63 components)
      4. Textbook Structural US-Macro R^2 Bounds (Roll 1988; Chen-Roll-Ross 1986; Meese-Rogoff 1983)
      5. State-Conditional 1Y Volatility: Heston/OU mean reversion + Carr-Wu VRP-debiased ^VIX3M +
         ^MOVE * Exact Bond Duration + Merton Credit Leverage + Symmetric Deaton-Laroque Storage Vol +
         Strictly Causal Multi-Horizon HAR-RV (21d/63d/252d)
      6. First-Principles Asset-Class Skewness & Clark (1973) Student-t Tail Thickness:
         NFCI Vulnerable Growth, Merton HYG, Bond Convexity vs Black (1995) ZLB, Deaton-Laroque
         Stockout + Real Cost Floor, FX Carry-Crash + Rogoff PPP.

Outputs:
  - 6 formatted tabs + heatmap color scales + 6 native embedded charts published to:
    `RETURN_DIST_SHEET_ID` (default: 1dmFyhzVJy3exDBt-u-ACehhk8y02NrNcObLm_cDacMk — "8. Return Distribution Network")
  - Compact `data/return_distribution/return_distribution.json` feed for the SeanAnalytics Android app.
"""
from __future__ import annotations

import argparse
import csv
import json
import math
import os
import shutil
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd
from scipy import special, stats

import macro_regime_network as mrn

BASE_DIR = Path(__file__).resolve().parent
mrn.load_dotenv(BASE_DIR / ".env")

DEFAULT_AGENT2_ID = (os.environ.get("DEST_SHEET_ID") or "").strip()
DEFAULT_DEST_ID = (
    os.environ.get("RETURN_DIST_SHEET_ID")
    or "1dmFyhzVJy3exDBt-u-ACehhk8y02NrNcObLm_cDacMk"
).strip()

SUBHEADER_TOKENS = {
    "Metric",
    "Scenario",
    "Asset",
    "Suite",
    "Model",
    "Tab_Name",
    "Date",
    "Start_Date",
    "Class",
}


# =============================================================================
# 1. HANSEN (1994) STANDARDIZED SKEWED STUDENT-T (EXACT MEAN=0, VAR=1)
# =============================================================================


def _hansen_constants(nu: np.ndarray, lam: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    nu_c = np.maximum(nu, 2.05)
    lam_c = np.clip(lam, -0.95, 0.95)
    log_c = (
        special.gammaln(0.5 * (nu_c + 1.0))
        - special.gammaln(0.5 * nu_c)
        - 0.5 * np.log(math.pi * (nu_c - 2.0))
    )
    c = np.exp(log_c)
    a = 4.0 * lam_c * c * ((nu_c - 2.0) / (nu_c - 1.0))
    b = np.sqrt(np.maximum(1e-12, 1.0 + 3.0 * lam_c * lam_c - a * a))
    return c, a, b


def hansen_skewt_pdf(z: np.ndarray, nu: np.ndarray, lam: np.ndarray) -> np.ndarray:
    nu_c = np.maximum(nu, 2.05)
    lam_c = np.clip(lam, -0.95, 0.95)
    c, a, b = _hansen_constants(nu_c, lam_c)
    bz_a = b * z + a
    scale_side = np.where(bz_a < 0.0, 1.0 - lam_c, 1.0 + lam_c)
    arg = bz_a / scale_side
    return b * c * np.power(1.0 + (arg * arg) / (nu_c - 2.0), -0.5 * (nu_c + 1.0))


def _hansen_skewt_cdf_precomp(
    z: np.ndarray,
    nu_c: np.ndarray,
    lam_c: np.ndarray,
    a: np.ndarray,
    b: np.ndarray,
    scale_nu: np.ndarray,
) -> np.ndarray:
    bz_a = b * z + a
    left_mask = bz_a < 0.0
    scale_side = np.where(left_mask, 1.0 - lam_c, 1.0 + lam_c)
    u = scale_nu * bz_a / scale_side
    t_cdf = special.stdtr(nu_c, u)
    return np.clip(np.where(left_mask, (1.0 - lam_c) * t_cdf, (1.0 + lam_c) * t_cdf - lam_c), 0.0, 1.0)


def hansen_skewt_cdf(z: np.ndarray, nu: np.ndarray, lam: np.ndarray) -> np.ndarray:
    nu_c = np.maximum(nu, 2.05)
    lam_c = np.clip(lam, -0.95, 0.95)
    _, a, b = _hansen_constants(nu_c, lam_c)
    scale_nu = np.sqrt(nu_c / (nu_c - 2.0))
    return _hansen_skewt_cdf_precomp(z, nu_c, lam_c, a, b, scale_nu)


def hansen_skewt_ppf(q: np.ndarray, nu: np.ndarray, lam: np.ndarray) -> np.ndarray:
    q_c = np.clip(q, 1e-9, 1.0 - 1e-9)
    nu_c = np.maximum(nu, 2.05)
    lam_c = np.clip(lam, -0.95, 0.95)
    _, a, b = _hansen_constants(nu_c, lam_c)
    split = 0.5 * (1.0 - lam_c)
    scale_inv = np.sqrt((nu_c - 2.0) / nu_c)
    left_mask = q_c < split
    p_left = np.clip(q_c / (1.0 - lam_c), 1e-9, 0.5)
    p_right = np.clip((q_c + lam_c) / (1.0 + lam_c), 0.5, 1.0 - 1e-9)
    z_left = ((1.0 - lam_c) / b) * scale_inv * special.stdtrit(nu_c, p_left) - a / b
    z_right = ((1.0 + lam_c) / b) * scale_inv * special.stdtrit(nu_c, p_right) - a / b
    return np.where(left_mask, z_left, z_right)


def verify_hansen_skewt_identities() -> None:
    grid = np.linspace(-30.0, 30.0, 60001)
    dz = grid[1] - grid[0]
    for nu, lam in [(5.0, -0.30), (6.5, 0.0), (8.0, 0.25)]:
        pdf = hansen_skewt_pdf(grid, np.array(nu), np.array(lam))
        assert abs(float(np.sum(pdf) * dz) - 1.0) < 1e-4
        assert abs(float(np.sum(grid * pdf) * dz)) < 1e-3
        assert abs(float(np.sum(grid * grid * pdf) * dz) - 1.0) < 5e-3
        qs = np.array([0.01, 0.05, 0.25, 0.50, 0.75, 0.95, 0.99])
        zs = hansen_skewt_ppf(qs, np.full_like(qs, nu), np.full_like(qs, lam))
        assert np.max(np.abs(hansen_skewt_cdf(zs, np.full_like(qs, nu), np.full_like(qs, lam)) - qs)) < 1e-7


# =============================================================================
# 2. FIRST-PRINCIPLES V6.1 DISTRIBUTIONAL PRIORS (0 HISTORICALLY TRAINED PARAMS)
# =============================================================================

_RAW_MACRO_SHOCK_LOADINGS = np.array(
    [
        [-0.10, -0.15, -0.65,  0.74],  # g_M
        [ 0.82, -0.45, -0.35,  0.05],  # g_Y
        [-0.50,  0.10,  0.00,  0.86],  # d_Fiscal_GDP
        [-0.85,  0.25,  0.30, -0.35],  # d_Trade_GDP
        [ 0.35,  0.85, -0.35,  0.18],  # d_pi_CPI
        [ 0.35,  0.20,  0.85, -0.34],  # d_r_real
        [ 0.85, -0.35, -0.38,  0.10],  # d_CapEx_GDP
    ],
    dtype=np.float64,
)
MACRO_SHOCK_LOADINGS = _RAW_MACRO_SHOCK_LOADINGS / np.linalg.norm(
    _RAW_MACRO_SHOCK_LOADINGS, axis=1, keepdims=True
)

CUBATURE_RADIUS = math.sqrt(5.0)
CUBATURE_WEIGHTS = np.array([0.20] + [0.10] * 8, dtype=np.float64)
CUBATURE_SHOCKS = np.vstack(
    [
        np.zeros((1, 4), dtype=np.float64),
        CUBATURE_RADIUS * np.eye(4, dtype=np.float64),
        -CUBATURE_RADIUS * np.eye(4, dtype=np.float64),
    ]
)

OU_KAPPA_1Y = math.log(2.0) / (1.0 / 3.0)
OU_SPOT_VAR_WEIGHT = (1.0 - math.exp(-OU_KAPPA_1Y)) / OU_KAPPA_1Y  # ~0.4209

V6_REGIME_VOL_MULT = np.array([0.88, 0.94, 1.00, 1.18, 1.22, 1.35, 1.15], dtype=np.float64)

THEORY_MACRO_R2_BY_CLASS: dict[str, float] = {
    "Sovereign Yield": 0.40,
    "Fixed Income": 0.36,
    "US Equity": 0.28,
    "Intl Equity": 0.22,
    "Commodity (Metals)": 0.22,
    "Commodity (Energy)": 0.22,
    "Commodity (Agri)": 0.12,
    "Commodity (Softs)": 0.12,
    "FX": 0.18,
}

BASE_NU_BY_ASSET: dict[str, float] = {
    "S&P 500": 7.0,
    "Nasdaq Composite": 6.5,
    "Dow Jones": 7.5,
    "DAX": 7.0,
    "FTSE 100": 7.5,
    "Nikkei 225": 7.0,
    "Hang Seng": 6.5,
    "CSI 300": 6.0,
    "STI": 7.5,
    "US 20+Y Treasury (TLT)": 8.5,
    "US Agg Bond (AGG)": 9.5,
    "US High Yield (HYG)": 5.5,
    "Gold (USD/oz)": 8.0,
    "Silver (USD/oz)": 6.0,
    "Copper (USD/lb)": 6.5,
    "WTI Crude (USD/bbl)": 5.5,
    "Brent Crude (USD/bbl)": 5.5,
    "RBOB Gasoline (USD/gal)": 5.5,
    "Heating Oil (USD/gal)": 5.5,
    "Natural Gas (USD/MMBtu)": 5.0,
    "Corn (USc/bu)": 6.0,
    "Wheat (USc/bu)": 6.0,
    "Soybeans (USc/bu)": 6.5,
    "Soybean Oil (USc/lb)": 6.0,
    "Soybean Meal (USD/st)": 6.0,
    "Coffee (USc/lb)": 5.8,
    "Sugar (USc/lb)": 5.8,
    "DXY": 8.0,
    "EUR/USD": 8.0,
    "USD/JPY": 6.5,
    "USD/SGD": 9.0,
    "US 2Y Yield (pct)": 6.0,
    "US 10Y Yield (pct)": 7.0,
    "US 30Y Yield (pct)": 7.5,
}

COMMODITY_STORAGE_SPEC: list[tuple[str, str | None, float, str | None, str]] = [
    ("Gold (USD/oz)", None, 1.0, None, "z10y_real_gold"),
    ("Silver (USD/oz)", None, 1.0, None, "z10y_real_silver"),
    ("Copper (USD/lb)", None, 1.0, None, "z10y_real_copper"),
    ("WTI Crude (USD/bbl)", "inv_dev_crude", 8.0, "roll_wti", "z10y_real_wti"),
    ("Brent Crude (USD/bbl)", "inv_dev_crude", 8.0, "roll_brent", "z10y_real_brent"),
    ("RBOB Gasoline (USD/gal)", "inv_dev_gasoline", 5.0, "roll_rbob", "z10y_real_rbob"),
    ("Heating Oil (USD/gal)", "inv_dev_distillate", 9.0, "roll_ulsd_proxy", "z10y_real_ulsd"),
    ("Natural Gas (USD/MMBtu)", "inv_dev_natgas", 12.0, "roll_natgas", "z10y_real_natgas"),
    ("Corn (USc/bu)", "stu_dev_corn", 3.5, "roll_corn", "z10y_real_corn"),
    ("Wheat (USc/bu)", "stu_dev_wheat", 4.0, "roll_wheat", "z10y_real_wheat"),
    ("Soybeans (USc/bu)", "stu_dev_soybeans", 4.0, "roll_soybeans", "z10y_real_soybeans"),
    ("Soybean Oil (USc/lb)", "stu_dev_soyoil", 2.0, "roll_soybeans", "z10y_real_soyoil"),
    ("Soybean Meal (USD/st)", "stu_dev_soymeal", 1.5, "roll_soybeans", "z10y_real_soymeal"),
    ("Coffee (USc/lb)", "stu_dev_coffee", 4.0, None, "z10y_real_coffee"),
    ("Sugar (USc/lb)", "stu_dev_sugar", 4.0, "roll_sugar", "z10y_real_sugar"),
]

# Bellwether assets tracked in historical predictive fan chart & mobile JSON
FAN_BELLWETHER_ASSETS: list[tuple[str, str]] = [
    ("SP500", "S&P 500"),
    ("TLT", "US 20+Y Treasury (TLT)"),
    ("HYG", "US High Yield (HYG)"),
    ("Gold", "Gold (USD/oz)"),
    ("WTI", "WTI Crude (USD/bbl)"),
    ("NatGas", "Natural Gas (USD/MMBtu)"),
    ("USDJPY", "USD/JPY"),
    ("US10Y", "US 10Y Yield (pct)"),
]


def _build_asset_macro_r2_bounds(assets: list[mrn.AssetSpecV2]) -> np.ndarray:
    bounds = np.empty(len(assets), dtype=np.float64)
    for j, a in enumerate(assets):
        val = THEORY_MACRO_R2_BY_CLASS[a.asset_class]
        if a.name in ("US 20+Y Treasury (TLT)", "US Agg Bond (AGG)"):
            val = 0.40
        elif a.name == "US High Yield (HYG)":
            val = 0.28
        elif a.name == "Natural Gas (USD/MMBtu)":
            val = 0.12
        bounds[j] = val
    return bounds


# =============================================================================
# 3. STRICTLY CAUSAL MULTI-HORIZON HAR-RV PANEL (CORSI 2009)
# =============================================================================


def build_causal_har_vol_panel(
    pre_df: pd.DataFrame,
    target_dates: pd.DatetimeIndex,
) -> tuple[pd.DataFrame, dict[str, float]]:
    ann_factor = math.sqrt(260.0)
    har_m = pd.DataFrame(index=pre_df.resample("ME").last().index)

    for a in mrn.MAJOR_ASSETS_V2:
        col = a.name
        s = pd.to_numeric(pre_df[col], errors="coerce")
        if a.unit == "bps":
            d = ((s - s.shift(1)) * 100.0).clip(-150.0, 150.0)
        else:
            valid = (s > 0.0) & (s.shift(1) > 0.0)
            d = pd.Series(np.nan, index=s.index, dtype=np.float64)
            d[valid] = np.log(s[valid] / s.shift(1)[valid]) * 100.0
            d = d.clip(-45.0, 45.0)

        rv21 = d.rolling(21, min_periods=15).std() * ann_factor
        rv63 = d.rolling(63, min_periods=30).std() * ann_factor
        rv252 = d.rolling(252, min_periods=63).std() * ann_factor

        stacked = pd.concat([rv21 ** 2, rv63 ** 2, rv252 ** 2], axis=1)
        har_vol = np.sqrt(stacked.mean(axis=1, skipna=True)).resample("ME").last()
        har_m[col] = har_vol.ffill().fillna(a.base_vol_1y).clip(0.35 * a.base_vol_1y, 3.00 * a.base_vol_1y)

    latest_har = {a.name: round(float(har_m[a.name].iloc[-1]), 2) for a in mrn.MAJOR_ASSETS_V2}
    aligned = har_m.reindex(target_dates)
    for a in mrn.MAJOR_ASSETS_V2:
        aligned[a.name] = aligned[a.name].fillna(a.base_vol_1y)
    return aligned[[a.name for a in mrn.MAJOR_ASSETS_V2]], latest_har


# =============================================================================
# 4. ECONMOE-NET V6.1: VARIANCE-CONSERVING SKEWED-T MIXTURE NETWORK
# =============================================================================


class EconMoENetV61:
    """
    EconMoE-Net v6.1 (Agent 8): Zero-Training 7-Regime Variance-Conserving Skewed-t Mixture Network.
    ZERO historically trained parameters.
    """

    def __init__(
        self,
        use_regime_mixture: bool = True,
        use_log_space: bool = True,
        use_state_vol: bool = True,
        use_skew_tails: bool = True,
        use_macro_cubature: bool = True,
    ) -> None:
        self.v5 = mrn.EconMoENetV5(
            enable_regime_gating=True,
            use_env_state=True,
            use_v4_states=True,
            use_v5_states=True,
        )
        self.assets = self.v5.assets
        self.asset_idx = self.v5.asset_idx
        self.n_assets = len(self.assets)
        self.n_regimes = len(self.v5.regime_names)
        self.is_bps = np.array([a.unit == "bps" for a in self.assets], dtype=bool)
        self.base_vol = np.array([a.base_vol_1y for a in self.assets], dtype=np.float64)
        self.base_nu = np.array([BASE_NU_BY_ASSET[a.name] for a in self.assets], dtype=np.float64)

        self.use_regime_mixture = bool(use_regime_mixture)
        self.use_log_space = bool(use_log_space)
        self.use_state_vol = bool(use_state_vol)
        self.use_skew_tails = bool(use_skew_tails)
        self.use_macro_cubature = bool(use_macro_cubature)

        self.macro_explained_share = self._compute_theory_macro_var_share()
        self.theory_r2_bound = _build_asset_macro_r2_bounds(self.assets)
        self.eff_macro_r2 = np.minimum(self.theory_r2_bound, self.macro_explained_share)

    def _compute_theory_macro_var_share(self) -> np.ndarray:
        x_cub = self.v5.mu_0[None, :] + (CUBATURE_SHOCKS @ MACRO_SHOCK_LOADINGS.T) * self.v5.sigma_0[None, :]
        res = self.v5.forward(x_cub, env=None)
        mu_cub = res["pred_returns"]
        mean_cub = np.sum(CUBATURE_WEIGHTS[:, None] * mu_cub, axis=0)
        var_macro = np.sum(CUBATURE_WEIGHTS[:, None] * (mu_cub - mean_cub[None, :]) ** 2, axis=0)
        return np.clip(var_macro / np.maximum(1e-6, self.base_vol ** 2), 0.0, 0.65)

    def _har_to_array(self, har_vol: np.ndarray | dict[str, float] | None, n: int) -> np.ndarray:
        if har_vol is None:
            return np.broadcast_to(self.base_vol[None, :], (n, self.n_assets)).copy()
        if isinstance(har_vol, dict):
            vec = np.array([float(har_vol.get(a.name, a.base_vol_1y)) for a in self.assets], dtype=np.float64)
            return np.broadcast_to(vec[None, :], (n, self.n_assets)).copy()
        arr = np.atleast_2d(np.asarray(har_vol, dtype=np.float64))
        if arr.shape[0] == 1 and n > 1:
            return np.broadcast_to(arr, (n, self.n_assets)).copy()
        return arr[:, :self.n_assets]

    def _forward_per_regime(
        self, X: np.ndarray, S: np.ndarray, film: dict[str, np.ndarray]
    ) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
        base = self.v5.base
        z = (X - base.mu_0[None, :]) / base.sigma_0[None, :]
        L = base.saturation_limit
        x_tilde = L * np.tanh(z / L)
        h = np.tanh(x_tilde @ base.W_chan.T)

        logits = (h @ base.W_gate_h.T + x_tilde @ base.W_gate_x.T + base.b_gate[None, :]) / base.temperature
        if self.v5.use_v5_states and self.v5.use_env_state:
            unrate = S[:, mrn.ENV_IDX["unrate"]]
            deep_slack = np.maximum(0.0, np.tanh((unrate - 5.8) / 1.5))
            logits[:, 4] = logits[:, 4] - 1.10 * deep_slack
        probs = base._softmax(logits)

        rate_cols = [4, 5]
        non_rate_cols = [0, 1, 2, 3, 6]
        comp_direct = (
            x_tilde[:, non_rate_cols] @ base.W_direct[:, non_rate_cols].T
            + film["gamma_rate_sens"] * (x_tilde[:, rate_cols] @ base.W_direct[:, rate_cols].T)
        )

        expert_chan = np.einsum("kmc,nc->nkm", base.V_experts, h)
        expert_total = base.M_regime.T[None, :, :] + expert_chan
        if self.v5.use_v5_states and self.v5.use_env_state:
            as_scale = 0.25 + 0.75 * film["as_tightness"]
            neg_stag_mask = base.M_regime[:, 4] < 0.0
            expert_total[:, 4, neg_stag_mask] *= as_scale[:, None]

        base_shift = base.alpha_eq[None, :] + film["delta_alpha"] + film["gamma_macro"] * comp_direct
        mu_regime = base_shift[:, None, :] + film["gamma_macro"][:, None, :] * expert_total
        mu_regime[:, :, self.is_bps] = np.clip(mu_regime[:, :, self.is_bps], -350.0, 350.0)
        mu_regime[:, :, ~self.is_bps] = np.clip(mu_regime[:, :, ~self.is_bps], -75.0, 100.0)
        mu_blend = np.einsum("nk,nkm->nm", probs, mu_regime)
        return probs, mu_regime, mu_blend

    def compute_state_vol_skew_nu(
        self,
        S: np.ndarray,
        film: dict[str, np.ndarray],
        har_vol: np.ndarray,
    ) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
        n = S.shape[0]
        m = self.n_assets

        def sc(name: str) -> np.ndarray:
            return S[:, mrn.ENV_IDX[name]]

        y10y = sc("y10y_level")
        y2y = np.maximum(0.10, y10y - sc("curve_10y_2y"))
        y30y = np.maximum(0.25, y10y + sc("curve_30y_10y"))
        hy_oas = sc("hy_oas")
        vix = sc("vix_level")
        vix_tr = np.clip(sc("vix_term_ratio"), 0.55, 1.65)
        move = sc("move_level")
        nfci = sc("nfci_level")
        nfci_cred = sc("nfci_credit")
        z_buffett = sc("z10y_spx_gdp")

        if not self.use_state_vol:
            sigma_tot_pct = np.broadcast_to(self.base_vol[None, :], (n, m)).copy()
        else:
            spot_vol = har_vol.copy()
            eq_anchor = np.broadcast_to(self.base_vol[None, :], (n, m)).copy()

            # 1. Option-Implied Physical Spot Vol for Equities (Carr-Wu VRP debiasing on VIX3M)
            spx_opt_phys = np.clip((16.0 / 19.0) * (vix / vix_tr), 7.0, 55.0)
            spx_ratio = spx_opt_phys / 16.0
            j_spx = self.asset_idx["S&P 500"]
            spot_vol[:, j_spx] = np.sqrt(0.50 * spx_opt_phys ** 2 + 0.50 * spot_vol[:, j_spx] ** 2)
            for eq_name in (
                "Nasdaq Composite", "Dow Jones", "DAX", "FTSE 100",
                "Nikkei 225", "Hang Seng", "CSI 300", "STI",
            ):
                j = self.asset_idx[eq_name]
                imp_j = self.base_vol[j] * spx_ratio
                spot_vol[:, j] = np.sqrt(0.30 * imp_j ** 2 + 0.70 * spot_vol[:, j] ** 2)

            # 2. Option-Implied Treasury Vol (^MOVE) + Exact Duration Mapping (full base_vol eq_anchor)
            move_phys = np.clip(0.90 * move, 35.0, 220.0)
            for y_name in ("US 2Y Yield (pct)", "US 10Y Yield (pct)", "US 30Y Yield (pct)"):
                j = self.asset_idx[y_name]
                move_j = move_phys * (self.base_vol[j] / 95.0)
                spot_vol[:, j] = np.sqrt(0.50 * move_j ** 2 + 0.50 * spot_vol[:, j] ** 2)

            d_tlt = mrn._mod_duration(y30y, 22.0)
            d_agg = mrn._mod_duration(y10y, 7.0)
            j_tlt = self.asset_idx["US 20+Y Treasury (TLT)"]
            j_agg = self.asset_idx["US Agg Bond (AGG)"]
            tlt_dur_vol = np.clip(d_tlt * (move_phys * (85.0 / 95.0)) / 100.0, 5.0, 32.0)
            agg_dur_vol = np.clip(d_agg * move_phys / 100.0, 2.0, 14.0)
            spot_vol[:, j_tlt] = np.sqrt(0.45 * tlt_dur_vol ** 2 + 0.55 * spot_vol[:, j_tlt] ** 2)
            spot_vol[:, j_agg] = np.sqrt(0.45 * agg_dur_vol ** 2 + 0.55 * spot_vol[:, j_agg] ** 2)

            # Exact Heston / OU 1Y expected variance mean reversion
            sigma_tot_pct = np.sqrt(
                (1.0 - OU_SPOT_VAR_WEIGHT) * (eq_anchor ** 2)
                + OU_SPOT_VAR_WEIGHT * (spot_vol ** 2)
            )

            # 3. Merton Credit / Leverage Vol Multiplier
            oas_stress = np.tanh((hy_oas - 4.2) / 3.0)
            nfci_stress = np.tanh((0.55 * nfci_cred + 0.45 * nfci + 0.20) / 0.80)
            sigma_tot_pct[:, self.asset_idx["US High Yield (HYG)"]] *= np.clip(
                1.0 + 0.22 * oas_stress + 0.14 * nfci_stress, 0.78, 1.45
            )
            merton_eq = np.clip(1.0 + 0.08 * oas_stress + 0.08 * nfci_stress, 0.88, 1.22)
            for j, a in enumerate(self.assets):
                if a.asset_class in ("US Equity", "Intl Equity"):
                    sigma_tot_pct[:, j] *= merton_eq

            # 4. Symmetric Deaton-Laroque Storage Volatility Convexity
            for cname, icol, iscale, rcol, _ in COMMODITY_STORAGE_SPEC:
                j = self.asset_idx[cname]
                inv_tight = -np.tanh(sc(icol) / iscale) if icol is not None else np.zeros(n)
                roll_sig = np.tanh(sc(rcol) / 0.12) if rcol is not None else np.zeros(n)
                sigma_tot_pct[:, j] *= np.clip(1.0 + 0.18 * inv_tight + 0.08 * roll_sig, 0.78, 1.32)

        sigma_tot = np.where(self.is_bps[None, :], sigma_tot_pct, sigma_tot_pct / 100.0) if self.use_log_space else sigma_tot_pct

        lam = np.zeros((n, m), dtype=np.float64)
        if not self.use_skew_tails:
            return sigma_tot, lam, np.full((n, m), 120.0, dtype=np.float64)

        nfci_tight = np.maximum(0.0, np.tanh((nfci + 0.15) / 0.70))
        vix_inv = np.maximum(0.0, np.tanh((vix_tr - 0.98) / 0.15))
        macro_stress = 0.50 * nfci_tight + 0.50 * vix_inv
        val_hi = np.maximum(0.0, np.tanh(z_buffett / 1.8))
        risk_disc = film["risk_discount"]

        # Equities: Vulnerable Growth (NFCI) + VIX inversion + Buffett overhang
        eq_lam = -0.12 - 0.14 * nfci_tight - 0.08 * vix_inv - 0.08 * val_hi + 0.08 * np.maximum(0.0, risk_disc - 0.40)
        for j, a in enumerate(self.assets):
            if a.asset_class == "US Equity":
                lam[:, j] = eq_lam
            elif a.asset_class == "Intl Equity":
                lam[:, j] = 0.85 * eq_lam

        # HYG: Merton capped-upside / default-downside
        oas_tight = np.maximum(0.0, np.tanh((4.2 - hy_oas) / 1.5))
        oas_dist = np.maximum(0.0, np.tanh((hy_oas - 6.5) / 2.5))
        lam[:, self.asset_idx["US High Yield (HYG)"]] = -0.22 - 0.10 * oas_tight - 0.10 * nfci_tight + 0.18 * oas_dist

        # Bonds & Yields: Convexity vs Black (1995) ZLB
        zlb_10y = np.tanh((y10y - 2.25) / 1.50)
        zlb_2y = np.tanh((y2y - 2.00) / 1.50)
        zlb_30y = np.tanh((y30y - 2.60) / 1.50)
        lam[:, self.asset_idx["US 2Y Yield (pct)"]] = -0.18 * zlb_2y
        lam[:, self.asset_idx["US 10Y Yield (pct)"]] = -0.16 * zlb_10y
        lam[:, self.asset_idx["US 30Y Yield (pct)"]] = -0.14 * zlb_30y
        lam[:, self.asset_idx["US 20+Y Treasury (TLT)"]] = 0.06 + 0.16 * zlb_30y
        lam[:, self.asset_idx["US Agg Bond (AGG)"]] = 0.02 + 0.10 * zlb_10y

        # 15 Commodities: Stockout Right-Skew + Module E7A Cost Floor
        for cname, icol, iscale, rcol, zcol in COMMODITY_STORAGE_SPEC:
            j = self.asset_idx[cname]
            base_c = 0.06 if cname in ("Gold (USD/oz)", "Silver (USD/oz)") else 0.00
            scarcity = np.maximum(0.0, -np.tanh(sc(icol) / iscale)) if icol is not None else np.zeros(n)
            backw = np.maximum(0.0, np.tanh(sc(rcol) / 0.12)) if rcol is not None else np.zeros(n)
            z_real = sc(zcol)
            floor_up = np.maximum(0.0, np.tanh((-z_real - 0.5) / 1.2))
            cap_dn = np.maximum(0.0, np.tanh((z_real - 1.2) / 1.2))
            lam[:, j] = base_c + 0.15 * scarcity + 0.08 * backw + 0.13 * floor_up - 0.11 * cap_dn

        # FX: Brunnermeier-Nagel-Pedersen Carry-Crash + Dollar Smile + Rogoff PPP
        sp2_jp = sc("spread_2y_us_jp")
        sp2_ea = sc("spread_2y_us_ea")
        ppp_dxy = sc("reer_dev_us")
        ppp_eur = sc("reer_dev_ea") - sc("reer_dev_us")
        ppp_jpy = sc("reer_dev_us") - sc("reer_dev_jp")
        ppp_sgd = sc("reer_dev_us") - sc("reer_dev_sg")

        carry_jp_crash = np.maximum(0.0, np.tanh(sp2_jp / 2.0)) * (0.65 + 0.35 * macro_stress)
        carry_ea_crash = np.maximum(0.0, np.tanh(sp2_ea / 2.0)) * (0.50 + 0.50 * macro_stress)
        lam[:, self.asset_idx["USD/JPY"]] = -0.18 * carry_jp_crash - 0.08 * np.tanh(ppp_jpy / 22.0)
        lam[:, self.asset_idx["EUR/USD"]] = 0.06 * carry_ea_crash - 0.08 * np.tanh(ppp_eur / 20.0) - 0.05 * macro_stress
        lam[:, self.asset_idx["DXY"]] = 0.07 * (0.5 + 0.5 * macro_stress) - 0.08 * np.tanh(ppp_dxy / 18.0)
        lam[:, self.asset_idx["USD/SGD"]] = 0.04 * macro_stress - 0.06 * np.tanh(ppp_sgd / 18.0)

        lam = np.clip(lam, -0.45, 0.45)
        nu = np.maximum(4.2, self.base_nu[None, :] * (1.0 - 0.22 * macro_stress[:, None]))
        return sigma_tot, lam, nu

    def build_mixture(
        self,
        x: np.ndarray | list[float] | dict[str, float],
        env: np.ndarray | dict[str, float] | None = None,
        har_vol: np.ndarray | dict[str, float] | None = None,
        macro_uncertainty_scale: float = 0.0,
    ) -> dict[str, Any]:
        X, was_single = self.v5.base._to_array(x)
        n = X.shape[0]
        S = self.v5._env_to_array(env, n)
        har = self._har_to_array(har_vol, n)
        film = self.v5.compute_film_telemetry(S)

        sigma_tot, lam_s, nu_s = self.compute_state_vol_skew_nu(S, film, har)

        u = float(np.clip(macro_uncertainty_scale, 0.0, 1.0))
        use_cub = self.use_macro_cubature and (u > 1e-6)

        probs_0, mu_reg_0, mu_blend_0 = self._forward_per_regime(X, S, film)
        m_reg_center = probs_0 @ V6_REGIME_VOL_MULT
        m_reg_target = np.power(m_reg_center, 1.0 - 0.5 * u)

        cond_var_frac = 1.0 - (1.0 - u * u) * self.eff_macro_r2
        v_target = (sigma_tot ** 2) * cond_var_frac[None, :] * (m_reg_target[:, None] ** 2)

        reg_profile = V6_REGIME_VOL_MULT if self.use_regime_mixture else np.ones(self.n_regimes)

        if not use_cub:
            if self.use_regime_mixture:
                weights = np.broadcast_to(probs_0[:, :, None], (n, self.n_regimes, self.n_assets)).copy()
                mu_arith = mu_reg_0
                rel_vol = np.broadcast_to(reg_profile[None, :, None], (n, self.n_regimes, self.n_assets)).copy()
            else:
                weights = np.ones((n, 1, self.n_assets), dtype=np.float64)
                mu_arith = mu_blend_0[:, None, :]
                rel_vol = np.ones((n, 1, self.n_assets), dtype=np.float64)
        else:
            dX_unit = (CUBATURE_SHOCKS @ MACRO_SHOCK_LOADINGS.T) * self.v5.sigma_0[None, :]
            w_list, mu_list, rv_list = [], [], []
            for s_idx in range(len(CUBATURE_WEIGHTS)):
                X_s = X + u * dX_unit[s_idx][None, :]
                p_s, mu_reg_s, mu_blend_s = self._forward_per_regime(X_s, S, film)
                ws = CUBATURE_WEIGHTS[s_idx]
                if self.use_regime_mixture:
                    w_list.append(ws * np.broadcast_to(p_s[:, :, None], (n, self.n_regimes, self.n_assets)))
                    mu_list.append(mu_reg_s)
                    rv_list.append(np.broadcast_to(reg_profile[None, :, None], (n, self.n_regimes, self.n_assets)))
                else:
                    w_list.append(np.full((n, 1, self.n_assets), ws, dtype=np.float64))
                    mu_list.append(mu_blend_s[:, None, :])
                    rv_list.append(np.broadcast_to((p_s @ V6_REGIME_VOL_MULT)[:, None, None], (n, 1, self.n_assets)))
            weights = np.concatenate(w_list, axis=1)
            mu_arith = np.concatenate(mu_list, axis=1)
            rel_vol = np.concatenate(rv_list, axis=1)

        k_comp = weights.shape[1]
        lam = np.broadcast_to(lam_s[:, None, :], (n, k_comp, self.n_assets)).copy()
        nu = np.broadcast_to(nu_s[:, None, :], (n, k_comp, self.n_assets)).copy()

        if self.use_log_space:
            loc_raw = mu_arith.copy()
            mu_dec = np.clip(mu_arith[:, :, ~self.is_bps] / 100.0, -0.85, 3.00)
            loc_raw[:, :, ~self.is_bps] = np.log1p(mu_dec)
        else:
            loc_raw = mu_arith.copy()

        mean_raw = np.sum(weights * loc_raw, axis=1)
        dev_raw = loc_raw - mean_raw[:, None, :]
        v_between_raw = np.sum(weights * (dev_raw ** 2), axis=1)

        phi_max = np.minimum(0.60, (u * u) * self.eff_macro_r2 + (0.20 if u <= 1e-6 else 0.15))
        v_between_cap = phi_max[None, :] * v_target
        shrink = np.where(v_between_raw > v_between_cap, np.sqrt(v_between_cap / np.maximum(1e-12, v_between_raw)), 1.0)
        loc_adj = mean_raw[:, None, :] + shrink[:, None, :] * dev_raw
        v_between = np.sum(weights * ((loc_adj - mean_raw[:, None, :]) ** 2), axis=1)

        v_within_target = np.maximum(0.25 * v_target, v_target - v_between)
        mean_rel_var = np.sum(weights * (rel_vol ** 2), axis=1)
        tau = np.sqrt(v_within_target / np.maximum(1e-12, mean_rel_var))
        scale = tau[:, None, :] * rel_vol

        if self.use_log_space:
            loc = loc_adj.copy()
            loc[:, :, ~self.is_bps] = loc_adj[:, :, ~self.is_bps] - 0.5 * (scale[:, :, ~self.is_bps] ** 2)
        else:
            loc = loc_adj

        mean_nat = np.sum(weights * loc, axis=1)
        var_nat = np.sum(weights * (scale ** 2 + (loc - mean_nat[:, None, :]) ** 2), axis=1)
        std_nat = np.sqrt(np.maximum(1e-12, var_nat))
        cond_vol_display = np.where(self.is_bps[None, :], std_nat, std_nat * 100.0) if self.use_log_space else std_nat

        out = {
            "weights": weights,
            "loc": loc,
            "scale": scale,
            "lam": lam,
            "nu": nu,
            "lam_state": lam_s,
            "nu_state": nu_s,
            "use_log_space": self.use_log_space,
            "is_bps": self.is_bps,
            "pred_returns": mu_blend_0,
            "regime_probs": probs_0,
            "cond_vol_1y": cond_vol_display,
            "mean_native": mean_nat,
            "std_native": std_nat,
            "v_target_native": v_target,
            "v_between_share": v_between / np.maximum(1e-12, v_target),
        }
        if was_single:
            return {
                k: (v[0] if isinstance(v, np.ndarray) and v.ndim >= 2 and v.shape[0] == 1 else v)
                for k, v in out.items()
            }
        return out

    @staticmethod
    def _to_native_y(y: np.ndarray, is_bps: np.ndarray, use_log_space: bool) -> np.ndarray:
        if not use_log_space:
            return y.copy()
        y_nat = y.copy()
        pm = ~is_bps
        y_nat[..., pm] = np.log(np.maximum(1e-6, 1.0 + y[..., pm] / 100.0))
        return y_nat

    @staticmethod
    def _from_native_y(y_nat: np.ndarray, is_bps: np.ndarray, use_log_space: bool) -> np.ndarray:
        if not use_log_space:
            return y_nat.copy()
        y_out = y_nat.copy()
        pm = ~is_bps
        y_out[..., pm] = np.expm1(np.clip(y_nat[..., pm], -12.0, 5.0)) * 100.0
        return y_out

    @classmethod
    def mixture_pdf_cdf(cls, mix: dict[str, Any], y_eval: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        weights, loc = mix["weights"], mix["loc"]
        scale = np.maximum(1e-9, mix["scale"])
        lam, nu = mix["lam"], mix["nu"]
        is_bps, use_log = mix["is_bps"], bool(mix["use_log_space"])

        y_nat = cls._to_native_y(y_eval, is_bps, use_log)
        z = (y_nat[:, None, :] - loc) / scale
        pdf_nat = np.sum(weights * hansen_skewt_pdf(z, nu, lam) / scale, axis=1)
        cdf = np.sum(weights * hansen_skewt_cdf(z, nu, lam), axis=1)
        if use_log:
            jac = np.where(is_bps[None, :], 1.0, 1.0 / np.maximum(1e-4, 100.0 + y_eval))
            pdf_y = pdf_nat * jac
        else:
            pdf_y = pdf_nat
        return np.maximum(1e-300, pdf_y), np.clip(cdf, 0.0, 1.0)

    @classmethod
    def mixture_quantiles(cls, mix: dict[str, Any], qs: np.ndarray, n_grid: int = 181) -> np.ndarray:
        weights, loc = mix["weights"], mix["loc"]
        scale = np.maximum(1e-9, mix["scale"])
        lam = np.clip(mix["lam"], -0.95, 0.95)
        nu = np.maximum(mix["nu"], 2.05)
        is_bps, use_log = mix["is_bps"], bool(mix["use_log_space"])

        qs_arr = np.asarray(qs, dtype=np.float64)
        n, _, m = weights.shape
        nu_1, lam_1 = nu[:, :1, :], lam[:, :1, :]
        c_1, a_1, b_1 = _hansen_constants(nu_1, lam_1)
        scale_nu_1 = np.sqrt(nu_1 / (nu_1 - 2.0))
        inv_scale = 1.0 / scale
        w_inv_scale = weights * inv_scale
        exp_pow = -0.5 * (nu_1 + 1.0)
        inv_nu2 = 1.0 / (nu_1 - 2.0)
        bc_1 = b_1 * c_1
        one_minus_lam = 1.0 - lam_1
        one_plus_lam = 1.0 + lam_1

        q_min, q_max = float(np.min(qs_arr)), float(np.max(qs_arr))
        z_lo = hansen_skewt_ppf(np.full_like(nu_1, max(1e-6, q_min * 0.20)), nu_1, lam_1)
        z_hi = hansen_skewt_ppf(np.full_like(nu_1, min(1.0 - 1e-6, 1.0 - (1.0 - q_max) * 0.20)), nu_1, lam_1)
        base_lo = np.min(loc + scale * z_lo, axis=1)
        base_hi = np.max(loc + scale * z_hi, axis=1)

        u_grid = stats.t.ppf(np.linspace(0.0015, 0.9985, n_grid), df=5.0)
        t_grid = (u_grid - u_grid[0]) / (u_grid[-1] - u_grid[0])
        x_grid = base_lo[None, :, :] + t_grid[:, None, None] * (base_hi - base_lo)[None, :, :]

        pdf_grid = np.empty((n_grid, n, m), dtype=np.float64)
        for gi in range(n_grid):
            z = (x_grid[gi][:, None, :] - loc) * inv_scale
            bz_a = b_1 * z + a_1
            arg = bz_a / np.where(bz_a < 0.0, one_minus_lam, one_plus_lam)
            g_pdf = bc_1 * np.power(1.0 + (arg * arg) * inv_nu2, exp_pow)
            pdf_grid[gi] = np.sum(w_inv_scale * g_pdf, axis=1)

        z0 = (x_grid[0][:, None, :] - loc) * inv_scale
        z1 = (x_grid[-1][:, None, :] - loc) * inv_scale
        cdf_lo = np.sum(weights * _hansen_skewt_cdf_precomp(z0, nu_1, lam_1, a_1, b_1, scale_nu_1), axis=1)
        cdf_hi = np.sum(weights * _hansen_skewt_cdf_precomp(z1, nu_1, lam_1, a_1, b_1, scale_nu_1), axis=1)

        dx = np.diff(x_grid, axis=0)
        inc = 0.5 * (pdf_grid[:-1] + pdf_grid[1:]) * dx
        cum_raw = np.concatenate([np.zeros((1, n, m), dtype=np.float64), np.cumsum(inc, axis=0)], axis=0)
        cdf_grid = cdf_lo[None, :, :] + cum_raw * ((cdf_hi - cdf_lo) / np.maximum(1e-12, cum_raw[-1]))[None, :, :]

        out_nat = np.empty((len(qs_arr), n, m), dtype=np.float64)
        flat_n = n * m
        cdf_2d = cdf_grid.reshape(n_grid, flat_n)
        x_2d = x_grid.reshape(n_grid, flat_n)
        cols = np.arange(flat_n)

        for qi, q_val in enumerate(qs_arr):
            idx = np.sum(cdf_2d < q_val, axis=0)
            idx_hi = np.clip(idx, 1, n_grid - 1)
            idx_lo = idx_hi - 1
            c_lo, c_hi = cdf_2d[idx_lo, cols], cdf_2d[idx_hi, cols]
            x_lo, x_hi = x_2d[idx_lo, cols], x_2d[idx_hi, cols]
            frac = np.clip((q_val - c_lo) / np.maximum(1e-12, c_hi - c_lo), 0.0, 1.0)
            out_nat[qi] = (x_lo + frac * (x_hi - x_lo)).reshape(n, m)

        return cls._from_native_y(out_nat, is_bps, use_log)

    @classmethod
    def summarize_single(
        cls,
        mix_single: dict[str, Any],
        n_density_pts: int = 41,
    ) -> dict[str, Any]:
        """Full 34-asset distributional summary + smooth PDF density curves for mobile & sheets."""
        mix_b = {
            k: (v[None, ...] if isinstance(v, np.ndarray) and k in (
                "weights", "loc", "scale", "lam", "nu", "pred_returns", "cond_vol_1y",
                "mean_native", "std_native", "lam_state", "nu_state", "v_between_share"
            ) else v)
            for k, v in mix_single.items()
        }
        q_probs = np.array([0.01, 0.05, 0.10, 0.25, 0.50, 0.75, 0.90, 0.95, 0.99], dtype=np.float64)
        gl_x, gl_w = np.polynomial.legendre.leggauss(16)
        q_cvar = 0.025 * (gl_x + 1.0)
        w_cvar = 0.5 * gl_w

        q_all = cls.mixture_quantiles(mix_b, np.concatenate([q_probs, q_cvar]), n_grid=201)[:, 0, :]
        p1, p5, p10, p25, p50, p75, p90, p95, p99 = q_all[:9]
        cvar_5 = np.sum(w_cvar[:, None] * q_all[9:], axis=0)

        m = len(mrn.MAJOR_ASSETS_V2)
        is_bps = mix_b["is_bps"]
        _, cdf_0 = cls.mixture_pdf_cdf(mix_b, np.zeros((1, m), dtype=np.float64))
        prob_pos = (1.0 - cdf_0[0]) * 100.0

        drop_th = np.where(is_bps[None, :], -100.0, -20.0)
        gain_th = np.where(is_bps[None, :], 100.0, 20.0)
        _, cdf_drop = cls.mixture_pdf_cdf(mix_b, drop_th)
        _, cdf_gain = cls.mixture_pdf_cdf(mix_b, gain_th)
        prob_drop = cdf_drop[0] * 100.0
        prob_gain = (1.0 - cdf_gain[0]) * 100.0

        q_skew = (p90 + p10 - 2.0 * p50) / np.maximum(1e-6, p90 - p10)
        asym_ratio = (p90 - p50) / np.maximum(1e-6, p50 - p10)

        # Evaluate smooth n_density_pts PDF curves in simple % (or bps) space spanning [P1, P99]
        x_lo = np.where(is_bps, p1, np.maximum(-95.0, p1))
        x_hi = p99
        t_lin = np.linspace(0.0, 1.0, n_density_pts)
        # Build (n_density_pts, m) evaluation grid and call mixture_pdf_cdf per slice
        y_curves = x_lo[None, :] + t_lin[:, None] * (x_hi - x_lo)[None, :]  # (G, M)
        pdf_curves = np.empty_like(y_curves)
        for gi in range(n_density_pts):
            pdf_g, _ = cls.mixture_pdf_cdf(mix_b, y_curves[gi][None, :])
            pdf_curves[gi] = pdf_g[0]

        probs = mix_single["regime_probs"]
        order = np.argsort(probs)[::-1]
        primary_reg = mrn.REGIME_NAMES[int(order[0])]
        secondary_reg = mrn.REGIME_NAMES[int(order[1])]

        assets_out = []
        for j, a in enumerate(mrn.MAJOR_ASSETS_V2):
            p_max = float(np.max(pdf_curves[:, j]))
            pdf_norm = pdf_curves[:, j] / max(1e-12, p_max)
            assets_out.append(
                {
                    "asset": a.name,
                    "short_name": a.short_name,
                    "asset_class": a.asset_class,
                    "unit": a.unit,
                    "expected_1y": round(float(mix_single["pred_returns"][j]), 2),
                    "median_p50": round(float(p50[j]), 2),
                    "cond_vol_1y": round(float(mix_single["cond_vol_1y"][j]), 2),
                    "skew_q9010": round(float(q_skew[j]), 3),
                    "asym_ratio": round(float(asym_ratio[j]), 2),
                    "tail_nu": round(float(mix_single["nu_state"][j]), 2),
                    "state_lam": round(float(mix_single["lam_state"][j]), 3),
                    "between_var_share": round(float(mix_single["v_between_share"][j] * 100.0), 1),
                    "p1": round(float(p1[j]), 1),
                    "p5": round(float(p5[j]), 2),
                    "p10": round(float(p10[j]), 2),
                    "p25": round(float(p25[j]), 2),
                    "p75": round(float(p75[j]), 2),
                    "p90": round(float(p90[j]), 2),
                    "p95": round(float(p95[j]), 2),
                    "p99": round(float(p99[j]), 1),
                    "cvar_5pct": round(float(cvar_5[j]), 2),
                    "prob_pos_pct": round(float(prob_pos[j]), 1),
                    "prob_drop_pct": round(float(prob_drop[j]), 1),
                    "prob_gain_pct": round(float(prob_gain[j]), 1),
                    "density_x": [round(float(v), 2) for v in y_curves[:, j]],
                    "density_y": [round(float(v), 4) for v in pdf_norm],
                }
            )

        return {
            "primary_regime": primary_reg.replace("_", " "),
            "primary_prob_pct": round(float(probs[int(order[0])] * 100.0), 1),
            "secondary_regime": secondary_reg.replace("_", " "),
            "secondary_prob_pct": round(float(probs[int(order[1])] * 100.0), 1),
            "regime_probabilities_pct": {
                mrn.REGIME_NAMES[k].replace("_", " "): round(float(probs[k] * 100.0), 1)
                for k in range(len(mrn.REGIME_NAMES))
            },
            "assets": assets_out,
        }


# =============================================================================
# 5. STRICTLY PROPER DISTRIBUTIONAL BACKTEST ENGINE (GNEITING & RAFTERY 2007)
# =============================================================================

CRPS_Q_GRID = (np.arange(99, dtype=np.float64) + 0.5) / 99.0


def _aggregate_dist_metrics(
    nll: np.ndarray,
    crps: np.ndarray,
    pit: np.ndarray,
    q_key: np.ndarray,
    Y_act: np.ndarray,
    is_bps: np.ndarray,
) -> dict[str, Any]:
    per_asset = []
    trad_idx = [j for j in range(len(mrn.MAJOR_ASSETS_V2)) if not is_bps[j]]
    for j, a in enumerate(mrn.MAJOR_ASSETS_V2):
        ok = np.isfinite(Y_act[:, j]) & np.isfinite(nll[:, j]) & np.isfinite(crps[:, j])
        yk, nll_k, crps_k, pit_k = Y_act[ok, j], nll[ok, j], crps[ok, j], pit[ok, j]
        p5, p10, p25, p50, p75, p90, p95 = q_key[:, ok, j]

        pb5 = float(np.mean(np.where(yk >= p5, 0.05 * (yk - p5), -0.95 * (yk - p5))))
        pb50 = float(np.mean(0.50 * np.abs(yk - p50)))
        pb95 = float(np.mean(np.where(yk >= p95, 0.95 * (yk - p95), -0.05 * (yk - p95))))

        per_asset.append(
            {
                "Asset": a.short_name,
                "Column": a.name,
                "Class": a.asset_class,
                "Unit": a.unit,
                "N": int(len(yk)),
                "NLL": round(float(np.mean(nll_k)), 4),
                "CRPS": round(float(np.mean(crps_k)), 3),
                "Pinball_P5": round(pb5, 3),
                "Pinball_P50": round(pb50, 3),
                "Pinball_P95": round(pb95, 3),
                "TailBreach_P5_Pct": round(float(np.mean(yk < p5) * 100.0), 1),
                "TailBreach_P95_Pct": round(float(np.mean(yk > p95) * 100.0), 1),
                "Cov_50_Pct": round(float(np.mean((yk >= p25) & (yk <= p75)) * 100.0), 1),
                "Cov_90_Pct": round(float(np.mean((yk >= p5) & (yk <= p95)) * 100.0), 1),
                "PIT_KS": round(float(stats.kstest(pit_k, "uniform").statistic), 4),
                "PIT_Mean": round(float(np.mean(pit_k)), 3),
                "PIT_Std": round(float(np.std(pit_k)), 3),
            }
        )

    df = pd.DataFrame(per_asset)
    trad_df = df[df["Unit"] == "%"]
    yld_df = df[df["Unit"] == "bps"]
    pooled_pits = pit[:, trad_idx][np.isfinite(Y_act[:, trad_idx])]
    summary = {
        "nll_all34": round(float(df["NLL"].mean()), 4),
        "nll_trad31": round(float(trad_df["NLL"].mean()), 4),
        "nll_yields3": round(float(yld_df["NLL"].mean()), 4),
        "crps_trad31_pct": round(float(trad_df["CRPS"].mean()), 3),
        "crps_yields3_bps": round(float(yld_df["CRPS"].mean()), 2),
        "pinball_p5_trad31": round(float(trad_df["Pinball_P5"].mean()), 3),
        "pinball_p95_trad31": round(float(trad_df["Pinball_P95"].mean()), 3),
        "tail_breach_p5_pct": round(float(df["TailBreach_P5_Pct"].mean()), 2),
        "tail_breach_p95_pct": round(float(df["TailBreach_P95_Pct"].mean()), 2),
        "cov_50_pct": round(float(df["Cov_50_Pct"].mean()), 2),
        "cov_90_pct": round(float(df["Cov_90_Pct"].mean()), 2),
        "avg_pit_ks": round(float(df["PIT_KS"].mean()), 4),
        "pooled_pit_ks_trad31": round(float(stats.kstest(pooled_pits, "uniform").statistic), 4),
        "avg_pit_mean": round(float(df["PIT_Mean"].mean()), 3),
        "avg_pit_std": round(float(df["PIT_Std"].mean()), 3),
    }
    return {"summary": summary, "per_asset_df": df, "pit": pit, "q_key": q_key}


def evaluate_gaussian_baseline(
    mu: np.ndarray, sigma: np.ndarray, Y_act: np.ndarray, is_bps: np.ndarray
) -> dict[str, Any]:
    sig = np.maximum(1e-6, sigma)
    z = (Y_act - mu) / sig
    pdf = stats.norm.pdf(z) / sig
    cdf = stats.norm.cdf(z)
    nll = -np.log(np.maximum(1e-300, pdf))

    z_grid = stats.norm.ppf(CRPS_Q_GRID)
    q_vals = mu[None, :, :] + sig[None, :, :] * z_grid[:, None, None]
    diff = Y_act[None, :, :] - q_vals
    crps_q = 2.0 * np.mean(
        np.where(diff >= 0.0, CRPS_Q_GRID[:, None, None] * diff, (CRPS_Q_GRID[:, None, None] - 1.0) * diff),
        axis=0,
    )
    key_qs = np.array([0.05, 0.10, 0.25, 0.50, 0.75, 0.90, 0.95])
    q_key = mu[None, :, :] + sig[None, :, :] * stats.norm.ppf(key_qs)[:, None, None]
    return _aggregate_dist_metrics(nll, crps_q, cdf, q_key, Y_act, is_bps)


def evaluate_v61_mixture(mix: dict[str, Any], Y_act: np.ndarray) -> dict[str, Any]:
    is_bps = mix["is_bps"]
    pdf, cdf = EconMoENetV61.mixture_pdf_cdf(mix, Y_act)
    nll = -np.log(np.maximum(1e-300, pdf))

    key_qs = np.array([0.05, 0.10, 0.25, 0.50, 0.75, 0.90, 0.95], dtype=np.float64)
    q_all = EconMoENetV61.mixture_quantiles(mix, np.concatenate([CRPS_Q_GRID, key_qs]), n_grid=181)
    q_vals = q_all[:len(CRPS_Q_GRID)]
    q_key = q_all[len(CRPS_Q_GRID):]

    diff = Y_act[None, :, :] - q_vals
    crps_q = 2.0 * np.mean(
        np.where(diff >= 0.0, CRPS_Q_GRID[:, None, None] * diff, (CRPS_Q_GRID[:, None, None] - 1.0) * diff),
        axis=0,
    )
    return _aggregate_dist_metrics(nll, crps_q, cdf, q_key, Y_act, is_bps)


# =============================================================================
# 6. GOOGLE SHEETS TAB BUILDERS, HEATMAPS & NATIVE CHARTS
# =============================================================================


def build_executive_summary_tab(
    dest_id: str,
    agent2_id: str,
    latest_dt: pd.Timestamp,
    n_windows: int,
    var_ratio: float,
    cons_sum: dict[str, Any],
    bench_summary: dict[str, Any],
) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["Agent 8: EconMoE-Net v6.1 — Zero-Training Multi-Asset Return Distribution Network", "", "", "", "", ""],
        ["Generated_UTC", datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M UTC"), "Latest_Market_Date", str(latest_dt.date()), "Trained_Params", 0],
        ["Destination_Sheet_ID", dest_id, "Source_Agent2_ID", agent2_id or "Local CSV", "Var_Conservation_u1", round(var_ratio, 4)],
        ["Architecture", "7-Regime Hansen (1994) Skewed Student-t Mixture + 4-Factor Structural Macro Cubature (9x7=63) + 86-State FiLM + HAR-RV", "", "", "", ""],
        ["Live_Consensus_Regime", cons_sum["primary_regime"], "Primary_Prob_Pct", cons_sum["primary_prob_pct"], "Secondary_Regime", f"{cons_sum['secondary_regime']} ({cons_sum['secondary_prob_pct']}%)"],
        [""],
        ["SECTION 1: BLIND 20-YEAR DISTRIBUTIONAL VALIDATION SCORECARD (0 TRAINED PARAMS)", "", "", "", "", ""],
        ["Suite", "Model", "NLL_All34", "CRPS_Trad31_Pct", "CRPS_Yields3_bps", "Cov90_Pct / PIT_SD"],
    ]

    for suite_lbl, key in [
        ("Strictly Causal Env-Only (u=1.00)", "causal_env_only"),
        ("Strictly Causal Stage-1 Auto (u=0.85)", "causal_stage1"),
        ("Oracle 1Y Macro Conditional (u=0.00)", "oracle_1y_macro"),
    ]:
        s5 = bench_summary["suites"][key]["v5_gaussian"]
        s6 = bench_summary["suites"][key]["v61_full_skewt"]
        rows.append([suite_lbl, "EconMoE-Net v5 Gaussian (Baseline)", s5["nll_all34"], s5["crps_trad31_pct"], s5["crps_yields3_bps"], f"{s5['cov_90_pct']}% / {s5['avg_pit_std']}"])
        rows.append([suite_lbl, "EconMoE-Net v6.1 FULL Skewed-t Mixture", s6["nll_all34"], s6["crps_trad31_pct"], s6["crps_yields3_bps"], f"{s6['cov_90_pct']}% / {s6['avg_pit_std']}"])

    st = bench_summary["static_gaussian_prior"]
    rows.append(["Unconditional Baseline", "Static Gaussian Prior (alpha_eq, base_vol)", st["nll_all34"], st["crps_trad31_pct"], st["crps_yields3_bps"], f"{st['cov_90_pct']}% / {st['avg_pit_std']}"])

    rows.extend([
        [""],
        ["SECTION 2: FIRST-PRINCIPLES DISTRIBUTIONAL THEORIES ENCODED (ZERO P-HACKING)", "", "", "", "", ""],
        ["Metric", "Theory_Mechanism", "Role_in_Distribution", "Observable_Anchor", "Asset_Scope", "Trained_Params"],
        ["Pillar 1", "Analytical 7-Regime Mixture & Law of Total Moments (Bishop 1994)", "Between-regime variance, multimodality & regime-heteroskedastic skew", "EconMoE v5 Layer 2/3 probs & experts", "All 34 Assets", 0],
        ["Pillar 2", "Exact Law-of-Total-Variance Conservation + Macro R^2 Bounds (Roll 1988; Meese-Rogoff 1983)", "Conserves Var_within + Var_between = V_target across u in [0,1]", "Asset-class macro R^2 bounds (0.12-0.40)", "All 34 Assets", 0],
        ["Pillar 3", "4-Factor Structural Macro Shock Cubature (Blanchard-Quah 1989; Stroud 1971)", "Propagates Demand/Supply/Monetary/Fiscal uncertainty nonlinearly (63 comps)", "9-point degree-3 positive cubature", "All 34 Assets", 0],
        ["Pillar 4", "Ito / Lognormal Compounding & Limited Liability", "Strict R > -100%, exact volatility drag -0.5*sigma^2 & Jacobian", "Log-return space (prices) / bps (yields)", "31 Price + 3 Yields", 0],
        ["Pillar 5", "Heston/OU 1Y Variance Reversion + VRP-Debiased VIX3M + MOVE*Duration + Merton + Storage + HAR-RV", "State-conditional 1-year volatility scaling without short-term panic blowup", "^VIX, ^VIX3M, ^MOVE, HY OAS, EIA/USDA, HAR", "All 34 Assets", 0],
        ["Pillar 6", "Asset-Class Skewness & Clark (1973) Student-t Vol-of-Vol Tails", "NFCI Growth-at-Risk, Merton HYG, Bond Convexity/ZLB, Stockout/Cost, FX Carry-Crash", "NFCI, Buffett Z, Y10Y, Inv/STU, 2Y Spreads", "All 34 Assets", 0],
        [""],
        ["SECTION 3: WORKBOOK TAB DIRECTORY", "", "", "", "", ""],
        ["Tab_Name", "Description", "Rows", "Key_Visuals", "Causal_Status", ""],
        ["Executive_Summary", "Agent 8 v6.1 headline calibration scorecard, theory table & tab directory", "~35", "Scorecards", "Strictly Causal + Oracle", ""],
        ["Visual_Dashboard", "6 native Google Sheets charts: Return Fan, CVaR 5%, Prob(>0), Skewness, Benchmarks & S&P 500 Fan", "~240", "6 Native Charts", "Live + 20Y History", ""],
        ["Live_Return_Distributions", "34-asset full quantiles (P5-P95), CVaR 5%, Skew, Nu & P(>0) across Consensus, Stage-1 & Env-Only", "35", "Heatmaps", "Live 2027 + Causal", ""],
        ["Scenario_Distribution_Matrix", "13 macro scenarios (Consensus, Stage-1, Env-Only + 10 stress regimes) median, P5, CVaR5 & P95", "~65", "Heatmaps", "Conditional Scenarios", ""],
        ["Historical_Fan_Backtest", f"{n_windows} rolling 1Y Causal Stage-1 P5/P25/P50/P75/P95 fans vs realized returns & PIT (8 bellwethers)", str(n_windows + 1), "Fan Data", "Zero Lookahead", ""],
        ["Distributional_Benchmarks", "Blind 20Y NLL, CRPS, Pinball, Cov90 & PIT KS across all suites, 19Y annual slice & 34 assets", "~65", "Heatmaps", "Blind 20Y Validation", ""],
    ])
    return mrn.normalize_rect(rows)


def build_live_distributions_tab(
    cons_sum: dict[str, Any],
    s1_sum: dict[str, Any],
    env_sum: dict[str, Any],
) -> pd.DataFrame:
    s1_map = {r["asset"]: r for r in s1_sum["assets"]}
    env_map = {r["asset"]: r for r in env_sum["assets"]}
    rows = []
    for r in cons_sum["assets"]:
        col = r["asset"]
        rs1 = s1_map[col]
        renv = env_map[col]
        rows.append(
            {
                "Asset": r["short_name"],
                "Asset_Class": r["asset_class"],
                "Unit": r["unit"],
                "Cons_Mean_1Y": r["expected_1y"],
                "Cons_Median_P50": r["median_p50"],
                "Cons_Cond_Vol": r["cond_vol_1y"],
                "Cons_Skew_Q9010": r["skew_q9010"],
                "Cons_Tail_Nu": r["tail_nu"],
                "Cons_P5": r["p5"],
                "Cons_P10": r["p10"],
                "Cons_P25": r["p25"],
                "Cons_P75": r["p75"],
                "Cons_P90": r["p90"],
                "Cons_P95": r["p95"],
                "Cons_CVaR_5pct": r["cvar_5pct"],
                "Cons_Prob_Pos_Pct": r["prob_pos_pct"],
                "Cons_Prob_Drop_Pct": r["prob_drop_pct"],
                "Cons_Prob_Gain_Pct": r["prob_gain_pct"],
                "Stage1_P50": rs1["median_p50"],
                "Stage1_P5": rs1["p5"],
                "Stage1_P95": rs1["p95"],
                "Stage1_CVaR5": rs1["cvar_5pct"],
                "Stage1_Prob_Pos": rs1["prob_pos_pct"],
                "EnvOnly_P50": renv["median_p50"],
                "EnvOnly_P5": renv["p5"],
                "EnvOnly_P95": renv["p95"],
                "EnvOnly_CVaR5": renv["cvar_5pct"],
            }
        )
    return pd.DataFrame(rows)


def build_scenario_matrix_tab(scenario_summaries: dict[str, dict[str, Any]]) -> list[list[Any]]:
    key_assets = [
        "S&P 500", "Nasdaq Composite", "US 20+Y Treasury (TLT)", "US High Yield (HYG)",
        "Gold (USD/oz)", "WTI Crude (USD/bbl)", "Natural Gas (USD/MMBtu)", "USD/JPY", "US 10Y Yield (pct)",
    ]
    short_hdrs = ["S&P 500", "Nasdaq", "TLT", "HYG", "Gold", "WTI Oil", "NatGas", "USD/JPY", "US 10Y (bp)"]
    rows: list[list[Any]] = [
        ["Agent 8: Multi-Scenario Return Distribution Matrix (Median P50, Downside P5, CVaR 5% & Prob > 0)", "", "", "", "", "", "", "", "", "", "", ""],
        [""],
        ["SECTION 1: SCENARIO MEDIAN 1-YEAR RETURNS (P50)", "", "", "", "", "", "", "", "", "", "", ""],
        ["Scenario", "Primary_Regime", "Prob_Pct"] + short_hdrs,
    ]
    for sc_name, sc_sum in scenario_summaries.items():
        amap = {a["asset"]: a for a in sc_sum["assets"]}
        rows.append([sc_name, sc_sum["primary_regime"], sc_sum["primary_prob_pct"]] + [amap[k]["median_p50"] for k in key_assets])

    rows.extend([
        [""],
        ["SECTION 2: SCENARIO 5TH-PERCENTILE DOWNSIDE TAIL (P5 VaR)", "", "", "", "", "", "", "", "", "", "", ""],
        ["Scenario", "Primary_Regime", "Prob_Pct"] + short_hdrs,
    ])
    for sc_name, sc_sum in scenario_summaries.items():
        amap = {a["asset"]: a for a in sc_sum["assets"]}
        rows.append([sc_name, sc_sum["primary_regime"], sc_sum["primary_prob_pct"]] + [amap[k]["p5"] for k in key_assets])

    rows.extend([
        [""],
        ["SECTION 3: SCENARIO EXPECTED SHORTFALL (CVaR 5% TAIL AVERAGE)", "", "", "", "", "", "", "", "", "", "", ""],
        ["Scenario", "Primary_Regime", "Prob_Pct"] + short_hdrs,
    ])
    for sc_name, sc_sum in scenario_summaries.items():
        amap = {a["asset"]: a for a in sc_sum["assets"]}
        rows.append([sc_name, sc_sum["primary_regime"], sc_sum["primary_prob_pct"]] + [amap[k]["cvar_5pct"] for k in key_assets])

    rows.extend([
        [""],
        ["SECTION 4: SCENARIO PROBABILITY OF POSITIVE 1Y RETURN P(R > 0, %)", "", "", "", "", "", "", "", "", "", "", ""],
        ["Scenario", "Primary_Regime", "Prob_Pct"] + short_hdrs,
    ])
    for sc_name, sc_sum in scenario_summaries.items():
        amap = {a["asset"]: a for a in sc_sum["assets"]}
        rows.append([sc_name, sc_sum["primary_regime"], sc_sum["primary_prob_pct"]] + [amap[k]["prob_pos_pct"] for k in key_assets])

    return mrn.normalize_rect(rows)


def build_historical_fan_tab(
    dates: pd.DatetimeIndex,
    end_dates: pd.DatetimeIndex,
    ev_stage1: dict[str, Any],
    Y_real: np.ndarray,
    asset_idx: dict[str, int],
) -> pd.DataFrame:
    q_key = ev_stage1["q_key"]  # (7, N, 34): [P5, P10, P25, P50, P75, P90, P95]
    pit = ev_stage1["pit"]
    df = pd.DataFrame({
        "Start_Date": dates.strftime("%Y-%m-%d"),
        "End_Date": end_dates.strftime("%Y-%m-%d"),
    })
    for short_key, col_name in FAN_BELLWETHER_ASSETS:
        j = asset_idx[col_name]
        df[f"{short_key}_P5"] = np.round(q_key[0, :, j], 2)
        df[f"{short_key}_P25"] = np.round(q_key[2, :, j], 2)
        df[f"{short_key}_P50"] = np.round(q_key[3, :, j], 2)
        df[f"{short_key}_P75"] = np.round(q_key[4, :, j], 2)
        df[f"{short_key}_P95"] = np.round(q_key[6, :, j], 2)
        df[f"{short_key}_Actual"] = np.round(Y_real[:, j], 2)
        df[f"{short_key}_PIT"] = np.round(pit[:, j], 3)
    return df


def build_benchmarks_tab(
    bench_rows: list[dict[str, Any]],
    per_asset_comp: list[dict[str, Any]],
) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["Agent 8: Strictly Proper Distributional Backtest Benchmarks (20-Year Blind Validation, 0 Trained Params)", "", "", "", "", "", "", "", "", "", "", ""],
        [""],
        ["SECTION 1: AGGREGATE BENCHMARK SCORECARD (NLL, CRPS, PINBALL, COVERAGE & PIT CALIBRATION)", "", "", "", "", "", "", "", "", "", "", ""],
        ["Suite", "Model", "NLL_All34", "CRPS_Trad31", "CRPS_Ylds3", "PB5", "PB95", "P5_Breach_Pct", "P95_Breach_Pct", "Cov50_Pct", "Cov90_Pct", "PIT_KS / SD"],
    ]
    for b in bench_rows:
        rows.append([
            b["suite"], b["model"], b["nll_all34"], b["crps_trad31_pct"], b["crps_yields3_bps"],
            b["pinball_p5_trad31"], b["pinball_p95_trad31"], b["tail_breach_p5_pct"], b["tail_breach_p95_pct"],
            b["cov_50_pct"], b["cov_90_pct"], f"{b['avg_pit_ks']:.3f} / {b['avg_pit_std']:.3f}",
        ])

    rows.extend([
        [""],
        ["SECTION 2: COMPLETE 34-ASSET CALIBRATION BREAKDOWN (v6.1 SKEWED-T vs v5 GAUSSIAN)", "", "", "", "", "", "", "", "", "", "", ""],
        ["Asset", "Class", "Unit", "Env_NLL_v5", "Env_NLL_v61", "Env_dNLL", "Env_CRPS_v61", "Env_Cov90", "S1_dNLL", "S1_dCRPS", "Orc_dNLL", "Orc_Cov90"],
    ])
    for r in per_asset_comp:
        rows.append([
            r["Asset"], r["Class"], r["Unit"], r["EnvOnly_NLL_v5"], r["EnvOnly_NLL_v61"], r["EnvOnly_dNLL"],
            r["EnvOnly_CRPS_v61"], r["EnvOnly_Cov90_v61"], r["Stage1_dNLL"], r["Stage1_dCRPS"],
            r["Oracle_dNLL"], r["Oracle_Cov90_v61"],
        ])
    return mrn.normalize_rect(rows)


def build_visual_dashboard_sheet(
    cons_sum: dict[str, Any],
    bench_rows: list[dict[str, Any]],
    fan_df: pd.DataFrame,
) -> tuple[list[list[Any]], dict[str, int]]:
    """
    Visual_Dashboard tab:
      - Cols A..T (0..19): clean executive gallery canvas hosting 6 native Google Sheets charts.
      - Cols W.. (22+): structured chart data tables referenced by rebuild_charts.
    """
    trad = [a for a in cons_sum["assets"] if a["unit"] == "%"]
    all_a = cons_sum["assets"]
    # Selected key benchmarks for Chart 5 (6 rows: v5 vs v6.1 across 3 suites)
    key_b = [b for b in bench_rows if b["suite"] in ("Causal Env-Only", "Causal Stage-1", "Oracle 1Y Macro") and ("v5" in b["model"] or "FULL" in b["model"])]
    n_fan = len(fan_df)
    n_trad = len(trad)
    n_all = len(all_a)
    n_bench = len(key_b)

    total_rows = max(n_fan + 3, n_all + 3, 95)
    total_cols = 47
    grid: list[list[Any]] = [[""] * total_cols for _ in range(total_rows)]

    grid[0][0] = "AGENT 8: ECONMOE-NET V6.1 RETURN DISTRIBUTION DASHBOARD (ZERO-TRAINING SKEWED STUDENT-T MIXTURE)"
    grid[1][0] = "Interactive visual gallery: 1Y Return Fan (P5-P95), CVaR 5% Tail Risk, Prob(>0), Skewness Profile, Blind 20Y Benchmarks & Historical S&P 500 Predictive Fan."

    # Helper data blocks starting at col W (index 22):
    # Block 1 (cols 22..27): 31 Tradable Assets Fan [Asset, P5, P25, P50, P75, P95]
    grid[1][22:28] = ["Asset_Trad", "P5", "P25", "Median_P50", "P75", "P95"]
    for i, a in enumerate(trad):
        grid[2 + i][22:28] = [a["short_name"], a["p5"], a["p25"], a["median_p50"], a["p75"], a["p95"]]

    # Block 2 (cols 28..30): 31 Tradable Assets Downside Tail [Asset, P5_VaR, CVaR_5pct]
    grid[1][28:31] = ["Asset_Tail", "P5_VaR", "CVaR_5pct"]
    for i, a in enumerate(trad):
        grid[2 + i][28:31] = [a["short_name"], a["p5"], a["cvar_5pct"]]

    # Block 3 (cols 31..34): All 34 Assets Prob(>0), CondVol, Skew [Asset, Prob_Pos, Cond_Vol, Skew]
    grid[1][31:35] = ["Asset_All", "Prob_Pos_Pct", "Cond_Vol_1Y", "Skew_Q9010"]
    for i, a in enumerate(all_a):
        grid[2 + i][31:35] = [a["short_name"], a["prob_pos_pct"], a["cond_vol_1y"], a["skew_q9010"]]

    # Block 4 (cols 35..37): Benchmarks [Label, NLL_All34, CRPS_Trad31]
    grid[1][35:38] = ["Benchmark_Model", "NLL_All34", "CRPS_Trad31_Pct"]
    for i, b in enumerate(key_b):
        short_lbl = f"{b['suite'].replace('Causal ', '')} ({'v6.1' if 'FULL' in b['model'] else 'v5'})"
        grid[2 + i][35:38] = [short_lbl, b["nll_all34"], b["crps_trad31_pct"]]

    # Block 5 (cols 38..44): Historical S&P 500 Causal Stage-1 Predictive Fan [End_Date, P5, P25, P50, P75, P95, Actual]
    grid[1][38:45] = ["End_Date", "SP500_P5", "SP500_P25", "SP500_P50", "SP500_P75", "SP500_P95", "SP500_Actual"]
    for i in range(n_fan):
        r = fan_df.iloc[i]
        grid[2 + i][38:45] = [
            str(r["End_Date"])[:7],
            float(r["SP500_P5"]),
            float(r["SP500_P25"]),
            float(r["SP500_P50"]),
            float(r["SP500_P75"]),
            float(r["SP500_P95"]),
            float(r["SP500_Actual"]) if pd.notna(r["SP500_Actual"]) else "",
        ]

    meta = {"n_trad": n_trad, "n_all": n_all, "n_bench": n_bench, "n_fan": n_fan}
    return grid, meta


def build_chart_specs(meta: dict[str, int]) -> list[dict[str, Any]]:
    tab = "Visual_Dashboard"
    n_trad, n_all, n_bench, n_fan = meta["n_trad"], meta["n_all"], meta["n_bench"], meta["n_fan"]
    return [
        {
            "target_tab": tab,
            "anchor_row": 3,
            "anchor_col": 0,
            "width": 660,
            "height": 520,
            "title": "1. Consensus 2027 1Y Return Distribution Fan (P5 / P25 / Median / P75 / P95, %)",
            "chart_type": "BAR",
            "x_title": "1-Year Return (%)",
            "y_left_title": "Major Global Asset",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 22, "ec": 23},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 23, "ec": 24, "axis": "LEFT_AXIS", "color": "#D93025"},
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 25, "ec": 26, "axis": "LEFT_AXIS", "color": "#1F4E78"},
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 27, "ec": 28, "axis": "LEFT_AXIS", "color": "#0F9D58"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 3,
            "anchor_col": 10,
            "width": 660,
            "height": 520,
            "title": "2. Consensus 2027 Downside Tail Risk: 5th Percentile VaR vs CVaR 5% Expected Shortfall (%)",
            "chart_type": "BAR",
            "x_title": "Downside Tail Return (%)",
            "y_left_title": "Major Global Asset",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 28, "ec": 29},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 29, "ec": 30, "axis": "LEFT_AXIS", "color": "#F4B400"},
                {"tab": tab, "sr": 1, "er": 2 + n_trad, "sc": 30, "ec": 31, "axis": "LEFT_AXIS", "color": "#D93025"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 31,
            "anchor_col": 0,
            "width": 660,
            "height": 380,
            "title": "3. Consensus 2027 Probability of Positive 1Y Return P(R > 0, %) across All 34 Assets",
            "chart_type": "COLUMN",
            "x_title": "Global Asset",
            "y_left_title": "Probability of Gain (%)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_all, "sc": 31, "ec": 32},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_all, "sc": 32, "ec": 33, "axis": "LEFT_AXIS", "color": "#0F9D58"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 31,
            "anchor_col": 10,
            "width": 660,
            "height": 380,
            "title": "4. First-Principles Quantile Skewness Profile (Negative Equity/HYG/JPY vs Positive Commodity/TLT)",
            "chart_type": "COLUMN",
            "x_title": "Global Asset",
            "y_left_title": "Quantile Skewness (Q90/10)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_all, "sc": 31, "ec": 32},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_all, "sc": 34, "ec": 35, "axis": "LEFT_AXIS", "color": "#1F4E78"},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 52,
            "anchor_col": 0,
            "width": 660,
            "height": 360,
            "title": "5. Blind 20-Year Benchmark: Log Predictive Score (NLL) & CRPS (v6.1 Skewed-t vs v5 Gaussian)",
            "chart_type": "COMBO",
            "x_title": "Suite & Model",
            "y_left_title": "Log Predictive Score NLL (lower=better)",
            "y_right_title": "Tradable 31 CRPS (%, lower=better)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_bench, "sc": 35, "ec": 36},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_bench, "sc": 36, "ec": 37, "axis": "LEFT_AXIS", "type": "COLUMN", "color": "#1F4E78"},
                {"tab": tab, "sr": 1, "er": 2 + n_bench, "sc": 37, "ec": 38, "axis": "RIGHT_AXIS", "type": "LINE", "color": "#D93025", "line_width": 3},
            ],
        },
        {
            "target_tab": tab,
            "anchor_row": 52,
            "anchor_col": 10,
            "width": 660,
            "height": 360,
            "title": "6. Strictly Causal 1Y Predictive Fan (2008-2026): S&P 500 Actual vs Causal Stage-1 P5 / P50 / P95",
            "chart_type": "LINE",
            "x_title": "1Y Window End Month",
            "y_left_title": "1-Year Return (%)",
            "domain": {"tab": tab, "sr": 1, "er": 2 + n_fan, "sc": 38, "ec": 39},
            "series": [
                {"tab": tab, "sr": 1, "er": 2 + n_fan, "sc": 39, "ec": 40, "axis": "LEFT_AXIS", "color": "#D93025", "line_width": 1, "dashed": True},
                {"tab": tab, "sr": 1, "er": 2 + n_fan, "sc": 41, "ec": 42, "axis": "LEFT_AXIS", "color": "#1F4E78", "line_width": 2, "dashed": True},
                {"tab": tab, "sr": 1, "er": 2 + n_fan, "sc": 43, "ec": 44, "axis": "LEFT_AXIS", "color": "#0F9D58", "line_width": 1, "dashed": True},
                {"tab": tab, "sr": 1, "er": 2 + n_fan, "sc": 44, "ec": 45, "axis": "LEFT_AXIS", "color": "#000000", "line_width": 2},
            ],
        },
    ]


def build_color_scale_specs(tab_rows_map: dict[str, list[list[str]]]) -> list[dict[str, Any]]:
    rules: list[dict[str, Any]] = []

    def add_rg(tab: str, sr: int, er: int, sc: int, ec: int, vmin: float, vmid: float, vmax: float) -> None:
        if er > sr and ec > sc:
            rules.append({
                "tab": tab, "start_row": sr, "end_row": er, "start_col": sc, "end_col": ec,
                "min_hex": "#F4CCCC", "min_val": vmin, "mid_hex": "#FFFFFF", "mid_val": vmid, "max_hex": "#B7E1CD", "max_val": vmax,
            })

    def add_inv_rg(tab: str, sr: int, er: int, sc: int, ec: int, vmin: float, vmid: float, vmax: float) -> None:
        if er > sr and ec > sc:
            rules.append({
                "tab": tab, "start_row": sr, "end_row": er, "start_col": sc, "end_col": ec,
                "min_hex": "#B7E1CD", "min_val": vmin, "mid_hex": "#FFFFFF", "mid_val": vmid, "max_hex": "#F4CCCC", "max_val": vmax,
            })

    if "Live_Return_Distributions" in tab_rows_map:
        nr = len(tab_rows_map["Live_Return_Distributions"])
        add_rg("Live_Return_Distributions", 1, nr, 3, 5, -15.0, 0.0, 20.0)     # Mean & Median
        add_rg("Live_Return_Distributions", 1, nr, 6, 7, -0.25, 0.0, 0.25)     # Skew
        add_rg("Live_Return_Distributions", 1, nr, 14, 15, -60.0, -25.0, 0.0)  # CVaR 5%
        add_rg("Live_Return_Distributions", 1, nr, 15, 16, 30.0, 50.0, 80.0)   # Prob > 0

    if "Distributional_Benchmarks" in tab_rows_map:
        b_rows = tab_rows_map["Distributional_Benchmarks"]
        for i, r in enumerate(b_rows):
            if r and r[0] == "Asset":
                add_inv_rg("Distributional_Benchmarks", i + 1, len(b_rows), 5, 6, -0.20, 0.0, 0.15)  # Env dNLL
                add_inv_rg("Distributional_Benchmarks", i + 1, len(b_rows), 8, 9, -0.20, 0.0, 0.15)  # S1 dNLL
                add_inv_rg("Distributional_Benchmarks", i + 1, len(b_rows), 10, 11, -0.20, 0.0, 0.15) # Orc dNLL
                break

    return rules


def publish_agent8_to_sheets(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    backend: str = "auto",
) -> None:
    """Reuse Agent 7's Apps Script / API / gsheets bridge cleanly (read-only call into mrn)."""
    if not dest_id:
        raise ValueError("Agent 8 destination Google Sheet ID is empty. Pass --dest-id or set RETURN_DIST_SHEET_ID.")
    chosen = mrn.resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} Agent 8 tabs + heatmaps + {len(chart_specs)} charts via {chosen} -> {dest_id}", flush=True)

    if chosen == "webapp":
        for tab_idx, (tab_name, csv_path, freeze_col_a, is_multi) in enumerate(tab_specs):
            with csv_path.open("r", encoding="utf-8", newline="") as f:
                all_rows = list(csv.reader(f))
            n_rows = len(all_rows)
            n_cols = max((len(r) for r in all_rows), default=1)
            print(f"  Uploading '{tab_name}' ({n_rows} rows x {n_cols} cols)...", flush=True)

            mrn.call_apps_script({
                "action": "prepare_tab",
                "dest_id": dest_id,
                "tab_name": tab_name,
                "rename_sheet1": tab_idx == 0,
                "rows": n_rows,
                "cols": n_cols,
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
                    "action": "write_chunk",
                    "dest_id": dest_id,
                    "tab_name": tab_name,
                    "start_row": start + 1,
                    "values": chunk,
                })

            sec_rows, sub_rows = [], []
            if is_multi:
                for idx, r in enumerate(all_rows):
                    if idx > 0 and r and str(r[0]).startswith("SECTION "):
                        sec_rows.append(idx + 1)
                    elif idx > 0 and r and str(r[0]).strip() in SUBHEADER_TOKENS:
                        sub_rows.append(idx + 1)

            mrn.call_apps_script({
                "action": "format_tab",
                "dest_id": dest_id,
                "tab_name": tab_name,
                "n_cols": n_cols,
                "freeze_col_a": freeze_col_a,
                "section_rows": sec_rows,
                "subheader_rows": sub_rows,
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
# 7. MAIN AGENT 8 PIPELINE ORCHESTRATOR
# =============================================================================


def main() -> None:
    verify_hansen_skewt_identities()

    parser = argparse.ArgumentParser(description="Agent 8: EconMoE-Net v6.1 Zero-Training Return Distribution Network")
    parser.add_argument("--agent2-id", default=DEFAULT_AGENT2_ID, help="Agent 2 Preprocessed Data Google Sheet ID")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Agent 8 Destination Google Sheet ID")
    parser.add_argument("--proc-dir", default=str(BASE_DIR / "data" / "processed"), help="Local Agent 2 CSV directory")
    parser.add_argument("--cache-dir", default=str(BASE_DIR / "data" / "macro_regime"), help="External v4/v5 state cache root")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "return_distribution"), help="Output directory for Agent 8")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Use existing local Agent 2 CSVs")
    parser.add_argument("--skip-ext-fetch", action="store_true", help="Use existing cached external v4/v5 CSVs")
    parser.add_argument("--skip-upload", action="store_true", help="Save local CSVs & JSON without uploading to Sheets")
    parser.add_argument("--sync-android-fallback", action="store_true", help="Also copy return_distribution.json into android-app assets")
    args = parser.parse_args()

    proc_dir = Path(args.proc_dir)
    cache_dir = Path(args.cache_dir)
    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    print("[1/6] Loading Agent 2 processed data & 86 observable environment states...", flush=True)
    pre_df, rat_df, ml_df = mrn.load_agent2_inputs(proc_dir, args.agent2_id, args.skip_fetch, args.backend)
    eia_df, usda_df, yf_v4_df = mrn.load_v4_external_states(cache_dir, skip_v4_fetch=args.skip_ext_fetch)
    reer_df, cred_df, nfci_df, cfx_df = mrn.load_v5_external_states(cache_dir, skip_v4_fetch=args.skip_ext_fetch)

    print("[2/6] Building 1-year 7-input macro, 86-env-state & strictly causal 34-asset HAR-RV panel...", flush=True)
    X_real_df, X_trail_df, Y_real_df, latest_macro, latest_dt = mrn.build_1y_panel_v2(pre_df, rat_df)
    dates = X_real_df.index
    end_dates = pd.DatetimeIndex([d + pd.offsets.MonthEnd(12) for d in dates])
    S_df, latest_env = mrn.build_env_state_panel(
        pre_df, rat_df, ml_df, dates,
        eia_df=eia_df, usda_df=usda_df, yf_df=yf_v4_df,
        reer_df=reer_df, cred_df=cred_df, nfci_df=nfci_df, cfx_df=cfx_df,
    )
    HAR_df, latest_har = build_causal_har_vol_panel(pre_df, dates)

    X_real = X_real_df.to_numpy(dtype=np.float64)
    X_trail = X_trail_df.to_numpy(dtype=np.float64)
    Y_real = Y_real_df.to_numpy(dtype=np.float64)
    S_all = S_df.to_numpy(dtype=np.float64)
    HAR_all = HAR_df.to_numpy(dtype=np.float64)
    n = len(dates)
    print(f"  Panel: {n} rolling 1Y windows ({dates[0]:%Y-%m} -> {dates[-1]:%Y-%m}) | Latest: {latest_dt.date()} | 34 assets", flush=True)

    print("[3/6] Running blind 20-year distributional validation (v6.1 FULL Skewed-t vs v5 Gaussian vs Static)...", flush=True)
    v5_net = mrn.EconMoENetV5(use_env_state=True, use_v4_states=True, use_v5_states=True)
    v61_net = EconMoENetV61(use_regime_mixture=True, use_log_space=True, use_state_vol=True, use_skew_tails=True, use_macro_cubature=True)
    is_bps = v61_net.is_bps
    eq_prior = np.broadcast_to(v5_net.alpha_eq[None, :], (n, len(v5_net.assets)))
    base_vol_mat = np.broadcast_to(v61_net.base_vol[None, :], (n, len(v5_net.assets)))

    X_stage1 = mrn.forecast_taylor_curve_macro(S_all, X_trail)
    X_neutral = np.broadcast_to(v5_net.mu_0[None, :], (n, 7))

    mix_check = v61_net.build_mixture(X_neutral[:5], env=S_all[:5], har_vol=HAR_all[:5], macro_uncertainty_scale=1.0)
    var_ratio = float(np.mean((mix_check["std_native"] ** 2) / mix_check["v_target_native"]))

    ev_static = evaluate_gaussian_baseline(eq_prior, base_vol_mat, Y_real, is_bps)
    bench_rows: list[dict[str, Any]] = [
        {"suite": "Static Baseline", "model": "Static Gaussian Prior (alpha_eq, base_vol)", **ev_static["summary"]}
    ]
    suites_summary: dict[str, Any] = {}
    suite_ev_store: dict[str, dict[str, Any]] = {}

    for suite_lbl, key, X_in, u_scale in [
        ("Causal Env-Only", "causal_env_only", X_neutral, 1.00),
        ("Causal Stage-1", "causal_stage1", X_stage1, 0.85),
        ("Oracle 1Y Macro", "oracle_1y_macro", X_real, 0.00),
    ]:
        out_v5 = v5_net.forward(X_in, env=S_all)
        ev_v5 = evaluate_gaussian_baseline(out_v5["pred_returns"], out_v5["implied_vol_1y"], Y_real, is_bps)
        mix_v61 = v61_net.build_mixture(X_in, env=S_all, har_vol=HAR_all, macro_uncertainty_scale=u_scale)
        ev_v61 = evaluate_v61_mixture(mix_v61, Y_real)
        suites_summary[key] = {"v5_gaussian": ev_v5["summary"], "v61_full_skewt": ev_v61["summary"]}
        suite_ev_store[key] = {"v5": ev_v5, "v61": ev_v61}
        bench_rows.append({"suite": suite_lbl, "model": "EconMoE-Net v5 Gaussian", **ev_v5["summary"]})
        bench_rows.append({"suite": suite_lbl, "model": "EconMoE-Net v6.1 FULL Skewed-t", **ev_v61["summary"]})

    # Independent non-overlapping 19-year annual slice
    ann_idx = np.arange(0, n, 12)
    for suite_lbl, X_in, u_scale in [
        ("Annual 19Y Env-Only", X_neutral, 1.00),
        ("Annual 19Y Stage-1", X_stage1, 0.85),
        ("Annual 19Y Oracle", X_real, 0.00),
    ]:
        out5a = v5_net.forward(X_in[ann_idx], env=S_all[ann_idx])
        e5a = evaluate_gaussian_baseline(out5a["pred_returns"], out5a["implied_vol_1y"], Y_real[ann_idx], is_bps)
        e6a = evaluate_v61_mixture(
            v61_net.build_mixture(X_in[ann_idx], env=S_all[ann_idx], har_vol=HAR_all[ann_idx], macro_uncertainty_scale=u_scale),
            Y_real[ann_idx],
        )
        bench_rows.append({"suite": suite_lbl, "model": "EconMoE-Net v5 Gaussian", **e5a["summary"]})
        bench_rows.append({"suite": suite_lbl, "model": "EconMoE-Net v6.1 FULL Skewed-t", **e6a["summary"]})

    # Complete 34-asset comparison across all 3 suites
    df5_e = suite_ev_store["causal_env_only"]["v5"]["per_asset_df"].set_index("Column")
    df6_e = suite_ev_store["causal_env_only"]["v61"]["per_asset_df"].set_index("Column")
    df5_c = suite_ev_store["causal_stage1"]["v5"]["per_asset_df"].set_index("Column")
    df6_c = suite_ev_store["causal_stage1"]["v61"]["per_asset_df"].set_index("Column")
    df5_o = suite_ev_store["oracle_1y_macro"]["v5"]["per_asset_df"].set_index("Column")
    df6_o = suite_ev_store["oracle_1y_macro"]["v61"]["per_asset_df"].set_index("Column")

    per_asset_comp: list[dict[str, Any]] = []
    for a in v5_net.assets:
        col = a.name
        per_asset_comp.append({
            "Asset": a.short_name,
            "Column": col,
            "Class": a.asset_class,
            "Unit": a.unit,
            "EnvOnly_NLL_v5": round(float(df5_e.loc[col, "NLL"]), 4),
            "EnvOnly_NLL_v61": round(float(df6_e.loc[col, "NLL"]), 4),
            "EnvOnly_dNLL": round(float(df6_e.loc[col, "NLL"] - df5_e.loc[col, "NLL"]), 4),
            "EnvOnly_CRPS_v61": round(float(df6_e.loc[col, "CRPS"]), 3),
            "EnvOnly_Cov90_v61": round(float(df6_e.loc[col, "Cov_90_Pct"]), 1),
            "EnvOnly_PIT_KS_v61": round(float(df6_e.loc[col, "PIT_KS"]), 4),
            "Stage1_NLL_v61": round(float(df6_c.loc[col, "NLL"]), 4),
            "Stage1_dNLL": round(float(df6_c.loc[col, "NLL"] - df5_c.loc[col, "NLL"]), 4),
            "Stage1_dCRPS": round(float(df6_c.loc[col, "CRPS"] - df5_c.loc[col, "CRPS"]), 3),
            "Stage1_Cov90_v61": round(float(df6_c.loc[col, "Cov_90_Pct"]), 1),
            "Oracle_NLL_v61": round(float(df6_o.loc[col, "NLL"]), 4),
            "Oracle_dNLL": round(float(df6_o.loc[col, "NLL"] - df5_o.loc[col, "NLL"]), 4),
            "Oracle_dCRPS": round(float(df6_o.loc[col, "CRPS"] - df5_o.loc[col, "CRPS"]), 3),
            "Oracle_Cov90_v61": round(float(df6_o.loc[col, "Cov_90_Pct"]), 1),
            "Oracle_PIT_KS_v61": round(float(df6_o.loc[col, "PIT_KS"]), 4),
        })

    print("[4/6] Computing live 2027, Causal Stage-1, Env-Only & 10 canonical scenario distributions (34 assets + 41-pt PDFs)...", flush=True)
    taylor_vec = mrn.forecast_taylor_curve_macro(latest_env, latest_macro)
    taylor_macro = {k: round(float(taylor_vec[i]), 3) for i, k in enumerate(mrn.MACRO_INPUT_NAMES)}
    neutral_macro = {k: float(v5_net.mu_0[i]) for i, k in enumerate(mrn.MACRO_INPUT_NAMES)}

    scenario_defs: list[tuple[str, str, dict[str, float], float]] = [
        ("consensus_2027", "Consensus 2027 (u=0.70)", mrn.MARKET_CONSENSUS_2027, 0.70),
        ("stage1_auto", "Stage-1 FinAccel Auto (u=0.85)", taylor_macro, 0.85),
        ("env_only", "Causal Env-Only (u=1.00)", neutral_macro, 1.00),
        ("goldilocks", "Goldilocks Disinflation", mrn.SCENARIO_PRESETS_V2["goldilocks"], 0.35),
        ("growth_normalization", "Growth Normalization", mrn.SCENARIO_PRESETS_V2["growth_normalization"], 0.35),
        ("reflation", "Reflation Boom", mrn.SCENARIO_PRESETS_V2["reflation"], 0.35),
        ("hawkish", "Hawkish Tightening", mrn.SCENARIO_PRESETS_V2["hawkish"], 0.35),
        ("stagflation", "Stagflation Shock", mrn.SCENARIO_PRESETS_V2["stagflation"], 0.35),
        ("recession", "Deflationary Recession", mrn.SCENARIO_PRESETS_V2["recession"], 0.35),
        ("qe_rescue", "QE Policy Rescue", mrn.SCENARIO_PRESETS_V2["qe_rescue"], 0.35),
        ("ai_capex_boom", "AI CapEx Boom", mrn.SCENARIO_PRESETS_V2["ai_capex_boom"], 0.45),
        ("tariff_stagflation", "Tariff Stagflation", mrn.SCENARIO_PRESETS_V2["tariff_stagflation"], 0.45),
        ("soft_landing_cuts", "Soft Landing Cuts", mrn.SCENARIO_PRESETS_V2["soft_landing_cuts"], 0.45),
    ]

    scenario_summaries_by_key: dict[str, dict[str, Any]] = {}
    scenario_summaries_by_label: dict[str, dict[str, Any]] = {}
    for sc_key, sc_label, sc_inputs, u_val in scenario_defs:
        mix_s = v61_net.build_mixture(sc_inputs, env=latest_env, har_vol=latest_har, macro_uncertainty_scale=u_val)
        summ = EconMoENetV61.summarize_single(mix_s, n_density_pts=41)
        summ["key"] = sc_key
        summ["label"] = sc_label
        summ["macro_uncertainty_scale"] = u_val
        summ["inputs"] = {k: round(float(sc_inputs[k]), 3) for k in mrn.MACRO_INPUT_NAMES}
        scenario_summaries_by_key[sc_key] = summ
        scenario_summaries_by_label[sc_label] = summ

    cons_sum = scenario_summaries_by_key["consensus_2027"]
    s1_sum = scenario_summaries_by_key["stage1_auto"]
    env_sum = scenario_summaries_by_key["env_only"]

    print(f"[5/6] Saving 6 Agent 8 CSV tabs & mobile JSON feed to {out_dir}...", flush=True)
    bench_summary = {
        "static_gaussian_prior": ev_static["summary"],
        "suites": suites_summary,
    }
    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_live = out_dir / "Live_Return_Distributions.csv"
    p_scen = out_dir / "Scenario_Distribution_Matrix.csv"
    p_fan = out_dir / "Historical_Fan_Backtest.csv"
    p_bmk = out_dir / "Distributional_Benchmarks.csv"
    p_json = out_dir / "return_distribution.json"

    exec_rows = build_executive_summary_tab(args.dest_id, args.agent2_id, latest_dt, n, var_ratio, cons_sum, bench_summary)
    live_df = build_live_distributions_tab(cons_sum, s1_sum, env_sum)
    scen_rows = build_scenario_matrix_tab(scenario_summaries_by_label)
    fan_df = build_historical_fan_tab(dates, end_dates, suite_ev_store["causal_stage1"]["v61"], Y_real, v61_net.asset_idx)
    bmk_rows = build_benchmarks_tab(bench_rows, per_asset_comp)
    dash_rows, dash_meta = build_visual_dashboard_sheet(cons_sum, bench_rows, fan_df)

    mrn.save_rows_csv(exec_rows, p_exec)
    mrn.save_rows_csv(dash_rows, p_dash)
    mrn.save_clean_csv(live_df, p_live, decimals=3)
    mrn.save_rows_csv(scen_rows, p_scen)
    mrn.save_clean_csv(fan_df, p_fan, decimals=3)
    mrn.save_rows_csv(bmk_rows, p_bmk)

    # Compact mobile JSON payload for Android Agent 8 tab
    def _clean_arr(vals: Any, dec: int = 2) -> list[float | None]:
        out_l: list[float | None] = []
        for v in vals:
            try:
                fv = float(v)
                out_l.append(round(fv, dec) if math.isfinite(fv) else None)
            except (TypeError, ValueError):
                out_l.append(None)
        return out_l

    fan_dates = [str(d)[:7] for d in fan_df["End_Date"].tolist()]
    fan_series: dict[str, Any] = {}
    for short_key, col_name in FAN_BELLWETHER_ASSETS:
        j = v61_net.asset_idx[col_name]
        a_spec = v5_net.assets[j]
        fan_series[short_key] = {
            "asset": col_name,
            "short_name": a_spec.short_name,
            "unit": a_spec.unit,
            "cov_90_pct": round(float(df6_c.loc[col_name, "Cov_90_Pct"]), 1),
            "p5": _clean_arr(fan_df[f"{short_key}_P5"].to_numpy(), 1),
            "p25": _clean_arr(fan_df[f"{short_key}_P25"].to_numpy(), 1),
            "p50": _clean_arr(fan_df[f"{short_key}_P50"].to_numpy(), 1),
            "p75": _clean_arr(fan_df[f"{short_key}_P75"].to_numpy(), 1),
            "p95": _clean_arr(fan_df[f"{short_key}_P95"].to_numpy(), 1),
            "actual": _clean_arr(fan_df[f"{short_key}_Actual"].to_numpy(), 1),
        }

    # Include full 41-point density curves for the 3 primary live modes + key stress scenarios (keeps JSON crisp ~250KB)
    json_payload = {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_date": str(latest_dt.date()),
        "model_info": {
            "agent": "Agent 8 — Return Distribution Network",
            "architecture": "EconMoE-Net v6.1 (7-Regime Variance-Conserving Skewed-t Mixture + 4-Factor Cubature)",
            "historically_trained_parameters": 0,
            "n_assets": len(v5_net.assets),
            "n_regimes": len(v5_net.regime_names),
            "n_cubature_components": 63,
            "variance_conservation_ratio": round(var_ratio, 4),
            "sheet_id": args.dest_id,
        },
        "consensus_label": mrn.MARKET_CONSENSUS_LABEL,
        "scenario_order": [sc_key for sc_key, _, _, _ in scenario_defs],
        "scenarios": scenario_summaries_by_key,
        "benchmarks": bench_rows,
        "per_asset_calibration": per_asset_comp,
        "historical_fan_dates": fan_dates,
        "historical_fans": fan_series,
    }
    p_json.write_text(json.dumps(json_payload, separators=(",", ":")), encoding="utf-8")

    if args.sync_android_fallback:
        fb_path = BASE_DIR / "android-app" / "app" / "src" / "main" / "assets" / "return_distribution_fallback.json"
        fb_path.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(p_json, fb_path)
        print(f"  Synced bundled Android fallback asset -> {fb_path} ({fb_path.stat().st_size / 1024:.1f} KB)", flush=True)

    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, False),
        ("Live_Return_Distributions", p_live, True, False),
        ("Scenario_Distribution_Matrix", p_scen, True, True),
        ("Historical_Fan_Backtest", p_fan, True, False),
        ("Distributional_Benchmarks", p_bmk, False, True),
    ]

    tab_rows_map: dict[str, list[list[str]]] = {}
    print("\n=== AGENT 8 (ECONMOE-NET V6.1 RETURN DISTRIBUTION NETWORK, 0 TRAINED PARAMS) SUMMARY ===")
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        print(f"  - {tname:30s}: {len(r_all):4d} rows x {max((len(r) for r in r_all), default=0):2d} cols")
    print(f"  - Mobile JSON feed              : {p_json.stat().st_size / 1024:.1f} KB")
    s_env6 = suites_summary["causal_env_only"]["v61_full_skewt"]
    s_s16 = suites_summary["causal_stage1"]["v61_full_skewt"]
    s_orc6 = suites_summary["oracle_1y_macro"]["v61_full_skewt"]
    print(f"  - Blind 20Y Env-Only (u=1.00)   : NLL={s_env6['nll_all34']:.3f} | CRPS={s_env6['crps_trad31_pct']:.2f}% | Cov90={s_env6['cov_90_pct']:.1f}% | KS={s_env6['avg_pit_ks']:.3f}")
    print(f"  - Blind 20Y Stage-1  (u=0.85)   : NLL={s_s16['nll_all34']:.3f} | CRPS={s_s16['crps_trad31_pct']:.2f}% ({s_s16['crps_yields3_bps']:.1f}bp) | Cov90={s_s16['cov_90_pct']:.1f}%")
    print(f"  - Blind 20Y Oracle   (u=0.00)   : NLL={s_orc6['nll_all34']:.3f} | CRPS={s_orc6['crps_trad31_pct']:.2f}% | Cov90={s_orc6['cov_90_pct']:.1f}% | PIT SD={s_orc6['avg_pit_std']:.3f}")

    if not args.skip_upload:
        color_scales = build_color_scale_specs(tab_rows_map)
        chart_specs = build_chart_specs(dash_meta)
        publish_agent8_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
        print(f"Successfully published Agent 8 (6 tabs + heatmaps + 6 charts) to Google Sheet: {args.dest_id}", flush=True)
    else:
        print("[6/6] --skip-upload specified; local CSVs & JSON written without Google Sheets upload.", flush=True)


if __name__ == "__main__":
    main()
