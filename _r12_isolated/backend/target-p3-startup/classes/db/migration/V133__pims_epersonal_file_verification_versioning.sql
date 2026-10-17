-- Forward-only lifecycle state for canonical employee_documents; no second repository.
ALTER TABLE employee_documents
  ADD COLUMN verification_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
  ADD COLUMN verification_remarks TEXT,
  ADD COLUMN verification_actor_employee_id BIGINT REFERENCES employees(id),
  ADD COLUMN verification_decided_at TIMESTAMPTZ,
  ADD COLUMN logical_document_id UUID,
  ADD COLUMN version_number INTEGER,
  ADD COLUMN superseded_at TIMESTAMPTZ,
  ADD COLUMN current_version BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE employee_documents ADD CONSTRAINT ck_employee_document_verification_status CHECK (verification_status IN ('PENDING','VERIFIED','REJECTED'));
CREATE UNIQUE INDEX uq_employee_document_chain_version ON employee_documents(logical_document_id, version_number) WHERE logical_document_id IS NOT NULL;
CREATE UNIQUE INDEX uq_employee_document_current_version ON employee_documents(logical_document_id) WHERE logical_document_id IS NOT NULL AND current_version;
