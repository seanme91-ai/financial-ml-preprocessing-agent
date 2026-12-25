"""
Agent 9: World AI Trends, Value-Chain Markets & Frontier Intelligence Pipeline
==============================================================================
Standalone, zero-API-key, strictly causal daily intelligence agent tracking global
AI development, investment cycles, valuation/CapEx risk, frontier research velocity,
open-weight geopolitics, structural bottlenecks, and live AI news signals.

Live Public Data Sources (100% Free, Zero API Keys):
  1. Yahoo Finance (`yfinance`): 36 global AI value-chain equities/ETFs across 6 layers
     (Compute & Silicon, Hyperscalers & Cloud, AI Power & Data Centers, AI Software &
     Enterprise, Physical AI & Robotics, China AI & Tech) + 4 broad benchmarks
     (^GSPC, ^IXIC, QQQ, RSP) + live fundamentals (Fwd P/E, Market Cap, Rev Growth, Margins).
  2. Agent 2 Macro Baseline (`data/processed/`): US Nonres CapEx (PNFI), US_CapEx_Pct_GDP,
     US Real GDP, US 10Y TIPS Real Yield, Nasdaq/SP500 ratio.
  3. FRED Official Macro Series (graceful fetch + cache): Info Processing Equip CapEx
     (Y033RC1Q027SBEA), Software Investment (B985RC1Q027SBEA), R&D Investment
     (Y006RC1Q027SBEA), Nonfarm Labor Productivity (OPHNFB), Semiconductor Industrial
     Production (IPG3344S), Electric Power Generation (IPG2211A2N).
  4. arXiv Live API (`export.arxiv.org`): cs.AI, cs.CL, cs.LG, cs.CV, cs.RO submission
     velocity (7d vs 30d) + 7-theme frontier research taxonomy + latest papers.
  5. Hugging Face Public API (`huggingface.co/api/models`): Trending open-weight models,
     downloads/likes velocity, and US vs China vs Europe open-weight lab share.
  6. GitHub Public Search API (`api.github.com`): Active 30d & fast-rising 90d AI/Agent repos.
  7. Live Global AI News & Builder Radar: OpenAI, Google AI, NVIDIA, TechCrunch AI,
     MIT Tech Review AI, The Verge AI, Ars Technica, and Hacker News Algolia.

Outputs:
  - 6 formatted CSV tabs + conditional heatmaps + 6 native embedded charts published to:
    `AI_TRENDS_SHEET_ID` ("9. World AI Trends & Intelligence")
  - Compact `data/ai_trends/ai_trends.json` feed published to GitHub `data` branch for
    the SeanAnalytics Android app (Tab 5: AI Trends).

Usage:
  py ai_trends_agent.py --skip-upload --sync-android-fallback
  py ai_trends_agent.py --skip-fetch --skip-upload
  py ai_trends_agent.py --backend webapp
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
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any

import numpy as np
import pandas as pd
import yfinance as yf

import macro_regime_network as mrn

BASE_DIR = Path(__file__).resolve().parent
mrn.load_dotenv(BASE_DIR / ".env")

DEFAULT_DEST_ID = (
    os.environ.get("AI_TRENDS_SHEET_ID")
    or "14mcHfsAA28Z3TNsHeiwLBwJyY4b096-sKnVQ5URRLSU"
).strip()
USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 SeanAnalytics-Agent9/1.0"
CHATGPT_LAUNCH_DATE = "2022-11-30"

SUBHEADER_TOKENS = {
    "Metric",
    "Pillar",
    "Component",
    "Layer",
    "Ticker",
    "Tab_Name",
    "Theme",
    "Category",
    "Region",
    "Model_ID",
    "Repository",
    "Bottleneck",
    "Indicator",
    "Date",
    "Published",
    "Takeaway_#",
}


# =============================================================================
# 1. GLOBAL AI VALUE-CHAIN UNIVERSE & STRUCTURAL TAXONOMY
# =============================================================================


@dataclass(frozen=True)
class AiTickerSpec:
    ticker: str
    name: str
    layer_key: str
    is_etf: bool = False


AI_LAYERS: list[tuple[str, str, str]] = [
    ("compute", "Compute & Silicon", "Compute"),
    ("hyperscalers", "Hyperscalers & Cloud", "Hyperscalers"),
    ("power_grid", "AI Power & Data Centers", "Power & Grid"),
    ("software", "AI Software & Enterprise", "Software"),
    ("robotics", "Physical AI & Robotics", "Robotics"),
    ("china_ai", "China AI & Tech", "China AI"),
]

LAYER_LABEL_MAP = {k: lbl for k, lbl, _ in AI_LAYERS}
LAYER_SHORT_MAP = {k: short for k, _, short in AI_LAYERS}

AI_TICKERS: list[AiTickerSpec] = [
    # Layer 1: Compute & Silicon (Chips, Foundry, HBM, Lithography, IP)
    AiTickerSpec("NVDA", "NVIDIA", "compute"),
    AiTickerSpec("TSM", "TSMC", "compute"),
    AiTickerSpec("AVGO", "Broadcom", "compute"),
    AiTickerSpec("AMD", "AMD", "compute"),
    AiTickerSpec("ASML", "ASML", "compute"),
    AiTickerSpec("MU", "Micron Tech", "compute"),
    AiTickerSpec("ARM", "Arm Holdings", "compute"),
    AiTickerSpec("SMH", "VanEck Semi ETF", "compute", is_etf=True),
    # Layer 2: Hyperscalers & Cloud CapEx
    AiTickerSpec("MSFT", "Microsoft", "hyperscalers"),
    AiTickerSpec("GOOGL", "Alphabet", "hyperscalers"),
    AiTickerSpec("AMZN", "Amazon", "hyperscalers"),
    AiTickerSpec("META", "Meta Platforms", "hyperscalers"),
    AiTickerSpec("ORCL", "Oracle", "hyperscalers"),
    # Layer 3: AI Power, Grid, Cooling & Data Center Infrastructure
    AiTickerSpec("CEG", "Constellation Energy", "power_grid"),
    AiTickerSpec("VST", "Vistra Corp", "power_grid"),
    AiTickerSpec("GEV", "GE Vernova", "power_grid"),
    AiTickerSpec("VRT", "Vertiv Holdings", "power_grid"),
    AiTickerSpec("ETN", "Eaton Corp", "power_grid"),
    AiTickerSpec("EQIX", "Equinix", "power_grid"),
    # Layer 4: AI Software, Data Stack & Enterprise Monetization
    AiTickerSpec("PLTR", "Palantir", "software"),
    AiTickerSpec("NOW", "ServiceNow", "software"),
    AiTickerSpec("CRM", "Salesforce", "software"),
    AiTickerSpec("SNOW", "Snowflake", "software"),
    AiTickerSpec("DDOG", "Datadog", "software"),
    AiTickerSpec("CRWD", "CrowdStrike", "software"),
    AiTickerSpec("IGV", "iShares Software ETF", "software", is_etf=True),
    # Layer 5: Physical AI, Robotics & Autonomy
    AiTickerSpec("TSLA", "Tesla", "robotics"),
    AiTickerSpec("ISRG", "Intuitive Surgical", "robotics"),
    AiTickerSpec("SYM", "Symbotic", "robotics"),
    AiTickerSpec("BOTZ", "Global X Robotics ETF", "robotics", is_etf=True),
    AiTickerSpec("ROBO", "ROBO Global ETF", "robotics", is_etf=True),
    # Layer 6: China AI & Sovereign Tech Ecosystem
    AiTickerSpec("BABA", "Alibaba", "china_ai"),
    AiTickerSpec("BIDU", "Baidu", "china_ai"),
    AiTickerSpec("TCEHY", "Tencent", "china_ai"),
    AiTickerSpec("KWEB", "KraneShares China Internet", "china_ai", is_etf=True),
    AiTickerSpec("CQQQ", "Invesco China Tech ETF", "china_ai", is_etf=True),
]

BENCHMARK_TICKERS: list[str] = ["^GSPC", "^IXIC", "QQQ", "RSP"]

# FRED series for US AI CapEx, Tech Manufacturing, Productivity & Power Demand
FRED_AI_SERIES: dict[str, tuple[str, str, str, int]] = {
    # Layer 1: US Nonresidential Equipment Investment (Y033RC1Q027SBEA) + Software + R&D + Productivity + Semi + Power
    "info_equip_capex": ("Y033RC1Q027SBEA", "US Nonres Equipment Inv", "B USD", 4),
    "software_capex": ("B985RC1Q027SBEA", "US Software Investment", "B USD", 4),
    "rd_capex": ("Y006RC1Q027SBEA", "US R&D Investment", "B USD", 4),
    "labor_prod": ("OPHNFB", "US Nonfarm Labor Productivity", "Index", 4),
    "semi_ip": ("IPG3344S", "US Semiconductor Ind. Prod.", "Index", 12),
    "elec_power": ("IPG2211A2N", "US Electric Power Generation", "Index", 12),
}

# Frontier research themes for arXiv paper classification
ARXIV_THEMES: list[tuple[str, str, tuple[str, ...]]] = [
    (
        "agents",
        "Agentic AI & Tool Use",
        ("agent", "multi-agent", "tool use", "tool-use", "workflow", "computer use", "mcp", "autonomous", "planning"),
    ),
    (
        "reasoning",
        "Reasoning, RL & Test-Time",
        ("reasoning", "reinforcement learning", "chain-of-thought", "cot", "grpo", "verifier", "test-time", "math", "theorem", "rlhf"),
    ),
    (
        "multimodal",
        "Multimodal & World Models",
        ("multimodal", "vision-language", "vlm", "video", "world model", "diffusion", "3d", "audio", "speech", "image generation"),
    ),
    (
        "efficiency",
        "Efficiency, MoE & Edge",
        ("quantization", "moe", "mixture of experts", "sparse", "distill", "pruning", "kv cache", "edge", "speculative", "low-rank", "lora", "accelerating", "inference"),
    ),
    (
        "robotics",
        "Robotics & Embodied AI",
        ("robot", "embodied", "manipulation", "humanoid", "navigation", "vla", "sim-to-real", "dexterous", "locomotion", "control"),
    ),
    (
        "coding_data",
        "Code, Post-Training & Data",
        ("code", "coding", "swe", "program synthesis", "synthetic data", "pretraining", "post-training", "fine-tuning", "curriculum"),
    ),
    (
        "safety_eval",
        "Safety, Alignment & Evals",
        ("safety", "alignment", "hallucination", "interpretability", "mechanistic", "red-team", "benchmark", "evaluation", "watermark", "privacy", "governance"),
    ),
]

# Known AI lab regional attribution for Open-Weight Ecosystem Geopolitics
ORG_REGION_MAP: dict[str, str] = {
    # United States
    "meta-llama": "US", "meta-models": "US", "facebook": "US", "google": "US", "openai": "US", "anthropic": "US",
    "nvidia": "US", "microsoft": "US", "apple": "US", "ibm-granite": "US", "allenai": "US",
    "stanford": "US", "berkeley": "US", "databricks": "US", "snowflake": "US", "salesforce": "US",
    "stabilityai": "US", "togethercomputer": "US", "lmsys": "US", "huggingface": "US", "huggingfacetb": "US",
    "xai-org": "US", "liquidai": "US", "nousresearch": "US", "primeintellect": "US",
    "modularai": "US", "perplexity-ai": "US", "cohere": "US", "coherelabs": "US",
    "ideogram-ai": "US", "midjourney": "US", "runwayml": "US", "suno": "US", "elevenlabs": "US",
    # China
    "deepseek-ai": "China", "qwen": "China", "alibaba-nlp": "China", "thudm": "China", "zai-org": "China",
    "zhipuai": "China", "moonshotai": "China", "minimaxai": "China", "baichuan-inc": "China",
    "01-ai": "China", "internlm": "China", "openbmb": "China", "bytedance": "China", "bytedance-seed": "China",
    "tencent": "China", "hunyuan": "China", "stepfun-ai": "China", "sensetime": "China",
    "baidu": "China", "paddlepaddle": "China", "inclusionai": "China", "meituan": "China",
    "xiaomi": "China", "huawei": "China", "modelscope": "China", "shanghai-ai-laboratory": "China",
    "bailing": "China", "skywork": "China", "infly": "China", "wan-ai": "China", "kling": "China",
    # Europe
    "mistralai": "Europe", "black-forest-labs": "Europe", "kyutai": "Europe", "aleph-alpha": "Europe",
    "deepmind": "Europe", "eleutherai": "Europe", "laion": "Europe", "bigscience": "Europe",
    "helsinki-nlp": "Europe", "silo-ai": "Europe", "lightonai": "Europe", "pleias": "Europe",
    # Asia-Pacific / Middle East / Other
    "tiiuae": "Other", "inceptionai": "Other", "naver": "Other", "lgai-exaone": "Other",
    "sakanaai": "Other", "rinna": "Other", "ai21labs": "Other", "sarvamai": "Other", "aisingapore": "Other",
}

NEWS_FEEDS: list[tuple[str, str, bool]] = [
    # (source_name, url, always_ai_relevant)
    ("OpenAI", "https://openai.com/news/rss.xml", True),
    ("Google AI", "https://blog.google/technology/ai/rss/", True),
    ("NVIDIA", "https://blogs.nvidia.com/feed/", False),
    ("TechCrunch AI", "https://techcrunch.com/category/artificial-intelligence/feed/", True),
    ("MIT Tech Review", "https://www.technologyreview.com/topic/artificial-intelligence/feed", True),
    ("The Verge AI", "https://www.theverge.com/rss/ai-artificial-intelligence/index.xml", True),
    ("Ars Technica", "https://feeds.arstechnica.com/arstechnica/technology-lab", False),
]

AI_RELEVANCE_KEYWORDS = (
    "ai", "artificial intelligence", "llm", "gpt", "claude", "gemini", "deepseek", "qwen",
    "llama", "mistral", "openai", "anthropic", "nvidia", "blackwell", "rubin", "gpu", "tpu",
    "chip", "semiconductor", "data center", "datacenter", "agent", "agentic", "robot",
    "humanoid", "autonomous", "neural", "model", "inference", "training", "compute",
    "hyperscaler", "capex", "nuclear", "power grid", "open-weight", "open source ai",
)

NEWS_THEME_RULES: list[tuple[str, tuple[str, ...]]] = [
    ("Chips & Compute", ("nvidia", "gpu", "tpu", "chip", "semiconductor", "tsmc", "asml", "hbm", "blackwell", "rubin", "broadcom", "amd", "arm", "foundry", "silicon", "wafer", "inference chip")),
    ("Power & Infra", ("data center", "datacenter", "power", "nuclear", "electricity", "grid", "energy", "cooling", "megawatt", "gigawatt", "capex", "cluster", "supercomputer", "infrastructure")),
    ("Policy & Geopolitics", ("regulation", "antitrust", "export", "tariff", "china", "eu ai act", "pentagon", "government", "senate", "congress", "copyright", "lawsuit", "sovereign", "ban", "sanction", "national security", "policy")),
    ("Robotics & Physical AI", ("robot", "humanoid", "autonomous", "self-driving", "waymo", "tesla", "drone", "physical ai", "embodied", "surgery", "warehouse", "factory")),
    ("Open Source & Dev", ("open source", "open-source", "open weight", "open-weight", "github", "hugging face", "deepseek", "qwen", "llama", "mistral", "developer", "sdk", "api", "coding", "mcp", "cli")),
    ("Enterprise & Market", ("funding", "valuation", "billion", "revenue", "ipo", "acquisition", "enterprise", "roi", "bubble", "stock", "earnings", "invest", "spend", "budget", "productivity", "jobs", "layoff")),
    ("Frontier Models", ("model", "gpt", "gemini", "claude", "reasoning", "agent", "multimodal", "video", "voice", "benchmark", "breakthrough", "release", "launch", "preview", "weights", "world model")),
]

BULLISH_WORDS = (
    "launch", "release", "breakthrough", "record", "surge", "beats", "growth", "soar",
    "faster", "cheaper", "open-source", "open source", "partnership", "expand", "invest",
    "milestone", "next-gen", "new model", "announces", "unveils", "outperforms", "raises",
    "boosts", "accelerates", "upgrade", "deployment", "adoption",
)

RISK_WORDS = (
    "bubble", "risk", "ban", "restrict", "export control", "lawsuit", "sued", "shortage",
    "bottleneck", "delay", "warning", "overbuilt", "crash", "selloff", "slump", "layoff",
    "antitrust", "probe", "investigation", "security flaw", "vulnerability", "hallucinat",
    "backlash", "concern", "sanction", "power crunch", "grid strain", "overvalued",
)


def _kw_match(text_low: str, kw: str) -> bool:
    if len(kw) <= 3 and kw.isalpha():
        return bool(re.search(rf"\b{re.escape(kw)}\b", text_low))
    return kw in text_low


# =============================================================================
# 2. HTTP & NUMERIC HELPERS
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


def fetch_text(url: str, timeout: int = 12, extra_headers: dict[str, str] | None = None, max_retries: int = 3) -> str:
    headers = {"User-Agent": USER_AGENT, "Accept": "*/*"}
    if extra_headers:
        headers.update(extra_headers)
    last_exc: Exception | None = None
    for attempt in range(1, max_retries + 1):
        try:
            req = urllib.request.Request(url, headers=headers)
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read().decode("utf-8", errors="replace")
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


def clean_html_text(raw: str) -> str:
    txt = html.unescape(raw or "")
    txt = re.sub(r"<[^>]+>", " ", txt)
    txt = re.sub(r"\s+", " ", txt).strip()
    return txt


# =============================================================================
# 3. LIVE DATA FETCHERS (MARKET, FUNDAMENTALS, FRED, ARXIV, HF, GITHUB, NEWS)
# =============================================================================


def fetch_market_prices(cache_dir: Path, skip_fetch: bool) -> pd.DataFrame:
    cache_path = cache_dir / "ai_market_prices.csv"
    all_tickers = [t.ticker for t in AI_TICKERS] + BENCHMARK_TICKERS

    if skip_fetch and cache_path.exists():
        df = pd.read_csv(cache_path, index_col=0, parse_dates=True)
        print(f"  [cache] Loaded market prices ({len(df)} days x {df.shape[1]} tickers)", flush=True)
        return df

    print(f"  Fetching 5Y daily adjusted closes for {len(all_tickers)} global AI & benchmark tickers...", flush=True)
    try:
        raw = yf.download(all_tickers, period="5y", progress=False, auto_adjust=True, threads=True)
        if isinstance(raw.columns, pd.MultiIndex):
            closes = raw["Close"].copy()
        else:
            closes = raw.copy()
        closes.index = pd.to_datetime(closes.index).tz_localize(None)
        closes = closes.sort_index()
        # Keep only valid columns present in our universe
        keep = [c for c in all_tickers if c in closes.columns]
        closes = closes[keep]
        # Drop trailing all-NaN rows and keep strictly settled weekday dates
        closes = closes.dropna(how="all")
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        closes.to_csv(cache_path)
        print(f"  Downloaded {len(closes)} trading days ({closes.index[0].date()} -> {closes.index[-1].date()})", flush=True)
        return closes
    except Exception as exc:
        if cache_path.exists():
            print(f"  [warn] yfinance download failed ({exc}); falling back to cache.", flush=True)
            return pd.read_csv(cache_path, index_col=0, parse_dates=True)
        raise


def fetch_ticker_fundamentals(cache_dir: Path, skip_fetch: bool) -> dict[str, dict[str, Any]]:
    cache_path = cache_dir / "ai_fundamentals.json"
    if skip_fetch and cache_path.exists():
        data = json.loads(cache_path.read_text(encoding="utf-8"))
        print(f"  [cache] Loaded fundamentals for {len(data)} tickers", flush=True)
        return data

    print(f"  Fetching live valuation & growth fundamentals for {len(AI_TICKERS)} tickers...", flush=True)
    out: dict[str, dict[str, Any]] = {}

    def _one(spec: AiTickerSpec) -> tuple[str, dict[str, Any]]:
        try:
            info = yf.Ticker(spec.ticker).info or {}
            mcap = safe_float(info.get("marketCap") or info.get("totalAssets"))
            fwd_pe = safe_float(info.get("forwardPE"))
            trl_pe = safe_float(info.get("trailingPE"))
            rev_g = safe_float(info.get("revenueGrowth"))
            op_m = safe_float(info.get("operatingMargins"))
            ev_ebitda = safe_float(info.get("enterpriseToEbitda"))
            # Guard against nonsensical outliers / negative P/E distortion
            if fwd_pe is not None and (fwd_pe <= 0 or fwd_pe > 300):
                fwd_pe = None
            if trl_pe is not None and (trl_pe <= 0 or trl_pe > 500):
                trl_pe = None
            return spec.ticker, {
                "mcap_b_usd": r2(mcap / 1e9, 1) if mcap and mcap > 0 else None,
                "fwd_pe": r2(fwd_pe, 1),
                "trailing_pe": r2(trl_pe, 1),
                "rev_growth_pct": r2(rev_g * 100.0, 1) if rev_g is not None else None,
                "op_margin_pct": r2(op_m * 100.0, 1) if op_m is not None else None,
                "ev_ebitda": r2(ev_ebitda, 1) if ev_ebitda and 0 < ev_ebitda < 250 else None,
            }
        except Exception:
            return spec.ticker, {}

    cached_fund: dict[str, dict[str, Any]] = {}
    if cache_path.exists():
        try:
            cached_fund = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            cached_fund = {}
    with ThreadPoolExecutor(max_workers=8) as ex:
        for ticker, rec in ex.map(_one, AI_TICKERS):
            if rec and any(v is not None for v in rec.values()):
                out[ticker] = rec
            elif ticker in cached_fund:
                out[ticker] = cached_fund[ticker]
            else:
                out[ticker] = rec

    valid_pe = sum(1 for v in out.values() if v.get("fwd_pe") is not None)
    print(f"  Fundamentals loaded: {valid_pe}/{len(AI_TICKERS)} tickers with Forward P/E", flush=True)
    if valid_pe > 0:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps(out, indent=2), encoding="utf-8")
    elif cached_fund:
        return cached_fund
    return out


def fetch_fred_ai_macro(cache_dir: Path, skip_fetch: bool) -> dict[str, dict[str, Any]]:
    cache_path = cache_dir / "fred_ai_macro.json"
    if skip_fetch and cache_path.exists():
        return json.loads(cache_path.read_text(encoding="utf-8"))

    results: dict[str, dict[str, Any]] = {}
    if cache_path.exists():
        try:
            results = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            results = {}

    def _fetch_one(item: tuple[str, tuple[str, str, str, int]]) -> tuple[str, dict[str, Any] | None]:
        key, (fred_id, label, unit, yoy_lag) = item
        url = f"https://fred.stlouisfed.org/graph/fredgraph.csv?id={fred_id}"
        try:
            txt = fetch_text(url, timeout=16)
            df = pd.read_csv(io.StringIO(txt))
            if df.shape[1] < 2:
                return key, None
            df.columns = ["date", "val"]
            df["val"] = pd.to_numeric(df["val"], errors="coerce")
            df = df.dropna()
            if len(df) <= yoy_lag:
                return key, None
            latest_val = float(df["val"].iloc[-1])
            prev_val = float(df["val"].iloc[-1 - yoy_lag])
            yoy = ((latest_val / prev_val) - 1.0) * 100.0 if prev_val > 0 else None
            return key, {
                "key": key,
                "fred_id": fred_id,
                "label": label,
                "value": r2(latest_val, 1),
                "unit": unit,
                "yoy_pct": r2(yoy, 1),
                "as_of": str(df["date"].iloc[-1])[:10],
                "source": f"FRED ({fred_id})",
            }
        except Exception:
            return key, None

    fetched_any = 0
    with ThreadPoolExecutor(max_workers=6) as ex:
        for key, rec in ex.map(_fetch_one, FRED_AI_SERIES.items()):
            if rec is not None:
                results[key] = rec
                fetched_any += 1

    if fetched_any > 0:
        cache_path.parent.mkdir(parents=True, exist_ok=True)
        cache_path.write_text(json.dumps(results, indent=2), encoding="utf-8")
        print(f"  FRED live AI macro: {fetched_any}/{len(FRED_AI_SERIES)} series updated", flush=True)
    else:
        print(f"  FRED unavailable locally; using Agent 2 macro baseline + {len(results)} cached FRED series", flush=True)
    return results


def load_agent2_macro_context(proc_dir: Path) -> dict[str, Any]:
    """Read strictly causal US macro baseline from Agent 2's local CSVs (if available)."""
    ctx: dict[str, Any] = {}
    pre_path = proc_dir / "Preprocessed_Data.csv"
    rat_path = proc_dir / "Cross_Asset_Ratios.csv"

    try:
        if pre_path.exists():
            pre = pd.read_csv(pre_path, parse_dates=["Date"]).set_index("Date").sort_index()
            ctx["agent2_latest_date"] = str(pre.index[-1].date())
            for col, key, label, unit in [
                ("US Nonres CapEx (PNFI, B USD)", "us_pnfi", "US Private Nonres CapEx", "B USD"),
                ("US Real GDP (GDPC1, B 2017 USD)", "us_real_gdp", "US Real GDP", "B 2017 USD"),
                ("US 10Y TIPS Real Yield (DFII10, pct)", "us_tips_10y", "US 10Y TIPS Real Yield", "%"),
            ]:
                if col in pre.columns:
                    s = pd.to_numeric(pre[col], errors="coerce").dropna()
                    if len(s) >= 260:
                        cur = float(s.iloc[-1])
                        prev = float(s.iloc[-253]) if len(s) >= 253 else float(s.iloc[0])
                        yoy = ((cur / prev) - 1.0) * 100.0 if (prev > 0 and unit != "%") else (cur - prev)
                        ctx[key] = {
                            "key": key,
                            "label": label,
                            "value": r2(cur, 2),
                            "unit": unit,
                            "yoy_pct": r2(yoy, 2),
                            "as_of": str(s.index[-1].date()),
                            "source": "Agent 2 (FRED)",
                        }
        if rat_path.exists():
            rat = pd.read_csv(rat_path, parse_dates=["Date"]).set_index("Date").sort_index()
            if "US_CapEx_Pct_GDP" in rat.columns:
                s = pd.to_numeric(rat["US_CapEx_Pct_GDP"], errors="coerce").dropna()
                if len(s) >= 253:
                    cur = float(s.iloc[-1])
                    prev = float(s.iloc[-253])
                    ctx["us_capex_pct_gdp"] = {
                        "key": "us_capex_pct_gdp",
                        "label": "US CapEx Share of GDP",
                        "value": r2(cur, 2),
                        "unit": "% GDP",
                        "yoy_pct": r2(cur - prev, 2),
                        "as_of": str(s.index[-1].date()),
                        "source": "Agent 2 (PNFI/GDP)",
                    }
    except Exception as exc:
        print(f"  [warn] Could not parse Agent 2 macro CSVs: {exc}", flush=True)
    return ctx


def _classify_arxiv_theme(title: str, summary: str, cat: str) -> str:
    text = f"{title} {summary}".lower()
    if cat == "cs.RO":
        return "robotics"
    best_key = "agents"
    best_hits = 0
    for key, _, kws in ARXIV_THEMES:
        hits = sum(1 for kw in kws if kw in text)
        if hits > best_hits:
            best_hits = hits
            best_key = key
    if best_hits == 0:
        if cat == "cs.CV":
            return "multimodal"
        if cat == "cs.CL":
            return "reasoning"
        return "efficiency"
    return best_key


def fetch_arxiv_intelligence() -> dict[str, Any]:
    """Rate-limit-safe arXiv fetcher (strictly <= 3 queries spaced 3.2s apart per arXiv ToS)."""
    ns = {"a": "http://www.w3.org/2005/Atom", "os": "http://a9.com/-/spec/opensearch/1.1/"}
    now_utc = datetime.now(timezone.utc)
    d30_str = (now_utc - timedelta(days=30)).strftime("%Y%m%d0000")
    d7_str = (now_utc - timedelta(days=7)).strftime("%Y%m%d0000")
    now_str = now_utc.strftime("%Y%m%d2359")
    ai_union = "(cat:cs.AI OR cat:cs.CL OR cat:cs.LG OR cat:cs.CV OR cat:cs.RO)"

    def _arxiv_fetch_xml(params: dict[str, Any]) -> ET.Element:
        url = "https://export.arxiv.org/api/query?" + urllib.parse.urlencode(params)
        last_err: Exception | None = None
        for attempt in range(3):
            try:
                xml_txt = fetch_text(url, timeout=20)
                return ET.fromstring(xml_txt)
            except urllib.error.HTTPError as exc:
                last_err = exc
                if exc.code in (429, 503) and attempt < 2:
                    time.sleep(4.0 * (attempt + 1))
                    continue
                raise
            except Exception as exc:
                last_err = exc
                if attempt < 2:
                    time.sleep(3.0)
                    continue
                raise
        raise RuntimeError(f"arXiv fetch failed: {last_err}")

    def _total(root: ET.Element) -> int:
        el = root.find("os:totalResults", ns)
        return int(el.text) if el is not None and el.text and el.text.isdigit() else 0

    # Query 1 (highest value): 160 newest papers across AI/NLP/ML/CV/Robotics + total union count
    papers: list[dict[str, Any]] = []
    theme_counts: Counter[str] = Counter()
    sample_cat_counts: Counter[str] = Counter()
    total_ai_all = 0
    try:
        root_recent = _arxiv_fetch_xml({
            "search_query": ai_union,
            "sortBy": "submittedDate",
            "sortOrder": "descending",
            "max_results": 160,
        })
        total_ai_all = _total(root_recent)
        for entry in root_recent.findall("a:entry", ns):
            title = clean_html_text(entry.findtext("a:title", default="", namespaces=ns))
            summary = clean_html_text(entry.findtext("a:summary", default="", namespaces=ns))
            pub = (entry.findtext("a:published", default="", namespaces=ns) or "")[:10]
            link = (entry.findtext("a:id", default="", namespaces=ns) or "").strip()
            prim_cat_el = entry.find("{http://arxiv.org/schemas/atom}primary_category")
            cat = prim_cat_el.attrib.get("term", "cs.AI") if prim_cat_el is not None else "cs.AI"
            sample_cat_counts[cat] += 1
            theme_key = _classify_arxiv_theme(title, summary, cat)
            theme_counts[theme_key] += 1
            if len(papers) < 16:
                theme_lbl = dict((k, lbl) for k, lbl, _ in ARXIV_THEMES).get(theme_key, theme_key)
                papers.append({
                    "title": title[:160],
                    "date": pub,
                    "category": cat,
                    "theme_key": theme_key,
                    "theme": theme_lbl,
                    "url": link,
                })
    except Exception as exc:
        print(f"  [warn] arXiv recent papers fetch failed: {exc}", flush=True)

    # Query 2: 30-day submission count
    recent_30d_all = 0
    time.sleep(3.2)
    try:
        root_30 = _arxiv_fetch_xml({
            "search_query": f"{ai_union} AND submittedDate:[{d30_str} TO {now_str}]",
            "max_results": 1,
        })
        recent_30d_all = _total(root_30)
    except Exception as exc:
        print(f"  [warn] arXiv 30d count failed: {exc}", flush=True)

    # Query 3: 7-day submission count
    recent_7d_all = 0
    time.sleep(3.2)
    try:
        root_7 = _arxiv_fetch_xml({
            "search_query": f"{ai_union} AND submittedDate:[{d7_str} TO {now_str}]",
            "max_results": 1,
        })
        recent_7d_all = _total(root_7)
    except Exception as exc:
        print(f"  [warn] arXiv 7d count failed: {exc}", flush=True)

    sampled_n = max(1, sum(theme_counts.values()))
    cat_specs = [
        ("cs.AI", "Artificial Intelligence"),
        ("cs.CL", "NLP & LLMs"),
        ("cs.LG", "Machine Learning"),
        ("cs.CV", "Computer Vision & Multimodal"),
        ("cs.RO", "Robotics & Embodied AI"),
    ]
    cat_stats: list[dict[str, Any]] = []
    for cat, label in cat_specs:
        frac = sample_cat_counts.get(cat, 0) / sampled_n
        cat_stats.append({
            "category": cat,
            "label": label,
            "total_papers": int(round(total_ai_all * frac)) if total_ai_all > 0 else sample_cat_counts.get(cat, 0),
            "recent_30d": int(round(recent_30d_all * frac)) if recent_30d_all > 0 else sample_cat_counts.get(cat, 0),
        })

    themes_out = []
    for key, label, _ in ARXIV_THEMES:
        cnt = int(theme_counts.get(key, 0))
        share = (cnt / sampled_n * 100.0) if sum(theme_counts.values()) > 0 else 0.0
        themes_out.append({"key": key, "label": label, "count": cnt, "share_pct": round(share, 1)})
    themes_out.sort(key=lambda x: x["count"], reverse=True)

    vel_ratio = ((recent_7d_all / 7.0) / (recent_30d_all / 30.0)) if recent_30d_all > 0 else 1.0
    return {
        "arxiv_total_cs_ai": total_ai_all,
        "arxiv_30d_papers": recent_30d_all,
        "arxiv_7d_papers": recent_7d_all,
        "arxiv_daily_rate_30d": round(recent_30d_all / 30.0, 1),
        "arxiv_velocity_ratio": round(vel_ratio, 2),
        "arxiv_sampled_count": sum(theme_counts.values()),
        "arxiv_categories": cat_stats,
        "arxiv_themes": themes_out,
        "arxiv_papers": papers,
    }


def _infer_model_region(org: str, model_id: str) -> str:
    """Attribute open-weight models to origin region (resolves community GGUF/quant re-uploads to base model family)."""
    low_org = org.lower().strip()
    low_id = model_id.lower().strip()
    # Direct official lab match first
    if low_org in ORG_REGION_MAP:
        return ORG_REGION_MAP[low_org]
    # Detect base model family when community quantizers (unsloth, bartowski, AtomicChat, mlx-community, etc.) re-upload
    if any(k in low_id for k in ("deepseek", "qwen", "glm-", "chatglm", "yi-", "baichuan", "internlm", "hunyuan", "minimax", "kimi", "step-", "ernie", "seed-", "wan2", "wan-", "kling", "bailing")):
        return "China"
    if any(k in low_id for k in ("mistral", "mixtral", "nemochonk", "devstral", "magistral", "pixtral", "flux", "kyutai", "eurollm")):
        return "Europe"
    if any(k in low_id for k in ("llama", "gemma", "nemotron", "phi-", "granite", "olmo", "gpt-oss", "muse-", "flito", "grok", "claude", "gemini", "command-r", "dolly", "dbrx", "arctic")):
        return "US"
    for prefix, reg in ORG_REGION_MAP.items():
        if prefix in low_org:
            return reg
    if any(k in low_org for k in ("chinese", "china", "beijing", "shanghai", "zju", "tsinghua", "pku", "fudan", "ustc")):
        return "China"
    if any(k in low_org for k in ("ethz", "inria", "oxford", "cambridge", "paris", "berlin", "munich", "ista-")):
        return "Europe"
    return "Other"


def _canonical_lab_label(org: str, model_id: str) -> str:
    low_org = org.lower().strip()
    low_id = model_id.lower().strip()
    quantizers = {"unsloth", "atomicchat", "openuncensored", "bartowski", "lmstudio-community", "mlx-community", "ista-daslab", "mradermacher"}
    if low_org in quantizers:
        for kw, lab in (
            ("deepseek", "DeepSeek"), ("qwen", "Qwen"), ("mistral", "Mistral"), ("nemochonk", "Mistral"),
            ("llama", "Meta"), ("muse-", "Meta"), ("gemma", "Google"), ("nemotron", "NVIDIA"),
            ("phi-", "Microsoft"), ("glm", "Zhipu"), ("flux", "BlackForest"), ("hunyuan", "Tencent"),
        ):
            if kw in low_id:
                return lab
    return org


def fetch_huggingface_intelligence() -> dict[str, Any]:
    url = "https://huggingface.co/api/models?sort=trendingScore&direction=-1&limit=40"
    raw = json.loads(fetch_text(url, timeout=15))
    models: list[dict[str, Any]] = []
    region_counts: Counter[str] = Counter()
    region_orgs: dict[str, Counter[str]] = {"US": Counter(), "China": Counter(), "Europe": Counter(), "Other": Counter()}
    total_likes = 0
    total_dl = 0

    for m in raw:
        mid = str(m.get("id") or m.get("modelId") or "")
        if not mid:
            continue
        org = mid.split("/")[0] if "/" in mid else "community"
        region = _infer_model_region(org, mid)
        likes = int(m.get("likes") or 0)
        downloads = int(m.get("downloads") or 0)
        tscore = int(m.get("trendingScore") or 0)
        ptag = str(m.get("pipeline_tag") or "text-generation")
        total_likes += likes
        total_dl += downloads
        region_counts[region] += 1
        region_orgs[region][_canonical_lab_label(org, mid)] += 1
        if len(models) < 16:
            models.append({
                "id": mid,
                "org": org,
                "region": region,
                "pipeline_tag": ptag,
                "likes": likes,
                "downloads": downloads,
                "trending_score": tscore,
                "url": f"https://huggingface.co/{mid}",
            })

    total_n = max(1, sum(region_counts.values()))
    region_share = []
    for reg in ("US", "China", "Europe", "Other"):
        cnt = int(region_counts.get(reg, 0))
        top_o = [o for o, _ in region_orgs[reg].most_common(3)]
        region_share.append({
            "region": reg,
            "count": cnt,
            "share_pct": round(cnt / total_n * 100.0, 1),
            "top_orgs": ", ".join(top_o) if top_o else "—",
        })

    return {
        "hf_trending_count": len(raw),
        "hf_total_top_likes": total_likes,
        "hf_total_top_downloads": total_dl,
        "hf_region_share": region_share,
        "hf_models": models,
    }


def _classify_gh_repo(name: str, desc: str) -> str:
    txt = f"{name} {desc}".lower()
    if any(_kw_match(txt, k) for k in ("agent", "mcp", "claw", "workflow", "browser", "computer", "crew", "auto")):
        return "Agentic AI"
    if any(_kw_match(txt, k) for k in ("inference", "vllm", "gguf", "mlx", "tensor", "cuda", "kernel", "quant", "serve")):
        return "Inference & Runtime"
    if any(_kw_match(txt, k) for k in ("code", "coder", "cli", "ide", "dev", "swe", "copilot")):
        return "AI Coding"
    if any(_kw_match(txt, k) for k in ("voice", "video", "image", "audio", "speech", "diffusion", "multimodal", "vision")):
        return "Multimodal"
    if any(_kw_match(txt, k) for k in ("robot", "embodied", "ros", "drone")):
        return "Robotics"
    return "LLM & AI Stack"


def fetch_github_ai_intelligence() -> dict[str, Any]:
    now_utc = datetime.now(timezone.utc)
    d30 = (now_utc - timedelta(days=30)).strftime("%Y-%m-%d")
    d90 = (now_utc - timedelta(days=90)).strftime("%Y-%m-%d")
    headers = {"Accept": "application/vnd.github+json"}
    gh_tok = (os.environ.get("GITHUB_TOKEN") or "").strip()
    if gh_tok:
        headers["Authorization"] = f"Bearer {gh_tok}"

    active_30d_total = 0
    new_90d_total = 0
    repos: list[dict[str, Any]] = []

    try:
        q1 = urllib.parse.quote(f"topic:ai pushed:>{d30}")
        r1 = json.loads(
            fetch_text(f"https://api.github.com/search/repositories?q={q1}&sort=stars&order=desc&per_page=10", timeout=12, extra_headers=headers)
        )
        active_30d_total = int(r1.get("total_count") or 0)
    except Exception as exc:
        print(f"  [warn] GitHub active 30d query failed: {exc}", flush=True)

    try:
        q2 = urllib.parse.quote(f"topic:ai created:>{d90}")
        r2_data = json.loads(
            fetch_text(f"https://api.github.com/search/repositories?q={q2}&sort=stars&order=desc&per_page=15", timeout=12, extra_headers=headers)
        )
        new_90d_total = int(r2_data.get("total_count") or 0)
        for item in r2_data.get("items", [])[:12]:
            fname = str(item.get("full_name") or "")
            desc = clean_html_text(str(item.get("description") or ""))[:150]
            repos.append({
                "full_name": fname,
                "stars": int(item.get("stargazers_count") or 0),
                "language": str(item.get("language") or "Multi"),
                "category": _classify_gh_repo(fname, desc),
                "description": desc,
                "pushed_at": str(item.get("pushed_at") or "")[:10],
                "url": str(item.get("html_url") or f"https://github.com/{fname}"),
            })
    except Exception as exc:
        print(f"  [warn] GitHub fast-rising 90d query failed: {exc}", flush=True)

    return {
        "gh_active_30d_total": active_30d_total,
        "gh_new_90d_total": new_90d_total,
        "gh_repos": repos,
    }


def _classify_news_theme(title: str) -> str:
    low = title.lower()
    for theme, kws in NEWS_THEME_RULES:
        if any(kw in low for kw in kws):
            return theme
    return "Frontier Models"


def _classify_news_sentiment(title: str) -> str:
    low = title.lower()
    b_hits = sum(1 for w in BULLISH_WORDS if w in low)
    r_hits = sum(1 for w in RISK_WORDS if w in low)
    if r_hits > b_hits and r_hits > 0:
        return "risk"
    if b_hits > 0:
        return "bullish"
    return "neutral"


def _parse_rss_date(raw: str) -> datetime:
    if not raw:
        return datetime.now(timezone.utc) - timedelta(days=7)
    try:
        dt = email.utils.parsedate_to_datetime(raw)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc)
    except Exception:
        pass
    try:
        iso = raw.strip().replace("Z", "+00:00")
        dt = datetime.fromisoformat(iso)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc)
    except Exception:
        return datetime.now(timezone.utc) - timedelta(days=7)


def fetch_news_radar() -> dict[str, Any]:
    raw_items: list[dict[str, Any]] = []

    def _fetch_rss(spec: tuple[str, str, bool]) -> list[dict[str, Any]]:
        source, url, always_ai = spec
        items_local: list[dict[str, Any]] = []
        try:
            xml_txt = fetch_text(url, timeout=10)
            root = ET.fromstring(xml_txt)
            # Standard RSS <item>
            rss_items = root.findall(".//item")
            if rss_items:
                for it in rss_items[:18]:
                    title = clean_html_text(it.findtext("title") or "")
                    link = (it.findtext("link") or "").strip()
                    pub_raw = it.findtext("pubDate") or it.findtext("{http://purl.org/dc/elements/1.1/}date") or ""
                    if not title or not link:
                        continue
                    if not always_ai and not any(k in title.lower() for k in AI_RELEVANCE_KEYWORDS):
                        continue
                    dt = _parse_rss_date(pub_raw)
                    items_local.append({
                        "title": title[:160],
                        "source": source,
                        "published_dt": dt,
                        "published_at": dt.strftime("%Y-%m-%d"),
                        "theme": _classify_news_theme(title),
                        "sentiment": _classify_news_sentiment(title),
                        "url": link,
                    })
            else:
                # Atom <entry>
                ns = {"a": "http://www.w3.org/2005/Atom"}
                for ent in root.findall(".//a:entry", ns)[:18]:
                    title = clean_html_text(ent.findtext("a:title", default="", namespaces=ns))
                    link_el = ent.find("a:link", ns)
                    link = (link_el.attrib.get("href", "") if link_el is not None else "").strip()
                    pub_raw = ent.findtext("a:published", default="", namespaces=ns) or ent.findtext("a:updated", default="", namespaces=ns)
                    if not title or not link:
                        continue
                    if not always_ai and not any(k in title.lower() for k in AI_RELEVANCE_KEYWORDS):
                        continue
                    dt = _parse_rss_date(pub_raw)
                    items_local.append({
                        "title": title[:160],
                        "source": source,
                        "published_dt": dt,
                        "published_at": dt.strftime("%Y-%m-%d"),
                        "theme": _classify_news_theme(title),
                        "sentiment": _classify_news_sentiment(title),
                        "url": link,
                    })
        except Exception:
            pass
        return items_local

    with ThreadPoolExecutor(max_workers=7) as ex:
        for batch in ex.map(_fetch_rss, NEWS_FEEDS):
            raw_items.extend(batch)

    # Hacker News Algolia high-signal builder stories
    try:
        hn_url = "https://hn.algolia.com/api/v1/search_by_date?query=AI+OR+LLM+OR+NVIDIA&tags=story&numericFilters=points>85&hitsPerPage=15"
        hn_data = json.loads(fetch_text(hn_url, timeout=10))
        for h in hn_data.get("hits", []):
            title = clean_html_text(str(h.get("title") or ""))
            url = str(h.get("url") or f"https://news.ycombinator.com/item?id={h.get('objectID', '')}")
            if not title or not any(_kw_match(title.lower(), k) for k in AI_RELEVANCE_KEYWORDS):
                continue
            dt = _parse_rss_date(str(h.get("created_at") or ""))
            pts = int(h.get("points") or 0)
            raw_items.append({
                "title": f"{title[:145]} ({pts} pts)",
                "source": "Hacker News",
                "published_dt": dt,
                "published_at": dt.strftime("%Y-%m-%d"),
                "theme": _classify_news_theme(title),
                "sentiment": _classify_news_sentiment(title),
                "url": url,
            })
    except Exception:
        pass

    # Deduplicate by normalized title prefix & sort newest first
    raw_items.sort(key=lambda x: x["published_dt"], reverse=True)
    seen: set[str] = set()
    deduped: list[dict[str, Any]] = []
    for it in raw_items:
        sig = re.sub(r"[^a-z0-9]+", "", it["title"].lower())[:42]
        if sig in seen:
            continue
        seen.add(sig)
        clean_it = {k: v for k, v in it.items() if k != "published_dt"}
        deduped.append(clean_it)

    top_items = deduped[:35]
    theme_counts = dict(Counter(x["theme"] for x in top_items))
    sentiment_counts = dict(Counter(x["sentiment"] for x in top_items))
    source_counts = dict(Counter(x["source"] for x in top_items))

    return {
        "total_items": len(top_items),
        "source_counts": source_counts,
        "theme_counts": theme_counts,
        "sentiment_counts": {
            "bullish": int(sentiment_counts.get("bullish", 0)),
            "neutral": int(sentiment_counts.get("neutral", 0)),
            "risk": int(sentiment_counts.get("risk", 0)),
        },
        "items": top_items,
    }


def fetch_research_oss_news(cache_dir: Path, skip_fetch: bool) -> dict[str, Any]:
    cache_path = cache_dir / "research_oss_news_raw.json"
    if skip_fetch and cache_path.exists():
        data = json.loads(cache_path.read_text(encoding="utf-8"))
        print("  [cache] Loaded arXiv, HuggingFace, GitHub & News snapshot", flush=True)
        return data

    print("  Fetching live arXiv, Hugging Face, GitHub AI & Global AI News feeds...", flush=True)
    cached: dict[str, Any] = {}
    if cache_path.exists():
        try:
            cached = json.loads(cache_path.read_text(encoding="utf-8"))
        except Exception:
            cached = {}

    out: dict[str, Any] = {}
    tasks = {
        "arxiv": fetch_arxiv_intelligence,
        "hf": fetch_huggingface_intelligence,
        "github": fetch_github_ai_intelligence,
        "news": fetch_news_radar,
    }
    def _is_nonempty_intel(src_name: str, payload: dict[str, Any]) -> bool:
        if not payload:
            return False
        if src_name == "arxiv":
            return int(payload.get("arxiv_30d_papers") or 0) > 0 or bool(payload.get("arxiv_papers"))
        if src_name == "hf":
            return bool(payload.get("hf_models"))
        if src_name == "github":
            return int(payload.get("gh_active_30d_total") or 0) > 0 or bool(payload.get("gh_repos"))
        if src_name == "news":
            return int(payload.get("total_items") or 0) > 0 or bool(payload.get("items"))
        return True

    with ThreadPoolExecutor(max_workers=4) as ex:
        futs = {ex.submit(fn): name for name, fn in tasks.items()}
        for fut in as_completed(futs):
            name = futs[fut]
            try:
                res = fut.result()
                if _is_nonempty_intel(name, res):
                    out[name] = res
                elif cached.get(name):
                    print(f"  [warn] {name} returned empty payload; preserving cached snapshot.", flush=True)
                    out[name] = cached[name]
                else:
                    out[name] = res
            except Exception as exc:
                print(f"  [warn] {name} live fetch failed ({exc}); using cached fallback if available.", flush=True)
                out[name] = cached.get(name, {})

    cache_path.parent.mkdir(parents=True, exist_ok=True)
    cache_path.write_text(json.dumps(out, indent=2), encoding="utf-8")
    print(
        f"  Live intelligence: arXiv 30d={out.get('arxiv', {}).get('arxiv_30d_papers', 0)} | "
        f"HF models={len(out.get('hf', {}).get('hf_models', []))} | "
        f"GH repos={len(out.get('github', {}).get('gh_repos', []))} | "
        f"News={out.get('news', {}).get('total_items', 0)}",
        flush=True,
    )
    return out


# =============================================================================
# 4. QUANTITATIVE ANALYTICS ENGINE (INDICES, RATIOS, CYCLE SCORE, BUBBLE RISK)
# =============================================================================


def _trailing_return(series: pd.Series, lookback_days: int) -> float | None:
    s = series.dropna()
    if len(s) <= lookback_days:
        return None
    p0 = float(s.iloc[-1 - lookback_days])
    p1 = float(s.iloc[-1])
    if p0 <= 0 or not math.isfinite(p0) or not math.isfinite(p1):
        return None
    return (p1 / p0 - 1.0) * 100.0


def _ytd_return(series: pd.Series) -> float | None:
    s = series.dropna()
    if len(s) < 5:
        return None
    yr = s.index[-1].year
    prev_yr = s[s.index.year < yr]
    p0 = float(prev_yr.iloc[-1]) if len(prev_yr) > 0 else float(s.iloc[0])
    p1 = float(s.iloc[-1])
    if p0 <= 0:
        return None
    return (p1 / p0 - 1.0) * 100.0


def _build_chain_linked_index(prices: pd.DataFrame, cols: list[str], base_date: str = CHATGPT_LAUNCH_DATE) -> pd.Series:
    valid_cols = [c for c in cols if c in prices.columns]
    if not valid_cols:
        return pd.Series(100.0, index=prices.index)
    sub = prices[valid_cols].ffill(limit=5)
    rets = sub.pct_change(fill_method=None)
    avg_ret = rets.mean(axis=1, skipna=True).fillna(0.0)
    idx = (1.0 + avg_ret).cumprod()
    anchor_ts = pd.Timestamp(base_date)
    after = idx.index[idx.index >= anchor_ts]
    base_val = float(idx.loc[after[0]]) if len(after) > 0 else float(idx.iloc[0])
    if not math.isfinite(base_val) or base_val <= 0:
        base_val = 1.0
    return (idx / base_val) * 100.0


def _rebase_series(s: pd.Series, base_date: str = CHATGPT_LAUNCH_DATE) -> pd.Series:
    s_clean = s.ffill(limit=5)
    valid = s_clean.dropna()
    if valid.empty:
        return pd.Series(np.nan, index=s.index, dtype=float)
    anchor_ts = pd.Timestamp(base_date)
    after = valid.index[valid.index >= anchor_ts]
    base_val = float(valid.loc[after[0]]) if len(after) > 0 else float(valid.iloc[0])
    if not math.isfinite(base_val) or base_val <= 0:
        base_val = 1.0
    return (s_clean / base_val) * 100.0


def compute_full_ai_analytics(
    prices: pd.DataFrame,
    fundamentals: dict[str, dict[str, Any]],
    fred_macro: dict[str, dict[str, Any]],
    agent2_macro: dict[str, Any],
    intel: dict[str, Any],
) -> dict[str, Any]:
    if prices.empty:
        raise RuntimeError("Agent 9 cannot compute analytics: market prices DataFrame is empty.")
    latest_dt = prices.index[-1]
    sp500 = prices["^GSPC"].dropna() if "^GSPC" in prices.columns else pd.Series(dtype=float)
    sp500_1m = _trailing_return(sp500, 21) or 0.0
    sp500_3m = _trailing_return(sp500, 63) or 0.0
    sp500_1y = _trailing_return(sp500, 252) or 0.0
    sp500_ytd = _ytd_return(sp500) or 0.0

    # 1. Per-ticker quantitative metrics
    ticker_rows: list[dict[str, Any]] = []
    for spec in AI_TICKERS:
        if spec.ticker not in prices.columns:
            continue
        s = prices[spec.ticker].dropna()
        if len(s) < 25:
            continue
        cur = float(s.iloc[-1])
        r1w = _trailing_return(s, 5)
        r1m = _trailing_return(s, 21)
        r3m = _trailing_return(s, 63)
        r6m = _trailing_return(s, 126)
        r1y = _trailing_return(s, 252)
        rytd = _ytd_return(s)
        sma50 = float(s.tail(50).mean()) if len(s) >= 50 else cur
        sma200 = float(s.tail(200).mean()) if len(s) >= 200 else sma50
        hi52 = float(s.tail(252).max())
        dd52 = ((cur / hi52) - 1.0) * 100.0 if hi52 > 0 else 0.0
        vol63 = float(np.log(s / s.shift(1)).tail(63).std() * math.sqrt(252.0) * 100.0) if len(s) >= 65 else None
        alpha1y = (r1y - sp500_1y) if r1y is not None else None
        fnd = fundamentals.get(spec.ticker, {})

        ticker_rows.append({
            "ticker": spec.ticker,
            "name": spec.name,
            "layer_key": spec.layer_key,
            "layer_label": LAYER_LABEL_MAP[spec.layer_key],
            "is_etf": spec.is_etf,
            "price": r2(cur, 2),
            "ret_1w": r2(r1w, 1),
            "ret_1m": r2(r1m, 1),
            "ret_3m": r2(r3m, 1),
            "ret_6m": r2(r6m, 1),
            "ret_1y": r2(r1y, 1),
            "ret_ytd": r2(rytd, 1),
            "alpha_sp500_1y": r2(alpha1y, 1),
            "above_50d": cur >= sma50,
            "above_200d": cur >= sma200,
            "drawdown_52w": r2(dd52, 1),
            "vol_63d": r2(vol63, 1),
            "mcap_b_usd": fnd.get("mcap_b_usd"),
            "fwd_pe": fnd.get("fwd_pe"),
            "trailing_pe": fnd.get("trailing_pe"),
            "rev_growth_pct": fnd.get("rev_growth_pct"),
            "op_margin_pct": fnd.get("op_margin_pct"),
        })

    # 2. Equal-weight chain-linked daily Layer Indices & Cross-Layer Ratios
    layer_daily: dict[str, pd.Series] = {}
    layer_summaries: list[dict[str, Any]] = []

    for lkey, llabel, lshort in AI_LAYERS:
        members = [t for t in ticker_rows if t["layer_key"] == lkey]
        member_tickers = [m["ticker"] for m in members]
        idx_s = _build_chain_linked_index(prices, member_tickers)
        layer_daily[lkey] = idx_s

        r1w = _trailing_return(idx_s, 5)
        r1m = _trailing_return(idx_s, 21)
        r3m = _trailing_return(idx_s, 63)
        r6m = _trailing_return(idx_s, 126)
        r1y = _trailing_return(idx_s, 252)
        rytd = _ytd_return(idx_s)
        vol63 = float(np.log(idx_s / idx_s.shift(1)).tail(63).std() * math.sqrt(252.0) * 100.0)
        b50 = (sum(1 for m in members if m["above_50d"]) / max(1, len(members))) * 100.0
        b200 = (sum(1 for m in members if m["above_200d"]) / max(1, len(members))) * 100.0
        avg_dd = float(np.mean([m["drawdown_52w"] for m in members if m["drawdown_52w"] is not None])) if members else 0.0

        pe_vals = [m["fwd_pe"] for m in members if not m["is_etf"] and m["fwd_pe"] is not None]
        rg_vals = [m["rev_growth_pct"] for m in members if not m["is_etf"] and m["rev_growth_pct"] is not None]
        om_vals = [m["op_margin_pct"] for m in members if not m["is_etf"] and m["op_margin_pct"] is not None]
        mcaps = [m["mcap_b_usd"] for m in members if not m["is_etf"] and m["mcap_b_usd"] is not None]

        ranked_1y = sorted([m for m in members if m["ret_1y"] is not None], key=lambda x: x["ret_1y"], reverse=True)
        leader = ranked_1y[0] if ranked_1y else None

        layer_summaries.append({
            "key": lkey,
            "label": llabel,
            "short_label": lshort,
            "n_tickers": len(members),
            "ret_1w": r2(r1w, 1),
            "ret_1m": r2(r1m, 1),
            "ret_3m": r2(r3m, 1),
            "ret_6m": r2(r6m, 1),
            "ret_1y": r2(r1y, 1),
            "ret_ytd": r2(rytd, 1),
            "alpha_sp500_3m": r2((r3m - sp500_3m) if r3m is not None else None, 1),
            "alpha_sp500_1y": r2((r1y - sp500_1y) if r1y is not None else None, 1),
            "breadth_50d_pct": r2(b50, 1),
            "breadth_200d_pct": r2(b200, 1),
            "avg_drawdown_52w": r2(avg_dd, 1),
            "vol_63d": r2(vol63, 1),
            "median_fwd_pe": r2(float(np.median(pe_vals)), 1) if pe_vals else None,
            "median_rev_growth_pct": r2(float(np.median(rg_vals)), 1) if rg_vals else None,
            "median_op_margin_pct": r2(float(np.median(om_vals)), 1) if om_vals else None,
            "total_mcap_b_usd": r2(float(sum(mcaps)), 0) if mcaps else None,
            "leader_ticker": leader["ticker"] if leader else "—",
            "leader_1y": leader["ret_1y"] if leader else None,
        })

    # Balanced AI Composite Index (mean across the 6 layers)
    ai_comp_df = pd.DataFrame({k: layer_daily[k] for k, _, _ in AI_LAYERS})
    ai_comp_rets = ai_comp_df.pct_change(fill_method=None).mean(axis=1).fillna(0.0)
    ai_comp_raw = (1.0 + ai_comp_rets).cumprod()
    ai_composite = _rebase_series(ai_comp_raw)
    sp500_idx = _rebase_series(prices["^GSPC"]) if "^GSPC" in prices.columns else pd.Series(np.nan, index=prices.index)
    rsp_idx = _rebase_series(prices["RSP"]) if "RSP" in prices.columns else sp500_idx.copy()

    # Structural Cross-Layer Ratios (rebased = 100 at ChatGPT launch; equal-weight daily return basket for US AI Core)
    us_core_rets = pd.DataFrame({"compute": layer_daily["compute"], "hyperscalers": layer_daily["hyperscalers"]}).pct_change(fill_method=None).mean(axis=1).fillna(0.0)
    us_ai_core = _rebase_series((1.0 + us_core_rets).cumprod())
    ratios_daily = {
        "compute_vs_software": _rebase_series(layer_daily["compute"] / layer_daily["software"].replace(0, np.nan)),
        "power_vs_sp500": _rebase_series(layer_daily["power_grid"] / sp500_idx.replace(0, np.nan)),
        "ai_vs_rsp": _rebase_series(ai_composite / rsp_idx.replace(0, np.nan)),
        "us_vs_china_ai": _rebase_series(us_ai_core / layer_daily["china_ai"].replace(0, np.nan)),
        "robotics_vs_sp500": _rebase_series(layer_daily["robotics"] / sp500_idx.replace(0, np.nan)),
    }

    # Weekly resampled time series (last 4.5 years -> ~235 crisp points)
    cutoff_ts = latest_dt - pd.DateOffset(years=4, months=6)
    wk_df = pd.DataFrame(
        {
            **layer_daily,
            "ai_composite": ai_composite,
            "sp500": sp500_idx,
            "rsp": rsp_idx,
            **{f"ratio_{k}": v for k, v in ratios_daily.items()},
        }
    )
    wk_df = wk_df[wk_df.index >= cutoff_ts].resample("W-FRI").last().dropna(how="all")
    # Ensure exact latest trading day is reflected as final point
    if len(wk_df) > 0 and wk_df.index[-1].date() > latest_dt.date():
        wk_df.index = wk_df.index[:-1].append(pd.DatetimeIndex([latest_dt]))

    # Aggregate Market Summary Metrics
    ai_1m = _trailing_return(ai_composite, 21) or 0.0
    ai_3m = _trailing_return(ai_composite, 63) or 0.0
    ai_1y = _trailing_return(ai_composite, 252) or 0.0
    ai_ytd = _ytd_return(ai_composite) or 0.0
    ai_vol_raw = np.log(ai_composite / ai_composite.shift(1)).dropna().tail(63)
    ai_vol63 = float(ai_vol_raw.std() * math.sqrt(252.0) * 100.0) if len(ai_vol_raw) >= 2 else 0.0
    if not math.isfinite(ai_vol63):
        ai_vol63 = 0.0

    b50_all = (sum(1 for t in ticker_rows if t["above_50d"]) / max(1, len(ticker_rows))) * 100.0
    b200_all = (sum(1 for t in ticker_rows if t["above_200d"]) / max(1, len(ticker_rows))) * 100.0
    all_pe = [t["fwd_pe"] for t in ticker_rows if not t["is_etf"] and t["fwd_pe"] is not None]
    all_rg = [t["rev_growth_pct"] for t in ticker_rows if not t["is_etf"] and t["rev_growth_pct"] is not None]
    all_om = [t["op_margin_pct"] for t in ticker_rows if not t["is_etf"] and t["op_margin_pct"] is not None]
    all_mcap = [t["mcap_b_usd"] for t in ticker_rows if not t["is_etf"] and t["mcap_b_usd"] is not None]

    med_pe = float(np.median(all_pe)) if all_pe else 28.0
    med_rg = float(np.median(all_rg)) if all_rg else 18.0
    med_om = float(np.median(all_om)) if all_om else 22.0
    tot_mcap_t = sum(all_mcap) / 1000.0 if all_mcap else 0.0

    lmap = {x["key"]: x for x in layer_summaries}
    comp_1y = lmap["compute"]["ret_1y"] or 0.0
    soft_1y = lmap["software"]["ret_1y"] or 0.0
    pow_1y = lmap["power_grid"]["ret_1y"] or 0.0
    hyp_1y = lmap["hyperscalers"]["ret_1y"] or 0.0
    rob_1y = lmap["robotics"]["ret_1y"] or 0.0
    cn_1y = lmap["china_ai"]["ret_1y"] or 0.0
    comp_vs_soft_spread = comp_1y - soft_1y

    layers_by_3m = sorted(layer_summaries, key=lambda x: -999.0 if x["ret_3m"] is None else x["ret_3m"], reverse=True)
    leading_layer = layers_by_3m[0]["short_label"]
    lagging_layer = layers_by_3m[-1]["short_label"]

    if comp_vs_soft_spread > 18.0:
        rotation_signal = "Infra & Silicon Leading (CapEx Buildout)"
    elif comp_vs_soft_spread < -10.0:
        rotation_signal = "Software Catching Up (App Monetization)"
    else:
        rotation_signal = "Balanced Hardware-Software Participation"

    # 3. Macro CapEx & Productivity Assembly
    macro_list: list[dict[str, Any]] = []
    for k in ("us_capex_pct_gdp", "us_pnfi", "us_real_gdp", "us_tips_10y"):
        if k in agent2_macro:
            item = dict(agent2_macro[k])
            if k == "us_tips_10y":
                v = 2.0 if item["value"] is None else item["value"]
                item["signal"] = "Easing Tailwind" if v < 1.5 else ("Neutral Rates" if v < 2.2 else "Tight Discount Rate")
            elif k == "us_capex_pct_gdp":
                y = 0.0 if item["yoy_pct"] is None else item["yoy_pct"]
                item["signal"] = "CapEx Expanding" if y > 0.1 else ("CapEx Stable" if y > -0.15 else "CapEx Cooling")
            else:
                y = 0.0 if item["yoy_pct"] is None else item["yoy_pct"]
                item["signal"] = "Expanding" if y > 2.0 else ("Moderate" if y > 0 else "Contracting")
            macro_list.append(item)

    for k in ("info_equip_capex", "software_capex", "rd_capex", "labor_prod", "semi_ip", "elec_power"):
        if k in fred_macro:
            item = dict(fred_macro[k])
            y = item.get("yoy_pct") or 0.0
            item["signal"] = "Accelerating" if y > 5.0 else ("Expanding" if y > 1.0 else ("Flat" if y > -1.0 else "Contracting"))
            macro_list.append(item)

    tips_10y = (agent2_macro.get("us_tips_10y") or {}).get("value")
    if tips_10y is None:
        tips_10y = 1.9
    capex_gdp_yoy = (agent2_macro.get("us_capex_pct_gdp") or {}).get("yoy_pct") or 0.0

    # 4. Research & Open-Source Metrics
    ax = intel.get("arxiv", {})
    hf = intel.get("hf", {})
    gh = intel.get("github", {})
    nw = intel.get("news", {})

    ax_30d = int(ax.get("arxiv_30d_papers") or 0)
    ax_vel = float(ax.get("arxiv_velocity_ratio") or 1.0)
    hf_dl = int(hf.get("hf_total_top_downloads") or 0)
    hf_likes = int(hf.get("hf_total_top_likes") or 0)
    gh_active = int(gh.get("gh_active_30d_total") or 0)
    gh_new = int(gh.get("gh_new_90d_total") or 0)

    hf_reg_map = {r["region"]: r["share_pct"] for r in hf.get("hf_region_share", [])}
    cn_oss_share = float(hf_reg_map.get("China", 0.0))
    us_oss_share = float(hf_reg_map.get("US", 0.0))
    eu_oss_share = float(hf_reg_map.get("Europe", 0.0))

    # 5. Deterministic 5-Pillar Composite World AI Cycle Score (0-100)
    # Pillar 1: Market Momentum & Breadth (25%)
    s_mkt = clamp(
        0.35 * clamp(50.0 + ai_3m * 1.6)
        + 0.25 * clamp(50.0 + (ai_1y - sp500_1y) * 1.4)
        + 0.20 * b50_all
        + 0.20 * b200_all
    )
    # Pillar 2: CapEx & Infrastructure Thrust (20%)
    infra_1y = 0.5 * comp_1y + 0.5 * pow_1y
    hyp_rg = med_rg if lmap["hyperscalers"].get("median_rev_growth_pct") is None else lmap["hyperscalers"]["median_rev_growth_pct"]
    s_capex = clamp(
        0.40 * clamp(50.0 + (infra_1y - sp500_1y) * 1.2)
        + 0.30 * clamp(30.0 + hyp_rg * 2.2)
        + 0.30 * clamp(55.0 + capex_gdp_yoy * 35.0)
    )
    # Pillar 3: Enterprise Monetization & Broadening (20%)
    soft_rg = med_rg if lmap["software"].get("median_rev_growth_pct") is None else lmap["software"]["median_rev_growth_pct"]
    soft_b200 = 50.0 if lmap["software"].get("breadth_200d_pct") is None else lmap["software"]["breadth_200d_pct"]
    rob_3m = 0.0 if lmap["robotics"].get("ret_3m") is None else lmap["robotics"]["ret_3m"]
    s_monet = clamp(
        0.35 * clamp(50.0 + soft_1y * 1.2)
        + 0.25 * soft_b200
        + 0.20 * clamp(25.0 + soft_rg * 2.4)
        + 0.20 * clamp(50.0 + rob_3m * 1.5)
    )
    # Pillar 4: Frontier Research & Open-Source Velocity (20%)
    ax_vol_score = clamp((ax_30d / 12000.0) * 85.0) if ax_30d > 0 else 65.0
    ax_acc_score = clamp(50.0 + (ax_vel - 1.0) * 70.0)
    hf_score = clamp(math.log10(max(10.0, hf_dl)) * 13.0) if hf_dl > 0 else 65.0
    gh_score = clamp(math.log10(max(10.0, gh_active)) * 18.0) if gh_active > 0 else 65.0
    s_research = clamp(0.30 * ax_vol_score + 0.20 * ax_acc_score + 0.25 * hf_score + 0.25 * gh_score)

    # Pillar 5: Macro & Liquidity Tailwind (15%)
    rates_score = clamp(85.0 - max(0.0, tips_10y - 0.5) * 24.0)
    vol_calm = clamp(90.0 - max(0.0, ai_vol63 - 15.0) * 2.2)
    eq_risk_on = clamp(50.0 + sp500_3m * 2.0)
    s_macro = clamp(0.45 * rates_score + 0.30 * vol_calm + 0.25 * eq_risk_on)

    composite_score = round(
        0.25 * s_mkt + 0.20 * s_capex + 0.20 * s_monet + 0.20 * s_research + 0.15 * s_macro,
        1,
    )

    sub_scores = [
        {
            "key": "momentum_breadth",
            "label": "Market Momentum & Breadth",
            "score": round(s_mkt, 1),
            "weight_pct": 25,
            "summary": f"AI Composite 3M {ai_3m:+.1f}%, 1Y {ai_1y:+.1f}% | {b200_all:.0f}% > 200d SMA",
        },
        {
            "key": "capex_infra",
            "label": "CapEx & Infra Thrust",
            "score": round(s_capex, 1),
            "weight_pct": 20,
            "summary": f"Compute {comp_1y:+.1f}%, Power {pow_1y:+.1f}% (1Y) | Hyperscaler Rev +{hyp_rg:.1f}%",
        },
        {
            "key": "monetization",
            "label": "Enterprise Monetization",
            "score": round(s_monet, 1),
            "weight_pct": 20,
            "summary": f"Software 1Y {soft_1y:+.1f}%, Breadth {soft_b200:.0f}% | Rev +{soft_rg:.1f}%",
        },
        {
            "key": "research_oss",
            "label": "Research & OSS Velocity",
            "score": round(s_research, 1),
            "weight_pct": 20,
            "summary": f"arXiv 30d: {ax_30d:,} | HF Top DL: {hf_dl/1e6:.1f}M | GH 30d Active: {gh_active:,}",
        },
        {
            "key": "macro_tailwind",
            "label": "Macro & Liquidity Tailwind",
            "score": round(s_macro, 1),
            "weight_pct": 15,
            "summary": f"US 10Y Real {tips_10y:.2f}% | AI 63d Vol {ai_vol63:.1f}% | S&P 3M {sp500_3m:+.1f}%",
        },
    ]

    # 6. AI Bubble & CapEx Risk Thermometer (0-100)
    ai_rsp_series = ratios_daily["ai_vs_rsp"].dropna()
    ai_rsp_1y = _trailing_return(ai_rsp_series, 252) or 0.0
    risk_pe = clamp((med_pe - 16.0) * 3.1)
    risk_conc = clamp(35.0 + ai_rsp_1y * 1.6)
    risk_roi_lag = clamp(30.0 + max(-15.0, (infra_1y - soft_1y)) * 1.15)
    risk_vol = clamp((ai_vol63 - 14.0) * 3.0)
    risk_rates = clamp((tips_10y - 0.8) * 32.0)

    bubble_risk = round(
        0.30 * risk_pe + 0.22 * risk_conc + 0.23 * risk_roi_lag + 0.13 * risk_vol + 0.12 * risk_rates,
        1,
    )
    if bubble_risk >= 72.0:
        bubble_label = "High Froth"
    elif bubble_risk >= 55.0:
        bubble_label = "Elevated"
    elif bubble_risk >= 35.0:
        bubble_label = "Moderate"
    else:
        bubble_label = "Low / Attractive"

    bubble_components = [
        {
            "key": "valuation_pe",
            "label": "Median AI Forward P/E",
            "value_display": f"{med_pe:.1f}x",
            "risk_score": round(risk_pe, 1),
            "note": "vs 25x structural growth anchor",
        },
        {
            "key": "roi_lag",
            "label": "Infra vs Software ROI Spread",
            "value_display": f"{(infra_1y - soft_1y):+.1f}%",
            "risk_score": round(risk_roi_lag, 1),
            "note": "1Y (Compute+Power) minus Software",
        },
        {
            "key": "concentration",
            "label": "AI vs Equal-Weight S&P (RSP)",
            "value_display": f"{ai_rsp_1y:+.1f}%",
            "risk_score": round(risk_conc, 1),
            "note": "1Y crowding / concentration stretch",
        },
        {
            "key": "volatility",
            "label": "AI 63d Realized Volatility",
            "value_display": f"{ai_vol63:.1f}%",
            "risk_score": round(risk_vol, 1),
            "note": "Annualized dispersion / regime stress",
        },
        {
            "key": "real_rates",
            "label": "US 10Y TIPS Real Rate",
            "value_display": f"{tips_10y:.2f}%",
            "risk_score": round(risk_rates, 1),
            "note": "Discount-rate pressure on long-duration AI",
        },
    ]

    # 7. 5-Regime Classification
    if composite_score < 40.0 or b200_all < 35.0:
        regime_key = "AI_Winter_DeRisking"
        regime_label = "AI Valuation Reset / De-Risking"
        regime_desc = (
            "Trend breadth has broken down across AI equities amid macro/valuation headwinds. "
            "Focus shifts from aggressive growth multiples to balance-sheet quality and proven cash flow."
        )
    elif bubble_risk >= 70.0 and (b200_all < 65.0 or (infra_1y - soft_1y) > 35.0):
        regime_key = "Overheated_CapEx_Froth"
        regime_label = "Overheated CapEx Froth"
        regime_desc = (
            "Hardware & power expectations are stretched well ahead of enterprise software monetization "
            "with elevated multiples/volatility — heightened drawdown sensitivity to hyperscaler CapEx guidance."
        )
    elif composite_score >= 62.0 and (soft_1y >= comp_1y - 12.0) and b200_all >= 60.0:
        regime_key = "Broad_Adoption_Boom"
        regime_label = "Broad Adoption & Monetization Boom"
        regime_desc = (
            "Healthy breadth across infrastructure, enterprise software, and physical AI alongside strong "
            "research/open-source velocity — value accrual is broadening beyond silicon into real applications."
        )
    elif composite_score >= 58.0 and (infra_1y > soft_1y + 12.0):
        regime_key = "Infra_Supercycle"
        regime_label = "Infrastructure Buildout Supercycle"
        regime_desc = (
            "Compute silicon and data-center power infrastructure dominate returns while enterprise software "
            "monetization lags the upfront CapEx wave. Watch hyperscaler ROI and power-grid bottlenecks."
        )
    else:
        regime_key = "ROI_Digestion_Consolidation"
        regime_label = "CapEx Digestion & Prove-It Phase"
        regime_desc = (
            "Frontier model research and open-source innovation remain rapid, while public AI equities consolidate "
            "and rotate selectively toward verifiable earnings growth and power/silicon bottlenecks."
        )

    # 8. Structural Bottlenecks & Geopolitical Race Tracker (6 Dimensions)
    nw_themes = nw.get("theme_counts", {})
    total_nw = max(1, int(nw.get("total_items") or 1))
    ax_theme_map = {t["key"]: t["share_pct"] for t in ax.get("arxiv_themes", [])}

    def _bn_status(sc: float) -> str:
        if sc >= 75:
            return "Acute Bottleneck"
        if sc >= 58:
            return "Tightening"
        if sc >= 40:
            return "Balanced"
        return "Easing"

    bn_compute = round(clamp(45.0 + (comp_1y - sp500_1y) * 0.75 + (nw_themes.get("Chips & Compute", 0) / total_nw) * 90.0), 1)
    bn_power = round(clamp(45.0 + (pow_1y - sp500_1y) * 0.70 + (nw_themes.get("Power & Infra", 0) / total_nw) * 110.0), 1)
    bn_roi = round(clamp(40.0 + max(-20.0, infra_1y - soft_1y) * 0.85 + max(0.0, 60.0 - soft_b200) * 0.4), 1)
    eff_share = float(ax_theme_map.get("efficiency", 12.0))
    bn_oss = round(clamp(35.0 + (cn_oss_share + eu_oss_share) * 0.65 + eff_share * 1.1), 1)
    us_cn_1y = _trailing_return(ratios_daily["us_vs_china_ai"], 252) or 0.0
    bn_geo = round(clamp(42.0 + cn_oss_share * 0.55 + min(30.0, abs(us_cn_1y) * 0.18) + (nw_themes.get("Policy & Geopolitics", 0) / total_nw) * 90.0, 0.0, 96.0), 1)
    rob_share = float(ax_theme_map.get("robotics", 10.0))
    bn_phys = round(clamp(35.0 + max(-15.0, rob_1y - sp500_1y) * 0.8 + rob_share * 1.8), 1)

    bottlenecks = [
        {
            "key": "compute_silicon",
            "label": "Compute, Foundry & HBM Silicon",
            "score": bn_compute,
            "status": _bn_status(bn_compute),
            "driver_metric": f"Compute 1Y {comp_1y:+.1f}% ({(comp_1y - sp500_1y):+.1f}% vs S&P)",
            "diagnosis": "Advanced nodes, CoWoS packaging, and HBM supply anchor AI training/inference capacity.",
        },
        {
            "key": "power_grid",
            "label": "Power, Nuclear & Grid Interconnects",
            "score": bn_power,
            "status": _bn_status(bn_power),
            "driver_metric": f"Power & DC 1Y {pow_1y:+.1f}% ({(pow_1y - sp500_1y):+.1f}% vs S&P)",
            "diagnosis": "Gigawatt data-center campuses make baseload power, turbines, and liquid cooling the binding physical constraint.",
        },
        {
            "key": "capex_roi",
            "label": "Hyperscaler CapEx vs Software ROI",
            "score": bn_roi,
            "status": _bn_status(bn_roi),
            "driver_metric": f"Infra-Software 1Y Spread {(infra_1y - soft_1y):+.1f}%",
            "diagnosis": "Measures whether enterprise software revenues are catching up to massive upfront cloud & GPU CapEx.",
        },
        {
            "key": "oss_parity",
            "label": "Open-Weight Parity & Cost Collapse",
            "score": bn_oss,
            "status": _bn_status(bn_oss),
            "driver_metric": f"Non-US HF Trending {cn_oss_share + eu_oss_share:.0f}% | Efficiency arXiv {eff_share:.0f}%",
            "diagnosis": "Rapid open-weight MoE & quantized releases compress token pricing and challenge proprietary model moats.",
        },
        {
            "key": "us_china_race",
            "label": "US–China & Sovereign AI Race",
            "score": bn_geo,
            "status": _bn_status(bn_geo),
            "driver_metric": f"HF Share: US {us_oss_share:.0f}% vs China {cn_oss_share:.0f}% | US/China Rel. Ratio 1Y {us_cn_1y:+.1f}%",
            "diagnosis": "Bifurcated frontier race: US leads hyperscale compute capital while China labs surge in open-weight efficiency.",
        },
        {
            "key": "physical_ai",
            "label": "Physical AI & Robotics Scale-Up",
            "score": bn_phys,
            "status": _bn_status(bn_phys),
            "driver_metric": f"Robotics 1Y {rob_1y:+.1f}% | Embodied arXiv {rob_share:.0f}%",
            "diagnosis": "Vision-language-action (VLA) models and world models are pushing AI from screens into industrial & humanoid hardware.",
        },
    ]

    # 9. Deterministic Executive Intelligence Brief (Data-Backed Takeaways)
    top_ax_theme = (ax.get("arxiv_themes") or [{"label": "Agentic AI & Tool Use", "share_pct": 0.0}])[0]
    top_hf_model = (hf.get("hf_models") or [{"id": "N/A", "region": "Global", "downloads": 0}])[0]
    top_gh_repo = (gh.get("gh_repos") or [{"full_name": "N/A", "stars": 0, "category": "AI"}])[0]
    sorted_bn = sorted(bottlenecks, key=lambda x: x["score"], reverse=True)
    top_bn = sorted_bn[0]

    executive_takeaways = [
        (
            f"Cycle Regime — {regime_label} (Score {composite_score:.1f}/100): "
            f"Global AI Composite returned {ai_3m:+.1f}% (3M) and {ai_1y:+.1f}% (1Y) vs S&P 500 {sp500_1y:+.1f}% "
            f"(1Y Alpha {(ai_1y - sp500_1y):+.1f}%), with {b200_all:.0f}% of tracked AI names above their 200d SMA."
        ),
        (
            f"Value-Chain Rotation — {leading_layer} leads (3M), {lagging_layer} lags: "
            f"Compute ({comp_1y:+.1f}% 1Y) & Power/Grid ({pow_1y:+.1f}% 1Y) vs Software ({soft_1y:+.1f}% 1Y) "
            f"signal '{rotation_signal}'."
        ),
        (
            f"Valuation & CapEx Risk — {bubble_label} ({bubble_risk:.1f}/100): "
            f"Tracked AI companies trade at {med_pe:.1f}x median Forward P/E with {med_rg:+.1f}% median YoY revenue growth "
            f"and {med_om:.1f}% operating margins (Total Equity Value ${tot_mcap_t:.1f}T; US 10Y Real Rate {tips_10y:.2f}%)."
        ),
        (
            f"Frontier Research Velocity — {top_ax_theme['label']} leads ({top_ax_theme['share_pct']:.1f}% of latest arXiv sample): "
            f"{ax_30d:,} AI/ML/NLP/Robotics papers submitted in the last 30 days ({ax.get('arxiv_daily_rate_30d', 0):.0f}/day, "
            f"7d/30d acceleration {ax_vel:.2f}x)."
        ),
        (
            f"Open-Weight Geopolitics — US {us_oss_share:.0f}% vs China {cn_oss_share:.0f}% vs Europe {eu_oss_share:.0f}% of Hugging Face Top-40 Trending: "
            f"Current #1 trending model is {top_hf_model['id']} ({top_hf_model['region']}); "
            f"fast-rising GitHub builder standout is {top_gh_repo['full_name']} ({top_gh_repo['stars']:,} stars, {top_gh_repo['category']})."
        ),
        (
            f"Primary Structural Constraint — {top_bn['label']} ({top_bn['score']:.0f}/100, {top_bn['status']}): "
            f"{top_bn['driver_metric']}. Live news radar shows {nw.get('sentiment_counts', {}).get('bullish', 0)} bullish/launch catalysts "
            f"vs {nw.get('sentiment_counts', {}).get('risk', 0)} risk/headwind alerts across {nw.get('total_items', 0)} tracked headlines."
        ),
    ]

    # Build clean time_series dict for JSON
    def _slist(col_name: str) -> list[float | None]:
        return [r2(safe_float(v), 2) for v in wk_df[col_name].tolist()]

    time_series = {
        "dates": [d.strftime("%Y-%m-%d") for d in wk_df.index],
        "layer_indices": {
            "compute": _slist("compute"),
            "hyperscalers": _slist("hyperscalers"),
            "power_grid": _slist("power_grid"),
            "software": _slist("software"),
            "robotics": _slist("robotics"),
            "china_ai": _slist("china_ai"),
            "ai_composite": _slist("ai_composite"),
            "sp500": _slist("sp500"),
            "rsp": _slist("rsp"),
        },
        "ratios": {
            "compute_vs_software": _slist("ratio_compute_vs_software"),
            "power_vs_sp500": _slist("ratio_power_vs_sp500"),
            "ai_vs_rsp": _slist("ratio_ai_vs_rsp"),
            "us_vs_china_ai": _slist("ratio_us_vs_china_ai"),
            "robotics_vs_sp500": _slist("ratio_robotics_vs_sp500"),
        },
    }

    return {
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "latest_date": str(latest_dt.date()),
        "model_info": {
            "agent": "Agent 9 — World AI Trends & Intelligence",
            "architecture": "6-Layer AI Value-Chain + CapEx Risk + arXiv/HF/GitHub/News Deterministic Engine",
            "n_tickers": len(ticker_rows),
            "n_layers": len(layer_summaries),
            "data_sources": "Yahoo Finance • Agent 2/FRED • arXiv • Hugging Face • GitHub • Global AI RSS/HN",
            "sheet_id": DEFAULT_DEST_ID,
        },
        "cycle": {
            "composite_score": composite_score,
            "regime_key": regime_key,
            "regime_label": regime_label,
            "regime_description": regime_desc,
            "bubble_risk_score": bubble_risk,
            "bubble_risk_label": bubble_label,
            "sub_scores": sub_scores,
            "bubble_components": bubble_components,
            "executive_takeaways": executive_takeaways,
        },
        "market_summary": {
            "ai_composite_1m": r2(ai_1m, 1),
            "ai_composite_3m": r2(ai_3m, 1),
            "ai_composite_1y": r2(ai_1y, 1),
            "ai_composite_ytd": r2(ai_ytd, 1),
            "sp500_1m": r2(sp500_1m, 1),
            "sp500_3m": r2(sp500_3m, 1),
            "sp500_1y": r2(sp500_1y, 1),
            "sp500_ytd": r2(sp500_ytd, 1),
            "alpha_vs_sp500_3m": r2(ai_3m - sp500_3m, 1),
            "alpha_vs_sp500_1y": r2(ai_1y - sp500_1y, 1),
            "breadth_50d_pct": r2(b50_all, 1),
            "breadth_200d_pct": r2(b200_all, 1),
            "median_fwd_pe": r2(med_pe, 1),
            "median_rev_growth_pct": r2(med_rg, 1),
            "median_op_margin_pct": r2(med_om, 1),
            "total_ai_mcap_t_usd": r2(tot_mcap_t, 2),
            "ai_vol_63d": r2(ai_vol63, 1),
            "leading_layer": leading_layer,
            "lagging_layer": lagging_layer,
            "compute_vs_software_1y_spread": r2(comp_vs_soft_spread, 1),
            "rotation_signal": rotation_signal,
        },
        "layers": layer_summaries,
        "tickers": ticker_rows,
        "time_series": time_series,
        "macro_capex": macro_list,
        "bottlenecks": bottlenecks,
        "research_oss": {
            **ax,
            **hf,
            **gh,
        },
        "news": nw,
    }


# =============================================================================
# 5. GOOGLE SHEETS TAB BUILDERS (6 TABS + HEATMAPS + 6 NATIVE CHARTS)
# =============================================================================


def build_executive_summary_tab(payload: dict[str, Any], dest_id: str) -> list[list[Any]]:
    cyc = payload["cycle"]
    mkt = payload["market_summary"]
    ro = payload["research_oss"]
    rows: list[list[Any]] = [
        ["Agent 9 — World AI Trends, Value-Chain Markets & Frontier Intelligence", "", "", "", ""],
        ["SECTION 1: RUN METADATA & CYCLE REGIME SUMMARY", "", "", "", ""],
        ["Metric", "Value", "Benchmark / Status", "Context / Notes", "Source"],
        ["Generated UTC", payload["generated_at"], "Daily Automated Pipeline", "Zero API keys, 100% public feeds", "Agent 9"],
        ["Market As-Of Date", payload["latest_date"], f"{payload['model_info']['n_tickers']} AI Tickers / 6 Layers", "Chain-linked equal-weight layer indices (Base=100 @ 2022-11-30)", "Yahoo Finance"],
        ["World AI Cycle Score (0-100)", cyc["composite_score"], cyc["regime_label"], cyc["regime_description"], "5-Pillar Engine"],
        ["AI Bubble & CapEx Risk (0-100)", cyc["bubble_risk_score"], cyc["bubble_risk_label"], f"Median Fwd P/E {mkt['median_fwd_pe']}x | Compute-Software 1Y Spread {mkt['compute_vs_software_1y_spread']:+.1f}%", "Risk Thermometer"],
        ["AI Composite 3M / 1Y Return (%)", f"{mkt['ai_composite_3m']:+.1f}% / {mkt['ai_composite_1y']:+.1f}%", f"Alpha vs S&P 1Y: {mkt['alpha_vs_sp500_1y']:+.1f}%", f"Breadth: {mkt['breadth_50d_pct']:.0f}% > 50d SMA | {mkt['breadth_200d_pct']:.0f}% > 200d SMA", "AI Composite"],
        ["Leading / Lagging Layer (3M)", f"{mkt['leading_layer']} / {mkt['lagging_layer']}", mkt["rotation_signal"], f"Total Tracked AI Equity Cap: ${mkt['total_ai_mcap_t_usd']:.2f}T", "Value Chain"],
        ["Research & Open-Weight Pulse", f"arXiv 30d: {ro.get('arxiv_30d_papers', 0):,}", f"7d/30d Accel: {ro.get('arxiv_velocity_ratio', 1.0):.2f}x", f"HF Top-40 DL: {ro.get('hf_total_top_downloads', 0)/1e6:.1f}M | GH 30d Active: {ro.get('gh_active_30d_total', 0):,}", "arXiv / HF / GH"],
        ["Destination Google Sheet ID", dest_id or "(set AI_TRENDS_SHEET_ID)", "6 Tabs + Heatmaps + 6 Charts", "Synced with SeanAnalytics Android Tab 5 (AI Trends)", "Google Sheets"],
        [],
        ["SECTION 2: FIVE-PILLAR AI CYCLE SCORECARD", "", "", "", ""],
        ["Pillar", "Score (0-100)", "Weight (%)", "Live Quantitative Telemetry", "Signal"],
    ]
    for p in cyc["sub_scores"]:
        sig = "Strong" if p["score"] >= 68 else ("Constructive" if p["score"] >= 50 else ("Neutral/Soft" if p["score"] >= 35 else "Weak"))
        rows.append([p["label"], p["score"], p["weight_pct"], p["summary"], sig])

    rows.extend([
        [],
        ["SECTION 3: BUBBLE & CAPEX RISK THERMOMETER DECOMPOSITION", "", "", "", ""],
        ["Component", "Current Reading", "Risk Score (0-100)", "Interpretation", "Weight"],
    ])
    w_map = {"valuation_pe": "30%", "roi_lag": "23%", "concentration": "22%", "volatility": "13%", "real_rates": "12%"}
    for c in cyc["bubble_components"]:
        rows.append([c["label"], c["value_display"], c["risk_score"], c["note"], w_map.get(c["key"], "")])

    rows.extend([
        [],
        ["SECTION 4: DAILY EXECUTIVE INTELLIGENCE BRIEF", "", "", "", ""],
        ["Takeaway_#", "Analytical Synthesis", "", "", ""],
    ])
    for i, tk in enumerate(cyc["executive_takeaways"], start=1):
        rows.append([f"Insight {i}", tk, "", "", ""])

    rows.extend([
        [],
        ["SECTION 5: WORKBOOK TAB DIRECTORY", "", "", "", ""],
        ["Tab_Name", "Purpose & Key Contents", "", "", ""],
        ["Executive_Summary", "Composite World AI Cycle Score, Bubble/CapEx Risk Thermometer, 5 Pillars & Daily Executive Brief", "", "", ""],
        ["Visual_Dashboard", "6 native embedded charts (Layer Performance, Cycle Scores, 3M/1Y Returns, Rotation Ratios, arXiv Themes, Bottlenecks)", "", "", ""],
        ["AI_Value_Chain_Markets", "6-Layer Scorecard & full 36-ticker equity/ETF table with returns, breadth, drawdown, volatility & fundamentals", "", "", ""],
        ["AI_Index_TimeSeries", "Weekly historical index levels (Base=100 @ ChatGPT Launch) for all 6 AI layers, S&P 500, RSP & 5 structural ratios", "", "", ""],
        ["Research_and_OpenSource", "arXiv 7-theme share, category velocities, Top 16 Hugging Face trending models (US vs China vs EU) & Top 12 GitHub AI repos", "", "", ""],
        ["Bottlenecks_and_News", "6 Structural AI Bottlenecks, Macro CapEx/Productivity panel & Top 35 live categorized AI news/builder signals", "", "", ""],
    ])
    return mrn.normalize_rect(rows)


def build_value_chain_tab(payload: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["Agent 9 — Global AI Value-Chain Layers & 36-Ticker Quantitative Scorecard", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        ["SECTION 1: SIX AI VALUE-CHAIN LAYERS SUMMARY", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        [
            "Layer", "Tickers", "1W (%)", "1M (%)", "3M (%)", "6M (%)", "1Y (%)", "YTD (%)",
            "Alpha vs S&P 1Y (%)", "Breadth >50d (%)", "Breadth >200d (%)", "Avg 52W DD (%)",
            "Vol 63d (%)", "Median Fwd P/E", "Median Rev Growth (%)",
        ],
    ]
    for lyr in payload["layers"]:
        rows.append([
            lyr["label"], lyr["n_tickers"], lyr["ret_1w"], lyr["ret_1m"], lyr["ret_3m"],
            lyr["ret_6m"], lyr["ret_1y"], lyr["ret_ytd"], lyr["alpha_sp500_1y"],
            lyr["breadth_50d_pct"], lyr["breadth_200d_pct"], lyr["avg_drawdown_52w"],
            lyr["vol_63d"], lyr["median_fwd_pe"], lyr["median_rev_growth_pct"],
        ])

    rows.extend([
        [],
        ["SECTION 2: 36-TICKER AI VALUE-CHAIN EQUITY & ETF SCORECARD", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        [
            "Ticker", "Company / ETF", "Layer", "Price", "1W (%)", "1M (%)", "3M (%)", "1Y (%)",
            "Alpha S&P 1Y (%)", "52W DD (%)", "Vol 63d (%)", ">200d SMA", "Mkt Cap ($B)", "Fwd P/E", "Rev Growth (%)",
        ],
    ])
    for t in payload["tickers"]:
        rows.append([
            t["ticker"], t["name"], t["layer_label"], t["price"], t["ret_1w"], t["ret_1m"],
            t["ret_3m"], t["ret_1y"], t["alpha_sp500_1y"], t["drawdown_52w"], t["vol_63d"],
            "YES" if t["above_200d"] else "NO", t["mcap_b_usd"], t["fwd_pe"], t["rev_growth_pct"],
        ])
    return mrn.normalize_rect(rows)


def build_time_series_df(payload: dict[str, Any]) -> pd.DataFrame:
    ts = payload["time_series"]
    li = ts["layer_indices"]
    rt = ts["ratios"]
    return pd.DataFrame({
        "Date": ts["dates"],
        "AI_Composite": li["ai_composite"],
        "Compute_Silicon": li["compute"],
        "Hyperscalers_Cloud": li["hyperscalers"],
        "Power_DataCenters": li["power_grid"],
        "Software_Enterprise": li["software"],
        "Physical_Robotics": li["robotics"],
        "China_AI_Tech": li["china_ai"],
        "SP500_Index": li["sp500"],
        "SP500_EqualWeight_RSP": li["rsp"],
        "Ratio_Compute_vs_Software": rt["compute_vs_software"],
        "Ratio_Power_vs_SP500": rt["power_vs_sp500"],
        "Ratio_AI_vs_RSP": rt["ai_vs_rsp"],
        "Ratio_US_vs_China_AI": rt["us_vs_china_ai"],
        "Ratio_Robotics_vs_SP500": rt["robotics_vs_sp500"],
    })


def build_research_oss_tab(payload: dict[str, Any]) -> list[list[Any]]:
    ro = payload["research_oss"]
    rows: list[list[Any]] = [
        ["Agent 9 — Frontier Research (arXiv) & Open-Source Ecosystem (Hugging Face + GitHub)", "", "", "", "", "", ""],
        ["SECTION 1: ARXIV FRONTIER RESEARCH THEME DISTRIBUTION", "", "", "", "", "", ""],
        ["Theme", "Sampled Papers", "Share (%)", "", "", "", ""],
    ]
    for th in ro.get("arxiv_themes", []):
        rows.append([th["label"], th["count"], th["share_pct"], "", "", "", ""])

    rows.extend([
        [],
        ["SECTION 2: ARXIV CATEGORY VELOCITY", "", "", "", "", "", ""],
        ["Category", "Domain", "All-Time Papers", "Last 30 Days", "Daily Rate (30d)", "", ""],
    ])
    for cat in ro.get("arxiv_categories", []):
        rows.append([cat["category"], cat["label"], cat["total_papers"], cat["recent_30d"], round(cat["recent_30d"] / 30.0, 1), "", ""])

    rows.extend([
        [],
        ["SECTION 3: GLOBAL OPEN-WEIGHT LAB ORIGIN SHARE (HUGGING FACE TOP-40 TRENDING)", "", "", "", "", "", ""],
        ["Region", "Models in Top 40", "Share (%)", "Leading Organizations", "", "", ""],
    ])
    for reg in ro.get("hf_region_share", []):
        rows.append([reg["region"], reg["count"], reg["share_pct"], reg["top_orgs"], "", "", ""])

    rows.extend([
        [],
        ["SECTION 4: TOP TRENDING OPEN-WEIGHT MODELS (HUGGING FACE LIVE)", "", "", "", "", "", ""],
        ["Model_ID", "Org", "Region", "Task / Pipeline", "Likes", "30d Downloads", "Trending Score"],
    ])
    for m in ro.get("hf_models", []):
        rows.append([m["id"], m["org"], m["region"], m["pipeline_tag"], m["likes"], m["downloads"], m["trending_score"]])

    rows.extend([
        [],
        ["SECTION 5: FAST-RISING AI REPOSITORIES CREATED IN LAST 90 DAYS (GITHUB LIVE)", "", "", "", "", "", ""],
        ["Repository", "Category", "Language", "Stars", "Last Pushed", "Description", "URL"],
    ])
    for g in ro.get("gh_repos", []):
        rows.append([g["full_name"], g["category"], g["language"], g["stars"], g["pushed_at"], g["description"], g["url"]])

    rows.extend([
        [],
        ["SECTION 6: LATEST FRONTIER ARXIV PAPERS", "", "", "", "", "", ""],
        ["Date", "Category", "Theme", "Title", "URL", "", ""],
    ])
    for p in ro.get("arxiv_papers", []):
        rows.append([p["date"], p["category"], p["theme"], p["title"], p["url"], "", ""])

    return mrn.normalize_rect(rows)


def build_bottlenecks_news_tab(payload: dict[str, Any]) -> list[list[Any]]:
    rows: list[list[Any]] = [
        ["Agent 9 — Structural AI Bottlenecks, Macro CapEx & Live Global News Radar", "", "", "", "", ""],
        ["SECTION 1: SIX STRUCTURAL AI BOTTLENECK SCORECARDS", "", "", "", "", ""],
        ["Bottleneck", "Pressure Score (0-100)", "Status", "Live Quantitative Driver", "Structural Diagnosis", ""],
    ]
    for b in payload["bottlenecks"]:
        rows.append([b["label"], b["score"], b["status"], b["driver_metric"], b["diagnosis"], ""])

    rows.extend([
        [],
        ["SECTION 2: MACRO AI CAPEX, PRODUCTIVITY & LIQUIDITY PANEL", "", "", "", "", ""],
        ["Indicator", "Latest Value", "Unit", "YoY / 1Y Change", "As-Of Date", "Signal"],
    ])
    for m in payload["macro_capex"]:
        rows.append([m["label"], m["value"], m["unit"], m["yoy_pct"], m["as_of"], m["signal"]])

    rows.extend([
        [],
        ["SECTION 3: LIVE WORLD AI NEWS & BUILDER SIGNALS", "", "", "", "", ""],
        ["Published", "Source", "Theme", "Polarity", "Headline", "URL"],
    ])
    for n in payload["news"].get("items", []):
        rows.append([n["published_at"], n["source"], n["theme"], n["sentiment"].upper(), n["title"], n["url"]])

    return mrn.normalize_rect(rows)


def build_visual_dashboard_tab(payload: dict[str, Any]) -> tuple[list[list[Any]], dict[str, Any]]:
    """Build compact plotting tables for 6 native charts on Visual_Dashboard."""
    ts_df = build_time_series_df(payload)
    # Keep last 156 weeks (~3Y) in compact dashboard helper tables so charts stay crisp
    ts_tail = ts_df.tail(156).reset_index(drop=True)
    n_ts = len(ts_tail)

    rows: list[list[Any]] = [
        ["Agent 9 — World AI Trends Visual Dashboard (6 Native Charts)", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
        [f"As of {payload['latest_date']} | Regime: {payload['cycle']['regime_label']} (Cycle {payload['cycle']['composite_score']}/100 | Bubble Risk {payload['cycle']['bubble_risk_score']}/100)", "", "", "", "", "", "", "", "", "", "", "", "", "", ""],
    ]
    # Reserve rows 3..64 for 3x2 chart grid, then place clean chart backing tables starting at row 66 (0-indexed 65)
    while len(rows) < 65:
        rows.append([""] * 15)

    meta: dict[str, Any] = {}

    # Table 1: AI Cycle Pillars + Bubble Risk (cols A..B)
    t1_sr = len(rows)
    rows.append(["Pillar_Metric", "Score_0_100"])
    for p in payload["cycle"]["sub_scores"]:
        rows.append([p["label"], p["score"]])
    rows.append(["Composite AI Cycle", payload["cycle"]["composite_score"]])
    rows.append(["Bubble & CapEx Risk", payload["cycle"]["bubble_risk_score"]])
    meta["t1"] = (t1_sr, len(rows))
    rows.append([])

    # Table 2: Layer 3M & 1Y Returns (cols A..C)
    t2_sr = len(rows)
    rows.append(["AI_Layer", "Return_3M_Pct", "Return_1Y_Pct"])
    for lyr in payload["layers"]:
        rows.append([lyr["short_label"], lyr["ret_3m"], lyr["ret_1y"]])
    rows.append(["S&P 500", payload["market_summary"]["sp500_3m"], payload["market_summary"]["sp500_1y"]])
    meta["t2"] = (t2_sr, len(rows))
    rows.append([])

    # Table 3: arXiv Frontier Research Theme Share (cols A..B)
    t3_sr = len(rows)
    rows.append(["Research_Theme", "Share_Pct"])
    for th in payload["research_oss"].get("arxiv_themes", []):
        rows.append([th["label"], th["share_pct"]])
    meta["t3"] = (t3_sr, len(rows))
    rows.append([])

    # Table 4: Structural Bottlenecks (cols A..B)
    t4_sr = len(rows)
    rows.append(["Structural_Bottleneck", "Pressure_Score"])
    for bn in payload["bottlenecks"]:
        rows.append([bn["label"], bn["score"]])
    meta["t4"] = (t4_sr, len(rows))
    rows.append([])

    # Table 5: Time-Series Indices & Ratios (cols A..J)
    t5_sr = len(rows)
    rows.append([
        "Date", "Compute", "Hyperscalers", "Power_Grid", "Software", "Robotics", "China_AI", "SP500",
        "Compute_vs_Soft", "Power_vs_SP500",
    ])
    for _, r in ts_tail.iterrows():
        rows.append([
            r["Date"], r["Compute_Silicon"], r["Hyperscalers_Cloud"], r["Power_DataCenters"],
            r["Software_Enterprise"], r["Physical_Robotics"], r["China_AI_Tech"], r["SP500_Index"],
            r["Ratio_Compute_vs_Software"], r["Ratio_Power_vs_SP500"],
        ])
    meta["t5"] = (t5_sr, len(rows))
    meta["n_ts"] = n_ts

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

    vc = tab_rows_map.get("AI_Value_Chain_Markets", [])
    if vc:
        sec2_idx = next((i for i, r in enumerate(vc) if r and r[0] == "Ticker"), len(vc))
        # Layer 1W..Alpha 1Y returns (rows 3..9, cols C..I)
        add_rg("AI_Value_Chain_Markets", 3, min(9, sec2_idx - 2), 2, 9, -25.0, 0.0, 45.0)
        # Ticker returns (1W..Alpha 1Y, cols E..I)
        if sec2_idx + 1 < len(vc):
            add_rg("AI_Value_Chain_Markets", sec2_idx + 1, len(vc), 4, 9, -30.0, 0.0, 60.0)

    bn = tab_rows_map.get("Bottlenecks_and_News", [])
    if bn:
        add_risk("Bottlenecks_and_News", 3, min(9, len(bn)), 1, 2, 25.0, 55.0, 85.0)

    return rules


def build_chart_specs(meta: dict[str, Any]) -> list[dict[str, Any]]:
    t1_sr, t1_er = meta["t1"]
    t2_sr, t2_er = meta["t2"]
    t3_sr, t3_er = meta["t3"]
    t4_sr, t4_er = meta["t4"]
    t5_sr, t5_er = meta["t5"]

    return [
        # Row 1 Left: 6 AI Layers vs S&P 500 Indexed Performance
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 2, "anchor_col": 0,
            "chart_type": "LINE", "title": "Global AI Value-Chain Indices vs S&P 500 (Base=100 @ ChatGPT Launch)",
            "width": 680, "height": 360, "x_title": "Date", "y_left_title": "Index (Base=100)",
            "domain": {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 1, "ec": 2, "color": "#38BDF8", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 2, "ec": 3, "color": "#F59E0B", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 3, "ec": 4, "color": "#22C55E", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 4, "ec": 5, "color": "#A855F7", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 5, "ec": 6, "color": "#14B8A6", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 6, "ec": 7, "color": "#F43F5E", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 7, "ec": 8, "color": "#94A3B8", "line_width": 2, "dashed": True},
            ],
        },
        # Row 1 Right: Cycle Sub-Scores & Risk
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 2, "anchor_col": 8,
            "chart_type": "BAR", "title": "World AI Cycle Sub-Scores & Bubble Risk (0-100)",
            "width": 620, "height": 360, "x_title": "Score (0-100)",
            "domain": {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t1_sr, "er": t1_er, "sc": 1, "ec": 2, "color": "#1F4E78"},
            ],
        },
        # Row 2 Left: 3M vs 1Y Returns by Layer
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 22, "anchor_col": 0,
            "chart_type": "COLUMN", "title": "AI Value-Chain Returns: 3M vs 1Y (%)",
            "width": 680, "height": 360, "y_left_title": "Return (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t2_sr, "er": t2_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t2_sr, "er": t2_er, "sc": 1, "ec": 2, "color": "#38BDF8"},
                {"tab": "Visual_Dashboard", "sr": t2_sr, "er": t2_er, "sc": 2, "ec": 3, "color": "#1F4E78"},
            ],
        },
        # Row 2 Right: Structural Rotation Ratios (Compute/Software & Power/SP500)
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 22, "anchor_col": 8,
            "chart_type": "LINE", "title": "Structural AI Rotation: Compute/Software & Power/S&P 500",
            "width": 620, "height": 360, "y_left_title": "Relative Index (Base=100)",
            "domain": {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 8, "ec": 9, "color": "#F59E0B", "line_width": 2},
                {"tab": "Visual_Dashboard", "sr": t5_sr, "er": t5_er, "sc": 9, "ec": 10, "color": "#22C55E", "line_width": 2},
            ],
        },
        # Row 3 Left: arXiv Frontier Research Theme Distribution
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 42, "anchor_col": 0,
            "chart_type": "BAR", "title": "arXiv Frontier AI Research Theme Share (%)",
            "width": 680, "height": 360, "x_title": "Share (%)",
            "domain": {"tab": "Visual_Dashboard", "sr": t3_sr, "er": t3_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t3_sr, "er": t3_er, "sc": 1, "ec": 2, "color": "#6366F1"},
            ],
        },
        # Row 3 Right: 6 Structural AI Bottlenecks
        {
            "target_tab": "Visual_Dashboard", "anchor_row": 42, "anchor_col": 8,
            "chart_type": "BAR", "title": "World AI Structural Bottleneck Pressure (0-100)",
            "width": 620, "height": 360, "x_title": "Pressure Score (0-100)",
            "domain": {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 0, "ec": 1},
            "series": [
                {"tab": "Visual_Dashboard", "sr": t4_sr, "er": t4_er, "sc": 1, "ec": 2, "color": "#E11D48"},
            ],
        },
    ]


def publish_agent9_to_sheets(
    dest_id: str,
    tab_specs: list[tuple[str, Path, bool, bool]],
    color_scales: list[dict[str, Any]],
    chart_specs: list[dict[str, Any]],
    backend: str = "auto",
) -> None:
    if not dest_id:
        raise ValueError("Agent 9 destination Google Sheet ID is empty. Pass --dest-id or set AI_TRENDS_SHEET_ID.")
    chosen = mrn.resolve_backend(backend)
    print(f"[6/6] Publishing {len(tab_specs)} Agent 9 tabs + heatmaps + {len(chart_specs)} charts via {chosen} -> {dest_id}", flush=True)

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
# 6. MAIN ORCHESTRATOR
# =============================================================================


def main() -> None:
    parser = argparse.ArgumentParser(description="Agent 9: World AI Trends, Value-Chain Markets & Frontier Intelligence")
    parser.add_argument("--dest-id", default=DEFAULT_DEST_ID, help="Agent 9 Destination Google Sheet ID")
    parser.add_argument("--proc-dir", default=str(BASE_DIR / "data" / "processed"), help="Local Agent 2 CSV directory")
    parser.add_argument("--output-dir", default=str(BASE_DIR / "data" / "ai_trends"), help="Output directory for Agent 9")
    parser.add_argument("--backend", choices=["auto", "webapp", "api", "gsheets"], default="auto")
    parser.add_argument("--skip-fetch", action="store_true", help="Run strictly from cached market/research/news data")
    parser.add_argument("--skip-upload", action="store_true", help="Write local CSVs & JSON without uploading to Sheets")
    parser.add_argument("--sync-android-fallback", action="store_true", help="Copy ai_trends.json into android-app assets")
    args = parser.parse_args()

    out_dir = Path(args.output_dir)
    cache_dir = out_dir / "cache"
    out_dir.mkdir(parents=True, exist_ok=True)
    cache_dir.mkdir(parents=True, exist_ok=True)

    print("[1/6] Loading global AI value-chain prices & ticker fundamentals...", flush=True)
    prices = fetch_market_prices(cache_dir, skip_fetch=args.skip_fetch)
    fundamentals = fetch_ticker_fundamentals(cache_dir, skip_fetch=args.skip_fetch)

    print("[2/6] Loading macro CapEx & productivity context (Agent 2 + FRED)...", flush=True)
    agent2_macro = load_agent2_macro_context(Path(args.proc_dir))
    fred_macro = fetch_fred_ai_macro(cache_dir, skip_fetch=args.skip_fetch)

    print("[3/6] Fetching frontier research (arXiv), open-weight (HF), dev (GitHub) & live news...", flush=True)
    intel = fetch_research_oss_news(cache_dir, skip_fetch=args.skip_fetch)

    print("[4/6] Computing World AI Cycle Score, Bubble/CapEx Risk, Layers, Ratios & Bottlenecks...", flush=True)
    payload = compute_full_ai_analytics(prices, fundamentals, fred_macro, agent2_macro, intel)
    if args.dest_id:
        payload["model_info"]["sheet_id"] = args.dest_id

    print(f"[5/6] Writing 6 CSV tabs & mobile JSON feed to {out_dir}...", flush=True)
    p_exec = out_dir / "Executive_Summary.csv"
    p_dash = out_dir / "Visual_Dashboard.csv"
    p_mkt = out_dir / "AI_Value_Chain_Markets.csv"
    p_ts = out_dir / "AI_Index_TimeSeries.csv"
    p_res = out_dir / "Research_and_OpenSource.csv"
    p_bn = out_dir / "Bottlenecks_and_News.csv"
    p_json = out_dir / "ai_trends.json"

    exec_rows = build_executive_summary_tab(payload, args.dest_id)
    dash_rows, dash_meta = build_visual_dashboard_tab(payload)
    mkt_rows = build_value_chain_tab(payload)
    ts_df = build_time_series_df(payload)
    res_rows = build_research_oss_tab(payload)
    bn_rows = build_bottlenecks_news_tab(payload)

    mrn.save_rows_csv(exec_rows, p_exec)
    mrn.save_rows_csv(dash_rows, p_dash)
    mrn.save_rows_csv(mkt_rows, p_mkt)
    mrn.save_clean_csv(ts_df, p_ts, decimals=2)
    mrn.save_rows_csv(res_rows, p_res)
    mrn.save_rows_csv(bn_rows, p_bn)

    p_json.write_text(json.dumps(payload, separators=(",", ":")), encoding="utf-8")

    if args.sync_android_fallback:
        fb_path = BASE_DIR / "android-app" / "app" / "src" / "main" / "assets" / "ai_trends_fallback.json"
        fb_path.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(p_json, fb_path)
        print(f"  Synced bundled Android fallback asset -> {fb_path} ({fb_path.stat().st_size / 1024:.1f} KB)", flush=True)

    tab_specs: list[tuple[str, Path, bool, bool]] = [
        ("Executive_Summary", p_exec, False, True),
        ("Visual_Dashboard", p_dash, False, False),
        ("AI_Value_Chain_Markets", p_mkt, True, True),
        ("AI_Index_TimeSeries", p_ts, True, False),
        ("Research_and_OpenSource", p_res, False, True),
        ("Bottlenecks_and_News", p_bn, False, True),
    ]

    tab_rows_map: dict[str, list[list[str]]] = {}
    print("\n=== AGENT 9 (WORLD AI TRENDS & INTELLIGENCE) SUMMARY ===", flush=True)
    for tname, path, _, _ in tab_specs:
        with path.open("r", encoding="utf-8", newline="") as f:
            r_all = list(csv.reader(f))
        tab_rows_map[tname] = r_all
        print(f"  - {tname:26s}: {len(r_all):4d} rows x {max((len(r) for r in r_all), default=0):2d} cols", flush=True)
    cyc = payload["cycle"]
    mkt = payload["market_summary"]
    print(f"  - Mobile JSON feed          : {p_json.stat().st_size / 1024:.1f} KB", flush=True)
    print(f"  - World AI Cycle Score      : {cyc['composite_score']:.1f}/100 ({cyc['regime_label']})", flush=True)
    print(f"  - Bubble & CapEx Risk       : {cyc['bubble_risk_score']:.1f}/100 ({cyc['bubble_risk_label']})", flush=True)
    print(f"  - AI Composite 3M / 1Y      : {mkt['ai_composite_3m']:+.1f}% / {mkt['ai_composite_1y']:+.1f}% (Alpha vs S&P 1Y: {mkt['alpha_vs_sp500_1y']:+.1f}%)", flush=True)
    print(f"  - Leading / Lagging Layer   : {mkt['leading_layer']} / {mkt['lagging_layer']} | {mkt['rotation_signal']}", flush=True)

    if not args.skip_upload:
        if not args.dest_id:
            print("[6/6] Skipping Google Sheets upload: AI_TRENDS_SHEET_ID not configured yet.", flush=True)
        else:
            color_scales = build_color_scale_specs(tab_rows_map)
            chart_specs = build_chart_specs(dash_meta)
            publish_agent9_to_sheets(args.dest_id, tab_specs, color_scales, chart_specs, backend=args.backend)
            print(f"Successfully published Agent 9 (6 tabs + heatmaps + 6 charts) to Google Sheet: {args.dest_id}", flush=True)
    else:
        print("[6/6] --skip-upload specified; local CSVs & JSON written without Google Sheets upload.", flush=True)


if __name__ == "__main__":
    main()
