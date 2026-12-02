# Technology Selection

Versions were checked in December 2026. Where a version is marked "pin at Phase 1", the exact patch is chosen from the latest stable release on the day the build file is created and recorded in `pom.xml` / `package.json`. Nothing here is installed yet.

## 1. Decision summary

| Technology | Decision | Version | Reason |
| --- | --- | --- | --- |
| Java | Include | 21 LTS (Temurin) | Required. Virtual threads, records, sealed types, pattern matching. Premier support through 2028+. |
| Maven | Include | 3.9.x (pin at Phase 1) | Required; mature dependency management with Spring Boot parent. |
| Spring Boot | Include | 4.1.3 | Current supported line on Java 21 (supports 17–26). OSS support until 31 Jul 2027. |
| Spring Web MVC | Include | via Boot | Request/response API on virtual threads is simpler than reactive for one user. |
| Spring WebFlux | Exclude as app model | — | No high-fan-out streaming need. Outbound broker HTTP uses Boot's HTTP Service Clients on `RestClient`, which run well on virtual threads. `WebClient` is added only if a provider needs non-blocking streaming over HTTP. |
| Spring WebSocket (STOMP) | Include | via Boot | Push live quotes, scan results, notifications to the dashboard. |
| Spring Security | Include | via Boot | Local login, CSRF, session security, method security on admin actions. |
| Spring Data JPA (Hibernate) | Include | via Boot | Relational entities: instruments, recommendations, risk decisions, paper positions, audit. |
| Spring JDBC (`JdbcClient`) | Include | via Boot | Bulk candle upserts and time-bucket queries where JPA is inefficient. |
| Flyway | Include | via Boot | Versioned schema migrations, including Timescale DDL. |
| PostgreSQL | Include | 17 | Reliable relational store with JSONB for snapshots. |
| TimescaleDB | Include | 2.x on PG17, image `timescale/timescaledb:<version>-pg17` pinned | Candle hypertable, compression of old chunks, continuous aggregates for higher intervals. |
| Redis | Include | 7.x/8.x (pin at Phase 1) | Live quote cache, distributed rate-limit buckets, short-lived caches. Not a source of truth. |
| ta4j | Include | ta4j-core 0.22.6 | Last line supporting Java 21. 0.22.7+ requires Java 25. Provides SMA, EMA, RSI, MACD, ATR, ADX, Bollinger, VWAP and rule/backtest primitives. |
| Custom indicators | Include | — | Candlestick confirmation, causal swing points, S/R zones, session VWAP edge cases, volume profile. |
| Resilience4j | Include | 2.3.0 | Retry and circuit breaker around provider calls. Session errors are not retried. |
| Bucket4j | Include | 8.23.0 (`bucket4j_jdk17-core`) | In-process token bucket. One local process does not need the Redis backend. |
| ShedLock | Defer | 6.x | Add when scheduled ingestion jobs run. Backfill is request-driven for now. |
| Angel One SmartAPI Java client | Evaluate in Phase 2 | 2.2.0 | Official client; may lag the HTTP API. Adapter can call HTTP directly if the SDK is stale. |
| React | Include | current stable major (pin at Phase 7) | Required; ecosystem fit. |
| TypeScript | Include | 5.x (pin) | Type safety for API DTOs. |
| Vite | Include | current stable (pin) | Fast dev server and build. |
| TradingView Lightweight Charts | Include | 5.x (pin) | Apache-2.0, small, built for OHLC; attribution notice required. |
| TanStack Query | Include | 5.x (pin) | Server-state caching and refetch for the dashboard. |
| OpenAPI (springdoc) | Include | version compatible with Boot 4.1 (pin) | Generated API docs and TypeScript client generation. |
| Micrometer | Include | via Boot | Metrics and observation API. |
| Prometheus | Include (Phase 2+) | prom/prometheus:v3.16.0-busybox | Local metrics store. Scrapes the app with a bearer token. |
| Grafana | Include (Phase 2+) | grafana/grafana:13.3.2 | Ingestion dashboard, bound to 127.0.0.1:3000. |
| Spring AI | Defer to Phase 10 | 2.0.x (matches Boot 4.1) | Useful abstraction over LLM providers, structured output; only valuable once grounded snapshots exist. |
| Kafka | Exclude | — | One producer, one consumer, one process. An outbox table and scheduled worker meet the need. |
| Microservices / Kubernetes | Exclude | — | No team or scaling boundary. |
| Docker / Docker Compose | Include | Docker Engine + Compose v2 | Local runtime for Postgres/Timescale, Redis, Prometheus, Grafana. |
| JUnit 5 (Jupiter) | Include | via Boot | Unit and integration tests. |
| Mockito | Include | via Boot | Collaborator mocking at adapter boundaries. |
| AssertJ | Include | via Boot | Fluent assertions. |
| Testcontainers | Include | via Boot BOM | Real Postgres+Timescale and Redis in integration tests. |
| WireMock | Include | 3.13.2 standalone | Contract tests. The standalone jar is used because its embedded server clashes with Spring Boot 4's servlet stack otherwise. |
| ArchUnit | Include | 1.x (pin) | Enforce package boundaries and the no-order-placement rule. |
| jqwik | Include | 1.x (pin) | Property-based tests for risk sizing and indicator invariants. |
| Vitest + Testing Library + Playwright | Include (Phase 7) | pin | Frontend unit and end-to-end tests. |

## 2. Evaluations

### 2.1 Spring Boot 4.1 versus 4.2

Spring Boot 4.2.0 was released on 19 Nov 2026 (support window opened 30 Nov 2026). Starting on 4.1.3 gives a line with five patch releases and a matching Spring AI 2.0.x. Spring Boot 4.1 OSS support ends 31 Jul 2027, so the roadmap includes an upgrade to 4.2 (with Spring AI 2.1) before that date. Spring Boot 4.0 ends OSS support on 31 Dec 2026 and 3.5 is already end of life; neither is used.

Boot 4 implications: Jakarta EE 11, Jackson 3 (`tools.jackson.*` packages), JSpecify null annotations, modular starters.

### 2.2 Web MVC with virtual threads versus WebFlux

| Criterion | MVC + virtual threads | WebFlux |
| --- | --- | --- |
| Concurrency needed | Dozens of requests, tens of provider calls | Thousands of concurrent streams |
| JPA compatibility | Native | Requires R2DBC or blocking bridge |
| Debuggability | Standard stack traces | Reactive operator traces |
| Fit | Good | Unnecessary complexity |

Decision: MVC. Outbound HTTP uses Boot's HTTP service client interfaces on `RestClient`; WebSocket for push.

### 2.3 TimescaleDB versus plain PostgreSQL

Rough data volume for 52 instruments:

- 1-minute bars: 375 bars/day × 52 × ~250 days ≈ 4.9 M rows/year.
- Five years of 1-minute history (provider permitting) ≈ 24 M rows.
- Daily bars: negligible.

Plain PostgreSQL handles this with partitioning, but TimescaleDB gives automatic chunking, native compression (typically large reductions on OHLC data), and continuous aggregates to derive 5m/15m/1h bars from 1m. It runs as an extension inside the same PostgreSQL, so it adds no new service. Decision: include, scoped to candle tables only. If the extension ever becomes a problem, the hypertable can be replaced with native declarative partitioning without changing application code, because candle access goes through one repository.

Licence note: compression and continuous aggregates are under the Timescale License (TSL), which allows self-hosted internal use. That matches this project.

### 2.4 Redis

Justified uses: live last-traded-price cache for dashboard reads, distributed token buckets (survive app restarts within a window), short TTL caches for computed indicator panels. Redis is optional for correctness: if it is down, the app reads from PostgreSQL and recommendations requiring live data become NO TRADE.

### 2.5 ta4j versus alternatives

| Option | Assessment |
| --- | --- |
| ta4j 0.22.6 | Broad indicator set, active project, BarSeries model fits backtests. Recent releases moved to Java 25, so the project is pinned to 0.22.6 until a Java 25 upgrade is approved. Some support/resistance indicators are end-anchored (repaint) and must not be used for signals; causal variants or custom code are used instead. |
| Custom-only | Full control, more effort and more risk of formula errors. |
| TA-Lib via JNI | Native dependency, packaging pain, no benefit for this scale. |

Decision: ta4j for standard indicators, custom code for patterns, structure, and anything where repaint behaviour is unclear. All indicators are verified against fixture values (see [TESTING_STRATEGY.md](TESTING_STRATEGY.md)).

### 2.6 Kafka

Kafka would add a broker, ZooKeeper/KRaft, topic management, and memory overhead for a single-process app. Requirements served by Kafka elsewhere (durable events, retries, fan-out) are met by:

- `outbox` table plus scheduled dispatcher for notifications and AI jobs.
- `job` table for backfill and backtest progress.
- In-process Spring application events for synchronous fan-out.

Revisit only if separate processes need to consume ticks independently.

### 2.7 Spring AI and LLM choice

Spring AI 2.0.x provides a provider-neutral `ChatClient`, structured output mapping, and observability. It is deferred until Phase 10. Model candidates at that time: a hosted model with a daily spend cap, or a local model via Ollama for zero marginal cost. The model choice does not affect the domain because explanations go through `ExplanationPort` and the `GroundingValidator`.

### 2.8 Frontend

- React + TypeScript + Vite: standard, fast.
- TradingView Lightweight Charts: purpose-built for candlesticks, Apache-2.0. The licence requires visible attribution to TradingView; the charts page will include it.
- TanStack Query for data fetching; a small state store (Zustand) only if needed.
- UI component library: decided in Phase 7 (for example Mantine or shadcn/ui); not a long-term lock-in.

### 2.9 Notifications

| Channel | Assessment | Decision |
| --- | --- | --- |
| In-app feed | No cost, no external dependency | Phase 9, first |
| Email (SMTP via user's mailbox) | Free, slightly slow, fine for end-of-day | Phase 9 |
| Telegram bot to own chat | Free, instant, simple HTTPS API | Phase 9 |
| WhatsApp Business API | Paid, template approval overhead | Exclude |
| SMS | Paid, DLT registration in India | Exclude |
| Web push | Possible later | Defer |

## 3. Explicitly rejected

- Scraping libraries (Jsoup/Selenium) for NSE/BSE/Screener: terms and reliability.
- Python sidecar for analysis: adds a second runtime; Java libraries are sufficient.
- Cloud-managed databases and queues: cost and scope.
- Any broker SDK order classes in application code.

## 4. Upgrade watchlist

| Item | Trigger | Action |
| --- | --- | --- |
| Spring Boot 4.1 OSS end (31 Jul 2027) | Q2 2027 | Upgrade to 4.2.x with Spring AI 2.1.x |
| ta4j Java 25 baseline | When moving to Java 25 LTS | Upgrade ta4j; re-run indicator fixtures |
| Angel One API changes | Provider notices | Update adapter; contract tests catch drift |
| Charge schedule changes (STT, stamp duty) | Budget or circulars | New cost schedule version |
