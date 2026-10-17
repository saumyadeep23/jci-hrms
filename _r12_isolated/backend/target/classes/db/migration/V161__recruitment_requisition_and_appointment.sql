-- Release 10: recruitment is a workflow over sanctioned seats; POST-07 remains
-- the sole writer of substantive incumbency.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS recruitment_requisitions (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), requisition_number VARCHAR(80) NOT NULL UNIQUE,
 mode VARCHAR(20) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
 requested_post_id BIGINT REFERENCES post_master(id), sanctioned_group_id BIGINT REFERENCES sanctioned_scale_groups(id),
 controlled_post_request_id BIGINT REFERENCES post_creation_requests(id),
 approved_post_id BIGINT REFERENCES post_master(id), business_date DATE NOT NULL,
 snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb, failure_code VARCHAR(80), failure_detail TEXT,
 created_by VARCHAR(100) NOT NULL, submitted_by VARCHAR(100), approved_by VARCHAR(100),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), submitted_at TIMESTAMPTZ, approved_at TIMESTAMPTZ,
 version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT ck_recruitment_requisition_mode CHECK (mode IN ('EXISTING_SEAT','NEW_SEAT')),
 CONSTRAINT ck_recruitment_requisition_status CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','RETURNED','REJECTED','CANCELLED','EXPIRED'))
);
CREATE INDEX IF NOT EXISTS ix_recruitment_requisition_status ON recruitment_requisitions(status);

CREATE TABLE IF NOT EXISTS recruitment_appointments (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), requisition_id UUID NOT NULL REFERENCES recruitment_requisitions(id),
 candidate_employee_id BIGINT NOT NULL REFERENCES employees(id), selected_post_id BIGINT NOT NULL REFERENCES post_master(id),
 status VARCHAR(20) NOT NULL DEFAULT 'APPROVED', appointment_reference VARCHAR(100) NOT NULL,
 expires_on DATE NOT NULL, created_by VARCHAR(100) NOT NULL, approved_by VARCHAR(100),
 joining_movement_request_id BIGINT REFERENCES post_movement_requests(id), joining_idempotency_key VARCHAR(120),
 joined_at TIMESTAMPTZ, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), approved_at TIMESTAMPTZ,
 CONSTRAINT ck_recruitment_appointment_status CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','JOINED','CANCELLED','EXPIRED')),
 CONSTRAINT uq_recruitment_appointment_candidate_requisition UNIQUE (requisition_id, candidate_employee_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_recruitment_active_appointment_seat ON recruitment_appointments(selected_post_id)
 WHERE status IN ('DRAFT','SUBMITTED','APPROVED');

CREATE TABLE IF NOT EXISTS recruitment_audit_events (
 id BIGSERIAL PRIMARY KEY, requisition_id UUID REFERENCES recruitment_requisitions(id), appointment_id UUID REFERENCES recruitment_appointments(id),
 action_code VARCHAR(50) NOT NULL, actor VARCHAR(100) NOT NULL, actor_role VARCHAR(80) NOT NULL DEFAULT 'DATABASE_RBAC',
 correlation_key VARCHAR(120), reason_code VARCHAR(80), evidence_json JSONB NOT NULL DEFAULT '{}'::jsonb,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_recruitment_join_replay ON recruitment_audit_events(appointment_id, correlation_key)
 WHERE action_code = 'JOINED';

INSERT INTO permissions(code, description) VALUES
 ('RECRUITMENT_REQUISITION_VIEW','View recruitment requisitions, diagnostics and immutable timeline.'),
 ('RECRUITMENT_REQUISITION_CREATE','Create and submit recruitment requisitions.'),
 ('RECRUITMENT_REQUISITION_APPROVE','Approve, return, reject or cancel recruitment requisitions.'),
 ('RECRUITMENT_APPOINTMENT_CREATE','Create and approve recruitment appointments.'),
 ('RECRUITMENT_JOIN_EXECUTE','Execute approved recruitment joining through POST-07.')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS','RECRUITMENT_REQUISITION_VIEW'),('HR_MAKER_PERS','RECRUITMENT_REQUISITION_CREATE'),
 ('HR_ADMIN_PERS','RECRUITMENT_REQUISITION_VIEW'),('HR_ADMIN_PERS','RECRUITMENT_APPOINTMENT_CREATE'),
 ('HR_ADMIN','RECRUITMENT_REQUISITION_VIEW'),('HR_ADMIN','RECRUITMENT_REQUISITION_APPROVE'),
 ('HR_ADMIN_PERS','RECRUITMENT_JOIN_EXECUTE'),('AUDITOR','RECRUITMENT_REQUISITION_VIEW')
ON CONFLICT DO NOTHING;
