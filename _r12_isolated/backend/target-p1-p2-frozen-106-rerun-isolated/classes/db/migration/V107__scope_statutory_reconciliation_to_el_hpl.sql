-- Preserve every V106 evidence row while classifying only demonstrably non-EL/HPL
-- rows outside this remediation phase. Re-running the UPDATE has no further effect.
ALTER TABLE leave_balance_reconciliations DROP CONSTRAINT ck_leave_reconciliation_status;
ALTER TABLE leave_balance_reconciliations ADD CONSTRAINT ck_leave_reconciliation_status
  CHECK(status IN ('PENDING','RECONCILED','EXCEPTION','VERIFIED','MIGRATED','OUT_OF_SCOPE'));

UPDATE leave_balance_reconciliations r
SET status='OUT_OF_SCOPE',
    evidence_reference=evidence_reference || '; outside P0/P1 EL-HPL scope'
FROM leave_types lt
WHERE r.leave_type_id=lt.id
  AND lt.code NOT IN ('EL','HPL')
  AND r.status='EXCEPTION'
  AND r.prepared_by_employee_id IS NULL
  AND r.verified_at IS NULL
  AND r.verified_by_employee_id IS NULL
  AND r.opening_ledger_entry_id IS NULL
  AND r.proposed_opening_balance IS NULL
  AND r.evidence_reference='V106 automated evidence inventory; authoritative balance requires HR verification';
