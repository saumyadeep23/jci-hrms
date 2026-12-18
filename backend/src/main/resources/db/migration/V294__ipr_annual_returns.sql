-- Annual IPR collection. No cycle or employee mail is created automatically.
CREATE TABLE ipr_cycles (
 reporting_year INTEGER PRIMARY KEY CHECK (reporting_year BETWEEN 2000 AND 2200),
 deadline TIMESTAMPTZ NOT NULL,
 email_subject VARCHAR(250) NOT NULL,
 email_body TEXT NOT NULL,
 created_by BIGINT NOT NULL REFERENCES employees(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 notified_at TIMESTAMPTZ
);
CREATE TABLE ipr_cycle_employees (
 reporting_year INTEGER NOT NULL REFERENCES ipr_cycles(reporting_year),
 employee_id BIGINT NOT NULL REFERENCES employees(id),
 PRIMARY KEY(reporting_year, employee_id)
);
CREATE TABLE ipr_returns (
 id BIGSERIAL PRIMARY KEY,
 reporting_year INTEGER NOT NULL,
 employee_id BIGINT NOT NULL,
 draft_data JSONB NOT NULL DEFAULT '{"nilReturn":false,"properties":[],"declaration":false,"nilMovables":false,"movableAssets":[],"nilLiabilities":false,"liabilities":[]}',
 version BIGINT NOT NULL DEFAULT 0,
 submitted_at TIMESTAMPTZ,
 last_submitted_at TIMESTAMPTZ,
 revision INTEGER NOT NULL DEFAULT 0,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE(reporting_year,employee_id),
 FOREIGN KEY(reporting_year,employee_id) REFERENCES ipr_cycle_employees(reporting_year,employee_id)
);
CREATE TABLE ipr_revisions (
 return_id BIGINT NOT NULL REFERENCES ipr_returns(id),
 revision INTEGER NOT NULL,
 data JSONB NOT NULL,
 hr_snapshot JSONB NOT NULL,
 submitted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(return_id,revision)
);
CREATE TABLE ipr_access_log (
 id BIGSERIAL PRIMARY KEY,
 return_id BIGINT NOT NULL REFERENCES ipr_returns(id),
 revision INTEGER NOT NULL,
 actor_employee_id BIGINT NOT NULL REFERENCES employees(id),
 actor_name TEXT NOT NULL,
 actor_designation TEXT,
 actor_roles TEXT NOT NULL,
 action VARCHAR(20) NOT NULL CHECK(action IN ('VIEW','DOWNLOAD','EXPORT')),
 accessed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_ipr_access_return ON ipr_access_log(return_id,accessed_at DESC);
CREATE TABLE ipr_email_queue (
 id BIGSERIAL PRIMARY KEY,
 dedup_key TEXT NOT NULL UNIQUE,
 employee_id BIGINT NOT NULL REFERENCES employees(id),
 recipient VARCHAR(320), subject TEXT NOT NULL, body TEXT NOT NULL,
 status VARCHAR(20) NOT NULL CHECK(status IN ('PENDING','SENT','FAILED','NO_ADDRESS')),
 attempts INTEGER NOT NULL DEFAULT 0,
 next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 sent_at TIMESTAMPTZ
);
CREATE INDEX idx_ipr_email_pending ON ipr_email_queue(next_attempt_at) WHERE status='PENDING';
-- Append-only return versions and access evidence, including protection from generic SQL updates.
CREATE FUNCTION ipr_reject_evidence_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'IPR evidence is append-only'; END $$;
CREATE TRIGGER ipr_revision_immutable BEFORE UPDATE OR DELETE ON ipr_revisions
 FOR EACH ROW EXECUTE FUNCTION ipr_reject_evidence_mutation();
CREATE TRIGGER ipr_access_immutable BEFORE UPDATE OR DELETE ON ipr_access_log
 FOR EACH ROW EXECUTE FUNCTION ipr_reject_evidence_mutation();
INSERT INTO roles(code,description,financial_authority) VALUES
 ('VIGILANCE_OFFICER','Vigilance Officer',FALSE),('CVO','Chief Vigilance Officer',FALSE)
 ON CONFLICT(code) DO NOTHING;
INSERT INTO permissions(code,description) VALUES
 ('IPR_COLLECTION_MANAGE','Manage annual IPR collection and compliance'),
 ('IPR_ANALYTICS_VIEW','Review confidential annual IPR declarations and comparisons')
 ON CONFLICT(code) DO NOTHING;
INSERT INTO role_permissions(role_code,permission_code) VALUES
 ('HR_ADMIN','IPR_COLLECTION_MANAGE'),('HR_ADMIN_PERS','IPR_COLLECTION_MANAGE'),
 ('HR_ADMIN','IPR_ANALYTICS_VIEW'),('VIGILANCE_OFFICER','IPR_ANALYTICS_VIEW'),('CVO','IPR_ANALYTICS_VIEW')
 ON CONFLICT DO NOTHING;
