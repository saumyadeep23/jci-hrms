-- A BAS row covered by an already-approved leave/tour/regularisation/finalised decision
-- is a terminal exclusion, not a replacement candidate.  This prevents an append attempt
-- from failing an otherwise valid batch at apply time.
ALTER TABLE bas_staged_rows
    DROP CONSTRAINT IF EXISTS ck_bas_staged_row_validation_status;

ALTER TABLE bas_staged_rows
    ADD CONSTRAINT ck_bas_staged_row_validation_status CHECK (validation_status IN
        ('VALID','DUPLICATE','UNMATCHED','INCOMPLETE','CONFLICT','SKIPPED_NON_WORKING','SKIPPED_PROTECTED'));
