ALTER TABLE esb_event_ledger
    ADD COLUMN IF NOT EXISTS evidence_completeness_status VARCHAR(50) NOT NULL DEFAULT 'COMPLETE'
        CHECK (evidence_completeness_status IN ('COMPLETE','PARTIAL','MISSING_REQUIRED_EVIDENCE','NOT_REQUIRED'));
ALTER TABLE esb_event_ledger
    ADD COLUMN IF NOT EXISTS parent_event_id BIGINT REFERENCES esb_event_ledger(id);

CREATE TABLE IF NOT EXISTS esb_reconciliation_queue (
    id BIGSERIAL PRIMARY KEY,
    esb_master_id BIGINT NOT NULL REFERENCES esb_master(id),
    event_id BIGINT NOT NULL REFERENCES esb_event_ledger(id),
    issue_type VARCHAR(40) NOT NULL CHECK (issue_type IN ('MISSING_EVIDENCE','DATA_DISCREPANCY','UNVERIFIED_LEGACY')),
    description TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','IN_REVIEW','RESOLVED')),
    resolved_by VARCHAR(150),
    resolved_at_ist TIMESTAMPTZ,
    created_at_ist TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_esb_reconciliation_pending ON esb_reconciliation_queue(status, esb_master_id, created_at_ist);
CREATE UNIQUE INDEX IF NOT EXISTS uq_esb_reconciliation_open_issue ON esb_reconciliation_queue(event_id, issue_type) WHERE status IN ('PENDING','IN_REVIEW');
