-- POST-06: DoPT Roster and Establishment Controls
--
-- Status: NOT YET APPLIED BY FLYWAY. Revise here before the deployment that runs it.
--
-- Adds effective-dated DoPT reservation-roster mapping workflow (maker/checker) and
-- establishment-strength reporting views. The LIAISON_OFFICER functional role is seeded
-- idempotently; no RBAC LIAISON_OFFICER role is created. V139-V143 are NOT modified.

-- ---------------------------------------------------------------- LIAISON_OFFICER functional role

-- Seeded idempotently. The role_code uniqueness constraint guards against duplicates.
-- No RBAC/HRMS role with this code is created; resolution is via FR assignment only.
INSERT INTO functional_role_master (role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation)
VALUES ('LIAISON_OFFICER', 'DoPT Liaison Officer (Roster Matters)', 'GOVERNANCE', FALSE, FALSE)
ON CONFLICT (role_code) DO NOTHING;

-- ---------------------------------------------------------------- Roster permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('POST_ROSTER_VIEW',
     'View the effective-dated DoPT roster register, mapping history, and Liaison Officer '
     'verification details for sanctioned posts'),

    ('POST_ROSTER_SUBMIT',
     'Draft, submit, and withdraw a DoPT roster mapping request for a sanctioned seat '
     '(HR_ADMIN_PERS maker role; does not include approve/reject)'),

    ('POST_ROSTER_APPROVE',
     'Approve or reject a submitted DoPT roster mapping request after verifying Liaison '
     'Officer evidence. Self-approval is blocked in service logic.')
ON CONFLICT (code) DO NOTHING;

-- ---------------------------------------------------------------- Role → permission grants

-- HR_ADMIN_PERS: maker
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'POST_ROSTER_VIEW'),
    ('HR_ADMIN_PERS', 'POST_ROSTER_SUBMIT')
ON CONFLICT DO NOTHING;

-- HR_ADMIN: checker
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'POST_ROSTER_VIEW'),
    ('HR_ADMIN', 'POST_ROSTER_APPROVE')
ON CONFLICT DO NOTHING;

-- AUDITOR: read-only
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR', 'POST_ROSTER_VIEW')
ON CONFLICT DO NOTHING;

-- DIRECTOR, CMD: read-only reports
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('DIRECTOR', 'POST_ROSTER_VIEW'),
    ('CMD', 'POST_ROSTER_VIEW')
ON CONFLICT DO NOTHING;

-- HR_ADMIN_EST and HR_MAKER_EST receive NO roster permission (per POST-03/P7 decision).

-- ---------------------------------------------------------------- Roster mapping request table

CREATE TABLE post_roster_mapping_requests (
    id                           BIGSERIAL PRIMARY KEY,
    request_number               VARCHAR(30)  NOT NULL,
    post_id                      BIGINT       NOT NULL REFERENCES post_master (id),

    -- DoPT roster attributes (required at submit time, may be null in DRAFT)
    roster_category              VARCHAR(10),
    roster_point_reference       VARCHAR(20),
    liaison_officer_reference    VARCHAR(200),
    liaison_officer_employee_id  BIGINT       REFERENCES employees (id),
    verified_on                  DATE,
    effective_from               DATE,
    source_order_reference       VARCHAR(200),
    source_order_date            DATE,
    remarks                      TEXT,

    -- Workflow
    status                       VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    submitted_by                 VARCHAR(100),
    submitted_at                 TIMESTAMPTZ,
    reviewed_by                  VARCHAR(100),
    reviewed_at                  TIMESTAMPTZ,
    review_remarks               TEXT,

    -- Optimistic locking
    version                      BIGINT       NOT NULL DEFAULT 0,

    created_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_roster_req_number         UNIQUE (request_number),
    CONSTRAINT ck_roster_req_status         CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','REJECTED','WITHDRAWN')),
    CONSTRAINT ck_roster_req_category       CHECK (roster_category IS NULL OR roster_category IN ('SC','ST','OBC','EWS','UR')),
    CONSTRAINT ck_roster_req_no_self_approval CHECK (submitted_by IS NULL OR reviewed_by IS NULL OR submitted_by <> reviewed_by)
);

CREATE INDEX ix_roster_req_post_id ON post_roster_mapping_requests (post_id);
CREATE INDEX ix_roster_req_status  ON post_roster_mapping_requests (status);

-- Only one active (pending) request per sanctioned seat: DRAFT or SUBMITTED.
-- APPROVED / REJECTED / WITHDRAWN are terminal and do not block a new request.
CREATE UNIQUE INDEX uq_roster_req_active_per_post
    ON post_roster_mapping_requests (post_id)
    WHERE status IN ('DRAFT','SUBMITTED');

-- ---------------------------------------------------------------- Approved roster mapping table

CREATE TABLE post_roster_mappings (
    id                           BIGSERIAL PRIMARY KEY,
    post_id                      BIGINT       NOT NULL REFERENCES post_master (id),
    request_id                   BIGINT       REFERENCES post_roster_mapping_requests (id),

    -- DoPT roster attributes (copied from request at approval time)
    roster_category              VARCHAR(10)  NOT NULL,
    roster_point_reference       VARCHAR(20)  NOT NULL,
    liaison_officer_reference    VARCHAR(200) NOT NULL,
    liaison_officer_employee_id  BIGINT       REFERENCES employees (id),
    verified_on                  DATE         NOT NULL,
    effective_from               DATE         NOT NULL,
    effective_to                 DATE,
    source_order_reference       VARCHAR(200) NOT NULL,
    source_order_date            DATE         NOT NULL,

    -- Approval identity
    approved_by                  VARCHAR(100) NOT NULL,
    approved_at                  TIMESTAMPTZ  NOT NULL,

    created_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at                   TIMESTAMPTZ,

    CONSTRAINT ck_roster_map_category   CHECK (roster_category IN ('SC','ST','OBC','EWS','UR')),
    CONSTRAINT ck_roster_map_date_range CHECK (effective_to IS NULL OR effective_to > effective_from)
);

CREATE INDEX ix_roster_map_post_id ON post_roster_mappings (post_id);

-- Only one active (non-deleted, open-ended) mapping per sanctioned seat.
-- Closing a mapping sets effective_to, which drops it out of this index.
CREATE UNIQUE INDEX uq_post_roster_mapping_current
    ON post_roster_mappings (post_id)
    WHERE effective_to IS NULL AND deleted_at IS NULL;

-- ---------------------------------------------------------------- Reporting views

-- Current roster register: one row per post with an active roster mapping.
CREATE OR REPLACE VIEW v_post_roster_current AS
SELECT
    pm.id                          AS post_id,
    pm.post_code,
    pm.post_number,
    pm.business_post_code,
    pm.legacy_post_code,
    pm.title                       AS post_title,
    d.name                         AS department_name,
    desig.title                    AS designation_name,
    pm.vacancy_status,
    rm.id                          AS mapping_id,
    rm.roster_category,
    rm.roster_point_reference,
    rm.liaison_officer_reference,
    rm.liaison_officer_employee_id,
    rm.verified_on,
    rm.effective_from,
    rm.source_order_reference,
    rm.source_order_date,
    rm.approved_by,
    rm.approved_at
FROM post_master pm
JOIN departments d     ON d.id = pm.department_id
JOIN designations desig ON desig.id = pm.designation_id
JOIN post_roster_mappings rm ON rm.post_id = pm.id
WHERE pm.deleted_at IS NULL
  AND rm.effective_to IS NULL
  AND rm.deleted_at IS NULL;

-- Establishment strength summary grouped by roster_category.
-- Assignable vacancy excludes FROZEN and ABOLISHED seats (no APPROVED_PENDING in current schema).
CREATE OR REPLACE VIEW v_post_establishment_summary AS
SELECT
    rm.roster_category,
    COUNT(pm.id)                                                                          AS sanctioned,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'OCCUPIED')                           AS occupied,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'VACANT')                             AS assignable_vacant,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'FROZEN')                             AS frozen,
    COUNT(pm.id) FILTER (WHERE pm.vacancy_status = 'ABOLISHED')                          AS abolished
FROM post_master pm
JOIN post_roster_mappings rm ON rm.post_id = pm.id
WHERE pm.deleted_at IS NULL
  AND rm.effective_to IS NULL
  AND rm.deleted_at IS NULL
GROUP BY rm.roster_category;
