CREATE TABLE IF NOT EXISTS unified_el_reconciliation_event (
    id BIGSERIAL PRIMARY KEY,
    baseline_id UUID NOT NULL UNIQUE REFERENCES leave_baseline_initialization(baseline_id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    leave_type_id BIGINT NOT NULL REFERENCES leave_types(id),
    entitlement_balance_id BIGINT NOT NULL REFERENCES leave_entitlement_balance(id),
    prior_ledger_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    reconciliation_ledger_entry_id BIGINT NOT NULL UNIQUE REFERENCES leave_ledger_entries(id),
    verified_total_opening NUMERIC(5,2) NOT NULL,
    main_el_credit NUMERIC(5,2) NOT NULL,
    separate_el_credit NUMERIC(5,2) NOT NULL,
    applied_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_unified_el_reconciliation_employee
    ON unified_el_reconciliation_event(employee_id, leave_type_id);
