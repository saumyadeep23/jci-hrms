-- V121 - Leave accrual engine closure: new-joiner initial credit, CL/RH annual credit, one authoritative credit per employee / head / period, the onboarding activation
-- outbox, DOJ-correction requirements and the accrual audit trail.
--
-- Forward-only (B117 and V1-V120 untouched). Ledger rows stay immutable: every credit is a ledger transaction; leave_credit_postings is the authoritative
-- "this employee/head/period was credited" record whose UNIQUE key is what makes a scheduler double-run, a retry, a restart or a concurrent attempt harmless.

-- 1. New authoritative ledger sources (a zero-delta carry-forward marker keeps the year-row opening provenance)
ALTER TABLE leave_ledger_entries DROP CONSTRAINT ck_leave_ledger_entries_source;
ALTER TABLE leave_ledger_entries ADD CONSTRAINT ck_leave_ledger_entries_source CHECK (source IN (
    'AUTO_LATE_DEDUCTION','COMMUTED_LEAVE_HPL_DEBIT','BASELINE_TAKEON','EL_SEMI_ANNUAL_ACCRUAL','EL_EOL_LAPSE_DEDUCTION','EL_ENCASHMENT_DEBIT','ATTENDANCE_PENALTY_REFUND',
    'TRANSFER_JT_CONVERSION','TERMINAL_ENCASHMENT','MIGRATION_OPENING_BALANCE','EL_AVAILMENT_DEBIT','HPL_AVAILMENT_DEBIT','EL_AVAILMENT_REVERSAL','HPL_AVAILMENT_REVERSAL',
    'COMMUTED_LEAVE_HPL_REVERSAL','HPL_SEMI_ANNUAL_ACCRUAL','EL_BUFFER_RECONCILIATION','EL_BUFFER_LAPSE','COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION','EL_ENCASHMENT_REVERSAL',
    'TERMINAL_EL_ENCASHMENT','TERMINAL_HPL_ENCASHMENT','TERMINAL_EL_ENCASH_REVERSAL','TERMINAL_HPL_ENCASH_REVERSAL',
    'INITIAL_JOINING_CREDIT','LEAVE_CARD_ANNUAL_CREDIT','BALANCE_YEAR_CARRY_FORWARD'));

-- 2. One authoritative credit per (employee, head, entitlement period), whatever the event that produced it
CREATE TABLE leave_credit_postings (
    id              BIGSERIAL PRIMARY KEY,
    employee_id     BIGINT        NOT NULL REFERENCES employees(id),
    leave_type_id   BIGINT        NOT NULL REFERENCES leave_types(id),
    period_key      VARCHAR(20)   NOT NULL,            -- CY_2026 (CL/RH) | JAN_JUN_2027 / JUL_DEC_2026 (EL/HPL)
    event_type      VARCHAR(30)   NOT NULL CHECK (event_type IN ('INITIAL_JOINING_CREDIT','ANNUAL_CREDIT','REGULAR_HALF_YEAR_CREDIT')),
    credit_days     NUMERIC(10,4) NOT NULL CHECK (credit_days >= 0),
    gross_days      NUMERIC(10,4) NOT NULL DEFAULT 0,
    reduction_days  NUMERIC(10,4) NOT NULL DEFAULT 0,
    effective_date  DATE          NOT NULL,             -- the ENTITLEMENT basis (DOJ for an initial credit, the cycle date otherwise) - never the code-generation date
    date_of_joining DATE,
    trigger_date    DATE          NOT NULL,             -- the day the credit was actually initiated (employee-code activation / scheduler / retry)
    policy_version  VARCHAR(40)   NOT NULL,
    calculation     TEXT          NOT NULL,             -- the inputs and the arithmetic, for audit
    ledger_entry_id BIGINT        REFERENCES leave_ledger_entries(id),
    source          VARCHAR(12)   NOT NULL CHECK (source IN ('ONBOARDING','SCHEDULER','HR_RETRY','HR_RUN')),
    actor_name      VARCHAR(150)  NOT NULL,
    posted_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_leave_credit_period UNIQUE (employee_id, leave_type_id, period_key)
);
CREATE INDEX ix_lcp_employee ON leave_credit_postings(employee_id, posted_at);
CREATE OR REPLACE FUNCTION leave_credit_postings_protect() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'LEAVE_CREDIT_POSTING_IMMUTABLE: an authoritative leave credit posting cannot be changed or deleted; post a compensating correction';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lcp_protect BEFORE UPDATE OR DELETE ON leave_credit_postings FOR EACH ROW EXECUTE FUNCTION leave_credit_postings_protect();

-- 3. Onboarding activation outbox: written in the SAME transaction that persists the employee (and therefore the Employee Code), so an employee can never exist
--    without an initialization record; processed immediately after commit and retried by the scheduler / HR until POSTED or NOT_ELIGIBLE.
CREATE TABLE leave_initialization_requests (
    id              BIGSERIAL PRIMARY KEY,
    employee_id     BIGINT       NOT NULL UNIQUE REFERENCES employees(id),
    employee_code   VARCHAR(30)  NOT NULL,
    status          VARCHAR(14)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','POSTED','NOT_ELIGIBLE','FAILED')),
    attempts        INTEGER      NOT NULL DEFAULT 0,
    last_error      VARCHAR(500),
    employment_category VARCHAR(20),
    activation_date DATE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at    TIMESTAMPTZ
);
CREATE INDEX ix_lir_status ON leave_initialization_requests(status, created_at);

-- 4. A Date-of-Joining change after credits were posted never rewrites the ledger: it raises a controlled requirement (compensating entries are a separate, reviewed act).
CREATE TABLE leave_credit_correction_requirements (
    id               BIGSERIAL PRIMARY KEY,
    employee_id      BIGINT       NOT NULL REFERENCES employees(id),
    previous_doj     DATE         NOT NULL,
    corrected_doj    DATE         NOT NULL,
    posted_credits   VARCHAR(300) NOT NULL,
    expected_credits VARCHAR(300) NOT NULL,
    status           VARCHAR(12)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','RESOLVED')),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    resolved_at      TIMESTAMPTZ,
    CONSTRAINT uq_lccr UNIQUE (employee_id, corrected_doj)
);

-- 5. Accrual audit trail (append-only). Never holds authentication data.
CREATE TABLE leave_accrual_audit_events (
    id                  BIGSERIAL PRIMARY KEY,
    event_type          VARCHAR(50)  NOT NULL,
    occurred_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_type          VARCHAR(10)  NOT NULL CHECK (actor_type IN ('EMPLOYEE','USER','SYSTEM')),
    actor_name          VARCHAR(150) NOT NULL,
    subject_employee_id BIGINT,
    reference_type      VARCHAR(40),
    reference_id        VARCHAR(60),
    outcome_code        VARCHAR(60),
    detail              TEXT
);
CREATE INDEX ix_laae_subject ON leave_accrual_audit_events(subject_employee_id, occurred_at);
CREATE OR REPLACE FUNCTION leave_accrual_audit_protect() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'LEAVE_ACCRUAL_AUDIT_IMMUTABLE: an accrual audit event cannot be changed or deleted';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_laae_protect BEFORE UPDATE OR DELETE ON leave_accrual_audit_events FOR EACH ROW EXECUTE FUNCTION leave_accrual_audit_protect();

-- 6. Permissions (SYSTEM_ADMIN / SUPER_ADMIN receive none). Nobody can type a balance: every run executes the policy.
INSERT INTO permissions(code, description) VALUES
 ('LEAVE_ACCRUAL_VIEW',  'View new-joiner initialization status, accrual results and exceptions'),
 ('LEAVE_ACCRUAL_RETRY', 'Retry a failed new-joiner leave initialization (policy is re-executed, balances are never typed)'),
 ('LEAVE_ACCRUAL_RUN',   'Run / re-run a due scheduled accrual or buffer reconciliation safely (idempotent, policy-driven)')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS', 'LEAVE_ACCRUAL_VIEW'),
 ('HR_ADMIN_PERS', 'LEAVE_ACCRUAL_VIEW'), ('HR_ADMIN_PERS', 'LEAVE_ACCRUAL_RETRY'), ('HR_ADMIN_PERS', 'LEAVE_ACCRUAL_RUN')
ON CONFLICT DO NOTHING;
