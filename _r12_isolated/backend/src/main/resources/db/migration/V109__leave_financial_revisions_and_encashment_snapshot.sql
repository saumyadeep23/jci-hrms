-- P3/P4: retrospective-pay ("arrear") financial revisions against an already approved leave encashment
-- (in-service EL or terminal EL/HPL), frozen encashment pay snapshot, and Service Book leave-source linkage.
-- Forward-only, generic, no employee data, no leave balances touched. A revision is a FINANCIAL consequence:
-- it never references or posts a leave ledger row.

-- 1. Frozen pay snapshot on the in-service encashment (previously only DA rate + gross were persisted, and the
--    Service Book narrative re-read the *current* fixation). Nullable: pre-V109 rows have no snapshot and are
--    reported PAY_REVISION_NOT_RESOLVED by the arrear engine instead of being guessed.
ALTER TABLE leave_encashment_application
    ADD COLUMN basic_pay_applied     NUMERIC(14,2),
    ADD COLUMN da_amount_applied     NUMERIC(14,2),
    ADD COLUMN pay_divisor           INTEGER,
    ADD COLUMN calc_formula_version  VARCHAR(40),
    ADD COLUMN calc_effective_date   DATE;

-- 2. Payroll event identity: distinguish original vs arrear payables.
ALTER TABLE leave_financial_events DROP CONSTRAINT ck_leave_financial_event_kind;
ALTER TABLE leave_financial_events ADD CONSTRAINT ck_leave_financial_event_kind CHECK(event_kind IN
    ('COMMUTED_CLAWBACK_RECOVERY','EL_ENCASHMENT_PAYABLE','TERMINAL_SETTLEMENT_PAYABLE',
     'EL_ENCASHMENT_ARREAR_PAYABLE','TERMINAL_SETTLEMENT_ARREAR_PAYABLE'));

-- 3. Generic retrospective financial revision (arrear) ledger.
CREATE TABLE leave_financial_revisions (
    id BIGSERIAL PRIMARY KEY,
    source_type VARCHAR(40) NOT NULL,
    source_id BIGINT NOT NULL,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    arrear_type VARCHAR(30) NOT NULL,
    revision_ref VARCHAR(120) NOT NULL,
    revision_effective_date DATE NOT NULL,
    original_effective_date DATE NOT NULL,
    frozen_el_days NUMERIC(8,4) NOT NULL,
    frozen_hpl_days NUMERIC(8,4) NOT NULL DEFAULT 0,
    original_basic NUMERIC(14,2) NOT NULL,
    original_da_rate NUMERIC(8,4) NOT NULL,
    revised_basic NUMERIC(14,2) NOT NULL,
    revised_da_rate NUMERIC(8,4) NOT NULL,
    original_entitlement NUMERIC(14,2) NOT NULL,
    prior_arrears NUMERIC(14,2) NOT NULL,
    revised_cumulative_entitlement NUMERIC(14,2) NOT NULL,
    arrear_amount NUMERIC(14,2) NOT NULL,
    formula_version VARCHAR(40) NOT NULL,
    status VARCHAR(30) NOT NULL,
    calculated_by BIGINT NOT NULL REFERENCES employees(id),
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    verified_by BIGINT REFERENCES employees(id),
    verified_at TIMESTAMPTZ,
    payee_details_verified BOOLEAN NOT NULL DEFAULT FALSE,
    approved_by BIGINT REFERENCES employees(id),
    approved_at TIMESTAMPTZ,
    financial_event_id BIGINT UNIQUE REFERENCES leave_financial_events(id),
    service_book_entry_id BIGINT,
    disbursed_at TIMESTAMPTZ,
    remarks VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_leave_financial_revision_identity UNIQUE(source_type, source_id, arrear_type, revision_ref),
    CONSTRAINT ck_leave_revision_source CHECK(source_type IN ('IN_SERVICE_EL_ENCASHMENT','TERMINAL_LEAVE_ENCASHMENT')),
    CONSTRAINT ck_leave_revision_type CHECK(arrear_type IN ('DA_REVISION','PAY_REVISION','CORRECTION')),
    CONSTRAINT ck_leave_revision_status CHECK(status IN
        ('IDENTIFIED','CALCULATED','VERIFIED','APPROVED','DISBURSEMENT_PENDING','DISBURSED','REJECTED','REVERSED')),
    CONSTRAINT ck_leave_revision_amount CHECK(arrear_amount > 0),
    CONSTRAINT ck_leave_revision_cumulative CHECK(revised_cumulative_entitlement - original_entitlement - prior_arrears = arrear_amount),
    CONSTRAINT ck_leave_revision_maker_checker CHECK(
        (verified_by IS NULL OR verified_by <> calculated_by)
        AND (approved_by IS NULL OR (approved_by <> calculated_by AND approved_by <> verified_by)))
);
CREATE INDEX ix_leave_revision_source ON leave_financial_revisions(source_type, source_id, id);
CREATE INDEX ix_leave_revision_employee ON leave_financial_revisions(employee_id);

-- 4. Service Book trace of the leave/financial source (original entry and each arrear entry).
ALTER TABLE employee_service_book
    ADD COLUMN leave_source_type VARCHAR(40),
    ADD COLUMN leave_source_id BIGINT,
    ADD COLUMN leave_ledger_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    ADD COLUMN leave_financial_event_id BIGINT REFERENCES leave_financial_events(id),
    ADD COLUMN leave_revision_id BIGINT REFERENCES leave_financial_revisions(id);
CREATE UNIQUE INDEX uq_service_book_leave_source
    ON employee_service_book(leave_source_type, leave_source_id, COALESCE(leave_revision_id, 0))
    WHERE leave_source_type IS NOT NULL;
ALTER TABLE leave_financial_revisions
    ADD CONSTRAINT fk_leave_revision_service_book FOREIGN KEY(service_book_entry_id) REFERENCES employee_service_book(id);

-- 5. Payroll head for terminal-encashment arrears (the in-service head EL_ENCASHMENT_ARREAR already exists, V64).
INSERT INTO salary_head_master (code, name, head_type, is_variable, is_taxable)
SELECT 'TERM_ENCASH_ARREAR', 'Terminal Leave Encashment - Arrear', 'EARNING', true, true
WHERE NOT EXISTS (SELECT 1 FROM salary_head_master WHERE code='TERM_ENCASH_ARREAR');
