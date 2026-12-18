CREATE TABLE leave_forwarding_email_queue (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES leave_applications(id),
    recipient VARCHAR(320),
    subject TEXT NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'NO_ADDRESS')),
    attempts INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at TIMESTAMPTZ
);
CREATE INDEX idx_leave_forwarding_email_pending ON leave_forwarding_email_queue(next_attempt_at)
    WHERE status = 'PENDING';
