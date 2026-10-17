-- Historical CPF loan recoveries imported before the Payroll Computation Engine existed.
-- Keep these separate from cpf_loan_batch_recovery, whose mandatory payroll_batch_id means it is
-- exclusively for recoveries processed by an actual HRMS payroll batch.
CREATE TABLE IF NOT EXISTS cpf_legacy_loan_recoveries (
    id                      BIGSERIAL PRIMARY KEY,
    loan_id                 BIGINT        NOT NULL REFERENCES cpf_loan_applications (id),
    recovery_period         DATE          NOT NULL,
    recovery_phase          VARCHAR(20)   NOT NULL,
    amount_recovered        NUMERIC(12,2) NOT NULL CHECK (amount_recovered > 0),
    installments_recovered  INTEGER       NOT NULL DEFAULT 1 CHECK (installments_recovered > 0),
    is_cash_deposit         BOOLEAN       NOT NULL DEFAULT FALSE,
    source_reference        VARCHAR(100)  NOT NULL,
    ledger_entry_id         BIGINT        REFERENCES cpf_trust_member_ledger_entries (id),
    imported_at             TIMESTAMPTZ   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    remarks                 TEXT,

    CONSTRAINT ck_cpf_legacy_loan_recovery_phase
        CHECK (recovery_phase IN ('PRINCIPAL', 'INTEREST')),
    CONSTRAINT ck_cpf_legacy_loan_recovery_period
        CHECK (EXTRACT(DAY FROM recovery_period) = 1),
    CONSTRAINT uq_cpf_legacy_loan_recovery
        UNIQUE (loan_id, recovery_period, recovery_phase)
);

CREATE INDEX IF NOT EXISTS idx_cpf_legacy_loan_recoveries_loan_period
    ON cpf_legacy_loan_recoveries (loan_id, recovery_period);

COMMENT ON TABLE cpf_legacy_loan_recoveries IS
    'Historical CPF recoveries imported from a legacy system. Unlike cpf_loan_batch_recovery, these rows are not tied to an HRMS payroll batch.';
