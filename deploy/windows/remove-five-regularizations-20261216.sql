\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '15s';
SET LOCAL statement_timeout = '60s';
LOCK TABLE attendance_regularization_applications, attendance_period_finalisations IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE requested_removals(employee_code text, attendance_date date) ON COMMIT DROP;
INSERT INTO requested_removals VALUES
 ('2822', DATE '2026-11-02'),
 ('2825', DATE '2026-11-02'),
 ('2929', DATE '2026-11-05'),
 ('2937', DATE '2026-11-06'),
 ('2937', DATE '2026-11-13');

CREATE TEMP TABLE removal_candidates ON COMMIT DROP AS
SELECT r.*, e.employee_code, to_jsonb(r) AS request_before
FROM attendance_regularization_applications r
JOIN employees e ON e.id = r.employee_id
JOIN requested_removals t ON t.employee_code = e.employee_code AND t.attendance_date = r.attendance_date;

DO $$
BEGIN
 IF EXISTS (SELECT 1 FROM attendance_period_finalisations
            WHERE cycle_year = 2026 AND cycle_month = 11 AND status = 'FINALISED') THEN
   RAISE EXCEPTION 'November 2026 attendance is finalised. No requests removed.';
 END IF;
 IF EXISTS (SELECT 1 FROM removal_candidates WHERE approval_status <> 'PENDING') THEN
   RAISE EXCEPTION 'A selected request has already been decided. No requests removed.';
 END IF;
 IF EXISTS (SELECT 1 FROM requested_removals t
   WHERE (SELECT count(*) FROM removal_candidates c
          WHERE c.employee_code=t.employee_code AND c.attendance_date=t.attendance_date) > 1) THEN
   RAISE EXCEPTION 'Multiple requests exist for a selected day. Inspect before removing.';
 END IF;
 IF EXISTS (SELECT 1 FROM requested_removals t
   WHERE NOT EXISTS (SELECT 1 FROM removal_candidates c WHERE c.employee_code=t.employee_code AND c.attendance_date=t.attendance_date)
     AND NOT EXISTS (SELECT 1 FROM attendance_audit_events a
       WHERE a.event_type='REGULARIZATION_REMOVED_20261216'
         AND a.attendance_date=t.attendance_date
         AND a.detail::jsonb->>'employee_code'=t.employee_code)) THEN
   RAISE EXCEPTION 'A screenshot request is missing and has no prior removal audit. No changes made.';
 END IF;
END $$;

-- Archive the entire original request atomically before removing it from workflow.
INSERT INTO attendance_audit_events
 (event_type,actor_type,actor_name,subject_employee_id,attendance_date,reference_type,reference_id,outcome_code,detail)
SELECT 'REGULARIZATION_REMOVED_20261216','SYSTEM','user-authorised-maintenance',
 employee_id,attendance_date,'REGULARIZATION',id::text,'REMOVED',
 jsonb_build_object('reason','User requested removal of the five pending requests shown in November 2026 payroll attendance screenshot',
                    'employee_code',employee_code,'request_before',request_before)::text
FROM removal_candidates;

DELETE FROM attendance_regularization_applications r USING removal_candidates c WHERE r.id=c.id;
DO $$ BEGIN
 IF EXISTS (SELECT 1 FROM attendance_regularization_applications r JOIN removal_candidates c ON r.id=c.id) THEN
   RAISE EXCEPTION 'Post-removal verification failed';
 END IF;
END $$;
SELECT employee_code,to_char(attendance_date,'DD-MM-YYYY') AS attendance_date,id AS removed_request_id
FROM removal_candidates ORDER BY employee_code,attendance_date;
COMMIT;
