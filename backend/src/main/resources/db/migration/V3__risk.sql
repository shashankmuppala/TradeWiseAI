-- Phase 4: versioned risk policy and cost schedule. Rows are append-only; a change is a new version.

CREATE TABLE strat.risk_policy_version (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    version      VARCHAR(16) NOT NULL UNIQUE,
    config       JSONB       NOT NULL,
    config_hash  CHAR(64)    NOT NULL,
    status       VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'RETIRED')),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE strat.cost_schedule_version (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    version          VARCHAR(16) NOT NULL UNIQUE,
    effective_from   DATE        NOT NULL,
    effective_to     DATE,
    broker_profile   VARCHAR(64) NOT NULL,
    rates            JSONB       NOT NULL,
    verified_by_user BOOLEAN     NOT NULL DEFAULT false,
    notes            TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE FUNCTION strat.reject_version_modification() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION '% is append-only (% rejected)', TG_TABLE_NAME, TG_OP;
END;
$$;

CREATE TRIGGER risk_policy_append_only
    BEFORE UPDATE OR DELETE ON strat.risk_policy_version
    FOR EACH ROW EXECUTE FUNCTION strat.reject_version_modification();

CREATE TRIGGER cost_schedule_append_only
    BEFORE UPDATE OR DELETE ON strat.cost_schedule_version
    FOR EACH ROW EXECUTE FUNCTION strat.reject_version_modification();
