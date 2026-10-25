-- Retain BAS batch and ledger evidence while allowing an administrator to remove an obsolete
-- batch from the operational Batch History list. This is deliberately not a delete.
ALTER TABLE bas_import_batches
    ADD COLUMN IF NOT EXISTS history_hidden BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS ix_bas_import_batches_history_visible
    ON bas_import_batches(imported_at DESC, id DESC)
    WHERE history_hidden = FALSE;
