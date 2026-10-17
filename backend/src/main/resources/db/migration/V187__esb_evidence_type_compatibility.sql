-- Classify legacy evidence rows before enforcing the ESB evidence contract.
ALTER TABLE esb_event_evidence ADD COLUMN IF NOT EXISTS evidence_type VARCHAR(60);
UPDATE esb_event_evidence SET evidence_type = 'MIGRATED_EVIDENCE' WHERE evidence_type IS NULL;
ALTER TABLE esb_event_evidence ALTER COLUMN evidence_type SET NOT NULL;
