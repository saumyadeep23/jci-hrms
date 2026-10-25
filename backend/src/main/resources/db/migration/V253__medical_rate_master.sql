-- V253: MED-1 - Medical Bill Workspace: Policy & Rate Master Foundation
--
-- Effective-dated, versioned, source-referenced rate masters for the seven reference categories
-- named in the Medical Bill Workspace requirements (Consultation, Accommodation, Investigation,
-- Procedure, Package, Ayurveda, Spectacles). Mirrors tada_rate_master's proven shape (grade-scale
-- FK, effective_from/effective_to, status + supersededAt version chain) but adds the maker-checker
-- submit/approve workflow and PENDING_REVIEW/INACTIVE states that tada_rate_master does not have,
-- because this master starts with NO verified data (see MEDICAL_REIMBURSEMENT_BASELINE.md - full
-- visual transcription of the source PDFs is still pending) and must never let an unverified rate
-- be mistaken for an approved one.
--
-- Deliberately does NOT touch medical_claims / medical_claim_items (V9) - this is schema-only
-- groundwork; MED-4 is what actually calculates admissibility against these rows.
--
-- NOT applied to the operational jcihrms database.
-- Flyway head after this migration: V253.

-- ---------------------------------------------------------------- Permissions

INSERT INTO permissions (code, description) VALUES
    ('MEDICAL_RATE_MASTER_VIEW',
     'View medical policy/rate master rows in every status (including PENDING_REVIEW, INACTIVE, REJECTED, SUPERSEDED) and their amendment history.'),
    ('MEDICAL_RATE_MASTER_SUBMIT',
     'Draft and submit a new medical rate master row or amendment (maker). Does not include approve/reject.'),
    ('MEDICAL_RATE_MASTER_APPROVE',
     'Approve or reject a submitted medical rate master row (checker). Self-approval (maker = checker) is blocked at the service layer.'),
    ('MEDICAL_RATE_ELIGIBILITY_VIEW',
     'Look up the applicable ACTIVE medical rate for a named test, procedure or package by scale/grade. Self-service reference lookup only - distinct from claim approval.')
ON CONFLICT (code) DO NOTHING;

-- Role grants: HR_ADMIN_PERS/HR_ADMIN_EST are maker (submit only); HR_ADMIN/SYSTEM_ADMIN are
-- checker (submit + approve, maker != checker enforced in MedicalRateMasterService); AUDITOR/
-- DIRECTOR/CMD/FIN_ADMIN view-only. USER gets the broad self-service eligibility lookup, same
-- pattern as TRAVEL_CLAIM_SUBMIT (V209) and LTC_ELIGIBILITY_VIEW (V165).

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'MEDICAL_RATE_MASTER_VIEW'),
    ('HR_ADMIN_PERS', 'MEDICAL_RATE_MASTER_SUBMIT'),
    ('HR_ADMIN_EST', 'MEDICAL_RATE_MASTER_VIEW'),
    ('HR_ADMIN_EST', 'MEDICAL_RATE_MASTER_SUBMIT')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'MEDICAL_RATE_MASTER_VIEW'),
    ('HR_ADMIN', 'MEDICAL_RATE_MASTER_SUBMIT'),
    ('HR_ADMIN', 'MEDICAL_RATE_MASTER_APPROVE'),
    ('SYSTEM_ADMIN', 'MEDICAL_RATE_MASTER_VIEW'),
    ('SYSTEM_ADMIN', 'MEDICAL_RATE_MASTER_SUBMIT'),
    ('SYSTEM_ADMIN', 'MEDICAL_RATE_MASTER_APPROVE')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR',   'MEDICAL_RATE_MASTER_VIEW'),
    ('DIRECTOR',  'MEDICAL_RATE_MASTER_VIEW'),
    ('CMD',       'MEDICAL_RATE_MASTER_VIEW'),
    ('FIN_ADMIN', 'MEDICAL_RATE_MASTER_VIEW')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('USER', 'MEDICAL_RATE_ELIGIBILITY_VIEW')
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------- medical_rate_masters

CREATE TABLE medical_rate_masters (
    id BIGSERIAL PRIMARY KEY,
    category VARCHAR(20) NOT NULL,
    item_code VARCHAR(60) NOT NULL,
    item_name VARCHAR(200) NOT NULL,
    grade_scale_id BIGINT REFERENCES grade_scale_master(id),
    unit VARCHAR(30) NOT NULL,
    rate_amount NUMERIC(12,2) NOT NULL,
    recurrence_months INTEGER,
    conditions VARCHAR(1000),
    provider_conditions VARCHAR(1000),
    source_document VARCHAR(300) NOT NULL,
    source_page VARCHAR(50),
    amendment_reference VARCHAR(300),
    effective_from DATE NOT NULL,
    effective_to DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING_REVIEW',
    version INTEGER NOT NULL DEFAULT 1,
    submitted_by BIGINT NOT NULL REFERENCES employees(id),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    reviewed_by BIGINT REFERENCES employees(id),
    reviewed_at TIMESTAMPTZ,
    review_remarks VARCHAR(1000),
    superseded_by_id BIGINT REFERENCES medical_rate_masters(id),
    superseded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,

    CONSTRAINT ck_medical_rate_master_category CHECK (category IN
        ('CONSULTATION','ACCOMMODATION','INVESTIGATION','PROCEDURE','PACKAGE','AYURVEDA','SPECTACLES')),
    CONSTRAINT ck_medical_rate_master_status CHECK (status IN
        ('PENDING_REVIEW','ACTIVE','INACTIVE','REJECTED','SUPERSEDED')),
    CONSTRAINT ck_medical_rate_master_amount_nonneg CHECK (rate_amount >= 0),
    CONSTRAINT ck_medical_rate_master_effective_range CHECK (effective_to IS NULL OR effective_to >= effective_from),
    -- Reviewed rows must record who reviewed them and when; maker != checker is enforced in
    -- MedicalRateMasterService (not expressible as a single-row CHECK without the submitter's role).
    CONSTRAINT ck_medical_rate_master_review_consistency CHECK (
        (status IN ('PENDING_REVIEW')) OR (reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)
    ),
    CONSTRAINT ck_medical_rate_master_maker_checker_distinct CHECK (reviewed_by IS NULL OR reviewed_by <> submitted_by)
);

CREATE INDEX ix_medical_rate_masters_category_item ON medical_rate_masters(category, item_code);
CREATE INDEX ix_medical_rate_masters_status ON medical_rate_masters(status);
CREATE INDEX ix_medical_rate_masters_grade_scale ON medical_rate_masters(grade_scale_id);

-- At most one ACTIVE row per (category, item_code, grade_scale_id) at a time - grade_scale_id is
-- nullable (applies-to-all-grades), hence two partial indexes rather than one UNIQUE constraint.
CREATE UNIQUE INDEX ux_medical_rate_masters_active_graded
    ON medical_rate_masters(category, item_code, grade_scale_id)
    WHERE status = 'ACTIVE' AND grade_scale_id IS NOT NULL;
CREATE UNIQUE INDEX ux_medical_rate_masters_active_ungraded
    ON medical_rate_masters(category, item_code)
    WHERE status = 'ACTIVE' AND grade_scale_id IS NULL;

COMMENT ON TABLE medical_rate_masters IS
    'MED-1: policy/rate reference data for medical reimbursement eligibility (MED-4 consumes this). '
    'No row is seeded as ACTIVE by this migration - see MEDICAL_REIMBURSEMENT_BASELINE.md for why '
    'approved values are not yet available to import.';
