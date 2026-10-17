-- Post Management R6: Recruitment & Promotion Rules Foundation
--
-- Status: NOT YET APPLIED BY FLYWAY to the operational jcihrms database.
-- This migration must not be applied to jcihrms without explicit release approval.
--
-- Purpose:
--   Defines the approved-promotion-path configuration: which sanctioned group an
--   employee at a given grade may be promoted to, under what conditions, and which
--   target grade scales are explicitly permitted.  This is pure configuration — no
--   promotion transaction is created, no incumbency row is touched, no payroll /
--   leave / APAR / attendance routing is changed.
--
-- Key invariants enforced at the database level:
--   1. IN_SITU rule: feeder_group_id MUST equal target_group_id.
--   2. No overlapping approved effective-date intervals for the same
--      (feeder_group_id, target_group_id) promotion path (EXCLUDE GIST).
--   3. At most one SUBMITTED request per target rule set (partial unique index).
--   4. Self-approval prevented via CHECK on (submitted_by, reviewed_by).
--
-- Invariants enforced at the service layer (see RpRuleSetService):
--   5. Feeder scales must belong to the feeder group's grade-scale set.
--   6. Target scales must belong to the target group's grade-scale set.
--   7. One-step rule: if feeder scale is at hierarchy_level H and the target group
--      contains a grade at H+1, the target scales may not include any grade above H+1
--      (prevents E0 → E2 skip when E1 exists in the target group).
--   8. Scope exclusivity: at most one of (department_id, ro_id, dpc_id) is set.

-- ---------------------------------------------------------------- Permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('POST_RP_VIEW',
     'View R&P promotion rule sets, requests, and read-only path-preview diagnostics.'),
    ('POST_RP_SUBMIT',
     'Draft and submit an R&P rule set configuration request (CREATE_RULE, AMEND_RULE, '
     'ACTIVATE_RULE, DEACTIVATE_RULE).  Does not include approve/reject.'),
    ('POST_RP_APPROVE',
     'Approve, reject, or return an R&P rule set request.  '
     'Self-approval is blocked in service logic.')
ON CONFLICT (code) DO NOTHING;

-- Role grants (same shape as POST_ESTABLISHMENT_* from V153)

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'POST_RP_VIEW'),
    ('HR_ADMIN_PERS', 'POST_RP_SUBMIT')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'POST_RP_VIEW'),
    ('HR_ADMIN', 'POST_RP_APPROVE')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR', 'POST_RP_VIEW'),
    ('DIRECTOR', 'POST_RP_VIEW'),
    ('CMD',      'POST_RP_VIEW')
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------- Approved rule set table

CREATE TABLE post_rp_promotion_rule_sets (
    id                BIGSERIAL     PRIMARY KEY,

    -- Human-readable immutable identity once approved
    rule_set_code     VARCHAR(30)   NOT NULL,
    title             VARCHAR(200)  NOT NULL,

    -- Functional scope — cadre is always required; at most one of
    -- (department_id, ro_id, dpc_id) may be set (org-wide if all null).
    cadre             VARCHAR(20)   NOT NULL,
    department_id     BIGINT        REFERENCES departments (id),
    ro_id             BIGINT        REFERENCES ro_master (id),
    dpc_id            BIGINT        REFERENCES dpc_master (id),

    -- Promotion path — both group refs are non-nullable and enforced to
    -- be equal when promotion_mode = 'IN_SITU'.
    feeder_group_id   BIGINT        NOT NULL REFERENCES sanctioned_scale_groups (id),
    target_group_id   BIGINT        NOT NULL REFERENCES sanctioned_scale_groups (id),
    promotion_mode    VARCHAR(12)   NOT NULL,

    -- Effective-date interval; effective_to NULL means the rule is open-ended.
    effective_from    DATE          NOT NULL,
    effective_to      DATE,

    -- Traceability
    source_reference  VARCHAR(200)  NOT NULL,
    remarks           TEXT,

    status            VARCHAR(12)   NOT NULL DEFAULT 'ACTIVE',

    -- Optimistic locking
    version           BIGINT        NOT NULL DEFAULT 0,

    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    deleted_at        TIMESTAMPTZ,

    CONSTRAINT uq_rp_rule_set_code          UNIQUE (rule_set_code),
    CONSTRAINT ck_rp_rule_set_cadre         CHECK (cadre IN ('BOARD', 'EXECUTIVE', 'STAFF')),
    CONSTRAINT ck_rp_rule_set_mode          CHECK (promotion_mode IN ('IN_SITU', 'CROSS_GROUP')),
    CONSTRAINT ck_rp_rule_set_status        CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_rp_insitu_same_group      CHECK (promotion_mode <> 'IN_SITU' OR feeder_group_id = target_group_id),
    CONSTRAINT ck_rp_effective_interval     CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT ck_rp_scope_exclusivity      CHECK (
        (CASE WHEN department_id IS NOT NULL THEN 1 ELSE 0 END +
         CASE WHEN ro_id         IS NOT NULL THEN 1 ELSE 0 END +
         CASE WHEN dpc_id        IS NOT NULL THEN 1 ELSE 0 END) <= 1
    )
);

CREATE INDEX ix_rp_rule_feeder_group  ON post_rp_promotion_rule_sets (feeder_group_id);
CREATE INDEX ix_rp_rule_target_group  ON post_rp_promotion_rule_sets (target_group_id);
CREATE INDEX ix_rp_rule_status        ON post_rp_promotion_rule_sets (status);
CREATE INDEX ix_rp_rule_cadre         ON post_rp_promotion_rule_sets (cadre);
CREATE INDEX ix_rp_rule_effective     ON post_rp_promotion_rule_sets (feeder_group_id, effective_from);

-- Prevent overlapping ACTIVE effective-date intervals for the same promotion path AND
-- organisational scope. NULL is a real "organisation-wide" scope, not a wildcard:
-- COALESCE(..., 0) gives it a stable, NULL-safe key (all real FK identifiers are positive).
CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE post_rp_promotion_rule_sets
    ADD CONSTRAINT ex_rp_no_overlapping_active_paths
    EXCLUDE USING gist (
        feeder_group_id WITH =,
        target_group_id WITH =,
        (COALESCE(department_id, 0)) WITH =,
        (COALESCE(ro_id, 0)) WITH =,
        (COALESCE(dpc_id, 0)) WITH =,
        daterange(effective_from,
                  COALESCE(effective_to + INTERVAL '1 day', 'infinity'::date)::date,
                  '[)') WITH &&
    ) WHERE (status = 'ACTIVE' AND deleted_at IS NULL);

-- ---------------------------------------------------------------- Feeder grade scales (approved)

CREATE TABLE post_rp_rule_set_feeder_scales (
    rule_set_id    BIGINT NOT NULL REFERENCES post_rp_promotion_rule_sets (id),
    grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master (id),
    PRIMARY KEY (rule_set_id, grade_scale_id)
);

CREATE INDEX ix_rp_feeder_scales_rule ON post_rp_rule_set_feeder_scales (rule_set_id);

-- ---------------------------------------------------------------- Target grade scales (approved)

CREATE TABLE post_rp_rule_set_target_scales (
    rule_set_id    BIGINT NOT NULL REFERENCES post_rp_promotion_rule_sets (id),
    grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master (id),
    PRIMARY KEY (rule_set_id, grade_scale_id)
);

CREATE INDEX ix_rp_target_scales_rule ON post_rp_rule_set_target_scales (rule_set_id);

-- ---------------------------------------------------------------- Maker-checker request table

CREATE TABLE post_rp_rule_set_requests (
    id                       BIGSERIAL     PRIMARY KEY,
    request_number           VARCHAR(30)   NOT NULL,

    -- CREATE_RULE, AMEND_RULE, ACTIVATE_RULE, DEACTIVATE_RULE
    request_type             VARCHAR(15)   NOT NULL,

    -- null for CREATE_RULE; references the rule set being modified.
    target_rule_set_id       BIGINT        REFERENCES post_rp_promotion_rule_sets (id),

    -- All proposed_* columns carry the intended state after approval.
    proposed_rule_set_code   VARCHAR(30),
    proposed_title           VARCHAR(200),
    proposed_cadre           VARCHAR(20),
    proposed_department_id   BIGINT        REFERENCES departments (id),
    proposed_ro_id           BIGINT        REFERENCES ro_master (id),
    proposed_dpc_id          BIGINT        REFERENCES dpc_master (id),
    proposed_feeder_group_id BIGINT        REFERENCES sanctioned_scale_groups (id),
    proposed_target_group_id BIGINT        REFERENCES sanctioned_scale_groups (id),
    proposed_promotion_mode  VARCHAR(12),
    proposed_effective_from  DATE,
    proposed_effective_to    DATE,
    proposed_source_reference VARCHAR(200),
    proposed_remarks         TEXT,

    -- Workflow fields
    status                   VARCHAR(12)   NOT NULL DEFAULT 'SUBMITTED',
    submitted_by             VARCHAR(100),
    submitted_at             TIMESTAMPTZ,
    reviewed_by              VARCHAR(100),
    reviewed_at              TIMESTAMPTZ,
    review_remarks           TEXT,

    version                  BIGINT        NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT uq_rp_req_number        UNIQUE (request_number),
    CONSTRAINT ck_rp_req_type          CHECK (request_type IN (
        'CREATE_RULE', 'AMEND_RULE', 'ACTIVATE_RULE', 'DEACTIVATE_RULE')),
    CONSTRAINT ck_rp_req_status        CHECK (status IN (
        'SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN', 'RETURNED')),
    CONSTRAINT ck_rp_req_no_self_approval CHECK (
        submitted_by IS NULL OR reviewed_by IS NULL OR submitted_by <> reviewed_by)
);

CREATE INDEX ix_rp_req_status            ON post_rp_rule_set_requests (status);
CREATE INDEX ix_rp_req_target_rule       ON post_rp_rule_set_requests (target_rule_set_id);
CREATE INDEX ix_rp_req_submitted_by      ON post_rp_rule_set_requests (submitted_by);

-- At most one SUBMITTED request per target rule set at any time.
-- CREATE_RULE requests (target_rule_set_id IS NULL) are not limited.
CREATE UNIQUE INDEX uq_rp_req_one_active_per_target
    ON post_rp_rule_set_requests (target_rule_set_id)
    WHERE target_rule_set_id IS NOT NULL AND status = 'SUBMITTED';

-- ---------------------------------------------------------------- Proposed feeder/target scales for a request

CREATE TABLE post_rp_rule_set_req_feeder_scales (
    request_id     BIGINT NOT NULL REFERENCES post_rp_rule_set_requests (id),
    grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master (id),
    PRIMARY KEY (request_id, grade_scale_id)
);

CREATE TABLE post_rp_rule_set_req_target_scales (
    request_id     BIGINT NOT NULL REFERENCES post_rp_rule_set_requests (id),
    grade_scale_id BIGINT NOT NULL REFERENCES grade_scale_master (id),
    PRIMARY KEY (request_id, grade_scale_id)
);

-- ---------------------------------------------------------------- R&P workflow audit trail

CREATE TABLE post_rp_audit_event (
    id             BIGSERIAL     PRIMARY KEY,
    event_type     VARCHAR(50)   NOT NULL,

    -- The approved rule set this event relates to (nullable for CREATE before approval).
    rule_set_id    BIGINT        REFERENCES post_rp_promotion_rule_sets (id),
    rule_set_code  VARCHAR(30),

    event_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    actor          VARCHAR(100),
    request_ref    VARCHAR(50),
    before_state   TEXT,
    after_state    TEXT,
    remarks        TEXT,

    CONSTRAINT ck_rp_audit_event_type CHECK (event_type IN (
        'RP_RULE_APPROVED',
        'RP_RULE_AMENDED',
        'RP_RULE_ACTIVATED',
        'RP_RULE_DEACTIVATED',
        'RP_REQUEST_REJECTED',
        'RP_REQUEST_RETURNED',
        'RP_REQUEST_WITHDRAWN'
    ))
);

CREATE INDEX ix_rp_audit_rule_set ON post_rp_audit_event (rule_set_id);
CREATE INDEX ix_rp_audit_event_at ON post_rp_audit_event (event_at DESC);
