-- V256: MED-4 - Medical Bill Workspace: Admissibility Calculation Engine
--
-- One row per MED-3 medical_claim_submission_lines row, computed once at submission time (inside
-- the same transaction as MedicalClaimSubmissionService.submit()) and never recomputed later
-- against a newer rate - MEDICAL_WORKFLOW_REQUIREMENTS.md's "Amount and version trail" section:
-- "Recalculations create versioned snapshots, including rate/rule version and inputs."
--
-- Matching key is (category, item_code, employee's current grade scale) against MED-1's
-- medical_rate_masters (V253), grade-specific row preferred over an applies-to-all-grades row.
-- A submission line with no item_code (manual entry, no rate-master lookup performed by the
-- employee) is left UNRESOLVED rather than guessed at - per the baseline instruction to flag
-- uncertain/missing values rather than invent them. ceiling = rate_amount * quantity (quantity
-- defaults to 1) is this engine's documented assumption pending explicit confirmation of unit/
-- quantity convention (see MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md's unresolved-decisions list).
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V256.
-- ============================================================================

-- MED-7 forward-reference: the DF/MD gate flag lives on medical_claims itself (not a child table)
-- since every payment route already reads medical_claims directly (ClaimsBillWorkspaceService,
-- PayrollBatchComputationService). Added here, ahead of V259's authority-decision tables, purely
-- so MED-3's submit() can reset it to false on every resubmission (a material revision) in the
-- same transaction - MEDICAL_WORKFLOW_REQUIREMENTS.md: "A material revision ... invalidates both
-- and requires renewal."
ALTER TABLE medical_claims
    ADD COLUMN payment_ready_from_authority_gate BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE medical_claim_admissibility_lines (
    id                          BIGSERIAL       PRIMARY KEY,

    submission_line_id          BIGINT          NOT NULL UNIQUE
        REFERENCES medical_claim_submission_lines(id) ON DELETE RESTRICT,

    matched_rate_master_id       BIGINT
        REFERENCES medical_rate_masters(id) ON DELETE RESTRICT,
    matched_rate_master_version  INTEGER,

    claimed_amount               NUMERIC(12,2)   NOT NULL,
    ceiling_amount                NUMERIC(12,2),
    allowed_amount                NUMERIC(12,2),
    disallowed_amount             NUMERIC(12,2),

    status                       VARCHAR(30)     NOT NULL,
    reason_code                   VARCHAR(60)     NOT NULL,

    computed_at                   TIMESTAMPTZ     NOT NULL DEFAULT now(),

    -- MED-5 (Bill Section): HR's reasoned override, on this same row so claimed/system-reference/
    -- HR-allowed stay aligned per line (MEDICAL_WORKFLOW_REQUIREMENTS.md point 5). Columns are
    -- created here (not a separate V257 ALTER) since MED-4 and MED-5 land in the same session.
    hr_allowed_amount              NUMERIC(12,2),
    hr_decision_reason             VARCHAR(1000),
    hr_decided_by_employee_id      BIGINT REFERENCES employees(id) ON DELETE RESTRICT,
    hr_decided_at                  TIMESTAMPTZ,

    CONSTRAINT ck_medical_claim_admissibility_status CHECK (status IN (
        'MATCHED', 'NO_RATE_MASTER_MATCH', 'UNRESOLVED_NO_ITEM_CODE'
    )),
    CONSTRAINT ck_medical_claim_admissibility_amounts CHECK (
        allowed_amount IS NULL OR allowed_amount <= claimed_amount
    )
);

CREATE INDEX ix_medical_claim_admissibility_lines_submission_line ON medical_claim_admissibility_lines(submission_line_id);

COMMENT ON TABLE medical_claim_admissibility_lines IS
    'MED-4: system-calculated claimed/ceiling/allowed/disallowed per frozen submission line, '
    'snapshotting the exact medical_rate_masters row and version matched - the hr_* columns are '
    'MED-5''s reasoned override on this same row rather than a parallel table, so claimed/'
    'system-reference/HR-allowed stay aligned per line.';
