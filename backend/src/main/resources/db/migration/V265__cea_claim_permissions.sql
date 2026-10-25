-- V265: CEA (Children Education Allowance) 7-tab workspace permission codes. Replaces the broken
-- hasRole('FINANCE_ADMIN')/hasRole('HR_ADMIN') gates CeaClaimController used before this migration -
-- FINANCE_ADMIN was never a seeded role code (V94's real Finance roles are FIN_ADMIN/FIN_ADMIN_DISB/
-- FIN_MAKER_DISB), so Finance bill-passing was effectively unreachable in production.
--
-- CEA_CLAIM_SUBMIT/CEA_CLAIM_VIEW: SELF-scope (checked via
-- @rbac.hasPermissionInScopeByEmployeeCode or a plain @rbac.hasPermission for the no-employeeCode-
-- path self-service routes), granted to USER - every employee.
--
-- CEA_HR_VIEW/CEA_HR_VERIFY: maker (HR_MAKER_PERS: VIEW only) / checker (HR_ADMIN_PERS, HR_ADMIN:
-- VIEW+VERIFY) - mirrors MEDICAL_CLAIM_BILL_SECTION_*'s maker/checker split, using the Personnel
-- role family since Family Register / dependent eligibility sits under HR_ADMIN_PERS
-- (EmployeeDependentController's own PimsDomainLockGuard.FAMILY_NOMINEE domain).
--
-- CEA_FINANCE_VIEW/CEA_FINANCE_SANCTION: maker (FIN_MAKER_DISB: VIEW only) / checker
-- (FIN_ADMIN_DISB, FIN_ADMIN: VIEW+SANCTION) - mirrors MEDICAL_CLAIM_FINANCE_*. HR_ADMIN_PERS/
-- HR_ADMIN also get CEA_FINANCE_VIEW read-only, same as Medical's HR visibility into Finance-stage
-- claims (so HR can see a Finance-returned claim before any resubmission).
--
-- CEA_REGISTER_VIEW: the Claim Register/official logbook - HR and Finance checkers plus oversight
-- roles (AUDITOR, DIRECTOR, CMD).
--
-- Deliberately NOT granted to SYSTEM_ADMIN, IT_ADMIN_STORE, IT_MAKER_STORE, or any JCIECCS_* role -
-- "do not grant financial authority to technical administrators."
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V265.
-- ============================================================================

INSERT INTO permissions (code, description) VALUES
    ('CEA_CLAIM_SUBMIT',    'Submit a Children Education Allowance / Hostel Subsidy claim for one''s own dependent (SELF scope)'),
    ('CEA_CLAIM_VIEW',      'View one''s own CEA claims, eligibility, dashboard, and claim log (SELF scope)'),
    ('CEA_HR_VIEW',         'View the CEA HR Verification queue and claim register (maker)'),
    ('CEA_HR_VERIFY',       'Verify or reject a CEA claim, with optional admissible-amount adjustment (checker)'),
    ('CEA_FINANCE_VIEW',    'View the CEA Finance Sanction queue and claim register (maker)'),
    ('CEA_FINANCE_SANCTION','Sanction or reject an HR-verified CEA claim, recording bill/sanction particulars (checker)'),
    ('CEA_REGISTER_VIEW',   'View the CEA Claim Register - the shared official logbook for HR, Finance, and oversight roles');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('USER', 'CEA_CLAIM_SUBMIT'), ('USER', 'CEA_CLAIM_VIEW');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_MAKER_PERS', 'CEA_HR_VIEW'),
    ('HR_ADMIN_PERS', 'CEA_HR_VIEW'), ('HR_ADMIN_PERS', 'CEA_HR_VERIFY'),
    ('HR_ADMIN', 'CEA_HR_VIEW'), ('HR_ADMIN', 'CEA_HR_VERIFY');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('FIN_MAKER_DISB', 'CEA_FINANCE_VIEW'),
    ('FIN_ADMIN_DISB', 'CEA_FINANCE_VIEW'), ('FIN_ADMIN_DISB', 'CEA_FINANCE_SANCTION'),
    ('FIN_ADMIN', 'CEA_FINANCE_VIEW'), ('FIN_ADMIN', 'CEA_FINANCE_SANCTION'),
    ('HR_ADMIN_PERS', 'CEA_FINANCE_VIEW'), ('HR_ADMIN', 'CEA_FINANCE_VIEW');

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'CEA_REGISTER_VIEW'), ('HR_ADMIN', 'CEA_REGISTER_VIEW'),
    ('FIN_ADMIN_DISB', 'CEA_REGISTER_VIEW'), ('FIN_ADMIN', 'CEA_REGISTER_VIEW'),
    ('AUDITOR', 'CEA_REGISTER_VIEW'), ('DIRECTOR', 'CEA_REGISTER_VIEW'), ('CMD', 'CEA_REGISTER_VIEW');
