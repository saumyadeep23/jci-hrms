-- V200 made the obsolete legacy book-number optional.  This separate migration
-- completes compatibility with the live prototype table without altering an
-- already-applied Flyway migration.
--
-- Guarded like V200: on a clean-install database, V179's "CREATE TABLE IF NOT EXISTS esb_master"
-- created the table fresh with only the modern column set - sb_sequence_num/created_at_ist/
-- updated_at_ist never exist there (updated_by does, and is already nullable). Without this guard,
-- Flyway fails outright on a clean-install database ("column sb_sequence_num does not exist"),
-- breaking every @SpringBootTest run against a fresh Testcontainers database.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'public' AND table_name = 'esb_master' AND column_name = 'sb_sequence_num') THEN
        ALTER TABLE esb_master
            ALTER COLUMN sb_sequence_num DROP NOT NULL,
            ALTER COLUMN created_at_ist SET DEFAULT now(),
            ALTER COLUMN updated_at_ist SET DEFAULT now(),
            ALTER COLUMN updated_by DROP NOT NULL;
    END IF;
END $$;
