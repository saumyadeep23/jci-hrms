\set ON_ERROR_STOP on
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
WITH config AS (
 SELECT CASE WHEN extract(month FROM current_date)>=4 THEN extract(year FROM current_date)::int
   ELSE extract(year FROM current_date)::int-1 END AS fy_start,
   (date_trunc('month',current_date)-interval '1 day')::date AS through_date
), periods AS (
 SELECT (c.fy_start||'-'||(c.fy_start+1))::text AS fin_year,c.through_date,
   d::date AS month_start,(d-interval '1 day')::date AS opening_date
 FROM config c CROSS JOIN LATERAL generate_series(make_date(c.fy_start,4,1),date_trunc('month',c.through_date),interval '1 month') d
), rate AS (
 SELECT r.base_cpf_rate,r.fin_year FROM cpf_statutory_interest_rates r,config c WHERE r.is_active
 AND r.fin_year IN (c.fy_start||'-'||(c.fy_start+1),(c.fy_start-1)||'-'||c.fy_start)
 ORDER BY r.fin_year DESC LIMIT 1
), products AS (
 SELECT e.id,e.employee_code,e.full_name,p.fin_year,max(p.through_date) AS interest_through,
   count(*) AS elapsed_months,
   sum(greatest(coalesce(l.running_ee_balance,0),0)) AS ee_product,
   sum(greatest(coalesce(l.running_er_balance,0),0)) AS er_product,
   sum(greatest(coalesce(l.running_vpf_balance,0),0)) AS vpf_product
 FROM employees e CROSS JOIN periods p
 LEFT JOIN LATERAL (SELECT x.* FROM cpf_trust_member_ledger_entries x
   WHERE x.employee_id=e.id AND x.value_date<=p.opening_date ORDER BY x.value_date DESC,x.id DESC LIMIT 1) l ON true
 GROUP BY e.id,e.employee_code,e.full_name,p.fin_year
), source_totals AS (
 SELECT r.employee_id,r.year AS sal_year,r.month AS sal_month,sum(coalesce(h.amount,0)) AS cpf
 FROM payroll_monthly_records r JOIN payroll_batches b ON b.id=r.batch_id
 LEFT JOIN payroll_monthly_head_items h ON h.tran_id=r.tran_id AND h.head_count IN (27,29)
 WHERE r.year=2026 AND r.month BETWEEN 9 AND 11 AND b.historical_import_id IS NOT NULL
 GROUP BY r.employee_id,r.year,r.month
), mismatches AS (
 SELECT s.employee_id,string_agg(s.sal_year||'-'||lpad(s.sal_month::text,2,'0'),', ' ORDER BY s.sal_year,s.sal_month) AS missing_or_mismatched_months
 FROM source_totals s WHERE s.cpf<>coalesce((SELECT sum(l.ee_share_credit) FROM cpf_trust_member_ledger_entries l
   WHERE l.employee_id=s.employee_id AND l.sal_year=s.sal_year AND l.sal_month=s.sal_month AND l.entry_type='PAYROLL_MONTHLY'),0)
 GROUP BY s.employee_id
)
SELECT p.employee_code,p.full_name,p.fin_year,p.interest_through,p.elapsed_months,r.base_cpf_rate,r.fin_year AS rate_source,
 p.ee_product,p.er_product,p.vpf_product,
 CASE WHEN EXISTS(SELECT 1 FROM cpf_trust_member_ledger_entries l WHERE l.employee_id=p.id AND l.fin_year=p.fin_year
   AND l.entry_type IN ('ANNUAL_INTEREST','INTERIM_SETTLEMENT_INTEREST')) THEN 0
 ELSE round((p.ee_product+p.er_product+p.vpf_product)*r.base_cpf_rate/1200) END AS accrued_interest,
 (SELECT max(make_date(coalesce(sal_year,extract(year FROM value_date)::int)::int,coalesce(sal_month,extract(month FROM value_date)::int)::int,1))
  FROM cpf_trust_member_ledger_entries l WHERE l.employee_id=p.id AND l.entry_type='PAYROLL_MONTHLY') AS latest_salary_month,
 m.missing_or_mismatched_months,
 CASE WHEN r.base_cpf_rate IS NULL THEN 'ERROR_RATE_UNAVAILABLE'
   WHEN m.employee_id IS NOT NULL THEN 'ERROR_SALARY_POSTING_MISMATCH' ELSE 'CALCULATED_FROM_POSTED_BALANCES' END AS audit_status
FROM products p LEFT JOIN rate r ON true LEFT JOIN mismatches m ON m.employee_id=p.id ORDER BY p.employee_code;
SELECT l.loan_application_no,e.employee_code,l.recovered_installments,l.recovery_start_date,
  (SELECT max(make_date(b.sal_year::int,b.sal_month::int,1)) FROM cpf_loan_batch_recovery r JOIN payroll_batches b ON b.id=r.payroll_batch_id
    WHERE r.loan_id=l.id AND r.outcome='RECOVERED') AS latest_salary_recovery,
  (SELECT count(*) FROM cpf_legacy_loan_recoveries r WHERE r.loan_id=l.id) AS legacy_recovery_rows
FROM cpf_loan_applications l JOIN employees e ON e.id=l.employee_id
WHERE l.loan_application_no IN ('CP-5044','CP-5037');
ROLLBACK;
