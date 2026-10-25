-- BAS Import Review & Reconciliation control gate.
--
-- Root defect being fixed: BasLogImportService.prepareForReimport() used to flip every active
-- mobile_punches row in a date range to REJECTED before any replacement data had been reviewed,
-- which made AttendanceAggregationService.evaluateDay() (it excludes REJECTED punches) resolve
-- those employee-days to Absent until the new file was uploaded. That method/endpoint is removed
-- entirely (see BasLogImportController/BasLogImportService) and replaced by this staged
-- upload -> review -> submit -> approve -> apply workflow, which never touches mobile_punches or
-- bas_import_rows until a reviewed batch is explicitly applied inside one atomic transaction.
--
-- bas_import_rows keeps its existing V220/V221 shape and role unchanged: it remains the
-- POST-APPLY ledger. bas_staged_rows (new) is the PRE-APPLY review workspace.

-- ---------------------------------------------------------------- bas_import_batches: lifecycle

ALTER TABLE bas_import_batches
    ADD COLUMN workflow_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN source_file_hash VARCHAR(64),
    ADD COLUMN is_reimport BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN submitted_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN submitted_at TIMESTAMPTZ,
    ADD COLUMN submission_acknowledged BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN approved_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN approved_at TIMESTAMPTZ,
    ADD COLUMN applied_at TIMESTAMPTZ,
    ADD COLUMN rejected_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN rejected_at TIMESTAMPTZ,
    ADD COLUMN rejection_reason VARCHAR(1000),
    ADD COLUMN cancelled_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN cancelled_at TIMESTAMPTZ,
    ADD COLUMN rolled_back_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN rolled_back_at TIMESTAMPTZ,
    ADD COLUMN rollback_reason VARCHAR(1000);

ALTER TABLE bas_import_batches
    ADD CONSTRAINT ck_bas_import_batch_workflow_status CHECK (workflow_status IN
        ('DRAFT','VALIDATED','UNDER_REVIEW','SUBMITTED','APPROVED','APPLIED','REJECTED','CANCELLED','FAILED','ROLLED_BACK'));

CREATE INDEX ix_bas_import_batches_workflow_status ON bas_import_batches(workflow_status);

-- ---------------------------------------------------------------- bas_staged_rows: pre-apply review workspace

CREATE TABLE bas_staged_rows (
    id BIGSERIAL PRIMARY KEY,
    batch_id BIGINT NOT NULL REFERENCES bas_import_batches(id) ON DELETE CASCADE,
    source_row_number INTEGER NOT NULL,
    paycode VARCHAR(50),
    employee_id BIGINT REFERENCES employees(id),
    attendance_date DATE,
    region VARCHAR(100),
    location VARCHAR(150),
    device_id VARCHAR(100),
    proposed_in_time TIMESTAMPTZ,
    proposed_out_time TIMESTAMPTZ,
    current_in_time TIMESTAMPTZ,
    current_out_time TIMESTAMPTZ,
    validation_status VARCHAR(30) NOT NULL,
    has_manual_correction BOOLEAN NOT NULL DEFAULT false,
    disposition VARCHAR(30),
    disposition_reason VARCHAR(500),
    diff_reason VARCHAR(500),
    detail VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_bas_staged_row_validation_status CHECK (validation_status IN
        ('VALID','DUPLICATE','UNMATCHED','INCOMPLETE','CONFLICT','SKIPPED_NON_WORKING')),
    CONSTRAINT ck_bas_staged_row_disposition CHECK (disposition IS NULL OR disposition IN
        ('MANUAL_CORRECTION','PENDING_CLASSIFICATION','EXCLUDED')),
    -- disposition only ever applies to an INCOMPLETE (blank-punch) row.
    CONSTRAINT ck_bas_staged_row_disposition_scope CHECK (disposition IS NULL OR validation_status = 'INCOMPLETE'),
    -- EXCLUDED must always carry an audited reason; a correction's own reason lives in bas_row_corrections instead.
    CONSTRAINT ck_bas_staged_row_excluded_reason CHECK (disposition <> 'EXCLUDED' OR disposition_reason IS NOT NULL),
    CONSTRAINT ck_bas_staged_row_disposition_correction_consistency CHECK (
        NOT (disposition IN ('PENDING_CLASSIFICATION','EXCLUDED') AND has_manual_correction))
);
CREATE INDEX ix_bas_staged_rows_batch_date ON bas_staged_rows(batch_id, attendance_date);
CREATE INDEX ix_bas_staged_rows_batch_status ON bas_staged_rows(batch_id, validation_status);
CREATE INDEX ix_bas_staged_rows_batch_employee ON bas_staged_rows(batch_id, employee_id);

-- ---------------------------------------------------------------- bas_row_corrections: audited, append-only

CREATE TABLE bas_row_corrections (
    id BIGSERIAL PRIMARY KEY,
    staged_row_id BIGINT NOT NULL REFERENCES bas_staged_rows(id) ON DELETE CASCADE,
    correction_type VARCHAR(20) NOT NULL,
    original_value TIMESTAMPTZ,
    corrected_value TIMESTAMPTZ NOT NULL,
    reason VARCHAR(500) NOT NULL,
    created_by_employee_id BIGINT REFERENCES employees(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_bas_row_correction_type CHECK (correction_type IN ('ADD_MISSING_IN','ADD_MISSING_OUT'))
);
CREATE INDEX ix_bas_row_corrections_staged_row ON bas_row_corrections(staged_row_id);

-- ---------------------------------------------------------------- mobile_punches: batch provenance for apply/rollback

ALTER TABLE mobile_punches
    ADD COLUMN bas_import_batch_id BIGINT REFERENCES bas_import_batches(id),
    ADD COLUMN superseded_by_batch_id BIGINT REFERENCES bas_import_batches(id);
CREATE INDEX ix_mobile_punches_bas_batch ON mobile_punches(bas_import_batch_id) WHERE bas_import_batch_id IS NOT NULL;
CREATE INDEX ix_mobile_punches_superseded_by_batch ON mobile_punches(superseded_by_batch_id) WHERE superseded_by_batch_id IS NOT NULL;

-- Extend the V229 immutability trigger: a batch rollback rejects the new rows IT created, using
-- its own named rejection_code. Purely additive to the existing allow-list - restoring a row that
-- was superseded is never done by un-rejecting it; rollback instead inserts a fresh clone of the
-- historical evidence as a new row (see BasLogImportService.rollback), so no backward transition
-- is required here.
CREATE OR REPLACE FUNCTION mobile_punches_protect() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'PUNCH_EVIDENCE_IMMUTABLE: a punch is never deleted';
    END IF;

    IF OLD.review_status <> 'REJECTED'
       AND NEW.review_status = 'REJECTED'
       AND NEW.rejection_code IN ('BAS_REIMPORT_SUPERSEDED', 'BAS_APPLY_ROLLED_BACK')
       AND NEW.employee_id IS NOT DISTINCT FROM OLD.employee_id
       AND NEW.punch_time IS NOT DISTINCT FROM OLD.punch_time
       AND NEW.punch_type IS NOT DISTINCT FROM OLD.punch_type
       AND NEW.latitude IS NOT DISTINCT FROM OLD.latitude
       AND NEW.longitude IS NOT DISTINCT FROM OLD.longitude
       AND NEW.client_uuid IS NOT DISTINCT FROM OLD.client_uuid
       AND NEW.attendance_date IS NOT DISTINCT FROM OLD.attendance_date
       AND NEW.client_captured_at IS NOT DISTINCT FROM OLD.client_captured_at
       AND NEW.server_received_at IS NOT DISTINCT FROM OLD.server_received_at
       AND NEW.device_id IS NOT DISTINCT FROM OLD.device_id
       AND NEW.registered_device_id IS NOT DISTINCT FROM OLD.registered_device_id
       AND NEW.verification_result IS NOT DISTINCT FROM OLD.verification_result
       AND NEW.source IS NOT DISTINCT FROM OLD.source THEN
        RETURN NEW;
    END IF;

    IF NEW.employee_id IS DISTINCT FROM OLD.employee_id OR NEW.punch_time IS DISTINCT FROM OLD.punch_time OR NEW.punch_type IS DISTINCT FROM OLD.punch_type
       OR NEW.latitude IS DISTINCT FROM OLD.latitude OR NEW.longitude IS DISTINCT FROM OLD.longitude OR NEW.client_uuid IS DISTINCT FROM OLD.client_uuid
       OR NEW.attendance_date IS DISTINCT FROM OLD.attendance_date OR NEW.client_captured_at IS DISTINCT FROM OLD.client_captured_at
       OR NEW.server_received_at IS DISTINCT FROM OLD.server_received_at OR NEW.device_id IS DISTINCT FROM OLD.device_id
       OR NEW.registered_device_id IS DISTINCT FROM OLD.registered_device_id OR NEW.verification_result IS DISTINCT FROM OLD.verification_result
       OR NEW.source IS DISTINCT FROM OLD.source OR NEW.rejection_code IS DISTINCT FROM OLD.rejection_code
       OR (OLD.review_status = 'REJECTED' AND NEW.review_status IS DISTINCT FROM OLD.review_status) THEN
        RAISE EXCEPTION 'PUNCH_EVIDENCE_IMMUTABLE: the evidence of a punch cannot be changed';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- ---------------------------------------------------------------- RBAC

INSERT INTO permissions (code, description) VALUES
    ('BAS_IMPORT_VIEW',
     'View BAS import batches, staged review rows, and the review/submission summary'),
    ('BAS_IMPORT_PREPARE',
     'Upload a BAS workbook, revalidate a batch, add a manual correction or disposition to a '
     'staged row, submit a batch for approval, and cancel a batch not yet approved'),
    ('BAS_IMPORT_APPROVE',
     'Approve, reject, apply, and roll back a submitted/applied BAS import batch. Self-approval '
     'by the same HR_ADMIN who prepared the batch is permitted - this is an ordinary HR_ADMIN '
     'action, not a maker-checker workflow')
ON CONFLICT (code) DO NOTHING;

-- HR_ADMIN_PERS / HR_ADMIN_EST: may upload and prepare/review a batch, never approve or apply.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'BAS_IMPORT_VIEW'),
    ('HR_ADMIN_PERS', 'BAS_IMPORT_PREPARE'),
    ('HR_ADMIN_EST', 'BAS_IMPORT_VIEW'),
    ('HR_ADMIN_EST', 'BAS_IMPORT_PREPARE')
ON CONFLICT DO NOTHING;

-- HR_ADMIN / SYSTEM_ADMIN: full authority, including approve/apply/rollback and self-approval.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'BAS_IMPORT_VIEW'),
    ('HR_ADMIN', 'BAS_IMPORT_PREPARE'),
    ('HR_ADMIN', 'BAS_IMPORT_APPROVE'),
    ('SYSTEM_ADMIN', 'BAS_IMPORT_VIEW'),
    ('SYSTEM_ADMIN', 'BAS_IMPORT_PREPARE'),
    ('SYSTEM_ADMIN', 'BAS_IMPORT_APPROVE')
ON CONFLICT DO NOTHING;
