-- P3 e-Personal File security admission.  Existing document versions remain historically truthful.
CREATE TABLE privacy_notices (
 id BIGSERIAL PRIMARY KEY, code VARCHAR(80) NOT NULL, version VARCHAR(40) NOT NULL,
 notice_text TEXT NOT NULL, contact_text VARCHAR(500) NOT NULL, effective_from TIMESTAMPTZ NOT NULL,
 effective_to TIMESTAMPTZ, active BOOLEAN NOT NULL DEFAULT TRUE, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT uq_privacy_notice_version UNIQUE(code, version),
 CONSTRAINT ck_privacy_notice_window CHECK(effective_to IS NULL OR effective_to > effective_from)
);
CREATE TABLE privacy_notice_acknowledgements (
 id BIGSERIAL PRIMARY KEY, notice_id BIGINT NOT NULL REFERENCES privacy_notices(id), actor_employee_id BIGINT NOT NULL REFERENCES employees(id),
 subject_employee_id BIGINT NOT NULL REFERENCES employees(id), correlation_id UUID NOT NULL UNIQUE, source VARCHAR(20) NOT NULL,
 displayed_at TIMESTAMPTZ NOT NULL, acknowledged_at TIMESTAMPTZ NOT NULL DEFAULT now(), consumed_at TIMESTAMPTZ,
 CONSTRAINT ck_privacy_ack_source CHECK(source IN ('INITIAL','REPLACEMENT'))
);
CREATE INDEX ix_privacy_ack_actor_subject ON privacy_notice_acknowledgements(actor_employee_id, subject_employee_id, acknowledged_at DESC);
CREATE TABLE personal_file_security_intakes (
 correlation_id UUID PRIMARY KEY, actor_employee_id BIGINT NOT NULL REFERENCES employees(id), subject_employee_id BIGINT NOT NULL REFERENCES employees(id),
 source_document_id BIGINT REFERENCES employee_documents(id), document_type_id BIGINT NOT NULL REFERENCES document_types(id), source VARCHAR(20) NOT NULL,
 state VARCHAR(32) NOT NULL, reason_code VARCHAR(80), scan_provider VARCHAR(80), scan_engine_version VARCHAR(80), redaction_policy_version VARCHAR(40),
 admitted_document_id BIGINT REFERENCES employee_documents(id), created_at TIMESTAMPTZ NOT NULL DEFAULT now(), completed_at TIMESTAMPTZ,
 CONSTRAINT ck_pf_security_intake_source CHECK(source IN ('INITIAL','REPLACEMENT')),
 CONSTRAINT ck_pf_security_intake_state CHECK(state IN ('ADMITTED','REJECTED_MALWARE','REJECTED_SECURITY','REVIEW_REQUIRED','PROCESSING_FAILED'))
);
CREATE INDEX ix_pf_security_intake_subject ON personal_file_security_intakes(subject_employee_id, created_at DESC);
CREATE TABLE security_event_stream_heads (stream_key VARCHAR(80) PRIMARY KEY, next_sequence BIGINT NOT NULL, last_hash VARCHAR(64) NOT NULL);
CREATE TABLE security_events (
 id BIGSERIAL PRIMARY KEY, stream_key VARCHAR(80) NOT NULL, sequence BIGINT NOT NULL, previous_hash VARCHAR(64), event_hash VARCHAR(64) NOT NULL,
 category VARCHAR(80) NOT NULL, severity VARCHAR(16) NOT NULL, actor_employee_id BIGINT REFERENCES employees(id), subject_employee_id BIGINT REFERENCES employees(id),
 correlation_id UUID, resource_type VARCHAR(80), resource_id BIGINT, reason_code VARCHAR(80), safe_context JSONB NOT NULL DEFAULT '{}'::jsonb, occurred_at TIMESTAMPTZ NOT NULL,
 CONSTRAINT uq_security_event_sequence UNIQUE(stream_key, sequence),
 CONSTRAINT ck_security_event_severity CHECK(severity IN ('INFO','WARNING','HIGH','CRITICAL'))
);
CREATE INDEX ix_security_events_subject_time ON security_events(subject_employee_id, occurred_at DESC);
INSERT INTO permissions(code,description) VALUES
 ('PERSONAL_FILE_SECURITY_CONFIG','Configure e-Personal File security-admission policy'),
 ('PERSONAL_FILE_SECURITY_REVIEW','Review e-Personal File security-admission metadata')
ON CONFLICT(code) DO NOTHING;
