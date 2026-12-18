\set ON_ERROR_STOP on
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout = '90s';
WITH batches AS (
    SELECT b.* FROM payroll_batches b WHERE sal_year=2026 AND sal_month BETWEEN 9 AND 11
), records AS (
    SELECT r.* FROM payroll_monthly_records r
    WHERE r.batch_id IN (SELECT id FROM batches) OR (r.year=2026 AND r.month BETWEEN 9 AND 11)
), salary AS (
    SELECT h.tran_id,h.head_count,sum(h.amount) AS amount,count(*) AS source_rows
    FROM payroll_monthly_head_items h JOIN records r USING(tran_id)
    WHERE h.head_count IN (27,28,29,30,31,51) GROUP BY h.tran_id,h.head_count
), statutory AS (
    SELECT h.tran_id,h.stat_head_count,sum(h.amount) AS amount,count(*) AS source_rows
    FROM payroll_monthly_statutory_items h JOIN records r USING(tran_id)
    WHERE h.stat_head_count IN (3,4,12) GROUP BY h.tran_id,h.stat_head_count
), members AS (
    SELECT DISTINCT employee_id FROM records
), loans AS (
    SELECT l.* FROM cpf_loan_applications l WHERE employee_id IN (SELECT employee_id FROM members)
), ledger AS (
    SELECT l.* FROM cpf_trust_member_ledger_entries l
    WHERE employee_id IN (SELECT employee_id FROM members)
      AND (value_date >= DATE '2026-09-01' OR (sal_year=2026 AND sal_month BETWEEN 9 AND 11))
), openings AS (
    SELECT DISTINCT ON (employee_id) l.* FROM cpf_trust_member_ledger_entries l
    WHERE employee_id IN (SELECT employee_id FROM members) AND value_date < DATE '2026-09-01'
    ORDER BY employee_id,value_date DESC,id DESC
)
SELECT jsonb_build_object(
    'reportVersion',1,'scope','CPF contributions and loan recoveries: September-November 2026',
    'capturedAt',current_timestamp,'database',current_database(),'readOnly',true,
    'batches',coalesce((SELECT jsonb_agg(to_jsonb(b) ORDER BY sal_month,id) FROM batches b),'[]'::jsonb),
    'records',coalesce((SELECT jsonb_agg(jsonb_build_object(
        'tran_id',r.tran_id,'batch_id',r.batch_id,'employee_id',r.employee_id,'emp_code',r.emp_code,
        'year',r.year,'month',r.month,'gross_amount',r.gross_amount,
        'total_deductions',r.total_deductions,'net_amount',r.net_amount,
        'historical_import_id',r.historical_import_id,'legacy_tran_id',r.legacy_tran_id,
        'salary_heads',coalesce((SELECT jsonb_agg(to_jsonb(h) ORDER BY head_count) FROM salary h WHERE h.tran_id=r.tran_id),'[]'::jsonb),
        'statutory_heads',coalesce((SELECT jsonb_agg(to_jsonb(h) ORDER BY stat_head_count) FROM statutory h WHERE h.tran_id=r.tran_id),'[]'::jsonb)
    ) ORDER BY r.month,r.emp_code,r.tran_id) FROM records r),'[]'::jsonb),
    'openingEntries',coalesce((SELECT jsonb_agg(to_jsonb(l) ORDER BY employee_id) FROM openings l),'[]'::jsonb),
    'ledgerEntries',coalesce((SELECT jsonb_agg(to_jsonb(l) ORDER BY employee_id,value_date,id) FROM ledger l),'[]'::jsonb),
    'loans',coalesce((SELECT jsonb_agg(to_jsonb(l) ORDER BY employee_id,id) FROM loans l),'[]'::jsonb),
    'legacyRecoveries',coalesce((SELECT jsonb_agg(to_jsonb(l) ORDER BY loan_id,recovery_period,id)
        FROM cpf_legacy_loan_recoveries l WHERE loan_id IN (SELECT id FROM loans)),'[]'::jsonb),
    'batchRecoveries',coalesce((SELECT jsonb_agg(to_jsonb(l) ORDER BY payroll_batch_id,loan_id,id)
        FROM cpf_loan_batch_recovery l WHERE loan_id IN (SELECT id FROM loans)
            OR payroll_batch_id IN (SELECT id FROM batches)),'[]'::jsonb),
    'ledgerConstraints',coalesce((SELECT jsonb_agg(jsonb_build_object('name',c.conname,'definition',pg_get_constraintdef(c.oid)))
        FROM pg_constraint c WHERE c.conrelid IN ('cpf_trust_member_ledger_entries'::regclass,
            'cpf_loan_applications'::regclass,'cpf_loan_batch_recovery'::regclass,'cpf_legacy_loan_recoveries'::regclass)),'[]'::jsonb)
);
ROLLBACK;
