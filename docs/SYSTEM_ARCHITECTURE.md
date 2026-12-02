# System Architecture

## 1. Style

TradeWise AI is a **modular monolith**: one Spring Boot application, one Maven module in early phases, one PostgreSQL database, plus Redis and a React single-page app. Modules are Java packages with enforced dependency rules (ArchUnit). The domain core follows **ports and adapters** (hexagonal architecture) so data providers, AI models, and notification channels can be swapped without touching analysis, strategy, or risk logic.

Reasons for a monolith:

- One user and one machine. There is no independent scaling or team boundary to justify services.
- Strategy, risk, and backtest must share identical code paths; in-process calls guarantee that.
- Transactions across recommendation, risk decision, and audit are simple in one database.

The module boundaries are drawn so that a later split (for example, ingestion as its own process) is possible if a real need appears.

## 2. Context

```mermaid
flowchart TB
  User[Owner in browser]
  subgraph local [Local machine via Docker Compose]
    Web[React dashboard]
    App[TradeWise Spring Boot app]
    Db[(PostgreSQL 17 with TimescaleDB)]
    Redis[(Redis)]
    Prom[Prometheus]
    Graf[Grafana]
  end
  Angel[Angel One SmartAPI]
  Upstox[Upstox API]
  Llm[LLM provider optional]
  Smtp[SMTP optional]
  Tg[Telegram Bot API optional]

  User --> Web
  Web -->|REST and WebSocket| App
  App --> Db
  App --> Redis
  App -->|"historical and live data, read only"| Angel
  App -->|"historical and live data, read only"| Upstox
  App -->|grounded explanation| Llm
  App --> Smtp
  App --> Tg
  Prom -->|scrape actuator| App
  Graf --> Prom
```

All external calls are outbound and read-only with respect to trading accounts. No broker order endpoint is wrapped or reachable.

## 3. Components and responsibilities

| Component (package) | Responsibility | Depends on |
| --- | --- | --- |
| `marketdata` | `MarketDataPort`, provider adapters, instrument master, trading calendar, rate limiter, backfill jobs, live tick aggregation, data-quality checks, corporate-action adjustment | `common` |
| `analysis.technical` | Indicators (wrapping ta4j plus custom), support/resistance, Fibonacci, trend, volume | `marketdata` (read models), `common` |
| `analysis.pattern` | Candlestick patterns, swing points, market structure, breakouts/breakdowns, confirmation state | `analysis.technical` |
| `analysis.fundamental` | `FundamentalDataPort`, metric calculation, point-in-time fundamentals | `common` |
| `strategy` (`investment`, `swing`, `intraday`) | Configurable rule sets, setup detection, level calculation, scoring, ranking, NO TRADE | `analysis.*`, `risk` (API only) |
| `risk` | Sizing, per-trade risk, daily loss, exposure, drawdown, R:R gate, volatility and liquidity checks | `common` |
| `recommendation` | Orchestrates scans, persists immutable recommendation snapshots with risk decision | `strategy`, `risk`, `audit` |
| `backtest` | Simulated clock, event loop, cost schedule, slippage, metrics, walk-forward | `strategy`, `risk`, `marketdata` (read) |
| `paper` | Paper positions, simulated fills from later candles, outcome tracking | `recommendation`, `backtest.cost` |
| `ai` | `ExplanationPort`, grounding validator, news summarization | `recommendation` (read only) |
| `notification` | Rules, outbox, channels (in-app, email, Telegram) | `recommendation`, `paper` |
| `audit` | Append-only audit events | `common` |
| `security` | Local user, session auth, secret handling | `common` |
| `api` | REST controllers, WebSocket endpoints, DTO mapping | all application services |
| `common` | Value types (`Money`, `Price`, `Symbol`, `Interval`), `ClockPort`, errors | none |

### Dependency rules (enforced by ArchUnit)

1. `common` depends on nothing internal.
2. Domain packages (`analysis`, `strategy`, `risk`, `backtest`) do not depend on `api`, adapters, Spring Web, or JPA entities. They work on domain types.
3. `strategy` can produce a `TradeProposal` but cannot create a `Recommendation`; only `recommendation` can, and only with a `RiskDecision`.
4. `ai` may read recommendation snapshots and write only explanation records. It cannot reference `risk` mutators or price-setting types.
5. No package may contain classes named or typed as orders for a broker (`*OrderService`, `*PlaceOrder*`). An ArchUnit rule checks for broker SDK order classes on the classpath usage.
6. `backtest` and live scanning call the same `StrategyEngine` and `RiskEngine` interfaces.

## 4. Package layout

```text
com.tradewise
├── TradeWiseApplication
├── common            (value objects, ClockPort, Result types, errors)
├── security
├── audit
├── marketdata
│   ├── port          (MarketDataPort, LiveFeedPort, InstrumentSourcePort)
│   ├── adapter.angelone
│   ├── adapter.upstox
│   ├── ingest        (BackfillJob, LiveAggregator, RateLimiter)
│   ├── quality       (DataQualityChecker, QualityReport)
│   ├── corporate     (CorporateAction, AdjustmentService)
│   └── store         (CandleRepository JDBC, InstrumentRepository JPA)
├── analysis
│   ├── technical     (IndicatorService, Ta4jBarSeriesFactory, custom indicators)
│   ├── pattern       (CandlePatternDetector, SwingDetector, StructureAnalyzer)
│   └── fundamental   (FundamentalDataPort, FundamentalScorer)
├── strategy
│   ├── core          (StrategyEngine, Rule, RuleSet, Score, TradeProposal, NoTrade)
│   ├── investment
│   ├── swing
│   └── intraday
├── risk              (RiskEngine, RiskPolicy, PositionSizer, RiskDecision)
├── recommendation    (ScanService, Recommendation, RecommendationRepository)
├── backtest
│   ├── engine        (SimulationClock, EventLoop, Broker simulator)
│   ├── cost          (CostSchedule, IndianEquityChargeCalculator)
│   ├── slippage
│   ├── metrics
│   └── validation    (WalkForward, OutOfSampleSplit)
├── paper
├── ai                (ExplanationPort, GroundingValidator, SpringAiExplanationAdapter)
├── notification      (NotificationRule, Outbox, channel adapters)
└── api               (rest, websocket, dto)
```

## 5. Key data flows

### 5.1 Historical backfill

```mermaid
sequenceDiagram
  participant Sched as Scheduler
  participant Job as BackfillJob
  participant RL as RateLimiter
  participant Ad as AngelOneAdapter
  participant QC as DataQualityChecker
  participant Db as Postgres

  Sched->>Job: start or resume job
  Job->>Db: load progress cursor
  loop per instrument and date chunk
    Job->>RL: acquire permit
    Job->>Ad: getCandles(symbol, interval, from, to)
    Ad-->>Job: raw candles
    Job->>QC: validate chunk
    QC-->>Job: issues list
    Job->>Db: upsert candles and quality issues, advance cursor
  end
```

### 5.2 Daily or intraday scan

```mermaid
sequenceDiagram
  participant Trig as ScanTrigger
  participant Scan as ScanService
  participant Ana as AnalysisServices
  participant Str as StrategyEngine
  participant Risk as RiskEngine
  participant Db as Postgres
  participant Ntf as NotificationOutbox

  Trig->>Scan: scan(style, asOf)
  Scan->>Db: load adjusted bars up to asOf
  Scan->>Scan: data quality and freshness gate
  Scan->>Ana: indicators, patterns, structure
  Scan->>Str: evaluate(context)
  Str-->>Scan: TradeProposal or NoTrade
  Scan->>Risk: validate(proposal, portfolioState)
  Risk-->>Scan: RiskDecision approve or reject
  Scan->>Db: persist recommendation snapshot, risk decision, audit event
  Scan->>Ntf: enqueue if approved and rule matches
```

### 5.3 Explanation (optional)

The `ai` module reads a stored recommendation, builds a prompt from its structured facts, calls the model, and passes the output through a `GroundingValidator` that rejects any number or price not present in the snapshot. Rejected explanations are stored as failures; the recommendation is unaffected.

## 6. Design patterns

| Pattern | Where | Why |
| --- | --- | --- |
| Ports and adapters | Market data, fundamentals, AI, notifications | Swap providers without domain changes |
| Strategy | `StrategyEngine` per style; `SlippageModel`; `PositionSizer` | Interchangeable algorithms |
| Specification / composite rules | Strategy rule sets (`Rule.and/or/not`) | Configurable, explainable conditions |
| Chain of responsibility | Risk checks executed in order, each producing a pass/fail reason | Clear reject reasons |
| Pipeline | Scan: gate → analyse → evaluate → risk → persist | Testable stages |
| Template method | Backtest and live share a scan template with different clock and data source | No divergence between modes |
| Factory | `BarSeriesFactory`, adapter selection by provider key | Central construction |
| Outbox | Notifications and AI requests written to DB, dispatched by a worker | Reliable retries without a broker |
| Immutable snapshot (event-style record) | Recommendations, backtest runs | Auditability |
| Clock injection | `ClockPort` | Prevent look-ahead; deterministic tests |
| Circuit breaker and retry (Resilience4j) | Provider adapters | Degrade gracefully |

## 7. Concurrency and scheduling

- Java 21 virtual threads for request handling and I/O-bound jobs.
- Provider calls are throttled by a shared token-bucket limiter (Bucket4j with Redis or in-memory) so parallelism cannot exceed provider limits.
- Scheduling with Spring `@Scheduled` plus a `job` table for persistence and locking (ShedLock on PostgreSQL) to prevent duplicate runs after restart.
- Backtests run on a bounded executor so a long run cannot starve live scans.

## 8. Failure handling and recovery

| Failure | Behaviour |
| --- | --- |
| Provider rate limit (429, or Angel One 403) or 5xx | Exponential backoff with jitter; circuit opens after repeated failures; job pauses and resumes from cursor. |
| Provider session expired | Adapter re-authenticates (TOTP flow) if configured; otherwise marks provider `DEGRADED` and alerts. |
| Missing or stale data | Scan returns NO TRADE with `DATA_STALE` or `DATA_GAP`; nothing is recommended on bad data. |
| App crash mid-job | Job state in DB; ShedLock expiry allows a restart to resume. |
| Redis down | Live cache unavailable; dashboard falls back to DB latest bar; recommendations needing live data become NO TRADE. |
| Database down | App health is `DOWN`; no scans run. |
| LLM failure | Explanation omitted; recommendation still shown with deterministic reasons. |
| Notification failure | Outbox retries with backoff; failures visible in UI. |

Backups: daily `pg_dump` to a local directory with retention of 14 days; documented restore procedure.

## 9. Observability

- Micrometer metrics: provider request count/latency/errors, rate-limiter waits, backfill progress, candles ingested, quality issues, scan duration, recommendations by style and outcome, NO TRADE reasons, outbox backlog.
- Structured JSON logs with correlation IDs per scan and job.
- Spring Boot Actuator health groups: database, Redis, each provider.
- Prometheus scrapes `/actuator/prometheus`; Grafana provisions a starter dashboard.

## 10. Scalability path (not built now)

1. Expand universe to NIFTY 500: limited by provider rate limits; backfill becomes multi-day, which the resumable job supports.
2. Move ingestion to a separate process if live feeds for hundreds of symbols compete with scans for CPU.
3. Introduce a message broker only if multiple independent consumers of ticks appear.
4. Read replicas or Timescale continuous aggregates for heavy chart queries.
