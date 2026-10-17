-- Basic Pay Management: PIMS submodule for the regular-employee basic pay
-- register, attendance-aware annual increment batch processing, and batch
-- run history/drill-down.
--
-- Deliberately reuses the existing regular_pay_fixations / employee_service_book
-- / grade_scale_master tables that IncrementProcessingService (/api/v1/increments)
-- already writes, rather than introducing a parallel pay ledger - see
-- BasicPayManagementService's own header comment for the full reasoning.

-- ---------------------------------------------------------------- Permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('BASIC_PAY_VIEW',
     'View the Basic Pay Register (employee-wise current and as-on-date historical basic pay) '
     'and an employee''s chronological basic-pay history'),
    ('BASIC_PAY_BATCH_MANAGE',
     'Run the Annual Increment Batch, track its Service Book/Payroll post-batch operations, '
     'generate increment orders, and view batch run history with drill-down')
ON CONFLICT (code) DO NOTHING;

-- Full access: HR_ADMIN, HR_ADMIN_PERS. Read-only (register + history only, no batch
-- capability at all): HR_ADMIN_BILL - deliberately NOT granted BASIC_PAY_BATCH_MANAGE,
-- so it never sees batch run/history screens or service-book/payroll/order actions.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'BASIC_PAY_VIEW'),
    ('HR_ADMIN', 'BASIC_PAY_BATCH_MANAGE'),
    ('HR_ADMIN_PERS', 'BASIC_PAY_VIEW'),
    ('HR_ADMIN_PERS', 'BASIC_PAY_BATCH_MANAGE'),
    ('HR_ADMIN_BILL', 'BASIC_PAY_VIEW')
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------- One annual increment per employee per calendar year
-- Enforced at the DB level (not just in service/API validation) and applies to BOTH this
-- module's batch and the pre-existing /api/v1/increments endpoint (IncrementProcessingService)
-- - both write ANNUAL_INCREMENT fixations into this same table, so one guarantee here
-- protects both call paths instead of duplicating the rule per module. Confirmed before
-- adding this index that no existing (employee_id, year) duplicate exists in this data.
CREATE UNIQUE INDEX uq_regular_pay_fixation_one_annual_increment_per_year
    ON regular_pay_fixations (employee_id, (EXTRACT(YEAR FROM effective_from)::int))
    WHERE fixation_reason = 'ANNUAL_INCREMENT';

-- ---------------------------------------------------------------- Batch header

CREATE TABLE basic_pay_increment_batches (
    id                     BIGSERIAL PRIMARY KEY,
    batch_number           VARCHAR(40)  NOT NULL,
    increment_month        INTEGER      NOT NULL,
    increment_year         INTEGER      NOT NULL,
    run_by_user_id         BIGINT       REFERENCES application_users (id),
    run_at                 TIMESTAMPTZ  NOT NULL DEFAULT now(),
    selected_count         INTEGER      NOT NULL,
    effected_count         INTEGER,
    held_count             INTEGER,
    -- Overall run outcome (the whole batch is one DB transaction - PROCESSING is
    -- transient and only ever observed mid-request; a row always lands COMPLETED or FAILED).
    status                 VARCHAR(20)  NOT NULL DEFAULT 'PROCESSING',
    -- Post-batch system actions, tracked independently per PIMS_SPEC's "Waiting/Processing/
    -- Completed/Failed" requirement, even though today both execute synchronously and land
    -- together with `status` - see BasicPayManagementService for why no async queue exists yet.
    service_book_status    VARCHAR(20)  NOT NULL DEFAULT 'WAITING',
    payroll_basic_status   VARCHAR(20)  NOT NULL DEFAULT 'WAITING',
    order_status           VARCHAR(20)  NOT NULL DEFAULT 'WAITING',
    order_reference        VARCHAR(100),
    order_generated_at     TIMESTAMPTZ,
    error_detail           TEXT,
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    completed_at           TIMESTAMPTZ,

    CONSTRAINT uq_basic_pay_batch_number UNIQUE (batch_number),
    CONSTRAINT ck_basic_pay_batch_month CHECK (increment_month BETWEEN 1 AND 12),
    CONSTRAINT ck_basic_pay_batch_status CHECK (status IN ('PROCESSING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_basic_pay_batch_sb_status CHECK (service_book_status IN ('WAITING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_basic_pay_batch_payroll_status CHECK (payroll_basic_status IN ('WAITING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    -- Order generation has no in-flight state worth tracking (PDF/number generation is a
    -- single fast insert) - only WAITING (not yet generated) and COMPLETED (generated).
    CONSTRAINT ck_basic_pay_batch_order_status CHECK (order_status IN ('WAITING', 'COMPLETED'))
);

CREATE INDEX ix_basic_pay_batches_run_at ON basic_pay_increment_batches (run_at DESC);
CREATE INDEX ix_basic_pay_batches_increment_period ON basic_pay_increment_batches (increment_year, increment_month);

-- ---------------------------------------------------------------- Batch items (employee-wise drill-down)

CREATE TABLE basic_pay_increment_batch_items (
    id                       BIGSERIAL PRIMARY KEY,
    batch_id                 BIGINT       NOT NULL REFERENCES basic_pay_increment_batches (id),
    employee_id              BIGINT       NOT NULL REFERENCES employees (id),
    -- REGULAR: present on the increment month's 1st, effective that day.
    -- HELD: absent on the 1st, effective the date attendance shows they reported back
    -- within the same month (PIMS_SPEC "held-but-eligible").
    increment_type           VARCHAR(10)  NOT NULL,
    attendance_reference     VARCHAR(200),
    increment_due_date       DATE         NOT NULL,
    effective_date           DATE         NOT NULL,
    current_basic_pay        NUMERIC(12,2) NOT NULL,
    increment_amount         NUMERIC(12,2) NOT NULL,
    new_basic_pay             NUMERIC(12,2) NOT NULL,
    status                    VARCHAR(20)  NOT NULL DEFAULT 'EFFECTED',
    remarks                   VARCHAR(500),
    regular_pay_fixation_id   BIGINT       REFERENCES regular_pay_fixations (id),
    service_book_entry_id     BIGINT       REFERENCES employee_service_book (id),
    created_at                TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_basic_pay_item_type CHECK (increment_type IN ('REGULAR', 'HELD')),
    -- Always EFFECTED in practice - the whole batch is one transaction, so a mid-batch
    -- failure rolls every item back rather than landing a partial batch with some FAILED
    -- rows. Kept as a column (not hardcoded) for forward compatibility if that ever changes.
    CONSTRAINT ck_basic_pay_item_status CHECK (status IN ('EFFECTED', 'FAILED'))
);

CREATE INDEX ix_basic_pay_items_batch_id ON basic_pay_increment_batch_items (batch_id);
CREATE INDEX ix_basic_pay_items_employee_id ON basic_pay_increment_batch_items (employee_id);
