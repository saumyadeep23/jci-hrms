-- Biometric/device anti-spoofing gate feature, phase 1: device registration review lifecycle
-- (PENDING_REVIEW/APPROVED/REJECTED/SUSPENDED/REVOKED), server-issued device-credential public-key
-- storage + attestation columns, the 2-active-device cap, and RBAC for the new device/biometric
-- review workflow restricted to SYSTEM_ADMIN/HR_ADMIN.

-- ---------------------------------------------------------------- status lifecycle rename/extend
-- PENDING_APPROVAL -> PENDING_REVIEW (same meaning, new name to match the review states used
-- consistently across device + biometric review). REJECTED and SUSPENDED are new; REVOKED unchanged.
UPDATE registered_devices SET status = 'PENDING_REVIEW' WHERE status = 'PENDING_APPROVAL';

ALTER TABLE registered_devices ALTER COLUMN status SET DEFAULT 'PENDING_REVIEW';

-- ---------------------------------------------------------------- new columns
ALTER TABLE registered_devices
    ADD COLUMN is_mobile BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN replaces_device_id BIGINT REFERENCES registered_devices(id),
    ADD COLUMN rejected_reason VARCHAR(500),
    ADD COLUMN suspended_reason VARCHAR(500),
    ADD COLUMN reviewed_by BIGINT REFERENCES employees(id),
    ADD COLUMN reviewed_at TIMESTAMPTZ,
    ADD COLUMN credential_id UUID,
    ADD COLUMN public_key TEXT,
    ADD COLUMN key_algorithm VARCHAR(20),
    ADD COLUMN credential_issued_at TIMESTAMPTZ,
    ADD COLUMN credential_revoked_at TIMESTAMPTZ,
    ADD COLUMN attestation_provider VARCHAR(40),
    ADD COLUMN last_attestation_result VARCHAR(20),
    ADD COLUMN last_attestation_checked_at TIMESTAMPTZ;

UPDATE registered_devices SET is_mobile = (device_type IN ('ANDROID_MOBILE', 'IOS_MOBILE'));

ALTER TABLE registered_devices
    ADD CONSTRAINT ck_registered_devices_rejected_reason CHECK ((status = 'REJECTED') = (rejected_reason IS NOT NULL)),
    ADD CONSTRAINT ck_registered_devices_suspended_reason CHECK ((status = 'SUSPENDED') = (suspended_reason IS NOT NULL));

-- ---------------------------------------------------------------- 2-active-device cap
-- Enforced in DeviceRegistrationService.register() - the one self-service entry point through
-- which an employee's own devices are created. Deliberately NOT a DB-level trigger: several
-- existing device-identity test fixtures (and, more importantly, any future admin/import path)
-- construct RegisteredDevice rows directly without going through that service, for reasons
-- unrelated to the self-service cap; a blanket trigger would wrongly block those too. The
-- mobile-mandatory rule ("at least 1 of the active set must be mobile") is similarly
-- service-layer only, enforced in RegisteredDeviceService at approve/revoke/suspend/reject time.

-- ---------------------------------------------------------------- new permissions (device + biometric review)
-- Biometric permission rows are seeded here (ahead of the biometric lifecycle migration, V238)
-- because the RBAC catalogue and the HR_ADMIN_PERS grant removal below belong together as one
-- consistent access-control change.
INSERT INTO permissions (code, description) VALUES
    ('DEVICE_REVIEW_VIEW',
     'View the registered-device review queue (all employees) and per-device credential/attestation detail'),
    ('DEVICE_REVIEW_APPROVE',
     'Approve, reject, suspend, or revoke a registered device, and issue or revoke its credential'),
    ('BIOMETRIC_REVIEW_VIEW',
     'View the biometric-enrollment review queue (all employees) and per-enrollment status/history'),
    ('BIOMETRIC_REVIEW_APPROVE',
     'Approve, reject, or suspend a biometric enrollment; claim or reassign a remote-enrollment review')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('SYSTEM_ADMIN', 'DEVICE_REVIEW_VIEW'),
    ('SYSTEM_ADMIN', 'DEVICE_REVIEW_APPROVE'),
    ('SYSTEM_ADMIN', 'BIOMETRIC_REVIEW_VIEW'),
    ('SYSTEM_ADMIN', 'BIOMETRIC_REVIEW_APPROVE'),
    ('HR_ADMIN', 'DEVICE_REVIEW_VIEW'),
    ('HR_ADMIN', 'DEVICE_REVIEW_APPROVE'),
    ('HR_ADMIN', 'BIOMETRIC_REVIEW_VIEW'),
    ('HR_ADMIN', 'BIOMETRIC_REVIEW_APPROVE')
ON CONFLICT DO NOTHING;

-- Biometric/device review-and-approve authority is restricted to SYSTEM_ADMIN/HR_ADMIN only.
-- Revoke the narrower pre-existing HR_ADMIN_PERS grant (from V120) so there is one consistent
-- policy for biometric profile actions everywhere in the system, rather than two overlapping ones.
DELETE FROM role_permissions WHERE role_code = 'HR_ADMIN_PERS' AND permission_code = 'ATTENDANCE_FACE_REVOKE';
