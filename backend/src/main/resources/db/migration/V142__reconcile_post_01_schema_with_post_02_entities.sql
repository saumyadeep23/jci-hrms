-- Reconcile manually-created POST-01 tables with the POST-02 JPA mappings.
-- This is deliberately additive: legacy columns and their history remain intact.

-- post_audit_event ---------------------------------------------------------
ALTER TABLE post_audit_event ADD COLUMN IF NOT EXISTS actor        VARCHAR(100);
ALTER TABLE post_audit_event ADD COLUMN IF NOT EXISTS request_ref  VARCHAR(50);
ALTER TABLE post_audit_event ADD COLUMN IF NOT EXISTS before_state TEXT;
ALTER TABLE post_audit_event ADD COLUMN IF NOT EXISTS after_state  TEXT;
ALTER TABLE post_audit_event ADD COLUMN IF NOT EXISTS remarks      TEXT;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_audit_event'
                 AND column_name = 'actor_db_user') THEN
        EXECUTE 'UPDATE post_audit_event
                 SET actor = COALESCE(actor, actor_db_user)
                 WHERE actor IS NULL AND actor_db_user IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_audit_event'
                 AND column_name = 'source_reference') THEN
        EXECUTE 'UPDATE post_audit_event
                 SET request_ref = COALESCE(request_ref, left(source_reference::text, 50)),
                     remarks = COALESCE(remarks, source_reference::text)
                 WHERE source_reference IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_audit_event'
                 AND column_name = 'before_data') THEN
        EXECUTE 'UPDATE post_audit_event
                 SET before_state = COALESCE(before_state, before_data::text)
                 WHERE before_state IS NULL AND before_data IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_audit_event'
                 AND column_name = 'after_data') THEN
        EXECUTE 'UPDATE post_audit_event
                 SET after_state = COALESCE(after_state, after_data::text)
                 WHERE after_state IS NULL AND after_data IS NOT NULL';
    END IF;
END
$$;

-- post_master_version ------------------------------------------------------
ALTER TABLE post_master_version ADD COLUMN IF NOT EXISTS version_number INT;
ALTER TABLE post_master_version ADD COLUMN IF NOT EXISTS effective_from DATE;
ALTER TABLE post_master_version ADD COLUMN IF NOT EXISTS snapshot_json  TEXT;
ALTER TABLE post_master_version ADD COLUMN IF NOT EXISTS changed_by     VARCHAR(100);
ALTER TABLE post_master_version ADD COLUMN IF NOT EXISTS changed_at     TIMESTAMPTZ;
ALTER TABLE post_master_version ADD COLUMN IF NOT EXISTS request_ref    VARCHAR(50);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_master_version'
                 AND column_name = 'version_no') THEN
        EXECUTE 'UPDATE post_master_version
                 SET version_number = COALESCE(version_number, version_no::int)
                 WHERE version_number IS NULL AND version_no IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_master_version'
                 AND column_name = 'valid_from') THEN
        EXECUTE 'UPDATE post_master_version
                 SET effective_from = COALESCE(effective_from, valid_from)
                 WHERE effective_from IS NULL AND valid_from IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_master_version'
                 AND column_name = 'created_at') THEN
        EXECUTE 'UPDATE post_master_version
                 SET effective_from = COALESCE(effective_from, created_at::date)
                 WHERE effective_from IS NULL AND created_at IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_master_version'
                 AND column_name = 'created_at') THEN
        EXECUTE 'UPDATE post_master_version
                 SET changed_at = COALESCE(changed_at, created_at)
                 WHERE changed_at IS NULL AND created_at IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_master_version'
                 AND column_name = 'source_reference') THEN
        EXECUTE 'UPDATE post_master_version
                 SET request_ref = COALESCE(request_ref, left(source_reference::text, 50))
                 WHERE request_ref IS NULL AND source_reference IS NOT NULL';
    END IF;
END
$$;

-- A JSON representation of each retained row is a lossless, safe snapshot for
-- legacy rows; do not replace an existing POST-02 snapshot.
UPDATE post_master_version pmv
SET snapshot_json = to_jsonb(pmv)::text
WHERE snapshot_json IS NULL;

UPDATE post_master_version
SET version_number = 1
WHERE version_number IS NULL;

UPDATE post_master_version
SET effective_from = CURRENT_DATE
WHERE effective_from IS NULL;

UPDATE post_master_version
SET changed_at = now()
WHERE changed_at IS NULL;

UPDATE post_master_version
SET changed_by = 'POST-01-MIGRATION'
WHERE changed_by IS NULL;

ALTER TABLE post_master_version ALTER COLUMN version_number SET NOT NULL;
ALTER TABLE post_master_version ALTER COLUMN effective_from SET NOT NULL;
ALTER TABLE post_master_version ALTER COLUMN snapshot_json SET NOT NULL;
ALTER TABLE post_master_version ALTER COLUMN changed_at SET NOT NULL;

-- post_code_history --------------------------------------------------------
ALTER TABLE post_code_history ADD COLUMN IF NOT EXISTS effective_from DATE;
ALTER TABLE post_code_history ADD COLUMN IF NOT EXISTS effective_to   DATE;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_code_history'
                 AND column_name = 'valid_from') THEN
        EXECUTE 'UPDATE post_code_history
                 SET effective_from = COALESCE(effective_from, valid_from)
                 WHERE effective_from IS NULL AND valid_from IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_code_history'
                 AND column_name = 'valid_to') THEN
        EXECUTE 'UPDATE post_code_history
                 SET effective_to = COALESCE(effective_to, valid_to)
                 WHERE effective_to IS NULL AND valid_to IS NOT NULL';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'post_code_history'
                 AND column_name = 'created_at') THEN
        EXECUTE 'UPDATE post_code_history
                 SET effective_from = created_at::date
                 WHERE effective_from IS NULL AND created_at IS NOT NULL';
    END IF;
END
$$;

UPDATE post_code_history
SET effective_from = CURRENT_DATE
WHERE effective_from IS NULL;

ALTER TABLE post_code_history ALTER COLUMN effective_from SET NOT NULL;

-- Never move the permanent sequence backwards.  Advancing it to the larger of
-- its current value and the greatest valid persisted post number guarantees that
-- the next allocation is greater than every existing numeric post number.
DO $$
DECLARE
    highest_post_number BIGINT;
    current_sequence_value BIGINT;
BEGIN
    SELECT COALESCE(MAX(post_number::BIGINT), 1000000000)
      INTO highest_post_number
      FROM post_master
     WHERE post_number ~ '^[0-9]+$'
       AND length(post_number) <= 10;

    SELECT last_value INTO current_sequence_value FROM post_number_seq;

    PERFORM setval('post_number_seq', GREATEST(highest_post_number, current_sequence_value), true);
END
$$;
