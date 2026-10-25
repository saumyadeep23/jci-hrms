-- TDS Workspace: durable, atomically-claimed record of a payroll batch calculation attempt,
-- independent of whether it ultimately succeeds. This is what makes "run initiated" a real, durable
-- event distinct from "run completed":
--   1. claim() inserts this row (INITIATED) and the notification recipients in its OWN fast
--      transaction, committed BEFORE the actual computation starts.
--   2. The "Action required: Salary TDS preparation" email is dispatched only after that commit -
--      it never waits for computation to finish, and a computation failure afterward doesn't make
--      the email untrue (its own copy says "once the batch run completes successfully").
--   3. processBatch() + its completion (run_version bump, batch status, this row -> COMPLETED) are
--      ONE atomic transaction - there is no window where payroll data is written but this row is
--      still live. A failure rolls the whole thing back and a separate REQUIRES_NEW call marks this
--      row FAILED afterward.
--   4. prepare()/approve()/reopen()/finalizeBatch() all reject with 409 while a row for their batch
--      is INITIATED/RUNNING, regardless of what payroll_batches.status currently says (status alone
--      is blind to a rerun in flight).
--
-- uq_calc_attempt_live: at most one live (INITIATED/RUNNING) attempt per batch - this is the atomic
-- claim that stops a genuinely concurrent duplicate request from becoming a second real attempt.
-- idempotency_key: an optional, client-supplied key; a retried request carrying the same key against
-- an already-terminal attempt returns that attempt's recorded outcome instead of creating a new one
-- (a DELAYED retry, arriving after the first attempt already finished, isn't caught by the live-claim
-- index above - this is what catches that case). A genuinely new, confirmed rerun always uses a fresh
-- key (or none), so it is never mistaken for a replay.

CREATE TABLE payroll_batch_calculation_attempts (
    id                      BIGSERIAL     PRIMARY KEY,
    payroll_batch_id        BIGINT        NOT NULL REFERENCES payroll_batches (id),
    target_run_version      INT           NOT NULL,
    status                  VARCHAR(20)   NOT NULL DEFAULT 'INITIATED' CHECK (status IN ('INITIATED', 'RUNNING', 'COMPLETED', 'FAILED')),
    initiated_by_employee_id BIGINT       REFERENCES employees (id),
    initiated_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    completed_at            TIMESTAMPTZ,
    failure_reason          TEXT,
    idempotency_key         VARCHAR(100),
    notification_status     VARCHAR(20)   NOT NULL DEFAULT 'QUEUED'
        CHECK (notification_status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'PARTIALLY_COMPLETED', 'NOT_APPLICABLE')),
    notification_dispatched_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uq_calc_attempt_live ON payroll_batch_calculation_attempts (payroll_batch_id)
    WHERE status IN ('INITIATED', 'RUNNING');
CREATE UNIQUE INDEX uq_calc_attempt_idempotency_key ON payroll_batch_calculation_attempts (payroll_batch_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX idx_calc_attempt_batch ON payroll_batch_calculation_attempts (payroll_batch_id, initiated_at);

-- Per-recipient delivery state. Atomically claimed (status PENDING -> CLAIMED, in its own short
-- transaction) before an SMTP call is attempted, so a scheduled sweep tick and a manual retry can
-- never double-send. attempt_count/next_retry_at implement capped exponential backoff.
CREATE TABLE payroll_batch_calculation_attempt_recipients (
    id                      BIGSERIAL     PRIMARY KEY,
    attempt_id              BIGINT        NOT NULL REFERENCES payroll_batch_calculation_attempts (id),
    recipient_user_id       BIGINT        NOT NULL REFERENCES application_users (id),
    recipient_email_normalized VARCHAR(255) NOT NULL,
    status                  VARCHAR(20)   NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'CLAIMED', 'SENT', 'FAILED')),
    attempt_count           INT           NOT NULL DEFAULT 0,
    next_retry_at           TIMESTAMPTZ,
    last_error              TEXT,
    sent_at                 TIMESTAMPTZ,
    CONSTRAINT uq_calc_attempt_recipient UNIQUE (attempt_id, recipient_user_id)
);
CREATE INDEX idx_calc_attempt_recipient_pending ON payroll_batch_calculation_attempt_recipients (status, next_retry_at);
