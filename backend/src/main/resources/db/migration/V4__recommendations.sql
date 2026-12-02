-- Phase 5: scans and recommendations. A recommendation cannot be edited; a correction is a new row.

CREATE TABLE strat.strategy (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        VARCHAR(32) NOT NULL UNIQUE,
    style       VARCHAR(16) NOT NULL CHECK (style IN ('LONG_TERM', 'SWING', 'INTRADAY')),
    description TEXT
);

CREATE TABLE strat.strategy_version (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    strategy_id  BIGINT      NOT NULL REFERENCES strat.strategy (id),
    version      VARCHAR(16) NOT NULL,
    config       JSONB       NOT NULL,
    config_hash  CHAR(64)    NOT NULL,
    code_version VARCHAR(64) NOT NULL DEFAULT 'dev',
    status       VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'RETIRED')),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (strategy_id, version)
);

CREATE TRIGGER strategy_version_append_only
    BEFORE UPDATE OR DELETE ON strat.strategy_version
    FOR EACH ROW EXECUTE FUNCTION strat.reject_version_modification();

CREATE TABLE rec.scan_run (
    id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    style                  VARCHAR(16) NOT NULL,
    as_of                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    strategy_version_id    BIGINT REFERENCES strat.strategy_version (id),
    risk_policy_version_id BIGINT REFERENCES strat.risk_policy_version (id),
    status                 VARCHAR(16) NOT NULL,
    summary                JSONB       NOT NULL DEFAULT '{}'::jsonb,
    started_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at            TIMESTAMPTZ
);

CREATE TABLE rec.recommendation (
    id                UUID PRIMARY KEY,
    scan_run_id       BIGINT      NOT NULL REFERENCES rec.scan_run (id),
    instrument_id     BIGINT      NOT NULL REFERENCES ref.instrument (id),
    style             VARCHAR(16) NOT NULL,
    decision          VARCHAR(16) NOT NULL CHECK (decision IN ('BUY', 'SELL_EXIT', 'AVOID', 'NO_TRADE')),
    setup_code        VARCHAR(64),
    entry_price       NUMERIC(14, 4),
    stop_loss         NUMERIC(14, 4),
    target_1          NUMERIC(14, 4),
    score             NUMERIC(5, 2),
    no_trade_reasons  JSONB       NOT NULL DEFAULT '[]'::jsonb,
    inputs_hash       CHAR(64)    NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TRIGGER recommendation_append_only
    BEFORE UPDATE OR DELETE ON rec.recommendation
    FOR EACH ROW EXECUTE FUNCTION strat.reject_version_modification();

CREATE TABLE rec.risk_decision (
    recommendation_id UUID PRIMARY KEY REFERENCES rec.recommendation (id),
    approved          BOOLEAN     NOT NULL,
    checks            JSONB       NOT NULL,
    position_value    NUMERIC(18, 2),
    risk_amount       NUMERIC(18, 2),
    policy_version_id BIGINT REFERENCES strat.risk_policy_version (id),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
