-- User-directed policy effective 6 November 2026. Existing route snapshots are unchanged.
-- E1 is hierarchy level 9; only E0 and S5-S1 (levels 10-15) are below E1.
-- This is a route-stage label, not a functional-charge assignment or an access grant.
INSERT INTO functional_role_master
    (role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation)
VALUES ('POST_ACCEPTING_AUTHORITY', 'Accepting authority of applicant POST', 'FUNCTIONAL', FALSE, FALSE)
ON CONFLICT (role_code) DO NOTHING;

INSERT INTO leave_sanction_rules
    (rule_code, description, office_category, designation_level_from, designation_level_to,
     authority_resolver_type, sanction_functional_role_id, authority_scope_mode, routing_mode,
     priority, effective_from, status, source_type, source_reference, source_date, version)
SELECT 'HO_BELOW_E1_POST_ACCEPTING_AUTHORITY',
       'Head Office below E1 - POST reporting structure to POST accepting authority',
       'HEAD_OFFICE', 10, 15, 'FIXED_FUNCTIONAL_ROLE', role_id, 'GLOBAL', 'POST_STRUCTURE',
       110, DATE '2026-11-06', 'ACTIVE', 'POLICY_DIRECTION',
       'User direction 2026-11-06: HO below E1 follows POST structure to accepting authority',
       DATE '2026-11-06', 1
FROM functional_role_master WHERE role_code = 'POST_ACCEPTING_AUTHORITY';
