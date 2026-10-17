-- Effective-dated Leave/Station Leave sanction authority configuration and immutable route snapshots.
-- Approved by the user for JCI/MD/CIR/2026-27/01. Historical applications are not rewritten.
INSERT INTO functional_role_master
    (role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation)
VALUES
    ('MANAGING_DIRECTOR', 'Managing Director', 'FUNCTIONAL', TRUE, TRUE),
    ('DIRECTOR_FINANCE', 'Director (Finance)', 'FUNCTIONAL', TRUE, TRUE),
    ('CHIEF_VIGILANCE_OFFICER', 'Chief Vigilance Officer', 'GOVERNANCE', FALSE, TRUE),
    ('GM_OPERATIONS_MARKETING', 'General Manager (Operations/Marketing)', 'FUNCTIONAL', TRUE, TRUE),
    ('REGIONAL_MANAGER', 'Regional Manager', 'FUNCTIONAL', TRUE, TRUE)
ON CONFLICT (role_code) DO NOTHING;

CREATE TABLE leave_sanction_rules (
    id BIGSERIAL PRIMARY KEY,
    rule_code VARCHAR(80) NOT NULL,
    description VARCHAR(500) NOT NULL,
    office_category VARCHAR(20) NOT NULL,
    applicant_functional_role_id UUID REFERENCES functional_role_master(role_id),
    department_id BIGINT REFERENCES departments(id),
    designation_level_from INTEGER,
    designation_level_to INTEGER,
    authority_resolver_type VARCHAR(50) NOT NULL,
    sanction_functional_role_id UUID NOT NULL REFERENCES functional_role_master(role_id),
    authority_scope_mode VARCHAR(30) NOT NULL,
    routing_mode VARCHAR(30) NOT NULL DEFAULT 'PROPER_CHANNEL',
    priority INTEGER NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    source_type VARCHAR(30) NOT NULL,
    source_reference VARCHAR(150) NOT NULL,
    source_date DATE NOT NULL,
    version INTEGER NOT NULL,
    created_by BIGINT REFERENCES employees(id), created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by BIGINT REFERENCES employees(id), updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    approved_by BIGINT REFERENCES employees(id), approved_at TIMESTAMPTZ,
    CONSTRAINT uq_leave_sanction_rule_version UNIQUE(rule_code, version),
    CONSTRAINT ck_leave_sanction_rule_dates CHECK(effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT ck_leave_sanction_rule_status CHECK(status IN ('DRAFT','ACTIVE','SUPERSEDED','INACTIVE')),
    CONSTRAINT ck_leave_sanction_office_category CHECK(office_category IN ('HEAD_OFFICE','FIELD')),
    CONSTRAINT ck_leave_sanction_resolver CHECK(authority_resolver_type IN ('FIXED_FUNCTIONAL_ROLE','APPLICANT_OFFICE_FUNCTIONAL_ROLE')),
    CONSTRAINT ck_leave_sanction_scope CHECK(authority_scope_mode IN ('GLOBAL','APPLICANT_OFFICE')),
    CONSTRAINT ck_leave_sanction_levels CHECK(designation_level_from IS NULL OR designation_level_to IS NULL OR designation_level_to >= designation_level_from)
);
CREATE INDEX ix_leave_sanction_rule_effective ON leave_sanction_rules(status, office_category, effective_from, effective_to, priority);

CREATE TABLE leave_application_route_steps (
    id BIGSERIAL PRIMARY KEY,
    leave_application_id BIGINT REFERENCES leave_applications(id),
    station_leave_request_id BIGINT REFERENCES station_leave_requests(id),
    sequence_no INTEGER NOT NULL,
    authority_employee_id BIGINT NOT NULL REFERENCES employees(id),
    authority_post_id BIGINT REFERENCES post_master(id),
    authority_functional_role_id UUID REFERENCES functional_role_master(role_id),
    step_type VARCHAR(30) NOT NULL,
    step_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    action VARCHAR(30), acted_at TIMESTAMPTZ, remarks VARCHAR(1000),
    rule_id BIGINT NOT NULL REFERENCES leave_sanction_rules(id),
    rule_version INTEGER NOT NULL,
    source_reference VARCHAR(150) NOT NULL,
    snapshotted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_leave_route_one_parent CHECK((leave_application_id IS NOT NULL AND station_leave_request_id IS NULL) OR (leave_application_id IS NULL AND station_leave_request_id IS NOT NULL)),
    CONSTRAINT ck_leave_route_step_type CHECK(step_type IN ('REPORTING_AUTHORITY','SANCTIONING_AUTHORITY')),
    CONSTRAINT uq_leave_route_leave_sequence UNIQUE(leave_application_id, sequence_no),
    CONSTRAINT uq_leave_route_station_sequence UNIQUE(station_leave_request_id, sequence_no)
);
CREATE INDEX ix_leave_route_leave ON leave_application_route_steps(leave_application_id, sequence_no);
CREATE INDEX ix_leave_route_station ON leave_application_route_steps(station_leave_request_id, sequence_no);

ALTER TABLE station_leave_requests ADD COLUMN current_assigned_to BIGINT REFERENCES employees(id);
CREATE INDEX ix_station_leave_current_assigned_to ON station_leave_requests(current_assigned_to, status) WHERE deleted_at IS NULL;

INSERT INTO permissions(code, description) VALUES
 ('LEAVE_AUTHORITY_RULE_VIEW', 'View and preview effective Leave sanction authority rules within scope')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions(role_code, permission_code) VALUES
 ('HR_ADMIN_PERS', 'LEAVE_AUTHORITY_RULE_VIEW'), ('HR_MAKER_PERS', 'LEAVE_AUTHORITY_RULE_VIEW')
ON CONFLICT DO NOTHING;

-- E4 (hierarchy 6) is the existing structured Manager threshold; lower numbers are more senior.
INSERT INTO leave_sanction_rules(rule_code,description,office_category,designation_level_from,designation_level_to,authority_resolver_type,sanction_functional_role_id,authority_scope_mode,priority,effective_from,source_type,source_reference,source_date,version)
SELECT 'HO_MANAGER_AND_ABOVE','Head Office Manager grade and above','HEAD_OFFICE',1,6,'FIXED_FUNCTIONAL_ROLE',role_id,'GLOBAL',100,DATE '2026-06-02','CIRCULAR','JCI/MD/CIR/2026-27/01',DATE '2026-06-02',1 FROM functional_role_master WHERE role_code='MANAGING_DIRECTOR';

INSERT INTO leave_sanction_rules(rule_code,description,office_category,department_id,designation_level_from,designation_level_to,authority_resolver_type,sanction_functional_role_id,authority_scope_mode,priority,effective_from,source_type,source_reference,source_date,version)
SELECT 'HO_BELOW_MANAGER_'||d.id,'Head Office below Manager - '||d.name,'HEAD_OFFICE',d.id,7,15,'FIXED_FUNCTIONAL_ROLE',fr.role_id,'GLOBAL',90,DATE '2026-06-02','CIRCULAR','JCI/MD/CIR/2026-27/01',DATE '2026-06-02',1
FROM departments d JOIN functional_role_master fr ON fr.role_code='DIRECTOR_FINANCE' WHERE upper(d.code) IN ('HR','FIN','FINANCE') OR upper(d.name) IN ('HR','HUMAN RESOURCES','FINANCE');

INSERT INTO leave_sanction_rules(rule_code,description,office_category,department_id,designation_level_from,designation_level_to,authority_resolver_type,sanction_functional_role_id,authority_scope_mode,priority,effective_from,source_type,source_reference,source_date,version)
SELECT 'HO_BELOW_MANAGER_VIGILANCE_'||d.id,'Head Office below Manager - Vigilance','HEAD_OFFICE',d.id,7,15,'FIXED_FUNCTIONAL_ROLE',fr.role_id,'GLOBAL',90,DATE '2026-06-02','CIRCULAR','JCI/MD/CIR/2026-27/01',DATE '2026-06-02',1
FROM departments d JOIN functional_role_master fr ON fr.role_code='CHIEF_VIGILANCE_OFFICER' WHERE upper(d.code)='VIGILANCE' OR upper(d.name)='VIGILANCE';

INSERT INTO leave_sanction_rules(rule_code,description,office_category,department_id,designation_level_from,designation_level_to,authority_resolver_type,sanction_functional_role_id,authority_scope_mode,priority,effective_from,source_type,source_reference,source_date,version)
SELECT 'HO_BELOW_MANAGER_MARKETING_'||d.id,'Head Office below Manager - Marketing','HEAD_OFFICE',d.id,7,15,'FIXED_FUNCTIONAL_ROLE',fr.role_id,'GLOBAL',90,DATE '2026-06-02','CIRCULAR','JCI/MD/CIR/2026-27/01',DATE '2026-06-02',1
FROM departments d JOIN functional_role_master fr ON fr.role_code='GM_OPERATIONS_MARKETING' WHERE upper(d.code) IN ('MKT','MARKETING') OR upper(d.name)='MARKETING';

INSERT INTO leave_sanction_rules(rule_code,description,office_category,applicant_functional_role_id,authority_resolver_type,sanction_functional_role_id,authority_scope_mode,priority,effective_from,source_type,source_reference,source_date,version)
SELECT 'FIELD_REGIONAL_MANAGER','Regional Manager routes to Managing Director','FIELD',a.role_id,'FIXED_FUNCTIONAL_ROLE',s.role_id,'GLOBAL',100,DATE '2026-06-02','CIRCULAR','JCI/MD/CIR/2026-27/01',DATE '2026-06-02',1 FROM functional_role_master a CROSS JOIN functional_role_master s WHERE a.role_code='REGIONAL_MANAGER' AND s.role_code='MANAGING_DIRECTOR';

INSERT INTO leave_sanction_rules(rule_code,description,office_category,authority_resolver_type,sanction_functional_role_id,authority_scope_mode,priority,effective_from,source_type,source_reference,source_date,version)
SELECT 'FIELD_OTHER_TO_REGIONAL_MANAGER','Other field/DPC employee routes to respective Regional Manager','FIELD','APPLICANT_OFFICE_FUNCTIONAL_ROLE',role_id,'APPLICANT_OFFICE',10,DATE '2026-06-02','CIRCULAR','JCI/MD/CIR/2026-27/01',DATE '2026-06-02',1 FROM functional_role_master WHERE role_code='REGIONAL_MANAGER';
