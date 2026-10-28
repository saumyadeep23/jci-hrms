-- Durable cleanup of attachments belonging exclusively to never-submitted medical drafts.
CREATE TABLE medical_draft_document_cleanup (
 id BIGSERIAL PRIMARY KEY,
 claim_id BIGINT NOT NULL REFERENCES medical_claims(id),
 employee_code VARCHAR(20) NOT NULL,
 storage_key VARCHAR(500) NOT NULL,
 operation_id UUID NOT NULL UNIQUE,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 completed_at TIMESTAMPTZ,
 attempts INTEGER NOT NULL DEFAULT 0,
 last_failure VARCHAR(100),
 UNIQUE(claim_id,storage_key)
);
CREATE INDEX ix_medical_draft_cleanup_pending ON medical_draft_document_cleanup(id) WHERE completed_at IS NULL;
