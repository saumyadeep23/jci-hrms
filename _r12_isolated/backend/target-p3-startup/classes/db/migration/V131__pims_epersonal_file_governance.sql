-- PIMS Phase 2C: additive governance over the existing employee_documents binary store.
-- Existing rows intentionally remain LEGACY/UNCLASSIFIED and receive no visibility grant.
CREATE TABLE document_types (
    id BIGSERIAL PRIMARY KEY, code VARCHAR(60) NOT NULL UNIQUE, display_name VARCHAR(150) NOT NULL,
    category VARCHAR(50), description TEXT, active BOOLEAN NOT NULL DEFAULT TRUE,
    allowed_mime_types TEXT, max_file_size_bytes BIGINT, verification_required BOOLEAN NOT NULL DEFAULT FALSE,
    document_date_required BOOLEAN NOT NULL DEFAULT FALSE, effective_date_required BOOLEAN NOT NULL DEFAULT FALSE,
    expiry_date_applicable BOOLEAN NOT NULL DEFAULT FALSE, reference_number_applicable BOOLEAN NOT NULL DEFAULT FALSE,
    issuing_authority_applicable BOOLEAN NOT NULL DEFAULT FALSE, versioning_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    default_confidentiality VARCHAR(30) NOT NULL DEFAULT 'NORMAL_HR', retention_policy_id BIGINT,
    sort_order INTEGER NOT NULL DEFAULT 0, version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_document_type_confidentiality CHECK (default_confidentiality IN ('NORMAL_HR','RESTRICTED_HR','HIGHLY_CONFIDENTIAL'))
);

CREATE TABLE retention_policies (
    id BIGSERIAL PRIMARY KEY, code VARCHAR(60) NOT NULL UNIQUE, name VARCHAR(150) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE, retention_mode VARCHAR(20) NOT NULL,
    retention_period INTEGER, retention_unit VARCHAR(10), retention_basis VARCHAR(40),
    disposition_behavior VARCHAR(40) NOT NULL DEFAULT 'REVIEW_REQUIRED', legal_hold_applicable BOOLEAN NOT NULL DEFAULT TRUE,
    effective_from DATE NOT NULL DEFAULT CURRENT_DATE, effective_to DATE, description TEXT, version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_retention_mode CHECK (retention_mode IN ('FINITE','PERMANENT')),
    CONSTRAINT ck_retention_finite CHECK ((retention_mode = 'PERMANENT' AND retention_period IS NULL AND retention_unit IS NULL AND retention_basis IS NULL) OR
      (retention_mode = 'FINITE' AND retention_period > 0 AND retention_unit IN ('DAYS','MONTHS','YEARS') AND retention_basis IN ('UPLOAD_DATE','DOCUMENT_DATE','EFFECTIVE_DATE','EMPLOYEE_SEPARATION_DATE','DOCUMENT_EXPIRY_DATE','SUPERSEDED_DATE')))
);
ALTER TABLE document_types ADD CONSTRAINT fk_document_types_retention_policy FOREIGN KEY (retention_policy_id) REFERENCES retention_policies(id);

CREATE TABLE document_visibility_rules (
    id BIGSERIAL PRIMARY KEY, document_type_id BIGINT NOT NULL REFERENCES document_types(id) ON DELETE CASCADE,
    actor_class VARCHAR(40) NOT NULL, metadata_view BOOLEAN NOT NULL DEFAULT FALSE, preview BOOLEAN NOT NULL DEFAULT FALSE,
    download BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_document_visibility_rule UNIQUE(document_type_id, actor_class),
    CONSTRAINT ck_visibility_actions CHECK ((NOT preview OR metadata_view) AND (NOT download OR metadata_view))
);

ALTER TABLE employee_documents
  ADD COLUMN document_type_id BIGINT REFERENCES document_types(id),
  ADD COLUMN original_filename VARCHAR(255), ADD COLUMN canonical_filename VARCHAR(255),
  ADD COLUMN sha256 VARCHAR(64), ADD COLUMN source_context VARCHAR(100),
  ADD COLUMN provenance VARCHAR(40) NOT NULL DEFAULT 'LEGACY',
  ADD COLUMN confidentiality VARCHAR(30) NOT NULL DEFAULT 'RESTRICTED_HR',
  ADD COLUMN document_date DATE, ADD COLUMN effective_date DATE, ADD COLUMN expiry_date DATE,
  ADD COLUMN reference_number VARCHAR(150), ADD COLUMN issuing_authority VARCHAR(200),
  ADD COLUMN supersedes_document_id BIGINT REFERENCES employee_documents(id),
  ADD COLUMN retention_policy_id BIGINT REFERENCES retention_policies(id), ADD COLUMN retention_policy_version BIGINT,
  ADD COLUMN legal_hold BOOLEAN NOT NULL DEFAULT FALSE, ADD COLUMN legal_hold_reason TEXT,
  ADD COLUMN legal_hold_placed_at TIMESTAMPTZ, ADD COLUMN legal_hold_released_at TIMESTAMPTZ,
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE employee_documents ADD CONSTRAINT ck_employee_documents_confidentiality CHECK (confidentiality IN ('NORMAL_HR','RESTRICTED_HR','HIGHLY_CONFIDENTIAL'));
CREATE INDEX idx_employee_documents_type ON employee_documents(document_type_id);
CREATE INDEX idx_document_visibility_type ON document_visibility_rules(document_type_id);

-- Configuration permissions are intentionally separate from document-content authority.
INSERT INTO permissions (code, description) VALUES
 ('PERSONAL_FILE_CONFIG_VIEW','View e-Personal File configuration'),
 ('PERSONAL_FILE_DOCUMENT_TYPE_ADMIN','Administer e-Personal File document types'),
 ('PERSONAL_FILE_VISIBILITY_ADMIN','Administer e-Personal File visibility rules'),
 ('PERSONAL_FILE_RETENTION_ADMIN','Administer e-Personal File retention policies')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions (role_code, permission_code)
 SELECT 'SYSTEM_ADMIN', p.code FROM permissions p WHERE p.code IN ('PERSONAL_FILE_CONFIG_VIEW','PERSONAL_FILE_DOCUMENT_TYPE_ADMIN','PERSONAL_FILE_VISIBILITY_ADMIN','PERSONAL_FILE_RETENTION_ADMIN')
ON CONFLICT DO NOTHING;
