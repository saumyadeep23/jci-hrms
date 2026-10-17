-- The legacy ESB prototype retained sb_number as a mandatory column.  The
-- current immutable master uses service_book_number (with numeric_sequence),
-- so a first PDF download cannot create its master while the obsolete column
-- remains NOT NULL.
--
-- Guarded: on a clean-install database, V179's "CREATE TABLE IF NOT EXISTS esb_master" created
-- the table fresh with only the modern column set (service_book_number/numeric_sequence/
-- created_at/updated_at/updated_by, already nullable) - none of sb_number, sb_sequence_num,
-- created_at_ist or updated_at_ist ever exist there. This migration only applies to a database
-- that still carries the legacy ESB prototype's pre-Flyway esb_master definition, where V179's
-- CREATE TABLE IF NOT EXISTS was a no-op and these legacy columns remain. Without this guard,
-- Flyway fails outright on a clean-install database (column "sb_number" does not exist),
-- breaking every @SpringBootTest run against a fresh Testcontainers database.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'public' AND table_name = 'esb_master' AND column_name = 'sb_number') THEN
        ALTER TABLE esb_master
    ALTER COLUMN sb_number DROP NOT NULL;
    END IF;
END $$;
