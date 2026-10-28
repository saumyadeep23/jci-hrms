-- Office-access scope enforcement (ALL_JCI / OFFICE / REGION / HO), closing VAPT finding VRA-H1
-- for the Payroll regional-summary report, the Employee directory/search/lookup endpoints, and the
-- unmasked PAN/bank-account grant.
--
-- Status: NOT YET APPLIED BY FLYWAY.
--
-- Part A adds the office hierarchy ro_master was missing entirely: a SUBORDINATE_OFFICE office
-- type and a self-referencing parent_ro_id column, so "the region containing office X" and
-- "every office in that region" become resolvable (RbacSecurity.OfficeHierarchyResolver).
-- An RO row IS the region for grouping purposes; a SUBORDINATE_OFFICE's region is its parent RO.
--
-- Part B seeds three new permission codes (EMPLOYEE_DIRECTORY_VIEW, EMPLOYEE_RECORD_EDIT,
-- EMPLOYEE_PII_UNMASK_VIEW) plus PAYROLL_VIEW grants, mirroring today's exact flat-role admission
-- sets 1:1 (RbacSecurity.HR_DIRECTORY_ROLES / EMPLOYEE_RECORD_EDIT_ROLES /
-- PayrollRegionalSummaryReportController's hasAnyRole list, minus the dead, never-seeded
-- FINANCE_ADMIN name) - deliberately not widening any role's practical reach.
--
-- Part C is a defence-in-depth DB trigger mirroring UserRoleAssignmentService.assign()'s new
-- HO/REGION posting-fitness guard and the scope_value-is-no-longer-used rule, so a direct SQL
-- insert into user_role_assignments also fails closed (same pattern as V141's
-- trg_ura_post_management_scope_guard).
--
-- IMPORTANT - run before deploying: the two pre-deployment audit queries in
-- docs/security/VAPT_READINESS_ASSESSMENT.md (VRA-H1 remediation notes) against the real jcihrms
-- database, to find any existing OFFICE/HO/REGION assignment whose effective access this migration
-- changes. This migration does not and cannot rewrite those rows for you.

-- ================================================================== Part A: office hierarchy

ALTER TABLE ro_master ADD COLUMN IF NOT EXISTS parent_ro_id BIGINT REFERENCES ro_master(id);

ALTER TABLE ro_master DROP CONSTRAINT IF EXISTS ck_ro_master_office_type;
ALTER TABLE ro_master ADD CONSTRAINT ck_ro_master_office_type
    CHECK (office_type IN ('HEAD_OFFICE', 'REGIONAL_OFFICE', 'WAREHOUSE', 'SUBORDINATE_OFFICE'));

-- parent_ro_id is required (and must reference a REGIONAL_OFFICE row) iff office_type =
-- SUBORDINATE_OFFICE, and forbidden for every other office_type. A plain CHECK constraint cannot
-- look up another row's office_type, hence a trigger (same reason V141 used one).
CREATE OR REPLACE FUNCTION ro_master_hierarchy_guard() RETURNS trigger AS $$
DECLARE
    parent_type VARCHAR(30);
BEGIN
    IF NEW.office_type = 'SUBORDINATE_OFFICE' THEN
        IF NEW.parent_ro_id IS NULL THEN
            RAISE EXCEPTION 'SUBORDINATE_OFFICE office % requires parent_ro_id', NEW.ro_code
                USING ERRCODE = 'check_violation';
        END IF;
        SELECT office_type INTO parent_type FROM ro_master WHERE id = NEW.parent_ro_id;
        IF parent_type IS DISTINCT FROM 'REGIONAL_OFFICE' THEN
            RAISE EXCEPTION 'SUBORDINATE_OFFICE office % parent_ro_id % must reference a REGIONAL_OFFICE row (found %)',
                NEW.ro_code, NEW.parent_ro_id, COALESCE(parent_type, 'no such row')
                USING ERRCODE = 'check_violation';
        END IF;
    ELSIF NEW.parent_ro_id IS NOT NULL THEN
        RAISE EXCEPTION 'parent_ro_id is only permitted for SUBORDINATE_OFFICE rows (office % is %)',
            NEW.ro_code, NEW.office_type
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_ro_master_hierarchy_guard ON ro_master;

CREATE TRIGGER trg_ro_master_hierarchy_guard
    BEFORE INSERT OR UPDATE ON ro_master
    FOR EACH ROW EXECUTE FUNCTION ro_master_hierarchy_guard();

-- ================================================================== Part B: permission catalogue

INSERT INTO permissions (code, description) VALUES
    ('EMPLOYEE_DIRECTORY_VIEW',
     'View/search/pick employees in the Employee Directory (list, detail lookup, 360 profile, '
     'superannuation calculation preview), within the caller''s authorised office scope'),
    ('EMPLOYEE_RECORD_EDIT',
     'Edit another employee''s core record or sub-records (address, bank account, qualification, '
     'family/nominee, vehicle, quarters, social profile, past service), within authorised office scope'),
    ('EMPLOYEE_PII_UNMASK_VIEW',
     'View another employee''s unmasked PAN number or bank account number, within authorised office '
     'scope - a dedicated sensitive-data permission, separate from EMPLOYEE_RECORD_EDIT')
ON CONFLICT (code) DO NOTHING;

-- Mirrors RbacSecurity.HR_DIRECTORY_ROLES exactly - no widening.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'EMPLOYEE_DIRECTORY_VIEW'),
    ('HR_ADMIN_PERS', 'EMPLOYEE_DIRECTORY_VIEW'),
    ('HR_MAKER_PERS', 'EMPLOYEE_DIRECTORY_VIEW'),
    ('HR_ADMIN_BILL', 'EMPLOYEE_DIRECTORY_VIEW'),
    ('HR_MAKER_BILL', 'EMPLOYEE_DIRECTORY_VIEW'),
    ('HR_ADMIN_EST', 'EMPLOYEE_DIRECTORY_VIEW'),
    ('HR_MAKER_EST', 'EMPLOYEE_DIRECTORY_VIEW')
ON CONFLICT DO NOTHING;

-- Mirrors RbacSecurity.EMPLOYEE_RECORD_EDIT_ROLES exactly - no widening.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'EMPLOYEE_RECORD_EDIT'),
    ('HR_ADMIN_PERS', 'EMPLOYEE_RECORD_EDIT')
ON CONFLICT DO NOTHING;

-- New dedicated sensitive-data permission (requirement: "explicit sensitive-data permission in
-- addition to office authorization"). Same grantee set as today's flat EMPLOYEE_RECORD_EDIT_ROLES
-- reuse for PII unmasking - not widened.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'EMPLOYEE_PII_UNMASK_VIEW'),
    ('HR_ADMIN_PERS', 'EMPLOYEE_PII_UNMASK_VIEW')
ON CONFLICT DO NOTHING;

-- PAYROLL_VIEW already exists (seeded in the authoritative baseline) for HR_MAKER_BILL/HR_ADMIN_BILL
-- only. PayrollRegionalSummaryReportController's CURRENT flat hasAnyRole(...) list also admits
-- HR_ADMIN and FIN_ADMIN_DISB (and the dead, never-seeded FINANCE_ADMIN name). Replacing that flat
-- role check with a pure PAYROLL_VIEW permission check means HR_ADMIN/FIN_ADMIN_DISB must receive
-- PAYROLL_VIEW too, or they lose regional-summary access entirely - mirroring current effective
-- admission, not widening it.
INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('HR_ADMIN', 'PAYROLL_VIEW'),
    ('FIN_ADMIN_DISB', 'PAYROLL_VIEW')
ON CONFLICT DO NOTHING;

-- ================================================================== Part C: assignment fitness guard

-- Defence-in-depth backstop for UserRoleAssignmentService.assign()'s new rules:
--   1. scope_value must be NULL for every scope type (OFFICE/REGION/HO are now resolved live from
--      the assignee's current posting, never from a value frozen at grant time).
--   2. HO scope requires the assignee's own current posting to resolve to a HEAD_OFFICE row.
--   3. REGION scope requires the assignee's own current posting to resolve to a REGIONAL_OFFICE or
--      SUBORDINATE_OFFICE row (with a resolvable REGIONAL_OFFICE parent), and must not be HEAD_OFFICE.
-- Posting resolution mirrors RbacSecurity.postingOfficeOf: employees.ro_id directly, falling back to
-- the employee's DPC's regional office (via dpc_master.ro_code) when ro_id is null - the same two
-- precedents PayrollRegionalSummaryReportService.officeFor() and
-- ShiftResolutionService.resolveOfficeCategory() already rely on.
CREATE OR REPLACE FUNCTION ura_office_scope_fitness_guard() RETURNS trigger AS $$
DECLARE
    target_ro_id BIGINT;
    target_office_type VARCHAR(30);
    parent_office_type VARCHAR(30);
BEGIN
    IF NEW.revoked_at IS NOT NULL THEN
        RETURN NEW;
    END IF;

    IF NEW.scope_value IS NOT NULL THEN
        RAISE EXCEPTION
            'scope_value is no longer used for any scope type (%); OFFICE/REGION/HO are resolved '
            'live from the assignee''s current posting - pass NULL', NEW.scope_type
            USING ERRCODE = 'check_violation';
    END IF;

    IF NEW.scope_type NOT IN ('HO', 'REGION') THEN
        RETURN NEW;
    END IF;

    SELECT COALESCE(e.ro_id, ro_via_dpc.id)
      INTO target_ro_id
      FROM application_users au
      JOIN employees e ON e.id = au.employee_id
      LEFT JOIN dpc_master dm ON dm.id = e.dpc_id
      LEFT JOIN ro_master ro_via_dpc ON ro_via_dpc.ro_code = dm.ro_code
     WHERE au.id = NEW.user_id;

    IF target_ro_id IS NULL THEN
        RAISE EXCEPTION
            '% scope requires the assignee to have a resolvable office posting', NEW.scope_type
            USING ERRCODE = 'check_violation';
    END IF;

    SELECT office_type INTO target_office_type FROM ro_master WHERE id = target_ro_id;

    IF NEW.scope_type = 'HO' AND target_office_type IS DISTINCT FROM 'HEAD_OFFICE' THEN
        RAISE EXCEPTION
            'HO scope requires the assignee to be posted at a Head Office (currently %)', target_office_type
            USING ERRCODE = 'check_violation';
    END IF;

    IF NEW.scope_type = 'REGION' THEN
        IF target_office_type = 'HEAD_OFFICE' THEN
            RAISE EXCEPTION 'REGION scope is not valid for a Head-Office-posted assignee'
                USING ERRCODE = 'check_violation';
        ELSIF target_office_type = 'REGIONAL_OFFICE' THEN
            NULL; -- the assignee's own office is the region root - always region-eligible
        ELSIF target_office_type = 'SUBORDINATE_OFFICE' THEN
            SELECT parent.office_type INTO parent_office_type
              FROM ro_master child JOIN ro_master parent ON parent.id = child.parent_ro_id
             WHERE child.id = target_ro_id;
            IF parent_office_type IS DISTINCT FROM 'REGIONAL_OFFICE' THEN
                RAISE EXCEPTION 'REGION scope requires a resolvable parent Regional Office'
                    USING ERRCODE = 'check_violation';
            END IF;
        ELSE
            RAISE EXCEPTION
                'REGION scope requires posting at a Regional Office or Subordinate Office (currently %)',
                target_office_type
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_ura_office_scope_fitness_guard ON user_role_assignments;

CREATE TRIGGER trg_ura_office_scope_fitness_guard
    BEFORE INSERT OR UPDATE ON user_role_assignments
    FOR EACH ROW EXECUTE FUNCTION ura_office_scope_fitness_guard();
