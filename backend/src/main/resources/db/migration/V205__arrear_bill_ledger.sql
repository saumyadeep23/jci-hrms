-- Employee Claims & Bill Workspace: manual-entry maker-checker ledger for arrear types that have
-- no automated calculation engine anywhere in this codebase today (pay-fixation, promotion,
-- increment, pay-revision, attendance/LWP-correction, and approved-claim correction/top-up).
-- Bill Section enters the already-sanctioned quantum + source order reference; this ledger
-- tracks/verifies/HR-finalizes it, then each line routes to claim_supplementary_bills (V204) for
-- Finance authorization and payment. DA/IDA arrears (already auto-realized straight into a
-- PayrollBatch - see IdaArrearComputationService) and leave-encashment arrears (already on
-- leave_financial_revisions, V109) are untouched - this ledger only covers the types neither of
-- those already handles. Additive only; never touches V1-V204.

CREATE TABLE arrear_bill_batches (
    id BIGSERIAL PRIMARY KEY,
    arrear_type VARCHAR(40) NOT NULL,
    source_order_ref VARCHAR(100) NOT NULL,
    source_order_date DATE NOT NULL,
    retro_period_from DATE,
    retro_period_to DATE,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    remarks VARCHAR(1000),
    prepared_by BIGINT NOT NULL REFERENCES employees(id),
    verified_by BIGINT REFERENCES employees(id),
    verified_at TIMESTAMPTZ,
    finalized_by BIGINT REFERENCES employees(id),
    finalized_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_arrear_batch_type CHECK (arrear_type IN
        ('PAY_FIXATION','PROMOTION','INCREMENT','PAY_REVISION','ATTENDANCE_LWP_CORRECTION','CLAIM_CORRECTION_TOPUP')),
    CONSTRAINT ck_arrear_batch_status CHECK (status IN ('DRAFT','HR_VERIFIED','HR_FINALIZED','ROUTED','REJECTED','CANCELLED')),
    CONSTRAINT ck_arrear_batch_maker_checker CHECK (verified_by IS NULL OR verified_by <> prepared_by)
);

CREATE TABLE arrear_bill_lines (
    id BIGSERIAL PRIMARY KEY,
    batch_id BIGINT NOT NULL REFERENCES arrear_bill_batches(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    arrear_type VARCHAR(40) NOT NULL,
    source_order_ref VARCHAR(100) NOT NULL,
    gross_arrear_amount NUMERIC(14,2) NOT NULL,
    cpf_employer_contribution_arrear NUMERIC(14,2) NOT NULL DEFAULT 0,
    nps_employer_contribution_arrear NUMERIC(14,2) NOT NULL DEFAULT 0,
    deductions_amount NUMERIC(14,2) NOT NULL DEFAULT 0,
    net_payable_amount NUMERIC(14,2) NOT NULL,
    payment_channel VARCHAR(30) NOT NULL DEFAULT 'BANK_TRANSFER',
    claim_supplementary_bill_id BIGINT REFERENCES claim_supplementary_bills(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_arrear_line_gross CHECK (gross_arrear_amount > 0),
    CONSTRAINT ck_arrear_line_net CHECK (net_payable_amount > 0),
    CONSTRAINT uq_arrear_line_batch_employee UNIQUE (batch_id, employee_id),
    -- Prior-disbursement check: the same employee cannot be entered twice for the same source order,
    -- even across two different batches.
    CONSTRAINT uq_arrear_line_order_employee UNIQUE (employee_id, arrear_type, source_order_ref)
);
CREATE INDEX ix_arrear_line_batch ON arrear_bill_lines(batch_id);
CREATE INDEX ix_arrear_line_employee ON arrear_bill_lines(employee_id);
