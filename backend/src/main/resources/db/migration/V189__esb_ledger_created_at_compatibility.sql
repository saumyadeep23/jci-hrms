-- Legacy ESB ledger prototype used a differently named audit timestamp.
ALTER TABLE esb_event_ledger
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();
