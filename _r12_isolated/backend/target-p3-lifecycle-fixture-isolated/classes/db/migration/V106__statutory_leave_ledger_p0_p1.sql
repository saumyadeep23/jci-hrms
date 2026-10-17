-- P0/P1 statutory leave accounting foundation. Legacy EL split columns remain read-only
-- compatibility data; no historical employee is activated or assigned a guessed opening.

ALTER TABLE leave_balances
    ADD COLUMN authority_state VARCHAR(32) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN buffer_days NUMERIC(8,4) NOT NULL DEFAULT 0,
    ADD COLUMN reserved_buffer_days NUMERIC(8,4) NOT NULL DEFAULT 0,
    ADD COLUMN projection_version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE leave_balances
    ALTER COLUMN credited_days TYPE NUMERIC(12,8),
    ALTER COLUMN used_days TYPE NUMERIC(12,8),
    ALTER COLUMN reserved_days TYPE NUMERIC(12,8),
    ALTER COLUMN buffer_days TYPE NUMERIC(12,8),
    ALTER COLUMN reserved_buffer_days TYPE NUMERIC(12,8);

ALTER TABLE leave_balances ADD CONSTRAINT ck_leave_balance_authority_state
    CHECK (authority_state IN ('LEGACY','RECONCILIATION_REQUIRED','VERIFIED','UNIFIED_ACTIVE'));
ALTER TABLE leave_balances ADD CONSTRAINT ck_leave_balance_nonnegative_projection
    CHECK (credited_days >= 0 AND used_days >= 0 AND reserved_days >= 0
       AND buffer_days >= 0 AND reserved_buffer_days >= 0
       AND reserved_buffer_days <= buffer_days
       AND credited_days - used_days - reserved_days >= 0);

ALTER TABLE leave_applications
    ADD COLUMN debited_buffer_days NUMERIC(8,4),
    ADD COLUMN debited_permanent_days NUMERIC(8,4),
    ADD COLUMN statutory_debit_entry_id BIGINT;

ALTER TABLE leave_encashment_application
    ADD COLUMN unified_reserved_buffer_days NUMERIC(12,8),
    ADD COLUMN unified_reserved_permanent_days NUMERIC(12,8),
    ADD COLUMN statutory_debit_entry_id BIGINT;

CREATE TABLE leave_balance_reconciliations (
    id BIGSERIAL PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    leave_type_id BIGINT NOT NULL REFERENCES leave_types(id),
    balance_year INTEGER NOT NULL,
    legacy_ordinary_available NUMERIC(8,4),
    legacy_overall_current NUMERIC(8,4),
    legacy_encashable_current NUMERIC(8,4),
    legacy_enjoyable_current NUMERIC(8,4),
    ledger_derived_balance NUMERIC(8,4),
    proposed_opening_balance NUMERIC(8,4),
    status VARCHAR(20) NOT NULL,
    reason_code VARCHAR(64),
    evidence_reference VARCHAR(500),
    prepared_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    prepared_by_employee_id BIGINT REFERENCES employees(id),
    verified_at TIMESTAMPTZ,
    verified_by_employee_id BIGINT REFERENCES employees(id),
    opening_ledger_entry_id BIGINT,
    CONSTRAINT uq_leave_reconciliation_employee_type_year UNIQUE(employee_id, leave_type_id, balance_year),
    CONSTRAINT ck_leave_reconciliation_status CHECK(status IN ('PENDING','RECONCILED','EXCEPTION','VERIFIED','MIGRATED')),
    CONSTRAINT ck_leave_reconciliation_verified CHECK(
      status NOT IN ('VERIFIED','MIGRATED') OR
      (verified_at IS NOT NULL AND proposed_opening_balance IS NOT NULL))
);

-- Populate the governance queue only. Never proposes or activates a balance.
INSERT INTO leave_balance_reconciliations(
    employee_id, leave_type_id, balance_year,
    legacy_ordinary_available, legacy_overall_current,
    legacy_encashable_current, legacy_enjoyable_current,
    status, reason_code, evidence_reference)
SELECT e.employee_id, e.leave_type_id, e.year,
       lb.credited_days - lb.used_days - lb.reserved_days,
       e.current_balance, e.encashable_current, e.enjoyable_current,
       'EXCEPTION',
       CASE
         WHEN e.current_balance <> e.encashable_current + e.enjoyable_current
           THEN 'ENTITLEMENT_COMPONENTS_DO_NOT_EQUAL_TOTAL'
         WHEN lb.id IS NULL THEN 'MISSING_OPENING_BALANCE_EVIDENCE'
         WHEN lb.credited_days - lb.used_days - lb.reserved_days <> e.current_balance
           THEN 'ORDINARY_BALANCE_DIFFERS_FROM_ENTITLEMENT_BALANCE'
         ELSE 'MISSING_HISTORICAL_LEDGER'
       END,
       'V106 automated evidence inventory; authoritative balance requires HR verification'
FROM leave_entitlement_balance e
LEFT JOIN leave_balances lb ON lb.employee_id=e.employee_id
 AND lb.leave_type_id=e.leave_type_id AND lb.year=e.year
ON CONFLICT (employee_id,leave_type_id,balance_year) DO NOTHING;

ALTER TABLE leave_ledger_entries
    ALTER COLUMN delta_days TYPE NUMERIC(8,4),
    ADD COLUMN transaction_category VARCHAR(48),
    ADD COLUMN pre_balance NUMERIC(8,4),
    ADD COLUMN post_balance NUMERIC(8,4),
    ADD COLUMN pre_buffer NUMERIC(8,4),
    ADD COLUMN post_buffer NUMERIC(8,4),
    ADD COLUMN accrual_run_id BIGINT,
    ADD COLUMN encashment_application_id BIGINT REFERENCES leave_encashment_application(id),
    ADD COLUMN sanction_reference VARCHAR(160),
    ADD COLUMN actor_kind VARCHAR(16) NOT NULL DEFAULT 'SYSTEM',
    ADD COLUMN actor_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN approver_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN reversal_of_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    ADD COLUMN attested_through_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    ADD COLUMN attested_balance NUMERIC(8,4),
    ADD COLUMN attested_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN attested_at TIMESTAMPTZ;

ALTER TABLE leave_ledger_entries ADD CONSTRAINT ck_leave_ledger_actor_kind
    CHECK(actor_kind IN ('SYSTEM','EMPLOYEE'));
ALTER TABLE leave_ledger_entries DROP CONSTRAINT ck_leave_ledger_entries_source;
ALTER TABLE leave_ledger_entries ADD CONSTRAINT ck_leave_ledger_entries_source CHECK (source IN
    ('AUTO_LATE_DEDUCTION','COMMUTED_LEAVE_HPL_DEBIT','BASELINE_TAKEON','EL_SEMI_ANNUAL_ACCRUAL',
     'EL_EOL_LAPSE_DEDUCTION','EL_ENCASHMENT_DEBIT','ATTENDANCE_PENALTY_REFUND','TRANSFER_JT_CONVERSION',
     'TERMINAL_ENCASHMENT','MIGRATION_OPENING_BALANCE','EL_AVAILMENT_DEBIT','HPL_AVAILMENT_DEBIT',
     'EL_AVAILMENT_REVERSAL','HPL_AVAILMENT_REVERSAL','COMMUTED_LEAVE_HPL_REVERSAL',
     'HPL_SEMI_ANNUAL_ACCRUAL','EL_BUFFER_RECONCILIATION','EL_BUFFER_LAPSE'));
CREATE UNIQUE INDEX uq_leave_ledger_reversal_once
    ON leave_ledger_entries(reversal_of_entry_id) WHERE reversal_of_entry_id IS NOT NULL;

CREATE TABLE statutory_leave_accrual_runs (
    id BIGSERIAL PRIMARY KEY,
    leave_type_id BIGINT NOT NULL REFERENCES leave_types(id),
    cycle_year INTEGER NOT NULL,
    half_year SMALLINT NOT NULL,
    effective_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'RUNNING',
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    initiated_by_employee_id BIGINT REFERENCES employees(id),
    posted_count INTEGER NOT NULL DEFAULT 0,
    skipped_count INTEGER NOT NULL DEFAULT 0,
    failed_count INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uq_statutory_accrual_run UNIQUE(leave_type_id,cycle_year,half_year),
    CONSTRAINT ck_statutory_accrual_half CHECK(half_year IN (1,2)),
    CONSTRAINT ck_statutory_accrual_status CHECK(status IN ('RUNNING','COMPLETED','PARTIAL','FAILED'))
);

ALTER TABLE leave_ledger_entries
    ADD CONSTRAINT fk_leave_ledger_accrual_run FOREIGN KEY(accrual_run_id)
    REFERENCES statutory_leave_accrual_runs(id);

CREATE TABLE statutory_leave_accrual_results (
    id BIGSERIAL PRIMARY KEY,
    run_id BIGINT NOT NULL REFERENCES statutory_leave_accrual_runs(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    leave_type_id BIGINT NOT NULL REFERENCES leave_types(id),
    cycle_year INTEGER NOT NULL,
    half_year SMALLINT NOT NULL,
    status VARCHAR(24) NOT NULL,
    gross_credit NUMERIC(8,4) NOT NULL DEFAULT 0,
    reduction_days NUMERIC(8,4) NOT NULL DEFAULT 0,
    net_credit NUMERIC(8,4) NOT NULL DEFAULT 0,
    ledger_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    error_message VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_statutory_accrual_employee_cycle UNIQUE(employee_id,leave_type_id,cycle_year,half_year),
    CONSTRAINT ck_statutory_accrual_result_status CHECK(status IN ('POSTED','ALREADY_POSTED','SKIPPED','FAILED'))
);

CREATE TABLE statutory_leave_reconciliation_runs (
    id BIGSERIAL PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    leave_type_id BIGINT NOT NULL REFERENCES leave_types(id),
    cycle_year INTEGER NOT NULL,
    half_year SMALLINT NOT NULL,
    reconciled_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    merged_days NUMERIC(8,4) NOT NULL DEFAULT 0,
    lapsed_days NUMERIC(8,4) NOT NULL DEFAULT 0,
    ledger_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    CONSTRAINT uq_statutory_reconciliation_cycle UNIQUE(employee_id,leave_type_id,cycle_year,half_year),
    CONSTRAINT ck_statutory_reconciliation_half CHECK(half_year IN (1,2))
);

ALTER TABLE leave_balance_reconciliations
    ADD CONSTRAINT fk_leave_reconciliation_opening_entry
    FOREIGN KEY(opening_ledger_entry_id) REFERENCES leave_ledger_entries(id);

ALTER TABLE leave_applications
    ADD CONSTRAINT fk_leave_application_statutory_entry
    FOREIGN KEY(statutory_debit_entry_id) REFERENCES leave_ledger_entries(id);
ALTER TABLE leave_encashment_application
    ADD CONSTRAINT fk_encashment_statutory_entry FOREIGN KEY(statutory_debit_entry_id) REFERENCES leave_ledger_entries(id);

CREATE INDEX ix_leave_ledger_employee_type_effective
    ON leave_ledger_entries(employee_id,leave_type_id,entry_date,id);
CREATE INDEX ix_leave_reconciliation_status ON leave_balance_reconciliations(status,reason_code);

CREATE OR REPLACE FUNCTION reject_posted_leave_ledger_mutation() RETURNS trigger AS $$
BEGIN
  RAISE EXCEPTION 'Posted statutory leave ledger rows are immutable; post a reversal/correction';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_leave_ledger_no_update BEFORE UPDATE ON leave_ledger_entries
  FOR EACH ROW EXECUTE FUNCTION reject_posted_leave_ledger_mutation();
CREATE TRIGGER trg_leave_ledger_no_delete BEFORE DELETE ON leave_ledger_entries
  FOR EACH ROW EXECUTE FUNCTION reject_posted_leave_ledger_mutation();
