-- Phase 8: paper positions. Outcomes are new rows; recommendations stay unchanged.

CREATE TABLE paper.portfolio (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name              VARCHAR(64)    NOT NULL,
    starting_capital  NUMERIC(18, 2) NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE TABLE paper.position (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    portfolio_id       BIGINT         NOT NULL REFERENCES paper.portfolio (id),
    recommendation_id  UUID           NOT NULL REFERENCES rec.recommendation (id),
    instrument_id      BIGINT         NOT NULL,
    status             VARCHAR(16)    NOT NULL,
    qty                INT            NOT NULL,
    stop_loss          NUMERIC(18, 4) NOT NULL,
    target             NUMERIC(18, 4) NOT NULL,
    opened_at          TIMESTAMPTZ,
    closed_at          TIMESTAMPTZ,
    exit_reason        VARCHAR(16)
);

CREATE TABLE paper.fill (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    position_id BIGINT         NOT NULL REFERENCES paper.position (id),
    fill_time   TIMESTAMPTZ    NOT NULL,
    price       NUMERIC(18, 4) NOT NULL,
    qty         INT            NOT NULL,
    side        VARCHAR(8)     NOT NULL,
    charges     JSONB          NOT NULL,
    slippage    NUMERIC(18, 4) NOT NULL
);

CREATE TABLE paper.outcome (
    recommendation_id UUID PRIMARY KEY REFERENCES rec.recommendation (id),
    exit_reason       VARCHAR(16)    NOT NULL,
    realized_r        NUMERIC(12, 4) NOT NULL,
    mfe               NUMERIC(18, 4) NOT NULL,
    mae               NUMERIC(18, 4) NOT NULL,
    net_pnl           NUMERIC(18, 4) NOT NULL
);
