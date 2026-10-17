-- ESB-2: controlled legacy digitisation staging. Drafts are never the official ledger.
CREATE TABLE esb_legacy_draft (
    id BIGSERIAL PRIMARY KEY,
    esb_master_id BIGINT NOT NULL REFERENCES esb_master(id),
    part_number VARCHAR(4) NOT NULL CHECK (part_number IN ('I','II','III','IV','V','VI')),
    event_category VARCHAR(80) NOT NULL,
    event_rank INTEGER NOT NULL CHECK (event_rank BETWEEN 1 AND 8),
    effective_date DATE NOT NULL,
    order_date DATE,
    order_reference VARCHAR(150),
    event_data JSONB NOT NULL DEFAULT '{}'::jsonb,
    evidentiary_status VARCHAR(40),
    workflow_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (workflow_status IN ('DRAFT','SUBMITTED','RETURNED','APPROVED','REJECTED')),
    rejection_reason TEXT,
    created_by VARCHAR(150) NOT NULL,
    reviewer_id VARCHAR(150),
    created_at_ist TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at_ist TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_esb_legacy_draft_queue ON esb_legacy_draft(workflow_status, esb_master_id, created_at_ist);

CREATE TABLE esb_legacy_draft_evidence (
    id BIGSERIAL PRIMARY KEY,
    draft_id BIGINT NOT NULL REFERENCES esb_legacy_draft(id) ON DELETE CASCADE,
    document_id BIGINT NOT NULL REFERENCES employee_documents(id),
    evidence_type VARCHAR(60) NOT NULL,
    is_opening_leave_balance_sheet BOOLEAN NOT NULL DEFAULT FALSE,
    attached_by VARCHAR(150) NOT NULL,
    attached_at_ist TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(draft_id, document_id)
);
CREATE INDEX idx_esb_legacy_draft_evidence_draft ON esb_legacy_draft_evidence(draft_id);
