-- Payroll Workspace TDS tab: payroll_tax_overrides (V69/B117) has a real UNIQUE(employee_id,
-- payroll_year, payroll_month) constraint - it only ever holds the CURRENT override per employee/
-- month (TdsService.override() deletes-then-inserts on a second override for the same month), so it
-- can never be a change log. This table is the separate, genuinely immutable audit trail: one row
-- per CREATE/REPLACE/CANCEL action, written alongside (never instead of) the live override write, and
-- never updated or deleted by application code once inserted.

CREATE TABLE payroll_tax_override_audit (
    id             BIGSERIAL     PRIMARY KEY,
    employee_id    BIGINT        NOT NULL REFERENCES employees (id),
    financial_year VARCHAR(10)   NOT NULL,
    payroll_month  INT           NOT NULL,
    payroll_year   INT           NOT NULL,
    action_type    VARCHAR(20)   NOT NULL CHECK (action_type IN ('CREATE', 'REPLACE', 'CANCEL')),
    old_amount     NUMERIC(12,2),
    new_amount     NUMERIC(12,2),
    reason         VARCHAR(500)  NOT NULL,
    actor          VARCHAR(100)  NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_payroll_tax_override_audit_employee ON payroll_tax_override_audit (employee_id, financial_year);
