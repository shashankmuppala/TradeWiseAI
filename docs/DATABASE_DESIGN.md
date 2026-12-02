# Database Design

One PostgreSQL 17 database (`tradewise`) with the TimescaleDB extension. Schema is managed by Flyway. Timestamps are `timestamptz` stored in UTC. Prices use `numeric(14,4)`; money uses `numeric(18,4)`. Java uses `BigDecimal` for prices and money; `double` is used only inside indicator computation and converted at the boundary.

## 1. Schemas

| Schema | Contents |
| --- | --- |
| `ref` | Instruments, exchanges, trading calendar, index membership, corporate actions, sectors |
| `md` | Candles (hypertable), sync jobs, data quality issues, provider status |
| `fa` | Fundamental snapshots (later phase) |
| `strat` | Strategy definitions and versions, risk policies, cost schedules |
| `rec` | Scan runs, recommendations, risk decisions, outcomes, explanations |
| `bt` | Backtest runs, trades, equity curve, metrics |
| `paper` | Paper portfolio, positions, fills |
| `ops` | Jobs, outbox, notifications, audit events, app user |

## 2. Entity relationships

```mermaid
erDiagram
  INSTRUMENT ||--o{ CANDLE : has
  INSTRUMENT ||--o{ CORPORATE_ACTION : has
  INSTRUMENT ||--o{ INDEX_MEMBERSHIP : member_of
  INSTRUMENT ||--o{ PROVIDER_INSTRUMENT : mapped_by
  INSTRUMENT ||--o{ DATA_QUALITY_ISSUE : flagged
  INSTRUMENT ||--o{ FUNDAMENTAL_SNAPSHOT : reports
  SYNC_JOB ||--o{ DATA_QUALITY_ISSUE : finds
  STRATEGY ||--o{ STRATEGY_VERSION : versions
  STRATEGY_VERSION ||--o{ SCAN_RUN : used_by
  RISK_POLICY_VERSION ||--o{ SCAN_RUN : used_by
  SCAN_RUN ||--o{ RECOMMENDATION : produces
  INSTRUMENT ||--o{ RECOMMENDATION : about
  RECOMMENDATION ||--|| RISK_DECISION : validated_by
  RECOMMENDATION ||--o{ RECOMMENDATION_OUTCOME : tracked_by
  RECOMMENDATION ||--o{ EXPLANATION : explained_by
  RECOMMENDATION ||--o| PAPER_POSITION : taken_as
  PAPER_PORTFOLIO ||--o{ PAPER_POSITION : holds
  PAPER_POSITION ||--o{ PAPER_FILL : filled_by
  COST_SCHEDULE_VERSION ||--o{ PAPER_FILL : priced_by
  STRATEGY_VERSION ||--o{ BACKTEST_RUN : tested_in
  COST_SCHEDULE_VERSION ||--o{ BACKTEST_RUN : priced_by
  BACKTEST_RUN ||--o{ BACKTEST_TRADE : contains
  BACKTEST_RUN ||--o{ BACKTEST_FOLD : split_into
  RECOMMENDATION ||--o{ NOTIFICATION : triggers
  APP_USER ||--o{ AUDIT_EVENT : acts
```

## 3. Reference data (`ref`)

### `instrument`

| Column | Type | Notes |
| --- | --- | --- |
| id | bigint PK | |
| isin | varchar(12) | Unique for equities; null for indices |
| symbol | varchar(32) | NSE symbol, e.g. `RELIANCE` |
| exchange | varchar(8) | `NSE`, `BSE` |
| segment | varchar(16) | `EQ`, `INDEX` |
| name | varchar(200) | |
| sector | varchar(100) | Nullable |
| lot_size | int | 1 for cash equity |
| tick_size | numeric(8,4) | e.g. 0.05 |
| listing_date | date | Nullable |
| delisting_date | date | Nullable; kept for survivorship-aware universes |
| status | varchar(16) | `ACTIVE`, `SUSPENDED`, `DELISTED` |
| created_at, updated_at | timestamptz | |

Unique: (`exchange`, `symbol`, `segment`).

### `provider_instrument`

Maps provider tokens to instruments. Columns: `instrument_id` FK, `provider` (`ANGEL_ONE`, `UPSTOX`, …), `provider_token`, `provider_symbol`, `valid_from`, `valid_to`. Unique: (`provider`, `provider_token`, `valid_from`).

### `trading_calendar`

`exchange`, `trade_date` PK pair, `session_type` (`REGULAR`, `HOLIDAY`, `SPECIAL`), `open_time`, `close_time`, `note`. Populated yearly from exchange holiday circulars (manual import file).

### `index_membership`

`index_instrument_id`, `member_instrument_id`, `valid_from`, `valid_to`, `source`. Allows point-in-time universes once historical constituents are available. Initially loaded with current NIFTY 50 and `valid_from` = load date, so reports can state the survivorship limitation.

### `corporate_action`

| Column | Type | Notes |
| --- | --- | --- |
| id | bigint PK | |
| instrument_id | FK | |
| action_type | varchar(16) | `SPLIT`, `BONUS`, `DIVIDEND`, `RIGHTS`, `MERGER` |
| ex_date | date | |
| ratio_numerator, ratio_denominator | numeric | For split/bonus |
| cash_amount | numeric(14,4) | For dividend |
| price_factor | numeric(18,10) | Derived multiplicative adjustment |
| source | varchar(64) | |
| verified | boolean | Manual verification flag |

## 4. Market data (`md`)

### `candle` (Timescale hypertable)

| Column | Type | Notes |
| --- | --- | --- |
| instrument_id | bigint | |
| interval | varchar(8) | `1m`, `3m`, `5m`, `15m`, `30m`, `1h`, `1d` |
| bar_time | timestamptz | Bar open time |
| open, high, low, close | numeric(14,4) | Raw, unadjusted |
| volume | bigint | |
| oi | bigint | Nullable |
| source | varchar(16) | Provider key or `AGGREGATED` |
| derived_from | varchar(8) | Null for native bars; `1m` if built from minute bars |
| ingested_at | timestamptz | |
| revision | smallint | Increments if a provider revises a bar |

Primary key: (`instrument_id`, `interval`, `bar_time`, `source`). Hypertable partitioned on `bar_time` with chunk interval 7 days for intraday, separate table `candle_daily` for `1d` with chunk interval 1 year (simpler retention and compression settings). Compression enabled on chunks older than 30 days, segment by `instrument_id, interval`, order by `bar_time`.

Adjusted prices are computed at read time by multiplying with cumulative `price_factor` from `corporate_action`, or served from a materialized `candle_daily_adjusted` view refreshed when actions change. Raw data is never overwritten by adjustments.

Illustrative DDL for the hypertable (final form written in the Phase 2 Flyway migration):

```sql
SELECT create_hypertable('md.candle', by_range('bar_time', INTERVAL '7 days'));
ALTER TABLE md.candle SET (timescaledb.compress,
  timescaledb.compress_segmentby = 'instrument_id, interval',
  timescaledb.compress_orderby = 'bar_time');
SELECT add_compression_policy('md.candle', INTERVAL '30 days');
```

### Continuous aggregates

`candle_5m_agg`, `candle_15m_agg`, `candle_1h_agg` built from `1m` bars using `time_bucket` with an IST offset so buckets align to 09:15. They supplement, not replace, provider-native bars. Analysis records which source it used.

### `sync_job`

`id`, `job_type` (`BACKFILL`, `INCREMENTAL`, `INSTRUMENT_MASTER`, `CORP_ACTIONS`), `provider`, `instrument_id` (nullable), `interval`, `range_from`, `range_to`, `cursor`, `status` (`PENDING`, `RUNNING`, `PAUSED`, `FAILED`, `DONE`), `attempts`, `last_error`, `started_at`, `finished_at`.

### `data_quality_issue`

`id`, `instrument_id`, `interval`, `bar_time`, `issue_type` (`GAP`, `DUPLICATE`, `OHLC_INCONSISTENT`, `ZERO_VOLUME`, `OUTLIER_RETURN`, `STALE`, `SOURCE_DIVERGENCE`), `severity` (`INFO`, `WARN`, `BLOCK`), `details` jsonb, `sync_job_id`, `detected_at`, `resolved_at`.

### `provider_status`

`provider` PK, `state` (`UP`, `DEGRADED`, `DOWN`), `last_success_at`, `last_error`, `session_expires_at`.

## 5. Fundamentals (`fa`, later phase)

### `fundamental_snapshot`

| Column | Type | Notes |
| --- | --- | --- |
| id | bigint PK | |
| instrument_id | FK | |
| period_end | date | Quarter or fiscal year end |
| period_type | varchar(8) | `Q`, `FY`, `TTM` |
| published_at | timestamptz | Filing date; used for point-in-time queries |
| metrics | jsonb | Revenue, net profit, EPS, debt, equity, CFO, etc. |
| source | varchar(64) | |
| source_ref | text | Link or document ID |

Shareholding (`promoter_pct`, `pledge_pct`) and dividends are stored in the same pattern with `published_at`.

## 6. Strategy and policy (`strat`)

### `strategy` and `strategy_version`

`strategy`: `id`, `code` (`LONG_TERM_CORE`, `SWING_PULLBACK`, `INTRADAY_ORB`, …), `style` (`LONG_TERM`, `SWING`, `INTRADAY`), `description`.

`strategy_version`: `id`, `strategy_id`, `version` (semver), `config` jsonb (rules, thresholds, weights), `config_hash` (SHA-256), `code_version` (git commit of the engine), `status` (`DRAFT`, `ACTIVE`, `RETIRED`), `created_at`. Immutable once any scan or backtest references it (enforced by trigger).

### `risk_policy_version`

`id`, `version`, `config` jsonb (capital, risk per trade, limits, min R:R per style), `config_hash`, `status`, `created_at`. Immutable once used.

### `cost_schedule_version`

`id`, `version`, `effective_from`, `effective_to`, `broker_profile`, `rates` jsonb (brokerage, STT delivery/intraday, exchange charges NSE/BSE, SEBI fee, GST, stamp duty, DP charges), `verified_by_user` boolean, `notes`.

## 7. Recommendations (`rec`)

### `scan_run`

`id`, `style`, `as_of` (decision time), `strategy_version_id`, `risk_policy_version_id`, `universe` (jsonb list or index reference), `data_as_of` (latest bar used), `status`, `started_at`, `finished_at`, `summary` jsonb (counts by outcome and NO TRADE reason).

### `recommendation`

| Column | Type | Notes |
| --- | --- | --- |
| id | uuid PK | |
| scan_run_id | FK | |
| instrument_id | FK | |
| style | varchar(16) | |
| decision | varchar(16) | `BUY`, `SELL_EXIT`, `AVOID`, `NO_TRADE` |
| setup_code | varchar(64) | e.g. `PULLBACK_TO_EMA20` |
| entry_price, entry_type | numeric, varchar | `LIMIT`, `STOP_ABOVE`, `ZONE` |
| entry_zone_low, entry_zone_high | numeric | Optional |
| stop_loss | numeric | |
| target_1, target_2 | numeric | |
| risk_reward | numeric(6,2) | Computed to target_1 |
| suggested_qty | int | From risk engine |
| score | numeric(5,2) | 0–100 |
| score_breakdown | jsonb | Factor, value, weight, contribution |
| reasons | jsonb | Deterministic reason codes and rendered text |
| risks | jsonb | Risk codes and text |
| no_trade_reasons | jsonb | When `decision = NO_TRADE` |
| inputs_snapshot | jsonb | Indicator values, pattern detections, levels at decision time |
| inputs_hash | varchar(64) | SHA-256 of canonical inputs |
| candle_range | tstzrange | Bars used |
| valid_until | timestamptz | Expiry of the setup |
| created_at | timestamptz | |

Rows are insert-only. Updates are blocked by a trigger; corrections create a new row referencing `supersedes_id`.

### `risk_decision`

`recommendation_id` PK/FK, `approved` boolean, `checks` jsonb (each check: code, passed, observed, limit), `position_value`, `risk_amount`, `portfolio_exposure_after`, `policy_version_id`, `created_at`.

### `recommendation_outcome`

`id`, `recommendation_id`, `evaluated_at`, `status` (`OPEN`, `ENTRY_NOT_TRIGGERED`, `TARGET_1_HIT`, `TARGET_2_HIT`, `STOP_HIT`, `EXPIRED`), `max_favourable_excursion`, `max_adverse_excursion`, `realized_r` (multiple of risk), `bar_time` of event.

### `explanation`

`id`, `recommendation_id`, `model`, `prompt_hash`, `content`, `grounding_status` (`PASSED`, `REJECTED`), `rejection_reasons`, `sources` jsonb, `tokens_in`, `tokens_out`, `cost_estimate`, `created_at`.

## 8. Backtesting (`bt`)

- `backtest_run`: `id`, `strategy_version_id`, `risk_policy_version_id`, `cost_schedule_version_id`, `slippage_model` jsonb, `universe_mode` (`CURRENT_CONSTITUENTS`, `POINT_IN_TIME`), `range_from`, `range_to`, `in_sample_to`, `walk_forward` jsonb, `data_snapshot_hash`, `status`, `metrics` jsonb, `warnings` jsonb (for example survivorship notice), `created_at`, `finished_at`.
- `backtest_fold`: `run_id`, `fold_no`, `train_from`, `train_to`, `test_from`, `test_to`, `metrics` jsonb.
- `backtest_trade`: `run_id`, `fold_no`, `instrument_id`, `entry_time`, `entry_price`, `exit_time`, `exit_price`, `qty`, `gross_pnl`, `charges` jsonb, `slippage_cost`, `net_pnl`, `r_multiple`, `exit_reason`.
- `backtest_equity`: `run_id`, `ts`, `equity`, `drawdown` (hypertable if large).

## 9. Paper trading (`paper`)

- `paper_portfolio`: `id`, `name`, `starting_capital`, `risk_policy_version_id`, `created_at`.
- `paper_position`: `id`, `portfolio_id`, `recommendation_id` (nullable for manual), `instrument_id`, `side`, `qty`, `status` (`PENDING_ENTRY`, `OPEN`, `CLOSED`, `CANCELLED`), `stop_loss`, `target`, `opened_at`, `closed_at`, `exit_reason`.
- `paper_fill`: `id`, `position_id`, `fill_time`, `price`, `qty`, `side`, `charges` jsonb, `slippage`, `cost_schedule_version_id`, `bar_time_used`.
- `paper_daily_pnl`: `portfolio_id`, `trade_date`, `realized`, `unrealized`, `equity`, `drawdown`.

## 10. Operations (`ops`)

- `app_user`: `id`, `username`, `password_hash` (Argon2id/bcrypt), `totp_secret_enc` (optional 2FA), `created_at`, `last_login_at`.
- `secret`: `name` PK, `ciphertext`, `key_id`, `updated_at` — encrypted broker credentials if not provided via environment.
- `job`: generic scheduled job state (also ShedLock table `shedlock`).
- `outbox`: `id`, `type`, `payload` jsonb, `status`, `attempts`, `next_attempt_at`, `last_error`, `created_at`.
- `notification`: `id`, `channel`, `recommendation_id`, `title`, `body`, `status`, `sent_at`, `dedupe_key` unique.
- `audit_event`: `id`, `occurred_at`, `actor` (`USER`, `SYSTEM`), `event_type`, `entity_type`, `entity_id`, `details` jsonb, `prev_hash`, `hash`. Append-only; `hash` chains rows for tamper evidence.

## 11. Indexing

| Table | Index |
| --- | --- |
| candle | PK covers instrument/interval/time; Timescale chunk index on `bar_time` |
| recommendation | (`style`, `created_at` desc), (`instrument_id`, `created_at` desc), (`decision`) partial where not `NO_TRADE` |
| recommendation_outcome | (`recommendation_id`, `evaluated_at` desc) |
| data_quality_issue | (`instrument_id`, `interval`, `resolved_at`) |
| outbox | (`status`, `next_attempt_at`) |
| audit_event | (`entity_type`, `entity_id`), (`occurred_at`) |

## 12. Retention and backup

- Candles: retained indefinitely (compressed); size estimate for 52 instruments × 5 years of 1m data is a few GB uncompressed, much less compressed.
- Data quality issues: resolved issues older than 1 year archived.
- Backups: nightly `pg_dump -Fc` to `./backups`, keep 14 days; monthly copy kept 12 months. Restore drill documented in Phase 1.

## 13. Consistency rules

- Candle writes are idempotent upserts; a changed value increments `revision` and records a `SOURCE_DIVERGENCE` or revision issue.
- A recommendation and its risk decision and audit event are written in one transaction.
- Strategy, risk policy, and cost schedule versions are immutable once referenced (DB triggers plus application checks).
- Point-in-time queries for backtests always filter by `published_at <= as_of` (fundamentals) and `bar_time + interval <= as_of` (candles).
