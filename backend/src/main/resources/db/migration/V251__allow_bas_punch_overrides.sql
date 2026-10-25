-- V249 introduced only missing-punch corrections. Review now also permits an explicitly
-- reasoned override of a BAS-supplied IN or OUT value; retain the database allow-list.
ALTER TABLE bas_row_corrections
    DROP CONSTRAINT IF EXISTS ck_bas_row_correction_type;

ALTER TABLE bas_row_corrections
    ADD CONSTRAINT ck_bas_row_correction_type CHECK (
        correction_type IN ('ADD_MISSING_IN', 'ADD_MISSING_OUT', 'OVERRIDE_IN', 'OVERRIDE_OUT')
    );
