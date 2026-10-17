-- The legacy workbook import writes the authoritative payment ledger.  Earlier imports did not project
-- those historical ledger entries back on to their already-created schedule rows, leaving paid periods
-- marked FUTURE.  Rebuild each legacy schedule's paid components from the immutable ledger reference.
WITH legacy_payment AS (
    SELECT r.loan_id,
           substring(r.reference_id FROM '([0-9]{4}-[0-9]{2})$') AS cycle_code,
           SUM(r.principal_amount) AS principal_paid,
           SUM(r.interest_amount) AS interest_paid
    FROM jcieccs_loan_repayment r
    WHERE r.reference_id LIKE 'LEGACY:%'
    GROUP BY r.loan_id, substring(r.reference_id FROM '([0-9]{4}-[0-9]{2})$')
)
UPDATE jcieccs_loan_schedule s
SET principal_paid = p.principal_paid,
    interest_paid = p.interest_paid,
    status = CASE
        WHEN p.principal_paid >= s.principal_due AND p.interest_paid >= s.interest_due THEN 'PAID'
        ELSE 'PARTIAL'
    END,
    updated_at = CURRENT_TIMESTAMP
FROM jcieccs_loan l, hrms_payroll_cycle c, legacy_payment p
WHERE s.loan_id = l.id
  AND c.id = s.cycle_id
  AND p.loan_id = s.loan_id
  AND p.cycle_code = c.cycle_code
  AND l.legacy_imported = TRUE;

-- A historical period with no recorded payment is an arrear, not a future due.  Future periods remain
-- FUTURE so the normal payroll snapshot process can pick them up at the appropriate time.
UPDATE jcieccs_loan_schedule s
SET status = CASE WHEN c.period_end < CURRENT_DATE THEN 'OVERDUE' ELSE 'FUTURE' END,
    updated_at = CURRENT_TIMESTAMP
FROM jcieccs_loan l, hrms_payroll_cycle c
WHERE s.loan_id = l.id
  AND c.id = s.cycle_id
  AND l.legacy_imported = TRUE
  AND s.principal_paid = 0
  AND s.interest_paid = 0;
