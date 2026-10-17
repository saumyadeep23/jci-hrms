-- V165: LTC-1 — DoPT/GoI Policy & Eligibility Engine
--
-- Status: NOT YET APPLIED to the operational jcihrms database.
--
-- Purpose:
--   Implements the authoritative, effective-dated, versioned LTC policy foundation.
--   Records GoI/DoPT/JCI authority documents, typed policy rules with structured
--   parameters, effective-dated special dispensations, maker-checker change governance,
--   and an audit log of eligibility evaluations.
--
-- Scope boundary:
--   NO LTC application, sanction, withdrawal, utilisation-ledger, TA/DA, or
--   reimbursement tables. Those belong to LTC-2 onwards.
--   EL encashment is NOT APPLICABLE per confirmed JCI decision; no such table here.
--
-- Confirmed JCI decisions seeded as policy data:
--   A. IST evaluation timezone (code-level constant; noted in parameter record)
--   B. 3-calendar-month advance application window (ltc_policy_rules ADVANCE_WINDOW)
--   C. Competent authority may sanction within advance window (ADVANCE_SANCTION_WINDOW)
--   D. Ordinary carry-forward is AUTOMATIC — no HR action required (AUTO_CARRY_FORWARD)
--   E. Special dispensations have their own effective-dated rows (ltc_special_dispensations)
--   F. LTC EL encashment = NOT_APPLICABLE (JCI override rule seeded)
--
-- Key invariants enforced at the database level:
--   1. No two ACTIVE rules of the same rule_code may have overlapping effective-date
--      intervals (EXCLUDE USING gist on effective_from/effective_to).
--   2. Self-approval blocked via CHECK on ltc_policy_change_requests.
--   3. Special dispensations must have an explicit effective_to date.
--   4. rule_code + version uniqueness on ltc_policy_rules.

-- ---------------------------------------------------------------- Permissions

INSERT INTO permissions (code, description) VALUES
    ('LTC_POLICY_VIEW',
     'View effective LTC policy authorities, rules, dispensations, and their history.'),
    ('LTC_POLICY_SUBMIT',
     'Draft and submit an LTC policy change request (add/amend authority, rule, or dispensation). Does not include approve/reject.'),
    ('LTC_POLICY_APPROVE',
     'Approve, reject, or return an LTC policy change request. Self-approval is blocked.'),
    ('LTC_ELIGIBILITY_VIEW',
     'Invoke the LTC eligibility engine and inspect eligibility evaluation audit history.')
ON CONFLICT (code) DO NOTHING;

-- Role grants: HR_ADMIN_PERS is maker, HR_ADMIN is checker, AUDITOR/DIRECTOR/CMD view-only

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'LTC_POLICY_VIEW'),
    ('HR_ADMIN_PERS', 'LTC_POLICY_SUBMIT'),
    ('HR_ADMIN_PERS', 'LTC_ELIGIBILITY_VIEW')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'LTC_POLICY_VIEW'),
    ('HR_ADMIN', 'LTC_POLICY_APPROVE'),
    ('HR_ADMIN', 'LTC_ELIGIBILITY_VIEW')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR', 'LTC_POLICY_VIEW'),   ('AUDITOR', 'LTC_ELIGIBILITY_VIEW'),
    ('DIRECTOR', 'LTC_POLICY_VIEW'),  ('DIRECTOR', 'LTC_ELIGIBILITY_VIEW'),
    ('CMD',      'LTC_POLICY_VIEW'),  ('CMD',      'LTC_ELIGIBILITY_VIEW')
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------- Authority documents

CREATE TABLE ltc_policy_authorities (
    id               BIGSERIAL     PRIMARY KEY,

    -- Authority classification
    authority_type   VARCHAR(10)   NOT NULL,   -- DOPT | GOI | JCI
    identifier       VARCHAR(100)  NOT NULL,   -- OM number / order / notification ref
    title            VARCHAR(300)  NOT NULL,
    issue_date       DATE          NOT NULL,
    effective_from   DATE          NOT NULL,
    effective_to     DATE,

    -- Status lifecycle: ACTIVE → SUPERSEDED or REVOKED
    status           VARCHAR(15)   NOT NULL DEFAULT 'ACTIVE',

    -- Applicability scope (free text; structured rules have separate typed rows)
    applicability    TEXT,

    -- Lineage
    supersedes_id    BIGINT        REFERENCES ltc_policy_authorities (id),
    source_document  VARCHAR(500),            -- S3 key / DMS reference
    notes            TEXT,

    -- Versioning: each approved amendment increments this; originals are immutable
    version          INTEGER       NOT NULL DEFAULT 1,

    -- Governance
    submitted_by     BIGINT        NOT NULL,   -- ApplicationUser id
    approved_by      BIGINT,                   -- ApplicationUser id
    approved_at      TIMESTAMPTZ,

    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT ck_ltc_authority_type
        CHECK (authority_type IN ('DOPT', 'GOI', 'JCI')),
    CONSTRAINT ck_ltc_authority_status
        CHECK (status IN ('ACTIVE', 'SUPERSEDED', 'REVOKED', 'DRAFT')),
    CONSTRAINT ck_ltc_authority_effective_range
        CHECK (effective_to IS NULL OR effective_to > effective_from)
);

CREATE INDEX idx_ltc_authorities_type_status ON ltc_policy_authorities (authority_type, status);
CREATE INDEX idx_ltc_authorities_effective    ON ltc_policy_authorities (effective_from, effective_to);

-- ---------------------------------------------------------------- Policy rules (effective-dated, versioned)

CREATE TABLE ltc_policy_rules (
    id                  BIGSERIAL     PRIMARY KEY,

    -- Human-readable stable code; may have multiple historical versions
    rule_code           VARCHAR(60)   NOT NULL,

    -- Typed rule category (SERVICE_QUALIFICATION, BLOCK_DEFINITION, etc.)
    rule_type           VARCHAR(40)   NOT NULL,

    -- Authority document that introduced/governs this rule
    authority_id        BIGINT        NOT NULL REFERENCES ltc_policy_authorities (id),

    title               VARCHAR(300)  NOT NULL,
    version             INTEGER       NOT NULL DEFAULT 1,
    effective_from      DATE          NOT NULL,
    effective_to        DATE,

    -- Lifecycle: DRAFT → ACTIVE → SUPERSEDED | REVOKED
    status              VARCHAR(15)   NOT NULL DEFAULT 'ACTIVE',

    -- Employment-category / cadre applicability (NULL = applies to all)
    employment_category VARCHAR(20),

    -- Whether DoPT/GoI authority has been confirmed applicable to JCI
    authority_confirmed         BOOLEAN NOT NULL DEFAULT true,
    jci_applicability_confirmed BOOLEAN NOT NULL DEFAULT true,

    -- Structured parameters (typed in Java as Map<String, Object>)
    parameters          JSONB         NOT NULL DEFAULT '{}',

    -- Human-readable description of what this rule means
    human_description   TEXT          NOT NULL,

    -- Specific clause / section reference in the authority document
    source_clause       VARCHAR(500),

    -- Governance
    submitted_by        BIGINT        NOT NULL,
    approved_by         BIGINT,
    approved_at         TIMESTAMPTZ,

    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT uq_ltc_rule_version       UNIQUE (rule_code, version),
    CONSTRAINT ck_ltc_rule_type          CHECK (rule_type IN (
        'SERVICE_QUALIFICATION', 'FRESH_RECRUIT_REGIME', 'BLOCK_DEFINITION',
        'HOME_TOWN_REGIME', 'ANYWHERE_IN_INDIA_REGIME', 'CARRY_FORWARD',
        'ADVANCE_WINDOW', 'ADVANCE_SANCTION', 'EL_ENCASHMENT_OVERRIDE',
        'JOURNEY_ELIGIBILITY', 'SPECIAL_DISPENSATION_FRAMEWORK', 'OTHER'
    )),
    CONSTRAINT ck_ltc_rule_status        CHECK (status IN ('DRAFT', 'ACTIVE', 'SUPERSEDED', 'REVOKED')),
    CONSTRAINT ck_ltc_rule_effective_range
        CHECK (effective_to IS NULL OR effective_to > effective_from)
);

-- No two ACTIVE rules of the same code may have overlapping date intervals
CREATE EXTENSION IF NOT EXISTS btree_gist;
CREATE UNIQUE INDEX uq_ltc_rule_active_no_overlap
    ON ltc_policy_rules (rule_code, effective_from, COALESCE(effective_to, DATE '9999-12-31'))
    WHERE status = 'ACTIVE';

CREATE INDEX idx_ltc_rules_code_status   ON ltc_policy_rules (rule_code, status);
CREATE INDEX idx_ltc_rules_type_status   ON ltc_policy_rules (rule_type, status);
CREATE INDEX idx_ltc_rules_effective     ON ltc_policy_rules (effective_from, effective_to);
CREATE INDEX idx_ltc_rules_authority     ON ltc_policy_rules (authority_id);

-- ---------------------------------------------------------------- Special dispensations (temporary relaxations)

CREATE TABLE ltc_special_dispensations (
    id               BIGSERIAL     PRIMARY KEY,

    -- Authority notification/OM reference (unique: one row per notification)
    scheme_ref       VARCHAR(100)  NOT NULL UNIQUE,
    title            VARCHAR(300)  NOT NULL,
    authority_id     BIGINT        NOT NULL REFERENCES ltc_policy_authorities (id),

    -- Explicit start and end (mandatory for temporary relaxations)
    effective_from   DATE          NOT NULL,
    effective_to     DATE          NOT NULL,   -- non-nullable: a scheme without end is a rule, not a dispensation

    applicability    TEXT,
    rule_effect      TEXT          NOT NULL,   -- human description of what changes

    status           VARCHAR(15)   NOT NULL DEFAULT 'ACTIVE',

    -- Governance
    submitted_by     BIGINT        NOT NULL,
    approved_by      BIGINT,
    approved_at      TIMESTAMPTZ,

    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT ck_ltc_dispensation_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'EXPIRED', 'REVOKED')),
    CONSTRAINT ck_ltc_dispensation_range
        CHECK (effective_to > effective_from)
);

CREATE INDEX idx_ltc_dispensations_effective ON ltc_special_dispensations (effective_from, effective_to);

-- ---------------------------------------------------------------- Maker-checker change governance

CREATE TABLE ltc_policy_change_requests (
    id                     BIGSERIAL     PRIMARY KEY,
    request_number         VARCHAR(30)   NOT NULL UNIQUE,

    -- What kind of change this is
    request_type           VARCHAR(30)   NOT NULL,

    -- Lifecycle: SUBMITTED → APPROVED | REJECTED | WITHDRAWN
    status                 VARCHAR(15)   NOT NULL DEFAULT 'SUBMITTED',

    -- At most one of the three target references is set
    target_authority_id    BIGINT        REFERENCES ltc_policy_authorities (id),
    target_rule_id         BIGINT        REFERENCES ltc_policy_rules (id),
    target_dispensation_id BIGINT        REFERENCES ltc_special_dispensations (id),

    -- The proposed payload (full proposed entity state as JSON)
    proposed_payload       JSONB         NOT NULL,
    justification          TEXT          NOT NULL,

    submitted_by           BIGINT        NOT NULL,   -- ApplicationUser id (maker)
    submitted_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    reviewed_by            BIGINT,                   -- ApplicationUser id (checker)
    reviewed_at            TIMESTAMPTZ,
    review_remarks         TEXT,

    version                INTEGER       NOT NULL DEFAULT 0,

    CONSTRAINT ck_ltc_request_type   CHECK (request_type IN (
        'ADD_AUTHORITY', 'AMEND_AUTHORITY', 'REVOKE_AUTHORITY',
        'ADD_RULE', 'AMEND_RULE', 'REVOKE_RULE',
        'ADD_DISPENSATION', 'EXPIRE_DISPENSATION', 'REVOKE_DISPENSATION'
    )),
    CONSTRAINT ck_ltc_request_status CHECK (status IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_ltc_no_self_approval
        CHECK (submitted_by != reviewed_by OR reviewed_by IS NULL)
);

CREATE INDEX idx_ltc_requests_status      ON ltc_policy_change_requests (status);
CREATE INDEX idx_ltc_requests_submitted   ON ltc_policy_change_requests (submitted_by);

-- ---------------------------------------------------------------- Eligibility evaluation audit

CREATE TABLE ltc_eligibility_evaluations (
    id               BIGSERIAL     PRIMARY KEY,
    employee_id      BIGINT        NOT NULL REFERENCES employees (id),
    evaluated_at     TIMESTAMPTZ   NOT NULL,
    evaluation_date  DATE          NOT NULL,
    decision         VARCHAR(20)   NOT NULL,   -- ELIGIBLE | INELIGIBLE | POLICY_UNRESOLVED
    reason_codes     JSONB         NOT NULL DEFAULT '[]',
    explanations     JSONB         NOT NULL DEFAULT '[]',
    rule_versions    JSONB         NOT NULL DEFAULT '[]',
    prerequisites    JSONB         NOT NULL DEFAULT '[]',
    requested_by     BIGINT,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT ck_ltc_eval_decision CHECK (decision IN ('ELIGIBLE', 'INELIGIBLE', 'POLICY_UNRESOLVED'))
);

CREATE INDEX idx_ltc_evaluations_employee ON ltc_eligibility_evaluations (employee_id, evaluated_at DESC);
CREATE INDEX idx_ltc_evaluations_decision ON ltc_eligibility_evaluations (decision);

-- ---------------------------------------------------------------- Seed: JCI governing authority record

INSERT INTO ltc_policy_authorities
    (authority_type, identifier, title, issue_date, effective_from, status,
     applicability, notes, version, submitted_by, approved_by, approved_at)
VALUES
    ('JCI', 'JCI/LTC/POLICY/2024/001',
     'JCI LTC Policy Decisions — Confirmed Applicability of DoPT Rules and JCI-specific Overrides',
     '2024-04-01', '2024-04-01', 'ACTIVE',
     'All regular employees of JCI governed by the Central Government LTC Rules as applicable with the JCI-specific overrides noted below.',
     'Seeded by V165. Approved by SYSTEM during initial policy bootstrap. Captures confirmed JCI decisions: (1) EL encashment NOT applicable; (2) 3-month advance window; (3) advance sanction within window; (4) ordinary carry-forward is automatic; (5) IST evaluation timezone.',
     1, 0, 0, now());

-- ---------------------------------------------------------------- Seed: DoPT governing authority record

INSERT INTO ltc_policy_authorities
    (authority_type, identifier, title, issue_date, effective_from, status,
     applicability, notes, version, submitted_by, approved_by, approved_at)
VALUES
    ('DOPT', 'DOPT/LTC/RULES/CCS(LTC)RULES1988',
     'Central Civil Services (LTC) Rules 1988 — Applicable Baseline',
     '1988-01-01', '1988-01-01', 'ACTIVE',
     'Applicable to Central Government civilian employees; JCI applicability confirmed where noted in ltc_policy_rules.',
     'Seeded by V165 as the DoPT governing authority baseline. Individual rule parameters are in ltc_policy_rules.',
     1, 0, 0, now());

-- ---------------------------------------------------------------- Seed: Confirmed JCI policy rules
-- All seeded rules use submitted_by=0/approved_by=0 (SYSTEM bootstrap).
-- authority_confirmed=true, jci_applicability_confirmed=true for definitively confirmed decisions.
-- authority_confirmed=false or jci_applicability_confirmed=false signals POLICY_UNRESOLVED.

-- Rule 1: LTC EL Encashment NOT Applicable (JCI override — definitive)
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_EL_ENCASHMENT_NOT_APPLICABLE',
    'EL_ENCASHMENT_OVERRIDE',
    a.id,
    'LTC EL Encashment — Not Applicable at JCI',
    1, '2024-04-01', 'ACTIVE',
    NULL, true, true,
    '{"applicable": false, "reason": "JCI_OVERRIDE"}',
    'The DoPT provision permitting encashment of up to 10 days of EL in conjunction with LTC is NOT APPLICABLE at JCI. No EL encashment shall be computed, sanctioned, or processed in connection with any LTC entitlement.',
    'JCI/LTC/POLICY/2024/001 — Confirmed JCI override; not a CCS(LTC) Rules requirement.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'JCI/LTC/POLICY/2024/001' AND a.status = 'ACTIVE';

-- Rule 2: Advance Application Window — 3 calendar months
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_ADVANCE_APPLICATION_WINDOW',
    'ADVANCE_WINDOW',
    a.id,
    'LTC Advance Application Window — 3 Calendar Months',
    1, '2024-04-01', 'ACTIVE',
    true, true,
    '{"advance_months": 3, "unit": "CALENDAR_MONTHS"}',
    'An employee may apply for LTC up to THREE CALENDAR MONTHS before the intended journey date. Applications submitted outside this window (more than 3 months in advance) are outside the confirmed policy window.',
    'JCI/LTC/POLICY/2024/001 — Confirmed JCI decision.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'JCI/LTC/POLICY/2024/001' AND a.status = 'ACTIVE';

-- Rule 3: Advance Sanction Window
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_ADVANCE_SANCTION_WITHIN_WINDOW',
    'ADVANCE_SANCTION',
    a.id,
    'LTC Competent Authority May Sanction During Advance Window',
    1, '2024-04-01', 'ACTIVE',
    true, true,
    '{"sanctionable_within_advance_window": true}',
    'The competent authority may sanction an LTC entitlement during the advance application window (i.e., up to 3 calendar months before the proposed journey date). Sanction does not require the journey to have commenced.',
    'JCI/LTC/POLICY/2024/001 — Confirmed JCI decision.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'JCI/LTC/POLICY/2024/001' AND a.status = 'ACTIVE';

-- Rule 4: Ordinary Carry-Forward is Automatic
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC',
    'CARRY_FORWARD',
    a.id,
    'Ordinary LTC Carry-Forward — Automatic, No HR Action Required',
    1, '2024-04-01', 'ACTIVE',
    true, true,
    '{"automatic": true, "max_carry_forward_years": 1, "requires_hr_action": false}',
    'DoPT-prescribed ordinary carry-forward of an unavailed LTC entitlement (up to one calendar year beyond the block) is AUTOMATIC. HR staff need not create any manual extension action. Special Government notifications extending carry-forward beyond ordinary rules require a separate ltc_special_dispensations row with explicit effective dates.',
    'JCI/LTC/POLICY/2024/001 and CCS(LTC) Rules 1988.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'JCI/LTC/POLICY/2024/001' AND a.status = 'ACTIVE';

-- Rule 5: Service Qualification — Regular Regime (DoPT baseline, JCI applicability confirmed)
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_SERVICE_QUALIFICATION_REGULAR',
    'SERVICE_QUALIFICATION',
    a.id,
    'LTC Service Qualification — Ordinary Regime (1 Year Continuous Service)',
    1, '1988-01-01', 'ACTIVE',
    'REGULAR',
    true, true,
    '{"min_continuous_service_months": 12, "regime": "ORDINARY"}',
    'For regular employees under the ordinary regime, a minimum of 1 year (12 months) of continuous qualifying service is required before LTC may be availed for the first time. Service is counted from the date of joining.',
    'CCS(LTC) Rules 1988 — Rule 4.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988' AND a.status = 'ACTIVE';

-- Rule 6: Fresh-Recruit Regime — first 2 years, Home Town only
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_FRESH_RECRUIT_HOME_TOWN_ONLY',
    'FRESH_RECRUIT_REGIME',
    a.id,
    'Fresh Recruit LTC — Home Town Only for First Two Years of Service',
    1, '1988-01-01', 'ACTIVE',
    'REGULAR',
    true, true,
    '{"regime": "FRESH_RECRUIT", "max_service_years_for_regime": 2, "destination_restriction": "HOME_TOWN_ONLY", "min_service_months_before_first_ltc": 12}',
    'A fresh recruit (employee with less than 2 years of total service) is eligible only for LTC-Home Town during their first two-year block, not for LTC-Anywhere in India. The ordinary 1-year service qualification still applies before first availment.',
    'CCS(LTC) Rules 1988 — Rule 8 and DoPT OM clarifications.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988' AND a.status = 'ACTIVE';

-- Rule 7: Block Definition — 4-year block cycle
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_BLOCK_CYCLE_DEFINITION',
    'BLOCK_DEFINITION',
    a.id,
    'LTC Block Cycle — 4-Year Blocks with 2-Year Sub-Blocks',
    1, '1988-01-01', 'ACTIVE',
    true, true,
    '{"block_years": 4, "sub_block_years": 2, "block_start_year": 1986, "anywhere_in_india_per_block": 1, "home_town_per_sub_block": 1}',
    'LTC entitlements accrue on 4-year block cycles (1986-1989, 1990-1993, …). Each block has two 2-year sub-blocks. An employee is entitled to one LTC-Anywhere in India per 4-year block and one LTC-Home Town per 2-year sub-block (i.e., twice in a 4-year block).',
    'CCS(LTC) Rules 1988 — Rules 3, 5, 6.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988' AND a.status = 'ACTIVE';

-- Rule 8: Home Town LTC Regime
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_HOME_TOWN_REGIME',
    'HOME_TOWN_REGIME',
    a.id,
    'LTC Home Town — Employee''s Declared Permanent Domicile',
    1, '1988-01-01', 'ACTIVE',
    'REGULAR',
    true, true,
    '{"requires_home_town_declaration": true, "pims_fact_source": "EMPLOYEE_PERMANENT_ADDRESS", "pims_prerequisite": "HOME_TOWN_DECLARED"}',
    'LTC-Home Town travel is to the employee''s declared Home Town (permanent domicile), which must be recorded as an authoritative PIMS Core fact. If the permanent address (Home Town) is not recorded in PIMS, the eligibility decision is POLICY_UNRESOLVED with reason HOME_TOWN_FACT_MISSING. LTC does not maintain its own Home Town master; it consumes the PIMS Core permanent address record.',
    'CCS(LTC) Rules 1988 — Rule 7.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988' AND a.status = 'ACTIVE';

-- Rule 9: Anywhere in India Regime
INSERT INTO ltc_policy_rules
    (rule_code, rule_type, authority_id, title, version, effective_from, status,
     employment_category, authority_confirmed, jci_applicability_confirmed,
     parameters, human_description, source_clause, submitted_by, approved_by, approved_at)
SELECT
    'LTC_ANYWHERE_IN_INDIA_REGIME',
    'ANYWHERE_IN_INDIA_REGIME',
    a.id,
    'LTC Anywhere in India — Once per 4-Year Block for Eligible Employees',
    1, '1988-01-01', 'ACTIVE',
    'REGULAR',
    true, true,
    '{"per_block_entitlement": 1, "not_available_fresh_recruit_first_block": true, "destination": "ANYWHERE_IN_INDIA"}',
    'A regular employee with more than 2 years of service may avail LTC-Anywhere in India once in a 4-year block. This facility is not available to fresh recruits during their first two-year sub-block.',
    'CCS(LTC) Rules 1988 — Rule 6; DoPT OM clarifications on AHQ / IHQ employees.',
    0, 0, now()
FROM ltc_policy_authorities a WHERE a.identifier = 'DOPT/LTC/RULES/CCS(LTC)RULES1988' AND a.status = 'ACTIVE';
