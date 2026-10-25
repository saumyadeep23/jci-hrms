-- TDS Workspace: Salary TDS Review maker/checker permissions, reusing the EXISTING FIN_MAKER_DISB/
-- FIN_ADMIN_DISB/FIN_ADMIN disbursement role codes (same architecture as V219/V258) - no new role
-- codes are minted. HR access is deliberately limited to HR_ADMIN and HR_ADMIN_BILL only (the agreed
-- roles' real repository codes) - HR_MAKER_BILL is NOT granted anything here.
--
--   - FIN_MAKER_DISB: prepares/edits Salary TDS entries (view + prepare only).
--   - FIN_ADMIN_DISB: prepares/edits AND approves/reopens, INCLUDING approving its own prepared
--     entries - self-approval is an explicit, deliberate requirement for this role, unlike
--     WorkforceSeparationService's actor != preparer guard elsewhere in this codebase.
--   - FIN_ADMIN: reviews and approves/reopens only - no preparation/editing.
--   - HR_ADMIN / HR_ADMIN_BILL: read-only Salary TDS monitoring + declaration compliance.
--   - All three FIN_* roles also get declaration-compliance visibility (the Finance dashboard shows
--     compliance too, per spec).

INSERT INTO permissions (code, description) VALUES
    ('TDS_SALARY_VIEW',
     'View Salary TDS Review entries for a payroll batch run.'),
    ('TDS_SALARY_PREPARE',
     'Prepare/edit Salary TDS entries for a payroll batch run (maker).'),
    ('TDS_SALARY_APPROVE',
     'Approve Salary TDS entries for a payroll batch run (checker). FIN_ADMIN_DISB may approve its own prepared entries.'),
    ('TDS_SALARY_REOPEN',
     'Reopen an approved Salary TDS entry with a mandatory reason (checker).'),
    ('TDS_DECLARATION_COMPLIANCE_VIEW',
     'View employee tax-regime declaration compliance (OLD / submitted-NEW / pending / defaulted-NEW).')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('FIN_MAKER_DISB', 'TDS_SALARY_VIEW'),
    ('FIN_MAKER_DISB', 'TDS_SALARY_PREPARE'),
    ('FIN_MAKER_DISB', 'TDS_DECLARATION_COMPLIANCE_VIEW'),

    ('FIN_ADMIN_DISB', 'TDS_SALARY_VIEW'),
    ('FIN_ADMIN_DISB', 'TDS_SALARY_PREPARE'),
    ('FIN_ADMIN_DISB', 'TDS_SALARY_APPROVE'),
    ('FIN_ADMIN_DISB', 'TDS_SALARY_REOPEN'),
    ('FIN_ADMIN_DISB', 'TDS_DECLARATION_COMPLIANCE_VIEW'),

    ('FIN_ADMIN', 'TDS_SALARY_VIEW'),
    ('FIN_ADMIN', 'TDS_SALARY_APPROVE'),
    ('FIN_ADMIN', 'TDS_SALARY_REOPEN'),
    ('FIN_ADMIN', 'TDS_DECLARATION_COMPLIANCE_VIEW'),

    ('HR_ADMIN', 'TDS_SALARY_VIEW'),
    ('HR_ADMIN', 'TDS_DECLARATION_COMPLIANCE_VIEW'),
    ('HR_ADMIN_BILL', 'TDS_SALARY_VIEW'),
    ('HR_ADMIN_BILL', 'TDS_DECLARATION_COMPLIANCE_VIEW')
ON CONFLICT DO NOTHING;

-- ---- Batch run/version tracking + a coordinating lock ------------------------------------------
--
-- run_version: bumped only when processBatch() successfully completes a RECOMPUTE of an
-- already-CALCULATED batch (a genuine rerun) - see PayrollBatchCalculationAttempt.target_run_version
-- (V269). Every salary_tds_entries row (V268) is pinned to the run_version it was prepared against,
-- so a rerun invalidates prior approvals simply by changing which run_version counts as "current" -
-- nothing needs to be deleted or flagged stale.
--
-- version: a plain JPA @Version column so every batch-total-mutating operation (claim, processBatch,
-- prepare/approve/reopen, finalizeBatch, and the legacy TdsService.override()/cancelOverride() guard)
-- can coordinate through the SAME PayrollBatch row lock rather than racing on totals independently.

ALTER TABLE payroll_batches
    ADD COLUMN run_version INT NOT NULL DEFAULT 1,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
