-- Phase 9: notification outbox. A failed delivery stays visible.

CREATE TABLE ops.notification (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_type VARCHAR(32)  NOT NULL,
    dedupe_key VARCHAR(128) NOT NULL,
    body       TEXT         NOT NULL,
    status     VARCHAR(16)  NOT NULL,
    attempts   INT          NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX notification_dedupe ON ops.notification (dedupe_key, created_at);
