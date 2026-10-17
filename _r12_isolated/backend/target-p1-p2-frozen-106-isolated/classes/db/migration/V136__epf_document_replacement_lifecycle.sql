-- P2 e-Personal File replacement lifecycle: forward-only defence in depth over the V133 chain model (no new repository, no rewrite of V133).
-- Document-type replacement policy reuses the V131 column document_types.versioning_allowed (default FALSE = fail closed); no new policy column.


-- Server-recorded uploader (actor) of a version; the subject remains employee_id. Legacy rows stay NULL.
ALTER TABLE employee_documents ADD COLUMN uploaded_by_employee_id BIGINT REFERENCES employees(id);

-- Only ONE undecided (PENDING) version per logical chain: a second conflicting replacement can never be committed, even by a racing transaction.
CREATE UNIQUE INDEX uq_employee_document_chain_pending ON employee_documents(logical_document_id)
  WHERE logical_document_id IS NOT NULL AND verification_status = 'PENDING';

-- A chain member always carries a positive version; a CURRENT version is always VERIFIED and never superseded.
ALTER TABLE employee_documents ADD CONSTRAINT ck_employee_document_chain_version CHECK (logical_document_id IS NULL OR (version_number IS NOT NULL AND version_number >= 1));
ALTER TABLE employee_documents ADD CONSTRAINT ck_employee_document_current_is_verified CHECK (NOT current_version OR (verification_status = 'VERIFIED' AND superseded_at IS NULL));

-- A decided version (VERIFIED / REJECTED) is immutable evidence: binary identity, chain identity and the decision cannot be rewritten through any ordinary UPDATE.
-- Only the supersession fields (current_version, superseded_at), legal_hold and the optimistic version remain writable, and a superseded version can never be revived.
CREATE FUNCTION employee_documents_protect_decided() RETURNS trigger AS $$
BEGIN
  IF OLD.verification_status IN ('VERIFIED', 'REJECTED') THEN
    IF NEW.verification_status IS DISTINCT FROM OLD.verification_status
       OR NEW.file_s3_key IS DISTINCT FROM OLD.file_s3_key
       OR NEW.sha256 IS DISTINCT FROM OLD.sha256
       OR NEW.mime_type IS DISTINCT FROM OLD.mime_type
       OR NEW.file_size_bytes IS DISTINCT FROM OLD.file_size_bytes
       OR NEW.original_filename IS DISTINCT FROM OLD.original_filename
       OR NEW.employee_id IS DISTINCT FROM OLD.employee_id
       OR NEW.uploaded_by_employee_id IS DISTINCT FROM OLD.uploaded_by_employee_id
       OR NEW.document_type_id IS DISTINCT FROM OLD.document_type_id
       OR NEW.logical_document_id IS DISTINCT FROM OLD.logical_document_id
       OR NEW.version_number IS DISTINCT FROM OLD.version_number
       OR NEW.verification_actor_employee_id IS DISTINCT FROM OLD.verification_actor_employee_id
       OR NEW.verification_decided_at IS DISTINCT FROM OLD.verification_decided_at
       OR NEW.verification_remarks IS DISTINCT FROM OLD.verification_remarks THEN
      RAISE EXCEPTION 'employee_documents: a decided document version is immutable' USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF OLD.superseded_at IS NOT NULL AND (NEW.superseded_at IS DISTINCT FROM OLD.superseded_at OR NEW.current_version) THEN
      RAISE EXCEPTION 'employee_documents: a superseded document version cannot be revived' USING ERRCODE = 'integrity_constraint_violation';
    END IF;
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_employee_documents_protect_decided BEFORE UPDATE ON employee_documents FOR EACH ROW EXECUTE FUNCTION employee_documents_protect_decided();
