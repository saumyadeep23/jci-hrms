\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
DO $correction$
DECLARE
    cl leave_balances%ROWTYPE;
    rh leave_balances%ROWTYPE;
    emp bigint;
    ref constant text := 'HR-INSTRUCTION-2820-20261204-CL2-RH2';
BEGIN
    SELECT id INTO STRICT emp FROM employees WHERE employee_code='2820' AND deleted_at IS NULL;
    SELECT b.* INTO STRICT cl FROM leave_balances b JOIN leave_types t ON t.id=b.leave_type_id
      WHERE b.employee_id=emp AND b.year=2026 AND t.code='CL' FOR UPDATE OF b;
    SELECT b.* INTO STRICT rh FROM leave_balances b JOIN leave_types t ON t.id=b.leave_type_id
      WHERE b.employee_id=emp AND b.year=2026 AND t.code='RH' FOR UPDATE OF b;
    IF EXISTS (SELECT 1 FROM leave_ledger_entries WHERE employee_id=emp AND sanction_reference=ref) THEN
        RAISE NOTICE 'Correction already recorded; no further changes made.';
        RETURN;
    END IF;
    IF cl.id<>842 OR emp<>121 OR cl.credited_days<>2 OR cl.used_days<>2
       OR cl.reserved_days<>0 OR cl.buffer_days<>0 OR cl.reserved_buffer_days<>0
       OR cl.projection_version<>4 OR cl.authority_state<>'LEGACY' THEN
        RAISE EXCEPTION 'CL record changed since inspection. No correction applied; inspect current balances.';
    END IF;
    IF rh.credited_days-rh.used_days-rh.reserved_days<>2 OR rh.buffer_days<>0 THEN
        RAISE EXCEPTION 'RH no longer equals 2. No correction applied; inspect current balances.';
    END IF;
    INSERT INTO leave_ledger_entries
      (employee_id,leave_type_id,entry_date,delta_days,description,source,
       transaction_category,pre_balance,post_balance,pre_buffer,post_buffer,sanction_reference,actor_kind)
    VALUES (emp,cl.leave_type_id,DATE '2026-12-04',2,
      'Legacy CL balance correction per HR instruction dated 04-12-2026: available CL 0 to 2; used days retained. Executed by DB role ' || current_user,
      'MIGRATION_OPENING_BALANCE','BALANCE_CORRECTION',0,2,0,0,ref,'SYSTEM');
    UPDATE leave_balances SET credited_days=4,updated_at=now(),projection_version=projection_version+1 WHERE id=cl.id;
    IF NOT EXISTS (SELECT 1 FROM leave_balances WHERE id=cl.id AND credited_days-used_days-reserved_days=2) THEN
        RAISE EXCEPTION 'Balance verification failed';
    END IF;
END
$correction$;
SELECT e.employee_code,t.code,b.credited_days,b.used_days,b.reserved_days,
       b.credited_days-b.used_days-b.reserved_days AS available_days
FROM leave_balances b JOIN employees e ON e.id=b.employee_id JOIN leave_types t ON t.id=b.leave_type_id
WHERE e.employee_code='2820' AND e.deleted_at IS NULL AND b.year=2026 AND t.code IN ('CL','RH') ORDER BY t.code;
COMMIT;
