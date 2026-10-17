-- BAS workbook replacement must never delete original punch evidence.  Permit only the
-- explicit, terminal supersession transition used by the HR/SYSTEM-admin re-import flow.
CREATE OR REPLACE FUNCTION mobile_punches_protect() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'PUNCH_EVIDENCE_IMMUTABLE: a punch is never deleted';
    END IF;

    IF OLD.review_status <> 'REJECTED'
       AND NEW.review_status = 'REJECTED'
       AND NEW.rejection_code = 'BAS_REIMPORT_SUPERSEDED'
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
