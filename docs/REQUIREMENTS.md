# Requirements

Requirement IDs are referenced by the roadmap and tests. Priority: **M** = must for the phase that owns it, **S** = should, **L** = later phase.

## 0. Scope decision (2 Dec 2026)

Intraday requirements (intraday strategy engine, live feed FR-MD-7, session VWAP, intraday daily loss limit) are deferred to roadmap Phase 13. Their priority is treated as **L** regardless of the value shown in the tables below. Phases 1–12 deliver long-term and swing on daily (and optionally hourly) candles.

## 1. Assumptions

- A1. Single user running the system on their own machine (macOS or Linux, 16 GB RAM recommended, Docker available).
- A2. The user holds an Angel One account (primary data source) and optionally an Upstox account. API keys, client codes, and TOTP secrets are supplied by the user and never committed.
- A3. Market hours are NSE/BSE regular session, 09:15–15:30 IST, with pre-open 09:00–09:15. Exchange holidays come from a maintained calendar table.
- A4. Prices are in INR. Timestamps are stored in UTC and displayed in IST (Asia/Kolkata).
- A5. The initial universe is the current NIFTY 50 list plus NIFTY 50 and NIFTY BANK indices.
- A6. Charge rates (brokerage, STT, exchange charges, SEBI fees, GST, stamp duty) are user-verified configuration.
- A7. No licensed fundamentals source is available at the start.

## 2. Functional requirements

### FR-MD Market data integration

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-MD-1 | Define a provider-neutral `MarketDataPort` for instrument master, historical candles, quotes, and live ticks. | M |
| FR-MD-2 | Implement an Angel One SmartAPI adapter for historical candles (1m, 3m, 5m, 10m, 15m, 30m, 1h, 1D) for NSE and BSE equities and indices. | M |
| FR-MD-3 | Implement an Upstox adapter behind the same port as a secondary source. | S |
| FR-MD-4 | Respect provider rate limits with a client-side limiter (Angel One candles: 2/s, 40/min, 2,000/h, verified Dec 2026). | M |
| FR-MD-5 | Chunk backfills to provider per-request windows (for example 1m = 30 days, 1D = 2,000 days on Angel One). | M |
| FR-MD-6 | Resumable backfill jobs with persisted progress and retry. | M |
| FR-MD-7 | Live quotes/ticks via provider WebSocket during market hours, cached in Redis, and aggregated into 1m candles. | S |
| FR-MD-8 | Data quality checks: missing bars, duplicate bars, OHLC consistency (low ≤ open, close ≤ high), zero/negative volume, stale timestamps, cross-source divergence. | M |
| FR-MD-9 | Corporate actions (splits, bonuses, dividends) stored and applied to produce adjusted series while retaining raw series. | M |
| FR-MD-10 | Paid providers (Zerodha Kite Connect, Dhan) addable as new adapters with no domain changes. | L |

### FR-TA Technical analysis

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-TA-1 | Indicators: RSI, MACD (line, signal, histogram), SMA, EMA, VWAP (session-anchored), Bollinger Bands, ATR, ADX (+DI, −DI). | M |
| FR-TA-2 | Fibonacci retracement levels from the latest confirmed swing high/low. | M |
| FR-TA-3 | Support and resistance zones from confirmed swing points and price clusters. | M |
| FR-TA-4 | Trend classification (up, down, range) from moving-average slope, ADX, and swing structure. | M |
| FR-TA-5 | Volume analysis: relative volume versus N-period average, volume on breakout, accumulation/distribution context. | M |
| FR-TA-6 | All indicators computable for any interval and causal (value at bar *t* depends only on bars ≤ *t*). | M |

### FR-CP Candlestick and structure detection

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-CP-1 | Patterns: Hammer, Shooting Star, Doji, Bullish Engulfing, Bearish Engulfing, Morning Star, Evening Star, Marubozu. | M |
| FR-CP-2 | Each pattern has documented geometric thresholds and a context rule (for example Hammer requires a prior decline). | M |
| FR-CP-3 | Confirmation state per detection: `UNCONFIRMED`, `CONFIRMED`, `FAILED`, based on following bars. | M |
| FR-CP-4 | Swing highs/lows with a configurable lookback; a swing is only "confirmed" after the right-side bars close. | M |
| FR-CP-5 | Higher highs, higher lows, lower highs, lower lows from confirmed swings. | M |
| FR-CP-6 | Breakout and breakdown detection relative to support/resistance, requiring close beyond level plus volume and/or ATR filter. | M |
| FR-CP-7 | False-signal tracking: breakouts that close back inside the range within N bars are labelled failed. | S |

### FR-FA Fundamental analysis

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-FA-1 | Define `FundamentalDataPort` for quarterly and annual statements, ratios, shareholding, and dividends. | M (port only) |
| FR-FA-2 | Metrics: revenue growth, profit growth, EPS, P/E, P/B, debt-to-equity, ROE, ROCE, operating cash flow, promoter holding and pledge, dividend history. | L |
| FR-FA-3 | Each stored fundamental value keeps source, period, and as-of (filing) date so backtests use only data published before the decision date. | L |
| FR-FA-4 | When no source is configured, fundamental scores are reported as `UNAVAILABLE`, never as zero or estimated. | M |

### FR-ST Strategy engine

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-ST-1 | Three independent strategy engines: long-term, swing, intraday. | M |
| FR-ST-2 | Rules, thresholds, and weights configured per strategy version; versions are immutable once used. | M |
| FR-ST-3 | Pipeline: universe filter → data quality gate → indicator evaluation → fundamentals (where relevant) → setup detection → levels → risk validation → score → rank. | M |
| FR-ST-4 | Entry, stop-loss, and target computed deterministically from rules (for example ATR multiples, structure levels). | M |
| FR-ST-5 | Explainable score: list of contributing factors with weights and values. | M |
| FR-ST-6 | Explicit `NO_TRADE` result with reason codes; market-wide NO TRADE when regime filters fail. | M |
| FR-ST-7 | Ranking of opportunities per style. | M |

### FR-RM Risk management

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-RM-1 | Position sizing from capital, risk per trade, and stop distance, rounded down to whole shares. | M |
| FR-RM-2 | Risk-per-trade cap (default 1% of capital, configurable 0.25–2%). | M |
| FR-RM-3 | Maximum daily loss; when hit, intraday recommendations for the day become NO TRADE. | M |
| FR-RM-4 | Maximum portfolio exposure (total and per stock, per sector). | M |
| FR-RM-5 | Maximum drawdown circuit breaker on the paper portfolio. | M |
| FR-RM-6 | Minimum risk/reward per style (defaults: long-term 2.0, swing 2.0, intraday 1.5). | M |
| FR-RM-7 | Volatility checks: stop must be beyond a minimum ATR multiple; reject when ATR% exceeds a ceiling. | M |
| FR-RM-8 | Liquidity check: minimum average traded value; position ≤ a fraction of average daily volume. | M |
| FR-RM-9 | Risk decisions are computed and stored independently; no text or AI output can change them. | M |

### FR-BT Backtesting

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-BT-1 | Event-driven simulation reusing production strategy and risk code. | M |
| FR-BT-2 | Versioned Indian cost schedule: brokerage, STT, exchange transaction charges, SEBI fees, GST, stamp duty, DP charges. | M |
| FR-BT-3 | Configurable slippage model (fixed bps, ATR fraction, or spread-based). | M |
| FR-BT-4 | Metrics: trades, win rate, profit factor, max drawdown, Sharpe, Sortino, CAGR, average win/loss, expectancy, exposure. | M |
| FR-BT-5 | Walk-forward validation and a held-out out-of-sample period. | M |
| FR-BT-6 | Controls for look-ahead bias, survivorship bias, and overfitting (documented in BACKTESTING_DESIGN.md). | M |
| FR-BT-7 | Every run stores config, strategy version, data range, cost schedule version, and results. | M |

### FR-AI AI analysis (optional)

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-AI-1 | Explanation of a stored recommendation in plain language, citing stored facts only. | L |
| FR-AI-2 | Summaries of news and company announcements with source links. | L |
| FR-AI-3 | Sentiment labels on news, stored as an informational input, excluded from scoring until validated. | L |
| FR-AI-4 | AI cannot set or modify prices, sizes, scores, or risk decisions. | M (constraint) |
| FR-AI-5 | Feature flag default off; daily token/cost cap. | L |

### FR-UI Dashboard

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-UI-1 | Market summary: index levels, breadth (advancers/decliners within universe), regime state. | M |
| FR-UI-2 | NIFTY 50 and NIFTY BANK overview with charts. | M |
| FR-UI-3 | Top opportunities overall and per style. | M |
| FR-UI-4 | Stock detail: candlestick chart (TradingView Lightweight Charts), indicators, patterns, levels. | M |
| FR-UI-5 | Fundamentals panel (shows `UNAVAILABLE` until a source exists). | M |
| FR-UI-6 | Recommendation detail: entry, stop, target, R:R, size, score breakdown, reasons, risks, versions. | M |
| FR-UI-7 | Historical recommendation performance and paper portfolio. | M |
| FR-UI-8 | Backtest runs list and report view. | S |
| FR-UI-9 | Persistent disclaimer: personal analysis, not investment advice, no guaranteed returns. | M |

### FR-PT Paper tracking

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-PT-1 | User can mark a recommendation as "paper taken"; fills simulated from subsequent candles with the backtest cost and slippage model. | M |
| FR-PT-2 | Automatic outcome tracking for every recommendation (hit target, hit stop, expired) even if not paper taken. | M |
| FR-PT-3 | Original recommendation rows are never modified by outcomes. | M |

### FR-NT Notifications

| ID | Requirement | Priority |
| --- | --- | --- |
| FR-NT-1 | In-app notification feed. | M |
| FR-NT-2 | Email via user's SMTP account. | L |
| FR-NT-3 | Telegram via a personal bot to the user's own chat. | L |
| FR-NT-4 | Notifications only for risk-approved opportunities, stop/target hits on paper positions, and data-quality failures. | M |
| FR-NT-5 | Deduplication and quiet hours. | S |

## 3. Non-functional requirements

| ID | Area | Requirement |
| --- | --- | --- |
| NFR-1 | Performance | Daily scan of 50 instruments across long-term and swing strategies completes in < 60 s once data is local. Intraday scan per 5m bar completes in < 10 s. |
| NFR-2 | Performance | Dashboard API p95 < 300 ms for cached views on a local machine. |
| NFR-3 | Scalability | Design supports growth to ~500 instruments (NIFTY 500) without schema change; capacity limited by provider rate limits, not code. |
| NFR-4 | Reliability | Ingestion, backtest, and notification jobs are persisted and resumable after restart. |
| NFR-5 | Data consistency | Candles unique per (instrument, interval, timestamp, source); upserts idempotent. |
| NFR-6 | Freshness | Each analysis records data as-of time. Intraday recommendations are blocked if the latest bar is older than 2 intervals. |
| NFR-7 | Security | Local auth; secrets encrypted at rest or provided via environment; no secrets in git or logs. |
| NFR-8 | Rate limiting | Outbound limits enforced per provider; inbound API limits on login. |
| NFR-9 | Observability | Micrometer metrics, structured logs, Prometheus and Grafana dashboards for ingestion lag, provider errors, job durations. |
| NFR-10 | Error handling | Provider failures degrade to NO TRADE with reason `DATA_UNAVAILABLE`, never to a recommendation on stale data. |
| NFR-11 | Recovery | Database backups via scheduled `pg_dump`; documented restore. |
| NFR-12 | Auditability | Every recommendation stores inputs hash, data range, strategy version, risk-rule version, timestamp, and reasoning. Audit table is append-only. |
| NFR-13 | Time correctness | All decision logic uses an injected clock; backtests and live share code. |
| NFR-14 | Maintainability | Package boundaries enforced by ArchUnit; ≥ 80% line coverage on `analysis`, `strategy`, `risk`, `backtest`. |

## 4. Out of scope

- Order placement, order modification, GTT creation, or basket orders.
- F&O analysis, options chains, Greeks.
- Multi-user accounts, sharing, or publishing recommendations.
- Web scraping.
- Cloud hosting.
- Guarantees of profitability.

## 5. Missing requirements and open questions

These are recorded for the user to decide during or before the relevant phase.

| # | Question | Affects | Default if undecided |
| --- | --- | --- | --- |
| Q1 | Starting paper capital and risk per trade | Risk engine | ₹5,00,000 and 1% |
| Q2 | Broker charge plan to model (discount broker flat fee or percentage) | Backtesting | Flat ₹20 per executed order, capped at 0.03% intraday; delivery ₹0 |
| Q3 | Fundamentals source and budget | Long-term strategy | None; fundamentals `UNAVAILABLE` |
| Q4 | LLM provider and monthly cap | AI explanations | Disabled |
| Q5 | Whether to expand beyond NIFTY 50 | Market data load | Stay on NIFTY 50 |
| Q6 | Notification channels and quiet hours | Notifications | In-app only |
| Q7 | Tax treatment to show (STCG/LTCG estimates) | Reports | Show charges only; show tax as an estimate labelled "indicative" |
| Q8 | Source for historical index constituents | Survivorship control | Document bias in every report |
