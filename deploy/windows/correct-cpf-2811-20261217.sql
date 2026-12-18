\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='10s';
SET LOCAL statement_timeout='120s';
LOCK TABLE cpf_trust_member_ledger_entries,cpf_loan_applications,cpf_application,cpf_legacy_loan_recoveries,
  cpf_loan_batch_recovery,payroll_batches,audit_logs IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE correction_actor ON COMMIT DROP AS SELECT :'actor'::text AS actor;
DO $correction$
DECLARE member bigint; loan bigint; withdrawal bigint; before_rows jsonb; after_rows jsonb;
    before_loan jsonb; before_app jsonb; target record; previous record; r record;
    ee numeric; er numeric; vpf numeric; outstanding numeric; app_id uuid;
BEGIN
  SELECT id INTO STRICT member FROM employees WHERE employee_code='2811';
  IF EXISTS(SELECT 1 FROM audit_logs WHERE entity_name='CpfOctoberDisbursementCorrection' AND entity_id=member) THEN
    IF NOT EXISTS(SELECT 1 FROM cpf_trust_member_ledger_entries WHERE employee_id=member
        AND reference_doc_no='CPFA/2026-2027/0001' AND value_date=DATE '2026-10-15' AND total_debit=244800) THEN
      RAISE EXCEPTION 'Correction audit exists but withdrawal changed. Manual reconciliation required.';
    END IF;
    RAISE NOTICE 'Already corrected; no duplicate debit or payment.';
    RETURN;
  END IF;
  IF NOT EXISTS(SELECT 1 FROM audit_logs WHERE entity_name='CpfLegacySalaryPosting' AND entity_id=20260911) THEN
    RAISE EXCEPTION 'September-November CPF posting must be committed before correcting withdrawal chronology.';
  END IF;
  SELECT * INTO STRICT target FROM cpf_trust_member_ledger_entries
    WHERE employee_id=member AND reference_doc_no='CPFA/2026-2027/0001' AND entry_type='LOAN_WITHDRAWAL';
  IF target.total_debit<>244800 OR target.vpf_debit<>244800 OR target.ee_share_debit<>0 OR target.er_share_debit<>0
      OR target.value_date<>DATE '2026-12-14' THEN
    RAISE EXCEPTION 'Withdrawal does not match inspected December entry. No changes made.';
  END IF;
  withdrawal:=target.id;
  SELECT id,cpf_application_id,to_jsonb(l) INTO STRICT loan,app_id,before_loan FROM cpf_loan_applications l
    WHERE employee_id=member AND loan_application_no='CPFL/2026-2027/0001' AND sanctioned_amount=244800;
  SELECT to_jsonb(a) INTO STRICT before_app FROM cpf_application a WHERE id=app_id;
  IF EXISTS(SELECT 1 FROM cpf_trust_member_ledger_entries WHERE employee_id=member AND value_date>=DATE '2026-10-15'
    AND entry_type IN ('ANNUAL_INTEREST','INTERIM_SETTLEMENT_INTEREST','FINAL_SETTLEMENT')) THEN
    RAISE EXCEPTION 'Posted interest/settlement exists after October payment; specialist recalculation required.';
  END IF;
  SELECT * INTO STRICT previous FROM cpf_trust_member_ledger_entries WHERE employee_id=member AND value_date<DATE '2026-10-15'
    ORDER BY value_date DESC,id DESC LIMIT 1;
  IF coalesce(previous.running_loan_cpf_balance,0)<>0 THEN
    RAISE EXCEPTION 'Unexpected pre-existing loan snapshot; no automatic chronology correction.';
  END IF;
  SELECT jsonb_agg(to_jsonb(l) ORDER BY value_date,id) INTO before_rows FROM cpf_trust_member_ledger_entries l
    WHERE employee_id=member AND value_date>=DATE '2026-10-15';
  UPDATE cpf_trust_member_ledger_entries SET value_date=DATE '2026-10-15',sal_month=10,sal_year=2026,
    loan_id=loan,remarks=coalesce(remarks,'')||'; Actual payment date corrected to 15-10-2026; original action timestamp retained in audit.'
    WHERE id=withdrawal;
  ee:=previous.running_ee_balance; er:=previous.running_er_balance; vpf:=previous.running_vpf_balance; outstanding:=0;
  FOR r IN SELECT * FROM cpf_trust_member_ledger_entries WHERE employee_id=member AND value_date>=DATE '2026-10-15'
    ORDER BY value_date,id LOOP
    ee:=ee+coalesce(r.ee_share_credit,0)-coalesce(r.ee_share_debit,0);
    er:=er+coalesce(r.er_share_credit,0)-coalesce(r.er_share_debit,0);
    vpf:=vpf+coalesce(r.vpf_credit,0)-coalesce(r.vpf_debit,0);
    IF r.id=withdrawal THEN outstanding:=outstanding+244800; END IF;
    outstanding:=outstanding-coalesce(r.loan_repay_principal,0);
    IF least(ee,er,vpf,outstanding)<0 THEN RAISE EXCEPTION 'Negative reconstructed balance. Entire correction rolled back.'; END IF;
    UPDATE cpf_trust_member_ledger_entries SET running_ee_balance=ee,running_er_balance=er,running_vpf_balance=vpf,
      running_total_balance=ee+er+vpf,running_loan_cpf_balance=outstanding WHERE id=r.id;
  END LOOP;
  IF outstanding<>(SELECT outstanding_balance FROM cpf_loan_applications WHERE id=loan) THEN
    RAISE EXCEPTION 'Reconstructed principal differs from loan account; no changes committed.';
  END IF;
  UPDATE cpf_loan_applications SET disbursed_at=TIMESTAMPTZ '2026-10-15 00:00:00+05:30',updated_at=current_timestamp WHERE id=loan;
  UPDATE cpf_application SET disbursed_at=TIMESTAMPTZ '2026-10-15 00:00:00+05:30' WHERE id=app_id;
  SELECT jsonb_agg(to_jsonb(l) ORDER BY value_date,id) INTO after_rows FROM cpf_trust_member_ledger_entries l
    WHERE employee_id=member AND value_date>=DATE '2026-10-15';
  INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,before_state,after_state)
    SELECT 'CpfOctoberDisbursementCorrection',member,'UPDATE',actor,
      jsonb_build_object('ledger',before_rows,'loan',before_loan,'application',before_app),
      jsonb_build_object('ledger',after_rows,'loan',(SELECT to_jsonb(l) FROM cpf_loan_applications l WHERE id=loan),
        'application',(SELECT to_jsonb(a) FROM cpf_application a WHERE id=app_id),
        'basis','User confirmed actual payment date 15-10-2026','newPayment',false) FROM correction_actor;
END $correction$;
DO $recovery_starts$
DECLARE expected record; l record; first_period date; last_period date; receipt_count int; before_row jsonb;
BEGIN
  FOR expected IN SELECT * FROM (VALUES
    ('CP-5044',DATE '2024-12-01',22,24),('CP-5037',DATE '2023-05-01',41,43))
    AS t(application_no,first_recovery,legacy_count,recovered_count) LOOP
    SELECT * INTO STRICT l FROM cpf_loan_applications WHERE loan_application_no=expected.application_no;
    IF l.recovery_start_date=expected.first_recovery AND EXISTS(SELECT 1 FROM audit_logs
      WHERE entity_name='CpfLegacyRecoveryStartCorrection' AND entity_id=l.id) THEN CONTINUE; END IF;
    IF l.recovery_start_date IS NOT NULL OR l.recovered_installments<>expected.recovered_count THEN
      RAISE EXCEPTION 'Loan % commencement/counter changed; reconcile before applying.',expected.application_no;
    END IF;
    SELECT min(recovery_period),max(recovery_period),count(*) INTO first_period,last_period,receipt_count
      FROM cpf_legacy_loan_recoveries WHERE loan_id=l.id AND recovery_phase='PRINCIPAL';
    IF first_period<>expected.first_recovery OR last_period<>DATE '2026-09-01' OR receipt_count<>expected.legacy_count
      OR receipt_count<>((extract(year FROM last_period)::int-extract(year FROM first_period)::int)*12
        +extract(month FROM last_period)::int-extract(month FROM first_period)::int+1)
      OR EXISTS(SELECT 1 FROM cpf_legacy_loan_recoveries WHERE loan_id=l.id
        AND (is_cash_deposit OR recovery_phase<>'PRINCIPAL' OR installments_recovered<>1 OR amount_recovered<>l.monthly_recovery_principal)) THEN
      RAISE EXCEPTION 'Loan % imported receipts are not the inspected continuous salary recovery history.',expected.application_no;
    END IF;
    IF (SELECT count(DISTINCT make_date(b.sal_year::int,b.sal_month::int,1)) FROM cpf_loan_batch_recovery r
      JOIN payroll_batches b ON b.id=r.payroll_batch_id WHERE r.loan_id=l.id AND r.outcome='RECOVERED'
      AND r.amount_recovered=l.monthly_recovery_principal AND b.sal_year=2026 AND b.sal_month IN (10,11))<>2 THEN
      RAISE EXCEPTION 'Loan % October-November salary recoveries are not fully linked.',expected.application_no;
    END IF;
    before_row:=to_jsonb(l);
    UPDATE cpf_loan_applications SET recovery_start_date=first_period,updated_at=current_timestamp WHERE id=l.id;
    INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,before_state,after_state)
      SELECT 'CpfLegacyRecoveryStartCorrection',l.id,'UPDATE',actor,before_row,
        jsonb_build_object('loan',(SELECT to_jsonb(x) FROM cpf_loan_applications x WHERE x.id=l.id),
          'basis','Continuous imported salary recovery history, reconciled to first documented recovery',
          'firstRecovery',first_period,'lastLegacyRecovery',last_period,'legacyReceipts',receipt_count,
          'principalChanged',false,'installmentCounterChanged',false) FROM correction_actor;
  END LOOP;
END $recovery_starts$;
SELECT value_date,entry_type,ee_share_debit,er_share_debit,vpf_debit,loan_repay_principal,running_total_balance,running_loan_cpf_balance
FROM cpf_trust_member_ledger_entries WHERE employee_id=(SELECT id FROM employees WHERE employee_code='2811')
AND value_date>=DATE '2026-09-01' ORDER BY value_date,id;
__TRANSACTION_END__
