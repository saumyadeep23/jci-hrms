\set ON_ERROR_STOP on
BEGIN READ ONLY;
\echo 'November 2026 payroll batch and import source'
SELECT b.id,b.batch_no,b.status,b.payment_status,b.historical_import_id,i.source_name,
    b.total_employees,b.total_gross,b.total_deductions,b.total_net
FROM payroll_batches b LEFT JOIN payroll_historical_imports i ON i.id=b.historical_import_id
WHERE b.sal_year=2026 AND b.sal_month=11;
\echo 'Stored salary-head amounts (DA arrears = 14, TA arrears = 24, arrear CPF = 29)'
SELECT h.head_count,s.short_name,s.description,s.effect_type,count(*) AS employee_rows,sum(h.amount) AS stored_amount
FROM payroll_monthly_records r JOIN payroll_monthly_head_items h ON h.tran_id=r.tran_id
JOIN payroll_salary_heads s ON s.head_count=h.head_count
WHERE r.year=2026 AND r.month=11 AND (h.head_count IN (14,17,24,29) OR s.description ILIKE '%arrear%' OR s.short_name ILIKE '%ARR%')
GROUP BY h.head_count,s.short_name,s.description,s.effect_type ORDER BY h.head_count;
\echo 'Stored employer arrears (arrear JCPF = 12)'
SELECT h.stat_head_count,s.stat_head_short_name,s.stat_head_descr,count(*) AS employee_rows,sum(h.amount) AS stored_amount
FROM payroll_monthly_records r JOIN payroll_monthly_statutory_items h ON h.tran_id=r.tran_id
JOIN payroll_statutory_heads s ON s.stat_head_count=h.stat_head_count
WHERE r.year=2026 AND r.month=11 AND (h.stat_head_count=12 OR s.stat_head_descr ILIKE '%arrear%' OR s.stat_head_short_name ILIKE '%ARR%')
GROUP BY h.stat_head_count,s.stat_head_short_name,s.stat_head_descr ORDER BY h.stat_head_count;
\echo 'Import staging amounts for the same November source records'
SELECT sh.head_count,count(*) AS employee_rows,sum(sh.amount) AS staged_amount
FROM payroll_monthly_records r JOIN payroll_import_stage_salary_heads sh
 ON sh.import_id=r.historical_import_id AND sh.legacy_tran_id=r.legacy_tran_id
WHERE r.year=2026 AND r.month=11 AND sh.head_count IN (14,17,24,29)
GROUP BY sh.head_count ORDER BY sh.head_count;
SELECT sh.stat_head_count,count(*) AS employee_rows,sum(sh.amount) AS staged_amount
FROM payroll_monthly_records r JOIN payroll_import_stage_statutory_heads sh
 ON sh.import_id=r.historical_import_id AND sh.legacy_tran_id=r.legacy_tran_id
WHERE r.year=2026 AND r.month=11 AND sh.stat_head_count=12
GROUP BY sh.stat_head_count;
\echo 'Records where saved gross/deductions differ from the sum of stored salary heads'
WITH amounts AS (
 SELECT r.tran_id,r.emp_code,r.gross_amount,r.total_deductions,r.net_amount,
   coalesce(sum(h.amount) FILTER(WHERE s.effect_type='EARNING'),0) AS mapped_gross,
   coalesce(sum(h.amount) FILTER(WHERE s.effect_type='DEDUCTION'),0) AS mapped_deductions
 FROM payroll_monthly_records r LEFT JOIN payroll_monthly_head_items h ON h.tran_id=r.tran_id
 LEFT JOIN payroll_salary_heads s ON s.head_count=h.head_count
 WHERE r.year=2026 AND r.month=11
 GROUP BY r.tran_id,r.emp_code,r.gross_amount,r.total_deductions,r.net_amount
)
SELECT emp_code,gross_amount,mapped_gross,gross_amount-mapped_gross AS unmapped_earnings,
 total_deductions,mapped_deductions,total_deductions-mapped_deductions AS unmapped_deductions,net_amount
FROM amounts WHERE gross_amount<>mapped_gross OR total_deductions<>mapped_deductions ORDER BY emp_code;
COMMIT;
