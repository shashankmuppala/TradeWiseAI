# API Design

The API is served locally by the Spring Boot app at `http://localhost:8080` and consumed by the React dashboard. It is not exposed to the internet. JSON uses camelCase. Times are ISO-8601 with offset; the UI renders IST. Prices are strings in JSON (decimal-safe) and parsed as decimals in the client.

There are **no order placement, modification, or cancellation endpoints**, and none will be added in the planned phases.

## 1. Conventions

| Topic | Convention |
| --- | --- |
| Base path | `/api/v1` |
| Versioning | Path version; Spring Boot 4 API versioning support may be used for minor variants |
| Auth | Session cookie after form login; CSRF token required for state-changing requests |
| Errors | RFC 9457 Problem Details (`application/problem+json`) with `type`, `title`, `status`, `detail`, `code` |
| Pagination | `?page=0&size=50`, response `{ items, page, size, total }` |
| Filtering | Query parameters; dates as `from`/`to` |
| Idempotency | Mutating job triggers accept `Idempotency-Key` header |
| Docs | OpenAPI at `/v3/api-docs`, Swagger UI at `/swagger-ui` (local only) |

Error codes include `DATA_STALE`, `DATA_GAP`, `PROVIDER_UNAVAILABLE`, `VALIDATION_FAILED`, `VERSION_IMMUTABLE`, `NOT_FOUND`, `RATE_LIMITED`.

## 2. Authentication

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/v1/auth/login` | Username, password, optional TOTP; sets session |
| POST | `/api/v1/auth/logout` | Ends session |
| GET | `/api/v1/auth/me` | Current user and session expiry |

## 3. Market

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/market/summary` | Index levels, change, breadth within universe, regime per style, data as-of |
| GET | `/api/v1/market/indices` | NIFTY 50 and NIFTY BANK snapshot with trend and key levels |
| GET | `/api/v1/market/status` | Session state (pre-open, open, closed, holiday), next session |
| GET | `/api/v1/instruments` | Search instruments `?q=&exchange=&universe=` |
| GET | `/api/v1/instruments/{id}` | Instrument detail, sector, provider mappings |
| GET | `/api/v1/instruments/{id}/candles` | `?interval=5m&from=&to=&adjusted=true` |
| GET | `/api/v1/instruments/{id}/quote` | Last price from Redis cache with `asOf` and `stale` flag |
| GET | `/api/v1/instruments/{id}/corporate-actions` | Splits, bonuses, dividends |

Example `GET /api/v1/market/summary` response:

```json
{
  "asOf": "2026-12-02T15:30:00+05:30",
  "indices": [
    { "symbol": "NIFTY 50", "last": "24510.35", "changePct": "0.42", "trend": "UP", "adx": "24.1" }
  ],
  "breadth": { "advancers": 31, "decliners": 18, "unchanged": 1 },
  "regime": { "LONG_TERM": "FAVOURABLE", "SWING": "NEUTRAL", "INTRADAY": "UNFAVOURABLE" },
  "dataQuality": { "blockingIssues": 0, "warnings": 2 }
}
```

## 4. Analysis

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/instruments/{id}/indicators` | `?interval=1d&set=rsi,macd,ema20,ema50,atr,adx,bb,vwap&asOf=` |
| GET | `/api/v1/instruments/{id}/patterns` | Candlestick detections with confirmation state |
| GET | `/api/v1/instruments/{id}/structure` | Swing points, HH/HL/LH/LL sequence, trend, S/R zones, Fibonacci levels, breakouts |
| GET | `/api/v1/instruments/{id}/fundamentals` | Metrics or `{ "status": "UNAVAILABLE" }` |

## 5. Opportunities and recommendations

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/opportunities` | Ranked approved recommendations `?style=SWING&limit=20&minScore=` from the latest scan |
| GET | `/api/v1/opportunities/top` | Top N across styles |
| GET | `/api/v1/recommendations` | History with filters `?style=&instrumentId=&decision=&from=&to=` |
| GET | `/api/v1/recommendations/{id}` | Full snapshot: levels, size, score breakdown, reasons, risks, inputs, versions, risk checks |
| GET | `/api/v1/recommendations/{id}/outcome` | Outcome timeline |
| GET | `/api/v1/recommendations/{id}/explanation` | Stored AI explanation if enabled and grounded |
| POST | `/api/v1/recommendations/{id}/explanation` | Request an explanation (enqueued; returns 202) |
| GET | `/api/v1/recommendations/performance` | Aggregates: hit rate, average R, expectancy by style, setup, and month |

Example recommendation detail (abridged):

```json
{
  "id": "4f2c…",
  "instrument": { "symbol": "INFY", "exchange": "NSE" },
  "style": "SWING",
  "decision": "BUY",
  "setup": "PULLBACK_TO_EMA20_IN_UPTREND",
  "entry": { "type": "STOP_ABOVE", "price": "1612.40" },
  "stopLoss": "1571.80",
  "targets": ["1693.60", "1734.20"],
  "riskReward": "2.00",
  "suggestedQty": 62,
  "score": { "total": "71.5", "breakdown": [ { "factor": "TREND_ALIGNMENT", "value": "UP", "weight": 0.25, "contribution": "25.0" } ] },
  "reasons": [ { "code": "EMA_STACK_BULLISH", "text": "EMA20 above EMA50 above EMA200 on daily" } ],
  "risks": [ { "code": "EARNINGS_WITHIN_HOLD", "text": "Quarterly results expected within holding window" } ],
  "riskDecision": { "approved": true, "checks": [ { "code": "MIN_RR", "passed": true, "observed": "2.00", "limit": "2.00" } ] },
  "versions": { "strategy": "SWING_PULLBACK@1.0.0", "riskPolicy": "1.0.0" },
  "dataAsOf": "2026-12-02T15:29:00+05:30",
  "validUntil": "2026-12-05T15:30:00+05:30",
  "disclaimer": "Personal analysis. Not investment advice."
}
```

## 6. Scans

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/v1/scans` | Trigger a scan `{ style, asOf? }`; returns 202 with `scanRunId` |
| GET | `/api/v1/scans` | Recent scan runs with summaries |
| GET | `/api/v1/scans/{id}` | Run detail including NO TRADE reason counts |

## 7. Strategies, risk policies, cost schedules

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/strategies` | Strategies and versions |
| GET | `/api/v1/strategies/{code}/versions/{version}` | Config |
| POST | `/api/v1/strategies/{code}/versions` | Create a new draft version (old versions immutable) |
| POST | `/api/v1/strategies/{code}/versions/{version}/activate` | Activate; audit logged |
| GET/POST | `/api/v1/risk-policies` | List or create versions |
| POST | `/api/v1/risk-policies/{version}/activate` | Activate |
| GET/POST | `/api/v1/cost-schedules` | List or create; `verifiedByUser` flag |

## 8. Backtests

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/v1/backtests` | Start `{ strategyVersion, riskPolicyVersion, costSchedule, slippage, universe, from, to, inSampleTo, walkForward }`; 202 |
| GET | `/api/v1/backtests` | Runs list |
| GET | `/api/v1/backtests/{id}` | Metrics, warnings, folds |
| GET | `/api/v1/backtests/{id}/trades` | Trades (paginated) |
| GET | `/api/v1/backtests/{id}/equity` | Equity and drawdown series |
| POST | `/api/v1/backtests/{id}/cancel` | Cancel a running backtest |

## 9. Paper portfolio

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/paper/portfolio` | Equity, cash, exposure, drawdown, daily P&L |
| GET | `/api/v1/paper/positions` | `?status=OPEN` |
| POST | `/api/v1/paper/positions` | Take a recommendation on paper `{ recommendationId, qty? }`. Simulated only; no broker call |
| POST | `/api/v1/paper/positions/{id}/close` | Close on paper at next available bar |
| GET | `/api/v1/paper/performance` | Metrics comparable to backtests |

## 10. Data operations

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/v1/data/backfills` | Start backfill `{ provider, instruments, interval, from, to }` |
| GET | `/api/v1/data/jobs` | Sync jobs with progress |
| POST | `/api/v1/data/jobs/{id}/resume` | Resume paused or failed job |
| GET | `/api/v1/data/quality` | Open data quality issues `?severity=BLOCK` |
| POST | `/api/v1/data/quality/{id}/resolve` | Mark resolved with note |
| GET | `/api/v1/data/providers` | Provider status and session expiry |
| POST | `/api/v1/data/providers/{provider}/session` | Start provider login (user supplies TOTP) |

## 11. Notifications and audit

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/notifications` | Feed |
| POST | `/api/v1/notifications/{id}/read` | Mark read |
| GET/PUT | `/api/v1/notifications/settings` | Channels, quiet hours, rules |
| GET | `/api/v1/audit` | Audit events `?entityType=&from=&to=` |

## 12. WebSocket (STOMP over `/ws`)

| Destination | Payload |
| --- | --- |
| `/topic/quotes/{instrumentId}` | `{ last, change, volume, asOf }` throttled to 1/s per instrument |
| `/topic/candles/{instrumentId}/{interval}` | Bar updates and bar close events |
| `/topic/scans` | Scan started/finished with summary |
| `/topic/opportunities/{style}` | New approved recommendation IDs |
| `/topic/notifications` | New notification |
| `/topic/jobs` | Backfill and backtest progress |

The WebSocket handshake requires the authenticated session. Clients refetch details over REST; push messages carry IDs and small summaries.

## 13. Rate limiting and safety

- Login: 5 attempts per 15 minutes, then backoff.
- Scan and backtest triggers: one concurrent run per style; additional requests return 409.
- Explanation requests: limited by daily AI budget; returns 429 with `code = AI_BUDGET_EXCEEDED`.
- All mutating endpoints write an audit event.
