-- V167: LTC-1 — Verified DoPT Rule Parameters
--
-- Status: NOT YET APPLIED to the operational jcihrms database.
--
-- Purpose:
--   Corrects material parameter and description errors in Rules 4, 6, 8, 9 seeded by V165.
--   Adds the DoPT FAQ 31011/7/2013-Estt.(A-IV) dated 26-09-2014 as a governing authority.
--   Adds LTC_FRESH_RECRUIT_OCCASION_PATTERN and LTC_FRESH_RECRUIT_ANNUAL_LAPSE rules.
--   Extends the rule_type CHECK constraint to include FRESH_RECRUIT_OCCASION_PATTERN.
--
-- DoPT authority for the corrections:
--   DoPT FAQ No. 31011/7/2013-Estt.(A-IV) dated 26-09-2014 clarifies:
--     • The fresh-recruit LTC regime covers TWO personal 4-year blocks = 8 annual occasions,
--       NOT two years as Rule 6 v1 incorrectly stated.
--     • Occasion 4 and occasion 8 (end of each personal block) are LTC-Anywhere in India;
--       all other occasions (1,2,3,5,6,7) are LTC-Home Town.
--     • Unused annual entitlements under the fresh-recruit regime LAPSE; no carry-forward.
--
-- Supersession approach:
--   V165 seeds are HISTORICAL FACTS once deployed. Corrections flow through standard
--   supersede-and-version mechanics: v1 status → SUPERSEDED + effective_to set to the day
--   before the corrective effective date; v2 inserted with the corrected parameters.
--   Historical evaluations evaluated under v1 retain their original parameters via rule_versions.
--
-- Rules NOT changed: 1 (EL encashment), 2 (advance window), 3 (advance sanction), 5 (service qualification), 7 (block cycle).

-- ---------------------------------------------------------------- Extend rule_type constraint

ALTER TABLE ltc_policy_rules DROP CONSTRAINT ck_ltc_rule_type;
ALTER TABLE ltc_policy_rules ADD CONSTRAINT ck_ltc_rule_type CHECK (rule_type IN (
    'SERVICE_QUALIFICATION', 'FRESH_RECRUIT_REGIME', 'BLOCK_DEFINITION',
    'HOME_TOWN_REGIME', 'ANYWHERE_IN_INDIA_REGIME', 'CARRY_FORWARD',
    'ADVANCE_WINDOW', 'ADVANCE_SANCTION', 'EL_ENCASHMENT_OVERRIDE',
    'JOURNEY_ELIGIBILITY', 'SPECIAL_DISPENSATION_FRAMEWORK',
    'FRESH_RECRUIT_OCCASION_PATTERN', 'OTHER'
));

-- ---------------------------------------------------------------- New authority: DoPT FAQ 31011/7/2013-Estt.(A-IV)

INSERT INTO ltc_policy_authorities
    (authority_type, identifier, title, issue_date, effective_from, status,
     applicability, notes, version, submitted_by, approved_by, approved_at)
VALUES
    ('DOPT', 'DOPT/FAQ/LTC/31011-7-2013-ESTT-A-IV',
     'DoPT FAQ No. 31011/7/2013-Estt.(A-IV) dated 26-09-2014 — Clarification on LTC Entitlement for Fresh Recruits',
     '2014-09-26', '2014-09-26', 'ACTIVE',
     'Applicable to all fresh recruits under CCS(LTC) Rules 1988. JCI applicability confirmed where noted in ltc_policy_rules.',
     'Seeded by V167. Clarifies the two-personal-block (8-occasion) fresh-recruit LTC regime and occasion pattern. Supersedes OM-based Rule 6 v1 which incorrectly capped the regime at 2 years.',
     1, 0, 0, now());

-- ---------------------------------------------------------------- Supersede Rule 6 v1 (critical: wrong 2-year threshold)

UPDATE ltc_policy_rules
SET    status       = 'SUPERSEDED',
       effective_to = '2014-09-25',
       updated_at   = now()
WHERE  rule_code = 'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY'
  AND  version   = 1
  AND  status    = 'ACTIVE';

-- Rule 6 v2: corrected — 8 annual occasions, two personal 4-year blocks

INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY',
    'FRESH_RECRUIT_REGIME',
    a.id,
    'Fresh Recruit LTC — Two Personal 4-Year Blocks (8 Annual Occasions)',
    2,
    '2014-09-26',
    'ACTIVE',
    'REGULAR',
    true, true,
    '{"regime": "FRESH_RECRUIT", "max_service_years_for_regime": 8, "total_personal_blocks": 2, "years_per_personal_block": 4, "min_service_months_before_first_ltc": 12}',
    'A fresh recruit is entitled to LTC for their first TWO personal 4-year blocks (8 calendar years from date of joining). Each year of service corresponds to one annual LTC occasion. The occasion type (LTC-Home Town or LTC-Anywhere in India) is governed by LTC_FRESH_RECRUIT_OCCASION_PATTERN. Unused annual entitlements lapse; there is no carry-forward within the fresh-recruit regime. The ordinary 4-year block cycle commences from the 9th year of service.',
    'DoPT FAQ No. 31011/7/2013-Estt.(A-IV) dated 26-09-2014 — Clarification on LTC Entitlement for Fresh Recruits.'
    , 0, 0, now()
FROM ltc_policy_authorities a
WHERE a.identifier = 'DOPT/FAQ/LTC/31011-7-2013-ESTT-A-IV'
  AND a.status = 'ACTIVE';

-- ---------------------------------------------------------------- New rule: LTC_FRESH_RECRUIT_OCCASION_PATTERN

INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_FRESH_RECRUIT_OCCASION_PATTERN',
    'FRESH_RECRUIT_OCCASION_PATTERN',
    a.id,
    'Fresh Recruit LTC Occasion Pattern — HT for Years 1–3,5–7; AIR for Years 4 and 8',
    1,
    '2014-09-26',
    'ACTIVE',
    'REGULAR',
    true, true,
    '{"total_occasions": 8, "air_occasion_years": [4, 8], "ht_occasion_years": [1, 2, 3, 5, 6, 7]}',
    'Within the fresh-recruit regime, each service year corresponds to one LTC occasion. Occasions in year 4 (end of personal block 1) and year 8 (end of personal block 2) are LTC-Anywhere in India. All other occasions (years 1, 2, 3, 5, 6, 7) are LTC-Home Town.',
    'DoPT FAQ No. 31011/7/2013-Estt.(A-IV) dated 26-09-2014.'
    , 0, 0, now()
FROM ltc_policy_authorities a
WHERE a.identifier = 'DOPT/FAQ/LTC/31011-7-2013-ESTT-A-IV'
  AND a.status = 'ACTIVE';

-- ---------------------------------------------------------------- New rule: LTC_FRESH_RECRUIT_ANNUAL_LAPSE (documentary)

INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_FRESH_RECRUIT_ANNUAL_LAPSE',
    'OTHER',
    a.id,
    'Fresh Recruit LTC — Unused Annual Entitlement Lapses; No Carry-Forward',
    1,
    '2014-09-26',
    'ACTIVE',
    'REGULAR',
    true, true,
    '{"regime": "FRESH_RECRUIT", "carry_forward_permitted": false, "unused_entitlement_lapses": true}',
    'For employees in the fresh-recruit LTC regime, each year''s LTC entitlement is personal to that year. An unused annual occasion LAPSES at the end of the service year; it cannot be carried forward. The ordinary LTC carry-forward rule (LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC) does not apply during the fresh-recruit regime.',
    'DoPT FAQ No. 31011/7/2013-Estt.(A-IV) dated 26-09-2014.'
    , 0, 0, now()
FROM ltc_policy_authorities a
WHERE a.identifier = 'DOPT/FAQ/LTC/31011-7-2013-ESTT-A-IV'
  AND a.status = 'ACTIVE';

-- ---------------------------------------------------------------- Supersede Rule 8 v1 (stale pims_prerequisite after V166)

UPDATE ltc_policy_rules
SET    status       = 'SUPERSEDED',
       effective_to = '2014-09-25',
       updated_at   = now()
WHERE  rule_code = 'LTC_HOME_TOWN_REGIME'
  AND  version   = 1
  AND  status    = 'ACTIVE';

-- Rule 8 v2: corrected — reflects V166 two-source home town resolution

INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_HOME_TOWN_REGIME',
    'HOME_TOWN_REGIME',
    a.id,
    'LTC Home Town — Employee Declared Permanent Domicile (PIMS Core)',
    2,
    '2014-09-26',
    'ACTIVE',
    'REGULAR',
    true, true,
    '{"requires_home_town_declaration": true, "pims_fact_source": "LTC_HOME_TOWN_OR_PERMANENT_ADDRESS", "pims_prerequisite": "LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED"}',
    'LTC-Home Town travel is to the employee declared Home Town (permanent domicile). The eligibility engine resolves Home Town via PIMS Core in priority order: (1) employees.ltc_home_town (dedicated LTC field); (2) permanent address (fallback). If neither is present, the decision is POLICY_UNRESOLVED with reason HOME_TOWN_FACT_MISSING and prerequisite LTC_HOME_TOWN_OR_PERMANENT_ADDRESS_REQUIRED. LTC does not maintain its own Home Town master.',
    'CCS(LTC) Rules 1988 — Rule 7. Home Town resolution priority updated per JCI decision (V166).'
    , 0, 0, now()
FROM ltc_policy_authorities a
WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988'
  AND a.status = 'ACTIVE';

-- ---------------------------------------------------------------- Supersede Rule 9 v1 (description error: "2 years" threshold is wrong)

UPDATE ltc_policy_rules
SET    status       = 'SUPERSEDED',
       effective_to = '2014-09-25',
       updated_at   = now()
WHERE  rule_code = 'LTC_ANYWHERE_IN_INDIA_REGIME'
  AND  version   = 1
  AND  status    = 'ACTIVE';

-- Rule 9 v2: corrected — "fresh-recruit regime (8 years)" not "2 years"

INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_ANYWHERE_IN_INDIA_REGIME',
    'ANYWHERE_IN_INDIA_REGIME',
    a.id,
    'LTC Anywhere in India — Once per 4-Year Block for Employees in Ordinary Regime',
    2,
    '2014-09-26',
    'ACTIVE',
    'REGULAR',
    true, true,
    '{"per_block_entitlement": 1, "not_available_during_fresh_recruit_regime": true, "destination": "ANYWHERE_IN_INDIA"}',
    'A regular employee in the ordinary block cycle (9th year of service onwards) may avail LTC-Anywhere in India once in a 4-year block. This facility is NOT available during the fresh-recruit regime (first 8 years of service). Fresh recruits receive LTC-Anywhere in India only on specific occasions (years 4 and 8) as governed by LTC_FRESH_RECRUIT_OCCASION_PATTERN.',
    'CCS(LTC) Rules 1988 — Rule 6. Description updated per DoPT FAQ No. 31011/7/2013-Estt.(A-IV) dated 26-09-2014.'
    , 0, 0, now()
FROM ltc_policy_authorities a
WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988'
  AND a.status = 'ACTIVE';

-- ---------------------------------------------------------------- Supersede Rule 4 v1 (source clause missing Rule 10 citation)
-- Note: Rule 4 v1 effective_from = '2024-04-01' (seeded by V165).  The DoPT FAQ predates that
-- seeding date, so the supersession is recorded as a V167 editorial correction dated 2026-10-04
-- (when the defect was identified), not the DoPT FAQ date.

UPDATE ltc_policy_rules
SET    status       = 'SUPERSEDED',
       effective_to = '2026-10-03',
       updated_at   = now()
WHERE  rule_code = 'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC'
  AND  version   = 1
  AND  status    = 'ACTIVE';

-- Rule 4 v2: corrected source clause referencing Rule 10 specifically

INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC',
    'CARRY_FORWARD',
    a.id,
    'Ordinary LTC Carry-Forward — Automatic per Rule 10, No HR Action Required',
    2,
    '2026-10-04',
    'ACTIVE',
    true, true,
    '{"automatic": true, "max_carry_forward_years": 1, "requires_hr_action": false, "source_rule": "CCS(LTC) Rules 1988 Rule 10", "applies_to_regime": "ORDINARY"}',
    'Under CCS(LTC) Rules 1988 Rule 10, an unavailed LTC entitlement from an ordinary 4-year block may be carried forward and availed in the FIRST YEAR of the succeeding block. This carry-forward is AUTOMATIC — HR staff need not create any manual extension action. This rule applies ONLY to employees in the ordinary block cycle; fresh-recruit regime entitlements lapse (see LTC_FRESH_RECRUIT_ANNUAL_LAPSE). Government notifications extending carry-forward beyond ordinary rules require a separate ltc_special_dispensations row.',
    'JCI/LTC/POLICY/2024/001 and CCS(LTC) Rules 1988 — Rule 10 (carry-forward of unavailed LTC).'
    , 0, 0, now()
FROM ltc_policy_authorities a
WHERE a.identifier = 'JCI/LTC/POLICY/2024/001'
  AND a.status = 'ACTIVE';
