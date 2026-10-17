-- V120 - Attendance Engine acceptance: the authoritative DAILY result, punch evidence (idempotency / device / face / offline / clock trust), the
-- payroll-period FINALISATION snapshot, the single canonical CORRECTION requirement and the reopen maker-checker.
--
-- Forward-only (V1-V119 and B117 are immutable). Ownership stays: Attendance decides the daily consequence, Leave decides entitlement/sanction/debit,
-- Payroll only consumes attendance_period_snapshot_days. The payroll attendance period is the 26th of the previous month -> the 25th of the payroll month.

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 1. Engine policy (DB-driven thresholds; nothing below is hard-coded in Java)
-- ---------------------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE attendance_engine_policy (
    policy_key   VARCHAR(60)  PRIMARY KEY,
    policy_value VARCHAR(100) NOT NULL,
    description  VARCHAR(300) NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
INSERT INTO attendance_engine_policy(policy_key, policy_value, description) VALUES
 ('FACE_VERIFICATION_REQUIRED',       'false', 'When true a punch without a passing face verification is rejected (FACE_VERIFICATION_REQUIRED / FACE_TEMPLATE_MISSING / FACE_MISMATCH). When false a punch with no probe is accepted and flagged NOT_PERFORMED; a probe that is supplied must still match.'),
 ('FACE_MATCH_THRESHOLD',             '0.85',  'Minimum cosine similarity between the submitted probe embedding and the enrolled template for a face match.'),
 ('DEVICE_BINDING_REQUIRED',          'false', 'When true a punch must come from an APPROVED device registered to the authenticated employee. A device id that IS supplied is always validated regardless of this flag.'),
 ('CLOCK_SKEW_FLAG_SECONDS',          '300',   'ONLINE punches whose client timestamp differs from server receipt by more than this are flagged CLOCK_SKEW (never rewritten).'),
 ('FUTURE_PUNCH_REJECT_SECONDS',      '3600',  'A punch captured more than this many seconds AFTER server receipt is rejected (CLIENT_CLOCK_AHEAD); smaller lead is flagged FUTURE_TIMESTAMP.'),
 ('DUPLICATE_PUNCH_WINDOW_SECONDS',   '60',    'A second punch of the same type by the same employee within this window is ignored as a duplicate.'),
 ('SHIFT_ATTRIBUTION_MARGIN_MINUTES', '240',   'A punch belongs to the shift instance whose [start - margin, end + margin] window contains it (overnight shifts included).'),
 ('IDENTITY_CACHE_TTL_HOURS',         '72',    'Lifetime of the local identity cache handed to a registered device; the device must refresh (or wipe) after this.'),
 ('MAX_BATCH_SYNC_SIZE',              '200',   'Largest offline batch accepted by one sync call.');

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 2. Facial identity: the server keeps the enrolled TEMPLATE (an embedding vector), never an image.
-- ---------------------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE employee_face_templates (
    id                     BIGSERIAL PRIMARY KEY,
    employee_id            BIGINT       NOT NULL REFERENCES employees(id),
    template               BYTEA        NOT NULL,
    template_dimension     INTEGER      NOT NULL CHECK (template_dimension > 0),
    template_version       INTEGER      NOT NULL,
    model_id               VARCHAR(60)  NOT NULL,
    status                 VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','REVOKED')),
    enrolled_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    enrolled_by_employee_id BIGINT      REFERENCES employees(id),
    revoked_at             TIMESTAMPTZ,
    revoked_by_employee_id BIGINT       REFERENCES employees(id),
    revoke_reason          VARCHAR(300),
    CONSTRAINT uq_eft_version UNIQUE (employee_id, template_version),
    CONSTRAINT ck_eft_revoked CHECK ((status = 'REVOKED') = (revoked_at IS NOT NULL))
);
CREATE UNIQUE INDEX uq_eft_one_active ON employee_face_templates(employee_id) WHERE status = 'ACTIVE';

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 3. Device identity: revocation evidence
-- ---------------------------------------------------------------------------------------------------------------------------------------------
ALTER TABLE registered_devices
    ADD COLUMN revoked_at TIMESTAMPTZ,
    ADD COLUMN revoked_by BIGINT REFERENCES employees(id),
    ADD COLUMN revoke_reason VARCHAR(300);

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 4. Punch evidence
-- ---------------------------------------------------------------------------------------------------------------------------------------------
ALTER TABLE mobile_punches
    ADD COLUMN client_uuid              UUID,
    ADD COLUMN attendance_date          DATE,
    ADD COLUMN client_captured_at       TIMESTAMPTZ,
    ADD COLUMN server_received_at       TIMESTAMPTZ,
    ADD COLUMN clock_skew_seconds       INTEGER,
    ADD COLUMN client_utc_offset_minutes INTEGER,
    ADD COLUMN device_sequence          BIGINT,
    ADD COLUMN source                   VARCHAR(20) NOT NULL DEFAULT 'ONLINE',
    ADD COLUMN registered_device_id     BIGINT REFERENCES registered_devices(id),
    ADD COLUMN verification_result      VARCHAR(30) NOT NULL DEFAULT 'NOT_PERFORMED',
    ADD COLUMN verification_score       NUMERIC(6,4),
    ADD COLUMN suspicion_flags          VARCHAR(200),
    ADD COLUMN rejection_code           VARCHAR(60);

-- Backfill BEFORE the immutability trigger exists. Legacy rows keep their punch time as the captured time.
UPDATE mobile_punches
   SET attendance_date = (punch_time AT TIME ZONE 'Asia/Kolkata')::date,
       client_captured_at = punch_time,
       server_received_at = created_at;

ALTER TABLE mobile_punches
    ADD CONSTRAINT ck_mobile_punches_source CHECK (source IN ('ONLINE','OFFLINE_SYNC')),
    ADD CONSTRAINT ck_mobile_punches_verification CHECK (verification_result IN ('NOT_PERFORMED','MATCHED','MISMATCH','TEMPLATE_MISSING','PROBE_INVALID')),
    ADD CONSTRAINT ck_mobile_punches_rejection CHECK ((review_status = 'REJECTED') = (rejection_code IS NOT NULL));
ALTER TABLE mobile_punches DROP CONSTRAINT ck_mobile_punches_review_status;
ALTER TABLE mobile_punches ADD CONSTRAINT ck_mobile_punches_review_status CHECK (review_status IN ('VALID','FLAGGED_FOR_REVIEW','REJECTED'));

CREATE OR REPLACE FUNCTION mobile_punches_defaults() RETURNS trigger AS $$
BEGIN
    IF NEW.attendance_date IS NULL THEN NEW.attendance_date := (NEW.punch_time AT TIME ZONE 'Asia/Kolkata')::date; END IF;
    IF NEW.client_captured_at IS NULL THEN NEW.client_captured_at := NEW.punch_time; END IF;
    IF NEW.server_received_at IS NULL THEN NEW.server_received_at := now(); END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_mobile_punches_defaults BEFORE INSERT ON mobile_punches FOR EACH ROW EXECUTE FUNCTION mobile_punches_defaults();

-- The evidence of a punch (accepted OR rejected) is immutable; only the HR review status of a flagged punch may change. A rejected punch is never deleted.
CREATE OR REPLACE FUNCTION mobile_punches_protect() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'PUNCH_EVIDENCE_IMMUTABLE: a punch is never deleted';
    END IF;
    IF NEW.employee_id IS DISTINCT FROM OLD.employee_id OR NEW.punch_time IS DISTINCT FROM OLD.punch_time OR NEW.punch_type IS DISTINCT FROM OLD.punch_type
       OR NEW.latitude IS DISTINCT FROM OLD.latitude OR NEW.longitude IS DISTINCT FROM OLD.longitude OR NEW.client_uuid IS DISTINCT FROM OLD.client_uuid
       OR NEW.attendance_date IS DISTINCT FROM OLD.attendance_date OR NEW.client_captured_at IS DISTINCT FROM OLD.client_captured_at
       OR NEW.server_received_at IS DISTINCT FROM OLD.server_received_at OR NEW.device_id IS DISTINCT FROM OLD.device_id
       OR NEW.registered_device_id IS DISTINCT FROM OLD.registered_device_id OR NEW.verification_result IS DISTINCT FROM OLD.verification_result
       OR NEW.source IS DISTINCT FROM OLD.source OR NEW.rejection_code IS DISTINCT FROM OLD.rejection_code
       OR (OLD.review_status = 'REJECTED' AND NEW.review_status IS DISTINCT FROM OLD.review_status) THEN
        RAISE EXCEPTION 'PUNCH_EVIDENCE_IMMUTABLE: the evidence of a punch cannot be changed';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_mobile_punches_protect BEFORE UPDATE OR DELETE ON mobile_punches FOR EACH ROW EXECUTE FUNCTION mobile_punches_protect();

-- Idempotency (stable client key) and exact-duplicate protection are enforced by the database, not by a front-end debounce.
CREATE UNIQUE INDEX uq_mobile_punches_client_uuid ON mobile_punches(employee_id, client_uuid) WHERE client_uuid IS NOT NULL;
CREATE UNIQUE INDEX uq_mobile_punches_natural ON mobile_punches(employee_id, punch_type, punch_time) WHERE client_uuid IS NOT NULL AND review_status <> 'REJECTED';
CREATE INDEX ix_mobile_punches_employee_date ON mobile_punches(employee_id, attendance_date);
CREATE INDEX ix_mobile_punches_device_seq ON mobile_punches(registered_device_id, device_sequence);

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 5. The authoritative DAILY result (extends daily_attendance; no parallel table)
-- ---------------------------------------------------------------------------------------------------------------------------------------------
ALTER TABLE daily_attendance
    ADD COLUMN shift_code               VARCHAR(30),
    ADD COLUMN scheduled_start          TIMESTAMPTZ,
    ADD COLUMN scheduled_end            TIMESTAMPTZ,
    ADD COLUMN late_minutes             INTEGER,
    ADD COLUMN early_departure_minutes  INTEGER,
    ADD COLUMN posting_ro_id            BIGINT,
    ADD COLUMN posting_dpc_id           BIGINT,
    ADD COLUMN result_source            VARCHAR(20),
    ADD COLUMN payable_days             NUMERIC(3,2),
    ADD COLUMN unpaid_days              NUMERIC(3,2),
    ADD COLUMN half_pay_days            NUMERIC(3,2),
    ADD COLUMN paid_absence_days        NUMERIC(3,2),
    ADD COLUMN unresolved_reason        VARCHAR(60),
    ADD COLUMN result_revision          INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN finalised_version        INTEGER;
ALTER TABLE daily_attendance ADD CONSTRAINT ck_daily_attendance_consequence CHECK (
    payable_days IS NULL OR (payable_days >= 0 AND unpaid_days >= 0 AND half_pay_days >= 0 AND paid_absence_days >= 0
                             AND payable_days + unpaid_days + half_pay_days = 1 AND paid_absence_days <= payable_days));

ALTER TABLE daily_attendance DROP CONSTRAINT ck_daily_attendance_detail_status;
ALTER TABLE daily_attendance ADD CONSTRAINT ck_daily_attendance_detail_status CHECK (detail_status IS NULL OR detail_status IN
    ('PRESENT', 'GRACE_APPLIED', 'LATE_SHORT_HOURS', 'REQUIRES_REGULARIZATION', 'UNAUTHORIZED_LATE',
     'HALF_DAY_PRESENT', 'HALF_DAY_SHORT', 'HALF_DAY_ABSENT', 'ON_LEAVE', 'HOLIDAY', 'WEEKOFF', 'ABSENT',
     'IN_PROGRESS', 'ON_TOUR', 'MISSED_PUNCH'));

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 6. Period finalisation + immutable snapshot
-- ---------------------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE attendance_period_finalisations (
    id                       BIGSERIAL PRIMARY KEY,
    cycle_year               INTEGER      NOT NULL,
    cycle_month              INTEGER      NOT NULL CHECK (cycle_month BETWEEN 1 AND 12),
    period_start             DATE         NOT NULL,
    period_end               DATE         NOT NULL,
    version                  INTEGER      NOT NULL,
    status                   VARCHAR(12)  NOT NULL CHECK (status IN ('FINALISED','SUPERSEDED')),
    employee_count           INTEGER      NOT NULL,
    finalised_by_employee_id BIGINT       REFERENCES employees(id),
    finalised_by_name        VARCHAR(150) NOT NULL,
    finalised_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    supersedes_id            BIGINT       REFERENCES attendance_period_finalisations(id),
    payroll_consumed_at      TIMESTAMPTZ,
    payroll_consumed_ref     VARCHAR(100),
    CONSTRAINT uq_apf_version UNIQUE (cycle_year, cycle_month, version),
    CONSTRAINT ck_apf_period CHECK (period_end > period_start)
);
CREATE UNIQUE INDEX uq_apf_one_active ON attendance_period_finalisations(cycle_year, cycle_month) WHERE status = 'FINALISED';

CREATE TABLE attendance_period_snapshot_days (
    id                   BIGSERIAL PRIMARY KEY,
    finalisation_id      BIGINT       NOT NULL REFERENCES attendance_period_finalisations(id),
    employee_id          BIGINT       NOT NULL REFERENCES employees(id),
    attendance_date      DATE         NOT NULL,
    day_class            VARCHAR(30)  NOT NULL,
    detail_status        VARCHAR(30),
    payable_days         NUMERIC(3,2) NOT NULL,
    unpaid_days          NUMERIC(3,2) NOT NULL,
    half_pay_days        NUMERIC(3,2) NOT NULL,
    paid_absence_days    NUMERIC(3,2) NOT NULL,
    daily_attendance_id  BIGINT,
    daily_revision       INTEGER,
    leave_application_id BIGINT,
    CONSTRAINT uq_apsd UNIQUE (finalisation_id, employee_id, attendance_date),
    CONSTRAINT ck_apsd_sum CHECK (payable_days >= 0 AND unpaid_days >= 0 AND half_pay_days >= 0 AND paid_absence_days >= 0
                                  AND paid_absence_days <= payable_days AND payable_days + unpaid_days + half_pay_days IN (0, 1))
);
CREATE INDEX ix_apsd_employee ON attendance_period_snapshot_days(employee_id, attendance_date);

CREATE OR REPLACE FUNCTION attendance_snapshot_protect() RETURNS trigger AS $$
BEGIN
    IF TG_TABLE_NAME = 'attendance_period_snapshot_days' THEN
        RAISE EXCEPTION 'SNAPSHOT_IMMUTABLE: a finalised attendance snapshot row cannot be changed or deleted';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'SNAPSHOT_IMMUTABLE: a finalisation is never deleted';
    END IF;
    IF NEW.cycle_year IS DISTINCT FROM OLD.cycle_year OR NEW.cycle_month IS DISTINCT FROM OLD.cycle_month OR NEW.period_start IS DISTINCT FROM OLD.period_start
       OR NEW.period_end IS DISTINCT FROM OLD.period_end OR NEW.version IS DISTINCT FROM OLD.version OR NEW.employee_count IS DISTINCT FROM OLD.employee_count
       OR NEW.finalised_by_name IS DISTINCT FROM OLD.finalised_by_name OR NEW.finalised_at IS DISTINCT FROM OLD.finalised_at
       OR NEW.supersedes_id IS DISTINCT FROM OLD.supersedes_id
       OR (OLD.status = 'SUPERSEDED' AND NEW.status IS DISTINCT FROM OLD.status)
       OR (OLD.payroll_consumed_at IS NOT NULL AND (NEW.payroll_consumed_at IS DISTINCT FROM OLD.payroll_consumed_at OR NEW.payroll_consumed_ref IS DISTINCT FROM OLD.payroll_consumed_ref))
       OR (OLD.payroll_consumed_at IS NOT NULL AND NEW.status = 'SUPERSEDED') THEN
        RAISE EXCEPTION 'SNAPSHOT_IMMUTABLE: only the supersession of an unconsumed version or the payroll consumption mark may change';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_apsd_protect BEFORE UPDATE OR DELETE ON attendance_period_snapshot_days FOR EACH ROW EXECUTE FUNCTION attendance_snapshot_protect();
CREATE TRIGGER trg_apf_protect BEFORE UPDATE OR DELETE ON attendance_period_finalisations FOR EACH ROW EXECUTE FUNCTION attendance_snapshot_protect();

-- Reopen: maker-checker (requester and approver are different people), reason mandatory, the old snapshot is retained and superseded.
CREATE TABLE attendance_period_reopen_requests (
    id                        BIGSERIAL PRIMARY KEY,
    finalisation_id           BIGINT       NOT NULL REFERENCES attendance_period_finalisations(id),
    requested_by_employee_id  BIGINT       NOT NULL REFERENCES employees(id),
    requested_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    reason                    VARCHAR(500) NOT NULL CHECK (length(btrim(reason)) >= 10),
    status                    VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    decided_by_employee_id    BIGINT       REFERENCES employees(id),
    decided_at                TIMESTAMPTZ,
    decision_remarks          VARCHAR(500),
    CONSTRAINT ck_aprr_maker_checker CHECK (decided_by_employee_id IS NULL OR decided_by_employee_id <> requested_by_employee_id),
    CONSTRAINT ck_aprr_decided CHECK ((status = 'PENDING') = (decided_at IS NULL))
);
CREATE UNIQUE INDEX uq_aprr_one_pending ON attendance_period_reopen_requests(finalisation_id) WHERE status = 'PENDING';

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 7. The single canonical CORRECTION / ADJUSTMENT requirement raised when the attendance/leave truth of a FINALISED day changes afterwards.
--    One row per (finalisation, employee, date); further triggers append to `reasons`. Payroll is never mutated silently.
-- ---------------------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE attendance_correction_requirements (
    id                 BIGSERIAL PRIMARY KEY,
    finalisation_id    BIGINT       NOT NULL REFERENCES attendance_period_finalisations(id),
    employee_id        BIGINT       NOT NULL REFERENCES employees(id),
    attendance_date    DATE         NOT NULL,
    cycle_year         INTEGER      NOT NULL,
    cycle_month        INTEGER      NOT NULL,
    reasons            VARCHAR(300) NOT NULL,
    snapshot_payable   NUMERIC(3,2) NOT NULL,
    snapshot_unpaid    NUMERIC(3,2) NOT NULL,
    snapshot_half_pay  NUMERIC(3,2) NOT NULL,
    current_payable    NUMERIC(3,2),
    current_unpaid     NUMERIC(3,2),
    current_half_pay   NUMERIC(3,2),
    payroll_consumed   BOOLEAN      NOT NULL,
    status             VARCHAR(40)  NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    resolved_at        TIMESTAMPTZ,
    CONSTRAINT uq_acr UNIQUE (finalisation_id, employee_id, attendance_date),
    CONSTRAINT ck_acr_status CHECK (status IN ('ADJUSTMENT_REQUIRED','PAYROLL_CORRECTION_REQUIRED','PAYROLL_INTEGRATION_PENDING','RESOLVED_BY_REFINALISATION','APPLIED_BY_PAYROLL','NO_LONGER_REQUIRED'))
);
CREATE INDEX ix_acr_open ON attendance_correction_requirements(cycle_year, cycle_month, status);

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 8. Domain audit (append-only). Entity-level changes are additionally captured by the existing audit_logs.
-- ---------------------------------------------------------------------------------------------------------------------------------------------
CREATE TABLE attendance_audit_events (
    id                  BIGSERIAL PRIMARY KEY,
    event_type          VARCHAR(50)  NOT NULL,
    occurred_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_type          VARCHAR(10)  NOT NULL CHECK (actor_type IN ('EMPLOYEE','USER','SYSTEM')),
    actor_employee_id   BIGINT,
    actor_name          VARCHAR(150) NOT NULL,
    subject_employee_id BIGINT,
    attendance_date     DATE,
    reference_type      VARCHAR(40),
    reference_id        VARCHAR(60),
    outcome_code        VARCHAR(60),
    detail              TEXT
);
CREATE INDEX ix_aae_subject ON attendance_audit_events(subject_employee_id, occurred_at);
CREATE INDEX ix_aae_type ON attendance_audit_events(event_type, occurred_at);
CREATE OR REPLACE FUNCTION attendance_audit_protect() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'ATTENDANCE_AUDIT_IMMUTABLE: an attendance audit event cannot be changed or deleted';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_aae_protect BEFORE UPDATE OR DELETE ON attendance_audit_events FOR EACH ROW EXECUTE FUNCTION attendance_audit_protect();

-- ---------------------------------------------------------------------------------------------------------------------------------------------
-- 9. Permissions. SYSTEM_ADMIN / SUPER_ADMIN receive none (no implicit business authority). Finalise and reopen-approve are checker permissions; the
--    requester of a reopen can never approve it (ck_aprr_maker_checker).
-- ---------------------------------------------------------------------------------------------------------------------------------------------
INSERT INTO permissions(code, description) VALUES
 ('ATTENDANCE_PERIOD_VIEW',           'View payroll-period attendance readiness, exceptions, snapshots and correction requirements'),
 ('ATTENDANCE_PERIOD_PREPARE',        'Re-evaluate a payroll attendance period and review its exceptions (maker)'),
 ('ATTENDANCE_PERIOD_FINALISE',       'Finalise a payroll attendance period and publish the immutable snapshot (checker)'),
 ('ATTENDANCE_PERIOD_REOPEN_REQUEST', 'Request the reopening of a finalised attendance period (maker)'),
 ('ATTENDANCE_PERIOD_REOPEN_APPROVE', 'Approve or reject the reopening of a finalised attendance period (checker, never the requester)'),
 ('ATTENDANCE_FACE_REVOKE',           'Revoke an employee''s enrolled face template (biometric data is never viewable)')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS', 'ATTENDANCE_PERIOD_VIEW'), ('HR_MAKER_PERS', 'ATTENDANCE_PERIOD_PREPARE'), ('HR_MAKER_PERS', 'ATTENDANCE_PERIOD_REOPEN_REQUEST'),
 ('HR_ADMIN_PERS', 'ATTENDANCE_PERIOD_VIEW'), ('HR_ADMIN_PERS', 'ATTENDANCE_PERIOD_PREPARE'), ('HR_ADMIN_PERS', 'ATTENDANCE_PERIOD_FINALISE'),
 ('HR_ADMIN_PERS', 'ATTENDANCE_PERIOD_REOPEN_APPROVE'), ('HR_ADMIN_PERS', 'ATTENDANCE_FACE_REVOKE'),
 ('HR_MAKER_BILL', 'ATTENDANCE_PERIOD_VIEW'), ('HR_ADMIN_BILL', 'ATTENDANCE_PERIOD_VIEW')
ON CONFLICT DO NOTHING;
