# Market Data Integration

## 1. Goals

- Provider-neutral access to instruments, historical OHLCV candles, quotes, and live ticks.
- Free sources first; paid sources addable as adapters without domain changes.
- Strict rate-limit compliance, resumable backfills, and data quality gates before any analysis uses the data.
- Personal use only, consistent with broker and exchange data terms.

## 2. Provider evaluation

Facts were checked in November–December 2026 from provider documentation and forums. Providers change terms; the adapter layer and the [COST_ESTIMATION.md](COST_ESTIMATION.md) table must be re-checked before each phase that depends on them.

| Provider | Cost for market data | Historical candles | Rate limits (candles) | Live data | Notes |
| --- | --- | --- | --- | --- | --- |
| Angel One SmartAPI | Free (Angel One account required) | NSE, BSE equities and indices; intervals 1m, 3m, 5m, 10m, 15m, 30m, 1h, 1D | 2/s, 40/min, 2,000/h (re-verified 2 Dec 2026; earlier figure was 3/s, 180/min, 5,000/h). Breaches return HTTP 403 "Access denied", not 429. Limits are per client code. | WebSocket streaming | Max days per request: 1m 30, 3m 60, 5m/10m 100, 15m/30m 200, 1h 400, 1D 2,000. Official Java client 2.2.0. Login with client code, PIN, and TOTP (login endpoint 1/s). |
| Upstox | Free standard plan | Minute/hour candles from Jan 2022; daily/weekly/monthly from Jan 2000 | Standard APIs 50/s, 500/min, 2,000 per 30 min | Market Data Feed V3 WebSocket, 2 connections, up to 2,000 instruments in full mode | Batch quotes up to 500 instruments per request. Repeated limit breaches can suspend API access. |
| Zerodha Kite Connect | ₹500 per app per month (Connect plan); free Personal plan has no market data | Daily from ~1990, intraday from 2015 (instrument dependent) | Historical 3/s; quote 1/s | WebSocket ticker | Brokerage-based developer credits from Nov 2026 can offset the fee. Per-request windows: 1m 60 days, 15m 200, 1D 2,000. |
| Dhan | Data API ₹499 + GST per month; Pro ₹999 + GST | Intraday up to 5 years; full daily | Not documented in the material reviewed | Real-time feed, 20-level depth | Trading API free; data is paid. |
| Official NSE data products | Institutional pricing (corporate data ₹10.6 lakh/year; EOD corporate announcements ₹5 lakh/year) | Licensed, authoritative | Contractual | Leased line or SFTP | Not justified for a personal tool. |
| NSE/BSE public website files (bhavcopy, corporate action and holiday circulars) | Free downloads | EOD only | Not an API | No | Used manually for reference data (holiday calendar, index constituents, corporate action cross-checks). No scraping of dynamic pages. |

### Decision

1. **Primary: Angel One SmartAPI.** Free historical candles across all needed intervals with long daily history, NSE and BSE coverage, and an official Java client.
2. **Secondary: Upstox.** Free, generous rate limits, batch quotes, and good live feed limits. Used for cross-source validation and as a fallback. Minute history only from 2022, which limits long intraday backtests.
3. **Later (paid, optional): Kite Connect or Dhan Data.** Added only if free sources show unacceptable gaps, session instability, or insufficient intraday history.

## 3. Port design

```mermaid
classDiagram
  class MarketDataPort {
    +providerKey() ProviderKey
    +instruments() Stream~ProviderInstrument~
    +candles(CandleRequest) List~RawCandle~
    +quotes(List~InstrumentRef~) List~Quote~
    +capabilities() ProviderCapabilities
  }
  class LiveFeedPort {
    +subscribe(List~InstrumentRef~, FeedMode, TickListener)
    +unsubscribe(List~InstrumentRef~)
    +state() FeedState
  }
  class ProviderSessionPort {
    +login(Credentials, Totp) Session
    +refresh(Session) Session
    +isValid() boolean
  }
  class ProviderCapabilities {
    intervals
    maxDaysPerRequest
    historyStart
    rateLimits
    exchanges
  }
  MarketDataPort <|.. AngelOneAdapter
  MarketDataPort <|.. UpstoxAdapter
  MarketDataPort <|.. KiteAdapterLater
  LiveFeedPort <|.. AngelOneFeed
  LiveFeedPort <|.. UpstoxFeed
  ProviderSessionPort <|.. AngelOneSession
  ProviderSessionPort <|.. UpstoxSession
```

Rules:

- Adapters return provider-neutral `RawCandle` (instrument, interval, open time, OHLCV, OI, source). They do not adjust prices, fill gaps, or compute anything.
- `ProviderCapabilities` drives chunking and rate limiting; nothing provider-specific leaks into ingestion logic.
- Adapters never wrap order, GTT, or portfolio-modification endpoints. If an SDK exposes them, the adapter does not reference those classes (ArchUnit rule).
- Each adapter has a WireMock contract test built from recorded responses.

## 4. Ingestion

### 4.1 Instrument master

- Daily job downloads each provider's instrument list and maps tokens to `ref.instrument` by exchange + symbol + ISIN.
- Unmapped or ambiguous tokens are reported, not guessed.
- Index constituents are loaded from NSE's published constituent file (manual import, versioned with `valid_from`).

### 4.2 Historical backfill

1. Create `sync_job` rows per instrument and interval with the full range.
2. Split ranges by `maxDaysPerRequest`.
3. Acquire a rate-limit permit per request (Bucket4j token bucket with per-second, per-minute, and per-hour bands, configured slightly below provider limits; Angel One candles default to 1/s, 35/min, 1,800/h).
4. Upsert candles; run chunk-level quality checks; advance the cursor in the same transaction.
5. On a rate-limit response (429, or Angel One's 403 "Access denied") or 5xx: exponential backoff with jitter, max attempts, then pause the job. A 403 is never treated as a session expiry; session errors are identified by Angel One error codes (`AG8001`–`AG8003`, `AB1010`, `AB1011`).

Backfill time estimates on Angel One for 52 instruments (the per-minute band is the binding limit):

| Interval | History | Requests (approx.) | Time at 35 req/min, capped at 1,800/h |
| --- | --- | --- | --- |
| 1D | 10 years | 52 × 2 = 104 | ~3 minutes |
| 1h | 1 year | 52 × 1 = 52 | ~2 minutes |
| 15m (Phase 13) | 5 years | 52 × 10 = 520 | ~15 minutes |
| 5m (Phase 13) | 5 years | 52 × 19 = ~990 | ~29 minutes |
| 1m (Phase 13) | 2 years | 52 × 25 = ~1,300 | ~38 minutes |

Actual depth depends on what the provider returns; responses that stop early are recorded as `history_start` per instrument. Expanding to NIFTY 500 multiplies requests by ~10 and turns the 1m backfill into a multi-hour scheduled job, which the hourly cap enforces.

### 4.3 Incremental updates

- After market close (16:30 IST, after the post-closing session ends at 16:00): fetch the day's 1D bars (and 1h if enabled) for all instruments. Intraday bars and reconciliation with live-aggregated bars arrive with Phase 13.
- From 7 Dec 2026 NSE's closing auction session (CAS) runs 15:30–15:40 for CAS-eligible stocks, with continuous trading ending at 15:30 and a random close between 15:38 and 15:40. The daily close is the auction price. Session-hour checks must not hardcode the old 15:15–15:30 CAS window; Angel One's instrument master exposes `is_cas_enabled` per scrip.
- During market hours: live feed for intraday universe; 1m bars aggregated in memory, flushed on bar close to `md.candle` with `source = <provider>_LIVE`.
- End-of-day reconciliation replaces live-aggregated bars with provider historical bars when they differ, recording revisions.

### 4.4 Live feed

- One WebSocket connection per provider, subscription limited to the intraday universe (≤ 50 instruments initially).
- Ticks update Redis (`quote:{instrumentId}`) and the 1m aggregator.
- Heartbeat monitoring: if no tick for an instrument for > 60 s during market hours, mark `STALE`; if the connection drops, reconnect with backoff and backfill the gap via historical API.
- Dashboard updates are throttled to 1 message per second per instrument.

### 4.5 Sessions and credentials

- Angel One requires login with client code, PIN, and TOTP; sessions expire daily. Phase 2 supports a manual login step from the dashboard (user enters TOTP) and optional automated TOTP generation if the user stores the TOTP secret encrypted locally. The trade-off is documented in [SECURITY_DESIGN.md](SECURITY_DESIGN.md).
- Upstox uses OAuth with daily token expiry; the user completes the OAuth redirect to `localhost`.
- TLS to providers is always fully verified against public certificate authorities. The app never disables verification or trusts an interception certificate. On a network that re-signs broker traffic (observed on 2 Dec 2026: a Fortinet FortiGate intercepting `*.angelone.in`), broker logins must not be attempted, because the PIN, TOTP, and tokens would be visible to the network operator.
- Broker static-IP and OAuth requirements introduced for order APIs under SEBI's retail algo framework do not apply to read-only market data use, but the adapters follow each provider's current authentication method.

## 5. Data quality

Every chunk and every scan passes through `DataQualityChecker`. Severity `BLOCK` prevents recommendations for the affected instrument and interval.

| Check | Rule | Severity |
| --- | --- | --- |
| OHLC consistency | `low ≤ min(open, close)` and `high ≥ max(open, close)`, all > 0 | BLOCK |
| Duplicate bar | Same key twice with different values | WARN, keep latest revision |
| Missing bars | Expected bars from trading calendar minus received | WARN if < 2% for the session, BLOCK above |
| Zero volume | Volume 0 during a regular session for a liquid stock | WARN |
| Outlier return | |bar return| > max(8 × ATR%, 20%) without a corporate action | BLOCK until reviewed |
| Unadjusted split | Gap matching a split/bonus ratio on ex-date with no corporate action recorded | BLOCK |
| Stale data | Latest bar older than 2 intervals during market hours | BLOCK for intraday |
| Source divergence | Close differs > 0.5% between Angel One and Upstox for the same bar | WARN |
| Timezone | Bars outside session hours | BLOCK |

Quality reports are visible in the dashboard and as Prometheus metrics.

## 6. Corporate actions

- Sources: manual entry or import from exchange corporate action announcements (downloaded files), cross-checked against price gaps.
- Adjustment factors: split `old/new`, bonus `a:b` → factor `b/(a+b)`, dividends optionally (total-return series) with a flag.
- Indicators and backtests use adjusted series; charts can toggle raw versus adjusted.
- Missing corporate actions are a leading cause of false signals and inflated backtests; the outlier check above is the safety net.

## 7. Candle intervals

| Interval | Use | Source |
| --- | --- | --- |
| 1m | Intraday VWAP, opening range, live aggregation | Provider native |
| 5m, 15m | Intraday setups | Provider native; Timescale aggregate as cross-check |
| 1h | Swing entry timing | Provider native |
| 1D | Swing and long-term | Provider native |
| 1W, 1M | Long-term trend | Derived from adjusted 1D |

## 8. Licensing and usage

- Broker API data is licensed for the account holder's own use. It is stored locally and not redistributed, published, or shared.
- TradingView Lightweight Charts displays local data only.
- NSE/BSE website content is used only via officially published downloadable files, manually, for reference data.
- If the project ever serves other users, a redistribution licence (exchange or authorized vendor) is required. See [REGULATORY_CONSIDERATIONS.md](REGULATORY_CONSIDERATIONS.md).

## 9. Risks

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Free API terms or limits change | Ingestion breaks | Second provider; capability config; contract tests |
| Daily session expiry with TOTP | Missed live data if login not done | Morning reminder notification; optional automated TOTP |
| Historical gaps or revisions | Wrong indicators | Quality gates; cross-source checks; revisions tracked |
| Java SDK lags HTTP API | Missing features or bugs | Adapter can call HTTP directly |
| Upstox minute history only from 2022 | Shorter intraday backtests | Use Angel One minute history where available |
| No historical index membership | Survivorship bias | Explicit warning on every backtest; point-in-time membership table ready |
| Live tick volume accuracy | VWAP and volume signals approximate | Reconcile with provider historical bars at EOD |
