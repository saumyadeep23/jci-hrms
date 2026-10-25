-- General HR administration is an approved payroll-master authority alongside HR_ADMIN_BILL.
-- The live statutory-parameter revise endpoint is guarded by PAYROLL_MASTER_APPROVE.
INSERT INTO role_permissions (role_code, permission_code)
VALUES ('HR_ADMIN', 'PAYROLL_MASTER_APPROVE')
ON CONFLICT DO NOTHING;
