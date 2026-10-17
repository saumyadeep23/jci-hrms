ALTER TABLE leave_baseline_initialization
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'APPROVED',
    ADD COLUMN IF NOT EXISTS entered_by_username VARCHAR(255),
    ADD COLUMN IF NOT EXISTS entered_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS approved_by_username VARCHAR(255),
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMPTZ;

UPDATE leave_baseline_initialization
SET entered_at = COALESCE(entered_at, created_at),
    approved_at = COALESCE(approved_at, created_at),
    status = COALESCE(status, 'APPROVED');
