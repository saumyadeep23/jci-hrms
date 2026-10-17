-- POST-07: Employee Posting, Incumbency, Transfer, Promotion, Joining, and Release Workflow
--
-- Status: NOT YET APPLIED BY FLYWAY. Revise here before the deployment that runs it.
--
-- Introduces the movement-request maker/checker workflow for all posting types:
-- JOINING_POSTING, TRANSFER, PROMOTION, RELEASE, ADDITIONAL_CHARGE, ACTING, LOOK_AFTER.
-- V140-V144 are NOT modified.

-- ---------------------------------------------------------------- Vacancy status extension

-- Add APPROVED_PENDING to allow blocking a destination seat when a future-dated
-- substantive movement has been approved but is not yet in effect.
ALTER TABLE post_master DROP CONSTRAINT chk_post_master_vacancy_status;
ALTER TABLE post_master ADD CONSTRAINT chk_post_master_vacancy_status
    CHECK (vacancy_status IN ('VACANT','OCCUPIED','FROZEN','ABOLISHED','APPROVED_PENDING'));

-- ---------------------------------------------------------------- post_incumbency improvements

-- Drop legacy REGULAR-type partial indexes (REGULAR is not in the assignment_type CHECK;
-- these indexes are dead code from an earlier schema iteration).
DROP INDEX IF EXISTS uq_idx_single_regular_active_occupant;
DROP INDEX IF EXISTS uq_idx_single_regular_active_employee;

-- Enforce one active SUBSTANTIVE assignment per employee (mirror of the per-post constraint).
CREATE UNIQUE INDEX uq_post_incumbency_emp_substantive_active
    ON post_incumbency (employee_id)
    WHERE assignment_type = 'SUBSTANTIVE' AND is_active = true;

-- ---------------------------------------------------------------- Movement request table

CREATE TABLE post_movement_requests (
    id                    BIGSERIAL PRIMARY KEY,
    request_number        VARCHAR(30)  NOT NULL,
    movement_type         VARCHAR(20)  NOT NULL,
    status                VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',

    employee_id           BIGINT       NOT NULL REFERENCES employees (id),
    source_post_id        BIGINT       REFERENCES post_master (id),
    destination_post_id   BIGINT       REFERENCES post_master (id),

    -- Order details (required at submit time, may be null in DRAFT)
    effective_date        DATE,
    order_reference       VARCHAR(200),
    order_date            DATE,
    reason                TEXT,
    remarks               TEXT,

    -- Workflow identity
    submitted_by          VARCHAR(100),
    submitted_at          TIMESTAMPTZ,
    reviewed_by           VARCHAR(100),
    reviewed_at           TIMESTAMPTZ,
    review_remarks        TEXT,

    -- Optimistic locking
    version               BIGINT       NOT NULL DEFAULT 0,

    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_mvt_req_number         UNIQUE (request_number),
    CONSTRAINT ck_mvt_req_type           CHECK (movement_type IN ('JOINING_POSTING','TRANSFER','PROMOTION','RELEASE','ADDITIONAL_CHARGE','ACTING','LOOK_AFTER')),
    CONSTRAINT ck_mvt_req_status         CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','REJECTED','WITHDRAWN','EFFECTIVE','CANCELLED')),
    CONSTRAINT ck_mvt_req_no_self_approval CHECK (submitted_by IS NULL OR reviewed_by IS NULL OR submitted_by <> reviewed_by)
);

CREATE INDEX ix_mvt_req_employee    ON post_movement_requests (employee_id);
CREATE INDEX ix_mvt_req_src_post    ON post_movement_requests (source_post_id) WHERE source_post_id IS NOT NULL;
CREATE INDEX ix_mvt_req_dest_post   ON post_movement_requests (destination_post_id) WHERE destination_post_id IS NOT NULL;
CREATE INDEX ix_mvt_req_status      ON post_movement_requests (status);

-- One active (DRAFT, SUBMITTED, or APPROVED-but-not-yet-EFFECTIVE) substantive movement
-- request per employee.  ADDITIONAL_CHARGE / ACTING / LOOK_AFTER may stack independently.
CREATE UNIQUE INDEX uq_mvt_req_active_substantive_per_employee
    ON post_movement_requests (employee_id)
    WHERE status IN ('DRAFT','SUBMITTED','APPROVED')
      AND movement_type IN ('JOINING_POSTING','TRANSFER','PROMOTION','RELEASE');

-- ---------------------------------------------------------------- Link incumbency rows to their originating request

ALTER TABLE post_incumbency
    ADD COLUMN movement_request_id BIGINT REFERENCES post_movement_requests (id);

-- ---------------------------------------------------------------- Movement event / outbox table

CREATE TABLE post_movement_events (
    id              BIGSERIAL PRIMARY KEY,
    request_id      BIGINT       NOT NULL REFERENCES post_movement_requests (id),
    event_type      VARCHAR(20)  NOT NULL,
    employee_id     BIGINT       NOT NULL REFERENCES employees (id),
    source_post_id  BIGINT       REFERENCES post_master (id),
    dest_post_id    BIGINT       REFERENCES post_master (id),
    effective_date  DATE,
    actor           VARCHAR(100) NOT NULL,
    payload_json    TEXT,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at    TIMESTAMPTZ,
    retry_count     INT          NOT NULL DEFAULT 0,
    last_error      TEXT,

    CONSTRAINT ck_mvt_event_type CHECK (event_type IN ('DRAFTED','SUBMITTED','APPROVED','REJECTED','WITHDRAWN','EFFECTIVE','CANCELLED','BLOCKED'))
);

CREATE INDEX ix_mvt_event_request     ON post_movement_events (request_id);
CREATE INDEX ix_mvt_event_employee    ON post_movement_events (employee_id);
CREATE INDEX ix_mvt_event_unprocessed ON post_movement_events (created_at) WHERE processed_at IS NULL;

-- ---------------------------------------------------------------- Permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('POST_MOVEMENT_VIEW',
     'View movement requests, incumbency history, and seat occupancy timeline for sanctioned posts'),
    ('POST_MOVEMENT_SUBMIT',
     'Draft, submit, and withdraw a movement request (HR_ADMIN_PERS maker role; '
     'does not include approve/reject/cancel)'),
    ('POST_MOVEMENT_APPROVE',
     'Approve, reject, cancel, or activate a submitted movement request. '
     'Self-approval is blocked in service logic.')
ON CONFLICT (code) DO NOTHING;

-- ---------------------------------------------------------------- Role → permission grants

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'POST_MOVEMENT_VIEW'),
    ('HR_ADMIN_PERS', 'POST_MOVEMENT_SUBMIT'),
    ('HR_ADMIN',      'POST_MOVEMENT_VIEW'),
    ('HR_ADMIN',      'POST_MOVEMENT_APPROVE'),
    ('AUDITOR',       'POST_MOVEMENT_VIEW'),
    ('DIRECTOR',      'POST_MOVEMENT_VIEW'),
    ('CMD',           'POST_MOVEMENT_VIEW')
ON CONFLICT DO NOTHING;
