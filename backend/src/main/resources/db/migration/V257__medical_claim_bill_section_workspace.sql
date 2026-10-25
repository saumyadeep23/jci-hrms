-- V257: MED-5 - Medical Bill Workspace: Bill Section Scrutiny & HR Approval
--
-- Mirrors TA4's travel_claim physical-bill-receipt pattern (V217) exactly, applied to
-- medical_claims instead: a physical-document custody checkpoint independent of the claim's
-- overarching status, plus the one real status transition this phase performs - forwarding
-- SUBMITTED -> VERIFIED_BY_HR, already a valid value under the existing ck_medical_claims_status
-- (V9) CHECK constraint, so (unlike V217 for travel_claims) no constraint widening is needed here.
-- "Return to employee" (a document is missing/incorrect) is a genuinely new transition beyond
-- TA4's scope: SUBMITTED -> DRAFT, also already a valid existing value.
--
-- medical_claim_actions is this workspace's (and MED-6/7's) shared, INSERT-only audit trail -
-- mirrors travel_claim_actions (V162) exactly. Its action_type CHECK list already includes the
-- MED-6/7 action types (FINANCE_*, DF_*, MD_*) since all three phases land in this same session;
-- unlike TA/DA's multi-session history, there is no need for a separate ALTER per phase here.
--
-- Role codes are the EXISTING HR_MAKER_BILL/HR_ADMIN_BILL/HR_ADMIN from V94 - no new role codes:
--   - HR_MAKER_BILL (+ HR_ADMIN_BILL/HR_ADMIN): views the workspace, records the physical bill
--     RECEIVED/NOT_RECEIVED decision. Cannot override amounts, confirm, return, forward, or reject.
--   - HR_ADMIN_BILL/HR_ADMIN only: revokes/corrects a recorded receipt decision, overrides a line's
--     HR-allowed amount with a mandatory reason, confirms the document check complete, returns the
--     claim to the employee for correction, forwards to Finance, or rejects - all "approval" actions
--     distinct from the maker's "inspection" action (MEDICAL_WORKFLOW_REQUIREMENTS.md point 5: HR's
--     reasoned override is not an absolute ceiling - this service never clamps hr_allowed_amount to
--     the system ceiling, only to the claimed amount).
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V257.
-- ============================================================================

-- ---- Permissions -----------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('MEDICAL_CLAIM_BILL_SECTION_VIEW',
     'View the Medical Bill Section workspace and any submitted claim''s scrutiny status/history.'),
    ('MEDICAL_CLAIM_BILL_SECTION_RECORD',
     'Record a submitted medical claim''s physical signed bill/documents as received or not received, with remarks (maker).'),
    ('MEDICAL_CLAIM_BILL_SECTION_DECIDE',
     'Revoke a recorded receipt decision, override a line''s HR-allowed amount with a reason, confirm the document check complete, return to employee, forward to Finance, or reject (checker).')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_MAKER_BILL', 'MEDICAL_CLAIM_BILL_SECTION_VIEW'),
    ('HR_MAKER_BILL', 'MEDICAL_CLAIM_BILL_SECTION_RECORD'),

    ('HR_ADMIN_BILL', 'MEDICAL_CLAIM_BILL_SECTION_VIEW'),
    ('HR_ADMIN_BILL', 'MEDICAL_CLAIM_BILL_SECTION_RECORD'),
    ('HR_ADMIN_BILL', 'MEDICAL_CLAIM_BILL_SECTION_DECIDE'),

    ('HR_ADMIN', 'MEDICAL_CLAIM_BILL_SECTION_VIEW'),
    ('HR_ADMIN', 'MEDICAL_CLAIM_BILL_SECTION_RECORD'),
    ('HR_ADMIN', 'MEDICAL_CLAIM_BILL_SECTION_DECIDE')
ON CONFLICT DO NOTHING;

-- ---- Physical-bill receipt fields on medical_claims -------------------------

ALTER TABLE medical_claims
    ADD COLUMN physical_bill_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN physical_bill_status_at TIMESTAMPTZ,
    ADD COLUMN physical_bill_status_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN physical_bill_remarks TEXT,
    ADD COLUMN physical_bill_check_completed_at TIMESTAMPTZ,
    ADD COLUMN physical_bill_check_completed_by_employee_id BIGINT REFERENCES employees(id);

ALTER TABLE medical_claims
    ADD CONSTRAINT ck_medical_claim_physical_bill_status
        CHECK (physical_bill_status IN ('PENDING', 'RECEIVED', 'NOT_RECEIVED'));

CREATE INDEX idx_medical_claim_physical_bill_status ON medical_claims (physical_bill_status);

-- ---- Shared action/audit history (MED-5/6/7) --------------------------------

CREATE TABLE medical_claim_actions (
    id                      BIGSERIAL       PRIMARY KEY,

    claim_id                 BIGINT          NOT NULL
        REFERENCES medical_claims(id) ON DELETE RESTRICT,

    action_type               VARCHAR(40)     NOT NULL,
    actor_employee_id          BIGINT          NOT NULL REFERENCES employees(id),
    actor_employee_code        VARCHAR(20)     NOT NULL,

    from_status                VARCHAR(30),
    to_status                  VARCHAR(30),

    action_reason               TEXT,
    supplementary_data           JSONB,

    acted_at                     TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT ck_medical_claim_action_type CHECK (action_type IN (
        'PHYSICAL_BILL_RECEIVE', 'PHYSICAL_BILL_NOT_RECEIVED', 'PHYSICAL_BILL_REVOKE', 'PHYSICAL_BILL_CHECK_COMPLETE',
        'HR_LINE_OVERRIDE', 'HR_RETURN_TO_EMPLOYEE', 'HR_FORWARD_TO_FINANCE', 'HR_REJECT', 'HR_REFORWARD_TO_FINANCE',
        'FINANCE_EXAMINATION_NOTE', 'FINANCE_RETURN_TO_BILL_SECTION', 'FINANCE_SANCTION', 'FINANCE_REJECT',
        'DF_CONCURRENCE', 'DF_NON_CONCURRENCE', 'MD_APPROVAL', 'MD_NON_APPROVAL'
    ))
);

CREATE INDEX ix_medical_claim_actions_claim ON medical_claim_actions(claim_id);

COMMENT ON TABLE medical_claim_actions IS
    'MED-5/6/7: immutable, INSERT-only audit trail of every Bill Section/Finance/DF/MD decision on '
    'a medical claim - mirrors travel_claim_actions. Full history, never updated or deleted.';
