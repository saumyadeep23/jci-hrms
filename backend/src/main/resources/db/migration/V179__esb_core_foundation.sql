-- ESB-1: service-book identity and immutable common event envelope.
CREATE TABLE IF NOT EXISTS esb_number_sequence (
    id BIGINT PRIMARY KEY,
    last_allocated_number BIGINT NOT NULL DEFAULT 0 CHECK (last_allocated_number >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- A pre-Flyway ESB prototype may already have created this table with a
-- different counter column. Upgrade that shape before using the ESB-1 name.
ALTER TABLE esb_number_sequence
    ADD COLUMN IF NOT EXISTS last_allocated_number BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND table_name = 'esb_number_sequence'
          AND column_name = 'updated_at_ist'
    ) THEN
        ALTER TABLE esb_number_sequence ALTER COLUMN updated_at_ist SET DEFAULT now();
    END IF;
END;
$$;
INSERT INTO esb_number_sequence (id, last_allocated_number) VALUES (1, 0)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS esb_master (
    id BIGSERIAL PRIMARY KEY,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    service_book_number VARCHAR(40) NOT NULL UNIQUE,
    numeric_sequence BIGINT NOT NULL UNIQUE CHECK (numeric_sequence > 0),
    joining_year INTEGER NOT NULL CHECK (joining_year BETWEEN 1900 AND 9999),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by VARCHAR(150) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by VARCHAR(150),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Preserve compatibility with the pre-ESB prototype master table.
ALTER TABLE esb_master ADD COLUMN IF NOT EXISTS active BOOLEAN NOT NULL DEFAULT TRUE;
CREATE UNIQUE INDEX IF NOT EXISTS uq_esb_master_active_employee ON esb_master(employee_id) WHERE active;

CREATE TABLE IF NOT EXISTS esb_event_ledger (
    id BIGSERIAL PRIMARY KEY,
    esb_master_id BIGINT NOT NULL REFERENCES esb_master(id),
    part_number VARCHAR(4) NOT NULL CHECK (part_number IN ('I','II','III','IV','V','VI')),
    event_type VARCHAR(80) NOT NULL,
    effective_date DATE NOT NULL,
    event_rank INTEGER NOT NULL CHECK (event_rank BETWEEN 1 AND 8),
    order_date DATE,
    order_reference VARCHAR(150),
    event_description TEXT,
    event_snapshot JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_module VARCHAR(80),
    source_transaction_id VARCHAR(150),
    ingestion_type VARCHAR(20) NOT NULL CHECK (ingestion_type IN ('SYSTEM_AUTO','LEGACY_MANUAL')),
    evidentiary_status VARCHAR(40),
    workflow_status VARCHAR(40) NOT NULL DEFAULT 'APPROVED',
    evidence_completeness VARCHAR(40),
    event_status VARCHAR(40) NOT NULL DEFAULT 'ACTIVE',
    created_by VARCHAR(150) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    submitted_by VARCHAR(150),
    submitted_at TIMESTAMPTZ,
    approved_by VARCHAR(150),
    approved_at TIMESTAMPTZ,
    supersedes_event_id BIGINT REFERENCES esb_event_ledger(id),
    reversal_of_event_id BIGINT REFERENCES esb_event_ledger(id)
);
CREATE INDEX IF NOT EXISTS idx_esb_ledger_chronology ON esb_event_ledger
    (esb_master_id, part_number, effective_date DESC, event_rank ASC, order_date DESC, order_reference DESC, id DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_esb_ledger_source ON esb_event_ledger(esb_master_id, source_module, source_transaction_id)
    WHERE source_module IS NOT NULL AND source_transaction_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS esb_event_evidence (
    id BIGSERIAL PRIMARY KEY,
    esb_event_ledger_id BIGINT NOT NULL REFERENCES esb_event_ledger(id),
    document_id BIGINT NOT NULL REFERENCES employee_documents(id),
    evidence_type VARCHAR(60) NOT NULL,
    created_by VARCHAR(150) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(esb_event_ledger_id, document_id)
);

-- A row lock serializes allocation across all application nodes.  The max also
-- honours pre-existing integer service-book numbers from the legacy employee table.
-- The pre-ESB prototype exposed the same name with a different return type;
-- PostgreSQL requires the old signature to be removed before this replacement.
DROP FUNCTION IF EXISTS generate_next_esb_number(INTEGER);
CREATE FUNCTION generate_next_esb_number(p_joining_year INTEGER)
RETURNS VARCHAR
LANGUAGE plpgsql
AS $$
DECLARE
    next_number BIGINT;
BEGIN
    IF p_joining_year IS NULL OR p_joining_year NOT BETWEEN 1900 AND 9999 THEN
        RAISE EXCEPTION 'joining year must be a four digit year';
    END IF;
    PERFORM 1 FROM esb_number_sequence WHERE id = 1 FOR UPDATE;
    SELECT GREATEST(
        (SELECT last_allocated_number FROM esb_number_sequence WHERE id = 1),
        COALESCE((SELECT MAX(numeric_sequence) FROM esb_master), 0),
        COALESCE((SELECT MAX(service_book_number) FROM employees), 0)
    ) + 1 INTO next_number;
    UPDATE esb_number_sequence SET last_allocated_number = next_number, updated_at = now() WHERE id = 1;
    RETURN next_number::VARCHAR || '/' || p_joining_year::VARCHAR;
END;
$$;
