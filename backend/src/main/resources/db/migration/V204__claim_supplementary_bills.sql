-- Employee Claims & Bill Workspace: a generic "supplementary bill" payment route for reimbursement
-- claims and arrears that have no automated-payroll linkage today (TA/DA, Medical, and the new
-- Arrear Bill Ledger types - see V205). Deliberately a NEW table rather than widening the existing
-- leave-specific supplementary_disbursements (V112): that table hard-requires a
-- leave_financial_event_id and its service unconditionally calls event.markDisbursed() on payment,
-- so retrofitting it risks the already-shipped leave-encashment disbursement path. This table
-- mirrors its proven shape (idempotent creation, payee verification, maker != authorizer,
-- paid/failed/retry/reversed) without that coupling. Additive only; never touches V1-V203.

CREATE TABLE claim_supplementary_bills (
    id BIGSERIAL PRIMARY KEY,
    idempotency_key VARCHAR(160) NOT NULL UNIQUE,
    source_type VARCHAR(40) NOT NULL,
    source_id BIGINT NOT NULL,
    source_reference VARCHAR(120),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    employment_status_snapshot VARCHAR(30) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    payee_verification_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    payee_verified_by BIGINT REFERENCES employees(id),
    payee_verified_at TIMESTAMPTZ,
    maker_employee_id BIGINT NOT NULL REFERENCES employees(id),
    authorizer_employee_id BIGINT REFERENCES employees(id),
    authorized_at TIMESTAMPTZ,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING_AUTHORIZATION',
    payment_reference VARCHAR(120),
    payment_date DATE,
    paid_by BIGINT REFERENCES employees(id),
    failure_reason VARCHAR(500),
    attempt_count INTEGER NOT NULL DEFAULT 0,
    correction_reference VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_claim_supp_bill_source CHECK (source_type IN
        ('TADA_REIMBURSEMENT','MEDICAL_REIMBURSEMENT','CEA_REIMBURSEMENT',
         'ARREAR_PAY_FIXATION','ARREAR_PROMOTION','ARREAR_INCREMENT','ARREAR_PAY_REVISION',
         'ARREAR_ATTENDANCE_LWP_CORRECTION','ARREAR_CLAIM_CORRECTION_TOPUP')),
    CONSTRAINT ck_claim_supp_bill_status CHECK (status IN ('PENDING_AUTHORIZATION','AUTHORIZED','PAID','FAILED','REVERSED','CANCELLED')),
    CONSTRAINT ck_claim_supp_bill_payee CHECK (payee_verification_status IN ('PENDING','VERIFIED')),
    CONSTRAINT ck_claim_supp_bill_amount CHECK (amount > 0),
    CONSTRAINT ck_claim_supp_bill_maker_checker CHECK (authorizer_employee_id IS NULL OR authorizer_employee_id <> maker_employee_id),
    CONSTRAINT ck_claim_supp_bill_authorized CHECK (status NOT IN ('AUTHORIZED','PAID') OR (authorizer_employee_id IS NOT NULL AND payee_verification_status = 'VERIFIED')),
    CONSTRAINT ck_claim_supp_bill_paid CHECK (status <> 'PAID' OR (payment_reference IS NOT NULL AND payment_date IS NOT NULL))
);
CREATE INDEX ix_claim_supp_bill_employee ON claim_supplementary_bills(employee_id);
CREATE INDEX ix_claim_supp_bill_source ON claim_supplementary_bills(source_type, source_id);

-- Duplicate-payment guard for TA/DA and Medical claims, mirroring the pattern already proven on
-- employee_cea_claims.is_payroll_processed - a claim can be picked up into a supplementary bill
-- exactly once.
ALTER TABLE tada_claims ADD COLUMN picked_up_for_payment BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE medical_claims ADD COLUMN picked_up_for_payment BOOLEAN NOT NULL DEFAULT FALSE;
