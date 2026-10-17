-- V166: LTC Home Town resolution
--
-- Adds a dedicated authoritative LTC Home Town field to PIMS Core (employees table).
-- This field is maintained by HR/PIMS workflows — NOT by the LTC module.
-- The LTC eligibility engine consumes it (priority 1) and falls back to the
-- employee's permanent address (priority 2) when absent.
--
-- Also adds audit columns to ltc_eligibility_evaluations to preserve, per evaluation,
-- which home town value and from which source were used at sanction time.

ALTER TABLE employees
    ADD COLUMN ltc_home_town VARCHAR(255);

COMMENT ON COLUMN employees.ltc_home_town IS
    'Authoritative LTC Home Town declared in PIMS Core. Maintained by HR workflows. '
    'When present takes precedence over permanent address for LTC eligibility. '
    'LTC engine reads this field but must never write to it.';

ALTER TABLE ltc_eligibility_evaluations
    ADD COLUMN resolved_home_town VARCHAR(255),
    ADD COLUMN home_town_source   VARCHAR(30);

COMMENT ON COLUMN ltc_eligibility_evaluations.resolved_home_town IS
    'Home town value actually used during this evaluation. Preserved for historical accuracy.';
COMMENT ON COLUMN ltc_eligibility_evaluations.home_town_source IS
    'LTC_HOME_TOWN = used dedicated field; PERMANENT_ADDRESS_FALLBACK = used permanent address.';
