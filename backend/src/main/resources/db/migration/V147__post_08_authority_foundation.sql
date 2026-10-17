-- POST-08: Post-Based Authority Foundation
--
-- Status: NOT YET APPLIED BY FLYWAY to the operational jcihrms database (still on V145;
-- V146 is also unapplied pending release approval). Revise here before the deployment that
-- runs it. This migration itself must not be applied to jcihrms without explicit release
-- approval, per the same gate recorded for V146.
--
-- Generic, effective-dated configuration of which SANCTIONED POST carries organisation-wide,
-- directorate, HoD, regional or DPC authority. The authority HOLDER is never stored here -
-- it is derived at read time from post_incumbency by PostAuthorityResolver. Liaison Officer
-- stays on the existing Functional Role / leave_authority_post_assignments mechanism and is
-- not touched by this migration.
--
-- Two tables, mirroring the POST-06/POST-07 maker-checker shape:
--   post_authority_configuration_requests  - maker-checker workflow rows (DRAFT..APPROVED)
--   post_authority_configuration           - the landed, effective-dated configuration,
--                                             created inside the approval transaction of a
--                                             CREATE request. A DEASSIGN request never
--                                             deletes a row here - it only end-dates it
--                                             (sets effective_to) inside its own approval
--                                             transaction.

-- ---------------------------------------------------------------- Permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('POST_AUTHORITY_VIEW',
     'View post-based authority configurations (HEAD_OF_ORGANISATION, DIRECTOR, HOD, '
     'REGIONAL_MANAGER, DPC_MANAGER), their request history, and the current authority '
     'resolution (holder derived from post_incumbency) for any configured scope'),

    ('POST_AUTHORITY_SUBMIT',
     'Draft, submit, and withdraw a post-based authority configuration or deassignment '
     'request (HR_ADMIN_PERS maker role; does not include approve/reject/return)'),

    ('POST_AUTHORITY_APPROVE',
     'Approve, reject, or return a submitted post-based authority configuration or '
     'deassignment request. Self-approval is blocked in service logic.')
ON CONFLICT (code) DO NOTHING;

-- ---------------------------------------------------------------- Role -> permission grants
-- Same maker/checker/read-only shape as POST_ROSTER_* (V144) and POST_MOVEMENT_* (V145).

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'POST_AUTHORITY_VIEW'),
    ('HR_ADMIN_PERS', 'POST_AUTHORITY_SUBMIT')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'POST_AUTHORITY_VIEW'),
    ('HR_ADMIN', 'POST_AUTHORITY_APPROVE')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR', 'POST_AUTHORITY_VIEW')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('DIRECTOR', 'POST_AUTHORITY_VIEW'),
    ('CMD', 'POST_AUTHORITY_VIEW')
ON CONFLICT DO NOTHING;

-- HR_ADMIN_EST and HR_MAKER_EST receive NO authority permission (same POST-03/P7 decision
-- as roster: establishment-side maker/checker roles do not touch Post Management workflows).

-- ---------------------------------------------------------------- Configuration request table

CREATE TABLE post_authority_configuration_requests (
    id                      BIGSERIAL PRIMARY KEY,
    request_number          VARCHAR(30)  NOT NULL,

    -- CREATE: configure a post as an authority for the given scope.
    -- DEASSIGN: end-date an existing post_authority_configuration row (target_configuration_id).
    request_type            VARCHAR(10)  NOT NULL DEFAULT 'CREATE',
    authority_type          VARCHAR(30)  NOT NULL,

    post_id                 BIGINT       NOT NULL REFERENCES post_master (id),
    -- FK to post_authority_configuration added below via ALTER TABLE, once that table
    -- exists - the two tables reference each other (request_id / deassigned_by_request_id
    -- on the other side) so one direction has to be deferred within this script.
    target_configuration_id BIGINT,

    -- Scope (exactly one of these three is populated, per authority_type - see
    -- ck_authority_req_scope below). HOD additionally requires hod_precedence.
    department_id           BIGINT       REFERENCES departments (id),
    regional_office_id      BIGINT       REFERENCES ro_master (id),
    dpc_id                  BIGINT       REFERENCES dpc_master (id),
    hod_precedence           INTEGER,

    -- CREATE: the new configuration's start date (and open end, until deassigned).
    -- DEASSIGN: the end date to apply to the target configuration's effective_to.
    effective_from           DATE,
    effective_to             DATE,

    source_reference         VARCHAR(200),
    remarks                  TEXT,

    -- Workflow
    status                   VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    submitted_by             VARCHAR(100),
    submitted_at             TIMESTAMPTZ,
    reviewed_by              VARCHAR(100),
    reviewed_at              TIMESTAMPTZ,
    review_remarks           TEXT,

    -- Optimistic locking
    version                  BIGINT       NOT NULL DEFAULT 0,

    created_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_authority_req_number UNIQUE (request_number),
    CONSTRAINT ck_authority_req_type CHECK (request_type IN ('CREATE', 'DEASSIGN')),
    CONSTRAINT ck_authority_req_status CHECK (
        status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RETURNED', 'WITHDRAWN')),
    CONSTRAINT ck_authority_req_authority_type CHECK (
        authority_type IN ('HEAD_OF_ORGANISATION', 'DIRECTOR', 'HOD', 'REGIONAL_MANAGER', 'DPC_MANAGER')),
    CONSTRAINT ck_authority_req_no_self_approval CHECK (
        submitted_by IS NULL OR reviewed_by IS NULL OR submitted_by <> reviewed_by),
    CONSTRAINT ck_authority_req_deassign_target CHECK (
        request_type <> 'DEASSIGN' OR status = 'DRAFT' OR target_configuration_id IS NOT NULL),

    -- Only the scope column(s) valid for the authority_type may be populated. NULL is always
    -- allowed (DRAFT rows fill these in only at submit time; enforced there in service logic).
    -- Not applied to DEASSIGN rows, whose scope is inherited from target_configuration_id.
    CONSTRAINT ck_authority_req_scope CHECK (
        request_type <> 'CREATE' OR (
            (authority_type <> 'HEAD_OF_ORGANISATION'
                OR (department_id IS NULL AND regional_office_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NULL))
        AND (authority_type <> 'DIRECTOR'
                OR (regional_office_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NULL))
        AND (authority_type <> 'HOD'
                OR (regional_office_id IS NULL AND dpc_id IS NULL))
        AND (authority_type <> 'REGIONAL_MANAGER'
                OR (department_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NULL))
        AND (authority_type <> 'DPC_MANAGER'
                OR (department_id IS NULL AND regional_office_id IS NULL AND hod_precedence IS NULL))
        )
    )
);

CREATE INDEX ix_authority_req_post_id ON post_authority_configuration_requests (post_id);
CREATE INDEX ix_authority_req_status  ON post_authority_configuration_requests (status);
CREATE INDEX ix_authority_req_target_configuration_id ON post_authority_configuration_requests (target_configuration_id);

-- Only one active (pending) request per (post, authority_type): DRAFT, SUBMITTED or RETURNED.
-- APPROVED / REJECTED / WITHDRAWN are terminal and do not block a new request.
CREATE UNIQUE INDEX uq_authority_req_active_per_post_type
    ON post_authority_configuration_requests (post_id, authority_type)
    WHERE status IN ('DRAFT', 'SUBMITTED', 'RETURNED');

-- ---------------------------------------------------------------- Landed configuration table

CREATE TABLE post_authority_configuration (
    id                          BIGSERIAL PRIMARY KEY,
    post_id                     BIGINT       NOT NULL REFERENCES post_master (id),
    authority_type              VARCHAR(30)  NOT NULL,

    department_id                BIGINT      REFERENCES departments (id),
    regional_office_id           BIGINT      REFERENCES ro_master (id),
    dpc_id                        BIGINT      REFERENCES dpc_master (id),
    hod_precedence                INTEGER,

    effective_from                DATE        NOT NULL,
    effective_to                  DATE,

    source_reference               VARCHAR(200) NOT NULL,
    remarks                        TEXT,

    request_id                     BIGINT      REFERENCES post_authority_configuration_requests (id),
    deassigned_by_request_id       BIGINT      REFERENCES post_authority_configuration_requests (id),

    approved_by                    VARCHAR(100) NOT NULL,
    approved_at                    TIMESTAMPTZ  NOT NULL,

    created_at                     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at                     TIMESTAMPTZ,

    CONSTRAINT ck_authority_config_type CHECK (
        authority_type IN ('HEAD_OF_ORGANISATION', 'DIRECTOR', 'HOD', 'REGIONAL_MANAGER', 'DPC_MANAGER')),
    CONSTRAINT ck_authority_config_date_range CHECK (effective_to IS NULL OR effective_to > effective_from),

    -- The landed row must be fully shaped for its authority_type: exactly the one relevant
    -- scope FK is populated (and required), the others are NULL. hod_precedence is required
    -- only for HOD.
    CONSTRAINT ck_authority_config_scope CHECK (
            (authority_type <> 'HEAD_OF_ORGANISATION'
                OR (department_id IS NULL AND regional_office_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NULL))
        AND (authority_type <> 'DIRECTOR'
                OR (department_id IS NOT NULL AND regional_office_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NULL))
        AND (authority_type <> 'HOD'
                OR (department_id IS NOT NULL AND regional_office_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NOT NULL))
        AND (authority_type <> 'REGIONAL_MANAGER'
                OR (regional_office_id IS NOT NULL AND department_id IS NULL AND dpc_id IS NULL AND hod_precedence IS NULL))
        AND (authority_type <> 'DPC_MANAGER'
                OR (dpc_id IS NOT NULL AND department_id IS NULL AND regional_office_id IS NULL AND hod_precedence IS NULL))
    )
);

CREATE INDEX ix_authority_config_post_id ON post_authority_configuration (post_id);
CREATE INDEX ix_authority_config_type ON post_authority_configuration (authority_type);
CREATE INDEX ix_authority_config_department_id ON post_authority_configuration (department_id);
CREATE INDEX ix_authority_config_regional_office_id ON post_authority_configuration (regional_office_id);
CREATE INDEX ix_authority_config_dpc_id ON post_authority_configuration (dpc_id);

-- HEAD_OF_ORGANISATION: at most one open-ended (current) configuration, organisation-wide.
CREATE UNIQUE INDEX uq_authority_config_ho_current
    ON post_authority_configuration (authority_type)
    WHERE authority_type = 'HEAD_OF_ORGANISATION' AND effective_to IS NULL AND deleted_at IS NULL;

-- DIRECTOR: at most one open-ended configuration per department (a Director's coverage of
-- several departments is represented as several rows - one per department - all pointing at
-- the same post_id; that is data, not a Java-side rule).
CREATE UNIQUE INDEX uq_authority_config_director_current
    ON post_authority_configuration (department_id)
    WHERE authority_type = 'DIRECTOR' AND effective_to IS NULL AND deleted_at IS NULL;

-- HOD: several eligible posts may be configured per department (each a separate row with its
-- own hod_precedence), but not two open-ended rows at the same precedence, and not the same
-- post twice for the same department.
CREATE UNIQUE INDEX uq_authority_config_hod_precedence
    ON post_authority_configuration (department_id, hod_precedence)
    WHERE authority_type = 'HOD' AND effective_to IS NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX uq_authority_config_hod_post_per_dept
    ON post_authority_configuration (department_id, post_id)
    WHERE authority_type = 'HOD' AND effective_to IS NULL AND deleted_at IS NULL;

-- REGIONAL_MANAGER: at most one open-ended configuration per regional office/region.
CREATE UNIQUE INDEX uq_authority_config_rm_current
    ON post_authority_configuration (regional_office_id)
    WHERE authority_type = 'REGIONAL_MANAGER' AND effective_to IS NULL AND deleted_at IS NULL;

-- DPC_MANAGER: at most one open-ended configuration per DPC.
CREATE UNIQUE INDEX uq_authority_config_dpcm_current
    ON post_authority_configuration (dpc_id)
    WHERE authority_type = 'DPC_MANAGER' AND effective_to IS NULL AND deleted_at IS NULL;

-- ---------------------------------------------------------------- Deferred cross-reference

ALTER TABLE post_authority_configuration_requests
    ADD CONSTRAINT fk_authority_req_target_configuration
    FOREIGN KEY (target_configuration_id) REFERENCES post_authority_configuration (id);
