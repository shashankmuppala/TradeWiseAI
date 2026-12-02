# Backtesting Design

## 1. Purpose and honest framing

The backtesting engine answers one question: **how would a specific, versioned strategy and risk policy have behaved on past data, after realistic costs, without using information that was not available at the time?**

A good backtest is necessary evidence but not sufficient. Past performance on a small universe over a few years can be luck, regime-specific, or overfit. Promotion of a strategy to "trusted for further paper tracking" requires the out-of-sample and walk-forward criteria in §9, and even then the strategy remains a hypothesis.

## 2. Architecture

```mermaid
flowchart LR
  Config["Run config: strategy version, risk policy, cost schedule, slippage, universe, dates"] --> Loader[Point-in-time data loader]
  Loader --> Clock[SimulationClock]
  Clock --> Loop[Event loop per bar close]
  Loop --> Strat[StrategyEngine same as live]
  Strat --> Risk[RiskEngine same as live]
  Risk --> Sim[Fill simulator]
  Sim --> Cost[Cost and slippage]
  Cost --> Book[Simulated portfolio]
  Book --> Loop
  Book --> Metrics[Metrics and reports]
```

- **Event-driven, bar-by-bar.** At each bar close the clock advances; the strategy sees only bars with `bar_time + interval ≤ now`.
- **Same code as live.** The scan pipeline is a template; backtest supplies `SimulationClock` and a historical `BarSource`; live supplies the wall clock and the live store.
- **Deterministic.** Same config and data snapshot hash → identical results (tested).
- ta4j's `BarSeriesManager` may be used for quick single-instrument experiments, but official runs go through the shared engine so risk and portfolio limits apply.

## 3. Fill simulation

| Order intent | Fill rule |
| --- | --- |
| `STOP_ABOVE` entry | Fills at max(trigger, next bar open) if next bar high ≥ trigger; gaps through trigger fill at open |
| `LIMIT` / zone entry | Fills at min(limit, open) if next bar low ≤ limit |
| Stop-loss exit | Fills at min(stop, open) if bar low ≤ stop (gap-downs fill at open, worse than stop) |
| Target exit | Fills at target if bar high ≥ target; no improvement on gap-ups beyond open |
| Stop and target in same bar | Assume **stop first** (conservative) unless a finer interval is available to resolve order |
| Intraday time stop | Exit at 15:15 bar open |
| Expiry | Unfilled entries cancel after `validityBars` |

Signals generated at bar *t*'s close are never filled at bar *t*'s close. They act from bar *t+1*.

Circuit-limit bars (open = high = low = close at a limit) are treated as no-fill for the side blocked by the circuit.

## 4. Transaction costs (Indian equity)

Costs come from a versioned `cost_schedule_version`. Values below are **illustrative defaults for a discount broker as understood at planning time; the user must verify them against the current broker contract note and exchange circulars before trusting any result.** Each run stores which schedule was used, and reports show `verifiedByUser`.

| Component | Delivery (swing, long-term) | Intraday |
| --- | --- | --- |
| Brokerage | ₹0 (many discount brokers) | min(₹20, 0.03%) per executed order |
| STT | 0.1% on buy and sell value | 0.025% on sell value |
| Exchange transaction charge | ~0.003% of turnover (NSE; BSE differs) | same |
| SEBI turnover fee | ₹10 per crore | same |
| GST | 18% on brokerage + exchange + SEBI fees | same |
| Stamp duty | 0.015% on buy value | 0.003% on buy value |
| DP charge | ~₹13–16 + GST per scrip per sell day | none |

The `IndianEquityChargeCalculator` produces a per-component breakdown per fill, stored in `backtest_trade.charges`.

### Taxes

Taxes depend on the user's total income and holding period and are not deducted from strategy P&L by default. Reports show an **indicative** post-tax estimate using configurable rates (for example short-term capital gains 20%, long-term capital gains 12.5% above the annual exemption, intraday as speculative business income at slab rate). These are labelled indicative and must be confirmed with a tax professional.

## 5. Slippage

| Model | Formula | Default use |
| --- | --- | --- |
| Fixed bps | price × bps / 10,000 per side | Long-term: 5 bps |
| ATR fraction | k × ATR of the fill interval | Swing: 0.05 × daily ATR |
| Liquidity-scaled | bps scaled by order value / average traded value | Intraday: base 5 bps, scaled up for less liquid names |
| Gap model | Stops fill at open when gapped | Always on |

Every report includes a **slippage sensitivity table** (results at 0.5×, 1×, 2×, 3× the default). A strategy whose edge disappears at 2× slippage is flagged `FRAGILE_TO_COSTS`.

## 6. Metrics

| Metric | Definition |
| --- | --- |
| Total trades | Count of closed trades |
| Win rate | Winning trades / total |
| Average win, average loss | In ₹ and in R multiples |
| Expectancy | Mean net R per trade |
| Profit factor | Gross profit / gross loss (net of costs) |
| Net return, CAGR | On starting capital |
| Max drawdown | Largest peak-to-trough equity decline, % and duration |
| Sharpe ratio | Annualized mean daily excess return / std dev, risk-free rate configurable (default 6.5% p.a., user-verify) |
| Sortino ratio | Downside deviation version |
| Calmar ratio | CAGR / max drawdown |
| Exposure | % of time capital is invested |
| Turnover and total costs | Costs as % of gross profit |
| Benchmark comparison | Versus NIFTY 50 buy-and-hold (total return where available) over the same period |
| Trade distribution | Histogram of R multiples; longest losing streak |
| Statistical confidence | Bootstrap 95% interval for expectancy; warning if trades < 100 |

## 7. Bias controls

### 7.1 Look-ahead bias

- `SimulationClock` is the only time source; the data loader rejects queries for bars after `now`.
- Indicators are computed incrementally or on series truncated at `now`. A test runs every indicator on a full series and on a truncated series and asserts identical values at the truncation point (causality test).
- Swing points and patterns are only usable after confirmation bars close.
- Fundamentals are filtered by `published_at ≤ now`, not by `period_end`.
- Corporate-action adjustment uses only actions with `ex_date ≤ now` when computing signals in simulation; full-history adjustment is used only for display.
- Index regime filters use index bars up to `now` only.

### 7.2 Survivorship bias

- The universe for each simulated date is taken from `index_membership` valid on that date (`POINT_IN_TIME` mode).
- Until historical constituents are loaded, runs use `CURRENT_CONSTITUENTS` mode, and every report carries the warning `SURVIVORSHIP_BIAS: universe is today's NIFTY 50; results are likely optimistic`.
- Delisted and suspended instruments remain in `ref.instrument` with their history, so point-in-time universes can include them.

### 7.3 Overfitting

- **Parameter budget**: each strategy version documents how many parameters were tuned; reports show it.
- **Held-out data**: the most recent 20% of the date range (minimum 1 year) is locked as the out-of-sample set. It can be run once per strategy major version; repeated runs are logged and the report shows the count.
- **Walk-forward**: rolling windows (default train 3 years, test 6 months, step 6 months for swing; train 12 months, test 2 months for intraday). Parameters are chosen only on train windows from a pre-declared grid.
- **Robustness**: parameter neighbourhood test (±10–20% on each tuned parameter); results that collapse outside a narrow peak are flagged `PARAMETER_FRAGILE`.
- **Multiple testing**: the number of variants tried is recorded; a deflated Sharpe estimate is shown when many variants were tested.
- **Out-of-sample by instrument**: optional split where some instruments are held out entirely.
- **Regime breakdown**: results split by market regime (trending up, down, range) to expose strategies that only work in one regime.

## 8. Walk-forward process

```mermaid
flowchart LR
  F1[Train 2019-2021] --> T1[Test H1 2022]
  F2[Train mid 2019 to mid 2022] --> T2[Test H2 2022]
  F3[Train 2020-2022] --> T3[Test H1 2023]
  T1 --> Agg[Aggregate test folds only]
  T2 --> Agg
  T3 --> Agg
  Agg --> OOS[Final locked out-of-sample period]
```

Only test-fold results are aggregated into the walk-forward report. Train-fold results are shown separately and never mixed.

## 9. Promotion criteria (defaults, user-adjustable)

A strategy version may be marked `VALIDATED_FOR_PAPER` when all of these hold on walk-forward test folds and the out-of-sample period, net of costs at 1× slippage:

- ≥ 100 trades in aggregate (≥ 30 for long-term, with a warning).
- Expectancy > 0.1R with the bootstrap 95% lower bound > 0.
- Profit factor ≥ 1.3.
- Max drawdown ≤ the risk policy's `maxDrawdownPct`.
- Still positive expectancy at 2× slippage.
- Not dependent on a single instrument (removing the best instrument keeps expectancy > 0).

After 3–6 months of paper tracking, the paper results are compared with backtest expectations. A large shortfall (for example paper expectancy below the backtest's bootstrap lower bound) triggers a review and downgrades the version.

Meeting these criteria shows the rules were not obviously broken on past data. It does not guarantee future profit.

## 10. Run management

- Runs are async jobs with progress, cancellation, and stored results.
- Each run stores: strategy version and config hash, risk policy version, cost schedule version, slippage model, universe mode, date ranges, data snapshot hash (hash of candle row counts and checksums per instrument and interval), engine git commit, metrics, warnings.
- Re-running with identical inputs must reproduce identical metrics (regression test).

## 11. Performance targets

- 50 instruments × 10 years daily swing backtest: < 30 seconds.
- 50 instruments × 2 years 5m intraday backtest: < 5 minutes.
- Walk-forward with a 20-point grid: run in parallel on a bounded executor (cores − 1).

## 12. Known limitations

- Broker historical data may differ from exchange official data; minute bars do not show intrabar path, so stop-versus-target ordering within a bar is assumed conservatively.
- No order-book simulation; liquidity is approximated by traded value.
- Corporate action coverage depends on manual or imported data.
- Survivorship bias remains until historical constituents are available.
- Charges and taxes change; results are only as current as the cost schedule.
