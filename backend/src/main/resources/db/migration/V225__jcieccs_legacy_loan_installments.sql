-- The historical JCIECCS register contains a few whole-rupee EMIs that pre-date the ₹10 rule.
-- Keep that evidence intact, while leaving the rule enforced for every ordinary/new loan.
ALTER TABLE jcieccs_loan
    ADD COLUMN IF NOT EXISTS legacy_imported BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE jcieccs_loan
    DROP CONSTRAINT IF EXISTS chk_jcieccs_loan_inst;

ALTER TABLE jcieccs_loan
    ADD CONSTRAINT chk_jcieccs_loan_inst
    CHECK (monthly_principal_inst > 0
       AND (legacy_imported OR (monthly_principal_inst % 10) = 0));
