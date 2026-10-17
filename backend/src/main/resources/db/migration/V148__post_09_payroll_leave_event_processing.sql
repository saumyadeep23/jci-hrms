-- POST-09: independent consumer ledger for committed POST-07 movement events.
-- V145's generic processed_at/retry_count fields remain owned by its original outbox workflow.
CREATE TABLE IF NOT EXISTS post_movement_event_consumptions (
    id BIGSERIAL PRIMARY KEY,
    movement_event_id BIGINT NOT NULL REFERENCES post_movement_events(id),
    consumer_code VARCHAR(50) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    last_error TEXT,
    processed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_pme_consumer UNIQUE (movement_event_id, consumer_code),
    CONSTRAINT uq_pme_consumption_key UNIQUE (idempotency_key),
    CONSTRAINT ck_pme_consumption_status CHECK (status IN ('PENDING', 'PROCESSED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_pme_consumption_pending
    ON post_movement_event_consumptions (consumer_code, created_at)
    WHERE status IN ('PENDING', 'FAILED');
