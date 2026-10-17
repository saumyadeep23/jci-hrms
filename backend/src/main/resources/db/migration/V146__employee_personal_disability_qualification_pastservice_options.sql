-- V146: Employee Onboarding / Edit Employee option and validation changes.
--
--  * Gender: + TRANSGENDER (employees and dependents).
--  * Marital status: + LEGALLY_SEPARATED.
--  * Names: middle and last name optional. employees.full_name was a STORED GENERATED column
--    (first || ' ' || middle || ' ' || last), which is NULL as soon as last_name is NULL and cannot be re-expressed
--    in place. DROP EXPRESSION keeps every stored value (and the five views that depend on the column), and a
--    BEFORE trigger now maintains it with the same formula minus the blank parts.
--  * Disability: two-value band (BELOW_40 / AT_LEAST_40) and UDID on employee_social_profiles; the 7 Phase-2 disability
--    types are deactivated (kept, never deleted) and the 4 approved types VH/HH/OH/MH added, with a non-destructive
--    "suggested successor" pointer for the unambiguous legacy categories only.
--  * Qualification level: + CA_CMA_CS; course type: + PRIVATE.
--  * Past service organisation type: + PSB, PSI (also on incoming fund transfers, which share the Java enum).
--
-- Nothing is deleted or rewritten except the additive backfill of disability_percentage_band from the already certified
-- percentage (only where the new column is NULL). Recruitment mode keeps PROMOTION in its CHECK on purpose: historical
-- records stay valid; new writes are rejected in the service layer. Blood group needs no change (UNKNOWN was never stored).

-- ---------------------------------------------------------------- employees: names, gender, marital status
ALTER TABLE employees ALTER COLUMN last_name DROP NOT NULL;
ALTER TABLE employees ALTER COLUMN full_name DROP EXPRESSION;

CREATE OR REPLACE FUNCTION fn_employees_set_full_name() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    NEW.full_name := concat_ws(' ', NULLIF(btrim(NEW.first_name), ''), NULLIF(btrim(NEW.middle_name), ''), NULLIF(btrim(NEW.last_name), ''));
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_employees_set_full_name
    BEFORE INSERT OR UPDATE OF first_name, middle_name, last_name ON employees
    FOR EACH ROW EXECUTE FUNCTION fn_employees_set_full_name();

ALTER TABLE employees DROP CONSTRAINT ck_employees_gender;
ALTER TABLE employees ADD CONSTRAINT ck_employees_gender
    CHECK (gender::text = ANY (ARRAY['MALE', 'FEMALE', 'OTHER', 'PREFER_NOT_TO_SAY', 'TRANSGENDER']::text[]));

ALTER TABLE employees DROP CONSTRAINT ck_employees_marital_status;
ALTER TABLE employees ADD CONSTRAINT ck_employees_marital_status
    CHECK (marital_status::text = ANY (ARRAY['SINGLE', 'MARRIED', 'WIDOWED', 'DIVORCED', 'LEGALLY_SEPARATED', 'OTHER']::text[]));

ALTER TABLE employee_dependents DROP CONSTRAINT ck_employee_dependents_gender;
ALTER TABLE employee_dependents ADD CONSTRAINT ck_employee_dependents_gender
    CHECK (gender IS NULL OR gender::text = ANY (ARRAY['MALE', 'FEMALE', 'OTHER', 'PREFER_NOT_TO_SAY', 'TRANSGENDER']::text[]));

-- ---------------------------------------------------------------- disability type master
ALTER TABLE disability_type_master ADD COLUMN superseded_by_code VARCHAR(40);
COMMENT ON COLUMN disability_type_master.superseded_by_code IS
    'HR-approved SUGGESTED replacement for a retired category. Never applied automatically: existing employee rows keep their retired category until HR confirms.';

-- Insertion order is the display order (VH, HH, OH, MH).
INSERT INTO disability_type_master (code, label, is_active) VALUES
    ('VH', 'Visually Handicapped (VH)', TRUE),
    ('HH', 'Hearing Handicapped (HH)', TRUE),
    ('OH', 'Orthopedically Handicapped (OH)', TRUE),
    ('MH', 'Multiple Handicapped (MH)', TRUE)
ON CONFLICT (code) DO NOTHING;

UPDATE disability_type_master SET is_active = FALSE
 WHERE code IN ('LOCOMOTOR_MOBILITY', 'VISUAL_IMPAIRMENT', 'HEARING_IMPAIRMENT', 'SPEECH_LANGUAGE',
                'INTELLECTUAL_COGNITIVE', 'MENTAL_ILLNESS_PSYCHIATRIC', 'MULTIPLE_DISABILITIES');

-- Only the unambiguous mappings. Locomotor, Speech and Language, Intellectual and Mental Illness stay for HR review.
UPDATE disability_type_master SET superseded_by_code = 'VH' WHERE code = 'VISUAL_IMPAIRMENT';
UPDATE disability_type_master SET superseded_by_code = 'HH' WHERE code = 'HEARING_IMPAIRMENT';
UPDATE disability_type_master SET superseded_by_code = 'MH' WHERE code = 'MULTIPLE_DISABILITIES';

-- ---------------------------------------------------------------- employee_social_profiles: band + UDID
ALTER TABLE employee_social_profiles
    ADD COLUMN disability_percentage_band VARCHAR(12),
    ADD COLUMN udid VARCHAR(18);

ALTER TABLE employee_social_profiles ADD CONSTRAINT ck_esp_disability_percentage_band
    CHECK (disability_percentage_band IS NULL OR disability_percentage_band IN ('BELOW_40', 'AT_LEAST_40'));
ALTER TABLE employee_social_profiles ADD CONSTRAINT ck_esp_udid_format
    CHECK (udid IS NULL OR udid ~ '^[A-Z]{2}[0-9]{16}$');
ALTER TABLE employee_social_profiles ADD CONSTRAINT ck_esp_band_and_udid_require_pwbd
    CHECK (is_pwbd OR (udid IS NULL AND disability_percentage_band IS NULL));
CREATE UNIQUE INDEX uq_esp_udid ON employee_social_profiles (udid) WHERE udid IS NOT NULL;

COMMENT ON COLUMN employee_social_profiles.udid IS 'Unique Disability ID - sensitive identifier: never written to audit snapshots, never returned by list endpoints.';
COMMENT ON COLUMN employee_social_profiles.disability_percentage_band IS 'Authoritative band going forward (Double TA eligibility is derived from it server-side). disability_percentage stays as the historical certified value.';

-- Additive, non-destructive: derive the band for existing records from their certified percentage (0/1/39 -> BELOW_40; 40/100 -> AT_LEAST_40).
UPDATE employee_social_profiles
   SET disability_percentage_band = CASE WHEN disability_percentage >= 40 THEN 'AT_LEAST_40' ELSE 'BELOW_40' END
 WHERE is_pwbd AND disability_percentage IS NOT NULL AND disability_percentage_band IS NULL;

-- ---------------------------------------------------------------- qualifications
ALTER TABLE employee_qualifications DROP CONSTRAINT employee_qualifications_qualification_level_check;
ALTER TABLE employee_qualifications ADD CONSTRAINT employee_qualifications_qualification_level_check
    CHECK (qualification_level::text = ANY (ARRAY['10TH_SECONDARY', '12TH_HIGHER_SECONDARY', 'DIPLOMA', 'GRADUATION',
        'POST_GRADUATION', 'DOCTORATE_PHD', 'PROFESSIONAL_CERTIFICATION', 'CA_CMA_CS', 'OTHER']::text[]));

ALTER TABLE employee_qualifications DROP CONSTRAINT employee_qualifications_course_type_check;
ALTER TABLE employee_qualifications ADD CONSTRAINT employee_qualifications_course_type_check
    CHECK (course_type::text = ANY (ARRAY['FULL_TIME', 'PART_TIME', 'DISTANCE_CORRESPONDENCE', 'ONLINE', 'PRIVATE']::text[]));

-- ---------------------------------------------------------------- past service organisation type
ALTER TABLE employee_past_service_records DROP CONSTRAINT employee_past_service_records_organization_type_check;
ALTER TABLE employee_past_service_records ADD CONSTRAINT employee_past_service_records_organization_type_check
    CHECK (organization_type::text = ANY (ARRAY['CENTRAL_GOVT', 'STATE_GOVT', 'CENTRAL_PSU', 'STATE_PSU', 'AUTONOMOUS_BODY',
        'DEFENCE_ARMY_NAVY_AIRFORCE', 'PRIVATE_SECTOR', 'PSB', 'PSI', 'OTHER']::text[]));

ALTER TABLE employee_incoming_fund_transfers DROP CONSTRAINT ck_incoming_transfer_source_org_type;
ALTER TABLE employee_incoming_fund_transfers ADD CONSTRAINT ck_incoming_transfer_source_org_type
    CHECK (source_organization_type::text = ANY (ARRAY['CENTRAL_GOVT', 'STATE_GOVT', 'CENTRAL_PSU', 'STATE_PSU', 'AUTONOMOUS_BODY',
        'DEFENCE_ARMY_NAVY_AIRFORCE', 'PRIVATE_SECTOR', 'PSB', 'PSI', 'OTHER']::text[]));
