-- Organisation-wide ESB allocation number for prototype master records.
ALTER TABLE esb_master ADD COLUMN IF NOT EXISTS numeric_sequence BIGINT NOT NULL DEFAULT 0;
