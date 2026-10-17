-- V217: TA4 - TA/DA & LTC Claims: HR Bill Receipt and Verification workspace.
--
-- Physical-document custody checkpoint over TA1 (travel_claims): tracks whether the employee's
-- signed physical Claim Bill and original invoices/tickets have reached HR Bill Section,
-- independent of the claim's financial workflow status. This migration does NOT touch the TA2
-- calculation snapshot or TA3 facts - the only workflow-status transition it enables is the
-- "forward to Finance" action, which reuses the HR_APPROVED slot the TravelClaimStatus/
-- TravelClaimActionType enums already reserved for the TA4 Bill Section workbench phase.
--
-- Maker/checker split (role codes are the existing HR_MAKER_BILL/HR_ADMIN_BILL/HR_ADMIN from V94):
--   - HR_MAKER_BILL (+ HR_ADMIN_BILL/HR_ADMIN, who include every maker permission): records the
--     physical bill RECEIVED/NOT_RECEIVED decision + remarks. Cannot correct/revoke it, cannot
--     confirm the check complete, cannot forward to Finance.
--   - HR_ADMIN_BILL/HR_ADMIN only: corrects/revokes a recorded decision (mandatory reason, resets
--     to PENDING so a maker can re-record), confirms the physical-document check complete (only
--     once RECEIVED), and forwards the claim to Finance (status SUBMITTED -> HR_APPROVED) - only
--     once physical_bill_status = RECEIVED AND the check-complete confirmation is in place.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V217.
-- ============================================================================

-- ---- Permissions -----------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW',
     'View the HR Bill Receipt workspace and any submitted claim''s physical-bill receipt status/history.'),
    ('TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD',
     'Record a submitted TA/DA claim''s physical signed bill/invoices/tickets as received or not received, with remarks (maker).'),
    ('TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE',
     'Correct or revoke a recorded physical-bill receipt decision, with a mandatory correction reason (checker).'),
    ('TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM',
     'Confirm the HR physical-document check complete for a claim, once its physical bill is received (checker).'),
    ('TRAVEL_CLAIM_FORWARD_TO_FINANCE',
     'Forward an HR-cleared TA/DA claim to Finance once its physical bill is received and the check is confirmed complete.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_MAKER_BILL', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW'),
    ('HR_MAKER_BILL', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD'),

    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW'),
    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD'),
    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE'),
    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM'),
    ('HR_ADMIN_BILL', 'TRAVEL_CLAIM_FORWARD_TO_FINANCE'),

    ('HR_ADMIN', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW'),
    ('HR_ADMIN', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD'),
    ('HR_ADMIN', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE'),
    ('HR_ADMIN', 'TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM'),
    ('HR_ADMIN', 'TRAVEL_CLAIM_FORWARD_TO_FINANCE')
ON CONFLICT DO NOTHING;

-- ---- Physical-bill receipt fields on travel_claims --------------------------

ALTER TABLE travel_claims
    ADD COLUMN physical_bill_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN physical_bill_status_at TIMESTAMPTZ,
    ADD COLUMN physical_bill_status_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN physical_bill_remarks TEXT,
    ADD COLUMN physical_bill_check_completed_at TIMESTAMPTZ,
    ADD COLUMN physical_bill_check_completed_by_employee_id BIGINT REFERENCES employees(id);

ALTER TABLE travel_claims
    ADD CONSTRAINT ck_travel_claim_physical_bill_status
        CHECK (physical_bill_status IN ('PENDING', 'RECEIVED', 'NOT_RECEIVED'));

CREATE INDEX idx_travel_claim_physical_bill_status ON travel_claims (physical_bill_status);

-- ---- Widen the claim-status CHECK constraint for the forward-to-Finance action ----

ALTER TABLE travel_claims DROP CONSTRAINT ck_travel_claim_status;
ALTER TABLE travel_claims ADD CONSTRAINT ck_travel_claim_status CHECK (status IN (
    'DRAFT', 'SUBMITTED', 'CANCELLED', 'HR_APPROVED'
));

-- ---- Widen the claimant/HR action-history CHECK constraint for TA4 events -----

ALTER TABLE travel_claim_actions DROP CONSTRAINT ck_travel_claim_action_type;
ALTER TABLE travel_claim_actions ADD CONSTRAINT ck_travel_claim_action_type CHECK (action_type IN (
    'CREATE', 'UPDATE', 'SUBMIT', 'CANCEL',
    'JOURNEY_LEG_ADD', 'JOURNEY_LEG_UPDATE', 'JOURNEY_LEG_REMOVE', 'JOURNEY_LEG_REORDER',
    'OVERNIGHT_STAY_ADD', 'OVERNIGHT_STAY_UPDATE', 'OVERNIGHT_STAY_REMOVE',
    'DOCUMENT_ADD', 'DOCUMENT_REMOVE',
    'DA_CLAIM_LINE_SET', 'DA_CLAIM_LINE_REMOVE',
    'ABOVE_CEILING_DECLARE',
    'PHYSICAL_BILL_RECEIVE', 'PHYSICAL_BILL_NOT_RECEIVED', 'PHYSICAL_BILL_REVOKE', 'PHYSICAL_BILL_CHECK_COMPLETE',
    'HR_APPROVE'
));
