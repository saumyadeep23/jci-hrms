-- POST-03 RBAC baseline: sanctioned-seat inventory and post-identity maker-checker.
--
-- Status: NOT YET APPLIED BY FLYWAY.  Revise here before the deployment that runs it.
--
-- All INSERTs use ON CONFLICT DO NOTHING so this migration is safe against a database
-- where some of these rows were already seeded manually, as well as against a clean
-- Testcontainers schema.
--
-- Maker-checker assignment (POST-02 spec §4.4):
--   Maker   → HR_ADMIN_PERS  (submit CREATE_POST / IDENTITY_CHANGE; withdraw own)
--   Checker → HR_ADMIN       (approve / reject; freeze / unfreeze)
--
-- HR_ADMIN_EST and HR_MAKER_EST receive NO post management permission.
-- Director / CMD authority for leave, APAR, or other transactions must later derive from
-- sanctioned post + effective incumbency — not from RBAC role permissions.
--
-- Scope rule (enforced in UserRoleAssignmentService, not merely documented):
--   Only HO or ALL_JCI assignment scope is valid for any post-management role.
--   Assigning HR_ADMIN_PERS, HR_ADMIN, AUDITOR, DIRECTOR, or CMD with SELF, OFFICE,
--   or REGION scope is rejected at the service layer.
--   This migration adds a DB-level trigger as a defence-in-depth backstop.

-- ---------------------------------------------------------------- new roles

INSERT INTO roles (code, description, financial_authority) VALUES
    ('AUDITOR',   'Read-only audit and report access across HR master data and post management history.', FALSE),
    ('DIRECTOR',  'Senior management: read post catalogue and summary reports. No submission or approval authority.', FALSE),
    ('CMD',       'Chairman and Managing Director: read post catalogue and summary reports. No submission or approval authority.', FALSE)
ON CONFLICT (code) DO NOTHING;

-- ---------------------------------------------------------------- permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('POST_MASTER_VIEW',
     'View the sanctioned-post catalogue: list, search, incumbency history, and exact lookup '
     'by post_number / business_post_code / legacy_post_code'),

    ('POST_REQUEST_VIEW',
     'View post creation and identity-change requests and their current status within '
     'authorised scope'),

    ('POST_REQUEST_SUBMIT',
     'Submit a CREATE_POST or IDENTITY_CHANGE request for checker approval (temporary '
     'request number allocated; no permanent post_number or business_post_code consumed '
     'until approval)'),

    ('POST_REQUEST_WITHDRAW',
     'Withdraw a PENDING_APPROVAL post creation or identity-change request that was '
     'submitted by the same user'),

    ('POST_REQUEST_APPROVE',
     'Approve or reject a post creation or identity-change request; approval atomically '
     'allocates the permanent post_number and business_post_code and activates the '
     'sanctioned seat. Self-approval is blocked in service logic.'),

    ('POST_FREEZE',
     'Approve a FROZEN hold on a sanctioned post once POST-04 reconciliation is available. '
     'Restricted to checker role; maker may not freeze.'),

    ('POST_UNFREEZE',
     'Approve clearance of a FROZEN sanctioned post once POST-04 is available. '
     'Restricted to checker role; maker may not unfreeze.'),

    ('POST_AUDIT_VIEW',
     'Read the immutable post audit-event log and version history (post_audit_event, '
     'post_master_version)'),

    ('POST_REPORT_VIEW',
     'View and export post management reports and dashboards (vacancy summary, '
     'incumbency analytics, etc.)')

ON CONFLICT (code) DO NOTHING;

-- NOTE: POST_MASTER_MAINTAIN is deliberately absent from this catalogue.
-- A direct create / update / status-change / incumbency-change / soft-delete permission
-- would bypass the mandatory maker-checker workflow; no role receives such permission.
-- Legacy PostMasterController write endpoints require POST_MASTER_MAINTAIN and therefore
-- return 403 for every caller, enforcing the POST-02/POST-03 maker-checker contract.

-- ---------------------------------------------------------------- role → permission grants

-- HR_ADMIN_PERS: maker — submit and withdraw requests; read catalogue.
-- Required scope for assignment: HO or ALL_JCI.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN_PERS', 'POST_MASTER_VIEW'),
    ('HR_ADMIN_PERS', 'POST_REQUEST_VIEW'),
    ('HR_ADMIN_PERS', 'POST_REQUEST_SUBMIT'),
    ('HR_ADMIN_PERS', 'POST_REQUEST_WITHDRAW')
ON CONFLICT DO NOTHING;

-- HR_ADMIN: checker — approve/reject requests; freeze/unfreeze; audit and reports.
-- Required scope for assignment: HO or ALL_JCI.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'POST_MASTER_VIEW'),
    ('HR_ADMIN', 'POST_REQUEST_VIEW'),
    ('HR_ADMIN', 'POST_REQUEST_APPROVE'),
    ('HR_ADMIN', 'POST_FREEZE'),
    ('HR_ADMIN', 'POST_UNFREEZE'),
    ('HR_ADMIN', 'POST_AUDIT_VIEW'),
    ('HR_ADMIN', 'POST_REPORT_VIEW')
ON CONFLICT DO NOTHING;

-- AUDITOR: read-only — catalogue, requests, audit trail, reports.
-- Required scope for assignment: HO or ALL_JCI.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('AUDITOR', 'POST_MASTER_VIEW'),
    ('AUDITOR', 'POST_REQUEST_VIEW'),
    ('AUDITOR', 'POST_AUDIT_VIEW'),
    ('AUDITOR', 'POST_REPORT_VIEW')
ON CONFLICT DO NOTHING;

-- DIRECTOR: senior management — catalogue and summary reports only.
-- Required scope for assignment: HO or ALL_JCI.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('DIRECTOR', 'POST_MASTER_VIEW'),
    ('DIRECTOR', 'POST_REPORT_VIEW')
ON CONFLICT DO NOTHING;

-- CMD: same as DIRECTOR.
-- Required scope for assignment: HO or ALL_JCI.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('CMD', 'POST_MASTER_VIEW'),
    ('CMD', 'POST_REPORT_VIEW')
ON CONFLICT DO NOTHING;

-- HR_ADMIN_EST and HR_MAKER_EST receive NO post-management permission (per P7 decision).

-- ---------------------------------------------------------------- scope constraint trigger
-- Defence-in-depth: the service layer (UserRoleAssignmentService.assign) is the primary
-- enforcement point, but this trigger fires on INSERT into user_role_assignments so that
-- a direct SQL insert also fails closed.  It rejects SELF, OFFICE, and REGION for any
-- of the five post-management roles.

CREATE OR REPLACE FUNCTION ura_post_management_scope_guard() RETURNS trigger AS $$
BEGIN
    IF NEW.role_code IN ('HR_ADMIN_PERS', 'HR_ADMIN', 'AUDITOR', 'DIRECTOR', 'CMD')
       AND NEW.scope_type NOT IN ('HO', 'ALL_JCI')
       AND NEW.revoked_at IS NULL
    THEN
        RAISE EXCEPTION
            'Post-management role % requires HO or ALL_JCI scope; % is not permitted',
            NEW.role_code, NEW.scope_type
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Replace the trigger if it already exists (handles re-entrant application on a DB that
-- had this migration partially applied, e.g. a manual pgAdmin run that was interrupted).
DROP TRIGGER IF EXISTS trg_ura_post_management_scope_guard ON user_role_assignments;

CREATE TRIGGER trg_ura_post_management_scope_guard
    BEFORE INSERT OR UPDATE ON user_role_assignments
    FOR EACH ROW EXECUTE FUNCTION ura_post_management_scope_guard();
