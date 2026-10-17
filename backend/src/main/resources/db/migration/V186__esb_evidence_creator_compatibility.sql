-- Bring pre-ESB evidence rows up to the ESB-1 attribution contract.
ALTER TABLE esb_event_evidence ADD COLUMN IF NOT EXISTS created_by VARCHAR(150);
UPDATE esb_event_evidence SET created_by = 'SYSTEM_MIGRATED' WHERE created_by IS NULL;
ALTER TABLE esb_event_evidence ALTER COLUMN created_by SET NOT NULL;
