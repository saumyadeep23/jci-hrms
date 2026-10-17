-- Core field names used by the ESB JPA ledger entity but absent from the
-- original prototype ledger.
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS event_type VARCHAR(80) NOT NULL DEFAULT 'MIGRATED_EVENT';
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS effective_date DATE NOT NULL DEFAULT CURRENT_DATE;
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS event_rank INTEGER NOT NULL DEFAULT 8;
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS part_number VARCHAR(4) NOT NULL DEFAULT 'III';
ALTER TABLE esb_event_ledger ADD COLUMN IF NOT EXISTS ingestion_type VARCHAR(20) NOT NULL DEFAULT 'LEGACY_MANUAL';
