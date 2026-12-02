# Testing Strategy

## 1. Goals

- Prove the software computes what it claims: indicators, patterns, levels, sizes, costs, and metrics.
- Prove the safety properties: no look-ahead, risk rules cannot be bypassed, AI cannot alter prices, no order capability.
- Catch provider API drift before it corrupts data.
- Be explicit about what tests **cannot** prove: that a strategy is profitable.

## 2. Test pyramid

| Level | Tools | Scope | Runs |
| --- | --- | --- | --- |
| Unit | JUnit 5, AssertJ, Mockito | Pure domain logic: indicators, patterns, rules, risk checks, cost calculator, metrics | Every build, < 1 min |
| Property-based | jqwik | Invariants on risk sizing, cost calculator, indicator bounds, candle aggregation | Every build |
| Architecture | ArchUnit | Package dependency rules, no order classes, `risk` independent of `ai` | Every build |
| Adapter contract | WireMock with recorded responses | Angel One and Upstox request/response mapping, error codes, 429 handling | Every build |
| Integration | Spring Boot Test + Testcontainers (TimescaleDB PG17 image, Redis) | Repositories, Flyway migrations, hypertable behaviour, jobs, transactions, triggers | Every build (`mvn verify`) |
| Component / API | MockMvc / `RestTestClient`, Spring Security test | Endpoints, auth, CSRF, problem details | Every build |
| Backtest regression | Golden datasets | Fixed config + data → identical metrics | Every build (small set), nightly (full) |
| Frontend unit | Vitest, Testing Library | Components, formatters, state | Every frontend build |
| End-to-end | Playwright against Compose stack with seeded data | Main user journeys | Before merging UI phases |
| Live smoke (manual, opt-in) | Real provider sandbox/account, read-only | Login, instrument fetch, one candle request | Manually, never in CI |

Mockito is used at adapter and infrastructure boundaries. Domain logic is tested with real objects and in-memory fakes rather than mocks.

## 3. Indicator and pattern correctness

- **Reference fixtures**: CSV bar series with expected indicator values computed independently (for example from a spreadsheet or a widely used reference implementation, values committed to the repo with their source noted). Tolerance 1e-6 relative for EMA-based indicators after a warm-up period.
- **Edge cases**: insufficient bars (returns `NaN`/empty and the strategy treats it as `DATA_INSUFFICIENT`), flat prices (RSI defined behaviour), zero volume (VWAP), single-bar sessions, half-day sessions.
- **Causality test** (for every indicator, swing detector, S/R calculator, and pattern detector): compute on the full series and on the series truncated at index *t*; assert identical output at *t* for many *t*. Any component that fails is marked repainting and banned from strategy use.
- **Pattern fixtures**: hand-constructed bars for each pattern (positive cases, near-miss negative cases, context-missing cases), plus confirmation and failure transitions.
- **Session VWAP**: resets at 09:15 IST; test across days and holidays.

## 4. Strategy tests

- Table-driven scenarios per setup: given a fixture series and `asOf`, expect proposal or a specific `NO_TRADE` code.
- Every `NO_TRADE` code has at least one test that produces it.
- Determinism: evaluating twice yields byte-identical snapshots and `inputs_hash`.
- Version immutability: attempt to modify a referenced version fails at service and database layers.
- Fundamentals unavailable: long-term engine returns `TECHNICAL_ONLY` with capped score.

## 5. Risk engine tests

- Boundary tests for each check (at, just below, just above limit).
- Properties (jqwik):
  - For any approved decision, `qty × perShareRisk ≤ riskAmount`.
  - `qty × entry ≤` every exposure cap.
  - Rejected decisions contain at least one failed check.
  - Monotonicity: increasing stop distance never increases quantity.
- Scenarios: daily loss limit mid-session; drawdown pause; cooldown; duplicate instrument.
- Bypass test: a proposal with score 100 and failing R:R is rejected.

## 6. Backtest tests

- **Look-ahead trap**: a deliberately cheating strategy that reads the next bar must cause the data loader to throw; the test asserts the exception.
- **Known-answer backtests**: tiny synthetic series where trades, fills, costs, and P&L can be computed by hand.
- **Cost calculator**: per-component checks against a sample contract note supplied by the user (values recorded in the fixture with date).
- **Fill rules**: gap through stop fills at open; stop-and-target same bar fills at stop; circuit bars do not fill.
- **Reproducibility**: same inputs → identical metrics and trade list.
- **Survivorship warning**: runs in `CURRENT_CONSTITUENTS` mode always contain the warning.
- **Walk-forward**: test folds never overlap training windows; aggregated metrics use only test folds.

## 7. Market data tests

- Adapter contract tests for success, empty response, partial range, malformed rows, session expiry by error code (`AG8001`–`AG8003`, `AB1010`, `AB1011`), rate limit (429, and Angel One's 403 "Access denied"), 5xx.
- Rate limiter: under load, request rate stays below configured per-second, per-minute, and per-hour bands.
- Backfill resume: kill the job mid-run (simulated), restart, assert no duplicates and no gaps.
- Upsert idempotency and revision tracking.
- Quality checks: each issue type produced from a crafted fixture.
- Corporate action adjustment: split and bonus examples with hand-computed adjusted prices; raw series unchanged.
- Time zone: bars stored in UTC, session boundaries in IST.

## 8. Security tests

- Unauthenticated requests to every `/api/**` route return 401 (generated test over all mappings).
- CSRF required on mutating endpoints.
- Log masking: adapter logs contain no secrets.
- Audit table rejects updates and deletes; hash chain verification detects tampering.
- ArchUnit: no references to broker order classes; no outbound calls to order endpoints (WireMock fails on any unexpected path).

## 9. AI tests (Phase 10)

- Grounding validator rejects explanations containing prices, percentages, or dates not in the snapshot.
- Prompt-injection fixtures in news text do not change output structure or introduce levels.
- Budget enforcement blocks calls over the cap.
- AI failure leaves the recommendation unchanged and visible.

## 10. Frontend and end-to-end

- Component tests for recommendation card, risk breakdown, chart wrapper, empty and error states.
- Playwright journeys with seeded data: login, market summary, opportunities per style, recommendation detail, chart interaction, paper take and close, backtest report, notifications, logout.
- Visual check at desktop (1440 px) and narrow (390 px) widths.
- Data freshness states: stale data banner, provider down banner, NO TRADE display.

## 11. Coverage and quality gates

| Package | Line coverage target | Mutation testing (PIT) |
| --- | --- | --- |
| `analysis`, `strategy`, `risk`, `backtest.cost`, `backtest.engine` | ≥ 80% | ≥ 60% mutation score on `risk` and `backtest.cost` |
| Adapters, API | ≥ 60% | — |

Build fails on ArchUnit violations, failing tests, or coverage below target in the domain packages.

## 12. Test data management

- Synthetic fixtures generated by code for edge cases.
- Small real-data fixtures (a few instruments, short ranges) exported from the local database for regression; stored in the repo only if the provider terms permit personal storage. Otherwise fixtures are regenerated locally and git-ignored, and CI uses synthetic data only.
- Golden files versioned with the strategy version they validate.

## 13. What tests cannot prove

| Claim | Why tests cannot establish it | How it is assessed instead |
| --- | --- | --- |
| The strategy is profitable | Future market behaviour is not testable | Walk-forward, out-of-sample, paper tracking |
| Scores reflect probability of success | Requires live outcomes | Calibration report over tracked recommendations |
| Broker data equals exchange data | No authoritative feed locally | Cross-source divergence checks |
| Cost schedule is current | Rates change by regulation | User verification flag; periodic review |
| AI explanations are insightful | Subjective | Manual review; explanations are optional |
