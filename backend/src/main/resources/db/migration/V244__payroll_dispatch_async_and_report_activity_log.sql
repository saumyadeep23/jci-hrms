-- Payroll Workspace enterprise-readiness pass (2026-10-18):
--   1. payroll_salary_slip_dispatch_jobs.status gains PARTIALLY_COMPLETED - the synchronous dispatch
--      service (V243) only ever landed on COMPLETED or FAILED (sent_count==0); moving dispatch onto a
--      real async/retry model needs a status for "some sent, some failed" distinct from both.
--   2. report_activity_log - a persisted record of every report/distribution action (salary-slip
--      downloads, bulk dispatch jobs, salary-register exports, statutory schedule reports), metadata
--      only - no PDF/XLSX bytes are ever stored here. Backs the History & Audit tab's report-activity
--      filter view.

ALTER TABLE payroll_salary_slip_dispatch_jobs DROP CONSTRAINT IF EXISTS payroll_salary_slip_dispatch_jobs_status_check;
ALTER TABLE payroll_salary_slip_dispatch_jobs ADD CONSTRAINT payroll_salary_slip_dispatch_jobs_status_check
    CHECK (status IN ('QUEUED', 'IN_PROGRESS', 'COMPLETED', 'FAILED', 'PARTIALLY_COMPLETED'));

-- attachment_name (spec: "Keep per-recipient status, error reason, retry count, sent timestamp, and
-- attachment name") - the filename the PDF was actually attached as, for a sent recipient.
ALTER TABLE payroll_salary_slip_dispatch_recipients ADD COLUMN IF NOT EXISTS attachment_name VARCHAR(255);

CREATE TABLE IF NOT EXISTS report_activity_log (
    id                 BIGSERIAL     PRIMARY KEY,
    report_type        VARCHAR(50)   NOT NULL,
    financial_year     VARCHAR(10),
    payroll_month      INT,
    payroll_year       INT,
    batch_id           BIGINT        REFERENCES payroll_batches (id),
    regional_office_id BIGINT        REFERENCES ro_master (id),
    actor_employee_id  BIGINT        REFERENCES employees (id),
    generated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    outcome            VARCHAR(10)   NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE')),
    output_reference   VARCHAR(255),
    failure_detail     TEXT
);
CREATE INDEX IF NOT EXISTS idx_report_activity_log_generated_at ON report_activity_log (generated_at);
CREATE INDEX IF NOT EXISTS idx_report_activity_log_batch ON report_activity_log (batch_id);
CREATE INDEX IF NOT EXISTS idx_report_activity_log_actor ON report_activity_log (actor_employee_id);
CREATE INDEX IF NOT EXISTS idx_report_activity_log_type ON report_activity_log (report_type);
