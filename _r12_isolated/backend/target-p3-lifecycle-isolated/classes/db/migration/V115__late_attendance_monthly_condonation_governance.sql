-- Monthly late-attendance condonation GOVERNANCE (final JCI workflow), layered on the accepted V114 technical reversal engine.
--   SYSTEM auto-debit -> HR_MAKER_PERS prepares -> HR_ADMIN_PERS scrutinises / returns / forwards -> HoD / CVO / Regional Manager decides
--   -> HR_ADMIN_PERS compiles -> HR_ADMIN_PERS posts approved condonations (central linked reversal, unchanged) -> cycle closed -> register.
-- The automatic debit, the ledger triggers and the single-use reversal index are NOT touched. Forward-only; V103-V114 untouched.
-- One cycle per PAYROLL ATTENDANCE PERIOD (26th previous month -> 25th of the payroll month), never a calendar month.

CREATE TABLE late_condonation_cycles (
    id BIGSERIAL PRIMARY KEY,
    payroll_year INT NOT NULL,
    payroll_month INT NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    opened_by_employee_id BIGINT NOT NULL REFERENCES employees(id),
    submitted_by_employee_id BIGINT REFERENCES employees(id),
    submitted_at TIMESTAMPTZ,
    reviewed_by_employee_id BIGINT REFERENCES employees(id),
    reviewed_at TIMESTAMPTZ,
    return_reason VARCHAR(500),
    forwarded_by_employee_id BIGINT REFERENCES employees(id),
    forwarded_at TIMESTAMPTZ,
    decision_completed_at TIMESTAMPTZ,
    compiled_by_employee_id BIGINT REFERENCES employees(id),
    compiled_at TIMESTAMPTZ,
    posted_by_employee_id BIGINT REFERENCES employees(id),
    posted_at TIMESTAMPTZ,
    closed_by_employee_id BIGINT REFERENCES employees(id),
    closed_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_lcc_period UNIQUE (payroll_year, payroll_month),
    CONSTRAINT uq_lcc_dates UNIQUE (period_start, period_end),
    CONSTRAINT ck_lcc_month CHECK (payroll_month BETWEEN 1 AND 12),
    CONSTRAINT ck_lcc_payroll_window CHECK (EXTRACT(DAY FROM period_start) = 26 AND EXTRACT(DAY FROM period_end) = 25 AND period_end > period_start AND period_end - period_start BETWEEN 27 AND 30),
    CONSTRAINT ck_lcc_status CHECK (status IN ('OPEN','SUBMITTED_TO_HR_ADMIN','RETURNED_TO_MAKER','READY_FOR_AUTHORITY','FORWARDED_TO_AUTHORITIES',
        'PARTIALLY_DECIDED','DECISION_COMPLETE','CONDONATION_POSTED','CLOSED'))
);

-- Authority-wise sub-batch. The authority is FROZEN at forwarding: later HoD / RM / CVO / posting / department changes never rewrite history.
CREATE TABLE late_condonation_batches (
    id BIGSERIAL PRIMARY KEY,
    cycle_id BIGINT NOT NULL REFERENCES late_condonation_cycles(id),
    authority_type VARCHAR(30) NOT NULL,
    authority_employee_id BIGINT NOT NULL REFERENCES employees(id),
    authority_employee_code VARCHAR(50) NOT NULL,
    authority_name VARCHAR(200) NOT NULL,
    authority_role_code VARCHAR(60) NOT NULL,
    authority_designation VARCHAR(200),
    routing_rule VARCHAR(300) NOT NULL,
    scope_label VARCHAR(300),
    forwarded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    forwarded_by_employee_id BIGINT NOT NULL REFERENCES employees(id),
    status VARCHAR(24) NOT NULL DEFAULT 'FORWARDED',
    CONSTRAINT uq_lcb_authority UNIQUE (cycle_id, authority_type, authority_employee_id),
    CONSTRAINT ck_lcb_type CHECK (authority_type IN ('HOD','CVO','REGIONAL_MANAGER','HOD_OPERATIONS_MARKETING')),
    CONSTRAINT ck_lcb_status CHECK (status IN ('FORWARDED','PARTIALLY_DECIDED','DECIDED'))
);
CREATE INDEX ix_lcb_authority ON late_condonation_batches(authority_employee_id, cycle_id);

CREATE TABLE late_condonation_records (
    id BIGSERIAL PRIMARY KEY,
    cycle_id BIGINT NOT NULL REFERENCES late_condonation_cycles(id),
    -- one live case per original penalty, across all cycles
    penalty_ledger_entry_id BIGINT NOT NULL UNIQUE REFERENCES leave_ledger_entries(id),
    daily_attendance_id BIGINT NOT NULL REFERENCES daily_attendance(id),
    employee_id BIGINT NOT NULL REFERENCES employees(id),
    attendance_date DATE NOT NULL,
    leave_type_code VARCHAR(20) NOT NULL,
    penalty_days NUMERIC(8,4) NOT NULL,
    late_instance INT NOT NULL,
    snap_designation VARCHAR(200),
    snap_department VARCHAR(200),
    snap_posting VARCHAR(200),
    snap_region VARCHAR(200),
    requires_payroll_correction BOOLEAN NOT NULL DEFAULT FALSE,
    prep_remarks VARCHAR(500),
    prep_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    prepared_by_employee_id BIGINT REFERENCES employees(id),
    prepared_at TIMESTAMPTZ,
    status VARCHAR(40) NOT NULL DEFAULT 'PREPARED',
    batch_id BIGINT REFERENCES late_condonation_batches(id),
    decided_by_employee_id BIGINT REFERENCES employees(id),
    decided_at TIMESTAMPTZ,
    decision_remark VARCHAR(500),
    clarification_response VARCHAR(500),
    clarified_by_employee_id BIGINT REFERENCES employees(id),
    clarified_at TIMESTAMPTZ,
    posted_by_employee_id BIGINT REFERENCES employees(id),
    posted_at TIMESTAMPTZ,
    reversal_ledger_entry_id BIGINT UNIQUE REFERENCES leave_ledger_entries(id),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_lcr_status CHECK (status IN ('PREPARED','PENDING_DECISION','APPROVED_FOR_CONDONATION','PENALTY_RETAINED','RETURNED_FOR_CLARIFICATION',
        'CLARIFICATION_PROVIDED','POSTED','NOT_POSTED_ALREADY_REVERSED')),
    CONSTRAINT ck_lcr_routed CHECK (status = 'PREPARED' OR batch_id IS NOT NULL),
    CONSTRAINT ck_lcr_posted CHECK ((status = 'POSTED') = (reversal_ledger_entry_id IS NOT NULL))
);
CREATE INDEX ix_lcr_cycle ON late_condonation_records(cycle_id, status);
CREATE INDEX ix_lcr_batch ON late_condonation_records(batch_id, status);
CREATE INDEX ix_lcr_employee ON late_condonation_records(employee_id, attendance_date);

CREATE TABLE late_condonation_events (
    id BIGSERIAL PRIMARY KEY,
    cycle_id BIGINT NOT NULL REFERENCES late_condonation_cycles(id),
    batch_id BIGINT REFERENCES late_condonation_batches(id),
    record_id BIGINT REFERENCES late_condonation_records(id),
    event_type VARCHAR(40) NOT NULL,
    actor_employee_id BIGINT REFERENCES employees(id),
    old_state VARCHAR(40),
    new_state VARCHAR(40),
    detail VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_lce_cycle ON late_condonation_events(cycle_id, id);

-- Audit trail is append-only; batches and cases are never deleted.
CREATE OR REPLACE FUNCTION reject_late_condonation_mutation() RETURNS trigger AS $$
BEGIN
  RAISE EXCEPTION '% rows are append-only / never deleted', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lce_no_mutation BEFORE UPDATE OR DELETE ON late_condonation_events FOR EACH ROW EXECUTE FUNCTION reject_late_condonation_mutation();
CREATE TRIGGER trg_lcr_no_delete BEFORE DELETE ON late_condonation_records FOR EACH ROW EXECUTE FUNCTION reject_late_condonation_mutation();
CREATE TRIGGER trg_lcb_no_delete BEFORE DELETE ON late_condonation_batches FOR EACH ROW EXECUTE FUNCTION reject_late_condonation_mutation();
CREATE TRIGGER trg_lcc_no_delete BEFORE DELETE ON late_condonation_cycles FOR EACH ROW EXECUTE FUNCTION reject_late_condonation_mutation();

-- The forwarded authority assignment is frozen: only the batch progress status may move.
CREATE OR REPLACE FUNCTION protect_late_condonation_batch() RETURNS trigger AS $$
BEGIN
  IF NEW.cycle_id <> OLD.cycle_id OR NEW.authority_type <> OLD.authority_type OR NEW.authority_employee_id <> OLD.authority_employee_id
     OR NEW.authority_employee_code <> OLD.authority_employee_code OR NEW.authority_name <> OLD.authority_name OR NEW.authority_role_code <> OLD.authority_role_code
     OR NEW.authority_designation IS DISTINCT FROM OLD.authority_designation OR NEW.routing_rule <> OLD.routing_rule OR NEW.scope_label IS DISTINCT FROM OLD.scope_label
     OR NEW.forwarded_at <> OLD.forwarded_at OR NEW.forwarded_by_employee_id <> OLD.forwarded_by_employee_id THEN
    RAISE EXCEPTION 'The forwarded authority snapshot of a late-condonation batch is immutable';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lcb_protect BEFORE UPDATE ON late_condonation_batches FOR EACH ROW EXECUTE FUNCTION protect_late_condonation_batch();

-- Case integrity: the case identity and the routing never change once set; a terminal authority decision is never rewritten; preparation text is frozen once the
-- cycle leaves the Maker; only the frozen batch authority may decide, and nobody decides their OWN case except the designated HoD deciding as HoD (explicit JCI exception).
CREATE OR REPLACE FUNCTION protect_late_condonation_record() RETURNS trigger AS $$
DECLARE cyc VARCHAR(32); b RECORD;
BEGIN
  IF NEW.cycle_id <> OLD.cycle_id OR NEW.penalty_ledger_entry_id <> OLD.penalty_ledger_entry_id OR NEW.employee_id <> OLD.employee_id
     OR NEW.attendance_date <> OLD.attendance_date OR NEW.penalty_days <> OLD.penalty_days OR NEW.leave_type_code <> OLD.leave_type_code THEN
    RAISE EXCEPTION 'The identity of a late-condonation case is immutable';
  END IF;
  IF OLD.batch_id IS NOT NULL AND NEW.batch_id IS DISTINCT FROM OLD.batch_id THEN
    RAISE EXCEPTION 'A late-condonation case keeps its frozen authority batch';
  END IF;
  IF (NEW.prep_remarks IS DISTINCT FROM OLD.prep_remarks OR NEW.prep_flagged <> OLD.prep_flagged) THEN
    SELECT status INTO cyc FROM late_condonation_cycles WHERE id = NEW.cycle_id;
    IF cyc NOT IN ('OPEN','RETURNED_TO_MAKER') THEN
      RAISE EXCEPTION 'The prepared snapshot is frozen once submitted to HR Personnel Admin';
    END IF;
  END IF;
  IF OLD.status IN ('APPROVED_FOR_CONDONATION','PENALTY_RETAINED','POSTED','NOT_POSTED_ALREADY_REVERSED')
     AND (NEW.decided_by_employee_id IS DISTINCT FROM OLD.decided_by_employee_id OR NEW.decided_at IS DISTINCT FROM OLD.decided_at
          OR NEW.decision_remark IS DISTINCT FROM OLD.decision_remark) THEN
    RAISE EXCEPTION 'A recorded authority decision is never rewritten';
  END IF;
  IF NEW.decided_by_employee_id IS DISTINCT FROM OLD.decided_by_employee_id AND NEW.decided_by_employee_id IS NOT NULL THEN
    SELECT * INTO b FROM late_condonation_batches WHERE id = NEW.batch_id;
    IF b.id IS NULL OR b.authority_employee_id <> NEW.decided_by_employee_id THEN
      RAISE EXCEPTION 'Only the frozen authority of the batch may decide a case';
    END IF;
    IF NEW.decided_by_employee_id = NEW.employee_id AND b.authority_type <> 'HOD' THEN
      RAISE EXCEPTION 'Self-decision is permitted only for a designated HoD deciding as HoD';
    END IF;
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_lcr_protect BEFORE UPDATE ON late_condonation_records FOR EACH ROW EXECUTE FUNCTION protect_late_condonation_record();

-- Granular DB-backed permissions. SYSTEM_ADMIN / SUPER_ADMIN receive none. Deciding is NOT a role permission: it belongs to the frozen functional authority
-- (HoD / CVO / Regional Manager) of a specific batch, so possession of any permission never exposes another authority's cases.
INSERT INTO permissions(code, description) VALUES
 ('LATE_CONDONATION_VIEW', 'View monthly late-attendance condonation cycles and cases'),
 ('LATE_CONDONATION_PREPARE', 'Open a monthly cycle, prepare cases and answer clarifications (HR Personnel Maker)'),
 ('LATE_CONDONATION_SUBMIT', 'Submit the prepared monthly set to HR Personnel Admin'),
 ('LATE_CONDONATION_HR_REVIEW', 'Scrutinise a submitted monthly set and accept it'),
 ('LATE_CONDONATION_RETURN_TO_MAKER', 'Return a submitted monthly set to the Maker with a reason'),
 ('LATE_CONDONATION_FORWARD', 'Resolve competent authorities and forward authority-wise batches'),
 ('LATE_CONDONATION_COMPILE', 'Compile the returned authority decisions'),
 ('LATE_CONDONATION_POST_REVERSAL', 'Post approved condonations as linked reversals'),
 ('LATE_CONDONATION_CLOSE_CYCLE', 'Close a completed monthly cycle'),
 ('LATE_CONDONATION_REPORT', 'Generate the monthly late-attendance and condonation register')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_MAKER_PERS', 'LATE_CONDONATION_VIEW'), ('HR_MAKER_PERS', 'LATE_CONDONATION_PREPARE'), ('HR_MAKER_PERS', 'LATE_CONDONATION_SUBMIT'),
 ('HR_ADMIN_PERS', 'LATE_CONDONATION_VIEW'), ('HR_ADMIN_PERS', 'LATE_CONDONATION_HR_REVIEW'), ('HR_ADMIN_PERS', 'LATE_CONDONATION_RETURN_TO_MAKER'),
 ('HR_ADMIN_PERS', 'LATE_CONDONATION_FORWARD'), ('HR_ADMIN_PERS', 'LATE_CONDONATION_COMPILE'), ('HR_ADMIN_PERS', 'LATE_CONDONATION_POST_REVERSAL'),
 ('HR_ADMIN_PERS', 'LATE_CONDONATION_CLOSE_CYCLE'), ('HR_ADMIN_PERS', 'LATE_CONDONATION_REPORT')
ON CONFLICT DO NOTHING;
