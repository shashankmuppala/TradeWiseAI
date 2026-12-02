-- Phase 11: point-in-time fundamentals. Rows are loaded only when asked; startup does not seed them.

CREATE TABLE fa.fact (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    instrument_id BIGINT         NOT NULL REFERENCES ref.instrument (id),
    metric        VARCHAR(32)    NOT NULL,
    value         NUMERIC        NOT NULL,
    period_end    DATE           NOT NULL,
    published_at  TIMESTAMPTZ    NOT NULL
);
