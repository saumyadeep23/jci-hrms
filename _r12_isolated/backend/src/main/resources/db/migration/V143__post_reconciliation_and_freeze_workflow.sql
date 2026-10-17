-- POST-04: Reconciliation Change Request and FROZEN Post Workflow
-- Lifecycle: DRAFT → SUBMITTED → HOLD_APPROVED → CLEARANCE_SUBMITTED → CLEARED
--                              ↘ HOLD_REJECTED
--                                              ↘ (back to HOLD_APPROVED on clearance reject)
--            DRAFT/SUBMITTED → WITHDRAWN
--
-- Security contract (enforced in Java, enforced here as DB constraints):
--   Maker  = HR_ADMIN_PERS   (POST_REQUEST_SUBMIT / POST_REQUEST_WITHDRAW)
--   Checker = HR_ADMIN       (POST_REQUEST_APPROVE + POST_FREEZE / POST_UNFREEZE)
--   No self-approval; DB triggers are not used — Java service is the primary guard.
--
-- Notification failure must NOT roll back an approved hold or clearance; the outbox
-- row is written in the same transaction but failure to fan-out is handled by retry.

-- ----------------------------------------------------------------
-- 1. Active reconciliation link on post_master
-- ----------------------------------------------------------------
-- Nullable; set to the request id when a hold is HOLD_APPROVED, cleared on CLEARED.
-- FK deferred so the insert order (post_reconciliation_requests first, then
-- post_master update) does not require two-phase SQL in the same transaction.
ALTER TABLE post_master
    ADD COLUMN IF NOT EXISTS active_reconciliation_request_id BIGINT;

-- ----------------------------------------------------------------
-- 2. Main reconciliation request table
-- ----------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_reconciliation_requests (
    id                           BIGSERIAL     PRIMARY KEY,

    -- Business request number CR-RECON-YYYY-######; unique, never reused.
    request_number               VARCHAR(30)   NOT NULL UNIQUE,

    -- The one sanctioned seat this request targets.
    target_post_id               BIGINT        NOT NULL REFERENCES post_master (id),

    -- Lifecycle state machine.
    status                       VARCHAR(30)   NOT NULL DEFAULT 'DRAFT',

    -- Mandatory hold submission data (populated on SUBMITTED transition).
    discrepancy_summary          TEXT,
    source_doc_refs              TEXT,
    requested_effective_date     DATE,
    freeze_reason                VARCHAR(50)   NOT NULL DEFAULT 'UNDER_AUDIT_REVIEW',

    -- Clearance submission data (populated on CLEARANCE_SUBMITTED transition).
    clearance_reference          VARCHAR(200),
    clearance_order_date         DATE,
    approved_correction_details  TEXT,

    -- Maker identity.
    submitted_by                 VARCHAR(100),
    submitted_at                 TIMESTAMPTZ,

    -- Checker hold decision.
    hold_reviewed_by             VARCHAR(100),
    hold_reviewed_at             TIMESTAMPTZ,
    hold_review_remarks          TEXT,

    -- Clearance submission (maker again).
    clearance_submitted_by       VARCHAR(100),
    clearance_submitted_at       TIMESTAMPTZ,

    -- Checker clearance decision.
    clearance_reviewed_by        VARCHAR(100),
    clearance_reviewed_at        TIMESTAMPTZ,
    clearance_review_remarks     TEXT,

    -- Optimistic-lock version.
    version                      BIGINT        NOT NULL DEFAULT 0,

    created_at                   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at                   TIMESTAMPTZ   NOT NULL DEFAULT now(),

    CONSTRAINT ck_prr_status CHECK (
        status IN (
            'DRAFT', 'SUBMITTED', 'HOLD_APPROVED', 'HOLD_REJECTED',
            'CLEARANCE_SUBMITTED', 'CLEARED', 'WITHDRAWN'
        )
    ),
    CONSTRAINT ck_prr_freeze_reason CHECK (freeze_reason = 'UNDER_AUDIT_REVIEW')
);

-- One active hold per sanctioned seat at any moment.
-- DRAFT is excluded (not yet submitted, no freeze effect).
-- HOLD_REJECTED / CLEARED / WITHDRAWN are terminal (no active hold).
CREATE UNIQUE INDEX IF NOT EXISTS uq_prr_one_active_hold_per_post
    ON post_reconciliation_requests (target_post_id)
    WHERE status IN ('SUBMITTED', 'HOLD_APPROVED', 'CLEARANCE_SUBMITTED');

CREATE INDEX IF NOT EXISTS ix_prr_target_post_id  ON post_reconciliation_requests (target_post_id);
CREATE INDEX IF NOT EXISTS ix_prr_status          ON post_reconciliation_requests (status);
CREATE INDEX IF NOT EXISTS ix_prr_submitted_by    ON post_reconciliation_requests (submitted_by);
CREATE INDEX IF NOT EXISTS ix_prr_request_number  ON post_reconciliation_requests (request_number);

-- ----------------------------------------------------------------
-- 3. Evidence / reference documents per request
-- ----------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_reconciliation_evidences (
    id           BIGSERIAL    PRIMARY KEY,
    request_id   BIGINT       NOT NULL REFERENCES post_reconciliation_requests (id),
    ref_type     VARCHAR(30)  NOT NULL,
    ref_text     TEXT         NOT NULL,
    ref_date     DATE,
    notes        TEXT,
    uploaded_by  VARCHAR(100),
    uploaded_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pre_ref_type CHECK (ref_type IN ('SOURCE_DOC', 'CLEARANCE_ORDER', 'EVIDENCE'))
);

CREATE INDEX IF NOT EXISTS ix_pre_request_id ON post_reconciliation_evidences (request_id);

-- ----------------------------------------------------------------
-- 4. Notification outbox for Functional Director recipients
-- ----------------------------------------------------------------
-- Written inside the approval transaction; fan-out handled asynchronously.
-- Failure to process must NOT roll back the approval.
CREATE TABLE IF NOT EXISTS post_reconciliation_outbox (
    id             BIGSERIAL    PRIMARY KEY,
    request_id     BIGINT       NOT NULL REFERENCES post_reconciliation_requests (id),
    event_type     VARCHAR(50)  NOT NULL,
    recipient_code VARCHAR(100),
    payload_json   TEXT         NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at   TIMESTAMPTZ,
    retry_count    INT          NOT NULL DEFAULT 0,
    last_error     TEXT
);

CREATE INDEX IF NOT EXISTS ix_prout_request_id   ON post_reconciliation_outbox (request_id);
CREATE INDEX IF NOT EXISTS ix_prout_pending
    ON post_reconciliation_outbox (created_at)
    WHERE processed_at IS NULL;

-- ----------------------------------------------------------------
-- 5. Deferred FK from post_master back to the active request
-- ----------------------------------------------------------------
-- Applied after the tables exist.  Deferred so the service can insert the
-- reconciliation request row and then update post_master in the same
-- transaction without FK ordering issues.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.table_constraints
        WHERE constraint_schema = current_schema()
          AND table_name         = 'post_master'
          AND constraint_name    = 'fk_pm_active_recon_request'
    ) THEN
        ALTER TABLE post_master
            ADD CONSTRAINT fk_pm_active_recon_request
                FOREIGN KEY (active_reconciliation_request_id)
                REFERENCES post_reconciliation_requests (id)
                DEFERRABLE INITIALLY DEFERRED;
    END IF;
END
$$;

CREATE INDEX IF NOT EXISTS ix_pm_active_recon_request
    ON post_master (active_reconciliation_request_id)
    WHERE active_reconciliation_request_id IS NOT NULL;
