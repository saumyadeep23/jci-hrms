\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '30s';

DO $$
DECLARE
    application cpf_application%ROWTYPE;
    employee_id_value bigint;
    purpose_code text;
    refundable boolean;
    before_record jsonb;
    after_record jsonb;
    old_allocations jsonb;
BEGIN
    SELECT * INTO STRICT application FROM cpf_application
    WHERE application_number = 'CPFA/2026-2027/0001' AND employee_code = '2811'
    FOR UPDATE;
    IF application.applied_amount <> 244800 THEN
        RAISE EXCEPTION 'Application amount differs from confirmed amount 244800; no changes made.';
    END IF;
    SELECT p.code, t.is_refundable INTO STRICT purpose_code, refundable
    FROM cpf_withdrawal_purpose_master p JOIN cpf_withdrawal_type_master t ON t.id = p.type_id
    WHERE p.id = application.purpose_id;
    IF purpose_code <> 'TEMPORARY_HARDSHIP' OR NOT refundable THEN
        RAISE EXCEPTION 'This is not the confirmed temporary CPF loan; no changes made.';
    END IF;
    SELECT id INTO STRICT employee_id_value FROM employees WHERE employee_code = '2811' AND deleted_at IS NULL;
    IF application.disbursed_at IS NOT NULL OR EXISTS (
        SELECT 1 FROM cpf_loan_applications WHERE cpf_application_id = application.id
    ) OR EXISTS (
        SELECT 1 FROM cpf_trust_member_ledger_entries
        WHERE employee_id = employee_id_value AND reference_doc_no = application.application_number
    ) OR EXISTS (
        SELECT 1 FROM cpf_application_ledger_allocation
        WHERE application_id = application.id AND recovered_amount <> 0
    ) THEN
        RAISE EXCEPTION 'Disbursement, linked loan, ledger posting or recovery exists. Sanction-only undo blocked; no changes made.';
    END IF;
    IF application.status = 'APPLIED' AND application.sanctioned_amount IS NULL AND application.sanctioned_at IS NULL
       AND NOT EXISTS (SELECT 1 FROM cpf_application_ledger_allocation WHERE application_id = application.id) THEN
        RAISE NOTICE 'Application is already APPLIED with no sanction; nothing changed.';
        RETURN;
    END IF;
    IF application.status <> 'SANCTIONED' THEN
        RAISE EXCEPTION 'Expected SANCTIONED, found %. No changes made.', application.status;
    END IF;
    IF EXISTS (SELECT 1 FROM cpf_application a WHERE a.employee_code = application.employee_code
        AND a.purpose_id = application.purpose_id AND a.status = 'APPLIED' AND a.id <> application.id) THEN
        RAISE EXCEPTION 'Another pending application exists for the same purpose; no changes made.';
    END IF;
    SELECT COALESCE(jsonb_agg(to_jsonb(a)), '[]'::jsonb) INTO old_allocations
    FROM cpf_application_ledger_allocation a WHERE a.application_id = application.id;
    before_record := jsonb_build_object('application', to_jsonb(application), 'headAllocations', old_allocations);

    -- These are unposted sanctioned allocations, not CPF fund movements. Their complete prior
    -- contents are retained in the immutable audit event below, in the same transaction.
    DELETE FROM cpf_application_ledger_allocation WHERE application_id = application.id;
    UPDATE cpf_application SET status = 'APPLIED', sanctioned_amount = NULL, tenure_months = NULL,
        calculated_emi = NULL, sanctioned_at = NULL WHERE id = application.id;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'public'
        AND table_name = 'cpf_application' AND column_name = 'sanction_date') THEN
        EXECUTE 'UPDATE cpf_application SET sanction_date = NULL WHERE id = $1' USING application.id;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'public'
        AND table_name = 'cpf_application' AND column_name = 'recovery_start_date') THEN
        EXECUTE 'UPDATE cpf_application SET recovery_start_date = NULL WHERE id = $1' USING application.id;
    END IF;
    SELECT jsonb_build_object('application', to_jsonb(a), 'headAllocations', '[]'::jsonb,
        'correction', 'UNDO_WRONG_SANCTION',
        'reason', 'Wrongly sanctioned temporary CPF loan; restored for re-verification at user request.')
    INTO after_record FROM cpf_application a WHERE a.id = application.id;
    -- EmployeeCpfSanction is an employee-linked financial audit event. The UUID application
    -- identity and full original sanction are preserved inside the JSON snapshots.
    INSERT INTO audit_logs(entity_name, entity_id, action, acting_username, before_state, after_state, created_at)
    VALUES ('EmployeeCpfSanction', employee_id_value, 'UPDATE', 'db-maintenance/' || current_user,
        before_record, after_record, clock_timestamp());
END $$;

SELECT application_number, employee_code, status, applied_amount, sanctioned_amount, sanctioned_at
FROM cpf_application WHERE application_number = 'CPFA/2026-2027/0001' AND employee_code = '2811';
COMMIT;
