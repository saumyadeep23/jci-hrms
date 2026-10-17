-- Complete common-envelope fields absent from the original ledger prototype.
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS event_description TEXT;
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS event_snapshot JSONB NOT NULL DEFAULT '{}'::jsonb;
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS source_transaction_id VARCHAR(150);
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS evidentiary_status VARCHAR(40);
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS workflow_status VARCHAR(40) NOT NULL DEFAULT 'APPROVED';
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS evidence_completeness VARCHAR(40);
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS event_status VARCHAR(40) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS created_by VARCHAR(150) NOT NULL DEFAULT 'SYSTEM_MIGRATED';
