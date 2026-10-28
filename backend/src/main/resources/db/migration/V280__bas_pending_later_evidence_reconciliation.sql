-- A blank BAS employee-date remains unresolved until HR action, unless a later approved BAS
-- batch supplies a complete active IN/OUT pair for the same employee-date.  This resolution is
-- distinct from a manually entered punch and retains the later batch as its audit reference.
ALTER TABLE bas_import_rows
    DROP CONSTRAINT IF EXISTS ck_bas_import_row_resolution_type;

ALTER TABLE bas_import_rows
    ADD CONSTRAINT ck_bas_import_row_resolution_type CHECK (resolution_type IS NULL OR resolution_type IN
        ('MANUAL_PUNCH','OFFICIAL_DUTY','CL','EL','COMMUTED','RH','CONFIRMED_ABSENT','LATER_BAS_EVIDENCE'));
