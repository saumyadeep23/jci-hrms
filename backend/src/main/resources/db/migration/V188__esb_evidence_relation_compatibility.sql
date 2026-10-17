-- Legacy evidence prototypes stored path metadata only.  Add the ESB entity's
-- authoritative references without discarding historical rows that cannot be
-- reliably back-linked automatically.
ALTER TABLE esb_event_evidence ADD COLUMN IF NOT EXISTS esb_event_ledger_id BIGINT REFERENCES esb_event_ledger(id);
ALTER TABLE esb_event_evidence ADD COLUMN IF NOT EXISTS document_id BIGINT REFERENCES employee_documents(id);
