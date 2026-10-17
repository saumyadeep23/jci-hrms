-- Release 08: R&P case, vacancy snapshot, and panel governance.
--
-- A manually-created rp_case table may already exist on the operational database.
-- This forward migration adopts it safely, adds the complete additive model, and
-- records the Flyway version.  It deliberately contains no DPC-composition,
-- committee-member, meeting, or sealed-cover data.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS rp_case (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    case_number VARCHAR(100) NOT NULL UNIQUE,
    cadre_code VARCHAR(50) NOT NULL,
    vacancy_year INT NOT NULL,
    cut_off_date TIMESTAMP WITH TIME ZONE NOT NULL,
    seniority_version_id UUID NOT NULL,
    case_status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    valid_until TIMESTAMP WITH TIME ZONE,
    created_by VARCHAR(100) NOT NULL,
    created_by_role VARCHAR(50) NOT NULL DEFAULT 'HR_MAKER_PERS',
    recorded_by VARCHAR(100),
    recorded_by_role VARCHAR(50) DEFAULT 'HR_ADMIN_PERS',
    approved_by VARCHAR(100),
    approved_by_role VARCHAR(50) DEFAULT 'HR_ADMIN',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    approved_at TIMESTAMP WITH TIME ZONE
);

ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS case_type VARCHAR(30) NOT NULL DEFAULT 'EXECUTIVE_DPC';
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS department_id BIGINT REFERENCES departments(id);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS ro_id BIGINT REFERENCES ro_master(id);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS dpc_id BIGINT REFERENCES dpc_master(id);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS feeder_group_id BIGINT REFERENCES sanctioned_scale_groups(id);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS target_group_id BIGINT REFERENCES sanctioned_scale_groups(id);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS frozen_at TIMESTAMPTZ;
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS freeze_hash VARCHAR(128);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS proceedings_reference VARCHAR(200);
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS proceedings_remarks TEXT;
ALTER TABLE rp_case ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_rp_case_type') THEN
    ALTER TABLE rp_case ADD CONSTRAINT ck_rp_case_type
      CHECK (case_type IN ('EXECUTIVE_DPC', 'NON_EXECUTIVE_SELECTION'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_rp_case_status') THEN
    ALTER TABLE rp_case ADD CONSTRAINT ck_rp_case_status
      CHECK (case_status IN ('DRAFT', 'FROZEN', 'PROCEEDINGS_RECORDED', 'APPROVED', 'EXPIRED', 'REJECTED'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_rp_case_scope') THEN
    ALTER TABLE rp_case ADD CONSTRAINT ck_rp_case_scope CHECK (
      (CASE WHEN department_id IS NOT NULL THEN 1 ELSE 0 END +
       CASE WHEN ro_id IS NOT NULL THEN 1 ELSE 0 END +
       CASE WHEN dpc_id IS NOT NULL THEN 1 ELSE 0 END) <= 1);
  END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_rp_case_status ON rp_case(case_status);
CREATE INDEX IF NOT EXISTS ix_rp_case_scope ON rp_case(cadre_code, department_id, ro_id, dpc_id, cut_off_date);

-- Immutable factual snapshot taken at 23:59:59 IST of the approved cut-off date.
CREATE TABLE IF NOT EXISTS rp_case_vacancy_snapshot (
    id BIGSERIAL PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES rp_case(id),
    post_id BIGINT NOT NULL REFERENCES post_master(id),
    sanctioned_group_id BIGINT REFERENCES sanctioned_scale_groups(id),
    vacancy_status VARCHAR(30) NOT NULL,
    snapshot_at TIMESTAMPTZ NOT NULL,
    snapshot_json JSONB NOT NULL,
    UNIQUE (case_id, post_id)
);
CREATE INDEX IF NOT EXISTS ix_rp_case_vacancy_case ON rp_case_vacancy_snapshot(case_id);

-- Candidate eligibility is frozen independently from later employee/post changes.
CREATE TABLE IF NOT EXISTS rp_case_candidate_snapshots (
    id BIGSERIAL PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES rp_case(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    feeder_post_id BIGINT REFERENCES post_master(id),
    eligibility_status VARCHAR(30) NOT NULL,
    exclusion_reason VARCHAR(100),
    seniority_rank INTEGER,
    snapshot_json JSONB NOT NULL,
    UNIQUE (case_id, employee_id)
);
CREATE INDEX IF NOT EXISTS ix_rp_case_candidate_case_rank
    ON rp_case_candidate_snapshots(case_id, seniority_rank);

-- A panel is a case decision.  It never changes a post or incumbency.
CREATE TABLE IF NOT EXISTS rp_case_panels (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    case_id UUID NOT NULL REFERENCES rp_case(id),
    panel_type VARCHAR(20) NOT NULL,
    panel_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    valid_until TIMESTAMPTZ,
    approved_by VARCHAR(100),
    approved_at TIMESTAMPTZ,
    approval_remarks TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_rp_case_panel_type CHECK (panel_type IN ('MAIN', 'RESERVE')),
    CONSTRAINT ck_rp_case_panel_status CHECK (panel_status IN ('DRAFT', 'APPROVED', 'EXPIRED', 'SUPERSEDED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_rp_case_one_main_panel
    ON rp_case_panels(case_id) WHERE panel_type = 'MAIN' AND panel_status <> 'SUPERSEDED';

CREATE TABLE IF NOT EXISTS rp_case_panel_entries (
    id BIGSERIAL PRIMARY KEY,
    panel_id UUID NOT NULL REFERENCES rp_case_panels(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    target_post_id BIGINT REFERENCES post_master(id),
    target_group_id BIGINT REFERENCES sanctioned_scale_groups(id),
    rank_no INTEGER NOT NULL,
    recommendation_status VARCHAR(30) NOT NULL DEFAULT 'RECOMMENDED',
    assessment_snapshot JSONB,
    CONSTRAINT ck_rp_panel_entry_target CHECK (target_post_id IS NOT NULL OR target_group_id IS NOT NULL),
    UNIQUE(panel_id, employee_id),
    UNIQUE(panel_id, rank_no)
);

CREATE TABLE IF NOT EXISTS rp_case_assessment_scores (
    id BIGSERIAL PRIMARY KEY,
    case_candidate_snapshot_id BIGINT NOT NULL REFERENCES rp_case_candidate_snapshots(id),
    component_code VARCHAR(50) NOT NULL,
    raw_score NUMERIC(8,2) NOT NULL,
    moderated_score NUMERIC(8,2),
    moderation_justification TEXT,
    recorded_by VARCHAR(100) NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_rp_score_moderation CHECK (moderated_score IS NULL OR moderation_justification IS NOT NULL),
    UNIQUE(case_candidate_snapshot_id, component_code)
);

INSERT INTO permissions(code, description) VALUES
    ('POST_RP_CASE_VIEW', 'View R&P cases, frozen snapshots, proceedings references, and panels.'),
    ('POST_RP_CASE_CREATE', 'Create and freeze an R&P case; does not permit recording or approval.'),
    ('POST_RP_CASE_RECORD', 'Record R&P case proceedings references and non-executive assessments.'),
    ('POST_RP_CASE_APPROVE', 'Approve and lock R&P panels; self-approval is prohibited.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions(role_code, permission_code) VALUES
    ('HR_MAKER_PERS', 'POST_RP_CASE_VIEW'), ('HR_MAKER_PERS', 'POST_RP_CASE_CREATE'),
    ('HR_ADMIN_PERS', 'POST_RP_CASE_VIEW'), ('HR_ADMIN_PERS', 'POST_RP_CASE_RECORD'),
    ('HR_ADMIN', 'POST_RP_CASE_VIEW'), ('HR_ADMIN', 'POST_RP_CASE_APPROVE'),
    ('AUDITOR', 'POST_RP_CASE_VIEW'), ('DIRECTOR', 'POST_RP_CASE_VIEW'), ('CMD', 'POST_RP_CASE_VIEW')
ON CONFLICT DO NOTHING;
