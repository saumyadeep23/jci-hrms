-- Production remediation for DB-driven Leave/Station Leave routing.
-- V103 remains immutable; existing applications and route snapshots are untouched.

CREATE TABLE leave_authority_post_assignments (
    id BIGSERIAL PRIMARY KEY,
    authority_role_id UUID NOT NULL REFERENCES functional_role_master(role_id),
    post_id BIGINT NOT NULL REFERENCES post_master(id),
    office_id BIGINT REFERENCES ro_master(id),
    effective_from DATE NOT NULL,
    effective_to DATE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    source_reference VARCHAR(150) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_leave_authority_post_dates CHECK(effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT uq_leave_authority_post_version UNIQUE(authority_role_id, post_id, effective_from)
);

CREATE INDEX ix_leave_authority_post_effective
    ON leave_authority_post_assignments(authority_role_id, office_id, is_active, effective_from, effective_to);

-- These are semantic authority-to-sanctioned-post mappings, never employee/incumbent mappings.
-- A change of incumbent in post_incumbency is therefore picked up automatically.
INSERT INTO leave_authority_post_assignments
    (authority_role_id, post_id, office_id, effective_from, source_reference)
SELECT fr.role_id, p.id, NULL, DATE '2026-06-02', 'JCI/MD/CIR/2026-27/01'
FROM functional_role_master fr
JOIN post_master p ON p.post_code = 'POST-DIRECTOR-01' AND p.deleted_at IS NULL
WHERE fr.role_code = 'MANAGING_DIRECTOR'
ON CONFLICT DO NOTHING;

INSERT INTO leave_authority_post_assignments
    (authority_role_id, post_id, office_id, effective_from, source_reference)
SELECT fr.role_id, p.id, NULL, DATE '2026-06-02', 'JCI/MD/CIR/2026-27/01'
FROM functional_role_master fr
JOIN post_master p ON p.post_code = 'POST-DIRECTOR-02' AND p.deleted_at IS NULL
WHERE fr.role_code = 'DIRECTOR_FINANCE'
ON CONFLICT DO NOTHING;

INSERT INTO leave_authority_post_assignments
    (authority_role_id, post_id, office_id, effective_from, source_reference)
SELECT fr.role_id, p.id, NULL, DATE '2026-06-02', 'JCI/MD/CIR/2026-27/01'
FROM functional_role_master fr
JOIN post_master p ON p.post_code = 'POST-GM-OM-01' AND p.deleted_at IS NULL
WHERE fr.role_code = 'GM_OPERATIONS_MARKETING'
ON CONFLICT DO NOTHING;

-- V103 used E4/level 6 as Manager. Current PIMS assigns Manager to E3/level 7.
-- Supersede the erroneous catalogue row without changing historical snapshots.
UPDATE leave_sanction_rules
SET status = 'SUPERSEDED', updated_at = now()
WHERE rule_code = 'HO_MANAGER_AND_ABOVE' AND version = 1 AND status = 'ACTIVE';

INSERT INTO leave_sanction_rules
    (rule_code, description, office_category, designation_level_from, designation_level_to,
     authority_resolver_type, sanction_functional_role_id, authority_scope_mode, priority,
     effective_from, source_type, source_reference, source_date, version)
SELECT 'HO_MANAGER_AND_ABOVE', 'Head Office Manager scale (E3) and above', 'HEAD_OFFICE', 1, 7,
       'FIXED_FUNCTIONAL_ROLE', role_id, 'GLOBAL', 100,
       DATE '2026-06-02', 'CIRCULAR', 'JCI/MD/CIR/2026-27/01', DATE '2026-06-02', 2
FROM functional_role_master WHERE role_code = 'MANAGING_DIRECTOR';

-- Lower-scale Head Office departmental matrix. Department identity remains DB-driven;
-- no employee or incumbent is embedded in these rules.
INSERT INTO leave_sanction_rules
    (rule_code, description, office_category, department_id, designation_level_from, designation_level_to,
     authority_resolver_type, sanction_functional_role_id, authority_scope_mode, priority,
     effective_from, source_type, source_reference, source_date, version)
SELECT 'HO_LOWER_SCALE_DIRECTOR_FINANCE_' || d.id,
       'Head Office lower scale - ' || d.name, 'HEAD_OFFICE', d.id, 8, 15,
       'FIXED_FUNCTIONAL_ROLE', fr.role_id, 'GLOBAL', 90,
       DATE '2026-06-02', 'CIRCULAR', 'JCI/MD/CIR/2026-27/01', DATE '2026-06-02', 1
FROM departments d
JOIN functional_role_master fr ON fr.role_code = 'DIRECTOR_FINANCE'
WHERE d.deleted_at IS NULL AND (
    upper(d.name) LIKE '%FINANCE%' OR upper(d.name) LIKE '%HUMAN RESOURCE%'
    OR upper(d.name) IN ('HR', 'INFORMATION TECHNOLOGY')
)
ON CONFLICT DO NOTHING;

INSERT INTO leave_sanction_rules
    (rule_code, description, office_category, department_id, designation_level_from, designation_level_to,
     authority_resolver_type, sanction_functional_role_id, authority_scope_mode, priority,
     effective_from, source_type, source_reference, source_date, version)
SELECT 'HO_LOWER_SCALE_MARKETING_' || d.id,
       'Head Office lower scale - ' || d.name, 'HEAD_OFFICE', d.id, 8, 15,
       'FIXED_FUNCTIONAL_ROLE', fr.role_id, 'GLOBAL', 90,
       DATE '2026-06-02', 'CIRCULAR', 'JCI/MD/CIR/2026-27/01', DATE '2026-06-02', 1
FROM departments d
JOIN functional_role_master fr ON fr.role_code = 'GM_OPERATIONS_MARKETING'
WHERE d.deleted_at IS NULL AND (upper(d.name) LIKE '%MARKETING%' OR upper(d.name) LIKE '%OPERATION%')
ON CONFLICT DO NOTHING;

INSERT INTO leave_sanction_rules
    (rule_code, description, office_category, department_id, designation_level_from, designation_level_to,
     authority_resolver_type, sanction_functional_role_id, authority_scope_mode, priority,
     effective_from, source_type, source_reference, source_date, version)
SELECT 'HO_LOWER_SCALE_VIGILANCE_' || d.id,
       'Head Office lower scale - Vigilance', 'HEAD_OFFICE', d.id, 8, 15,
       'FIXED_FUNCTIONAL_ROLE', fr.role_id, 'GLOBAL', 90,
       DATE '2026-06-02', 'CIRCULAR', 'JCI/MD/CIR/2026-27/01', DATE '2026-06-02', 1
FROM departments d
JOIN functional_role_master fr ON fr.role_code = 'CHIEF_VIGILANCE_OFFICER'
WHERE d.deleted_at IS NULL AND upper(d.name) LIKE '%VIGILANCE%'
ON CONFLICT DO NOTHING;

-- Enrich only future route snapshots. Existing snapshot rows remain unchanged.
ALTER TABLE leave_application_route_steps
    ADD COLUMN applicant_employee_code VARCHAR(50),
    ADD COLUMN applicant_post_code VARCHAR(30),
    ADD COLUMN applicant_designation_title VARCHAR(100),
    ADD COLUMN applicant_scale_code VARCHAR(10),
    ADD COLUMN applicant_department_code VARCHAR(30),
    ADD COLUMN posting_code VARCHAR(30),
    ADD COLUMN authority_employee_code VARCHAR(50),
    ADD COLUMN authority_post_code VARCHAR(30),
    ADD COLUMN authority_designation_title VARCHAR(100),
    ADD COLUMN authority_type VARCHAR(50),
    ADD COLUMN functional_charge_code VARCHAR(50),
    ADD COLUMN business_date DATE;
