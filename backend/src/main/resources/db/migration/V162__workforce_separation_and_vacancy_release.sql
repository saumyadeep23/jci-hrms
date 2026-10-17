-- Release 11 owns separation evidence only; POST-07 remains the sole vacancy/incumbency writer.
CREATE TABLE workforce_separation_requests (
 id BIGSERIAL PRIMARY KEY, request_number VARCHAR(40) NOT NULL UNIQUE,
 employee_id BIGINT NOT NULL REFERENCES employees(id), substantive_post_id BIGINT NOT NULL REFERENCES post_master(id),
 reason VARCHAR(30) NOT NULL, effective_date DATE NOT NULL, evidence_reference VARCHAR(500) NOT NULL,
 status VARCHAR(20) NOT NULL DEFAULT 'DRAFT', submitted_by VARCHAR(100), approved_by VARCHAR(100),
 movement_request_id BIGINT REFERENCES post_movement_requests(id), correlation_key VARCHAR(100) NOT NULL UNIQUE,
 version BIGINT NOT NULL DEFAULT 0, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CONSTRAINT ck_wsr_reason CHECK(reason IN ('RETIREMENT','RESIGNATION','TERMINATION','DEATH','DEPUTATION_OUT')),
 CONSTRAINT ck_wsr_status CHECK(status IN ('DRAFT','SUBMITTED','APPROVED','EFFECTIVE','COMPLETED','REJECTED','WITHDRAWN','CANCELLED')),
 CONSTRAINT ck_wsr_maker_checker CHECK(submitted_by IS NULL OR approved_by IS NULL OR submitted_by <> approved_by));
CREATE TABLE workforce_separation_audit (id BIGSERIAL PRIMARY KEY,separation_request_id BIGINT NOT NULL REFERENCES workforce_separation_requests(id),action VARCHAR(30) NOT NULL,actor VARCHAR(100) NOT NULL,actor_role VARCHAR(100) NOT NULL DEFAULT 'DB_RESOLVED',occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),reason VARCHAR(30) NOT NULL,effective_date DATE NOT NULL,evidence_reference VARCHAR(500) NOT NULL,correlation_key VARCHAR(100) NOT NULL,employee_id BIGINT NOT NULL,post_id BIGINT NOT NULL,before_snapshot TEXT,after_snapshot TEXT);
CREATE INDEX ix_wsr_employee ON workforce_separation_requests(employee_id,status); CREATE INDEX ix_wsa_request ON workforce_separation_audit(separation_request_id,occurred_at);
INSERT INTO permissions(code,description) VALUES ('WORKFORCE_SEPARATION_VIEW','View workforce separation requests and audit'),('WORKFORCE_SEPARATION_SUBMIT','Create and submit workforce separation requests'),('WORKFORCE_SEPARATION_APPROVE','Approve and effect workforce separation requests') ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_code,permission_code) VALUES ('HR_ADMIN_PERS','WORKFORCE_SEPARATION_VIEW'),('HR_ADMIN_PERS','WORKFORCE_SEPARATION_SUBMIT'),('HR_ADMIN','WORKFORCE_SEPARATION_VIEW'),('HR_ADMIN','WORKFORCE_SEPARATION_APPROVE'),('AUDITOR','WORKFORCE_SEPARATION_VIEW') ON CONFLICT DO NOTHING;
