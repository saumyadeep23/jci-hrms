-- MED-12A: document-to-draft generation pipeline (preparation state machine, immutable
-- generation evidence, mutable review decisions, cross-run expense identity). Additive only -
-- nothing applied in V253..V276 is modified. See docs/medical/MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md.

-- ---------------------------------------------------------------------------------------------
-- 1. Preparation state machine on medical_claims (independent of ReimbursementClaimStatus,
--    physical_bill_status and finance_bill_status, which already use this same "extra checkpoint
--    column" shape).
-- ---------------------------------------------------------------------------------------------
ALTER TABLE medical_claims
    ADD COLUMN draft_preparation_status VARCHAR(30) NOT NULL DEFAULT 'DOCUMENT_INTAKE',
    ADD COLUMN manual_prep_acknowledged_at TIMESTAMPTZ,
    ADD COLUMN manual_prep_acknowledged_by_employee_id BIGINT REFERENCES employees(id);

ALTER TABLE medical_claims
    ADD CONSTRAINT ck_medical_claims_draft_prep_status CHECK (draft_preparation_status IN (
        'DOCUMENT_INTAKE', 'GENERATION_PENDING', 'GENERATED', 'GENERATION_REQUIRES_REVIEW',
        'GENERATION_UNAVAILABLE', 'MANUAL'
    ));

-- ---------------------------------------------------------------------------------------------
-- 2. MEDICINE category - pharmacy expenses get their own category rather than a forced fit into
--    an unrelated existing one. Category and rate-master matching stay separate concepts: a
--    MEDICINE line very likely resolves NO_RATE_MASTER_MATCH today (no medicine rate chart
--    exists), which is an honest, pre-existing MED-4 outcome, not a defect introduced here.
-- ---------------------------------------------------------------------------------------------
ALTER TABLE medical_rate_masters DROP CONSTRAINT ck_medical_rate_master_category;
ALTER TABLE medical_rate_masters ADD CONSTRAINT ck_medical_rate_master_category CHECK (category IN
    ('CONSULTATION','ACCOMMODATION','INVESTIGATION','PROCEDURE','PACKAGE','AYURVEDA','SPECTACLES','MEDICINE'));

ALTER TABLE medical_claim_bill_lines DROP CONSTRAINT ck_medical_claim_bill_line_category;
ALTER TABLE medical_claim_bill_lines ADD CONSTRAINT ck_medical_claim_bill_line_category CHECK (category IN (
    'CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES', 'MEDICINE'
));

ALTER TABLE medical_claim_submission_lines DROP CONSTRAINT ck_medical_claim_submission_line_category;
ALTER TABLE medical_claim_submission_lines ADD CONSTRAINT ck_medical_claim_submission_line_category CHECK (category IN (
    'CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES', 'MEDICINE'
));

-- ---------------------------------------------------------------------------------------------
-- 3. New medical_claim_actions values for the generation-pipeline timeline (reuses the existing
--    shared, INSERT-only audit trail rather than inventing a new mechanism).
-- ---------------------------------------------------------------------------------------------
ALTER TABLE medical_claim_actions DROP CONSTRAINT ck_medical_claim_action_type;
ALTER TABLE medical_claim_actions ADD CONSTRAINT ck_medical_claim_action_type CHECK (action_type IN (
    'PHYSICAL_BILL_RECEIVE', 'PHYSICAL_BILL_NOT_RECEIVED', 'PHYSICAL_BILL_REVOKE', 'PHYSICAL_BILL_CHECK_COMPLETE',
    'HR_LINE_OVERRIDE', 'HR_RETURN_TO_EMPLOYEE', 'HR_FORWARD_TO_FINANCE', 'HR_REJECT', 'HR_REFORWARD_TO_FINANCE',
    'FINANCE_EXAMINATION_NOTE', 'FINANCE_RETURN_TO_BILL_SECTION', 'FINANCE_SANCTION', 'FINANCE_REJECT',
    'DF_CONCURRENCE', 'DF_NON_CONCURRENCE', 'MD_APPROVAL', 'MD_NON_APPROVAL',
    'DRAFT_GENERATION_REQUESTED', 'DRAFT_GENERATION_COMPLETED', 'DRAFT_GENERATION_UNAVAILABLE',
    'DRAFT_GENERATION_FAILED_STALE', 'DRAFT_PREPARED_MANUALLY', 'DRAFT_GENERATION_LINE_DECIDED'
));

-- ---------------------------------------------------------------------------------------------
-- 4. Immutable generation run.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE medical_claim_draft_generations (
    id                          BIGSERIAL       PRIMARY KEY,
    claim_id                    BIGINT          NOT NULL REFERENCES medical_claims(id),
    run_uuid                    UUID            NOT NULL,
    status                      VARCHAR(20)     NOT NULL,
    requested_by_employee_id    BIGINT          NOT NULL REFERENCES employees(id),
    requested_at                TIMESTAMPTZ     NOT NULL DEFAULT now(),
    pending_deadline_at         TIMESTAMPTZ     NOT NULL,
    completed_at                TIMESTAMPTZ,
    provider_code               VARCHAR(60)     NOT NULL,
    provider_version            VARCHAR(60),
    schema_version              INT             NOT NULL,
    input_fingerprint           VARCHAR(64)     NOT NULL,
    input_manifest              TEXT            NOT NULL,
    document_count              INT             NOT NULL,
    warning_codes                TEXT,
    failure_reason              VARCHAR(100),

    CONSTRAINT ck_medical_claim_draft_generation_status CHECK (status IN
        ('PENDING', 'COMPLETED', 'UNAVAILABLE', 'FAILED'))
);

CREATE INDEX ix_medical_claim_draft_generations_claim ON medical_claim_draft_generations(claim_id, id DESC);
-- At most one in-flight run per claim - DB-enforced, not just an application check (mirrors
-- MED-9's canonical invoice-identity partial unique index).
CREATE UNIQUE INDEX ux_medical_claim_draft_generations_pending
    ON medical_claim_draft_generations(claim_id) WHERE status = 'PENDING';
-- The abandoned-run recovery sweep scans for expired PENDING rows.
CREATE INDEX ix_medical_claim_draft_generations_pending_deadline
    ON medical_claim_draft_generations(pending_deadline_at) WHERE status = 'PENDING';

COMMENT ON TABLE medical_claim_draft_generations IS
    'MED-12A: one row per document-to-draft generation attempt. Immutable once terminal '
    '(COMPLETED/UNAVAILABLE/FAILED). pending_deadline_at bounds phase 2 (the actual extraction '
    'call, held outside any DB lock) and backs the abandoned-run recovery sweep.';

-- ---------------------------------------------------------------------------------------------
-- 5. Immutable per-document extraction snapshot (header fields, treatment context, field-level
--    confidence, exact model/config version actually used) - the complete extraction record, not
--    just the assembled expense lines.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE medical_claim_draft_generation_document_results (
    id                          BIGSERIAL       PRIMARY KEY,
    generation_id               BIGINT          NOT NULL REFERENCES medical_claim_draft_generations(id),
    claim_document_id           BIGINT          REFERENCES medical_claim_documents(id) ON DELETE SET NULL,
    provider_code               VARCHAR(60),
    provider_version            VARCHAR(60),
    schema_version              INT,
    extracted_provider_name     VARCHAR(200),
    extracted_document_date     DATE,
    extracted_invoice_number    VARCHAR(100),
    extracted_header_amount     NUMERIC(12,2),
    extracted_patient_name      VARCHAR(200),
    extracted_treatment_info    TEXT,
    document_warning_codes      TEXT,
    header_field_confidence     JSONB,
    created_at                  TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_medical_claim_draft_gen_doc_results_generation
    ON medical_claim_draft_generation_document_results(generation_id);

COMMENT ON TABLE medical_claim_draft_generation_document_results IS
    'MED-12A: immutable, one row per document a generation run actually processed. '
    'claim_document_id is SET NULL (not CASCADE) on draft-delete document purge so this evidence '
    'row survives with its own snapshot even after the document metadata row is gone.';

-- ---------------------------------------------------------------------------------------------
-- 6. Immutable candidate expense lines extracted for a run.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE medical_claim_draft_generation_lines (
    id                          BIGSERIAL       PRIMARY KEY,
    generation_id               BIGINT          NOT NULL REFERENCES medical_claim_draft_generations(id),
    document_result_id          BIGINT          NOT NULL REFERENCES medical_claim_draft_generation_document_results(id),
    source_document_id          BIGINT          REFERENCES medical_claim_documents(id) ON DELETE SET NULL,
    source_document_type        VARCHAR(30),
    source_page_start           INT,
    source_page_end             INT,
    line_ordinal                INT             NOT NULL,
    expense_identity_key        VARCHAR(80)     NOT NULL,
    category_hint               VARCHAR(20),
    item_name                   VARCHAR(200)    NOT NULL,
    quantity                    NUMERIC(10,2),
    unit                        VARCHAR(30),
    unit_amount                 NUMERIC(12,2),
    discount_amount              NUMERIC(12,2),
    tax_amount                  NUMERIC(12,2),
    net_amount                  NUMERIC(12,2)   NOT NULL,
    confidence                  NUMERIC(4,3),
    warning_codes                TEXT,
    possible_deposit            BOOLEAN         NOT NULL DEFAULT false,
    requires_review             BOOLEAN         NOT NULL DEFAULT false,
    created_at                  TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX ix_medical_claim_draft_gen_lines_generation ON medical_claim_draft_generation_lines(generation_id);
CREATE INDEX ix_medical_claim_draft_gen_lines_identity ON medical_claim_draft_generation_lines(expense_identity_key);

COMMENT ON TABLE medical_claim_draft_generation_lines IS
    'MED-12A: immutable candidate expense lines proposed by a generation run - never updated '
    'after insert. expense_identity_key = source document + line position (NOT content: never '
    'provider+item+amount+date, which would merge legitimate repeated purchases and treat a '
    'routine amount correction as a new expense). Many rows across different runs can share the '
    'same key by design - that is how apply() recognizes "the same real-world line" on re-run.';

-- ---------------------------------------------------------------------------------------------
-- 7. Mutable, re-decidable review layer - kept separate from the immutable evidence above.
-- ---------------------------------------------------------------------------------------------
CREATE TABLE medical_claim_draft_generation_line_decisions (
    id                          BIGSERIAL       PRIMARY KEY,
    generation_line_id          BIGINT          NOT NULL UNIQUE REFERENCES medical_claim_draft_generation_lines(id),
    decision                    VARCHAR(30)     NOT NULL,
    category                    VARCHAR(20),
    decided_by_employee_id      BIGINT          NOT NULL REFERENCES employees(id),
    decided_at                  TIMESTAMPTZ     NOT NULL DEFAULT now(),
    review_confirmed            BOOLEAN         NOT NULL DEFAULT false,
    resolution_note              TEXT,
    resulting_bill_line_id       BIGINT          REFERENCES medical_claim_bill_lines(id) ON DELETE SET NULL,

    CONSTRAINT ck_medical_claim_draft_gen_line_decision CHECK (decision IN (
        'ACCEPT', 'EXCLUDE', 'RECONCILE_KEEP_EXISTING', 'RECONCILE_REPLACE', 'RECONCILE_ADD_SEPARATE'
    ))
);

COMMENT ON TABLE medical_claim_draft_generation_line_decisions IS
    'MED-12A: the employee''s mutable, re-decidable review outcome for one immutable generation '
    'line (who decided, when, whether a required review was explicitly confirmed) - kept apart '
    'from the immutable evidence table on purpose.';

-- ---------------------------------------------------------------------------------------------
-- 8. Live bill-line / frozen submission-line provenance, and cross-run duplicate prevention.
-- ---------------------------------------------------------------------------------------------
ALTER TABLE medical_claim_bill_lines
    ADD COLUMN source_generation_line_id BIGINT REFERENCES medical_claim_draft_generation_lines(id) ON DELETE SET NULL,
    ADD COLUMN expense_identity_key VARCHAR(80);

-- DB-enforced: a given real-world expense (by source document + position) can be materialized
-- into at most one live bill line per claim, however many generation runs propose it again.
CREATE UNIQUE INDEX ux_medical_claim_bill_lines_identity
    ON medical_claim_bill_lines(claim_id, expense_identity_key) WHERE expense_identity_key IS NOT NULL;

ALTER TABLE medical_claim_submission_lines
    ADD COLUMN source_generation_line_id BIGINT REFERENCES medical_claim_draft_generation_lines(id) ON DELETE SET NULL;

ALTER TABLE medical_claim_submissions
    ADD COLUMN source_generation_ids TEXT;

COMMENT ON COLUMN medical_claim_submissions.source_generation_ids IS
    'Derived, non-authoritative: comma-joined distinct generation ids referenced by this '
    'submission''s lines at freeze time, for an audit-trail convenience view. The authoritative '
    'provenance is per-line, on medical_claim_submission_lines.source_generation_line_id.';
