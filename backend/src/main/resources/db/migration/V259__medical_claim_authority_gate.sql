-- V259: MED-7 - Medical Bill Workspace: Mandatory Director Finance Concurrence + Managing
-- Director Approval Gate. MED-8 (Monthly Approval Cutoff) rides along in this same migration -
-- it only needs two columns to record the cycle an MD approval was assigned to, computed via the
-- EXISTING PayrollAttendancePeriod.containing() primitive (the 26-25 payroll cycle mechanism,
-- repurposed here: its date-bucketing math already matches the user's literal cutoff rule - "the
-- 25th inclusive qualifies for that month's cycle, the 26th moves to the next" - exactly).
--
-- Authority is resolved via the EXISTING POST-08 PostAuthorityResolver - DIRECTOR scoped to the
-- configured Finance department (hrms.medical.finance-department-id, unset by default - see
-- application.yml) for Director Finance, HEAD_OF_ORGANISATION for the Managing Director - never a
-- flat RBAC role. No role_permissions grant backs the decision actions themselves: the ONLY gate
-- is "does the caller's own employee id match the currently resolved post holder", enforced in
-- MedicalClaimAuthorityGateService, never a permission any role is assigned (see
-- MEDICAL_WORKFLOW_REQUIREMENTS.md: "Do not equate a general Finance role with Director Finance
-- concurrence or Managing Director approval").
--
-- Decisions are tied to the exact medical_claim_finance_sanctions row (not the claim or submission
-- version), so ANY material revision - a resubmission (MED-3 already resets
-- payment_ready_from_authority_gate) OR a same-version re-sanction (MED-6 already resets it too) -
-- naturally requires a fresh DF+MD pair for the new sanction, with old decisions remaining in
-- history, never overwritten. The two partial unique indexes below enforce at most one DF-family
-- and one MD-family decision per sanction at the database level.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V259.
-- ============================================================================

-- MED-8: denormalized onto medical_claims for easy dashboard/query filtering ("which claims are in
-- this month's cycle") - the authoritative record is still the MD_APPROVAL decision row itself.
ALTER TABLE medical_claims
    ADD COLUMN cutoff_cycle_year INTEGER,
    ADD COLUMN cutoff_cycle_month INTEGER;

CREATE TABLE medical_claim_authority_decisions (
    id                      BIGSERIAL       PRIMARY KEY,

    sanction_id              BIGINT          NOT NULL
        REFERENCES medical_claim_finance_sanctions(id) ON DELETE RESTRICT,

    decision_type             VARCHAR(20)     NOT NULL,
    authority_type             VARCHAR(30)     NOT NULL,

    deciding_employee_id        BIGINT          NOT NULL REFERENCES employees(id),
    remarks                      TEXT,
    decided_at                    TIMESTAMPTZ     NOT NULL DEFAULT now(),

    -- MED-8: set only for MD_APPROVAL, from PayrollAttendancePeriod.containing(decided_at in IST).
    cutoff_cycle_year             INTEGER,
    cutoff_cycle_month            INTEGER,

    CONSTRAINT ck_medical_claim_authority_decision_type CHECK (decision_type IN (
        'DF_CONCURRENCE', 'DF_NON_CONCURRENCE', 'MD_APPROVAL', 'MD_NON_APPROVAL'
    )),
    CONSTRAINT ck_medical_claim_authority_type CHECK (authority_type IN ('DIRECTOR', 'HEAD_OF_ORGANISATION'))
);

CREATE INDEX ix_medical_claim_authority_decisions_sanction ON medical_claim_authority_decisions(sanction_id);

-- At most one DF-family and one MD-family decision per sanction - a revised sanction needs a fresh pair.
CREATE UNIQUE INDEX uq_medical_claim_authority_decision_df_per_sanction
    ON medical_claim_authority_decisions(sanction_id) WHERE decision_type IN ('DF_CONCURRENCE', 'DF_NON_CONCURRENCE');
CREATE UNIQUE INDEX uq_medical_claim_authority_decision_md_per_sanction
    ON medical_claim_authority_decisions(sanction_id) WHERE decision_type IN ('MD_APPROVAL', 'MD_NON_APPROVAL');

COMMENT ON TABLE medical_claim_authority_decisions IS
    'MED-7: Director Finance concurrence and Managing Director approval, each tied to the exact '
    'medical_claim_finance_sanctions row reviewed - never the claim or submission version directly, '
    'so a same-version re-sanction (not only a resubmission) correctly requires renewal.';
