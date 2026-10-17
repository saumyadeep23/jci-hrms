-- EL retained above the 300-day main accumulation cap is held separately.
ALTER TABLE leave_entitlement_balance
    ADD COLUMN IF NOT EXISTS separate_account_opening NUMERIC(5,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS separate_account_current NUMERIC(5,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS separate_account_available NUMERIC(5,2) NOT NULL DEFAULT 0;
