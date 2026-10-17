-- BAS Log Import, part 2: background-job progress tracking for large uploads, and a closed,
-- auditable set of pending-date resolution actions (Manual Punch / Official Duty / CL / EL /
-- Commuted Leave / RH / Confirmed Absence). The import itself keeps writing bas_import_rows/
-- bas_import_batches exactly as V220 defined them; this only adds columns a poller and a
-- resolution workflow need.

-- V120's mobile_punches.source CHECK predates BAS entirely and never allowed 'BAS_IMPORT'/'BAS_MANUAL' -
-- every BasLogImportService insert using those values would fail at the database. Widen it.
ALTER TABLE mobile_punches DROP CONSTRAINT ck_mobile_punches_source;
ALTER TABLE mobile_punches ADD CONSTRAINT ck_mobile_punches_source CHECK (source IN ('ONLINE','OFFLINE_SYNC','BAS_IMPORT','BAS_MANUAL'));

ALTER TABLE bas_import_batches
    ADD COLUMN phase VARCHAR(30) NOT NULL DEFAULT 'QUEUED',
    ADD COLUMN total_rows INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN processed_rows INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN error_message VARCHAR(1000);

-- rows_read already carries the historical "rows read" count; total_rows is the denominator a
-- progress bar divides against (known as soon as the workbook is parsed, before any row is processed).
UPDATE bas_import_batches SET total_rows = rows_read;

ALTER TABLE bas_import_rows
    ADD CONSTRAINT ck_bas_import_row_resolution_type CHECK (resolution_type IS NULL OR resolution_type IN
        ('MANUAL_PUNCH','OFFICIAL_DUTY','CL','EL','COMMUTED','RH','CONFIRMED_ABSENT'));

-- Pending-queue filtering by batch/date-range/resolution-type/status, across ALL statuses (the
-- existing ix_bas_import_rows_pending partial index only covers PENDING_CLASSIFICATION).
CREATE INDEX ix_bas_import_rows_status_date_all ON bas_import_rows(status, attendance_date, batch_id);
