-- TDS Workspace: the durable, override-free snapshot of what PayrollTdsEngine actually computed for
-- each employee on each batch run, captured once, inside PayrollBatchComputationService.processBatch(),
-- at the only place both figures exist (PayrollTdsEngine.TdsResult).
--
-- PayrollTdsEngine.computeMonthlyTds() reads payroll_tax_overrides for (employeeId, salYear, salMonth)
-- and returns it as TdsResult.finalAmount() - THAT is what processBatch() posts to Head 40
-- (payroll_monthly_head_items), not TdsResult.calculatedAmount(). So Head 40, as posted, can already
-- be override-tainted by whatever override existed at calculation time, and the pure engine figure is
-- otherwise never persisted anywhere. This table is that missing durable record:
--   - engine_calculated_amount = TdsResult.calculatedAmount() (override-free).
--   - posted_amount            = TdsResult.finalAmount() (whatever actually went to Head 40).
-- salary_tds_entries.calculated_tds (V268) is sourced from engine_calculated_amount here, never from
-- Head 40 or payroll_tax_overrides directly - this is what keeps the governed workflow's "calculated"
-- figure honest even when a stale legacy override was sitting in Head 40 before this run.

CREATE TABLE payroll_monthly_tds_computations (
    id                      BIGSERIAL     PRIMARY KEY,
    payroll_batch_id        BIGINT        NOT NULL REFERENCES payroll_batches (id),
    batch_run_version       INT           NOT NULL,
    employee_id             BIGINT        NOT NULL REFERENCES employees (id),
    financial_year          VARCHAR(10)   NOT NULL,
    payroll_month           INT           NOT NULL,
    payroll_year            INT           NOT NULL,
    engine_calculated_amount NUMERIC(12,2) NOT NULL,
    posted_amount           NUMERIC(12,2) NOT NULL,
    regime                  VARCHAR(10)   NOT NULL CHECK (regime IN ('NEW', 'OLD')),
    is_default_regime       BOOLEAN       NOT NULL,
    projected_annual_gross  NUMERIC(14,2),
    projected_annual_tax    NUMERIC(14,2),
    created_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_payroll_monthly_tds_computation UNIQUE (payroll_batch_id, employee_id, batch_run_version)
);
CREATE INDEX idx_payroll_monthly_tds_computation_batch ON payroll_monthly_tds_computations (payroll_batch_id, batch_run_version);
