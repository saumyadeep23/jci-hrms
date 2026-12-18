-- External officers share the personnel identity used by approvals and TA/DA, but never payroll.
ALTER TABLE employees ADD COLUMN external_officer boolean NOT NULL DEFAULT false,
    ADD COLUMN external_charge_closed boolean NOT NULL DEFAULT false,
    ADD COLUMN parent_organisation varchar(255), ADD COLUMN parent_designation varchar(255),
    ADD COLUMN external_order_reference varchar(150), ADD COLUMN external_order_document varchar(500),
    ADD COLUMN external_charge_from date, ADD COLUMN external_charge_to date,
    ADD COLUMN external_reimbursement_until date, ADD COLUMN verified_external_email varchar(255),
    ADD COLUMN external_email_verified_by varchar(255), ADD COLUMN external_email_verified_at timestamptz,
    ADD COLUMN external_tada_scale_code varchar(50) REFERENCES grade_scale_master(scale_code);
ALTER TABLE employees ALTER COLUMN cpf_ac_no DROP NOT NULL;
ALTER TABLE employees ADD CONSTRAINT ck_employee_cpf_internal CHECK (external_officer OR cpf_ac_no IS NOT NULL),
    ADD CONSTRAINT ck_external_officer_details CHECK (NOT external_officer OR
      (parent_organisation IS NOT NULL AND parent_designation IS NOT NULL AND external_order_reference IS NOT NULL
       AND external_order_document IS NOT NULL AND external_charge_from IS NOT NULL
       AND (external_charge_to IS NULL OR external_charge_to >= external_charge_from)
       AND cpf_ac_no IS NULL AND NOT is_nps_eligible AND NOT is_eps_eligible AND NOT is_eps_higher_pension_eligible)),
    ADD CONSTRAINT ck_external_verified_email CHECK (verified_external_email IS NULL OR
      (external_officer AND external_email_verified_at IS NOT NULL AND external_email_verified_by IS NOT NULL));
CREATE SEQUENCE external_officer_code_seq;
CREATE TABLE external_officer_tenures (
    id bigserial PRIMARY KEY, employee_id bigint NOT NULL REFERENCES employees(id),
    charge_from date NOT NULL, charge_to date, order_reference varchar(100) NOT NULL, order_date date NOT NULL,
    order_document varchar(500) NOT NULL, tada_scale_code varchar(50) NOT NULL REFERENCES grade_scale_master(scale_code),
    created_by varchar(255) NOT NULL, created_at timestamptz NOT NULL DEFAULT now(), closed_at timestamptz, closed_by varchar(255),
    CHECK (charge_to IS NULL OR charge_to >= charge_from)
);
ALTER TABLE employee_employment_categories DROP CONSTRAINT employee_employment_categories_employment_category_check;
ALTER TABLE employee_employment_categories ADD CONSTRAINT employee_employment_categories_employment_category_check
    CHECK (employment_category IN ('REGULAR','CASUAL','CONTRACTUAL','OUTSOURCED','EXTERNAL_OFFICER'));

CREATE TABLE employee_reporting_authorities (
    id bigserial PRIMARY KEY, employee_id bigint NOT NULL REFERENCES employees(id),
    purpose varchar(30) NOT NULL DEFAULT 'REPORTING' CHECK (purpose IN ('REPORTING','TOUR_SANCTION')),
    authority_type varchar(20) NOT NULL CHECK (authority_type IN ('POST','FUNCTIONAL_ROLE')),
    post_id bigint REFERENCES post_master(id), role_id uuid REFERENCES functional_role_master(role_id),
    department_id bigint REFERENCES departments(id), office_id bigint REFERENCES ro_master(id),
    valid_from date NOT NULL, valid_to date, order_reference varchar(150) NOT NULL,
    created_by varchar(255) NOT NULL, created_at timestamptz NOT NULL DEFAULT now(), ended_by varchar(255), ended_at timestamptz,
    CHECK (valid_to IS NULL OR valid_to >= valid_from),
    CHECK ((authority_type='POST' AND post_id IS NOT NULL AND role_id IS NULL AND department_id IS NULL AND office_id IS NULL)
       OR (authority_type='FUNCTIONAL_ROLE' AND role_id IS NOT NULL AND post_id IS NULL))
);
CREATE INDEX ix_reporting_employee_dates ON employee_reporting_authorities(employee_id,valid_from,valid_to);

-- Defence in depth for direct writes, imports and future services. Reimbursement tables are deliberately excluded.
CREATE FUNCTION guard_external_officer_employee_benefits() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM employees WHERE id=NEW.employee_id AND external_officer) THEN
        RAISE EXCEPTION 'External officers are eligible for TA/DA only; % is not applicable', TG_TABLE_NAME USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
DO $$ DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['regular_pay_fixations','payroll_monthly_records','leave_balances','leave_ledger_entries',
        'leave_applications','daily_attendance','attendance_regularization_applications','mobile_punches','attendance_biometric_challenges',
        'biometric_enrollments','employee_face_templates','medical_claims','employee_cea_claims','ltc_applications','leave_encashment_application',
        'arrear_bill_lines','employee_loans',
        'cpf_balance_ledgers','cpf_loan_applications','cpf_trust_member_ledger_entries','jcieccs_member'] LOOP
        IF to_regclass('public.' || t) IS NOT NULL AND EXISTS
          (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name=t AND column_name='employee_id') THEN
            EXECUTE format('CREATE TRIGGER trg_external_officer_benefits BEFORE INSERT OR UPDATE ON %I FOR EACH ROW EXECUTE FUNCTION guard_external_officer_employee_benefits()',t);
        END IF;
    END LOOP;
END $$;

CREATE FUNCTION guard_external_officer_category() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.employment_category='EXTERNAL_OFFICER') IS DISTINCT FROM
       (SELECT external_officer FROM employees WHERE id=NEW.employee_id) THEN
        RAISE EXCEPTION 'External officer category must match the authorised personnel record' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_external_officer_category BEFORE INSERT OR UPDATE ON employee_employment_categories
    FOR EACH ROW EXECUTE FUNCTION guard_external_officer_category();
