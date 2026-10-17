-- Restores the invariant V3 defined (V3__create_departments_and_designations.sql:23) but which is absent from the live shared dev database (removed outside Flyway):
-- an ACTIVE (not soft-deleted) designation title is unique. The definition is IDENTICAL to V3's, so legitimate distinct JCI designations (e.g. MANAGER (O/M) vs
-- MANAGER (IT)) stay permitted and no broader rule (case/whitespace folding) is imposed. The only duplicate that ever existed (test-fixture JCIECCS rows 5288/6758)
-- was quarantined (soft-deleted) by docs/data-maintenance/pims_fixture_quarantine.sql before this migration, so it applies cleanly.
-- IF NOT EXISTS: environments that still carry the V3 index (e.g. a freshly built database) are unaffected.
CREATE UNIQUE INDEX IF NOT EXISTS uq_designations_title_active ON designations (title) WHERE deleted_at IS NULL;
