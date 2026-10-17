-- Older legacy imports may not have the LEGACY:<loan>:YYYY-MM-DD reference convention.  Reconcile
-- strictly from the authoritative repayment_date month already present in the ledger.  No positional
-- fallback is used: a row without an exact month match remains unlinked for review rather than being
-- assigned to the wrong installment.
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
  AND c.cycle_code = to_char(r.repayment_date, 'YYYY-MM');

WITH posted AS (
    SELECT r.schedule_id,
           SUM(r.principal_amount) AS principal_paid,
           SUM(r.interest_amount) AS interest_paid
    FROM jcieccs_loan_repayment r
    JOIN jcieccs_loan l ON l.id = r.loan_id
    WHERE l.legacy_imported = TRUE AND r.schedule_id IS NOT NULL
    GROUP BY r.schedule_id
)
UPDATE jcieccs_loan_schedule s
SET principal_paid = p.principal_paid,
    interest_paid = p.interest_paid,
    status = CASE
        WHEN p.principal_paid >= s.principal_due AND p.interest_paid >= s.interest_due THEN 'PAID'
        ELSE 'PARTIAL'
    END,
    updated_at = CURRENT_TIMESTAMP
FROM posted p
WHERE s.id = p.schedule_id;
