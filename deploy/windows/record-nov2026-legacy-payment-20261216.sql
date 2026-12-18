\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';
SELECT set_config('hrms.legacy_recording_actor', :'actor', true);
SELECT set_config('hrms.legacy_expected_version', :'expected_version', true);
SELECT set_config('hrms.legacy_target_batch_id', :'target_batch_id', true);
SELECT set_config('hrms.legacy_expected_import_id', :'expected_import_id', true);
SELECT set_config('hrms.legacy_expected_batch_no', :'expected_batch_no', true);
LOCK TABLE payroll_batches, payroll_monthly_records, remittance_allocations, remittance_items IN SHARE ROW EXCLUSIVE MODE;
DO $legacy$
DECLARE
    b payroll_batches%ROWTYPE;
    figures record;
    original jsonb;
    updated jsonb;
    marker constant text := 'LEGACY_PAYROLL_NOV2026_PAID_20261130';
    detail constant text := 'LEGACY_PAYROLL_NOV2026_PAID_20261130: User confirmed November 2026 salary was already credited through the previous system on 30-11-2026. Historical payment status recorded in HRMS for salary-slip availability. Payment time was not supplied; the stored timestamp represents the start of the confirmed date in Asia/Kolkata. No new bank payment, payroll recalculation or contribution-ledger posting was performed. No bank/voucher reference was supplied; existing reference and approval details are retained.';
BEGIN
    SELECT * INTO STRICT b FROM payroll_batches WHERE id=current_setting('hrms.legacy_target_batch_id')::bigint
        AND batch_no=current_setting('hrms.legacy_expected_batch_no')
        AND sal_year=2026 AND sal_month=11 AND historical_import_id=current_setting('hrms.legacy_expected_import_id')::bigint FOR UPDATE;
    IF (SELECT COUNT(*) FROM payroll_batches WHERE sal_year=2026 AND sal_month=11) <> 1 THEN
        RAISE EXCEPTION 'November has an unexpected batch population; no changes made';
    END IF;
    IF b.status='DISBURSED' AND b.payment_status='PAID'
        AND (b.disbursed_at AT TIME ZONE 'Asia/Kolkata')::date=DATE '2026-11-30'
        AND position(marker IN coalesce(b.finance_remarks,''))>0 THEN
        RAISE NOTICE 'Legacy payment was already recorded; no duplicate update or posting performed';
        RETURN;
    END IF;
    IF b.version<>current_setting('hrms.legacy_expected_version')::bigint THEN
        RAISE EXCEPTION 'Batch changed since the backup; no changes made';
    END IF;
    IF b.status NOT IN ('CALCULATED','HR_FINALIZED','FINANCE_APPROVED')
        OR b.payment_status<>'PENDING' OR b.disbursed_at IS NOT NULL THEN
        RAISE EXCEPTION 'Unexpected approval/payment state (% / %); no changes made',b.status,b.payment_status;
    END IF;
    IF EXISTS(SELECT 1 FROM payroll_batch_calculation_attempts WHERE payroll_batch_id=b.id AND status IN ('INITIATED','RUNNING')) THEN
        RAISE EXCEPTION 'Calculation is active; no changes made';
    END IF;
    IF EXISTS(SELECT 1 FROM remittance_allocations a JOIN payroll_monthly_records r ON r.tran_id=a.source_id
              WHERE a.source_type='PAYROLL_NET' AND r.batch_id=b.id)
        OR EXISTS(SELECT 1 FROM remittance_items i JOIN payroll_monthly_records r ON r.tran_id=i.source_id
              WHERE i.source_type='PAYROLL_NET' AND r.batch_id=b.id) THEN
        RAISE EXCEPTION 'HRMS remittance activity exists for this batch; review it before recording legacy payment';
    END IF;
    SELECT count(*) AS n,count(DISTINCT employee_id) AS employees,
        coalesce(sum(gross_amount),0) AS gross,coalesce(sum(total_deductions),0) AS deductions,
        coalesce(sum(net_amount),0) AS net,
        count(*) FILTER(WHERE gross_amount-total_deductions<>net_amount OR month<>11 OR year<>2026) AS invalid
        INTO figures FROM payroll_monthly_records WHERE batch_id=b.id;
    IF figures.n=0 OR figures.n<>figures.employees OR figures.n<>b.total_employees OR figures.invalid<>0
        OR figures.gross<>b.total_gross OR figures.deductions<>b.total_deductions OR figures.net<>b.total_net THEN
        RAISE EXCEPTION 'Imported records/counts/totals do not reconcile; no changes made';
    END IF;
    original:=to_jsonb(b);
    UPDATE payroll_batches SET status='DISBURSED',payment_status='PAID',pay_date=DATE '2026-11-30',
        disbursed_at=(DATE '2026-11-30'::timestamp AT TIME ZONE 'Asia/Kolkata'),
        finance_remarks=concat_ws(E'\n',nullif(finance_remarks,''),detail),
        hr_remarks=concat_ws(E'\n',nullif(hr_remarks,''),detail),
        version=version+1,updated_at=now() WHERE id=b.id;
    SELECT to_jsonb(p) INTO updated FROM payroll_batches p WHERE id=b.id;
    INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,client_ip,before_state,after_state,created_at)
        VALUES('PayrollBatch',b.id,'UPDATE',left(current_setting('hrms.legacy_recording_actor'),150),NULL,
            original,updated||jsonb_build_object('reconciliation',jsonb_build_object(
                'reference',marker,'paymentDate','2026-11-30','datePrecision','DAY','recordedAt',now(),
                'basis','User confirmation: salary already credited through the older system',
                'bankReferenceSupplied',false,'newPaymentCreated',false,'ledgerPostingPerformed',false)),now());
END
$legacy$;
SELECT id,batch_no,status,payment_status,total_employees,total_gross,total_deductions,total_net,
    (disbursed_at AT TIME ZONE 'Asia/Kolkata')::date AS actual_credit_date,
    historical_import_id FROM payroll_batches WHERE id=current_setting('hrms.legacy_target_batch_id')::bigint;
