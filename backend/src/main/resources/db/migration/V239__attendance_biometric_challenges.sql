-- Biometric/device anti-spoofing gate feature, phase 3: the one-time, short-lived challenge bound
-- to (employee, device, session, check-in-or-out) required by gate check #5. A challenge is
-- issued, then CONSUMED exactly once on a successful signature verification (the device signs the
-- nonce with the private key behind its registered_devices.public_key, V237) - this is both the
-- replay-protection mechanism and the device-credential proof. CONSUMED rows are immutable.

CREATE TABLE attendance_biometric_challenges (
    id                     BIGSERIAL PRIMARY KEY,
    employee_id            BIGINT      NOT NULL REFERENCES employees(id),
    registered_device_id   BIGINT      NOT NULL REFERENCES registered_devices(id),
    session_ref            UUID        NOT NULL,
    punch_type             VARCHAR(3)  NOT NULL CHECK (punch_type IN ('IN', 'OUT')),
    challenge_type         VARCHAR(30) NOT NULL,
    challenge_nonce        VARCHAR(255) NOT NULL,
    issued_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at             TIMESTAMPTZ NOT NULL,
    consumed_at            TIMESTAMPTZ,
    status                 VARCHAR(10) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED', 'CONSUMED', 'EXPIRED', 'FAILED')),
    CONSTRAINT ck_abc_consumed CHECK ((status = 'CONSUMED') = (consumed_at IS NOT NULL))
);

-- At most one still-live challenge per (employee, device, session) - a fresh challenge request
-- for the same session must consume or fail the previous one first, never silently pile up.
CREATE UNIQUE INDEX uq_abc_active_session ON attendance_biometric_challenges (employee_id, registered_device_id, session_ref) WHERE status = 'ISSUED';
CREATE INDEX idx_abc_employee_device ON attendance_biometric_challenges (employee_id, registered_device_id);

CREATE OR REPLACE FUNCTION attendance_biometric_challenges_protect() RETURNS trigger AS $$
BEGIN
    IF OLD.status = 'CONSUMED' THEN
        RAISE EXCEPTION 'ATTENDANCE_BIOMETRIC_CHALLENGE_IMMUTABLE: a CONSUMED challenge can never be changed (replay protection)';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_abc_protect BEFORE UPDATE ON attendance_biometric_challenges FOR EACH ROW EXECUTE FUNCTION attendance_biometric_challenges_protect();

-- New attendance_engine_policy keys gating the biometric attendance gate (same DB-driven convention as DEVICE_BINDING_REQUIRED etc.).
INSERT INTO attendance_engine_policy(policy_key, policy_value, description) VALUES
    ('BIOMETRIC_CHALLENGE_TTL_SECONDS', '60', 'How long an issued biometric-attendance challenge stays valid before it must be reissued.'),
    ('BIOMETRIC_CHALLENGE_RATE_LIMIT_PER_MINUTE', '10', 'Maximum challenge issuances per (employee, device) per rolling minute, before further requests are refused.'),
    ('BIOMETRIC_LIVENESS_REQUIRED', 'true', 'When true, the biometric attendance gate denies unless LivenessProvider reports a pass. Always true in effect today since no vendor is wired and the shipped stub always denies.'),
    ('BIOMETRIC_ATTESTATION_REQUIRED', 'true', 'When true, the biometric attendance gate denies unless AttestationProvider reports a pass. Always true in effect today since no vendor is wired and the shipped stub always denies.')
ON CONFLICT (policy_key) DO NOTHING;
