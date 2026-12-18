\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout='10s';
SET LOCAL statement_timeout='120s';
LOCK TABLE payroll_batches,payroll_monthly_records,payroll_monthly_head_items,
    payroll_monthly_statutory_items,cpf_loan_applications,cpf_legacy_loan_recoveries,
    cpf_loan_batch_recovery,cpf_trust_member_ledger_entries,audit_logs IN SHARE ROW EXCLUSIVE MODE;
CREATE TEMP TABLE cpf_post_config AS SELECT __EXPECTED_SNAPSHOT__::jsonb AS expected,
    __POSTING_PLAN__::jsonb AS plan, :'actor'::text AS actor, :'plan_hash'::text AS plan_hash;
SELECT EXISTS(SELECT 1 FROM audit_logs a,cpf_post_config c
    WHERE a.entity_name='CpfLegacySalaryPosting' AND a.entity_id=20260911
      AND a.after_state->>'marker'=c.plan->>'marker') AS already_applied \gset
\if :already_applied
DO $guard$
DECLARE p jsonb; expected_hash text;
BEGIN
    SELECT plan,plan_hash INTO p,expected_hash FROM cpf_post_config;
    IF (SELECT count(*) FROM audit_logs WHERE entity_name='CpfLegacySalaryPosting' AND entity_id=20260911
          AND after_state->>'marker'=p->>'marker' AND after_state->>'planSha256'=expected_hash)<>1 THEN
        RAISE EXCEPTION 'Existing posting audit does not match this exact plan. No changes made.';
    END IF;
    IF EXISTS(SELECT 1 FROM jsonb_array_elements(p->'entries') x
        WHERE (SELECT count(*) FROM cpf_trust_member_ledger_entries l
                WHERE l.reference_doc_no=x->>'reference_doc_no')<>1
        OR NOT EXISTS(SELECT 1 FROM cpf_trust_member_ledger_entries l
            WHERE l.reference_doc_no=x->>'reference_doc_no'
            AND l.employee_id=(x->>'employee_id')::bigint AND l.value_date=(x->>'value_date')::date
            AND l.entry_type=x->>'entry_type' AND l.loan_id IS NOT DISTINCT FROM (x->>'loan_id')::bigint
            AND l.ee_share_credit=(x->>'ee_share_credit')::numeric
            AND l.er_share_credit=(x->>'er_share_credit')::numeric AND l.vpf_credit=(x->>'vpf_credit')::numeric
            AND l.interest_credit=(x->>'interest_credit')::numeric AND l.total_credit=(x->>'total_credit')::numeric
            AND l.sal_year=(x->>'sal_year')::integer AND l.sal_month=(x->>'sal_month')::integer
            AND l.loan_repay_principal=(x->>'loan_repay_principal')::numeric
            AND l.loan_repay_interest=(x->>'loan_repay_interest')::numeric)) THEN
        RAISE EXCEPTION 'Previously posted receipt is missing, duplicated or changed. Manual reconciliation required.';
    END IF;
    IF EXISTS(SELECT 1 FROM jsonb_array_elements(p->'legacyLinks') x
        WHERE NOT EXISTS(SELECT 1 FROM cpf_legacy_loan_recoveries r JOIN cpf_trust_member_ledger_entries l ON l.id=r.ledger_entry_id
            WHERE r.id=(x->>'id')::bigint AND l.reference_doc_no=x->>'reference_doc_no'))
    OR EXISTS(SELECT 1 FROM jsonb_array_elements(p->'batchRecoveries') x
        WHERE NOT EXISTS(SELECT 1 FROM cpf_loan_batch_recovery r JOIN cpf_trust_member_ledger_entries l ON l.id=r.ledger_entry_id
            WHERE r.loan_id=(x->>'loan_id')::bigint AND r.payroll_batch_id=(x->>'payroll_batch_id')::bigint
            AND r.recovery_phase=x->>'recovery_phase' AND r.amount_recovered=(x->>'amount_recovered')::numeric
            AND r.outcome='RECOVERED' AND l.reference_doc_no=x->>'reference_doc_no')) THEN
        RAISE EXCEPTION 'Previously posted loan recovery linkage has changed. No changes made.';
    END IF;
END $guard$;
\echo 'ALREADY POSTED: verified receipts and recovery links; no duplicate credits or loan reductions.'
\else
CREATE TEMP TABLE cpf_current_snapshot AS SELECT * FROM (
__INSPECTION_QUERY__
) q(snapshot);
DO $guard$
DECLARE expected jsonb; actual jsonb; p jsonb;
BEGIN
    SELECT c.expected,c.plan,s.snapshot INTO expected,p,actual FROM cpf_post_config c CROSS JOIN cpf_current_snapshot s;
    IF (actual-'capturedAt'-'ledgerConstraints') IS DISTINCT FROM (expected-'capturedAt'-'ledgerConstraints')
        OR NOT ((actual->'ledgerConstraints') @> (expected->'ledgerConstraints')
            AND (expected->'ledgerConstraints') @> (actual->'ledgerConstraints')) THEN
        RAISE EXCEPTION 'Payroll/CPF data or schema changed since inspection. Nothing posted; run inspection again.';
    END IF;
    IF EXISTS(SELECT 1 FROM jsonb_array_elements(p->'entries') x
        JOIN cpf_trust_member_ledger_entries l ON l.reference_doc_no=x->>'reference_doc_no') THEN
        RAISE EXCEPTION 'A planned receipt reference already exists without the matching completion audit.';
    END IF;
END $guard$;

DO $post$
DECLARE p jsonb; v_actor text; v cpf_trust_member_ledger_entries%ROWTYPE;
    saved cpf_trust_member_ledger_entries%ROWTYPE; v_item jsonb; before_row jsonb; after_row jsonb; new_id bigint;
BEGIN
    SELECT c.plan,c.actor INTO p,v_actor FROM cpf_post_config c;
    FOR v_item IN SELECT value FROM jsonb_array_elements(p->'entries') LOOP
        SELECT * INTO v FROM jsonb_populate_record(NULL::cpf_trust_member_ledger_entries,v_item);
        INSERT INTO cpf_trust_member_ledger_entries(employee_id,fin_year,sal_month,sal_year,value_date,entry_type,
            ee_share_credit,er_share_credit,vpf_credit,interest_credit,total_credit,
            loan_repay_principal,loan_repay_interest,loan_id,reference_doc_no,remarks,
            running_ee_balance,running_er_balance,running_vpf_balance,running_total_balance,
            running_loan_cpf_balance,running_nrw_ee_balance,running_nrw_er_balance,running_nrw_vpf_balance,
            ee_share_debit,er_share_debit,vpf_debit,total_debit,sanc_cpf_loan,sanc_nrw_ee,sanc_nrw_er,sanc_nrw_vpf,
            is_provisional_rate,created_at)
        VALUES(v.employee_id,v.fin_year,v.sal_month,v.sal_year,v.value_date,v.entry_type,
            v.ee_share_credit,v.er_share_credit,v.vpf_credit,v.interest_credit,v.total_credit,
            v.loan_repay_principal,v.loan_repay_interest,v.loan_id,v.reference_doc_no,v.remarks,
            v.running_ee_balance,v.running_er_balance,v.running_vpf_balance,v.running_total_balance,
            v.running_loan_cpf_balance,v.running_nrw_ee_balance,v.running_nrw_er_balance,v.running_nrw_vpf_balance,
            0,0,0,0,0,0,0,0,false,current_timestamp) RETURNING * INTO saved;
        INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,after_state)
        VALUES('CpfTrustMemberLedgerEntry',saved.id,'CREATE',v_actor,to_jsonb(saved));
    END LOOP;

    FOR v_item IN SELECT value FROM jsonb_array_elements(p->'loanUpdates') LOOP
        SELECT to_jsonb(l) INTO STRICT before_row FROM cpf_loan_applications l WHERE id=(v_item->>'id')::bigint;
        UPDATE cpf_loan_applications SET outstanding_balance=(v_item->>'outstanding_balance')::numeric,
            recovered_installments=(v_item->>'recovered_installments')::integer,
            recovery_phase=v_item->>'recovery_phase',status=v_item->>'status',updated_at=current_timestamp
        WHERE id=(v_item->>'id')::bigint RETURNING to_jsonb(cpf_loan_applications) INTO STRICT after_row;
        INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,before_state,after_state)
        VALUES('CpfLoanApplication',(v_item->>'id')::bigint,'UPDATE',v_actor,before_row,after_row);
    END LOOP;

    FOR v_item IN SELECT value FROM jsonb_array_elements(p->'legacyLinks') LOOP
        SELECT id INTO STRICT new_id FROM cpf_trust_member_ledger_entries WHERE reference_doc_no=v_item->>'reference_doc_no';
        SELECT to_jsonb(r) INTO STRICT before_row FROM cpf_legacy_loan_recoveries r WHERE id=(v_item->>'id')::bigint;
        UPDATE cpf_legacy_loan_recoveries SET ledger_entry_id=new_id WHERE id=(v_item->>'id')::bigint
            AND ledger_entry_id IS NULL RETURNING to_jsonb(cpf_legacy_loan_recoveries) INTO STRICT after_row;
        INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,before_state,after_state)
        VALUES('CpfLegacyLoanRecovery',(v_item->>'id')::bigint,'UPDATE',v_actor,before_row,after_row);
    END LOOP;

    FOR v_item IN SELECT value FROM jsonb_array_elements(p->'batchRecoveries') LOOP
        SELECT id INTO STRICT new_id FROM cpf_trust_member_ledger_entries WHERE reference_doc_no=v_item->>'reference_doc_no';
        INSERT INTO cpf_loan_batch_recovery(loan_id,payroll_batch_id,recovery_phase,amount_recovered,outcome,ledger_entry_id,created_at)
        VALUES((v_item->>'loan_id')::bigint,(v_item->>'payroll_batch_id')::bigint,v_item->>'recovery_phase',
            (v_item->>'amount_recovered')::numeric,'RECOVERED',new_id,current_timestamp)
        RETURNING id,to_jsonb(cpf_loan_batch_recovery) INTO new_id,after_row;
        INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,after_state)
        VALUES('CpfLoanBatchRecovery',new_id,'CREATE',v_actor,after_row);
    END LOOP;

    -- Rebase later running snapshots so the current passbook includes the backdated receipts.
    -- Existing transaction credits, debits, dates, withdrawal amounts and reference details stay intact.
    FOR v_item IN SELECT value FROM jsonb_array_elements(p->'laterLedgerUpdates') LOOP
        SELECT to_jsonb(l) INTO STRICT before_row FROM cpf_trust_member_ledger_entries l WHERE id=(v_item->>'id')::bigint;
        UPDATE cpf_trust_member_ledger_entries SET running_ee_balance=(v_item->>'running_ee_balance')::numeric,
            running_er_balance=(v_item->>'running_er_balance')::numeric,running_vpf_balance=(v_item->>'running_vpf_balance')::numeric,
            running_total_balance=(v_item->>'running_total_balance')::numeric,running_loan_cpf_balance=(v_item->>'running_loan_cpf_balance')::numeric
        WHERE id=(v_item->>'id')::bigint RETURNING to_jsonb(cpf_trust_member_ledger_entries) INTO STRICT after_row;
        INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,before_state,after_state)
        VALUES('CpfTrustMemberLedgerEntry',(v_item->>'id')::bigint,'UPDATE',v_actor,before_row,after_row);
    END LOOP;

    -- Exact money checks before committing, independently re-summed from persisted receipts.
    IF (SELECT sum(l.ee_share_credit) FROM cpf_trust_member_ledger_entries l
        JOIN jsonb_array_elements(p->'entries') receipt ON l.reference_doc_no=receipt->>'reference_doc_no'
        WHERE l.entry_type='PAYROLL_MONTHLY') <> (p->'totals'->>'salaryCpf')::numeric
    OR (SELECT sum(l.er_share_credit) FROM cpf_trust_member_ledger_entries l
        JOIN jsonb_array_elements(p->'entries') receipt ON l.reference_doc_no=receipt->>'reference_doc_no') <> (p->'totals'->>'salaryJcpf')::numeric
    OR (SELECT sum(l.loan_repay_principal) FROM cpf_trust_member_ledger_entries l
        JOIN jsonb_array_elements(p->'entries') receipt ON l.reference_doc_no=receipt->>'reference_doc_no') <> (p->'totals'->>'principalPassbookCredits')::numeric
    OR (SELECT sum(l.loan_repay_interest) FROM cpf_trust_member_ledger_entries l
        JOIN jsonb_array_elements(p->'entries') receipt ON l.reference_doc_no=receipt->>'reference_doc_no') <> (p->'totals'->>'interestPassbookCredits')::numeric THEN
        RAISE EXCEPTION 'Persisted CPF receipts failed totals verification; entire transaction rolled back.';
    END IF;
    IF EXISTS(SELECT 1 FROM jsonb_array_elements(p->'loanUpdates') j
        JOIN cpf_loan_applications l ON l.id=(j->>'id')::bigint
        WHERE l.outstanding_balance<>(j->>'outstanding_balance')::numeric
            OR l.outstanding_interest<>(j->>'outstanding_interest')::numeric
            OR l.recovered_installments<>(j->>'recovered_installments')::integer
            OR l.recovered_interest_installments<>(j->>'recovered_interest_installments')::integer
            OR l.recovery_phase<>j->>'recovery_phase' OR l.status<>j->>'status') THEN
        RAISE EXCEPTION 'Loan account verification failed; entire transaction rolled back.';
    END IF;
    INSERT INTO audit_logs(entity_name,entity_id,action,acting_username,before_state,after_state)
    SELECT 'CpfLegacySalaryPosting',20260911,'CREATE',v_actor,
        jsonb_build_object('inspectionCapturedAt',expected->'capturedAt','snapshotSha256',p->>'snapshotSha256'),
        jsonb_build_object('marker',p->>'marker','planSha256',plan_hash,'totals',p->'totals',
            'exceptions',p->'exceptions','loanSnapshotReconciliations',p->'loanSnapshotReconciliations',
            'newBankPayment',false,'salaryRecalculated',false,'recordedAt',current_timestamp)
    FROM cpf_post_config;
END $post$;
\endif
SELECT sal_month,count(*) AS posted_rows,sum(ee_share_credit) AS ee_including_recoveries,
    sum(er_share_credit) AS jcpf,sum(loan_repay_principal) AS principal_receipts,sum(loan_repay_interest) AS interest_receipts
FROM cpf_trust_member_ledger_entries l JOIN cpf_post_config c ON true
WHERE l.reference_doc_no IN (SELECT value->>'reference_doc_no' FROM jsonb_array_elements(c.plan->'entries'))
GROUP BY sal_month ORDER BY sal_month;
SELECT l.loan_application_no,l.outstanding_balance,l.recovered_installments,l.recovery_phase
FROM cpf_loan_applications l JOIN cpf_post_config c ON true
WHERE l.id IN (SELECT (value->>'id')::bigint FROM jsonb_array_elements(c.plan->'loanUpdates')) ORDER BY l.loan_application_no;
SELECT jsonb_pretty(plan->'exceptions') AS outstanding_mapping_exceptions FROM cpf_post_config;
__TRANSACTION_END__
