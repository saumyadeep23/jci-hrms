CREATE TABLE office_attendance_concessions (
    id BIGSERIAL PRIMARY KEY,
    attendance_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','APPROVED')),
    full_day_relaxation BOOLEAN NOT NULL DEFAULT FALSE,
    revised_start_time TIME,
    revised_end_time TIME,
    late_grace_minutes INTEGER NOT NULL DEFAULT 0 CHECK (late_grace_minutes >= 0 AND late_grace_minutes <= 720),
    early_departure_grace_minutes INTEGER NOT NULL DEFAULT 0 CHECK (early_departure_grace_minutes >= 0 AND early_departure_grace_minutes <= 720),
    evidence_reference VARCHAR(300),
    supersedes_concession_id BIGINT REFERENCES office_attendance_concessions(id),
    created_by_employee_id BIGINT NOT NULL REFERENCES employees(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    approved_by_employee_id BIGINT REFERENCES employees(id),
    approved_at TIMESTAMPTZ,
    CONSTRAINT ck_office_attendance_concession_content CHECK (
      full_day_relaxation OR revised_start_time IS NOT NULL OR revised_end_time IS NOT NULL
      OR late_grace_minutes > 0 OR early_departure_grace_minutes > 0
    ),
    CONSTRAINT ck_office_attendance_concession_approval CHECK (
      (status = 'DRAFT' AND approved_by_employee_id IS NULL AND approved_at IS NULL)
      OR (status = 'APPROVED' AND approved_by_employee_id IS NOT NULL AND approved_at IS NOT NULL)
    )
);

CREATE TABLE office_attendance_concession_targets (
    id BIGSERIAL PRIMARY KEY,
    concession_id BIGINT NOT NULL REFERENCES office_attendance_concessions(id) ON DELETE CASCADE,
    target_type VARCHAR(16) NOT NULL CHECK (target_type IN ('ALL','OFFICE','REGION','DPC')),
    target_id BIGINT,
    CONSTRAINT ck_office_attendance_concession_target CHECK (
      (target_type = 'ALL' AND target_id IS NULL) OR (target_type <> 'ALL' AND target_id IS NOT NULL)
    ),
    CONSTRAINT uq_office_attendance_concession_target UNIQUE (concession_id, target_type, target_id)
);
CREATE UNIQUE INDEX ux_office_attendance_concession_one_all_target ON office_attendance_concession_targets(concession_id) WHERE target_type = 'ALL';

CREATE TABLE office_attendance_concession_email_deliveries (
    id BIGSERIAL PRIMARY KEY,
    concession_id BIGINT NOT NULL REFERENCES office_attendance_concessions(id) ON DELETE CASCADE,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    email_address VARCHAR(255),
    status VARCHAR(20) NOT NULL CHECK (status IN ('SENT','FAILED','SKIPPED_NO_EMAIL')),
    attempts INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(500),
    sent_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_office_attendance_concession_email UNIQUE(concession_id, employee_id)
);

CREATE INDEX ix_office_attendance_concession_approved_date ON office_attendance_concessions(attendance_date) WHERE status = 'APPROVED';

-- Concessions are audit records, not editable calendar entries.  The only permitted
-- transition is the service's DRAFT -> APPROVED transition; a mistaken approval is
-- remedied by a separately approved row linked through supersedes_concession_id.
CREATE OR REPLACE FUNCTION enforce_office_attendance_concession_immutability()
RETURNS TRIGGER AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'Office attendance concessions cannot be deleted; create a superseding concession instead';
  END IF;
  IF OLD.status <> 'DRAFT' OR NEW.status <> 'APPROVED'
     OR NEW.attendance_date IS DISTINCT FROM OLD.attendance_date
     OR NEW.full_day_relaxation IS DISTINCT FROM OLD.full_day_relaxation
     OR NEW.revised_start_time IS DISTINCT FROM OLD.revised_start_time
     OR NEW.revised_end_time IS DISTINCT FROM OLD.revised_end_time
     OR NEW.late_grace_minutes IS DISTINCT FROM OLD.late_grace_minutes
     OR NEW.early_departure_grace_minutes IS DISTINCT FROM OLD.early_departure_grace_minutes
     OR NEW.evidence_reference IS DISTINCT FROM OLD.evidence_reference
     OR NEW.supersedes_concession_id IS DISTINCT FROM OLD.supersedes_concession_id
     OR NEW.created_by_employee_id IS DISTINCT FROM OLD.created_by_employee_id
     OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
    RAISE EXCEPTION 'Office attendance concessions are immutable; only draft approval is permitted';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_office_attendance_concession_immutable
BEFORE UPDATE OR DELETE ON office_attendance_concessions
FOR EACH ROW EXECUTE FUNCTION enforce_office_attendance_concession_immutability();

INSERT INTO permissions(code, description) VALUES
  ('ATTENDANCE_OFFICE_CONCESSION_MANAGE', 'Create and approve office attendance concessions')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
  ('HR_ADMIN', 'ATTENDANCE_OFFICE_CONCESSION_MANAGE')
ON CONFLICT DO NOTHING;
