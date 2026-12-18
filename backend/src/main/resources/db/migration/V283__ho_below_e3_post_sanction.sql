INSERT INTO leave_sanction_rules
    (rule_code, description, office_category, designation_level_from, designation_level_to,
     authority_resolver_type, sanction_functional_role_id, authority_scope_mode, routing_mode,
     priority, effective_from, status, source_type, source_reference, source_date, version)
SELECT 'HO_BELOW_E3_POST_SANCTION',
       'Head Office below E3 - POST reporting with departmental sanction authority',
       'HEAD_OFFICE', 8, 15, 'FIXED_FUNCTIONAL_ROLE', role_id, 'GLOBAL', 'POST_STRUCTURE',
       111, DATE '2026-11-12', 'ACTIVE', 'POLICY_DIRECTION',
       'Head Office below E3 sanction routing policy direction', DATE '2026-11-12', 1
FROM functional_role_master WHERE role_code = 'POST_ACCEPTING_AUTHORITY';
