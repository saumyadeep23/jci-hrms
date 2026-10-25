-- V255: MED-3 - Medical Bill Workspace: Treatment Episode & Itemized Bill Rebuild
--
-- 1) medical_claims gains treatment-episode fields (treatment description, illness location,
--    treatment start/completion dates, continuing-treatment indicator) and current_version (the
--    latest frozen submission version; 0 = never submitted). Additive ALTERs only - does not touch
--    any column the pre-existing, disabled MedicalClaimController/Service rely on.
-- 2) medical_claim_bill_lines - the itemized bill, replacing the old medical_claim_items table for
--    the new portal flow (medical_claim_items/ExpenseType stay untouched for the disabled legacy
--    flow). category matches MED-1's MedicalRateCategory so MED-4's admissibility engine can join
--    against medical_rate_masters by (category, item_code, grade) without a translation layer.
-- 3) medical_claim_bill_line_documents - many-to-many link between a bill line and one or more
--    medical_claim_documents (MED-2), with its own page range, so one document can support several
--    lines and one line can cite several documents (MEDICAL_SAMPLE_CLAIM_MAPPING.md: "Allow one
--    document to support several claim lines and several documents to support one line").
-- 4) medical_claim_submissions / medical_claim_submission_lines - freezes the bill at the moment of
--    submission (MEDICAL_WORKFLOW_REQUIREMENTS.md point 3: "Freeze a submitted version ... Later
--    corrections require a new version through return/resubmission, not silent edits to the
--    submitted version"). Each submit() call creates a new version row; prior versions are never
--    deleted or edited.
-- 5) medical_claim_submission_artifacts - the rendered printable JCI-format claim PDF and its
--    download audit, mirroring travel_claim_bill_artifacts (V216) exactly: immutable content +
--    hash, one row per render/download.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V255.
-- ============================================================================

-- ---------------------------------------------------------------- medical_claims: treatment episode

ALTER TABLE medical_claims
    ADD COLUMN treatment_description     TEXT,
    ADD COLUMN illness_location          VARCHAR(200),
    ADD COLUMN treatment_start_date      DATE,
    ADD COLUMN treatment_completion_date DATE,
    ADD COLUMN continuing_treatment      BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN current_version           INTEGER NOT NULL DEFAULT 0;

ALTER TABLE medical_claims
    ADD CONSTRAINT ck_medical_claim_treatment_dates CHECK (
        treatment_start_date IS NULL OR treatment_completion_date IS NULL
        OR treatment_completion_date >= treatment_start_date
    );

-- ---------------------------------------------------------------- medical_claim_bill_lines

CREATE TABLE medical_claim_bill_lines (
    id                  BIGSERIAL       PRIMARY KEY,

    claim_id            BIGINT          NOT NULL
        REFERENCES medical_claims(id) ON DELETE RESTRICT,

    category            VARCHAR(20)     NOT NULL,
    item_code           VARCHAR(50),
    item_name           VARCHAR(200)    NOT NULL,
    provider_name       VARCHAR(200),
    service_date        DATE,

    claimed_amount      NUMERIC(12,2)   NOT NULL,
    quantity            NUMERIC(10,2),
    unit                VARCHAR(30),
    remarks             TEXT,

    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT ck_medical_claim_bill_line_category CHECK (category IN (
        'CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES'
    )),
    CONSTRAINT ck_medical_claim_bill_line_amount CHECK (claimed_amount >= 0)
);

CREATE INDEX ix_medical_claim_bill_lines_claim ON medical_claim_bill_lines(claim_id);

COMMENT ON TABLE medical_claim_bill_lines IS
    'MED-3: itemized bill for the Medical Bill Workspace employee portal. category mirrors '
    'medical_rate_masters.category (MED-1) for MED-4''s admissibility join. Editable only while '
    'the owning claim is DRAFT (enforced in MedicalClaimBillLineService, not the database).';

-- ---------------------------------------------------------------- medical_claim_bill_line_documents

CREATE TABLE medical_claim_bill_line_documents (
    id                  BIGSERIAL       PRIMARY KEY,

    bill_line_id        BIGINT          NOT NULL
        REFERENCES medical_claim_bill_lines(id) ON DELETE CASCADE,
    claim_document_id   BIGINT          NOT NULL
        REFERENCES medical_claim_documents(id) ON DELETE RESTRICT,

    page_start          INTEGER,
    page_end            INTEGER,

    CONSTRAINT ck_medical_claim_bill_line_document_page_range CHECK (
        page_start IS NULL OR page_end IS NULL OR page_end >= page_start
    ),
    CONSTRAINT uq_medical_claim_bill_line_document UNIQUE (bill_line_id, claim_document_id)
);

CREATE INDEX ix_medical_claim_bill_line_documents_line ON medical_claim_bill_line_documents(bill_line_id);
CREATE INDEX ix_medical_claim_bill_line_documents_doc ON medical_claim_bill_line_documents(claim_document_id);

-- ---------------------------------------------------------------- medical_claim_submissions

CREATE TABLE medical_claim_submissions (
    id                          BIGSERIAL       PRIMARY KEY,

    claim_id                    BIGINT          NOT NULL
        REFERENCES medical_claims(id) ON DELETE RESTRICT,
    version                     INTEGER         NOT NULL,

    submitted_at                TIMESTAMPTZ     NOT NULL DEFAULT now(),
    submitted_by_employee_id    BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,

    total_claimed_amount        NUMERIC(12,2)   NOT NULL,

    CONSTRAINT uq_medical_claim_submission_version UNIQUE (claim_id, version),
    CONSTRAINT ck_medical_claim_submission_version CHECK (version >= 1)
);

CREATE INDEX ix_medical_claim_submissions_claim ON medical_claim_submissions(claim_id);

COMMENT ON TABLE medical_claim_submissions IS
    'MED-3: one immutable row per submit() call - the frozen version referenced by the printable '
    'JCI-format claim and (from MED-5 onward) by Bill Section/Finance scrutiny. Never updated or '
    'deleted; a resubmission after return creates version+1, not a new claim_id.';

-- ---------------------------------------------------------------- medical_claim_submission_lines

CREATE TABLE medical_claim_submission_lines (
    id                      BIGSERIAL       PRIMARY KEY,

    submission_id           BIGINT          NOT NULL
        REFERENCES medical_claim_submissions(id) ON DELETE RESTRICT,
    source_bill_line_id     BIGINT
        REFERENCES medical_claim_bill_lines(id) ON DELETE SET NULL,

    category                VARCHAR(20)     NOT NULL,
    item_code               VARCHAR(50),
    item_name                VARCHAR(200)    NOT NULL,
    provider_name            VARCHAR(200),
    service_date             DATE,

    claimed_amount           NUMERIC(12,2)   NOT NULL,
    quantity                 NUMERIC(10,2),
    unit                     VARCHAR(30),
    remarks                  TEXT,

    CONSTRAINT ck_medical_claim_submission_line_category CHECK (category IN (
        'CONSULTATION', 'ACCOMMODATION', 'INVESTIGATION', 'PROCEDURE', 'PACKAGE', 'AYURVEDA', 'SPECTACLES'
    )),
    CONSTRAINT ck_medical_claim_submission_line_amount CHECK (claimed_amount >= 0)
);

CREATE INDEX ix_medical_claim_submission_lines_submission ON medical_claim_submission_lines(submission_id);

COMMENT ON TABLE medical_claim_submission_lines IS
    'MED-3: frozen copy of each medical_claim_bill_lines row at the moment of its submission. '
    'source_bill_line_id is traceability only (SET NULL if the live line is ever removed after a '
    'later DRAFT edit) - never treated as authoritative once frozen here.';

-- ---------------------------------------------------------------- medical_claim_submission_artifacts

CREATE TABLE medical_claim_submission_artifacts (
    id                          BIGSERIAL       PRIMARY KEY,

    submission_id                BIGINT          NOT NULL
        REFERENCES medical_claim_submissions(id) ON DELETE RESTRICT,

    content_hash                 VARCHAR(64)     NOT NULL,
    generated_at                  TIMESTAMPTZ     NOT NULL,

    downloaded_by_employee_id    BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    downloaded_by_username       VARCHAR(150)    NOT NULL,
    downloaded_at                 TIMESTAMPTZ     NOT NULL,

    pdf_content                   BYTEA           NOT NULL
);

CREATE INDEX ix_medical_claim_submission_artifacts_submission ON medical_claim_submission_artifacts(submission_id);

COMMENT ON TABLE medical_claim_submission_artifacts IS
    'MED-3: immutable rendered printable JCI-format claim (PDF) and its download audit - mirrors '
    'travel_claim_bill_artifacts (V216). Never regenerates a calculation; renders exactly the '
    'pinned medical_claim_submissions/medical_claim_submission_lines row set.';
