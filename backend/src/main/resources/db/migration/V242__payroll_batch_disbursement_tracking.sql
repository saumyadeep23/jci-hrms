-- Payroll Workspace (Finance Disbursal tab): payroll_batches.disbursed_by/disbursed_at/payment_status
-- did not exist at all - disburse() (CpfLedgerSyncService) flipped status to DISBURSED without
-- recording who/when, and there was no way to track whether a voucher had actually been paid out
-- versus merely recorded. finance_approved_by/finance_approved_at/finance_remarks/voucher_ref_no
-- already existed (V69) but no service ever wrote them - see CpfLedgerSyncService.financeApprove(),
-- new in this same change, for the first real writer.

ALTER TABLE payroll_batches ADD COLUMN IF NOT EXISTS disbursed_by BIGINT REFERENCES employees (id);
ALTER TABLE payroll_batches ADD COLUMN IF NOT EXISTS disbursed_at TIMESTAMPTZ;
ALTER TABLE payroll_batches ADD COLUMN IF NOT EXISTS payment_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

DO $$ BEGIN
    ALTER TABLE payroll_batches
        ADD CONSTRAINT chk_payroll_batch_payment_status CHECK (payment_status IN ('PENDING', 'PROCESSING', 'PAID', 'FAILED'));
EXCEPTION WHEN duplicate_object THEN NULL;
END $$;
