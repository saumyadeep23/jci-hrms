-- Physical biometric attendance-system (BAS) intake is retained independently of mobile_punches.
-- A blank device row is evidence of an unclassified employee-date, not an absence and not a fake punch.
CREATE TABLE bas_import_batches (
    id BIGSERIAL PRIMARY KEY,
    original_filename VARCHAR(255) NOT NULL,
    imported_by_employee_id BIGINT REFERENCES employees(id),
    imported_by_name VARCHAR(150),
    imported_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    rows_read INTEGER NOT NULL DEFAULT 0,
    punches_imported INTEGER NOT NULL DEFAULT 0,
    pending_dates INTEGER NOT NULL DEFAULT 0,
    skipped_rows INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'COMPLETED',
    CHECK (status IN ('RUNNING','COMPLETED','FAILED'))
);

CREATE TABLE bas_import_rows (
    id BIGSERIAL PRIMARY KEY,
    batch_id BIGINT NOT NULL REFERENCES bas_import_batches(id) ON DELETE CASCADE,
    source_row_number INTEGER NOT NULL,
    paycode VARCHAR(50),
    employee_id BIGINT REFERENCES employees(id),
    attendance_date DATE,
    in_time TIMESTAMPTZ,
    out_time TIMESTAMPTZ,
    status VARCHAR(30) NOT NULL,
    resolution_type VARCHAR(30),
    resolution_reference_id BIGINT,
    resolution_remarks VARCHAR(500),
    resolved_by_employee_id BIGINT REFERENCES employees(id),
    resolved_at TIMESTAMPTZ,
    detail VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_bas_import_row_status CHECK (status IN ('IMPORTED','PENDING_CLASSIFICATION','SKIPPED','RESOLVED')),
    CONSTRAINT ck_bas_pending_has_employee_date CHECK (status <> 'PENDING_CLASSIFICATION' OR (employee_id IS NOT NULL AND attendance_date IS NOT NULL))
);
CREATE INDEX ix_bas_import_rows_batch ON bas_import_rows(batch_id, source_row_number);
CREATE INDEX ix_bas_import_rows_pending ON bas_import_rows(status, attendance_date) WHERE status = 'PENDING_CLASSIFICATION';
CREATE UNIQUE INDEX uq_bas_pending_employee_date ON bas_import_rows(employee_id, attendance_date) WHERE status = 'PENDING_CLASSIFICATION';
