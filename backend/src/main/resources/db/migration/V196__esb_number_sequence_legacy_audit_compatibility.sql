-- Some early ESB prototype databases have a mandatory updated_at_ist column.
-- The ESB-1 allocator writes updated_at, so retain both audit columns and make
-- the prototype column self-populating for first-time Service Book allocation.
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
        EXECUTE 'ALTER TABLE esb_number_sequence ALTER COLUMN updated_at_ist SET DEFAULT now()';
        EXECUTE 'UPDATE esb_number_sequence SET updated_at_ist = now() WHERE updated_at_ist IS NULL';
    END IF;
END;
$$;

INSERT INTO esb_number_sequence (id, last_allocated_number)
VALUES (1, 0)
ON CONFLICT (id) DO NOTHING;
