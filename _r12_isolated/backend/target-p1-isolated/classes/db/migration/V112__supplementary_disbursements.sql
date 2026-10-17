-- Supplementary Disbursement: the payment route for approved leave liabilities of NON-ACTIVE (separated/retired) payees and for terminal
-- leave settlements. Each row wraps exactly one approved leave_financial_event; it never touches the leave ledger, leave balances, employment
-- status or salary payroll. Forward-only, generic, no data changes.

CREATE TABLE supplementary_disbursements (
    id BIGSERIAL PRIMARY KEY,
    idempotency_key VARCHAR(160) NOT NULL UNIQUE,
    source_type VARCHAR(40) NOT NULL,
    source_id BIGINT NOT NULL,
    source_reference VARCHAR(80),
    leave_financial_event_id BIGINT NOT NULL REFERENCES leave_financial_events(id),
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
    reversal_of_id BIGINT REFERENCES supplementary_disbursements(id),
    correction_reference VARCHAR(500),
    service_book_entry_id BIGINT REFERENCES employee_service_book(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_supp_disb_source CHECK (source_type IN
        ('IN_SERVICE_EL_ENCASHMENT','IN_SERVICE_EL_ENCASHMENT_ARREAR','TERMINAL_LEAVE_SETTLEMENT','TERMINAL_LEAVE_ARREAR')),
    CONSTRAINT ck_supp_disb_status CHECK (status IN ('PENDING_AUTHORIZATION','AUTHORIZED','PAID','FAILED','REVERSED','CANCELLED')),
    CONSTRAINT ck_supp_disb_payee CHECK (payee_verification_status IN ('PENDING','VERIFIED')),
    CONSTRAINT ck_supp_disb_amount CHECK (amount > 0),
    CONSTRAINT ck_supp_disb_maker_checker CHECK (authorizer_employee_id IS NULL OR authorizer_employee_id <> maker_employee_id),
    CONSTRAINT ck_supp_disb_authorized CHECK (status NOT IN ('AUTHORIZED','PAID') OR (authorizer_employee_id IS NOT NULL AND payee_verification_status = 'VERIFIED')),
    CONSTRAINT ck_supp_disb_paid CHECK (status <> 'PAID' OR (payment_reference IS NOT NULL AND payment_date IS NOT NULL))
);
-- one live supplementary disbursement per approved payable
CREATE UNIQUE INDEX uq_supp_disb_live_event ON supplementary_disbursements(leave_financial_event_id) WHERE status NOT IN ('REVERSED','CANCELLED');
CREATE INDEX ix_supp_disb_employee ON supplementary_disbursements(employee_id);
CREATE INDEX ix_supp_disb_source ON supplementary_disbursements(source_type, source_id);
