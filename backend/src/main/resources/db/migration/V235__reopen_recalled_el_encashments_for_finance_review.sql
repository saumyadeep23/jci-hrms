-- Correct recalls made before the Finance-status transition was deployed.
-- The recall timestamp/reason and immutable reversal ledger rows remain untouched.
UPDATE leave_encashment_application
SET finance_approval_status = 'PENDING',
    is_payroll_eligible = FALSE
WHERE finance_recalled_at IS NOT NULL
  AND finance_approval_status = 'APPROVED'
  AND is_payroll_processed = FALSE
  AND payroll_run_id IS NULL;
