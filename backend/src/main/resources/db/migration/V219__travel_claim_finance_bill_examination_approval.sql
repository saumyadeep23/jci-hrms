-- V219: TA5 - TA/DA & LTC Claims: Finance Bill Examination, Approval, and Payment Recording workspace.
--
-- Finance may only reach a claim HR has already cleared and forwarded (status HR_APPROVED, which by
-- TA4's own invariant (V217) means the physical bill is RECEIVED and HR's document check is
-- complete). This migration adds Finance's own orthogonal examination/return/approval state on
-- travel_claims - independent of the TA2 calculation snapshot and TA3 facts, exactly as TA4's
-- physical_bill_* block is independent of them. Approval is the only real travel_claims.status
-- transition this phase performs (HR_APPROVED -> FINANCIALLY_APPROVED, the pre-existing reserved
-- value) and, in the same action, hands the claim off to the existing claim_supplementary_bills
-- payment route (V204, TADA_REIMBURSEMENT) - this migration does NOT add a parallel payment table;
-- payment preparation/approval/release/correction stays on that existing route.
--
-- Role codes are the EXISTING FIN_MAKER_DISB/FIN_ADMIN_DISB/FIN_ADMIN from V94 (same disbursement
-- permission architecture ClaimSupplementaryBillController already uses) - no new role codes are
-- minted for this feature:
--   - FIN_MAKER_DISB (+ FIN_ADMIN_DISB/FIN_ADMIN, who include every maker permission): views the
--     workspace and any eligible claim's Finance detail, bill PDF, and history; adds examination
--     notes. Cannot return to HR, approve, or touch payment.
--   - FIN_ADMIN_DISB/FIN_ADMIN only: returns an examined claim to HR with a mandatory reason, or
--     approves it (confirming the net claim/deductions and handing off to payment). FIN_ADMIN
--     additionally holds the existing DISBURSEMENT_* permissions, matching its supervisory role
--     elsewhere in the system.
--   - HR's own re-forward after resolving a Finance return reuses the EXISTING
--     TRAVEL_CLAIM_FORWARD_TO_FINANCE permission (HR_ADMIN_BILL/HR_ADMIN). HR_ADMIN_BILL/HR_ADMIN
--     are ALSO granted TRAVEL_CLAIM_FINANCE_VIEW here (read-only to them, since they hold none of
--     the EXAMINE/RETURN_TO_HR/APPROVE permissions) - without it there is no page from which HR
--     could ever see a claim Finance has returned, or call the re-forward action on it.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V219.
-- ============================================================================

-- ---- Permissions -----------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('TRAVEL_CLAIM_FINANCE_VIEW',
     'View the Finance Bill Examination workspace and any HR-forwarded claim''s Finance/payment status/history.'),
    ('TRAVEL_CLAIM_FINANCE_EXAMINE',
     'Add an internal Finance examination note to an HR-forwarded TA/DA claim, without changing its workflow status.'),
    ('TRAVEL_CLAIM_FINANCE_RETURN_TO_HR',
     'Return an examined TA/DA claim to HR with a mandatory reason (checker).'),
    ('TRAVEL_CLAIM_FINANCE_APPROVE',
     'Finance-approve an examined TA/DA claim, confirming the approved net claim and any deductions, and hand it off for payment (checker).')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('FIN_MAKER_DISB', 'TRAVEL_CLAIM_FINANCE_VIEW'),
    ('FIN_MAKER_DISB', 'TRAVEL_CLAIM_FINANCE_EXAMINE'),

    ('FIN_ADMIN_DISB', 'TRAVEL_CLAIM_FINANCE_VIEW'),
    ('FIN_ADMIN_DISB', 'TRAVEL_CLAIM_FINANCE_EXAMINE'),
    ('FIN_ADMIN_DISB', 'TRAVEL_CLAIM_FINANCE_RETURN_TO_HR'),
    ('FIN_ADMIN_DISB', 'TRAVEL_CLAIM_FINANCE_APPROVE'),

    ('FIN_ADMIN', 'TRAVEL_CLAIM_FINANCE_VIEW'),
    ('FIN_ADMIN', 'TRAVEL_CLAIM_FINANCE_EXAMINE'),
    ('FIN_ADMIN', 'TRAVEL_CLAIM_FINANCE_RETURN_TO_HR'),
    ('FIN_ADMIN', 'TRAVEL_CLAIM_FINANCE_APPROVE'),
    ('FIN_ADMIN', 'DISBURSEMENT_PREPARE'),
    ('FIN_ADMIN', 'DISBURSEMENT_AUTHORIZE'),
    ('FIN_ADMIN', 'DISBURSEMENT_REVERSE'),

    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_FINANCE_VIEW'),
    ('HR_ADMIN', 'TRAVEL_CLAIM_FINANCE_VIEW')
ON CONFLICT DO NOTHING;

-- ---- Finance Bill Examination fields on travel_claims -----------------------

ALTER TABLE travel_claims
    ADD COLUMN finance_bill_status VARCHAR(20) NOT NULL DEFAULT 'PENDING_EXAMINATION',
    ADD COLUMN finance_bill_status_at TIMESTAMPTZ,
    ADD COLUMN finance_bill_status_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN finance_examination_note TEXT,
    ADD COLUMN finance_return_reason TEXT,
    ADD COLUMN finance_approved_net_claim NUMERIC(14, 2),
    ADD COLUMN finance_deduction_amount NUMERIC(14, 2),
    ADD COLUMN finance_deduction_reason TEXT,
    ADD COLUMN finance_net_payable_amount NUMERIC(14, 2);

ALTER TABLE travel_claims
    ADD CONSTRAINT ck_travel_claim_finance_bill_status
        CHECK (finance_bill_status IN ('PENDING_EXAMINATION', 'UNDER_EXAMINATION', 'RETURNED_TO_HR', 'APPROVED'));

ALTER TABLE travel_claims
    ADD CONSTRAINT ck_travel_claim_finance_deduction_not_exceeding_net_claim
        CHECK (finance_deduction_amount IS NULL OR finance_approved_net_claim IS NULL
               OR finance_deduction_amount <= finance_approved_net_claim);

CREATE INDEX idx_travel_claim_finance_bill_status ON travel_claims (finance_bill_status);

-- ---- Widen the claim-status CHECK constraint for Finance approval -----------

ALTER TABLE travel_claims DROP CONSTRAINT ck_travel_claim_status;
ALTER TABLE travel_claims ADD CONSTRAINT ck_travel_claim_status CHECK (status IN (
    'DRAFT', 'SUBMITTED', 'CANCELLED', 'HR_APPROVED', 'FINANCIALLY_APPROVED'
));

-- ---- Widen the claim action-history CHECK constraint for TA5 events ---------

ALTER TABLE travel_claim_actions DROP CONSTRAINT ck_travel_claim_action_type;
ALTER TABLE travel_claim_actions ADD CONSTRAINT ck_travel_claim_action_type CHECK (action_type IN (
    'CREATE', 'UPDATE', 'SUBMIT', 'CANCEL',
    'JOURNEY_LEG_ADD', 'JOURNEY_LEG_UPDATE', 'JOURNEY_LEG_REMOVE', 'JOURNEY_LEG_REORDER',
    'OVERNIGHT_STAY_ADD', 'OVERNIGHT_STAY_UPDATE', 'OVERNIGHT_STAY_REMOVE',
    'DOCUMENT_ADD', 'DOCUMENT_REMOVE',
    'DA_CLAIM_LINE_SET', 'DA_CLAIM_LINE_REMOVE',
    'ABOVE_CEILING_DECLARE',
    'PHYSICAL_BILL_RECEIVE', 'PHYSICAL_BILL_NOT_RECEIVED', 'PHYSICAL_BILL_REVOKE', 'PHYSICAL_BILL_CHECK_COMPLETE',
    'HR_APPROVE',
    'FINANCE_EXAMINATION_NOTE', 'FINANCE_RETURN_TO_HR', 'HR_REFORWARD_TO_FINANCE',
    'FINANCIAL_APPROVE', 'FINANCE_PAYMENT_RECORD_CREATED'
));
