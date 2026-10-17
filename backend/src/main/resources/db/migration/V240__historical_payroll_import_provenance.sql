-- Keeps historical payroll imports traceable to their source transaction IDs. Historical
-- imports do not claim attendance information when the legacy source did not export it.
CREATE TABLE IF NOT EXISTS payroll_historical_imports (
    id BIGSERIAL PRIMARY KEY,
    source_name VARCHAR(255) NOT NULL,
    source_sha256 VARCHAR(64) NOT NULL,
    imported_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    imported_records INT NOT NULL DEFAULT 0,
    remarks TEXT
);

ALTER TABLE payroll_batches
    ADD COLUMN IF NOT EXISTS historical_import_id BIGINT
        REFERENCES payroll_historical_imports(id);

ALTER TABLE payroll_monthly_records
    ADD COLUMN IF NOT EXISTS historical_import_id BIGINT
        REFERENCES payroll_historical_imports(id),
    ADD COLUMN IF NOT EXISTS legacy_tran_id BIGINT,
    ADD COLUMN IF NOT EXISTS attendance_data_available BOOLEAN NOT NULL DEFAULT TRUE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_payroll_historical_record_source
    ON payroll_monthly_records (historical_import_id, legacy_tran_id)
    WHERE historical_import_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS payroll_import_stage_records (
    import_id BIGINT NOT NULL REFERENCES payroll_historical_imports(id) ON DELETE CASCADE,
    legacy_tran_id BIGINT NOT NULL,
    employee_code VARCHAR(20) NOT NULL,
    sal_month INT NOT NULL CHECK (sal_month BETWEEN 1 AND 12),
    sal_year INT NOT NULL,
    loc_code VARCHAR(20),
    desgn_code VARCHAR(100),
    city_class VARCHAR(5),
    PRIMARY KEY (import_id, legacy_tran_id)
);

CREATE TABLE IF NOT EXISTS payroll_import_stage_salary_heads (
    import_id BIGINT NOT NULL REFERENCES payroll_historical_imports(id) ON DELETE CASCADE,
    legacy_tran_id BIGINT NOT NULL,
    head_count INT NOT NULL REFERENCES payroll_salary_heads(head_count),
    amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
    PRIMARY KEY (import_id, legacy_tran_id, head_count),
    FOREIGN KEY (import_id, legacy_tran_id)
        REFERENCES payroll_import_stage_records(import_id, legacy_tran_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS payroll_import_stage_statutory_heads (
    import_id BIGINT NOT NULL REFERENCES payroll_historical_imports(id) ON DELETE CASCADE,
    legacy_tran_id BIGINT NOT NULL,
    stat_head_count INT NOT NULL REFERENCES payroll_statutory_heads(stat_head_count),
    amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
    PRIMARY KEY (import_id, legacy_tran_id, stat_head_count),
    FOREIGN KEY (import_id, legacy_tran_id)
        REFERENCES payroll_import_stage_records(import_id, legacy_tran_id) ON DELETE CASCADE
);
