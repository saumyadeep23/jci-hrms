-- V119: closure of the Supplementary Leave business confirmations (V118 is immutable: every change is a NEW rule version, the old one is RETIRED and stays
-- readable through the snapshot of the applications it governed), Leave Conversion (Policy 14), the Leave-Not-Due separation guard and the Sabbatical accrual flag.
-- Confirmed: below-board-level superannuation age 58 (central calculation in Java, not in SQL); Leave Not Due sanctioner / Contractual statutory sanctioner = the existing
-- sanction-authority matrix (no authority_role_code, authority confirmed); Special Casual Leave = full pay with ground rules; Sabbatical = unpaid, no EL / HPL accrual;
-- Adoption window adoption date .. adoption date + 180 days; Union / Association = OMITTED_FOR_NOW (not selectable for new applications).

-- SCL: Special Casual Leave: full pay and the confirmed ground rules
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, r.max_spell_days, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, 'PAID', r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, r.authority_role_code, r.authority_confirmed, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, '{"grounds":["SPORTS_EVENTS","CULTURAL_ACTIVITIES","MOUNTAINEERING_TREKKING","FAMILY_PLANNING","RE_EMPLOYED_EX_SERVICEMEN","NATURAL_CALAMITIES_BANDHS","COOPERATIVE_SOCIETY_MEETINGS","HINDI_PARISHAD","ELECTIONS","DIFFERENTLY_ABLED_CG_EMPLOYEES","OTHER_PURPOSES"],"groundRules":{"FAMILY_PLANNING":{"procedures":{"VASECTOMY":{"maxWorkingDays":6,"extendedMaxWorkingDays":12},"TUBECTOMY":{"maxDays":14},"LAPAROSCOPY":{"maxDays":14}}},"SPORTS_EVENTS":{"levels":["NATIONAL","STATE"],"annualMaxDays":30},"CULTURAL_ACTIVITIES":{"levels":["INTER_PSU","ZONAL"],"annualMaxDays":30},"ELECTIONS":{"exactDays":1},"NATURAL_CALAMITIES_BANDHS":{"withinShutdownPeriod":true},"DIFFERENTLY_ABLED_CG_EMPLOYEES":{"annualMaxDays":10,"purposes":["CONFERENCE","SPECIALISED_TRAINING","ASSISTIVE_FITTING"]}}}'::jsonb, 'Policy 4.2.1 Special Casual Leave, p.3 (confirmed ground rules)', 'CONFIRMED: full pay / on duty. Vasectomy 6 working days (12 with medical extension); tubectomy / laparoscopy 14 days; sports and cultural representation 30 days a year each; election 1 day (polling day); natural calamity / bandh for the supported shutdown period; differently-abled 10 days a year.'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'SCL' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'SCL' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'SCL' AND n.version = 2;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT r.id, x.evidence_type, x.description, x.required_at, NULL, x.cond FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
JOIN (VALUES
 ('PROCEDURE_CERTIFICATE', 'Certificate of the family-planning procedure (vasectomy / tubectomy / laparoscopy)', 'SANCTION', 'ground=FAMILY_PLANNING'),
 ('MEDICAL_EXTENSION_CERTIFICATE', 'Medical grounds for extending vasectomy leave from 6 to 12 working days', 'SUBMISSION', 'medicalExtension'),
 ('CALAMITY_NOTIFICATION', 'Notification / confirmation of the shutdown or blockade by the District Administration or the Head of Office', 'SUBMISSION', 'ground=NATURAL_CALAMITIES_BANDHS')
) AS x(evidence_type, description, required_at, cond) ON true
WHERE t.code = 'SCL' AND r.version = 2;

-- SABBATICAL: Sabbatical: unpaid, no EL / HPL accrual, existing authority matrix
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, r.max_spell_days, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, 'UNPAID', r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, NULL, r.authority_confirmed, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, '{"noElHplAccrual":true}'::jsonb, r.source_clause, 'CONFIRMED: unpaid, no pay or allowances; the absence earns neither Earned Leave nor Half Pay Leave. Sanctioned through the existing sanction-authority matrix (an HoD is in the Manager-and-above tier). Age <= 54 (7.1.3) stays an explicit condition.'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'SABBATICAL' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'SABBATICAL' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'SABBATICAL' AND n.version = 2;
-- ADOPTION: Adoption: the confirmed window is the only duration rule
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, NULL, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, 180, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, r.pay_consequence, r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, r.authority_role_code, r.authority_confirmed, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, r.extra_params, r.source_clause, 'CONFIRMED window: adoption date <= start <= end <= adoption date + 180 calendar days (the whole spell lies inside it).'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'ADOPTION' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'ADOPTION' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'ADOPTION' AND n.version = 2;
-- LND: Leave Not Due: existing authority matrix, future-HPL ceiling and temporary-staff branch
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, r.max_spell_days, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, r.pay_consequence, r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, NULL, true, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, '{"medicalGroundsRequired":true,"notWithPreparatoryToRetirementEl":true,"futureHplCeiling":true,"superannuationAge":58,"temporaryStaff":{"probationStatus":"ON_PROBATION","minServiceMonths":12,"illnesses":["TUBERCULOSIS","LEPROSY","CANCER","MENTAL_ILLNESS","PROLONGED_TREATMENT"]}}'::jsonb, r.source_clause, 'CONFIRMED: sanctioned through the existing sanction-authority matrix; ceiling = min(360, floor(completed months from the return date to superannuation at 58 x 5 / 3)); temporary staff = regular recruit on probation (PIMS status ON_PROBATION) with at least 1 year of service, never contractual / outsourced.'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'LND' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'LND' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'LND' AND n.version = 2;
-- CONTRACT_STATUTORY: Contractual statutory leave: existing authority matrix
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, r.max_spell_days, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, r.pay_consequence, r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, NULL, true, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, r.extra_params, r.source_clause, 'CONFIRMED: sanctioned through the existing sanction-authority matrix, after the Head-Personnel finding (Personnel clearance).'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'CONTRACT_STATUTORY' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'CONTRACT_STATUTORY' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'CONTRACT_STATUTORY' AND n.version = 2;
-- EOL: Extraordinary leave: medical EOL exempt from purpose-based thresholds; no-other-leave condition
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, r.max_spell_days, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, r.pay_consequence, r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, r.authority_role_code, r.authority_confirmed, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, '{"purposes":["NO_OTHER_LEAVE_ADMISSIBLE","APPLIED_IN_WRITING","SICKNESS_ON_MEDICAL_CERTIFICATE","HIGHER_STUDIES","REGULARISATION_OF_ABSENCE","PURPOSE_WITHOUT_PAY_AND_ALLOWANCES","ACADEMIC_FELLOWSHIP"],"incrementCountingPurposes":["SICKNESS_ON_MEDICAL_CERTIFICATE","HIGHER_STUDIES"],"qualifyingPurposes":{"PURPOSE_WITHOUT_PAY_AND_ALLOWANCES":{"minServiceMonths":60,"minSpellMonths":6},"ACADEMIC_FELLOWSHIP":{"minServiceMonths":60,"maxSpellDays":90}},"noOtherLeaveOrWritingPurposes":["NO_OTHER_LEAVE_ADMISSIBLE","SICKNESS_ON_MEDICAL_CERTIFICATE"],"chainIntervenedSpells":true}'::jsonb, r.source_clause, 'CONFIRMED: the 5-year service and 6-month minimum apply to purpose-based / discretionary EOL only; medical EOL (4.2.5(b)(i)) needs neither but needs the medical certificate and either no other admissible leave or the staff''s written request. The missing clause (viii) is a typographical gap.'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'EOL' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'EOL' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'EOL' AND n.version = 2;
-- COMP_CL: Casual Compensatory Leave: non-executive (staff-level) employees only
INSERT INTO leave_category_rules (leave_type_id, employment_category, strict_category, version, effective_from, effective_to, status, gender_required, min_service_months, max_age_years, max_children_before_event, child_max_age_years, child_max_age_months_at_event, min_spell_days, max_spell_days, min_spell_months, max_spell_months, max_spell_exception_allowed, annual_limit_days, career_limit_days, max_spells_per_year, max_spells_career, min_advance_days, advance_waiver_flag, event_date_field, window_before_event_days, window_after_event_days, window_after_event_months, requires_no_balance_of, no_suspension_or_proceedings, holiday_treatment, accounting_mode, pay_consequence, entitlement_mode, entitlement_days, advance_enjoyment_allowed, authority_role_code, authority_confirmed, requires_personnel_clearance, service_book_event, fitness_certificate_required, counts_for_increment, extra_params, source_clause, policy_note)
SELECT r.leave_type_id, r.employment_category, r.strict_category, 2, r.effective_from, r.effective_to, r.status, r.gender_required, r.min_service_months, r.max_age_years, r.max_children_before_event, r.child_max_age_years, r.child_max_age_months_at_event, r.min_spell_days, r.max_spell_days, r.min_spell_months, r.max_spell_months, r.max_spell_exception_allowed, r.annual_limit_days, r.career_limit_days, r.max_spells_per_year, r.max_spells_career, r.min_advance_days, r.advance_waiver_flag, r.event_date_field, r.window_before_event_days, r.window_after_event_days, r.window_after_event_months, r.requires_no_balance_of, r.no_suspension_or_proceedings, r.holiday_treatment, r.accounting_mode, r.pay_consequence, r.entitlement_mode, r.entitlement_days, r.advance_enjoyment_allowed, r.authority_role_code, r.authority_confirmed, r.requires_personnel_clearance, r.service_book_event, r.fitness_certificate_required, r.counts_for_increment, '{"minWorkedMinutes":240,"oneDayPerWorkedDate":true,"staffLevelOnly":true}'::jsonb, r.source_clause, 'CONFIRMED: "staff level" = non-executive employees (PIMS grade-scale cadre STAFF); contractual / outsourced staff qualify where their grade scale or designation establishes the same tier.'
FROM leave_category_rules r JOIN leave_types t ON t.id = r.leave_type_id
WHERE t.code = 'COMP_CL' AND t.deleted_at IS NULL AND r.version = 1;
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'COMP_CL' AND r.version = 1;
INSERT INTO leave_category_evidence_requirements (rule_id, evidence_type, description, required_at, waived_by_detail, required_when_detail)
SELECT n.id, e.evidence_type, e.description, e.required_at, e.waived_by_detail, e.required_when_detail
FROM leave_category_rules n JOIN leave_types t ON t.id = n.leave_type_id
JOIN leave_category_rules o ON o.leave_type_id = n.leave_type_id AND o.version = 1 AND o.employment_category IS NOT DISTINCT FROM n.employment_category
JOIN leave_category_evidence_requirements e ON e.rule_id = o.id
WHERE t.code = 'COMP_CL' AND n.version = 2;
-- Union / Association activity leave: OMITTED_FOR_NOW. Configuration and history stay; new applications are not possible.
UPDATE leave_category_rules r SET status = 'RETIRED' FROM leave_types t WHERE t.id = r.leave_type_id AND t.code = 'UNION';
UPDATE leave_types SET is_active = false WHERE code = 'UNION' AND deleted_at IS NULL;

-- ---------------------------------------------------------------------------------------------------------------------------------
-- Leave Conversion (Policy 14): one request per original sanctioned application, routed to the original sanctioning authority (immutable route snapshot);
-- an approved conversion reverses the original accounting, closes the original as CONVERTED and books the converted leave - never deleting anything.
-- ---------------------------------------------------------------------------------------------------------------------------------
ALTER TABLE leave_applications DROP CONSTRAINT ck_leave_applications_status;
ALTER TABLE leave_applications ADD CONSTRAINT ck_leave_applications_status CHECK (status IN ('DRAFT','PENDING_APPROVAL','APPROVED','REJECTED','CANCELLED','CONVERTED'));
ALTER TABLE leave_applications ADD COLUMN converted_from_application_id BIGINT REFERENCES leave_applications(id);
CREATE UNIQUE INDEX uq_leave_applications_converted_from ON leave_applications(converted_from_application_id) WHERE converted_from_application_id IS NOT NULL;

ALTER TABLE leave_application_actions DROP CONSTRAINT ck_leave_application_actions_action_type;
ALTER TABLE leave_application_actions ADD CONSTRAINT ck_leave_application_actions_action_type CHECK (action_type IN
    ('SUBMIT','RECOMMEND_FORWARD','SANCTION','REJECT','CANCEL','EVIDENCE_ATTACHED','EVIDENCE_VERIFIED','EVIDENCE_REJECTED','PERSONNEL_CLEARANCE','RESUMPTION',
     'CONVERSION_REQUESTED','CONVERSION_APPROVED','CONVERSION_REJECTED','CONVERSION_CANCELLED','CONVERTED_FROM'));

CREATE TABLE leave_conversion_requests (
    id                        BIGSERIAL PRIMARY KEY,
    original_application_id   BIGINT       NOT NULL REFERENCES leave_applications(id),
    employee_id               BIGINT       NOT NULL REFERENCES employees(id),
    target_leave_type_id      BIGINT       NOT NULL REFERENCES leave_types(id),
    reason                    VARCHAR(1000) NOT NULL,
    category_details          JSONB,
    evidence                  JSONB,
    status                    VARCHAR(12)  NOT NULL DEFAULT 'PENDING',
    return_date               DATE         NOT NULL,
    requested_by              BIGINT       NOT NULL REFERENCES employees(id),
    requested_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    assigned_to_employee_id   BIGINT       NOT NULL REFERENCES employees(id),
    route_step_id             BIGINT       REFERENCES leave_application_route_steps(id),
    decided_by                BIGINT       REFERENCES employees(id),
    decided_at                TIMESTAMPTZ,
    decision_remarks          VARCHAR(1000),
    new_application_id        BIGINT       REFERENCES leave_applications(id),
    original_reversal_ledger_entry_id BIGINT REFERENCES leave_ledger_entries(id),
    new_debit_ledger_entry_id BIGINT       REFERENCES leave_ledger_entries(id),
    accounting_note           VARCHAR(200),
    CONSTRAINT ck_lcv_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED'))
);
CREATE UNIQUE INDEX uq_lcv_one_live_per_application ON leave_conversion_requests(original_application_id) WHERE status IN ('PENDING','APPROVED');
CREATE INDEX ix_lcv_assignee ON leave_conversion_requests(assigned_to_employee_id, status);

CREATE TABLE leave_payroll_adjustment_requirements (
    id                     BIGSERIAL PRIMARY KEY,
    conversion_id          BIGINT       NOT NULL UNIQUE REFERENCES leave_conversion_requests(id),
    employee_id            BIGINT       NOT NULL REFERENCES employees(id),
    from_application_id    BIGINT       NOT NULL REFERENCES leave_applications(id),
    to_application_id      BIGINT       NOT NULL REFERENCES leave_applications(id),
    start_date             DATE         NOT NULL,
    end_date               DATE         NOT NULL,
    days                   NUMERIC(7,1) NOT NULL,
    from_pay_consequence   VARCHAR(30),
    to_pay_consequence     VARCHAR(30),
    status                 VARCHAR(30)  NOT NULL DEFAULT 'PAYROLL_INTEGRATION_PENDING',
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_lpar_status CHECK (status IN ('PAYROLL_INTEGRATION_PENDING','CONSUMED'))
);

-- Leave Not Due at separation: the outstanding advance-HPL liability is flagged (never erased); recovery execution belongs to Payroll / Terminal Settlement.
CREATE TABLE leave_advance_recovery_requirements (
    id              BIGSERIAL PRIMARY KEY,
    liability_id    BIGINT       NOT NULL REFERENCES leave_advance_liabilities(id),
    exit_request_id BIGINT       NOT NULL REFERENCES exit_clearance_requests(id),
    outstanding_days NUMERIC(7,2) NOT NULL,
    status          VARCHAR(30)  NOT NULL DEFAULT 'PAYROLL_INTEGRATION_PENDING',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_larr UNIQUE (liability_id, exit_request_id),
    CONSTRAINT ck_larr_status CHECK (status IN ('PAYROLL_INTEGRATION_PENDING','CONSUMED'))
);
