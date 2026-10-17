-- P2: Commuted Leave remains an application mode backed exclusively by HPL.
ALTER TABLE leave_applications
    ADD COLUMN commuted_category VARCHAR(40),
    ADD COLUMN medical_document_id BIGINT REFERENCES employee_documents(id),
    ADD COLUMN medical_authority VARCHAR(250),
    ADD COLUMN medical_document_date DATE,
    ADD COLUMN medical_submitted_at TIMESTAMPTZ,
    ADD COLUMN medical_verification_status VARCHAR(20),
    ADD COLUMN medical_verified_by BIGINT REFERENCES employees(id),
    ADD COLUMN medical_verified_at TIMESTAMPTZ,
    ADD COLUMN medical_verification_remarks VARCHAR(1000),
    ADD COLUMN fitness_document_id BIGINT REFERENCES employee_documents(id),
    ADD COLUMN fitness_verification_status VARCHAR(20),
    ADD COLUMN fitness_verified_by BIGINT REFERENCES employees(id),
    ADD COLUMN fitness_verified_at TIMESTAMPTZ,
    ADD COLUMN actual_resumption_date DATE,
    ADD COLUMN qualifying_parent_leave_id BIGINT REFERENCES leave_applications(id);

ALTER TABLE leave_ledger_entries
    ADD COLUMN correction_of_entry_id BIGINT REFERENCES leave_ledger_entries(id);
CREATE INDEX ix_leave_ledger_correction_of ON leave_ledger_entries(correction_of_entry_id)
    WHERE correction_of_entry_id IS NOT NULL;

ALTER TABLE leave_applications ADD CONSTRAINT ck_commuted_category
    CHECK (commuted_category IS NULL OR commuted_category IN
      ('MEDICAL','STUDY_PUBLIC_INTEREST','MATERNITY_ADOPTION_CONTINUATION'));
ALTER TABLE leave_applications ADD CONSTRAINT ck_commuted_verification_status
    CHECK ((medical_verification_status IS NULL OR medical_verification_status IN ('PENDING','VERIFIED','REJECTED'))
       AND (fitness_verification_status IS NULL OR fitness_verification_status IN ('PENDING','VERIFIED','REJECTED')));

CREATE INDEX ix_leave_commuted_study_history
    ON leave_applications(employee_id, commuted_category, status)
    WHERE deleted_at IS NULL AND commuted_category='STUDY_PUBLIC_INTEREST';

CREATE TABLE commuted_leave_evidence_events (
    id BIGSERIAL PRIMARY KEY,
    leave_application_id BIGINT NOT NULL REFERENCES leave_applications(id),
    evidence_kind VARCHAR(30) NOT NULL,
    document_id BIGINT NOT NULL REFERENCES employee_documents(id),
    action VARCHAR(20) NOT NULL,
    verification_status VARCHAR(20) NOT NULL,
    actor_employee_id BIGINT NOT NULL REFERENCES employees(id),
    remarks VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_commuted_evidence_kind CHECK(evidence_kind IN ('MEDICAL_CERTIFICATE','FITNESS_CERTIFICATE')),
    CONSTRAINT ck_commuted_evidence_action CHECK(action IN ('SUBMITTED','VERIFIED','REJECTED')),
    CONSTRAINT ck_commuted_evidence_status CHECK(verification_status IN ('PENDING','VERIFIED','REJECTED'))
);
CREATE INDEX ix_commuted_evidence_application ON commuted_leave_evidence_events(leave_application_id,id);

CREATE TABLE leave_financial_events (
    id BIGSERIAL PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    source_type VARCHAR(40) NOT NULL,
    source_id BIGINT NOT NULL,
    event_kind VARCHAR(40) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    effective_date DATE NOT NULL,
    payroll_cycle_year INTEGER NOT NULL,
    payroll_cycle_month INTEGER NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    payroll_run_id BIGINT REFERENCES payroll_runs(id),
    reversal_of_id BIGINT REFERENCES leave_financial_events(id),
    reason VARCHAR(1000) NOT NULL,
    created_by BIGINT REFERENCES employees(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ,
    CONSTRAINT ck_leave_financial_event_amount CHECK(amount >= 0),
    CONSTRAINT ck_leave_financial_event_cycle CHECK(payroll_cycle_month BETWEEN 1 AND 12),
    CONSTRAINT ck_leave_financial_event_kind CHECK(event_kind IN ('COMMUTED_CLAWBACK_RECOVERY','EL_ENCASHMENT_PAYABLE','TERMINAL_SETTLEMENT_PAYABLE')),
    CONSTRAINT ck_leave_financial_event_status CHECK(status IN ('PENDING','INGESTED','PROCESSED','DISBURSED','FAILED','REVERSED'))
);
CREATE UNIQUE INDEX uq_leave_financial_active_source
    ON leave_financial_events(source_type,source_id,event_kind)
    WHERE status <> 'REVERSED';

CREATE TABLE commuted_leave_clawbacks (
    id BIGSERIAL PRIMARY KEY,
    leave_application_id BIGINT NOT NULL UNIQUE REFERENCES leave_applications(id),
    cessation_type VARCHAR(30) NOT NULL,
    cessation_date DATE NOT NULL,
    resumed_duty BOOLEAN NOT NULL,
    exception_type VARCHAR(40),
    exception_reference VARCHAR(250),
    excess_salary_amount NUMERIC(14,2) NOT NULL DEFAULT 0,
    financial_event_id BIGINT UNIQUE REFERENCES leave_financial_events(id),
    correction_ledger_entry_id BIGINT UNIQUE REFERENCES leave_ledger_entries(id),
    processed_by BIGINT NOT NULL REFERENCES employees(id),
    approved_by BIGINT NOT NULL REFERENCES employees(id),
    approved_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_commuted_clawback_cessation CHECK(cessation_type IN ('RESIGNATION','VOLUNTARY_RETIREMENT')),
    CONSTRAINT ck_commuted_clawback_exception CHECK(exception_type IS NULL OR exception_type IN ('DEATH','CERTIFIED_MEDICAL_INCAPACITY'))
);

ALTER TABLE leave_ledger_entries DROP CONSTRAINT ck_leave_ledger_entries_source;
ALTER TABLE leave_ledger_entries ADD CONSTRAINT ck_leave_ledger_entries_source CHECK (source IN
    ('AUTO_LATE_DEDUCTION','COMMUTED_LEAVE_HPL_DEBIT','BASELINE_TAKEON','EL_SEMI_ANNUAL_ACCRUAL',
     'EL_EOL_LAPSE_DEDUCTION','EL_ENCASHMENT_DEBIT','ATTENDANCE_PENALTY_REFUND','TRANSFER_JT_CONVERSION',
     'TERMINAL_ENCASHMENT','MIGRATION_OPENING_BALANCE','EL_AVAILMENT_DEBIT','HPL_AVAILMENT_DEBIT',
     'EL_AVAILMENT_REVERSAL','HPL_AVAILMENT_REVERSAL','COMMUTED_LEAVE_HPL_REVERSAL',
     'HPL_SEMI_ANNUAL_ACCRUAL','EL_BUFFER_RECONCILIATION','EL_BUFFER_LAPSE',
     'COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION'));
