-- Payroll Workspace Reports & Distribution tab: bulk salary-slip email dispatch. Neither a bulk-job
-- concept nor attachment-email support existed anywhere in this codebase before this change (see
-- EmailService.sendWithAttachment, new in the same change) - these two tables are the job/recipient
-- tracking this tab's progress/retry/error-export UI needs.

CREATE TABLE IF NOT EXISTS payroll_salary_slip_dispatch_jobs (
    id                BIGSERIAL     PRIMARY KEY,
    batch_id          BIGINT        NOT NULL REFERENCES payroll_batches (id),
    job_type          VARCHAR(30)   NOT NULL DEFAULT 'SALARY_SLIP_BULK',
    status            VARCHAR(20)   NOT NULL CHECK (status IN ('QUEUED', 'IN_PROGRESS', 'COMPLETED', 'FAILED')),
    total_recipients  INT           NOT NULL,
    sent_count        INT           NOT NULL DEFAULT 0,
    failed_count      INT           NOT NULL DEFAULT 0,
    created_by        BIGINT        REFERENCES employees (id),
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at      TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_payroll_slip_dispatch_jobs_batch ON payroll_salary_slip_dispatch_jobs (batch_id);

CREATE TABLE IF NOT EXISTS payroll_salary_slip_dispatch_recipients (
    id             BIGSERIAL     PRIMARY KEY,
    job_id         BIGINT        NOT NULL REFERENCES payroll_salary_slip_dispatch_jobs (id) ON DELETE CASCADE,
    employee_id    BIGINT        NOT NULL REFERENCES employees (id),
    email_address  VARCHAR(255),
    status         VARCHAR(20)   NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    error_message  TEXT,
    attempt_count  INT           NOT NULL DEFAULT 0,
    sent_at        TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_payroll_slip_dispatch_recipients_job ON payroll_salary_slip_dispatch_recipients (job_id);
CREATE INDEX IF NOT EXISTS idx_payroll_slip_dispatch_recipients_status ON payroll_salary_slip_dispatch_recipients (job_id, status);
