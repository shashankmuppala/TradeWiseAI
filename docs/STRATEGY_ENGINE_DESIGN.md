# Strategy Engine Design

## 1. Principles

- Strategies are **deterministic** functions of stored data, configuration, and the decision time. The same inputs always produce the same output.
- Each style (long-term, swing, intraday) has an independent engine with its own rules, data intervals, and holding assumptions.
- Every result is either a `TradeProposal` or a `NoTrade` with reason codes. `NO_TRADE` is a first-class, expected outcome.
- Strategies propose; the risk engine decides. A proposal becomes a recommendation only with an approved `RiskDecision`.
- The rule sets below are **initial hypotheses**. They are common technical-analysis setups, not proven edges for Indian equities. Each must earn trust through backtesting and paper tracking (see [BACKTESTING_DESIGN.md](BACKTESTING_DESIGN.md)).
- Initial scope is **long-only** for swing and long-term (cash-market shorts cannot be held overnight). Intraday shorting is a configurable option introduced after long-side intraday rules are validated.
- **The intraday engine (§8) is deferred to Phase 13.** Its design is kept here so the strategy core supports it, but it is not built in Phases 1–12.

## 2. Pipeline

```mermaid
flowchart TD
  Start["Scan request: style and asOf"] --> Universe[Universe filter]
  Universe --> Gate[Data quality and freshness gate]
  Gate -->|fail| NT1["NO_TRADE DATA_x"]
  Gate --> Regime[Market regime filter]
  Regime -->|unfavourable| NT2[NO_TRADE MARKET_REGIME]
  Regime --> Analyse["Compute indicators, patterns, structure"]
  Analyse --> Fund["Fundamental filter, long-term only"]
  Fund -->|fail| NT3[NO_TRADE FUNDAMENTALS]
  Fund --> Setup[Setup detection]
  Setup -->|no setup| NT4[NO_TRADE NO_SETUP]
  Setup --> Levels["Entry, stop, targets"]
  Levels --> Score[Explainable score]
  Score -->|below threshold| NT5[NO_TRADE LOW_SCORE]
  Score --> Risk[Risk engine validation]
  Risk -->|reject| NT6["NO_TRADE RISK_x"]
  Risk --> Rank[Rank and persist recommendation]
```

## 3. Core model

| Type | Purpose |
| --- | --- |
| `StrategyEngine` | Interface: `StrategyResult evaluate(StrategyContext ctx)` |
| `StrategyContext` | Instrument, adjusted bar series per interval (only bars closed at or before `asOf`), indicators, patterns, structure, fundamentals (point-in-time), market regime, `asOf` |
| `Rule` | Predicate over context returning `RuleResult(passed, code, observed, threshold)`; composable with `and`, `or`, `not` |
| `RuleSet` | Named groups: `filters`, `setup`, `confirmation`, `invalidation` |
| `LevelCalculator` | Entry, stop, target strategy per setup |
| `Scorer` | Weighted factors → 0–100 with breakdown |
| `TradeProposal` | Side, entry (type, price or zone), stop, targets, setup code, score, reasons, risks, validity window, inputs snapshot |
| `NoTrade` | Reason codes, observed values, inputs snapshot |
| `StrategyVersion` | Immutable config: rules, thresholds, weights, intervals; hashed |

Configuration is JSON stored in `strat.strategy_version.config`, validated against a schema on creation. Example (swing, abridged):

```json
{
  "intervals": { "primary": "1d", "timing": "1h" },
  "filters": {
    "minAvgTradedValueCr": 50,
    "minPrice": 50,
    "maxAtrPct": 6.0
  },
  "setup": {
    "type": "PULLBACK_IN_UPTREND",
    "emaFast": 20, "emaMid": 50, "emaSlow": 200,
    "adxMin": 20,
    "rsiPullbackRange": [40, 55],
    "maxDistanceFromEmaFastAtr": 0.5
  },
  "confirmation": { "requireBullishCandle": true, "minRelativeVolume": 1.0 },
  "levels": {
    "entry": "STOP_ABOVE_SIGNAL_HIGH",
    "stop": { "method": "MIN_OF", "swingLowBufferAtr": 0.25, "atrMultiple": 1.5 },
    "targets": { "rMultiples": [2.0, 3.0], "capAtResistance": true }
  },
  "scoring": {
    "weights": { "trend": 0.25, "momentum": 0.15, "pattern": 0.15, "volume": 0.15, "rrQuality": 0.15, "relativeStrength": 0.15 },
    "minScore": 60
  },
  "validityBars": 3
}
```

## 4. Shared analysis inputs

### 4.1 Indicators

| Indicator | Default parameters | Implementation |
| --- | --- | --- |
| SMA | 20, 50, 200 | ta4j `SMAIndicator` |
| EMA | 9, 20, 50, 200 | ta4j `EMAIndicator` |
| RSI | 14 (Wilder) | ta4j `RSIIndicator` |
| MACD | 12, 26, signal 9 | ta4j `MACDIndicator` + EMA signal |
| Bollinger | 20, 2σ | ta4j Bollinger indicators |
| ATR | 14 (Wilder) | ta4j `ATRIndicator` |
| ADX, +DI, −DI | 14 | ta4j ADX family |
| VWAP | Session-anchored, resets 09:15 IST | Custom (ta4j VWAP is rolling; session reset needed) |
| Relative volume | Volume / SMA(volume, 20) | Custom |
| Relative strength vs NIFTY | Ratio of 63-day returns | Custom |

### 4.2 Market structure

- **Swing high/low**: bar *i* is a swing high if its high is the maximum of bars *i−k … i+k* (default *k* = 3 daily, 5 intraday). It is only **confirmed** at bar *i+k*; before that it cannot be used. This removes the repaint bias common in pivot detection.
- **HH/HL/LH/LL**: comparison of consecutive confirmed swings.
- **Trend classification**: `UP` if HH+HL sequence and price above EMA50 and EMA50 slope > 0; `DOWN` symmetrical; else `RANGE`. ADX < 20 forces `RANGE` regardless.
- **Support/resistance zones**: cluster confirmed swing prices within 0.5 × ATR; zone strength = touches, recency, volume at touches. Only swings confirmed before `asOf` contribute.
- **Fibonacci retracements**: 38.2%, 50%, 61.8% between the latest confirmed swing low and swing high of the active leg.
- **Breakout**: close above resistance zone top by ≥ 0.2 × ATR, relative volume ≥ 1.5, and range of breakout bar ≥ 1 × ATR. **Breakdown** symmetrical.
- **Failed breakout**: close back inside the zone within 3 bars; recorded and penalized in future scoring for that level.

### 4.3 Candlestick patterns

All patterns use body = |close − open|, range = high − low, upper/lower shadow. Thresholds are configurable; defaults below.

| Pattern | Geometry | Context required | Confirmation |
| --- | --- | --- | --- |
| Hammer | Lower shadow ≥ 2 × body, upper shadow ≤ 0.3 × body, body in upper third | Prior decline (close below EMA20, 3 of last 5 closes lower) | Next bar closes above hammer high |
| Shooting Star | Upper shadow ≥ 2 × body, lower shadow ≤ 0.3 × body, body in lower third | Prior advance | Next bar closes below low |
| Doji | Body ≤ 0.1 × range | Meaningful only at S/R or after extended move | Direction of next close; standalone = indecision only |
| Bullish Engulfing | Bearish bar then bullish bar whose body engulfs prior body | Prior decline or at support | Next bar holds above engulfing midpoint |
| Bearish Engulfing | Mirror | Prior advance or at resistance | Mirror |
| Morning Star | Long bearish, small body (gap or not, Indian equities often lack gaps), long bullish closing above first bar midpoint | Prior decline | Third bar itself; optional next bar follow-through |
| Evening Star | Mirror | Prior advance | Mirror |
| Marubozu | Body ≥ 0.9 × range | Trend continuation context | Follow-through not required; scored as momentum |

Each detection is stored with state `UNCONFIRMED`, `CONFIRMED`, or `FAILED`. Strategies use only confirmed patterns for setups; unconfirmed patterns may be displayed but contribute zero score. Minimum range filter: patterns on bars with range < 0.5 × ATR are ignored as noise.

## 5. Market regime filters

| Style | Regime rule (defaults) | Effect when failing |
| --- | --- | --- |
| Long-term | NIFTY 50 above SMA200 or within 5% below it | Scores reduced; new entries require higher score (75) |
| Swing | NIFTY 50 above EMA50 and breadth (members above EMA50) ≥ 40% | Market-wide NO TRADE for new longs |
| Intraday | NIFTY 50 first 15-minute range not extreme (≤ 1.5 × average), India VIX under configured ceiling if available | Market-wide NO TRADE |

## 6. Long-term investment engine

- Data: adjusted daily and weekly bars; fundamentals (when a source exists).
- Universe filter: listed ≥ 3 years, average traded value ≥ ₹25 crore/day.
- Fundamental filter (Phase 11+): revenue CAGR 3y ≥ 10%, profit CAGR 3y ≥ 10%, ROE ≥ 15%, ROCE ≥ 15%, debt-to-equity ≤ 1 (non-financials), positive operating cash flow in ≥ 4 of 5 years, promoter pledge ≤ 10%, P/E not above 1.5 × own 5-year median. Banks and NBFCs use a separate rule set (ROA, NIM, GNPA, CAR) because debt-to-equity is not meaningful for them.
- Until fundamentals are available: the engine runs in `TECHNICAL_ONLY` mode, labels every result as such, and caps the score at 60 so it cannot rank as a high-conviction investment.
- Technical setups:
  1. Accumulation zone: weekly uptrend (price above 40-week SMA, rising), daily pullback to 50-day/200-day support zone, RSI(14, daily) 35–50.
  2. Base breakout: weekly close above a 6–12 month range with relative volume ≥ 1.5.
- Levels: entry zone around support; stop below weekly swing low or 2.5 × weekly ATR; target from measured move or 3R minimum, reviewed quarterly.
- Exit/hold signals: weekly close below 40-week SMA, fundamental deterioration (two consecutive quarters of declining profit), or thesis invalidation.

## 7. Swing engine

- Data: adjusted daily bars; 1h bars for entry timing.
- Universe filter: average traded value ≥ ₹50 crore/day, price ≥ ₹50, ATR% between 1% and 6%, no results announcement within 3 trading days (when the event calendar is available; otherwise flagged as a risk).
- Setups:
  1. **Pullback in uptrend**: trend `UP`, ADX ≥ 20, price within 0.5 × ATR of EMA20 or a Fibonacci 38.2–61.8% zone, RSI 40–55, confirmed bullish pattern or close above prior bar high.
  2. **Breakout**: close above a resistance zone with ≥ 2 touches over ≥ 20 bars, breakout rules from §4.2, RSI < 75.
- Levels: entry stop-above signal bar high; stop = lower of swing low − 0.25 × ATR and entry − 1.5 × ATR, but at least 1 × ATR away; target 1 = 2R capped at next resistance (if cap makes R:R < minimum, NO TRADE); target 2 = 3R.
- Validity: 3 bars; if entry is not triggered, the recommendation expires.
- Exit rules for tracking: stop, target, close below EMA50, or 15 trading days elapsed.

## 8. Intraday engine

- Data: 1m and 5m bars from the live feed; daily bars for context. Requires live data freshness ≤ 2 intervals.
- Universe filter: average traded value ≥ ₹100 crore/day, F&O-eligible stocks preferred for liquidity, no circuit limit within 2%.
- Time windows: no new entries before 09:30 IST or after 14:30 IST; all positions considered closed by 15:15 IST.
- Setups:
  1. **Opening range breakout (ORB)**: 15-minute opening range; 5m close above range high with relative volume ≥ 1.5, price above session VWAP, daily trend not `DOWN`.
  2. **VWAP pullback**: trend day (price above VWAP for ≥ 60% of session bars), pullback to VWAP ± 0.2 × 5m ATR, bullish confirmation bar.
- Levels: entry above trigger bar; stop below opening range low or VWAP − 1 × 5m ATR, whichever is tighter but ≥ 0.75 × 5m ATR; target 1.5R minimum, 2R second; time stop at 15:15.
- Daily loss limit from the risk engine applies; after limit, NO TRADE for the rest of the day.
- Known limitation: 1-minute bars from broker APIs approximate exchange data; slippage assumptions for intraday are higher (see backtesting).

## 9. Exit and SELL signals

For the paper portfolio and tracked recommendations, the engine produces `SELL_EXIT` signals when: stop or target is hit, invalidation rule fires (for example close below EMA50 for swing), time stop elapses, or a bearish confirmed pattern appears at resistance for an open position. These are exit signals for existing positions only.

## 10. Scoring

Score = Σ (factor score × weight) where each factor score is 0–100.

| Factor | Example calculation |
| --- | --- |
| Trend alignment | 100 if daily and weekly `UP` and EMA stack bullish; 60 if daily only; 0 otherwise |
| Momentum | RSI position within setup range, MACD histogram slope |
| Pattern quality | Confirmed pattern at a strong S/R zone = 100; confirmed elsewhere = 60; none = 0 |
| Volume | Relative volume mapped 0.8→0, 1.5→70, 2.5→100 |
| R:R quality | 2R→50, 3R→80, ≥ 4R→100 (to nearest structural target) |
| Relative strength | Percentile of 63-day return versus universe |
| Fundamentals (long-term) | Composite of growth, quality, valuation; `UNAVAILABLE` when no data |

The breakdown is stored and shown. Weights are part of the strategy version. Scores are relative rankings, **not probabilities of success**; the UI says so. Once enough tracked outcomes exist, a calibration report shows realized hit rate by score bucket.

## 11. Ranking

Within a style: sort approved proposals by score, then by R:R, then by liquidity. Diversification rule: at most 2 recommendations per sector in the top list. Cross-style "top opportunities" shows the top 3 from each style rather than mixing scores across styles, because scores from different engines are not comparable.

## 12. NO TRADE reason codes

| Code | Meaning |
| --- | --- |
| `DATA_GAP`, `DATA_STALE`, `DATA_QUALITY_BLOCK` | Data not fit for analysis |
| `PROVIDER_UNAVAILABLE` | No data source available |
| `MARKET_REGIME` | Market-level filter failed |
| `FILTER_LIQUIDITY`, `FILTER_PRICE`, `FILTER_VOLATILITY` | Universe filter failed |
| `FUNDAMENTALS_FAIL`, `FUNDAMENTALS_UNAVAILABLE` | Long-term only |
| `NO_SETUP` | No setup conditions met |
| `UNCONFIRMED_SIGNAL` | Pattern or breakout not yet confirmed |
| `LOW_SCORE` | Below the version's minimum score |
| `TARGET_BLOCKED` | Nearest resistance makes R:R below minimum |
| `EVENT_RISK` | Results or major event within holding window |
| `OUTSIDE_TIME_WINDOW` | Intraday entry window closed |
| `RISK_*` | Any risk engine rejection (see risk design) |

## 13. Reasons and risks text

Reasons and risks are generated from codes using templates with stored values, for example `EMA_STACK_BULLISH: "EMA20 (1598.2) > EMA50 (1561.0) > EMA200 (1490.4) on daily"`. This deterministic text is always shown; optional AI explanations are layered on top and never replace it.

Standard risk codes: `EVENT_RISK`, `HIGH_VOLATILITY`, `LOW_LIQUIDITY`, `NEAR_RESISTANCE`, `COUNTER_TREND_MARKET`, `GAP_RISK_OVERNIGHT`, `SECTOR_CONCENTRATION`, `TECHNICAL_ONLY_NO_FUNDAMENTALS`, `SURVIVORSHIP_LIMITED_VALIDATION`, `STRATEGY_NOT_YET_VALIDATED`.

## 14. Versioning and change control

- Any change to rules, thresholds, or weights creates a new `strategy_version` (semver: major for rule changes, minor for thresholds, patch for text).
- A version must have a backtest run on record before activation (warning, not a block, during early phases; block after Phase 6).
- Each recommendation stores `strategy_version_id`, `config_hash`, and engine `code_version` (git commit).

## 15. False-signal controls

- Confirmed-only patterns and swings.
- Volume and ATR filters on breakouts.
- Market regime filter.
- Minimum bar range for patterns.
- Failed-breakout memory per level.
- Event-risk exclusion.
- Validity expiry so stale setups are not acted on.
- Calibration reports to detect when high scores stop meaning anything.
