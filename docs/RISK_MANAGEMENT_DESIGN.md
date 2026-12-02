# Risk Management Design

## 1. Role

The risk engine is the final authority on whether a strategy proposal becomes an actionable recommendation and how large it may be. It is:

- **Deterministic**: pure functions of the proposal, the active risk policy version, portfolio state, and market data.
- **Independent**: it does not read strategy prose, scores, or AI output. A high score cannot override a failed check.
- **Shared**: live scans, paper trading, and backtests call the same `RiskEngine`.
- **Auditable**: each check is stored with observed value, limit, and result.

The engine sizes and validates **paper** and **advisory** positions only. It never sends orders.

## 2. Interfaces

| Type | Responsibility |
| --- | --- |
| `RiskEngine` | `RiskDecision evaluate(TradeProposal p, PortfolioState s, MarketContext m, RiskPolicy policy)` |
| `RiskPolicy` | Immutable versioned limits (see §3) |
| `RiskCheck` | One check: `CheckResult apply(...)` returning code, passed, observed, limit, and an optional size cap |
| `PositionSizer` | Strategy pattern: fixed-fractional (default), volatility-scaled |
| `PortfolioState` | Capital, cash, open paper positions, today's realized/unrealized P&L, peak equity, sector exposure |
| `RiskDecision` | `approved`, final quantity, risk amount, position value, list of `CheckResult` |

Checks run as a chain. Checks that only cap size (exposure, liquidity) reduce quantity; checks that fail outright reject. If the capped quantity falls below `minQty` or drops the risk below a meaningful level, the proposal is rejected with the capping reason.

## 3. Policy parameters (defaults)

Defaults are conservative starting points for the user to review, not recommendations of what is right for their finances.

| Parameter | Default | Range allowed |
| --- | --- | --- |
| `capital` | ₹5,00,000 (paper) | > 0 |
| `riskPerTradePct` | 1.0% | 0.25–2.0% |
| `maxDailyLossPct` (intraday) | 2.0% | 0.5–5% |
| `maxOpenRiskPct` (sum of open risk to stops) | 6.0% | 1–10% |
| `maxPositionPct` (per stock value) | 20% | 5–50% |
| `maxSectorPct` | 35% | 10–60% |
| `maxGrossExposurePct` | 100% (no leverage) | ≤ 100% |
| `maxConcurrentPositions` | swing 6, intraday 3, long-term 15 | |
| `minRiskReward` | long-term 2.0, swing 2.0, intraday 1.5 | ≥ 1.0 |
| `minStopAtrMultiple` | long-term 1.5 (weekly), swing 1.0, intraday 0.75 (5m) | |
| `maxStopPct` | long-term 15%, swing 8%, intraday 1.5% | |
| `maxAtrPct` | swing 6%, intraday 4% (daily ATR%) | |
| `minAvgTradedValueCr` | long-term 25, swing 50, intraday 100 | |
| `maxPctOfAdv` | 1% of 20-day average daily volume | |
| `maxDrawdownPct` (paper equity from peak) | 15% → pause new entries | 5–30% |
| `drawdownScaleSteps` | at 8% drawdown halve risk per trade | |
| `cooldownAfterConsecutiveLosses` | 3 losses in a style → next day NO TRADE for that style | |

## 4. Position sizing

### 4.1 Fixed-fractional (default)

```
riskAmount    = capital × riskPerTradePct × drawdownScale
perShareRisk  = |entry − stop| + estimatedCostsPerShare + estimatedSlippagePerShare
qty           = floor(riskAmount / perShareRisk)
```

Costs and slippage come from the same cost schedule and slippage model used in backtests, so the real loss at the stop stays close to `riskAmount`.

### 4.2 Volatility-scaled (optional)

`riskAmount` is scaled by `targetAtrPct / instrumentAtrPct`, clamped to [0.5, 1.0], so very volatile stocks get smaller allocations even when stops are wider.

### 4.3 Caps applied after sizing

```
qty = min(qty,
          floor(capital × maxPositionPct / entry),
          floor((capital × maxSectorPct − sectorExposure) / entry),
          floor(cash / entry),
          floor(adv20 × maxPctOfAdv))
```

### 4.4 Worked example

Capital ₹5,00,000, risk 1%, swing proposal on INFY: entry ₹1,612.40, stop ₹1,571.80.

| Step | Value |
| --- | --- |
| Risk amount | ₹5,000 |
| Per-share risk | ₹40.60 + ~₹0.45 costs and slippage ≈ ₹41.05 |
| Raw quantity | floor(5,000 / 41.05) = 121 |
| Position value at 121 | ≈ ₹1,95,100 (39% of capital) |
| `maxPositionPct` 20% cap | floor(1,00,000 / 1,612.40) = 62 |
| Final quantity | 62, actual risk ≈ ₹2,545 (0.51%) |

The decision records that the exposure cap, not the risk-per-trade rule, set the size.

## 5. Checks

| Code | Rule | Type |
| --- | --- | --- |
| `RISK_STOP_MISSING` | Proposal has no stop | Reject |
| `RISK_STOP_SIDE` | Stop on wrong side of entry | Reject |
| `RISK_STOP_TOO_TIGHT` | `|entry − stop| < minStopAtrMultiple × ATR` (stop inside normal noise) | Reject |
| `RISK_STOP_TOO_WIDE` | Stop distance > `maxStopPct` | Reject |
| `RISK_MIN_RR` | `(target1 − entry) / (entry − stop)` after costs < `minRiskReward` | Reject |
| `RISK_VOLATILITY` | ATR% > `maxAtrPct` | Reject |
| `RISK_LIQUIDITY` | Average traded value < minimum | Reject |
| `RISK_ADV_CAP` | Quantity > `maxPctOfAdv` of ADV | Cap |
| `RISK_POSITION_CAP` | Position value > `maxPositionPct` | Cap |
| `RISK_SECTOR_CAP` | Sector exposure after trade > `maxSectorPct` | Cap |
| `RISK_GROSS_EXPOSURE` | Gross exposure after trade > limit | Cap/Reject |
| `RISK_OPEN_RISK` | Sum of open risk + new risk > `maxOpenRiskPct` | Reject |
| `RISK_MAX_POSITIONS` | Concurrent positions at limit for style | Reject |
| `RISK_DAILY_LOSS` | Today's intraday realized + open loss ≥ `maxDailyLossPct` | Reject (all intraday for rest of day) |
| `RISK_DRAWDOWN_PAUSE` | Paper equity drawdown ≥ `maxDrawdownPct` | Reject (all new entries) |
| `RISK_COOLDOWN` | Consecutive-loss cooldown active | Reject |
| `RISK_DUPLICATE` | Open position or active recommendation for same instrument and style | Reject |
| `RISK_CIRCUIT_PROXIMITY` | Price within 2% of circuit limit | Reject |
| `RISK_MIN_QTY` | Final quantity < 1 or risk amount < ₹500 | Reject |
| `RISK_DATA_FRESHNESS` | Prices used for sizing older than freshness limit | Reject |

## 6. Volatility-based controls

- ATR-relative stop floor (`RISK_STOP_TOO_TIGHT`) prevents stops within normal daily noise.
- ATR% ceiling filters erratic stocks.
- Optional volatility scaling of risk amount.
- Market volatility gate: if NIFTY daily ATR% exceeds its 1-year 90th percentile, risk per trade is halved for new swing entries.
- Overnight gap risk is flagged on swing and long-term recommendations; the stop cannot protect against gaps, and the UI states that losses can exceed planned risk.

## 7. Portfolio-level limits

```mermaid
flowchart LR
  Proposal --> PerTrade[Per-trade checks]
  PerTrade --> Size[Size and caps]
  Size --> Portfolio["Portfolio checks: open risk, exposure, sector, positions"]
  Portfolio --> Session["Session checks: daily loss, cooldown"]
  Session --> Equity["Equity checks: drawdown pause"]
  Equity --> Decision[RiskDecision]
```

- Daily loss and drawdown are computed from the **paper portfolio**. The system has no visibility into the user's real broker account (no portfolio APIs are used) and states this in the UI. An optional manual "real exposure" input can be added later if the user wants limits applied to real holdings.
- Drawdown pause stays in effect until the user acknowledges it in the UI and either equity recovers above the threshold or a new policy version is activated. Both actions are audit logged.

## 8. Independence from AI and strategy text

- `risk` package has no dependency on `ai` or on reason/risk text types (ArchUnit rule).
- AI explanations are generated after the decision is persisted and cannot be written back to `risk_decision` or `recommendation` (database permissions: the AI writer can only insert into `rec.explanation`).
- If an explanation mentions any number not present in the snapshot, the grounding validator rejects it.

## 9. Policy versioning

- `risk_policy_version` rows are immutable once used.
- Policy changes are audit events showing old and new values.
- Every decision references the policy version, so historical recommendations can be re-evaluated under the original rules.

## 10. Testing

- Property-based tests: quantity never makes risk exceed `riskAmount`; quantity never exceeds any cap; rejected proposals always carry at least one failed check.
- Table-driven tests for each check boundary (exactly at limit, just above, just below).
- Scenario tests: daily loss hit mid-session blocks later intraday proposals; drawdown pause blocks all styles.
- Shared fixtures between live and backtest to prove the same decisions.

## 11. Limits of what risk management can do

Risk controls bound the planned loss per trade and the exposure of a simulated portfolio. They do not prevent gaps through stops, slippage in fast markets, correlated losses across positions, or a strategy with negative expectancy losing money slowly within limits. Those risks are reported, measured in backtests and paper tracking, and stated in the UI.
