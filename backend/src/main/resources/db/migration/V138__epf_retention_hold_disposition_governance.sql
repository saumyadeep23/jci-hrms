-- P4-C: governed evidence only. Retention due is not purge authority.
CREATE TABLE retention_policy_revisions (
 id BIGSERIAL PRIMARY KEY, retention_policy_id BIGINT NOT NULL REFERENCES retention_policies(id), revision_number BIGINT NOT NULL,
 effective_from DATE NOT NULL, effective_to DATE, retention_mode VARCHAR(20) NOT NULL, retention_period INTEGER,
 retention_unit VARCHAR(10), retention_basis VARCHAR(40), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_retention_policy_revision UNIQUE(retention_policy_id, revision_number),
 CONSTRAINT ck_retention_revision_window CHECK(effective_to IS NULL OR effective_to > effective_from)
);
CREATE TABLE employee_document_retention_applications (
 id BIGSERIAL PRIMARY KEY, document_id BIGINT NOT NULL REFERENCES employee_documents(id), policy_revision_id BIGINT NOT NULL REFERENCES retention_policy_revisions(id),
 basis_date DATE, retention_due_date DATE, eligibility_status VARCHAR(32) NOT NULL, calculated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_document_retention_application UNIQUE(document_id, policy_revision_id),
 CONSTRAINT ck_retention_application_status CHECK(eligibility_status IN ('RETENTION_ACTIVE','DISPOSITION_ELIGIBLE','CONFIGURATION_EXCEPTION','PERMANENT'))
);
CREATE TABLE employee_document_holds (
 id BIGSERIAL PRIMARY KEY, target_kind VARCHAR(20) NOT NULL, target_document_id BIGINT REFERENCES employee_documents(id), target_employee_id BIGINT REFERENCES employees(id), target_document_type_id BIGINT REFERENCES document_types(id),
 case_reference VARCHAR(150), basis VARCHAR(100) NOT NULL, reason TEXT NOT NULL, authority VARCHAR(150), owner VARCHAR(150), status VARCHAR(20) NOT NULL,
 placed_by_employee_id BIGINT NOT NULL REFERENCES employees(id), placed_at TIMESTAMPTZ NOT NULL DEFAULT now(), review_at TIMESTAMPTZ, expires_at TIMESTAMPTZ,
 released_by_employee_id BIGINT REFERENCES employees(id), released_at TIMESTAMPTZ, release_reason TEXT, version BIGINT NOT NULL DEFAULT 0, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT ck_hold_target CHECK((target_kind='DOCUMENT' AND target_document_id IS NOT NULL AND target_employee_id IS NULL AND target_document_type_id IS NULL) OR (target_kind='EMPLOYEE' AND target_document_id IS NULL AND target_employee_id IS NOT NULL AND target_document_type_id IS NULL) OR (target_kind='DOCUMENT_TYPE' AND target_document_id IS NULL AND target_employee_id IS NULL AND target_document_type_id IS NOT NULL)),
 CONSTRAINT ck_hold_status CHECK(status IN ('ACTIVE','RELEASED','EXPIRED')),
 CONSTRAINT ck_hold_expiry CHECK(expires_at IS NOT NULL AND expires_at > placed_at),
 CONSTRAINT ck_hold_release CHECK((status='RELEASED' AND released_by_employee_id IS NOT NULL AND released_at IS NOT NULL AND release_reason IS NOT NULL) OR status <> 'RELEASED')
);
CREATE TABLE employee_document_dispositions (
 id BIGSERIAL PRIMARY KEY, document_id BIGINT NOT NULL REFERENCES employee_documents(id), retention_application_id BIGINT NOT NULL REFERENCES employee_document_retention_applications(id),
 status VARCHAR(40) NOT NULL, requested_by_employee_id BIGINT NOT NULL REFERENCES employees(id), requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 approved_by_employee_id BIGINT REFERENCES employees(id), approved_at TIMESTAMPTZ, rejection_reason TEXT, version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT ck_disposition_status CHECK(status IN ('PENDING_APPROVAL','APPROVED','REJECTED','BLOCKED_BY_HOLD','EXECUTION_PENDING','EXECUTING','EXECUTED','EXECUTION_FAILED_RETRYABLE','EXECUTION_FAILED_TERMINAL')),
 CONSTRAINT ck_disposition_maker_checker CHECK(approved_by_employee_id IS NULL OR approved_by_employee_id <> requested_by_employee_id)
);
CREATE TABLE employee_document_purge_attempts (
 id BIGSERIAL PRIMARY KEY, disposition_id BIGINT NOT NULL REFERENCES employee_document_dispositions(id), operation_id UUID NOT NULL UNIQUE, attempt_number INTEGER NOT NULL,
 executor_employee_id BIGINT REFERENCES employees(id), storage_outcome VARCHAR(30) NOT NULL, safe_error_code VARCHAR(80), executed_at TIMESTAMPTZ NOT NULL DEFAULT now(), evidence_hash VARCHAR(64),
 CONSTRAINT uq_purge_attempt_number UNIQUE(disposition_id, attempt_number),
 CONSTRAINT ck_purge_outcome CHECK(storage_outcome IN ('PURGED','ALREADY_ABSENT','FAILED_RETRYABLE','FAILED_TERMINAL'))
);
CREATE INDEX ix_document_holds_active ON employee_document_holds(target_document_id,status,expires_at);
CREATE INDEX ix_dispositions_status ON employee_document_dispositions(status,requested_at);
INSERT INTO permissions(code,description) VALUES ('PERSONAL_FILE_HOLD_ADMIN','Administer governed e-Personal File holds'),('PERSONAL_FILE_DISPOSITION_REQUEST','Request e-Personal File disposition'),('PERSONAL_FILE_PURGE_APPROVE','Approve e-Personal File purge disposition'),('PERSONAL_FILE_PURGE_EXECUTE','Execute approved e-Personal File purge') ON CONFLICT(code) DO NOTHING;
