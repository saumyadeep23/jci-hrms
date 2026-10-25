-- V261 - Part A independent verification fix: MED-4's admissibility matching
-- (MedicalRateMasterRepository.findActiveExact) never filtered by effective date at all - it only
-- checked status = 'ACTIVE'. A rate master's effective_from/effective_to window was silently
-- ignored, so a not-yet-effective or already-expired ACTIVE row could still be matched against a
-- claim's service date. MedicalClaimAdmissibilityService now passes the submission line's own
-- service date into the (now effective-dated) query; a line with no recorded service date is left
-- UNRESOLVED (new status below) rather than silently matched against "today".
--
-- The pre-existing partial unique index (at most one ACTIVE row per category/item_code/grade_scale)
-- still guarantees there is never more than one candidate row for a given key - adding the
-- effective-date filter can only turn a wrong match into a correct no-match (NO_RATE_MASTER_MATCH),
-- never introduce a NEW ambiguity.
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V261.
-- ============================================================================

ALTER TABLE medical_claim_admissibility_lines DROP CONSTRAINT ck_medical_claim_admissibility_status;
ALTER TABLE medical_claim_admissibility_lines ADD CONSTRAINT ck_medical_claim_admissibility_status CHECK (status IN (
    'MATCHED', 'NO_RATE_MASTER_MATCH', 'UNRESOLVED_NO_ITEM_CODE', 'UNRESOLVED_NO_SERVICE_DATE'
));
