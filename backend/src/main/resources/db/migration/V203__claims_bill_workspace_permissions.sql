-- Employee Claims & Bill Workspace: new permission codes for workspace-owned surfaces (readiness
-- API, Arrear Bill Ledger, claims payment-ready aggregation/pickup). Additive only; never touches
-- V1-V202. HR_ADMIN_BILL already exists (V94) with PAYROLL_VIEW/PAYROLL_FINALIZE/PAYROLL_REVERSE/
-- PAYROLL_MASTER_* (V97) - this migration only adds the new, workspace-specific permissions and
-- grants them to HR_ADMIN and HR_ADMIN_BILL. Financial approval/disbursement permissions
-- (DISBURSEMENT_*, FIN_ADMIN_DISB/FIN_MAKER_DISB) are untouched by design.

INSERT INTO permissions (code, description) VALUES
    ('CLAIMS_BILL_VIEW',     'View the Claims & Bill Workspace: payment-ready inbox, payroll readiness, drill-downs'),
    ('CLAIMS_BILL_PREPARE',  'Prepare a salary batch or supplementary bill from payment-ready items (maker)'),
    ('CLAIMS_BILL_REVIEW',   'Review a calculated batch/bill line-by-line before HR finalisation'),
    ('CLAIMS_BILL_FINALIZE', 'HR finalisation of a prepared batch/bill, handing off to Finance (checker)'),
    ('ARREAR_BILL_PREPARE',  'Enter a sanctioned arrear quantum into the Arrear Bill Ledger (maker)'),
    ('ARREAR_BILL_VERIFY',   'Verify a prepared arrear bill line against its source order (checker)'),
    ('ARREAR_BILL_APPROVE',  'HR-finalize an arrear bill batch for routing to payroll/supplementary disbursement');

-- HR_ADMIN: general HR administration already covers everything this workspace needs; it gets
-- every new permission outright (mirrors how it already holds broad, unscoped grants elsewhere).
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'CLAIMS_BILL_VIEW'), ('HR_ADMIN', 'CLAIMS_BILL_PREPARE'),
    ('HR_ADMIN', 'CLAIMS_BILL_REVIEW'), ('HR_ADMIN', 'CLAIMS_BILL_FINALIZE'),
    ('HR_ADMIN', 'ARREAR_BILL_PREPARE'), ('HR_ADMIN', 'ARREAR_BILL_VERIFY'), ('HR_ADMIN', 'ARREAR_BILL_APPROVE');

-- HR_ADMIN_BILL: Bill section's own role (V94 description: "Payroll/billing administration -
-- checker/finalizer") - this workspace IS that role's home, so it gets full operational access,
-- matching the access model: view, readiness review, bill preparation, batch initiation,
-- calculation, review, and HR finalisation. No DISBURSEMENT_*/FIN_* permission is granted here.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_BILL', 'CLAIMS_BILL_VIEW'), ('HR_ADMIN_BILL', 'CLAIMS_BILL_PREPARE'),
    ('HR_ADMIN_BILL', 'CLAIMS_BILL_REVIEW'), ('HR_ADMIN_BILL', 'CLAIMS_BILL_FINALIZE'),
    ('HR_ADMIN_BILL', 'ARREAR_BILL_PREPARE'), ('HR_ADMIN_BILL', 'ARREAR_BILL_VERIFY'), ('HR_ADMIN_BILL', 'ARREAR_BILL_APPROVE');
