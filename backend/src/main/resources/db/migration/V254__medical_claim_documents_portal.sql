-- V254: MED-2 - Medical Bill Workspace: Claims Portal Foundation + Document Capture
--
-- 1) MEDICAL_CLAIM_SUBMIT (SELF scope, mirrors TRAVEL_CLAIM_SUBMIT from V209) - the new, properly
--    ownership-scoped employee-portal endpoints (MedicalClaimPortalController) that create a claim
--    shell and list/view only the caller's own claims. This is additive: it does NOT touch
--    medical_claims' existing columns/constraints (V9) or re-enable the pre-existing, disabled
--    MedicalClaimController (api/reimbursements/medical, still gated by
--    hrms.features.medical-claims.enabled=false) - see MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md's
--    "Known pre-existing defect" note for why that controller stays off.
-- 2) medical_claim_ref_seq - claim numbers are now generated server-side at draft-creation time
--    (not caller-supplied, unlike the old disabled create() path), formatted "MED-{year}-{seq}".
-- 3) medical_claim_documents - evidence linking register, same shape as travel_claim_documents
--    (V213): reuses employee_documents/DocumentUploadService for actual storage, never a parallel
--    document store. Adds document_type (the seven+ categories the requirements name), an optional
--    page range for combined scanned packets, manually-entered provider/date/invoice-number/amount,
--    and a separate extracted_* column set so the original system extraction (if any) is never
--    overwritten by an employee edit - see MedicalClaimDocument's own Javadoc.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V254.
-- ============================================================================

-- ---------------------------------------------------------------- Permissions

INSERT INTO permissions (code, description) VALUES
    ('MEDICAL_CLAIM_SUBMIT',
     'Create, edit and view own medical reimbursement claims and their supporting documents (SELF scope) in the Medical Bill Workspace employee portal.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('USER', 'MEDICAL_CLAIM_SUBMIT')
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------- Claim reference sequence

CREATE SEQUENCE IF NOT EXISTS medical_claim_ref_seq START 1 INCREMENT 1;

-- ---------------------------------------------------------------- medical_claim_documents

CREATE TABLE medical_claim_documents (
    id                          BIGSERIAL       PRIMARY KEY,

    claim_id                    BIGINT          NOT NULL
        REFERENCES medical_claims(id) ON DELETE RESTRICT,
    employee_document_id        BIGINT          NOT NULL
        REFERENCES employee_documents(id) ON DELETE RESTRICT,

    document_type               VARCHAR(30)     NOT NULL,

    page_start                  INTEGER,
    page_end                    INTEGER,

    identification_status       VARCHAR(25)     NOT NULL DEFAULT 'PENDING_IDENTIFICATION',

    provider_name                VARCHAR(200),
    document_date                DATE,
    invoice_number                VARCHAR(100),
    amount                        NUMERIC(12,2),

    extraction_status            VARCHAR(20)     NOT NULL DEFAULT 'NOT_ATTEMPTED',
    extraction_provider_code     VARCHAR(40),
    extraction_reason_code       VARCHAR(60),
    extracted_provider_name      VARCHAR(200),
    extracted_document_date      DATE,
    extracted_invoice_number     VARCHAR(100),
    extracted_amount             NUMERIC(12,2),
    extraction_confidence        NUMERIC(4,3),

    uploaded_by_employee_id      BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    uploaded_at                  TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT ck_medical_claim_document_type CHECK (document_type IN (
        'PRESCRIPTION', 'CONSULTATION_RECEIPT', 'PHARMACY_INVOICE', 'DIAGNOSTIC_INVOICE',
        'HOSPITAL_BILL', 'DISCHARGE_SUMMARY', 'REFERRAL', 'ESTIMATE_COUNSELLING',
        'DECLARATION', 'CERTIFICATE', 'OTHER'
    )),
    CONSTRAINT ck_medical_claim_document_identification_status CHECK (identification_status IN (
        'PENDING_IDENTIFICATION', 'IDENTIFIED'
    )),
    CONSTRAINT ck_medical_claim_document_extraction_status CHECK (extraction_status IN (
        'NOT_ATTEMPTED', 'UNAVAILABLE', 'EXTRACTED', 'LOW_CONFIDENCE'
    )),
    CONSTRAINT ck_medical_claim_document_page_range CHECK (
        page_start IS NULL OR page_end IS NULL OR page_end >= page_start
    )
);

CREATE INDEX ix_medical_claim_documents_claim ON medical_claim_documents(claim_id);
CREATE INDEX ix_medical_claim_documents_employee_document ON medical_claim_documents(employee_document_id);

COMMENT ON TABLE medical_claim_documents IS
    'MED-2: evidence linking register for the Medical Bill Workspace employee portal. extracted_* '
    'columns preserve the original system-extraction output (if any) separately from the '
    'employee-editable provider_name/document_date/invoice_number/amount columns, per '
    'MEDICAL_WORKFLOW_REQUIREMENTS.md point 2 (preserve original extraction, employee changes, '
    'and source links).';
