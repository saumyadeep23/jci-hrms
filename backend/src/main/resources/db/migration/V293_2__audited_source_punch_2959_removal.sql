-- Retain immutable punch evidence while permitting a proven leave-overlap correction.
CREATE OR REPLACE FUNCTION mobile_punches_protect() RETURNS trigger AS $$
BEGIN
    -- Single source punch removal explicitly authorised after inspecting BAS evidence.
    IF TG_OP = 'UPDATE' THEN
        IF OLD.id=23172 AND OLD.employee_id=242 AND OLD.attendance_date=DATE '2026-11-05'
           AND OLD.source='BAS_IMPORT' AND OLD.bas_import_batch_id=21 AND OLD.punch_type='IN'
           AND OLD.punch_time=TIMESTAMPTZ '2026-11-05 10:01:00+05:30'
           AND OLD.review_status <> 'REJECTED' AND NEW.review_status='REJECTED'
           AND NEW.rejection_code='SOURCE_LEAVE_OVERLAP'
           AND (to_jsonb(NEW)-'review_status'-'rejection_code') =
               (to_jsonb(OLD)-'review_status'-'rejection_code')
           AND EXISTS (
               SELECT 1 FROM leave_applications l
               WHERE l.id=245 AND l.employee_id=OLD.employee_id
                 AND OLD.attendance_date BETWEEN l.start_date AND l.end_date
                 AND l.status='APPROVED' AND l.leave_session='FULL_DAY' AND l.deleted_at IS NULL
           )
           AND EXISTS (
               SELECT 1 FROM bas_staged_rows s WHERE s.id=89665
                 AND s.employee_id=OLD.employee_id AND s.attendance_date=OLD.attendance_date
                 AND s.batch_id=OLD.bas_import_batch_id AND s.proposed_in_time=OLD.punch_time
           )
           AND EXISTS (
               SELECT 1 FROM attendance_audit_events a
               WHERE a.event_type='SOURCE_LEAVE_CLEANUP_20261214'
                 AND a.reference_type='MOBILE_PUNCH' AND a.reference_id=OLD.id::text
                 AND a.subject_employee_id=OLD.employee_id AND a.attendance_date=OLD.attendance_date
                 AND a.outcome_code='LEAVE_OVERLAP_REMOVED'
                 AND (CASE WHEN a.event_type='SOURCE_LEAVE_CLEANUP_20261214'
                      THEN a.detail::jsonb ELSE '{}'::jsonb END)->'punch_before'=to_jsonb(OLD)
           ) THEN
            RETURN NEW;
        END IF;
    END IF;

    -- Explicit, audited removal of a manual BAS correction overlapping full-day leave.
    -- All original evidence fields remain immutable; rejected punches stay terminal.
    IF TG_OP = 'UPDATE' THEN
        IF OLD.review_status <> 'REJECTED'
           AND NEW.review_status = 'REJECTED'
           AND NEW.rejection_code = 'MANUAL_LEAVE_OVERLAP'
           AND OLD.source = 'BAS_IMPORT'
           AND (to_jsonb(NEW) - 'review_status' - 'rejection_code') =
               (to_jsonb(OLD) - 'review_status' - 'rejection_code')
           AND EXISTS (
               SELECT 1 FROM attendance_audit_events a
               JOIN bas_row_corrections c ON c.id = ((CASE WHEN a.event_type = 'MANUAL_LEAVE_CLEANUP_20261214' THEN a.detail::jsonb ELSE '{}'::jsonb END)->>'correction_id')::bigint
               JOIN bas_staged_rows s ON s.id = c.staged_row_id
               JOIN leave_applications l ON l.id = ((CASE WHEN a.event_type = 'MANUAL_LEAVE_CLEANUP_20261214' THEN a.detail::jsonb ELSE '{}'::jsonb END)->>'leave_id')::bigint
               WHERE a.event_type = 'MANUAL_LEAVE_CLEANUP_20261214'
                 AND a.reference_type = 'MOBILE_PUNCH' AND a.reference_id = OLD.id::text
                 AND a.outcome_code = 'LEAVE_OVERLAP_REMOVED'
                 AND a.subject_employee_id = OLD.employee_id
                 AND a.attendance_date = OLD.attendance_date
                 AND (CASE WHEN a.event_type = 'MANUAL_LEAVE_CLEANUP_20261214' THEN a.detail::jsonb ELSE '{}'::jsonb END)->'punch_before' = to_jsonb(OLD)
                 AND s.employee_id = OLD.employee_id AND s.attendance_date = OLD.attendance_date
                 AND s.batch_id = OLD.bas_import_batch_id AND c.corrected_value = OLD.punch_time
                 AND c.original_value IS NULL
                 AND c.correction_type = CASE OLD.punch_type
                     WHEN 'IN' THEN 'ADD_MISSING_IN' WHEN 'OUT' THEN 'ADD_MISSING_OUT' END
                 AND l.employee_id = OLD.employee_id AND l.deleted_at IS NULL
                 AND OLD.attendance_date BETWEEN l.start_date AND l.end_date
                 AND l.status IN ('APPROVED','PENDING_APPROVAL') AND l.leave_session = 'FULL_DAY'
           ) THEN
            RETURN NEW;
        END IF;
    END IF;

    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'PUNCH_EVIDENCE_IMMUTABLE: a punch is never deleted';
    END IF;

    IF OLD.review_status <> 'REJECTED'
       AND NEW.review_status = 'REJECTED'
       AND NEW.rejection_code IN ('BAS_REIMPORT_SUPERSEDED', 'BAS_APPLY_ROLLED_BACK')
       AND NEW.employee_id IS NOT DISTINCT FROM OLD.employee_id
       AND NEW.punch_time IS NOT DISTINCT FROM OLD.punch_time
       AND NEW.punch_type IS NOT DISTINCT FROM OLD.punch_type
       AND NEW.latitude IS NOT DISTINCT FROM OLD.latitude
       AND NEW.longitude IS NOT DISTINCT FROM OLD.longitude
       AND NEW.client_uuid IS NOT DISTINCT FROM OLD.client_uuid
       AND NEW.attendance_date IS NOT DISTINCT FROM OLD.attendance_date
       AND NEW.client_captured_at IS NOT DISTINCT FROM OLD.client_captured_at
       AND NEW.server_received_at IS NOT DISTINCT FROM OLD.server_received_at
       AND NEW.device_id IS NOT DISTINCT FROM OLD.device_id
       AND NEW.registered_device_id IS NOT DISTINCT FROM OLD.registered_device_id
       AND NEW.verification_result IS NOT DISTINCT FROM OLD.verification_result
       AND NEW.source IS NOT DISTINCT FROM OLD.source THEN
        RETURN NEW;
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
