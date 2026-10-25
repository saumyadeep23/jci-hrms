-- V263: CEA (Children Education Allowance) 7-tab workspace - real document evidence.
-- employee_cea_claims.supporting_doc_ref (a free-text reference string) is kept for legacy data but
-- is no longer how new claims attach evidence - this table links an already-uploaded
-- EmployeeDocument to a claim, exactly the TravelClaimDocument (V213) / MedicalClaimDocument (V254)
-- "thin link row" pattern: no parallel file store, upload/storage/validation stays in the shared
-- DocumentUploadService/DocumentStorageService chain.
--
-- document_type is a fixed vocabulary (school/bonafide certificate, fee receipt, hostel
-- certificate, other) rather than a free string, matching the Employee Claim Form's "document
-- type" field from the approved design prototype.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V263.
-- ============================================================================

CREATE TABLE employee_cea_claim_documents (
    id                      BIGSERIAL       PRIMARY KEY,

    claim_id                BIGINT          NOT NULL REFERENCES employee_cea_claims(id) ON DELETE RESTRICT,
    employee_document_id    BIGINT          NOT NULL REFERENCES employee_documents(id) ON DELETE RESTRICT,

    document_type           VARCHAR(40)     NOT NULL,

    uploaded_by_employee_id BIGINT          NOT NULL REFERENCES employees(id),
    uploaded_at             TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT ck_cea_claim_document_type CHECK (document_type IN (
        'SCHOOL_CERTIFICATE', 'FEE_RECEIPT', 'HOSTEL_CERTIFICATE', 'OTHER'
    ))
);

CREATE INDEX ix_cea_claim_documents_claim ON employee_cea_claim_documents(claim_id);

COMMENT ON TABLE employee_cea_claim_documents IS
    'CEA claim evidence - links an EmployeeDocument (shared upload/storage chain) to a claim. '
    'Immutable once the claim leaves SUBMITTED - evidence is never edited after HR verification, '
    'only resubmitted as a fresh claim if HR/Finance reject and ask for more.';
