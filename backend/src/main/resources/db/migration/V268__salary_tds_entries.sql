-- TDS Workspace: Salary TDS Review maker/checker entries. Created only when a human Maker acts
-- (prepare/confirm-unchanged) - PayrollBatchComputationService never auto-creates one; see
-- payroll_monthly_tds_computations (V267) for the engine's own, separate, automatic snapshot.
--
-- calculated_tds is sourced from payroll_monthly_tds_computations.engine_calculated_amount (the pure,
-- override-free figure) and is NEVER overwritten again by anything, including approval's write-back
-- into Head 40 - it stays the original engine output for audit/comparison by construction.
--
-- final_tds defaults to calculated_tds unless the preparer supplies an adjustment + mandatory reason.
-- On approve(), Head 40 / that employee's payroll_monthly_records totals / payroll_batches totals are
-- ALWAYS rewritten to final_tds (not conditionally - this is what overwrites any stale legacy-override
-- figure that might already be sitting in Head 40 from before this run). On reopen(), Head 40 is
-- restored to calculated_tds, not whatever the legacy override tool last wrote.
--
-- UNIQUE(payroll_batch_id, employee_id, batch_run_version): a rerun (new batch_run_version) can never
-- collide with a prior run's entries - the finalisation gate and the Salary TDS Review list only ever
-- query entries at the batch's CURRENT run_version, so prior-run rows simply stop counting.

CREATE TABLE salary_tds_entries (
    id                      BIGSERIAL     PRIMARY KEY,
    payroll_batch_id        BIGINT        NOT NULL REFERENCES payroll_batches (id),
    batch_run_version       INT           NOT NULL,
    employee_id             BIGINT        NOT NULL REFERENCES employees (id),
    financial_year          VARCHAR(10)   NOT NULL,
    payroll_month           INT           NOT NULL,
    payroll_year            INT           NOT NULL,
    regime                  VARCHAR(10)   NOT NULL CHECK (regime IN ('NEW', 'OLD')),
    is_default_regime       BOOLEAN       NOT NULL,
    calculated_tds          NUMERIC(12,2) NOT NULL,
    final_tds               NUMERIC(12,2) NOT NULL,
    adjustment_reason       VARCHAR(500),
    cumulative_gross_ytd    NUMERIC(14,2),
    cumulative_tds_ytd      NUMERIC(14,2),
    status                  VARCHAR(20)   NOT NULL DEFAULT 'PREPARED' CHECK (status IN ('PREPARED', 'APPROVED')),
    prepared_by_employee_id BIGINT        NOT NULL REFERENCES employees (id),
    prepared_at             TIMESTAMPTZ   NOT NULL,
    approved_by_employee_id BIGINT        REFERENCES employees (id),
    approved_at             TIMESTAMPTZ,
    version                 BIGINT        NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_salary_tds_entry UNIQUE (payroll_batch_id, employee_id, batch_run_version),
    CONSTRAINT chk_salary_tds_adjustment_reason_minlen
        CHECK (final_tds = calculated_tds OR (adjustment_reason IS NOT NULL AND char_length(TRIM(adjustment_reason)) >= 10))
);
CREATE INDEX idx_salary_tds_entry_batch ON salary_tds_entries (payroll_batch_id, batch_run_version);
CREATE INDEX idx_salary_tds_entry_employee ON salary_tds_entries (employee_id, financial_year);

-- Immutable CREATE/REPLACE/APPROVE/REOPEN trail - same convention as payroll_tax_override_audit (V245).
CREATE TABLE salary_tds_entry_audit (
    id                 BIGSERIAL    PRIMARY KEY,
    entry_id           BIGINT       NOT NULL REFERENCES salary_tds_entries (id),
    action_type        VARCHAR(20)  NOT NULL CHECK (action_type IN ('PREPARE', 'RE_PREPARE', 'APPROVE', 'REOPEN')),
    actor_employee_id  BIGINT       NOT NULL REFERENCES employees (id),
    actor_at           TIMESTAMPTZ  NOT NULL,
    old_final_tds      NUMERIC(12,2),
    new_final_tds      NUMERIC(12,2),
    reason             VARCHAR(500),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_salary_tds_entry_audit_entry ON salary_tds_entry_audit (entry_id, created_at);
