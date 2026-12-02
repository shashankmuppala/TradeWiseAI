-- Phase 2: reference data and market data. Prices are stored raw (unadjusted); adjustments are applied at read time.

CREATE TABLE ref.instrument (
    id                       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    isin                     VARCHAR(12),
    symbol                   VARCHAR(32)   NOT NULL,
    exchange                 VARCHAR(8)    NOT NULL CHECK (exchange IN ('NSE', 'BSE')),
    segment                  VARCHAR(16)   NOT NULL CHECK (segment IN ('EQ', 'INDEX')),
    name                     VARCHAR(200),
    sector                   VARCHAR(100),
    lot_size                 INT           NOT NULL DEFAULT 1 CHECK (lot_size >= 1),
    tick_size                NUMERIC(8, 4) NOT NULL DEFAULT 0.05 CHECK (tick_size >= 0),
    closing_auction_eligible BOOLEAN       NOT NULL DEFAULT false,
    listing_date             DATE,
    delisting_date           DATE,
    status                   VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELISTED')),
    created_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT instrument_exchange_symbol_segment_uq UNIQUE (exchange, symbol, segment),
    CONSTRAINT instrument_isin_format_ck CHECK (isin IS NULL OR isin ~ '^[A-Z]{2}[A-Z0-9]{9}[0-9]$')
);
CREATE UNIQUE INDEX instrument_isin_exchange_uq ON ref.instrument (isin, exchange) WHERE isin IS NOT NULL;

CREATE TABLE ref.provider_instrument (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instrument_id   BIGINT      NOT NULL REFERENCES ref.instrument (id),
    provider        VARCHAR(16) NOT NULL CHECK (provider IN ('ANGEL_ONE', 'UPSTOX')),
    provider_token  VARCHAR(64) NOT NULL,
    provider_symbol VARCHAR(64) NOT NULL,
    valid_from      DATE        NOT NULL,
    valid_to        DATE,
    CONSTRAINT provider_instrument_token_uq UNIQUE (provider, provider_token, valid_from),
    CONSTRAINT provider_instrument_validity_ck CHECK (valid_to IS NULL OR valid_to > valid_from)
);
-- At most one current mapping per instrument and provider.
CREATE UNIQUE INDEX provider_instrument_current_uq
    ON ref.provider_instrument (provider, instrument_id) WHERE valid_to IS NULL;

CREATE TABLE ref.trading_calendar (
    exchange     VARCHAR(8)  NOT NULL CHECK (exchange IN ('NSE', 'BSE')),
    trade_date   DATE        NOT NULL,
    session_type VARCHAR(16) NOT NULL CHECK (session_type IN ('REGULAR', 'HOLIDAY', 'SPECIAL')),
    open_time    TIME,
    close_time   TIME,
    note         VARCHAR(200),
    PRIMARY KEY (exchange, trade_date),
    CONSTRAINT trading_calendar_times_ck CHECK (
        (session_type = 'HOLIDAY' AND open_time IS NULL AND close_time IS NULL)
        OR (session_type <> 'HOLIDAY' AND open_time IS NOT NULL AND close_time IS NOT NULL
            AND close_time > open_time))
);

CREATE TABLE ref.index_membership (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    index_instrument_id  BIGINT      NOT NULL REFERENCES ref.instrument (id),
    member_instrument_id BIGINT      NOT NULL REFERENCES ref.instrument (id),
    valid_from           DATE        NOT NULL,
    valid_to             DATE,
    source               VARCHAR(64) NOT NULL,
    CONSTRAINT index_membership_uq UNIQUE (index_instrument_id, member_instrument_id, valid_from),
    CONSTRAINT index_membership_validity_ck CHECK (valid_to IS NULL OR valid_to > valid_from)
);

CREATE TABLE ref.corporate_action (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instrument_id     BIGINT          NOT NULL REFERENCES ref.instrument (id),
    action_type       VARCHAR(16)     NOT NULL
        CHECK (action_type IN ('SPLIT', 'BONUS', 'DIVIDEND', 'RIGHTS', 'MERGER')),
    ex_date           DATE            NOT NULL,
    ratio_numerator   NUMERIC(12, 4),
    ratio_denominator NUMERIC(12, 4),
    cash_amount       NUMERIC(14, 4),
    price_factor      NUMERIC(18, 10) NOT NULL CHECK (price_factor > 0 AND price_factor <= 1),
    source            VARCHAR(64)     NOT NULL,
    verified          BOOLEAN         NOT NULL DEFAULT false,
    created_at        TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT corporate_action_uq UNIQUE (instrument_id, action_type, ex_date),
    CONSTRAINT corporate_action_ratio_ck CHECK (
        action_type NOT IN ('SPLIT', 'BONUS')
        OR (ratio_numerator > 0 AND ratio_denominator > 0))
);

-- Intraday and hourly bars. OHLC consistency is deliberately not a constraint: bad provider bars are stored
-- and reported by the data quality checker instead of being silently dropped.
CREATE TABLE md.candle (
    instrument_id BIGINT         NOT NULL REFERENCES ref.instrument (id),
    interval      VARCHAR(8)     NOT NULL CHECK (interval IN ('1m', '5m', '15m', '30m', '1h')),
    bar_time      TIMESTAMPTZ    NOT NULL,
    open          NUMERIC(14, 4) NOT NULL,
    high          NUMERIC(14, 4) NOT NULL,
    low           NUMERIC(14, 4) NOT NULL,
    close         NUMERIC(14, 4) NOT NULL,
    volume        BIGINT         NOT NULL CHECK (volume >= 0),
    oi            BIGINT,
    source        VARCHAR(16)    NOT NULL,
    derived_from  VARCHAR(8),
    ingested_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    revision      SMALLINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (instrument_id, interval, bar_time, source)
);
SELECT create_hypertable('md.candle', by_range('bar_time', INTERVAL '7 days'));
ALTER TABLE md.candle SET (
    timescaledb.compress,
    timescaledb.compress_segmentby = 'instrument_id, interval',
    timescaledb.compress_orderby = 'bar_time');
SELECT add_compression_policy('md.candle', INTERVAL '30 days');

-- Daily bars, timestamped at 00:00 IST of the trading date (as providers report them).
-- Left uncompressed: small volume, and corporate action revisions rewrite old rows.
CREATE TABLE md.candle_daily (
    instrument_id BIGINT         NOT NULL REFERENCES ref.instrument (id),
    bar_time      TIMESTAMPTZ    NOT NULL,
    open          NUMERIC(14, 4) NOT NULL,
    high          NUMERIC(14, 4) NOT NULL,
    low           NUMERIC(14, 4) NOT NULL,
    close         NUMERIC(14, 4) NOT NULL,
    volume        BIGINT         NOT NULL CHECK (volume >= 0),
    oi            BIGINT,
    source        VARCHAR(16)    NOT NULL,
    ingested_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    revision      SMALLINT       NOT NULL DEFAULT 0,
    PRIMARY KEY (instrument_id, bar_time, source)
);
SELECT create_hypertable('md.candle_daily', by_range('bar_time', INTERVAL '1 year'));

CREATE TABLE md.sync_job (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_type      VARCHAR(24) NOT NULL
        CHECK (job_type IN ('BACKFILL', 'INCREMENTAL', 'INSTRUMENT_MASTER', 'CORP_ACTIONS')),
    provider      VARCHAR(16) NOT NULL CHECK (provider IN ('ANGEL_ONE', 'UPSTOX')),
    instrument_id BIGINT REFERENCES ref.instrument (id),
    interval      VARCHAR(8) CHECK (interval IN ('1m', '5m', '15m', '30m', '1h', '1d')),
    range_from    TIMESTAMPTZ,
    range_to      TIMESTAMPTZ,
    cursor        TIMESTAMPTZ,
    status        VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'RUNNING', 'PAUSED', 'FAILED', 'DONE')),
    attempts      INT         NOT NULL DEFAULT 0,
    bars_written  BIGINT      NOT NULL DEFAULT 0,
    last_error    TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at    TIMESTAMPTZ,
    finished_at   TIMESTAMPTZ,
    CONSTRAINT sync_job_range_ck CHECK (range_from IS NULL OR range_to IS NULL OR range_from < range_to),
    CONSTRAINT sync_job_cursor_ck CHECK (cursor IS NULL OR (cursor >= range_from AND cursor <= range_to))
);
-- One unfinished job per provider, instrument, interval, and type, so a re-requested backfill resumes instead of
-- duplicating work.
CREATE UNIQUE INDEX sync_job_active_uq
    ON md.sync_job (job_type, provider, instrument_id, interval) NULLS NOT DISTINCT
    WHERE status IN ('PENDING', 'RUNNING', 'PAUSED');
CREATE INDEX sync_job_status_idx ON md.sync_job (status, created_at);

CREATE TABLE md.data_quality_issue (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instrument_id BIGINT      NOT NULL REFERENCES ref.instrument (id),
    interval      VARCHAR(8)  NOT NULL CHECK (interval IN ('1m', '5m', '15m', '30m', '1h', '1d')),
    bar_time      TIMESTAMPTZ,
    issue_type    VARCHAR(24) NOT NULL CHECK (issue_type IN (
        'GAP', 'DUPLICATE', 'OHLC_INCONSISTENT', 'ZERO_VOLUME', 'OUTLIER_RETURN', 'UNADJUSTED_SPLIT',
        'STALE', 'SOURCE_DIVERGENCE', 'OUTSIDE_SESSION')),
    severity      VARCHAR(8)  NOT NULL CHECK (severity IN ('INFO', 'WARN', 'BLOCK')),
    details       JSONB       NOT NULL DEFAULT '{}'::jsonb,
    sync_job_id   BIGINT REFERENCES md.sync_job (id),
    detected_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at   TIMESTAMPTZ,
    resolution    VARCHAR(200)
);
-- Re-running checks on the same data must not pile up duplicate open issues.
CREATE UNIQUE INDEX data_quality_issue_open_uq
    ON md.data_quality_issue (instrument_id, interval, bar_time, issue_type) NULLS NOT DISTINCT
    WHERE resolved_at IS NULL;
CREATE INDEX data_quality_issue_blocking_idx
    ON md.data_quality_issue (instrument_id, interval) WHERE resolved_at IS NULL AND severity = 'BLOCK';

CREATE TABLE md.provider_status (
    provider           VARCHAR(16) PRIMARY KEY CHECK (provider IN ('ANGEL_ONE', 'UPSTOX')),
    state              VARCHAR(16) NOT NULL CHECK (state IN ('UP', 'DEGRADED', 'DOWN')),
    last_success_at    TIMESTAMPTZ,
    last_error         TEXT,
    last_error_at      TIMESTAMPTZ,
    session_expires_at TIMESTAMPTZ,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now()
);
