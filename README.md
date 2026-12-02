# TradeWise AI

Personal, local-only stock analysis and decision-support tool for NSE/BSE. It never places orders and makes no profit promises. Design docs live in [`docs/`](docs/); start with [`docs/PROJECT_OVERVIEW.md`](docs/PROJECT_OVERVIEW.md) and [`docs/IMPLEMENTATION_ROADMAP.md`](docs/IMPLEMENTATION_ROADMAP.md).

## Prerequisites

- Java 21 (`JAVA_HOME` pointing at a JDK 21)
- Docker Desktop
- Optional: [pre-commit](https://pre-commit.com) for the gitleaks secret scan (`pre-commit install`)

## First run

1. Create your local config (git-ignored) and set strong passwords:

   ```bash
   cp .env.example .env
   ```

2. Start PostgreSQL/TimescaleDB and Redis (bound to 127.0.0.1 only):

   ```bash
   docker compose -f deploy/compose.yaml --env-file .env up -d
   ```

3. To create your login, set `TRADEWISE_BOOTSTRAP_USERNAME` and `TRADEWISE_BOOTSTRAP_PASSWORD` (12+ characters) in `.env` for the first start only. Remove them once the app logs that the user was created.

4. Run the backend:

   ```bash
   cd backend && ./mvnw spring-boot:run
   ```

   Health check: <http://127.0.0.1:8080/actuator/health>

## Market data (Phase 2)

Live calls to Angel One stay off until you set `TRADEWISE_ANGELONE_ALLOW_LOGIN=true`. Leave it false on a network that intercepts `angelone.in` (a Fortinet certificate was observed on this machine). Broker secrets, if you store them, are encrypted with `TRADEWISE_MASTER_KEY` (`openssl rand -base64 32`).

Prometheus is at <http://127.0.0.1:9090> and Grafana at <http://127.0.0.1:3000> (`docker compose -f deploy/compose.yaml --env-file .env up -d`). Set the same `TRADEWISE_METRICS_TOKEN` in `.env` and restart the app so Prometheus can scrape `/actuator/prometheus`. Without that token, metrics stay behind your login. The ingestion dashboard is provisioned as "TradeWise ingestion". Continuous aggregates are deferred until minute bars exist (Phase 13); daily and hourly bars are stored directly. Five years of NIFTY 50 history is not loaded until Angel One login is allowed on a network that does not intercept the broker.

## Analysis (Phase 3)

`GET /api/v1/instruments/{id}/indicators`, `/patterns`, and `/structure` require a login. They read stored bars and apply corporate-action factors in memory. There is no dashboard page for them yet.

## Risk (Phase 4)

The risk engine sizes paper ideas and can reject them. A high score does not override a failed check. Policy and cost-schedule rows are append-only. Charge rates are illustrative until you verify them against a contract note.

## Strategy scan (Phase 5)

`POST /api/v1/scans` evaluates long-term or swing setups and stores one append-only recommendation per instrument. A blocked result is `NO_TRADE` with a reason such as `DATA_GAP`, `DATA_STALE`, `DATA_QUALITY_BLOCK`, `NO_SETUP`, `TARGET_BLOCKED`, or a `RISK_*` code from the risk engine. Technical-only mode never reads fundamentals; a buy in that mode is capped at 60 and labelled `TECHNICAL_ONLY_NO_FUNDAMENTALS`. The end-of-day scheduler stays off unless `tradewise.scan.enabled=true`, so starting the app does not write a scan.

## Backtest (Phase 6)

`POST /api/v1/backtests` runs a long-only simulation on stored daily bars. A signal fills on a later bar; reading a bar from the future throws. The HTML report at `/api/v1/backtests/{id}/report` names the cost schedule (`illustrative-2026-12-02`, unverified), slippage at 0.5×, 1×, 2× and 3×, and the survivorship warning for a universe of today's constituents. These runs are not a claim that the swing or long-term rules make money. A report on real NIFTY 50 history still needs a market-data download.

## Dashboard (Phase 7)

The React app lives in `frontend/`. In development, open <http://127.0.0.1:5173/?fixture=sample> to click through with sample data and no database writes. Without that query the app calls the API on port 8080. A strategy stays labelled "not yet validated". Job updates arrive on `/ws/jobs` after login.

```bash
cd frontend && npm install && npm run dev
cd frontend && npm run test:e2e
```

## Paper tracking (Phase 8)

`POST /api/v1/paper/positions` fills a stored buy from later daily bars with the same slippage and charges as a backtest. It writes a paper outcome and does not edit the recommendation. Paper losses feed the drawdown pause and, for an intraday idea, the daily-loss limit. Nothing in this path calls a broker.

## Notifications (Phase 9)

A `NO_TRADE` decision is not queued. The same event inside an hour is stored once. Delivery retries and, after three failures, the in-app feed shows `FAILED`. Telegram send is refused unless the chat id is the configured owner. Quiet hours are 22:00–07:00 IST.

## Explanations (Phase 10)

AI explanations are off. `Explainer.disabled()` returns the stored decision, reasons, and levels, and it does not call a model. A draft that mentions a price absent from the snapshot is rejected, injected instructions in news do not replace the decision, and a daily call cap stops further drafts. No hosted model is configured.

## Fundamentals (Phase 11)

`GET /api/v1/instruments/{id}/fundamentals` returns a fact only when `published_at` is on or before the requested time. A missing fact is `UNAVAILABLE`, and bank inventory days are not treated as zero. The sample file `backend/src/main/resources/fundamentals/sample.csv` is not a licensed feed and is not loaded into the database at startup.

## Second market-data provider (Phase 12)

Dhan is a second read-only adapter behind the same port as Angel One and Upstox. It parses historical candles in tests and does not log in or download anything. A close that differs by more than the threshold is reported as `DIVERGED`. Login for Dhan is not implemented. Spring Boot is unchanged.

Intraday (Phase 13) stays deferred.

## Tests

```bash
cd backend
./mvnw test     # unit + architecture rules
./mvnw verify   # also integration tests against throwaway Testcontainers databases
```

## Backup and restore

```bash
deploy/scripts/backup.sh                                   # writes backups/<db>-<timestamp>.dump, keeps 14 days
deploy/scripts/restore.sh backups/<file>.dump              # restores into scratch DB tradewise_restore_check
deploy/scripts/restore.sh backups/<file>.dump my_check_db  # or a named scratch DB
```

`restore.sh` refuses to overwrite the live database. Check the restored copy first, then switch over to it yourself.
