-- Compatibility bridge for an ESB evidence prototype that predates the
-- common ESB-1 audit-field convention.  Forward-only: V179 is already in
-- Flyway history and must not be changed after successful application.
ALTER TABLE esb_event_evidence
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();
