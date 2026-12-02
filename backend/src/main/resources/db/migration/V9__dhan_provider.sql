-- Phase 12: Dhan is a second read-only provider. Login stays unimplemented.

ALTER TABLE ref.provider_instrument DROP CONSTRAINT provider_instrument_provider_check;
ALTER TABLE ref.provider_instrument ADD CONSTRAINT provider_instrument_provider_check
    CHECK (provider IN ('ANGEL_ONE', 'UPSTOX', 'DHAN'));

ALTER TABLE md.sync_job DROP CONSTRAINT sync_job_provider_check;
ALTER TABLE md.sync_job ADD CONSTRAINT sync_job_provider_check
    CHECK (provider IN ('ANGEL_ONE', 'UPSTOX', 'DHAN'));

ALTER TABLE md.provider_status DROP CONSTRAINT provider_status_provider_check;
ALTER TABLE md.provider_status ADD CONSTRAINT provider_status_provider_check
    CHECK (provider IN ('ANGEL_ONE', 'UPSTOX', 'DHAN'));
