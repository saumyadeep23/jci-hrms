-- P3 post-approval correction of an in-service EL encashment (linked immutable reversal, never UPDATE/DELETE of the
-- posted debit) and distinct statutory ledger sources for terminal EL / terminal HPL settlement (P4).
-- Forward-only, generic, no data changes.

ALTER TABLE leave_encashment_application
    ADD COLUMN reversal_ledger_entry_id BIGINT UNIQUE REFERENCES leave_ledger_entries(id),
    ADD COLUMN reversed_at TIMESTAMPTZ,
    ADD COLUMN reversal_reason VARCHAR(500);

ALTER TABLE leave_ledger_entries DROP CONSTRAINT ck_leave_ledger_entries_source;
ALTER TABLE leave_ledger_entries ADD CONSTRAINT ck_leave_ledger_entries_source CHECK (source IN
    ('AUTO_LATE_DEDUCTION','COMMUTED_LEAVE_HPL_DEBIT','BASELINE_TAKEON','EL_SEMI_ANNUAL_ACCRUAL',
     'EL_EOL_LAPSE_DEDUCTION','EL_ENCASHMENT_DEBIT','ATTENDANCE_PENALTY_REFUND','TRANSFER_JT_CONVERSION',
     'TERMINAL_ENCASHMENT','MIGRATION_OPENING_BALANCE','EL_AVAILMENT_DEBIT','HPL_AVAILMENT_DEBIT',
     'EL_AVAILMENT_REVERSAL','HPL_AVAILMENT_REVERSAL','COMMUTED_LEAVE_HPL_REVERSAL',
     'HPL_SEMI_ANNUAL_ACCRUAL','EL_BUFFER_RECONCILIATION','EL_BUFFER_LAPSE',
     'COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION',
     'EL_ENCASHMENT_REVERSAL','TERMINAL_EL_ENCASHMENT','TERMINAL_HPL_ENCASHMENT',
     'TERMINAL_EL_ENCASH_REVERSAL','TERMINAL_HPL_ENCASH_REVERSAL'));
