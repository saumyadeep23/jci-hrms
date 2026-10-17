-- Post Management R4: Post Establishment — Sanctioned Scale Group Foundation
--
-- Status: NOT YET APPLIED BY FLYWAY to the operational jcihrms database.
-- This migration must not be applied to jcihrms without explicit release approval.
--
-- Three new permissions gate the entire sanctioned-strength workflow.
-- Two core tables store the approved groups and their affiliated grade scales /
-- allowed designation combinations.  Two request tables provide the maker-checker
-- workflow; they carry proposed changes until the checker approves.
--
-- Design contract:
--   - A "sanctioned scale group" is an HR-policy concept: the organisation's
--     approved (sanctioned) number of posts for a given cadre/scope that spans
--     one or more grade scales.
--   - The group defines TOTAL approved capacity only.  Individual PostMaster seats
--     are NOT linked to the group until Release 5.  No authoritative vacancy count
--     is exposed in this release.
--   - All amounts are non-negative integers.
--   - Scope: exactly one of (department_id, ro_id, dpc_id) is non-null, or all are
--     null for org-wide groups (HOO/CMD level).  Enforced by service logic at
--     submit-time; the CHECK here is additive.
--   - Group codes are immutable once approved.

-- ---------------------------------------------------------------- Permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('POST_ESTABLISHMENT_VIEW',
     'View sanctioned scale groups, their grade-scale memberships, allowed '
     'designation combinations, and the full sanctioned-strength request history.'),

    ('POST_ESTABLISHMENT_SUBMIT',
     'Draft and submit a sanctioned-strength request (CREATE_GROUP, AMEND_GROUP, '
     'ACTIVATE_GROUP, DEACTIVATE_GROUP).  Does not include approve/reject.'),

    ('POST_ESTABLISHMENT_APPROVE',
     'Approve or reject a submitted sanctioned-strength request.  '
     'Self-approval is blocked in service logic.')
ON CONFLICT (code) DO NOTHING;

-- ---------------------------------------------------------------- Role -> permission grants
-- Same maker/checker/read-only shape as POST_AUTHORITY_* (V147).

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'POST_ESTABLISHMENT_VIEW'),
    ('HR_ADMIN_PERS', 'POST_ESTABLISHMENT_SUBMIT')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'POST_ESTABLISHMENT_VIEW'),
    ('HR_ADMIN', 'POST_ESTABLISHMENT_APPROVE')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR', 'POST_ESTABLISHMENT_VIEW')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('DIRECTOR', 'POST_ESTABLISHMENT_VIEW'),
    ('CMD',      'POST_ESTABLISHMENT_VIEW')
ON CONFLICT DO NOTHING;

-- HR_ADMIN_EST and HR_MAKER_EST do NOT receive POST_ESTABLISHMENT_* by design:
-- the sanctioned-strength workflow sits in Post Management, not the
-- establishment-side maker/checker scope.

-- ---------------------------------------------------------------- Approved group table

CREATE TABLE sanctioned_scale_groups (
    id                  BIGSERIAL       PRIMARY KEY,
    group_code          VARCHAR(30)     NOT NULL,
    title               VARCHAR(200)    NOT NULL,

    cadre               VARCHAR(20)     NOT NULL,

    -- Scope: at most one of these is populated (org-wide if all null).
    department_id       BIGINT          REFERENCES departments (id),
    ro_id               BIGINT          REFERENCES ro_master (id),
    dpc_id              BIGINT          REFERENCES dpc_master (id),

    -- The approved capacity at the time of the most-recent approval.
    sanctioned_number   INT             NOT NULL,

    effective_from      DATE            NOT NULL,

    -- Source order / circular / government sanction reference.
    source_reference    VARCHAR(200)    NOT NULL,
    remarks             TEXT,

    status              VARCHAR(10)     NOT NULL DEFAULT 'ACTIVE',

    -- Optimistic locking for concurrent approve/amend guard.
    version             BIGINT          NOT NULL DEFAULT 0,

    created_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,

    CONSTRAINT uq_sanctioned_group_code    UNIQUE (group_code),
    CONSTRAINT ck_sanctioned_group_cadre   CHECK (cadre IN ('BOARD', 'EXECUTIVE', 'STAFF')),
    CONSTRAINT ck_sanctioned_group_status  CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_sanctioned_group_count   CHECK (sanctioned_number >= 0),
    CONSTRAINT ck_sanctioned_group_scope   CHECK (
        (CASE WHEN department_id IS NOT NULL THEN 1 ELSE 0 END +
         CASE WHEN ro_id         IS NOT NULL THEN 1 ELSE 0 END +
         CASE WHEN dpc_id        IS NOT NULL THEN 1 ELSE 0 END) <= 1
    )
);

CREATE INDEX ix_sanctioned_groups_cadre   ON sanctioned_scale_groups (cadre);
CREATE INDEX ix_sanctioned_groups_status  ON sanctioned_scale_groups (status);
CREATE INDEX ix_sanctioned_groups_dept    ON sanctioned_scale_groups (department_id);
CREATE INDEX ix_sanctioned_groups_ro      ON sanctioned_scale_groups (ro_id);
CREATE INDEX ix_sanctioned_groups_dpc     ON sanctioned_scale_groups (dpc_id);

-- ---------------------------------------------------------------- Grade scale membership

CREATE TABLE sanctioned_scale_group_grade_scales (
    id              BIGSERIAL   PRIMARY KEY,
    group_id        BIGINT      NOT NULL REFERENCES sanctioned_scale_groups (id),
    grade_scale_id  BIGINT      NOT NULL REFERENCES grade_scale_master (id),
    CONSTRAINT uq_ssg_grade_scale UNIQUE (group_id, grade_scale_id)
);

CREATE INDEX ix_ssg_grade_scales_group ON sanctioned_scale_group_grade_scales (group_id);

-- ---------------------------------------------------------------- Permitted designation+scale combinations

CREATE TABLE sanctioned_scale_group_allowed_combinations (
    id              BIGSERIAL   PRIMARY KEY,
    group_id        BIGINT      NOT NULL REFERENCES sanctioned_scale_groups (id),
    designation_id  BIGINT      NOT NULL REFERENCES designations (id),
    grade_scale_id  BIGINT      NOT NULL REFERENCES grade_scale_master (id),
    CONSTRAINT uq_ssg_combination UNIQUE (group_id, designation_id, grade_scale_id)
);

CREATE INDEX ix_ssg_combinations_group ON sanctioned_scale_group_allowed_combinations (group_id);

-- ---------------------------------------------------------------- Request (maker-checker) table

CREATE TABLE sanctioned_scale_group_requests (
    id                          BIGSERIAL       PRIMARY KEY,
    request_number              VARCHAR(30)     NOT NULL,

    -- CREATE_GROUP, AMEND_GROUP, ACTIVATE_GROUP, DEACTIVATE_GROUP
    request_type                VARCHAR(20)     NOT NULL,

    -- null for CREATE_GROUP; points to the group being amended/activated/deactivated.
    target_group_id             BIGINT          REFERENCES sanctioned_scale_groups (id),

    -- All proposed_* fields are the intended state after approval.
    -- Only the fields relevant to the request_type need to be populated.
    proposed_group_code         VARCHAR(30),
    proposed_title              VARCHAR(200),
    proposed_cadre              VARCHAR(20),
    proposed_department_id      BIGINT          REFERENCES departments (id),
    proposed_ro_id              BIGINT          REFERENCES ro_master (id),
    proposed_dpc_id             BIGINT          REFERENCES dpc_master (id),
    proposed_sanctioned_number  INT,
    proposed_effective_from     DATE,
    proposed_source_reference   VARCHAR(200),
    proposed_remarks            TEXT,

    -- Workflow
    status                      VARCHAR(12)     NOT NULL DEFAULT 'SUBMITTED',
    submitted_by                VARCHAR(100),
    submitted_at                TIMESTAMPTZ,
    reviewed_by                 VARCHAR(100),
    reviewed_at                 TIMESTAMPTZ,
    review_remarks              TEXT,

    -- Optimistic locking
    version                     BIGINT          NOT NULL DEFAULT 0,

    created_at                  TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT uq_ssg_req_number UNIQUE (request_number),
    CONSTRAINT ck_ssg_req_type   CHECK (request_type IN ('CREATE_GROUP', 'AMEND_GROUP', 'ACTIVATE_GROUP', 'DEACTIVATE_GROUP')),
    CONSTRAINT ck_ssg_req_status CHECK (status IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_ssg_req_count  CHECK (proposed_sanctioned_number IS NULL OR proposed_sanctioned_number >= 0),
    CONSTRAINT ck_ssg_req_no_self_approval CHECK (
        submitted_by IS NULL OR reviewed_by IS NULL OR submitted_by <> reviewed_by)
);

CREATE INDEX ix_ssg_req_status          ON sanctioned_scale_group_requests (status);
CREATE INDEX ix_ssg_req_target_group    ON sanctioned_scale_group_requests (target_group_id);
CREATE INDEX ix_ssg_req_submitted_by    ON sanctioned_scale_group_requests (submitted_by);

-- Only one active (submitted) request per target group at a time.
-- CREATE_GROUP requests (target_group_id IS NULL) are not limited.
CREATE UNIQUE INDEX uq_ssg_req_one_active_per_group
    ON sanctioned_scale_group_requests (target_group_id)
    WHERE target_group_id IS NOT NULL AND status = 'SUBMITTED';

-- ---------------------------------------------------------------- Proposed grade scales for a request

CREATE TABLE sanctioned_scale_group_request_grade_scales (
    request_id      BIGINT  NOT NULL REFERENCES sanctioned_scale_group_requests (id),
    grade_scale_id  BIGINT  NOT NULL REFERENCES grade_scale_master (id),
    PRIMARY KEY (request_id, grade_scale_id)
);

-- ---------------------------------------------------------------- Proposed combinations for a request

CREATE TABLE sanctioned_scale_group_request_combinations (
    id              BIGSERIAL   PRIMARY KEY,
    request_id      BIGINT      NOT NULL REFERENCES sanctioned_scale_group_requests (id),
    designation_id  BIGINT      NOT NULL REFERENCES designations (id),
    grade_scale_id  BIGINT      NOT NULL REFERENCES grade_scale_master (id),
    CONSTRAINT uq_ssg_req_combination UNIQUE (request_id, designation_id, grade_scale_id)
);

CREATE INDEX ix_ssg_req_combos_request ON sanctioned_scale_group_request_combinations (request_id);
