-- Phase 6: stored backtest runs. Metrics are written once when the run finishes.

CREATE TABLE bt.backtest_run (
    id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    style                  VARCHAR(16)    NOT NULL,
    universe_mode          VARCHAR(32)    NOT NULL,
    cost_schedule_version  VARCHAR(64)    NOT NULL,
    costs_verified         BOOLEAN        NOT NULL,
    slippage               NUMERIC(12, 4) NOT NULL,
    status                 VARCHAR(16)    NOT NULL,
    metrics                JSONB          NOT NULL DEFAULT '{}'::jsonb,
    warnings               JSONB          NOT NULL DEFAULT '[]'::jsonb,
    created_at             TIMESTAMPTZ    NOT NULL DEFAULT now(),
    finished_at            TIMESTAMPTZ
);

CREATE TABLE bt.backtest_fold (
    run_id      BIGINT      NOT NULL REFERENCES bt.backtest_run (id),
    fold_no     INT         NOT NULL,
    kind        VARCHAR(16) NOT NULL,
    trade_count INT         NOT NULL,
    net_pnl     NUMERIC     NOT NULL,
    PRIMARY KEY (run_id, fold_no)
);

CREATE TABLE bt.backtest_trade (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_id        BIGINT         NOT NULL REFERENCES bt.backtest_run (id),
    instrument_id BIGINT         NOT NULL,
    entry_time    TIMESTAMPTZ    NOT NULL,
    entry_price   NUMERIC(18, 4) NOT NULL,
    exit_time     TIMESTAMPTZ    NOT NULL,
    exit_price    NUMERIC(18, 4) NOT NULL,
    qty           INT            NOT NULL,
    gross_pnl     NUMERIC(18, 4) NOT NULL,
    charges       JSONB          NOT NULL,
    slippage_cost NUMERIC(18, 4) NOT NULL,
    net_pnl       NUMERIC(18, 4) NOT NULL,
    exit_reason   VARCHAR(16)    NOT NULL,
    fold_kind     VARCHAR(16)    NOT NULL
);

CREATE TABLE bt.backtest_equity (
    run_id   BIGINT         NOT NULL REFERENCES bt.backtest_run (id),
    ts       TIMESTAMPTZ    NOT NULL,
    equity   NUMERIC(18, 4) NOT NULL,
    drawdown NUMERIC(10, 4) NOT NULL,
    PRIMARY KEY (run_id, ts)
);
