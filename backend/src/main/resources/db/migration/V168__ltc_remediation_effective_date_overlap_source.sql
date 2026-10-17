-- V168: LTC-1 Remediation
--
-- Implements three audit findings:
--   R1: Separate policy/business effective dates from system/version lifecycle dates.
--       Adds superseded_at (system date) so effective_from/effective_to remain purely
--       business-policy applicability dates. Corrects Rule 4 false 2026-10-04 policy date.
--   R2: Real overlap prevention. Drops the weak unique-index that allowed overlapping
--       ranges and adds a PostgreSQL GIST exclusion constraint on daterange.
--   R6: Source traceability. Adds source_classification column distinguishing
--       DOPT_GOI_POLICY / JCI_POLICY_DECISION / JCI_SYSTEM_RESOLUTION.
--
-- NOT applied to operational jcihrms.
-- Filesystem Flyway head after this migration: V168.
-- ============================================================================

-- ---- R1: System version lifecycle column ------------------------------------
-- superseded_at records when a rule record row was retired in the system.
-- It is NOT a government/policy effective date and must never be used as one.
ALTER TABLE ltc_policy_rules ADD COLUMN IF NOT EXISTS superseded_at TIMESTAMP;

-- ---- R6: Source classification column ---------------------------------------
-- Distinguishes the origin of the policy rule.
-- Allowed values: DOPT_GOI_POLICY | JCI_POLICY_DECISION | JCI_SYSTEM_RESOLUTION
ALTER TABLE ltc_policy_rules
    ADD COLUMN IF NOT EXISTS source_classification VARCHAR(30)
    CHECK (source_classification IS NULL OR source_classification IN (
        'DOPT_GOI_POLICY', 'JCI_POLICY_DECISION', 'JCI_SYSTEM_RESOLUTION'
    ));

-- ---- R2 (step 1): Generated daterange column for exclusion constraint -------
-- Uses [effective_from, effective_to+1) semantics (inclusive lower, exclusive upper).
-- Open-ended rules (effective_to IS NULL) use 9999-12-31 as sentinel upper bound.
-- This column is computed by PostgreSQL and is never set by the application.
ALTER TABLE ltc_policy_rules
    ADD COLUMN IF NOT EXISTS eff_range daterange
    GENERATED ALWAYS AS (
        daterange(
            effective_from,
            COALESCE(effective_to + 1, '9999-12-31'::date),
            '[)'
        )
    ) STORED;

-- ---- R1: Correct Rule 4 — remove false 2026-10-04 policy date --------------
-- V167 incorrectly superseded Rule 4 v1 and created v2 with effective_from='2026-10-04',
-- which was the implementation/deployment correction date, NOT a government policy date.
-- Correction: delete v2, restore v1 to ACTIVE with the corrected source_clause.
-- The carry-forward policy itself has not changed.

DELETE FROM ltc_policy_rules
WHERE  rule_code = 'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC'
  AND  version   = 2;

UPDATE ltc_policy_rules
SET    status        = 'ACTIVE',
       effective_to  = NULL,
       superseded_at = NULL,
       source_clause = 'JCI/LTC/POLICY/2024/001 and CCS(LTC) Rules 1988 — Rule 10 (carry-forward of unavailed LTC). '
                    || 'Rule 10 is the authoritative provision for automatic carry-forward of an unavailed ordinary '
                    || 'LTC entitlement into the first year of the next block. JCI/LTC/POLICY/2024/001 confirms '
                    || 'this is automatic at JCI (no HR manual extension action required).',
       updated_at    = now()
WHERE  rule_code = 'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC'
  AND  version   = 1;

-- Record superseded_at for historically superseded rules (R1: system lifecycle, not policy date)
UPDATE ltc_policy_rules
SET    superseded_at = now()
WHERE  status = 'SUPERSEDED'
  AND  superseded_at IS NULL;

-- ---- R2 (step 2): Replace weak unique index with GIST overlap exclusion ----
-- The old index only prevented exact-duplicate (rule_code, effective_from, effective_to)
-- pairs; it allowed overlapping ranges. Replace with a real exclusion constraint.

DROP INDEX IF EXISTS uq_ltc_rule_active_no_overlap;

-- btree_gist extension already created by V165; required for scalar text + range exclusion.
-- This constraint prevents any two ACTIVE rows for the same rule_code whose effective
-- date ranges overlap (using && = "overlaps" operator on daterange).
ALTER TABLE ltc_policy_rules
    ADD CONSTRAINT excl_ltc_rule_active_no_overlap
    EXCLUDE USING gist (rule_code WITH =, eff_range WITH &&)
    WHERE (status = 'ACTIVE');

-- ---- R6: Populate source_classification on all seeded rules ----------------

-- DoPT/GoI policy: CCS(LTC) Rules 1988 origin
UPDATE ltc_policy_rules SET source_classification = 'DOPT_GOI_POLICY'
WHERE  rule_code IN (
    'LTC_SERVICE_QUALIFICATION_REGULAR',
    'LTC_BLOCK_CYCLE_DEFINITION',
    'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY',
    'LTC_HOME_TOWN_REGIME',
    'LTC_ANYWHERE_IN_INDIA_REGIME',
    'LTC_FRESH_RECRUIT_OCCASION_PATTERN',
    'LTC_FRESH_RECRUIT_ANNUAL_LAPSE'
);

-- JCI policy decisions (not DoPT rules):
--   advance application window, advance sanction, EL encashment, carry-forward automaticity
UPDATE ltc_policy_rules SET source_classification = 'JCI_POLICY_DECISION'
WHERE  rule_code IN (
    'LTC_EL_ENCASHMENT_NOT_APPLICABLE',
    'LTC_ADVANCE_APPLICATION_WINDOW',
    'LTC_ADVANCE_SANCTION_WITHIN_WINDOW',
    'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC'
);

-- JCI system data-resolution: Home Town fallback via Permanent Address is a JCI data-resolution
-- decision, recorded at the rule level via v2 of the Home Town regime rule.
UPDATE ltc_policy_rules SET source_classification = 'JCI_SYSTEM_RESOLUTION'
WHERE  rule_code    = 'LTC_HOME_TOWN_REGIME'
  AND  version      = 2;

-- ============================================================================
-- DB-level boundary semantics (for audit record):
--   eff_range = [effective_from, effective_to+1) in [) convention.
--   "Effective on date D" means: effective_from <= D <= effective_to (or effective_to IS NULL).
--   "Overlap" (&&) = two ranges share at least one calendar day.
--   Adjacent ranges ([A, B) and [B, C)) do NOT overlap — this is the intended behaviour
--   for sequential rule versions (v1 ends on day X, v2 starts on day X+1).
-- ============================================================================
