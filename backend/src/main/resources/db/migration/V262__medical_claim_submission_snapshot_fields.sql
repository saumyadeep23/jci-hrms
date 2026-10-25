-- V262 - Part A independent verification fix: MedicalClaimSubmission (the frozen version a
-- printable claim and any future review screen is supposed to render against) never actually
-- captured the treatment episode or beneficiary context - MedicalClaimPrintService read them
-- straight off the live, mutable medical_claims/employee_dependents rows instead. Once a claim is
-- returned to DRAFT (MED-5's returnToEmployee) and the employee edits the treatment description
-- before resubmitting, the OLD submission's printed/reviewed record would have silently shown the
-- NEW text - exactly the "mutable live record" bug MEDICAL_WORKFLOW_REQUIREMENTS.md's point 3
-- forbids. These columns are populated once, at submit() time, and never updated afterward.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V262.
-- ============================================================================

ALTER TABLE medical_claim_submissions
    ADD COLUMN treatment_description     TEXT,
    ADD COLUMN illness_location          VARCHAR(200),
    ADD COLUMN treatment_start_date      DATE,
    ADD COLUMN treatment_completion_date DATE,
    ADD COLUMN continuing_treatment      BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN beneficiary_dependent_id  BIGINT REFERENCES employee_dependents(id) ON DELETE SET NULL,
    ADD COLUMN beneficiary_name          VARCHAR(150) NOT NULL DEFAULT 'Self',
    ADD COLUMN beneficiary_relationship  VARCHAR(50)  NOT NULL DEFAULT 'SELF',
    ADD COLUMN beneficiary_date_of_birth DATE,
    ADD COLUMN employee_grade_scale_code VARCHAR(50);

ALTER TABLE medical_claim_submissions
    ALTER COLUMN beneficiary_name DROP DEFAULT,
    ALTER COLUMN beneficiary_relationship DROP DEFAULT;

COMMENT ON COLUMN medical_claim_submissions.beneficiary_dependent_id IS
    'Traceability only (SET NULL if the dependent row is ever removed) - beneficiary_name/relationship/date_of_birth are the authoritative frozen snapshot, never re-derived from the live employee_dependents row.';
