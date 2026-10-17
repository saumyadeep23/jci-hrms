-- =====================================================================================================================================================
-- B117 - AUTHORITATIVE CLEAN-INSTALL BASELINE of the JCI HRMS application schema at the V117 boundary.
--
-- Flyway (10.x baseline migrations): on an EMPTY database Flyway applies this file INSTEAD of V1..V117 (LEGACY - never replayed there) and continues with V118+.
-- On an EXISTING database whose history already contains V117 this file is IGNORED (nothing executed, no checksum involved, no repair).
-- V1..V117 are historical record only and must never be edited. Reason: the legacy chain is not replayable (out-of-Flyway drift; see
-- docs/testing/FLYWAY_CLEAN_DB_REPRODUCIBILITY.md).
--
-- CONTENT: (1) application-owned schema (tables, sequences, constraints, indexes, views, functions, triggers, types, btree_gist) generated from the clean
-- development database with pg_dump --schema-only and CLASSIFIED: user-import staging tables (stg_*, staging_employees, staging_emp_scale_details), the
-- cpf_ledger_backup_pre_interest backup artefact and three tables without any code/entity/view/function dependency (department_master, employee_tax_declarations,
-- employee_tax_opening_balances) are EXCLUDED. (2) REFERENCE DATA that the legacy migrations themselves seeded (RBAC roles/permissions, leave types, shifts, grade
-- scales, payroll configuration, JCIECCS products, condonation policy ...). NO employees, users, credentials, transactions, audit rows, staging rows or test data.
-- Reference data that is NOT reproducible from version control (CPF rule engine, geography, holidays, DA history, organisational masters) is deliberately NOT
-- seeded: see docs/testing/V117_REFERENCE_DATA_INVENTORY.md.
-- =====================================================================================================================================================

SET LOCAL check_function_bodies = false;

--
-- PostgreSQL database dump
--

--
-- Name: btree_gist; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS btree_gist WITH SCHEMA public;

--
-- Name: EXTENSION btree_gist; Type: COMMENT; Schema: -; Owner: -
--

--
-- Name: cpf_rule_status; Type: TYPE; Schema: public; Owner: -
--

CREATE TYPE public.cpf_rule_status AS ENUM (
    'DRAFT',
    'PENDING_VERIFICATION',
    'PENDING_APPROVAL',
    'APPROVED',
    'REJECTED',
    'SUPERSEDED',
    'EXPIRED',
    'REQUIRES_CONFIRMATION'
);

--
-- Name: check_employee_dob(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.check_employee_dob() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF NEW.date_of_birth IS NOT NULL AND NEW.date_of_birth >= CURRENT_DATE THEN
        RAISE EXCEPTION 'date_of_birth must be before current date';
    END IF;
    RETURN NEW;
END;
$$;

--
-- Name: fn_calculate_jci_superannuation_date(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_calculate_jci_superannuation_date() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_dob DATE;
    v_target_bday DATE;
    v_age_superannuation_date DATE;
    v_final_retirement_date DATE;
    v_is_director BOOLEAN := false;
    v_category_type VARCHAR(50);
    v_director_doj DATE;
    v_5yr_term_date DATE;
    v_extended BOOLEAN := false;
    v_calc_basis VARCHAR(100);
    v_existing_is_director BOOLEAN;
    v_existing_director_doj DATE;
    v_own_designation_category VARCHAR(50);
BEGIN
    v_dob := NEW.date_of_birth;

    SELECT des.category_type, inc.start_date
    INTO v_category_type, v_director_doj
    FROM post_incumbency inc
    JOIN post_master pm ON pm.id = inc.post_id
    JOIN designations des ON des.id = pm.designation_id
    WHERE inc.employee_id = NEW.id
      AND inc.is_active = true
      AND inc.deleted_at IS NULL
    ORDER BY (des.category_type = 'Director') DESC, inc.start_date ASC
    LIMIT 1;

    IF v_category_type = 'Director' THEN
        v_is_director := true;
    END IF;

    -- Second, OR'd signal: the employee's own designations.category_type (employees.designation_id),
    -- for whoever has no active post_incumbency row to derive it from above.
    IF NOT v_is_director THEN
        SELECT des.category_type INTO v_own_designation_category
        FROM designations des
        WHERE des.id = NEW.designation_id;

        IF v_own_designation_category = 'Director' THEN
            v_is_director := true;
            IF v_director_doj IS NULL THEN
                v_director_doj := NEW.date_of_joining;
            END IF;
        END IF;
    END IF;

    -- SELECT ... INTO sets every target to NULL when it matches zero rows
    -- (true here on an employee's very first INSERT, before any
    -- employee_superannuation_details row exists) - COALESCE inside the
    -- select-list can't protect against that since it never gets evaluated
    -- in that case, so the post_incumbency-derived defaults above are only
    -- overridden when a row is actually FOUND.
    SELECT
        is_board_director,
        director_appointment_date,
        is_ministry_extended,
        ministry_extended_upto
    INTO
        v_existing_is_director,
        v_existing_director_doj,
        v_extended,
        v_5yr_term_date
    FROM employee_superannuation_details
    WHERE employee_id = NEW.id;

    IF FOUND THEN
        v_is_director := COALESCE(v_existing_is_director, v_is_director);
        v_director_doj := COALESCE(v_existing_director_doj, v_director_doj);
    END IF;
    v_extended := COALESCE(v_extended, false);

    IF v_is_director THEN
        v_target_bday := v_dob + INTERVAL '60 years';
    ELSE
        v_target_bday := v_dob + INTERVAL '58 years';
    END IF;

    IF EXTRACT(DAY FROM v_dob) = 1 THEN
        v_age_superannuation_date := (DATE_TRUNC('month', v_target_bday) - INTERVAL '1 day')::DATE;
    ELSE
        v_age_superannuation_date := (DATE_TRUNC('month', v_target_bday) + INTERVAL '1 month - 1 day')::DATE;
    END IF;

    IF v_is_director THEN
        IF v_director_doj IS NOT NULL THEN
            v_5yr_term_date := (v_director_doj + INTERVAL '5 years')::DATE;

            IF v_extended = true THEN
                v_final_retirement_date := v_age_superannuation_date;
                v_calc_basis := 'Director 60 Years (Ministry Extension Applied)';
            ELSE
                IF v_5yr_term_date < v_age_superannuation_date THEN
                    v_final_retirement_date := v_5yr_term_date;
                    v_calc_basis := 'Director 5-Year Initial Term Expiry (Earlier than 60 yrs)';
                ELSE
                    v_final_retirement_date := v_age_superannuation_date;
                    v_calc_basis := 'Director 60 Years Superannuation (Earlier than 5-yr tenure)';
                END IF;
            END IF;
        ELSE
            v_final_retirement_date := v_age_superannuation_date;
            v_calc_basis := 'Director 60 Years Superannuation';
        END IF;
    ELSE
        v_final_retirement_date := v_age_superannuation_date;
        v_calc_basis := 'Regular Superannuation (58 Years)';
    END IF;

    INSERT INTO employee_superannuation_details (
        employee_id, superannuation_date, is_board_director, director_appointment_date,
        initial_term_expiry_date, calculation_basis, updated_at
    )
    VALUES (NEW.id, v_final_retirement_date, v_is_director, v_director_doj, v_5yr_term_date, v_calc_basis, now())
    ON CONFLICT (employee_id) DO UPDATE SET
        superannuation_date       = EXCLUDED.superannuation_date,
        is_board_director         = EXCLUDED.is_board_director,
        director_appointment_date = EXCLUDED.director_appointment_date,
        initial_term_expiry_date  = EXCLUDED.initial_term_expiry_date,
        calculation_basis         = EXCLUDED.calculation_basis,
        updated_at                = now();

    RETURN NEW;
END;
$$;

--
-- Name: fn_generate_apar_instances_for_cycle(bigint); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_generate_apar_instances_for_cycle(p_cycle_id bigint) RETURNS TABLE(generated_employee_id bigint, generated_post_id bigint, assignment_type character varying, service_days_in_cycle integer, is_separate_apar_required boolean)
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_cycle_start DATE;
    v_cycle_end DATE;
BEGIN
    SELECT start_date, end_date INTO v_cycle_start, v_cycle_end
    FROM apar_cycles WHERE id = p_cycle_id;

    RETURN QUERY
    SELECT
        inc.employee_id,
        inc.post_id,
        inc.assignment_type,
        (LEAST(COALESCE(inc.end_date, v_cycle_end), v_cycle_end) -
         GREATEST(inc.start_date, v_cycle_start) + 1)::INT AS days_served,
        CASE
            WHEN inc.assignment_type = 'REGULAR' THEN true
            WHEN inc.assignment_type IN ('ADDITIONAL_CHARGE', 'OFFICIATING')
                 AND (LEAST(COALESCE(inc.end_date, v_cycle_end), v_cycle_end) - GREATEST(inc.start_date, v_cycle_start) + 1) >= 90
                 THEN true
            ELSE false
        END AS requires_apar
    FROM post_incumbency inc
    JOIN post_master p ON p.id = inc.post_id
    WHERE inc.deleted_at IS NULL
      AND inc.start_date <= v_cycle_end
      AND (inc.end_date IS NULL OR inc.end_date >= v_cycle_start);
END;
$$;

--
-- Name: fn_sync_post_vacancy_and_budget(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_sync_post_vacancy_and_budget() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_current_post_status VARCHAR(20);
    v_is_budgeted BOOLEAN;
    v_active_regular_count INT;
BEGIN
    SELECT vacancy_status, is_budgeted
    INTO v_current_post_status, v_is_budgeted
    FROM post_master
    WHERE id = NEW.post_id;

    IF v_current_post_status IN ('ABOLISHED', 'FROZEN') OR v_is_budgeted = false THEN
        RAISE EXCEPTION 'Action Blocked: Post % is currently % (Budgeted: %). No new incumbency permitted.',
            NEW.post_id, v_current_post_status, v_is_budgeted;
    END IF;

    IF (TG_OP = 'INSERT' OR (TG_OP = 'UPDATE' AND NEW.is_active = true)) THEN
        IF NEW.assignment_type = 'REGULAR' AND NEW.is_active = true THEN
            UPDATE post_master SET vacancy_status = 'OCCUPIED', updated_at = now() WHERE id = NEW.post_id;
        END IF;
    END IF;

    IF (TG_OP = 'UPDATE' AND (NEW.is_active = false OR NEW.end_date IS NOT NULL)) THEN
        SELECT COUNT(*) INTO v_active_regular_count
        FROM post_incumbency
        WHERE post_id = NEW.post_id AND is_active = true AND assignment_type = 'REGULAR' AND id <> NEW.id AND deleted_at IS NULL;

        IF v_active_regular_count = 0 THEN
            UPDATE post_master SET vacancy_status = 'VACANT', updated_at = now() WHERE id = NEW.post_id AND vacancy_status = 'OCCUPIED';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

--
-- Name: fn_sync_qualifying_past_service(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.fn_sync_qualifying_past_service() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_total_qualifying_days INT := 0;
BEGIN
    SELECT COALESCE(SUM(total_service_days), 0)
    INTO v_total_qualifying_days
    FROM employee_past_service_records
    WHERE employee_id = COALESCE(NEW.employee_id, OLD.employee_id)
      AND is_qualifying_for_pension_gratuity = true
      AND deleted_at IS NULL;

    UPDATE employees
    SET updated_at = now()
    WHERE id = COALESCE(NEW.employee_id, OLD.employee_id);

    RETURN NEW;
END;
$$;

--
-- Name: protect_late_condonation_batch(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.protect_late_condonation_batch() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.cycle_id <> OLD.cycle_id OR NEW.authority_type <> OLD.authority_type OR NEW.authority_employee_id <> OLD.authority_employee_id
     OR NEW.authority_employee_code <> OLD.authority_employee_code OR NEW.authority_name <> OLD.authority_name OR NEW.authority_role_code <> OLD.authority_role_code
     OR NEW.authority_designation IS DISTINCT FROM OLD.authority_designation OR NEW.routing_rule <> OLD.routing_rule OR NEW.scope_label IS DISTINCT FROM OLD.scope_label
     OR NEW.forwarded_at <> OLD.forwarded_at OR NEW.forwarded_by_employee_id <> OLD.forwarded_by_employee_id THEN
    RAISE EXCEPTION 'The forwarded authority snapshot of a late-condonation batch is immutable';
  END IF;
  RETURN NEW;
END;
$$;

--
-- Name: protect_late_condonation_record(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.protect_late_condonation_record() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE cyc VARCHAR(32); b RECORD;
BEGIN
  IF NEW.cycle_id <> OLD.cycle_id OR NEW.penalty_ledger_entry_id <> OLD.penalty_ledger_entry_id OR NEW.employee_id <> OLD.employee_id
     OR NEW.attendance_date <> OLD.attendance_date OR NEW.penalty_days <> OLD.penalty_days OR NEW.leave_type_code <> OLD.leave_type_code THEN
    RAISE EXCEPTION 'The identity of a late-condonation case is immutable';
  END IF;
  IF OLD.batch_id IS NOT NULL AND NEW.batch_id IS DISTINCT FROM OLD.batch_id THEN
    RAISE EXCEPTION 'A late-condonation case keeps its frozen authority batch';
  END IF;
  IF (NEW.prep_remarks IS DISTINCT FROM OLD.prep_remarks OR NEW.prep_flagged <> OLD.prep_flagged) THEN
    SELECT status INTO cyc FROM late_condonation_cycles WHERE id = NEW.cycle_id;
    IF cyc NOT IN ('OPEN','RETURNED_TO_MAKER') THEN
      RAISE EXCEPTION 'The prepared snapshot is frozen once submitted to HR Personnel Admin';
    END IF;
  END IF;
  IF OLD.status IN ('APPROVED_FOR_CONDONATION','PENALTY_RETAINED','POSTED','NOT_POSTED_ALREADY_REVERSED')
     AND (NEW.decided_by_employee_id IS DISTINCT FROM OLD.decided_by_employee_id OR NEW.decided_at IS DISTINCT FROM OLD.decided_at
          OR NEW.decision_remark IS DISTINCT FROM OLD.decision_remark) THEN
    RAISE EXCEPTION 'A recorded authority decision is never rewritten';
  END IF;
  IF NEW.decided_by_employee_id IS DISTINCT FROM OLD.decided_by_employee_id AND NEW.decided_by_employee_id IS NOT NULL THEN
    SELECT * INTO b FROM late_condonation_batches WHERE id = NEW.batch_id;
    IF b.id IS NULL OR b.authority_employee_id <> NEW.decided_by_employee_id THEN
      RAISE EXCEPTION 'Only the frozen authority of the batch may decide a case';
    END IF;
    IF NEW.decided_by_employee_id = NEW.employee_id AND b.authority_type <> 'HOD' THEN
      RAISE EXCEPTION 'Self-decision is permitted only for a designated HoD deciding as HoD';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

--
-- Name: protect_late_penalty_reversal_request(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.protect_late_penalty_reversal_request() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'Late penalty reversal requests are never deleted';
  END IF;
  IF OLD.status <> 'PENDING' THEN
    RAISE EXCEPTION 'A decided late penalty reversal request is immutable';
  END IF;
  IF NEW.employee_id <> OLD.employee_id OR NEW.daily_attendance_id <> OLD.daily_attendance_id
     OR NEW.original_ledger_entry_id <> OLD.original_ledger_entry_id OR NEW.reason <> OLD.reason
     OR NEW.requested_by_employee_id <> OLD.requested_by_employee_id OR NEW.request_type <> OLD.request_type THEN
    RAISE EXCEPTION 'The content of a late penalty reversal request cannot be edited';
  END IF;
  RETURN NEW;
END;
$$;

--
-- Name: protect_link_officer_assignment(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.protect_link_officer_assignment() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Link Officer assignments are immutable history and cannot be deleted';
    END IF;
    IF (NEW.leave_application_id, NEW.link_officer_employee_id, NEW.selected_by_employee_id, NEW.effective_from, NEW.effective_to,
        NEW.selection_remarks, NEW.warnings_accepted, NEW.conflict_summary, NEW.supersedes_id, NEW.created_at)
       IS DISTINCT FROM
       (OLD.leave_application_id, OLD.link_officer_employee_id, OLD.selected_by_employee_id, OLD.effective_from, OLD.effective_to,
        OLD.selection_remarks, OLD.warnings_accepted, OLD.conflict_summary, OLD.supersedes_id, OLD.created_at) THEN
        RAISE EXCEPTION 'Link Officer assignment content is immutable; supersede it with a new assignment';
    END IF;
    IF OLD.status IN ('SUPERSEDED','CANCELLED') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'An ended Link Officer assignment cannot be reopened';
    END IF;
    RETURN NEW;
END;
$$;

--
-- Name: protect_terminal_leave_certificate(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.protect_terminal_leave_certificate() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'Terminal leave verification certificates are immutable and cannot be deleted';
    END IF;
    IF (NEW.settlement_id, NEW.employee_id, NEW.boundary_ledger_entry_id, NEW.boundary_el_version, NEW.boundary_hpl_version,
        NEW.verified_el_balance, NEW.verified_hpl_balance, NEW.verified_el_days, NEW.verified_hpl_days, NEW.verifier_employee_id,
        NEW.verifier_post, NEW.verifier_designation, NEW.competent_verifier_rule, NEW.verified_at)
       IS DISTINCT FROM
       (OLD.settlement_id, OLD.employee_id, OLD.boundary_ledger_entry_id, OLD.boundary_el_version, OLD.boundary_hpl_version,
        OLD.verified_el_balance, OLD.verified_hpl_balance, OLD.verified_el_days, OLD.verified_hpl_days, OLD.verifier_employee_id,
        OLD.verifier_post, OLD.verifier_designation, OLD.competent_verifier_rule, OLD.verified_at) THEN
        RAISE EXCEPTION 'Terminal leave verification certificate content is immutable';
    END IF;
    IF OLD.status = 'REVOKED' AND NEW.status <> 'REVOKED' THEN
        RAISE EXCEPTION 'A revoked terminal leave verification certificate cannot be reinstated';
    END IF;
    RETURN NEW;
END;
$$;

--
-- Name: reject_late_condonation_mutation(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.reject_late_condonation_mutation() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  RAISE EXCEPTION '% rows are append-only / never deleted', TG_TABLE_NAME;
END;
$$;

--
-- Name: reject_late_penalty_event_mutation(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.reject_late_penalty_event_mutation() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  RAISE EXCEPTION 'Late penalty reversal audit events are append-only';
END;
$$;

--
-- Name: reject_link_officer_event_mutation(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.reject_link_officer_event_mutation() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    RAISE EXCEPTION 'Link Officer audit events are append-only';
END;
$$;

--
-- Name: reject_posted_leave_ledger_mutation(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.reject_posted_leave_ledger_mutation() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  RAISE EXCEPTION 'Posted statutory leave ledger rows are immutable; post a reversal/correction';
END;
$$;

--
-- Name: sp_apply_director_ministry_extension(bigint, character varying, date); Type: PROCEDURE; Schema: public; Owner: -
--

CREATE PROCEDURE public.sp_apply_director_ministry_extension(IN p_employee_id bigint, IN p_order_no character varying, IN p_order_date date)
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_dob DATE;
    v_60th_bday DATE;
    v_age_60_date DATE;
BEGIN
    SELECT date_of_birth INTO v_dob FROM employees WHERE id = p_employee_id;

    IF v_dob IS NULL THEN
        RAISE EXCEPTION 'Employee ID % not found.', p_employee_id;
    END IF;

    v_60th_bday := v_dob + INTERVAL '60 years';
    IF EXTRACT(DAY FROM v_dob) = 1 THEN
        v_age_60_date := (DATE_TRUNC('month', v_60th_bday) - INTERVAL '1 day')::DATE;
    ELSE
        v_age_60_date := (DATE_TRUNC('month', v_60th_bday) + INTERVAL '1 month - 1 day')::DATE;
    END IF;

    UPDATE employee_superannuation_details
    SET is_ministry_extended          = true,
        ministry_extension_order_no   = p_order_no,
        ministry_extension_order_date = p_order_date,
        ministry_extended_upto        = v_age_60_date,
        superannuation_date           = v_age_60_date,
        calculation_basis             = 'Director Extended by Ministry till 60 Years of Age',
        updated_at                    = now()
    WHERE employee_id = p_employee_id;
END;
$$;

--
-- Name: trg_employees_audit(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.trg_employees_audit() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_changed_fields JSONB := '{}'::jsonb;
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO employee_audit_logs (employee_id, action, changed_fields, old_data, new_data)
        VALUES (NEW.id, 'INSERT', NULL, NULL, to_jsonb(NEW));
        RETURN NEW;

    ELSIF TG_OP = 'UPDATE' THEN
        SELECT jsonb_object_agg(n.key, jsonb_build_object('old', o.value, 'new', n.value))
        INTO v_changed_fields
        FROM jsonb_each(to_jsonb(OLD)) o
        JOIN jsonb_each(to_jsonb(NEW)) n ON o.key = n.key
        WHERE o.value IS DISTINCT FROM n.value;

        IF v_changed_fields IS NOT NULL AND v_changed_fields != '{}'::jsonb THEN
            INSERT INTO employee_audit_logs (employee_id, action, changed_fields, old_data, new_data)
            VALUES (NEW.id, 'UPDATE', v_changed_fields, to_jsonb(OLD), to_jsonb(NEW));
        END IF;
        RETURN NEW;

    ELSIF TG_OP = 'DELETE' THEN
        INSERT INTO employee_audit_logs (employee_id, action, changed_fields, old_data, new_data)
        VALUES (OLD.id, 'DELETE', NULL, to_jsonb(OLD), NULL);
        RETURN OLD;
    END IF;

    RETURN NULL;
END;
$$;

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: apar_cycles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.apar_cycles (
    id bigint NOT NULL,
    cycle_year character varying(20) NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    status character varying(20) DEFAULT 'INITIATED'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_apar_cycles_dates CHECK ((end_date >= start_date)),
    CONSTRAINT ck_apar_cycles_status CHECK (((status)::text = ANY ((ARRAY['INITIATED'::character varying, 'SELF_APPRAISAL'::character varying, 'REPORTING'::character varying, 'REVIEWING'::character varying, 'ACCEPTING'::character varying, 'DISCLOSED'::character varying, 'CLOSED'::character varying])::text[])))
);

--
-- Name: apar_cycles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.apar_cycles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: apar_cycles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.apar_cycles_id_seq OWNED BY public.apar_cycles.id;

--
-- Name: application_users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.application_users (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    username character varying(255) NOT NULL,
    status character varying(30) DEFAULT 'PENDING_INVITATION'::character varying NOT NULL,
    identity_provider character varying(60),
    identity_subject character varying(255),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: application_users_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.application_users_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: application_users_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.application_users_id_seq OWNED BY public.application_users.id;

--
-- Name: attendance_payroll_cutoff; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.attendance_payroll_cutoff (
    id bigint NOT NULL,
    cutoff_month integer NOT NULL,
    cutoff_year integer NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    is_frozen boolean DEFAULT false NOT NULL,
    frozen_at timestamp with time zone,
    frozen_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_attendance_payroll_cutoff_month CHECK (((cutoff_month >= 1) AND (cutoff_month <= 12))),
    CONSTRAINT ck_attendance_payroll_cutoff_period CHECK ((period_end > period_start))
);

--
-- Name: attendance_payroll_cutoff_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.attendance_payroll_cutoff_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: attendance_payroll_cutoff_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.attendance_payroll_cutoff_id_seq OWNED BY public.attendance_payroll_cutoff.id;

--
-- Name: attendance_regularization_applications; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.attendance_regularization_applications (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    attendance_date date NOT NULL,
    daily_attendance_id bigint,
    reason_code character varying(30) NOT NULL,
    remarks text,
    corrected_in_time timestamp with time zone,
    corrected_out_time timestamp with time zone,
    approval_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    designated_approver_id bigint,
    approved_at timestamp with time zone,
    approver_remarks text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_attendance_regularization_reason_code CHECK (((reason_code)::text = ANY ((ARRAY['FORGOT_PUNCH'::character varying, 'DEVICE_FAILURE'::character varying, 'FIELD_DUTY'::character varying, 'GEOFENCE_ISSUE'::character varying, 'SYSTEM_ERROR'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT ck_attendance_regularization_status CHECK (((approval_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: attendance_regularization_applications_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.attendance_regularization_applications_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: attendance_regularization_applications_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.attendance_regularization_applications_id_seq OWNED BY public.attendance_regularization_applications.id;

--
-- Name: audit_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audit_logs (
    id bigint NOT NULL,
    entity_name character varying(100) NOT NULL,
    entity_id bigint NOT NULL,
    action character varying(10) NOT NULL,
    acting_username character varying(150),
    client_ip character varying(45),
    before_state jsonb,
    after_state jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_audit_logs_action CHECK (((action)::text = ANY ((ARRAY['CREATE'::character varying, 'UPDATE'::character varying, 'DELETE'::character varying])::text[])))
);

--
-- Name: audit_logs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.audit_logs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: audit_logs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.audit_logs_id_seq OWNED BY public.audit_logs.id;

--
-- Name: commuted_leave_clawbacks; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.commuted_leave_clawbacks (
    id bigint NOT NULL,
    leave_application_id bigint NOT NULL,
    cessation_type character varying(30) NOT NULL,
    cessation_date date NOT NULL,
    resumed_duty boolean NOT NULL,
    exception_type character varying(40),
    exception_reference character varying(250),
    excess_salary_amount numeric(14,2) DEFAULT 0 NOT NULL,
    financial_event_id bigint,
    correction_ledger_entry_id bigint,
    processed_by bigint NOT NULL,
    approved_by bigint NOT NULL,
    approved_at timestamp with time zone DEFAULT now() NOT NULL,
    processed_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_commuted_clawback_cessation CHECK (((cessation_type)::text = ANY ((ARRAY['RESIGNATION'::character varying, 'VOLUNTARY_RETIREMENT'::character varying])::text[]))),
    CONSTRAINT ck_commuted_clawback_exception CHECK (((exception_type IS NULL) OR ((exception_type)::text = ANY ((ARRAY['DEATH'::character varying, 'CERTIFIED_MEDICAL_INCAPACITY'::character varying])::text[]))))
);

--
-- Name: commuted_leave_clawbacks_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.commuted_leave_clawbacks_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: commuted_leave_clawbacks_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.commuted_leave_clawbacks_id_seq OWNED BY public.commuted_leave_clawbacks.id;

--
-- Name: commuted_leave_evidence_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.commuted_leave_evidence_events (
    id bigint NOT NULL,
    leave_application_id bigint NOT NULL,
    evidence_kind character varying(30) NOT NULL,
    document_id bigint NOT NULL,
    action character varying(20) NOT NULL,
    verification_status character varying(20) NOT NULL,
    actor_employee_id bigint NOT NULL,
    remarks character varying(1000),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_commuted_evidence_action CHECK (((action)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'VERIFIED'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_commuted_evidence_kind CHECK (((evidence_kind)::text = ANY ((ARRAY['MEDICAL_CERTIFICATE'::character varying, 'FITNESS_CERTIFICATE'::character varying])::text[]))),
    CONSTRAINT ck_commuted_evidence_status CHECK (((verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'VERIFIED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: commuted_leave_evidence_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.commuted_leave_evidence_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: commuted_leave_evidence_events_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.commuted_leave_evidence_events_id_seq OWNED BY public.commuted_leave_evidence_events.id;

--
-- Name: contractual_engagements; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contractual_engagements (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    scale_code character varying(10),
    monthly_lumpsum numeric(12,2) NOT NULL,
    contract_start_date date NOT NULL,
    contract_end_date date NOT NULL,
    approval_ref_no character varying(100) NOT NULL,
    engagement_terms text,
    is_current boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    CONSTRAINT ck_contractual_engagements_dates CHECK ((contract_end_date >= contract_start_date))
);

--
-- Name: contractual_engagements_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.contractual_engagements_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: contractual_engagements_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.contractual_engagements_id_seq OWNED BY public.contractual_engagements.id;

--
-- Name: cpf_annual_interest_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_annual_interest_runs (
    id bigint NOT NULL,
    fin_year character varying(9) NOT NULL,
    declared_interest_rate numeric(5,2) NOT NULL,
    interest_order_no character varying(100) NOT NULL,
    interest_order_date date NOT NULL,
    run_date date NOT NULL,
    total_members_processed integer DEFAULT 0 NOT NULL,
    total_interest_credited_ee numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_interest_credited_er numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_interest_credited_vpf numeric(14,2) DEFAULT 0.00 NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    posted_by bigint,
    posted_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    scope character varying(20) DEFAULT 'ALL_MEMBERS'::character varying NOT NULL,
    member_employee_id bigint,
    calculated_by bigint,
    calculated_at timestamp with time zone,
    reversed_by bigint,
    reversed_at timestamp with time zone,
    data_review_required boolean DEFAULT false NOT NULL,
    remarks text,
    CONSTRAINT ck_cpf_interest_run_fin_year CHECK (((fin_year)::text ~ '^[0-9]{4}-[0-9]{4}$'::text)),
    CONSTRAINT ck_cpf_interest_run_scope CHECK (((((scope)::text = 'ALL_MEMBERS'::text) AND (member_employee_id IS NULL)) OR (((scope)::text = 'SELECTED_MEMBER'::text) AND (member_employee_id IS NOT NULL)))),
    CONSTRAINT ck_cpf_interest_run_status CHECK (((status)::text = ANY ((ARRAY['CALCULATED'::character varying, 'POSTED'::character varying, 'REVERSED'::character varying, 'FAILED'::character varying])::text[])))
);

--
-- Name: cpf_annual_interest_runs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_annual_interest_runs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_annual_interest_runs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_annual_interest_runs_id_seq OWNED BY public.cpf_annual_interest_runs.id;

--
-- Name: cpf_application; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_application (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    application_number character varying(64) NOT NULL,
    employee_code character varying(32) NOT NULL,
    purpose_id uuid NOT NULL,
    rule_version_id uuid NOT NULL,
    status character varying(32) NOT NULL,
    applied_amount numeric(14,2) NOT NULL,
    eligible_amount numeric(14,2) NOT NULL,
    sanctioned_amount numeric(14,2),
    tenure_months integer,
    calculated_emi numeric(14,2),
    calculation_trace jsonb NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    sanctioned_at timestamp with time zone,
    disbursed_at timestamp with time zone,
    submitted_documents jsonb DEFAULT '[]'::jsonb NOT NULL
);

--
-- Name: cpf_application_ledger_allocation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_application_ledger_allocation (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    application_id uuid NOT NULL,
    head_id uuid NOT NULL,
    allocated_amount numeric(14,2) NOT NULL,
    recovered_amount numeric(14,2) DEFAULT 0.00 NOT NULL
);

--
-- Name: cpf_balance_ledgers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_balance_ledgers (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    employee_fund_balance numeric(12,2) DEFAULT 0 NOT NULL,
    employer_fund_balance numeric(12,2) DEFAULT 0 NOT NULL,
    vpf_balance numeric(12,2) DEFAULT 0 NOT NULL,
    last_interest_credited_date date,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_cpf_balance_ledgers_non_negative CHECK (((employee_fund_balance >= (0)::numeric) AND (employer_fund_balance >= (0)::numeric) AND (vpf_balance >= (0)::numeric)))
);

--
-- Name: cpf_balance_ledgers_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_balance_ledgers_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_balance_ledgers_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_balance_ledgers_id_seq OWNED BY public.cpf_balance_ledgers.id;

--
-- Name: cpf_head_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_head_master (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code character varying(32) NOT NULL,
    name character varying(128) NOT NULL,
    classification character varying(32) NOT NULL,
    is_interest_bearing boolean DEFAULT true NOT NULL,
    withdrawal_allowed boolean DEFAULT true NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);

--
-- Name: cpf_loan_applications; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_loan_applications (
    id bigint NOT NULL,
    loan_application_no character varying(50) NOT NULL,
    employee_id bigint NOT NULL,
    loan_type character varying(30) NOT NULL,
    purpose character varying(50) NOT NULL,
    applied_amount numeric(12,2) NOT NULL,
    sanctioned_amount numeric(12,2) NOT NULL,
    sanction_order_no character varying(100),
    sanction_date date,
    monthly_recovery_principal numeric(12,2) DEFAULT 0.00 NOT NULL,
    monthly_recovery_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_installments integer DEFAULT 0 NOT NULL,
    recovered_installments integer DEFAULT 0 NOT NULL,
    outstanding_balance numeric(12,2) DEFAULT 0.00 NOT NULL,
    status character varying(30) DEFAULT 'APPLIED'::character varying NOT NULL,
    disbursed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    rejection_remarks text,
    application_reason text,
    base_cpf_rate numeric(5,2) DEFAULT 8.25 NOT NULL,
    interest_rate numeric(5,2) DEFAULT 9.25 NOT NULL,
    total_interest_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    outstanding_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_interest_installments integer DEFAULT 0 NOT NULL,
    recovered_interest_installments integer DEFAULT 0 NOT NULL,
    recovery_phase character varying(20) DEFAULT 'PRINCIPAL'::character varying NOT NULL,
    is_preclosed boolean DEFAULT false NOT NULL,
    preclosed_at timestamp with time zone,
    sanc_nrw_ee numeric(12,2) DEFAULT 0 NOT NULL,
    sanc_nrw_er numeric(12,2) DEFAULT 0 NOT NULL,
    sanc_nrw_vpf numeric(12,2) DEFAULT 0 NOT NULL,
    cpf_application_id uuid,
    applicant_employee_id bigint,
    sanctioned_by_employee_id bigint,
    disbursed_by_employee_id bigint,
    rejected_by_employee_id bigint,
    CONSTRAINT ck_cpf_loan_status CHECK (((status)::text = ANY ((ARRAY['APPLIED'::character varying, 'SANCTIONED'::character varying, 'DISBURSED'::character varying, 'CLOSED'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_cpf_loan_type CHECK (((loan_type)::text = ANY ((ARRAY['REFUNDABLE_LOAN'::character varying, 'NON_REFUNDABLE_WITHDRAWAL'::character varying])::text[])))
);

--
-- Name: cpf_loan_applications_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_loan_applications_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_loan_applications_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_loan_applications_id_seq OWNED BY public.cpf_loan_applications.id;

--
-- Name: cpf_loan_batch_recovery; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_loan_batch_recovery (
    id bigint NOT NULL,
    loan_id bigint NOT NULL,
    payroll_batch_id bigint NOT NULL,
    recovery_phase character varying(20) NOT NULL,
    amount_recovered numeric(12,2) NOT NULL,
    outcome character varying(30) NOT NULL,
    ledger_entry_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: cpf_loan_batch_recovery_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_loan_batch_recovery_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_loan_batch_recovery_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_loan_batch_recovery_id_seq OWNED BY public.cpf_loan_batch_recovery.id;

--
-- Name: cpf_loan_recovery_policy; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_loan_recovery_policy (
    id bigint NOT NULL,
    commencement_mode character varying(40) DEFAULT 'NEXT_PAYROLL_MONTH_AFTER_DISBURSEMENT'::character varying NOT NULL,
    principal_installments_per_interest_installment integer DEFAULT 12 NOT NULL,
    effective_from date NOT NULL,
    effective_to date,
    remarks text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT cpf_loan_recovery_policy_commencement_mode_check CHECK (((commencement_mode)::text = 'NEXT_PAYROLL_MONTH_AFTER_DISBURSEMENT'::text)),
    CONSTRAINT cpf_loan_recovery_policy_principal_installments_per_inter_check CHECK ((principal_installments_per_interest_installment > 0))
);

--
-- Name: cpf_loan_recovery_policy_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_loan_recovery_policy_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_loan_recovery_policy_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_loan_recovery_policy_id_seq OWNED BY public.cpf_loan_recovery_policy.id;

--
-- Name: cpf_loan_settlement_transactions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_loan_settlement_transactions (
    id bigint NOT NULL,
    receipt_voucher_no character varying(50) NOT NULL,
    loan_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    fin_year character varying(9) NOT NULL,
    settlement_type character varying(30) NOT NULL,
    instrument_or_challan_no character varying(100) NOT NULL,
    instrument_date date NOT NULL,
    bank_realization_date date NOT NULL,
    trust_bank_account_code character varying(30) NOT NULL,
    principal_paid numeric(12,2) DEFAULT 0.00 NOT NULL,
    interest_paid numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_amount_paid numeric(12,2) NOT NULL,
    is_early_foreclosure boolean DEFAULT false NOT NULL,
    elapsed_months integer DEFAULT 0 NOT NULL,
    original_projected_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    recomputed_statutory_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    interest_rebate_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    challan_doc_ref character varying(100),
    remarks text,
    received_by bigint,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: cpf_loan_settlement_transactions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_loan_settlement_transactions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_loan_settlement_transactions_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_loan_settlement_transactions_id_seq OWNED BY public.cpf_loan_settlement_transactions.id;

--
-- Name: cpf_payroll_deduction_cap; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_payroll_deduction_cap (
    id bigint NOT NULL,
    normal_percent numeric(5,2) NOT NULL,
    cooperative_percent numeric(5,2),
    applicability character varying(200),
    legal_reference character varying(200),
    effective_from date NOT NULL,
    effective_to date,
    remarks text,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: cpf_payroll_deduction_cap_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_payroll_deduction_cap_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_payroll_deduction_cap_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_payroll_deduction_cap_id_seq OWNED BY public.cpf_payroll_deduction_cap.id;

--
-- Name: cpf_rule_audit_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_rule_audit_log (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    version_id uuid NOT NULL,
    action character varying(32) NOT NULL,
    previous_state jsonb,
    new_state jsonb,
    performed_by character varying(64) NOT NULL,
    reason text NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);

--
-- Name: cpf_rule_ceiling_component; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_rule_ceiling_component (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    detail_id uuid NOT NULL,
    component_name character varying(64) NOT NULL,
    source_metric character varying(64) NOT NULL,
    operator character varying(32) NOT NULL,
    factor_value numeric(14,4) NOT NULL,
    display_order integer DEFAULT 1 NOT NULL
);

--
-- Name: cpf_rule_document; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_rule_document (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    detail_id uuid NOT NULL,
    document_name character varying(128) NOT NULL,
    is_mandatory boolean DEFAULT true NOT NULL,
    allowed_mime_types character varying(256) DEFAULT 'application/pdf,image/jpeg'::character varying NOT NULL,
    max_size_kb integer DEFAULT 5120 NOT NULL
);

--
-- Name: cpf_rule_head_eligibility; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_rule_head_eligibility (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    detail_id uuid NOT NULL,
    head_id uuid NOT NULL,
    is_eligible boolean DEFAULT true NOT NULL,
    debit_priority integer NOT NULL,
    recredit_priority integer NOT NULL
);

--
-- Name: cpf_statutory_interest_rates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_statutory_interest_rates (
    id bigint NOT NULL,
    fin_year character varying(9) NOT NULL,
    base_cpf_rate numeric(5,2) NOT NULL,
    loan_markup_rate numeric(5,2) DEFAULT 1.00 NOT NULL,
    effective_loan_rate numeric(5,2) DEFAULT 9.25 NOT NULL,
    effective_from date NOT NULL,
    effective_to date NOT NULL,
    ministry_order_no character varying(100) NOT NULL,
    order_date date NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_cpf_statutory_rate_fin_year CHECK (((fin_year)::text ~ '^[0-9]{4}-[0-9]{4}$'::text))
);

--
-- Name: cpf_statutory_interest_rates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_statutory_interest_rates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_statutory_interest_rates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_statutory_interest_rates_id_seq OWNED BY public.cpf_statutory_interest_rates.id;

--
-- Name: cpf_transaction_disputes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_transaction_disputes (
    id bigint NOT NULL,
    dispute_number character varying(30) NOT NULL,
    employee_id bigint NOT NULL,
    cpf_ledger_transaction_id bigint NOT NULL,
    dispute_category character varying(30) NOT NULL,
    status character varying(30) DEFAULT 'OPEN'::character varying NOT NULL,
    employee_remarks text NOT NULL,
    attachment_s3_key character varying(500),
    attachment_original_filename character varying(255),
    raised_by bigint NOT NULL,
    raised_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    assigned_to bigint,
    assigned_at timestamp with time zone,
    reviewer_remarks text,
    clarification_request text,
    employee_response text,
    resolution_remarks text,
    resolved_by bigint,
    resolved_at timestamp with time zone,
    rejected_by bigint,
    rejected_at timestamp with time zone,
    withdrawn_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    version bigint DEFAULT 0 NOT NULL,
    CONSTRAINT ck_cpf_dispute_category CHECK (((dispute_category)::text = ANY ((ARRAY['EMPLOYEE_CONTRIBUTION'::character varying, 'EMPLOYER_CONTRIBUTION'::character varying, 'EPS_CONTRIBUTION'::character varying, 'VPF_CONTRIBUTION'::character varying, 'INTEREST'::character varying, 'LOAN_SANCTION'::character varying, 'LOAN_REPAYMENT'::character varying, 'WITHDRAWAL'::character varying, 'TRANSACTION_MISSING'::character varying, 'BALANCE'::character varying, 'TRANSACTION_DATE'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT ck_cpf_dispute_status CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'UNDER_REVIEW'::character varying, 'CLARIFICATION_REQUIRED'::character varying, 'RESOLVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
);

--
-- Name: cpf_transaction_disputes_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_transaction_disputes_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_transaction_disputes_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_transaction_disputes_id_seq OWNED BY public.cpf_transaction_disputes.id;

--
-- Name: cpf_trust_member_ledger_entries; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_trust_member_ledger_entries (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    fin_year character varying(9) NOT NULL,
    sal_month integer,
    sal_year integer,
    value_date date NOT NULL,
    entry_type character varying(30) NOT NULL,
    ee_share_credit numeric(12,2) DEFAULT 0.00 NOT NULL,
    ee_share_debit numeric(12,2) DEFAULT 0.00 NOT NULL,
    er_share_credit numeric(12,2) DEFAULT 0.00 NOT NULL,
    er_share_debit numeric(12,2) DEFAULT 0.00 NOT NULL,
    vpf_credit numeric(12,2) DEFAULT 0.00 NOT NULL,
    vpf_debit numeric(12,2) DEFAULT 0.00 NOT NULL,
    interest_credit numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_credit numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_debit numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_ee_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_er_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_vpf_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_total_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    payroll_run_id bigint,
    transfer_id bigint,
    loan_id bigint,
    reference_doc_no character varying(100),
    remarks text,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    is_provisional_rate boolean DEFAULT false NOT NULL,
    rate_applied numeric(5,2),
    rate_source_fin_year character varying(9),
    sanc_cpf_loan numeric(12,2) DEFAULT 0.00 NOT NULL,
    sanc_nrw_ee numeric(12,2) DEFAULT 0.00 NOT NULL,
    sanc_nrw_er numeric(12,2) DEFAULT 0.00 NOT NULL,
    sanc_nrw_vpf numeric(12,2) DEFAULT 0.00 NOT NULL,
    loan_repay_principal numeric(12,2) DEFAULT 0.00 NOT NULL,
    loan_repay_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    running_loan_cpf_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_nrw_ee_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_nrw_er_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    running_nrw_vpf_balance numeric(14,2) DEFAULT 0.00 NOT NULL,
    interest_run_id bigint,
    CONSTRAINT ck_cpf_ledger_entry_type CHECK (((entry_type)::text = ANY ((ARRAY['OPENING_BALANCE'::character varying, 'PAYROLL_MONTHLY'::character varying, 'DA_ARREAR'::character varying, 'TRANSFER_IN'::character varying, 'LOAN_WITHDRAWAL'::character varying, 'LOAN_REPAYMENT'::character varying, 'ANNUAL_INTEREST'::character varying, 'ANNUAL_INTEREST_REVERSAL'::character varying, 'INTERIM_SETTLEMENT_INTEREST'::character varying, 'FINAL_SETTLEMENT'::character varying])::text[]))),
    CONSTRAINT ck_cpf_ledger_fin_year CHECK (((fin_year)::text ~ '^[0-9]{4}-[0-9]{4}$'::text))
);

--
-- Name: COLUMN cpf_trust_member_ledger_entries.sanc_cpf_loan; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.sanc_cpf_loan IS 'Refundable CPF Advance/Loan disbursed (debit)';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.sanc_nrw_ee; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.sanc_nrw_ee IS 'Sanctioned Non-Refundable Withdrawal from Employee Share (NRW EMP)';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.sanc_nrw_er; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.sanc_nrw_er IS 'Sanctioned Non-Refundable Withdrawal from Employer Share (NRW JCI)';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.sanc_nrw_vpf; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.sanc_nrw_vpf IS 'Sanctioned Non-Refundable Withdrawal from VPF Share (NRW VPF)';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.loan_repay_principal; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.loan_repay_principal IS 'Refundable loan principal recovery installment';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.loan_repay_interest; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.loan_repay_interest IS 'Refundable loan interest recovery installment';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.running_loan_cpf_balance; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.running_loan_cpf_balance IS 'Outstanding CPF Refundable loan balance';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.running_nrw_ee_balance; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.running_nrw_ee_balance IS 'Cumulative NRW EE withdrawn balance';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.running_nrw_er_balance; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.running_nrw_er_balance IS 'Cumulative NRW ER withdrawn balance';

--
-- Name: COLUMN cpf_trust_member_ledger_entries.running_nrw_vpf_balance; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.cpf_trust_member_ledger_entries.running_nrw_vpf_balance IS 'Cumulative NRW VPF withdrawn balance';

--
-- Name: cpf_trust_member_ledger_entries_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.cpf_trust_member_ledger_entries_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: cpf_trust_member_ledger_entries_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.cpf_trust_member_ledger_entries_id_seq OWNED BY public.cpf_trust_member_ledger_entries.id;

--
-- Name: cpf_withdrawal_purpose_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_withdrawal_purpose_master (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    type_id uuid NOT NULL,
    code character varying(64) NOT NULL,
    name character varying(128) NOT NULL,
    description text,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);

--
-- Name: cpf_withdrawal_rule_detail; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_withdrawal_rule_detail (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    version_id uuid NOT NULL,
    min_service_months integer DEFAULT 0 NOT NULL,
    include_previous_service boolean DEFAULT true NOT NULL,
    allow_break_in_service boolean DEFAULT false NOT NULL,
    frequency_scope character varying(32) DEFAULT 'SERVICE'::character varying NOT NULL,
    max_occurrences integer DEFAULT 1 NOT NULL,
    max_active_concurrency integer DEFAULT 1 NOT NULL,
    balance_retention_pct numeric(5,2) DEFAULT 0.00 NOT NULL,
    repayment_credit_method character varying(32) DEFAULT 'ORIGINAL_DEBIT_HEAD'::character varying NOT NULL,
    min_tenure_months integer DEFAULT 12,
    max_tenure_months integer DEFAULT 60,
    default_tenure_months integer DEFAULT 24,
    interest_rate_annual numeric(5,2) DEFAULT 0.00,
    interest_method character varying(64) DEFAULT 'JCI_TRUST_PRINCIPAL_FIRST'::character varying,
    allow_prepayment boolean DEFAULT true,
    allow_conversion boolean DEFAULT true,
    payroll_cap_type character varying(32) DEFAULT 'NORMAL'::character varying NOT NULL,
    tax_rule_reference character varying(64) DEFAULT 'SEC_192A_STANDARD'::character varying,
    tax_service_threshold_months integer DEFAULT 60,
    workflow_definition_code character varying(64) DEFAULT 'STANDARD_CPF_APPROVAL'::character varying NOT NULL
);

--
-- Name: cpf_withdrawal_rule_version; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_withdrawal_rule_version (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    purpose_id uuid NOT NULL,
    version_tag character varying(32) NOT NULL,
    status public.cpf_rule_status DEFAULT 'DRAFT'::public.cpf_rule_status NOT NULL,
    effective_from date NOT NULL,
    effective_to date,
    approval_reference character varying(128),
    change_reason text NOT NULL,
    created_by character varying(64) NOT NULL,
    verified_by character varying(64),
    approved_by character varying(64),
    approved_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_effective_range CHECK (((effective_to IS NULL) OR (effective_to >= effective_from)))
);

--
-- Name: cpf_withdrawal_type_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.cpf_withdrawal_type_master (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    code character varying(32) NOT NULL,
    name character varying(128) NOT NULL,
    is_refundable boolean DEFAULT false NOT NULL,
    is_settlement boolean DEFAULT false NOT NULL,
    display_order integer DEFAULT 0 NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);

--
-- Name: da_projection_batches; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.da_projection_batches (
    id bigint NOT NULL,
    projection_code character varying(50) NOT NULL,
    scale_type character varying(20) DEFAULT 'IDA'::character varying NOT NULL,
    old_da_rate numeric(6,3) NOT NULL,
    new_da_rate numeric(6,3) NOT NULL,
    effective_from date NOT NULL,
    expected_drawal_month integer NOT NULL,
    expected_drawal_year integer NOT NULL,
    retro_months_count integer NOT NULL,
    total_active_employees integer NOT NULL,
    total_monthly_gross_delta numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_monthly_employer_cost_delta numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_arrear_gross_outgo numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_arrear_net_outgo numeric(14,2) DEFAULT 0.00 NOT NULL,
    total_employer_cost_outgo numeric(14,2) DEFAULT 0.00 NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    created_by bigint,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: da_projection_batches_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.da_projection_batches_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: da_projection_batches_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.da_projection_batches_id_seq OWNED BY public.da_projection_batches.id;

--
-- Name: da_projection_employees; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.da_projection_employees (
    id bigint NOT NULL,
    batch_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    pension_scheme character varying(10) NOT NULL,
    total_months_count integer NOT NULL,
    total_gross_arrears numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_employee_cpf_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_employer_jcpf_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_employee_nps_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_employer_nps_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_leave_encashment_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_net_arrear_payable numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_employer_cost numeric(12,2) DEFAULT 0.00 NOT NULL
);

--
-- Name: da_projection_employees_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.da_projection_employees_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: da_projection_employees_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.da_projection_employees_id_seq OWNED BY public.da_projection_employees.id;

--
-- Name: da_projection_monthly_breakups; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.da_projection_monthly_breakups (
    id bigint NOT NULL,
    projection_employee_id bigint NOT NULL,
    batch_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    sal_month integer NOT NULL,
    sal_year integer NOT NULL,
    month_label character varying(15) NOT NULL,
    total_days integer NOT NULL,
    paid_days numeric(4,1) NOT NULL,
    actual_basic_pay numeric(12,2) NOT NULL,
    old_da_rate numeric(6,3) NOT NULL,
    new_da_rate numeric(6,3) NOT NULL,
    delta_da numeric(12,2) NOT NULL,
    employee_cpf_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    employer_jcpf_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    employee_nps_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    employer_nps_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    net_monthly_arrear numeric(12,2) NOT NULL,
    employer_cost_monthly numeric(12,2) NOT NULL
);

--
-- Name: da_projection_monthly_breakups_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.da_projection_monthly_breakups_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: da_projection_monthly_breakups_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.da_projection_monthly_breakups_id_seq OWNED BY public.da_projection_monthly_breakups.id;

--
-- Name: da_rate_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.da_rate_history (
    id bigint NOT NULL,
    scale_type character varying(3) NOT NULL,
    effective_from date NOT NULL,
    da_percentage numeric(5,2) NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    effective_to date,
    order_number character varying(50),
    order_date date,
    remarks character varying(255),
    CONSTRAINT ck_da_rate_history_scale_type CHECK (((scale_type)::text = ANY ((ARRAY['IDA'::character varying, 'CDA'::character varying])::text[])))
);

--
-- Name: da_rate_history_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.da_rate_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: da_rate_history_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.da_rate_history_id_seq OWNED BY public.da_rate_history.id;

--
-- Name: daily_attendance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.daily_attendance (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    attendance_date date NOT NULL,
    status character varying(20) NOT NULL,
    in_time timestamp with time zone,
    out_time timestamp with time zone,
    total_working_hours numeric(4,2),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    detail_status character varying(30),
    remarks character varying(255),
    leave_application_id bigint,
    tour_request_id bigint,
    is_regularized boolean DEFAULT false NOT NULL,
    auto_penalty_debited boolean DEFAULT false NOT NULL,
    total_work_minutes integer,
    CONSTRAINT ck_daily_attendance_detail_status CHECK (((detail_status IS NULL) OR ((detail_status)::text = ANY ((ARRAY['PRESENT'::character varying, 'GRACE_APPLIED'::character varying, 'LATE_SHORT_HOURS'::character varying, 'REQUIRES_REGULARIZATION'::character varying, 'UNAUTHORIZED_LATE'::character varying, 'HALF_DAY_PRESENT'::character varying, 'HALF_DAY_SHORT'::character varying, 'HALF_DAY_ABSENT'::character varying, 'ON_LEAVE'::character varying, 'HOLIDAY'::character varying, 'WEEKOFF'::character varying, 'ABSENT'::character varying, 'IN_PROGRESS'::character varying, 'ON_TOUR'::character varying])::text[])))),
    CONSTRAINT ck_daily_attendance_status CHECK (((status)::text = ANY ((ARRAY['PRESENT'::character varying, 'ABSENT'::character varying, 'HALF_DAY'::character varying, 'ON_LEAVE'::character varying, 'HOLIDAY'::character varying, 'WEEKLY_OFF'::character varying])::text[])))
);

--
-- Name: daily_attendance_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.daily_attendance_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: daily_attendance_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.daily_attendance_id_seq OWNED BY public.daily_attendance.id;

--
-- Name: department_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.department_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: departments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.departments (
    id bigint NOT NULL,
    code character varying(20) NOT NULL,
    name character varying(100) NOT NULL,
    description character varying(255),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    short_code character varying(20),
    cadre_identity character varying(100),
    is_active boolean DEFAULT true NOT NULL,
    data_classification character varying(20) DEFAULT 'GENUINE'::character varying NOT NULL,
    CONSTRAINT ck_departments_data_classification CHECK (((data_classification)::text = ANY ((ARRAY['GENUINE'::character varying, 'TEST_FIXTURE'::character varying])::text[]))),
    CONSTRAINT ck_departments_fixture_deactivated CHECK ((((data_classification)::text = 'GENUINE'::text) OR (deleted_at IS NOT NULL)))
);

--
-- Name: departments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.departments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: departments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.departments_id_seq OWNED BY public.departments.id;

--
-- Name: designations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.designations (
    id bigint NOT NULL,
    title character varying(100) NOT NULL,
    description character varying(255),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    code character varying(20),
    short_name character varying(50),
    department_id bigint,
    category_type character varying(50),
    grade character varying(10),
    scale_grade character varying(20),
    is_active boolean DEFAULT true NOT NULL,
    scale_code character varying(10),
    grade_scale_id bigint,
    data_classification character varying(20) DEFAULT 'GENUINE'::character varying NOT NULL,
    CONSTRAINT ck_designations_data_classification CHECK (((data_classification)::text = ANY ((ARRAY['GENUINE'::character varying, 'TEST_FIXTURE'::character varying])::text[]))),
    CONSTRAINT ck_designations_fixture_deactivated CHECK ((((data_classification)::text = 'GENUINE'::text) OR (deleted_at IS NOT NULL)))
);

--
-- Name: designations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.designations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: designations_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.designations_id_seq OWNED BY public.designations.id;

--
-- Name: disciplinary_cases; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.disciplinary_cases (
    id bigint NOT NULL,
    case_number character varying(100) NOT NULL,
    employee_id bigint NOT NULL,
    case_type character varying(50) NOT NULL,
    status character varying(50) DEFAULT 'INITIATED'::character varying NOT NULL,
    charge_sheet_date date,
    inquiry_officer_id bigint,
    penalty_type character varying(50),
    penalty_effective_from date,
    penalty_effective_to date,
    remarks text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    is_deleted boolean DEFAULT false NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_disciplinary_cases_case_type CHECK (((case_type)::text = ANY ((ARRAY['CONDUCT_RULES'::character varying, 'FINANCIAL_IRREGULARITY'::character varying, 'VIGILANCE'::character varying, 'ABSENTEEISM'::character varying])::text[]))),
    CONSTRAINT ck_disciplinary_cases_penalty_type CHECK (((penalty_type IS NULL) OR ((penalty_type)::text = ANY ((ARRAY['CENSURE'::character varying, 'WITHHOLDING_INCREMENT'::character varying, 'REDUCTION_IN_PAY_SCALE'::character varying, 'RECOVERY_OF_LOSS'::character varying, 'SUSPENSION'::character varying, 'COMPULSORY_RETIREMENT'::character varying, 'DISMISSAL'::character varying, 'NONE'::character varying])::text[])))),
    CONSTRAINT ck_disciplinary_cases_status CHECK (((status)::text = ANY ((ARRAY['INITIATED'::character varying, 'CHARGE_SHEET_ISSUED'::character varying, 'INQUIRY_IN_PROGRESS'::character varying, 'REPORT_SUBMITTED'::character varying, 'PENALTY_IMPOSED'::character varying, 'EXONERATED'::character varying, 'CLOSED'::character varying])::text[])))
);

--
-- Name: disciplinary_cases_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.disciplinary_cases_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: disciplinary_cases_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.disciplinary_cases_id_seq OWNED BY public.disciplinary_cases.id;

--
-- Name: district_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.district_master (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    state_id uuid NOT NULL,
    district_code character varying(50) NOT NULL,
    code character varying(50),
    district_name character varying(100) NOT NULL,
    name character varying(100),
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    deleted_at timestamp with time zone
);

--
-- Name: dpc_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.dpc_master (
    id bigint NOT NULL,
    dpc_code character varying(20) NOT NULL,
    dpc_name character varying(150) NOT NULL,
    district character varying(100),
    state character varying(100),
    latitude numeric(10,7),
    longitude numeric(10,7),
    geofence_radius_meters integer DEFAULT 100,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    address_line text,
    pin_code character varying(10),
    district_code character varying(20),
    dpc_short_name character varying(20),
    dpc_type character varying(20) DEFAULT 'DPC'::character varying NOT NULL,
    city_class character varying(1) DEFAULT 'Z'::character varying NOT NULL,
    ro_code character varying(20) NOT NULL,
    deleted_by character varying(150),
    deletion_reason character varying(500),
    CONSTRAINT ck_dpc_master_city_class CHECK (((city_class)::text = ANY (ARRAY[('X'::character varying)::text, ('Y'::character varying)::text, ('Z'::character varying)::text]))),
    CONSTRAINT ck_dpc_master_dpc_code_format CHECK (((dpc_code)::text ~ '^[0-9]{4}$'::text)),
    CONSTRAINT ck_dpc_master_type CHECK (((dpc_type)::text = ANY (ARRAY[('DPC'::character varying)::text, ('SUB_DPC'::character varying)::text])))
);

--
-- Name: dpc_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.dpc_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: dpc_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.dpc_master_id_seq OWNED BY public.dpc_master.id;

--
-- Name: employee_addresses; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_addresses (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    address_type character varying(20) NOT NULL,
    address_line1 character varying(255) NOT NULL,
    address_line2 character varying(255),
    post_office character varying(150),
    police_station character varying(150),
    city character varying(100) NOT NULL,
    district character varying(100) NOT NULL,
    state character varying(100) NOT NULL,
    pin_code character varying(10) NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT employee_addresses_address_type_check CHECK (((address_type)::text = ANY ((ARRAY['PERMANENT'::character varying, 'PRESENT'::character varying, 'COMMUNICATION'::character varying])::text[]))),
    CONSTRAINT employee_addresses_pin_code_check CHECK (((pin_code)::text ~ '^[1-9][0-9]{5}$'::text))
);

--
-- Name: employee_addresses_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_addresses_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_addresses_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_addresses_id_seq OWNED BY public.employee_addresses.id;

--
-- Name: employee_apars; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_apars (
    id bigint NOT NULL,
    apar_cycle_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    reporting_officer_id bigint NOT NULL,
    reviewing_officer_id bigint NOT NULL,
    accepting_authority_id bigint NOT NULL,
    status character varying(30) DEFAULT 'DRAFT'::character varying NOT NULL,
    self_appraisal_text text,
    reporting_score numeric(4,2),
    reporting_remarks text,
    reviewing_score numeric(4,2),
    reviewing_remarks text,
    final_score numeric(4,2),
    final_grading character varying(20),
    representation_text text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_employee_apars_final_grading CHECK (((final_grading IS NULL) OR ((final_grading)::text = ANY ((ARRAY['OUTSTANDING'::character varying, 'VERY_GOOD'::character varying, 'GOOD'::character varying, 'FAIR'::character varying, 'POOR'::character varying])::text[])))),
    CONSTRAINT ck_employee_apars_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED_BY_EMPLOYEE'::character varying, 'REPORTED'::character varying, 'REVIEWED'::character varying, 'ACCEPTED'::character varying, 'DISCLOSED'::character varying, 'REPRESENTATION_SUBMITTED'::character varying, 'FINALIZED'::character varying])::text[])))
);

--
-- Name: employee_apars_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_apars_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_apars_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_apars_id_seq OWNED BY public.employee_apars.id;

--
-- Name: employee_audit_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_audit_logs (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    action character varying(10) NOT NULL,
    changed_fields jsonb,
    old_data jsonb,
    new_data jsonb,
    changed_by character varying(100) DEFAULT COALESCE(current_setting('app.current_user_id'::text, true), (SESSION_USER)::text),
    client_ip inet DEFAULT inet_client_addr(),
    created_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL,
    CONSTRAINT employee_audit_logs_action_check CHECK (((action)::text = ANY ((ARRAY['INSERT'::character varying, 'UPDATE'::character varying, 'DELETE'::character varying])::text[])))
);

--
-- Name: employee_audit_logs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_audit_logs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_audit_logs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_audit_logs_id_seq OWNED BY public.employee_audit_logs.id;

--
-- Name: employee_bank_accounts; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_bank_accounts (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    bank_name character varying(150) NOT NULL,
    bank_branch character varying(150) NOT NULL,
    bank_account_number character varying(35) NOT NULL,
    bank_ifsc character varying(11) NOT NULL,
    account_type character varying(20) DEFAULT 'SALARY'::character varying NOT NULL,
    is_primary_disbursal boolean DEFAULT true NOT NULL,
    status character varying(25) DEFAULT 'ACTIVE'::character varying NOT NULL,
    effective_from date DEFAULT CURRENT_DATE NOT NULL,
    effective_to date,
    change_reason text,
    cancelled_cheque_s3_key character varying(500),
    verified_by character varying(150),
    verified_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT employee_bank_accounts_account_type_check CHECK (((account_type)::text = ANY ((ARRAY['SAVINGS'::character varying, 'CURRENT'::character varying, 'SALARY'::character varying])::text[]))),
    CONSTRAINT employee_bank_accounts_bank_ifsc_check CHECK (((bank_ifsc)::text ~ '^[A-Z]{4}0[A-Z0-9]{6}$'::text)),
    CONSTRAINT employee_bank_accounts_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING_VERIFICATION'::character varying, 'ACTIVE'::character varying, 'HISTORICAL'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: employee_bank_accounts_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_bank_accounts_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_bank_accounts_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_bank_accounts_id_seq OWNED BY public.employee_bank_accounts.id;

--
-- Name: employee_cea_claims; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_cea_claims (
    id bigint NOT NULL,
    claim_no character varying(50) NOT NULL,
    employee_id bigint NOT NULL,
    dependent_id bigint NOT NULL,
    academic_year character varying(9) NOT NULL,
    claim_type character varying(30) DEFAULT 'CEA'::character varying NOT NULL,
    school_name character varying(200) NOT NULL,
    school_reg_no character varying(100),
    standard_class character varying(20) NOT NULL,
    period_from date NOT NULL,
    period_to date NOT NULL,
    claimed_amount numeric(12,2) NOT NULL,
    admissible_amount numeric(12,2) NOT NULL,
    passed_amount numeric(12,2),
    claim_status character varying(30) DEFAULT 'SUBMITTED'::character varying NOT NULL,
    verified_by_officer bigint,
    verified_at timestamp with time zone,
    sanction_order_no character varying(100),
    sanction_date date,
    sanctioned_by_officer bigint,
    bill_no character varying(100),
    bill_date date,
    passed_by_officer bigint,
    passed_at timestamp with time zone,
    is_payroll_processed boolean DEFAULT false NOT NULL,
    payroll_run_id bigint,
    supporting_doc_ref character varying(100),
    rejection_reason text,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: employee_cea_claims_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_cea_claims_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_cea_claims_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_cea_claims_id_seq OWNED BY public.employee_cea_claims.id;

--
-- Name: employee_code_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_code_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_dependents; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_dependents (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    name character varying(150) NOT NULL,
    relationship character varying(50) NOT NULL,
    date_of_birth date,
    is_dependent boolean DEFAULT true NOT NULL,
    is_covered_medical boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    is_divyang boolean DEFAULT false NOT NULL,
    disability_percentage numeric(5,2),
    is_multiple_birth_second_delivery boolean DEFAULT false NOT NULL,
    gender character varying(30),
    CONSTRAINT ck_employee_dependents_disability_percentage CHECK (((disability_percentage IS NULL) OR ((disability_percentage >= (0)::numeric) AND (disability_percentage <= (100)::numeric)))),
    CONSTRAINT ck_employee_dependents_gender CHECK (((gender IS NULL) OR ((gender)::text = ANY ((ARRAY['MALE'::character varying, 'FEMALE'::character varying, 'OTHER'::character varying, 'PREFER_NOT_TO_SAY'::character varying])::text[])))),
    CONSTRAINT ck_employee_dependents_relationship CHECK (((relationship)::text = ANY ((ARRAY['FATHER'::character varying, 'MOTHER'::character varying, 'SPOUSE'::character varying, 'SON'::character varying, 'DAUGHTER'::character varying])::text[])))
);

--
-- Name: employee_dependents_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_dependents_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_dependents_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_dependents_id_seq OWNED BY public.employee_dependents.id;

--
-- Name: employee_deputation_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_deputation_records (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    deputation_direction character varying(20) NOT NULL,
    organization_name character varying(200) NOT NULL,
    organization_type character varying(50) NOT NULL,
    posting_station character varying(100) NOT NULL,
    is_same_station boolean DEFAULT false NOT NULL,
    period_from date NOT NULL,
    period_to date NOT NULL,
    extension_valid_up_to date,
    pay_option character varying(40) NOT NULL,
    deputation_allowance_rate numeric(5,2) DEFAULT 0.00 NOT NULL,
    deputation_allowance_cap numeric(10,2) DEFAULT 0.00 NOT NULL,
    lspc_applicable boolean DEFAULT true NOT NULL,
    lspc_borne_by character varying(30) DEFAULT 'BORROWING_ORG'::character varying NOT NULL,
    lspc_monthly_rate numeric(12,2) DEFAULT 0.00 NOT NULL,
    status character varying(30) DEFAULT 'ACTIVE'::character varying NOT NULL,
    repatriation_order_no character varying(100),
    repatriation_date date,
    remarks text,
    created_by bigint,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: employee_deputation_records_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_deputation_records_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_deputation_records_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_deputation_records_id_seq OWNED BY public.employee_deputation_records.id;

--
-- Name: employee_documents; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_documents (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    document_category character varying(50) NOT NULL,
    document_title character varying(200) NOT NULL,
    file_s3_key character varying(500) NOT NULL,
    mime_type character varying(50) DEFAULT 'application/pdf'::character varying NOT NULL,
    file_size_bytes bigint,
    is_verified boolean DEFAULT false NOT NULL,
    verified_by character varying(150),
    verified_at timestamp with time zone,
    uploaded_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT employee_documents_document_category_check CHECK (((document_category)::text = ANY ((ARRAY['PHOTO'::character varying, 'SIGNATURE'::character varying, 'PAN_CARD'::character varying, 'AADHAAR'::character varying, 'CASTE_CERT'::character varying, 'PWBD_CERT'::character varying, 'APPOINTMENT_ORDER'::character varying, 'JOINING_REPORT'::character varying, 'SERVICE_BOOK_SCAN'::character varying, 'APAR'::character varying, 'DISCIPLINARY'::character varying, 'OTHER'::character varying])::text[])))
);

--
-- Name: employee_documents_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_documents_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_documents_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_documents_id_seq OWNED BY public.employee_documents.id;

--
-- Name: employee_employment_categories; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_employment_categories (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    employment_category character varying(30) NOT NULL,
    regular_basic_pay numeric(12,2),
    regular_grade_pay numeric(10,2) DEFAULT 0.00,
    daily_wage_rate numeric(10,2),
    wage_revision_order_no character varying(100),
    fixed_lump_sum_monthly numeric(12,2),
    contract_start_date date,
    contract_end_date date,
    contract_ref_order character varying(100),
    vendor_id bigint,
    monthly_ctc numeric(12,2),
    billing_rate_monthly numeric(12,2),
    agency_employee_id character varying(50),
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    scale_code character varying(10),
    CONSTRAINT chk_casual_data CHECK ((((employment_category)::text <> 'CASUAL'::text) OR (daily_wage_rate IS NOT NULL))),
    CONSTRAINT chk_contractual_data CHECK ((((employment_category)::text <> 'CONTRACTUAL'::text) OR ((fixed_lump_sum_monthly IS NOT NULL) AND (contract_start_date IS NOT NULL)))),
    CONSTRAINT chk_outsourced_data CHECK ((((employment_category)::text <> 'OUTSOURCED'::text) OR ((vendor_id IS NOT NULL) AND (monthly_ctc IS NOT NULL)))),
    CONSTRAINT employee_employment_categories_daily_wage_rate_check CHECK (((daily_wage_rate IS NULL) OR (daily_wage_rate >= (0)::numeric))),
    CONSTRAINT employee_employment_categories_employment_category_check CHECK (((employment_category)::text = ANY ((ARRAY['REGULAR'::character varying, 'CASUAL'::character varying, 'CONTRACTUAL'::character varying, 'OUTSOURCED'::character varying])::text[]))),
    CONSTRAINT employee_employment_categories_fixed_lump_sum_monthly_check CHECK (((fixed_lump_sum_monthly IS NULL) OR (fixed_lump_sum_monthly >= (0)::numeric))),
    CONSTRAINT employee_employment_categories_monthly_ctc_check CHECK (((monthly_ctc IS NULL) OR (monthly_ctc >= (0)::numeric)))
);

--
-- Name: employee_employment_categories_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_employment_categories_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_employment_categories_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_employment_categories_id_seq OWNED BY public.employee_employment_categories.id;

--
-- Name: employee_family_details; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_family_details (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    father_name character varying(150) NOT NULL,
    mother_name character varying(150),
    spouse_name character varying(150),
    spouse_dob date,
    dependent_count integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: employee_family_details_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_family_details_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_family_details_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_family_details_id_seq OWNED BY public.employee_family_details.id;

--
-- Name: employee_functional_role_assignment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_functional_role_assignment (
    assignment_id uuid DEFAULT gen_random_uuid() NOT NULL,
    role_id uuid NOT NULL,
    employee_id bigint NOT NULL,
    department_id bigint,
    office_id bigint,
    zone_code character varying(50),
    office_order_ref character varying(100) NOT NULL,
    order_date date NOT NULL,
    valid_from date NOT NULL,
    valid_to date,
    is_primary_role boolean DEFAULT false NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_assignment_dates CHECK (((valid_to IS NULL) OR (valid_to >= valid_from)))
);

--
-- Name: employee_ida_arrear_breakups; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_ida_arrear_breakups (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    da_rate_history_id bigint NOT NULL,
    payroll_run_id bigint NOT NULL,
    retro_month integer NOT NULL,
    retro_year integer NOT NULL,
    historical_basic numeric(12,2) NOT NULL,
    total_calendar_days integer NOT NULL,
    paid_days numeric(4,1) NOT NULL,
    old_ida_rate numeric(6,3) NOT NULL,
    new_ida_rate numeric(6,3) NOT NULL,
    delta_ida_rate numeric(6,3) NOT NULL,
    gross_ida_arrear numeric(12,2) NOT NULL,
    employee_cpf_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    employer_jcpf_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    employee_nps_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    employer_nps_arrear numeric(12,2) DEFAULT 0.00 NOT NULL,
    net_ida_arrear numeric(12,2) NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: employee_ida_arrear_breakups_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_ida_arrear_breakups_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_ida_arrear_breakups_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_ida_arrear_breakups_id_seq OWNED BY public.employee_ida_arrear_breakups.id;

--
-- Name: employee_incoming_fund_transfers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_incoming_fund_transfers (
    id bigint NOT NULL,
    transfer_reference_no character varying(50) NOT NULL,
    employee_id bigint NOT NULL,
    past_service_record_id bigint,
    source_organization_name character varying(200) NOT NULL,
    source_organization_type character varying(50) NOT NULL,
    transfer_type character varying(30) NOT NULL,
    relieving_date date NOT NULL,
    jci_joining_date date NOT NULL,
    payment_mode character varying(20) NOT NULL,
    instrument_or_utr_no character varying(100) NOT NULL,
    instrument_date date NOT NULL,
    bank_realization_date date NOT NULL,
    bank_account_code character varying(30) NOT NULL,
    ee_cpf_principal numeric(12,2) DEFAULT 0.00 NOT NULL,
    ee_cpf_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    er_jcpf_principal numeric(12,2) DEFAULT 0.00 NOT NULL,
    er_jcpf_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    vpf_principal numeric(12,2) DEFAULT 0.00 NOT NULL,
    vpf_interest numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_cpf_transferred numeric(14,2) NOT NULL,
    pension_scheme character varying(10) NOT NULL,
    pension_corpus_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    pran_or_ppo_no character varying(50),
    past_qualifying_service_years integer DEFAULT 0 NOT NULL,
    past_qualifying_service_days integer DEFAULT 0 NOT NULL,
    gratuity_transferred_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    is_gratuity_service_counted boolean DEFAULT true NOT NULL,
    annexure_k_doc_ref character varying(100),
    sanction_order_no character varying(100),
    sanction_date date,
    status character varying(30) DEFAULT 'SUBMITTED'::character varying NOT NULL,
    credited_at timestamp with time zone,
    credited_by bigint,
    created_by bigint,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    rejection_remarks text,
    CONSTRAINT ck_incoming_transfer_payment_mode CHECK (((payment_mode)::text = ANY ((ARRAY['CHEQUE'::character varying, 'DEMAND_DRAFT'::character varying, 'NEFT'::character varying, 'RTGS'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT ck_incoming_transfer_source_org_type CHECK (((source_organization_type)::text = ANY ((ARRAY['CENTRAL_GOVT'::character varying, 'STATE_GOVT'::character varying, 'CENTRAL_PSU'::character varying, 'STATE_PSU'::character varying, 'AUTONOMOUS_BODY'::character varying, 'DEFENCE_ARMY_NAVY_AIRFORCE'::character varying, 'PRIVATE_SECTOR'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT ck_incoming_transfer_status CHECK (((status)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'VERIFIED_BY_TRUST'::character varying, 'CREDITED_TO_LEDGER'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_incoming_transfer_type CHECK (((transfer_type)::text = ANY ((ARRAY['PF_ONLY'::character varying, 'PENSION_ONLY'::character varying, 'PF_AND_PENSION'::character varying])::text[])))
);

--
-- Name: employee_incoming_fund_transfers_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_incoming_fund_transfers_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_incoming_fund_transfers_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_incoming_fund_transfers_id_seq OWNED BY public.employee_incoming_fund_transfers.id;

--
-- Name: employee_loans; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_loans (
    id bigint NOT NULL,
    loan_type_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    loan_account_number character varying(50) NOT NULL,
    principal_amount numeric(12,2) NOT NULL,
    interest_rate numeric(5,2) NOT NULL,
    total_installments integer NOT NULL,
    remaining_installments integer NOT NULL,
    outstanding_principal numeric(12,2) NOT NULL,
    status character varying(20) DEFAULT 'SANCTIONED'::character varying NOT NULL,
    sanction_date date NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_employee_loans_status CHECK (((status)::text = ANY ((ARRAY['SANCTIONED'::character varying, 'DISBURSED'::character varying, 'ACTIVE'::character varying, 'CLOSED'::character varying, 'FORECLOSED'::character varying, 'WRITTEN_OFF'::character varying])::text[])))
);

--
-- Name: employee_loans_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_loans_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_loans_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_loans_id_seq OWNED BY public.employee_loans.id;

--
-- Name: employee_movement_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_movement_records (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    transfer_nature character varying(30) DEFAULT 'ADMINISTRATIVE'::character varying NOT NULL,
    is_transfer_benefit_admissible boolean DEFAULT true NOT NULL,
    request_application_ref character varying(100),
    request_reason character varying(255),
    from_office_id bigint NOT NULL,
    from_department_id bigint,
    from_designation_id bigint NOT NULL,
    from_pay_scale character varying(50),
    to_office_id bigint NOT NULL,
    to_department_id bigint,
    to_designation_id bigint NOT NULL,
    to_pay_scale character varying(50),
    station_distance_km integer DEFAULT 0 NOT NULL,
    promotional_basic_pay numeric(12,2),
    release_order_ref character varying(100),
    release_date date,
    release_session character varying(10),
    released_at_dbtimestamp timestamp with time zone,
    joining_report_no character varying(100),
    joining_date date,
    joining_db_timestamp timestamp with time zone,
    joining_session character varying(10),
    joining_latitude numeric(9,6),
    joining_longitude numeric(9,6),
    joining_gps_accuracy numeric(8,2),
    joining_distance_meters double precision,
    is_geo_verified boolean DEFAULT false NOT NULL,
    submission_ip character varying(45),
    joining_remarks text,
    admissible_jt_days integer DEFAULT 0 NOT NULL,
    joining_time_availed_days integer DEFAULT 0 NOT NULL,
    unavailed_jt_days integer DEFAULT 0 NOT NULL,
    el_credited_days integer DEFAULT 0 NOT NULL,
    is_el_credited boolean DEFAULT false NOT NULL,
    leave_ledger_txn_id bigint,
    probation_period_months integer DEFAULT 0 NOT NULL,
    probation_end_date date,
    payroll_sync_status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    lpc_number character varying(100),
    effective_pay_fixation_date date,
    excess_transit_lwp_days integer DEFAULT 0 NOT NULL,
    movement_status character varying(30) DEFAULT 'ORDERED'::character varying NOT NULL,
    joining_status character varying(30) DEFAULT 'NOT_SUBMITTED'::character varying NOT NULL,
    approved_by_officer_id bigint,
    approved_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    clarification_remarks text,
    clarification_requested_by bigint,
    clarification_requested_at timestamp with time zone,
    resubmission_count integer DEFAULT 0 NOT NULL,
    resubmitted_at timestamp with time zone,
    lpc_issue_date date,
    lpc_signatory_name character varying(100),
    lpc_signatory_designation character varying(100),
    from_dpc_id bigint,
    to_dpc_id bigint,
    CONSTRAINT ck_employee_movement_records_joining_session CHECK (((joining_session IS NULL) OR ((joining_session)::text = ANY ((ARRAY['FORENOON'::character varying, 'AFTERNOON'::character varying])::text[])))),
    CONSTRAINT ck_employee_movement_records_joining_status CHECK (((joining_status)::text = ANY ((ARRAY['NOT_SUBMITTED'::character varying, 'PENDING_VERIFICATION'::character varying, 'CLARIFICATION_REQUESTED'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_employee_movement_records_movement_status CHECK (((movement_status)::text = ANY ((ARRAY['ORDERED'::character varying, 'RELIEVED'::character varying, 'JOINED'::character varying])::text[]))),
    CONSTRAINT ck_employee_movement_records_payroll_sync_status CHECK (((payroll_sync_status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROCESSED'::character varying, 'LPC_ISSUED'::character varying, 'LPC_ACCEPTED'::character varying])::text[]))),
    CONSTRAINT ck_employee_movement_records_release_session CHECK (((release_session IS NULL) OR ((release_session)::text = ANY ((ARRAY['FORENOON'::character varying, 'AFTERNOON'::character varying])::text[])))),
    CONSTRAINT ck_employee_movement_records_transfer_nature CHECK (((transfer_nature)::text = ANY ((ARRAY['ADMINISTRATIVE'::character varying, 'OWN_REQUEST'::character varying, 'MUTUAL'::character varying])::text[])))
);

--
-- Name: employee_movement_records_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_movement_records_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_movement_records_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_movement_records_id_seq OWNED BY public.employee_movement_records.id;

--
-- Name: employee_nominees; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_nominees (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    name character varying(150) NOT NULL,
    relationship character varying(50) NOT NULL,
    share_percentage numeric(5,2) NOT NULL,
    nominee_for character varying(50) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    dependent_id bigint,
    CONSTRAINT ck_employee_nominees_nominee_for CHECK (((nominee_for)::text = ANY ((ARRAY['PF'::character varying, 'GRATUITY'::character varying])::text[]))),
    CONSTRAINT ck_employee_nominees_relationship CHECK (((relationship)::text = ANY ((ARRAY['FATHER'::character varying, 'MOTHER'::character varying, 'SPOUSE'::character varying, 'SON'::character varying, 'DAUGHTER'::character varying])::text[]))),
    CONSTRAINT ck_employee_nominees_share_percentage CHECK (((share_percentage >= (0)::numeric) AND (share_percentage <= (100)::numeric)))
);

--
-- Name: employee_nominees_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_nominees_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_nominees_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_nominees_id_seq OWNED BY public.employee_nominees.id;

--
-- Name: employee_nps_declarations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_nps_declarations (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    financial_year character varying(9) NOT NULL,
    nps_percentage numeric(5,2) NOT NULL,
    effective_from date NOT NULL,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    declared_by bigint,
    remarks character varying(255),
    created_at timestamp with time zone DEFAULT now(),
    CONSTRAINT employee_nps_declarations_financial_year_check CHECK (((financial_year)::text ~ '^[0-9]{4}-[0-9]{4}$'::text)),
    CONSTRAINT employee_nps_declarations_nps_percentage_check CHECK (((nps_percentage >= 3.00) AND (nps_percentage <= 10.00))),
    CONSTRAINT employee_nps_declarations_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SUPERSEDED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: employee_nps_declarations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_nps_declarations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_nps_declarations_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_nps_declarations_id_seq OWNED BY public.employee_nps_declarations.id;

--
-- Name: employee_onboarding_drafts; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_onboarding_drafts (
    id bigint NOT NULL,
    draft_code character varying(30) NOT NULL,
    employee_code character varying(50) NOT NULL,
    current_step integer DEFAULT 1 NOT NULL,
    max_step_completed integer DEFAULT 0 NOT NULL,
    status character varying(20) DEFAULT 'IN_PROGRESS'::character varying NOT NULL,
    step_payloads jsonb DEFAULT '{}'::jsonb NOT NULL,
    initiated_by character varying(150),
    submitted_employee_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    submitted_at timestamp with time zone,
    CONSTRAINT ck_onboarding_draft_current_step CHECK (((current_step >= 1) AND (current_step <= 8))),
    CONSTRAINT ck_onboarding_draft_max_step CHECK (((max_step_completed >= 0) AND (max_step_completed <= 8))),
    CONSTRAINT ck_onboarding_draft_status CHECK (((status)::text = ANY ((ARRAY['IN_PROGRESS'::character varying, 'SUBMITTED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: employee_onboarding_drafts_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_onboarding_drafts_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_onboarding_drafts_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_onboarding_drafts_id_seq OWNED BY public.employee_onboarding_drafts.id;

--
-- Name: employee_past_service_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_past_service_records (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    organization_name character varying(200) NOT NULL,
    organization_type character varying(30) NOT NULL,
    designation_held character varying(150) NOT NULL,
    from_date date NOT NULL,
    to_date date NOT NULL,
    total_service_days integer GENERATED ALWAYS AS (((to_date - from_date) + 1)) STORED,
    last_pay_scale_pattern character varying(10),
    last_drawn_basic numeric(12,2),
    last_drawn_gross numeric(12,2),
    is_qualifying_for_pension_gratuity boolean DEFAULT false NOT NULL,
    qualifying_service_order_ref character varying(100),
    reason_for_leaving character varying(150),
    experience_certificate_s3_key character varying(500),
    relieving_noc_document_s3_key character varying(500),
    is_verified boolean DEFAULT false NOT NULL,
    verified_by character varying(150),
    verified_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT chk_past_service_dates CHECK ((to_date >= from_date)),
    CONSTRAINT employee_past_service_records_last_pay_scale_pattern_check CHECK (((last_pay_scale_pattern)::text = ANY ((ARRAY['IDA'::character varying, 'CDA'::character varying, 'CONSOLIDATED'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT employee_past_service_records_organization_type_check CHECK (((organization_type)::text = ANY ((ARRAY['CENTRAL_GOVT'::character varying, 'STATE_GOVT'::character varying, 'CENTRAL_PSU'::character varying, 'STATE_PSU'::character varying, 'AUTONOMOUS_BODY'::character varying, 'DEFENCE_ARMY_NAVY_AIRFORCE'::character varying, 'PRIVATE_SECTOR'::character varying, 'OTHER'::character varying])::text[])))
);

--
-- Name: employee_past_service_records_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_past_service_records_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_past_service_records_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_past_service_records_id_seq OWNED BY public.employee_past_service_records.id;

--
-- Name: employee_qualifications; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_qualifications (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    qualification_level character varying(30) NOT NULL,
    degree_title character varying(150) NOT NULL,
    specialization character varying(150),
    board_university character varying(200) NOT NULL,
    institution_name character varying(200),
    passing_year integer NOT NULL,
    percentage_cgpa numeric(5,2),
    division_class character varying(20),
    course_type character varying(20) DEFAULT 'FULL_TIME'::character varying NOT NULL,
    is_highest_qualification boolean DEFAULT false NOT NULL,
    certificate_document_s3_key character varying(500),
    is_verified boolean DEFAULT false NOT NULL,
    verified_by character varying(150),
    verified_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT employee_qualifications_course_type_check CHECK (((course_type)::text = ANY ((ARRAY['FULL_TIME'::character varying, 'PART_TIME'::character varying, 'DISTANCE_CORRESPONDENCE'::character varying, 'ONLINE'::character varying])::text[]))),
    CONSTRAINT employee_qualifications_division_class_check CHECK (((division_class)::text = ANY ((ARRAY['DISTINCTION'::character varying, 'FIRST_CLASS'::character varying, 'SECOND_CLASS'::character varying, 'PASS_CLASS'::character varying, 'GRADE_A'::character varying, 'GRADE_B'::character varying, 'GRADE_C'::character varying])::text[]))),
    CONSTRAINT employee_qualifications_passing_year_check CHECK (((passing_year >= 1950) AND (passing_year <= 2100))),
    CONSTRAINT employee_qualifications_percentage_cgpa_check CHECK (((percentage_cgpa >= (0)::numeric) AND (percentage_cgpa <= (100)::numeric))),
    CONSTRAINT employee_qualifications_qualification_level_check CHECK (((qualification_level)::text = ANY ((ARRAY['10TH_SECONDARY'::character varying, '12TH_HIGHER_SECONDARY'::character varying, 'DIPLOMA'::character varying, 'GRADUATION'::character varying, 'POST_GRADUATION'::character varying, 'DOCTORATE_PHD'::character varying, 'PROFESSIONAL_CERTIFICATION'::character varying, 'OTHER'::character varying])::text[])))
);

--
-- Name: employee_qualifications_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_qualifications_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_qualifications_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_qualifications_id_seq OWNED BY public.employee_qualifications.id;

--
-- Name: employee_quarter_allotments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_quarter_allotments (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    allotment_order_no character varying(100),
    license_fee numeric(10,2) DEFAULT 0.00 NOT NULL,
    water_charges numeric(10,2) DEFAULT 0.00 NOT NULL,
    electric_charges numeric(10,2) DEFAULT 0.00 NOT NULL,
    allotted_from date NOT NULL,
    vacated_on date,
    status character varying(20) DEFAULT 'OCCUPIED'::character varying NOT NULL,
    remarks character varying(255),
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    address_line1 character varying(255) DEFAULT ''::character varying NOT NULL,
    address_line2 character varying(255),
    city character varying(100),
    state_code character varying(20),
    pincode character varying(10),
    sync_current_address boolean DEFAULT true NOT NULL,
    CONSTRAINT chk_allotment_dates CHECK (((vacated_on IS NULL) OR (vacated_on >= allotted_from))),
    CONSTRAINT employee_quarter_allotments_electric_charges_check CHECK ((electric_charges >= 0.00)),
    CONSTRAINT employee_quarter_allotments_license_fee_check CHECK ((license_fee >= 0.00)),
    CONSTRAINT employee_quarter_allotments_status_check CHECK (((status)::text = ANY ((ARRAY['OCCUPIED'::character varying, 'VACATED'::character varying, 'SURRENDERED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT employee_quarter_allotments_water_charges_check CHECK ((water_charges >= 0.00))
);

--
-- Name: COLUMN employee_quarter_allotments.sync_current_address; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.employee_quarter_allotments.sync_current_address IS 'When true, keeps the employee current residential address synchronized with this accommodation';

--
-- Name: employee_quarter_allotments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_quarter_allotments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_quarter_allotments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_quarter_allotments_id_seq OWNED BY public.employee_quarter_allotments.id;

--
-- Name: employee_recruitment_details; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_recruitment_details (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    recruitment_id character varying(50),
    advertisement_no character varying(100),
    recruitment_year integer NOT NULL,
    recruitment_mode character varying(50) NOT NULL,
    selection_method character varying(50) NOT NULL,
    recruitment_agency character varying(100),
    appointment_letter_no character varying(100) NOT NULL,
    appointment_letter_date date NOT NULL,
    offer_letter_date date,
    joining_letter_date date NOT NULL,
    date_of_joining_psu date NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT employee_recruitment_details_recruitment_mode_check CHECK (((recruitment_mode)::text = ANY ((ARRAY['DIRECT_RECRUITMENT'::character varying, 'PROMOTION'::character varying, 'DEPUTATION'::character varying, 'COMPASSIONATE'::character varying, 'ABSORPTION'::character varying])::text[]))),
    CONSTRAINT employee_recruitment_details_recruitment_year_check CHECK ((recruitment_year >= 1950))
);

--
-- Name: employee_recruitment_details_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_recruitment_details_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_recruitment_details_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_recruitment_details_id_seq OWNED BY public.employee_recruitment_details.id;

--
-- Name: employee_service_book; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_service_book (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    event_date date NOT NULL,
    event_type character varying(50) NOT NULL,
    order_number character varying(100),
    order_date date,
    department_id bigint,
    designation_id bigint,
    regional_office_id bigint,
    basic_pay numeric(12,2),
    event_description text,
    remarks text,
    is_migrated boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    grade_scale_id bigint,
    days_encashed numeric(5,2),
    da_rate numeric(6,2),
    gross_amount numeric(12,2),
    incoming_transfer_id bigint,
    leave_source_type character varying(40),
    leave_source_id bigint,
    leave_ledger_entry_id bigint,
    leave_financial_event_id bigint,
    leave_revision_id bigint
);

--
-- Name: employee_service_book_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_service_book_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_service_book_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_service_book_id_seq OWNED BY public.employee_service_book.id;

--
-- Name: employee_shift_schedule; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_shift_schedule (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    schedule_date date NOT NULL,
    shift_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: employee_shift_schedule_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_shift_schedule_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_shift_schedule_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_shift_schedule_id_seq OWNED BY public.employee_shift_schedule.id;

--
-- Name: employee_social_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_social_profiles (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    social_category character varying(20) DEFAULT 'GEN'::character varying NOT NULL,
    sub_caste_community character varying(100),
    is_pwbd boolean DEFAULT false NOT NULL,
    disability_type character varying(100),
    disability_percentage numeric(5,2),
    is_ex_serviceman boolean DEFAULT false NOT NULL,
    is_sports_quota boolean DEFAULT false NOT NULL,
    reservation_cert_no character varying(100),
    cert_issuing_authority character varying(150),
    cert_issue_date date,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT employee_social_profiles_disability_percentage_check CHECK (((disability_percentage IS NULL) OR ((disability_percentage >= (0)::numeric) AND (disability_percentage <= (100)::numeric)))),
    CONSTRAINT employee_social_profiles_social_category_check CHECK (((social_category)::text = ANY ((ARRAY['GEN'::character varying, 'SC'::character varying, 'ST'::character varying, 'OBC_NCL'::character varying, 'EWS'::character varying, 'OTHER'::character varying])::text[])))
);

--
-- Name: employee_social_profiles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_social_profiles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_social_profiles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_social_profiles_id_seq OWNED BY public.employee_social_profiles.id;

--
-- Name: employee_superannuation_details; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_superannuation_details (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    superannuation_date date NOT NULL,
    retirement_type character varying(50) DEFAULT 'SUPERANNUATION'::character varying NOT NULL,
    is_board_director boolean DEFAULT false NOT NULL,
    director_appointment_date date,
    initial_term_expiry_date date,
    is_ministry_extended boolean DEFAULT false NOT NULL,
    ministry_extension_order_no character varying(100),
    ministry_extension_order_date date,
    ministry_extended_upto date,
    calculation_basis character varying(100),
    retirement_order_no character varying(100),
    actual_retirement_date date,
    pension_settlement_status character varying(50) DEFAULT 'NOT_DUE'::character varying NOT NULL,
    gratuity_settlement_status character varying(50) DEFAULT 'NOT_DUE'::character varying NOT NULL,
    leave_encashment_days integer DEFAULT 0,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT employee_superannuation_detail_gratuity_settlement_status_check CHECK (((gratuity_settlement_status)::text = ANY ((ARRAY['NOT_DUE'::character varying, 'INITIATED'::character varying, 'SETTLED'::character varying, 'WITHHELD'::character varying])::text[]))),
    CONSTRAINT employee_superannuation_details_pension_settlement_status_check CHECK (((pension_settlement_status)::text = ANY ((ARRAY['NOT_DUE'::character varying, 'INITIATED'::character varying, 'IN_PROCESS'::character varying, 'SETTLED'::character varying, 'WITHHELD'::character varying])::text[]))),
    CONSTRAINT employee_superannuation_details_retirement_type_check CHECK (((retirement_type)::text = ANY ((ARRAY['SUPERANNUATION'::character varying, 'VOLUNTARY_VRS'::character varying, 'COMPULSORY'::character varying, 'MEDICAL_INVALIDATION'::character varying, 'RESIGNATION'::character varying, 'TERMINATION'::character varying, 'DEATH'::character varying])::text[])))
);

--
-- Name: employee_superannuation_details_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_superannuation_details_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_superannuation_details_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_superannuation_details_id_seq OWNED BY public.employee_superannuation_details.id;

--
-- Name: employee_suspension_nec; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_suspension_nec (
    id bigint NOT NULL,
    suspension_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    sal_month integer NOT NULL,
    sal_year integer NOT NULL,
    nec_submitted boolean DEFAULT false NOT NULL,
    submission_date date,
    doc_reference character varying(100),
    is_verified boolean DEFAULT false NOT NULL,
    verified_by bigint,
    verified_at timestamp with time zone,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: employee_suspension_nec_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_suspension_nec_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_suspension_nec_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_suspension_nec_id_seq OWNED BY public.employee_suspension_nec.id;

--
-- Name: employee_suspension_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_suspension_records (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    suspension_order_no character varying(100) NOT NULL,
    suspension_order_date date NOT NULL,
    effective_from date NOT NULL,
    hq_station character varying(100) NOT NULL,
    initial_subsistence_percentage numeric(5,2) DEFAULT 50.00 NOT NULL,
    current_subsistence_percentage numeric(5,2) DEFAULT 50.00 NOT NULL,
    review_date date,
    review_order_no character varying(100),
    review_remarks text,
    status character varying(30) DEFAULT 'UNDER_SUSPENSION'::character varying NOT NULL,
    revocation_order_no character varying(100),
    revocation_order_date date,
    revocation_effective_date date,
    regularization_type character varying(30),
    regularization_remarks text,
    is_arrears_settled boolean DEFAULT false NOT NULL,
    arrears_payroll_run_id bigint,
    created_by bigint,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

--
-- Name: employee_suspension_records_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_suspension_records_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_suspension_records_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_suspension_records_id_seq OWNED BY public.employee_suspension_records.id;

--
-- Name: employee_tax_declarations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_tax_declarations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_tax_opening_balances_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_tax_opening_balances_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_tax_regimes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_tax_regimes (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    financial_year character varying(10) NOT NULL,
    selected_regime character varying(10) DEFAULT 'NEW'::character varying NOT NULL,
    is_locked boolean DEFAULT false NOT NULL,
    opted_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    opted_by character varying(100),
    remarks character varying(255),
    CONSTRAINT employee_tax_regimes_selected_regime_check CHECK (((selected_regime)::text = ANY ((ARRAY['NEW'::character varying, 'OLD'::character varying])::text[])))
);

--
-- Name: employee_tax_regimes_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_tax_regimes_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_tax_regimes_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_tax_regimes_id_seq OWNED BY public.employee_tax_regimes.id;

--
-- Name: employee_vehicle_allotments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employee_vehicle_allotments (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    allotment_order_no character varying(100),
    vehicle_reg_no character varying(50) NOT NULL,
    vehicle_make_model character varying(100),
    driver_provided boolean DEFAULT true NOT NULL,
    personal_use_allowed boolean DEFAULT true NOT NULL,
    deduction_applicable boolean DEFAULT true NOT NULL,
    monthly_deduction_amount numeric(10,2) DEFAULT 2000.00 NOT NULL,
    allotted_from date NOT NULL,
    surrendered_on date,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    remarks character varying(255),
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    CONSTRAINT chk_vehicle_allotment_dates CHECK (((surrendered_on IS NULL) OR (surrendered_on >= allotted_from))),
    CONSTRAINT employee_vehicle_allotments_monthly_deduction_amount_check CHECK ((monthly_deduction_amount >= 0.00)),
    CONSTRAINT employee_vehicle_allotments_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SURRENDERED'::character varying, 'TRANSFERRED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: employee_vehicle_allotments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employee_vehicle_allotments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employee_vehicle_allotments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employee_vehicle_allotments_id_seq OWNED BY public.employee_vehicle_allotments.id;

--
-- Name: employees; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.employees (
    id bigint NOT NULL,
    employee_code character varying(50) NOT NULL,
    first_name character varying(100) NOT NULL,
    last_name character varying(100) NOT NULL,
    personal_email character varying(255) NOT NULL,
    phone character varying(20) NOT NULL,
    date_of_birth date NOT NULL,
    date_of_joining date NOT NULL,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    ro_id bigint,
    dpc_id bigint,
    department_id bigint NOT NULL,
    designation_id bigint NOT NULL,
    is_geofence_exempted boolean DEFAULT false NOT NULL,
    cpf_ac_no character varying(20) NOT NULL,
    hrms_user_id character varying(50),
    salutation character varying(10) NOT NULL,
    middle_name character varying(100),
    full_name character varying(255) GENERATED ALWAYS AS (((((first_name)::text || COALESCE((' '::text || NULLIF((middle_name)::text, ''::text)), ''::text)) || ' '::text) || (last_name)::text)) STORED,
    name_in_regional_lang character varying(255),
    previous_name character varying(255),
    photo_url character varying(500),
    gender character varying(20) NOT NULL,
    marital_status character varying(20) NOT NULL,
    blood_group character varying(10),
    nationality character varying(50) DEFAULT 'Indian'::character varying NOT NULL,
    mother_tongue character varying(50),
    pan_number character varying(10) NOT NULL,
    aadhaar_ref_number character varying(20),
    official_email character varying(255),
    official_mobile character varying(20),
    is_nps_eligible boolean DEFAULT true NOT NULL,
    is_eps_eligible boolean DEFAULT false NOT NULL,
    is_eps_higher_pension_eligible boolean DEFAULT false NOT NULL,
    pran_number character varying(12),
    has_office_car boolean DEFAULT false NOT NULL,
    uan_no character varying(20),
    prior_qualifying_service_days integer DEFAULT 0 NOT NULL,
    data_classification character varying(20) DEFAULT 'GENUINE'::character varying NOT NULL,
    CONSTRAINT ck_employees_blood_group CHECK (((blood_group IS NULL) OR ((blood_group)::text = ANY ((ARRAY['A+'::character varying, 'A-'::character varying, 'B+'::character varying, 'B-'::character varying, 'AB+'::character varying, 'AB-'::character varying, 'O+'::character varying, 'O-'::character varying])::text[])))),
    CONSTRAINT ck_employees_data_classification CHECK (((data_classification)::text = ANY ((ARRAY['GENUINE'::character varying, 'TEST_FIXTURE'::character varying])::text[]))),
    CONSTRAINT ck_employees_eps_higher_pension_requires_eps CHECK (((is_eps_higher_pension_eligible = false) OR (is_eps_eligible = true))),
    CONSTRAINT ck_employees_fixture_not_operational CHECK ((((data_classification)::text = 'GENUINE'::text) OR ((status)::text <> ALL ((ARRAY['ACTIVE'::character varying, 'ON_PROBATION'::character varying, 'ON_LEAVE'::character varying])::text[])))),
    CONSTRAINT ck_employees_gender CHECK (((gender)::text = ANY ((ARRAY['MALE'::character varying, 'FEMALE'::character varying, 'OTHER'::character varying, 'PREFER_NOT_TO_SAY'::character varying])::text[]))),
    CONSTRAINT ck_employees_marital_status CHECK (((marital_status)::text = ANY ((ARRAY['SINGLE'::character varying, 'MARRIED'::character varying, 'WIDOWED'::character varying, 'DIVORCED'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT ck_employees_pan_number CHECK (((pan_number)::text ~ '^[A-Z]{5}[0-9]{4}[A-Z]$'::text)),
    CONSTRAINT ck_employees_salutation CHECK (((salutation)::text = ANY ((ARRAY['Mr.'::character varying, 'Ms.'::character varying, 'Mrs.'::character varying, 'Dr.'::character varying])::text[]))),
    CONSTRAINT ck_employees_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'ON_PROBATION'::character varying, 'ON_LEAVE'::character varying, 'SUSPENDED'::character varying, 'RETIRED'::character varying, 'RESIGNED'::character varying, 'DECEASED'::character varying, 'INACTIVE'::character varying, 'TERMINATED'::character varying])::text[])))
);

--
-- Name: employees_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.employees_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: employees_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.employees_id_seq OWNED BY public.employees.id;

--
-- Name: exit_clearance_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.exit_clearance_items (
    id bigint NOT NULL,
    clearance_request_id bigint NOT NULL,
    department_code character varying(50) NOT NULL,
    status character varying(50) DEFAULT 'PENDING'::character varying NOT NULL,
    dues_recovery_amount numeric(12,2) DEFAULT 0.00,
    remarks text,
    cleared_by_user_id bigint,
    cleared_at timestamp with time zone,
    CONSTRAINT exit_clearance_items_department_code_check CHECK (((department_code)::text = ANY ((ARRAY['ESTABLISHMENT'::character varying, 'VIGILANCE'::character varying, 'ESTATE'::character varying, 'IT'::character varying, 'FINANCE'::character varying, 'STORES'::character varying, 'CPF_TRUST'::character varying, 'JCIECCS'::character varying])::text[]))),
    CONSTRAINT exit_clearance_items_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'CLEARED'::character varying, 'REJECTED_WITH_DUES'::character varying])::text[])))
);

--
-- Name: exit_clearance_items_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.exit_clearance_items_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: exit_clearance_items_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.exit_clearance_items_id_seq OWNED BY public.exit_clearance_items.id;

--
-- Name: exit_clearance_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.exit_clearance_requests (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    separation_type character varying(50) NOT NULL,
    initiated_date date DEFAULT CURRENT_DATE NOT NULL,
    target_release_date date NOT NULL,
    status character varying(50) DEFAULT 'INITIATED'::character varying NOT NULL,
    release_order_ref_no character varying(100),
    release_order_date date,
    remarks text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT exit_clearance_requests_separation_type_check CHECK (((separation_type)::text = ANY ((ARRAY['SUPERANNUATION'::character varying, 'RESIGNATION'::character varying, 'VRS'::character varying, 'DECEASED'::character varying, 'TERMINATED'::character varying])::text[]))),
    CONSTRAINT exit_clearance_requests_status_check CHECK (((status)::text = ANY ((ARRAY['INITIATED'::character varying, 'CLEARANCE_IN_PROGRESS'::character varying, 'CLEARANCES_COMPLETED'::character varying, 'RELEASE_ORDER_ISSUED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: exit_clearance_requests_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.exit_clearance_requests_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: exit_clearance_requests_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.exit_clearance_requests_id_seq OWNED BY public.exit_clearance_requests.id;

--
-- Name: functional_role_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.functional_role_master (
    role_id uuid DEFAULT gen_random_uuid() NOT NULL,
    role_code character varying(50) NOT NULL,
    role_name character varying(150) NOT NULL,
    role_category character varying(50) NOT NULL,
    has_financial_delegation boolean DEFAULT false NOT NULL,
    has_administrative_delegation boolean DEFAULT true NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT ck_functional_role_master_category CHECK (((role_category)::text = ANY ((ARRAY['FUNCTIONAL'::character varying, 'STATUTORY'::character varying, 'GOVERNANCE'::character varying, 'TRUST'::character varying])::text[])))
);

--
-- Name: grade_scale_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.grade_scale_master (
    id bigint NOT NULL,
    scale_code character varying(10) NOT NULL,
    cadre character varying(20) NOT NULL,
    hierarchy_level integer NOT NULL,
    is_board_level boolean DEFAULT false NOT NULL,
    minimum_basic numeric(12,2) NOT NULL,
    maximum_basic numeric(12,2) NOT NULL,
    increment_rate numeric(5,2) DEFAULT 3.00 NOT NULL,
    scale_type character varying(10) DEFAULT 'IDA'::character varying NOT NULL,
    effective_date date DEFAULT '2017-01-01'::date NOT NULL,
    contractual_lumpsum numeric(12,2),
    outsourced_ctc numeric(12,2),
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_grade_scale_master_basic_range CHECK ((maximum_basic >= minimum_basic)),
    CONSTRAINT ck_grade_scale_master_cadre CHECK (((cadre)::text = ANY ((ARRAY['BOARD'::character varying, 'EXECUTIVE'::character varying, 'STAFF'::character varying])::text[]))),
    CONSTRAINT ck_grade_scale_master_scale_type CHECK (((scale_type)::text = ANY ((ARRAY['IDA'::character varying, 'CDA'::character varying])::text[])))
);

--
-- Name: grade_scale_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.grade_scale_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: grade_scale_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.grade_scale_master_id_seq OWNED BY public.grade_scale_master.id;

--
-- Name: holidays; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.holidays (
    id bigint NOT NULL,
    holiday_date date NOT NULL,
    name character varying(150) NOT NULL,
    holiday_type character varying(20) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    state character varying(100),
    description text,
    CONSTRAINT ck_holidays_holiday_type CHECK (((holiday_type)::text = ANY ((ARRAY['GAZETTED'::character varying, 'RESTRICTED'::character varying])::text[])))
);

--
-- Name: holidays_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.holidays_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: holidays_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.holidays_id_seq OWNED BY public.holidays.id;

--
-- Name: hrms_payroll_cycle; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.hrms_payroll_cycle (
    id bigint NOT NULL,
    cycle_code character varying(7) NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    cycle_status character varying(20) DEFAULT 'OPEN'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_hrms_cycle_bounds CHECK ((period_start < period_end)),
    CONSTRAINT chk_hrms_cycle_status CHECK (((cycle_status)::text = ANY ((ARRAY['OPEN'::character varying, 'LOCKED'::character varying, 'CLOSED'::character varying])::text[])))
);

--
-- Name: hrms_payroll_cycle_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.hrms_payroll_cycle_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: hrms_payroll_cycle_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.hrms_payroll_cycle_id_seq OWNED BY public.hrms_payroll_cycle.id;

--
-- Name: jcieccs_collection_batch; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_collection_batch (
    id bigint NOT NULL,
    payroll_run_id character varying(50) NOT NULL,
    cycle_id bigint NOT NULL,
    calculated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    calculated_by bigint,
    batch_status character varying(30) DEFAULT 'LOCKED'::character varying NOT NULL,
    locked_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    debit_confirmed_at timestamp with time zone,
    total_expected_amount numeric(14,2) DEFAULT 0 NOT NULL,
    total_debited_amount numeric(14,2) DEFAULT 0 NOT NULL,
    CONSTRAINT chk_jcieccs_batch_status CHECK (((batch_status)::text = ANY ((ARRAY['LOCKED'::character varying, 'PROCESSED'::character varying, 'REOPENED'::character varying])::text[])))
);

--
-- Name: jcieccs_collection_batch_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_collection_batch_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_collection_batch_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_collection_batch_id_seq OWNED BY public.jcieccs_collection_batch.id;

--
-- Name: jcieccs_collection_detail; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_collection_detail (
    id bigint NOT NULL,
    batch_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    member_id bigint NOT NULL,
    thrift_amount numeric(12,2) DEFAULT 0 NOT NULL,
    term_loan_id bigint,
    term_principal integer DEFAULT 0 NOT NULL,
    term_interest numeric(14,2) DEFAULT 0 NOT NULL,
    emergency_loan_id bigint,
    emergency_principal integer DEFAULT 0 NOT NULL,
    emergency_interest numeric(14,2) DEFAULT 0 NOT NULL,
    total_snapshot_amount numeric(14,2) GENERATED ALWAYS AS (((((thrift_amount + (term_principal)::numeric) + term_interest) + (emergency_principal)::numeric) + emergency_interest)) STORED,
    debit_status character varying(30) DEFAULT 'PENDING_DEBIT'::character varying NOT NULL,
    actual_debited_amount numeric(14,2) DEFAULT 0 NOT NULL,
    payroll_transaction_id character varying(100),
    posted_at timestamp with time zone,
    reconciliation_reason character varying(60),
    CONSTRAINT chk_jcieccs_detail_status CHECK (((debit_status)::text = ANY ((ARRAY['PENDING_DEBIT'::character varying, 'DEBIT_SUCCESS'::character varying, 'DEBIT_PARTIAL'::character varying, 'DEBIT_FAILED'::character varying, 'REVERSED'::character varying, 'RECONCILIATION_REQUIRED'::character varying])::text[])))
);

--
-- Name: jcieccs_collection_detail_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_collection_detail_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_collection_detail_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_collection_detail_id_seq OWNED BY public.jcieccs_collection_detail.id;

--
-- Name: jcieccs_em_loan_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_em_loan_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_lifecycle_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_lifecycle_event (
    id bigint NOT NULL,
    entity_type character varying(40) NOT NULL,
    entity_id bigint NOT NULL,
    event_type character varying(60) NOT NULL,
    event_date timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    old_value jsonb,
    new_value jsonb,
    reference_id character varying(100),
    performed_by bigint,
    remarks character varying(1000)
);

--
-- Name: jcieccs_lifecycle_event_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_lifecycle_event_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_lifecycle_event_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_lifecycle_event_id_seq OWNED BY public.jcieccs_lifecycle_event.id;

--
-- Name: jcieccs_loan; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_loan (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    loan_product_id bigint NOT NULL,
    loan_issue_id character varying(30) NOT NULL,
    application_date date,
    sanction_date date NOT NULL,
    disbursement_date date NOT NULL,
    disbursement_cycle_id bigint NOT NULL,
    sanctioned_amount numeric(14,2) NOT NULL,
    disbursed_amount numeric(14,2) NOT NULL,
    tenure_months integer NOT NULL,
    annual_interest_rate numeric(8,4) NOT NULL,
    monthly_principal_inst integer NOT NULL,
    outstanding_principal numeric(14,2) NOT NULL,
    status character varying(30) DEFAULT 'ACTIVE'::character varying NOT NULL,
    parent_loan_id bigint,
    restructuring_count integer DEFAULT 0 NOT NULL,
    topup_count integer DEFAULT 0 NOT NULL,
    closed_date date,
    closure_reason character varying(100),
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    created_by bigint,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_by bigint,
    CONSTRAINT chk_jcieccs_loan_amt CHECK (((sanctioned_amount > (0)::numeric) AND (disbursed_amount > (0)::numeric))),
    CONSTRAINT chk_jcieccs_loan_inst CHECK (((monthly_principal_inst > 0) AND ((monthly_principal_inst % 10) = 0))),
    CONSTRAINT chk_jcieccs_loan_out CHECK ((outstanding_principal >= (0)::numeric)),
    CONSTRAINT chk_jcieccs_loan_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'ACTIVE'::character varying, 'RESTRUCTURED'::character varying, 'CLOSED'::character varying, 'DEFAULTED'::character varying, 'WRITTEN_OFF'::character varying])::text[]))),
    CONSTRAINT chk_jcieccs_loan_tenure CHECK ((tenure_months > 0))
);

--
-- Name: jcieccs_loan_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_loan_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_loan_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_loan_id_seq OWNED BY public.jcieccs_loan.id;

--
-- Name: jcieccs_loan_interest_rate; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_loan_interest_rate (
    id bigint NOT NULL,
    loan_product_id bigint NOT NULL,
    annual_interest_rate numeric(8,4) NOT NULL,
    effective_from date NOT NULL,
    effective_to date,
    approved_reference character varying(200),
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    created_by bigint,
    CONSTRAINT chk_jcieccs_int_rate CHECK ((annual_interest_rate >= (0)::numeric))
);

--
-- Name: jcieccs_loan_interest_rate_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_loan_interest_rate_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_loan_interest_rate_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_loan_interest_rate_id_seq OWNED BY public.jcieccs_loan_interest_rate.id;

--
-- Name: jcieccs_loan_product; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_loan_product (
    id bigint NOT NULL,
    product_code character varying(20) NOT NULL,
    product_name character varying(100) NOT NULL,
    loan_prefix character varying(5) NOT NULL,
    max_amount numeric(14,2) NOT NULL,
    max_tenure_months integer NOT NULL,
    repayment_start_rule character varying(40) NOT NULL,
    interest_method character varying(40) DEFAULT 'REDUCING_MONTHLY'::character varying NOT NULL,
    principal_multiple integer DEFAULT 10 NOT NULL,
    topup_allowed boolean DEFAULT false NOT NULL,
    topup_min_repaid_pct numeric(5,2) DEFAULT 0.00,
    active boolean DEFAULT true NOT NULL,
    effective_from date NOT NULL,
    effective_to date,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_jcieccs_prod_amount CHECK ((max_amount > (0)::numeric)),
    CONSTRAINT chk_jcieccs_prod_mult CHECK ((principal_multiple > 0)),
    CONSTRAINT chk_jcieccs_prod_tenure CHECK ((max_tenure_months > 0))
);

--
-- Name: jcieccs_loan_product_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_loan_product_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_loan_product_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_loan_product_id_seq OWNED BY public.jcieccs_loan_product.id;

--
-- Name: jcieccs_loan_repayment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_loan_repayment (
    id bigint NOT NULL,
    loan_id bigint NOT NULL,
    schedule_id bigint,
    collection_detail_id bigint,
    employee_id bigint NOT NULL,
    repayment_date date NOT NULL,
    cycle_id bigint NOT NULL,
    source character varying(30) NOT NULL,
    reference_id character varying(100),
    principal_amount numeric(14,2) DEFAULT 0 NOT NULL,
    interest_amount numeric(14,2) DEFAULT 0 NOT NULL,
    total_amount numeric(14,2) GENERATED ALWAYS AS ((principal_amount + interest_amount)) STORED,
    remarks character varying(500),
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    created_by bigint,
    recovery_id bigint,
    recovery_allocation_id bigint,
    reversal_of_id bigint,
    CONSTRAINT chk_jcieccs_rep_amounts CHECK (((principal_amount >= (0)::numeric) AND (interest_amount >= (0)::numeric) AND ((principal_amount + interest_amount) > (0)::numeric))),
    CONSTRAINT chk_jcieccs_rep_source CHECK (((source)::text = ANY ((ARRAY['PAYROLL'::character varying, 'CASH'::character varying, 'ADJUSTMENT'::character varying, 'REVERSAL'::character varying])::text[])))
);

--
-- Name: jcieccs_loan_repayment_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_loan_repayment_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_loan_repayment_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_loan_repayment_id_seq OWNED BY public.jcieccs_loan_repayment.id;

--
-- Name: jcieccs_loan_schedule; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_loan_schedule (
    id bigint NOT NULL,
    loan_id bigint NOT NULL,
    installment_no integer NOT NULL,
    cycle_id bigint NOT NULL,
    opening_principal numeric(14,2) NOT NULL,
    principal_due integer DEFAULT 0 NOT NULL,
    interest_due numeric(14,2) DEFAULT 0 NOT NULL,
    total_due numeric(14,2) GENERATED ALWAYS AS (((principal_due)::numeric + interest_due)) STORED,
    principal_paid numeric(14,2) DEFAULT 0 NOT NULL,
    interest_paid numeric(14,2) DEFAULT 0 NOT NULL,
    total_paid numeric(14,2) GENERATED ALWAYS AS ((principal_paid + interest_paid)) STORED,
    principal_outstanding numeric(14,2) NOT NULL,
    status character varying(30) DEFAULT 'DUE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_jcieccs_sched_status CHECK (((status)::text = ANY ((ARRAY['FUTURE'::character varying, 'DUE'::character varying, 'PARTIAL'::character varying, 'PAID'::character varying, 'OVERDUE'::character varying, 'RESTRUCTURED'::character varying, 'WAIVED'::character varying])::text[])))
);

--
-- Name: jcieccs_loan_schedule_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_loan_schedule_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_loan_schedule_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_loan_schedule_id_seq OWNED BY public.jcieccs_loan_schedule.id;

--
-- Name: jcieccs_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_member (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    membership_code character varying(50) NOT NULL,
    membership_date date NOT NULL,
    membership_status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    share_balance numeric(14,2) DEFAULT 0 NOT NULL,
    fund_balance numeric(14,2) DEFAULT 0 NOT NULL,
    security_balance numeric(14,2) DEFAULT 0 NOT NULL,
    thrift_monthly_amount numeric(12,2) DEFAULT 0 NOT NULL,
    effective_from date DEFAULT CURRENT_DATE NOT NULL,
    effective_to date,
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    created_by bigint,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_by bigint,
    CONSTRAINT chk_jcieccs_balances_nonneg CHECK (((share_balance >= (0)::numeric) AND (fund_balance >= (0)::numeric) AND (security_balance >= (0)::numeric))),
    CONSTRAINT chk_jcieccs_member_status CHECK (((membership_status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SUSPENDED'::character varying, 'CLOSED'::character varying])::text[]))),
    CONSTRAINT chk_jcieccs_thrift_nonneg CHECK ((thrift_monthly_amount >= (0)::numeric))
);

--
-- Name: jcieccs_member_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_member_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_member_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_member_id_seq OWNED BY public.jcieccs_member.id;

--
-- Name: jcieccs_reconciliation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_reconciliation (
    id bigint NOT NULL,
    payroll_run_id character varying(50),
    collection_batch_id bigint,
    collection_detail_id bigint,
    member_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    loan_id bigint,
    component character varying(30),
    expected_amount numeric(14,2) DEFAULT 0 NOT NULL,
    actual_amount numeric(14,2) DEFAULT 0 NOT NULL,
    posted_amount numeric(14,2) DEFAULT 0 NOT NULL,
    variance_amount numeric(14,2) DEFAULT 0 NOT NULL,
    status character varying(30) NOT NULL,
    reason_code character varying(40) NOT NULL,
    detected_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    resolved boolean DEFAULT false NOT NULL,
    resolved_at timestamp with time zone,
    resolved_by bigint,
    resolution_action character varying(40),
    resolution_remarks character varying(500),
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_jcieccs_recon_component CHECK (((component IS NULL) OR ((component)::text = ANY ((ARRAY['THRIFT'::character varying, 'TERM_INTEREST'::character varying, 'TERM_PRINCIPAL'::character varying, 'EMERGENCY_INTEREST'::character varying, 'EMERGENCY_PRINCIPAL'::character varying])::text[])))),
    CONSTRAINT chk_jcieccs_recon_reason CHECK (((reason_code)::text = ANY ((ARRAY['PARTIAL_PAYROLL_DEBIT'::character varying, 'FAILED_PAYROLL_DEBIT'::character varying, 'OVER_DEBIT'::character varying, 'POSTING_MISMATCH'::character varying, 'DUPLICATE_CONFIRMATION'::character varying, 'CASH_RECOVERY_AFTER_SNAPSHOT_LOCK'::character varying, 'REVERSAL_AFTER_PAYROLL_POSTING'::character varying, 'LOAN_BALANCE_MISMATCH'::character varying, 'SCHEDULE_RECOVERY_MISMATCH'::character varying, 'UNKNOWN'::character varying])::text[]))),
    CONSTRAINT chk_jcieccs_recon_resolution_action CHECK (((resolution_action IS NULL) OR ((resolution_action)::text = ANY ((ARRAY['ACKNOWLEDGE'::character varying, 'MARK_RESOLVED'::character varying, 'REQUEST_PAYROLL_CORRECTION'::character varying, 'REVERSE_RECOVERY'::character varying, 'NO_ACTION_REQUIRED'::character varying])::text[])))),
    CONSTRAINT chk_jcieccs_recon_resolution_consistency CHECK ((((resolved = false) AND (resolved_at IS NULL) AND (resolved_by IS NULL)) OR ((resolved = true) AND (resolved_at IS NOT NULL) AND (resolved_by IS NOT NULL) AND (resolution_action IS NOT NULL)))),
    CONSTRAINT chk_jcieccs_recon_status CHECK (((status)::text = ANY ((ARRAY['MATCHED'::character varying, 'PARTIAL'::character varying, 'NOT_RECOVERED'::character varying, 'OVER_RECOVERED'::character varying, 'POSTING_PENDING'::character varying, 'POSTING_MISMATCH'::character varying, 'REVERSED'::character varying, 'LOCKED_SNAPSHOT_CONFLICT'::character varying, 'ERROR'::character varying])::text[])))
);

--
-- Name: jcieccs_reconciliation_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_reconciliation_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_reconciliation_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_reconciliation_id_seq OWNED BY public.jcieccs_reconciliation.id;

--
-- Name: jcieccs_recovery; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_recovery (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    loan_id bigint,
    source character varying(20) NOT NULL,
    status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    gross_amount numeric(14,2) NOT NULL,
    payment_date date NOT NULL,
    posting_date date,
    cycle_id bigint,
    collection_detail_id bigint,
    payroll_transaction_reference character varying(100),
    receipt_number character varying(100),
    idempotency_key character varying(150) NOT NULL,
    reversal_of_recovery_id bigint,
    remarks character varying(500),
    created_by bigint,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    posted_at timestamp with time zone,
    reversed_at timestamp with time zone,
    CONSTRAINT chk_jcieccs_recovery_source CHECK (((source)::text = ANY ((ARRAY['PAYROLL'::character varying, 'CASH'::character varying, 'REVERSAL'::character varying])::text[]))),
    CONSTRAINT chk_jcieccs_recovery_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'CONFIRMED'::character varying, 'PARTIAL'::character varying, 'FAILED'::character varying, 'POSTED'::character varying, 'REVERSED'::character varying, 'RECONCILIATION_REQUIRED'::character varying])::text[])))
);

--
-- Name: jcieccs_recovery_allocation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_recovery_allocation (
    id bigint NOT NULL,
    recovery_id bigint NOT NULL,
    collection_detail_id bigint,
    loan_id bigint,
    loan_schedule_id bigint,
    component character varying(30) NOT NULL,
    expected_amount numeric(14,2) DEFAULT 0 NOT NULL,
    allocated_amount numeric(14,2) DEFAULT 0 NOT NULL,
    allocation_sequence integer NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_jcieccs_recovery_alloc_component CHECK (((component)::text = ANY ((ARRAY['THRIFT'::character varying, 'TERM_INTEREST'::character varying, 'TERM_PRINCIPAL'::character varying, 'EMERGENCY_INTEREST'::character varying, 'EMERGENCY_PRINCIPAL'::character varying])::text[])))
);

--
-- Name: jcieccs_recovery_allocation_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_recovery_allocation_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_recovery_allocation_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_recovery_allocation_id_seq OWNED BY public.jcieccs_recovery_allocation.id;

--
-- Name: jcieccs_recovery_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_recovery_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_recovery_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_recovery_id_seq OWNED BY public.jcieccs_recovery.id;

--
-- Name: jcieccs_settlement; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_settlement (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    exit_clearance_request_id bigint,
    exit_clearance_item_id bigint,
    separation_type character varying(50),
    separation_date date,
    share_balance numeric(14,2) DEFAULT 0 NOT NULL,
    fund_balance numeric(14,2) DEFAULT 0 NOT NULL,
    security_balance numeric(14,2) DEFAULT 0 NOT NULL,
    thrift_balance numeric(14,2) DEFAULT 0 NOT NULL,
    term_principal_outstanding numeric(14,2) DEFAULT 0 NOT NULL,
    term_interest_outstanding numeric(14,2) DEFAULT 0 NOT NULL,
    emergency_principal_outstanding numeric(14,2) DEFAULT 0 NOT NULL,
    emergency_interest_outstanding numeric(14,2) DEFAULT 0 NOT NULL,
    other_dues numeric(14,2) DEFAULT 0 NOT NULL,
    setoff_amount numeric(14,2) DEFAULT 0 NOT NULL,
    net_liability numeric(14,2) DEFAULT 0 NOT NULL,
    stale boolean DEFAULT false NOT NULL,
    calculated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    calculated_by bigint,
    remarks character varying(500),
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);

--
-- Name: jcieccs_settlement_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_settlement_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_settlement_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_settlement_id_seq OWNED BY public.jcieccs_settlement.id;

--
-- Name: jcieccs_staging_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_staging_member (
    id bigint NOT NULL,
    employee_code character varying(50) NOT NULL,
    membership_code character varying(50) NOT NULL,
    membership_date date NOT NULL,
    share_balance numeric(14,2) DEFAULT 0 NOT NULL,
    fund_balance numeric(14,2) DEFAULT 0 NOT NULL,
    security_balance numeric(14,2) DEFAULT 0 NOT NULL,
    thrift_monthly_amount numeric(12,2) DEFAULT 0 NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason character varying(500),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_jcieccs_staging_member_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: jcieccs_staging_member_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_staging_member_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_staging_member_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_staging_member_id_seq OWNED BY public.jcieccs_staging_member.id;

--
-- Name: jcieccs_te_loan_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_te_loan_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_thrift_transaction; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.jcieccs_thrift_transaction (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    collection_detail_id bigint,
    transaction_date date NOT NULL,
    cycle_id bigint NOT NULL,
    transaction_type character varying(30) NOT NULL,
    amount numeric(14,2) NOT NULL,
    source character varying(30) NOT NULL,
    balance_after numeric(14,2) NOT NULL,
    remarks character varying(500),
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    created_by bigint,
    CONSTRAINT chk_jcieccs_th_amt CHECK ((amount > (0)::numeric)),
    CONSTRAINT chk_jcieccs_th_source CHECK (((source)::text = ANY ((ARRAY['PAYROLL'::character varying, 'CASH'::character varying, 'MIGRATION'::character varying])::text[]))),
    CONSTRAINT chk_jcieccs_th_type CHECK (((transaction_type)::text = ANY ((ARRAY['CONTRIBUTION'::character varying, 'ADJUSTMENT'::character varying, 'REFUND'::character varying, 'OPENING_BALANCE'::character varying])::text[])))
);

--
-- Name: jcieccs_thrift_transaction_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.jcieccs_thrift_transaction_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: jcieccs_thrift_transaction_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.jcieccs_thrift_transaction_id_seq OWNED BY public.jcieccs_thrift_transaction.id;

--
-- Name: late_condonation_batches; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_condonation_batches (
    id bigint NOT NULL,
    cycle_id bigint NOT NULL,
    authority_type character varying(30) NOT NULL,
    authority_employee_id bigint NOT NULL,
    authority_employee_code character varying(50) NOT NULL,
    authority_name character varying(200) NOT NULL,
    authority_role_code character varying(60) NOT NULL,
    authority_designation character varying(200),
    routing_rule character varying(300) NOT NULL,
    scope_label character varying(300),
    forwarded_at timestamp with time zone DEFAULT now() NOT NULL,
    forwarded_by_employee_id bigint NOT NULL,
    status character varying(24) DEFAULT 'FORWARDED'::character varying NOT NULL,
    CONSTRAINT ck_lcb_status CHECK (((status)::text = ANY ((ARRAY['FORWARDED'::character varying, 'PARTIALLY_DECIDED'::character varying, 'DECIDED'::character varying])::text[]))),
    CONSTRAINT ck_lcb_type CHECK (((authority_type)::text = ANY ((ARRAY['HOD'::character varying, 'CVO'::character varying, 'REGIONAL_MANAGER'::character varying, 'HOD_OPERATIONS_MARKETING'::character varying])::text[])))
);

--
-- Name: late_condonation_batches_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_condonation_batches_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_condonation_batches_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_condonation_batches_id_seq OWNED BY public.late_condonation_batches.id;

--
-- Name: late_condonation_cycles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_condonation_cycles (
    id bigint NOT NULL,
    payroll_year integer NOT NULL,
    payroll_month integer NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    status character varying(32) DEFAULT 'OPEN'::character varying NOT NULL,
    opened_by_employee_id bigint NOT NULL,
    submitted_by_employee_id bigint,
    submitted_at timestamp with time zone,
    reviewed_by_employee_id bigint,
    reviewed_at timestamp with time zone,
    return_reason character varying(500),
    forwarded_by_employee_id bigint,
    forwarded_at timestamp with time zone,
    decision_completed_at timestamp with time zone,
    compiled_by_employee_id bigint,
    compiled_at timestamp with time zone,
    posted_by_employee_id bigint,
    posted_at timestamp with time zone,
    closed_by_employee_id bigint,
    closed_at timestamp with time zone,
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_lcc_month CHECK (((payroll_month >= 1) AND (payroll_month <= 12))),
    CONSTRAINT ck_lcc_payroll_window CHECK (((EXTRACT(day FROM period_start) = (26)::numeric) AND (EXTRACT(day FROM period_end) = (25)::numeric) AND (period_end > period_start) AND (((period_end - period_start) >= 27) AND ((period_end - period_start) <= 30)))),
    CONSTRAINT ck_lcc_status CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'SUBMITTED_TO_HR_ADMIN'::character varying, 'RETURNED_TO_MAKER'::character varying, 'READY_FOR_AUTHORITY'::character varying, 'FORWARDED_TO_AUTHORITIES'::character varying, 'PARTIALLY_DECIDED'::character varying, 'DECISION_COMPLETE'::character varying, 'CONDONATION_POSTED'::character varying, 'CLOSED'::character varying])::text[])))
);

--
-- Name: late_condonation_cycles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_condonation_cycles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_condonation_cycles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_condonation_cycles_id_seq OWNED BY public.late_condonation_cycles.id;

--
-- Name: late_condonation_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_condonation_events (
    id bigint NOT NULL,
    cycle_id bigint NOT NULL,
    batch_id bigint,
    record_id bigint,
    event_type character varying(40) NOT NULL,
    actor_employee_id bigint,
    old_state character varying(40),
    new_state character varying(40),
    detail character varying(1000),
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: late_condonation_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_condonation_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_condonation_events_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_condonation_events_id_seq OWNED BY public.late_condonation_events.id;

--
-- Name: late_condonation_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_condonation_records (
    id bigint NOT NULL,
    cycle_id bigint NOT NULL,
    penalty_ledger_entry_id bigint NOT NULL,
    daily_attendance_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    attendance_date date NOT NULL,
    leave_type_code character varying(20) NOT NULL,
    penalty_days numeric(8,4) NOT NULL,
    late_instance integer NOT NULL,
    snap_designation character varying(200),
    snap_department character varying(200),
    snap_posting character varying(200),
    snap_region character varying(200),
    requires_payroll_correction boolean DEFAULT false NOT NULL,
    prep_remarks character varying(500),
    prep_flagged boolean DEFAULT false NOT NULL,
    prepared_by_employee_id bigint,
    prepared_at timestamp with time zone,
    status character varying(40) DEFAULT 'PREPARED'::character varying NOT NULL,
    batch_id bigint,
    decided_by_employee_id bigint,
    decided_at timestamp with time zone,
    decision_remark character varying(500),
    clarification_response character varying(500),
    clarified_by_employee_id bigint,
    clarified_at timestamp with time zone,
    posted_by_employee_id bigint,
    posted_at timestamp with time zone,
    reversal_ledger_entry_id bigint,
    version bigint DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_lcr_posted CHECK ((((status)::text = 'POSTED'::text) = (reversal_ledger_entry_id IS NOT NULL))),
    CONSTRAINT ck_lcr_routed CHECK ((((status)::text = 'PREPARED'::text) OR (batch_id IS NOT NULL))),
    CONSTRAINT ck_lcr_status CHECK (((status)::text = ANY ((ARRAY['PREPARED'::character varying, 'PENDING_DECISION'::character varying, 'APPROVED_FOR_CONDONATION'::character varying, 'PENALTY_RETAINED'::character varying, 'RETURNED_FOR_CLARIFICATION'::character varying, 'CLARIFICATION_PROVIDED'::character varying, 'POSTED'::character varying, 'NOT_POSTED_ALREADY_REVERSED'::character varying])::text[])))
);

--
-- Name: late_condonation_records_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_condonation_records_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_condonation_records_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_condonation_records_id_seq OWNED BY public.late_condonation_records.id;

--
-- Name: late_penalty_condonation_policy; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_penalty_condonation_policy (
    id bigint NOT NULL,
    condonation_window_working_days integer NOT NULL,
    effective_from date NOT NULL,
    source_reference character varying(200),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_condonation_window_positive CHECK (((condonation_window_working_days >= 1) AND (condonation_window_working_days <= 60)))
);

--
-- Name: late_penalty_condonation_policy_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_penalty_condonation_policy_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_penalty_condonation_policy_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_penalty_condonation_policy_id_seq OWNED BY public.late_penalty_condonation_policy.id;

--
-- Name: late_penalty_reversal_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_penalty_reversal_events (
    id bigint NOT NULL,
    request_id bigint NOT NULL,
    event_type character varying(30) NOT NULL,
    actor_employee_id bigint,
    detail character varying(1000),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_lpr_event_type CHECK (((event_type)::text = ANY ((ARRAY['CONDONATION_REQUESTED'::character varying, 'CONDONATION_APPROVED'::character varying, 'CONDONATION_REJECTED'::character varying, 'ADMIN_CORRECTION_POSTED'::character varying])::text[])))
);

--
-- Name: late_penalty_reversal_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_penalty_reversal_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_penalty_reversal_events_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_penalty_reversal_events_id_seq OWNED BY public.late_penalty_reversal_events.id;

--
-- Name: late_penalty_reversal_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.late_penalty_reversal_requests (
    id bigint NOT NULL,
    request_type character varying(20) NOT NULL,
    employee_id bigint NOT NULL,
    daily_attendance_id bigint NOT NULL,
    attendance_date date NOT NULL,
    original_ledger_entry_id bigint NOT NULL,
    status character varying(12) DEFAULT 'PENDING'::character varying NOT NULL,
    reason character varying(500) NOT NULL,
    requested_by_employee_id bigint NOT NULL,
    requested_at timestamp with time zone DEFAULT now() NOT NULL,
    window_days_applied integer,
    window_deadline date,
    designated_approver_id bigint,
    decided_by_employee_id bigint,
    decided_at timestamp with time zone,
    decision_remarks character varying(500),
    reversal_ledger_entry_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_lpr_admin_immediate CHECK ((((request_type)::text <> 'ADMIN_CORRECTION'::text) OR ((status)::text = 'APPROVED'::text))),
    CONSTRAINT ck_lpr_decided_shape CHECK (((((status)::text = 'PENDING'::text) AND (decided_at IS NULL) AND (reversal_ledger_entry_id IS NULL)) OR (((status)::text = 'REJECTED'::text) AND (decided_at IS NOT NULL) AND (decided_by_employee_id IS NOT NULL) AND (reversal_ledger_entry_id IS NULL)) OR (((status)::text = 'APPROVED'::text) AND (decided_at IS NOT NULL) AND (decided_by_employee_id IS NOT NULL) AND (reversal_ledger_entry_id IS NOT NULL)))),
    CONSTRAINT ck_lpr_maker_checker CHECK ((((request_type)::text <> 'CONDONATION'::text) OR (decided_by_employee_id IS NULL) OR (decided_by_employee_id <> requested_by_employee_id))),
    CONSTRAINT ck_lpr_no_self_decision CHECK (((decided_by_employee_id IS NULL) OR (decided_by_employee_id <> employee_id))),
    CONSTRAINT ck_lpr_reason CHECK ((length(btrim((reason)::text)) >= 5)),
    CONSTRAINT ck_lpr_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_lpr_type CHECK (((request_type)::text = ANY ((ARRAY['CONDONATION'::character varying, 'ADMIN_CORRECTION'::character varying])::text[])))
);

--
-- Name: late_penalty_reversal_requests_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.late_penalty_reversal_requests_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: late_penalty_reversal_requests_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.late_penalty_reversal_requests_id_seq OWNED BY public.late_penalty_reversal_requests.id;

--
-- Name: leave_application_actions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_application_actions (
    id bigint NOT NULL,
    application_id bigint NOT NULL,
    action_by bigint NOT NULL,
    action_type character varying(30) NOT NULL,
    forwarded_to bigint,
    remarks text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_leave_application_actions_action_type CHECK (((action_type)::text = ANY ((ARRAY['SUBMIT'::character varying, 'RECOMMEND_FORWARD'::character varying, 'SANCTION'::character varying, 'REJECT'::character varying, 'CANCEL'::character varying])::text[])))
);

--
-- Name: leave_application_actions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_application_actions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_application_actions_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_application_actions_id_seq OWNED BY public.leave_application_actions.id;

--
-- Name: leave_application_route_steps; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_application_route_steps (
    id bigint NOT NULL,
    leave_application_id bigint,
    station_leave_request_id bigint,
    sequence_no integer NOT NULL,
    authority_employee_id bigint NOT NULL,
    authority_post_id bigint,
    authority_functional_role_id uuid,
    step_type character varying(30) NOT NULL,
    step_status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    action character varying(30),
    acted_at timestamp with time zone,
    remarks character varying(1000),
    rule_id bigint NOT NULL,
    rule_version integer NOT NULL,
    source_reference character varying(150) NOT NULL,
    snapshotted_at timestamp with time zone DEFAULT now() NOT NULL,
    applicant_employee_code character varying(50),
    applicant_post_code character varying(30),
    applicant_designation_title character varying(100),
    applicant_scale_code character varying(10),
    applicant_department_code character varying(30),
    posting_code character varying(30),
    authority_employee_code character varying(50),
    authority_post_code character varying(30),
    authority_designation_title character varying(100),
    authority_type character varying(50),
    functional_charge_code character varying(50),
    business_date date,
    CONSTRAINT ck_leave_route_one_parent CHECK ((((leave_application_id IS NOT NULL) AND (station_leave_request_id IS NULL)) OR ((leave_application_id IS NULL) AND (station_leave_request_id IS NOT NULL)))),
    CONSTRAINT ck_leave_route_step_type CHECK (((step_type)::text = ANY ((ARRAY['REPORTING_AUTHORITY'::character varying, 'SANCTIONING_AUTHORITY'::character varying])::text[])))
);

--
-- Name: leave_application_route_steps_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_application_route_steps_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_application_route_steps_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_application_route_steps_id_seq OWNED BY public.leave_application_route_steps.id;

--
-- Name: leave_applications; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_applications (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    total_days numeric(4,1) NOT NULL,
    reason text NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    approver_post_id bigint,
    approver_employee_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    leave_session character varying(12) DEFAULT 'FULL_DAY'::character varying NOT NULL,
    group_application_id uuid,
    rh_entry_id bigint,
    debited_enjoyable_days numeric(5,2),
    debited_encashable_days numeric(5,2),
    period_range daterange GENERATED ALWAYS AS (daterange(start_date, end_date, '[]'::text)) STORED,
    current_assigned_to bigint,
    workflow_stage character varying(20) DEFAULT 'SUBMITTED'::character varying NOT NULL,
    outstation_intent boolean DEFAULT false NOT NULL,
    outstation_departure_at timestamp with time zone,
    outstation_return_at timestamp with time zone,
    outstation_address character varying(500),
    outstation_contact character varying(100),
    debited_buffer_days numeric(8,4),
    debited_permanent_days numeric(8,4),
    statutory_debit_entry_id bigint,
    commuted_category character varying(40),
    medical_document_id bigint,
    medical_authority character varying(250),
    medical_document_date date,
    medical_submitted_at timestamp with time zone,
    medical_verification_status character varying(20),
    medical_verified_by bigint,
    medical_verified_at timestamp with time zone,
    medical_verification_remarks character varying(1000),
    fitness_document_id bigint,
    fitness_verification_status character varying(20),
    fitness_verified_by bigint,
    fitness_verified_at timestamp with time zone,
    actual_resumption_date date,
    qualifying_parent_leave_id bigint,
    CONSTRAINT ck_commuted_category CHECK (((commuted_category IS NULL) OR ((commuted_category)::text = ANY ((ARRAY['MEDICAL'::character varying, 'STUDY_PUBLIC_INTEREST'::character varying, 'MATERNITY_ADOPTION_CONTINUATION'::character varying])::text[])))),
    CONSTRAINT ck_commuted_verification_status CHECK ((((medical_verification_status IS NULL) OR ((medical_verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'VERIFIED'::character varying, 'REJECTED'::character varying])::text[]))) AND ((fitness_verification_status IS NULL) OR ((fitness_verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'VERIFIED'::character varying, 'REJECTED'::character varying])::text[]))))),
    CONSTRAINT ck_leave_applications_dates CHECK ((end_date >= start_date)),
    CONSTRAINT ck_leave_applications_leave_session CHECK (((leave_session)::text = ANY ((ARRAY['FULL_DAY'::character varying, 'FIRST_HALF'::character varying, 'SECOND_HALF'::character varying])::text[]))),
    CONSTRAINT ck_leave_applications_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PENDING_APPROVAL'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT ck_leave_applications_workflow_stage CHECK (((workflow_stage)::text = ANY ((ARRAY['DRAFT'::character varying, 'PENDING_VERIFICATION'::character varying, 'BALANCE_HELD'::character varying, 'SUBMITTED'::character varying, 'RECOMMENDED'::character varying, 'SANCTIONED'::character varying, 'REJECTED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: leave_applications_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_applications_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_applications_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_applications_id_seq OWNED BY public.leave_applications.id;

--
-- Name: leave_authority_post_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_authority_post_assignments (
    id bigint NOT NULL,
    authority_role_id uuid NOT NULL,
    post_id bigint NOT NULL,
    office_id bigint,
    effective_from date NOT NULL,
    effective_to date,
    is_active boolean DEFAULT true NOT NULL,
    source_reference character varying(150) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_leave_authority_post_dates CHECK (((effective_to IS NULL) OR (effective_to >= effective_from)))
);

--
-- Name: leave_authority_post_assignments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_authority_post_assignments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_authority_post_assignments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_authority_post_assignments_id_seq OWNED BY public.leave_authority_post_assignments.id;

--
-- Name: leave_balance_reconciliations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_balance_reconciliations (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    balance_year integer NOT NULL,
    legacy_ordinary_available numeric(8,4),
    legacy_overall_current numeric(8,4),
    legacy_encashable_current numeric(8,4),
    legacy_enjoyable_current numeric(8,4),
    ledger_derived_balance numeric(8,4),
    proposed_opening_balance numeric(8,4),
    status character varying(20) NOT NULL,
    reason_code character varying(64),
    evidence_reference character varying(500),
    prepared_at timestamp with time zone DEFAULT now() NOT NULL,
    prepared_by_employee_id bigint,
    verified_at timestamp with time zone,
    verified_by_employee_id bigint,
    opening_ledger_entry_id bigint,
    CONSTRAINT ck_leave_reconciliation_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'RECONCILED'::character varying, 'EXCEPTION'::character varying, 'VERIFIED'::character varying, 'MIGRATED'::character varying, 'OUT_OF_SCOPE'::character varying])::text[]))),
    CONSTRAINT ck_leave_reconciliation_verified CHECK ((((status)::text <> ALL ((ARRAY['VERIFIED'::character varying, 'MIGRATED'::character varying])::text[])) OR ((verified_at IS NOT NULL) AND (proposed_opening_balance IS NOT NULL))))
);

--
-- Name: leave_balance_reconciliations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_balance_reconciliations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_balance_reconciliations_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_balance_reconciliations_id_seq OWNED BY public.leave_balance_reconciliations.id;

--
-- Name: leave_balances; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_balances (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    year integer NOT NULL,
    credited_days numeric(12,8) DEFAULT 0 NOT NULL,
    used_days numeric(12,8) DEFAULT 0 NOT NULL,
    reserved_days numeric(12,8) DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    authority_state character varying(32) DEFAULT 'LEGACY'::character varying NOT NULL,
    buffer_days numeric(12,8) DEFAULT 0 NOT NULL,
    reserved_buffer_days numeric(12,8) DEFAULT 0 NOT NULL,
    projection_version bigint DEFAULT 0 NOT NULL,
    CONSTRAINT ck_leave_balance_authority_state CHECK (((authority_state)::text = ANY ((ARRAY['LEGACY'::character varying, 'RECONCILIATION_REQUIRED'::character varying, 'VERIFIED'::character varying, 'UNIFIED_ACTIVE'::character varying])::text[]))),
    CONSTRAINT ck_leave_balance_nonnegative_projection CHECK (((credited_days >= (0)::numeric) AND (used_days >= (0)::numeric) AND (reserved_days >= (0)::numeric) AND (buffer_days >= (0)::numeric) AND (reserved_buffer_days >= (0)::numeric) AND (reserved_buffer_days <= buffer_days) AND (((credited_days - used_days) - reserved_days) >= (0)::numeric))),
    CONSTRAINT ck_leave_balances_non_negative CHECK (((credited_days >= (0)::numeric) AND (used_days >= (0)::numeric) AND (reserved_days >= (0)::numeric)))
);

--
-- Name: leave_balances_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_balances_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_balances_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_balances_id_seq OWNED BY public.leave_balances.id;

--
-- Name: leave_baseline_initialization; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_baseline_initialization (
    baseline_id uuid DEFAULT gen_random_uuid() NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    as_on_date date NOT NULL,
    opening_balance numeric(5,2) DEFAULT 0 NOT NULL,
    opening_encashable_el numeric(5,2) DEFAULT 0 NOT NULL,
    opening_enjoyable_el numeric(5,2) DEFAULT 0 NOT NULL,
    physical_service_book_folio character varying(50),
    verification_order_ref character varying(100),
    verified_by bigint,
    is_locked boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_leave_baseline_el_split CHECK ((((opening_encashable_el + opening_enjoyable_el) = opening_balance) OR ((opening_encashable_el = (0)::numeric) AND (opening_enjoyable_el = (0)::numeric)))),
    CONSTRAINT ck_leave_baseline_non_negative CHECK (((opening_balance >= (0)::numeric) AND (opening_encashable_el >= (0)::numeric) AND (opening_enjoyable_el >= (0)::numeric)))
);

--
-- Name: leave_encashment_application; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_encashment_application (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    encashment_type character varying(20) NOT NULL,
    el_days_claimed numeric(5,2) DEFAULT 0 NOT NULL,
    hpl_days_claimed numeric(5,2) DEFAULT 0 NOT NULL,
    hr_approval_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    hr_approved_by bigint,
    hr_approved_at timestamp with time zone,
    hr_remarks text,
    finance_approval_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    finance_approved_by bigint,
    finance_approved_at timestamp with time zone,
    finance_remarks text,
    is_payroll_eligible boolean DEFAULT false NOT NULL,
    service_book_entry_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    da_rate_applied numeric(6,2),
    gross_amount numeric(12,2),
    da_effective_date date,
    is_arrear_settled boolean DEFAULT true NOT NULL,
    arrear_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    is_payroll_processed boolean DEFAULT false NOT NULL,
    payroll_run_id bigint,
    arrear_da_rate_diff numeric(6,2) DEFAULT 0.00 NOT NULL,
    arrear_payroll_run_id bigint,
    payroll_batch_id bigint,
    application_type character varying(20) DEFAULT 'REGULAR'::character varying NOT NULL,
    parent_application_id bigint,
    da_rate_history_id bigint,
    unified_reserved_buffer_days numeric(12,8),
    unified_reserved_permanent_days numeric(12,8),
    statutory_debit_entry_id bigint,
    basic_pay_applied numeric(14,2),
    da_amount_applied numeric(14,2),
    pay_divisor integer,
    calc_formula_version character varying(40),
    calc_effective_date date,
    reversal_ledger_entry_id bigint,
    reversed_at timestamp with time zone,
    reversal_reason character varying(500),
    CONSTRAINT ck_leave_encashment_dual_approval CHECK (((is_payroll_eligible = false) OR (((hr_approval_status)::text = 'APPROVED'::text) AND ((finance_approval_status)::text = 'APPROVED'::text)))),
    CONSTRAINT ck_leave_encashment_finance_status CHECK (((finance_approval_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_leave_encashment_hr_status CHECK (((hr_approval_status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[]))),
    CONSTRAINT ck_leave_encashment_in_service_el_rule CHECK ((((encashment_type)::text <> 'IN_SERVICE_EL'::text) OR ((el_days_claimed >= 15.00) AND (hpl_days_claimed = (0)::numeric)))),
    CONSTRAINT ck_leave_encashment_non_negative CHECK (((el_days_claimed >= (0)::numeric) AND (hpl_days_claimed >= (0)::numeric))),
    CONSTRAINT ck_leave_encashment_type CHECK (((encashment_type)::text = ANY ((ARRAY['IN_SERVICE_EL'::character varying, 'SUPERANNUATION'::character varying, 'SEPARATION'::character varying])::text[])))
);

--
-- Name: leave_encashment_application_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_encashment_application_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_encashment_application_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_encashment_application_id_seq OWNED BY public.leave_encashment_application.id;

--
-- Name: leave_entitlement_balance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_entitlement_balance (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    year integer NOT NULL,
    opening_balance numeric(5,2) DEFAULT 0 NOT NULL,
    credited_days numeric(5,2) DEFAULT 0 NOT NULL,
    availed_days numeric(5,2) DEFAULT 0 NOT NULL,
    reserved_days numeric(5,2) DEFAULT 0 NOT NULL,
    encashed_days numeric(5,2) DEFAULT 0 NOT NULL,
    lapsed_days numeric(5,2) DEFAULT 0 NOT NULL,
    current_balance numeric(5,2) DEFAULT 0 NOT NULL,
    available_balance numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_opening numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_credited numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_availed numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_reserved numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_encashed numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_current numeric(5,2) DEFAULT 0 NOT NULL,
    encashable_available numeric(5,2) DEFAULT 0 NOT NULL,
    enjoyable_opening numeric(5,2) DEFAULT 0 NOT NULL,
    enjoyable_credited numeric(5,2) DEFAULT 0 NOT NULL,
    enjoyable_availed numeric(5,2) DEFAULT 0 NOT NULL,
    enjoyable_reserved numeric(5,2) DEFAULT 0 NOT NULL,
    enjoyable_current numeric(5,2) DEFAULT 0 NOT NULL,
    enjoyable_available numeric(5,2) DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_leave_entitlement_balance_credited_split CHECK ((credited_days = (encashable_credited + enjoyable_credited))),
    CONSTRAINT ck_leave_entitlement_balance_non_negative CHECK (((opening_balance >= (0)::numeric) AND (credited_days >= (0)::numeric) AND (availed_days >= (0)::numeric) AND (reserved_days >= (0)::numeric) AND (encashed_days >= (0)::numeric) AND (lapsed_days >= (0)::numeric) AND (current_balance >= (0)::numeric) AND (available_balance >= (0)::numeric) AND (encashable_opening >= (0)::numeric) AND (encashable_credited >= (0)::numeric) AND (encashable_availed >= (0)::numeric) AND (encashable_reserved >= (0)::numeric) AND (encashable_encashed >= (0)::numeric) AND (encashable_current >= (0)::numeric) AND (encashable_available >= (0)::numeric) AND (enjoyable_opening >= (0)::numeric) AND (enjoyable_credited >= (0)::numeric) AND (enjoyable_availed >= (0)::numeric) AND (enjoyable_reserved >= (0)::numeric) AND (enjoyable_current >= (0)::numeric) AND (enjoyable_available >= (0)::numeric)))
);

--
-- Name: leave_entitlement_balance_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_entitlement_balance_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_entitlement_balance_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_entitlement_balance_id_seq OWNED BY public.leave_entitlement_balance.id;

--
-- Name: leave_financial_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_financial_events (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    source_type character varying(40) NOT NULL,
    source_id bigint NOT NULL,
    event_kind character varying(40) NOT NULL,
    amount numeric(14,2) NOT NULL,
    effective_date date NOT NULL,
    payroll_cycle_year integer NOT NULL,
    payroll_cycle_month integer NOT NULL,
    status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    payroll_run_id bigint,
    reversal_of_id bigint,
    reason character varying(1000) NOT NULL,
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    processed_at timestamp with time zone,
    CONSTRAINT ck_leave_financial_event_amount CHECK ((amount >= (0)::numeric)),
    CONSTRAINT ck_leave_financial_event_cycle CHECK (((payroll_cycle_month >= 1) AND (payroll_cycle_month <= 12))),
    CONSTRAINT ck_leave_financial_event_kind CHECK (((event_kind)::text = ANY ((ARRAY['COMMUTED_CLAWBACK_RECOVERY'::character varying, 'EL_ENCASHMENT_PAYABLE'::character varying, 'TERMINAL_SETTLEMENT_PAYABLE'::character varying, 'EL_ENCASHMENT_ARREAR_PAYABLE'::character varying, 'TERMINAL_SETTLEMENT_ARREAR_PAYABLE'::character varying])::text[]))),
    CONSTRAINT ck_leave_financial_event_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'INGESTED'::character varying, 'PROCESSED'::character varying, 'DISBURSED'::character varying, 'FAILED'::character varying, 'REVERSED'::character varying])::text[])))
);

--
-- Name: leave_financial_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_financial_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_financial_events_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_financial_events_id_seq OWNED BY public.leave_financial_events.id;

--
-- Name: leave_financial_revisions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_financial_revisions (
    id bigint NOT NULL,
    source_type character varying(40) NOT NULL,
    source_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    arrear_type character varying(30) NOT NULL,
    revision_ref character varying(120) NOT NULL,
    revision_effective_date date NOT NULL,
    original_effective_date date NOT NULL,
    frozen_el_days numeric(8,4) NOT NULL,
    frozen_hpl_days numeric(8,4) DEFAULT 0 NOT NULL,
    original_basic numeric(14,2) NOT NULL,
    original_da_rate numeric(8,4) NOT NULL,
    revised_basic numeric(14,2) NOT NULL,
    revised_da_rate numeric(8,4) NOT NULL,
    original_entitlement numeric(14,2) NOT NULL,
    prior_arrears numeric(14,2) NOT NULL,
    revised_cumulative_entitlement numeric(14,2) NOT NULL,
    arrear_amount numeric(14,2) NOT NULL,
    formula_version character varying(40) NOT NULL,
    status character varying(30) NOT NULL,
    calculated_by bigint NOT NULL,
    calculated_at timestamp with time zone DEFAULT now() NOT NULL,
    verified_by bigint,
    verified_at timestamp with time zone,
    payee_details_verified boolean DEFAULT false NOT NULL,
    approved_by bigint,
    approved_at timestamp with time zone,
    financial_event_id bigint,
    service_book_entry_id bigint,
    disbursed_at timestamp with time zone,
    remarks character varying(1000),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_leave_revision_amount CHECK ((arrear_amount > (0)::numeric)),
    CONSTRAINT ck_leave_revision_cumulative CHECK ((((revised_cumulative_entitlement - original_entitlement) - prior_arrears) = arrear_amount)),
    CONSTRAINT ck_leave_revision_maker_checker CHECK ((((verified_by IS NULL) OR (verified_by <> calculated_by)) AND ((approved_by IS NULL) OR ((approved_by <> calculated_by) AND (approved_by <> verified_by))))),
    CONSTRAINT ck_leave_revision_source CHECK (((source_type)::text = ANY ((ARRAY['IN_SERVICE_EL_ENCASHMENT'::character varying, 'TERMINAL_LEAVE_ENCASHMENT'::character varying])::text[]))),
    CONSTRAINT ck_leave_revision_status CHECK (((status)::text = ANY ((ARRAY['IDENTIFIED'::character varying, 'CALCULATED'::character varying, 'VERIFIED'::character varying, 'APPROVED'::character varying, 'DISBURSEMENT_PENDING'::character varying, 'DISBURSED'::character varying, 'REJECTED'::character varying, 'REVERSED'::character varying])::text[]))),
    CONSTRAINT ck_leave_revision_type CHECK (((arrear_type)::text = ANY ((ARRAY['DA_REVISION'::character varying, 'PAY_REVISION'::character varying, 'CORRECTION'::character varying])::text[])))
);

--
-- Name: leave_financial_revisions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_financial_revisions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_financial_revisions_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_financial_revisions_id_seq OWNED BY public.leave_financial_revisions.id;

--
-- Name: leave_ledger_entries; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_ledger_entries (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    entry_date date NOT NULL,
    delta_days numeric(8,4) NOT NULL,
    description character varying(255) NOT NULL,
    source character varying(30) NOT NULL,
    related_daily_attendance_id bigint,
    related_leave_application_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    transaction_category character varying(48),
    pre_balance numeric(8,4),
    post_balance numeric(8,4),
    pre_buffer numeric(8,4),
    post_buffer numeric(8,4),
    accrual_run_id bigint,
    encashment_application_id bigint,
    sanction_reference character varying(160),
    actor_kind character varying(16) DEFAULT 'SYSTEM'::character varying NOT NULL,
    actor_employee_id bigint,
    approver_employee_id bigint,
    reversal_of_entry_id bigint,
    attested_through_entry_id bigint,
    attested_balance numeric(8,4),
    attested_by_employee_id bigint,
    attested_at timestamp with time zone,
    correction_of_entry_id bigint,
    CONSTRAINT ck_leave_ledger_actor_kind CHECK (((actor_kind)::text = ANY ((ARRAY['SYSTEM'::character varying, 'EMPLOYEE'::character varying])::text[]))),
    CONSTRAINT ck_leave_ledger_entries_source CHECK (((source)::text = ANY ((ARRAY['AUTO_LATE_DEDUCTION'::character varying, 'COMMUTED_LEAVE_HPL_DEBIT'::character varying, 'BASELINE_TAKEON'::character varying, 'EL_SEMI_ANNUAL_ACCRUAL'::character varying, 'EL_EOL_LAPSE_DEDUCTION'::character varying, 'EL_ENCASHMENT_DEBIT'::character varying, 'ATTENDANCE_PENALTY_REFUND'::character varying, 'TRANSFER_JT_CONVERSION'::character varying, 'TERMINAL_ENCASHMENT'::character varying, 'MIGRATION_OPENING_BALANCE'::character varying, 'EL_AVAILMENT_DEBIT'::character varying, 'HPL_AVAILMENT_DEBIT'::character varying, 'EL_AVAILMENT_REVERSAL'::character varying, 'HPL_AVAILMENT_REVERSAL'::character varying, 'COMMUTED_LEAVE_HPL_REVERSAL'::character varying, 'HPL_SEMI_ANNUAL_ACCRUAL'::character varying, 'EL_BUFFER_RECONCILIATION'::character varying, 'EL_BUFFER_LAPSE'::character varying, 'COMMUTED_LEAVE_CLAWBACK_RECLASSIFICATION'::character varying, 'EL_ENCASHMENT_REVERSAL'::character varying, 'TERMINAL_EL_ENCASHMENT'::character varying, 'TERMINAL_HPL_ENCASHMENT'::character varying, 'TERMINAL_EL_ENCASH_REVERSAL'::character varying, 'TERMINAL_HPL_ENCASH_REVERSAL'::character varying])::text[])))
);

--
-- Name: leave_ledger_entries_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_ledger_entries_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_ledger_entries_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_ledger_entries_id_seq OWNED BY public.leave_ledger_entries.id;

--
-- Name: leave_link_officer_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_link_officer_assignments (
    id bigint NOT NULL,
    leave_application_id bigint NOT NULL,
    link_officer_employee_id bigint NOT NULL,
    selected_by_employee_id bigint NOT NULL,
    effective_from date NOT NULL,
    effective_to date NOT NULL,
    status character varying(30) DEFAULT 'ACTIVE'::character varying NOT NULL,
    selection_remarks character varying(500),
    warnings_accepted boolean DEFAULT false NOT NULL,
    conflict_summary character varying(1000),
    intimation_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    intimated_at timestamp with time zone,
    acknowledged_at timestamp with time zone,
    acknowledgement_remarks character varying(500),
    supersedes_id bigint,
    superseded_by_id bigint,
    ended_at timestamp with time zone,
    ended_by_employee_id bigint,
    end_reason character varying(500),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_link_officer_intimation CHECK (((intimation_status)::text = ANY ((ARRAY['PENDING'::character varying, 'SENT'::character varying, 'FAILED'::character varying, 'NO_ADDRESS'::character varying])::text[]))),
    CONSTRAINT ck_link_officer_period CHECK ((effective_from <= effective_to)),
    CONSTRAINT ck_link_officer_selector CHECK ((selected_by_employee_id <> link_officer_employee_id)),
    CONSTRAINT ck_link_officer_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'REVALIDATION_REQUIRED'::character varying, 'SUPERSEDED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: leave_link_officer_assignments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_link_officer_assignments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_link_officer_assignments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_link_officer_assignments_id_seq OWNED BY public.leave_link_officer_assignments.id;

--
-- Name: leave_link_officer_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_link_officer_events (
    id bigint NOT NULL,
    assignment_id bigint NOT NULL,
    event_type character varying(30) NOT NULL,
    actor_employee_id bigint,
    detail character varying(1000),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_link_officer_event_type CHECK (((event_type)::text = ANY ((ARRAY['ASSIGNED'::character varying, 'INTIMATED'::character varying, 'INTIMATION_FAILED'::character varying, 'ACKNOWLEDGED'::character varying, 'SUPERSEDED'::character varying, 'CANCELLED'::character varying, 'REVALIDATION_REQUIRED'::character varying])::text[])))
);

--
-- Name: leave_link_officer_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_link_officer_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_link_officer_events_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_link_officer_events_id_seq OWNED BY public.leave_link_officer_events.id;

--
-- Name: leave_sanction_rules; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_sanction_rules (
    id bigint NOT NULL,
    rule_code character varying(80) NOT NULL,
    description character varying(500) NOT NULL,
    office_category character varying(20) NOT NULL,
    applicant_functional_role_id uuid,
    department_id bigint,
    designation_level_from integer,
    designation_level_to integer,
    authority_resolver_type character varying(50) NOT NULL,
    sanction_functional_role_id uuid NOT NULL,
    authority_scope_mode character varying(30) NOT NULL,
    routing_mode character varying(30) DEFAULT 'PROPER_CHANNEL'::character varying NOT NULL,
    priority integer NOT NULL,
    effective_from date NOT NULL,
    effective_to date,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    source_type character varying(30) NOT NULL,
    source_reference character varying(150) NOT NULL,
    source_date date NOT NULL,
    version integer NOT NULL,
    created_by bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_by bigint,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    approved_by bigint,
    approved_at timestamp with time zone,
    CONSTRAINT ck_leave_sanction_levels CHECK (((designation_level_from IS NULL) OR (designation_level_to IS NULL) OR (designation_level_to >= designation_level_from))),
    CONSTRAINT ck_leave_sanction_office_category CHECK (((office_category)::text = ANY ((ARRAY['HEAD_OFFICE'::character varying, 'FIELD'::character varying])::text[]))),
    CONSTRAINT ck_leave_sanction_resolver CHECK (((authority_resolver_type)::text = ANY ((ARRAY['FIXED_FUNCTIONAL_ROLE'::character varying, 'APPLICANT_OFFICE_FUNCTIONAL_ROLE'::character varying])::text[]))),
    CONSTRAINT ck_leave_sanction_rule_dates CHECK (((effective_to IS NULL) OR (effective_to >= effective_from))),
    CONSTRAINT ck_leave_sanction_rule_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'ACTIVE'::character varying, 'SUPERSEDED'::character varying, 'INACTIVE'::character varying])::text[]))),
    CONSTRAINT ck_leave_sanction_scope CHECK (((authority_scope_mode)::text = ANY ((ARRAY['GLOBAL'::character varying, 'APPLICANT_OFFICE'::character varying])::text[])))
);

--
-- Name: leave_sanction_rules_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_sanction_rules_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_sanction_rules_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_sanction_rules_id_seq OWNED BY public.leave_sanction_rules.id;

--
-- Name: leave_type_cadre_eligibility; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_type_cadre_eligibility (
    leave_type_id bigint NOT NULL,
    employment_category character varying(20) NOT NULL
);

--
-- Name: leave_types; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.leave_types (
    id bigint NOT NULL,
    code character varying(20) NOT NULL,
    name character varying(100) NOT NULL,
    annual_quota numeric(4,1) NOT NULL,
    max_accumulation_days integer,
    is_encashable boolean DEFAULT false NOT NULL,
    career_limit_days integer,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone
);

--
-- Name: leave_types_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.leave_types_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: leave_types_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.leave_types_id_seq OWNED BY public.leave_types.id;

--
-- Name: loan_repayments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.loan_repayments (
    id bigint NOT NULL,
    loan_id bigint NOT NULL,
    repayment_source character varying(20) NOT NULL,
    amount numeric(12,2) NOT NULL,
    principal_component numeric(12,2) NOT NULL,
    interest_component numeric(12,2) NOT NULL,
    payment_date date NOT NULL,
    payroll_run_id bigint,
    transaction_reference character varying(100),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_loan_repayments_source CHECK (((repayment_source)::text = ANY ((ARRAY['PAYROLL_DEDUCTION'::character varying, 'CASH_DEPOSIT'::character varying, 'FORECLOSURE'::character varying, 'LEGACY_IMPORT'::character varying])::text[])))
);

--
-- Name: loan_repayments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.loan_repayments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: loan_repayments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.loan_repayments_id_seq OWNED BY public.loan_repayments.id;

--
-- Name: loan_type_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.loan_type_master (
    id bigint NOT NULL,
    code character varying(20) NOT NULL,
    name character varying(100) NOT NULL,
    interest_rate_annual numeric(5,2) NOT NULL,
    max_installments integer NOT NULL,
    is_reducing_balance boolean DEFAULT true NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_loan_type_master_code CHECK (((code)::text = ANY ((ARRAY['FESTIVAL'::character varying, 'FLOOD'::character varying, 'CPF_SECURED'::character varying, 'COOP_TERM'::character varying, 'COOP_EMERGENCY'::character varying, 'HBL'::character varying, 'NON_REFUNDABLE_PF'::character varying])::text[])))
);

--
-- Name: loan_type_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.loan_type_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: loan_type_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.loan_type_master_id_seq OWNED BY public.loan_type_master.id;

--
-- Name: medical_claim_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.medical_claim_items (
    id bigint NOT NULL,
    medical_claim_id bigint NOT NULL,
    expense_type character varying(20) NOT NULL,
    claimed_amount numeric(12,2) NOT NULL,
    allowed_amount numeric(12,2),
    bill_number character varying(100) NOT NULL,
    bill_date date NOT NULL,
    remarks text,
    CONSTRAINT ck_medical_claim_items_expense_type CHECK (((expense_type)::text = ANY ((ARRAY['CONSULTATION'::character varying, 'MEDICINE'::character varying, 'PATHOLOGY'::character varying, 'HOSPITALIZATION'::character varying, 'DENTAL'::character varying, 'SPECTACLES'::character varying, 'SURGERY'::character varying])::text[])))
);

--
-- Name: medical_claim_items_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.medical_claim_items_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: medical_claim_items_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.medical_claim_items_id_seq OWNED BY public.medical_claim_items.id;

--
-- Name: medical_claims; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.medical_claims (
    id bigint NOT NULL,
    claim_number character varying(50) NOT NULL,
    employee_id bigint NOT NULL,
    dependent_id bigint,
    total_claimed_amount numeric(12,2) DEFAULT 0 NOT NULL,
    total_allowed_amount numeric(12,2),
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    submission_date date,
    verified_by character varying(150),
    approved_by_finance character varying(150),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_medical_claims_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'VERIFIED_BY_HR'::character varying, 'APPROVED_BY_FINANCE'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: medical_claims_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.medical_claims_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: medical_claims_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.medical_claims_id_seq OWNED BY public.medical_claims.id;

--
-- Name: mobile_punches; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.mobile_punches (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    punch_time timestamp with time zone NOT NULL,
    punch_type character varying(3) NOT NULL,
    latitude numeric(9,6) NOT NULL,
    longitude numeric(9,6) NOT NULL,
    accuracy_meters numeric,
    is_within_geofence boolean NOT NULL,
    review_status character varying(20) NOT NULL,
    device_id character varying(100),
    photo_s3_key character varying(255),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_mobile_punches_punch_type CHECK (((punch_type)::text = ANY ((ARRAY['IN'::character varying, 'OUT'::character varying])::text[]))),
    CONSTRAINT ck_mobile_punches_review_status CHECK (((review_status)::text = ANY ((ARRAY['VALID'::character varying, 'FLAGGED_FOR_REVIEW'::character varying])::text[])))
);

--
-- Name: mobile_punches_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.mobile_punches_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: mobile_punches_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.mobile_punches_id_seq OWNED BY public.mobile_punches.id;

--
-- Name: movement_lpc_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.movement_lpc_records (
    id bigint NOT NULL,
    movement_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    lpc_number character varying(100) NOT NULL,
    rate_of_pay_basic numeric(12,2) NOT NULL,
    rate_of_da numeric(12,2) NOT NULL,
    rate_of_hra numeric(12,2) NOT NULL,
    rate_of_special_allowance numeric(12,2) DEFAULT 0 NOT NULL,
    cpf_subscription numeric(12,2) NOT NULL,
    cpf_advance_balance numeric(12,2) DEFAULT 0 NOT NULL,
    festival_advance_balance numeric(12,2) DEFAULT 0 NOT NULL,
    el_balance_days integer NOT NULL,
    hpl_balance_days integer NOT NULL,
    pay_drawn_upto_date date NOT NULL,
    pay_drawn_session character varying(10) NOT NULL,
    generated_by bigint,
    generated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_movement_lpc_records_session CHECK (((pay_drawn_session)::text = ANY ((ARRAY['FORENOON'::character varying, 'AFTERNOON'::character varying])::text[])))
);

--
-- Name: movement_lpc_records_lpc_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.movement_lpc_records_lpc_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: movement_lpc_records_lpc_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.movement_lpc_records_lpc_id_seq OWNED BY public.movement_lpc_records.id;

--
-- Name: movement_orders; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.movement_orders (
    id bigint NOT NULL,
    order_type character varying(30) NOT NULL,
    order_ref_no character varying(100) NOT NULL,
    order_date date NOT NULL,
    sanctioned_by_role character varying(100) DEFAULT 'Competent Authority'::character varying NOT NULL,
    signed_by_employee_id bigint,
    status character varying(30) DEFAULT 'PUBLISHED'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    effective_date date,
    CONSTRAINT ck_movement_orders_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PUBLISHED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT ck_movement_orders_type CHECK (((order_type)::text = ANY ((ARRAY['TRANSFER'::character varying, 'PROMOTION'::character varying, 'TRANSFER_CUM_PROMOTION'::character varying])::text[])))
);

--
-- Name: movement_orders_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.movement_orders_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: movement_orders_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.movement_orders_id_seq OWNED BY public.movement_orders.id;

--
-- Name: office_timing_config; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.office_timing_config (
    id bigint NOT NULL,
    effective_from date NOT NULL,
    start_time time without time zone DEFAULT '09:45:00'::time without time zone NOT NULL,
    flex_grace_time time without time zone DEFAULT '10:15:00'::time without time zone NOT NULL,
    late_concession_time time without time zone DEFAULT '10:45:00'::time without time zone NOT NULL,
    early_concession_time time without time zone DEFAULT '17:15:00'::time without time zone NOT NULL,
    end_time time without time zone DEFAULT '18:15:00'::time without time zone NOT NULL,
    full_day_minutes integer DEFAULT 510 NOT NULL,
    half_day_minutes integer DEFAULT 255 NOT NULL,
    monthly_concession_cap integer DEFAULT 2 NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: office_timing_config_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.office_timing_config_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: office_timing_config_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.office_timing_config_id_seq OWNED BY public.office_timing_config.id;

--
-- Name: onboarding_draft_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.onboarding_draft_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: outsourced_deployments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.outsourced_deployments (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    vendor_id bigint,
    scale_code character varying(10),
    monthly_ctc numeric(12,2) NOT NULL,
    agency_billing_rate numeric(12,2),
    deployment_start_date date NOT NULL,
    deployment_end_date date NOT NULL,
    work_order_ref character varying(100) NOT NULL,
    is_current boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    CONSTRAINT ck_outsourced_deployments_dates CHECK ((deployment_end_date >= deployment_start_date))
);

--
-- Name: outsourced_deployments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.outsourced_deployments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: outsourced_deployments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.outsourced_deployments_id_seq OWNED BY public.outsourced_deployments.id;

--
-- Name: outsourced_salary_breakdown; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.outsourced_salary_breakdown (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    head_code character varying(20) NOT NULL,
    head_name character varying(100) NOT NULL,
    head_type character varying(20) NOT NULL,
    amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT outsourced_salary_breakdown_head_type_check CHECK (((head_type)::text = ANY ((ARRAY['EARNING'::character varying, 'DEDUCTION'::character varying, 'EMPLOYER_STATUTORY'::character varying, 'VENDOR_FEE'::character varying])::text[])))
);

--
-- Name: outsourced_salary_breakdown_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.outsourced_salary_breakdown_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: outsourced_salary_breakdown_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.outsourced_salary_breakdown_id_seq OWNED BY public.outsourced_salary_breakdown.id;

--
-- Name: password_credential_tokens; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.password_credential_tokens (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    purpose character varying(30) NOT NULL,
    initiated_by_user_id bigint,
    token_hash character varying(128) NOT NULL,
    status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    issued_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    used_at timestamp with time zone,
    revoked_by_user_id bigint,
    revoked_at timestamp with time zone,
    version_no bigint DEFAULT 0 NOT NULL
);

--
-- Name: password_credential_tokens_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.password_credential_tokens_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: password_credential_tokens_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.password_credential_tokens_id_seq OWNED BY public.password_credential_tokens.id;

--
-- Name: password_credentials; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.password_credentials (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    password_hash character varying(255) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    version_no bigint DEFAULT 0 NOT NULL
);

--
-- Name: password_credentials_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.password_credentials_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: password_credentials_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.password_credentials_id_seq OWNED BY public.password_credentials.id;

--
-- Name: pay_scale_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.pay_scale_master (
    id bigint NOT NULL,
    scale_type character varying(3) NOT NULL,
    grade character varying(20) NOT NULL,
    minimum_basic numeric(12,2) NOT NULL,
    maximum_basic numeric(12,2) NOT NULL,
    increment_rate numeric(5,2) NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    designation_id bigint,
    designation_code character varying(20),
    effective_date date,
    CONSTRAINT ck_pay_scale_master_basic_range CHECK ((minimum_basic <= maximum_basic)),
    CONSTRAINT ck_pay_scale_master_scale_type CHECK (((scale_type)::text = ANY ((ARRAY['IDA'::character varying, 'CDA'::character varying])::text[])))
);

--
-- Name: pay_scale_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.pay_scale_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: pay_scale_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.pay_scale_master_id_seq OWNED BY public.pay_scale_master.id;

--
-- Name: payroll_batches; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_batches (
    id bigint NOT NULL,
    batch_no character varying(50) NOT NULL,
    sal_month integer NOT NULL,
    sal_year integer NOT NULL,
    financial_year character varying(10) NOT NULL,
    status character varying(30) DEFAULT 'DRAFT'::character varying NOT NULL,
    total_employees integer DEFAULT 0 NOT NULL,
    total_gross numeric(15,2) DEFAULT 0.00 NOT NULL,
    total_deductions numeric(15,2) DEFAULT 0.00 NOT NULL,
    total_net numeric(15,2) DEFAULT 0.00 NOT NULL,
    hr_finalized_by bigint,
    hr_finalized_at timestamp with time zone,
    hr_remarks text,
    finance_approved_by bigint,
    finance_approved_at timestamp with time zone,
    finance_remarks text,
    voucher_ref_no character varying(50),
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    batch_type character varying(20) DEFAULT 'REGULAR'::character varying NOT NULL,
    pay_date date,
    CONSTRAINT chk_payroll_batch_type CHECK (((batch_type)::text = ANY ((ARRAY['REGULAR'::character varying, 'SUPPLEMENTARY'::character varying])::text[]))),
    CONSTRAINT payroll_batches_sal_month_check CHECK (((sal_month >= 1) AND (sal_month <= 12))),
    CONSTRAINT payroll_batches_sal_year_check CHECK ((sal_year >= 2000)),
    CONSTRAINT payroll_batches_status_check CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'CALCULATED'::character varying, 'HR_FINALIZED'::character varying, 'FINANCE_APPROVED'::character varying, 'REJECTED_TO_HR'::character varying, 'DISBURSED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: payroll_batches_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_batches_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_batches_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_batches_id_seq OWNED BY public.payroll_batches.id;

--
-- Name: payroll_edit_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_edit_logs (
    id bigint NOT NULL,
    batch_id bigint NOT NULL,
    tran_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    head_count integer NOT NULL,
    old_amount numeric(12,2) NOT NULL,
    new_amount numeric(12,2) NOT NULL,
    change_reason character varying(500) NOT NULL,
    edited_by bigint,
    edited_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: payroll_edit_logs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_edit_logs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_edit_logs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_edit_logs_id_seq OWNED BY public.payroll_edit_logs.id;

--
-- Name: payroll_hra_rates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_hra_rates (
    id bigint NOT NULL,
    city_class character varying(5) NOT NULL,
    rate_percentage numeric(5,2) NOT NULL,
    min_amount numeric(10,2) DEFAULT 0.00 NOT NULL,
    effective_from date DEFAULT '2020-04-01'::date NOT NULL,
    effective_to date,
    remarks character varying(255),
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    CONSTRAINT payroll_hra_rates_city_class_check CHECK (((city_class)::text = ANY ((ARRAY['X'::character varying, 'Y'::character varying, 'Z'::character varying])::text[]))),
    CONSTRAINT payroll_hra_rates_min_amount_check CHECK ((min_amount >= 0.00)),
    CONSTRAINT payroll_hra_rates_rate_percentage_check CHECK (((rate_percentage >= 0.00) AND (rate_percentage <= 100.00)))
);

--
-- Name: payroll_hra_rates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_hra_rates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_hra_rates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_hra_rates_id_seq OWNED BY public.payroll_hra_rates.id;

--
-- Name: payroll_monthly_adjustments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_monthly_adjustments (
    id bigint NOT NULL,
    batch_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    head_count integer NOT NULL,
    amount numeric(10,2) NOT NULL,
    cause_description character varying(255),
    entered_by bigint,
    created_at timestamp with time zone DEFAULT now()
);

--
-- Name: payroll_monthly_adjustments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_monthly_adjustments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_monthly_adjustments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_monthly_adjustments_id_seq OWNED BY public.payroll_monthly_adjustments.id;

--
-- Name: payroll_monthly_head_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_monthly_head_items (
    id bigint NOT NULL,
    tran_id bigint NOT NULL,
    head_count integer NOT NULL,
    amount numeric(12,2) NOT NULL
);

--
-- Name: payroll_monthly_head_items_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_monthly_head_items_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_monthly_head_items_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_monthly_head_items_id_seq OWNED BY public.payroll_monthly_head_items.id;

--
-- Name: payroll_monthly_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_monthly_records (
    tran_id bigint NOT NULL,
    batch_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    emp_code character varying(20) NOT NULL,
    month integer NOT NULL,
    year integer NOT NULL,
    loc_code character varying(20),
    desgn_code character varying(100),
    city_class character varying(5),
    pay_pattern character varying(10) DEFAULT 'IDA'::character varying,
    days_in_month integer NOT NULL,
    days_present numeric(4,1) DEFAULT 0.0 NOT NULL,
    days_lop numeric(4,1) DEFAULT 0.0 NOT NULL,
    basic_pay numeric(12,2) DEFAULT 0.00 NOT NULL,
    gross_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    total_deductions numeric(12,2) DEFAULT 0.00 NOT NULL,
    net_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    is_salary_held boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now(),
    CONSTRAINT payroll_monthly_records_month_check CHECK (((month >= 1) AND (month <= 12))),
    CONSTRAINT payroll_monthly_records_year_check CHECK ((year >= 2000))
);

--
-- Name: payroll_monthly_records_tran_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_monthly_records_tran_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_monthly_records_tran_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_monthly_records_tran_id_seq OWNED BY public.payroll_monthly_records.tran_id;

--
-- Name: payroll_monthly_statutory_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_monthly_statutory_items (
    id bigint NOT NULL,
    tran_id bigint NOT NULL,
    stat_head_count integer NOT NULL,
    amount numeric(12,2) NOT NULL
);

--
-- Name: payroll_monthly_statutory_items_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_monthly_statutory_items_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_monthly_statutory_items_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_monthly_statutory_items_id_seq OWNED BY public.payroll_monthly_statutory_items.id;

--
-- Name: payroll_movement_inputs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_movement_inputs (
    id bigint NOT NULL,
    movement_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    pay_month integer NOT NULL,
    pay_year integer NOT NULL,
    releasing_office_id bigint,
    releasing_office_days integer DEFAULT 0 NOT NULL,
    receiving_office_id bigint,
    receiving_office_days integer DEFAULT 0 NOT NULL,
    revised_basic_pay numeric(12,2),
    revised_hra_tier character varying(10),
    transit_jt_days integer DEFAULT 0 NOT NULL,
    transit_lwp_days integer DEFAULT 0 NOT NULL,
    is_payroll_applied boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_payroll_movement_inputs_hra_tier CHECK (((revised_hra_tier IS NULL) OR ((revised_hra_tier)::text = ANY ((ARRAY['X'::character varying, 'Y'::character varying, 'Z'::character varying])::text[])))),
    CONSTRAINT ck_payroll_movement_inputs_month CHECK (((pay_month >= 1) AND (pay_month <= 12)))
);

--
-- Name: payroll_movement_inputs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_movement_inputs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_movement_inputs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_movement_inputs_id_seq OWNED BY public.payroll_movement_inputs.id;

--
-- Name: payroll_procurement_allowance_rates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_procurement_allowance_rates (
    id bigint NOT NULL,
    designation_id bigint NOT NULL,
    monthly_allowance numeric(10,2) NOT NULL,
    effective_from date DEFAULT '2020-04-01'::date NOT NULL,
    effective_to date,
    created_at timestamp with time zone DEFAULT now(),
    CONSTRAINT payroll_procurement_allowance_rates_monthly_allowance_check CHECK ((monthly_allowance >= (0)::numeric))
);

--
-- Name: payroll_procurement_allowance_rates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_procurement_allowance_rates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_procurement_allowance_rates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_procurement_allowance_rates_id_seq OWNED BY public.payroll_procurement_allowance_rates.id;

--
-- Name: payroll_ptax_slabs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_ptax_slabs (
    id bigint NOT NULL,
    state_code character varying(20) NOT NULL,
    slab_min numeric(12,2) NOT NULL,
    slab_max numeric(12,2),
    tax_amount numeric(8,2) NOT NULL,
    special_month integer,
    special_month_tax numeric(8,2),
    effective_from date DEFAULT '2020-04-01'::date NOT NULL,
    effective_to date,
    created_at timestamp with time zone DEFAULT now(),
    CONSTRAINT chk_ptax_slab_order CHECK (((slab_max IS NULL) OR (slab_max > slab_min))),
    CONSTRAINT payroll_ptax_slabs_special_month_check CHECK (((special_month >= 1) AND (special_month <= 12))),
    CONSTRAINT payroll_ptax_slabs_special_month_tax_check CHECK (((special_month_tax IS NULL) OR (special_month_tax >= (0)::numeric))),
    CONSTRAINT payroll_ptax_slabs_tax_amount_check CHECK ((tax_amount >= (0)::numeric))
);

--
-- Name: payroll_ptax_slabs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_ptax_slabs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_ptax_slabs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_ptax_slabs_id_seq OWNED BY public.payroll_ptax_slabs.id;

--
-- Name: payroll_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_runs (
    id bigint NOT NULL,
    cycle_year integer NOT NULL,
    cycle_month integer NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    finalized_by character varying(150),
    finalized_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    run_type character varying(20) DEFAULT 'LIVE'::character varying NOT NULL,
    is_migrated boolean DEFAULT false NOT NULL,
    CONSTRAINT ck_payroll_runs_cycle_month CHECK (((cycle_month >= 1) AND (cycle_month <= 12))),
    CONSTRAINT ck_payroll_runs_run_type CHECK (((run_type)::text = ANY ((ARRAY['LIVE'::character varying, 'HISTORIC_MIGRATED'::character varying])::text[]))),
    CONSTRAINT ck_payroll_runs_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'COMPUTED'::character varying, 'FINALIZED'::character varying])::text[])))
);

--
-- Name: payroll_runs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_runs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_runs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_runs_id_seq OWNED BY public.payroll_runs.id;

--
-- Name: payroll_salary_heads; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_salary_heads (
    head_count integer NOT NULL,
    description character varying(150) NOT NULL,
    short_name character varying(50) NOT NULL,
    effect_type character varying(20) NOT NULL,
    is_variable boolean DEFAULT false NOT NULL,
    applicable_for character varying(20) DEFAULT 'REGULAR'::character varying NOT NULL,
    sal_slip_vis integer,
    basic_dependent boolean DEFAULT false NOT NULL,
    ref_account_code character varying(30),
    CONSTRAINT payroll_salary_heads_effect_type_check CHECK (((effect_type)::text = ANY ((ARRAY['EARNING'::character varying, 'DEDUCTION'::character varying, 'NO_EFFECT'::character varying])::text[])))
);

--
-- Name: payroll_statutory_heads; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_statutory_heads (
    stat_head_count integer NOT NULL,
    stat_head_descr character varying(150) NOT NULL,
    stat_head_short_name character varying(50) NOT NULL
);

--
-- Name: payroll_statutory_parameters; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_statutory_parameters (
    id bigint NOT NULL,
    param_key character varying(50) NOT NULL,
    param_name character varying(150) NOT NULL,
    param_value numeric(12,4) NOT NULL,
    val_type character varying(20) DEFAULT 'DECIMAL'::character varying NOT NULL,
    effective_from date DEFAULT '2020-04-01'::date NOT NULL,
    effective_to date,
    remarks character varying(255),
    updated_at timestamp with time zone DEFAULT now(),
    CONSTRAINT payroll_statutory_parameters_val_type_check CHECK (((val_type)::text = ANY ((ARRAY['DECIMAL'::character varying, 'PERCENTAGE'::character varying, 'AMOUNT'::character varying])::text[])))
);

--
-- Name: payroll_statutory_parameters_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_statutory_parameters_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_statutory_parameters_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_statutory_parameters_id_seq OWNED BY public.payroll_statutory_parameters.id;

--
-- Name: payroll_tax_overrides; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_tax_overrides (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    financial_year character varying(10) NOT NULL,
    payroll_month integer NOT NULL,
    payroll_year integer NOT NULL,
    calculated_amount numeric(12,2) DEFAULT 0.00 NOT NULL,
    overridden_amount numeric(12,2) NOT NULL,
    override_reason character varying(500) NOT NULL,
    applied_by character varying(100) NOT NULL,
    scope character varying(20) DEFAULT 'MONTH_ONLY'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_override_reason_minlen CHECK ((char_length(TRIM(BOTH FROM override_reason)) >= 10)),
    CONSTRAINT payroll_tax_overrides_calculated_amount_check CHECK ((calculated_amount >= 0.00)),
    CONSTRAINT payroll_tax_overrides_overridden_amount_check CHECK ((overridden_amount >= 0.00)),
    CONSTRAINT payroll_tax_overrides_payroll_month_check CHECK (((payroll_month >= 1) AND (payroll_month <= 12))),
    CONSTRAINT payroll_tax_overrides_scope_check CHECK (((scope)::text = ANY ((ARRAY['MONTH_ONLY'::character varying, 'REMAINDER_OF_FY'::character varying])::text[])))
);

--
-- Name: payroll_tax_overrides_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_tax_overrides_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_tax_overrides_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_tax_overrides_id_seq OWNED BY public.payroll_tax_overrides.id;

--
-- Name: payroll_tax_slabs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_tax_slabs (
    id bigint NOT NULL,
    financial_year character varying(10) NOT NULL,
    regime character varying(10) NOT NULL,
    slab_min numeric(12,2) NOT NULL,
    slab_max numeric(12,2),
    tax_rate numeric(5,2) NOT NULL,
    cess_rate numeric(5,2) DEFAULT 4.00 NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT payroll_tax_slabs_cess_rate_check CHECK ((cess_rate >= 0.00)),
    CONSTRAINT payroll_tax_slabs_check CHECK (((slab_max IS NULL) OR (slab_max > slab_min))),
    CONSTRAINT payroll_tax_slabs_regime_check CHECK (((regime)::text = ANY ((ARRAY['NEW'::character varying, 'OLD'::character varying])::text[]))),
    CONSTRAINT payroll_tax_slabs_slab_min_check CHECK ((slab_min >= 0.00)),
    CONSTRAINT payroll_tax_slabs_tax_rate_check CHECK (((tax_rate >= 0.00) AND (tax_rate <= 100.00)))
);

--
-- Name: payroll_tax_slabs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_tax_slabs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_tax_slabs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_tax_slabs_id_seq OWNED BY public.payroll_tax_slabs.id;

--
-- Name: payroll_transport_allowance_rates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payroll_transport_allowance_rates (
    id bigint NOT NULL,
    grade_scale_id bigint,
    city_class character varying(5) NOT NULL,
    base_rate numeric(10,2) NOT NULL,
    effective_from date DEFAULT '2020-04-01'::date NOT NULL,
    created_at timestamp with time zone DEFAULT now(),
    CONSTRAINT payroll_transport_allowance_rates_base_rate_check CHECK ((base_rate >= (0)::numeric)),
    CONSTRAINT payroll_transport_allowance_rates_city_class_check CHECK (((city_class)::text = ANY ((ARRAY['X'::character varying, 'Y'::character varying, 'Z'::character varying])::text[])))
);

--
-- Name: payroll_transport_allowance_rates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payroll_transport_allowance_rates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payroll_transport_allowance_rates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payroll_transport_allowance_rates_id_seq OWNED BY public.payroll_transport_allowance_rates.id;

--
-- Name: payslip_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payslip_items (
    id bigint NOT NULL,
    payslip_id bigint NOT NULL,
    salary_head_id bigint NOT NULL,
    amount numeric(12,2) NOT NULL,
    cause_remarks character varying(255)
);

--
-- Name: payslip_items_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payslip_items_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payslip_items_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payslip_items_id_seq OWNED BY public.payslip_items.id;

--
-- Name: payslips; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payslips (
    id bigint NOT NULL,
    payroll_run_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    basic_pay numeric(12,2) NOT NULL,
    total_earnings numeric(12,2) NOT NULL,
    total_deductions numeric(12,2) NOT NULL,
    employer_contributions numeric(12,2) NOT NULL,
    net_pay numeric(12,2) NOT NULL,
    lop_days numeric(4,1) DEFAULT 0 NOT NULL,
    is_hold boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: payslips_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.payslips_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: payslips_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.payslips_id_seq OWNED BY public.payslips.id;

--
-- Name: permissions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.permissions (
    code character varying(60) NOT NULL,
    description character varying(255) NOT NULL
);

--
-- Name: pf_diversions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.pf_diversions (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    diversion_type character varying(30) NOT NULL,
    total_amount numeric(12,2) NOT NULL,
    emp_bucket_amount numeric(12,2) DEFAULT 0 NOT NULL,
    er_bucket_amount numeric(12,2) DEFAULT 0 NOT NULL,
    vpf_bucket_amount numeric(12,2) DEFAULT 0 NOT NULL,
    linked_loan_id bigint,
    sanction_date date NOT NULL,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_pf_diversions_bucket_sum CHECK ((((emp_bucket_amount + er_bucket_amount) + vpf_bucket_amount) = total_amount)),
    CONSTRAINT ck_pf_diversions_status CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SETTLED'::character varying])::text[]))),
    CONSTRAINT ck_pf_diversions_type CHECK (((diversion_type)::text = ANY ((ARRAY['REFUNDABLE_LOAN'::character varying, 'NON_REFUNDABLE_WITHDRAWAL'::character varying])::text[])))
);

--
-- Name: pf_diversions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.pf_diversions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: pf_diversions_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.pf_diversions_id_seq OWNED BY public.pf_diversions.id;

--
-- Name: post_incumbency; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.post_incumbency (
    id bigint NOT NULL,
    post_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    assignment_type character varying(20) NOT NULL,
    start_date date NOT NULL,
    end_date date,
    order_reference character varying(100),
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_post_incumbency_assignment_type CHECK (((assignment_type)::text = ANY ((ARRAY['SUBSTANTIVE'::character varying, 'ADDITIONAL_CHARGE'::character varying, 'ACTING'::character varying, 'LOOK_AFTER'::character varying])::text[]))),
    CONSTRAINT ck_post_incumbency_dates CHECK (((end_date IS NULL) OR (end_date >= start_date)))
);

--
-- Name: post_incumbency_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.post_incumbency_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: post_incumbency_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.post_incumbency_id_seq OWNED BY public.post_incumbency.id;

--
-- Name: post_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.post_master (
    id bigint NOT NULL,
    post_code character varying(30) NOT NULL,
    title character varying(150) NOT NULL,
    department_id bigint NOT NULL,
    designation_id bigint NOT NULL,
    ro_id bigint,
    dpc_id bigint,
    operational_reporting_post_id bigint,
    administrative_reporting_post_id bigint,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    accepting_authority_post_id bigint,
    vacancy_status character varying(20) DEFAULT 'VACANT'::character varying NOT NULL,
    is_budgeted boolean DEFAULT true NOT NULL,
    CONSTRAINT chk_post_master_vacancy_status CHECK (((vacancy_status)::text = ANY ((ARRAY['VACANT'::character varying, 'OCCUPIED'::character varying, 'FROZEN'::character varying, 'ABOLISHED'::character varying])::text[])))
);

--
-- Name: post_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.post_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: post_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.post_master_id_seq OWNED BY public.post_master.id;

--
-- Name: registered_devices; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.registered_devices (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    device_name character varying(150) NOT NULL,
    device_type character varying(30) NOT NULL,
    device_identifier character varying(150) NOT NULL,
    platform character varying(100),
    status character varying(20) DEFAULT 'PENDING_APPROVAL'::character varying NOT NULL,
    approved_by bigint,
    approved_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);

--
-- Name: registered_devices_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.registered_devices_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: registered_devices_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.registered_devices_id_seq OWNED BY public.registered_devices.id;

--
-- Name: regular_pay_fixations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.regular_pay_fixations (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    scale_code character varying(10) NOT NULL,
    basic_pay numeric(12,2) NOT NULL,
    effective_from date NOT NULL,
    effective_to date,
    increment_cycle character varying(10) DEFAULT 'JULY'::character varying NOT NULL,
    fixation_reason character varying(100) DEFAULT 'INITIAL_APPOINTMENT'::character varying NOT NULL,
    order_ref_no character varying(100),
    is_current boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now(),
    updated_at timestamp with time zone DEFAULT now(),
    CONSTRAINT ck_regular_pay_fixations_fixation_reason CHECK (((fixation_reason)::text = ANY ((ARRAY['INITIAL_FIXATION'::character varying, 'ONBOARDING'::character varying, 'PROMOTION'::character varying, 'ANNUAL_INCREMENT'::character varying, 'FINANCIAL_UPGRADATION'::character varying, 'PAY_REVISION'::character varying, 'DEMOTION'::character varying, 'MIGRATION'::character varying])::text[]))),
    CONSTRAINT ck_regular_pay_fixations_increment_cycle CHECK (((increment_cycle)::text = ANY ((ARRAY['JANUARY'::character varying, 'FEBRUARY'::character varying, 'MARCH'::character varying, 'APRIL'::character varying, 'MAY'::character varying, 'JUNE'::character varying, 'JULY'::character varying, 'AUGUST'::character varying, 'SEPTEMBER'::character varying, 'OCTOBER'::character varying, 'NOVEMBER'::character varying, 'DECEMBER'::character varying])::text[])))
);

--
-- Name: regular_pay_fixations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.regular_pay_fixations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: regular_pay_fixations_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.regular_pay_fixations_id_seq OWNED BY public.regular_pay_fixations.id;

--
-- Name: ro_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ro_master (
    id bigint NOT NULL,
    ro_code character varying(20) NOT NULL,
    ro_name character varying(150) NOT NULL,
    state character varying(100) NOT NULL,
    city_class character varying(1) NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    office_type character varying(30) DEFAULT 'REGIONAL_OFFICE'::character varying NOT NULL,
    address_line text,
    city character varying(100),
    district character varying(100),
    district_code character varying(20),
    pin_code character varying(10),
    latitude numeric(10,7),
    longitude numeric(10,7),
    geofence_radius_meters numeric(8,2) DEFAULT 50.00 NOT NULL,
    recr_club_deduc numeric(10,2) DEFAULT 0.00 NOT NULL,
    is_proc_allow_applicable boolean DEFAULT true NOT NULL,
    deleted_by character varying(150),
    deletion_reason character varying(500),
    CONSTRAINT ck_ro_master_city_class CHECK (((city_class)::text = ANY ((ARRAY['X'::character varying, 'Y'::character varying, 'Z'::character varying])::text[]))),
    CONSTRAINT ck_ro_master_office_type CHECK (((office_type)::text = ANY (ARRAY[('HEAD_OFFICE'::character varying)::text, ('REGIONAL_OFFICE'::character varying)::text, ('WAREHOUSE'::character varying)::text]))),
    CONSTRAINT ck_ro_master_ro_code_format CHECK (((ro_code)::text ~ '^[0-9]{2}$'::text))
);

--
-- Name: ro_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.ro_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: ro_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.ro_master_id_seq OWNED BY public.ro_master.id;

--
-- Name: role_permissions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.role_permissions (
    role_code character varying(40) NOT NULL,
    permission_code character varying(60) NOT NULL
);

--
-- Name: roles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.roles (
    code character varying(40) NOT NULL,
    description character varying(255) NOT NULL,
    financial_authority boolean DEFAULT false NOT NULL
);

--
-- Name: salary_head_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.salary_head_master (
    id bigint NOT NULL,
    code character varying(20) NOT NULL,
    name character varying(100) NOT NULL,
    head_type character varying(25) NOT NULL,
    gl_code character varying(20),
    is_variable boolean DEFAULT false NOT NULL,
    is_taxable boolean DEFAULT true NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_salary_head_master_head_type CHECK (((head_type)::text = ANY ((ARRAY['EARNING'::character varying, 'DEDUCTION'::character varying, 'EMPLOYER_CONTRIBUTION'::character varying])::text[])))
);

--
-- Name: salary_head_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.salary_head_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: salary_head_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.salary_head_master_id_seq OWNED BY public.salary_head_master.id;

--
-- Name: shift_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.shift_master (
    id bigint NOT NULL,
    shift_code character varying(20) NOT NULL,
    shift_name character varying(100) NOT NULL,
    start_time time without time zone NOT NULL,
    end_time time without time zone NOT NULL,
    grace_period_minutes integer DEFAULT 0 NOT NULL,
    crosses_midnight boolean DEFAULT false NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    full_day_minutes integer,
    half_day_minutes integer,
    applicable_office_type character varying(20)
);

--
-- Name: shift_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.shift_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: shift_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.shift_master_id_seq OWNED BY public.shift_master.id;

--
-- Name: staging_legacy_leave_balances; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.staging_legacy_leave_balances (
    id bigint NOT NULL,
    employee_code character varying(50) NOT NULL,
    leave_type_code character varying(20) NOT NULL,
    opening_balance numeric(4,1) NOT NULL,
    as_on_date date NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_staging_leave_balances_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: staging_legacy_leave_balances_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.staging_legacy_leave_balances_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: staging_legacy_leave_balances_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.staging_legacy_leave_balances_id_seq OWNED BY public.staging_legacy_leave_balances.id;

--
-- Name: staging_legacy_loan_transactions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.staging_legacy_loan_transactions (
    id bigint NOT NULL,
    staging_loan_id bigint NOT NULL,
    loan_account_number character varying(50) NOT NULL,
    payment_date date NOT NULL,
    principal_component numeric(12,2) NOT NULL,
    interest_component numeric(12,2) NOT NULL,
    total_amount numeric(12,2) NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_staging_loan_transactions_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: staging_legacy_loan_transactions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.staging_legacy_loan_transactions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: staging_legacy_loan_transactions_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.staging_legacy_loan_transactions_id_seq OWNED BY public.staging_legacy_loan_transactions.id;

--
-- Name: staging_legacy_loans; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.staging_legacy_loans (
    id bigint NOT NULL,
    employee_code character varying(50) NOT NULL,
    loan_type_code character varying(20) NOT NULL,
    loan_account_number character varying(50) NOT NULL,
    principal_amount numeric(12,2) NOT NULL,
    interest_rate numeric(5,2) NOT NULL,
    sanction_date date NOT NULL,
    disbursement_date date,
    tenure_months integer NOT NULL,
    outstanding_principal numeric(12,2),
    remaining_installments integer,
    loan_status character varying(20) NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_staging_loans_loan_status CHECK (((loan_status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'CLOSED'::character varying, 'FORECLOSED'::character varying, 'WRITTEN_OFF'::character varying])::text[]))),
    CONSTRAINT ck_staging_loans_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: staging_legacy_loans_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.staging_legacy_loans_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: staging_legacy_loans_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.staging_legacy_loans_id_seq OWNED BY public.staging_legacy_loans.id;

--
-- Name: staging_legacy_salary_heads; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.staging_legacy_salary_heads (
    id bigint NOT NULL,
    staging_salary_month_id bigint NOT NULL,
    salary_head_code character varying(20) NOT NULL,
    head_category character varying(20) NOT NULL,
    amount numeric(12,2) NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_staging_salary_heads_category CHECK (((head_category)::text = ANY ((ARRAY['EARNING'::character varying, 'EMPLOYEE_DEDUCTION'::character varying])::text[]))),
    CONSTRAINT ck_staging_salary_heads_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: staging_legacy_salary_heads_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.staging_legacy_salary_heads_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: staging_legacy_salary_heads_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.staging_legacy_salary_heads_id_seq OWNED BY public.staging_legacy_salary_heads.id;

--
-- Name: staging_legacy_salary_months; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.staging_legacy_salary_months (
    id bigint NOT NULL,
    employee_code character varying(50) NOT NULL,
    salary_year integer NOT NULL,
    salary_month integer NOT NULL,
    basic_pay numeric(12,2) NOT NULL,
    gross_earnings numeric(12,2) NOT NULL,
    total_deductions numeric(12,2) NOT NULL,
    net_pay numeric(12,2) NOT NULL,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_staging_salary_months_month CHECK (((salary_month >= 1) AND (salary_month <= 12))),
    CONSTRAINT ck_staging_salary_months_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: staging_legacy_salary_months_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.staging_legacy_salary_months_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: staging_legacy_salary_months_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.staging_legacy_salary_months_id_seq OWNED BY public.staging_legacy_salary_months.id;

--
-- Name: staging_legacy_service_book; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.staging_legacy_service_book (
    id bigint NOT NULL,
    employee_code character varying(50) NOT NULL,
    event_date date NOT NULL,
    event_type character varying(50) NOT NULL,
    order_number character varying(100),
    order_date date,
    from_designation character varying(100),
    to_designation character varying(100),
    from_department character varying(100),
    to_department character varying(100),
    from_ro character varying(150),
    to_ro character varying(150),
    basic_pay numeric(12,2),
    description text,
    status character varying(10) DEFAULT 'PENDING'::character varying NOT NULL,
    rejection_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_staging_service_book_status CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROMOTED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: staging_legacy_service_book_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.staging_legacy_service_book_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: staging_legacy_service_book_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.staging_legacy_service_book_id_seq OWNED BY public.staging_legacy_service_book.id;

--
-- Name: state_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.state_master (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    state_code character varying(20) NOT NULL,
    state_name character varying(100) NOT NULL,
    state_type character varying(50) DEFAULT 'State'::character varying NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    deleted_at timestamp with time zone,
    is_remote_area boolean DEFAULT false NOT NULL,
    remote_allowance_percentage numeric(5,2) DEFAULT 0.00 NOT NULL,
    CONSTRAINT chk_state_remote_allowance_rule CHECK ((((is_remote_area = false) AND (remote_allowance_percentage = 0.00)) OR ((is_remote_area = true) AND (remote_allowance_percentage > 0.00) AND (remote_allowance_percentage <= 100.00)))),
    CONSTRAINT ck_state_master_state_type CHECK (((state_type)::text = ANY ((ARRAY['State'::character varying, 'Union Territory'::character varying, 'NCT'::character varying])::text[])))
);

--
-- Name: COLUMN state_master.is_remote_area; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.state_master.is_remote_area IS 'Flag indicating whether postings in this state qualify for Remote Area Allowance';

--
-- Name: COLUMN state_master.remote_allowance_percentage; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON COLUMN public.state_master.remote_allowance_percentage IS 'Percentage of Basic Pay granted as Remote Area Allowance (Standard: 10.00%)';

--
-- Name: states; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.states AS
 SELECT id,
    state_code,
    state_code AS code,
    state_name,
    state_name AS name,
    state_type,
    is_active,
    is_remote_area,
    remote_allowance_percentage,
    created_at,
    updated_at,
    deleted_at
   FROM public.state_master;

--
-- Name: station_leave_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.station_leave_requests (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    linked_leave_application_id bigint,
    departure_at timestamp with time zone NOT NULL,
    return_at timestamp with time zone NOT NULL,
    outstation_address character varying(500) NOT NULL,
    contact_details character varying(100) NOT NULL,
    purpose character varying(1000) NOT NULL,
    status character varying(30) NOT NULL,
    deemed_granted boolean DEFAULT false NOT NULL,
    decided_by_employee_id bigint,
    decision_remarks character varying(1000),
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    deleted_at timestamp with time zone,
    reporting_authority_id bigint,
    return_confirmed_at timestamp with time zone,
    return_confirmed_by_employee_id bigint,
    return_confirmation_remarks character varying(1000),
    current_assigned_to bigint,
    CONSTRAINT ck_station_leave_dates CHECK ((return_at > departure_at)),
    CONSTRAINT ck_station_leave_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PENDING_VERIFICATION'::character varying, 'BALANCE_HELD'::character varying, 'SANCTIONED'::character varying, 'RETURN_CONFIRMED'::character varying, 'REJECTED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: TABLE station_leave_requests; Type: COMMENT; Schema: public; Owner: -
--

COMMENT ON TABLE public.station_leave_requests IS 'Non-debit headquarters departure permission/intimation. It never changes a leave balance.';

--
-- Name: station_leave_requests_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.station_leave_requests_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: station_leave_requests_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.station_leave_requests_id_seq OWNED BY public.station_leave_requests.id;

--
-- Name: statutory_leave_accrual_results; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.statutory_leave_accrual_results (
    id bigint NOT NULL,
    run_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    cycle_year integer NOT NULL,
    half_year smallint NOT NULL,
    status character varying(24) NOT NULL,
    gross_credit numeric(8,4) DEFAULT 0 NOT NULL,
    reduction_days numeric(8,4) DEFAULT 0 NOT NULL,
    net_credit numeric(8,4) DEFAULT 0 NOT NULL,
    ledger_entry_id bigint,
    error_message character varying(500),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_statutory_accrual_result_status CHECK (((status)::text = ANY ((ARRAY['POSTED'::character varying, 'ALREADY_POSTED'::character varying, 'SKIPPED'::character varying, 'FAILED'::character varying])::text[])))
);

--
-- Name: statutory_leave_accrual_results_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.statutory_leave_accrual_results_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: statutory_leave_accrual_results_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.statutory_leave_accrual_results_id_seq OWNED BY public.statutory_leave_accrual_results.id;

--
-- Name: statutory_leave_accrual_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.statutory_leave_accrual_runs (
    id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    cycle_year integer NOT NULL,
    half_year smallint NOT NULL,
    effective_date date NOT NULL,
    status character varying(20) DEFAULT 'RUNNING'::character varying NOT NULL,
    started_at timestamp with time zone DEFAULT now() NOT NULL,
    completed_at timestamp with time zone,
    initiated_by_employee_id bigint,
    posted_count integer DEFAULT 0 NOT NULL,
    skipped_count integer DEFAULT 0 NOT NULL,
    failed_count integer DEFAULT 0 NOT NULL,
    CONSTRAINT ck_statutory_accrual_half CHECK ((half_year = ANY (ARRAY[1, 2]))),
    CONSTRAINT ck_statutory_accrual_status CHECK (((status)::text = ANY ((ARRAY['RUNNING'::character varying, 'COMPLETED'::character varying, 'PARTIAL'::character varying, 'FAILED'::character varying])::text[])))
);

--
-- Name: statutory_leave_accrual_runs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.statutory_leave_accrual_runs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: statutory_leave_accrual_runs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.statutory_leave_accrual_runs_id_seq OWNED BY public.statutory_leave_accrual_runs.id;

--
-- Name: statutory_leave_reconciliation_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.statutory_leave_reconciliation_runs (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    leave_type_id bigint NOT NULL,
    cycle_year integer NOT NULL,
    half_year smallint NOT NULL,
    reconciled_at timestamp with time zone DEFAULT now() NOT NULL,
    merged_days numeric(8,4) DEFAULT 0 NOT NULL,
    lapsed_days numeric(8,4) DEFAULT 0 NOT NULL,
    ledger_entry_id bigint,
    CONSTRAINT ck_statutory_reconciliation_half CHECK ((half_year = ANY (ARRAY[1, 2])))
);

--
-- Name: statutory_leave_reconciliation_runs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.statutory_leave_reconciliation_runs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: statutory_leave_reconciliation_runs_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.statutory_leave_reconciliation_runs_id_seq OWNED BY public.statutory_leave_reconciliation_runs.id;

--
-- Name: statutory_roles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.statutory_roles (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    role_name character varying(50) NOT NULL,
    appointment_order_ref character varying(100),
    start_date date NOT NULL,
    end_date date,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_statutory_roles_dates CHECK (((end_date IS NULL) OR (end_date >= start_date)))
);

--
-- Name: statutory_roles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.statutory_roles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: statutory_roles_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.statutory_roles_id_seq OWNED BY public.statutory_roles.id;

--
-- Name: supplementary_disbursements; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.supplementary_disbursements (
    id bigint NOT NULL,
    idempotency_key character varying(160) NOT NULL,
    source_type character varying(40) NOT NULL,
    source_id bigint NOT NULL,
    source_reference character varying(80),
    leave_financial_event_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    employment_status_snapshot character varying(30) NOT NULL,
    amount numeric(14,2) NOT NULL,
    payee_verification_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    payee_verified_by bigint,
    payee_verified_at timestamp with time zone,
    maker_employee_id bigint NOT NULL,
    authorizer_employee_id bigint,
    authorized_at timestamp with time zone,
    status character varying(30) DEFAULT 'PENDING_AUTHORIZATION'::character varying NOT NULL,
    payment_reference character varying(120),
    payment_date date,
    paid_by bigint,
    failure_reason character varying(500),
    attempt_count integer DEFAULT 0 NOT NULL,
    reversal_of_id bigint,
    correction_reference character varying(500),
    service_book_entry_id bigint,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT ck_supp_disb_amount CHECK ((amount > (0)::numeric)),
    CONSTRAINT ck_supp_disb_authorized CHECK ((((status)::text <> ALL ((ARRAY['AUTHORIZED'::character varying, 'PAID'::character varying])::text[])) OR ((authorizer_employee_id IS NOT NULL) AND ((payee_verification_status)::text = 'VERIFIED'::text)))),
    CONSTRAINT ck_supp_disb_maker_checker CHECK (((authorizer_employee_id IS NULL) OR (authorizer_employee_id <> maker_employee_id))),
    CONSTRAINT ck_supp_disb_paid CHECK ((((status)::text <> 'PAID'::text) OR ((payment_reference IS NOT NULL) AND (payment_date IS NOT NULL)))),
    CONSTRAINT ck_supp_disb_payee CHECK (((payee_verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'VERIFIED'::character varying])::text[]))),
    CONSTRAINT ck_supp_disb_source CHECK (((source_type)::text = ANY ((ARRAY['IN_SERVICE_EL_ENCASHMENT'::character varying, 'IN_SERVICE_EL_ENCASHMENT_ARREAR'::character varying, 'TERMINAL_LEAVE_SETTLEMENT'::character varying, 'TERMINAL_LEAVE_ARREAR'::character varying])::text[]))),
    CONSTRAINT ck_supp_disb_status CHECK (((status)::text = ANY ((ARRAY['PENDING_AUTHORIZATION'::character varying, 'AUTHORIZED'::character varying, 'PAID'::character varying, 'FAILED'::character varying, 'REVERSED'::character varying, 'CANCELLED'::character varying])::text[])))
);

--
-- Name: supplementary_disbursements_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.supplementary_disbursements_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: supplementary_disbursements_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.supplementary_disbursements_id_seq OWNED BY public.supplementary_disbursements.id;

--
-- Name: tada_claims; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tada_claims (
    id bigint NOT NULL,
    tour_request_id bigint NOT NULL,
    claim_number character varying(50) NOT NULL,
    employee_id bigint NOT NULL,
    out_of_pocket_claimed numeric(12,2) NOT NULL,
    out_of_pocket_allowed numeric(12,2),
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    verified_by character varying(150),
    approved_by_finance character varying(150),
    submission_date date,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_tada_claims_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'VERIFIED_BY_HR'::character varying, 'APPROVED_BY_FINANCE'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: tada_claims_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.tada_claims_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: tada_claims_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.tada_claims_id_seq OWNED BY public.tada_claims.id;

--
-- Name: tada_rate_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tada_rate_master (
    id bigint NOT NULL,
    designation_id bigint NOT NULL,
    city_class character varying(1) NOT NULL,
    room_rent_ceiling numeric(10,2) NOT NULL,
    daily_allowance_ceiling numeric(10,2) NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_tada_rate_master_city_class CHECK (((city_class)::text = ANY ((ARRAY['X'::character varying, 'Y'::character varying, 'Z'::character varying])::text[])))
);

--
-- Name: tada_rate_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.tada_rate_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: tada_rate_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.tada_rate_master_id_seq OWNED BY public.tada_rate_master.id;

--
-- Name: terminal_leave_verification_certificates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.terminal_leave_verification_certificates (
    id bigint NOT NULL,
    settlement_id bigint NOT NULL,
    employee_id bigint NOT NULL,
    boundary_ledger_entry_id bigint,
    boundary_el_version bigint,
    boundary_hpl_version bigint,
    verified_el_balance numeric(8,4) NOT NULL,
    verified_hpl_balance numeric(8,4) NOT NULL,
    verified_el_days numeric(8,4) NOT NULL,
    verified_hpl_days numeric(8,4) NOT NULL,
    verifier_employee_id bigint NOT NULL,
    verifier_post character varying(200),
    verifier_designation character varying(200),
    competent_verifier_rule character varying(40) NOT NULL,
    status character varying(20) DEFAULT 'VERIFIED'::character varying NOT NULL,
    verified_at timestamp with time zone DEFAULT now() NOT NULL,
    revoked_at timestamp with time zone,
    revoke_reason character varying(500),
    remarks character varying(1000),
    CONSTRAINT ck_terminal_leave_cert_rule CHECK (((competent_verifier_rule)::text = ANY ((ARRAY['CONFIGURED'::character varying, 'REQUIRES_BUSINESS_CONFIRMATION'::character varying])::text[]))),
    CONSTRAINT ck_terminal_leave_cert_status CHECK (((status)::text = ANY ((ARRAY['VERIFIED'::character varying, 'CONSUMED'::character varying, 'REVOKED'::character varying])::text[])))
);

--
-- Name: terminal_leave_verification_certificates_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.terminal_leave_verification_certificates_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: terminal_leave_verification_certificates_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.terminal_leave_verification_certificates_id_seq OWNED BY public.terminal_leave_verification_certificates.id;

--
-- Name: terminal_settlement_beneficiaries; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.terminal_settlement_beneficiaries (
    id bigint NOT NULL,
    settlement_id bigint NOT NULL,
    beneficiary_type character varying(50) NOT NULL,
    beneficiary_name character varying(150) NOT NULL,
    relationship character varying(50) NOT NULL,
    share_percentage numeric(5,2) NOT NULL,
    allocated_amount numeric(14,2) NOT NULL,
    bank_account_no character varying(50),
    bank_ifsc character varying(20),
    bank_name character varying(100),
    pan_number character varying(20),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT terminal_settlement_beneficiaries_beneficiary_type_check CHECK (((beneficiary_type)::text = ANY ((ARRAY['SELF'::character varying, 'NOMINEE'::character varying, 'LEGAL_HEIR'::character varying])::text[]))),
    CONSTRAINT terminal_settlement_beneficiaries_share_percentage_check CHECK (((share_percentage > (0)::numeric) AND (share_percentage <= (100)::numeric)))
);

--
-- Name: terminal_settlement_beneficiaries_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.terminal_settlement_beneficiaries_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: terminal_settlement_beneficiaries_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.terminal_settlement_beneficiaries_id_seq OWNED BY public.terminal_settlement_beneficiaries.id;

--
-- Name: terminal_settlements; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.terminal_settlements (
    id bigint NOT NULL,
    employee_id bigint NOT NULL,
    clearance_request_id bigint,
    separation_type character varying(50) NOT NULL,
    separation_date date NOT NULL,
    last_basic_pay numeric(12,2) NOT NULL,
    da_rate_percentage numeric(5,2) NOT NULL,
    da_amount numeric(12,2) NOT NULL,
    qualifying_service_years integer NOT NULL,
    qualifying_service_months integer NOT NULL,
    el_balance_at_retirement numeric(5,2) NOT NULL,
    hpl_balance_at_retirement numeric(5,2) NOT NULL,
    el_days_encashed numeric(5,2) NOT NULL,
    hpl_days_encashed numeric(5,2) NOT NULL,
    leave_encashment_el_amount numeric(12,2) NOT NULL,
    leave_encashment_hpl_amount numeric(12,2) NOT NULL,
    total_leave_encashment numeric(12,2) NOT NULL,
    gratuity_amount numeric(12,2) NOT NULL,
    is_death_gratuity boolean DEFAULT false NOT NULL,
    cpf_employee_balance numeric(12,2) DEFAULT 0.00,
    cpf_employer_balance numeric(12,2) DEFAULT 0.00,
    cpf_vpf_balance numeric(12,2) DEFAULT 0.00,
    cpf_accrued_interest numeric(12,2) DEFAULT 0.00,
    total_cpf_payable numeric(14,2) DEFAULT 0.00,
    gross_terminal_dues numeric(14,2) NOT NULL,
    total_recoveries_deductions numeric(12,2) DEFAULT 0.00,
    net_terminal_payable numeric(14,2) NOT NULL,
    status character varying(50) DEFAULT 'DRAFT'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    prepared_by bigint,
    approved_by bigint,
    approved_at timestamp with time zone,
    boundary_ledger_entry_id bigint,
    boundary_el_version bigint,
    boundary_hpl_version bigint,
    el_ledger_entry_id bigint,
    hpl_ledger_entry_id bigint,
    leave_financial_event_id bigint,
    service_book_entry_id bigint,
    payment_reference character varying(120),
    disbursed_by bigint,
    disbursed_at timestamp with time zone,
    reversed_at timestamp with time zone,
    reversal_reason character varying(500),
    CONSTRAINT ck_terminal_settlement_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'AUDITED'::character varying, 'APPROVED'::character varying, 'DISBURSED'::character varying, 'REVERSED'::character varying])::text[]))),
    CONSTRAINT terminal_settlements_separation_type_check CHECK (((separation_type)::text = ANY ((ARRAY['SUPERANNUATION'::character varying, 'RESIGNATION'::character varying, 'VRS'::character varying, 'DECEASED'::character varying, 'TERMINATED'::character varying])::text[])))
);

--
-- Name: terminal_settlements_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.terminal_settlements_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: terminal_settlements_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.terminal_settlements_id_seq OWNED BY public.terminal_settlements.id;

--
-- Name: tour_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tour_requests (
    id bigint NOT NULL,
    request_number character varying(50) NOT NULL,
    employee_id bigint NOT NULL,
    purpose text NOT NULL,
    origin character varying(150) NOT NULL,
    destination character varying(150) NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    is_post_facto boolean DEFAULT false NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    direct_flight_cost numeric(12,2),
    direct_hotel_cost numeric(12,2),
    direct_vehicle_cost numeric(12,2),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_tour_requests_dates CHECK ((end_date >= start_date)),
    CONSTRAINT ck_tour_requests_status CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PENDING_APPROVAL'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying])::text[])))
);

--
-- Name: tour_requests_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.tour_requests_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: tour_requests_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.tour_requests_id_seq OWNED BY public.tour_requests.id;

--
-- Name: user_invitations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_invitations (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    initiated_by_user_id bigint NOT NULL,
    token_hash character varying(128) NOT NULL,
    status character varying(20) DEFAULT 'INVITED'::character varying NOT NULL,
    issued_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    accepted_at timestamp with time zone,
    revoked_by_user_id bigint,
    revoked_at timestamp with time zone,
    version_no bigint DEFAULT 0 NOT NULL
);

--
-- Name: user_invitations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.user_invitations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: user_invitations_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.user_invitations_id_seq OWNED BY public.user_invitations.id;

--
-- Name: user_role_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_role_assignments (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    role_code character varying(40) NOT NULL,
    scope_type character varying(20) NOT NULL,
    scope_value bigint,
    assigned_by bigint,
    assigned_at timestamp with time zone DEFAULT now() NOT NULL,
    revoked_by bigint,
    revoked_at timestamp with time zone,
    reason character varying(500)
);

--
-- Name: user_role_assignments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.user_role_assignments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: user_role_assignments_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.user_role_assignments_id_seq OWNED BY public.user_role_assignments.id;

--
-- Name: v_active_employee_profiles; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.v_active_employee_profiles AS
 SELECT e.id,
    e.employee_code,
    e.first_name,
    e.middle_name,
    e.last_name,
    e.full_name,
    cat.employment_category AS employment_type,
    e.status,
    e.date_of_joining,
    e.date_of_birth,
    e.gender,
    e.personal_email,
    e.official_email,
    e.phone,
    e.photo_url,
    e.designation_id,
    des.title AS designation_title,
    e.department_id,
    dep.name AS department_name,
    e.ro_id,
    ro.ro_name AS regional_office_name,
    e.dpc_id,
    dpc.dpc_name AS dpc_unit_name,
    cat.scale_code,
    gsm.cadre,
    rpf.basic_pay AS regular_basic_pay,
    ce.monthly_lumpsum AS contractual_lumpsum,
    od.monthly_ctc AS outsourced_ctc,
    ba.bank_name,
    ba.bank_account_number,
    ba.bank_ifsc,
    ba.bank_branch,
    p_addr.address_line1 AS present_address,
    p_addr.city AS present_city,
    p_addr.state AS present_state,
    p_addr.pin_code AS present_pin,
    perm_addr.address_line1 AS perm_address,
    perm_addr.city AS perm_city,
    perm_addr.state AS perm_state,
    perm_addr.pin_code AS perm_pin
   FROM ((((((((((((public.employees e
     LEFT JOIN public.designations des ON ((e.designation_id = des.id)))
     LEFT JOIN public.departments dep ON ((e.department_id = dep.id)))
     LEFT JOIN public.ro_master ro ON ((e.ro_id = ro.id)))
     LEFT JOIN public.dpc_master dpc ON ((e.dpc_id = dpc.id)))
     LEFT JOIN public.employee_employment_categories cat ON (((e.id = cat.employee_id) AND (cat.deleted_at IS NULL))))
     LEFT JOIN public.grade_scale_master gsm ON (((cat.scale_code)::text = (gsm.scale_code)::text)))
     LEFT JOIN public.regular_pay_fixations rpf ON (((e.id = rpf.employee_id) AND (rpf.is_current = true))))
     LEFT JOIN public.contractual_engagements ce ON (((e.id = ce.employee_id) AND (ce.is_current = true))))
     LEFT JOIN public.outsourced_deployments od ON (((e.id = od.employee_id) AND (od.is_current = true))))
     LEFT JOIN public.employee_bank_accounts ba ON (((e.id = ba.employee_id) AND (ba.is_primary_disbursal = true) AND ((ba.status)::text = 'ACTIVE'::text) AND (ba.deleted_at IS NULL))))
     LEFT JOIN public.employee_addresses p_addr ON (((e.id = p_addr.employee_id) AND ((p_addr.address_type)::text = 'PRESENT'::text) AND (p_addr.deleted_at IS NULL))))
     LEFT JOIN public.employee_addresses perm_addr ON (((e.id = perm_addr.employee_id) AND ((perm_addr.address_type)::text = 'PERMANENT'::text) AND (perm_addr.deleted_at IS NULL))))
  WHERE (e.deleted_at IS NULL);

--
-- Name: v_member_cpf_passbook; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.v_member_cpf_passbook AS
 SELECT id,
    employee_id,
    fin_year,
    sal_month,
    sal_year,
    value_date,
    to_char((
        CASE
            WHEN ((sal_month IS NOT NULL) AND (sal_year IS NOT NULL)) THEN make_date(sal_year, sal_month, 1)
            ELSE value_date
        END)::timestamp with time zone, 'Mon-YYYY'::text) AS display_period,
    entry_type,
    ee_share_credit,
    er_share_credit,
    vpf_credit,
    sanc_cpf_loan,
    sanc_nrw_ee,
    sanc_nrw_er,
    sanc_nrw_vpf,
    loan_repay_principal,
    loan_repay_interest,
    running_ee_balance,
    running_er_balance,
    running_vpf_balance,
    running_total_balance,
    running_loan_cpf_balance,
    running_nrw_ee_balance,
    running_nrw_er_balance,
    running_nrw_vpf_balance,
    loan_id,
    reference_doc_no
   FROM public.cpf_trust_member_ledger_entries e;

--
-- Name: v_unified_salary_head_history; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.v_unified_salary_head_history AS
 SELECT pi.id AS payslip_item_id,
    pr.id AS payroll_run_id,
    pr.cycle_year,
    pr.cycle_month,
    pr.run_type,
    pr.is_migrated,
    ps.id AS payslip_id,
    ps.employee_id,
    shm.id AS salary_head_id,
    shm.code AS salary_head_code,
    shm.name AS salary_head_name,
    shm.head_type,
    pi.amount,
    pi.cause_remarks
   FROM (((public.payslip_items pi
     JOIN public.payslips ps ON ((ps.id = pi.payslip_id)))
     JOIN public.payroll_runs pr ON ((pr.id = ps.payroll_run_id)))
     JOIN public.salary_head_master shm ON ((shm.id = pi.salary_head_id)));

--
-- Name: vendor_master; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vendor_master (
    id bigint NOT NULL,
    vendor_code character varying(30) NOT NULL,
    vendor_name character varying(200) NOT NULL,
    trade_name character varying(200),
    gstin character varying(15),
    pan_number character varying(10),
    epf_registration_no character varying(50),
    esic_registration_no character varying(50),
    contract_start_date date NOT NULL,
    contract_end_date date NOT NULL,
    contact_person character varying(150),
    contact_phone character varying(20),
    contact_email character varying(150),
    office_address text,
    service_charge_percentage numeric(5,2) DEFAULT 0.00,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT chk_vendor_contract_dates CHECK ((contract_end_date >= contract_start_date)),
    CONSTRAINT vendor_master_gstin_check CHECK (((gstin IS NULL) OR ((gstin)::text ~ '^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}$'::text))),
    CONSTRAINT vendor_master_pan_number_check CHECK (((pan_number IS NULL) OR ((pan_number)::text ~ '^[A-Z]{5}[0-9]{4}[A-Z]$'::text)))
);

--
-- Name: vendor_master_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.vendor_master_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

--
-- Name: vendor_master_id_seq; Type: SEQUENCE OWNED BY; Schema: public; Owner: -
--

ALTER SEQUENCE public.vendor_master_id_seq OWNED BY public.vendor_master.id;

--
-- Name: view_employee_tax_ytd_aggregates; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.view_employee_tax_ytd_aggregates AS
 SELECT employee_id,
    employee_code,
    full_name,
    pan_number,
    financial_year,
    count(*) AS system_months_count,
    sum(gross_amount) AS total_cumulative_gross,
    sum(tds_amount) AS total_cumulative_tds_paid,
    sum(cpf_amount) AS total_cumulative_cpf,
    sum(ptax_amount) AS total_cumulative_ptax
   FROM ( SELECT pmr.tran_id,
            pmr.employee_id,
            e.employee_code,
            e.full_name,
            e.pan_number,
                CASE
                    WHEN (pmr.month >= 4) THEN (((pmr.year)::text || '-'::text) || ((pmr.year + 1))::text)
                    ELSE ((((pmr.year - 1))::text || '-'::text) || (pmr.year)::text)
                END AS financial_year,
            pmr.gross_amount,
            COALESCE(( SELECT payroll_monthly_head_items.amount
                   FROM public.payroll_monthly_head_items
                  WHERE ((payroll_monthly_head_items.tran_id = pmr.tran_id) AND (payroll_monthly_head_items.head_count = 40))), (0)::numeric) AS tds_amount,
            COALESCE(( SELECT payroll_monthly_head_items.amount
                   FROM public.payroll_monthly_head_items
                  WHERE ((payroll_monthly_head_items.tran_id = pmr.tran_id) AND (payroll_monthly_head_items.head_count = 27))), (0)::numeric) AS cpf_amount,
            COALESCE(( SELECT payroll_monthly_head_items.amount
                   FROM public.payroll_monthly_head_items
                  WHERE ((payroll_monthly_head_items.tran_id = pmr.tran_id) AND (payroll_monthly_head_items.head_count = 49))), (0)::numeric) AS ptax_amount
           FROM (public.payroll_monthly_records pmr
             JOIN public.employees e ON ((e.id = pmr.employee_id)))
          WHERE (pmr.is_salary_held = false)) monthly
  GROUP BY employee_id, employee_code, full_name, pan_number, financial_year;

--
-- Name: vw_apar_routing_matrix; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.vw_apar_routing_matrix AS
 SELECT sub.id AS appraisee_emp_id,
    sub.employee_code AS appraisee_emp_code,
    sub.full_name AS appraisee_name,
    p_sub.id AS appraisee_post_id,
    p_sub.post_code AS appraisee_post_code,
    p_sub.title AS appraisee_post_title,
    inc_sub.assignment_type AS appraisee_assignment_type,
    inc_sub.start_date AS assignment_start_date,
    inc_sub.end_date AS assignment_end_date,
    rep_emp.id AS reporting_officer_emp_id,
    rep_emp.full_name AS reporting_officer_name,
    rep_emp.official_email AS reporting_officer_email,
    p_rep.id AS reporting_post_id,
    p_rep.title AS reporting_post_title,
    inc_rep.assignment_type AS reporting_assignment_type,
    rev_emp.id AS reviewing_officer_emp_id,
    rev_emp.full_name AS reviewing_officer_name,
    rev_emp.official_email AS reviewing_officer_email,
    p_rev.id AS reviewing_post_id,
    p_rev.title AS reviewing_post_title,
    acc_emp.id AS accepting_officer_emp_id,
    acc_emp.full_name AS accepting_officer_name,
    acc_emp.official_email AS accepting_officer_email,
    p_acc.id AS accepting_post_id,
    p_acc.title AS accepting_post_title
   FROM (((((((((((public.post_incumbency inc_sub
     JOIN public.employees sub ON ((sub.id = inc_sub.employee_id)))
     JOIN public.post_master p_sub ON ((p_sub.id = inc_sub.post_id)))
     LEFT JOIN public.post_master p_rep ON ((p_rep.id = p_sub.operational_reporting_post_id)))
     LEFT JOIN public.post_incumbency inc_rep ON (((inc_rep.post_id = p_rep.id) AND (inc_rep.is_active = true) AND (inc_rep.deleted_at IS NULL))))
     LEFT JOIN public.employees rep_emp ON ((rep_emp.id = inc_rep.employee_id)))
     LEFT JOIN public.post_master p_rev ON ((p_rev.id = p_sub.administrative_reporting_post_id)))
     LEFT JOIN public.post_incumbency inc_rev ON (((inc_rev.post_id = p_rev.id) AND (inc_rev.is_active = true) AND (inc_rev.deleted_at IS NULL))))
     LEFT JOIN public.employees rev_emp ON ((rev_emp.id = inc_rev.employee_id)))
     LEFT JOIN public.post_master p_acc ON ((p_acc.id = p_sub.accepting_authority_post_id)))
     LEFT JOIN public.post_incumbency inc_acc ON (((inc_acc.post_id = p_acc.id) AND (inc_acc.is_active = true) AND (inc_acc.deleted_at IS NULL))))
     LEFT JOIN public.employees acc_emp ON ((acc_emp.id = inc_acc.employee_id)))
  WHERE ((inc_sub.is_active = true) AND (inc_sub.deleted_at IS NULL));

--
-- Name: vw_jci_employee_master_360; Type: VIEW; Schema: public; Owner: -
--

CREATE VIEW public.vw_jci_employee_master_360 AS
 SELECT e.id AS employee_id,
    e.cpf_ac_no,
    e.employee_code,
    e.hrms_user_id,
    e.full_name,
    e.salutation,
    e.date_of_birth,
    (date_part('year'::text, age((e.date_of_birth)::timestamp with time zone)))::integer AS age,
    e.gender,
    e.marital_status,
    e.blood_group,
    e.pan_number,
    e.aadhaar_ref_number,
    e.personal_email,
    e.official_email,
    e.phone AS personal_mobile,
    e.official_mobile,
    e.status AS employment_status,
    e.date_of_joining,
    cat.employment_category,
        CASE
            WHEN ((cat.employment_category)::text = 'REGULAR'::text) THEN (('IDA Scale ('::text || (COALESCE(rpf.scale_code, gsm.scale_code, cat.scale_code, 'NA'::character varying))::text) || ')'::text)
            WHEN ((cat.employment_category)::text = 'CASUAL'::text) THEN (('Daily Wage (INR '::text || COALESCE((cat.daily_wage_rate)::text, '0'::text)) || '/day)'::text)
            WHEN ((cat.employment_category)::text = 'CONTRACTUAL'::text) THEN (('Fixed Lump-Sum (INR '::text || COALESCE((cat.fixed_lump_sum_monthly)::text, '0'::text)) || '/mo)'::text)
            WHEN ((cat.employment_category)::text = 'OUTSOURCED'::text) THEN (('Third-Party ('::text || (COALESCE(vm.vendor_name, 'Unknown'::character varying))::text) || ')'::text)
            ELSE 'Unassigned'::text
        END AS compensation_tier_summary,
    COALESCE(rpf.basic_pay, cat.regular_basic_pay) AS current_basic_pay,
    cat.regular_basic_pay AS entry_basic_pay,
    rpf.scale_code AS current_scale_code,
    rpf.increment_cycle,
    rpf.effective_from AS current_pay_effective_date,
    cat.daily_wage_rate,
    cat.fixed_lump_sum_monthly,
    cat.monthly_ctc,
    vm.vendor_name AS outsourced_vendor_name,
    p.id AS current_post_id,
    p.post_code AS current_post_code,
    p.title AS current_post_title,
    inc.assignment_type AS current_assignment_type,
    inc.start_date AS post_assignment_start_date,
    dept.code AS department_code,
    dept.name AS department_name,
    des.code AS designation_code,
    des.title AS designation_title,
    des.scale_grade,
    ro.ro_code,
    ro.ro_name,
    dpc.dpc_code,
    dpc.dpc_name,
    ba.bank_name AS active_bank_name,
    ba.bank_branch AS active_bank_branch,
    ba.bank_account_number AS active_bank_account_no,
    ba.bank_ifsc AS active_bank_ifsc,
    ba.status AS bank_verification_status,
    sp.social_category,
    sp.is_pwbd,
    sp.disability_type,
    sup.superannuation_date,
    sup.is_board_director,
    sup.calculation_basis AS superannuation_calculation_basis,
    sup.pension_settlement_status
   FROM (((((((((((((public.employees e
     LEFT JOIN public.employee_employment_categories cat ON (((cat.employee_id = e.id) AND (cat.deleted_at IS NULL) AND (cat.is_active = true))))
     LEFT JOIN public.vendor_master vm ON ((vm.id = cat.vendor_id)))
     LEFT JOIN public.grade_scale_master gsm ON (((gsm.scale_code)::text = (cat.scale_code)::text)))
     LEFT JOIN public.regular_pay_fixations rpf ON (((rpf.employee_id = e.id) AND (rpf.is_current = true))))
     LEFT JOIN public.post_incumbency inc ON (((inc.employee_id = e.id) AND (inc.is_active = true) AND ((inc.assignment_type)::text = 'REGULAR'::text) AND (inc.deleted_at IS NULL))))
     LEFT JOIN public.post_master p ON ((p.id = inc.post_id)))
     LEFT JOIN public.departments dept ON ((dept.id = p.department_id)))
     LEFT JOIN public.designations des ON ((des.id = p.designation_id)))
     LEFT JOIN public.ro_master ro ON ((ro.id = p.ro_id)))
     LEFT JOIN public.dpc_master dpc ON ((dpc.id = p.dpc_id)))
     LEFT JOIN public.employee_bank_accounts ba ON (((ba.employee_id = e.id) AND (ba.is_primary_disbursal = true) AND ((ba.status)::text = 'ACTIVE'::text) AND (ba.deleted_at IS NULL))))
     LEFT JOIN public.employee_social_profiles sp ON ((sp.employee_id = e.id)))
     LEFT JOIN public.employee_superannuation_details sup ON ((sup.employee_id = e.id)))
  WHERE (e.deleted_at IS NULL);

--
-- Name: apar_cycles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.apar_cycles ALTER COLUMN id SET DEFAULT nextval('public.apar_cycles_id_seq'::regclass);

--
-- Name: application_users id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.application_users ALTER COLUMN id SET DEFAULT nextval('public.application_users_id_seq'::regclass);

--
-- Name: attendance_payroll_cutoff id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_payroll_cutoff ALTER COLUMN id SET DEFAULT nextval('public.attendance_payroll_cutoff_id_seq'::regclass);

--
-- Name: attendance_regularization_applications id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_regularization_applications ALTER COLUMN id SET DEFAULT nextval('public.attendance_regularization_applications_id_seq'::regclass);

--
-- Name: audit_logs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_logs ALTER COLUMN id SET DEFAULT nextval('public.audit_logs_id_seq'::regclass);

--
-- Name: commuted_leave_clawbacks id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks ALTER COLUMN id SET DEFAULT nextval('public.commuted_leave_clawbacks_id_seq'::regclass);

--
-- Name: commuted_leave_evidence_events id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_evidence_events ALTER COLUMN id SET DEFAULT nextval('public.commuted_leave_evidence_events_id_seq'::regclass);

--
-- Name: contractual_engagements id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contractual_engagements ALTER COLUMN id SET DEFAULT nextval('public.contractual_engagements_id_seq'::regclass);

--
-- Name: cpf_annual_interest_runs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_annual_interest_runs ALTER COLUMN id SET DEFAULT nextval('public.cpf_annual_interest_runs_id_seq'::regclass);

--
-- Name: cpf_balance_ledgers id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_balance_ledgers ALTER COLUMN id SET DEFAULT nextval('public.cpf_balance_ledgers_id_seq'::regclass);

--
-- Name: cpf_loan_applications id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_applications ALTER COLUMN id SET DEFAULT nextval('public.cpf_loan_applications_id_seq'::regclass);

--
-- Name: cpf_loan_batch_recovery id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_batch_recovery ALTER COLUMN id SET DEFAULT nextval('public.cpf_loan_batch_recovery_id_seq'::regclass);

--
-- Name: cpf_loan_recovery_policy id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_recovery_policy ALTER COLUMN id SET DEFAULT nextval('public.cpf_loan_recovery_policy_id_seq'::regclass);

--
-- Name: cpf_loan_settlement_transactions id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions ALTER COLUMN id SET DEFAULT nextval('public.cpf_loan_settlement_transactions_id_seq'::regclass);

--
-- Name: cpf_payroll_deduction_cap id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_payroll_deduction_cap ALTER COLUMN id SET DEFAULT nextval('public.cpf_payroll_deduction_cap_id_seq'::regclass);

--
-- Name: cpf_statutory_interest_rates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_statutory_interest_rates ALTER COLUMN id SET DEFAULT nextval('public.cpf_statutory_interest_rates_id_seq'::regclass);

--
-- Name: cpf_transaction_disputes id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes ALTER COLUMN id SET DEFAULT nextval('public.cpf_transaction_disputes_id_seq'::regclass);

--
-- Name: cpf_trust_member_ledger_entries id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries ALTER COLUMN id SET DEFAULT nextval('public.cpf_trust_member_ledger_entries_id_seq'::regclass);

--
-- Name: da_projection_batches id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_batches ALTER COLUMN id SET DEFAULT nextval('public.da_projection_batches_id_seq'::regclass);

--
-- Name: da_projection_employees id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_employees ALTER COLUMN id SET DEFAULT nextval('public.da_projection_employees_id_seq'::regclass);

--
-- Name: da_projection_monthly_breakups id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_monthly_breakups ALTER COLUMN id SET DEFAULT nextval('public.da_projection_monthly_breakups_id_seq'::regclass);

--
-- Name: da_rate_history id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_rate_history ALTER COLUMN id SET DEFAULT nextval('public.da_rate_history_id_seq'::regclass);

--
-- Name: daily_attendance id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_attendance ALTER COLUMN id SET DEFAULT nextval('public.daily_attendance_id_seq'::regclass);

--
-- Name: departments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.departments ALTER COLUMN id SET DEFAULT nextval('public.departments_id_seq'::regclass);

--
-- Name: designations id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.designations ALTER COLUMN id SET DEFAULT nextval('public.designations_id_seq'::regclass);

--
-- Name: disciplinary_cases id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.disciplinary_cases ALTER COLUMN id SET DEFAULT nextval('public.disciplinary_cases_id_seq'::regclass);

--
-- Name: dpc_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dpc_master ALTER COLUMN id SET DEFAULT nextval('public.dpc_master_id_seq'::regclass);

--
-- Name: employee_addresses id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_addresses ALTER COLUMN id SET DEFAULT nextval('public.employee_addresses_id_seq'::regclass);

--
-- Name: employee_apars id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars ALTER COLUMN id SET DEFAULT nextval('public.employee_apars_id_seq'::regclass);

--
-- Name: employee_audit_logs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_audit_logs ALTER COLUMN id SET DEFAULT nextval('public.employee_audit_logs_id_seq'::regclass);

--
-- Name: employee_bank_accounts id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_bank_accounts ALTER COLUMN id SET DEFAULT nextval('public.employee_bank_accounts_id_seq'::regclass);

--
-- Name: employee_cea_claims id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims ALTER COLUMN id SET DEFAULT nextval('public.employee_cea_claims_id_seq'::regclass);

--
-- Name: employee_dependents id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_dependents ALTER COLUMN id SET DEFAULT nextval('public.employee_dependents_id_seq'::regclass);

--
-- Name: employee_deputation_records id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_deputation_records ALTER COLUMN id SET DEFAULT nextval('public.employee_deputation_records_id_seq'::regclass);

--
-- Name: employee_documents id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_documents ALTER COLUMN id SET DEFAULT nextval('public.employee_documents_id_seq'::regclass);

--
-- Name: employee_employment_categories id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_employment_categories ALTER COLUMN id SET DEFAULT nextval('public.employee_employment_categories_id_seq'::regclass);

--
-- Name: employee_family_details id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_family_details ALTER COLUMN id SET DEFAULT nextval('public.employee_family_details_id_seq'::regclass);

--
-- Name: employee_ida_arrear_breakups id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_ida_arrear_breakups ALTER COLUMN id SET DEFAULT nextval('public.employee_ida_arrear_breakups_id_seq'::regclass);

--
-- Name: employee_incoming_fund_transfers id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_incoming_fund_transfers ALTER COLUMN id SET DEFAULT nextval('public.employee_incoming_fund_transfers_id_seq'::regclass);

--
-- Name: employee_loans id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_loans ALTER COLUMN id SET DEFAULT nextval('public.employee_loans_id_seq'::regclass);

--
-- Name: employee_movement_records id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records ALTER COLUMN id SET DEFAULT nextval('public.employee_movement_records_id_seq'::regclass);

--
-- Name: employee_nominees id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nominees ALTER COLUMN id SET DEFAULT nextval('public.employee_nominees_id_seq'::regclass);

--
-- Name: employee_nps_declarations id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nps_declarations ALTER COLUMN id SET DEFAULT nextval('public.employee_nps_declarations_id_seq'::regclass);

--
-- Name: employee_onboarding_drafts id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_onboarding_drafts ALTER COLUMN id SET DEFAULT nextval('public.employee_onboarding_drafts_id_seq'::regclass);

--
-- Name: employee_past_service_records id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_past_service_records ALTER COLUMN id SET DEFAULT nextval('public.employee_past_service_records_id_seq'::regclass);

--
-- Name: employee_qualifications id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_qualifications ALTER COLUMN id SET DEFAULT nextval('public.employee_qualifications_id_seq'::regclass);

--
-- Name: employee_quarter_allotments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_quarter_allotments ALTER COLUMN id SET DEFAULT nextval('public.employee_quarter_allotments_id_seq'::regclass);

--
-- Name: employee_recruitment_details id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_recruitment_details ALTER COLUMN id SET DEFAULT nextval('public.employee_recruitment_details_id_seq'::regclass);

--
-- Name: employee_service_book id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book ALTER COLUMN id SET DEFAULT nextval('public.employee_service_book_id_seq'::regclass);

--
-- Name: employee_shift_schedule id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_shift_schedule ALTER COLUMN id SET DEFAULT nextval('public.employee_shift_schedule_id_seq'::regclass);

--
-- Name: employee_social_profiles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_social_profiles ALTER COLUMN id SET DEFAULT nextval('public.employee_social_profiles_id_seq'::regclass);

--
-- Name: employee_superannuation_details id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_superannuation_details ALTER COLUMN id SET DEFAULT nextval('public.employee_superannuation_details_id_seq'::regclass);

--
-- Name: employee_suspension_nec id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_nec ALTER COLUMN id SET DEFAULT nextval('public.employee_suspension_nec_id_seq'::regclass);

--
-- Name: employee_suspension_records id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_records ALTER COLUMN id SET DEFAULT nextval('public.employee_suspension_records_id_seq'::regclass);

--
-- Name: employee_tax_regimes id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_tax_regimes ALTER COLUMN id SET DEFAULT nextval('public.employee_tax_regimes_id_seq'::regclass);

--
-- Name: employee_vehicle_allotments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_vehicle_allotments ALTER COLUMN id SET DEFAULT nextval('public.employee_vehicle_allotments_id_seq'::regclass);

--
-- Name: employees id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employees ALTER COLUMN id SET DEFAULT nextval('public.employees_id_seq'::regclass);

--
-- Name: exit_clearance_items id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exit_clearance_items ALTER COLUMN id SET DEFAULT nextval('public.exit_clearance_items_id_seq'::regclass);

--
-- Name: exit_clearance_requests id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exit_clearance_requests ALTER COLUMN id SET DEFAULT nextval('public.exit_clearance_requests_id_seq'::regclass);

--
-- Name: grade_scale_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.grade_scale_master ALTER COLUMN id SET DEFAULT nextval('public.grade_scale_master_id_seq'::regclass);

--
-- Name: holidays id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holidays ALTER COLUMN id SET DEFAULT nextval('public.holidays_id_seq'::regclass);

--
-- Name: hrms_payroll_cycle id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hrms_payroll_cycle ALTER COLUMN id SET DEFAULT nextval('public.hrms_payroll_cycle_id_seq'::regclass);

--
-- Name: jcieccs_collection_batch id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_batch ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_collection_batch_id_seq'::regclass);

--
-- Name: jcieccs_collection_detail id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_collection_detail_id_seq'::regclass);

--
-- Name: jcieccs_lifecycle_event id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_lifecycle_event ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_lifecycle_event_id_seq'::regclass);

--
-- Name: jcieccs_loan id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_loan_id_seq'::regclass);

--
-- Name: jcieccs_loan_interest_rate id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_interest_rate ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_loan_interest_rate_id_seq'::regclass);

--
-- Name: jcieccs_loan_product id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_product ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_loan_product_id_seq'::regclass);

--
-- Name: jcieccs_loan_repayment id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_loan_repayment_id_seq'::regclass);

--
-- Name: jcieccs_loan_schedule id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_schedule ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_loan_schedule_id_seq'::regclass);

--
-- Name: jcieccs_member id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_member ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_member_id_seq'::regclass);

--
-- Name: jcieccs_reconciliation id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_reconciliation ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_reconciliation_id_seq'::regclass);

--
-- Name: jcieccs_recovery id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_recovery_id_seq'::regclass);

--
-- Name: jcieccs_recovery_allocation id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery_allocation ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_recovery_allocation_id_seq'::regclass);

--
-- Name: jcieccs_settlement id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_settlement ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_settlement_id_seq'::regclass);

--
-- Name: jcieccs_staging_member id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_staging_member ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_staging_member_id_seq'::regclass);

--
-- Name: jcieccs_thrift_transaction id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_thrift_transaction ALTER COLUMN id SET DEFAULT nextval('public.jcieccs_thrift_transaction_id_seq'::regclass);

--
-- Name: late_condonation_batches id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_batches ALTER COLUMN id SET DEFAULT nextval('public.late_condonation_batches_id_seq'::regclass);

--
-- Name: late_condonation_cycles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles ALTER COLUMN id SET DEFAULT nextval('public.late_condonation_cycles_id_seq'::regclass);

--
-- Name: late_condonation_events id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_events ALTER COLUMN id SET DEFAULT nextval('public.late_condonation_events_id_seq'::regclass);

--
-- Name: late_condonation_records id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records ALTER COLUMN id SET DEFAULT nextval('public.late_condonation_records_id_seq'::regclass);

--
-- Name: late_penalty_condonation_policy id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_condonation_policy ALTER COLUMN id SET DEFAULT nextval('public.late_penalty_condonation_policy_id_seq'::regclass);

--
-- Name: late_penalty_reversal_events id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_events ALTER COLUMN id SET DEFAULT nextval('public.late_penalty_reversal_events_id_seq'::regclass);

--
-- Name: late_penalty_reversal_requests id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests ALTER COLUMN id SET DEFAULT nextval('public.late_penalty_reversal_requests_id_seq'::regclass);

--
-- Name: leave_application_actions id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_actions ALTER COLUMN id SET DEFAULT nextval('public.leave_application_actions_id_seq'::regclass);

--
-- Name: leave_application_route_steps id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps ALTER COLUMN id SET DEFAULT nextval('public.leave_application_route_steps_id_seq'::regclass);

--
-- Name: leave_applications id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications ALTER COLUMN id SET DEFAULT nextval('public.leave_applications_id_seq'::regclass);

--
-- Name: leave_authority_post_assignments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_authority_post_assignments ALTER COLUMN id SET DEFAULT nextval('public.leave_authority_post_assignments_id_seq'::regclass);

--
-- Name: leave_balance_reconciliations id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations ALTER COLUMN id SET DEFAULT nextval('public.leave_balance_reconciliations_id_seq'::regclass);

--
-- Name: leave_balances id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balances ALTER COLUMN id SET DEFAULT nextval('public.leave_balances_id_seq'::regclass);

--
-- Name: leave_encashment_application id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application ALTER COLUMN id SET DEFAULT nextval('public.leave_encashment_application_id_seq'::regclass);

--
-- Name: leave_entitlement_balance id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_entitlement_balance ALTER COLUMN id SET DEFAULT nextval('public.leave_entitlement_balance_id_seq'::regclass);

--
-- Name: leave_financial_events id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_events ALTER COLUMN id SET DEFAULT nextval('public.leave_financial_events_id_seq'::regclass);

--
-- Name: leave_financial_revisions id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions ALTER COLUMN id SET DEFAULT nextval('public.leave_financial_revisions_id_seq'::regclass);

--
-- Name: leave_ledger_entries id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries ALTER COLUMN id SET DEFAULT nextval('public.leave_ledger_entries_id_seq'::regclass);

--
-- Name: leave_link_officer_assignments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments ALTER COLUMN id SET DEFAULT nextval('public.leave_link_officer_assignments_id_seq'::regclass);

--
-- Name: leave_link_officer_events id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_events ALTER COLUMN id SET DEFAULT nextval('public.leave_link_officer_events_id_seq'::regclass);

--
-- Name: leave_sanction_rules id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules ALTER COLUMN id SET DEFAULT nextval('public.leave_sanction_rules_id_seq'::regclass);

--
-- Name: leave_types id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_types ALTER COLUMN id SET DEFAULT nextval('public.leave_types_id_seq'::regclass);

--
-- Name: loan_repayments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.loan_repayments ALTER COLUMN id SET DEFAULT nextval('public.loan_repayments_id_seq'::regclass);

--
-- Name: loan_type_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.loan_type_master ALTER COLUMN id SET DEFAULT nextval('public.loan_type_master_id_seq'::regclass);

--
-- Name: medical_claim_items id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claim_items ALTER COLUMN id SET DEFAULT nextval('public.medical_claim_items_id_seq'::regclass);

--
-- Name: medical_claims id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claims ALTER COLUMN id SET DEFAULT nextval('public.medical_claims_id_seq'::regclass);

--
-- Name: mobile_punches id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.mobile_punches ALTER COLUMN id SET DEFAULT nextval('public.mobile_punches_id_seq'::regclass);

--
-- Name: movement_lpc_records id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records ALTER COLUMN id SET DEFAULT nextval('public.movement_lpc_records_lpc_id_seq'::regclass);

--
-- Name: movement_orders id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_orders ALTER COLUMN id SET DEFAULT nextval('public.movement_orders_id_seq'::regclass);

--
-- Name: office_timing_config id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.office_timing_config ALTER COLUMN id SET DEFAULT nextval('public.office_timing_config_id_seq'::regclass);

--
-- Name: outsourced_deployments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_deployments ALTER COLUMN id SET DEFAULT nextval('public.outsourced_deployments_id_seq'::regclass);

--
-- Name: outsourced_salary_breakdown id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_salary_breakdown ALTER COLUMN id SET DEFAULT nextval('public.outsourced_salary_breakdown_id_seq'::regclass);

--
-- Name: password_credential_tokens id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credential_tokens ALTER COLUMN id SET DEFAULT nextval('public.password_credential_tokens_id_seq'::regclass);

--
-- Name: password_credentials id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credentials ALTER COLUMN id SET DEFAULT nextval('public.password_credentials_id_seq'::regclass);

--
-- Name: pay_scale_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pay_scale_master ALTER COLUMN id SET DEFAULT nextval('public.pay_scale_master_id_seq'::regclass);

--
-- Name: payroll_batches id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_batches ALTER COLUMN id SET DEFAULT nextval('public.payroll_batches_id_seq'::regclass);

--
-- Name: payroll_edit_logs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs ALTER COLUMN id SET DEFAULT nextval('public.payroll_edit_logs_id_seq'::regclass);

--
-- Name: payroll_hra_rates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_hra_rates ALTER COLUMN id SET DEFAULT nextval('public.payroll_hra_rates_id_seq'::regclass);

--
-- Name: payroll_monthly_adjustments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments ALTER COLUMN id SET DEFAULT nextval('public.payroll_monthly_adjustments_id_seq'::regclass);

--
-- Name: payroll_monthly_head_items id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_head_items ALTER COLUMN id SET DEFAULT nextval('public.payroll_monthly_head_items_id_seq'::regclass);

--
-- Name: payroll_monthly_records tran_id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_records ALTER COLUMN tran_id SET DEFAULT nextval('public.payroll_monthly_records_tran_id_seq'::regclass);

--
-- Name: payroll_monthly_statutory_items id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_statutory_items ALTER COLUMN id SET DEFAULT nextval('public.payroll_monthly_statutory_items_id_seq'::regclass);

--
-- Name: payroll_movement_inputs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs ALTER COLUMN id SET DEFAULT nextval('public.payroll_movement_inputs_id_seq'::regclass);

--
-- Name: payroll_procurement_allowance_rates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_procurement_allowance_rates ALTER COLUMN id SET DEFAULT nextval('public.payroll_procurement_allowance_rates_id_seq'::regclass);

--
-- Name: payroll_ptax_slabs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_ptax_slabs ALTER COLUMN id SET DEFAULT nextval('public.payroll_ptax_slabs_id_seq'::regclass);

--
-- Name: payroll_runs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_runs ALTER COLUMN id SET DEFAULT nextval('public.payroll_runs_id_seq'::regclass);

--
-- Name: payroll_statutory_parameters id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_statutory_parameters ALTER COLUMN id SET DEFAULT nextval('public.payroll_statutory_parameters_id_seq'::regclass);

--
-- Name: payroll_tax_overrides id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_overrides ALTER COLUMN id SET DEFAULT nextval('public.payroll_tax_overrides_id_seq'::regclass);

--
-- Name: payroll_tax_slabs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_slabs ALTER COLUMN id SET DEFAULT nextval('public.payroll_tax_slabs_id_seq'::regclass);

--
-- Name: payroll_transport_allowance_rates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_transport_allowance_rates ALTER COLUMN id SET DEFAULT nextval('public.payroll_transport_allowance_rates_id_seq'::regclass);

--
-- Name: payslip_items id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslip_items ALTER COLUMN id SET DEFAULT nextval('public.payslip_items_id_seq'::regclass);

--
-- Name: payslips id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslips ALTER COLUMN id SET DEFAULT nextval('public.payslips_id_seq'::regclass);

--
-- Name: pf_diversions id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pf_diversions ALTER COLUMN id SET DEFAULT nextval('public.pf_diversions_id_seq'::regclass);

--
-- Name: post_incumbency id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_incumbency ALTER COLUMN id SET DEFAULT nextval('public.post_incumbency_id_seq'::regclass);

--
-- Name: post_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master ALTER COLUMN id SET DEFAULT nextval('public.post_master_id_seq'::regclass);

--
-- Name: registered_devices id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.registered_devices ALTER COLUMN id SET DEFAULT nextval('public.registered_devices_id_seq'::regclass);

--
-- Name: regular_pay_fixations id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.regular_pay_fixations ALTER COLUMN id SET DEFAULT nextval('public.regular_pay_fixations_id_seq'::regclass);

--
-- Name: ro_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ro_master ALTER COLUMN id SET DEFAULT nextval('public.ro_master_id_seq'::regclass);

--
-- Name: salary_head_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.salary_head_master ALTER COLUMN id SET DEFAULT nextval('public.salary_head_master_id_seq'::regclass);

--
-- Name: shift_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shift_master ALTER COLUMN id SET DEFAULT nextval('public.shift_master_id_seq'::regclass);

--
-- Name: staging_legacy_leave_balances id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_leave_balances ALTER COLUMN id SET DEFAULT nextval('public.staging_legacy_leave_balances_id_seq'::regclass);

--
-- Name: staging_legacy_loan_transactions id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_loan_transactions ALTER COLUMN id SET DEFAULT nextval('public.staging_legacy_loan_transactions_id_seq'::regclass);

--
-- Name: staging_legacy_loans id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_loans ALTER COLUMN id SET DEFAULT nextval('public.staging_legacy_loans_id_seq'::regclass);

--
-- Name: staging_legacy_salary_heads id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_salary_heads ALTER COLUMN id SET DEFAULT nextval('public.staging_legacy_salary_heads_id_seq'::regclass);

--
-- Name: staging_legacy_salary_months id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_salary_months ALTER COLUMN id SET DEFAULT nextval('public.staging_legacy_salary_months_id_seq'::regclass);

--
-- Name: staging_legacy_service_book id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_service_book ALTER COLUMN id SET DEFAULT nextval('public.staging_legacy_service_book_id_seq'::regclass);

--
-- Name: station_leave_requests id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests ALTER COLUMN id SET DEFAULT nextval('public.station_leave_requests_id_seq'::regclass);

--
-- Name: statutory_leave_accrual_results id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results ALTER COLUMN id SET DEFAULT nextval('public.statutory_leave_accrual_results_id_seq'::regclass);

--
-- Name: statutory_leave_accrual_runs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_runs ALTER COLUMN id SET DEFAULT nextval('public.statutory_leave_accrual_runs_id_seq'::regclass);

--
-- Name: statutory_leave_reconciliation_runs id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_reconciliation_runs ALTER COLUMN id SET DEFAULT nextval('public.statutory_leave_reconciliation_runs_id_seq'::regclass);

--
-- Name: statutory_roles id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_roles ALTER COLUMN id SET DEFAULT nextval('public.statutory_roles_id_seq'::regclass);

--
-- Name: supplementary_disbursements id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements ALTER COLUMN id SET DEFAULT nextval('public.supplementary_disbursements_id_seq'::regclass);

--
-- Name: tada_claims id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_claims ALTER COLUMN id SET DEFAULT nextval('public.tada_claims_id_seq'::regclass);

--
-- Name: tada_rate_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_rate_master ALTER COLUMN id SET DEFAULT nextval('public.tada_rate_master_id_seq'::regclass);

--
-- Name: terminal_leave_verification_certificates id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_leave_verification_certificates ALTER COLUMN id SET DEFAULT nextval('public.terminal_leave_verification_certificates_id_seq'::regclass);

--
-- Name: terminal_settlement_beneficiaries id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlement_beneficiaries ALTER COLUMN id SET DEFAULT nextval('public.terminal_settlement_beneficiaries_id_seq'::regclass);

--
-- Name: terminal_settlements id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements ALTER COLUMN id SET DEFAULT nextval('public.terminal_settlements_id_seq'::regclass);

--
-- Name: tour_requests id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tour_requests ALTER COLUMN id SET DEFAULT nextval('public.tour_requests_id_seq'::regclass);

--
-- Name: user_invitations id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitations ALTER COLUMN id SET DEFAULT nextval('public.user_invitations_id_seq'::regclass);

--
-- Name: user_role_assignments id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role_assignments ALTER COLUMN id SET DEFAULT nextval('public.user_role_assignments_id_seq'::regclass);

--
-- Name: vendor_master id; Type: DEFAULT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_master ALTER COLUMN id SET DEFAULT nextval('public.vendor_master_id_seq'::regclass);

--
-- Name: apar_cycles apar_cycles_cycle_year_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.apar_cycles
    ADD CONSTRAINT apar_cycles_cycle_year_key UNIQUE (cycle_year);

--
-- Name: apar_cycles apar_cycles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.apar_cycles
    ADD CONSTRAINT apar_cycles_pkey PRIMARY KEY (id);

--
-- Name: application_users application_users_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.application_users
    ADD CONSTRAINT application_users_employee_id_key UNIQUE (employee_id);

--
-- Name: application_users application_users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.application_users
    ADD CONSTRAINT application_users_pkey PRIMARY KEY (id);

--
-- Name: application_users application_users_username_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.application_users
    ADD CONSTRAINT application_users_username_key UNIQUE (username);

--
-- Name: attendance_payroll_cutoff attendance_payroll_cutoff_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_payroll_cutoff
    ADD CONSTRAINT attendance_payroll_cutoff_pkey PRIMARY KEY (id);

--
-- Name: attendance_regularization_applications attendance_regularization_applications_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_regularization_applications
    ADD CONSTRAINT attendance_regularization_applications_pkey PRIMARY KEY (id);

--
-- Name: audit_logs audit_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_logs
    ADD CONSTRAINT audit_logs_pkey PRIMARY KEY (id);

--
-- Name: terminal_settlements ck_terminal_settlement_aggregate_days; Type: CHECK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE public.terminal_settlements
    ADD CONSTRAINT ck_terminal_settlement_aggregate_days CHECK (((el_days_encashed + hpl_days_encashed) <= (300)::numeric)) NOT VALID;

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_correction_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_correction_ledger_entry_id_key UNIQUE (correction_ledger_entry_id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_financial_event_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_financial_event_id_key UNIQUE (financial_event_id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_leave_application_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_leave_application_id_key UNIQUE (leave_application_id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_pkey PRIMARY KEY (id);

--
-- Name: commuted_leave_evidence_events commuted_leave_evidence_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_evidence_events
    ADD CONSTRAINT commuted_leave_evidence_events_pkey PRIMARY KEY (id);

--
-- Name: contractual_engagements contractual_engagements_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contractual_engagements
    ADD CONSTRAINT contractual_engagements_pkey PRIMARY KEY (id);

--
-- Name: cpf_annual_interest_runs cpf_annual_interest_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_annual_interest_runs
    ADD CONSTRAINT cpf_annual_interest_runs_pkey PRIMARY KEY (id);

--
-- Name: cpf_application cpf_application_application_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application
    ADD CONSTRAINT cpf_application_application_number_key UNIQUE (application_number);

--
-- Name: cpf_application_ledger_allocation cpf_application_ledger_allocation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application_ledger_allocation
    ADD CONSTRAINT cpf_application_ledger_allocation_pkey PRIMARY KEY (id);

--
-- Name: cpf_application cpf_application_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application
    ADD CONSTRAINT cpf_application_pkey PRIMARY KEY (id);

--
-- Name: cpf_balance_ledgers cpf_balance_ledgers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_balance_ledgers
    ADD CONSTRAINT cpf_balance_ledgers_pkey PRIMARY KEY (id);

--
-- Name: cpf_head_master cpf_head_master_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_head_master
    ADD CONSTRAINT cpf_head_master_code_key UNIQUE (code);

--
-- Name: cpf_head_master cpf_head_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_head_master
    ADD CONSTRAINT cpf_head_master_pkey PRIMARY KEY (id);

--
-- Name: cpf_loan_applications cpf_loan_applications_loan_application_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_applications
    ADD CONSTRAINT cpf_loan_applications_loan_application_no_key UNIQUE (loan_application_no);

--
-- Name: cpf_loan_applications cpf_loan_applications_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_applications
    ADD CONSTRAINT cpf_loan_applications_pkey PRIMARY KEY (id);

--
-- Name: cpf_loan_batch_recovery cpf_loan_batch_recovery_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_batch_recovery
    ADD CONSTRAINT cpf_loan_batch_recovery_pkey PRIMARY KEY (id);

--
-- Name: cpf_loan_recovery_policy cpf_loan_recovery_policy_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_recovery_policy
    ADD CONSTRAINT cpf_loan_recovery_policy_pkey PRIMARY KEY (id);

--
-- Name: cpf_loan_settlement_transactions cpf_loan_settlement_transactions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions
    ADD CONSTRAINT cpf_loan_settlement_transactions_pkey PRIMARY KEY (id);

--
-- Name: cpf_loan_settlement_transactions cpf_loan_settlement_transactions_receipt_voucher_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions
    ADD CONSTRAINT cpf_loan_settlement_transactions_receipt_voucher_no_key UNIQUE (receipt_voucher_no);

--
-- Name: cpf_payroll_deduction_cap cpf_payroll_deduction_cap_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_payroll_deduction_cap
    ADD CONSTRAINT cpf_payroll_deduction_cap_pkey PRIMARY KEY (id);

--
-- Name: cpf_rule_audit_log cpf_rule_audit_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_audit_log
    ADD CONSTRAINT cpf_rule_audit_log_pkey PRIMARY KEY (id);

--
-- Name: cpf_rule_ceiling_component cpf_rule_ceiling_component_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_ceiling_component
    ADD CONSTRAINT cpf_rule_ceiling_component_pkey PRIMARY KEY (id);

--
-- Name: cpf_rule_document cpf_rule_document_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_document
    ADD CONSTRAINT cpf_rule_document_pkey PRIMARY KEY (id);

--
-- Name: cpf_rule_head_eligibility cpf_rule_head_eligibility_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_head_eligibility
    ADD CONSTRAINT cpf_rule_head_eligibility_pkey PRIMARY KEY (id);

--
-- Name: cpf_statutory_interest_rates cpf_statutory_interest_rates_fin_year_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_statutory_interest_rates
    ADD CONSTRAINT cpf_statutory_interest_rates_fin_year_key UNIQUE (fin_year);

--
-- Name: cpf_statutory_interest_rates cpf_statutory_interest_rates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_statutory_interest_rates
    ADD CONSTRAINT cpf_statutory_interest_rates_pkey PRIMARY KEY (id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_dispute_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_dispute_number_key UNIQUE (dispute_number);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_pkey PRIMARY KEY (id);

--
-- Name: cpf_trust_member_ledger_entries cpf_trust_member_ledger_entries_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries
    ADD CONSTRAINT cpf_trust_member_ledger_entries_pkey PRIMARY KEY (id);

--
-- Name: cpf_withdrawal_purpose_master cpf_withdrawal_purpose_master_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_purpose_master
    ADD CONSTRAINT cpf_withdrawal_purpose_master_code_key UNIQUE (code);

--
-- Name: cpf_withdrawal_purpose_master cpf_withdrawal_purpose_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_purpose_master
    ADD CONSTRAINT cpf_withdrawal_purpose_master_pkey PRIMARY KEY (id);

--
-- Name: cpf_withdrawal_rule_detail cpf_withdrawal_rule_detail_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_rule_detail
    ADD CONSTRAINT cpf_withdrawal_rule_detail_pkey PRIMARY KEY (id);

--
-- Name: cpf_withdrawal_rule_version cpf_withdrawal_rule_version_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_rule_version
    ADD CONSTRAINT cpf_withdrawal_rule_version_pkey PRIMARY KEY (id);

--
-- Name: cpf_withdrawal_type_master cpf_withdrawal_type_master_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_type_master
    ADD CONSTRAINT cpf_withdrawal_type_master_code_key UNIQUE (code);

--
-- Name: cpf_withdrawal_type_master cpf_withdrawal_type_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_type_master
    ADD CONSTRAINT cpf_withdrawal_type_master_pkey PRIMARY KEY (id);

--
-- Name: da_projection_batches da_projection_batches_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_batches
    ADD CONSTRAINT da_projection_batches_pkey PRIMARY KEY (id);

--
-- Name: da_projection_batches da_projection_batches_projection_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_batches
    ADD CONSTRAINT da_projection_batches_projection_code_key UNIQUE (projection_code);

--
-- Name: da_projection_employees da_projection_employees_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_employees
    ADD CONSTRAINT da_projection_employees_pkey PRIMARY KEY (id);

--
-- Name: da_projection_monthly_breakups da_projection_monthly_breakups_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_monthly_breakups
    ADD CONSTRAINT da_projection_monthly_breakups_pkey PRIMARY KEY (id);

--
-- Name: da_rate_history da_rate_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_rate_history
    ADD CONSTRAINT da_rate_history_pkey PRIMARY KEY (id);

--
-- Name: daily_attendance daily_attendance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_attendance
    ADD CONSTRAINT daily_attendance_pkey PRIMARY KEY (id);

--
-- Name: departments departments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.departments
    ADD CONSTRAINT departments_pkey PRIMARY KEY (id);

--
-- Name: designations designations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.designations
    ADD CONSTRAINT designations_pkey PRIMARY KEY (id);

--
-- Name: disciplinary_cases disciplinary_cases_case_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.disciplinary_cases
    ADD CONSTRAINT disciplinary_cases_case_number_key UNIQUE (case_number);

--
-- Name: disciplinary_cases disciplinary_cases_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.disciplinary_cases
    ADD CONSTRAINT disciplinary_cases_pkey PRIMARY KEY (id);

--
-- Name: district_master district_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.district_master
    ADD CONSTRAINT district_master_pkey PRIMARY KEY (id);

--
-- Name: dpc_master dpc_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dpc_master
    ADD CONSTRAINT dpc_master_pkey PRIMARY KEY (id);

--
-- Name: employee_addresses employee_addresses_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_addresses
    ADD CONSTRAINT employee_addresses_pkey PRIMARY KEY (id);

--
-- Name: employee_apars employee_apars_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars
    ADD CONSTRAINT employee_apars_pkey PRIMARY KEY (id);

--
-- Name: employee_audit_logs employee_audit_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_audit_logs
    ADD CONSTRAINT employee_audit_logs_pkey PRIMARY KEY (id);

--
-- Name: employee_bank_accounts employee_bank_accounts_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_bank_accounts
    ADD CONSTRAINT employee_bank_accounts_pkey PRIMARY KEY (id);

--
-- Name: employee_cea_claims employee_cea_claims_claim_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_claim_no_key UNIQUE (claim_no);

--
-- Name: employee_cea_claims employee_cea_claims_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_pkey PRIMARY KEY (id);

--
-- Name: employee_dependents employee_dependents_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_dependents
    ADD CONSTRAINT employee_dependents_pkey PRIMARY KEY (id);

--
-- Name: employee_deputation_records employee_deputation_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_deputation_records
    ADD CONSTRAINT employee_deputation_records_pkey PRIMARY KEY (id);

--
-- Name: employee_documents employee_documents_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_documents
    ADD CONSTRAINT employee_documents_pkey PRIMARY KEY (id);

--
-- Name: employee_employment_categories employee_employment_categories_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_employment_categories
    ADD CONSTRAINT employee_employment_categories_employee_id_key UNIQUE (employee_id);

--
-- Name: employee_employment_categories employee_employment_categories_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_employment_categories
    ADD CONSTRAINT employee_employment_categories_pkey PRIMARY KEY (id);

--
-- Name: employee_family_details employee_family_details_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_family_details
    ADD CONSTRAINT employee_family_details_employee_id_key UNIQUE (employee_id);

--
-- Name: employee_family_details employee_family_details_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_family_details
    ADD CONSTRAINT employee_family_details_pkey PRIMARY KEY (id);

--
-- Name: employee_functional_role_assignment employee_functional_role_assignment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_functional_role_assignment
    ADD CONSTRAINT employee_functional_role_assignment_pkey PRIMARY KEY (assignment_id);

--
-- Name: employee_ida_arrear_breakups employee_ida_arrear_breakups_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_ida_arrear_breakups
    ADD CONSTRAINT employee_ida_arrear_breakups_pkey PRIMARY KEY (id);

--
-- Name: employee_incoming_fund_transfers employee_incoming_fund_transfers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_incoming_fund_transfers
    ADD CONSTRAINT employee_incoming_fund_transfers_pkey PRIMARY KEY (id);

--
-- Name: employee_incoming_fund_transfers employee_incoming_fund_transfers_transfer_reference_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_incoming_fund_transfers
    ADD CONSTRAINT employee_incoming_fund_transfers_transfer_reference_no_key UNIQUE (transfer_reference_no);

--
-- Name: employee_loans employee_loans_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_loans
    ADD CONSTRAINT employee_loans_pkey PRIMARY KEY (id);

--
-- Name: employee_movement_records employee_movement_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_pkey PRIMARY KEY (id);

--
-- Name: employee_nominees employee_nominees_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nominees
    ADD CONSTRAINT employee_nominees_pkey PRIMARY KEY (id);

--
-- Name: employee_nps_declarations employee_nps_declarations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nps_declarations
    ADD CONSTRAINT employee_nps_declarations_pkey PRIMARY KEY (id);

--
-- Name: employee_onboarding_drafts employee_onboarding_drafts_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_onboarding_drafts
    ADD CONSTRAINT employee_onboarding_drafts_pkey PRIMARY KEY (id);

--
-- Name: employee_past_service_records employee_past_service_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_past_service_records
    ADD CONSTRAINT employee_past_service_records_pkey PRIMARY KEY (id);

--
-- Name: employee_qualifications employee_qualifications_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_qualifications
    ADD CONSTRAINT employee_qualifications_pkey PRIMARY KEY (id);

--
-- Name: employee_quarter_allotments employee_quarter_allotments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_quarter_allotments
    ADD CONSTRAINT employee_quarter_allotments_pkey PRIMARY KEY (id);

--
-- Name: employee_recruitment_details employee_recruitment_details_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_recruitment_details
    ADD CONSTRAINT employee_recruitment_details_employee_id_key UNIQUE (employee_id);

--
-- Name: employee_recruitment_details employee_recruitment_details_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_recruitment_details
    ADD CONSTRAINT employee_recruitment_details_pkey PRIMARY KEY (id);

--
-- Name: employee_service_book employee_service_book_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_pkey PRIMARY KEY (id);

--
-- Name: employee_shift_schedule employee_shift_schedule_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_shift_schedule
    ADD CONSTRAINT employee_shift_schedule_pkey PRIMARY KEY (id);

--
-- Name: employee_social_profiles employee_social_profiles_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_social_profiles
    ADD CONSTRAINT employee_social_profiles_employee_id_key UNIQUE (employee_id);

--
-- Name: employee_social_profiles employee_social_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_social_profiles
    ADD CONSTRAINT employee_social_profiles_pkey PRIMARY KEY (id);

--
-- Name: employee_superannuation_details employee_superannuation_details_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_superannuation_details
    ADD CONSTRAINT employee_superannuation_details_employee_id_key UNIQUE (employee_id);

--
-- Name: employee_superannuation_details employee_superannuation_details_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_superannuation_details
    ADD CONSTRAINT employee_superannuation_details_pkey PRIMARY KEY (id);

--
-- Name: employee_suspension_nec employee_suspension_nec_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_nec
    ADD CONSTRAINT employee_suspension_nec_pkey PRIMARY KEY (id);

--
-- Name: employee_suspension_records employee_suspension_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_records
    ADD CONSTRAINT employee_suspension_records_pkey PRIMARY KEY (id);

--
-- Name: employee_tax_regimes employee_tax_regimes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_tax_regimes
    ADD CONSTRAINT employee_tax_regimes_pkey PRIMARY KEY (id);

--
-- Name: employee_vehicle_allotments employee_vehicle_allotments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_vehicle_allotments
    ADD CONSTRAINT employee_vehicle_allotments_pkey PRIMARY KEY (id);

--
-- Name: employees employees_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_pkey PRIMARY KEY (id);

--
-- Name: leave_applications excl_leave_applications_full_day_overlap; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT excl_leave_applications_full_day_overlap EXCLUDE USING gist (employee_id WITH =, period_range WITH &&) WHERE (((deleted_at IS NULL) AND ((status)::text = ANY ((ARRAY['PENDING_APPROVAL'::character varying, 'APPROVED'::character varying])::text[])) AND ((leave_session)::text = 'FULL_DAY'::text)));

--
-- Name: leave_applications excl_leave_applications_half_day_session_overlap; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT excl_leave_applications_half_day_session_overlap EXCLUDE USING gist (employee_id WITH =, period_range WITH &&, leave_session WITH =) WHERE (((deleted_at IS NULL) AND ((status)::text = ANY ((ARRAY['PENDING_APPROVAL'::character varying, 'APPROVED'::character varying])::text[])) AND ((leave_session)::text <> 'FULL_DAY'::text)));

--
-- Name: exit_clearance_items exit_clearance_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exit_clearance_items
    ADD CONSTRAINT exit_clearance_items_pkey PRIMARY KEY (id);

--
-- Name: exit_clearance_requests exit_clearance_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exit_clearance_requests
    ADD CONSTRAINT exit_clearance_requests_pkey PRIMARY KEY (id);

--
-- Name: functional_role_master functional_role_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.functional_role_master
    ADD CONSTRAINT functional_role_master_pkey PRIMARY KEY (role_id);

--
-- Name: grade_scale_master grade_scale_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.grade_scale_master
    ADD CONSTRAINT grade_scale_master_pkey PRIMARY KEY (id);

--
-- Name: holidays holidays_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.holidays
    ADD CONSTRAINT holidays_pkey PRIMARY KEY (id);

--
-- Name: hrms_payroll_cycle hrms_payroll_cycle_cycle_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hrms_payroll_cycle
    ADD CONSTRAINT hrms_payroll_cycle_cycle_code_key UNIQUE (cycle_code);

--
-- Name: hrms_payroll_cycle hrms_payroll_cycle_period_end_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hrms_payroll_cycle
    ADD CONSTRAINT hrms_payroll_cycle_period_end_key UNIQUE (period_end);

--
-- Name: hrms_payroll_cycle hrms_payroll_cycle_period_start_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hrms_payroll_cycle
    ADD CONSTRAINT hrms_payroll_cycle_period_start_key UNIQUE (period_start);

--
-- Name: hrms_payroll_cycle hrms_payroll_cycle_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.hrms_payroll_cycle
    ADD CONSTRAINT hrms_payroll_cycle_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_collection_batch jcieccs_collection_batch_payroll_run_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_batch
    ADD CONSTRAINT jcieccs_collection_batch_payroll_run_id_key UNIQUE (payroll_run_id);

--
-- Name: jcieccs_collection_batch jcieccs_collection_batch_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_batch
    ADD CONSTRAINT jcieccs_collection_batch_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_collection_detail jcieccs_collection_detail_batch_id_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail
    ADD CONSTRAINT jcieccs_collection_detail_batch_id_employee_id_key UNIQUE (batch_id, employee_id);

--
-- Name: jcieccs_collection_detail jcieccs_collection_detail_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail
    ADD CONSTRAINT jcieccs_collection_detail_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_lifecycle_event jcieccs_lifecycle_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_lifecycle_event
    ADD CONSTRAINT jcieccs_lifecycle_event_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_loan_interest_rate jcieccs_loan_interest_rate_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_interest_rate
    ADD CONSTRAINT jcieccs_loan_interest_rate_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_loan jcieccs_loan_loan_issue_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan
    ADD CONSTRAINT jcieccs_loan_loan_issue_id_key UNIQUE (loan_issue_id);

--
-- Name: jcieccs_loan jcieccs_loan_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan
    ADD CONSTRAINT jcieccs_loan_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_loan_product jcieccs_loan_product_loan_prefix_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_product
    ADD CONSTRAINT jcieccs_loan_product_loan_prefix_key UNIQUE (loan_prefix);

--
-- Name: jcieccs_loan_product jcieccs_loan_product_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_product
    ADD CONSTRAINT jcieccs_loan_product_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_loan_product jcieccs_loan_product_product_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_product
    ADD CONSTRAINT jcieccs_loan_product_product_code_key UNIQUE (product_code);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_loan_schedule jcieccs_loan_schedule_loan_id_installment_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_schedule
    ADD CONSTRAINT jcieccs_loan_schedule_loan_id_installment_no_key UNIQUE (loan_id, installment_no);

--
-- Name: jcieccs_loan_schedule jcieccs_loan_schedule_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_schedule
    ADD CONSTRAINT jcieccs_loan_schedule_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_member jcieccs_member_employee_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_member
    ADD CONSTRAINT jcieccs_member_employee_id_key UNIQUE (employee_id);

--
-- Name: jcieccs_member jcieccs_member_membership_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_member
    ADD CONSTRAINT jcieccs_member_membership_code_key UNIQUE (membership_code);

--
-- Name: jcieccs_member jcieccs_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_member
    ADD CONSTRAINT jcieccs_member_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_reconciliation jcieccs_reconciliation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_reconciliation
    ADD CONSTRAINT jcieccs_reconciliation_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_recovery_allocation jcieccs_recovery_allocation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery_allocation
    ADD CONSTRAINT jcieccs_recovery_allocation_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_recovery jcieccs_recovery_idempotency_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_idempotency_key_key UNIQUE (idempotency_key);

--
-- Name: jcieccs_recovery jcieccs_recovery_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_settlement jcieccs_settlement_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_settlement
    ADD CONSTRAINT jcieccs_settlement_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_staging_member jcieccs_staging_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_staging_member
    ADD CONSTRAINT jcieccs_staging_member_pkey PRIMARY KEY (id);

--
-- Name: jcieccs_thrift_transaction jcieccs_thrift_transaction_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_thrift_transaction
    ADD CONSTRAINT jcieccs_thrift_transaction_pkey PRIMARY KEY (id);

--
-- Name: late_condonation_batches late_condonation_batches_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_batches
    ADD CONSTRAINT late_condonation_batches_pkey PRIMARY KEY (id);

--
-- Name: late_condonation_cycles late_condonation_cycles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_pkey PRIMARY KEY (id);

--
-- Name: late_condonation_events late_condonation_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_events
    ADD CONSTRAINT late_condonation_events_pkey PRIMARY KEY (id);

--
-- Name: late_condonation_records late_condonation_records_penalty_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_penalty_ledger_entry_id_key UNIQUE (penalty_ledger_entry_id);

--
-- Name: late_condonation_records late_condonation_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_pkey PRIMARY KEY (id);

--
-- Name: late_condonation_records late_condonation_records_reversal_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_reversal_ledger_entry_id_key UNIQUE (reversal_ledger_entry_id);

--
-- Name: late_penalty_condonation_policy late_penalty_condonation_policy_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_condonation_policy
    ADD CONSTRAINT late_penalty_condonation_policy_pkey PRIMARY KEY (id);

--
-- Name: late_penalty_reversal_events late_penalty_reversal_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_events
    ADD CONSTRAINT late_penalty_reversal_events_pkey PRIMARY KEY (id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_pkey PRIMARY KEY (id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_reversal_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_reversal_ledger_entry_id_key UNIQUE (reversal_ledger_entry_id);

--
-- Name: leave_application_actions leave_application_actions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_actions
    ADD CONSTRAINT leave_application_actions_pkey PRIMARY KEY (id);

--
-- Name: leave_application_route_steps leave_application_route_steps_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_pkey PRIMARY KEY (id);

--
-- Name: leave_applications leave_applications_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_pkey PRIMARY KEY (id);

--
-- Name: leave_authority_post_assignments leave_authority_post_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_authority_post_assignments
    ADD CONSTRAINT leave_authority_post_assignments_pkey PRIMARY KEY (id);

--
-- Name: leave_balance_reconciliations leave_balance_reconciliations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT leave_balance_reconciliations_pkey PRIMARY KEY (id);

--
-- Name: leave_balances leave_balances_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balances
    ADD CONSTRAINT leave_balances_pkey PRIMARY KEY (id);

--
-- Name: leave_baseline_initialization leave_baseline_initialization_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_baseline_initialization
    ADD CONSTRAINT leave_baseline_initialization_pkey PRIMARY KEY (baseline_id);

--
-- Name: leave_encashment_application leave_encashment_application_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_pkey PRIMARY KEY (id);

--
-- Name: leave_encashment_application leave_encashment_application_reversal_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_reversal_ledger_entry_id_key UNIQUE (reversal_ledger_entry_id);

--
-- Name: leave_entitlement_balance leave_entitlement_balance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_entitlement_balance
    ADD CONSTRAINT leave_entitlement_balance_pkey PRIMARY KEY (id);

--
-- Name: leave_financial_events leave_financial_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_events
    ADD CONSTRAINT leave_financial_events_pkey PRIMARY KEY (id);

--
-- Name: leave_financial_revisions leave_financial_revisions_financial_event_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_financial_event_id_key UNIQUE (financial_event_id);

--
-- Name: leave_financial_revisions leave_financial_revisions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_pkey PRIMARY KEY (id);

--
-- Name: leave_ledger_entries leave_ledger_entries_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_pkey PRIMARY KEY (id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_pkey PRIMARY KEY (id);

--
-- Name: leave_link_officer_events leave_link_officer_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_events
    ADD CONSTRAINT leave_link_officer_events_pkey PRIMARY KEY (id);

--
-- Name: leave_sanction_rules leave_sanction_rules_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_pkey PRIMARY KEY (id);

--
-- Name: leave_type_cadre_eligibility leave_type_cadre_eligibility_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_type_cadre_eligibility
    ADD CONSTRAINT leave_type_cadre_eligibility_pkey PRIMARY KEY (leave_type_id, employment_category);

--
-- Name: leave_types leave_types_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_types
    ADD CONSTRAINT leave_types_pkey PRIMARY KEY (id);

--
-- Name: loan_repayments loan_repayments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.loan_repayments
    ADD CONSTRAINT loan_repayments_pkey PRIMARY KEY (id);

--
-- Name: loan_type_master loan_type_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.loan_type_master
    ADD CONSTRAINT loan_type_master_pkey PRIMARY KEY (id);

--
-- Name: medical_claim_items medical_claim_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claim_items
    ADD CONSTRAINT medical_claim_items_pkey PRIMARY KEY (id);

--
-- Name: medical_claims medical_claims_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claims
    ADD CONSTRAINT medical_claims_pkey PRIMARY KEY (id);

--
-- Name: mobile_punches mobile_punches_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.mobile_punches
    ADD CONSTRAINT mobile_punches_pkey PRIMARY KEY (id);

--
-- Name: movement_lpc_records movement_lpc_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records
    ADD CONSTRAINT movement_lpc_records_pkey PRIMARY KEY (id);

--
-- Name: movement_orders movement_orders_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_orders
    ADD CONSTRAINT movement_orders_pkey PRIMARY KEY (id);

--
-- Name: office_timing_config office_timing_config_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.office_timing_config
    ADD CONSTRAINT office_timing_config_pkey PRIMARY KEY (id);

--
-- Name: outsourced_deployments outsourced_deployments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_deployments
    ADD CONSTRAINT outsourced_deployments_pkey PRIMARY KEY (id);

--
-- Name: outsourced_salary_breakdown outsourced_salary_breakdown_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_salary_breakdown
    ADD CONSTRAINT outsourced_salary_breakdown_pkey PRIMARY KEY (id);

--
-- Name: password_credential_tokens password_credential_tokens_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credential_tokens
    ADD CONSTRAINT password_credential_tokens_pkey PRIMARY KEY (id);

--
-- Name: password_credentials password_credentials_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credentials
    ADD CONSTRAINT password_credentials_pkey PRIMARY KEY (id);

--
-- Name: password_credentials password_credentials_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credentials
    ADD CONSTRAINT password_credentials_user_id_key UNIQUE (user_id);

--
-- Name: pay_scale_master pay_scale_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pay_scale_master
    ADD CONSTRAINT pay_scale_master_pkey PRIMARY KEY (id);

--
-- Name: payroll_batches payroll_batches_batch_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_batches
    ADD CONSTRAINT payroll_batches_batch_no_key UNIQUE (batch_no);

--
-- Name: payroll_batches payroll_batches_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_batches
    ADD CONSTRAINT payroll_batches_pkey PRIMARY KEY (id);

--
-- Name: payroll_edit_logs payroll_edit_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs
    ADD CONSTRAINT payroll_edit_logs_pkey PRIMARY KEY (id);

--
-- Name: payroll_hra_rates payroll_hra_rates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_hra_rates
    ADD CONSTRAINT payroll_hra_rates_pkey PRIMARY KEY (id);

--
-- Name: payroll_monthly_adjustments payroll_monthly_adjustments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments
    ADD CONSTRAINT payroll_monthly_adjustments_pkey PRIMARY KEY (id);

--
-- Name: payroll_monthly_head_items payroll_monthly_head_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_head_items
    ADD CONSTRAINT payroll_monthly_head_items_pkey PRIMARY KEY (id);

--
-- Name: payroll_monthly_records payroll_monthly_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_records
    ADD CONSTRAINT payroll_monthly_records_pkey PRIMARY KEY (tran_id);

--
-- Name: payroll_monthly_statutory_items payroll_monthly_statutory_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_statutory_items
    ADD CONSTRAINT payroll_monthly_statutory_items_pkey PRIMARY KEY (id);

--
-- Name: payroll_movement_inputs payroll_movement_inputs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs
    ADD CONSTRAINT payroll_movement_inputs_pkey PRIMARY KEY (id);

--
-- Name: payroll_procurement_allowance_rates payroll_procurement_allowance_rates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_procurement_allowance_rates
    ADD CONSTRAINT payroll_procurement_allowance_rates_pkey PRIMARY KEY (id);

--
-- Name: payroll_ptax_slabs payroll_ptax_slabs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_ptax_slabs
    ADD CONSTRAINT payroll_ptax_slabs_pkey PRIMARY KEY (id);

--
-- Name: payroll_runs payroll_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_runs
    ADD CONSTRAINT payroll_runs_pkey PRIMARY KEY (id);

--
-- Name: payroll_salary_heads payroll_salary_heads_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_salary_heads
    ADD CONSTRAINT payroll_salary_heads_pkey PRIMARY KEY (head_count);

--
-- Name: payroll_salary_heads payroll_salary_heads_short_name_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_salary_heads
    ADD CONSTRAINT payroll_salary_heads_short_name_key UNIQUE (short_name);

--
-- Name: payroll_statutory_heads payroll_statutory_heads_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_statutory_heads
    ADD CONSTRAINT payroll_statutory_heads_pkey PRIMARY KEY (stat_head_count);

--
-- Name: payroll_statutory_heads payroll_statutory_heads_stat_head_short_name_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_statutory_heads
    ADD CONSTRAINT payroll_statutory_heads_stat_head_short_name_key UNIQUE (stat_head_short_name);

--
-- Name: payroll_statutory_parameters payroll_statutory_parameters_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_statutory_parameters
    ADD CONSTRAINT payroll_statutory_parameters_pkey PRIMARY KEY (id);

--
-- Name: payroll_tax_overrides payroll_tax_overrides_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_overrides
    ADD CONSTRAINT payroll_tax_overrides_pkey PRIMARY KEY (id);

--
-- Name: payroll_tax_slabs payroll_tax_slabs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_slabs
    ADD CONSTRAINT payroll_tax_slabs_pkey PRIMARY KEY (id);

--
-- Name: payroll_transport_allowance_rates payroll_transport_allowance_rates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_transport_allowance_rates
    ADD CONSTRAINT payroll_transport_allowance_rates_pkey PRIMARY KEY (id);

--
-- Name: payslip_items payslip_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslip_items
    ADD CONSTRAINT payslip_items_pkey PRIMARY KEY (id);

--
-- Name: payslips payslips_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslips
    ADD CONSTRAINT payslips_pkey PRIMARY KEY (id);

--
-- Name: permissions permissions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permissions
    ADD CONSTRAINT permissions_pkey PRIMARY KEY (code);

--
-- Name: pf_diversions pf_diversions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pf_diversions
    ADD CONSTRAINT pf_diversions_pkey PRIMARY KEY (id);

--
-- Name: post_incumbency post_incumbency_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_incumbency
    ADD CONSTRAINT post_incumbency_pkey PRIMARY KEY (id);

--
-- Name: post_master post_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_pkey PRIMARY KEY (id);

--
-- Name: registered_devices registered_devices_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.registered_devices
    ADD CONSTRAINT registered_devices_pkey PRIMARY KEY (id);

--
-- Name: regular_pay_fixations regular_pay_fixations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.regular_pay_fixations
    ADD CONSTRAINT regular_pay_fixations_pkey PRIMARY KEY (id);

--
-- Name: ro_master ro_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ro_master
    ADD CONSTRAINT ro_master_pkey PRIMARY KEY (id);

--
-- Name: role_permissions role_permissions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permissions
    ADD CONSTRAINT role_permissions_pkey PRIMARY KEY (role_code, permission_code);

--
-- Name: roles roles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.roles
    ADD CONSTRAINT roles_pkey PRIMARY KEY (code);

--
-- Name: salary_head_master salary_head_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.salary_head_master
    ADD CONSTRAINT salary_head_master_pkey PRIMARY KEY (id);

--
-- Name: shift_master shift_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.shift_master
    ADD CONSTRAINT shift_master_pkey PRIMARY KEY (id);

--
-- Name: staging_legacy_leave_balances staging_legacy_leave_balances_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_leave_balances
    ADD CONSTRAINT staging_legacy_leave_balances_pkey PRIMARY KEY (id);

--
-- Name: staging_legacy_loan_transactions staging_legacy_loan_transactions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_loan_transactions
    ADD CONSTRAINT staging_legacy_loan_transactions_pkey PRIMARY KEY (id);

--
-- Name: staging_legacy_loans staging_legacy_loans_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_loans
    ADD CONSTRAINT staging_legacy_loans_pkey PRIMARY KEY (id);

--
-- Name: staging_legacy_salary_heads staging_legacy_salary_heads_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_salary_heads
    ADD CONSTRAINT staging_legacy_salary_heads_pkey PRIMARY KEY (id);

--
-- Name: staging_legacy_salary_months staging_legacy_salary_months_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_salary_months
    ADD CONSTRAINT staging_legacy_salary_months_pkey PRIMARY KEY (id);

--
-- Name: staging_legacy_service_book staging_legacy_service_book_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_service_book
    ADD CONSTRAINT staging_legacy_service_book_pkey PRIMARY KEY (id);

--
-- Name: state_master state_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.state_master
    ADD CONSTRAINT state_master_pkey PRIMARY KEY (id);

--
-- Name: station_leave_requests station_leave_requests_linked_leave_application_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_linked_leave_application_id_key UNIQUE (linked_leave_application_id);

--
-- Name: station_leave_requests station_leave_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_pkey PRIMARY KEY (id);

--
-- Name: statutory_leave_accrual_results statutory_leave_accrual_results_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results
    ADD CONSTRAINT statutory_leave_accrual_results_pkey PRIMARY KEY (id);

--
-- Name: statutory_leave_accrual_runs statutory_leave_accrual_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_runs
    ADD CONSTRAINT statutory_leave_accrual_runs_pkey PRIMARY KEY (id);

--
-- Name: statutory_leave_reconciliation_runs statutory_leave_reconciliation_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_reconciliation_runs
    ADD CONSTRAINT statutory_leave_reconciliation_runs_pkey PRIMARY KEY (id);

--
-- Name: statutory_roles statutory_roles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_roles
    ADD CONSTRAINT statutory_roles_pkey PRIMARY KEY (id);

--
-- Name: supplementary_disbursements supplementary_disbursements_idempotency_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_idempotency_key_key UNIQUE (idempotency_key);

--
-- Name: supplementary_disbursements supplementary_disbursements_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_pkey PRIMARY KEY (id);

--
-- Name: tada_claims tada_claims_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_claims
    ADD CONSTRAINT tada_claims_pkey PRIMARY KEY (id);

--
-- Name: tada_rate_master tada_rate_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_rate_master
    ADD CONSTRAINT tada_rate_master_pkey PRIMARY KEY (id);

--
-- Name: terminal_leave_verification_certificates terminal_leave_verification_certificates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_leave_verification_certificates
    ADD CONSTRAINT terminal_leave_verification_certificates_pkey PRIMARY KEY (id);

--
-- Name: terminal_settlement_beneficiaries terminal_settlement_beneficiaries_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlement_beneficiaries
    ADD CONSTRAINT terminal_settlement_beneficiaries_pkey PRIMARY KEY (id);

--
-- Name: terminal_settlements terminal_settlements_el_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_el_ledger_entry_id_key UNIQUE (el_ledger_entry_id);

--
-- Name: terminal_settlements terminal_settlements_hpl_ledger_entry_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_hpl_ledger_entry_id_key UNIQUE (hpl_ledger_entry_id);

--
-- Name: terminal_settlements terminal_settlements_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_pkey PRIMARY KEY (id);

--
-- Name: tour_requests tour_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tour_requests
    ADD CONSTRAINT tour_requests_pkey PRIMARY KEY (id);

--
-- Name: attendance_payroll_cutoff uq_attendance_payroll_cutoff_month_year; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_payroll_cutoff
    ADD CONSTRAINT uq_attendance_payroll_cutoff_month_year UNIQUE (cutoff_month, cutoff_year);

--
-- Name: employee_cea_claims uq_cea_child_academic_type; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT uq_cea_child_academic_type UNIQUE (dependent_id, academic_year, claim_type);

--
-- Name: late_penalty_condonation_policy uq_condonation_policy_effective; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_condonation_policy
    ADD CONSTRAINT uq_condonation_policy_effective UNIQUE (effective_from);

--
-- Name: cpf_balance_ledgers uq_cpf_balance_ledgers_employee_id; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_balance_ledgers
    ADD CONSTRAINT uq_cpf_balance_ledgers_employee_id UNIQUE (employee_id);

--
-- Name: cpf_loan_batch_recovery uq_cpf_loan_batch_recovery; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_batch_recovery
    ADD CONSTRAINT uq_cpf_loan_batch_recovery UNIQUE (loan_id, payroll_batch_id, recovery_phase);

--
-- Name: cpf_loan_settlement_transactions uq_cpf_loan_settlement_loan_instrument; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions
    ADD CONSTRAINT uq_cpf_loan_settlement_loan_instrument UNIQUE (loan_id, instrument_or_challan_no);

--
-- Name: da_projection_employees uq_da_batch_emp; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_employees
    ADD CONSTRAINT uq_da_batch_emp UNIQUE (batch_id, employee_id);

--
-- Name: da_projection_monthly_breakups uq_da_emp_month; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_monthly_breakups
    ADD CONSTRAINT uq_da_emp_month UNIQUE (batch_id, employee_id, sal_month, sal_year);

--
-- Name: daily_attendance uq_daily_attendance_employee_date; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_attendance
    ADD CONSTRAINT uq_daily_attendance_employee_date UNIQUE (employee_id, attendance_date);

--
-- Name: departments uq_departments_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.departments
    ADD CONSTRAINT uq_departments_code UNIQUE (code);

--
-- Name: designations uq_designations_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.designations
    ADD CONSTRAINT uq_designations_code UNIQUE (code);

--
-- Name: dpc_master uq_dpc_master_dpc_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dpc_master
    ADD CONSTRAINT uq_dpc_master_dpc_code UNIQUE (dpc_code);

--
-- Name: employee_addresses uq_emp_address_type; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_addresses
    ADD CONSTRAINT uq_emp_address_type UNIQUE (employee_id, address_type);

--
-- Name: employee_tax_regimes uq_emp_fy_regime; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_tax_regimes
    ADD CONSTRAINT uq_emp_fy_regime UNIQUE (employee_id, financial_year);

--
-- Name: payroll_tax_overrides uq_emp_month_override; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_overrides
    ADD CONSTRAINT uq_emp_month_override UNIQUE (employee_id, payroll_year, payroll_month);

--
-- Name: employee_nps_declarations uq_emp_nps_fy; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nps_declarations
    ADD CONSTRAINT uq_emp_nps_fy UNIQUE (employee_id, financial_year);

--
-- Name: employee_ida_arrear_breakups uq_emp_retro_history; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_ida_arrear_breakups
    ADD CONSTRAINT uq_emp_retro_history UNIQUE (employee_id, da_rate_history_id, retro_month, retro_year);

--
-- Name: employee_movement_records uq_employee_movement_records_joining_report_no; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT uq_employee_movement_records_joining_report_no UNIQUE (joining_report_no);

--
-- Name: functional_role_master uq_functional_role_master_role_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.functional_role_master
    ADD CONSTRAINT uq_functional_role_master_role_code UNIQUE (role_code);

--
-- Name: grade_scale_master uq_grade_scale_master_hierarchy_level; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.grade_scale_master
    ADD CONSTRAINT uq_grade_scale_master_hierarchy_level UNIQUE (hierarchy_level);

--
-- Name: grade_scale_master uq_grade_scale_master_scale_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.grade_scale_master
    ADD CONSTRAINT uq_grade_scale_master_scale_code UNIQUE (scale_code);

--
-- Name: payroll_hra_rates uq_hra_rate_city_date; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_hra_rates
    ADD CONSTRAINT uq_hra_rate_city_date UNIQUE (city_class, effective_from);

--
-- Name: jcieccs_settlement uq_jcieccs_settlement_member; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_settlement
    ADD CONSTRAINT uq_jcieccs_settlement_member UNIQUE (member_id);

--
-- Name: late_condonation_batches uq_lcb_authority; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_batches
    ADD CONSTRAINT uq_lcb_authority UNIQUE (cycle_id, authority_type, authority_employee_id);

--
-- Name: late_condonation_cycles uq_lcc_dates; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT uq_lcc_dates UNIQUE (period_start, period_end);

--
-- Name: late_condonation_cycles uq_lcc_period; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT uq_lcc_period UNIQUE (payroll_year, payroll_month);

--
-- Name: leave_authority_post_assignments uq_leave_authority_post_version; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_authority_post_assignments
    ADD CONSTRAINT uq_leave_authority_post_version UNIQUE (authority_role_id, post_id, effective_from);

--
-- Name: leave_balances uq_leave_balances_employee_type_year; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balances
    ADD CONSTRAINT uq_leave_balances_employee_type_year UNIQUE (employee_id, leave_type_id, year);

--
-- Name: leave_entitlement_balance uq_leave_entitlement_balance_employee_type_year; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_entitlement_balance
    ADD CONSTRAINT uq_leave_entitlement_balance_employee_type_year UNIQUE (employee_id, leave_type_id, year);

--
-- Name: leave_financial_revisions uq_leave_financial_revision_identity; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT uq_leave_financial_revision_identity UNIQUE (source_type, source_id, arrear_type, revision_ref);

--
-- Name: leave_balance_reconciliations uq_leave_reconciliation_employee_type_year; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT uq_leave_reconciliation_employee_type_year UNIQUE (employee_id, leave_type_id, balance_year);

--
-- Name: leave_application_route_steps uq_leave_route_leave_sequence; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT uq_leave_route_leave_sequence UNIQUE (leave_application_id, sequence_no);

--
-- Name: leave_application_route_steps uq_leave_route_station_sequence; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT uq_leave_route_station_sequence UNIQUE (station_leave_request_id, sequence_no);

--
-- Name: leave_sanction_rules uq_leave_sanction_rule_version; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT uq_leave_sanction_rule_version UNIQUE (rule_code, version);

--
-- Name: movement_lpc_records uq_movement_lpc_records_lpc_number; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records
    ADD CONSTRAINT uq_movement_lpc_records_lpc_number UNIQUE (lpc_number);

--
-- Name: movement_lpc_records uq_movement_lpc_records_movement_id; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records
    ADD CONSTRAINT uq_movement_lpc_records_movement_id UNIQUE (movement_id);

--
-- Name: movement_orders uq_movement_orders_ref_no; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_orders
    ADD CONSTRAINT uq_movement_orders_ref_no UNIQUE (order_ref_no);

--
-- Name: pay_scale_master uq_pay_scale_desig_pattern_min; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pay_scale_master
    ADD CONSTRAINT uq_pay_scale_desig_pattern_min UNIQUE (designation_code, scale_type, minimum_basic);

--
-- Name: pay_scale_master uq_pay_scale_master_desig_pattern_min; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pay_scale_master
    ADD CONSTRAINT uq_pay_scale_master_desig_pattern_min UNIQUE (designation_code, scale_type, minimum_basic);

--
-- Name: payroll_batches uq_payroll_batch_month_year; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_batches
    ADD CONSTRAINT uq_payroll_batch_month_year UNIQUE (sal_month, sal_year);

--
-- Name: payroll_monthly_adjustments uq_payroll_emp_batch_head; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments
    ADD CONSTRAINT uq_payroll_emp_batch_head UNIQUE (batch_id, employee_id, head_count);

--
-- Name: payroll_movement_inputs uq_payroll_movement_inputs_movement_month; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs
    ADD CONSTRAINT uq_payroll_movement_inputs_movement_month UNIQUE (movement_id, pay_month, pay_year);

--
-- Name: payroll_statutory_parameters uq_payroll_param_key_date; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_statutory_parameters
    ADD CONSTRAINT uq_payroll_param_key_date UNIQUE (param_key, effective_from);

--
-- Name: payroll_monthly_records uq_payroll_record_batch_emp; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_records
    ADD CONSTRAINT uq_payroll_record_batch_emp UNIQUE (batch_id, employee_id);

--
-- Name: payroll_runs uq_payroll_runs_cycle; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_runs
    ADD CONSTRAINT uq_payroll_runs_cycle UNIQUE (cycle_year, cycle_month);

--
-- Name: payroll_monthly_head_items uq_payroll_tran_sal_head; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_head_items
    ADD CONSTRAINT uq_payroll_tran_sal_head UNIQUE (tran_id, head_count);

--
-- Name: payroll_monthly_statutory_items uq_payroll_tran_stat_head; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_statutory_items
    ADD CONSTRAINT uq_payroll_tran_stat_head UNIQUE (tran_id, stat_head_count);

--
-- Name: payslips uq_payslips_run_employee; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslips
    ADD CONSTRAINT uq_payslips_run_employee UNIQUE (payroll_run_id, employee_id);

--
-- Name: payroll_procurement_allowance_rates uq_procurement_designation_date; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_procurement_allowance_rates
    ADD CONSTRAINT uq_procurement_designation_date UNIQUE (designation_id, effective_from);

--
-- Name: payroll_ptax_slabs uq_ptax_state_slab; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_ptax_slabs
    ADD CONSTRAINT uq_ptax_state_slab UNIQUE (state_code, slab_min, effective_from);

--
-- Name: ro_master uq_ro_master_ro_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ro_master
    ADD CONSTRAINT uq_ro_master_ro_code UNIQUE (ro_code);

--
-- Name: cpf_rule_head_eligibility uq_rule_head; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_head_eligibility
    ADD CONSTRAINT uq_rule_head UNIQUE (detail_id, head_id);

--
-- Name: state_master uq_state_master_state_code; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.state_master
    ADD CONSTRAINT uq_state_master_state_code UNIQUE (state_code);

--
-- Name: statutory_leave_accrual_results uq_statutory_accrual_employee_cycle; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results
    ADD CONSTRAINT uq_statutory_accrual_employee_cycle UNIQUE (employee_id, leave_type_id, cycle_year, half_year);

--
-- Name: statutory_leave_accrual_runs uq_statutory_accrual_run; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_runs
    ADD CONSTRAINT uq_statutory_accrual_run UNIQUE (leave_type_id, cycle_year, half_year);

--
-- Name: statutory_leave_reconciliation_runs uq_statutory_reconciliation_cycle; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_reconciliation_runs
    ADD CONSTRAINT uq_statutory_reconciliation_cycle UNIQUE (employee_id, leave_type_id, cycle_year, half_year);

--
-- Name: employee_suspension_nec uq_suspension_nec_month; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_nec
    ADD CONSTRAINT uq_suspension_nec_month UNIQUE (suspension_id, sal_month, sal_year);

--
-- Name: payroll_tax_slabs uq_tax_slab_entry; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_slabs
    ADD CONSTRAINT uq_tax_slab_entry UNIQUE (financial_year, regime, slab_min);

--
-- Name: payroll_transport_allowance_rates uq_transport_allowance_rate; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_transport_allowance_rates
    ADD CONSTRAINT uq_transport_allowance_rate UNIQUE (grade_scale_id, city_class, effective_from);

--
-- Name: user_invitations user_invitations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitations
    ADD CONSTRAINT user_invitations_pkey PRIMARY KEY (id);

--
-- Name: user_role_assignments user_role_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role_assignments
    ADD CONSTRAINT user_role_assignments_pkey PRIMARY KEY (id);

--
-- Name: vendor_master vendor_master_gstin_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_master
    ADD CONSTRAINT vendor_master_gstin_key UNIQUE (gstin);

--
-- Name: vendor_master vendor_master_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_master
    ADD CONSTRAINT vendor_master_pkey PRIMARY KEY (id);

--
-- Name: vendor_master vendor_master_vendor_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vendor_master
    ADD CONSTRAINT vendor_master_vendor_code_key UNIQUE (vendor_code);

--
-- Name: idx_audit_entity; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_audit_entity ON public.audit_logs USING btree (entity_name, entity_id);

--
-- Name: idx_cea_claims_payroll_pickup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cea_claims_payroll_pickup ON public.employee_cea_claims USING btree (employee_id, is_payroll_processed) WHERE ((is_payroll_processed = false) AND ((claim_status)::text = 'BILL_PASSED'::text));

--
-- Name: idx_cea_claims_payroll_run; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cea_claims_payroll_run ON public.employee_cea_claims USING btree (payroll_run_id) WHERE (payroll_run_id IS NOT NULL);

--
-- Name: idx_contractual_engagements_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_contractual_engagements_employee_id ON public.contractual_engagements USING btree (employee_id);

--
-- Name: idx_cpf_dispute_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_dispute_employee ON public.cpf_transaction_disputes USING btree (employee_id);

--
-- Name: idx_cpf_dispute_employee_category_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_dispute_employee_category_status ON public.cpf_transaction_disputes USING btree (employee_id, dispute_category, status);

--
-- Name: idx_cpf_dispute_employee_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_dispute_employee_status ON public.cpf_transaction_disputes USING btree (employee_id, status);

--
-- Name: idx_cpf_dispute_ledger_txn; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_dispute_ledger_txn ON public.cpf_transaction_disputes USING btree (cpf_ledger_transaction_id);

--
-- Name: idx_cpf_dispute_raised_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_dispute_raised_at ON public.cpf_transaction_disputes USING btree (raised_at);

--
-- Name: idx_cpf_dispute_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_dispute_status ON public.cpf_transaction_disputes USING btree (status);

--
-- Name: idx_cpf_ledger_interest_run; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_ledger_interest_run ON public.cpf_trust_member_ledger_entries USING btree (interest_run_id) WHERE (interest_run_id IS NOT NULL);

--
-- Name: idx_cpf_ledger_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_ledger_lookup ON public.cpf_trust_member_ledger_entries USING btree (employee_id, fin_year, value_date);

--
-- Name: idx_cpf_ledger_run; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_ledger_run ON public.cpf_trust_member_ledger_entries USING btree (payroll_run_id) WHERE (payroll_run_id IS NOT NULL);

--
-- Name: idx_cpf_loan_batch_recovery_loan; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_loan_batch_recovery_loan ON public.cpf_loan_batch_recovery USING btree (loan_id);

--
-- Name: idx_cpf_loan_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_loan_emp ON public.cpf_loan_applications USING btree (employee_id, status);

--
-- Name: idx_cpf_rule_version_unique_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_cpf_rule_version_unique_active ON public.cpf_withdrawal_rule_version USING btree (purpose_id, effective_from) WHERE (status = 'APPROVED'::public.cpf_rule_status);

--
-- Name: idx_cpf_settlement_loan; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_settlement_loan ON public.cpf_loan_settlement_transactions USING btree (loan_id, employee_id);

--
-- Name: idx_cpf_stat_rates_fy; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_cpf_stat_rates_fy ON public.cpf_statutory_interest_rates USING btree (fin_year, is_active);

--
-- Name: idx_dependents_emp_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_dependents_emp_id ON public.employee_dependents USING btree (employee_id) WHERE (deleted_at IS NULL);

--
-- Name: idx_deputation_emp_active; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_deputation_emp_active ON public.employee_deputation_records USING btree (employee_id, status) WHERE ((status)::text = 'ACTIVE'::text);

--
-- Name: idx_designations_code; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_designations_code ON public.designations USING btree (code);

--
-- Name: idx_designations_department_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_designations_department_id ON public.designations USING btree (department_id);

--
-- Name: idx_district_master_state_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_district_master_state_id ON public.district_master USING btree (state_id);

--
-- Name: idx_emp_addresses_emp_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_addresses_emp_id ON public.employee_addresses USING btree (employee_id);

--
-- Name: idx_emp_category; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_category ON public.employee_employment_categories USING btree (employment_category);

--
-- Name: idx_emp_employment_categories_scale_code; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_employment_categories_scale_code ON public.employee_employment_categories USING btree (scale_code);

--
-- Name: idx_emp_ida_arrear_run; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_ida_arrear_run ON public.employee_ida_arrear_breakups USING btree (payroll_run_id, employee_id);

--
-- Name: idx_emp_past_service; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_past_service ON public.employee_past_service_records USING btree (employee_id) WHERE (deleted_at IS NULL);

--
-- Name: idx_emp_qualifications; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_qualifications ON public.employee_qualifications USING btree (employee_id) WHERE (deleted_at IS NULL);

--
-- Name: idx_emp_tax_regime; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_tax_regime ON public.employee_tax_regimes USING btree (employee_id, financial_year);

--
-- Name: idx_emp_vendor_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_emp_vendor_id ON public.employee_employment_categories USING btree (vendor_id);

--
-- Name: idx_employee_docs; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_employee_docs ON public.employee_documents USING btree (employee_id, document_category);

--
-- Name: idx_employees_dob; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_employees_dob ON public.employees USING btree (date_of_birth);

--
-- Name: idx_employees_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_employees_status ON public.employees USING btree (status) WHERE (deleted_at IS NULL);

--
-- Name: idx_encashment_da_arrears; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_encashment_da_arrears ON public.leave_encashment_application USING btree (employee_id, is_payroll_processed) WHERE (((application_type)::text = 'DA_ARREAR'::text) AND (is_payroll_processed = false));

--
-- Name: idx_exit_clearance_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_exit_clearance_emp ON public.exit_clearance_requests USING btree (employee_id);

--
-- Name: idx_exit_clearance_items_req; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_exit_clearance_items_req ON public.exit_clearance_items USING btree (clearance_request_id);

--
-- Name: idx_exit_clearance_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_exit_clearance_status ON public.exit_clearance_requests USING btree (status);

--
-- Name: idx_hra_rates_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_hra_rates_lookup ON public.payroll_hra_rates USING btree (city_class, effective_from);

--
-- Name: idx_hrms_cycle_dates; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_hrms_cycle_dates ON public.hrms_payroll_cycle USING btree (period_start, period_end);

--
-- Name: idx_inc_transfer_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_inc_transfer_emp ON public.employee_incoming_fund_transfers USING btree (employee_id, status);

--
-- Name: idx_incumbency_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_incumbency_emp ON public.post_incumbency USING btree (employee_id, is_active);

--
-- Name: idx_incumbency_post; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_incumbency_post ON public.post_incumbency USING btree (post_id, is_active);

--
-- Name: idx_jcieccs_batch_cycle; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_batch_cycle ON public.jcieccs_collection_batch USING btree (cycle_id);

--
-- Name: idx_jcieccs_detail_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_detail_batch ON public.jcieccs_collection_detail USING btree (batch_id, debit_status);

--
-- Name: idx_jcieccs_lifecycle_event_entity; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_lifecycle_event_entity ON public.jcieccs_lifecycle_event USING btree (entity_type, entity_id, event_date);

--
-- Name: idx_jcieccs_loan_mem; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_loan_mem ON public.jcieccs_loan USING btree (member_id, status);

--
-- Name: idx_jcieccs_mem_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_mem_emp ON public.jcieccs_member USING btree (employee_id);

--
-- Name: idx_jcieccs_recon_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_recon_batch ON public.jcieccs_reconciliation USING btree (collection_batch_id);

--
-- Name: idx_jcieccs_recon_member; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_recon_member ON public.jcieccs_reconciliation USING btree (member_id);

--
-- Name: idx_jcieccs_recon_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_recon_status ON public.jcieccs_reconciliation USING btree (status) WHERE (resolved = false);

--
-- Name: idx_jcieccs_recovery_alloc_recovery; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_recovery_alloc_recovery ON public.jcieccs_recovery_allocation USING btree (recovery_id);

--
-- Name: idx_jcieccs_recovery_loan; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_recovery_loan ON public.jcieccs_recovery USING btree (loan_id);

--
-- Name: idx_jcieccs_recovery_member; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_recovery_member ON public.jcieccs_recovery USING btree (member_id);

--
-- Name: idx_jcieccs_rep_loan; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_rep_loan ON public.jcieccs_loan_repayment USING btree (loan_id, cycle_id);

--
-- Name: idx_jcieccs_sched_cycle; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_sched_cycle ON public.jcieccs_loan_schedule USING btree (cycle_id, status);

--
-- Name: idx_jcieccs_settlement_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_settlement_employee ON public.jcieccs_settlement USING btree (employee_id);

--
-- Name: idx_jcieccs_staging_member_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_staging_member_status ON public.jcieccs_staging_member USING btree (status);

--
-- Name: idx_jcieccs_thrift_mem; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_jcieccs_thrift_mem ON public.jcieccs_thrift_transaction USING btree (member_id, transaction_date);

--
-- Name: idx_nominees_emp_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_nominees_emp_id ON public.employee_nominees USING btree (employee_id);

--
-- Name: idx_outsourced_deployments_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_outsourced_deployments_employee_id ON public.outsourced_deployments USING btree (employee_id);

--
-- Name: idx_outsourced_salary_breakdown_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_outsourced_salary_breakdown_employee_id ON public.outsourced_salary_breakdown USING btree (employee_id);

--
-- Name: idx_password_credential_tokens_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_password_credential_tokens_user ON public.password_credential_tokens USING btree (user_id, purpose);

--
-- Name: idx_pay_scale_designation_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_pay_scale_designation_id ON public.pay_scale_master USING btree (designation_id);

--
-- Name: idx_payroll_edit_logs_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_payroll_edit_logs_batch ON public.payroll_edit_logs USING btree (batch_id);

--
-- Name: idx_payroll_edit_logs_tran; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_payroll_edit_logs_tran ON public.payroll_edit_logs USING btree (tran_id);

--
-- Name: idx_payroll_param_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_payroll_param_lookup ON public.payroll_statutory_parameters USING btree (param_key, effective_from);

--
-- Name: idx_payroll_statutory_items_tran; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_payroll_statutory_items_tran ON public.payroll_monthly_statutory_items USING btree (tran_id);

--
-- Name: idx_post_master_vacancy; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_post_master_vacancy ON public.post_master USING btree (vacancy_status) WHERE (deleted_at IS NULL);

--
-- Name: idx_proc_allow_desig; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_proc_allow_desig ON public.payroll_procurement_allowance_rates USING btree (designation_id);

--
-- Name: idx_ptax_state_slab; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_ptax_state_slab ON public.payroll_ptax_slabs USING btree (state_code, slab_min);

--
-- Name: idx_quarter_emp_dates; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_quarter_emp_dates ON public.employee_quarter_allotments USING btree (employee_id, allotted_from, vacated_on);

--
-- Name: idx_quarter_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_quarter_status ON public.employee_quarter_allotments USING btree (status);

--
-- Name: idx_registered_devices_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_registered_devices_employee_id ON public.registered_devices USING btree (employee_id);

--
-- Name: idx_registered_devices_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_registered_devices_status ON public.registered_devices USING btree (status);

--
-- Name: idx_regular_pay_fixations_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_regular_pay_fixations_employee_id ON public.regular_pay_fixations USING btree (employee_id);

--
-- Name: idx_service_book_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_service_book_emp ON public.employee_service_book USING btree (employee_id, event_date);

--
-- Name: idx_station_leave_employee_dates; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_station_leave_employee_dates ON public.station_leave_requests USING btree (employee_id, departure_at, return_at) WHERE (deleted_at IS NULL);

--
-- Name: idx_station_leave_reporting_authority; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_station_leave_reporting_authority ON public.station_leave_requests USING btree (reporting_authority_id, status) WHERE (deleted_at IS NULL);

--
-- Name: idx_suspension_emp_active; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_suspension_emp_active ON public.employee_suspension_records USING btree (employee_id, status) WHERE ((status)::text = 'UNDER_SUSPENSION'::text);

--
-- Name: idx_suspension_nec_gate; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_suspension_nec_gate ON public.employee_suspension_nec USING btree (employee_id, sal_month, sal_year, is_verified);

--
-- Name: idx_tax_override_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_tax_override_lookup ON public.payroll_tax_overrides USING btree (employee_id, financial_year, payroll_year, payroll_month);

--
-- Name: idx_tax_slabs_lookup; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_tax_slabs_lookup ON public.payroll_tax_slabs USING btree (financial_year, regime, slab_min);

--
-- Name: idx_terminal_beneficiaries_settlement; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_terminal_beneficiaries_settlement ON public.terminal_settlement_beneficiaries USING btree (settlement_id);

--
-- Name: idx_terminal_settlements_emp; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_terminal_settlements_emp ON public.terminal_settlements USING btree (employee_id);

--
-- Name: idx_uq_current_contractual_engagement; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_uq_current_contractual_engagement ON public.contractual_engagements USING btree (employee_id) WHERE (is_current = true);

--
-- Name: idx_uq_current_outsourced_deployment; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_uq_current_outsourced_deployment ON public.outsourced_deployments USING btree (employee_id) WHERE (is_current = true);

--
-- Name: idx_uq_current_regular_fixation; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX idx_uq_current_regular_fixation ON public.regular_pay_fixations USING btree (employee_id) WHERE (is_current = true);

--
-- Name: idx_user_invitations_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_invitations_user ON public.user_invitations USING btree (user_id);

--
-- Name: idx_user_role_assignments_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_user_role_assignments_user ON public.user_role_assignments USING btree (user_id);

--
-- Name: idx_vehicle_emp_dates; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vehicle_emp_dates ON public.employee_vehicle_allotments USING btree (employee_id, allotted_from, surrendered_on);

--
-- Name: idx_vehicle_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vehicle_status ON public.employee_vehicle_allotments USING btree (status);

--
-- Name: idx_vendor_active; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX idx_vendor_active ON public.vendor_master USING btree (is_active) WHERE (deleted_at IS NULL);

--
-- Name: ix_attendance_regularization_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_attendance_regularization_employee_id ON public.attendance_regularization_applications USING btree (employee_id);

--
-- Name: ix_audit_logs_entity; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audit_logs_entity ON public.audit_logs USING btree (entity_name, entity_id);

--
-- Name: ix_commuted_evidence_application; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_commuted_evidence_application ON public.commuted_leave_evidence_events USING btree (leave_application_id, id);

--
-- Name: ix_da_rate_history_scale_type_effective_from; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_da_rate_history_scale_type_effective_from ON public.da_rate_history USING btree (scale_type, effective_from);

--
-- Name: ix_daily_attendance_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_daily_attendance_employee_id ON public.daily_attendance USING btree (employee_id);

--
-- Name: ix_disciplinary_cases_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_disciplinary_cases_employee_id ON public.disciplinary_cases USING btree (employee_id);

--
-- Name: ix_dpc_master_ro_code; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_dpc_master_ro_code ON public.dpc_master USING btree (ro_code);

--
-- Name: ix_efra_employee_active; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_efra_employee_active ON public.employee_functional_role_assignment USING btree (employee_id, is_active);

--
-- Name: ix_efra_role_active_dept_office; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_efra_role_active_dept_office ON public.employee_functional_role_assignment USING btree (role_id, is_active, department_id, office_id);

--
-- Name: ix_employee_apars_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_apars_employee_id ON public.employee_apars USING btree (employee_id);

--
-- Name: ix_employee_audit_action; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_audit_action ON public.employee_audit_logs USING btree (action);

--
-- Name: ix_employee_audit_created_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_audit_created_at ON public.employee_audit_logs USING btree (created_at DESC);

--
-- Name: ix_employee_audit_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_audit_employee_id ON public.employee_audit_logs USING btree (employee_id);

--
-- Name: ix_employee_dependents_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_dependents_employee_id ON public.employee_dependents USING btree (employee_id);

--
-- Name: ix_employee_loans_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_loans_employee_id ON public.employee_loans USING btree (employee_id);

--
-- Name: ix_employee_movement_records_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_movement_records_employee_id ON public.employee_movement_records USING btree (employee_id);

--
-- Name: ix_employee_movement_records_joining_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_movement_records_joining_status ON public.employee_movement_records USING btree (joining_status);

--
-- Name: ix_employee_movement_records_movement_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_movement_records_movement_status ON public.employee_movement_records USING btree (movement_status);

--
-- Name: ix_employee_movement_records_order_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_movement_records_order_id ON public.employee_movement_records USING btree (order_id);

--
-- Name: ix_employee_nominees_dependent_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_nominees_dependent_id ON public.employee_nominees USING btree (dependent_id);

--
-- Name: ix_employee_nominees_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_nominees_employee_id ON public.employee_nominees USING btree (employee_id);

--
-- Name: ix_employee_service_book_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_service_book_employee_id ON public.employee_service_book USING btree (employee_id);

--
-- Name: ix_employee_service_book_event_date; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employee_service_book_event_date ON public.employee_service_book USING btree (event_date);

--
-- Name: ix_employees_department_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employees_department_id ON public.employees USING btree (department_id);

--
-- Name: ix_employees_designation_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employees_designation_id ON public.employees USING btree (designation_id);

--
-- Name: ix_employees_dpc_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employees_dpc_id ON public.employees USING btree (dpc_id);

--
-- Name: ix_employees_fixture; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employees_fixture ON public.employees USING btree (id) WHERE ((data_classification)::text <> 'GENUINE'::text);

--
-- Name: ix_employees_ro_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_employees_ro_id ON public.employees USING btree (ro_id);

--
-- Name: ix_lcb_authority; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lcb_authority ON public.late_condonation_batches USING btree (authority_employee_id, cycle_id);

--
-- Name: ix_lce_cycle; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lce_cycle ON public.late_condonation_events USING btree (cycle_id, id);

--
-- Name: ix_lcr_batch; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lcr_batch ON public.late_condonation_records USING btree (batch_id, status);

--
-- Name: ix_lcr_cycle; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lcr_cycle ON public.late_condonation_records USING btree (cycle_id, status);

--
-- Name: ix_lcr_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lcr_employee ON public.late_condonation_records USING btree (employee_id, attendance_date);

--
-- Name: ix_leave_application_actions_application_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_application_actions_application_id ON public.leave_application_actions USING btree (application_id);

--
-- Name: ix_leave_applications_current_assigned_to; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_applications_current_assigned_to ON public.leave_applications USING btree (current_assigned_to);

--
-- Name: ix_leave_applications_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_applications_employee_id ON public.leave_applications USING btree (employee_id);

--
-- Name: ix_leave_applications_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_applications_status ON public.leave_applications USING btree (status);

--
-- Name: ix_leave_authority_post_effective; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_authority_post_effective ON public.leave_authority_post_assignments USING btree (authority_role_id, office_id, is_active, effective_from, effective_to);

--
-- Name: ix_leave_balances_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_balances_employee_id ON public.leave_balances USING btree (employee_id);

--
-- Name: ix_leave_commuted_study_history; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_commuted_study_history ON public.leave_applications USING btree (employee_id, commuted_category, status) WHERE ((deleted_at IS NULL) AND ((commuted_category)::text = 'STUDY_PUBLIC_INTEREST'::text));

--
-- Name: ix_leave_encashment_application_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_encashment_application_employee_id ON public.leave_encashment_application USING btree (employee_id);

--
-- Name: ix_leave_encashment_application_payroll_batch_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_encashment_application_payroll_batch_id ON public.leave_encashment_application USING btree (payroll_batch_id);

--
-- Name: ix_leave_encashment_application_payroll_run_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_encashment_application_payroll_run_id ON public.leave_encashment_application USING btree (payroll_run_id);

--
-- Name: ix_leave_entitlement_balance_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_entitlement_balance_employee_id ON public.leave_entitlement_balance USING btree (employee_id);

--
-- Name: ix_leave_ledger_correction_of; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_ledger_correction_of ON public.leave_ledger_entries USING btree (correction_of_entry_id) WHERE (correction_of_entry_id IS NOT NULL);

--
-- Name: ix_leave_ledger_employee_type_effective; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_ledger_employee_type_effective ON public.leave_ledger_entries USING btree (employee_id, leave_type_id, entry_date, id);

--
-- Name: ix_leave_ledger_entries_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_ledger_entries_employee_id ON public.leave_ledger_entries USING btree (employee_id);

--
-- Name: ix_leave_reconciliation_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_reconciliation_status ON public.leave_balance_reconciliations USING btree (status, reason_code);

--
-- Name: ix_leave_revision_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_revision_employee ON public.leave_financial_revisions USING btree (employee_id);

--
-- Name: ix_leave_revision_source; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_revision_source ON public.leave_financial_revisions USING btree (source_type, source_id, id);

--
-- Name: ix_leave_route_leave; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_route_leave ON public.leave_application_route_steps USING btree (leave_application_id, sequence_no);

--
-- Name: ix_leave_route_station; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_route_station ON public.leave_application_route_steps USING btree (station_leave_request_id, sequence_no);

--
-- Name: ix_leave_sanction_rule_effective; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_leave_sanction_rule_effective ON public.leave_sanction_rules USING btree (status, office_category, effective_from, effective_to, priority);

--
-- Name: ix_link_officer_events_assignment; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_link_officer_events_assignment ON public.leave_link_officer_events USING btree (assignment_id, id);

--
-- Name: ix_link_officer_leave; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_link_officer_leave ON public.leave_link_officer_assignments USING btree (leave_application_id, id);

--
-- Name: ix_link_officer_person_period; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_link_officer_person_period ON public.leave_link_officer_assignments USING btree (link_officer_employee_id, effective_from, effective_to) WHERE ((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'REVALIDATION_REQUIRED'::character varying])::text[]));

--
-- Name: ix_loan_repayments_loan_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_loan_repayments_loan_id ON public.loan_repayments USING btree (loan_id);

--
-- Name: ix_lpr_approver; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lpr_approver ON public.late_penalty_reversal_requests USING btree (designated_approver_id, status);

--
-- Name: ix_lpr_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lpr_employee ON public.late_penalty_reversal_requests USING btree (employee_id, attendance_date);

--
-- Name: ix_lpr_events_request; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lpr_events_request ON public.late_penalty_reversal_events USING btree (request_id, id);

--
-- Name: ix_lpr_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_lpr_status ON public.late_penalty_reversal_requests USING btree (status, requested_at);

--
-- Name: ix_medical_claim_items_medical_claim_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_medical_claim_items_medical_claim_id ON public.medical_claim_items USING btree (medical_claim_id);

--
-- Name: ix_medical_claims_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_medical_claims_employee_id ON public.medical_claims USING btree (employee_id);

--
-- Name: ix_mobile_punches_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_mobile_punches_employee_id ON public.mobile_punches USING btree (employee_id);

--
-- Name: ix_mobile_punches_punch_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_mobile_punches_punch_time ON public.mobile_punches USING btree (punch_time);

--
-- Name: ix_onboarding_draft_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_onboarding_draft_status ON public.employee_onboarding_drafts USING btree (status);

--
-- Name: ix_payroll_movement_inputs_month_year; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_payroll_movement_inputs_month_year ON public.payroll_movement_inputs USING btree (pay_year, pay_month);

--
-- Name: ix_payslip_items_payslip_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_payslip_items_payslip_id ON public.payslip_items USING btree (payslip_id);

--
-- Name: ix_payslips_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_payslips_employee_id ON public.payslips USING btree (employee_id);

--
-- Name: ix_payslips_payroll_run_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_payslips_payroll_run_id ON public.payslips USING btree (payroll_run_id);

--
-- Name: ix_pf_diversions_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_pf_diversions_employee_id ON public.pf_diversions USING btree (employee_id);

--
-- Name: ix_post_incumbency_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_incumbency_employee_id ON public.post_incumbency USING btree (employee_id);

--
-- Name: ix_post_incumbency_post_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_incumbency_post_id ON public.post_incumbency USING btree (post_id);

--
-- Name: ix_post_master_accepting_authority_post_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_accepting_authority_post_id ON public.post_master USING btree (accepting_authority_post_id);

--
-- Name: ix_post_master_administrative_reporting_post_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_administrative_reporting_post_id ON public.post_master USING btree (administrative_reporting_post_id);

--
-- Name: ix_post_master_department_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_department_id ON public.post_master USING btree (department_id);

--
-- Name: ix_post_master_designation_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_designation_id ON public.post_master USING btree (designation_id);

--
-- Name: ix_post_master_dpc_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_dpc_id ON public.post_master USING btree (dpc_id);

--
-- Name: ix_post_master_operational_reporting_post_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_operational_reporting_post_id ON public.post_master USING btree (operational_reporting_post_id);

--
-- Name: ix_post_master_ro_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_post_master_ro_id ON public.post_master USING btree (ro_id);

--
-- Name: ix_staging_loan_transactions_staging_loan_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_staging_loan_transactions_staging_loan_id ON public.staging_legacy_loan_transactions USING btree (staging_loan_id);

--
-- Name: ix_staging_salary_heads_staging_salary_month_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_staging_salary_heads_staging_salary_month_id ON public.staging_legacy_salary_heads USING btree (staging_salary_month_id);

--
-- Name: ix_station_leave_current_assigned_to; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_station_leave_current_assigned_to ON public.station_leave_requests USING btree (current_assigned_to, status) WHERE (deleted_at IS NULL);

--
-- Name: ix_statutory_roles_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_statutory_roles_employee_id ON public.statutory_roles USING btree (employee_id);

--
-- Name: ix_supp_disb_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_supp_disb_employee ON public.supplementary_disbursements USING btree (employee_id);

--
-- Name: ix_supp_disb_source; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_supp_disb_source ON public.supplementary_disbursements USING btree (source_type, source_id);

--
-- Name: ix_tada_claims_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_tada_claims_employee_id ON public.tada_claims USING btree (employee_id);

--
-- Name: ix_tada_claims_tour_request_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_tada_claims_tour_request_id ON public.tada_claims USING btree (tour_request_id);

--
-- Name: ix_terminal_leave_cert_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_terminal_leave_cert_employee ON public.terminal_leave_verification_certificates USING btree (employee_id);

--
-- Name: ix_tour_requests_employee_id; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_tour_requests_employee_id ON public.tour_requests USING btree (employee_id);

--
-- Name: uq_cpf_application_pending_per_purpose; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_cpf_application_pending_per_purpose ON public.cpf_application USING btree (employee_code, purpose_id) WHERE ((status)::text = 'APPLIED'::text);

--
-- Name: uq_cpf_loan_applications_cpf_application_id; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_cpf_loan_applications_cpf_application_id ON public.cpf_loan_applications USING btree (cpf_application_id) WHERE (cpf_application_id IS NOT NULL);

--
-- Name: uq_cpf_loan_recovery_policy_current; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_cpf_loan_recovery_policy_current ON public.cpf_loan_recovery_policy USING btree (effective_to) WHERE (effective_to IS NULL);

--
-- Name: uq_cpf_statutory_rate_active_fin_year; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_cpf_statutory_rate_active_fin_year ON public.cpf_statutory_interest_rates USING btree (fin_year) WHERE (is_active = true);

--
-- Name: uq_da_rate_history_scale_type_effective_from; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_da_rate_history_scale_type_effective_from ON public.da_rate_history USING btree (scale_type, effective_from);

--
-- Name: uq_departments_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_departments_code_active ON public.departments USING btree (code) WHERE (deleted_at IS NULL);

--
-- Name: uq_departments_name_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_departments_name_active ON public.departments USING btree (name) WHERE (deleted_at IS NULL);

--
-- Name: uq_designations_title_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_designations_title_active ON public.designations USING btree (title) WHERE (deleted_at IS NULL);

--
-- Name: uq_employee_apars_cycle_employee_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employee_apars_cycle_employee_active ON public.employee_apars USING btree (apar_cycle_id, employee_id) WHERE (deleted_at IS NULL);

--
-- Name: uq_employee_loans_account_number_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employee_loans_account_number_active ON public.employee_loans USING btree (loan_account_number) WHERE (deleted_at IS NULL);

--
-- Name: uq_employee_shift_schedule_employee_date; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employee_shift_schedule_employee_date ON public.employee_shift_schedule USING btree (employee_id, schedule_date);

--
-- Name: uq_employees_cpf_ac_no_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employees_cpf_ac_no_active ON public.employees USING btree (cpf_ac_no) WHERE ((deleted_at IS NULL) AND (cpf_ac_no IS NOT NULL));

--
-- Name: uq_employees_employee_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employees_employee_code_active ON public.employees USING btree (employee_code) WHERE (deleted_at IS NULL);

--
-- Name: uq_employees_hrms_user_id_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employees_hrms_user_id_active ON public.employees USING btree (hrms_user_id) WHERE ((deleted_at IS NULL) AND (hrms_user_id IS NOT NULL));

--
-- Name: uq_employees_pan_number_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employees_pan_number_active ON public.employees USING btree (pan_number) WHERE ((deleted_at IS NULL) AND (pan_number IS NOT NULL));

--
-- Name: uq_employees_personal_email_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_employees_personal_email_active ON public.employees USING btree (personal_email) WHERE (deleted_at IS NULL);

--
-- Name: uq_holidays_date_state_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_holidays_date_state_active ON public.holidays USING btree (holiday_date, state) WHERE (deleted_at IS NULL);

--
-- Name: uq_idx_single_active_primary_bank; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_idx_single_active_primary_bank ON public.employee_bank_accounts USING btree (employee_id) WHERE ((is_primary_disbursal = true) AND ((status)::text = 'ACTIVE'::text) AND (deleted_at IS NULL));

--
-- Name: uq_idx_single_regular_active_employee; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_idx_single_regular_active_employee ON public.post_incumbency USING btree (employee_id) WHERE ((is_active = true) AND ((assignment_type)::text = 'REGULAR'::text) AND (deleted_at IS NULL));

--
-- Name: uq_idx_single_regular_active_occupant; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_idx_single_regular_active_occupant ON public.post_incumbency USING btree (post_id) WHERE ((is_active = true) AND ((assignment_type)::text = 'REGULAR'::text) AND (deleted_at IS NULL));

--
-- Name: uq_jcieccs_recon_detail_component; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_jcieccs_recon_detail_component ON public.jcieccs_reconciliation USING btree (collection_detail_id, component) WHERE (collection_detail_id IS NOT NULL);

--
-- Name: uq_leave_baseline_employee_type_date; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_leave_baseline_employee_type_date ON public.leave_baseline_initialization USING btree (employee_id, leave_type_id, as_on_date);

--
-- Name: uq_leave_financial_active_source; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_leave_financial_active_source ON public.leave_financial_events USING btree (source_type, source_id, event_kind) WHERE ((status)::text <> 'REVERSED'::text);

--
-- Name: uq_leave_ledger_reversal_once; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_leave_ledger_reversal_once ON public.leave_ledger_entries USING btree (reversal_of_entry_id) WHERE (reversal_of_entry_id IS NOT NULL);

--
-- Name: uq_leave_types_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_leave_types_code_active ON public.leave_types USING btree (code) WHERE (deleted_at IS NULL);

--
-- Name: uq_link_officer_live_per_leave; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_link_officer_live_per_leave ON public.leave_link_officer_assignments USING btree (leave_application_id) WHERE ((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'REVALIDATION_REQUIRED'::character varying])::text[]));

--
-- Name: uq_loan_type_master_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_loan_type_master_code_active ON public.loan_type_master USING btree (code) WHERE (deleted_at IS NULL);

--
-- Name: uq_lpr_one_live_per_debit; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_lpr_one_live_per_debit ON public.late_penalty_reversal_requests USING btree (original_ledger_entry_id) WHERE ((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying])::text[]));

--
-- Name: uq_medical_claims_claim_number_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_medical_claims_claim_number_active ON public.medical_claims USING btree (claim_number) WHERE (deleted_at IS NULL);

--
-- Name: uq_onboarding_draft_code; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_onboarding_draft_code ON public.employee_onboarding_drafts USING btree (draft_code);

--
-- Name: uq_onboarding_draft_employee_code; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_onboarding_draft_employee_code ON public.employee_onboarding_drafts USING btree (employee_code);

--
-- Name: uq_password_credential_tokens_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_password_credential_tokens_active ON public.password_credential_tokens USING btree (token_hash) WHERE ((status)::text = 'PENDING'::text);

--
-- Name: uq_pending_attendance_regularization; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_pending_attendance_regularization ON public.attendance_regularization_applications USING btree (employee_id, attendance_date) WHERE ((approval_status)::text = 'PENDING'::text);

--
-- Name: uq_post_incumbency_post_substantive_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_post_incumbency_post_substantive_active ON public.post_incumbency USING btree (post_id) WHERE (((assignment_type)::text = 'SUBSTANTIVE'::text) AND (is_active = true));

--
-- Name: uq_post_master_post_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_post_master_post_code_active ON public.post_master USING btree (post_code) WHERE (deleted_at IS NULL);

--
-- Name: uq_registered_devices_employee_identifier; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_registered_devices_employee_identifier ON public.registered_devices USING btree (employee_id, device_identifier);

--
-- Name: uq_salary_head_master_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_salary_head_master_code_active ON public.salary_head_master USING btree (code) WHERE (deleted_at IS NULL);

--
-- Name: uq_service_book_leave_source; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_service_book_leave_source ON public.employee_service_book USING btree (leave_source_type, leave_source_id, COALESCE(leave_revision_id, (0)::bigint)) WHERE (leave_source_type IS NOT NULL);

--
-- Name: uq_shift_master_shift_code_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_shift_master_shift_code_active ON public.shift_master USING btree (shift_code) WHERE (deleted_at IS NULL);

--
-- Name: uq_supp_disb_live_event; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_supp_disb_live_event ON public.supplementary_disbursements USING btree (leave_financial_event_id) WHERE ((status)::text <> ALL ((ARRAY['REVERSED'::character varying, 'CANCELLED'::character varying])::text[]));

--
-- Name: uq_tada_claims_claim_number_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_tada_claims_claim_number_active ON public.tada_claims USING btree (claim_number) WHERE (deleted_at IS NULL);

--
-- Name: uq_tada_rate_master_designation_city_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_tada_rate_master_designation_city_active ON public.tada_rate_master USING btree (designation_id, city_class) WHERE (deleted_at IS NULL);

--
-- Name: uq_terminal_leave_cert_live; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_terminal_leave_cert_live ON public.terminal_leave_verification_certificates USING btree (settlement_id) WHERE ((status)::text = ANY ((ARRAY['VERIFIED'::character varying, 'CONSUMED'::character varying])::text[]));

--
-- Name: uq_tour_requests_request_number_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_tour_requests_request_number_active ON public.tour_requests USING btree (request_number) WHERE (deleted_at IS NULL);

--
-- Name: uq_user_invitations_active_token; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_user_invitations_active_token ON public.user_invitations USING btree (token_hash) WHERE ((status)::text = 'INVITED'::text);

--
-- Name: uq_user_role_assignments_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX uq_user_role_assignments_active ON public.user_role_assignments USING btree (user_id, role_code, scope_type, COALESCE(scope_value, ('-1'::integer)::bigint)) WHERE (revoked_at IS NULL);

--
-- Name: ux_cpf_dispute_active_per_txn_category; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_cpf_dispute_active_per_txn_category ON public.cpf_transaction_disputes USING btree (cpf_ledger_transaction_id, dispute_category) WHERE ((status)::text <> ALL ((ARRAY['RESOLVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[]));

--
-- Name: ux_cpf_interest_run_active_all_members; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_cpf_interest_run_active_all_members ON public.cpf_annual_interest_runs USING btree (fin_year) WHERE (((scope)::text = 'ALL_MEMBERS'::text) AND ((status)::text <> ALL ((ARRAY['REVERSED'::character varying, 'FAILED'::character varying])::text[])));

--
-- Name: ux_cpf_interest_run_active_member; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_cpf_interest_run_active_member ON public.cpf_annual_interest_runs USING btree (fin_year, member_employee_id) WHERE (((scope)::text = 'SELECTED_MEMBER'::text) AND ((status)::text <> ALL ((ARRAY['REVERSED'::character varying, 'FAILED'::character varying])::text[])));

--
-- Name: ux_cpf_payroll_deduction_cap_current; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_cpf_payroll_deduction_cap_current ON public.cpf_payroll_deduction_cap USING btree (effective_from) WHERE (effective_to IS NULL);

--
-- Name: employees trg_audit_employees; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_audit_employees AFTER INSERT OR DELETE OR UPDATE ON public.employees FOR EACH ROW EXECUTE FUNCTION public.trg_employees_audit();

--
-- Name: employees trg_calc_jci_superannuation; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_calc_jci_superannuation AFTER INSERT OR UPDATE OF date_of_birth ON public.employees FOR EACH ROW EXECUTE FUNCTION public.fn_calculate_jci_superannuation_date();

--
-- Name: late_condonation_batches trg_lcb_no_delete; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lcb_no_delete BEFORE DELETE ON public.late_condonation_batches FOR EACH ROW EXECUTE FUNCTION public.reject_late_condonation_mutation();

--
-- Name: late_condonation_batches trg_lcb_protect; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lcb_protect BEFORE UPDATE ON public.late_condonation_batches FOR EACH ROW EXECUTE FUNCTION public.protect_late_condonation_batch();

--
-- Name: late_condonation_cycles trg_lcc_no_delete; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lcc_no_delete BEFORE DELETE ON public.late_condonation_cycles FOR EACH ROW EXECUTE FUNCTION public.reject_late_condonation_mutation();

--
-- Name: late_condonation_events trg_lce_no_mutation; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lce_no_mutation BEFORE DELETE OR UPDATE ON public.late_condonation_events FOR EACH ROW EXECUTE FUNCTION public.reject_late_condonation_mutation();

--
-- Name: late_condonation_records trg_lcr_no_delete; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lcr_no_delete BEFORE DELETE ON public.late_condonation_records FOR EACH ROW EXECUTE FUNCTION public.reject_late_condonation_mutation();

--
-- Name: late_condonation_records trg_lcr_protect; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lcr_protect BEFORE UPDATE ON public.late_condonation_records FOR EACH ROW EXECUTE FUNCTION public.protect_late_condonation_record();

--
-- Name: leave_ledger_entries trg_leave_ledger_no_delete; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_leave_ledger_no_delete BEFORE DELETE ON public.leave_ledger_entries FOR EACH ROW EXECUTE FUNCTION public.reject_posted_leave_ledger_mutation();

--
-- Name: leave_ledger_entries trg_leave_ledger_no_update; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_leave_ledger_no_update BEFORE UPDATE ON public.leave_ledger_entries FOR EACH ROW EXECUTE FUNCTION public.reject_posted_leave_ledger_mutation();

--
-- Name: leave_link_officer_assignments trg_link_officer_assignment_immutable; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_link_officer_assignment_immutable BEFORE DELETE OR UPDATE ON public.leave_link_officer_assignments FOR EACH ROW EXECUTE FUNCTION public.protect_link_officer_assignment();

--
-- Name: leave_link_officer_events trg_link_officer_event_no_change; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_link_officer_event_no_change BEFORE DELETE OR UPDATE ON public.leave_link_officer_events FOR EACH ROW EXECUTE FUNCTION public.reject_link_officer_event_mutation();

--
-- Name: late_penalty_reversal_events trg_lpr_events_no_mutation; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lpr_events_no_mutation BEFORE DELETE OR UPDATE ON public.late_penalty_reversal_events FOR EACH ROW EXECUTE FUNCTION public.reject_late_penalty_event_mutation();

--
-- Name: late_penalty_reversal_requests trg_lpr_protect; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_lpr_protect BEFORE DELETE OR UPDATE ON public.late_penalty_reversal_requests FOR EACH ROW EXECUTE FUNCTION public.protect_late_penalty_reversal_request();

--
-- Name: employee_past_service_records trg_past_service_qualifying_sync; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_past_service_qualifying_sync AFTER INSERT OR DELETE OR UPDATE ON public.employee_past_service_records FOR EACH ROW EXECUTE FUNCTION public.fn_sync_qualifying_past_service();

--
-- Name: post_incumbency trg_sync_post_vacancy; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_sync_post_vacancy AFTER INSERT OR UPDATE ON public.post_incumbency FOR EACH ROW EXECUTE FUNCTION public.fn_sync_post_vacancy_and_budget();

--
-- Name: terminal_leave_verification_certificates trg_terminal_leave_cert_immutable; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_terminal_leave_cert_immutable BEFORE DELETE OR UPDATE ON public.terminal_leave_verification_certificates FOR EACH ROW EXECUTE FUNCTION public.protect_terminal_leave_certificate();

--
-- Name: employees trg_validate_employee_dob; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER trg_validate_employee_dob BEFORE INSERT OR UPDATE OF date_of_birth ON public.employees FOR EACH ROW EXECUTE FUNCTION public.check_employee_dob();

--
-- Name: application_users application_users_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.application_users
    ADD CONSTRAINT application_users_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: attendance_payroll_cutoff attendance_payroll_cutoff_frozen_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_payroll_cutoff
    ADD CONSTRAINT attendance_payroll_cutoff_frozen_by_fkey FOREIGN KEY (frozen_by) REFERENCES public.employees(id);

--
-- Name: attendance_regularization_applications attendance_regularization_applicati_designated_approver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_regularization_applications
    ADD CONSTRAINT attendance_regularization_applicati_designated_approver_id_fkey FOREIGN KEY (designated_approver_id) REFERENCES public.employees(id);

--
-- Name: attendance_regularization_applications attendance_regularization_applications_daily_attendance_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_regularization_applications
    ADD CONSTRAINT attendance_regularization_applications_daily_attendance_id_fkey FOREIGN KEY (daily_attendance_id) REFERENCES public.daily_attendance(id);

--
-- Name: attendance_regularization_applications attendance_regularization_applications_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attendance_regularization_applications
    ADD CONSTRAINT attendance_regularization_applications_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES public.employees(id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_correction_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_correction_ledger_entry_id_fkey FOREIGN KEY (correction_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_financial_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_financial_event_id_fkey FOREIGN KEY (financial_event_id) REFERENCES public.leave_financial_events(id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_leave_application_id_fkey FOREIGN KEY (leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: commuted_leave_clawbacks commuted_leave_clawbacks_processed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_clawbacks
    ADD CONSTRAINT commuted_leave_clawbacks_processed_by_fkey FOREIGN KEY (processed_by) REFERENCES public.employees(id);

--
-- Name: commuted_leave_evidence_events commuted_leave_evidence_events_actor_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_evidence_events
    ADD CONSTRAINT commuted_leave_evidence_events_actor_employee_id_fkey FOREIGN KEY (actor_employee_id) REFERENCES public.employees(id);

--
-- Name: commuted_leave_evidence_events commuted_leave_evidence_events_document_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_evidence_events
    ADD CONSTRAINT commuted_leave_evidence_events_document_id_fkey FOREIGN KEY (document_id) REFERENCES public.employee_documents(id);

--
-- Name: commuted_leave_evidence_events commuted_leave_evidence_events_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.commuted_leave_evidence_events
    ADD CONSTRAINT commuted_leave_evidence_events_leave_application_id_fkey FOREIGN KEY (leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: contractual_engagements contractual_engagements_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contractual_engagements
    ADD CONSTRAINT contractual_engagements_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: contractual_engagements contractual_engagements_scale_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contractual_engagements
    ADD CONSTRAINT contractual_engagements_scale_code_fkey FOREIGN KEY (scale_code) REFERENCES public.grade_scale_master(scale_code);

--
-- Name: cpf_annual_interest_runs cpf_annual_interest_runs_calculated_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_annual_interest_runs
    ADD CONSTRAINT cpf_annual_interest_runs_calculated_by_fkey FOREIGN KEY (calculated_by) REFERENCES public.employees(id);

--
-- Name: cpf_annual_interest_runs cpf_annual_interest_runs_member_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_annual_interest_runs
    ADD CONSTRAINT cpf_annual_interest_runs_member_employee_id_fkey FOREIGN KEY (member_employee_id) REFERENCES public.employees(id);

--
-- Name: cpf_annual_interest_runs cpf_annual_interest_runs_posted_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_annual_interest_runs
    ADD CONSTRAINT cpf_annual_interest_runs_posted_by_fkey FOREIGN KEY (posted_by) REFERENCES public.employees(id);

--
-- Name: cpf_annual_interest_runs cpf_annual_interest_runs_reversed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_annual_interest_runs
    ADD CONSTRAINT cpf_annual_interest_runs_reversed_by_fkey FOREIGN KEY (reversed_by) REFERENCES public.employees(id);

--
-- Name: cpf_application_ledger_allocation cpf_application_ledger_allocation_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application_ledger_allocation
    ADD CONSTRAINT cpf_application_ledger_allocation_application_id_fkey FOREIGN KEY (application_id) REFERENCES public.cpf_application(id) ON DELETE CASCADE;

--
-- Name: cpf_application_ledger_allocation cpf_application_ledger_allocation_head_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application_ledger_allocation
    ADD CONSTRAINT cpf_application_ledger_allocation_head_id_fkey FOREIGN KEY (head_id) REFERENCES public.cpf_head_master(id);

--
-- Name: cpf_application cpf_application_purpose_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application
    ADD CONSTRAINT cpf_application_purpose_id_fkey FOREIGN KEY (purpose_id) REFERENCES public.cpf_withdrawal_purpose_master(id);

--
-- Name: cpf_application cpf_application_rule_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_application
    ADD CONSTRAINT cpf_application_rule_version_id_fkey FOREIGN KEY (rule_version_id) REFERENCES public.cpf_withdrawal_rule_version(id);

--
-- Name: cpf_balance_ledgers cpf_balance_ledgers_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_balance_ledgers
    ADD CONSTRAINT cpf_balance_ledgers_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: cpf_loan_applications cpf_loan_applications_cpf_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_applications
    ADD CONSTRAINT cpf_loan_applications_cpf_application_id_fkey FOREIGN KEY (cpf_application_id) REFERENCES public.cpf_application(id);

--
-- Name: cpf_loan_applications cpf_loan_applications_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_applications
    ADD CONSTRAINT cpf_loan_applications_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: cpf_loan_batch_recovery cpf_loan_batch_recovery_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_batch_recovery
    ADD CONSTRAINT cpf_loan_batch_recovery_ledger_entry_id_fkey FOREIGN KEY (ledger_entry_id) REFERENCES public.cpf_trust_member_ledger_entries(id);

--
-- Name: cpf_loan_batch_recovery cpf_loan_batch_recovery_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_batch_recovery
    ADD CONSTRAINT cpf_loan_batch_recovery_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.cpf_loan_applications(id);

--
-- Name: cpf_loan_batch_recovery cpf_loan_batch_recovery_payroll_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_batch_recovery
    ADD CONSTRAINT cpf_loan_batch_recovery_payroll_batch_id_fkey FOREIGN KEY (payroll_batch_id) REFERENCES public.payroll_batches(id);

--
-- Name: cpf_loan_settlement_transactions cpf_loan_settlement_transactions_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions
    ADD CONSTRAINT cpf_loan_settlement_transactions_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: cpf_loan_settlement_transactions cpf_loan_settlement_transactions_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions
    ADD CONSTRAINT cpf_loan_settlement_transactions_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.cpf_loan_applications(id);

--
-- Name: cpf_loan_settlement_transactions cpf_loan_settlement_transactions_received_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_loan_settlement_transactions
    ADD CONSTRAINT cpf_loan_settlement_transactions_received_by_fkey FOREIGN KEY (received_by) REFERENCES public.employees(id);

--
-- Name: cpf_rule_audit_log cpf_rule_audit_log_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_audit_log
    ADD CONSTRAINT cpf_rule_audit_log_version_id_fkey FOREIGN KEY (version_id) REFERENCES public.cpf_withdrawal_rule_version(id);

--
-- Name: cpf_rule_ceiling_component cpf_rule_ceiling_component_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_ceiling_component
    ADD CONSTRAINT cpf_rule_ceiling_component_detail_id_fkey FOREIGN KEY (detail_id) REFERENCES public.cpf_withdrawal_rule_detail(id) ON DELETE CASCADE;

--
-- Name: cpf_rule_document cpf_rule_document_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_document
    ADD CONSTRAINT cpf_rule_document_detail_id_fkey FOREIGN KEY (detail_id) REFERENCES public.cpf_withdrawal_rule_detail(id) ON DELETE CASCADE;

--
-- Name: cpf_rule_head_eligibility cpf_rule_head_eligibility_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_head_eligibility
    ADD CONSTRAINT cpf_rule_head_eligibility_detail_id_fkey FOREIGN KEY (detail_id) REFERENCES public.cpf_withdrawal_rule_detail(id) ON DELETE CASCADE;

--
-- Name: cpf_rule_head_eligibility cpf_rule_head_eligibility_head_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_rule_head_eligibility
    ADD CONSTRAINT cpf_rule_head_eligibility_head_id_fkey FOREIGN KEY (head_id) REFERENCES public.cpf_head_master(id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_assigned_to_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_assigned_to_fkey FOREIGN KEY (assigned_to) REFERENCES public.employees(id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_cpf_ledger_transaction_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_cpf_ledger_transaction_id_fkey FOREIGN KEY (cpf_ledger_transaction_id) REFERENCES public.cpf_trust_member_ledger_entries(id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_raised_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_raised_by_fkey FOREIGN KEY (raised_by) REFERENCES public.employees(id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_rejected_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_rejected_by_fkey FOREIGN KEY (rejected_by) REFERENCES public.employees(id);

--
-- Name: cpf_transaction_disputes cpf_transaction_disputes_resolved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_transaction_disputes
    ADD CONSTRAINT cpf_transaction_disputes_resolved_by_fkey FOREIGN KEY (resolved_by) REFERENCES public.employees(id);

--
-- Name: cpf_trust_member_ledger_entries cpf_trust_member_ledger_entries_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries
    ADD CONSTRAINT cpf_trust_member_ledger_entries_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: cpf_trust_member_ledger_entries cpf_trust_member_ledger_entries_interest_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries
    ADD CONSTRAINT cpf_trust_member_ledger_entries_interest_run_id_fkey FOREIGN KEY (interest_run_id) REFERENCES public.cpf_annual_interest_runs(id);

--
-- Name: cpf_trust_member_ledger_entries cpf_trust_member_ledger_entries_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries
    ADD CONSTRAINT cpf_trust_member_ledger_entries_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.cpf_loan_applications(id);

--
-- Name: cpf_trust_member_ledger_entries cpf_trust_member_ledger_entries_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries
    ADD CONSTRAINT cpf_trust_member_ledger_entries_payroll_run_id_fkey FOREIGN KEY (payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: cpf_trust_member_ledger_entries cpf_trust_member_ledger_entries_transfer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_trust_member_ledger_entries
    ADD CONSTRAINT cpf_trust_member_ledger_entries_transfer_id_fkey FOREIGN KEY (transfer_id) REFERENCES public.employee_incoming_fund_transfers(id);

--
-- Name: cpf_withdrawal_purpose_master cpf_withdrawal_purpose_master_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_purpose_master
    ADD CONSTRAINT cpf_withdrawal_purpose_master_type_id_fkey FOREIGN KEY (type_id) REFERENCES public.cpf_withdrawal_type_master(id);

--
-- Name: cpf_withdrawal_rule_detail cpf_withdrawal_rule_detail_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_rule_detail
    ADD CONSTRAINT cpf_withdrawal_rule_detail_version_id_fkey FOREIGN KEY (version_id) REFERENCES public.cpf_withdrawal_rule_version(id) ON DELETE CASCADE;

--
-- Name: cpf_withdrawal_rule_version cpf_withdrawal_rule_version_purpose_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.cpf_withdrawal_rule_version
    ADD CONSTRAINT cpf_withdrawal_rule_version_purpose_id_fkey FOREIGN KEY (purpose_id) REFERENCES public.cpf_withdrawal_purpose_master(id);

--
-- Name: da_projection_batches da_projection_batches_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_batches
    ADD CONSTRAINT da_projection_batches_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.employees(id);

--
-- Name: da_projection_employees da_projection_employees_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_employees
    ADD CONSTRAINT da_projection_employees_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.da_projection_batches(id) ON DELETE CASCADE;

--
-- Name: da_projection_employees da_projection_employees_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_employees
    ADD CONSTRAINT da_projection_employees_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: da_projection_monthly_breakups da_projection_monthly_breakups_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_monthly_breakups
    ADD CONSTRAINT da_projection_monthly_breakups_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.da_projection_batches(id) ON DELETE CASCADE;

--
-- Name: da_projection_monthly_breakups da_projection_monthly_breakups_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_monthly_breakups
    ADD CONSTRAINT da_projection_monthly_breakups_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: da_projection_monthly_breakups da_projection_monthly_breakups_projection_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.da_projection_monthly_breakups
    ADD CONSTRAINT da_projection_monthly_breakups_projection_employee_id_fkey FOREIGN KEY (projection_employee_id) REFERENCES public.da_projection_employees(id) ON DELETE CASCADE;

--
-- Name: daily_attendance daily_attendance_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_attendance
    ADD CONSTRAINT daily_attendance_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: daily_attendance daily_attendance_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_attendance
    ADD CONSTRAINT daily_attendance_leave_application_id_fkey FOREIGN KEY (leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: daily_attendance daily_attendance_tour_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.daily_attendance
    ADD CONSTRAINT daily_attendance_tour_request_id_fkey FOREIGN KEY (tour_request_id) REFERENCES public.tour_requests(id);

--
-- Name: designations designations_grade_scale_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.designations
    ADD CONSTRAINT designations_grade_scale_id_fkey FOREIGN KEY (grade_scale_id) REFERENCES public.grade_scale_master(id);

--
-- Name: disciplinary_cases disciplinary_cases_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.disciplinary_cases
    ADD CONSTRAINT disciplinary_cases_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: disciplinary_cases disciplinary_cases_inquiry_officer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.disciplinary_cases
    ADD CONSTRAINT disciplinary_cases_inquiry_officer_id_fkey FOREIGN KEY (inquiry_officer_id) REFERENCES public.employees(id);

--
-- Name: district_master district_master_state_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.district_master
    ADD CONSTRAINT district_master_state_id_fkey FOREIGN KEY (state_id) REFERENCES public.state_master(id) ON UPDATE CASCADE ON DELETE CASCADE;

--
-- Name: dpc_master dpc_master_ro_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.dpc_master
    ADD CONSTRAINT dpc_master_ro_code_fkey FOREIGN KEY (ro_code) REFERENCES public.ro_master(ro_code) ON UPDATE CASCADE ON DELETE RESTRICT;

--
-- Name: employee_addresses employee_addresses_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_addresses
    ADD CONSTRAINT employee_addresses_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_apars employee_apars_accepting_authority_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars
    ADD CONSTRAINT employee_apars_accepting_authority_id_fkey FOREIGN KEY (accepting_authority_id) REFERENCES public.employees(id);

--
-- Name: employee_apars employee_apars_apar_cycle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars
    ADD CONSTRAINT employee_apars_apar_cycle_id_fkey FOREIGN KEY (apar_cycle_id) REFERENCES public.apar_cycles(id);

--
-- Name: employee_apars employee_apars_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars
    ADD CONSTRAINT employee_apars_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_apars employee_apars_reporting_officer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars
    ADD CONSTRAINT employee_apars_reporting_officer_id_fkey FOREIGN KEY (reporting_officer_id) REFERENCES public.employees(id);

--
-- Name: employee_apars employee_apars_reviewing_officer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_apars
    ADD CONSTRAINT employee_apars_reviewing_officer_id_fkey FOREIGN KEY (reviewing_officer_id) REFERENCES public.employees(id);

--
-- Name: employee_bank_accounts employee_bank_accounts_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_bank_accounts
    ADD CONSTRAINT employee_bank_accounts_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_cea_claims employee_cea_claims_dependent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_dependent_id_fkey FOREIGN KEY (dependent_id) REFERENCES public.employee_dependents(id);

--
-- Name: employee_cea_claims employee_cea_claims_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_cea_claims employee_cea_claims_passed_by_officer_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_passed_by_officer_fkey FOREIGN KEY (passed_by_officer) REFERENCES public.employees(id);

--
-- Name: employee_cea_claims employee_cea_claims_sanctioned_by_officer_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_sanctioned_by_officer_fkey FOREIGN KEY (sanctioned_by_officer) REFERENCES public.employees(id);

--
-- Name: employee_cea_claims employee_cea_claims_verified_by_officer_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_cea_claims
    ADD CONSTRAINT employee_cea_claims_verified_by_officer_fkey FOREIGN KEY (verified_by_officer) REFERENCES public.employees(id);

--
-- Name: employee_dependents employee_dependents_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_dependents
    ADD CONSTRAINT employee_dependents_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_deputation_records employee_deputation_records_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_deputation_records
    ADD CONSTRAINT employee_deputation_records_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.employees(id);

--
-- Name: employee_deputation_records employee_deputation_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_deputation_records
    ADD CONSTRAINT employee_deputation_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_documents employee_documents_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_documents
    ADD CONSTRAINT employee_documents_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_employment_categories employee_employment_categories_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_employment_categories
    ADD CONSTRAINT employee_employment_categories_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_employment_categories employee_employment_categories_scale_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_employment_categories
    ADD CONSTRAINT employee_employment_categories_scale_code_fkey FOREIGN KEY (scale_code) REFERENCES public.grade_scale_master(scale_code);

--
-- Name: employee_employment_categories employee_employment_categories_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_employment_categories
    ADD CONSTRAINT employee_employment_categories_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor_master(id) ON DELETE RESTRICT;

--
-- Name: employee_family_details employee_family_details_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_family_details
    ADD CONSTRAINT employee_family_details_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_functional_role_assignment employee_functional_role_assignment_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_functional_role_assignment
    ADD CONSTRAINT employee_functional_role_assignment_department_id_fkey FOREIGN KEY (department_id) REFERENCES public.departments(id);

--
-- Name: employee_functional_role_assignment employee_functional_role_assignment_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_functional_role_assignment
    ADD CONSTRAINT employee_functional_role_assignment_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_functional_role_assignment employee_functional_role_assignment_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_functional_role_assignment
    ADD CONSTRAINT employee_functional_role_assignment_office_id_fkey FOREIGN KEY (office_id) REFERENCES public.ro_master(id);

--
-- Name: employee_functional_role_assignment employee_functional_role_assignment_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_functional_role_assignment
    ADD CONSTRAINT employee_functional_role_assignment_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.functional_role_master(role_id);

--
-- Name: employee_ida_arrear_breakups employee_ida_arrear_breakups_da_rate_history_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_ida_arrear_breakups
    ADD CONSTRAINT employee_ida_arrear_breakups_da_rate_history_id_fkey FOREIGN KEY (da_rate_history_id) REFERENCES public.da_rate_history(id);

--
-- Name: employee_ida_arrear_breakups employee_ida_arrear_breakups_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_ida_arrear_breakups
    ADD CONSTRAINT employee_ida_arrear_breakups_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_ida_arrear_breakups employee_ida_arrear_breakups_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_ida_arrear_breakups
    ADD CONSTRAINT employee_ida_arrear_breakups_payroll_run_id_fkey FOREIGN KEY (payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: employee_incoming_fund_transfers employee_incoming_fund_transfers_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_incoming_fund_transfers
    ADD CONSTRAINT employee_incoming_fund_transfers_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.employees(id);

--
-- Name: employee_incoming_fund_transfers employee_incoming_fund_transfers_credited_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_incoming_fund_transfers
    ADD CONSTRAINT employee_incoming_fund_transfers_credited_by_fkey FOREIGN KEY (credited_by) REFERENCES public.employees(id);

--
-- Name: employee_incoming_fund_transfers employee_incoming_fund_transfers_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_incoming_fund_transfers
    ADD CONSTRAINT employee_incoming_fund_transfers_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_loans employee_loans_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_loans
    ADD CONSTRAINT employee_loans_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_loans employee_loans_loan_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_loans
    ADD CONSTRAINT employee_loans_loan_type_id_fkey FOREIGN KEY (loan_type_id) REFERENCES public.loan_type_master(id);

--
-- Name: employee_movement_records employee_movement_records_approved_by_officer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_approved_by_officer_id_fkey FOREIGN KEY (approved_by_officer_id) REFERENCES public.employees(id);

--
-- Name: employee_movement_records employee_movement_records_clarification_requested_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_clarification_requested_by_fkey FOREIGN KEY (clarification_requested_by) REFERENCES public.employees(id);

--
-- Name: employee_movement_records employee_movement_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_movement_records employee_movement_records_from_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_from_department_id_fkey FOREIGN KEY (from_department_id) REFERENCES public.departments(id);

--
-- Name: employee_movement_records employee_movement_records_from_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_from_designation_id_fkey FOREIGN KEY (from_designation_id) REFERENCES public.designations(id);

--
-- Name: employee_movement_records employee_movement_records_from_dpc_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_from_dpc_id_fkey FOREIGN KEY (from_dpc_id) REFERENCES public.dpc_master(id);

--
-- Name: employee_movement_records employee_movement_records_from_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_from_office_id_fkey FOREIGN KEY (from_office_id) REFERENCES public.ro_master(id);

--
-- Name: employee_movement_records employee_movement_records_leave_ledger_txn_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_leave_ledger_txn_id_fkey FOREIGN KEY (leave_ledger_txn_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: employee_movement_records employee_movement_records_order_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.movement_orders(id);

--
-- Name: employee_movement_records employee_movement_records_to_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_to_department_id_fkey FOREIGN KEY (to_department_id) REFERENCES public.departments(id);

--
-- Name: employee_movement_records employee_movement_records_to_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_to_designation_id_fkey FOREIGN KEY (to_designation_id) REFERENCES public.designations(id);

--
-- Name: employee_movement_records employee_movement_records_to_dpc_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_to_dpc_id_fkey FOREIGN KEY (to_dpc_id) REFERENCES public.dpc_master(id);

--
-- Name: employee_movement_records employee_movement_records_to_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_movement_records
    ADD CONSTRAINT employee_movement_records_to_office_id_fkey FOREIGN KEY (to_office_id) REFERENCES public.ro_master(id);

--
-- Name: employee_nominees employee_nominees_dependent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nominees
    ADD CONSTRAINT employee_nominees_dependent_id_fkey FOREIGN KEY (dependent_id) REFERENCES public.employee_dependents(id);

--
-- Name: employee_nominees employee_nominees_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nominees
    ADD CONSTRAINT employee_nominees_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_nps_declarations employee_nps_declarations_declared_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nps_declarations
    ADD CONSTRAINT employee_nps_declarations_declared_by_fkey FOREIGN KEY (declared_by) REFERENCES public.employees(id);

--
-- Name: employee_nps_declarations employee_nps_declarations_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_nps_declarations
    ADD CONSTRAINT employee_nps_declarations_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_onboarding_drafts employee_onboarding_drafts_submitted_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_onboarding_drafts
    ADD CONSTRAINT employee_onboarding_drafts_submitted_employee_id_fkey FOREIGN KEY (submitted_employee_id) REFERENCES public.employees(id);

--
-- Name: employee_past_service_records employee_past_service_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_past_service_records
    ADD CONSTRAINT employee_past_service_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_qualifications employee_qualifications_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_qualifications
    ADD CONSTRAINT employee_qualifications_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_quarter_allotments employee_quarter_allotments_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_quarter_allotments
    ADD CONSTRAINT employee_quarter_allotments_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE RESTRICT;

--
-- Name: employee_quarter_allotments employee_quarter_allotments_state_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_quarter_allotments
    ADD CONSTRAINT employee_quarter_allotments_state_code_fkey FOREIGN KEY (state_code) REFERENCES public.state_master(state_code);

--
-- Name: employee_recruitment_details employee_recruitment_details_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_recruitment_details
    ADD CONSTRAINT employee_recruitment_details_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_service_book employee_service_book_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_department_id_fkey FOREIGN KEY (department_id) REFERENCES public.departments(id);

--
-- Name: employee_service_book employee_service_book_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_designation_id_fkey FOREIGN KEY (designation_id) REFERENCES public.designations(id);

--
-- Name: employee_service_book employee_service_book_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_service_book employee_service_book_grade_scale_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_grade_scale_id_fkey FOREIGN KEY (grade_scale_id) REFERENCES public.grade_scale_master(id);

--
-- Name: employee_service_book employee_service_book_incoming_transfer_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_incoming_transfer_id_fkey FOREIGN KEY (incoming_transfer_id) REFERENCES public.employee_incoming_fund_transfers(id);

--
-- Name: employee_service_book employee_service_book_leave_financial_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_leave_financial_event_id_fkey FOREIGN KEY (leave_financial_event_id) REFERENCES public.leave_financial_events(id);

--
-- Name: employee_service_book employee_service_book_leave_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_leave_ledger_entry_id_fkey FOREIGN KEY (leave_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: employee_service_book employee_service_book_leave_revision_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_leave_revision_id_fkey FOREIGN KEY (leave_revision_id) REFERENCES public.leave_financial_revisions(id);

--
-- Name: employee_service_book employee_service_book_regional_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_service_book
    ADD CONSTRAINT employee_service_book_regional_office_id_fkey FOREIGN KEY (regional_office_id) REFERENCES public.ro_master(id);

--
-- Name: employee_shift_schedule employee_shift_schedule_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_shift_schedule
    ADD CONSTRAINT employee_shift_schedule_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_shift_schedule employee_shift_schedule_shift_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_shift_schedule
    ADD CONSTRAINT employee_shift_schedule_shift_id_fkey FOREIGN KEY (shift_id) REFERENCES public.shift_master(id);

--
-- Name: employee_social_profiles employee_social_profiles_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_social_profiles
    ADD CONSTRAINT employee_social_profiles_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_superannuation_details employee_superannuation_details_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_superannuation_details
    ADD CONSTRAINT employee_superannuation_details_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: employee_suspension_nec employee_suspension_nec_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_nec
    ADD CONSTRAINT employee_suspension_nec_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_suspension_nec employee_suspension_nec_suspension_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_nec
    ADD CONSTRAINT employee_suspension_nec_suspension_id_fkey FOREIGN KEY (suspension_id) REFERENCES public.employee_suspension_records(id) ON DELETE CASCADE;

--
-- Name: employee_suspension_nec employee_suspension_nec_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_nec
    ADD CONSTRAINT employee_suspension_nec_verified_by_fkey FOREIGN KEY (verified_by) REFERENCES public.employees(id);

--
-- Name: employee_suspension_records employee_suspension_records_arrears_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_records
    ADD CONSTRAINT employee_suspension_records_arrears_payroll_run_id_fkey FOREIGN KEY (arrears_payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: employee_suspension_records employee_suspension_records_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_records
    ADD CONSTRAINT employee_suspension_records_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.employees(id);

--
-- Name: employee_suspension_records employee_suspension_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_suspension_records
    ADD CONSTRAINT employee_suspension_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: employee_tax_regimes employee_tax_regimes_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_tax_regimes
    ADD CONSTRAINT employee_tax_regimes_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE RESTRICT;

--
-- Name: employee_vehicle_allotments employee_vehicle_allotments_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employee_vehicle_allotments
    ADD CONSTRAINT employee_vehicle_allotments_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE RESTRICT;

--
-- Name: employees employees_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_department_id_fkey FOREIGN KEY (department_id) REFERENCES public.departments(id);

--
-- Name: employees employees_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_designation_id_fkey FOREIGN KEY (designation_id) REFERENCES public.designations(id);

--
-- Name: employees employees_dpc_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_dpc_id_fkey FOREIGN KEY (dpc_id) REFERENCES public.dpc_master(id);

--
-- Name: employees employees_ro_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_ro_id_fkey FOREIGN KEY (ro_id) REFERENCES public.ro_master(id);

--
-- Name: exit_clearance_items exit_clearance_items_clearance_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exit_clearance_items
    ADD CONSTRAINT exit_clearance_items_clearance_request_id_fkey FOREIGN KEY (clearance_request_id) REFERENCES public.exit_clearance_requests(id) ON DELETE CASCADE;

--
-- Name: exit_clearance_requests exit_clearance_requests_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.exit_clearance_requests
    ADD CONSTRAINT exit_clearance_requests_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: designations fk_designations_department; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.designations
    ADD CONSTRAINT fk_designations_department FOREIGN KEY (department_id) REFERENCES public.departments(id) ON UPDATE CASCADE ON DELETE SET NULL;

--
-- Name: designations fk_designations_departments; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.designations
    ADD CONSTRAINT fk_designations_departments FOREIGN KEY (department_id) REFERENCES public.departments(id) ON UPDATE CASCADE ON DELETE SET NULL;

--
-- Name: leave_encashment_application fk_encashment_statutory_entry; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT fk_encashment_statutory_entry FOREIGN KEY (statutory_debit_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: jcieccs_collection_batch fk_jcieccs_batch_cycle; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_batch
    ADD CONSTRAINT fk_jcieccs_batch_cycle FOREIGN KEY (cycle_id) REFERENCES public.hrms_payroll_cycle(id);

--
-- Name: jcieccs_loan fk_jcieccs_loan_cycle; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan
    ADD CONSTRAINT fk_jcieccs_loan_cycle FOREIGN KEY (disbursement_cycle_id) REFERENCES public.hrms_payroll_cycle(id);

--
-- Name: jcieccs_loan_repayment fk_jcieccs_repayment_cycle; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT fk_jcieccs_repayment_cycle FOREIGN KEY (cycle_id) REFERENCES public.hrms_payroll_cycle(id);

--
-- Name: jcieccs_loan_schedule fk_jcieccs_schedule_cycle; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_schedule
    ADD CONSTRAINT fk_jcieccs_schedule_cycle FOREIGN KEY (cycle_id) REFERENCES public.hrms_payroll_cycle(id);

--
-- Name: jcieccs_thrift_transaction fk_jcieccs_thrift_cycle; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_thrift_transaction
    ADD CONSTRAINT fk_jcieccs_thrift_cycle FOREIGN KEY (cycle_id) REFERENCES public.hrms_payroll_cycle(id);

--
-- Name: leave_applications fk_leave_application_statutory_entry; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT fk_leave_application_statutory_entry FOREIGN KEY (statutory_debit_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_ledger_entries fk_leave_ledger_accrual_run; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT fk_leave_ledger_accrual_run FOREIGN KEY (accrual_run_id) REFERENCES public.statutory_leave_accrual_runs(id);

--
-- Name: leave_balance_reconciliations fk_leave_reconciliation_opening_entry; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT fk_leave_reconciliation_opening_entry FOREIGN KEY (opening_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_financial_revisions fk_leave_revision_service_book; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT fk_leave_revision_service_book FOREIGN KEY (service_book_entry_id) REFERENCES public.employee_service_book(id);

--
-- Name: pay_scale_master fk_pay_scale_designations; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pay_scale_master
    ADD CONSTRAINT fk_pay_scale_designations FOREIGN KEY (designation_id) REFERENCES public.designations(id) ON UPDATE CASCADE ON DELETE CASCADE;

--
-- Name: jcieccs_collection_detail jcieccs_collection_detail_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail
    ADD CONSTRAINT jcieccs_collection_detail_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.jcieccs_collection_batch(id);

--
-- Name: jcieccs_collection_detail jcieccs_collection_detail_emergency_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail
    ADD CONSTRAINT jcieccs_collection_detail_emergency_loan_id_fkey FOREIGN KEY (emergency_loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_collection_detail jcieccs_collection_detail_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail
    ADD CONSTRAINT jcieccs_collection_detail_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.jcieccs_member(id);

--
-- Name: jcieccs_collection_detail jcieccs_collection_detail_term_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_collection_detail
    ADD CONSTRAINT jcieccs_collection_detail_term_loan_id_fkey FOREIGN KEY (term_loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_loan_interest_rate jcieccs_loan_interest_rate_loan_product_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_interest_rate
    ADD CONSTRAINT jcieccs_loan_interest_rate_loan_product_id_fkey FOREIGN KEY (loan_product_id) REFERENCES public.jcieccs_loan_product(id);

--
-- Name: jcieccs_loan jcieccs_loan_loan_product_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan
    ADD CONSTRAINT jcieccs_loan_loan_product_id_fkey FOREIGN KEY (loan_product_id) REFERENCES public.jcieccs_loan_product(id);

--
-- Name: jcieccs_loan jcieccs_loan_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan
    ADD CONSTRAINT jcieccs_loan_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.jcieccs_member(id);

--
-- Name: jcieccs_loan jcieccs_loan_parent_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan
    ADD CONSTRAINT jcieccs_loan_parent_loan_id_fkey FOREIGN KEY (parent_loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_collection_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_collection_detail_id_fkey FOREIGN KEY (collection_detail_id) REFERENCES public.jcieccs_collection_detail(id);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_recovery_allocation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_recovery_allocation_id_fkey FOREIGN KEY (recovery_allocation_id) REFERENCES public.jcieccs_recovery_allocation(id);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_recovery_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_recovery_id_fkey FOREIGN KEY (recovery_id) REFERENCES public.jcieccs_recovery(id);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_reversal_of_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_reversal_of_id_fkey FOREIGN KEY (reversal_of_id) REFERENCES public.jcieccs_loan_repayment(id);

--
-- Name: jcieccs_loan_repayment jcieccs_loan_repayment_schedule_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_repayment
    ADD CONSTRAINT jcieccs_loan_repayment_schedule_id_fkey FOREIGN KEY (schedule_id) REFERENCES public.jcieccs_loan_schedule(id);

--
-- Name: jcieccs_loan_schedule jcieccs_loan_schedule_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_loan_schedule
    ADD CONSTRAINT jcieccs_loan_schedule_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_reconciliation jcieccs_reconciliation_collection_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_reconciliation
    ADD CONSTRAINT jcieccs_reconciliation_collection_batch_id_fkey FOREIGN KEY (collection_batch_id) REFERENCES public.jcieccs_collection_batch(id);

--
-- Name: jcieccs_reconciliation jcieccs_reconciliation_collection_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_reconciliation
    ADD CONSTRAINT jcieccs_reconciliation_collection_detail_id_fkey FOREIGN KEY (collection_detail_id) REFERENCES public.jcieccs_collection_detail(id);

--
-- Name: jcieccs_reconciliation jcieccs_reconciliation_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_reconciliation
    ADD CONSTRAINT jcieccs_reconciliation_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_reconciliation jcieccs_reconciliation_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_reconciliation
    ADD CONSTRAINT jcieccs_reconciliation_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.jcieccs_member(id);

--
-- Name: jcieccs_recovery_allocation jcieccs_recovery_allocation_collection_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery_allocation
    ADD CONSTRAINT jcieccs_recovery_allocation_collection_detail_id_fkey FOREIGN KEY (collection_detail_id) REFERENCES public.jcieccs_collection_detail(id);

--
-- Name: jcieccs_recovery_allocation jcieccs_recovery_allocation_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery_allocation
    ADD CONSTRAINT jcieccs_recovery_allocation_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_recovery_allocation jcieccs_recovery_allocation_loan_schedule_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery_allocation
    ADD CONSTRAINT jcieccs_recovery_allocation_loan_schedule_id_fkey FOREIGN KEY (loan_schedule_id) REFERENCES public.jcieccs_loan_schedule(id);

--
-- Name: jcieccs_recovery_allocation jcieccs_recovery_allocation_recovery_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery_allocation
    ADD CONSTRAINT jcieccs_recovery_allocation_recovery_id_fkey FOREIGN KEY (recovery_id) REFERENCES public.jcieccs_recovery(id);

--
-- Name: jcieccs_recovery jcieccs_recovery_collection_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_collection_detail_id_fkey FOREIGN KEY (collection_detail_id) REFERENCES public.jcieccs_collection_detail(id);

--
-- Name: jcieccs_recovery jcieccs_recovery_cycle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_cycle_id_fkey FOREIGN KEY (cycle_id) REFERENCES public.hrms_payroll_cycle(id);

--
-- Name: jcieccs_recovery jcieccs_recovery_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.jcieccs_loan(id);

--
-- Name: jcieccs_recovery jcieccs_recovery_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.jcieccs_member(id);

--
-- Name: jcieccs_recovery jcieccs_recovery_reversal_of_recovery_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_recovery
    ADD CONSTRAINT jcieccs_recovery_reversal_of_recovery_id_fkey FOREIGN KEY (reversal_of_recovery_id) REFERENCES public.jcieccs_recovery(id);

--
-- Name: jcieccs_settlement jcieccs_settlement_exit_clearance_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_settlement
    ADD CONSTRAINT jcieccs_settlement_exit_clearance_item_id_fkey FOREIGN KEY (exit_clearance_item_id) REFERENCES public.exit_clearance_items(id);

--
-- Name: jcieccs_settlement jcieccs_settlement_exit_clearance_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_settlement
    ADD CONSTRAINT jcieccs_settlement_exit_clearance_request_id_fkey FOREIGN KEY (exit_clearance_request_id) REFERENCES public.exit_clearance_requests(id);

--
-- Name: jcieccs_settlement jcieccs_settlement_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_settlement
    ADD CONSTRAINT jcieccs_settlement_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.jcieccs_member(id);

--
-- Name: jcieccs_thrift_transaction jcieccs_thrift_transaction_collection_detail_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_thrift_transaction
    ADD CONSTRAINT jcieccs_thrift_transaction_collection_detail_id_fkey FOREIGN KEY (collection_detail_id) REFERENCES public.jcieccs_collection_detail(id);

--
-- Name: jcieccs_thrift_transaction jcieccs_thrift_transaction_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.jcieccs_thrift_transaction
    ADD CONSTRAINT jcieccs_thrift_transaction_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.jcieccs_member(id);

--
-- Name: late_condonation_batches late_condonation_batches_authority_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_batches
    ADD CONSTRAINT late_condonation_batches_authority_employee_id_fkey FOREIGN KEY (authority_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_batches late_condonation_batches_cycle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_batches
    ADD CONSTRAINT late_condonation_batches_cycle_id_fkey FOREIGN KEY (cycle_id) REFERENCES public.late_condonation_cycles(id);

--
-- Name: late_condonation_batches late_condonation_batches_forwarded_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_batches
    ADD CONSTRAINT late_condonation_batches_forwarded_by_employee_id_fkey FOREIGN KEY (forwarded_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_closed_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_closed_by_employee_id_fkey FOREIGN KEY (closed_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_compiled_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_compiled_by_employee_id_fkey FOREIGN KEY (compiled_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_forwarded_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_forwarded_by_employee_id_fkey FOREIGN KEY (forwarded_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_opened_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_opened_by_employee_id_fkey FOREIGN KEY (opened_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_posted_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_posted_by_employee_id_fkey FOREIGN KEY (posted_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_reviewed_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_reviewed_by_employee_id_fkey FOREIGN KEY (reviewed_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_cycles late_condonation_cycles_submitted_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_cycles
    ADD CONSTRAINT late_condonation_cycles_submitted_by_employee_id_fkey FOREIGN KEY (submitted_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_events late_condonation_events_actor_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_events
    ADD CONSTRAINT late_condonation_events_actor_employee_id_fkey FOREIGN KEY (actor_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_events late_condonation_events_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_events
    ADD CONSTRAINT late_condonation_events_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.late_condonation_batches(id);

--
-- Name: late_condonation_events late_condonation_events_cycle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_events
    ADD CONSTRAINT late_condonation_events_cycle_id_fkey FOREIGN KEY (cycle_id) REFERENCES public.late_condonation_cycles(id);

--
-- Name: late_condonation_events late_condonation_events_record_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_events
    ADD CONSTRAINT late_condonation_events_record_id_fkey FOREIGN KEY (record_id) REFERENCES public.late_condonation_records(id);

--
-- Name: late_condonation_records late_condonation_records_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.late_condonation_batches(id);

--
-- Name: late_condonation_records late_condonation_records_clarified_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_clarified_by_employee_id_fkey FOREIGN KEY (clarified_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_records late_condonation_records_cycle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_cycle_id_fkey FOREIGN KEY (cycle_id) REFERENCES public.late_condonation_cycles(id);

--
-- Name: late_condonation_records late_condonation_records_daily_attendance_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_daily_attendance_id_fkey FOREIGN KEY (daily_attendance_id) REFERENCES public.daily_attendance(id);

--
-- Name: late_condonation_records late_condonation_records_decided_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_decided_by_employee_id_fkey FOREIGN KEY (decided_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_records late_condonation_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_records late_condonation_records_penalty_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_penalty_ledger_entry_id_fkey FOREIGN KEY (penalty_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: late_condonation_records late_condonation_records_posted_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_posted_by_employee_id_fkey FOREIGN KEY (posted_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_records late_condonation_records_prepared_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_prepared_by_employee_id_fkey FOREIGN KEY (prepared_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_condonation_records late_condonation_records_reversal_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_condonation_records
    ADD CONSTRAINT late_condonation_records_reversal_ledger_entry_id_fkey FOREIGN KEY (reversal_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: late_penalty_reversal_events late_penalty_reversal_events_actor_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_events
    ADD CONSTRAINT late_penalty_reversal_events_actor_employee_id_fkey FOREIGN KEY (actor_employee_id) REFERENCES public.employees(id);

--
-- Name: late_penalty_reversal_events late_penalty_reversal_events_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_events
    ADD CONSTRAINT late_penalty_reversal_events_request_id_fkey FOREIGN KEY (request_id) REFERENCES public.late_penalty_reversal_requests(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_daily_attendance_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_daily_attendance_id_fkey FOREIGN KEY (daily_attendance_id) REFERENCES public.daily_attendance(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_decided_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_decided_by_employee_id_fkey FOREIGN KEY (decided_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_designated_approver_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_designated_approver_id_fkey FOREIGN KEY (designated_approver_id) REFERENCES public.employees(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_original_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_original_ledger_entry_id_fkey FOREIGN KEY (original_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_requested_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_requested_by_employee_id_fkey FOREIGN KEY (requested_by_employee_id) REFERENCES public.employees(id);

--
-- Name: late_penalty_reversal_requests late_penalty_reversal_requests_reversal_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.late_penalty_reversal_requests
    ADD CONSTRAINT late_penalty_reversal_requests_reversal_ledger_entry_id_fkey FOREIGN KEY (reversal_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_application_actions leave_application_actions_action_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_actions
    ADD CONSTRAINT leave_application_actions_action_by_fkey FOREIGN KEY (action_by) REFERENCES public.employees(id);

--
-- Name: leave_application_actions leave_application_actions_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_actions
    ADD CONSTRAINT leave_application_actions_application_id_fkey FOREIGN KEY (application_id) REFERENCES public.leave_applications(id);

--
-- Name: leave_application_actions leave_application_actions_forwarded_to_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_actions
    ADD CONSTRAINT leave_application_actions_forwarded_to_fkey FOREIGN KEY (forwarded_to) REFERENCES public.employees(id);

--
-- Name: leave_application_route_steps leave_application_route_steps_authority_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_authority_employee_id_fkey FOREIGN KEY (authority_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_application_route_steps leave_application_route_steps_authority_functional_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_authority_functional_role_id_fkey FOREIGN KEY (authority_functional_role_id) REFERENCES public.functional_role_master(role_id);

--
-- Name: leave_application_route_steps leave_application_route_steps_authority_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_authority_post_id_fkey FOREIGN KEY (authority_post_id) REFERENCES public.post_master(id);

--
-- Name: leave_application_route_steps leave_application_route_steps_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_leave_application_id_fkey FOREIGN KEY (leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: leave_application_route_steps leave_application_route_steps_rule_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_rule_id_fkey FOREIGN KEY (rule_id) REFERENCES public.leave_sanction_rules(id);

--
-- Name: leave_application_route_steps leave_application_route_steps_station_leave_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_application_route_steps
    ADD CONSTRAINT leave_application_route_steps_station_leave_request_id_fkey FOREIGN KEY (station_leave_request_id) REFERENCES public.station_leave_requests(id);

--
-- Name: leave_applications leave_applications_approver_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_approver_employee_id_fkey FOREIGN KEY (approver_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_applications leave_applications_approver_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_approver_post_id_fkey FOREIGN KEY (approver_post_id) REFERENCES public.post_master(id);

--
-- Name: leave_applications leave_applications_current_assigned_to_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_current_assigned_to_fkey FOREIGN KEY (current_assigned_to) REFERENCES public.employees(id);

--
-- Name: leave_applications leave_applications_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_applications leave_applications_fitness_document_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_fitness_document_id_fkey FOREIGN KEY (fitness_document_id) REFERENCES public.employee_documents(id);

--
-- Name: leave_applications leave_applications_fitness_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_fitness_verified_by_fkey FOREIGN KEY (fitness_verified_by) REFERENCES public.employees(id);

--
-- Name: leave_applications leave_applications_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: leave_applications leave_applications_medical_document_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_medical_document_id_fkey FOREIGN KEY (medical_document_id) REFERENCES public.employee_documents(id);

--
-- Name: leave_applications leave_applications_medical_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_medical_verified_by_fkey FOREIGN KEY (medical_verified_by) REFERENCES public.employees(id);

--
-- Name: leave_applications leave_applications_qualifying_parent_leave_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_qualifying_parent_leave_id_fkey FOREIGN KEY (qualifying_parent_leave_id) REFERENCES public.leave_applications(id);

--
-- Name: leave_applications leave_applications_rh_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_applications
    ADD CONSTRAINT leave_applications_rh_entry_id_fkey FOREIGN KEY (rh_entry_id) REFERENCES public.holidays(id);

--
-- Name: leave_authority_post_assignments leave_authority_post_assignments_authority_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_authority_post_assignments
    ADD CONSTRAINT leave_authority_post_assignments_authority_role_id_fkey FOREIGN KEY (authority_role_id) REFERENCES public.functional_role_master(role_id);

--
-- Name: leave_authority_post_assignments leave_authority_post_assignments_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_authority_post_assignments
    ADD CONSTRAINT leave_authority_post_assignments_office_id_fkey FOREIGN KEY (office_id) REFERENCES public.ro_master(id);

--
-- Name: leave_authority_post_assignments leave_authority_post_assignments_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_authority_post_assignments
    ADD CONSTRAINT leave_authority_post_assignments_post_id_fkey FOREIGN KEY (post_id) REFERENCES public.post_master(id);

--
-- Name: leave_balance_reconciliations leave_balance_reconciliations_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT leave_balance_reconciliations_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_balance_reconciliations leave_balance_reconciliations_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT leave_balance_reconciliations_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: leave_balance_reconciliations leave_balance_reconciliations_prepared_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT leave_balance_reconciliations_prepared_by_employee_id_fkey FOREIGN KEY (prepared_by_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_balance_reconciliations leave_balance_reconciliations_verified_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balance_reconciliations
    ADD CONSTRAINT leave_balance_reconciliations_verified_by_employee_id_fkey FOREIGN KEY (verified_by_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_balances leave_balances_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balances
    ADD CONSTRAINT leave_balances_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_balances leave_balances_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_balances
    ADD CONSTRAINT leave_balances_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: leave_baseline_initialization leave_baseline_initialization_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_baseline_initialization
    ADD CONSTRAINT leave_baseline_initialization_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_baseline_initialization leave_baseline_initialization_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_baseline_initialization
    ADD CONSTRAINT leave_baseline_initialization_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: leave_baseline_initialization leave_baseline_initialization_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_baseline_initialization
    ADD CONSTRAINT leave_baseline_initialization_verified_by_fkey FOREIGN KEY (verified_by) REFERENCES public.employees(id);

--
-- Name: leave_encashment_application leave_encashment_application_arrear_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_arrear_payroll_run_id_fkey FOREIGN KEY (arrear_payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: leave_encashment_application leave_encashment_application_da_rate_history_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_da_rate_history_id_fkey FOREIGN KEY (da_rate_history_id) REFERENCES public.da_rate_history(id);

--
-- Name: leave_encashment_application leave_encashment_application_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_encashment_application leave_encashment_application_finance_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_finance_approved_by_fkey FOREIGN KEY (finance_approved_by) REFERENCES public.employees(id);

--
-- Name: leave_encashment_application leave_encashment_application_hr_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_hr_approved_by_fkey FOREIGN KEY (hr_approved_by) REFERENCES public.employees(id);

--
-- Name: leave_encashment_application leave_encashment_application_parent_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_parent_application_id_fkey FOREIGN KEY (parent_application_id) REFERENCES public.leave_encashment_application(id);

--
-- Name: leave_encashment_application leave_encashment_application_payroll_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_payroll_batch_id_fkey FOREIGN KEY (payroll_batch_id) REFERENCES public.payroll_batches(id);

--
-- Name: leave_encashment_application leave_encashment_application_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_payroll_run_id_fkey FOREIGN KEY (payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: leave_encashment_application leave_encashment_application_reversal_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_reversal_ledger_entry_id_fkey FOREIGN KEY (reversal_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_encashment_application leave_encashment_application_service_book_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_encashment_application
    ADD CONSTRAINT leave_encashment_application_service_book_entry_id_fkey FOREIGN KEY (service_book_entry_id) REFERENCES public.employee_service_book(id);

--
-- Name: leave_entitlement_balance leave_entitlement_balance_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_entitlement_balance
    ADD CONSTRAINT leave_entitlement_balance_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_entitlement_balance leave_entitlement_balance_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_entitlement_balance
    ADD CONSTRAINT leave_entitlement_balance_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: leave_financial_events leave_financial_events_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_events
    ADD CONSTRAINT leave_financial_events_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.employees(id);

--
-- Name: leave_financial_events leave_financial_events_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_events
    ADD CONSTRAINT leave_financial_events_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_financial_events leave_financial_events_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_events
    ADD CONSTRAINT leave_financial_events_payroll_run_id_fkey FOREIGN KEY (payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: leave_financial_events leave_financial_events_reversal_of_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_events
    ADD CONSTRAINT leave_financial_events_reversal_of_id_fkey FOREIGN KEY (reversal_of_id) REFERENCES public.leave_financial_events(id);

--
-- Name: leave_financial_revisions leave_financial_revisions_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES public.employees(id);

--
-- Name: leave_financial_revisions leave_financial_revisions_calculated_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_calculated_by_fkey FOREIGN KEY (calculated_by) REFERENCES public.employees(id);

--
-- Name: leave_financial_revisions leave_financial_revisions_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_financial_revisions leave_financial_revisions_financial_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_financial_event_id_fkey FOREIGN KEY (financial_event_id) REFERENCES public.leave_financial_events(id);

--
-- Name: leave_financial_revisions leave_financial_revisions_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_financial_revisions
    ADD CONSTRAINT leave_financial_revisions_verified_by_fkey FOREIGN KEY (verified_by) REFERENCES public.employees(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_actor_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_actor_employee_id_fkey FOREIGN KEY (actor_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_approver_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_approver_employee_id_fkey FOREIGN KEY (approver_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_attested_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_attested_by_employee_id_fkey FOREIGN KEY (attested_by_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_attested_through_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_attested_through_entry_id_fkey FOREIGN KEY (attested_through_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_correction_of_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_correction_of_entry_id_fkey FOREIGN KEY (correction_of_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_encashment_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_encashment_application_id_fkey FOREIGN KEY (encashment_application_id) REFERENCES public.leave_encashment_application(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_related_daily_attendance_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_related_daily_attendance_id_fkey FOREIGN KEY (related_daily_attendance_id) REFERENCES public.daily_attendance(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_related_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_related_leave_application_id_fkey FOREIGN KEY (related_leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: leave_ledger_entries leave_ledger_entries_reversal_of_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_ledger_entries
    ADD CONSTRAINT leave_ledger_entries_reversal_of_entry_id_fkey FOREIGN KEY (reversal_of_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_ended_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_ended_by_employee_id_fkey FOREIGN KEY (ended_by_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_leave_application_id_fkey FOREIGN KEY (leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_link_officer_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_link_officer_employee_id_fkey FOREIGN KEY (link_officer_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_selected_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_selected_by_employee_id_fkey FOREIGN KEY (selected_by_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_superseded_by_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_superseded_by_id_fkey FOREIGN KEY (superseded_by_id) REFERENCES public.leave_link_officer_assignments(id);

--
-- Name: leave_link_officer_assignments leave_link_officer_assignments_supersedes_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_assignments
    ADD CONSTRAINT leave_link_officer_assignments_supersedes_id_fkey FOREIGN KEY (supersedes_id) REFERENCES public.leave_link_officer_assignments(id);

--
-- Name: leave_link_officer_events leave_link_officer_events_actor_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_events
    ADD CONSTRAINT leave_link_officer_events_actor_employee_id_fkey FOREIGN KEY (actor_employee_id) REFERENCES public.employees(id);

--
-- Name: leave_link_officer_events leave_link_officer_events_assignment_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_link_officer_events
    ADD CONSTRAINT leave_link_officer_events_assignment_id_fkey FOREIGN KEY (assignment_id) REFERENCES public.leave_link_officer_assignments(id);

--
-- Name: leave_sanction_rules leave_sanction_rules_applicant_functional_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_applicant_functional_role_id_fkey FOREIGN KEY (applicant_functional_role_id) REFERENCES public.functional_role_master(role_id);

--
-- Name: leave_sanction_rules leave_sanction_rules_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES public.employees(id);

--
-- Name: leave_sanction_rules leave_sanction_rules_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.employees(id);

--
-- Name: leave_sanction_rules leave_sanction_rules_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_department_id_fkey FOREIGN KEY (department_id) REFERENCES public.departments(id);

--
-- Name: leave_sanction_rules leave_sanction_rules_sanction_functional_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_sanction_functional_role_id_fkey FOREIGN KEY (sanction_functional_role_id) REFERENCES public.functional_role_master(role_id);

--
-- Name: leave_sanction_rules leave_sanction_rules_updated_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_sanction_rules
    ADD CONSTRAINT leave_sanction_rules_updated_by_fkey FOREIGN KEY (updated_by) REFERENCES public.employees(id);

--
-- Name: leave_type_cadre_eligibility leave_type_cadre_eligibility_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.leave_type_cadre_eligibility
    ADD CONSTRAINT leave_type_cadre_eligibility_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: loan_repayments loan_repayments_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.loan_repayments
    ADD CONSTRAINT loan_repayments_loan_id_fkey FOREIGN KEY (loan_id) REFERENCES public.employee_loans(id);

--
-- Name: loan_repayments loan_repayments_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.loan_repayments
    ADD CONSTRAINT loan_repayments_payroll_run_id_fkey FOREIGN KEY (payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: medical_claim_items medical_claim_items_medical_claim_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claim_items
    ADD CONSTRAINT medical_claim_items_medical_claim_id_fkey FOREIGN KEY (medical_claim_id) REFERENCES public.medical_claims(id);

--
-- Name: medical_claims medical_claims_dependent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claims
    ADD CONSTRAINT medical_claims_dependent_id_fkey FOREIGN KEY (dependent_id) REFERENCES public.employee_dependents(id);

--
-- Name: medical_claims medical_claims_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.medical_claims
    ADD CONSTRAINT medical_claims_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: mobile_punches mobile_punches_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.mobile_punches
    ADD CONSTRAINT mobile_punches_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: movement_lpc_records movement_lpc_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records
    ADD CONSTRAINT movement_lpc_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: movement_lpc_records movement_lpc_records_generated_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records
    ADD CONSTRAINT movement_lpc_records_generated_by_fkey FOREIGN KEY (generated_by) REFERENCES public.employees(id);

--
-- Name: movement_lpc_records movement_lpc_records_movement_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_lpc_records
    ADD CONSTRAINT movement_lpc_records_movement_id_fkey FOREIGN KEY (movement_id) REFERENCES public.employee_movement_records(id);

--
-- Name: movement_orders movement_orders_signed_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.movement_orders
    ADD CONSTRAINT movement_orders_signed_by_employee_id_fkey FOREIGN KEY (signed_by_employee_id) REFERENCES public.employees(id);

--
-- Name: outsourced_deployments outsourced_deployments_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_deployments
    ADD CONSTRAINT outsourced_deployments_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: outsourced_deployments outsourced_deployments_scale_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_deployments
    ADD CONSTRAINT outsourced_deployments_scale_code_fkey FOREIGN KEY (scale_code) REFERENCES public.grade_scale_master(scale_code);

--
-- Name: outsourced_deployments outsourced_deployments_vendor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_deployments
    ADD CONSTRAINT outsourced_deployments_vendor_id_fkey FOREIGN KEY (vendor_id) REFERENCES public.vendor_master(id);

--
-- Name: outsourced_salary_breakdown outsourced_salary_breakdown_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.outsourced_salary_breakdown
    ADD CONSTRAINT outsourced_salary_breakdown_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: password_credential_tokens password_credential_tokens_initiated_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credential_tokens
    ADD CONSTRAINT password_credential_tokens_initiated_by_user_id_fkey FOREIGN KEY (initiated_by_user_id) REFERENCES public.application_users(id);

--
-- Name: password_credential_tokens password_credential_tokens_revoked_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credential_tokens
    ADD CONSTRAINT password_credential_tokens_revoked_by_user_id_fkey FOREIGN KEY (revoked_by_user_id) REFERENCES public.application_users(id);

--
-- Name: password_credential_tokens password_credential_tokens_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credential_tokens
    ADD CONSTRAINT password_credential_tokens_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.application_users(id);

--
-- Name: password_credentials password_credentials_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_credentials
    ADD CONSTRAINT password_credentials_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.application_users(id);

--
-- Name: payroll_batches payroll_batches_finance_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_batches
    ADD CONSTRAINT payroll_batches_finance_approved_by_fkey FOREIGN KEY (finance_approved_by) REFERENCES public.employees(id);

--
-- Name: payroll_batches payroll_batches_hr_finalized_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_batches
    ADD CONSTRAINT payroll_batches_hr_finalized_by_fkey FOREIGN KEY (hr_finalized_by) REFERENCES public.employees(id);

--
-- Name: payroll_edit_logs payroll_edit_logs_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs
    ADD CONSTRAINT payroll_edit_logs_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.payroll_batches(id) ON DELETE CASCADE;

--
-- Name: payroll_edit_logs payroll_edit_logs_edited_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs
    ADD CONSTRAINT payroll_edit_logs_edited_by_fkey FOREIGN KEY (edited_by) REFERENCES public.employees(id);

--
-- Name: payroll_edit_logs payroll_edit_logs_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs
    ADD CONSTRAINT payroll_edit_logs_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: payroll_edit_logs payroll_edit_logs_head_count_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs
    ADD CONSTRAINT payroll_edit_logs_head_count_fkey FOREIGN KEY (head_count) REFERENCES public.payroll_salary_heads(head_count);

--
-- Name: payroll_edit_logs payroll_edit_logs_tran_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_edit_logs
    ADD CONSTRAINT payroll_edit_logs_tran_id_fkey FOREIGN KEY (tran_id) REFERENCES public.payroll_monthly_records(tran_id) ON DELETE CASCADE;

--
-- Name: payroll_monthly_adjustments payroll_monthly_adjustments_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments
    ADD CONSTRAINT payroll_monthly_adjustments_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.payroll_batches(id) ON DELETE CASCADE;

--
-- Name: payroll_monthly_adjustments payroll_monthly_adjustments_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments
    ADD CONSTRAINT payroll_monthly_adjustments_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: payroll_monthly_adjustments payroll_monthly_adjustments_entered_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments
    ADD CONSTRAINT payroll_monthly_adjustments_entered_by_fkey FOREIGN KEY (entered_by) REFERENCES public.employees(id);

--
-- Name: payroll_monthly_adjustments payroll_monthly_adjustments_head_count_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_adjustments
    ADD CONSTRAINT payroll_monthly_adjustments_head_count_fkey FOREIGN KEY (head_count) REFERENCES public.payroll_salary_heads(head_count);

--
-- Name: payroll_monthly_head_items payroll_monthly_head_items_head_count_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_head_items
    ADD CONSTRAINT payroll_monthly_head_items_head_count_fkey FOREIGN KEY (head_count) REFERENCES public.payroll_salary_heads(head_count);

--
-- Name: payroll_monthly_head_items payroll_monthly_head_items_tran_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_head_items
    ADD CONSTRAINT payroll_monthly_head_items_tran_id_fkey FOREIGN KEY (tran_id) REFERENCES public.payroll_monthly_records(tran_id) ON DELETE CASCADE;

--
-- Name: payroll_monthly_records payroll_monthly_records_batch_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_records
    ADD CONSTRAINT payroll_monthly_records_batch_id_fkey FOREIGN KEY (batch_id) REFERENCES public.payroll_batches(id) ON DELETE CASCADE;

--
-- Name: payroll_monthly_records payroll_monthly_records_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_records
    ADD CONSTRAINT payroll_monthly_records_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: payroll_monthly_statutory_items payroll_monthly_statutory_items_stat_head_count_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_statutory_items
    ADD CONSTRAINT payroll_monthly_statutory_items_stat_head_count_fkey FOREIGN KEY (stat_head_count) REFERENCES public.payroll_statutory_heads(stat_head_count);

--
-- Name: payroll_monthly_statutory_items payroll_monthly_statutory_items_tran_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_monthly_statutory_items
    ADD CONSTRAINT payroll_monthly_statutory_items_tran_id_fkey FOREIGN KEY (tran_id) REFERENCES public.payroll_monthly_records(tran_id) ON DELETE CASCADE;

--
-- Name: payroll_movement_inputs payroll_movement_inputs_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs
    ADD CONSTRAINT payroll_movement_inputs_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: payroll_movement_inputs payroll_movement_inputs_movement_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs
    ADD CONSTRAINT payroll_movement_inputs_movement_id_fkey FOREIGN KEY (movement_id) REFERENCES public.employee_movement_records(id);

--
-- Name: payroll_movement_inputs payroll_movement_inputs_receiving_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs
    ADD CONSTRAINT payroll_movement_inputs_receiving_office_id_fkey FOREIGN KEY (receiving_office_id) REFERENCES public.ro_master(id);

--
-- Name: payroll_movement_inputs payroll_movement_inputs_releasing_office_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_movement_inputs
    ADD CONSTRAINT payroll_movement_inputs_releasing_office_id_fkey FOREIGN KEY (releasing_office_id) REFERENCES public.ro_master(id);

--
-- Name: payroll_procurement_allowance_rates payroll_procurement_allowance_rates_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_procurement_allowance_rates
    ADD CONSTRAINT payroll_procurement_allowance_rates_designation_id_fkey FOREIGN KEY (designation_id) REFERENCES public.designations(id) ON DELETE RESTRICT;

--
-- Name: payroll_ptax_slabs payroll_ptax_slabs_state_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_ptax_slabs
    ADD CONSTRAINT payroll_ptax_slabs_state_code_fkey FOREIGN KEY (state_code) REFERENCES public.state_master(state_code) ON DELETE RESTRICT;

--
-- Name: payroll_tax_overrides payroll_tax_overrides_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_tax_overrides
    ADD CONSTRAINT payroll_tax_overrides_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE RESTRICT;

--
-- Name: payroll_transport_allowance_rates payroll_transport_allowance_rates_grade_scale_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payroll_transport_allowance_rates
    ADD CONSTRAINT payroll_transport_allowance_rates_grade_scale_id_fkey FOREIGN KEY (grade_scale_id) REFERENCES public.grade_scale_master(id) ON DELETE RESTRICT;

--
-- Name: payslip_items payslip_items_payslip_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslip_items
    ADD CONSTRAINT payslip_items_payslip_id_fkey FOREIGN KEY (payslip_id) REFERENCES public.payslips(id);

--
-- Name: payslip_items payslip_items_salary_head_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslip_items
    ADD CONSTRAINT payslip_items_salary_head_id_fkey FOREIGN KEY (salary_head_id) REFERENCES public.salary_head_master(id);

--
-- Name: payslips payslips_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslips
    ADD CONSTRAINT payslips_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: payslips payslips_payroll_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payslips
    ADD CONSTRAINT payslips_payroll_run_id_fkey FOREIGN KEY (payroll_run_id) REFERENCES public.payroll_runs(id);

--
-- Name: pf_diversions pf_diversions_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pf_diversions
    ADD CONSTRAINT pf_diversions_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: pf_diversions pf_diversions_linked_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.pf_diversions
    ADD CONSTRAINT pf_diversions_linked_loan_id_fkey FOREIGN KEY (linked_loan_id) REFERENCES public.employee_loans(id);

--
-- Name: post_incumbency post_incumbency_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_incumbency
    ADD CONSTRAINT post_incumbency_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: post_incumbency post_incumbency_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_incumbency
    ADD CONSTRAINT post_incumbency_post_id_fkey FOREIGN KEY (post_id) REFERENCES public.post_master(id);

--
-- Name: post_master post_master_accepting_authority_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_accepting_authority_post_id_fkey FOREIGN KEY (accepting_authority_post_id) REFERENCES public.post_master(id) ON DELETE SET NULL;

--
-- Name: post_master post_master_administrative_reporting_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_administrative_reporting_post_id_fkey FOREIGN KEY (administrative_reporting_post_id) REFERENCES public.post_master(id) ON DELETE SET NULL;

--
-- Name: post_master post_master_department_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_department_id_fkey FOREIGN KEY (department_id) REFERENCES public.departments(id) ON UPDATE CASCADE ON DELETE RESTRICT;

--
-- Name: post_master post_master_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_designation_id_fkey FOREIGN KEY (designation_id) REFERENCES public.designations(id) ON UPDATE CASCADE ON DELETE RESTRICT;

--
-- Name: post_master post_master_dpc_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_dpc_id_fkey FOREIGN KEY (dpc_id) REFERENCES public.dpc_master(id) ON UPDATE CASCADE ON DELETE SET NULL;

--
-- Name: post_master post_master_operational_reporting_post_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_operational_reporting_post_id_fkey FOREIGN KEY (operational_reporting_post_id) REFERENCES public.post_master(id) ON DELETE SET NULL;

--
-- Name: post_master post_master_ro_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.post_master
    ADD CONSTRAINT post_master_ro_id_fkey FOREIGN KEY (ro_id) REFERENCES public.ro_master(id) ON UPDATE CASCADE ON DELETE SET NULL;

--
-- Name: registered_devices registered_devices_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.registered_devices
    ADD CONSTRAINT registered_devices_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES public.employees(id);

--
-- Name: registered_devices registered_devices_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.registered_devices
    ADD CONSTRAINT registered_devices_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: regular_pay_fixations regular_pay_fixations_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.regular_pay_fixations
    ADD CONSTRAINT regular_pay_fixations_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON DELETE CASCADE;

--
-- Name: regular_pay_fixations regular_pay_fixations_scale_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.regular_pay_fixations
    ADD CONSTRAINT regular_pay_fixations_scale_code_fkey FOREIGN KEY (scale_code) REFERENCES public.grade_scale_master(scale_code);

--
-- Name: role_permissions role_permissions_permission_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permissions
    ADD CONSTRAINT role_permissions_permission_code_fkey FOREIGN KEY (permission_code) REFERENCES public.permissions(code);

--
-- Name: role_permissions role_permissions_role_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permissions
    ADD CONSTRAINT role_permissions_role_code_fkey FOREIGN KEY (role_code) REFERENCES public.roles(code);

--
-- Name: staging_legacy_loan_transactions staging_legacy_loan_transactions_staging_loan_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_loan_transactions
    ADD CONSTRAINT staging_legacy_loan_transactions_staging_loan_id_fkey FOREIGN KEY (staging_loan_id) REFERENCES public.staging_legacy_loans(id);

--
-- Name: staging_legacy_salary_heads staging_legacy_salary_heads_staging_salary_month_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.staging_legacy_salary_heads
    ADD CONSTRAINT staging_legacy_salary_heads_staging_salary_month_id_fkey FOREIGN KEY (staging_salary_month_id) REFERENCES public.staging_legacy_salary_months(id);

--
-- Name: station_leave_requests station_leave_requests_current_assigned_to_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_current_assigned_to_fkey FOREIGN KEY (current_assigned_to) REFERENCES public.employees(id);

--
-- Name: station_leave_requests station_leave_requests_decided_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_decided_by_employee_id_fkey FOREIGN KEY (decided_by_employee_id) REFERENCES public.employees(id);

--
-- Name: station_leave_requests station_leave_requests_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: station_leave_requests station_leave_requests_linked_leave_application_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_linked_leave_application_id_fkey FOREIGN KEY (linked_leave_application_id) REFERENCES public.leave_applications(id);

--
-- Name: station_leave_requests station_leave_requests_reporting_authority_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_reporting_authority_id_fkey FOREIGN KEY (reporting_authority_id) REFERENCES public.employees(id);

--
-- Name: station_leave_requests station_leave_requests_return_confirmed_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.station_leave_requests
    ADD CONSTRAINT station_leave_requests_return_confirmed_by_employee_id_fkey FOREIGN KEY (return_confirmed_by_employee_id) REFERENCES public.employees(id);

--
-- Name: statutory_leave_accrual_results statutory_leave_accrual_results_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results
    ADD CONSTRAINT statutory_leave_accrual_results_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: statutory_leave_accrual_results statutory_leave_accrual_results_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results
    ADD CONSTRAINT statutory_leave_accrual_results_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: statutory_leave_accrual_results statutory_leave_accrual_results_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results
    ADD CONSTRAINT statutory_leave_accrual_results_ledger_entry_id_fkey FOREIGN KEY (ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: statutory_leave_accrual_results statutory_leave_accrual_results_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_results
    ADD CONSTRAINT statutory_leave_accrual_results_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.statutory_leave_accrual_runs(id);

--
-- Name: statutory_leave_accrual_runs statutory_leave_accrual_runs_initiated_by_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_runs
    ADD CONSTRAINT statutory_leave_accrual_runs_initiated_by_employee_id_fkey FOREIGN KEY (initiated_by_employee_id) REFERENCES public.employees(id);

--
-- Name: statutory_leave_accrual_runs statutory_leave_accrual_runs_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_accrual_runs
    ADD CONSTRAINT statutory_leave_accrual_runs_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: statutory_leave_reconciliation_runs statutory_leave_reconciliation_runs_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_reconciliation_runs
    ADD CONSTRAINT statutory_leave_reconciliation_runs_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: statutory_leave_reconciliation_runs statutory_leave_reconciliation_runs_leave_type_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_reconciliation_runs
    ADD CONSTRAINT statutory_leave_reconciliation_runs_leave_type_id_fkey FOREIGN KEY (leave_type_id) REFERENCES public.leave_types(id);

--
-- Name: statutory_leave_reconciliation_runs statutory_leave_reconciliation_runs_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_leave_reconciliation_runs
    ADD CONSTRAINT statutory_leave_reconciliation_runs_ledger_entry_id_fkey FOREIGN KEY (ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: statutory_roles statutory_roles_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.statutory_roles
    ADD CONSTRAINT statutory_roles_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_authorizer_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_authorizer_employee_id_fkey FOREIGN KEY (authorizer_employee_id) REFERENCES public.employees(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_leave_financial_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_leave_financial_event_id_fkey FOREIGN KEY (leave_financial_event_id) REFERENCES public.leave_financial_events(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_maker_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_maker_employee_id_fkey FOREIGN KEY (maker_employee_id) REFERENCES public.employees(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_paid_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_paid_by_fkey FOREIGN KEY (paid_by) REFERENCES public.employees(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_payee_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_payee_verified_by_fkey FOREIGN KEY (payee_verified_by) REFERENCES public.employees(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_reversal_of_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_reversal_of_id_fkey FOREIGN KEY (reversal_of_id) REFERENCES public.supplementary_disbursements(id);

--
-- Name: supplementary_disbursements supplementary_disbursements_service_book_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.supplementary_disbursements
    ADD CONSTRAINT supplementary_disbursements_service_book_entry_id_fkey FOREIGN KEY (service_book_entry_id) REFERENCES public.employee_service_book(id);

--
-- Name: tada_claims tada_claims_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_claims
    ADD CONSTRAINT tada_claims_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: tada_claims tada_claims_tour_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_claims
    ADD CONSTRAINT tada_claims_tour_request_id_fkey FOREIGN KEY (tour_request_id) REFERENCES public.tour_requests(id);

--
-- Name: tada_rate_master tada_rate_master_designation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tada_rate_master
    ADD CONSTRAINT tada_rate_master_designation_id_fkey FOREIGN KEY (designation_id) REFERENCES public.designations(id);

--
-- Name: terminal_leave_verification_certificates terminal_leave_verification_certifica_verifier_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_leave_verification_certificates
    ADD CONSTRAINT terminal_leave_verification_certifica_verifier_employee_id_fkey FOREIGN KEY (verifier_employee_id) REFERENCES public.employees(id);

--
-- Name: terminal_leave_verification_certificates terminal_leave_verification_certificates_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_leave_verification_certificates
    ADD CONSTRAINT terminal_leave_verification_certificates_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: terminal_leave_verification_certificates terminal_leave_verification_certificates_settlement_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_leave_verification_certificates
    ADD CONSTRAINT terminal_leave_verification_certificates_settlement_id_fkey FOREIGN KEY (settlement_id) REFERENCES public.terminal_settlements(id);

--
-- Name: terminal_settlement_beneficiaries terminal_settlement_beneficiaries_settlement_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlement_beneficiaries
    ADD CONSTRAINT terminal_settlement_beneficiaries_settlement_id_fkey FOREIGN KEY (settlement_id) REFERENCES public.terminal_settlements(id) ON DELETE CASCADE;

--
-- Name: terminal_settlements terminal_settlements_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES public.employees(id);

--
-- Name: terminal_settlements terminal_settlements_clearance_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_clearance_request_id_fkey FOREIGN KEY (clearance_request_id) REFERENCES public.exit_clearance_requests(id);

--
-- Name: terminal_settlements terminal_settlements_disbursed_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_disbursed_by_fkey FOREIGN KEY (disbursed_by) REFERENCES public.employees(id);

--
-- Name: terminal_settlements terminal_settlements_el_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_el_ledger_entry_id_fkey FOREIGN KEY (el_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: terminal_settlements terminal_settlements_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: terminal_settlements terminal_settlements_hpl_ledger_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_hpl_ledger_entry_id_fkey FOREIGN KEY (hpl_ledger_entry_id) REFERENCES public.leave_ledger_entries(id);

--
-- Name: terminal_settlements terminal_settlements_leave_financial_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_leave_financial_event_id_fkey FOREIGN KEY (leave_financial_event_id) REFERENCES public.leave_financial_events(id);

--
-- Name: terminal_settlements terminal_settlements_prepared_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_prepared_by_fkey FOREIGN KEY (prepared_by) REFERENCES public.employees(id);

--
-- Name: terminal_settlements terminal_settlements_service_book_entry_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.terminal_settlements
    ADD CONSTRAINT terminal_settlements_service_book_entry_id_fkey FOREIGN KEY (service_book_entry_id) REFERENCES public.employee_service_book(id);

--
-- Name: tour_requests tour_requests_employee_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tour_requests
    ADD CONSTRAINT tour_requests_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id);

--
-- Name: user_invitations user_invitations_initiated_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitations
    ADD CONSTRAINT user_invitations_initiated_by_user_id_fkey FOREIGN KEY (initiated_by_user_id) REFERENCES public.application_users(id);

--
-- Name: user_invitations user_invitations_revoked_by_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitations
    ADD CONSTRAINT user_invitations_revoked_by_user_id_fkey FOREIGN KEY (revoked_by_user_id) REFERENCES public.application_users(id);

--
-- Name: user_invitations user_invitations_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitations
    ADD CONSTRAINT user_invitations_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.application_users(id);

--
-- Name: user_role_assignments user_role_assignments_assigned_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role_assignments
    ADD CONSTRAINT user_role_assignments_assigned_by_fkey FOREIGN KEY (assigned_by) REFERENCES public.application_users(id);

--
-- Name: user_role_assignments user_role_assignments_revoked_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role_assignments
    ADD CONSTRAINT user_role_assignments_revoked_by_fkey FOREIGN KEY (revoked_by) REFERENCES public.application_users(id);

--
-- Name: user_role_assignments user_role_assignments_role_code_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role_assignments
    ADD CONSTRAINT user_role_assignments_role_code_fkey FOREIGN KEY (role_code) REFERENCES public.roles(code);

--
-- Name: user_role_assignments user_role_assignments_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role_assignments
    ADD CONSTRAINT user_role_assignments_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.application_users(id);

--
-- PostgreSQL database dump complete
--



-- ============================ REFERENCE DATA (seeded by the legacy migrations) ============================
INSERT INTO public.cpf_loan_recovery_policy (id, commencement_mode, principal_installments_per_interest_installment, effective_from, effective_to, remarks, created_at, updated_at) VALUES (1, 'NEXT_PAYROLL_MONTH_AFTER_DISBURSEMENT', 12, '2011-04-01', NULL, 'Default JCI CPF Trust loan recovery policy - recovery starts the payroll month after disbursement; one interest instalment recovered for every 12 principal instalments recovered.', '2026-09-13 07:16:56.9403+00', '2026-09-13 07:16:56.9403+00');
INSERT INTO public.cpf_payroll_deduction_cap (id, normal_percent, cooperative_percent, applicability, legal_reference, effective_from, effective_to, remarks, created_at) VALUES (1, 50.00, 75.00, 'All CPF Trust refundable loan/advance recoveries', 'REQUIRES_CONFIRMATION - no confirmed JCI/statutory source found in this codebase', '2020-04-01', NULL, 'INITIAL JCI CPF TRUST CONFIGURATION - placeholder pending Trust/legal confirmation.', '2026-09-13 02:49:21.853174+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('c56afb6d-16ee-474c-ab01-714ba7a942a7', 'HOD', 'Head of Department', 'FUNCTIONAL', true, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('90ef8c49-0440-4afb-a16b-6ee34f9b4bcc', 'CISO', 'Chief Information Security Officer', 'STATUTORY', false, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('ce440052-7ebf-44df-b97c-12af0dce3cac', 'CPIO', 'Central Public Information Officer', 'STATUTORY', false, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('46a86390-57de-4a14-b711-9f606e05bb67', 'FAA', 'First Appellate Authority', 'STATUTORY', false, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('a7f8dd08-d925-4d39-8d01-74aecc9066c6', 'BOT_SEC', 'Board of Trustees Secretary', 'TRUST', true, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('46b703f9-c2c9-45ba-b48e-32bf4dcbec2a', 'HINDI_OFFICER', 'Hindi Officer (Rajbhasha Adhikari)', 'STATUTORY', false, false, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('58174c7d-b6d1-4fbe-a7bc-ed7881460792', 'VIGILANCE_OFFICER', 'Part-time Vigilance Officer (PTVO)', 'GOVERNANCE', false, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('3240e5cd-830a-4941-a215-1c8ed22bf10c', 'ZONAL_MGR', 'Zonal Manager', 'FUNCTIONAL', true, true, true, '2026-09-03 06:01:56.259245+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('ddeec251-66b9-4243-ab79-69485e29b8b8', 'MANAGING_DIRECTOR', 'Managing Director', 'FUNCTIONAL', true, true, true, '2026-09-18 17:01:44.565586+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('bd2fdb34-934b-42db-9182-f43d92bb0bf7', 'DIRECTOR_FINANCE', 'Director (Finance)', 'FUNCTIONAL', true, true, true, '2026-09-18 17:01:44.565586+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('f3e43b8d-2f72-4c80-aa53-af1f26b20ca1', 'CHIEF_VIGILANCE_OFFICER', 'Chief Vigilance Officer', 'GOVERNANCE', false, true, true, '2026-09-18 17:01:44.565586+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('4deb04a3-6761-4755-9f0e-29fa10fd410f', 'GM_OPERATIONS_MARKETING', 'General Manager (Operations/Marketing)', 'FUNCTIONAL', true, true, true, '2026-09-18 17:01:44.565586+00');
INSERT INTO public.functional_role_master (role_id, role_code, role_name, role_category, has_financial_delegation, has_administrative_delegation, is_active, created_at) VALUES ('df5b6b54-064c-480c-ae53-3492894d2f7c', 'REGIONAL_MANAGER', 'Regional Manager', 'FUNCTIONAL', true, true, true, '2026-09-18 17:01:44.565586+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (1, 'E9', 'BOARD', 1, true, 160000.00, 290000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (2, 'E8', 'BOARD', 2, true, 120000.00, 280000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (3, 'E7', 'EXECUTIVE', 3, false, 100000.00, 260000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (4, 'E6', 'EXECUTIVE', 4, false, 90000.00, 240000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (5, 'E5', 'EXECUTIVE', 5, false, 80000.00, 220000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (6, 'E4', 'EXECUTIVE', 6, false, 70000.00, 200000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (7, 'E3', 'EXECUTIVE', 7, false, 60000.00, 180000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (8, 'E2', 'EXECUTIVE', 8, false, 50000.00, 160000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (9, 'E1', 'EXECUTIVE', 9, false, 40000.00, 140000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (10, 'E0', 'EXECUTIVE', 10, false, 30000.00, 120000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (11, 'S5', 'STAFF', 11, false, 28600.00, 115000.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (12, 'S4', 'STAFF', 12, false, 23000.00, 92500.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (13, 'S3', 'STAFF', 13, false, 21500.00, 86500.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (14, 'S2', 'STAFF', 14, false, 20000.00, 80500.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.grade_scale_master (id, scale_code, cadre, hierarchy_level, is_board_level, minimum_basic, maximum_basic, increment_rate, scale_type, effective_date, contractual_lumpsum, outsourced_ctc, is_active, created_at, updated_at) VALUES (15, 'S1', 'STAFF', 15, false, 19000.00, 76500.00, 3.00, 'IDA', '2017-01-01', NULL, NULL, true, '2026-09-04 09:19:47.617247+00', '2026-09-04 09:19:47.617247+00');
INSERT INTO public.jcieccs_loan_product (id, product_code, product_name, loan_prefix, max_amount, max_tenure_months, repayment_start_rule, interest_method, principal_multiple, topup_allowed, topup_min_repaid_pct, active, effective_from, effective_to, created_at, updated_at) VALUES (1, 'EMERGENCY', 'Emergency Loan', 'EM', 70000.00, 10, 'NEXT_CYCLE', 'REDUCING_MONTHLY', 10, false, 0.00, true, '2026-09-13', NULL, '2026-09-13 17:04:34.194542+00', '2026-09-13 17:04:34.194542+00');
INSERT INTO public.jcieccs_loan_product (id, product_code, product_name, loan_prefix, max_amount, max_tenure_months, repayment_start_rule, interest_method, principal_multiple, topup_allowed, topup_min_repaid_pct, active, effective_from, effective_to, created_at, updated_at) VALUES (2, 'TERM', 'Term Loan', 'TE', 500000.00, 60, 'DISBURSEMENT_CYCLE', 'REDUCING_MONTHLY', 10, true, 60.00, true, '2026-09-13', NULL, '2026-09-13 17:04:34.194542+00', '2026-09-13 17:04:34.194542+00');
INSERT INTO public.jcieccs_loan_interest_rate (id, loan_product_id, annual_interest_rate, effective_from, effective_to, approved_reference, created_at, created_by) VALUES (1, 1, 10.0000, '2026-09-13', NULL, 'Default seed rate - not confirmed JCIECCS board policy', '2026-09-13 18:17:18.306872+00', NULL);
INSERT INTO public.jcieccs_loan_interest_rate (id, loan_product_id, annual_interest_rate, effective_from, effective_to, approved_reference, created_at, created_by) VALUES (2, 2, 10.0000, '2026-09-13', NULL, 'Default seed rate - not confirmed JCIECCS board policy', '2026-09-13 18:17:18.306872+00', NULL);
INSERT INTO public.late_penalty_condonation_policy (id, condonation_window_working_days, effective_from, source_reference, created_at) VALUES (1, 3, '2000-01-01', 'Condonation request must be raised within 3 working days of the late attendance (configurable here; add a later effective_from row to change)', '2026-09-20 07:51:22.235318+00');
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (1, 'CL', 'Casual Leave', 8.0, NULL, false, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-08-24 12:45:27.751351+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (9, 'LWP', 'Leave Without Pay / Dies-Non', 0.0, NULL, false, NULL, true, '2026-08-24 13:09:22.551155+00', '2026-08-24 13:09:22.551155+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (2, 'EL', 'Earned Leave', 30.0, 300, true, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:28:52.197879+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (5, 'COMMUTED', 'Commuted Leave', 0.0, NULL, false, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:29:09.106985+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (3, 'HPL', 'Half Pay Leave', 20.0, NULL, false, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:29:17.172108+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (4, 'RH', 'Restricted Holiday', 2.0, NULL, false, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:29:41.738402+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (8, 'CCL', 'Child Care Leave', 0.0, NULL, false, 730, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:29:49.850963+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (7, 'PATERNITY', 'Paternity Leave', 15.0, NULL, false, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:30:01.467581+00', NULL);
INSERT INTO public.leave_types (id, code, name, annual_quota, max_accumulation_days, is_encashable, career_limit_days, is_active, created_at, updated_at, deleted_at) VALUES (6, 'MATERNITY', 'Maternity Leave', 180.0, NULL, false, NULL, true, '2026-08-24 12:45:27.751351+00', '2026-09-04 11:30:09.866852+00', NULL);
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (1, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (1, 'CASUAL');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (1, 'CONTRACTUAL');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (1, 'OUTSOURCED');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (9, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (9, 'CASUAL');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (9, 'CONTRACTUAL');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (9, 'OUTSOURCED');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (2, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (5, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (3, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (4, 'CASUAL');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (4, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (4, 'CONTRACTUAL');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (8, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (7, 'REGULAR');
INSERT INTO public.leave_type_cadre_eligibility (leave_type_id, employment_category) VALUES (6, 'REGULAR');
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (1, 'FESTIVAL', 'Festival Advance', 0.00, 10, false, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (2, 'FLOOD', 'Flood/Calamity Advance', 0.00, 10, false, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (3, 'CPF_SECURED', 'CPF Secured Loan', 8.00, 48, true, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (4, 'COOP_TERM', 'Co-operative Term Loan', 10.00, 60, true, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (5, 'COOP_EMERGENCY', 'Co-operative Emergency Loan', 10.00, 24, true, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (6, 'HBL', 'House Building Loan', 7.50, 180, true, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.loan_type_master (id, code, name, interest_rate_annual, max_installments, is_reducing_balance, is_active, created_at, updated_at, deleted_at) VALUES (7, 'NON_REFUNDABLE_PF', 'Non-Refundable PF Withdrawal', 0.00, 1, false, true, '2026-08-23 19:06:05.548704+00', '2026-08-23 19:06:05.548704+00', NULL);
INSERT INTO public.office_timing_config (id, effective_from, start_time, flex_grace_time, late_concession_time, early_concession_time, end_time, full_day_minutes, half_day_minutes, monthly_concession_cap, is_active, created_at, updated_at) VALUES (1, '2020-01-01', '09:45:00', '10:15:00', '10:45:00', '17:15:00', '18:15:00', 510, 255, 2, true, '2026-09-02 05:38:45.06679+00', '2026-09-02 05:38:45.06679+00');
INSERT INTO public.payroll_hra_rates (id, city_class, rate_percentage, min_amount, effective_from, effective_to, remarks, created_at, updated_at) VALUES (1, 'X', 27.00, 5400.00, '2021-07-01', '2023-12-31', 'Class X (Kolkata/Metros) - DA <= 50% slab', '2026-09-06 15:59:54.24644+00', '2026-09-06 15:59:54.24644+00');
INSERT INTO public.payroll_hra_rates (id, city_class, rate_percentage, min_amount, effective_from, effective_to, remarks, created_at, updated_at) VALUES (2, 'Y', 18.00, 3600.00, '2021-07-01', '2023-12-31', 'Class Y (Tier-2 Cities) - DA <= 50% slab', '2026-09-06 15:59:54.24644+00', '2026-09-06 15:59:54.24644+00');
INSERT INTO public.payroll_hra_rates (id, city_class, rate_percentage, min_amount, effective_from, effective_to, remarks, created_at, updated_at) VALUES (3, 'Z', 9.00, 1800.00, '2021-07-01', '2023-12-31', 'Class Z (Rural/DPCs) - DA <= 50% slab', '2026-09-06 15:59:54.24644+00', '2026-09-06 15:59:54.24644+00');
INSERT INTO public.payroll_hra_rates (id, city_class, rate_percentage, min_amount, effective_from, effective_to, remarks, created_at, updated_at) VALUES (4, 'X', 30.00, 6750.00, '2024-01-01', NULL, 'Class X (Kolkata/Metros) - DA > 50% slab', '2026-09-06 15:59:54.24644+00', '2026-09-06 15:59:54.24644+00');
INSERT INTO public.payroll_hra_rates (id, city_class, rate_percentage, min_amount, effective_from, effective_to, remarks, created_at, updated_at) VALUES (5, 'Y', 20.00, 4500.00, '2024-01-01', NULL, 'Class Y (Tier-2 Cities) - DA > 50% slab', '2026-09-06 15:59:54.24644+00', '2026-09-06 15:59:54.24644+00');
INSERT INTO public.payroll_hra_rates (id, city_class, rate_percentage, min_amount, effective_from, effective_to, remarks, created_at, updated_at) VALUES (6, 'Z', 10.00, 2250.00, '2024-01-01', NULL, 'Class Z (Rural/DPCs) - DA > 50% slab', '2026-09-06 15:59:54.24644+00', '2026-09-06 15:59:54.24644+00');
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (2, 'No. of Days Present', 'DAYS_PRESENT', 'NO_EFFECT', true, 'CASUAL', 1, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (3, 'Daily Wages for Casual Employees', 'CASL_WAGES', 'EARNING', false, 'CASUAL', 2, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (4, 'Field Allowance for Casual Employees', 'CASL_FA', 'EARNING', false, 'CASUAL', 3, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (5, 'Personal Pay', 'PP', 'EARNING', true, 'REGULAR', 2, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (6, 'Special pay', 'SPL_PAY', 'EARNING', true, 'REGULAR', 3, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (7, 'Central Dearness Allowance', 'CDA', 'EARNING', false, 'REGULAR', 4, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (8, 'Industrial Dearness Allowance', 'IDA', 'EARNING', false, 'REGULAR', 5, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (9, 'House Rent Allowance', 'HRA', 'EARNING', false, 'REGULAR', 6, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (10, 'Transport Allowance', 'TRANS_ALLOW', 'EARNING', false, 'REGULAR', 17, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (11, 'Machine Allowance', 'MC_ALLOW', 'EARNING', true, 'REGULAR', 8, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (12, 'Washing Allowance', 'WASH_ALLOW', 'EARNING', false, 'REGULAR', 9, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (13, 'Over Time', 'OT', 'EARNING', true, 'REGULAR', 10, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (14, 'Arrear DA', 'ARR_DA', 'EARNING', false, 'BOTH', 11, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (15, 'Shift Allowance', 'SHIFTG_ALLOW', 'EARNING', true, 'REGULAR', 12, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (16, 'Procurement Allowance', 'PROC_ALLOW', 'EARNING', false, 'REGULAR', 13, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (17, 'Adjustment Earning', 'ADJ_EARN', 'EARNING', true, 'REGULAR', 14, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (18, 'Special Allowance/Charge Allowance', 'SPL/CHG ALLOW', 'EARNING', true, 'REGULAR', 16, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (19, 'Tea Allowance', 'TEA_ALLOW', 'EARNING', false, 'REGULAR', 18, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (20, 'Earned Leave Encashment Amount', 'ENCASH_AMT', 'EARNING', false, 'REGULAR', 19, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (21, 'Remote Area Allowance', 'RMT_AREA_ALLOW', 'EARNING', false, 'REGULAR', 7, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (22, 'Children Edu. Allow.', 'CEA', 'EARNING', true, 'REGULAR', 21, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (23, 'Special Earning', 'SPL_EARN_1', 'EARNING', true, 'BOTH', 22, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (24, 'Arrear TA', 'ARR_TA', 'EARNING', false, 'REGULAR', 15, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (25, 'Special Earning Cause', 'SPL_EARN_CAUSE1', 'NO_EFFECT', false, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (27, 'Contributory Provident Fund', 'CPF', 'DEDUCTION', false, 'BOTH', 23, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (28, 'Voluntary Provident Fund', 'VPF', 'DEDUCTION', false, 'BOTH', 24, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (29, 'Arrear Contributory Provident Fund', 'ARR_CPF', 'DEDUCTION', false, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (30, 'CPF Loan Principle Repayment Installment', 'CPFLOAN_PRIN', 'DEDUCTION', false, 'BOTH', 26, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (31, 'CPF Loan Interest Repayment Installment', 'CPFLOAN_INT', 'DEDUCTION', false, 'BOTH', 27, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (32, 'Cumulative Time Deposit', 'CTD', 'DEDUCTION', true, 'REGULAR', 29, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (33, 'LIC Policy Premium (Salary savings)', 'LIC_PRIM', 'DEDUCTION', false, 'REGULAR', 30, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (34, 'Postal Life Insurance', 'PLI', 'DEDUCTION', true, 'REGULAR', 31, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (35, 'Postal Recurring Deposit', 'REC_DEP', 'DEDUCTION', true, 'REGULAR', 32, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (36, 'House Building Loan Principle Repayment Installment', 'HBLOAN_PRIN', 'DEDUCTION', true, 'REGULAR', 34, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (37, 'House Building Loan Interest Repayment Installment', 'HBLOAN_INT', 'DEDUCTION', true, 'REGULAR', 35, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (38, 'Festival Advance Loan Principle Repayment Installment', 'FEST_ADV', 'DEDUCTION', false, 'BOTH', 36, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (39, 'Flood Advance Loan Principle Repayment Installment', 'FLOOD_ADV', 'DEDUCTION', false, 'REGULAR', 37, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (40, 'Income Tax', 'I_TAX', 'DEDUCTION', false, 'REGULAR', 38, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (41, 'Union Subscription', 'UNION_SUBS', 'DEDUCTION', false, 'REGULAR', 39, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (42, 'Recreation Club', 'REC_CLUB', 'DEDUCTION', false, 'REGULAR', 40, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (43, 'Labour Welfare Fund', 'LWF', 'DEDUCTION', false, 'REGULAR', 41, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (44, 'Car Use Charges', 'CAR_USE', 'DEDUCTION', true, 'REGULAR', 42, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (45, 'Group Insurance', 'GROUP_INS', 'DEDUCTION', false, 'REGULAR', 43, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (46, 'Co-operative Loan', 'CO_OPERATIVE', 'DEDUCTION', true, 'BOTH', 49, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (47, 'Thrift Fund', 'THRIFT_FUND', 'DEDUCTION', false, 'REGULAR', 44, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (48, 'Adjustment Deduction', 'ADJ_DEDN', 'DEDUCTION', true, 'REGULAR', 50, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (49, 'Professional Tax', 'P_TAX', 'DEDUCTION', false, 'BOTH', 33, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (50, 'ADJUSTMENT DEDUCTION CAUSE', 'ADJ_DEDUC_CAUSE', 'NO_EFFECT', false, 'REGULAR', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (51, 'Non-refundable Loan Principle Repayment Installment', 'NREFLOAN_PRIN', 'DEDUCTION', true, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (52, 'Term Loan Principle Repayment Installment', 'TERMLOAN_PRIN', 'DEDUCTION', false, 'REGULAR', 45, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (53, 'Term Loan Interest Repayment Installment', 'TERMLOAN_INT', 'DEDUCTION', false, 'REGULAR', 46, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (54, 'Emergency Loan Principle Repayment Installment', 'EMCYLOAN_PRIN', 'DEDUCTION', false, 'REGULAR', 47, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (55, 'Emergency Loan Interest Repayment Installment', 'EMCYLOAN_INT', 'DEDUCTION', false, 'REGULAR', 48, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (56, 'Non-refundable Loan Interest Repayment Installment', 'NREFLOAN_INT', 'DEDUCTION', true, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (57, 'SPECIAL DEDUCTION 1', 'SPL_DEDUC_1', 'DEDUCTION', true, 'BOTH', 52, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (58, 'SPECIAL DEDUC CAUSE 1', 'SPL_DEDUC_CAUSE_1', 'NO_EFFECT', false, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (59, 'SPECIAL DEDUCTION 2', 'SPL_DEDUC_2', 'DEDUCTION', true, 'BOTH', 54, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (60, 'SPECIAL DEDUC CAUSE 2', 'SPL_DEDUC_CAUSE_2', 'NO_EFFECT', false, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (61, 'Arrear HRA', 'ARR_HRA', 'EARNING', false, 'REGULAR', NULL, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (62, 'National Pension Scheme Contribution', 'E_NPS', 'DEDUCTION', false, 'REGULAR', 25, true, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (64, 'Company Accommodation - Water Charges Recovery', 'ACCOM_WATER', 'DEDUCTION', true, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (65, 'Company Accommodation - Electric Charges Recovery', 'ACCOM_ELECTRIC', 'DEDUCTION', true, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (66, 'Subsistence Allowance during Suspension', 'SUBSIST_ALLOW', 'EARNING', true, 'REGULAR', NULL, false, 'AC_SUBSIST_66');
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (1, 'Basic', 'BASIC', 'EARNING', true, 'REGULAR', 1, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (63, 'Company Accommodation - License Fee Recovery', 'ACCOM_LICENSE_FEE', 'DEDUCTION', true, 'BOTH', NULL, false, NULL);
INSERT INTO public.payroll_salary_heads (head_count, description, short_name, effect_type, is_variable, applicable_for, sal_slip_vis, basic_dependent, ref_account_code) VALUES (67, 'Deputation Allowance', 'DEP_ALLOW', 'EARNING', false, 'REGULAR', NULL, true, 'AC_DEP_67');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (1, 'Contributory Provident Fund', 'CPF');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (2, 'Voluntary Provident Fund', 'VPF');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (3, 'JCI Contributory Provident Fund', 'JCPF');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (4, 'Pension Fund', 'PENSION');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (5, 'CPF Loan Principle Repayment Installment', 'CPF LOAN PRIN.');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (6, 'CPF Loan Interest Repayment Installment', 'CPF LOAN INT.');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (7, 'Non-refundable Loan Principle Repayment Installment', 'NONREF. LOAN PRIN.');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (8, 'Non-refundable Loan Interest Repayment Installment', 'NONREF. LOAN INT.');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (9, 'CPF Loan Sanctioned Amount', 'CPF LOAN SANC.');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (10, 'Non-refundable Loan Sanctioned Amount', 'NONREF. LOAN SANC.');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (11, 'Arrear Contributory Provident Fund', 'ARR_CPF');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (12, 'Arrear JCI Contributory Provident Fund', 'Arrear_JCPF');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (13, 'Arrear Pension Fund', 'Arrear_PENSION');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (14, 'Employee''s Contribution to National Pention Scheme', 'E_NPS');
INSERT INTO public.payroll_statutory_heads (stat_head_count, stat_head_descr, stat_head_short_name) VALUES (15, 'Employer''s Contribution to National Pention Scheme', 'J_NPS');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (2, 'EPS_WAGE_CEILING', 'Statutory EPS Wage Ceiling', 15000.0000, 'AMOUNT', '2014-09-01', NULL, 'Statutory wage ceiling for standard EPS (₹15,000)', '2026-09-06 16:15:19.359008+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (3, 'EPS_BASE_RATE', 'EPS Contribution Base Rate', 8.3300, 'PERCENTAGE', '2020-04-01', NULL, '8.33% allocated to Pension Fund up to ceiling', '2026-09-06 16:15:19.359008+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (5, 'NPS_EMPLOYER_RATE', 'Employer NPS Contribution Rate', 10.0000, 'PERCENTAGE', '2020-04-01', NULL, 'Employer NPS matching rate (10% of Basic + DA)', '2026-09-06 16:15:19.359008+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (6, 'GIS_FLAT_AMOUNT', 'Group Insurance Scheme (GIS) Flat Deduction', 1.0000, 'AMOUNT', '2020-04-01', NULL, 'Standard non-executive flat GIS deduction (Head 45)', '2026-09-06 16:15:19.359008+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (7, 'DIRECTOR_CAR_USE_DEDUCTION', 'Director Official Car Personal Usage Recovery', 2000.0000, 'AMOUNT', '2020-04-01', NULL, 'Standard monthly recovery for personal use of office car (Head 44)', '2026-09-06 16:15:19.359008+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (8, 'LWF_WB_AMOUNT', 'West Bengal Labour Welfare Fund Deduction', 3.0000, 'AMOUNT', '2020-04-01', NULL, 'Deducted semi-annually in June and December for Non-Executives in WB', '2026-09-06 16:15:19.359008+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (1, 'CPF_EMP_RATE', 'Employee CPF Contribution Rate', 12.0000, 'PERCENTAGE', '2020-04-01', NULL, 'Standard CPSE Employee PF Rate (12% of Basic + DA)', '2026-09-06 17:34:49.797448+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (18, 'CEA_STANDARD_RATE', 'Children Education Allowance - Standard Monthly Rate', 2812.5000, 'AMOUNT', '2020-04-01', NULL, 'Per child per month, up to 2 children, age <= 20 - Head 22 (CEA)', '2026-09-07 17:55:05.85088+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (19, 'CEA_DIVYANG_RATE', 'Children Education Allowance - Divyang Monthly Rate', 5625.0000, 'AMOUNT', '2020-04-01', NULL, 'Double the standard rate for a Divyang/PwD child, age <= 22 - Head 22 (CEA)', '2026-09-07 17:55:05.85088+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (20, 'CEA_HOSTEL_SUBSIDY_RATE', 'Hostel Subsidy - Monthly Rate', 8437.5000, 'AMOUNT', '2020-04-01', NULL, 'claim_type = HOSTEL_SUBSIDY - Head 22 (CEA)', '2026-09-07 17:55:05.85088+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (21, 'CPF_EMPR_RATE', 'Employer JCPF Contribution Rate', 12.0000, 'PERCENTAGE', '2020-04-01', NULL, 'Matching 12% employer contribution to JCPF (Stat Head 12)', '2026-09-07 18:45:52.519184+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (22, 'NPS_EMP_RATE', 'Employee NPS Contribution Rate', 10.0000, 'PERCENTAGE', '2020-04-01', NULL, 'Employee NPS mandatory deduction (Head 62 & Stat Head 14)', '2026-09-07 18:46:05.497628+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (23, 'DEP_ALLOW_SAME_STATION_RATE', 'Deputation Allowance Rate - Same Station', 5.0000, 'PERCENTAGE', '2017-01-01', NULL, '5% of Basic Pay when posted in same station', '2026-09-08 01:40:39.417359+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (24, 'DEP_ALLOW_SAME_STATION_CAP', 'Deputation Allowance Ceiling - Same Station', 4500.0000, 'AMOUNT', '2017-01-01', NULL, 'Ceiling cap of ₹4,500/month under DPE 3rd PRC', '2026-09-08 01:40:39.417359+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (25, 'DEP_ALLOW_DIFF_STATION_RATE', 'Deputation Allowance Rate - Other Station', 10.0000, 'PERCENTAGE', '2017-01-01', NULL, '10% of Basic Pay when posted to different station', '2026-09-08 01:40:39.417359+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (26, 'DEP_ALLOW_DIFF_STATION_CAP', 'Deputation Allowance Ceiling - Other Station', 9000.0000, 'AMOUNT', '2017-01-01', NULL, 'Ceiling cap of ₹9,000/month under DPE 3rd PRC', '2026-09-08 01:40:39.417359+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (4, 'EPS_HIGHER_EXTRA_RATE', 'Higher EPS Contribution Rate on Balance', 1.1600, 'PERCENTAGE', '2023-05-03', '2024-05-03', '1.16% on PF wages exceeding ₹15,000 per SC EPS-95 judgment', '2026-09-11 11:26:03.36365+00');
INSERT INTO public.payroll_statutory_parameters (id, param_key, param_name, param_value, val_type, effective_from, effective_to, remarks, updated_at) VALUES (27, 'EPS_HIGHER_EXTRA_RATE', 'Higher EPS Contribution Rate on Balance', 9.4900, 'PERCENTAGE', '2024-05-04', NULL, '1.16% on PF wages exceeding ₹15,000 per SC EPS-95 judgment', '2026-09-11 11:26:03.378447+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (1, '2025-2026', 'NEW', 0.00, 300000.00, 0.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (2, '2025-2026', 'NEW', 300000.01, 700000.00, 5.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (3, '2025-2026', 'NEW', 700000.01, 1000000.00, 10.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (4, '2025-2026', 'NEW', 1000000.01, 1200000.00, 15.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (5, '2025-2026', 'NEW', 1200000.01, 1500000.00, 20.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (6, '2025-2026', 'NEW', 1500000.01, NULL, 30.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (7, '2026-2027', 'NEW', 0.00, 300000.00, 0.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (8, '2026-2027', 'NEW', 300000.01, 700000.00, 5.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (9, '2026-2027', 'NEW', 700000.01, 1000000.00, 10.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (10, '2026-2027', 'NEW', 1000000.01, 1200000.00, 15.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (11, '2026-2027', 'NEW', 1200000.01, 1500000.00, 20.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (12, '2026-2027', 'NEW', 1500000.01, NULL, 30.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (13, '2025-2026', 'OLD', 0.00, 250000.00, 0.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (14, '2025-2026', 'OLD', 250000.01, 500000.00, 5.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (15, '2025-2026', 'OLD', 500000.01, 1000000.00, 20.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (16, '2025-2026', 'OLD', 1000000.01, NULL, 30.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (17, '2026-2027', 'OLD', 0.00, 250000.00, 0.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (18, '2026-2027', 'OLD', 250000.01, 500000.00, 5.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (19, '2026-2027', 'OLD', 500000.01, 1000000.00, 20.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.payroll_tax_slabs (id, financial_year, regime, slab_min, slab_max, tax_rate, cess_rate, created_at) VALUES (20, '2026-2027', 'OLD', 1000000.01, NULL, 30.00, 4.00, '2026-09-06 17:33:37.707421+00');
INSERT INTO public.permissions (code, description) VALUES ('USER_VIEW', 'View HRMS user accounts');
INSERT INTO public.permissions (code, description) VALUES ('USER_PROVISION', 'Provision a new HRMS user account for an existing employee');
INSERT INTO public.permissions (code, description) VALUES ('USER_INVITE', 'Send an onboarding invitation');
INSERT INTO public.permissions (code, description) VALUES ('USER_INVITE_RESEND', 'Resend a pending onboarding invitation');
INSERT INTO public.permissions (code, description) VALUES ('USER_INVITE_REVOKE', 'Revoke a pending onboarding invitation');
INSERT INTO public.permissions (code, description) VALUES ('USER_DISABLE', 'Disable/lock an HRMS user account');
INSERT INTO public.permissions (code, description) VALUES ('USER_ROLE_ASSIGN', 'Assign or revoke a role/scope on a user');
INSERT INTO public.permissions (code, description) VALUES ('EMPLOYEE_SELF_VIEW', 'View own employee record');
INSERT INTO public.permissions (code, description) VALUES ('EMPLOYEE_VIEW', 'View another employee record (within scope)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_VIEW', 'View CPF loan/withdrawal applications');
INSERT INTO public.permissions (code, description) VALUES ('CPF_APPLY_SELF', 'Apply for own CPF loan/withdrawal');
INSERT INTO public.permissions (code, description) VALUES ('CPF_PREPARE', 'Prepare/apply a CPF loan/withdrawal on behalf of a member (maker)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_SANCTION', 'Sanction a CPF loan/withdrawal (checker)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_DISBURSE', 'Disburse a sanctioned CPF loan/withdrawal (checker)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_REJECT', 'Reject a CPF loan/withdrawal application');
INSERT INTO public.permissions (code, description) VALUES ('CPF_INTEREST_RUN', 'Run CPF interest calculation');
INSERT INTO public.permissions (code, description) VALUES ('CPF_INTEREST_POST', 'Post CPF interest (checker)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_INTEREST_REVERSE', 'Reverse posted CPF interest (checker)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_SETTLEMENT_PREPARE', 'Prepare a CPF settlement (maker)');
INSERT INTO public.permissions (code, description) VALUES ('CPF_SETTLEMENT_APPROVE', 'Approve a CPF settlement (checker)');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_VIEW', 'View payroll batches/records');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_PREPARE', 'Create/compute/edit a payroll batch (maker)');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_FINALIZE', 'Finalize a payroll batch (checker)');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_REVERSE', 'Reverse a finalized payroll batch (checker)');
INSERT INTO public.permissions (code, description) VALUES ('DISBURSEMENT_PREPARE', 'Prepare a disbursement (maker)');
INSERT INTO public.permissions (code, description) VALUES ('DISBURSEMENT_AUTHORIZE', 'Authorize a disbursement (checker)');
INSERT INTO public.permissions (code, description) VALUES ('DISBURSEMENT_REVERSE', 'Reverse a disbursement (checker)');
INSERT INTO public.permissions (code, description) VALUES ('JCIECCS_VIEW', 'View JCIECCS records');
INSERT INTO public.permissions (code, description) VALUES ('JCIECCS_PREPARE', 'Prepare/initiate a JCIECCS recovery/transaction (maker)');
INSERT INTO public.permissions (code, description) VALUES ('JCIECCS_APPROVE', 'Approve a JCIECCS transaction (checker)');
INSERT INTO public.permissions (code, description) VALUES ('JCIECCS_REVERSE', 'Reverse a JCIECCS recovery (checker)');
INSERT INTO public.permissions (code, description) VALUES ('JCIECCS_RECONCILE', 'Reconcile JCIECCS records (checker)');
INSERT INTO public.permissions (code, description) VALUES ('JCIECCS_SETTLE', 'Settle a JCIECCS no-dues/closure (checker)');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_SELF_PUNCH', 'Punch own attendance');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_VIEW', 'View attendance records (within scope)');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_REGULARIZE', 'Submit own attendance regularization');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_APPROVE', 'Approve attendance regularization (within scope)');
INSERT INTO public.permissions (code, description) VALUES ('LEAVE_SELF_APPLY', 'Apply for own leave/encashment');
INSERT INTO public.permissions (code, description) VALUES ('LEAVE_APPROVE', 'Approve leave/encashment (within scope)');
INSERT INTO public.permissions (code, description) VALUES ('SECURITY_DIAGNOSTICS_VIEW', 'View security/audit diagnostics');
INSERT INTO public.permissions (code, description) VALUES ('AUDIT_VIEW', 'View audit trail');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_MASTER_VIEW', 'View payroll/statutory master data (salary heads, statutory heads, statutory parameters)');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_MASTER_EDIT', 'Prepare a payroll/statutory master-data change (maker) - reserved: no live endpoint currently exercises a prepare-only step, see RBAC_MIGRATION_REPORT.md FOLLOW_UP_REQUIRED - PAYROLL_MASTER_MAKER_CHECKER');
INSERT INTO public.permissions (code, description) VALUES ('PAYROLL_MASTER_APPROVE', 'Authoritatively update payroll/statutory master data (checker) - the single live mutation endpoint plays this role since no separate prepare step exists');
INSERT INTO public.permissions (code, description) VALUES ('ESTABLISHMENT_VIEW', 'View establishment reference masters (State/District)');
INSERT INTO public.permissions (code, description) VALUES ('ESTABLISHMENT_MAINTAIN', 'Create/update/activate/deactivate establishment reference masters (State/District) - no maker/checker split exists for this master data today');
INSERT INTO public.permissions (code, description) VALUES ('USER_PASSWORD_RESET', 'Initiate password reset for another HRMS user');
INSERT INTO public.permissions (code, description) VALUES ('EMPLOYEE_LOG_VIEW', 'View another employee Employee Log within assigned Personnel scope');
INSERT INTO public.permissions (code, description) VALUES ('LEAVE_AUTHORITY_RULE_VIEW', 'View and preview effective Leave sanction authority rules within scope');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_LATE_CONDONATION_REQUEST', 'Raise a late-attendance condonation request on behalf of another employee, within scope');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_LATE_CONDONATION_VIEW', 'View late-attendance CL penalties and condonation / reversal requests within scope');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_LATE_CONDONATION_APPROVE', 'Approve or reject a late-attendance condonation request within scope');
INSERT INTO public.permissions (code, description) VALUES ('ATTENDANCE_CL_PENALTY_REVERSE', 'Post an administrative correction (linked reversal) of an automatic late-attendance CL penalty, within scope');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_VIEW', 'View monthly late-attendance condonation cycles and cases');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_PREPARE', 'Open a monthly cycle, prepare cases and answer clarifications (HR Personnel Maker)');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_SUBMIT', 'Submit the prepared monthly set to HR Personnel Admin');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_HR_REVIEW', 'Scrutinise a submitted monthly set and accept it');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_RETURN_TO_MAKER', 'Return a submitted monthly set to the Maker with a reason');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_FORWARD', 'Resolve competent authorities and forward authority-wise batches');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_COMPILE', 'Compile the returned authority decisions');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_POST_REVERSAL', 'Post approved condonations as linked reversals');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_CLOSE_CYCLE', 'Close a completed monthly cycle');
INSERT INTO public.permissions (code, description) VALUES ('LATE_CONDONATION_REPORT', 'Generate the monthly late-attendance and condonation register');
INSERT INTO public.roles (code, description, financial_authority) VALUES ('SYSTEM_ADMIN', 'Technical/application administration - users, roles, configuration. No implicit financial authority (SEC-010).', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('USER', 'Baseline role every provisioned employee receives, scoped SELF.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_ADMIN', 'General HR administration (legacy-equivalent; onboarding authority).', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_ADMIN_PERS', 'Personnel administration - checker.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_MAKER_PERS', 'Personnel administration - maker.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_ADMIN_BILL', 'Payroll/billing administration - checker/finalizer.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_MAKER_BILL', 'Payroll/billing administration - maker/preparer.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_ADMIN_EST', 'Establishment administration - checker.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('HR_MAKER_EST', 'Establishment administration - maker.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('FIN_ADMIN', 'General finance administration (legacy-equivalent).', true);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('FIN_ADMIN_CPF', 'CPF Trust - checker (sanction/disburse/interest post-reverse/settlement approve).', true);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('FIN_MAKER_CPF', 'CPF Trust - maker (apply/prepare).', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('FIN_ADMIN_DISB', 'Payroll disbursement - checker/authorizer.', true);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('FIN_MAKER_DISB', 'Payroll disbursement - maker/preparer.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('JCIECCS_ADMIN', 'JCIECCS - checker (approve/reverse/reconcile/settle).', true);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('JCIECCS_MAKER', 'JCIECCS - maker (prepare/initiate).', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('IT_ADMIN_STORE', 'Store/inventory administration - checker.', false);
INSERT INTO public.roles (code, description, financial_authority) VALUES ('IT_MAKER_STORE', 'Store/inventory administration - maker.', false);
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_PROVISION');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_INVITE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_INVITE_RESEND');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_INVITE_REVOKE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_DISABLE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_ROLE_ASSIGN');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'SECURITY_DIAGNOSTICS_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'AUDIT_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'EMPLOYEE_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('USER', 'EMPLOYEE_SELF_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('USER', 'CPF_APPLY_SELF');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('USER', 'ATTENDANCE_SELF_PUNCH');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('USER', 'ATTENDANCE_REGULARIZE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('USER', 'LEAVE_SELF_APPLY');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'USER_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'USER_PROVISION');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'USER_INVITE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'USER_INVITE_RESEND');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'USER_INVITE_REVOKE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'EMPLOYEE_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'ATTENDANCE_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'ATTENDANCE_APPROVE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN', 'LEAVE_APPROVE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_BILL', 'PAYROLL_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_BILL', 'PAYROLL_PREPARE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_BILL', 'PAYROLL_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_BILL', 'PAYROLL_FINALIZE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_BILL', 'PAYROLL_REVERSE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_MAKER_CPF', 'CPF_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_MAKER_CPF', 'CPF_PREPARE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_SANCTION');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_DISBURSE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_REJECT');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_INTEREST_RUN');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_INTEREST_POST');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_INTEREST_REVERSE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_CPF', 'CPF_SETTLEMENT_APPROVE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_MAKER_DISB', 'DISBURSEMENT_PREPARE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_DISB', 'DISBURSEMENT_AUTHORIZE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('FIN_ADMIN_DISB', 'DISBURSEMENT_REVERSE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_MAKER', 'JCIECCS_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_MAKER', 'JCIECCS_PREPARE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_ADMIN', 'JCIECCS_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_ADMIN', 'JCIECCS_APPROVE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_ADMIN', 'JCIECCS_REVERSE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_ADMIN', 'JCIECCS_RECONCILE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('JCIECCS_ADMIN', 'JCIECCS_SETTLE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_BILL', 'PAYROLL_MASTER_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_BILL', 'PAYROLL_MASTER_EDIT');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_BILL', 'PAYROLL_MASTER_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_BILL', 'PAYROLL_MASTER_EDIT');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_BILL', 'PAYROLL_MASTER_APPROVE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_EST', 'ESTABLISHMENT_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_EST', 'ESTABLISHMENT_MAINTAIN');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'USER_PASSWORD_RESET');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'EMPLOYEE_LOG_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'EMPLOYEE_LOG_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LEAVE_AUTHORITY_RULE_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'LEAVE_AUTHORITY_RULE_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('SYSTEM_ADMIN', 'LEAVE_AUTHORITY_RULE_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'ATTENDANCE_LATE_CONDONATION_REQUEST');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'ATTENDANCE_LATE_CONDONATION_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'ATTENDANCE_LATE_CONDONATION_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'ATTENDANCE_LATE_CONDONATION_APPROVE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'ATTENDANCE_CL_PENALTY_REVERSE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'LATE_CONDONATION_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'LATE_CONDONATION_PREPARE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_MAKER_PERS', 'LATE_CONDONATION_SUBMIT');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_VIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_HR_REVIEW');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_RETURN_TO_MAKER');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_FORWARD');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_COMPILE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_POST_REVERSAL');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_CLOSE_CYCLE');
INSERT INTO public.role_permissions (role_code, permission_code) VALUES ('HR_ADMIN_PERS', 'LATE_CONDONATION_REPORT');
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (1, 'BASIC', 'Basic Pay', 'EARNING', NULL, false, true, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (2, 'DA', 'Dearness Allowance', 'EARNING', NULL, true, true, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (3, 'HRA', 'House Rent Allowance', 'EARNING', NULL, false, true, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (4, 'TA', 'Transport Allowance', 'EARNING', NULL, true, true, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (5, 'EPF_EE', 'Provident Fund (Employee)', 'DEDUCTION', NULL, false, false, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (6, 'EPF_ER', 'Provident Fund (Employer)', 'EMPLOYER_CONTRIBUTION', NULL, false, false, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (7, 'EPS_ER', 'Pension Scheme - EPS-95 (Employer)', 'EMPLOYER_CONTRIBUTION', NULL, false, false, true, '2026-08-23 18:19:05.562847+00', '2026-08-23 18:19:05.562847+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (8, 'EL_ENCASHMENT', 'Earned Leave Encashment', 'EARNING', NULL, true, true, true, '2026-09-06 07:28:19.302797+00', '2026-09-06 07:28:19.302797+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (9, 'EL_ENCASHMENT_ARREAR', 'Earned Leave Encashment - DA Arrear', 'EARNING', NULL, true, true, true, '2026-09-06 07:28:19.302797+00', '2026-09-06 07:28:19.302797+00', NULL);
INSERT INTO public.salary_head_master (id, code, name, head_type, gl_code, is_variable, is_taxable, is_active, created_at, updated_at, deleted_at) VALUES (10, 'TERM_ENCASH_ARREAR', 'Terminal Leave Encashment - Arrear', 'EARNING', NULL, true, true, true, '2026-09-20 02:56:38.77988+00', '2026-09-20 02:56:38.77988+00', NULL);
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (2, 'SHIFT_A', 'Shift A (Morning)', '06:00:00', '14:00:00', 10, false, true, '2026-09-03 09:31:32.883763+00', '2026-09-03 09:31:32.883763+00', NULL, NULL, NULL, NULL);
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (3, 'SHIFT_B', 'Shift B (Afternoon)', '14:00:00', '22:00:00', 10, false, true, '2026-09-03 09:31:32.883763+00', '2026-09-03 09:31:32.883763+00', NULL, NULL, NULL, NULL);
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (4, 'SHIFT_C', 'Shift C (Night)', '22:00:00', '06:00:00', 10, true, true, '2026-09-03 09:31:32.883763+00', '2026-09-03 09:31:32.883763+00', NULL, NULL, NULL, NULL);
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (5, 'TEST_SHIFT', 'Test Shift', '08:00:00', '16:00:00', 5, false, false, '2026-09-03 09:32:32.994951+00', '2026-09-03 09:32:38.837708+00', '2026-09-03 09:32:38.835802+00', NULL, NULL, NULL);
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (6, 'DPC_WD', 'DPC Weekday Shift', '10:00:00', '17:30:00', 15, false, true, '2026-09-03 11:25:55.497592+00', '2026-09-03 11:25:55.497592+00', NULL, 450, 225, 'DPC');
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (7, 'DPC_SAT', 'DPC Saturday Shift', '10:00:00', '14:30:00', 15, false, true, '2026-09-03 11:25:55.497592+00', '2026-09-03 11:25:55.497592+00', NULL, 270, 135, 'DPC');
INSERT INTO public.shift_master (id, shift_code, shift_name, start_time, end_time, grace_period_minutes, crosses_midnight, is_active, created_at, updated_at, deleted_at, full_day_minutes, half_day_minutes, applicable_office_type) VALUES (1, 'HO-RO', 'HO/RO Shift', '09:45:00', '18:15:00', 30, false, true, '2026-09-03 09:31:32.883763+00', '2026-09-03 11:05:42.296966+00', NULL, 510, 255, 'HEAD_OFFICE');
SELECT pg_catalog.setval('public.cpf_loan_recovery_policy_id_seq', 1, true);
SELECT pg_catalog.setval('public.cpf_payroll_deduction_cap_id_seq', 1, true);
SELECT pg_catalog.setval('public.grade_scale_master_id_seq', 1478, true);
SELECT pg_catalog.setval('public.jcieccs_loan_interest_rate_id_seq', 2, true);
SELECT pg_catalog.setval('public.jcieccs_loan_product_id_seq', 3, true);
SELECT pg_catalog.setval('public.late_penalty_condonation_policy_id_seq', 1, true);
SELECT pg_catalog.setval('public.leave_types_id_seq', 9, true);
SELECT pg_catalog.setval('public.loan_type_master_id_seq', 7, true);
SELECT pg_catalog.setval('public.office_timing_config_id_seq', 1, true);
SELECT pg_catalog.setval('public.payroll_hra_rates_id_seq', 213, true);
SELECT pg_catalog.setval('public.payroll_statutory_parameters_id_seq', 27, true);
SELECT pg_catalog.setval('public.payroll_tax_slabs_id_seq', 100, true);
SELECT pg_catalog.setval('public.salary_head_master_id_seq', 10, true);
SELECT pg_catalog.setval('public.shift_master_id_seq', 7, true);
