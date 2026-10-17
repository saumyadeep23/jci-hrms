-- V140 – POST-02 Post Master Identity & Maker-Checker
--
-- Section 1: POST-01 identity extensions (applied manually to production;
--   IF NOT EXISTS guards make this section idempotent on any database so
--   fresh test containers also receive the schema).
--
-- Section 2: POST-02 objects that are genuinely new everywhere.

-- ============================================================
-- Section 1: POST-01 identity extensions (idempotent)
-- ============================================================

ALTER TABLE post_master ADD COLUMN IF NOT EXISTS post_number      VARCHAR(10);
ALTER TABLE post_master ADD COLUMN IF NOT EXISTS business_post_code VARCHAR(50);
ALTER TABLE post_master ADD COLUMN IF NOT EXISTS legacy_post_code  VARCHAR(50);
ALTER TABLE post_master ADD COLUMN IF NOT EXISTS unit_segment      VARCHAR(20);
ALTER TABLE post_master ADD COLUMN IF NOT EXISTS grade_segment     VARCHAR(20);

CREATE UNIQUE INDEX IF NOT EXISTS uq_post_master_post_number
    ON post_master (post_number) WHERE post_number IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS ix_post_master_business_post_code
    ON post_master (business_post_code) WHERE business_post_code IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS ix_post_master_legacy_post_code
    ON post_master (legacy_post_code) WHERE legacy_post_code IS NOT NULL AND deleted_at IS NULL;

-- post_code_history: permanent ledger of every code ever associated with a post.
-- code_type = 'BUSINESS' | 'LEGACY'.
-- Exactly one BUSINESS row per post may have is_current = true at any moment
-- (enforced by the partial unique index below).  Prior BUSINESS rows are
-- closed by setting is_current = false and effective_to = close date.
-- LEGACY rows are historical and are never is_current = true.
CREATE TABLE IF NOT EXISTS post_code_history (
    id             BIGSERIAL    PRIMARY KEY,
    post_id        BIGINT       NOT NULL REFERENCES post_master (id),
    code_type      VARCHAR(20)  NOT NULL,
    code_value     VARCHAR(50)  NOT NULL,
    effective_from DATE         NOT NULL,
    effective_to   DATE,
    is_current     BOOLEAN      NOT NULL DEFAULT false,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pch_code_type CHECK (code_type IN ('BUSINESS', 'LEGACY'))
);

CREATE INDEX        IF NOT EXISTS ix_pch_post_id    ON post_code_history (post_id);
CREATE INDEX        IF NOT EXISTS ix_pch_code_value ON post_code_history (code_value);
CREATE UNIQUE INDEX IF NOT EXISTS uq_pch_business_current
    ON post_code_history (post_id) WHERE code_type = 'BUSINESS' AND is_current = true;

-- post_master_version: effective-dated attribute snapshot per approval action.
-- version_number is monotonically increasing per post; (post_id, version_number) is unique.
CREATE TABLE IF NOT EXISTS post_master_version (
    id             BIGSERIAL    PRIMARY KEY,
    post_id        BIGINT       NOT NULL REFERENCES post_master (id),
    version_number INT          NOT NULL,
    effective_from DATE         NOT NULL,
    effective_to   DATE,
    snapshot_json  TEXT         NOT NULL,
    changed_by     VARCHAR(100),
    changed_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    request_ref    VARCHAR(50),
    CONSTRAINT uq_pmv_post_version UNIQUE (post_id, version_number)
);

CREATE INDEX IF NOT EXISTS ix_pmv_post_id ON post_master_version (post_id);

-- post_audit_event: append-only audit trail for every governed post action.
CREATE TABLE IF NOT EXISTS post_audit_event (
    id           BIGSERIAL    PRIMARY KEY,
    post_id      BIGINT       REFERENCES post_master (id),
    event_type   VARCHAR(50)  NOT NULL,
    event_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor        VARCHAR(100),
    request_ref  VARCHAR(50),
    before_state TEXT,
    after_state  TEXT,
    remarks      TEXT
);

CREATE INDEX IF NOT EXISTS ix_pae_post_id    ON post_audit_event (post_id);
CREATE INDEX IF NOT EXISTS ix_pae_event_type ON post_audit_event (event_type);
CREATE INDEX IF NOT EXISTS ix_pae_event_at   ON post_audit_event (event_at DESC);

-- ============================================================
-- Section 2: POST-02 new objects
-- ============================================================

-- Permanent 10-digit post-number sequence.
-- START 1000000001: existing records received 1000000000 onward (POST-01 data).
CREATE SEQUENCE IF NOT EXISTS post_number_seq
    START WITH 1000000001
    INCREMENT BY 1
    NO CYCLE;

-- per-(unit, department, grade) sequence counter for concurrent-safe
-- business-code generation.  One row per unique prefix; locked FOR UPDATE
-- before each increment.
CREATE TABLE IF NOT EXISTS post_code_sequence_counters (
    id            BIGSERIAL     PRIMARY KEY,
    prefix_key    VARCHAR(100)  NOT NULL UNIQUE,
    current_value INT           NOT NULL DEFAULT 0,
    version       BIGINT        NOT NULL DEFAULT 0
);

-- Maker-checker request table for post creation and post identity changes.
-- submitted_by / reviewed_by store the JWT subject (username), not employee_id,
-- so the audit trail survives account deactivation and the no-self-approval
-- check works without resolving an Employee row.
CREATE TABLE IF NOT EXISTS post_creation_requests (
    id                      BIGSERIAL    PRIMARY KEY,
    request_number          VARCHAR(30)  NOT NULL UNIQUE,
    request_type            VARCHAR(30)  NOT NULL,
    status                  VARCHAR(25)  NOT NULL DEFAULT 'PENDING_APPROVAL',
    target_post_id          BIGINT       REFERENCES post_master (id),
    proposed_title          VARCHAR(150),
    proposed_department_id  BIGINT       REFERENCES departments (id),
    proposed_designation_id BIGINT       REFERENCES designations (id),
    proposed_ro_id          BIGINT       REFERENCES ro_master (id),
    proposed_dpc_id         BIGINT       REFERENCES dpc_master (id),
    proposed_unit_segment   VARCHAR(20),
    proposed_grade_segment  VARCHAR(20),
    proposed_is_budgeted    BOOLEAN      NOT NULL DEFAULT true,
    effective_from          DATE,
    order_reference         VARCHAR(200),
    reason                  TEXT         NOT NULL,
    submitted_by            VARCHAR(100) NOT NULL,
    submitted_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    reviewed_by             VARCHAR(100),
    reviewed_at             TIMESTAMPTZ,
    review_remarks          TEXT,
    version                 BIGINT       NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_pcr_request_type CHECK (request_type IN ('CREATE_POST', 'IDENTITY_CHANGE')),
    CONSTRAINT ck_pcr_status        CHECK (status        IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'WITHDRAWN'))
);

CREATE INDEX IF NOT EXISTS ix_pcr_status         ON post_creation_requests (status);
CREATE INDEX IF NOT EXISTS ix_pcr_submitted_by   ON post_creation_requests (submitted_by);
CREATE INDEX IF NOT EXISTS ix_pcr_target_post_id ON post_creation_requests (target_post_id) WHERE target_post_id IS NOT NULL;
