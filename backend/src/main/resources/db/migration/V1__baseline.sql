-- Phase 1 baseline: extension, schemas, and operational tables.
-- Domain tables (candles, recommendations, backtests) arrive in later phases.

CREATE EXTENSION IF NOT EXISTS timescaledb;

CREATE SCHEMA IF NOT EXISTS ref;
CREATE SCHEMA IF NOT EXISTS md;
CREATE SCHEMA IF NOT EXISTS fa;
CREATE SCHEMA IF NOT EXISTS strat;
CREATE SCHEMA IF NOT EXISTS rec;
CREATE SCHEMA IF NOT EXISTS bt;
CREATE SCHEMA IF NOT EXISTS paper;
CREATE SCHEMA IF NOT EXISTS ops;

CREATE TABLE ops.app_user (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username        VARCHAR(64)  NOT NULL UNIQUE,
    password_hash   VARCHAR(100) NOT NULL,
    totp_secret_enc VARCHAR(512),
    created_at      TIMESTAMPTZ  NOT NULL,
    last_login_at   TIMESTAMPTZ
);

-- Encrypted credentials (AES-256-GCM); the master key lives outside the database.
CREATE TABLE ops.secret (
    name       VARCHAR(128) PRIMARY KEY,
    ciphertext BYTEA        NOT NULL,
    key_id     VARCHAR(64)  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE ops.job (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_type    VARCHAR(32) NOT NULL,
    status      VARCHAR(16) NOT NULL
        CHECK (status IN ('PENDING', 'RUNNING', 'PAUSED', 'FAILED', 'DONE', 'CANCELLED')),
    payload     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    attempts    INT         NOT NULL DEFAULT 0,
    last_error  TEXT,
    next_run_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at  TIMESTAMPTZ,
    finished_at TIMESTAMPTZ
);
CREATE INDEX job_status_next_run_idx ON ops.job (status, next_run_at);

-- ShedLock table, used once scheduled jobs run in Phase 2.
CREATE TABLE ops.shedlock (
    name       VARCHAR(64)  PRIMARY KEY,
    lock_until TIMESTAMPTZ  NOT NULL,
    locked_at  TIMESTAMPTZ  NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

CREATE TABLE ops.audit_event (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL,
    actor       VARCHAR(16) NOT NULL CHECK (actor IN ('USER', 'SYSTEM')),
    actor_name  VARCHAR(64),
    event_type  VARCHAR(64) NOT NULL,
    entity_type VARCHAR(64),
    entity_id   VARCHAR(128),
    details     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    prev_hash   CHAR(64)    NOT NULL,
    hash        CHAR(64)    NOT NULL UNIQUE
);
CREATE INDEX audit_event_entity_idx ON ops.audit_event (entity_type, entity_id);
CREATE INDEX audit_event_occurred_at_idx ON ops.audit_event (occurred_at);

CREATE FUNCTION ops.reject_audit_modification() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'ops.audit_event is append-only (% rejected)', TG_OP;
END;
$$;

CREATE TRIGGER audit_event_append_only
    BEFORE UPDATE OR DELETE ON ops.audit_event
    FOR EACH ROW EXECUTE FUNCTION ops.reject_audit_modification();

CREATE TRIGGER audit_event_no_truncate
    BEFORE TRUNCATE ON ops.audit_event
    FOR EACH STATEMENT EXECUTE FUNCTION ops.reject_audit_modification();
