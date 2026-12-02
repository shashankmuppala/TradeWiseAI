# Implementation Roadmap

Status: **Phase 1 approved (2 Dec 2026).**

Scope decision (2 Dec 2026): intraday trading is deferred to Phase 13. Phases 1–12 cover long-term and swing only, using daily (and optionally hourly) candles. This removes the live feed, daily broker login pressure, and intraday cost assumptions from the critical path, and gets to the first backtest results sooner. Intraday is added later through the same ports without redesign.

## 1. Principles

- Each phase ends with working, tested software and a short phase report (what was built, test results, known gaps).
- A phase starts only after the previous phase's acceptance criteria are met and the user approves moving on.
- Engineering acceptance criteria prove the software is correct. None of them claim trading profitability; that is measured by backtests and paper tracking and reported separately.
- No phase adds order placement.

## 2. Phase overview and dependencies

```mermaid
flowchart LR
  P1[P1 Foundation] --> P2[P2 Market data]
  P2 --> P3[P3 Technical analysis and patterns]
  P1 --> P4[P4 Risk engine]
  P3 --> P5[P5 Strategies]
  P4 --> P5
  P5 --> P6[P6 Backtesting]
  P5 --> P7[P7 Dashboard]
  P6 --> P7
  P6 --> P8[P8 Paper tracking]
  P7 --> P8
  P8 --> P9[P9 Notifications]
  P8 --> P10[P10 AI explanations optional]
  P5 --> P11[P11 Fundamentals]
  P2 --> P12[P12 Paid adapters and universe]
  P6 --> P12
  P8 --> P13[P13 Intraday]
```

| Phase | Depends on | Indicative effort | Can overlap with |
| --- | --- | --- | --- |
| 1 Foundation | — | 1–2 weeks | — |
| 2 Market data | 1 | 2–4 weeks | 4 |
| 3 Technical analysis and patterns | 2 | 2–4 weeks | 4 |
| 4 Risk engine | 1 | 1–2 weeks | 2, 3 |
| 5 Strategies | 3, 4 | 2–4 weeks | — |
| 6 Backtesting | 5 | 3–5 weeks | 7 (API-only parts) |
| 7 Dashboard | 5, 6 | 3–5 weeks | 6 |
| 8 Paper tracking | 6, 7 | 1–2 weeks | — |
| 9 Notifications | 8 | 1 week | 10 |
| 10 AI explanations (optional) | 8 | 1–2 weeks | 9, 11 |
| 11 Fundamentals | 5, licensed source chosen | 2–3 weeks | 9, 10 |
| 12 Paid adapters and universe expansion | 2, 6 | 1–3 weeks | any after 6 |
| 13 Intraday (deferred) | 8, and swing/long-term validation under way | 3–5 weeks | 9–12 |

## 3. Phases

### Phase 1 — Foundation

Scope:

- Git repository layout: `backend/` (Maven, Spring Boot 4.1.3, Java 21), `frontend/` placeholder (no UI yet), `deploy/` (Docker Compose), `docs/`.
- Compose services: TimescaleDB on PostgreSQL 17 (pinned tag), Redis (pinned), bound to `127.0.0.1`.
- Spring Boot app skeleton with package structure from [SYSTEM_ARCHITECTURE.md](SYSTEM_ARCHITECTURE.md) (empty modules plus `common` value types and `ClockPort`).
- Flyway baseline: schemas, `ops.app_user`, `ops.audit_event` (append-only with hash chain), `ops.secret`, `shedlock`, `ops.job`.
- Spring Security: bootstrap of the single user, session login, CSRF, login rate limiting.
- Actuator health (DB, Redis), Micrometer, structured logging with secret masking.
- ArchUnit rules: package dependencies, no broker order classes.
- Testcontainers integration test base.
- `.gitignore`, `.env.example`, gitleaks pre-commit configuration.
- Backup script and documented restore.

Acceptance criteria:

- `docker compose up` starts the database and Redis; the app starts and reports health `UP`.
- Flyway migrates an empty database; re-running is a no-op.
- `mvn verify` passes, including Testcontainers and ArchUnit tests.
- Every `/api/**` request without a session returns 401; login works and is rate limited.
- Audit table rejects update and delete; hash-chain verification passes and detects a tampered row in a test.
- No outbound network calls to any provider exist in the code.
- Backup and restore tested once locally.

### Phase 2 — Market data

Scope:

- `MarketDataPort`, `ProviderSessionPort`, `ProviderCapabilities`. (`LiveFeedPort` is defined but implemented in Phase 13.)
- Angel One adapter: session login (manual TOTP), instrument master, historical daily candles (hourly optional for swing entry timing); WireMock contract tests.
- Upstox adapter skeleton implementing the port with contract tests (live use optional).
- Reference data: instruments, provider mappings, trading calendar import, NIFTY 50 constituents import, corporate actions table and manual import.
- Candle hypertables, compression policy, continuous aggregates.
- Bucket4j rate limiter, Resilience4j retry/circuit breaker.
- Resumable backfill and incremental EOD jobs.
- Data quality checker and report; provider status.
- Data operation API endpoints (backfill, jobs, quality, providers).
- Prometheus and Grafana containers with an ingestion dashboard.

Acceptance criteria:

- NIFTY 50 constituents plus NIFTY 50 and NIFTY BANK indices have ≥ 5 years of daily bars (or the provider's maximum, recorded) loaded within provider limits.
- If hourly bars are enabled, at least 1 year of 1h bars for all instruments is loaded. No minute-level data is required in this phase.
- A killed and restarted backfill resumes without duplicates or gaps.
- Measured request rate never exceeds configured limits in a load test.
- Quality report lists gaps, duplicates, OHLC errors, and unadjusted split candidates; a crafted fixture triggers each issue type.
- Split and bonus adjustment matches hand-computed values for at least two real historical events.
- Secrets never appear in logs (test).

### Phase 3 — Technical analysis and patterns

Scope:

- `BarSeriesFactory` from adjusted candles; ta4j 0.22.6 integration.
- Indicators: RSI, MACD, SMA, EMA, Bollinger, ATR, ADX, relative volume, relative strength. Anchored VWAP on daily bars; session VWAP moves to Phase 13.
- Structure: confirmed swings, HH/HL/LH/LL, trend classification, S/R zones, Fibonacci levels, breakout/breakdown with failure tracking.
- Candlestick patterns: the eight patterns with context and confirmation states.
- Analysis API endpoints.

Acceptance criteria:

- Indicator fixture tests match reference values within tolerance.
- Causality test passes for every indicator, structure component, and pattern detector; any repainting component is excluded.
- Each pattern has positive, near-miss, and missing-context tests; confirmation and failure transitions are tested.
- Analysis for 50 instruments on daily data computes in < 5 seconds.

### Phase 4 — Risk engine

Scope:

- `RiskPolicy` versions, `RiskEngine`, checks from [RISK_MANAGEMENT_DESIGN.md](RISK_MANAGEMENT_DESIGN.md), fixed-fractional and volatility-scaled sizers.
- Cost schedule version entity and charge calculator (needed for per-share risk).
- Portfolio state abstraction (backed by paper portfolio later; in-memory for now).

Acceptance criteria:

- Boundary tests for every check; property tests for sizing invariants.
- A proposal with maximum score but failing R:R is rejected.
- Daily loss and drawdown scenarios block subsequent proposals.
- `risk` package has no dependency on `ai` or text types (ArchUnit).

### Phase 5 — Strategies

Scope:

- Strategy core (rules, rule sets, scoring, `NoTrade`), versioned JSON configs with schema validation.
- Swing engine (pullback and breakout) and long-term engine in `TECHNICAL_ONLY` mode.
- Scan service, recommendation snapshot persistence with risk decision and audit event in one transaction.
- Scheduled scans: long-term weekly and after EOD, swing after EOD.
- Scan and recommendation API endpoints.

Acceptance criteria:

- Every `NO_TRADE` reason code has a test that produces it.
- Two evaluations with identical inputs produce identical snapshots and hashes.
- Stale or blocked data yields `NO_TRADE` with a data reason; nothing is recommended on bad data.
- Recommendations store inputs, candle range, strategy and risk policy versions, code version, and timestamp; updates are rejected.
- A daily scan of 50 instruments for long-term and swing completes in < 60 seconds.

### Phase 6 — Backtesting

Scope:

- Simulation clock, point-in-time loader, event loop, fill simulator, cost and slippage models, metrics.
- Walk-forward and locked out-of-sample split; parameter-grid runner; robustness and slippage sensitivity reports.
- Survivorship mode and warnings; promotion criteria evaluation.
- Backtest API endpoints and async job handling.
- A minimal server-rendered backtest report page, so results can be reviewed before the full dashboard exists.

Acceptance criteria:

- The look-ahead trap test throws.
- Known-answer backtests match hand calculations, including charges per component.
- Re-running identical inputs yields identical metrics.
- Reports include cost schedule version and verification status, slippage sensitivity, survivorship warning, and trade-count confidence warnings.
- 10-year daily swing backtest on 50 instruments completes in < 30 seconds.
- First backtest reports for the initial swing and long-term versions are produced and reviewed with the user. Results are reported as they are, including if they are poor.

### Phase 7 — Dashboard

Scope:

- React + TypeScript + Vite app, TanStack Query, generated API client from OpenAPI.
- Pages: login, market summary (with NIFTY 50 and NIFTY BANK), opportunities (top and per style), stock detail (Lightweight Charts with indicators, patterns, levels), fundamentals panel (`UNAVAILABLE` state), recommendation detail (levels, size, score breakdown, reasons, risks, risk checks, versions), recommendation history and performance, backtests list and report, data quality and provider status.
- WebSocket updates for scans and jobs (live quotes arrive with Phase 13).
- Persistent disclaimer; "strategy not yet validated" badges.

Acceptance criteria:

- Verified in the browser end to end: login, navigate every page, open a recommendation from each list, interact with charts, run a backtest and view its report, logout.
- Empty states (no opportunities, market-wide NO TRADE), error states (provider down, stale data), and loading states work.
- Layout checked at desktop and narrow mobile widths.
- Playwright journeys pass against seeded data.

### Phase 8 — Paper tracking

Scope:

- Paper portfolio, positions, fills using backtest fill and cost models on subsequent bars.
- Automatic outcome tracking for every recommendation (target, stop, expiry, MFE/MAE, realized R).
- Paper performance metrics comparable to backtests; calibration report by score bucket.
- Risk engine wired to paper portfolio state.

Acceptance criteria:

- Paper fills never call a broker (ArchUnit and WireMock unexpected-path test).
- Recommendation rows remain unchanged after outcomes are recorded.
- Daily loss and drawdown limits react to paper P&L.
- Paper metrics for a replayed historical week match a backtest of the same period and config.

### Phase 9 — Notifications

Scope:

- Outbox dispatcher; in-app feed; email (SMTP); Telegram bot to the owner's chat only.
- Rules: approved opportunity above a score threshold, paper stop/target hit, data quality block, provider login needed, drawdown pause.
- Deduplication, quiet hours, retry with backoff.

Acceptance criteria:

- NO TRADE results never notify.
- A failed delivery retries and eventually shows as failed in the UI.
- Duplicate events within the dedupe window send once.
- Telegram delivery is restricted to the configured chat ID.

### Phase 10 — AI explanations (optional, off by default)

Scope:

- Spring AI 2.0.x behind `ExplanationPort`; provider chosen by the user (hosted with spend cap, or local Ollama).
- Grounded explanation of a stored recommendation; optional news and announcement summaries with source links; sentiment as informational only.
- Grounding validator, prompt-injection defences, budget enforcement.

Acceptance criteria:

- A test explanation containing a price not in the snapshot is rejected.
- Injection fixtures in news content do not alter output structure or add levels.
- With AI disabled or failing, recommendations display unchanged with deterministic reasons.
- Daily cost cap blocks calls once reached.

### Phase 11 — Fundamentals

Precondition: the user selects a licensed source (for example DalalOS or Trendlyne) and confirms the budget.

Scope:

- `FundamentalDataPort` adapter, point-in-time storage by `published_at`, metrics calculation, sector-specific rules for banks and NBFCs.
- Long-term engine leaves `TECHNICAL_ONLY` mode; fundamentals panel populated.
- Backtests use point-in-time fundamentals.

Acceptance criteria:

- Metrics for sample companies match the source's published figures.
- Backtests cannot read fundamentals published after the simulated date (test).
- Missing data shows `UNAVAILABLE`, never zero.

### Phase 12 — Paid adapters and universe expansion

Precondition: evidence that free data is the bottleneck, and the user approves the cost.

Scope:

- Kite Connect or Dhan adapter behind the existing port.
- Historical index constituents if a legitimate source is found; switch backtests to `POINT_IN_TIME`.
- Universe expansion (for example NIFTY 200 or 500) with multi-day backfill scheduling.
- Spring Boot 4.2 / Spring AI 2.1 upgrade before Boot 4.1 OSS end (31 Jul 2027).

Acceptance criteria:

- New adapter passes the shared port contract test suite.
- Cross-source divergence report between providers is within thresholds.
- Expanded universe scan meets performance targets scaled to size.

### Phase 13 — Intraday (deferred)

Precondition: swing and long-term are in paper tracking, and the user decides intraday is still wanted. Intraday is the style where retail traders most often lose money, so it is added last and validated on paper the same way.

Scope:

- `LiveFeedPort` implementation (Angel One WebSocket, Upstox as fallback), Redis quote cache, 1m aggregation and end-of-day reconciliation.
- Minute-level backfill (1m, 5m, 15m) within provider limits.
- Session VWAP, opening range, intraday time windows and time stops.
- Intraday engine (opening range breakout and VWAP pullback) from [STRATEGY_ENGINE_DESIGN.md](STRATEGY_ENGINE_DESIGN.md).
- Intraday cost schedule, slippage model, daily loss limit wired to paper P&L.
- Live quotes over WebSocket in the dashboard; morning broker login reminder.

Acceptance criteria:

- A dropped feed reconnects and the gap is backfilled from historical candles.
- Stale data (latest bar older than 2 intervals) blocks intraday recommendations.
- Session VWAP resets at 09:15 IST and passes fixture and causality tests.
- Intraday backtests meet the same bias and reproducibility tests as Phase 6.
- The daily loss limit stops new intraday recommendations for the rest of the session.

## 4. Strategy validation track (runs alongside Phases 6–13)

| Step | Output | Decision |
| --- | --- | --- |
| Initial backtests (Phase 6) | Walk-forward and out-of-sample reports per strategy version | Revise rules or proceed to paper |
| Paper tracking 3–6 months (Phase 8+) | Paper versus backtest comparison, calibration report | Mark `VALIDATED_FOR_PAPER`, revise, or retire |
| Ongoing | Monthly performance review | Version changes go back through backtests |

It is a realistic outcome that some or all initial strategies fail validation. The platform is still useful as an analysis, journaling, and testing tool in that case, and the reports will say so plainly.

## 5. Risks to the roadmap

| Risk | Likelihood | Impact | Mitigation |
| --- | --- | --- | --- |
| Free provider data gaps or API changes | Medium | Phases 2–8 delayed | Second provider; contract tests; paid adapter option |
| Daily broker login friction | Medium (high once Phase 13 starts) | Missed EOD updates; missed intraday data in Phase 13 | EOD jobs retry after login; morning reminder; optional encrypted TOTP |
| Corporate action data incomplete | High | Wrong signals, inflated backtests | Outlier and split checks; manual verification |
| Survivorship bias without historical constituents | High | Optimistic backtests | Warnings; point-in-time table ready |
| Overfitting | High | False confidence | Walk-forward, locked out-of-sample, robustness tests |
| Strategies show no edge | Medium–High | Limited trading value | Treat as a finding; iterate or retire strategies |
| Spring Boot 4.1 end of OSS support | Certain (Jul 2027) | Security patches stop | Planned upgrade in Phase 12 or earlier |
| ta4j moving to Java 25 | Certain | Cannot take newer ta4j releases | Pin 0.22.6; plan Java 25 LTS upgrade separately |
| Scope creep toward order placement or sharing | Medium | Regulatory exposure | Explicit out-of-scope; regulatory review triggers |

## 6. Decisions needed before or during phases

| Before phase | Decision |
| --- | --- |
| 1 | Approve this roadmap and technology choices |
| 2 | Confirm Angel One account and data-only API key; decide manual or stored TOTP |
| 4 | Paper capital and risk-per-trade defaults; broker charge plan to model |
| 6 | Promotion criteria thresholds |
| 9 | Notification channels and quiet hours |
| 10 | Whether to enable AI, which provider, monthly cap |
| 11 | Fundamentals source and budget |
| 12 | Whether paid data or universe expansion is warranted |
| 13 | Whether to add intraday at all |
