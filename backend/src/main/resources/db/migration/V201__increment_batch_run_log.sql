CREATE TABLE increment_batch_runs (
    id BIGSERIAL PRIMARY KEY,
    order_number VARCHAR(100) NOT NULL,
    order_date DATE NOT NULL,
    selected_count INTEGER NOT NULL,
    processed_count INTEGER,
    skipped_count INTEGER,
    status VARCHAR(20) NOT NULL,
    error_detail TEXT,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ
);
CREATE INDEX idx_increment_batch_runs_started_at ON increment_batch_runs(started_at DESC);
