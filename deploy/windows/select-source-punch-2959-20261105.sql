-- Explicit user-authorised exclusion of the inspected BAS source IN punch only.
SELECT p.id AS punch_id,p.employee_id,p.attendance_date,e.employee_code,
       NULL::bigint AS correction_id,l.id AS leave_id,l.status AS leave_status,
       to_jsonb(p) AS punch_before,NULL::jsonb AS correction_before,to_jsonb(l) AS leave_before
FROM mobile_punches p JOIN employees e ON e.id=p.employee_id
JOIN bas_staged_rows s ON s.id=89665 AND s.employee_id=p.employee_id
 AND s.batch_id=p.bas_import_batch_id AND s.attendance_date=p.attendance_date
 AND s.proposed_in_time=p.punch_time
JOIN leave_applications l ON l.id=245 AND l.employee_id=p.employee_id
 AND p.attendance_date BETWEEN l.start_date AND l.end_date
 AND l.status='APPROVED' AND l.leave_session='FULL_DAY' AND l.deleted_at IS NULL
WHERE p.id=23172 AND p.employee_id=242 AND e.employee_code='2959'
 AND p.attendance_date=DATE '2026-11-05' AND p.source='BAS_IMPORT'
 AND p.bas_import_batch_id=21 AND p.punch_type='IN'
 AND p.punch_time=TIMESTAMPTZ '2026-11-05 10:01:00+05:30'
 AND p.review_status <> 'REJECTED'
