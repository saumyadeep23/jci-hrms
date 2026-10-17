-- V118: JCI Leave Policy (docs/leave_policy.pdf) - supplementary leave categories, effective-dated policy rules, evidence requirements,
-- combination allow-lists, per-application policy snapshot / evidence, HPL-advance (Leave Not Due) liabilities and the personnel-clearance permission.
-- Forward-only. Values are ONLY those stated in the policy text; unresolved provisions are carried as authority_confirmed = false / PAY_TREATMENT_UNCONFIRMED
-- and documented in docs/leave/SUPPLEMENTARY_LEAVE_POLICY_COMPLIANCE.md. No employee, organisational or environment specific data.

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 1. Leave types (new categories present in the policy)
-- ---------------------------------------------------------------------------------------------------------------------------------
INSERT INTO leave_types (code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active) VALUES
 ('SCL',               'Special Casual Leave',                                0.0, NULL, false, NULL, true),
 ('MISCARRIAGE',       'Maternity Leave - Miscarriage / Abortion',            0.0, NULL, false,   45, true),
 ('ADOPTION',          'Child Adoption Leave',                                0.0, NULL, false, NULL, true),
 ('LND',               'Leave Not Due',                                       0.0, NULL, false,  360, true),
 ('EOL',               'Extraordinary Leave',                                 0.0, NULL, false, 1825, true),
 ('EDUCATIONAL',       'Educational Leave',                                   0.0, NULL, false, NULL, true),
 ('SABBATICAL',        'Sabbatical Leave',                                    0.0, NULL, false,  730, true),
 ('UNION',             'Union / Association Activity Leave',                  0.0, NULL, false, NULL, true),
 ('CONTRACT_LEAVE',    'Contractual Employee Leave',                          0.0, NULL, false, NULL, true),
 ('CONTRACT_STATUTORY','Contractual Employee - Other Statutory Leave',        0.0, NULL, false, NULL, true),
 ('OUTSOURCED_LEAVE',  'Outsourced Employee Leave',                          10.0, NULL, false, NULL, true),
 ('CASUAL_EMP_LEAVE',  'Casual Employee Leave',                              16.0, NULL, false, NULL, true),
 ('MEDICAL',           'Medical Leave (Contractual / Outsourced / Casual)',  10.0, NULL, false, NULL, true),
 ('COMP_CL',           'Casual Compensatory Leave',                           7.0, NULL, false, NULL, true);

-- POLICY_IMPLEMENTATION_MISMATCH corrections: Maternity Leave is "up to 26 weeks" (182 days), not the earlier 180-day placeholder (Policy 4.2.4(a), p.5)
UPDATE leave_types SET annual_quota = 182.0 WHERE code = 'MATERNITY' AND deleted_at IS NULL;

-- POLICY_IMPLEMENTATION_MISMATCH: Casual Leave is not applicable to contractual employees (Policy 10) and no CL is granted to casual / outsourced employees (Policy 11, 13);
-- Restricted Holidays are granted to regular (4.2.1(ii)) and contractual (Policy 10) employees only.
DELETE FROM leave_type_cadre_eligibility WHERE leave_type_id = (SELECT id FROM leave_types WHERE code = 'CL' AND deleted_at IS NULL) AND employment_category IN ('CASUAL','CONTRACTUAL','OUTSOURCED');
DELETE FROM leave_type_cadre_eligibility WHERE leave_type_id = (SELECT id FROM leave_types WHERE code = 'RH' AND deleted_at IS NULL) AND employment_category = 'CASUAL';

INSERT INTO leave_type_cadre_eligibility (leave_type_id, employment_category)
SELECT t.id, c.cat FROM leave_types t JOIN (VALUES
 ('SCL','REGULAR'),('MISCARRIAGE','REGULAR'),('ADOPTION','REGULAR'),('LND','REGULAR'),('EOL','REGULAR'),('EDUCATIONAL','REGULAR'),('SABBATICAL','REGULAR'),('UNION','REGULAR'),
 ('CONTRACT_LEAVE','CONTRACTUAL'),('CONTRACT_STATUTORY','CONTRACTUAL'),('OUTSOURCED_LEAVE','OUTSOURCED'),('CASUAL_EMP_LEAVE','CASUAL'),
 ('MEDICAL','CONTRACTUAL'),('MEDICAL','OUTSOURCED'),('MEDICAL','CASUAL'),('COMP_CL','REGULAR'),('COMP_CL','CONTRACTUAL'),('COMP_CL','OUTSOURCED')) AS c(code, cat) ON c.code = t.code
WHERE t.deleted_at IS NULL;

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 2. Effective-dated policy rules (one row per leave type x employment category x version)
-- ---------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE leave_category_rules (
    id                       BIGSERIAL PRIMARY KEY,
    leave_type_id            BIGINT      NOT NULL REFERENCES leave_types(id),
    employment_category      VARCHAR(20),
    strict_category          BOOLEAN     NOT NULL DEFAULT true,
    version                  INTEGER     NOT NULL DEFAULT 1,
    effective_from           DATE        NOT NULL,
    effective_to             DATE,
    status                   VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',
    gender_required          VARCHAR(10),
    min_service_months       INTEGER,
    max_age_years            INTEGER,
    max_children_before_event INTEGER,
    child_max_age_years      INTEGER,
    child_max_age_months_at_event INTEGER,
    min_spell_days           INTEGER,
    max_spell_days           INTEGER,
    min_spell_months         INTEGER,
    max_spell_months         INTEGER,
    max_spell_exception_allowed BOOLEAN  NOT NULL DEFAULT false,
    annual_limit_days        NUMERIC(6,1),
    career_limit_days        NUMERIC(7,1),
    max_spells_per_year      INTEGER,
    max_spells_career        INTEGER,
    min_advance_days         INTEGER,
    advance_waiver_flag      VARCHAR(40),
    event_date_field         VARCHAR(40),
    window_before_event_days INTEGER,
    window_after_event_days  INTEGER,
    window_after_event_months INTEGER,
    requires_no_balance_of   VARCHAR(20),
    no_suspension_or_proceedings BOOLEAN NOT NULL DEFAULT false,
    holiday_treatment        VARCHAR(20) NOT NULL DEFAULT 'COUNT_ALL',
    accounting_mode          VARCHAR(20) NOT NULL DEFAULT 'BALANCE',
    pay_consequence          VARCHAR(30) NOT NULL DEFAULT 'PAID',
    entitlement_mode         VARCHAR(24) NOT NULL DEFAULT 'NONE',
    entitlement_days         NUMERIC(6,1),
    advance_enjoyment_allowed BOOLEAN    NOT NULL DEFAULT false,
    authority_role_code      VARCHAR(50),
    authority_confirmed      BOOLEAN     NOT NULL DEFAULT true,
    requires_personnel_clearance BOOLEAN NOT NULL DEFAULT false,
    service_book_event       BOOLEAN     NOT NULL DEFAULT false,
    fitness_certificate_required BOOLEAN NOT NULL DEFAULT false,
    counts_for_increment     BOOLEAN     NOT NULL DEFAULT true,
    extra_params             JSONB       NOT NULL DEFAULT '{}'::jsonb,
    source_clause            VARCHAR(160) NOT NULL,
    policy_note              TEXT,
    created_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_lcr_status CHECK (status IN ('ACTIVE','RETIRED')),
    CONSTRAINT ck_lcr_gender CHECK (gender_required IS NULL OR gender_required IN ('MALE','FEMALE')),
    CONSTRAINT ck_lcr_category CHECK (employment_category IS NULL OR employment_category IN ('REGULAR','CASUAL','CONTRACTUAL','OUTSOURCED')),
    CONSTRAINT ck_lcr_holiday CHECK (holiday_treatment IN ('COUNT_ALL','EXCLUDE_NON_WORKING')),
    CONSTRAINT ck_lcr_accounting CHECK (accounting_mode IN ('BALANCE','NON_DEBIT','ADVANCE_HPL')),
    CONSTRAINT ck_lcr_pay CHECK (pay_consequence IN ('PAID','HALF_PAY','UNPAID','SPECIAL_PAID','PAY_TREATMENT_UNCONFIRMED')),
    CONSTRAINT ck_lcr_entitlement CHECK (entitlement_mode IN ('NONE','ANNUAL_FIXED','MONTHLY_ACCRUAL_CARRY')),
    CONSTRAINT ck_lcr_dates CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT uq_lcr_version UNIQUE (leave_type_id, employment_category, version)
);
CREATE INDEX ix_lcr_type_effective ON leave_category_rules(leave_type_id, effective_from);

CREATE TABLE leave_category_evidence_requirements (
    id                 BIGSERIAL PRIMARY KEY,
    rule_id            BIGINT      NOT NULL REFERENCES leave_category_rules(id),
    evidence_type      VARCHAR(40) NOT NULL,
    description        VARCHAR(300) NOT NULL,
    required_at        VARCHAR(12) NOT NULL,
    waived_by_detail   VARCHAR(40),
    required_when_detail VARCHAR(40),
    CONSTRAINT ck_lcer_when CHECK (required_at IN ('SUBMISSION','SANCTION','RESUMPTION')),
    CONSTRAINT uq_lcer UNIQUE (rule_id, evidence_type, required_at)
);

-- A leave type with allow-list rows may be combined (adjacent, no gap) ONLY with the listed types (Policy 4.2.1(iii): CL only with Special Casual Leave / Restricted Holidays).
CREATE TABLE leave_combination_allowlist (
    leave_type_id         BIGINT NOT NULL REFERENCES leave_types(id),
    allowed_with_type_id  BIGINT NOT NULL REFERENCES leave_types(id),
    source_clause         VARCHAR(160) NOT NULL,
    PRIMARY KEY (leave_type_id, allowed_with_type_id)
);
INSERT INTO leave_combination_allowlist (leave_type_id, allowed_with_type_id, source_clause)
SELECT cl.id, o.id, 'Policy 4.2.1(iii) p.2' FROM leave_types cl JOIN leave_types o ON o.code IN ('SCL','RH') WHERE cl.code = 'CL' AND cl.deleted_at IS NULL AND o.deleted_at IS NULL;

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 3. Application: category details, rule snapshot (immutable historical decision), accounting / pay consequence, abroad visit, personnel clearance
-- ---------------------------------------------------------------------------------------------------------------------------------
-- Long absences are legal (Extraordinary Leave up to 5 years, Educational 36 months): numeric(4,1) topped out at 999.9 days
ALTER TABLE leave_applications ALTER COLUMN total_days TYPE NUMERIC(7,1);

ALTER TABLE leave_applications
    ADD COLUMN category_details        JSONB,
    ADD COLUMN policy_rule_id          BIGINT REFERENCES leave_category_rules(id),
    ADD COLUMN policy_snapshot         JSONB,
    ADD COLUMN accounting_mode         VARCHAR(20),
    ADD COLUMN pay_consequence         VARCHAR(30),
    ADD COLUMN abroad_visit            BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN personnel_cleared_by    BIGINT REFERENCES employees(id),
    ADD COLUMN personnel_cleared_at    TIMESTAMPTZ,
    ADD COLUMN personnel_clearance_remarks VARCHAR(1000);

CREATE TABLE leave_application_evidence (
    id                  BIGSERIAL PRIMARY KEY,
    application_id      BIGINT      NOT NULL REFERENCES leave_applications(id),
    evidence_type       VARCHAR(40) NOT NULL,
    document_id         BIGINT      NOT NULL REFERENCES employee_documents(id),
    submitted_by        BIGINT      NOT NULL REFERENCES employees(id),
    submitted_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    verification_status VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    verified_by         BIGINT      REFERENCES employees(id),
    verified_at         TIMESTAMPTZ,
    verification_remarks VARCHAR(1000),
    CONSTRAINT ck_lae_status CHECK (verification_status IN ('PENDING','VERIFIED','REJECTED')),
    CONSTRAINT uq_lae UNIQUE (application_id, evidence_type, document_id)
);
CREATE INDEX ix_lae_application ON leave_application_evidence(application_id);

-- Action history (append-only) gains the policy lifecycle events
ALTER TABLE leave_application_actions DROP CONSTRAINT ck_leave_application_actions_action_type;
ALTER TABLE leave_application_actions ADD CONSTRAINT ck_leave_application_actions_action_type CHECK (action_type IN
    ('SUBMIT','RECOMMEND_FORWARD','SANCTION','REJECT','CANCEL','EVIDENCE_ATTACHED','EVIDENCE_VERIFIED','EVIDENCE_REJECTED','PERSONNEL_CLEARANCE','RESUMPTION'));

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 4. Leave Not Due = HPL taken in advance (Policy 4.2.5(a)(vii)): liability settled against HPL credited later
-- ---------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE leave_advance_liabilities (
    id              BIGSERIAL PRIMARY KEY,
    application_id  BIGINT      NOT NULL UNIQUE REFERENCES leave_applications(id),
    employee_id     BIGINT      NOT NULL REFERENCES employees(id),
    days            NUMERIC(7,2) NOT NULL,
    settled_days    NUMERIC(7,2) NOT NULL DEFAULT 0,
    status          VARCHAR(12) NOT NULL DEFAULT 'OUTSTANDING',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at       TIMESTAMPTZ,
    CONSTRAINT ck_lal_status CHECK (status IN ('OUTSTANDING','SETTLED','CANCELLED')),
    CONSTRAINT ck_lal_days CHECK (days > 0 AND settled_days >= 0 AND settled_days <= days)
);
CREATE TABLE leave_advance_settlements (
    id            BIGSERIAL PRIMARY KEY,
    liability_id  BIGINT       NOT NULL REFERENCES leave_advance_liabilities(id),
    days          NUMERIC(7,2) NOT NULL CHECK (days > 0),
    source_ref    VARCHAR(80)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_las UNIQUE (liability_id, source_ref)
);

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 5. RBAC: Personnel (Head-Personnel) clearance is an HR Personnel administrative act; no SYSTEM_ADMIN / SUPER_ADMIN business authority
-- ---------------------------------------------------------------------------------------------------------------------------------
INSERT INTO permissions (code, description) VALUES
 ('LEAVE_PERSONNEL_CLEARANCE', 'Record the Personnel Department clearance / finding required before certain leave (abroad visit, contractual statutory leave) is sanctioned'),
 ('LEAVE_EVIDENCE_VERIFY',     'Verify supporting documents attached to a supplementary leave application');
INSERT INTO role_permissions (role_code, permission_code) VALUES
 ('HR_ADMIN_PERS', 'LEAVE_PERSONNEL_CLEARANCE'), ('HR_ADMIN_PERS', 'LEAVE_EVIDENCE_VERIFY'), ('HR_MAKER_PERS', 'LEAVE_EVIDENCE_VERIFY');

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 6. Seed the rules. effective_from is fixed at 2000-01-01 because the policy text carries no effective date.
-- ---------------------------------------------------------------------------------------------------------------------------------
-- Existing categories: only the concrete mismatches are expressed (CL spell limit & category, HPL / LND half-pay consequence). EL, HPL, Commuted, RH and
-- Encashment keep their accepted implementation (verified against the policy, see the compliance document).
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, effective_from, max_spell_days, max_spell_exception_allowed, holiday_treatment, accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', false, DATE '2000-01-01', 5, true, 'EXCLUDE_NON_WORKING', 'BALANCE', 'PAID', 'Policy 4.2.1(i),(iv),(v),(vi) p.2',
       'CL: max 8 days/calendar year; Saturdays, Sundays, RH and holidays (intervening, prefixed, suffixed) are not counted; not more than 5 days at a time except under special circumstances; minimum half a day.'
FROM leave_types WHERE code = 'CL' AND deleted_at IS NULL;

INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, effective_from, accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', false, DATE '2000-01-01', 'BALANCE', 'HALF_PAY', 'Policy 4.2.3 p.4', 'Half Pay Leave: 20 days per completed year of service, credited 10 days on 1 Jan and 1 Jul.'
FROM leave_types WHERE code = 'HPL' AND deleted_at IS NULL;

-- Special Casual Leave (Policy 4.2.1, p.3): ten named grounds + "other purposes"; durations and detailed admissibility are governed by Government guidelines (not in the policy text).
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, accounting_mode, pay_consequence, extra_params, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'NON_DEBIT', 'PAY_TREATMENT_UNCONFIRMED',
       '{"grounds":["SPORTS_EVENTS","CULTURAL_ACTIVITIES","MOUNTAINEERING_TREKKING","FAMILY_PLANNING","RE_EMPLOYED_EX_SERVICEMEN","NATURAL_CALAMITIES_BANDHS","COOPERATIVE_SOCIETY_MEETINGS","HINDI_PARISHAD","ELECTIONS","DIFFERENTLY_ABLED_CG_EMPLOYEES","OTHER_PURPOSES"]}'::jsonb,
       'Policy 4.2.1 Special Casual Leave, p.3',
       'Not debited to any balance. Duration limits and pay are governed by Government guidelines and are NOT stated in the policy (REQUIRES_BUSINESS_CONFIRMATION).'
FROM leave_types WHERE code = 'SCL' AND deleted_at IS NULL;

-- Paternity Leave (Policy 4.2.4(a), pp.4-5)
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, gender_required, max_children_before_event, max_spell_days, event_date_field, window_before_event_days, window_after_event_months,
                                  accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'MALE', 1, 15, 'deliveryDate', 15, 6, 'NON_DEBIT', 'PAID', 'Policy 4.2.4(a) Paternity Leave, pp.4-5',
       '15 days on each occasion during confinement of wife for childbirth (male staff with two children); available up to 15 days before or up to six months from the date of delivery; not debited to the leave account; leave salary = last pay drawn; no Station Leave unless related to care of the child and wife.'
FROM leave_types WHERE code = 'PATERNITY' AND deleted_at IS NULL;

-- Maternity Leave (Policy 4.2.4(a), p.5): up to 26 weeks (182 days) for two surviving children on each occasion
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, gender_required, max_children_before_event, max_spell_days, accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'FEMALE', 1, 182, 'NON_DEBIT', 'PAID', 'Policy 4.2.4(a) Maternity Leave i,ii,iv,v,vii p.5',
       'Up to 26 weeks from commencement, two surviving children, each occasion; not debited; combinable with any leave except CL; leave salary = last pay drawn.'
FROM leave_types WHERE code = 'MATERNITY' AND deleted_at IS NULL;

-- Maternity Leave for miscarriage incl. abortion (Policy 4.2.4(a) iii, p.5): full pay, not exceeding 45 days in entire service, medical certificate
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, gender_required, career_limit_days, accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'FEMALE', 45, 'NON_DEBIT', 'PAID', 'Policy 4.2.4(a) Maternity Leave iii p.5', 'Miscarriage including abortion: full pay, 45 days in entire service, medical certificate.'
FROM leave_types WHERE code = 'MISCARRIAGE' AND deleted_at IS NULL;

-- Child Care Leave (Policy 4.2.4(b), pp.5-6)
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, gender_required, child_max_age_years, career_limit_days, min_spell_days, max_spells_per_year, min_advance_days, advance_waiver_flag,
                                  requires_no_balance_of, holiday_treatment, accounting_mode, pay_consequence, extra_params, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'FEMALE', 18, 730, 15, 3, 10, 'extremeSituation', 'EL', 'COUNT_ALL', 'NON_DEBIT', 'PAID',
       '{"maxChildren":2,"probationRequiresExtremeSituation":true}'::jsonb, 'Policy 4.2.4(b) Child Care Leave, pp.5-6',
       'Women employees, minor child below 18, 730 days in entire service, up to two children; only if no EL at credit; min 15 days per spell, max 3 spells per calendar year; application at least 10 days in advance except hospitalisation / serious illness of child; Saturdays, Sundays, holidays count as for EL; leave salary = pay drawn immediately before; not with CL; LTC cannot be availed.'
FROM leave_types WHERE code = 'CCL' AND deleted_at IS NULL;

-- Child Adoption Leave (Policy 4.2.4(c), p.6): 180 days immediately after valid adoption of a child below one year, fewer than two surviving children
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, gender_required, max_children_before_event, child_max_age_months_at_event, max_spell_days, event_date_field, window_before_event_days, window_after_event_days,
                                  accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'FEMALE', 1, 12, 180, 'adoptionDate', 0, 180, 'NON_DEBIT', 'PAID', 'Policy 4.2.4(c) Child Adoption Leave, p.6',
       'Female employee with fewer than two surviving children; child below one year at valid adoption; 180 days immediately after the date of adoption; not debited; combinable with any other leave; pay = pay drawn immediately before.'
FROM leave_types WHERE code = 'ADOPTION' AND deleted_at IS NULL;

-- Leave Not Due (Policy 4.2.5(a), pp.6-7). The sanctioning level is "Director level" (which Director is not stated) => authority_confirmed = false: submission fails closed.
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, career_limit_days, requires_no_balance_of, accounting_mode, pay_consequence, authority_confirmed, service_book_event, fitness_certificate_required,
                                  extra_params, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 360, 'HPL', 'ADVANCE_HPL', 'HALF_PAY', false, true, true,
       '{"medicalGroundsRequired":true,"notWithPreparatoryToRetirementEl":true}'::jsonb, 'Policy 4.2.5(a) Leave Not Due, pp.6-7',
       'Medical grounds, permanent staff with no HPL at credit; max 360 days in entire service; HPL taken in advance and debited against HPL earned subsequently; not in leave preparatory to retirement; cancelled with recovery if the employee resigns / retires without returning. Sanction only at Director level (which Director is not stated - REQUIRES_BUSINESS_CONFIRMATION). Temporary-staff branch and the "likely to earn" cap need business definitions (REQUIRES_BUSINESS_CONFIRMATION).'
FROM leave_types WHERE code = 'LND' AND deleted_at IS NULL;

-- Extraordinary Leave (Policy 4.2.5(b), pp.7-8): CMD only; always without leave salary
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, career_limit_days, accounting_mode, pay_consequence, authority_role_code, service_book_event, counts_for_increment, extra_params, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 1825, 'NON_DEBIT', 'UNPAID', 'MANAGING_DIRECTOR', true, false,
       '{"purposes":["NO_OTHER_LEAVE_ADMISSIBLE","APPLIED_IN_WRITING","SICKNESS_ON_MEDICAL_CERTIFICATE","HIGHER_STUDIES","REGULARISATION_OF_ABSENCE","PURPOSE_WITHOUT_PAY_AND_ALLOWANCES","ACADEMIC_FELLOWSHIP"],
         "incrementCountingPurposes":["SICKNESS_ON_MEDICAL_CERTIFICATE","HIGHER_STUDIES"],
         "qualifyingPurposes":{"PURPOSE_WITHOUT_PAY_AND_ALLOWANCES":{"minServiceMonths":60,"minSpellMonths":6},"ACADEMIC_FELLOWSHIP":{"minServiceMonths":60,"maxSpellDays":90}},
         "chainIntervenedSpells":true}'::jsonb,
       'Policy 4.2.5(b) Extra Ordinary Leave, pp.7-8',
       'Sanctioned only by the Chairman-cum-Managing Director; always without leave salary; may regularise absence retrospectively; not counted for increment except sickness on medical certificate or higher studies; max 5 years in entire service; two spells intervened by other leave form one continuous spell; not during voluntary-retirement notice period.'
FROM leave_types WHERE code = 'EOL' AND deleted_at IS NULL;

-- Educational Leave (Policy 5 = printed 6, p.9)
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, min_service_months, max_spell_months, accounting_mode, pay_consequence, service_book_event, counts_for_increment, extra_params, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 60, 28, 'NON_DEBIT', 'UNPAID', true, true,
       '{"phdMaxSpellMonths":36,"requiresConnectionWithDuties":true}'::jsonb, 'Policy 6 Educational Leave (printed), p.9',
       'Not less than 5 years service; special course connected with duties; not for studies abroad if the same facility exists in India; not for an official retiring within 3 years (retirement age not stated - REQUIRES_BUSINESS_CONFIRMATION); max 28 months, PhD 36 months; no salary or emoluments; report on return.'
FROM leave_types WHERE code = 'EDUCATIONAL' AND deleted_at IS NULL;

-- Sabbatical Leave (Policy 7 (printed), p.10): sanction = departmental HoD; pay treatment is not stated
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, min_service_months, max_age_years, no_suspension_or_proceedings, career_limit_days, max_spell_days, max_spells_career,
                                  accounting_mode, pay_consequence, authority_role_code, service_book_event, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 60, 54, true, 730, 365, 2, 'NON_DEBIT', 'PAY_TREATMENT_UNCONFIRMED', 'HOD', true, 'Policy 7 Sabbatical Leave (printed), p.10',
       '5 years continuous service; not under suspension or disciplinary proceedings; not more than 54 years of age; 730 days in entire service in two spells of 365 days; applied through proper channel to the departmental HoD. Pay treatment is not stated (REQUIRES_BUSINESS_CONFIRMATION).'
FROM leave_types WHERE code = 'SABBATICAL' AND deleted_at IS NULL;

-- Union / Association activity leave (Policy 9 (printed), p.11): regulated per Government of India norms from time to time - no values in the policy
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, accounting_mode, pay_consequence, source_clause, policy_note)
SELECT id, 'REGULAR', DATE '2000-01-01', 'NON_DEBIT', 'PAY_TREATMENT_UNCONFIRMED', 'Policy 9 Union/Association Activities (printed), p.11',
       'Regulated as per Government of India norms from time to time. No duration, frequency or pay value is stated in the policy (REQUIRES_BUSINESS_CONFIRMATION).'
FROM leave_types WHERE code = 'UNION' AND deleted_at IS NULL;

-- Contractual employees (Policy 10 (printed), p.11): 1 leave per completed month, carried forward till contract end, advance enjoyment with approval; no encashment
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, source_clause, policy_note)
SELECT id, 'CONTRACTUAL', DATE '2000-01-01', 'BALANCE', 'PAID', 'MONTHLY_ACCRUAL_CARRY', 1.0, true, 'Policy 10 Contractual Employees (printed), p.11',
       'One leave for each completed month of service; unutilised leave carried forward till completion of the contract period; advance enjoyment subject to sanctioning authority approval; encashment not applicable; CL not applicable, 2 RH allowed.'
FROM leave_types WHERE code = 'CONTRACT_LEAVE' AND deleted_at IS NULL;

INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, accounting_mode, pay_consequence, authority_confirmed, requires_personnel_clearance, source_clause, policy_note)
SELECT id, 'CONTRACTUAL', DATE '2000-01-01', 'NON_DEBIT', 'PAID', false, true, 'Policy 10 Contractual Employees (printed), p.11',
       'Any other statutory leave, on specific finding of Head-Personnel with approval of CMD / Functional Director (which of the two is not defined - REQUIRES_BUSINESS_CONFIRMATION, submission fails closed).'
FROM leave_types WHERE code = 'CONTRACT_STATUTORY' AND deleted_at IS NULL;

-- Outsourced employees (Policy 11 (printed), p.11): 10 days per calendar year, not more than 3 days at a stretch
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, max_spell_days, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, source_clause, policy_note)
SELECT id, 'OUTSOURCED', DATE '2000-01-01', 3, 'BALANCE', 'PAID', 'ANNUAL_FIXED', 10.0, 'Policy 11 Outsourced Employees (printed), p.11', '10 days per calendar year; not more than 3 days at a stretch.'
FROM leave_types WHERE code = 'OUTSOURCED_LEAVE' AND deleted_at IS NULL;

-- Casual employees (Policy 13 (printed), p.11): 16 days leave + 10 days medical leave per calendar year (3 National Holidays and all Sundays are holidays, not leave)
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, source_clause, policy_note)
SELECT id, 'CASUAL', DATE '2000-01-01', 'BALANCE', 'PAID', 'ANNUAL_FIXED', 16.0, 'Policy 13 Casual Employees (printed), p.11',
       '16 days of leave per calendar year; approval from the concerned reporting official. Three National Holidays and all Sundays are holiday entitlements handled by the holiday / attendance calendar.'
FROM leave_types WHERE code = 'CASUAL_EMP_LEAVE' AND deleted_at IS NULL;

-- Medical leave for non-regular employees (Policy 10, 11, 13 (printed), p.11)
INSERT INTO leave_category_rules (leave_type_id, employment_category, effective_from, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, source_clause, policy_note)
SELECT t.id, c.cat, DATE '2000-01-01', 'BALANCE', 'PAID', 'ANNUAL_FIXED', 10.0, c.clause, c.note
FROM leave_types t JOIN (VALUES
  ('CONTRACTUAL', 'Policy 10 Medical Leave (printed), p.11', '10 days in a year on production of a valid certificate from a Registered Medical Practitioner.'),
  ('OUTSOURCED',  'Policy 11 Medical Leave (printed), p.11', '10 days in a year subject to approval of the concerned authority.'),
  ('CASUAL',      'Policy 13 (printed), p.11',               '10 days medical leave per calendar year.')) AS c(cat, clause, note) ON true
WHERE t.code = 'MEDICAL' AND t.deleted_at IS NULL;

-- Casual Compensatory Leave (Policy 12 (printed), p.11): for working on weekly-off / declared holidays for at least four hours; max 7 days a year; within one month of the work
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, effective_from, annual_limit_days, event_date_field, window_before_event_days, window_after_event_months, accounting_mode, pay_consequence,
                                  extra_params, source_clause, policy_note)
SELECT t.id, c.cat, true, DATE '2000-01-01', 7, 'workedDate', 0, 1, 'NON_DEBIT', 'PAID', '{"minWorkedMinutes":240,"oneDayPerWorkedDate":true}'::jsonb, 'Policy 12 Casual Compensatory Leave (printed), p.11',
       'Staff-level officials and contractual / outsourced employees of equivalent grades; work on weekly off / declared holiday of at least four hours; at most 7 days in a year; only on approval of the sanction authority; availed within one month of the work. Note: the policy abbreviation CCL here is Casual Compensatory Leave, not Child Care Leave.'
FROM leave_types t JOIN (VALUES ('REGULAR'),('CONTRACTUAL'),('OUTSOURCED')) AS c(cat) ON true WHERE t.code = 'COMP_CL' AND t.deleted_at IS NULL;

-- ---------------------------------------------------------------------------------------------------------------------------------
-- 7. Supporting-document requirements (when each becomes mandatory)
-- ---------------------------------------------------------------------------------------------------------------------------------
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT r.id, e.evidence_type, e.description, e.required_at, e.waived, e.cond
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id JOIN (VALUES
  ('PATERNITY',   'BIRTH_CERTIFICATE',        'Certificate of the child''s date of birth (Policy 4.2.4(a) Paternity i)',                                 'SANCTION',    NULL, NULL),
  ('MATERNITY',   'SPECIALIST_CERTIFICATE',   'Proper documents duly certified by a specialist doctor (Policy 4.2.4(a) Maternity i)',                     'SUBMISSION',  NULL, NULL),
  ('MISCARRIAGE', 'MEDICAL_CERTIFICATE',      'Medical certificate supporting the application (Policy 4.2.4(a) Maternity iii)',                          'SUBMISSION',  NULL, NULL),
  ('CCL',         'CHILD_ILLNESS_EVIDENCE',   'Evidence of hospitalisation / serious illness of the child (Policy 4.2.4(b) - 10-day advance waiver)',     'SUBMISSION',  NULL, 'extremeSituation'),
  ('ADOPTION',    'ADOPTION_EVIDENCE',        'Evidence of valid adoption and of the child''s age (Policy 4.2.4(c))',                                    'SUBMISSION',  NULL, NULL),
  ('LND',         'MEDICAL_CERTIFICATE',      'Medical certificate - not needed for a female staff in continuation of maternity leave or adoption of a child under one year (Policy 4.2.5(a) iv)', 'SUBMISSION', 'continuationOfMaternityOrAdoption', NULL),
  ('LND',         'FITNESS_CERTIFICATE',      'Medical certificate of fitness before resuming duty (Policy 15)',                                         'RESUMPTION',  NULL, NULL),
  ('EOL',         'MEDICAL_CERTIFICATE',      'Medical certificate (EOL granted due to sickness - counts for increment, Policy 4.2.5(b) ii)',            'SUBMISSION',  NULL, 'purposeMedical'),
  ('EDUCATIONAL', 'COURSE_ADMISSION',         'Proof of admission / details of the special course (Policy 6.1)',                                         'SUBMISSION',  NULL, NULL),
  ('EDUCATIONAL', 'STUDY_REPORT',             'Detailed report on the assignments carried out during study leave (Policy 6.2)',                          'RESUMPTION',  NULL, NULL),
  ('MEDICAL',     'RMP_CERTIFICATE',          'Valid certificate from a Registered Medical Practitioner (Policy 10, contractual employees)',            'SUBMISSION',  NULL, NULL)
) AS e(code, evidence_type, description, required_at, waived, cond) ON e.code = t.code
WHERE (e.code <> 'MEDICAL' OR r.employment_category = 'CONTRACTUAL') AND r.effective_from = DATE '2000-01-01';

-- Payroll / leave-salary mapping for the accepted implementations that were treated as plain paid leave: HPL is Half Pay Leave (HALF_PAY, seeded above).

-- Accepted implementations verified against the policy: only their pay consequence is published here (canonical PAID / UNPAID; HPL above).
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, effective_from, accounting_mode, pay_consequence, source_clause, policy_note)
SELECT t.id, c.cat, false, DATE '2000-01-01', 'BALANCE', 'PAID', c.clause, c.note
FROM leave_types t JOIN (VALUES
  ('EL',        'REGULAR',     'Policy 4.2.2 p.3-4',   'EL 30 days per calendar year (15 credited on 1 Jan and 1 Jul), accumulation ceiling 300, max 180 at a time (300 preparatory to retirement).'),
  ('COMMUTED',  'REGULAR',     'Policy 4.2.3 / 4.2.4(a) vi', 'Commuted leave is debited at twice its days from HPL (accepted implementation); up to 60 days without medical certificate in continuation of maternity leave.'),
  ('RH',        'REGULAR',     'Policy 4.2.1(ii) p.2', 'Two restricted holidays from the notified list.'),
  ('RH',        'CONTRACTUAL', 'Policy 10 (printed) p.11', 'Contractual employees may avail 2 restricted holidays as per the holiday list.')) AS c(code, cat, clause, note) ON c.code = t.code
WHERE t.deleted_at IS NULL;
