-- Legacy encashments wrote the immutable EL debit but did not retain its application link.
-- Restore only missing links; no ledger or balance is changed.
UPDATE leave_encashment_application a
SET statutory_debit_entry_id = e.id
FROM leave_ledger_entries e
WHERE a.statutory_debit_entry_id IS NULL
  AND e.source = 'EL_ENCASHMENT_DEBIT'
  AND e.employee_id = a.employee_id
  AND e.description LIKE '%application ' || a.id || '%';
