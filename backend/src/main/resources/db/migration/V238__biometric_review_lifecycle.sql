-- Biometric/device anti-spoofing gate feature, phase 2: human-review lifecycle for enrolled face
-- templates (PENDING_REVIEW/APPROVED/REJECTED/SUSPENDED/RE_REGISTRATION_REQUIRED), remote-enrolment
-- review-media plumbing (feature-flagged off by default - see policy keys below), and failsafe
-- purge window for an abandoned remote review.
--
-- review_status is tracked separately from the existing `status` column (ACTIVE/REVOKED, which
-- keeps meaning "is this the live template version"). It gates admission into the NEW biometric
-- attendance gate (BiometricAttendanceGateService, a later migration) - it deliberately does NOT
-- change what FaceTemplateService.verify()/activeTemplateBytes() accept, so the pre-existing
-- general punch pipeline and offline identity cache are unaffected by this migration.

ALTER TABLE employee_face_templates
    ADD COLUMN review_status VARCHAR(25) NOT NULL DEFAULT 'PENDING_REVIEW'
        CHECK (review_status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'SUSPENDED', 'RE_REGISTRATION_REQUIRED')),
    ADD COLUMN reviewed_by_employee_id BIGINT REFERENCES employees(id),
    ADD COLUMN reviewed_at TIMESTAMPTZ,
    ADD COLUMN rejected_reason VARCHAR(500),
    ADD COLUMN suspended_reason VARCHAR(500),
    ADD COLUMN enrollment_mode VARCHAR(10) NOT NULL DEFAULT 'STANDARD' CHECK (enrollment_mode IN ('STANDARD', 'REMOTE')),
    ADD COLUMN assigned_reviewer_id BIGINT REFERENCES employees(id),
    ADD COLUMN review_media_key VARCHAR(255),
    ADD COLUMN review_media_captured_at TIMESTAMPTZ,
    ADD COLUMN review_media_purged_at TIMESTAMPTZ;

-- Existing enrolments predate the human-review gate; treat the current live template as already
-- approved so the new gate (enforced only by the NEW biometric attendance path, not the general
-- pipeline) does not retroactively strand already-enrolled employees.
UPDATE employee_face_templates SET review_status = 'APPROVED' WHERE status = 'ACTIVE';

ALTER TABLE employee_face_templates
    ADD CONSTRAINT ck_eft_rejected_reason CHECK ((review_status = 'REJECTED') = (rejected_reason IS NOT NULL)),
    ADD CONSTRAINT ck_eft_suspended_reason CHECK ((review_status = 'SUSPENDED') = (suspended_reason IS NOT NULL));

-- Review-media is the one deliberate exception to "no face image is ever received, stored or
-- logged" (FaceTemplateService's own contract) - a short encrypted liveness clip, captured only
-- for a REMOTE enrolment, visible only to the one admin assigned to review it, hard-deleted the
-- moment that review is decided. Ships OFF by default.
INSERT INTO attendance_engine_policy(policy_key, policy_value, description) VALUES
    ('BIOMETRIC_REMOTE_REVIEW_MEDIA_ENABLED', 'false',
     'When true, a REMOTE-mode biometric enrolment may attach a short encrypted liveness clip for the assigned reviewer only. Off by default - standard enrolment is always embedding-only.'),
    ('BIOMETRIC_REMOTE_REVIEW_FAILSAFE_PURGE_HOURS', '72',
     'A REMOTE enrolment whose review (and any attached media) is still undecided after this many hours is auto-purged and flagged RE_REGISTRATION_REQUIRED.')
ON CONFLICT (policy_key) DO NOTHING;
