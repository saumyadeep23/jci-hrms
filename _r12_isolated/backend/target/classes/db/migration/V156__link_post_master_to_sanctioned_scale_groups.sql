-- V156: Release 5 — Link individual PostMaster seats to Sanctioned Scale Groups.
--
-- Adds effective-dated assignment history (post_scale_group_assignments),
-- extends post_creation_requests with a proposed group field, and provides a
-- read-only diagnostics view (v_post_group_capacity_diagnostics).
--
-- Design decisions:
--   - No mass auto-assignment of existing posts: legacy posts start unmapped.
--     HR reconciles them only through the existing post-creation maker-checker
--     workflow; there is deliberately no direct-assignment endpoint.
--   - Effective-dating uses inclusive, closed date intervals.  A post has no
--     overlapping assignments and resolves to at most one group on any date.
--   - Combination validation (designation+grade-scale against group's allowed_combinations)
--     is enforced at the service layer, not by DB constraint.
--   - Scope compatibility (post cadre/department alignment with group scope) is enforced
--     in service logic at assignment time.
--   - No R&P, payroll, leave, or APAR changes in this release.

-- ── Assignment history table ──────────────────────────────────────────────────

CREATE TABLE post_scale_group_assignments (
    id                  BIGSERIAL    PRIMARY KEY,
    post_id             BIGINT       NOT NULL REFERENCES post_master (id),
    group_id            BIGINT       NOT NULL REFERENCES sanctioned_scale_groups (id),
    effective_date      DATE         NOT NULL,
    effective_end_date  DATE,
    assigned_by         VARCHAR(100) NOT NULL,
    -- The PCR that triggered this assignment; null for direct reconciliation.
    source_request_id   BIGINT       REFERENCES post_creation_requests (id),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- At most one assignment per post per effective date.
    CONSTRAINT uq_post_assignment_date UNIQUE (post_id, effective_date),
    CONSTRAINT ck_psga_effective_interval
        CHECK (effective_end_date IS NULL OR effective_end_date >= effective_date)
);

CREATE INDEX ix_psga_post_id   ON post_scale_group_assignments (post_id);
CREATE INDEX ix_psga_group_id  ON post_scale_group_assignments (group_id);
CREATE INDEX ix_psga_eff_date  ON post_scale_group_assignments (post_id, effective_date DESC);

-- PostgreSQL enforces the business invariant even if a future code path bypasses
-- the service: ranges are closed/inclusive, hence end + one day is the exclusive bound.
CREATE EXTENSION IF NOT EXISTS btree_gist;
ALTER TABLE post_scale_group_assignments
    ADD CONSTRAINT ex_psga_no_overlapping_post_intervals
    EXCLUDE USING gist (
        post_id WITH =,
        daterange(effective_date, COALESCE(effective_end_date + 1, 'infinity'::date), '[)') WITH &&
    );

-- ── Extend post_creation_requests with optional proposed group ────────────────

ALTER TABLE post_creation_requests
    ADD COLUMN IF NOT EXISTS proposed_sanctioned_group_id BIGINT
        REFERENCES sanctioned_scale_groups (id),
    ADD COLUMN IF NOT EXISTS unmapped_reason_code VARCHAR(40),
    ADD COLUMN IF NOT EXISTS unmapped_justification TEXT;

-- Existing approved/request history predates Release 5 and must remain valid.
-- The group-or-explicit-unmapped invariant is therefore enforced for new V156
-- submissions by PostCreationRequestService, rather than retroactively
-- invalidating historical request rows with a table-wide CHECK constraint.

CREATE INDEX ix_pcr_proposed_group ON post_creation_requests (proposed_sanctioned_group_id)
    WHERE proposed_sanctioned_group_id IS NOT NULL;

-- ── Read-only capacity diagnostics view ─────────────────────────────────────
-- Shows current (as-of-today) seat counts per group based on the latest
-- effective assignment per post (highest effective_date <= today).

CREATE OR REPLACE VIEW v_post_group_capacity_diagnostics AS
SELECT
    g.id                                                                               AS group_id,
    g.group_code,
    g.title,
    g.cadre,
    g.sanctioned_number                                                                AS sanctioned_count,
    COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL)                                 AS seats_active,
    COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL
                               AND pm.vacancy_status = 'OCCUPIED')                    AS seats_occupied,
    COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL
                               AND pm.vacancy_status = 'VACANT')                      AS seats_vacant,
    GREATEST(0,
        g.sanctioned_number
        - COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL))                          AS capacity_remaining,
    CASE WHEN COUNT(pm.id) FILTER (WHERE pm.deleted_at IS NULL)
                               > g.sanctioned_number
         THEN TRUE ELSE FALSE END                                                      AS capacity_breach
FROM sanctioned_scale_groups g
LEFT JOIN (
    SELECT DISTINCT ON (a.post_id) a.post_id, a.group_id
    FROM   post_scale_group_assignments a
    WHERE  a.effective_date <= CURRENT_DATE
       AND (a.effective_end_date IS NULL OR a.effective_end_date >= CURRENT_DATE)
    ORDER  BY a.post_id, a.effective_date DESC
) cur ON cur.group_id = g.id
LEFT JOIN post_master pm ON pm.id = cur.post_id
GROUP BY g.id, g.group_code, g.title, g.cadre, g.sanctioned_number;

-- Group assignment is governed by the established POST_REQUEST_SUBMIT and
-- POST_REQUEST_APPROVE maker-checker permissions; no direct assignment permission.
