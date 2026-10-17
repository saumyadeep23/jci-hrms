-- V169: LTC-1 Final Acceptance Remediation
--
-- Implements eight audit findings from the second-pass acceptance audit:
--   H1: Separate revokedAt (system lifecycle) from effectiveTo (business policy date).
--   H2: Re-insert LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC v2 as auditable SUPERSEDED
--       correction record (V168 deleted it; must be preserved for auditability).
--   H4: Add typed effect_type + effect_parameters to ltc_special_dispensations.
--   H8: Create ltc_policy_sources table with seeded known documents; add source_id FK
--       to ltc_policy_rules.
--
-- NOT applied to operational jcihrms.
-- Filesystem Flyway head after this migration: V169.
-- ============================================================================

-- ---- H1: System revocation lifecycle column ---------------------------------
-- revokedAt records when a rule was revoked in the system.
-- Separate from superseded_at (used only for SUPERSEDED status via AMEND_RULE).
-- effectiveTo remains the business-policy end date; must be supplied explicitly by the submitter.
ALTER TABLE ltc_policy_rules ADD COLUMN IF NOT EXISTS revoked_at TIMESTAMP;

-- ---- H2: Correction note for implementation-date artifacts ------------------
-- Stores an explanatory note on rules re-inserted as SUPERSEDED correction records.
ALTER TABLE ltc_policy_rules ADD COLUMN IF NOT EXISTS correction_note TEXT;

-- ---- H2: Re-insert Rule 4 v2 as auditable SUPERSEDED correction record ------
-- V168 deleted LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC v2, which was an implementation-date
-- artifact created by V167. V169 re-inserts it as SUPERSEDED with authority_confirmed=false
-- and jci_applicability_confirmed=false so it can NEVER be evaluated by the engine.
-- The GIST exclusion constraint (status='ACTIVE') does not apply to SUPERSEDED rows.

INSERT INTO ltc_policy_rules (
    rule_code, rule_type, authority_id, title, version,
    effective_from, effective_to, status,
    authority_confirmed, jci_applicability_confirmed,
    parameters, human_description, source_clause,
    source_classification, correction_note,
    submitted_by, approved_by, created_at, updated_at
)
SELECT
    'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC',
    'CARRY_FORWARD',
    id,
    'Ordinary LTC Carry-Forward Automatic — V167 Implementation-Date Artifact (Correction Record)',
    2,
    '2026-10-04',
    NULL,
    'SUPERSEDED',
    false,
    false,
    '{"automatic": true, "requires_hr_action": false}',
    'V167 implementation artifact. This version was erroneously created with effective_from=2026-10-04 '
        || '(the implementation deployment date), introducing a false policy boundary. The carry-forward '
        || 'policy itself was not changed by V167. V168 deleted this row; V169 re-inserts it as an '
        || 'auditable correction record. authority_confirmed=false and jci_applicability_confirmed=false '
        || 'permanently prevent this row from being evaluated by the eligibility engine.',
    'CCS(LTC) Rules 1988, Rule 10 — implementation artifact, zero-duration effective range',
    'DOPT_GOI_POLICY',
    'V167 inserted this rule with effective_from=2026-10-04 (implementation date) creating a false '
        || 'policy boundary. V168 deleted it. V169 re-inserts as SUPERSEDED correction record for '
        || 'auditability. authority_confirmed=false, jci_applicability_confirmed=false prevent evaluation.',
    0,
    0,
    NOW(),
    NOW()
FROM ltc_policy_authorities
WHERE identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988'
LIMIT 1;

-- ---- H4: Typed dispensation effect ------------------------------------------
-- effect_type is the authoritative, deterministic policy effect of a dispensation.
-- A single active dispensation with effect_type IS NULL → SPECIAL_DISPENSATION_UNRESOLVED (fail-closed).
ALTER TABLE ltc_special_dispensations
    ADD COLUMN IF NOT EXISTS effect_type VARCHAR(40)
    CHECK (effect_type IS NULL OR effect_type IN (
        'INFORMATIONAL',
        'EXTEND_ELIGIBILITY_WINDOW',
        'ALLOW_TRAVEL_MODE',
        'OVERRIDE_DESTINATION_RESTRICTION'
    ));

ALTER TABLE ltc_special_dispensations ADD COLUMN IF NOT EXISTS effect_parameters TEXT;

-- ---- H8: Source traceability table ------------------------------------------
-- Stores pointers to the authoritative policy documents behind ltc_policy_rules.
-- Seeded with known public GoI/JCI documents only — no fabricated records.
CREATE TABLE IF NOT EXISTS ltc_policy_sources (
    id                    BIGSERIAL PRIMARY KEY,
    source_classification VARCHAR(30)  NOT NULL
        CHECK (source_classification IN ('DOPT_GOI_POLICY', 'JCI_POLICY_DECISION', 'JCI_SYSTEM_RESOLUTION')),
    document_type         VARCHAR(40)  NOT NULL,
    document_number       VARCHAR(100),
    document_title        VARCHAR(500) NOT NULL,
    issue_date            DATE,
    effective_from        DATE,
    effective_to          DATE,
    clause_reference      VARCHAR(200),
    document_uri_reference VARCHAR(500),
    status                VARCHAR(15)  NOT NULL DEFAULT 'ACTIVE',
    notes                 TEXT,
    created_at            TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- Seed 1: CCS(LTC) Rules 1988 — primary statutory instrument
INSERT INTO ltc_policy_sources (
    source_classification, document_type, document_number, document_title,
    effective_from, clause_reference, status, notes
) VALUES (
    'DOPT_GOI_POLICY',
    'STATUTORY_RULES',
    'CCS(LTC)Rules1988',
    'Central Civil Services (Leave Travel Concession) Rules, 1988',
    '1988-01-01',
    'Rules 3, 4, 5, 6, 10',
    'ACTIVE',
    'Primary statutory instrument governing LTC for Central Government employees. '
        || 'Governs service qualification (Rule 4), block cycle (Rules 3, 5, 6), '
        || 'and automatic carry-forward (Rule 10).'
);

-- Seed 2: DoPT FAQ dated 26-09-2014 — fresh-recruit block structure
INSERT INTO ltc_policy_sources (
    source_classification, document_type, document_number, document_title,
    issue_date, effective_from, clause_reference, status, notes
) VALUES (
    'DOPT_GOI_POLICY',
    'FAQ_OFFICE_MEMORANDUM',
    '31011/7/2013-Estt.(A-IV)',
    'Frequently Asked Questions on Leave Travel Concession — DoPT OM dated 26-09-2014',
    '2014-09-26',
    '2014-09-26',
    'FAQ items clarifying fresh-recruit LTC block structure',
    'ACTIVE',
    'DoPT FAQ clarifying that the fresh-recruit LTC regime covers the first two personal '
        || '4-year blocks (8 annual occasions). Year 4 and year 8 are LTC-Anywhere in India '
        || 'occasions; all others are LTC-Home Town occasions.'
);

-- Seed 3: JCI internal policy note — EL encashment and advance window
INSERT INTO ltc_policy_sources (
    source_classification, document_type, document_number, document_title,
    effective_from, status, notes
) VALUES (
    'JCI_POLICY_DECISION',
    'INTERNAL_POLICY_NOTE',
    'JCI/LTC/POLICY/2024/001',
    'JCI Internal Policy — LTC EL Encashment Override and Advance Application Window',
    '2024-01-01',
    'ACTIVE',
    'JCI internal policy decision: (1) EL encashment with LTC is not applicable at JCI; '
        || '(2) Advance application window of 3 calendar months applies to all eligible JCI employees; '
        || '(3) Ordinary LTC carry-forward is automatic (no HR manual extension action required).'
);

-- ---- H8: Add source_id FK to ltc_policy_rules --------------------------------
ALTER TABLE ltc_policy_rules ADD COLUMN IF NOT EXISTS source_id BIGINT REFERENCES ltc_policy_sources(id);

-- Map DoPT/GoI policy rules to CCS(LTC) Rules 1988 source
UPDATE ltc_policy_rules
SET source_id = (SELECT id FROM ltc_policy_sources WHERE document_number = 'CCS(LTC)Rules1988')
WHERE source_classification = 'DOPT_GOI_POLICY'
  AND source_id IS NULL
  AND rule_code NOT IN (
      'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY',
      'LTC_FRESH_RECRUIT_OCCASION_PATTERN',
      'LTC_FRESH_RECRUIT_ANNUAL_LAPSE'
  );

-- Fresh-recruit rules: DoPT FAQ (v2+) or CCS Rules (v1)
UPDATE ltc_policy_rules
SET source_id = (SELECT id FROM ltc_policy_sources WHERE document_number = '31011/7/2013-Estt.(A-IV)')
WHERE rule_code IN (
    'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY',
    'LTC_FRESH_RECRUIT_OCCASION_PATTERN',
    'LTC_FRESH_RECRUIT_ANNUAL_LAPSE'
)
  AND version >= 2
  AND source_id IS NULL;

UPDATE ltc_policy_rules
SET source_id = (SELECT id FROM ltc_policy_sources WHERE document_number = 'CCS(LTC)Rules1988')
WHERE rule_code IN (
    'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY',
    'LTC_FRESH_RECRUIT_ANNUAL_LAPSE'
)
  AND version = 1
  AND source_id IS NULL;

-- JCI internal policy rules
UPDATE ltc_policy_rules
SET source_id = (SELECT id FROM ltc_policy_sources WHERE document_number = 'JCI/LTC/POLICY/2024/001')
WHERE source_classification = 'JCI_POLICY_DECISION'
  AND source_id IS NULL;

-- ============================================================================
-- V169 summary:
--   revoked_at TIMESTAMP on ltc_policy_rules: system lifecycle for REVOKED status.
--   correction_note TEXT on ltc_policy_rules: explanation for correction records.
--   LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC v2 re-inserted as SUPERSEDED (auditability).
--   effect_type VARCHAR(40) + effect_parameters TEXT on ltc_special_dispensations (H4).
--   ltc_policy_sources table seeded with 3 known documents (H8).
--   source_id FK added to ltc_policy_rules and mapped to seeded sources (H8).
-- ============================================================================
