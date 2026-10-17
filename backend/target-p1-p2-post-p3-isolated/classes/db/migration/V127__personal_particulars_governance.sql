-- PIMS Personal Particulars Phase 2: Sports Quota / Ex-Servicemen / Disability
-- governance.
--
-- Discovery findings (recorded here so the "why" survives alongside the
-- schema): employee_social_profiles.is_sports_quota and is_ex_serviceman are
-- ALREADY employee-level columns (V31) - this migration does not move or
-- re-parent them. The only real defects found were (a) no post-onboarding
-- write path existed for either field (SocialProfileRequest/Response simply
-- omitted them - fixed in this phase's Java changes, not here), and (b) the
-- frontend rendered both under the onboarding wizard's Family step instead of
-- Personal & Bio-Data (a frontend-only fix). disability_percentage was
-- already an EXACT certified value (NUMERIC(5,2), not a band) - it remains
-- the authoritative stored value; the 5 approved bands (40-49/50-59/60-69/
-- 70-79/80+) are derived at read time (DisabilityPercentageBand.forExact),
-- never independently stored, so they can never contradict the certified
-- percentage. disability_type was free text with no controlled vocabulary -
-- this migration adds a controlled master table for it following the same
-- pattern V126 used for religion_master/language_master, WITHOUT dropping or
-- overwriting the legacy free-text column (existing values are preserved
-- as-is; a best-effort case-insensitive match backfills disability_type_id
-- where the legacy text already matches one of the 7 approved categories).
--
-- employee_dependents.is_divyang/disability_percentage (a DEPENDENT's/child's
-- disability, feeding CEA claims - V71/V72) is a different attribute of a
-- different person for a different purpose and is intentionally NOT touched
-- here.

-- 1. Disability Type master (7 approved categories) -------------------------
CREATE TABLE disability_type_master (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(40)  NOT NULL,
    label       VARCHAR(60)  NOT NULL,
    is_active   BOOLEAN      NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_disability_type_master_code UNIQUE (code)
);

INSERT INTO disability_type_master (code, label) VALUES
    ('LOCOMOTOR_MOBILITY',          'Locomotor / Mobility'),
    ('VISUAL_IMPAIRMENT',           'Visual Impairment'),
    ('HEARING_IMPAIRMENT',          'Hearing Impairment'),
    ('SPEECH_LANGUAGE',             'Speech and Language'),
    ('INTELLECTUAL_COGNITIVE',      'Intellectual / Cognitive'),
    ('MENTAL_ILLNESS_PSYCHIATRIC',  'Mental Illness / Psychiatric'),
    ('MULTIPLE_DISABILITIES',       'Multiple Disabilities');

-- 2. New employee_social_profiles column (purely additive) ------------------
-- disability_type (free text, V31) is left in place untouched - it is the
-- historical/legacy value for rows recorded before this master table
-- existed, and for any future row where discovery/HR determines the
-- controlled vocabulary genuinely doesn't fit (Spec Section 90's own
-- "preserve them and report the modelling conflict" instruction). Going
-- forward the application writes disability_type_id, not disability_type -
-- see EmployeeSocialProfileService.
ALTER TABLE employee_social_profiles
    ADD COLUMN disability_type_id BIGINT REFERENCES disability_type_master (id);

CREATE INDEX idx_employee_social_profiles_disability_type_id
    ON employee_social_profiles (disability_type_id);

-- Best-effort legacy backfill: only exact (case/whitespace-insensitive)
-- matches against an approved label are mapped. Anything that doesn't match
-- (free text like "Partial hearing loss" or a pre-existing band string) is
-- deliberately left with disability_type_id NULL and its original
-- disability_type text untouched - no historical value is fabricated or
-- silently reclassified.
UPDATE employee_social_profiles sp
SET disability_type_id = dtm.id
FROM disability_type_master dtm
WHERE sp.disability_type IS NOT NULL
  AND sp.disability_type_id IS NULL
  AND UPPER(TRIM(sp.disability_type)) = UPPER(dtm.label);

-- 3. Personal Particulars Change Request (Sports Quota / Ex-Servicemen /
-- Disability Particulars) - the RESTRICTED_CHANGE_REQUEST governance the
-- Phase 2 spec calls for. Same self-raise -> HR-adjudicate shape as the CPF
-- Transaction Dispute workflow (V83/CpfTransactionDispute), simplified to
-- this domain's actual state machine (no assignment/clarification round
-- trip - HR either approves or rejects what was submitted).
CREATE TABLE personal_particulars_change_requests (
    id                              BIGSERIAL     PRIMARY KEY,
    request_number                  VARCHAR(30)   NOT NULL UNIQUE,
    employee_id                     BIGINT        NOT NULL REFERENCES employees (id),
    particular_type                 VARCHAR(30)   NOT NULL,
    status                          VARCHAR(20)   NOT NULL DEFAULT 'PENDING',

    -- Composite snapshot/requested-state, serialized JSON (see
    -- PersonalParticularsSnapshot) - one row always carries the full related
    -- group (status+type+percentage for DISABILITY_PARTICULARS; the single
    -- relevant flag for SPORTS_QUOTA/EX_SERVICEMEN), so approval can never
    -- apply a partial/contradictory state (Spec Section 92-93).
    current_snapshot                TEXT          NOT NULL,
    requested_values                TEXT          NOT NULL,

    reason                          TEXT          NOT NULL,
    attachment_s3_key               VARCHAR(500),
    attachment_original_filename    VARCHAR(255),

    raised_by                       BIGINT        NOT NULL REFERENCES employees (id),
    raised_at                       TIMESTAMPTZ   NOT NULL DEFAULT now(),

    reviewed_by                     BIGINT        REFERENCES employees (id),
    reviewed_at                     TIMESTAMPTZ,
    review_remarks                  TEXT,

    created_at                      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at                      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                         BIGINT        NOT NULL DEFAULT 0
);

ALTER TABLE personal_particulars_change_requests
    ADD CONSTRAINT ck_ppcr_particular_type
        CHECK (particular_type IN ('SPORTS_QUOTA', 'EX_SERVICEMEN', 'DISABILITY_PARTICULARS')),
    ADD CONSTRAINT ck_ppcr_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    -- Evidence is mandatory at submission only for disability (business
    -- confirmation DISABILITY_EVIDENCE_POLICY); Sports Quota/Ex-Servicemen
    -- evidence remains optional (EX_SERVICEMEN_EVIDENCE_POLICY /
    -- SPORTS_QUOTA_ESS_CHANGE_POLICY) - enforced here, not just in the
    -- service layer, so it can never be bypassed by a future caller.
    ADD CONSTRAINT ck_ppcr_disability_requires_evidence
        CHECK (particular_type <> 'DISABILITY_PARTICULARS' OR attachment_s3_key IS NOT NULL);

CREATE INDEX idx_ppcr_employee ON personal_particulars_change_requests (employee_id);
CREATE INDEX idx_ppcr_status ON personal_particulars_change_requests (status);
CREATE INDEX idx_ppcr_particular_type ON personal_particulars_change_requests (particular_type);
CREATE INDEX idx_ppcr_raised_at ON personal_particulars_change_requests (raised_at);
CREATE INDEX idx_ppcr_employee_type_status ON personal_particulars_change_requests (employee_id, particular_type, status);

-- At most one PENDING request per (employee, particular_type) at a time -
-- same partial-unique-index convention as V83's active-CPF-dispute guard.
CREATE UNIQUE INDEX ux_ppcr_pending_per_employee_type
    ON personal_particulars_change_requests (employee_id, particular_type)
    WHERE status = 'PENDING';
