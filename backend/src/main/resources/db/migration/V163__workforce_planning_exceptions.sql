CREATE TABLE workforce_planning_exceptions (
 id BIGSERIAL PRIMARY KEY, reference VARCHAR(40) NOT NULL UNIQUE, finding_reference VARCHAR(200) NOT NULL,
 reason VARCHAR(1000) NOT NULL, evidence_reference VARCHAR(500) NOT NULL, status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
 created_by VARCHAR(100) NOT NULL, submitted_by VARCHAR(100), decided_by VARCHAR(100), decision_remarks VARCHAR(1000),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT ck_workforce_planning_exception_status CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','RETURNED','REJECTED')),
 CONSTRAINT ck_workforce_planning_exception_independent CHECK (submitted_by IS NULL OR decided_by IS NULL OR submitted_by <> decided_by));
CREATE TABLE workforce_planning_exception_audit (id BIGSERIAL PRIMARY KEY, exception_id BIGINT NOT NULL REFERENCES workforce_planning_exceptions(id), action VARCHAR(30) NOT NULL, actor VARCHAR(100) NOT NULL, actor_role VARCHAR(100) NOT NULL, occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(), before_snapshot TEXT NOT NULL, after_snapshot TEXT NOT NULL);
CREATE INDEX ix_workforce_planning_exception_audit_timeline ON workforce_planning_exception_audit(exception_id, occurred_at);
INSERT INTO permissions(code,description) VALUES ('WORKFORCE_PLANNING_VIEW','View workforce planning'),('WORKFORCE_PLANNING_EXCEPTION_SUBMIT','Create and submit workforce planning exceptions'),('WORKFORCE_PLANNING_EXCEPTION_APPROVE','Approve workforce planning exceptions') ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_code,permission_code) VALUES ('HR_ADMIN_PERS','WORKFORCE_PLANNING_VIEW'),('HR_ADMIN_PERS','WORKFORCE_PLANNING_EXCEPTION_SUBMIT'),('HR_ADMIN','WORKFORCE_PLANNING_VIEW'),('HR_ADMIN','WORKFORCE_PLANNING_EXCEPTION_APPROVE'),('AUDITOR','WORKFORCE_PLANNING_VIEW') ON CONFLICT DO NOTHING;
