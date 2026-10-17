-- Employee Claims & Bill Workspace: lets HR Bill choose, per TA/DA claim / Medical claim / Arrear
-- Bill Ledger line, whether an ACTIVE employee's payment goes through the regular salary batch or
-- a supplementary bill; a payroll-inactive employee is always forced to the supplementary bill
-- (enforced in ArrearBillService/ClaimsBillWorkspaceService, not just here). payroll_batch_id
-- mirrors employee_cea_claims.payroll_run_id - set only once PayrollBatchComputationService
-- actually sweeps the item into a batch (SALARY_BATCH channel), left null for SUPPLEMENTARY_BILL
-- (which instead gets a claim_supplementary_bills row - see V204). Additive only; never touches
-- V1-V205.

ALTER TABLE tada_claims ADD COLUMN payment_channel VARCHAR(30);
ALTER TABLE tada_claims ADD COLUMN payroll_batch_id BIGINT REFERENCES payroll_batches(id);
ALTER TABLE tada_claims ADD CONSTRAINT ck_tada_payment_channel CHECK (payment_channel IS NULL OR payment_channel IN ('SALARY_BATCH', 'SUPPLEMENTARY_BILL'));

ALTER TABLE medical_claims ADD COLUMN payment_channel VARCHAR(30);
ALTER TABLE medical_claims ADD COLUMN payroll_batch_id BIGINT REFERENCES payroll_batches(id);
ALTER TABLE medical_claims ADD CONSTRAINT ck_medical_payment_channel CHECK (payment_channel IS NULL OR payment_channel IN ('SALARY_BATCH', 'SUPPLEMENTARY_BILL'));

-- V205's arrear_bill_lines.payment_channel was actually a disbursement METHOD (e.g. BANK_TRANSFER),
-- a different concept from this new SALARY_BATCH/SUPPLEMENTARY_BILL routing choice - renamed to
-- payment_method (its real meaning) before reusing the payment_channel name for this one.
ALTER TABLE arrear_bill_lines RENAME COLUMN payment_channel TO payment_method;
ALTER TABLE arrear_bill_lines ADD COLUMN payment_channel VARCHAR(30) NOT NULL DEFAULT 'SUPPLEMENTARY_BILL';
ALTER TABLE arrear_bill_lines ADD COLUMN payroll_batch_id BIGINT REFERENCES payroll_batches(id);
ALTER TABLE arrear_bill_lines ADD CONSTRAINT ck_arrear_line_payment_channel CHECK (payment_channel IN ('SALARY_BATCH', 'SUPPLEMENTARY_BILL'));
