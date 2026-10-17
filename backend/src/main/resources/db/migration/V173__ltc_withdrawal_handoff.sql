-- V173: LTC-7 Withdrawal/Cancellation + LTC-8 Post-Sanction Handoff
--
-- LTC-7: employee withdrawal (pre- and post-sanction), with approval workflow,
--   immutable sanction preservation, and entitlement restoration.
-- LTC-8: idempotent Service Book event recording and TA/DA sanction-reference handoff.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V173.
-- ============================================================================

-- ---- Extend ltc_applications status vocabulary ---------------------------

ALTER TABLE ltc_applications
    DROP CONSTRAINT ck_ltc_application_status;

ALTER TABLE ltc_applications
    ADD CONSTRAINT ck_ltc_application_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'UNDER_SCRUTINY', 'RETURNED',
        'RECOMMENDED', 'SANCTIONED', 'REJECTED',
        'WITHDRAWAL_REQUESTED', 'WITHDRAWN'
    ));

-- ---- Extend ltc_application_actions action_type vocabulary ---------------

ALTER TABLE ltc_application_actions
    DROP CONSTRAINT ck_ltc_action_type;

ALTER TABLE ltc_application_actions
    ADD CONSTRAINT ck_ltc_action_type CHECK (action_type IN (
        'SUBMIT', 'TAKE_UP_SCRUTINY', 'RETURN', 'RESUBMIT',
        'RECOMMEND', 'SANCTION', 'REJECT',
        'WITHDRAW_REQUEST', 'WITHDRAW_APPROVE', 'WITHDRAW_REJECT'
    ));

-- ---- New permissions -------------------------------------------------------

INSERT INTO permissions (code, description) VALUES
    ('LTC_APPLICATION_WITHDRAW',
     'Request withdrawal of a submitted or sanctioned LTC application (self-service).'),
    ('LTC_APPLICATION_WITHDRAW_APPROVE',
     'Approve or reject a post-sanction LTC withdrawal request (HR).')
ON CONFLICT (code) DO NOTHING;

-- Employee self-service: can request withdrawal of own applications
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('USER', 'LTC_APPLICATION_WITHDRAW')
ON CONFLICT DO NOTHING;

-- HR roles: can approve/reject withdrawal requests
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN',      'LTC_APPLICATION_WITHDRAW_APPROVE'),
    ('HR_ADMIN_PERS', 'LTC_APPLICATION_WITHDRAW_APPROVE')
ON CONFLICT DO NOTHING;

-- Read-only roles get visibility
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR',  'LTC_APPLICATION_VIEW'),
    ('DIRECTOR', 'LTC_APPLICATION_VIEW'),
    ('CMD',      'LTC_APPLICATION_VIEW')
ON CONFLICT DO NOTHING;

-- ---- LTC-7: Withdrawal requests table ------------------------------------
--
-- Tracks each withdrawal attempt. One PENDING row per application at a time.
-- Pre-sanction withdrawals are auto-approved (no pending row needed — application
-- goes directly to WITHDRAWN, but a record is still kept for audit trail).
-- Post-sanction withdrawals require HR approval.

CREATE SEQUENCE IF NOT EXISTS ltc_withdrawal_ref_seq START 1 INCREMENT 1;

CREATE TABLE ltc_withdrawals (
    id                              BIGSERIAL       PRIMARY KEY,

    -- Human-readable reference (e.g. "LTC-WD/2026/10/000001")
    withdrawal_ref                  VARCHAR(60),

    application_id                  BIGINT          NOT NULL
        REFERENCES ltc_applications(id) ON DELETE RESTRICT,

    employee_code                   VARCHAR(20)     NOT NULL,

    -- Set only for post-sanction withdrawals (captures which sanction record is affected)
    sanction_id                     BIGINT
        REFERENCES ltc_sanction_ledger(id) ON DELETE RESTRICT,

    -- Whether this was a post-sanction withdrawal (required HR approval)
    is_post_sanction                BOOLEAN         NOT NULL DEFAULT FALSE,

    -- Withdrawal lifecycle
    status                          VARCHAR(30)     NOT NULL DEFAULT 'PENDING_APPROVAL',

    -- Request details
    withdrawal_reason               TEXT            NOT NULL,
    requested_at                    TIMESTAMP       NOT NULL DEFAULT now(),
    requested_by_employee_id        BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,
    requested_by_employee_code      VARCHAR(20)     NOT NULL,

    -- HR review
    reviewed_at                     TIMESTAMP,
    reviewed_by_employee_id         BIGINT
        REFERENCES employees(id) ON DELETE RESTRICT,
    reviewed_by_employee_code       VARCHAR(20),
    review_remarks                  TEXT,

    -- Whether the entitlement was restored to AVAILABLE on approval
    entitlement_restored            BOOLEAN         NOT NULL DEFAULT FALSE,

    -- Unsafe reversal blocking reason (set when withdrawal approved but downstream active)
    downstream_block_reason         TEXT,

    -- Optimistic locking
    version                         BIGINT          NOT NULL DEFAULT 0,

    CONSTRAINT uq_ltc_withdrawal_ref
        UNIQUE (withdrawal_ref),
    CONSTRAINT ck_ltc_withdrawal_status CHECK (status IN (
        'PENDING_APPROVAL', 'APPROVED', 'REJECTED'
    ))
);

CREATE INDEX idx_ltc_withdrawal_application ON ltc_withdrawals (application_id);
CREATE INDEX idx_ltc_withdrawal_employee    ON ltc_withdrawals (employee_code);
CREATE INDEX idx_ltc_withdrawal_status      ON ltc_withdrawals (status);

-- ---- LTC-8: Service Book handoff tracking --------------------------------
--
-- One row per sanctioned application. Created in the same transaction as the
-- sanction, with status DONE (service book entry created inline). Idempotency
-- key prevents double-creation on retry.

CREATE TABLE ltc_service_book_handoff (
    id                          BIGSERIAL       PRIMARY KEY,

    sanction_id                 BIGINT          NOT NULL UNIQUE
        REFERENCES ltc_sanction_ledger(id) ON DELETE RESTRICT,

    application_id              BIGINT          NOT NULL
        REFERENCES ltc_applications(id) ON DELETE RESTRICT,

    employee_id                 BIGINT          NOT NULL
        REFERENCES employees(id) ON DELETE RESTRICT,

    employee_code               VARCHAR(20)     NOT NULL,

    -- FK to the employee_service_book row created for this sanction
    service_book_event_id       BIGINT
        REFERENCES employee_service_book(id) ON DELETE RESTRICT,

    -- Handoff tracking
    handoff_status              VARCHAR(20)     NOT NULL DEFAULT 'PENDING',

    failure_reason              TEXT,

    -- Captured sanction context (for audit / retry)
    ltc_event_date              DATE            NOT NULL,
    ltc_sanction_reference      VARCHAR(60)     NOT NULL,
    ltc_type                    VARCHAR(30)     NOT NULL,
    block_start_year            INTEGER,
    block_end_year              INTEGER,
    sub_block_start_year        INTEGER,
    sub_block_end_year          INTEGER,
    is_carry_forward            BOOLEAN         NOT NULL DEFAULT FALSE,

    created_at                  TIMESTAMP       NOT NULL DEFAULT now(),
    last_attempted_at           TIMESTAMP,

    idempotency_key             VARCHAR(120)    NOT NULL UNIQUE,

    CONSTRAINT ck_ltc_sbh_status CHECK (handoff_status IN (
        'PENDING', 'DONE', 'FAILED'
    ))
);

CREATE INDEX idx_ltc_sbh_application ON ltc_service_book_handoff (application_id);
CREATE INDEX idx_ltc_sbh_employee    ON ltc_service_book_handoff (employee_id);
CREATE INDEX idx_ltc_sbh_status      ON ltc_service_book_handoff (handoff_status);

-- ---- LTC-8: TA/DA handoff table ------------------------------------------
--
-- One row per sanctioned application. Created in the same transaction as the
-- sanction. TA/DA module queries PENDING rows to create claims. LTC never
-- creates or modifies claims — this is only the handoff reference.

CREATE TABLE ltc_tada_handoff (
    id                          BIGSERIAL       PRIMARY KEY,

    sanction_id                 BIGINT          NOT NULL UNIQUE
        REFERENCES ltc_sanction_ledger(id) ON DELETE RESTRICT,

    application_id              BIGINT          NOT NULL
        REFERENCES ltc_applications(id) ON DELETE RESTRICT,

    employee_code               VARCHAR(20)     NOT NULL,

    -- Immutable sanction reference passed to TA/DA claims module
    sanction_reference          VARCHAR(60)     NOT NULL,
    ta_entitlement_class        VARCHAR(20),
    da_entitlement_days         INTEGER,
    journey_start_date          DATE,
    journey_end_date            DATE,
    journey_from                VARCHAR(300),
    journey_to                  VARCHAR(300),
    travellers_snapshot         JSONB,
    alms_leave_type             VARCHAR(60),
    alms_leave_days             INTEGER,
    entitlement_type            VARCHAR(30)     NOT NULL,
    block_start_year            INTEGER,
    block_end_year              INTEGER,
    is_fresh_recruit            BOOLEAN         NOT NULL DEFAULT FALSE,

    -- Handoff lifecycle
    handoff_status              VARCHAR(20)     NOT NULL DEFAULT 'PENDING',
    failure_reason              TEXT,
    acknowledged_at             TIMESTAMP,

    -- Cancellation tracking (set when a withdrawal is approved; TA/DA picks this up)
    cancellation_status         VARCHAR(30),

    created_at                  TIMESTAMP       NOT NULL DEFAULT now(),

    idempotency_key             VARCHAR(120)    NOT NULL UNIQUE,

    CONSTRAINT ck_ltc_tada_status CHECK (handoff_status IN (
        'PENDING', 'SENT', 'ACKNOWLEDGED', 'FAILED'
    )),
    CONSTRAINT ck_ltc_tada_cancellation CHECK (cancellation_status IS NULL OR cancellation_status IN (
        'CANCELLATION_REQUESTED', 'CANCELLATION_PROPAGATED'
    ))
);

CREATE INDEX idx_ltc_tada_application ON ltc_tada_handoff (application_id);
CREATE INDEX idx_ltc_tada_employee    ON ltc_tada_handoff (employee_code);
CREATE INDEX idx_ltc_tada_status      ON ltc_tada_handoff (handoff_status);
