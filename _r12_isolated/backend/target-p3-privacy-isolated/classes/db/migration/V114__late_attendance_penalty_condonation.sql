-- Late-attendance CL penalty condonation / administrative reversal.
-- The automatic 0.5-day debit (AttendanceLeaveDeductionService, ledger source AUTO_LATE_DEDUCTION) is UNCHANGED and remains the system of record.
-- A penalty is only ever neutralised by a LINKED, immutable +0.5 ledger entry (leave_ledger_entries.reversal_of_entry_id, source
-- ATTENDANCE_PENALTY_REFUND, already single-use through uq_leave_ledger_reversal_once). The original debit is never updated or deleted.
-- Forward-only: V103-V113 are untouched.

CREATE TABLE late_penalty_condonation_policy (
    id BIGSERIAL PRIMARY KEY,
    condonation_window_working_days INT NOT NULL,
    effective_from DATE NOT NULL,
    source_reference VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_condonation_window_positive CHECK (condonation_window_working_days BETWEEN 1 AND 60),
    CONSTRAINT uq_condonation_policy_effective UNIQUE (effective_from)
);
INSERT INTO late_penalty_condonation_policy(condonation_window_working_days, effective_from, source_reference)
VALUES (3, DATE '2000-01-01', 'Condonation request must be raised within 3 working days of the late attendance (configurable here; add a later effective_from row to change)');

CREATE TABLE late_penalty_reversal_requests (
    id BIGSERIAL PRIMARY KEY,
    request_type VARCHAR(20) NOT NULL,
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    daily_attendance_id BIGINT NOT NULL REFERENCES daily_attendance(id),
    attendance_date DATE NOT NULL,
    original_ledger_entry_id BIGINT NOT NULL REFERENCES leave_ledger_entries(id),
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    reason VARCHAR(500) NOT NULL,
    requested_by_employee_id BIGINT NOT NULL REFERENCES employees(id),
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    window_days_applied INT,
    window_deadline DATE,
    designated_approver_id BIGINT REFERENCES employees(id),
    decided_by_employee_id BIGINT REFERENCES employees(id),
    decided_at TIMESTAMPTZ,
    decision_remarks VARCHAR(500),
    reversal_ledger_entry_id BIGINT UNIQUE REFERENCES leave_ledger_entries(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_lpr_type CHECK (request_type IN ('CONDONATION','ADMIN_CORRECTION')),
    CONSTRAINT ck_lpr_status CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    CONSTRAINT ck_lpr_reason CHECK (length(btrim(reason)) >= 5),
    -- maker/checker integrity: nobody decides their own penalty, and a condonation is never decided by whoever raised it
    CONSTRAINT ck_lpr_no_self_decision CHECK (decided_by_employee_id IS NULL OR decided_by_employee_id <> employee_id),
    CONSTRAINT ck_lpr_maker_checker CHECK (request_type <> 'CONDONATION' OR decided_by_employee_id IS NULL OR decided_by_employee_id <> requested_by_employee_id),
    CONSTRAINT ck_lpr_decided_shape CHECK (
        (status = 'PENDING' AND decided_at IS NULL AND reversal_ledger_entry_id IS NULL)
     OR (status = 'REJECTED' AND decided_at IS NOT NULL AND decided_by_employee_id IS NOT NULL AND reversal_ledger_entry_id IS NULL)
     OR (status = 'APPROVED' AND decided_at IS NOT NULL AND decided_by_employee_id IS NOT NULL AND reversal_ledger_entry_id IS NOT NULL)),
    CONSTRAINT ck_lpr_admin_immediate CHECK (request_type <> 'ADMIN_CORRECTION' OR status = 'APPROVED')
);
-- One live (pending or approved) request per original debit: a duplicate condonation, and a condonation racing an administrative
-- correction (or vice versa), can never both succeed. Rejected requests do not block a later, differently-authorised attempt.
CREATE UNIQUE INDEX uq_lpr_one_live_per_debit ON late_penalty_reversal_requests(original_ledger_entry_id) WHERE status IN ('PENDING','APPROVED');
CREATE INDEX ix_lpr_employee ON late_penalty_reversal_requests(employee_id, attendance_date);
CREATE INDEX ix_lpr_status ON late_penalty_reversal_requests(status, requested_at);
CREATE INDEX ix_lpr_approver ON late_penalty_reversal_requests(designated_approver_id, status);

CREATE TABLE late_penalty_reversal_events (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL REFERENCES late_penalty_reversal_requests(id),
    event_type VARCHAR(30) NOT NULL,
    actor_employee_id BIGINT REFERENCES employees(id),
    detail VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_lpr_event_type CHECK (event_type IN ('CONDONATION_REQUESTED','CONDONATION_APPROVED','CONDONATION_REJECTED','ADMIN_CORRECTION_POSTED'))
);
CREATE INDEX ix_lpr_events_request ON late_penalty_reversal_events(request_id, id);

-- A decided request and the audit trail are history: they can never be edited or removed (a PENDING request may only be decided, once).
CREATE OR REPLACE FUNCTION protect_late_penalty_reversal_request() RETURNS trigger AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'Late penalty reversal requests are never deleted';
  END IF;
  IF OLD.status <> 'PENDING' THEN
    RAISE EXCEPTION 'A decided late penalty reversal request is immutable';
  END IF;
  IF NEW.employee_id <> OLD.employee_id OR NEW.daily_attendance_id <> OLD.daily_attendance_id
     OR NEW.original_ledger_entry_id <> OLD.original_ledger_entry_id OR NEW.reason <> OLD.reason
     OR NEW.requested_by_employee_id <> OLD.requested_by_employee_id OR NEW.request_type <> OLD.request_type THEN
    RAISE EXCEPTION 'The content of a late penalty reversal request cannot be edited';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lpr_protect BEFORE UPDATE OR DELETE ON late_penalty_reversal_requests
  FOR EACH ROW EXECUTE FUNCTION protect_late_penalty_reversal_request();

CREATE OR REPLACE FUNCTION reject_late_penalty_event_mutation() RETURNS trigger AS $$
BEGIN
  RAISE EXCEPTION 'Late penalty reversal audit events are append-only';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lpr_events_no_mutation BEFORE UPDATE OR DELETE ON late_penalty_reversal_events
  FOR EACH ROW EXECUTE FUNCTION reject_late_penalty_event_mutation();

-- Granular, DB-backed permissions. SYSTEM_ADMIN is deliberately given none of them (it is not a business role); the requester of a
-- condonation for HERSELF needs no permission (any employee may request for own penalty), the REQUEST permission is only for acting on behalf of others.
INSERT INTO permissions(code, description) VALUES
 ('ATTENDANCE_LATE_CONDONATION_REQUEST', 'Raise a late-attendance condonation request on behalf of another employee, within scope'),
 ('ATTENDANCE_LATE_CONDONATION_VIEW', 'View late-attendance CL penalties and condonation / reversal requests within scope'),
 ('ATTENDANCE_LATE_CONDONATION_APPROVE', 'Approve or reject a late-attendance condonation request within scope'),
 ('ATTENDANCE_CL_PENALTY_REVERSE', 'Post an administrative correction (linked reversal) of an automatic late-attendance CL penalty, within scope')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS', 'ATTENDANCE_LATE_CONDONATION_REQUEST'),
 ('HR_MAKER_PERS', 'ATTENDANCE_LATE_CONDONATION_VIEW'),
 ('HR_ADMIN_PERS', 'ATTENDANCE_LATE_CONDONATION_VIEW'),
 ('HR_ADMIN_PERS', 'ATTENDANCE_LATE_CONDONATION_APPROVE'),
 ('HR_ADMIN_PERS', 'ATTENDANCE_CL_PENALTY_REVERSE')
ON CONFLICT DO NOTHING;
