-- TA/DA Policy & Rate Master surfacing: tada_rate_master (V9) has never had effective-dating or a
-- maker-checker lifecycle - every row is just "the" ceiling for a designation+city_class, mutated
-- directly in the DB. This migration adds versioning/lifecycle columns to tada_rate_master so a
-- revision can supersede the old row instead of overwriting it (history stays queryable), and adds
-- a generic change-request table covering both tada_rate_master and tada_journey_entitlement edits,
-- gated to HR_ADMIN/HR_ADMIN_BILL only. Additive only; never touches V1-V206. TadaClaimService's
-- own findByDesignationIdAndCityClassAndActiveTrue query is untouched - is_active continues to mean
-- "the current ceiling for this designation+city_class" exactly as before.

ALTER TABLE tada_rate_master
    ADD COLUMN version INT NOT NULL DEFAULT 1,
    ADD COLUMN effective_from DATE NOT NULL DEFAULT DATE '2017-01-01',
    ADD COLUMN effective_to DATE,
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED',
    ADD COLUMN submitted_by BIGINT,
    ADD COLUMN verified_by BIGINT,
    ADD COLUMN published_by BIGINT,
    ADD COLUMN published_at TIMESTAMPTZ,
    ADD COLUMN superseded_at TIMESTAMPTZ;

ALTER TABLE tada_rate_master
    ADD CONSTRAINT ck_tada_rate_master_status CHECK (status IN ('PUBLISHED', 'SUPERSEDED'));

-- Backfill: every pre-existing row is a seeded, already-authoritative ceiling.
UPDATE tada_rate_master SET status = CASE WHEN is_active AND deleted_at IS NULL THEN 'PUBLISHED' ELSE 'SUPERSEDED' END;

-- Replace the old "one non-deleted row per designation+city_class" index with one scoped to the
-- PUBLISHED row only, so a superseded row can keep existing as history alongside its replacement.
DROP INDEX IF EXISTS uq_tada_rate_master_designation_city_active;
CREATE UNIQUE INDEX uq_tada_rate_master_designation_city_published
    ON tada_rate_master (designation_id, city_class) WHERE status = 'PUBLISHED' AND deleted_at IS NULL;

-- tada_journey_entitlement rows have no effective-dating of their own (they live under their
-- parent tada_policy's window); make the entity auditable so an AMEND/REVOKE through the new
-- change-request flow leaves an audit_log trail of the before/after values.
-- (No schema change needed here - AuditableEntityListener only needs the @EntityListeners annotation.)

CREATE TABLE tada_master_change_requests (
    id                      BIGSERIAL PRIMARY KEY,
    request_number          VARCHAR(40)  NOT NULL UNIQUE,
    target_type             VARCHAR(20)  NOT NULL,
    action                  VARCHAR(10)  NOT NULL,
    target_rate_id          BIGINT REFERENCES tada_rate_master(id),
    target_entitlement_id   BIGINT REFERENCES tada_journey_entitlement(id),
    proposed_payload        JSONB        NOT NULL,
    effective_from          DATE         NOT NULL,
    justification           TEXT         NOT NULL,
    status                  VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    created_by               BIGINT       NOT NULL,
    submitted_by            BIGINT,
    submitted_at            TIMESTAMPTZ,
    verified_by             BIGINT,
    verified_at             TIMESTAMPTZ,
    verify_remarks          TEXT,
    decided_by              BIGINT,
    decided_at              TIMESTAMPTZ,
    decision_remarks        TEXT,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_tada_change_target_type CHECK (target_type IN ('RATE', 'JOURNEY_ENTITLEMENT')),
    CONSTRAINT ck_tada_change_action CHECK (action IN ('ADD', 'AMEND', 'REVOKE')),
    CONSTRAINT ck_tada_change_status CHECK (status IN ('DRAFT', 'SUBMITTED', 'VERIFIED', 'PUBLISHED', 'REJECTED')),
    CONSTRAINT ck_tada_change_target_ref CHECK (
        (action = 'ADD' AND target_rate_id IS NULL AND target_entitlement_id IS NULL)
        OR (action <> 'ADD' AND target_type = 'RATE' AND target_rate_id IS NOT NULL AND target_entitlement_id IS NULL)
        OR (action <> 'ADD' AND target_type = 'JOURNEY_ENTITLEMENT' AND target_entitlement_id IS NOT NULL AND target_rate_id IS NULL)
    )
);

CREATE INDEX ix_tada_change_requests_status ON tada_master_change_requests (status);

INSERT INTO permissions (code, description) VALUES
    ('TADA_MASTER_VIEW',    'View the TA/DA Policy & Rate Master console: published rates, policy, journey entitlement, change requests'),
    ('TADA_MASTER_SUBMIT',  'Draft and submit a TA/DA rate/entitlement change request (maker)'),
    ('TADA_MASTER_VERIFY',  'Verify a submitted TA/DA change request against the proposed values (checker)'),
    ('TADA_MASTER_PUBLISH', 'Publish (or reject) a verified TA/DA change request, making it the authoritative rate/entitlement');

-- HR_ADMIN and HR_ADMIN_BILL only - Finance roles must not get TA/DA master-edit rights merely
-- because they can disburse payments (they keep whatever claim-disbursement access they already had).
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'TADA_MASTER_VIEW'), ('HR_ADMIN', 'TADA_MASTER_SUBMIT'),
    ('HR_ADMIN', 'TADA_MASTER_VERIFY'), ('HR_ADMIN', 'TADA_MASTER_PUBLISH'),
    ('HR_ADMIN_BILL', 'TADA_MASTER_VIEW'), ('HR_ADMIN_BILL', 'TADA_MASTER_SUBMIT'),
    ('HR_ADMIN_BILL', 'TADA_MASTER_VERIFY'), ('HR_ADMIN_BILL', 'TADA_MASTER_PUBLISH');
