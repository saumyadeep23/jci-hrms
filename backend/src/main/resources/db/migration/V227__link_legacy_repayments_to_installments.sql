-- Complete the historic ledger-to-schedule reconciliation.  Imported rows originally retained the
-- source loan/month in reference_id but had no schedule_id; link them to the matching installment so
-- every displayed schedule amount has an auditable repayment-ledger source.
UPDATE jcieccs_loan_repayment r
SET schedule_id = s.id
FROM jcieccs_loan l,
     jcieccs_loan_schedule s,
     hrms_payroll_cycle c
WHERE r.loan_id = l.id
  AND s.loan_id = r.loan_id
  AND c.id = s.cycle_id
  AND l.legacy_imported = TRUE
  AND r.schedule_id IS NULL
  AND r.reference_id LIKE 'LEGACY:%'
  AND c.cycle_code = substring(r.reference_id FROM '([0-9]{4}-[0-9]{2})$');
