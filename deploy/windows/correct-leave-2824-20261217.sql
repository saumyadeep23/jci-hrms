\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
DO $correction$
DECLARE
    cl leave_balances%ROWTYPE;
    emp bigint;
    available numeric;
    ref constant text := 'HR-INSTRUCTION-2824-20261217-CL2';
BEGIN
    SELECT id INTO STRICT emp FROM employees
    WHERE employee_code = '2824' AND deleted_at IS NULL;

    SELECT b.* INTO STRICT cl FROM leave_balances b
    JOIN leave_types t ON t.id = b.leave_type_id
    WHERE b.employee_id = emp AND b.year = 2026 AND t.code = 'CL'
    FOR UPDATE OF b;

    IF cl.authority_state IS DISTINCT FROM 'LEGACY'
       OR cl.buffer_days IS DISTINCT FROM 0
       OR cl.reserved_buffer_days IS DISTINCT FROM 0 THEN
        RAISE EXCEPTION 'CL record is outside the legacy correction workflow';
    END IF;

    available := cl.credited_days - cl.used_days - cl.reserved_days;
    IF available = 2 THEN
        RETURN;
    END IF;
    IF EXISTS (SELECT 1 FROM leave_ledger_entries WHERE employee_id = emp AND sanction_reference = ref) THEN
        RAISE EXCEPTION 'Correction was already recorded and balance has since changed';
    END IF;

    INSERT INTO leave_ledger_entries
      (employee_id, leave_type_id, entry_date, delta_days, description, source,
       transaction_category, pre_balance, post_balance, pre_buffer, post_buffer, sanction_reference, actor_kind)
    VALUES (emp, cl.leave_type_id, DATE '2026-12-17', 2 - available,
      'Legacy CL balance correction per HR instruction dated 17-12-2026. Executed by DB role ' || current_user,
      'MIGRATION_OPENING_BALANCE', 'BALANCE_CORRECTION', available, 2, 0, 0, ref, 'SYSTEM');

    UPDATE leave_balances
    SET credited_days = cl.used_days + cl.reserved_days + 2,
        updated_at = now(), projection_version = projection_version + 1
    WHERE id = cl.id;

    IF NOT EXISTS (SELECT 1 FROM leave_balances WHERE id = cl.id AND credited_days - used_days - reserved_days = 2) THEN
        RAISE EXCEPTION 'Balance verification failed';
    END IF;
END
$correction$;
COMMIT;

SELECT e.employee_code, t.code, b.year,
       b.credited_days - b.used_days - b.reserved_days AS available_days
FROM leave_balances b
JOIN employees e ON e.id = b.employee_id
JOIN leave_types t ON t.id = b.leave_type_id
WHERE e.employee_code = '2824' AND e.deleted_at IS NULL AND b.year = 2026 AND t.code = 'CL';
