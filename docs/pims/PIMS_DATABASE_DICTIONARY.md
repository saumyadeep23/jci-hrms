# PIMS deployed database dictionary

Metadata snapshot: 4 October 2026; operational jcihrms, public schema, Flyway V164. Metadata only; no employee or transaction rows exported. SQL type, nullability and defaults are exact catalogue values. Business meanings and events are documented in [PIMS module reference](PIMS_MODULE_REFERENCE.md).

Coverage: employee/associated, post, sanctioned, R&P, workforce, recruitment, seniority, change requests, PIMS verification, personal-file/document/privacy/retention and core RBAC tables matching the documented prefixes. This is not a complete HRMS/payroll/bill schema inventory. Empty type attributes are not applicable.

## application_users

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('application_users_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| username | character varying(255) | NO |  |
| status | character varying(30) | NO | 'PENDING_INVITATION'::character varying |
| identity_provider | character varying(60) | YES |  |
| identity_subject | character varying(255) | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `application_users_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `application_users_employee_id_key`: UNIQUE (employee_id)
- `application_users_pkey`: PRIMARY KEY (id)
- `application_users_username_key`: UNIQUE (username)

Indexes:

- `application_users_employee_id_key`: CREATE UNIQUE INDEX application_users_employee_id_key ON public.application_users USING btree (employee_id)
- `application_users_pkey`: CREATE UNIQUE INDEX application_users_pkey ON public.application_users USING btree (id)
- `application_users_username_key`: CREATE UNIQUE INDEX application_users_username_key ON public.application_users USING btree (username)

## document_types

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('document_types_id_seq'::regclass) |
| code | character varying(60) | NO |  |
| display_name | character varying(150) | NO |  |
| category | character varying(50) | YES |  |
| description | text | YES |  |
| active | boolean | NO | true |
| allowed_mime_types | text | YES |  |
| max_file_size_bytes | bigint | YES |  |
| verification_required | boolean | NO | false |
| document_date_required | boolean | NO | false |
| effective_date_required | boolean | NO | false |
| expiry_date_applicable | boolean | NO | false |
| reference_number_applicable | boolean | NO | false |
| issuing_authority_applicable | boolean | NO | false |
| versioning_allowed | boolean | NO | false |
| default_confidentiality | character varying(30) | NO | 'NORMAL_HR'::character varying |
| retention_policy_id | bigint | YES |  |
| sort_order | integer | NO | 0 |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| employee_upload_allowed | boolean | NO | false |
| hr_upload_allowed | boolean | NO | true |
| system_generated | boolean | NO | false |
| source_module | character varying(50) | YES |  |

Constraints:

- `ck_document_type_confidentiality`: CHECK (((default_confidentiality)::text = ANY ((ARRAY['NORMAL_HR'::character varying, 'RESTRICTED_HR'::character varying, 'HIGHLY_CONFIDENTIAL'::character varying])::text[])))
- `document_types_code_key`: UNIQUE (code)
- `document_types_pkey`: PRIMARY KEY (id)
- `fk_document_types_retention_policy`: FOREIGN KEY (retention_policy_id) REFERENCES retention_policies(id)

Indexes:

- `document_types_code_key`: CREATE UNIQUE INDEX document_types_code_key ON public.document_types USING btree (code)
- `document_types_pkey`: CREATE UNIQUE INDEX document_types_pkey ON public.document_types USING btree (id)

## document_visibility_rules

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('document_visibility_rules_id_seq'::regclass) |
| document_type_id | bigint | NO |  |
| actor_class | character varying(40) | NO |  |
| metadata_view | boolean | NO | false |
| preview | boolean | NO | false |
| download | boolean | NO | false |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_visibility_actions`: CHECK ((((NOT preview) OR metadata_view) AND ((NOT download) OR metadata_view)))
- `document_visibility_rules_document_type_id_fkey`: FOREIGN KEY (document_type_id) REFERENCES document_types(id) ON DELETE CASCADE
- `document_visibility_rules_pkey`: PRIMARY KEY (id)
- `uq_document_visibility_rule`: UNIQUE (document_type_id, actor_class)

Indexes:

- `document_visibility_rules_pkey`: CREATE UNIQUE INDEX document_visibility_rules_pkey ON public.document_visibility_rules USING btree (id)
- `idx_document_visibility_type`: CREATE INDEX idx_document_visibility_type ON public.document_visibility_rules USING btree (document_type_id)
- `uq_document_visibility_rule`: CREATE UNIQUE INDEX uq_document_visibility_rule ON public.document_visibility_rules USING btree (document_type_id, actor_class)

## employee_addresses

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_addresses_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| address_type | character varying(20) | NO |  |
| address_line1 | character varying(255) | NO |  |
| address_line2 | character varying(255) | YES |  |
| post_office | character varying(150) | YES |  |
| police_station | character varying(150) | YES |  |
| city | character varying(100) | NO |  |
| district | character varying(100) | NO |  |
| state | character varying(100) | NO |  |
| pin_code | character varying(10) | NO |  |
| is_active | boolean | NO | true |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `employee_addresses_address_type_check`: CHECK (((address_type)::text = ANY ((ARRAY['PERMANENT'::character varying, 'PRESENT'::character varying, 'COMMUNICATION'::character varying])::text[])))
- `employee_addresses_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_addresses_pin_code_check`: CHECK (((pin_code)::text ~ '^[1-9][0-9]{5}$'::text))
- `employee_addresses_pkey`: PRIMARY KEY (id)
- `uq_emp_address_type`: UNIQUE (employee_id, address_type)

Indexes:

- `employee_addresses_pkey`: CREATE UNIQUE INDEX employee_addresses_pkey ON public.employee_addresses USING btree (id)
- `idx_emp_addresses_emp_id`: CREATE INDEX idx_emp_addresses_emp_id ON public.employee_addresses USING btree (employee_id)
- `uq_emp_address_type`: CREATE UNIQUE INDEX uq_emp_address_type ON public.employee_addresses USING btree (employee_id, address_type)

## employee_apars

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_apars_id_seq'::regclass) |
| apar_cycle_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| reporting_officer_id | bigint | NO |  |
| reviewing_officer_id | bigint | NO |  |
| accepting_authority_id | bigint | NO |  |
| status | character varying(30) | NO | 'DRAFT'::character varying |
| self_appraisal_text | text | YES |  |
| reporting_score | numeric(4,2) | YES |  |
| reporting_remarks | text | YES |  |
| reviewing_score | numeric(4,2) | YES |  |
| reviewing_remarks | text | YES |  |
| final_score | numeric(4,2) | YES |  |
| final_grading | character varying(20) | YES |  |
| representation_text | text | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `ck_employee_apars_final_grading`: CHECK (((final_grading IS NULL) OR ((final_grading)::text = ANY ((ARRAY['OUTSTANDING'::character varying, 'VERY_GOOD'::character varying, 'GOOD'::character varying, 'FAIR'::character varying, 'POOR'::character varying])::text[]))))
- `ck_employee_apars_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED_BY_EMPLOYEE'::character varying, 'REPORTED'::character varying, 'REVIEWED'::character varying, 'ACCEPTED'::character varying, 'DISCLOSED'::character varying, 'REPRESENTATION_SUBMITTED'::character varying, 'FINALIZED'::character varying])::text[])))
- `employee_apars_accepting_authority_id_fkey`: FOREIGN KEY (accepting_authority_id) REFERENCES employees(id)
- `employee_apars_apar_cycle_id_fkey`: FOREIGN KEY (apar_cycle_id) REFERENCES apar_cycles(id)
- `employee_apars_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_apars_pkey`: PRIMARY KEY (id)
- `employee_apars_reporting_officer_id_fkey`: FOREIGN KEY (reporting_officer_id) REFERENCES employees(id)
- `employee_apars_reviewing_officer_id_fkey`: FOREIGN KEY (reviewing_officer_id) REFERENCES employees(id)

Indexes:

- `employee_apars_pkey`: CREATE UNIQUE INDEX employee_apars_pkey ON public.employee_apars USING btree (id)
- `ix_employee_apars_employee_id`: CREATE INDEX ix_employee_apars_employee_id ON public.employee_apars USING btree (employee_id)
- `uq_employee_apars_cycle_employee_active`: CREATE UNIQUE INDEX uq_employee_apars_cycle_employee_active ON public.employee_apars USING btree (apar_cycle_id, employee_id) WHERE (deleted_at IS NULL)

## employee_audit_logs

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_audit_logs_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| action | character varying(10) | NO |  |
| changed_fields | jsonb | YES |  |
| old_data | jsonb | YES |  |
| new_data | jsonb | YES |  |
| changed_by | character varying(100) | YES | COALESCE(current_setting('app.current_user_id'::text, true), (SESSION_USER)::text) |
| client_ip | inet | YES | inet_client_addr() |
| created_at | timestamp with time zone | NO | clock_timestamp() |

Constraints:

- `employee_audit_logs_action_check`: CHECK (((action)::text = ANY ((ARRAY['INSERT'::character varying, 'UPDATE'::character varying, 'DELETE'::character varying])::text[])))
- `employee_audit_logs_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_audit_logs_pkey`: CREATE UNIQUE INDEX employee_audit_logs_pkey ON public.employee_audit_logs USING btree (id)
- `ix_employee_audit_action`: CREATE INDEX ix_employee_audit_action ON public.employee_audit_logs USING btree (action)
- `ix_employee_audit_created_at`: CREATE INDEX ix_employee_audit_created_at ON public.employee_audit_logs USING btree (created_at DESC)
- `ix_employee_audit_employee_id`: CREATE INDEX ix_employee_audit_employee_id ON public.employee_audit_logs USING btree (employee_id)

## employee_bank_accounts

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_bank_accounts_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| bank_name | character varying(150) | NO |  |
| bank_branch | character varying(150) | NO |  |
| bank_account_number | character varying(35) | NO |  |
| bank_ifsc | character varying(11) | NO |  |
| account_type | character varying(20) | NO | 'SALARY'::character varying |
| is_primary_disbursal | boolean | NO | true |
| status | character varying(25) | NO | 'ACTIVE'::character varying |
| effective_from | date | NO | CURRENT_DATE |
| effective_to | date | YES |  |
| change_reason | text | YES |  |
| cancelled_cheque_s3_key | character varying(500) | YES |  |
| verified_by | character varying(150) | YES |  |
| verified_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| version | bigint | NO | 0 |
| reason | text | YES |  |
| requested_by | bigint | YES |  |
| scrutinized_by | bigint | YES |  |
| scrutinized_at | timestamp with time zone | YES |  |
| scrutiny_remarks | text | YES |  |
| rejection_remarks | text | YES |  |

Constraints:

- `employee_bank_accounts_account_type_check`: CHECK (((account_type)::text = ANY ((ARRAY['SAVINGS'::character varying, 'CURRENT'::character varying, 'SALARY'::character varying])::text[])))
- `employee_bank_accounts_bank_ifsc_check`: CHECK (((bank_ifsc)::text ~ '^[A-Z]{4}0[A-Z0-9]{6}$'::text))
- `employee_bank_accounts_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_bank_accounts_pkey`: PRIMARY KEY (id)
- `employee_bank_accounts_requested_by_fkey`: FOREIGN KEY (requested_by) REFERENCES employees(id)
- `employee_bank_accounts_scrutinized_by_fkey`: FOREIGN KEY (scrutinized_by) REFERENCES employees(id)
- `employee_bank_accounts_status_check`: CHECK (((status)::text = ANY ((ARRAY['PENDING_VERIFICATION'::character varying, 'ACTIVE'::character varying, 'HISTORICAL'::character varying, 'REJECTED'::character varying])::text[])))

Indexes:

- `employee_bank_accounts_pkey`: CREATE UNIQUE INDEX employee_bank_accounts_pkey ON public.employee_bank_accounts USING btree (id)
- `uq_idx_single_active_primary_bank`: CREATE UNIQUE INDEX uq_idx_single_active_primary_bank ON public.employee_bank_accounts USING btree (employee_id) WHERE ((is_primary_disbursal = true) AND ((status)::text = 'ACTIVE'::text) AND (deleted_at IS NULL))
- `ux_bank_account_pending_per_employee`: CREATE UNIQUE INDEX ux_bank_account_pending_per_employee ON public.employee_bank_accounts USING btree (employee_id) WHERE (((status)::text = 'PENDING_VERIFICATION'::text) AND (deleted_at IS NULL))

## employee_cea_claims

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_cea_claims_id_seq'::regclass) |
| claim_no | character varying(50) | NO |  |
| employee_id | bigint | NO |  |
| dependent_id | bigint | NO |  |
| academic_year | character varying(9) | NO |  |
| claim_type | character varying(30) | NO | 'CEA'::character varying |
| school_name | character varying(200) | NO |  |
| school_reg_no | character varying(100) | YES |  |
| standard_class | character varying(20) | NO |  |
| period_from | date | NO |  |
| period_to | date | NO |  |
| claimed_amount | numeric(12,2) | NO |  |
| admissible_amount | numeric(12,2) | NO |  |
| passed_amount | numeric(12,2) | YES |  |
| claim_status | character varying(30) | NO | 'SUBMITTED'::character varying |
| verified_by_officer | bigint | YES |  |
| verified_at | timestamp with time zone | YES |  |
| sanction_order_no | character varying(100) | YES |  |
| sanction_date | date | YES |  |
| sanctioned_by_officer | bigint | YES |  |
| bill_no | character varying(100) | YES |  |
| bill_date | date | YES |  |
| passed_by_officer | bigint | YES |  |
| passed_at | timestamp with time zone | YES |  |
| is_payroll_processed | boolean | NO | false |
| payroll_run_id | bigint | YES |  |
| supporting_doc_ref | character varying(100) | YES |  |
| rejection_reason | text | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_cea_claims_claim_no_key`: UNIQUE (claim_no)
- `employee_cea_claims_dependent_id_fkey`: FOREIGN KEY (dependent_id) REFERENCES employee_dependents(id)
- `employee_cea_claims_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_cea_claims_passed_by_officer_fkey`: FOREIGN KEY (passed_by_officer) REFERENCES employees(id)
- `employee_cea_claims_pkey`: PRIMARY KEY (id)
- `employee_cea_claims_sanctioned_by_officer_fkey`: FOREIGN KEY (sanctioned_by_officer) REFERENCES employees(id)
- `employee_cea_claims_verified_by_officer_fkey`: FOREIGN KEY (verified_by_officer) REFERENCES employees(id)
- `uq_cea_child_academic_type`: UNIQUE (dependent_id, academic_year, claim_type)

Indexes:

- `employee_cea_claims_claim_no_key`: CREATE UNIQUE INDEX employee_cea_claims_claim_no_key ON public.employee_cea_claims USING btree (claim_no)
- `employee_cea_claims_pkey`: CREATE UNIQUE INDEX employee_cea_claims_pkey ON public.employee_cea_claims USING btree (id)
- `idx_cea_claims_payroll_pickup`: CREATE INDEX idx_cea_claims_payroll_pickup ON public.employee_cea_claims USING btree (employee_id, is_payroll_processed) WHERE ((is_payroll_processed = false) AND ((claim_status)::text = 'BILL_PASSED'::text))
- `idx_cea_claims_payroll_run`: CREATE INDEX idx_cea_claims_payroll_run ON public.employee_cea_claims USING btree (payroll_run_id) WHERE (payroll_run_id IS NOT NULL)
- `uq_cea_child_academic_type`: CREATE UNIQUE INDEX uq_cea_child_academic_type ON public.employee_cea_claims USING btree (dependent_id, academic_year, claim_type)

## employee_dependents

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_dependents_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| name | character varying(150) | NO |  |
| relationship | character varying(50) | NO |  |
| date_of_birth | date | YES |  |
| is_dependent | boolean | NO | true |
| is_covered_medical | boolean | NO | false |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| is_divyang | boolean | NO | false |
| disability_percentage | numeric(5,2) | YES |  |
| is_multiple_birth_second_delivery | boolean | NO | false |
| gender | character varying(30) | YES |  |

Constraints:

- `ck_employee_dependents_disability_percentage`: CHECK (((disability_percentage IS NULL) OR ((disability_percentage >= (0)::numeric) AND (disability_percentage <= (100)::numeric))))
- `ck_employee_dependents_gender`: CHECK (((gender IS NULL) OR ((gender)::text = ANY (ARRAY['MALE'::text, 'FEMALE'::text, 'OTHER'::text, 'PREFER_NOT_TO_SAY'::text, 'TRANSGENDER'::text]))))
- `ck_employee_dependents_relationship`: CHECK (((relationship)::text = ANY ((ARRAY['FATHER'::character varying, 'MOTHER'::character varying, 'SPOUSE'::character varying, 'SON'::character varying, 'DAUGHTER'::character varying])::text[])))
- `employee_dependents_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_dependents_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_dependents_pkey`: CREATE UNIQUE INDEX employee_dependents_pkey ON public.employee_dependents USING btree (id)
- `idx_dependents_emp_id`: CREATE INDEX idx_dependents_emp_id ON public.employee_dependents USING btree (employee_id) WHERE (deleted_at IS NULL)
- `ix_employee_dependents_employee_id`: CREATE INDEX ix_employee_dependents_employee_id ON public.employee_dependents USING btree (employee_id)

## employee_deputation_records

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_deputation_records_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| deputation_direction | character varying(20) | NO |  |
| organization_name | character varying(200) | NO |  |
| organization_type | character varying(50) | NO |  |
| posting_station | character varying(100) | NO |  |
| is_same_station | boolean | NO | false |
| period_from | date | NO |  |
| period_to | date | NO |  |
| extension_valid_up_to | date | YES |  |
| pay_option | character varying(40) | NO |  |
| deputation_allowance_rate | numeric(5,2) | NO | 0.00 |
| deputation_allowance_cap | numeric(10,2) | NO | 0.00 |
| lspc_applicable | boolean | NO | true |
| lspc_borne_by | character varying(30) | NO | 'BORROWING_ORG'::character varying |
| lspc_monthly_rate | numeric(12,2) | NO | 0.00 |
| status | character varying(30) | NO | 'ACTIVE'::character varying |
| repatriation_order_no | character varying(100) | YES |  |
| repatriation_date | date | YES |  |
| remarks | text | YES |  |
| created_by | bigint | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_deputation_records_created_by_fkey`: FOREIGN KEY (created_by) REFERENCES employees(id)
- `employee_deputation_records_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_deputation_records_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_deputation_records_pkey`: CREATE UNIQUE INDEX employee_deputation_records_pkey ON public.employee_deputation_records USING btree (id)
- `idx_deputation_emp_active`: CREATE INDEX idx_deputation_emp_active ON public.employee_deputation_records USING btree (employee_id, status) WHERE ((status)::text = 'ACTIVE'::text)

## employee_document_dispositions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_document_dispositions_id_seq'::regclass) |
| document_id | bigint | NO |  |
| retention_application_id | bigint | NO |  |
| status | character varying(40) | NO |  |
| requested_by_employee_id | bigint | NO |  |
| requested_at | timestamp with time zone | NO | now() |
| approved_by_employee_id | bigint | YES |  |
| approved_at | timestamp with time zone | YES |  |
| rejection_reason | text | YES |  |
| version | bigint | NO | 0 |

Constraints:

- `ck_disposition_maker_checker`: CHECK (((approved_by_employee_id IS NULL) OR (approved_by_employee_id <> requested_by_employee_id)))
- `ck_disposition_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING_APPROVAL'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'BLOCKED_BY_HOLD'::character varying, 'EXECUTION_PENDING'::character varying, 'EXECUTING'::character varying, 'EXECUTED'::character varying, 'EXECUTION_FAILED_RETRYABLE'::character varying, 'EXECUTION_FAILED_TERMINAL'::character varying])::text[])))
- `employee_document_dispositions_approved_by_employee_id_fkey`: FOREIGN KEY (approved_by_employee_id) REFERENCES employees(id)
- `employee_document_dispositions_document_id_fkey`: FOREIGN KEY (document_id) REFERENCES employee_documents(id)
- `employee_document_dispositions_pkey`: PRIMARY KEY (id)
- `employee_document_dispositions_requested_by_employee_id_fkey`: FOREIGN KEY (requested_by_employee_id) REFERENCES employees(id)
- `employee_document_dispositions_retention_application_id_fkey`: FOREIGN KEY (retention_application_id) REFERENCES employee_document_retention_applications(id)

Indexes:

- `employee_document_dispositions_pkey`: CREATE UNIQUE INDEX employee_document_dispositions_pkey ON public.employee_document_dispositions USING btree (id)
- `ix_dispositions_status`: CREATE INDEX ix_dispositions_status ON public.employee_document_dispositions USING btree (status, requested_at)

## employee_document_holds

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_document_holds_id_seq'::regclass) |
| target_kind | character varying(20) | NO |  |
| target_document_id | bigint | YES |  |
| target_employee_id | bigint | YES |  |
| target_document_type_id | bigint | YES |  |
| case_reference | character varying(150) | YES |  |
| basis | character varying(100) | NO |  |
| reason | text | NO |  |
| authority | character varying(150) | YES |  |
| owner | character varying(150) | YES |  |
| status | character varying(20) | NO |  |
| placed_by_employee_id | bigint | NO |  |
| placed_at | timestamp with time zone | NO | now() |
| review_at | timestamp with time zone | YES |  |
| expires_at | timestamp with time zone | YES |  |
| released_by_employee_id | bigint | YES |  |
| released_at | timestamp with time zone | YES |  |
| release_reason | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_hold_expiry`: CHECK (((expires_at IS NOT NULL) AND (expires_at > placed_at)))
- `ck_hold_release`: CHECK (((((status)::text = 'RELEASED'::text) AND (released_by_employee_id IS NOT NULL) AND (released_at IS NOT NULL) AND (release_reason IS NOT NULL)) OR ((status)::text <> 'RELEASED'::text)))
- `ck_hold_status`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'RELEASED'::character varying, 'EXPIRED'::character varying])::text[])))
- `ck_hold_target`: CHECK (((((target_kind)::text = 'DOCUMENT'::text) AND (target_document_id IS NOT NULL) AND (target_employee_id IS NULL) AND (target_document_type_id IS NULL)) OR (((target_kind)::text = 'EMPLOYEE'::text) AND (target_document_id IS NULL) AND (target_employee_id IS NOT NULL) AND (target_document_type_id IS NULL)) OR (((target_kind)::text = 'DOCUMENT_TYPE'::text) AND (target_document_id IS NULL) AND (target_employee_id IS NULL) AND (target_document_type_id IS NOT NULL))))
- `employee_document_holds_pkey`: PRIMARY KEY (id)
- `employee_document_holds_placed_by_employee_id_fkey`: FOREIGN KEY (placed_by_employee_id) REFERENCES employees(id)
- `employee_document_holds_released_by_employee_id_fkey`: FOREIGN KEY (released_by_employee_id) REFERENCES employees(id)
- `employee_document_holds_target_document_id_fkey`: FOREIGN KEY (target_document_id) REFERENCES employee_documents(id)
- `employee_document_holds_target_document_type_id_fkey`: FOREIGN KEY (target_document_type_id) REFERENCES document_types(id)
- `employee_document_holds_target_employee_id_fkey`: FOREIGN KEY (target_employee_id) REFERENCES employees(id)

Indexes:

- `employee_document_holds_pkey`: CREATE UNIQUE INDEX employee_document_holds_pkey ON public.employee_document_holds USING btree (id)
- `ix_document_holds_active`: CREATE INDEX ix_document_holds_active ON public.employee_document_holds USING btree (target_document_id, status, expires_at)

## employee_document_purge_attempts

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_document_purge_attempts_id_seq'::regclass) |
| disposition_id | bigint | NO |  |
| operation_id | uuid | NO |  |
| attempt_number | integer | NO |  |
| executor_employee_id | bigint | YES |  |
| storage_outcome | character varying(30) | NO |  |
| safe_error_code | character varying(80) | YES |  |
| executed_at | timestamp with time zone | NO | now() |
| evidence_hash | character varying(64) | YES |  |

Constraints:

- `ck_purge_outcome`: CHECK (((storage_outcome)::text = ANY ((ARRAY['PURGED'::character varying, 'ALREADY_ABSENT'::character varying, 'FAILED_RETRYABLE'::character varying, 'FAILED_TERMINAL'::character varying])::text[])))
- `employee_document_purge_attempts_disposition_id_fkey`: FOREIGN KEY (disposition_id) REFERENCES employee_document_dispositions(id)
- `employee_document_purge_attempts_executor_employee_id_fkey`: FOREIGN KEY (executor_employee_id) REFERENCES employees(id)
- `employee_document_purge_attempts_operation_id_key`: UNIQUE (operation_id)
- `employee_document_purge_attempts_pkey`: PRIMARY KEY (id)
- `uq_purge_attempt_number`: UNIQUE (disposition_id, attempt_number)

Indexes:

- `employee_document_purge_attempts_operation_id_key`: CREATE UNIQUE INDEX employee_document_purge_attempts_operation_id_key ON public.employee_document_purge_attempts USING btree (operation_id)
- `employee_document_purge_attempts_pkey`: CREATE UNIQUE INDEX employee_document_purge_attempts_pkey ON public.employee_document_purge_attempts USING btree (id)
- `uq_purge_attempt_number`: CREATE UNIQUE INDEX uq_purge_attempt_number ON public.employee_document_purge_attempts USING btree (disposition_id, attempt_number)

## employee_document_retention_applications

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_document_retention_applications_id_seq'::regclass) |
| document_id | bigint | NO |  |
| policy_revision_id | bigint | NO |  |
| basis_date | date | YES |  |
| retention_due_date | date | YES |  |
| eligibility_status | character varying(32) | NO |  |
| calculated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_retention_application_status`: CHECK (((eligibility_status)::text = ANY ((ARRAY['RETENTION_ACTIVE'::character varying, 'DISPOSITION_ELIGIBLE'::character varying, 'CONFIGURATION_EXCEPTION'::character varying, 'PERMANENT'::character varying])::text[])))
- `employee_document_retention_application_policy_revision_id_fkey`: FOREIGN KEY (policy_revision_id) REFERENCES retention_policy_revisions(id)
- `employee_document_retention_applications_document_id_fkey`: FOREIGN KEY (document_id) REFERENCES employee_documents(id)
- `employee_document_retention_applications_pkey`: PRIMARY KEY (id)
- `uq_document_retention_application`: UNIQUE (document_id, policy_revision_id)

Indexes:

- `employee_document_retention_applications_pkey`: CREATE UNIQUE INDEX employee_document_retention_applications_pkey ON public.employee_document_retention_applications USING btree (id)
- `uq_document_retention_application`: CREATE UNIQUE INDEX uq_document_retention_application ON public.employee_document_retention_applications USING btree (document_id, policy_revision_id)

## employee_documents

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_documents_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| document_category | character varying(50) | NO |  |
| document_title | character varying(200) | NO |  |
| file_s3_key | character varying(500) | NO |  |
| mime_type | character varying(50) | NO | 'application/pdf'::character varying |
| file_size_bytes | bigint | YES |  |
| is_verified | boolean | NO | false |
| verified_by | character varying(150) | YES |  |
| verified_at | timestamp with time zone | YES |  |
| uploaded_at | timestamp with time zone | NO | now() |
| document_type_id | bigint | YES |  |
| original_filename | character varying(255) | YES |  |
| canonical_filename | character varying(255) | YES |  |
| sha256 | character varying(64) | YES |  |
| source_context | character varying(100) | YES |  |
| provenance | character varying(40) | NO | 'LEGACY'::character varying |
| confidentiality | character varying(30) | NO | 'RESTRICTED_HR'::character varying |
| document_date | date | YES |  |
| effective_date | date | YES |  |
| expiry_date | date | YES |  |
| reference_number | character varying(150) | YES |  |
| issuing_authority | character varying(200) | YES |  |
| supersedes_document_id | bigint | YES |  |
| retention_policy_id | bigint | YES |  |
| retention_policy_version | bigint | YES |  |
| legal_hold | boolean | NO | false |
| legal_hold_reason | text | YES |  |
| legal_hold_placed_at | timestamp with time zone | YES |  |
| legal_hold_released_at | timestamp with time zone | YES |  |
| version | bigint | NO | 0 |
| verification_status | character varying(30) | NO | 'PENDING'::character varying |
| verification_remarks | text | YES |  |
| verification_actor_employee_id | bigint | YES |  |
| verification_decided_at | timestamp with time zone | YES |  |
| logical_document_id | uuid | YES |  |
| version_number | integer | YES |  |
| superseded_at | timestamp with time zone | YES |  |
| current_version | boolean | NO | false |
| uploaded_by_employee_id | bigint | YES |  |

Constraints:

- `ck_employee_document_chain_version`: CHECK (((logical_document_id IS NULL) OR ((version_number IS NOT NULL) AND (version_number >= 1))))
- `ck_employee_document_current_is_verified`: CHECK (((NOT current_version) OR (((verification_status)::text = 'VERIFIED'::text) AND (superseded_at IS NULL))))
- `ck_employee_document_verification_status`: CHECK (((verification_status)::text = ANY ((ARRAY['PENDING'::character varying, 'VERIFIED'::character varying, 'REJECTED'::character varying])::text[])))
- `ck_employee_documents_confidentiality`: CHECK (((confidentiality)::text = ANY ((ARRAY['NORMAL_HR'::character varying, 'RESTRICTED_HR'::character varying, 'HIGHLY_CONFIDENTIAL'::character varying])::text[])))
- `employee_documents_document_category_check`: CHECK (((document_category)::text = ANY ((ARRAY['PHOTO'::character varying, 'SIGNATURE'::character varying, 'PAN_CARD'::character varying, 'AADHAAR'::character varying, 'CASTE_CERT'::character varying, 'PWBD_CERT'::character varying, 'APPOINTMENT_ORDER'::character varying, 'JOINING_REPORT'::character varying, 'SERVICE_BOOK_SCAN'::character varying, 'APAR'::character varying, 'DISCIPLINARY'::character varying, 'OTHER'::character varying])::text[])))
- `employee_documents_document_type_id_fkey`: FOREIGN KEY (document_type_id) REFERENCES document_types(id)
- `employee_documents_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_documents_pkey`: PRIMARY KEY (id)
- `employee_documents_retention_policy_id_fkey`: FOREIGN KEY (retention_policy_id) REFERENCES retention_policies(id)
- `employee_documents_supersedes_document_id_fkey`: FOREIGN KEY (supersedes_document_id) REFERENCES employee_documents(id)
- `employee_documents_uploaded_by_employee_id_fkey`: FOREIGN KEY (uploaded_by_employee_id) REFERENCES employees(id)
- `employee_documents_verification_actor_employee_id_fkey`: FOREIGN KEY (verification_actor_employee_id) REFERENCES employees(id)

Indexes:

- `employee_documents_pkey`: CREATE UNIQUE INDEX employee_documents_pkey ON public.employee_documents USING btree (id)
- `idx_employee_docs`: CREATE INDEX idx_employee_docs ON public.employee_documents USING btree (employee_id, document_category)
- `idx_employee_documents_type`: CREATE INDEX idx_employee_documents_type ON public.employee_documents USING btree (document_type_id)
- `uq_employee_document_chain_pending`: CREATE UNIQUE INDEX uq_employee_document_chain_pending ON public.employee_documents USING btree (logical_document_id) WHERE ((logical_document_id IS NOT NULL) AND ((verification_status)::text = 'PENDING'::text))
- `uq_employee_document_chain_version`: CREATE UNIQUE INDEX uq_employee_document_chain_version ON public.employee_documents USING btree (logical_document_id, version_number) WHERE (logical_document_id IS NOT NULL)
- `uq_employee_document_current_version`: CREATE UNIQUE INDEX uq_employee_document_current_version ON public.employee_documents USING btree (logical_document_id) WHERE ((logical_document_id IS NOT NULL) AND current_version)

## employee_employment_categories

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_employment_categories_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| employment_category | character varying(30) | NO |  |
| regular_basic_pay | numeric(12,2) | YES |  |
| regular_grade_pay | numeric(10,2) | YES | 0.00 |
| daily_wage_rate | numeric(10,2) | YES |  |
| wage_revision_order_no | character varying(100) | YES |  |
| fixed_lump_sum_monthly | numeric(12,2) | YES |  |
| contract_start_date | date | YES |  |
| contract_end_date | date | YES |  |
| contract_ref_order | character varying(100) | YES |  |
| vendor_id | bigint | YES |  |
| monthly_ctc | numeric(12,2) | YES |  |
| billing_rate_monthly | numeric(12,2) | YES |  |
| agency_employee_id | character varying(50) | YES |  |
| is_active | boolean | NO | true |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| scale_code | character varying(10) | YES |  |

Constraints:

- `chk_casual_data`: CHECK ((((employment_category)::text <> 'CASUAL'::text) OR (daily_wage_rate IS NOT NULL)))
- `chk_contractual_data`: CHECK ((((employment_category)::text <> 'CONTRACTUAL'::text) OR ((fixed_lump_sum_monthly IS NOT NULL) AND (contract_start_date IS NOT NULL))))
- `chk_outsourced_data`: CHECK ((((employment_category)::text <> 'OUTSOURCED'::text) OR ((vendor_id IS NOT NULL) AND (monthly_ctc IS NOT NULL))))
- `employee_employment_categories_daily_wage_rate_check`: CHECK (((daily_wage_rate IS NULL) OR (daily_wage_rate >= (0)::numeric)))
- `employee_employment_categories_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_employment_categories_employee_id_key`: UNIQUE (employee_id)
- `employee_employment_categories_employment_category_check`: CHECK (((employment_category)::text = ANY ((ARRAY['REGULAR'::character varying, 'CASUAL'::character varying, 'CONTRACTUAL'::character varying, 'OUTSOURCED'::character varying])::text[])))
- `employee_employment_categories_fixed_lump_sum_monthly_check`: CHECK (((fixed_lump_sum_monthly IS NULL) OR (fixed_lump_sum_monthly >= (0)::numeric)))
- `employee_employment_categories_monthly_ctc_check`: CHECK (((monthly_ctc IS NULL) OR (monthly_ctc >= (0)::numeric)))
- `employee_employment_categories_pkey`: PRIMARY KEY (id)
- `employee_employment_categories_scale_code_fkey`: FOREIGN KEY (scale_code) REFERENCES grade_scale_master(scale_code)
- `employee_employment_categories_vendor_id_fkey`: FOREIGN KEY (vendor_id) REFERENCES vendor_master(id) ON DELETE RESTRICT

Indexes:

- `employee_employment_categories_employee_id_key`: CREATE UNIQUE INDEX employee_employment_categories_employee_id_key ON public.employee_employment_categories USING btree (employee_id)
- `employee_employment_categories_pkey`: CREATE UNIQUE INDEX employee_employment_categories_pkey ON public.employee_employment_categories USING btree (id)
- `idx_emp_category`: CREATE INDEX idx_emp_category ON public.employee_employment_categories USING btree (employment_category)
- `idx_emp_employment_categories_scale_code`: CREATE INDEX idx_emp_employment_categories_scale_code ON public.employee_employment_categories USING btree (scale_code)
- `idx_emp_vendor_id`: CREATE INDEX idx_emp_vendor_id ON public.employee_employment_categories USING btree (vendor_id)

## employee_face_templates

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_face_templates_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| template | bytea | NO |  |
| template_dimension | integer | NO |  |
| template_version | integer | NO |  |
| model_id | character varying(60) | NO |  |
| status | character varying(10) | NO | 'ACTIVE'::character varying |
| enrolled_at | timestamp with time zone | NO | now() |
| enrolled_by_employee_id | bigint | YES |  |
| revoked_at | timestamp with time zone | YES |  |
| revoked_by_employee_id | bigint | YES |  |
| revoke_reason | character varying(300) | YES |  |

Constraints:

- `ck_eft_revoked`: CHECK ((((status)::text = 'REVOKED'::text) = (revoked_at IS NOT NULL)))
- `employee_face_templates_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_face_templates_enrolled_by_employee_id_fkey`: FOREIGN KEY (enrolled_by_employee_id) REFERENCES employees(id)
- `employee_face_templates_pkey`: PRIMARY KEY (id)
- `employee_face_templates_revoked_by_employee_id_fkey`: FOREIGN KEY (revoked_by_employee_id) REFERENCES employees(id)
- `employee_face_templates_status_check`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'REVOKED'::character varying])::text[])))
- `employee_face_templates_template_dimension_check`: CHECK ((template_dimension > 0))
- `uq_eft_version`: UNIQUE (employee_id, template_version)

Indexes:

- `employee_face_templates_pkey`: CREATE UNIQUE INDEX employee_face_templates_pkey ON public.employee_face_templates USING btree (id)
- `uq_eft_one_active`: CREATE UNIQUE INDEX uq_eft_one_active ON public.employee_face_templates USING btree (employee_id) WHERE ((status)::text = 'ACTIVE'::text)
- `uq_eft_version`: CREATE UNIQUE INDEX uq_eft_version ON public.employee_face_templates USING btree (employee_id, template_version)

## employee_family_details

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_family_details_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| father_name | character varying(150) | NO |  |
| mother_name | character varying(150) | YES |  |
| spouse_name | character varying(150) | YES |  |
| spouse_dob | date | YES |  |
| dependent_count | integer | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `employee_family_details_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_family_details_employee_id_key`: UNIQUE (employee_id)
- `employee_family_details_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_family_details_employee_id_key`: CREATE UNIQUE INDEX employee_family_details_employee_id_key ON public.employee_family_details USING btree (employee_id)
- `employee_family_details_pkey`: CREATE UNIQUE INDEX employee_family_details_pkey ON public.employee_family_details USING btree (id)

## employee_functional_role_assignment

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| assignment_id | uuid | NO | gen_random_uuid() |
| role_id | uuid | NO |  |
| employee_id | bigint | NO |  |
| department_id | bigint | YES |  |
| office_id | bigint | YES |  |
| zone_code | character varying(50) | YES |  |
| office_order_ref | character varying(100) | NO |  |
| order_date | date | NO |  |
| valid_from | date | NO |  |
| valid_to | date | YES |  |
| is_primary_role | boolean | NO | false |
| is_active | boolean | NO | true |
| created_at | timestamp with time zone | NO | CURRENT_TIMESTAMP |

Constraints:

- `chk_assignment_dates`: CHECK (((valid_to IS NULL) OR (valid_to >= valid_from)))
- `employee_functional_role_assignment_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `employee_functional_role_assignment_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_functional_role_assignment_office_id_fkey`: FOREIGN KEY (office_id) REFERENCES ro_master(id)
- `employee_functional_role_assignment_pkey`: PRIMARY KEY (assignment_id)
- `employee_functional_role_assignment_role_id_fkey`: FOREIGN KEY (role_id) REFERENCES functional_role_master(role_id)

Indexes:

- `employee_functional_role_assignment_pkey`: CREATE UNIQUE INDEX employee_functional_role_assignment_pkey ON public.employee_functional_role_assignment USING btree (assignment_id)
- `ix_efra_employee_active`: CREATE INDEX ix_efra_employee_active ON public.employee_functional_role_assignment USING btree (employee_id, is_active)
- `ix_efra_role_active_dept_office`: CREATE INDEX ix_efra_role_active_dept_office ON public.employee_functional_role_assignment USING btree (role_id, is_active, department_id, office_id)

## employee_ida_arrear_breakups

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_ida_arrear_breakups_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| da_rate_history_id | bigint | NO |  |
| payroll_run_id | bigint | NO |  |
| retro_month | integer | NO |  |
| retro_year | integer | NO |  |
| historical_basic | numeric(12,2) | NO |  |
| total_calendar_days | integer | NO |  |
| paid_days | numeric(4,1) | NO |  |
| old_ida_rate | numeric(6,3) | NO |  |
| new_ida_rate | numeric(6,3) | NO |  |
| delta_ida_rate | numeric(6,3) | NO |  |
| gross_ida_arrear | numeric(12,2) | NO |  |
| employee_cpf_arrear | numeric(12,2) | NO | 0.00 |
| employer_jcpf_arrear | numeric(12,2) | NO | 0.00 |
| employee_nps_arrear | numeric(12,2) | NO | 0.00 |
| employer_nps_arrear | numeric(12,2) | NO | 0.00 |
| net_ida_arrear | numeric(12,2) | NO |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_ida_arrear_breakups_da_rate_history_id_fkey`: FOREIGN KEY (da_rate_history_id) REFERENCES da_rate_history(id)
- `employee_ida_arrear_breakups_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_ida_arrear_breakups_payroll_run_id_fkey`: FOREIGN KEY (payroll_run_id) REFERENCES payroll_runs(id)
- `employee_ida_arrear_breakups_pkey`: PRIMARY KEY (id)
- `uq_emp_retro_history`: UNIQUE (employee_id, da_rate_history_id, retro_month, retro_year)

Indexes:

- `employee_ida_arrear_breakups_pkey`: CREATE UNIQUE INDEX employee_ida_arrear_breakups_pkey ON public.employee_ida_arrear_breakups USING btree (id)
- `idx_emp_ida_arrear_run`: CREATE INDEX idx_emp_ida_arrear_run ON public.employee_ida_arrear_breakups USING btree (payroll_run_id, employee_id)
- `uq_emp_retro_history`: CREATE UNIQUE INDEX uq_emp_retro_history ON public.employee_ida_arrear_breakups USING btree (employee_id, da_rate_history_id, retro_month, retro_year)

## employee_incoming_fund_transfers

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_incoming_fund_transfers_id_seq'::regclass) |
| transfer_reference_no | character varying(50) | NO |  |
| employee_id | bigint | NO |  |
| past_service_record_id | bigint | YES |  |
| source_organization_name | character varying(200) | NO |  |
| source_organization_type | character varying(50) | NO |  |
| transfer_type | character varying(30) | NO |  |
| relieving_date | date | NO |  |
| jci_joining_date | date | NO |  |
| payment_mode | character varying(20) | NO |  |
| instrument_or_utr_no | character varying(100) | NO |  |
| instrument_date | date | NO |  |
| bank_realization_date | date | NO |  |
| bank_account_code | character varying(30) | NO |  |
| ee_cpf_principal | numeric(12,2) | NO | 0.00 |
| ee_cpf_interest | numeric(12,2) | NO | 0.00 |
| er_jcpf_principal | numeric(12,2) | NO | 0.00 |
| er_jcpf_interest | numeric(12,2) | NO | 0.00 |
| vpf_principal | numeric(12,2) | NO | 0.00 |
| vpf_interest | numeric(12,2) | NO | 0.00 |
| total_cpf_transferred | numeric(14,2) | NO |  |
| pension_scheme | character varying(10) | NO |  |
| pension_corpus_amount | numeric(12,2) | NO | 0.00 |
| pran_or_ppo_no | character varying(50) | YES |  |
| past_qualifying_service_years | integer | NO | 0 |
| past_qualifying_service_days | integer | NO | 0 |
| gratuity_transferred_amount | numeric(12,2) | NO | 0.00 |
| is_gratuity_service_counted | boolean | NO | true |
| annexure_k_doc_ref | character varying(100) | YES |  |
| sanction_order_no | character varying(100) | YES |  |
| sanction_date | date | YES |  |
| status | character varying(30) | NO | 'SUBMITTED'::character varying |
| credited_at | timestamp with time zone | YES |  |
| credited_by | bigint | YES |  |
| created_by | bigint | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| rejection_remarks | text | YES |  |

Constraints:

- `ck_incoming_transfer_payment_mode`: CHECK (((payment_mode)::text = ANY ((ARRAY['CHEQUE'::character varying, 'DEMAND_DRAFT'::character varying, 'NEFT'::character varying, 'RTGS'::character varying, 'OTHER'::character varying])::text[])))
- `ck_incoming_transfer_source_org_type`: CHECK (((source_organization_type)::text = ANY (ARRAY['CENTRAL_GOVT'::text, 'STATE_GOVT'::text, 'CENTRAL_PSU'::text, 'STATE_PSU'::text, 'AUTONOMOUS_BODY'::text, 'DEFENCE_ARMY_NAVY_AIRFORCE'::text, 'PRIVATE_SECTOR'::text, 'PSB'::text, 'PSI'::text, 'OTHER'::text])))
- `ck_incoming_transfer_status`: CHECK (((status)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'VERIFIED_BY_TRUST'::character varying, 'CREDITED_TO_LEDGER'::character varying, 'REJECTED'::character varying])::text[])))
- `ck_incoming_transfer_type`: CHECK (((transfer_type)::text = ANY ((ARRAY['PF_ONLY'::character varying, 'PENSION_ONLY'::character varying, 'PF_AND_PENSION'::character varying])::text[])))
- `employee_incoming_fund_transfers_created_by_fkey`: FOREIGN KEY (created_by) REFERENCES employees(id)
- `employee_incoming_fund_transfers_credited_by_fkey`: FOREIGN KEY (credited_by) REFERENCES employees(id)
- `employee_incoming_fund_transfers_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_incoming_fund_transfers_pkey`: PRIMARY KEY (id)
- `employee_incoming_fund_transfers_transfer_reference_no_key`: UNIQUE (transfer_reference_no)

Indexes:

- `employee_incoming_fund_transfers_pkey`: CREATE UNIQUE INDEX employee_incoming_fund_transfers_pkey ON public.employee_incoming_fund_transfers USING btree (id)
- `employee_incoming_fund_transfers_transfer_reference_no_key`: CREATE UNIQUE INDEX employee_incoming_fund_transfers_transfer_reference_no_key ON public.employee_incoming_fund_transfers USING btree (transfer_reference_no)
- `idx_inc_transfer_emp`: CREATE INDEX idx_inc_transfer_emp ON public.employee_incoming_fund_transfers USING btree (employee_id, status)

## employee_loans

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_loans_id_seq'::regclass) |
| loan_type_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| loan_account_number | character varying(50) | NO |  |
| principal_amount | numeric(12,2) | NO |  |
| interest_rate | numeric(5,2) | NO |  |
| total_installments | integer | NO |  |
| remaining_installments | integer | NO |  |
| outstanding_principal | numeric(12,2) | NO |  |
| status | character varying(20) | NO | 'SANCTIONED'::character varying |
| sanction_date | date | NO |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `ck_employee_loans_status`: CHECK (((status)::text = ANY ((ARRAY['SANCTIONED'::character varying, 'DISBURSED'::character varying, 'ACTIVE'::character varying, 'CLOSED'::character varying, 'FORECLOSED'::character varying, 'WRITTEN_OFF'::character varying])::text[])))
- `employee_loans_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_loans_loan_type_id_fkey`: FOREIGN KEY (loan_type_id) REFERENCES loan_type_master(id)
- `employee_loans_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_loans_pkey`: CREATE UNIQUE INDEX employee_loans_pkey ON public.employee_loans USING btree (id)
- `ix_employee_loans_employee_id`: CREATE INDEX ix_employee_loans_employee_id ON public.employee_loans USING btree (employee_id)
- `uq_employee_loans_account_number_active`: CREATE UNIQUE INDEX uq_employee_loans_account_number_active ON public.employee_loans USING btree (loan_account_number) WHERE (deleted_at IS NULL)

## employee_movement_records

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_movement_records_id_seq'::regclass) |
| order_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| transfer_nature | character varying(30) | NO | 'ADMINISTRATIVE'::character varying |
| is_transfer_benefit_admissible | boolean | NO | true |
| request_application_ref | character varying(100) | YES |  |
| request_reason | character varying(255) | YES |  |
| from_office_id | bigint | NO |  |
| from_department_id | bigint | YES |  |
| from_designation_id | bigint | NO |  |
| from_pay_scale | character varying(50) | YES |  |
| to_office_id | bigint | NO |  |
| to_department_id | bigint | YES |  |
| to_designation_id | bigint | NO |  |
| to_pay_scale | character varying(50) | YES |  |
| station_distance_km | integer | NO | 0 |
| promotional_basic_pay | numeric(12,2) | YES |  |
| release_order_ref | character varying(100) | YES |  |
| release_date | date | YES |  |
| release_session | character varying(10) | YES |  |
| released_at_dbtimestamp | timestamp with time zone | YES |  |
| joining_report_no | character varying(100) | YES |  |
| joining_date | date | YES |  |
| joining_db_timestamp | timestamp with time zone | YES |  |
| joining_session | character varying(10) | YES |  |
| joining_latitude | numeric(9,6) | YES |  |
| joining_longitude | numeric(9,6) | YES |  |
| joining_gps_accuracy | numeric(8,2) | YES |  |
| joining_distance_meters | double precision | YES |  |
| is_geo_verified | boolean | NO | false |
| submission_ip | character varying(45) | YES |  |
| joining_remarks | text | YES |  |
| admissible_jt_days | integer | NO | 0 |
| joining_time_availed_days | integer | NO | 0 |
| unavailed_jt_days | integer | NO | 0 |
| el_credited_days | integer | NO | 0 |
| is_el_credited | boolean | NO | false |
| leave_ledger_txn_id | bigint | YES |  |
| probation_period_months | integer | NO | 0 |
| probation_end_date | date | YES |  |
| payroll_sync_status | character varying(30) | NO | 'PENDING'::character varying |
| lpc_number | character varying(100) | YES |  |
| effective_pay_fixation_date | date | YES |  |
| excess_transit_lwp_days | integer | NO | 0 |
| movement_status | character varying(30) | NO | 'ORDERED'::character varying |
| joining_status | character varying(30) | NO | 'NOT_SUBMITTED'::character varying |
| approved_by_officer_id | bigint | YES |  |
| approved_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| clarification_remarks | text | YES |  |
| clarification_requested_by | bigint | YES |  |
| clarification_requested_at | timestamp with time zone | YES |  |
| resubmission_count | integer | NO | 0 |
| resubmitted_at | timestamp with time zone | YES |  |
| lpc_issue_date | date | YES |  |
| lpc_signatory_name | character varying(100) | YES |  |
| lpc_signatory_designation | character varying(100) | YES |  |
| from_dpc_id | bigint | YES |  |
| to_dpc_id | bigint | YES |  |

Constraints:

- `ck_employee_movement_records_joining_session`: CHECK (((joining_session IS NULL) OR ((joining_session)::text = ANY ((ARRAY['FORENOON'::character varying, 'AFTERNOON'::character varying])::text[]))))
- `ck_employee_movement_records_joining_status`: CHECK (((joining_status)::text = ANY ((ARRAY['NOT_SUBMITTED'::character varying, 'PENDING_VERIFICATION'::character varying, 'CLARIFICATION_REQUESTED'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying])::text[])))
- `ck_employee_movement_records_movement_status`: CHECK (((movement_status)::text = ANY ((ARRAY['ORDERED'::character varying, 'RELIEVED'::character varying, 'JOINED'::character varying])::text[])))
- `ck_employee_movement_records_payroll_sync_status`: CHECK (((payroll_sync_status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROCESSED'::character varying, 'LPC_ISSUED'::character varying, 'LPC_ACCEPTED'::character varying])::text[])))
- `ck_employee_movement_records_release_session`: CHECK (((release_session IS NULL) OR ((release_session)::text = ANY ((ARRAY['FORENOON'::character varying, 'AFTERNOON'::character varying])::text[]))))
- `ck_employee_movement_records_transfer_nature`: CHECK (((transfer_nature)::text = ANY ((ARRAY['ADMINISTRATIVE'::character varying, 'OWN_REQUEST'::character varying, 'MUTUAL'::character varying])::text[])))
- `employee_movement_records_approved_by_officer_id_fkey`: FOREIGN KEY (approved_by_officer_id) REFERENCES employees(id)
- `employee_movement_records_clarification_requested_by_fkey`: FOREIGN KEY (clarification_requested_by) REFERENCES employees(id)
- `employee_movement_records_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_movement_records_from_department_id_fkey`: FOREIGN KEY (from_department_id) REFERENCES departments(id)
- `employee_movement_records_from_designation_id_fkey`: FOREIGN KEY (from_designation_id) REFERENCES designations(id)
- `employee_movement_records_from_dpc_id_fkey`: FOREIGN KEY (from_dpc_id) REFERENCES dpc_master(id)
- `employee_movement_records_from_office_id_fkey`: FOREIGN KEY (from_office_id) REFERENCES ro_master(id)
- `employee_movement_records_leave_ledger_txn_id_fkey`: FOREIGN KEY (leave_ledger_txn_id) REFERENCES leave_ledger_entries(id)
- `employee_movement_records_order_id_fkey`: FOREIGN KEY (order_id) REFERENCES movement_orders(id)
- `employee_movement_records_pkey`: PRIMARY KEY (id)
- `employee_movement_records_to_department_id_fkey`: FOREIGN KEY (to_department_id) REFERENCES departments(id)
- `employee_movement_records_to_designation_id_fkey`: FOREIGN KEY (to_designation_id) REFERENCES designations(id)
- `employee_movement_records_to_dpc_id_fkey`: FOREIGN KEY (to_dpc_id) REFERENCES dpc_master(id)
- `employee_movement_records_to_office_id_fkey`: FOREIGN KEY (to_office_id) REFERENCES ro_master(id)
- `uq_employee_movement_records_joining_report_no`: UNIQUE (joining_report_no)

Indexes:

- `employee_movement_records_pkey`: CREATE UNIQUE INDEX employee_movement_records_pkey ON public.employee_movement_records USING btree (id)
- `ix_employee_movement_records_employee_id`: CREATE INDEX ix_employee_movement_records_employee_id ON public.employee_movement_records USING btree (employee_id)
- `ix_employee_movement_records_joining_status`: CREATE INDEX ix_employee_movement_records_joining_status ON public.employee_movement_records USING btree (joining_status)
- `ix_employee_movement_records_movement_status`: CREATE INDEX ix_employee_movement_records_movement_status ON public.employee_movement_records USING btree (movement_status)
- `ix_employee_movement_records_order_id`: CREATE INDEX ix_employee_movement_records_order_id ON public.employee_movement_records USING btree (order_id)
- `uq_employee_movement_records_joining_report_no`: CREATE UNIQUE INDEX uq_employee_movement_records_joining_report_no ON public.employee_movement_records USING btree (joining_report_no)

## employee_nominees

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_nominees_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| name | character varying(150) | NO |  |
| relationship | character varying(50) | NO |  |
| share_percentage | numeric(5,2) | NO |  |
| nominee_for | character varying(50) | NO |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| dependent_id | bigint | YES |  |

Constraints:

- `ck_employee_nominees_nominee_for`: CHECK (((nominee_for)::text = ANY ((ARRAY['PF'::character varying, 'GRATUITY'::character varying])::text[])))
- `ck_employee_nominees_relationship`: CHECK (((relationship)::text = ANY ((ARRAY['FATHER'::character varying, 'MOTHER'::character varying, 'SPOUSE'::character varying, 'SON'::character varying, 'DAUGHTER'::character varying])::text[])))
- `ck_employee_nominees_share_percentage`: CHECK (((share_percentage >= (0)::numeric) AND (share_percentage <= (100)::numeric)))
- `employee_nominees_dependent_id_fkey`: FOREIGN KEY (dependent_id) REFERENCES employee_dependents(id)
- `employee_nominees_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_nominees_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_nominees_pkey`: CREATE UNIQUE INDEX employee_nominees_pkey ON public.employee_nominees USING btree (id)
- `idx_nominees_emp_id`: CREATE INDEX idx_nominees_emp_id ON public.employee_nominees USING btree (employee_id)
- `ix_employee_nominees_dependent_id`: CREATE INDEX ix_employee_nominees_dependent_id ON public.employee_nominees USING btree (dependent_id)
- `ix_employee_nominees_employee_id`: CREATE INDEX ix_employee_nominees_employee_id ON public.employee_nominees USING btree (employee_id)

## employee_nps_declarations

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_nps_declarations_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| financial_year | character varying(9) | NO |  |
| nps_percentage | numeric(5,2) | NO |  |
| effective_from | date | NO |  |
| status | character varying(20) | NO | 'ACTIVE'::character varying |
| declared_by | bigint | YES |  |
| remarks | character varying(255) | YES |  |
| created_at | timestamp with time zone | YES | now() |

Constraints:

- `employee_nps_declarations_declared_by_fkey`: FOREIGN KEY (declared_by) REFERENCES employees(id)
- `employee_nps_declarations_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_nps_declarations_financial_year_check`: CHECK (((financial_year)::text ~ '^[0-9]{4}-[0-9]{4}$'::text))
- `employee_nps_declarations_nps_percentage_check`: CHECK (((nps_percentage >= 3.00) AND (nps_percentage <= 10.00)))
- `employee_nps_declarations_pkey`: PRIMARY KEY (id)
- `employee_nps_declarations_status_check`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SUPERSEDED'::character varying, 'CANCELLED'::character varying])::text[])))
- `uq_emp_nps_fy`: UNIQUE (employee_id, financial_year)

Indexes:

- `employee_nps_declarations_pkey`: CREATE UNIQUE INDEX employee_nps_declarations_pkey ON public.employee_nps_declarations USING btree (id)
- `uq_emp_nps_fy`: CREATE UNIQUE INDEX uq_emp_nps_fy ON public.employee_nps_declarations USING btree (employee_id, financial_year)

## employee_onboarding_drafts

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_onboarding_drafts_id_seq'::regclass) |
| draft_code | character varying(30) | NO |  |
| employee_code | character varying(50) | NO |  |
| current_step | integer | NO | 1 |
| max_step_completed | integer | NO | 0 |
| status | character varying(20) | NO | 'IN_PROGRESS'::character varying |
| step_payloads | jsonb | NO | '{}'::jsonb |
| initiated_by | character varying(150) | YES |  |
| submitted_employee_id | bigint | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| submitted_at | timestamp with time zone | YES |  |

Constraints:

- `ck_onboarding_draft_current_step`: CHECK (((current_step >= 1) AND (current_step <= 8)))
- `ck_onboarding_draft_max_step`: CHECK (((max_step_completed >= 0) AND (max_step_completed <= 8)))
- `ck_onboarding_draft_status`: CHECK (((status)::text = ANY ((ARRAY['IN_PROGRESS'::character varying, 'SUBMITTED'::character varying, 'CANCELLED'::character varying])::text[])))
- `employee_onboarding_drafts_pkey`: PRIMARY KEY (id)
- `employee_onboarding_drafts_submitted_employee_id_fkey`: FOREIGN KEY (submitted_employee_id) REFERENCES employees(id)

Indexes:

- `employee_onboarding_drafts_pkey`: CREATE UNIQUE INDEX employee_onboarding_drafts_pkey ON public.employee_onboarding_drafts USING btree (id)
- `ix_onboarding_draft_status`: CREATE INDEX ix_onboarding_draft_status ON public.employee_onboarding_drafts USING btree (status)
- `uq_onboarding_draft_code`: CREATE UNIQUE INDEX uq_onboarding_draft_code ON public.employee_onboarding_drafts USING btree (draft_code)
- `uq_onboarding_draft_employee_code`: CREATE UNIQUE INDEX uq_onboarding_draft_employee_code ON public.employee_onboarding_drafts USING btree (employee_code)

## employee_past_service_records

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_past_service_records_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| organization_name | character varying(200) | NO |  |
| organization_type | character varying(30) | NO |  |
| designation_held | character varying(150) | NO |  |
| from_date | date | NO |  |
| to_date | date | NO |  |
| total_service_days | integer | YES |  |
| last_pay_scale_pattern | character varying(10) | YES |  |
| last_drawn_basic | numeric(12,2) | YES |  |
| last_drawn_gross | numeric(12,2) | YES |  |
| is_qualifying_for_pension_gratuity | boolean | NO | false |
| qualifying_service_order_ref | character varying(100) | YES |  |
| reason_for_leaving | character varying(150) | YES |  |
| experience_certificate_s3_key | character varying(500) | YES |  |
| relieving_noc_document_s3_key | character varying(500) | YES |  |
| is_verified | boolean | NO | false |
| verified_by | character varying(150) | YES |  |
| verified_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `chk_past_service_dates`: CHECK ((to_date >= from_date))
- `employee_past_service_records_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_past_service_records_last_pay_scale_pattern_check`: CHECK (((last_pay_scale_pattern)::text = ANY ((ARRAY['IDA'::character varying, 'CDA'::character varying, 'CONSOLIDATED'::character varying, 'OTHER'::character varying])::text[])))
- `employee_past_service_records_organization_type_check`: CHECK (((organization_type)::text = ANY (ARRAY['CENTRAL_GOVT'::text, 'STATE_GOVT'::text, 'CENTRAL_PSU'::text, 'STATE_PSU'::text, 'AUTONOMOUS_BODY'::text, 'DEFENCE_ARMY_NAVY_AIRFORCE'::text, 'PRIVATE_SECTOR'::text, 'PSB'::text, 'PSI'::text, 'OTHER'::text])))
- `employee_past_service_records_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_past_service_records_pkey`: CREATE UNIQUE INDEX employee_past_service_records_pkey ON public.employee_past_service_records USING btree (id)
- `idx_emp_past_service`: CREATE INDEX idx_emp_past_service ON public.employee_past_service_records USING btree (employee_id) WHERE (deleted_at IS NULL)

## employee_qualifications

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_qualifications_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| qualification_level | character varying(30) | NO |  |
| degree_title | character varying(150) | NO |  |
| specialization | character varying(150) | YES |  |
| board_university | character varying(200) | NO |  |
| institution_name | character varying(200) | YES |  |
| passing_year | integer | NO |  |
| percentage_cgpa | numeric(5,2) | YES |  |
| division_class | character varying(20) | YES |  |
| course_type | character varying(20) | NO | 'FULL_TIME'::character varying |
| is_highest_qualification | boolean | NO | false |
| certificate_document_s3_key | character varying(500) | YES |  |
| is_verified | boolean | NO | false |
| verified_by | character varying(150) | YES |  |
| verified_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `employee_qualifications_course_type_check`: CHECK (((course_type)::text = ANY (ARRAY['FULL_TIME'::text, 'PART_TIME'::text, 'DISTANCE_CORRESPONDENCE'::text, 'ONLINE'::text, 'PRIVATE'::text])))
- `employee_qualifications_division_class_check`: CHECK (((division_class)::text = ANY ((ARRAY['DISTINCTION'::character varying, 'FIRST_CLASS'::character varying, 'SECOND_CLASS'::character varying, 'PASS_CLASS'::character varying, 'GRADE_A'::character varying, 'GRADE_B'::character varying, 'GRADE_C'::character varying])::text[])))
- `employee_qualifications_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_qualifications_passing_year_check`: CHECK (((passing_year >= 1950) AND (passing_year <= 2100)))
- `employee_qualifications_percentage_cgpa_check`: CHECK (((percentage_cgpa >= (0)::numeric) AND (percentage_cgpa <= (100)::numeric)))
- `employee_qualifications_pkey`: PRIMARY KEY (id)
- `employee_qualifications_qualification_level_check`: CHECK (((qualification_level)::text = ANY (ARRAY['10TH_SECONDARY'::text, '12TH_HIGHER_SECONDARY'::text, 'DIPLOMA'::text, 'GRADUATION'::text, 'POST_GRADUATION'::text, 'DOCTORATE_PHD'::text, 'PROFESSIONAL_CERTIFICATION'::text, 'CA_CMA_CS'::text, 'OTHER'::text])))

Indexes:

- `employee_qualifications_pkey`: CREATE UNIQUE INDEX employee_qualifications_pkey ON public.employee_qualifications USING btree (id)
- `idx_emp_qualifications`: CREATE INDEX idx_emp_qualifications ON public.employee_qualifications USING btree (employee_id) WHERE (deleted_at IS NULL)

## employee_quarter_allotments

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_quarter_allotments_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| allotment_order_no | character varying(100) | YES |  |
| license_fee | numeric(10,2) | NO | 0.00 |
| water_charges | numeric(10,2) | NO | 0.00 |
| electric_charges | numeric(10,2) | NO | 0.00 |
| allotted_from | date | NO |  |
| vacated_on | date | YES |  |
| status | character varying(20) | NO | 'OCCUPIED'::character varying |
| remarks | character varying(255) | YES |  |
| created_at | timestamp with time zone | YES | now() |
| updated_at | timestamp with time zone | YES | now() |
| address_line1 | character varying(255) | NO | ''::character varying |
| address_line2 | character varying(255) | YES |  |
| city | character varying(100) | YES |  |
| state_code | character varying(20) | YES |  |
| pincode | character varying(10) | YES |  |
| sync_current_address | boolean | NO | true |

Constraints:

- `chk_allotment_dates`: CHECK (((vacated_on IS NULL) OR (vacated_on >= allotted_from)))
- `employee_quarter_allotments_electric_charges_check`: CHECK ((electric_charges >= 0.00))
- `employee_quarter_allotments_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE RESTRICT
- `employee_quarter_allotments_license_fee_check`: CHECK ((license_fee >= 0.00))
- `employee_quarter_allotments_pkey`: PRIMARY KEY (id)
- `employee_quarter_allotments_state_code_fkey`: FOREIGN KEY (state_code) REFERENCES state_master(state_code)
- `employee_quarter_allotments_status_check`: CHECK (((status)::text = ANY ((ARRAY['OCCUPIED'::character varying, 'VACATED'::character varying, 'SURRENDERED'::character varying, 'CANCELLED'::character varying])::text[])))
- `employee_quarter_allotments_water_charges_check`: CHECK ((water_charges >= 0.00))

Indexes:

- `employee_quarter_allotments_pkey`: CREATE UNIQUE INDEX employee_quarter_allotments_pkey ON public.employee_quarter_allotments USING btree (id)
- `idx_quarter_emp_dates`: CREATE INDEX idx_quarter_emp_dates ON public.employee_quarter_allotments USING btree (employee_id, allotted_from, vacated_on)
- `idx_quarter_status`: CREATE INDEX idx_quarter_status ON public.employee_quarter_allotments USING btree (status)

## employee_recruitment_details

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_recruitment_details_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| recruitment_id | character varying(50) | YES |  |
| advertisement_no | character varying(100) | YES |  |
| recruitment_year | integer | NO |  |
| recruitment_mode | character varying(50) | NO |  |
| selection_method | character varying(50) | NO |  |
| recruitment_agency | character varying(100) | YES |  |
| appointment_letter_no | character varying(100) | NO |  |
| appointment_letter_date | date | NO |  |
| offer_letter_date | date | YES |  |
| joining_letter_date | date | NO |  |
| date_of_joining_psu | date | NO |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `employee_recruitment_details_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_recruitment_details_employee_id_key`: UNIQUE (employee_id)
- `employee_recruitment_details_pkey`: PRIMARY KEY (id)
- `employee_recruitment_details_recruitment_mode_check`: CHECK (((recruitment_mode)::text = ANY ((ARRAY['DIRECT_RECRUITMENT'::character varying, 'PROMOTION'::character varying, 'DEPUTATION'::character varying, 'COMPASSIONATE'::character varying, 'ABSORPTION'::character varying])::text[])))
- `employee_recruitment_details_recruitment_year_check`: CHECK ((recruitment_year >= 1950))

Indexes:

- `employee_recruitment_details_employee_id_key`: CREATE UNIQUE INDEX employee_recruitment_details_employee_id_key ON public.employee_recruitment_details USING btree (employee_id)
- `employee_recruitment_details_pkey`: CREATE UNIQUE INDEX employee_recruitment_details_pkey ON public.employee_recruitment_details USING btree (id)

## employee_service_book

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_service_book_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| event_date | date | NO |  |
| event_type | character varying(50) | NO |  |
| order_number | character varying(100) | YES |  |
| order_date | date | YES |  |
| department_id | bigint | YES |  |
| designation_id | bigint | YES |  |
| regional_office_id | bigint | YES |  |
| basic_pay | numeric(12,2) | YES |  |
| event_description | text | YES |  |
| remarks | text | YES |  |
| is_migrated | boolean | NO | true |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| grade_scale_id | bigint | YES |  |
| days_encashed | numeric(5,2) | YES |  |
| da_rate | numeric(6,2) | YES |  |
| gross_amount | numeric(12,2) | YES |  |
| incoming_transfer_id | bigint | YES |  |
| leave_source_type | character varying(40) | YES |  |
| leave_source_id | bigint | YES |  |
| leave_ledger_entry_id | bigint | YES |  |
| leave_financial_event_id | bigint | YES |  |
| leave_revision_id | bigint | YES |  |

Constraints:

- `employee_service_book_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `employee_service_book_designation_id_fkey`: FOREIGN KEY (designation_id) REFERENCES designations(id)
- `employee_service_book_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_service_book_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `employee_service_book_incoming_transfer_id_fkey`: FOREIGN KEY (incoming_transfer_id) REFERENCES employee_incoming_fund_transfers(id)
- `employee_service_book_leave_financial_event_id_fkey`: FOREIGN KEY (leave_financial_event_id) REFERENCES leave_financial_events(id)
- `employee_service_book_leave_ledger_entry_id_fkey`: FOREIGN KEY (leave_ledger_entry_id) REFERENCES leave_ledger_entries(id)
- `employee_service_book_leave_revision_id_fkey`: FOREIGN KEY (leave_revision_id) REFERENCES leave_financial_revisions(id)
- `employee_service_book_pkey`: PRIMARY KEY (id)
- `employee_service_book_regional_office_id_fkey`: FOREIGN KEY (regional_office_id) REFERENCES ro_master(id)

Indexes:

- `employee_service_book_pkey`: CREATE UNIQUE INDEX employee_service_book_pkey ON public.employee_service_book USING btree (id)
- `idx_service_book_emp`: CREATE INDEX idx_service_book_emp ON public.employee_service_book USING btree (employee_id, event_date)
- `ix_employee_service_book_employee_id`: CREATE INDEX ix_employee_service_book_employee_id ON public.employee_service_book USING btree (employee_id)
- `ix_employee_service_book_event_date`: CREATE INDEX ix_employee_service_book_event_date ON public.employee_service_book USING btree (event_date)
- `uq_service_book_leave_source`: CREATE UNIQUE INDEX uq_service_book_leave_source ON public.employee_service_book USING btree (leave_source_type, leave_source_id, COALESCE(leave_revision_id, (0)::bigint)) WHERE (leave_source_type IS NOT NULL)

## employee_shift_schedule

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_shift_schedule_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| schedule_date | date | NO |  |
| shift_id | bigint | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `employee_shift_schedule_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_shift_schedule_pkey`: PRIMARY KEY (id)
- `employee_shift_schedule_shift_id_fkey`: FOREIGN KEY (shift_id) REFERENCES shift_master(id)

Indexes:

- `employee_shift_schedule_pkey`: CREATE UNIQUE INDEX employee_shift_schedule_pkey ON public.employee_shift_schedule USING btree (id)
- `uq_employee_shift_schedule_employee_date`: CREATE UNIQUE INDEX uq_employee_shift_schedule_employee_date ON public.employee_shift_schedule USING btree (employee_id, schedule_date)

## employee_social_profiles

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_social_profiles_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| social_category | character varying(20) | NO | 'GEN'::character varying |
| sub_caste_community | character varying(100) | YES |  |
| is_pwbd | boolean | NO | false |
| disability_type | character varying(100) | YES |  |
| disability_percentage | numeric(5,2) | YES |  |
| is_ex_serviceman | boolean | NO | false |
| is_ews | boolean | NO | false |
| reservation_cert_no | character varying(100) | YES |  |
| cert_issuing_authority | character varying(150) | YES |  |
| cert_issue_date | date | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| disability_type_id | bigint | YES |  |
| disability_percentage_band | character varying(12) | YES |  |
| udid | character varying(18) | YES |  |

Constraints:

- `ck_esp_band_and_udid_require_pwbd`: CHECK ((is_pwbd OR ((udid IS NULL) AND (disability_percentage_band IS NULL))))
- `ck_esp_disability_percentage_band`: CHECK (((disability_percentage_band IS NULL) OR ((disability_percentage_band)::text = ANY ((ARRAY['BELOW_40'::character varying, 'AT_LEAST_40'::character varying])::text[]))))
- `ck_esp_udid_format`: CHECK (((udid IS NULL) OR ((udid)::text ~ '^[A-Z]{2}[0-9]{16}$'::text)))
- `employee_social_profiles_disability_percentage_check`: CHECK (((disability_percentage IS NULL) OR ((disability_percentage >= (0)::numeric) AND (disability_percentage <= (100)::numeric))))
- `employee_social_profiles_disability_type_id_fkey`: FOREIGN KEY (disability_type_id) REFERENCES disability_type_master(id)
- `employee_social_profiles_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_social_profiles_employee_id_key`: UNIQUE (employee_id)
- `employee_social_profiles_pkey`: PRIMARY KEY (id)
- `employee_social_profiles_social_category_check`: CHECK (((social_category)::text = ANY ((ARRAY['GEN'::character varying, 'SC'::character varying, 'ST'::character varying, 'OBC_NCL'::character varying, 'EWS'::character varying, 'OTHER'::character varying])::text[])))

Indexes:

- `employee_social_profiles_employee_id_key`: CREATE UNIQUE INDEX employee_social_profiles_employee_id_key ON public.employee_social_profiles USING btree (employee_id)
- `employee_social_profiles_pkey`: CREATE UNIQUE INDEX employee_social_profiles_pkey ON public.employee_social_profiles USING btree (id)
- `idx_employee_social_profiles_disability_type_id`: CREATE INDEX idx_employee_social_profiles_disability_type_id ON public.employee_social_profiles USING btree (disability_type_id)
- `uq_esp_udid`: CREATE UNIQUE INDEX uq_esp_udid ON public.employee_social_profiles USING btree (udid) WHERE (udid IS NOT NULL)

## employee_superannuation_details

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_superannuation_details_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| superannuation_date | date | NO |  |
| retirement_type | character varying(50) | NO | 'SUPERANNUATION'::character varying |
| is_board_director | boolean | NO | false |
| director_appointment_date | date | YES |  |
| initial_term_expiry_date | date | YES |  |
| is_ministry_extended | boolean | NO | false |
| ministry_extension_order_no | character varying(100) | YES |  |
| ministry_extension_order_date | date | YES |  |
| ministry_extended_upto | date | YES |  |
| calculation_basis | character varying(100) | YES |  |
| retirement_order_no | character varying(100) | YES |  |
| actual_retirement_date | date | YES |  |
| pension_settlement_status | character varying(50) | NO | 'NOT_DUE'::character varying |
| gratuity_settlement_status | character varying(50) | NO | 'NOT_DUE'::character varying |
| leave_encashment_days | integer | YES | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `employee_superannuation_detail_gratuity_settlement_status_check`: CHECK (((gratuity_settlement_status)::text = ANY ((ARRAY['NOT_DUE'::character varying, 'INITIATED'::character varying, 'SETTLED'::character varying, 'WITHHELD'::character varying])::text[])))
- `employee_superannuation_details_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE CASCADE
- `employee_superannuation_details_employee_id_key`: UNIQUE (employee_id)
- `employee_superannuation_details_pension_settlement_status_check`: CHECK (((pension_settlement_status)::text = ANY ((ARRAY['NOT_DUE'::character varying, 'INITIATED'::character varying, 'IN_PROCESS'::character varying, 'SETTLED'::character varying, 'WITHHELD'::character varying])::text[])))
- `employee_superannuation_details_pkey`: PRIMARY KEY (id)
- `employee_superannuation_details_retirement_type_check`: CHECK (((retirement_type)::text = ANY ((ARRAY['SUPERANNUATION'::character varying, 'VOLUNTARY_VRS'::character varying, 'COMPULSORY'::character varying, 'MEDICAL_INVALIDATION'::character varying, 'RESIGNATION'::character varying, 'TERMINATION'::character varying, 'DEATH'::character varying])::text[])))

Indexes:

- `employee_superannuation_details_employee_id_key`: CREATE UNIQUE INDEX employee_superannuation_details_employee_id_key ON public.employee_superannuation_details USING btree (employee_id)
- `employee_superannuation_details_pkey`: CREATE UNIQUE INDEX employee_superannuation_details_pkey ON public.employee_superannuation_details USING btree (id)

## employee_suspension_nec

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_suspension_nec_id_seq'::regclass) |
| suspension_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| sal_month | integer | NO |  |
| sal_year | integer | NO |  |
| nec_submitted | boolean | NO | false |
| submission_date | date | YES |  |
| doc_reference | character varying(100) | YES |  |
| is_verified | boolean | NO | false |
| verified_by | bigint | YES |  |
| verified_at | timestamp with time zone | YES |  |
| rejection_reason | text | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_suspension_nec_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_suspension_nec_pkey`: PRIMARY KEY (id)
- `employee_suspension_nec_suspension_id_fkey`: FOREIGN KEY (suspension_id) REFERENCES employee_suspension_records(id) ON DELETE CASCADE
- `employee_suspension_nec_verified_by_fkey`: FOREIGN KEY (verified_by) REFERENCES employees(id)
- `uq_suspension_nec_month`: UNIQUE (suspension_id, sal_month, sal_year)

Indexes:

- `employee_suspension_nec_pkey`: CREATE UNIQUE INDEX employee_suspension_nec_pkey ON public.employee_suspension_nec USING btree (id)
- `idx_suspension_nec_gate`: CREATE INDEX idx_suspension_nec_gate ON public.employee_suspension_nec USING btree (employee_id, sal_month, sal_year, is_verified)
- `uq_suspension_nec_month`: CREATE UNIQUE INDEX uq_suspension_nec_month ON public.employee_suspension_nec USING btree (suspension_id, sal_month, sal_year)

## employee_suspension_records

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_suspension_records_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| suspension_order_no | character varying(100) | NO |  |
| suspension_order_date | date | NO |  |
| effective_from | date | NO |  |
| hq_station | character varying(100) | NO |  |
| initial_subsistence_percentage | numeric(5,2) | NO | 50.00 |
| current_subsistence_percentage | numeric(5,2) | NO | 50.00 |
| review_date | date | YES |  |
| review_order_no | character varying(100) | YES |  |
| review_remarks | text | YES |  |
| status | character varying(30) | NO | 'UNDER_SUSPENSION'::character varying |
| revocation_order_no | character varying(100) | YES |  |
| revocation_order_date | date | YES |  |
| revocation_effective_date | date | YES |  |
| regularization_type | character varying(30) | YES |  |
| regularization_remarks | text | YES |  |
| is_arrears_settled | boolean | NO | false |
| arrears_payroll_run_id | bigint | YES |  |
| created_by | bigint | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_suspension_records_arrears_payroll_run_id_fkey`: FOREIGN KEY (arrears_payroll_run_id) REFERENCES payroll_runs(id)
- `employee_suspension_records_created_by_fkey`: FOREIGN KEY (created_by) REFERENCES employees(id)
- `employee_suspension_records_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `employee_suspension_records_pkey`: PRIMARY KEY (id)

Indexes:

- `employee_suspension_records_pkey`: CREATE UNIQUE INDEX employee_suspension_records_pkey ON public.employee_suspension_records USING btree (id)
- `idx_suspension_emp_active`: CREATE INDEX idx_suspension_emp_active ON public.employee_suspension_records USING btree (employee_id, status) WHERE ((status)::text = 'UNDER_SUSPENSION'::text)

## employee_tax_declarations

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_tax_declarations_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| financial_year | character varying(10) | NO |  |
| section_code | character varying(30) | NO |  |
| declared_amount | numeric(12,2) | NO | 0.00 |
| verified_amount | numeric(12,2) | NO | 0.00 |
| verification_status | character varying(20) | NO | 'DRAFT'::character varying |
| document_proof_ref | character varying(255) | YES |  |
| verifier_remarks | character varying(500) | YES |  |
| verified_by | character varying(100) | YES |  |
| verified_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_tax_declarations_declared_amount_check`: CHECK ((declared_amount >= 0.00))
- `employee_tax_declarations_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE RESTRICT
- `employee_tax_declarations_pkey`: PRIMARY KEY (id)
- `employee_tax_declarations_verification_status_check`: CHECK (((verification_status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'VERIFIED'::character varying, 'REJECTED'::character varying])::text[])))
- `employee_tax_declarations_verified_amount_check`: CHECK ((verified_amount >= 0.00))
- `uq_emp_fy_section`: UNIQUE (employee_id, financial_year, section_code)

Indexes:

- `employee_tax_declarations_pkey`: CREATE UNIQUE INDEX employee_tax_declarations_pkey ON public.employee_tax_declarations USING btree (id)
- `idx_tax_declarations_lookup`: CREATE INDEX idx_tax_declarations_lookup ON public.employee_tax_declarations USING btree (employee_id, financial_year, section_code)
- `uq_emp_fy_section`: CREATE UNIQUE INDEX uq_emp_fy_section ON public.employee_tax_declarations USING btree (employee_id, financial_year, section_code)

## employee_tax_opening_balances

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_tax_opening_balances_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| financial_year | character varying(10) | NO |  |
| balance_source | character varying(30) | NO | 'PREVIOUS_EMPLOYER_12B'::character varying |
| prior_gross_salary | numeric(12,2) | NO | 0.00 |
| prior_taxable_salary | numeric(12,2) | NO | 0.00 |
| prior_tds_deducted | numeric(12,2) | NO | 0.00 |
| prior_cpf_ee_amount | numeric(12,2) | NO | 0.00 |
| prior_ptax_amount | numeric(12,2) | NO | 0.00 |
| prior_nps_er_amount | numeric(12,2) | NO | 0.00 |
| previous_employer_tan | character varying(20) | YES |  |
| previous_employer_name | character varying(150) | YES |  |
| is_verified | boolean | NO | false |
| verified_by | character varying(100) | YES |  |
| verified_at | timestamp with time zone | YES |  |
| remarks | character varying(255) | YES |  |
| created_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |

Constraints:

- `employee_tax_opening_balances_balance_source_check`: CHECK (((balance_source)::text = ANY ((ARRAY['PREVIOUS_EMPLOYER_12B'::character varying, 'MANUAL_ADJUSTMENT'::character varying])::text[])))
- `employee_tax_opening_balances_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE RESTRICT
- `employee_tax_opening_balances_pkey`: PRIMARY KEY (id)
- `employee_tax_opening_balances_prior_cpf_ee_amount_check`: CHECK ((prior_cpf_ee_amount >= 0.00))
- `employee_tax_opening_balances_prior_gross_salary_check`: CHECK ((prior_gross_salary >= 0.00))
- `employee_tax_opening_balances_prior_nps_er_amount_check`: CHECK ((prior_nps_er_amount >= 0.00))
- `employee_tax_opening_balances_prior_ptax_amount_check`: CHECK ((prior_ptax_amount >= 0.00))
- `employee_tax_opening_balances_prior_taxable_salary_check`: CHECK ((prior_taxable_salary >= 0.00))
- `employee_tax_opening_balances_prior_tds_deducted_check`: CHECK ((prior_tds_deducted >= 0.00))
- `uq_emp_fy_opening_source`: UNIQUE (employee_id, financial_year, balance_source)

Indexes:

- `employee_tax_opening_balances_pkey`: CREATE UNIQUE INDEX employee_tax_opening_balances_pkey ON public.employee_tax_opening_balances USING btree (id)
- `idx_tax_opening_lookup`: CREATE INDEX idx_tax_opening_lookup ON public.employee_tax_opening_balances USING btree (employee_id, financial_year)
- `uq_emp_fy_opening_source`: CREATE UNIQUE INDEX uq_emp_fy_opening_source ON public.employee_tax_opening_balances USING btree (employee_id, financial_year, balance_source)

## employee_tax_regimes

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_tax_regimes_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| financial_year | character varying(10) | NO |  |
| selected_regime | character varying(10) | NO | 'NEW'::character varying |
| is_locked | boolean | NO | false |
| opted_at | timestamp with time zone | YES | CURRENT_TIMESTAMP |
| opted_by | character varying(100) | YES |  |
| remarks | character varying(255) | YES |  |

Constraints:

- `employee_tax_regimes_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE RESTRICT
- `employee_tax_regimes_pkey`: PRIMARY KEY (id)
- `employee_tax_regimes_selected_regime_check`: CHECK (((selected_regime)::text = ANY ((ARRAY['NEW'::character varying, 'OLD'::character varying])::text[])))
- `uq_emp_fy_regime`: UNIQUE (employee_id, financial_year)

Indexes:

- `employee_tax_regimes_pkey`: CREATE UNIQUE INDEX employee_tax_regimes_pkey ON public.employee_tax_regimes USING btree (id)
- `idx_emp_tax_regime`: CREATE INDEX idx_emp_tax_regime ON public.employee_tax_regimes USING btree (employee_id, financial_year)
- `uq_emp_fy_regime`: CREATE UNIQUE INDEX uq_emp_fy_regime ON public.employee_tax_regimes USING btree (employee_id, financial_year)

## employee_vehicle_allotments

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employee_vehicle_allotments_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| allotment_order_no | character varying(100) | YES |  |
| vehicle_reg_no | character varying(50) | NO |  |
| vehicle_make_model | character varying(100) | YES |  |
| driver_provided | boolean | NO | true |
| personal_use_allowed | boolean | NO | true |
| deduction_applicable | boolean | NO | true |
| monthly_deduction_amount | numeric(10,2) | NO | 2000.00 |
| allotted_from | date | NO |  |
| surrendered_on | date | YES |  |
| status | character varying(20) | NO | 'ACTIVE'::character varying |
| remarks | character varying(255) | YES |  |
| created_at | timestamp with time zone | YES | now() |
| updated_at | timestamp with time zone | YES | now() |

Constraints:

- `chk_vehicle_allotment_dates`: CHECK (((surrendered_on IS NULL) OR (surrendered_on >= allotted_from)))
- `employee_vehicle_allotments_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id) ON DELETE RESTRICT
- `employee_vehicle_allotments_monthly_deduction_amount_check`: CHECK ((monthly_deduction_amount >= 0.00))
- `employee_vehicle_allotments_pkey`: PRIMARY KEY (id)
- `employee_vehicle_allotments_status_check`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SURRENDERED'::character varying, 'TRANSFERRED'::character varying, 'CANCELLED'::character varying])::text[])))

Indexes:

- `employee_vehicle_allotments_pkey`: CREATE UNIQUE INDEX employee_vehicle_allotments_pkey ON public.employee_vehicle_allotments USING btree (id)
- `idx_vehicle_emp_dates`: CREATE INDEX idx_vehicle_emp_dates ON public.employee_vehicle_allotments USING btree (employee_id, allotted_from, surrendered_on)
- `idx_vehicle_status`: CREATE INDEX idx_vehicle_status ON public.employee_vehicle_allotments USING btree (status)

## employees

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('employees_id_seq'::regclass) |
| employee_code | character varying(50) | NO |  |
| first_name | character varying(100) | NO |  |
| last_name | character varying(100) | YES |  |
| personal_email | character varying(255) | NO |  |
| phone | character varying(20) | NO |  |
| date_of_birth | date | NO |  |
| date_of_joining | date | NO |  |
| status | character varying(20) | NO | 'ACTIVE'::character varying |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| ro_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| department_id | bigint | NO |  |
| designation_id | bigint | NO |  |
| is_geofence_exempted | boolean | NO | false |
| cpf_ac_no | character varying(20) | NO |  |
| hrms_user_id | character varying(50) | YES |  |
| salutation | character varying(10) | NO |  |
| middle_name | character varying(100) | YES |  |
| full_name | character varying(255) | YES |  |
| name_in_regional_lang | character varying(255) | YES |  |
| previous_name | character varying(255) | YES |  |
| photo_url | character varying(500) | YES |  |
| gender | character varying(20) | NO |  |
| marital_status | character varying(20) | NO |  |
| blood_group | character varying(10) | YES |  |
| nationality | character varying(50) | NO | 'Indian'::character varying |
| mother_tongue | character varying(50) | YES |  |
| pan_number | character varying(10) | NO |  |
| aadhaar_ref_number | character varying(20) | YES |  |
| official_email | character varying(255) | YES |  |
| official_mobile | character varying(20) | YES |  |
| is_nps_eligible | boolean | NO | true |
| is_eps_eligible | boolean | NO | false |
| is_eps_higher_pension_eligible | boolean | NO | false |
| pran_number | character varying(12) | YES |  |
| has_office_car | boolean | NO | false |
| uan_no | character varying(20) | YES |  |
| prior_qualifying_service_days | integer | NO | 0 |
| data_classification | character varying(20) | NO | 'GENUINE'::character varying |
| religion_id | bigint | YES |  |
| height_feet | integer | YES |  |
| height_inches | integer | YES |  |
| service_book_number | integer | YES |  |
| mother_language_id | bigint | YES |  |
| personal_mark_of_identification | character varying(255) | YES |  |

Constraints:

- `ck_employees_blood_group`: CHECK (((blood_group IS NULL) OR ((blood_group)::text = ANY ((ARRAY['A+'::character varying, 'A-'::character varying, 'B+'::character varying, 'B-'::character varying, 'AB+'::character varying, 'AB-'::character varying, 'O+'::character varying, 'O-'::character varying])::text[]))))
- `ck_employees_data_classification`: CHECK (((data_classification)::text = ANY ((ARRAY['GENUINE'::character varying, 'TEST_FIXTURE'::character varying])::text[])))
- `ck_employees_eps_higher_pension_requires_eps`: CHECK (((is_eps_higher_pension_eligible = false) OR (is_eps_eligible = true)))
- `ck_employees_fixture_not_operational`: CHECK ((((data_classification)::text = 'GENUINE'::text) OR ((status)::text <> ALL ((ARRAY['ACTIVE'::character varying, 'ON_PROBATION'::character varying, 'ON_LEAVE'::character varying])::text[]))))
- `ck_employees_gender`: CHECK (((gender)::text = ANY (ARRAY['MALE'::text, 'FEMALE'::text, 'OTHER'::text, 'PREFER_NOT_TO_SAY'::text, 'TRANSGENDER'::text])))
- `ck_employees_height_feet_inches_together`: CHECK (((height_feet IS NULL) = (height_inches IS NULL)))
- `ck_employees_height_feet_non_negative`: CHECK (((height_feet IS NULL) OR (height_feet >= 0)))
- `ck_employees_height_inches_range`: CHECK (((height_inches IS NULL) OR ((height_inches >= 0) AND (height_inches <= 11))))
- `ck_employees_marital_status`: CHECK (((marital_status)::text = ANY (ARRAY['SINGLE'::text, 'MARRIED'::text, 'WIDOWED'::text, 'DIVORCED'::text, 'LEGALLY_SEPARATED'::text, 'OTHER'::text])))
- `ck_employees_pan_number`: CHECK (((pan_number)::text ~ '^[A-Z]{5}[0-9]{4}[A-Z]$'::text))
- `ck_employees_salutation`: CHECK (((salutation)::text = ANY ((ARRAY['Mr.'::character varying, 'Ms.'::character varying, 'Mrs.'::character varying, 'Dr.'::character varying])::text[])))
- `ck_employees_status`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'ON_PROBATION'::character varying, 'ON_LEAVE'::character varying, 'SUSPENDED'::character varying, 'RETIRED'::character varying, 'RESIGNED'::character varying, 'DECEASED'::character varying, 'INACTIVE'::character varying, 'TERMINATED'::character varying])::text[])))
- `employees_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `employees_designation_id_fkey`: FOREIGN KEY (designation_id) REFERENCES designations(id)
- `employees_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `employees_mother_language_id_fkey`: FOREIGN KEY (mother_language_id) REFERENCES language_master(id)
- `employees_pkey`: PRIMARY KEY (id)
- `employees_religion_id_fkey`: FOREIGN KEY (religion_id) REFERENCES religion_master(id)
- `employees_ro_id_fkey`: FOREIGN KEY (ro_id) REFERENCES ro_master(id)

Indexes:

- `employees_pkey`: CREATE UNIQUE INDEX employees_pkey ON public.employees USING btree (id)
- `idx_employees_dob`: CREATE INDEX idx_employees_dob ON public.employees USING btree (date_of_birth)
- `idx_employees_mother_language_id`: CREATE INDEX idx_employees_mother_language_id ON public.employees USING btree (mother_language_id)
- `idx_employees_religion_id`: CREATE INDEX idx_employees_religion_id ON public.employees USING btree (religion_id)
- `idx_employees_status`: CREATE INDEX idx_employees_status ON public.employees USING btree (status) WHERE (deleted_at IS NULL)
- `ix_employees_department_id`: CREATE INDEX ix_employees_department_id ON public.employees USING btree (department_id)
- `ix_employees_designation_id`: CREATE INDEX ix_employees_designation_id ON public.employees USING btree (designation_id)
- `ix_employees_dpc_id`: CREATE INDEX ix_employees_dpc_id ON public.employees USING btree (dpc_id)
- `ix_employees_fixture`: CREATE INDEX ix_employees_fixture ON public.employees USING btree (id) WHERE ((data_classification)::text <> 'GENUINE'::text)
- `ix_employees_ro_id`: CREATE INDEX ix_employees_ro_id ON public.employees USING btree (ro_id)
- `uq_employees_cpf_ac_no_active`: CREATE UNIQUE INDEX uq_employees_cpf_ac_no_active ON public.employees USING btree (cpf_ac_no) WHERE ((deleted_at IS NULL) AND (cpf_ac_no IS NOT NULL))
- `uq_employees_employee_code_active`: CREATE UNIQUE INDEX uq_employees_employee_code_active ON public.employees USING btree (employee_code) WHERE (deleted_at IS NULL)
- `uq_employees_hrms_user_id_active`: CREATE UNIQUE INDEX uq_employees_hrms_user_id_active ON public.employees USING btree (hrms_user_id) WHERE ((deleted_at IS NULL) AND (hrms_user_id IS NOT NULL))
- `uq_employees_pan_number_active`: CREATE UNIQUE INDEX uq_employees_pan_number_active ON public.employees USING btree (pan_number) WHERE ((deleted_at IS NULL) AND (pan_number IS NOT NULL))
- `uq_employees_personal_email_active`: CREATE UNIQUE INDEX uq_employees_personal_email_active ON public.employees USING btree (personal_email) WHERE (deleted_at IS NULL)
- `uq_employees_service_book_number`: CREATE UNIQUE INDEX uq_employees_service_book_number ON public.employees USING btree (service_book_number) WHERE ((deleted_at IS NULL) AND (service_book_number IS NOT NULL))

## family_nominee_change_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('family_nominee_change_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| employee_id | bigint | NO |  |
| current_snapshot | text | NO |  |
| requested_payload | text | NO |  |
| reason | text | NO |  |
| status | character varying(20) | NO | 'PENDING'::character varying |
| raised_by | bigint | NO |  |
| raised_at | timestamp with time zone | NO | now() |
| reviewed_by | bigint | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_fncr_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `family_nominee_change_requests_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `family_nominee_change_requests_pkey`: PRIMARY KEY (id)
- `family_nominee_change_requests_raised_by_fkey`: FOREIGN KEY (raised_by) REFERENCES employees(id)
- `family_nominee_change_requests_request_number_key`: UNIQUE (request_number)
- `family_nominee_change_requests_reviewed_by_fkey`: FOREIGN KEY (reviewed_by) REFERENCES employees(id)

Indexes:

- `family_nominee_change_requests_pkey`: CREATE UNIQUE INDEX family_nominee_change_requests_pkey ON public.family_nominee_change_requests USING btree (id)
- `family_nominee_change_requests_request_number_key`: CREATE UNIQUE INDEX family_nominee_change_requests_request_number_key ON public.family_nominee_change_requests USING btree (request_number)
- `idx_fncr_employee`: CREATE INDEX idx_fncr_employee ON public.family_nominee_change_requests USING btree (employee_id)
- `idx_fncr_status`: CREATE INDEX idx_fncr_status ON public.family_nominee_change_requests USING btree (status)
- `ux_fncr_pending_per_employee`: CREATE UNIQUE INDEX ux_fncr_pending_per_employee ON public.family_nominee_change_requests USING btree (employee_id) WHERE ((status)::text = 'PENDING'::text)

## permanent_address_change_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('permanent_address_change_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| employee_id | bigint | NO |  |
| current_snapshot | text | NO |  |
| requested_payload | text | NO |  |
| reason | text | NO |  |
| evidence_document_id | bigint | NO |  |
| status | character varying(20) | NO |  |
| raised_by | bigint | NO |  |
| raised_at | timestamp with time zone | NO |  |
| reviewed_by | bigint | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| created_at | timestamp with time zone | NO | CURRENT_TIMESTAMP |
| updated_at | timestamp with time zone | NO | CURRENT_TIMESTAMP |
| version | bigint | NO | 0 |

Constraints:

- `ck_permanent_address_request_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `permanent_address_change_requests_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `permanent_address_change_requests_evidence_document_id_fkey`: FOREIGN KEY (evidence_document_id) REFERENCES employee_documents(id)
- `permanent_address_change_requests_pkey`: PRIMARY KEY (id)
- `permanent_address_change_requests_raised_by_fkey`: FOREIGN KEY (raised_by) REFERENCES employees(id)
- `permanent_address_change_requests_request_number_key`: UNIQUE (request_number)
- `permanent_address_change_requests_reviewed_by_fkey`: FOREIGN KEY (reviewed_by) REFERENCES employees(id)

Indexes:

- `ix_permanent_address_request_queue`: CREATE INDEX ix_permanent_address_request_queue ON public.permanent_address_change_requests USING btree (status, employee_id, raised_at DESC)
- `permanent_address_change_requests_pkey`: CREATE UNIQUE INDEX permanent_address_change_requests_pkey ON public.permanent_address_change_requests USING btree (id)
- `permanent_address_change_requests_request_number_key`: CREATE UNIQUE INDEX permanent_address_change_requests_request_number_key ON public.permanent_address_change_requests USING btree (request_number)
- `uq_permanent_address_request_pending`: CREATE UNIQUE INDEX uq_permanent_address_request_pending ON public.permanent_address_change_requests USING btree (employee_id) WHERE ((status)::text = 'PENDING'::text)

## permissions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| code | character varying(60) | NO |  |
| description | character varying(255) | NO |  |

Constraints:

- `permissions_pkey`: PRIMARY KEY (code)

Indexes:

- `permissions_pkey`: CREATE UNIQUE INDEX permissions_pkey ON public.permissions USING btree (code)

## personal_file_security_intakes

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| correlation_id | uuid | NO |  |
| actor_employee_id | bigint | NO |  |
| subject_employee_id | bigint | NO |  |
| source_document_id | bigint | YES |  |
| document_type_id | bigint | NO |  |
| source | character varying(20) | NO |  |
| state | character varying(32) | NO |  |
| reason_code | character varying(80) | YES |  |
| scan_provider | character varying(80) | YES |  |
| scan_engine_version | character varying(80) | YES |  |
| redaction_policy_version | character varying(40) | YES |  |
| admitted_document_id | bigint | YES |  |
| created_at | timestamp with time zone | NO | now() |
| completed_at | timestamp with time zone | YES |  |

Constraints:

- `ck_pf_security_intake_source`: CHECK (((source)::text = ANY ((ARRAY['INITIAL'::character varying, 'REPLACEMENT'::character varying])::text[])))
- `ck_pf_security_intake_state`: CHECK (((state)::text = ANY ((ARRAY['ADMITTED'::character varying, 'REJECTED_MALWARE'::character varying, 'REJECTED_SECURITY'::character varying, 'REVIEW_REQUIRED'::character varying, 'PROCESSING_FAILED'::character varying])::text[])))
- `personal_file_security_intakes_actor_employee_id_fkey`: FOREIGN KEY (actor_employee_id) REFERENCES employees(id)
- `personal_file_security_intakes_admitted_document_id_fkey`: FOREIGN KEY (admitted_document_id) REFERENCES employee_documents(id)
- `personal_file_security_intakes_document_type_id_fkey`: FOREIGN KEY (document_type_id) REFERENCES document_types(id)
- `personal_file_security_intakes_pkey`: PRIMARY KEY (correlation_id)
- `personal_file_security_intakes_source_document_id_fkey`: FOREIGN KEY (source_document_id) REFERENCES employee_documents(id)
- `personal_file_security_intakes_subject_employee_id_fkey`: FOREIGN KEY (subject_employee_id) REFERENCES employees(id)

Indexes:

- `ix_pf_security_intake_subject`: CREATE INDEX ix_pf_security_intake_subject ON public.personal_file_security_intakes USING btree (subject_employee_id, created_at DESC)
- `personal_file_security_intakes_pkey`: CREATE UNIQUE INDEX personal_file_security_intakes_pkey ON public.personal_file_security_intakes USING btree (correlation_id)

## personal_particulars_change_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('personal_particulars_change_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| employee_id | bigint | NO |  |
| particular_type | character varying(30) | NO |  |
| status | character varying(20) | NO | 'PENDING'::character varying |
| current_snapshot | text | NO |  |
| requested_values | text | NO |  |
| reason | text | NO |  |
| attachment_s3_key | character varying(500) | YES |  |
| attachment_original_filename | character varying(255) | YES |  |
| raised_by | bigint | NO |  |
| raised_at | timestamp with time zone | NO | now() |
| reviewed_by | bigint | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_ppcr_disability_requires_evidence`: CHECK ((((particular_type)::text <> 'DISABILITY_PARTICULARS'::text) OR (attachment_s3_key IS NOT NULL)))
- `ck_ppcr_particular_type`: CHECK (((particular_type)::text = ANY ((ARRAY['EWS'::character varying, 'EX_SERVICEMEN'::character varying, 'DISABILITY_PARTICULARS'::character varying, 'RELIGION'::character varying, 'MOTHER_LANGUAGE'::character varying])::text[])))
- `ck_ppcr_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `personal_particulars_change_requests_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `personal_particulars_change_requests_pkey`: PRIMARY KEY (id)
- `personal_particulars_change_requests_raised_by_fkey`: FOREIGN KEY (raised_by) REFERENCES employees(id)
- `personal_particulars_change_requests_request_number_key`: UNIQUE (request_number)
- `personal_particulars_change_requests_reviewed_by_fkey`: FOREIGN KEY (reviewed_by) REFERENCES employees(id)

Indexes:

- `idx_ppcr_employee`: CREATE INDEX idx_ppcr_employee ON public.personal_particulars_change_requests USING btree (employee_id)
- `idx_ppcr_employee_type_status`: CREATE INDEX idx_ppcr_employee_type_status ON public.personal_particulars_change_requests USING btree (employee_id, particular_type, status)
- `idx_ppcr_particular_type`: CREATE INDEX idx_ppcr_particular_type ON public.personal_particulars_change_requests USING btree (particular_type)
- `idx_ppcr_raised_at`: CREATE INDEX idx_ppcr_raised_at ON public.personal_particulars_change_requests USING btree (raised_at)
- `idx_ppcr_status`: CREATE INDEX idx_ppcr_status ON public.personal_particulars_change_requests USING btree (status)
- `personal_particulars_change_requests_pkey`: CREATE UNIQUE INDEX personal_particulars_change_requests_pkey ON public.personal_particulars_change_requests USING btree (id)
- `personal_particulars_change_requests_request_number_key`: CREATE UNIQUE INDEX personal_particulars_change_requests_request_number_key ON public.personal_particulars_change_requests USING btree (request_number)
- `ux_ppcr_pending_per_employee_type`: CREATE UNIQUE INDEX ux_ppcr_pending_per_employee_type ON public.personal_particulars_change_requests USING btree (employee_id, particular_type) WHERE ((status)::text = 'PENDING'::text)

## pims_domain_verifications

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('pims_domain_verifications_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| domain | character varying(30) | NO |  |
| state | character varying(20) | NO | 'IN_PROGRESS'::character varying |
| nil_declared | boolean | NO | false |
| draft_remarks | text | YES |  |
| started_by | bigint | NO |  |
| started_at | timestamp with time zone | NO | now() |
| last_activity_by | bigint | YES |  |
| last_activity_at | timestamp with time zone | NO | now() |
| verified_by | bigint | YES |  |
| verified_at | timestamp with time zone | YES |  |
| verification_remarks | text | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_pims_dv_domain`: CHECK (((domain)::text = ANY ((ARRAY['PERSONAL_BIODATA'::character varying, 'ADDRESS'::character varying, 'SOCIAL_STATUTORY'::character varying, 'BANK'::character varying, 'QUALIFICATION'::character varying, 'PAST_SERVICE'::character varying, 'FAMILY_NOMINEE'::character varying, 'SERVICE_POSTING'::character varying])::text[])))
- `ck_pims_dv_locked_has_verifier`: CHECK ((((state)::text <> 'VERIFIED_LOCKED'::text) OR ((verified_by IS NOT NULL) AND (verified_at IS NOT NULL))))
- `ck_pims_dv_state`: CHECK (((state)::text = ANY ((ARRAY['IN_PROGRESS'::character varying, 'VERIFIED_LOCKED'::character varying])::text[])))
- `pims_domain_verifications_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `pims_domain_verifications_last_activity_by_fkey`: FOREIGN KEY (last_activity_by) REFERENCES employees(id)
- `pims_domain_verifications_pkey`: PRIMARY KEY (id)
- `pims_domain_verifications_started_by_fkey`: FOREIGN KEY (started_by) REFERENCES employees(id)
- `pims_domain_verifications_verified_by_fkey`: FOREIGN KEY (verified_by) REFERENCES employees(id)
- `uq_pims_domain_verification`: UNIQUE (employee_id, domain)

Indexes:

- `ix_pims_dv_state`: CREATE INDEX ix_pims_dv_state ON public.pims_domain_verifications USING btree (state, domain)
- `ix_pims_dv_verified_at`: CREATE INDEX ix_pims_dv_verified_at ON public.pims_domain_verifications USING btree (verified_at) WHERE ((state)::text = 'VERIFIED_LOCKED'::text)
- `pims_domain_verifications_pkey`: CREATE UNIQUE INDEX pims_domain_verifications_pkey ON public.pims_domain_verifications USING btree (id)
- `uq_pims_domain_verification`: CREATE UNIQUE INDEX uq_pims_domain_verification ON public.pims_domain_verifications USING btree (employee_id, domain)

## pims_verification_domain_config

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| domain | character varying(30) | NO |  |
| active | boolean | NO | true |
| evidence_required | boolean | NO | false |
| distinct_verifier_required | boolean | NO | false |
| updated_by | bigint | YES |  |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_pims_dc_domain`: CHECK (((domain)::text = ANY ((ARRAY['PERSONAL_BIODATA'::character varying, 'ADDRESS'::character varying, 'SOCIAL_STATUTORY'::character varying, 'BANK'::character varying, 'QUALIFICATION'::character varying, 'PAST_SERVICE'::character varying, 'FAMILY_NOMINEE'::character varying, 'SERVICE_POSTING'::character varying])::text[])))
- `pims_verification_domain_config_pkey`: PRIMARY KEY (domain)
- `pims_verification_domain_config_updated_by_fkey`: FOREIGN KEY (updated_by) REFERENCES employees(id)

Indexes:

- `pims_verification_domain_config_pkey`: CREATE UNIQUE INDEX pims_verification_domain_config_pkey ON public.pims_verification_domain_config USING btree (domain)

## pims_verification_evidence_links

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('pims_verification_evidence_links_id_seq'::regclass) |
| verification_id | bigint | NO |  |
| document_id | bigint | NO |  |
| linked_by | bigint | NO |  |
| linked_at | timestamp with time zone | NO | now() |
| unlinked_by | bigint | YES |  |
| unlinked_at | timestamp with time zone | YES |  |

Constraints:

- `ck_pims_evidence_unlink_pair`: CHECK (((unlinked_by IS NULL) = (unlinked_at IS NULL)))
- `pims_verification_evidence_links_document_id_fkey`: FOREIGN KEY (document_id) REFERENCES employee_documents(id)
- `pims_verification_evidence_links_linked_by_fkey`: FOREIGN KEY (linked_by) REFERENCES employees(id)
- `pims_verification_evidence_links_pkey`: PRIMARY KEY (id)
- `pims_verification_evidence_links_unlinked_by_fkey`: FOREIGN KEY (unlinked_by) REFERENCES employees(id)
- `pims_verification_evidence_links_verification_id_fkey`: FOREIGN KEY (verification_id) REFERENCES pims_domain_verifications(id)

Indexes:

- `ix_pims_evidence_document`: CREATE INDEX ix_pims_evidence_document ON public.pims_verification_evidence_links USING btree (document_id)
- `pims_verification_evidence_links_pkey`: CREATE UNIQUE INDEX pims_verification_evidence_links_pkey ON public.pims_verification_evidence_links USING btree (id)
- `uq_pims_evidence_active_link`: CREATE UNIQUE INDEX uq_pims_evidence_active_link ON public.pims_verification_evidence_links USING btree (verification_id, document_id) WHERE (unlinked_at IS NULL)

## pims_verification_issues

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('pims_verification_issues_id_seq'::regclass) |
| employee_id | bigint | NO |  |
| domain | character varying(30) | NO |  |
| source | character varying(24) | NO |  |
| field_code | character varying(60) | YES |  |
| description | character varying(1000) | NO |  |
| status | character varying(12) | NO | 'OPEN'::character varying |
| raised_by | bigint | NO |  |
| raised_at | timestamp with time zone | NO | now() |
| resolved_by | bigint | YES |  |
| resolved_at | timestamp with time zone | YES |  |
| resolution_remarks | character varying(1000) | YES |  |
| version | bigint | NO | 0 |

Constraints:

- `ck_pims_issue_domain`: CHECK (((domain)::text = ANY ((ARRAY['PERSONAL_BIODATA'::character varying, 'ADDRESS'::character varying, 'SOCIAL_STATUTORY'::character varying, 'BANK'::character varying, 'QUALIFICATION'::character varying, 'PAST_SERVICE'::character varying, 'FAMILY_NOMINEE'::character varying, 'SERVICE_POSTING'::character varying])::text[])))
- `ck_pims_issue_resolved`: CHECK ((((status)::text <> 'RESOLVED'::text) OR ((resolved_by IS NOT NULL) AND (resolved_at IS NOT NULL) AND (resolution_remarks IS NOT NULL))))
- `ck_pims_issue_source`: CHECK (((source)::text = ANY ((ARRAY['HR_REVIEW'::character varying, 'EMPLOYEE_DISCREPANCY'::character varying])::text[])))
- `ck_pims_issue_status`: CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'RESOLVED'::character varying])::text[])))
- `pims_verification_issues_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `pims_verification_issues_pkey`: PRIMARY KEY (id)
- `pims_verification_issues_raised_by_fkey`: FOREIGN KEY (raised_by) REFERENCES employees(id)
- `pims_verification_issues_resolved_by_fkey`: FOREIGN KEY (resolved_by) REFERENCES employees(id)

Indexes:

- `ix_pims_issue_employee_domain`: CREATE INDEX ix_pims_issue_employee_domain ON public.pims_verification_issues USING btree (employee_id, domain, status)
- `ix_pims_issue_open`: CREATE INDEX ix_pims_issue_open ON public.pims_verification_issues USING btree (status, raised_at) WHERE ((status)::text = 'OPEN'::text)
- `pims_verification_issues_pkey`: CREATE UNIQUE INDEX pims_verification_issues_pkey ON public.pims_verification_issues USING btree (id)

## post_audit_event

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_audit_event_id_seq'::regclass) |
| event_at | timestamp with time zone | NO | now() |
| event_type | character varying(40) | NO |  |
| post_id | bigint | NO |  |
| post_number | character varying(10) | NO |  |
| request_id | character varying(80) | YES |  |
| actor_user_id | bigint | YES |  |
| actor_db_user | character varying(128) | NO | CURRENT_USER |
| before_data | jsonb | YES |  |
| after_data | jsonb | YES |  |
| source_reference | character varying(150) | YES |  |
| actor | character varying(100) | YES |  |
| request_ref | character varying(50) | YES |  |
| before_state | text | YES |  |
| after_state | text | YES |  |
| remarks | text | YES |  |

Constraints:

- `ck_post_audit_event_type`: CHECK (((event_type)::text = ANY ((ARRAY['CREATE'::character varying, 'UPDATE'::character varying, 'STATUS_CHANGE'::character varying, 'ABOLISH'::character varying, 'RESTORE'::character varying, 'MIGRATION'::character varying, 'CREATE_POST_APPROVED'::character varying, 'IDENTITY_CHANGE_APPROVED'::character varying, 'RECON_HOLD_APPROVED'::character varying, 'RECON_HOLD_REJECTED'::character varying, 'RECON_CLEARANCE_APPROVED'::character varying, 'RECON_CLEARANCE_REJECTED'::character varying, 'RECON_WITHDRAWN'::character varying, 'ROSTER_WITHDRAWN'::character varying, 'ROSTER_MAPPING_APPROVED'::character varying, 'ROSTER_MAPPING_REJECTED'::character varying, 'AUTHORITY_CONFIGURATION_APPROVED'::character varying, 'AUTHORITY_CONFIGURATION_DEASSIGNED'::character varying, 'AUTHORITY_REQUEST_WITHDRAWN'::character varying, 'AUTHORITY_REQUEST_REJECTED'::character varying, 'AUTHORITY_REQUEST_RETURNED'::character varying])::text[])))
- `post_audit_event_actor_user_id_fkey`: FOREIGN KEY (actor_user_id) REFERENCES application_users(id)
- `post_audit_event_pkey`: PRIMARY KEY (id)
- `post_audit_event_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)

Indexes:

- `ix_pae_event_at`: CREATE INDEX ix_pae_event_at ON public.post_audit_event USING btree (event_at DESC)
- `ix_pae_event_type`: CREATE INDEX ix_pae_event_type ON public.post_audit_event USING btree (event_type)
- `ix_pae_post_id`: CREATE INDEX ix_pae_post_id ON public.post_audit_event USING btree (post_id)
- `ix_post_audit_event_post_time`: CREATE INDEX ix_post_audit_event_post_time ON public.post_audit_event USING btree (post_id, event_at DESC)
- `ix_post_audit_event_request`: CREATE INDEX ix_post_audit_event_request ON public.post_audit_event USING btree (request_id) WHERE (request_id IS NOT NULL)
- `post_audit_event_pkey`: CREATE UNIQUE INDEX post_audit_event_pkey ON public.post_audit_event USING btree (id)

## post_authority_configuration

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_authority_configuration_id_seq'::regclass) |
| post_id | bigint | NO |  |
| authority_type | character varying(30) | NO |  |
| department_id | bigint | YES |  |
| regional_office_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| hod_precedence | integer | YES |  |
| effective_from | date | NO |  |
| effective_to | date | YES |  |
| source_reference | character varying(200) | NO |  |
| remarks | text | YES |  |
| request_id | bigint | YES |  |
| deassigned_by_request_id | bigint | YES |  |
| approved_by | character varying(100) | NO |  |
| approved_at | timestamp with time zone | NO |  |
| created_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `ck_authority_config_date_range`: CHECK (((effective_to IS NULL) OR (effective_to > effective_from)))
- `ck_authority_config_scope`: CHECK (((((authority_type)::text <> 'HEAD_OF_ORGANISATION'::text) OR ((department_id IS NULL) AND (regional_office_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NULL))) AND (((authority_type)::text <> 'DIRECTOR'::text) OR ((department_id IS NOT NULL) AND (regional_office_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NULL))) AND (((authority_type)::text <> 'HOD'::text) OR ((department_id IS NOT NULL) AND (regional_office_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NOT NULL))) AND (((authority_type)::text <> 'REGIONAL_MANAGER'::text) OR ((regional_office_id IS NOT NULL) AND (department_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NULL))) AND (((authority_type)::text <> 'DPC_MANAGER'::text) OR ((dpc_id IS NOT NULL) AND (department_id IS NULL) AND (regional_office_id IS NULL) AND (hod_precedence IS NULL)))))
- `ck_authority_config_type`: CHECK (((authority_type)::text = ANY ((ARRAY['HEAD_OF_ORGANISATION'::character varying, 'DIRECTOR'::character varying, 'HOD'::character varying, 'REGIONAL_MANAGER'::character varying, 'DPC_MANAGER'::character varying])::text[])))
- `post_authority_configuration_deassigned_by_request_id_fkey`: FOREIGN KEY (deassigned_by_request_id) REFERENCES post_authority_configuration_requests(id)
- `post_authority_configuration_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `post_authority_configuration_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `post_authority_configuration_pkey`: PRIMARY KEY (id)
- `post_authority_configuration_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `post_authority_configuration_regional_office_id_fkey`: FOREIGN KEY (regional_office_id) REFERENCES ro_master(id)
- `post_authority_configuration_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_authority_configuration_requests(id)

Indexes:

- `ix_authority_config_department_id`: CREATE INDEX ix_authority_config_department_id ON public.post_authority_configuration USING btree (department_id)
- `ix_authority_config_dpc_id`: CREATE INDEX ix_authority_config_dpc_id ON public.post_authority_configuration USING btree (dpc_id)
- `ix_authority_config_post_id`: CREATE INDEX ix_authority_config_post_id ON public.post_authority_configuration USING btree (post_id)
- `ix_authority_config_regional_office_id`: CREATE INDEX ix_authority_config_regional_office_id ON public.post_authority_configuration USING btree (regional_office_id)
- `ix_authority_config_type`: CREATE INDEX ix_authority_config_type ON public.post_authority_configuration USING btree (authority_type)
- `post_authority_configuration_pkey`: CREATE UNIQUE INDEX post_authority_configuration_pkey ON public.post_authority_configuration USING btree (id)
- `uq_authority_config_director_current`: CREATE UNIQUE INDEX uq_authority_config_director_current ON public.post_authority_configuration USING btree (department_id) WHERE (((authority_type)::text = 'DIRECTOR'::text) AND (effective_to IS NULL) AND (deleted_at IS NULL))
- `uq_authority_config_dpcm_current`: CREATE UNIQUE INDEX uq_authority_config_dpcm_current ON public.post_authority_configuration USING btree (dpc_id) WHERE (((authority_type)::text = 'DPC_MANAGER'::text) AND (effective_to IS NULL) AND (deleted_at IS NULL))
- `uq_authority_config_ho_current`: CREATE UNIQUE INDEX uq_authority_config_ho_current ON public.post_authority_configuration USING btree (authority_type) WHERE (((authority_type)::text = 'HEAD_OF_ORGANISATION'::text) AND (effective_to IS NULL) AND (deleted_at IS NULL))
- `uq_authority_config_hod_post_per_dept`: CREATE UNIQUE INDEX uq_authority_config_hod_post_per_dept ON public.post_authority_configuration USING btree (department_id, post_id) WHERE (((authority_type)::text = 'HOD'::text) AND (effective_to IS NULL) AND (deleted_at IS NULL))
- `uq_authority_config_hod_precedence`: CREATE UNIQUE INDEX uq_authority_config_hod_precedence ON public.post_authority_configuration USING btree (department_id, hod_precedence) WHERE (((authority_type)::text = 'HOD'::text) AND (effective_to IS NULL) AND (deleted_at IS NULL))
- `uq_authority_config_rm_current`: CREATE UNIQUE INDEX uq_authority_config_rm_current ON public.post_authority_configuration USING btree (regional_office_id) WHERE (((authority_type)::text = 'REGIONAL_MANAGER'::text) AND (effective_to IS NULL) AND (deleted_at IS NULL))

## post_authority_configuration_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_authority_configuration_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| request_type | character varying(10) | NO | 'CREATE'::character varying |
| authority_type | character varying(30) | NO |  |
| post_id | bigint | NO |  |
| target_configuration_id | bigint | YES |  |
| department_id | bigint | YES |  |
| regional_office_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| hod_precedence | integer | YES |  |
| effective_from | date | YES |  |
| effective_to | date | YES |  |
| source_reference | character varying(200) | YES |  |
| remarks | text | YES |  |
| status | character varying(20) | NO | 'DRAFT'::character varying |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| reviewed_by | character varying(100) | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_authority_req_authority_type`: CHECK (((authority_type)::text = ANY ((ARRAY['HEAD_OF_ORGANISATION'::character varying, 'DIRECTOR'::character varying, 'HOD'::character varying, 'REGIONAL_MANAGER'::character varying, 'DPC_MANAGER'::character varying])::text[])))
- `ck_authority_req_deassign_target`: CHECK ((((request_type)::text <> 'DEASSIGN'::text) OR ((status)::text = 'DRAFT'::text) OR (target_configuration_id IS NOT NULL)))
- `ck_authority_req_no_self_approval`: CHECK (((submitted_by IS NULL) OR (reviewed_by IS NULL) OR ((submitted_by)::text <> (reviewed_by)::text)))
- `ck_authority_req_scope`: CHECK ((((request_type)::text <> 'CREATE'::text) OR ((((authority_type)::text <> 'HEAD_OF_ORGANISATION'::text) OR ((department_id IS NULL) AND (regional_office_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NULL))) AND (((authority_type)::text <> 'DIRECTOR'::text) OR ((regional_office_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NULL))) AND (((authority_type)::text <> 'HOD'::text) OR ((regional_office_id IS NULL) AND (dpc_id IS NULL))) AND (((authority_type)::text <> 'REGIONAL_MANAGER'::text) OR ((department_id IS NULL) AND (dpc_id IS NULL) AND (hod_precedence IS NULL))) AND (((authority_type)::text <> 'DPC_MANAGER'::text) OR ((department_id IS NULL) AND (regional_office_id IS NULL) AND (hod_precedence IS NULL))))))
- `ck_authority_req_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'RETURNED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `ck_authority_req_type`: CHECK (((request_type)::text = ANY ((ARRAY['CREATE'::character varying, 'DEASSIGN'::character varying])::text[])))
- `fk_authority_req_target_configuration`: FOREIGN KEY (target_configuration_id) REFERENCES post_authority_configuration(id)
- `post_authority_configuration_requests_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `post_authority_configuration_requests_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `post_authority_configuration_requests_pkey`: PRIMARY KEY (id)
- `post_authority_configuration_requests_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `post_authority_configuration_requests_regional_office_id_fkey`: FOREIGN KEY (regional_office_id) REFERENCES ro_master(id)
- `uq_authority_req_number`: UNIQUE (request_number)

Indexes:

- `ix_authority_req_post_id`: CREATE INDEX ix_authority_req_post_id ON public.post_authority_configuration_requests USING btree (post_id)
- `ix_authority_req_status`: CREATE INDEX ix_authority_req_status ON public.post_authority_configuration_requests USING btree (status)
- `ix_authority_req_target_configuration_id`: CREATE INDEX ix_authority_req_target_configuration_id ON public.post_authority_configuration_requests USING btree (target_configuration_id)
- `post_authority_configuration_requests_pkey`: CREATE UNIQUE INDEX post_authority_configuration_requests_pkey ON public.post_authority_configuration_requests USING btree (id)
- `uq_authority_req_active_per_post_type`: CREATE UNIQUE INDEX uq_authority_req_active_per_post_type ON public.post_authority_configuration_requests USING btree (post_id, authority_type) WHERE ((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'RETURNED'::character varying])::text[]))
- `uq_authority_req_number`: CREATE UNIQUE INDEX uq_authority_req_number ON public.post_authority_configuration_requests USING btree (request_number)

## post_code_history

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_code_history_id_seq'::regclass) |
| post_id | bigint | NO |  |
| code_type | character varying(20) | NO |  |
| code_value | character varying(100) | NO |  |
| valid_from | date | NO |  |
| valid_to | date | YES |  |
| source_system | character varying(50) | NO | 'HRMS'::character varying |
| source_reference | character varying(150) | YES |  |
| is_current | boolean | NO | false |
| created_at | timestamp with time zone | NO | now() |
| created_by_user_id | bigint | YES |  |
| effective_from | date | NO |  |
| effective_to | date | YES |  |

Constraints:

- `ck_post_code_history_dates`: CHECK (((valid_to IS NULL) OR (valid_to >= valid_from)))
- `ck_post_code_history_type`: CHECK (((code_type)::text = ANY ((ARRAY['BUSINESS'::character varying, 'LEGACY'::character varying])::text[])))
- `post_code_history_created_by_user_id_fkey`: FOREIGN KEY (created_by_user_id) REFERENCES application_users(id)
- `post_code_history_pkey`: PRIMARY KEY (id)
- `post_code_history_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)

Indexes:

- `ix_pch_code_value`: CREATE INDEX ix_pch_code_value ON public.post_code_history USING btree (code_value)
- `ix_pch_post_id`: CREATE INDEX ix_pch_post_id ON public.post_code_history USING btree (post_id)
- `ix_post_code_history_legacy_lookup`: CREATE INDEX ix_post_code_history_legacy_lookup ON public.post_code_history USING btree (code_value) WHERE ((code_type)::text = 'LEGACY'::text)
- `ix_post_code_history_post_current`: CREATE INDEX ix_post_code_history_post_current ON public.post_code_history USING btree (post_id, is_current)
- `post_code_history_pkey`: CREATE UNIQUE INDEX post_code_history_pkey ON public.post_code_history USING btree (id)
- `uq_pch_business_current`: CREATE UNIQUE INDEX uq_pch_business_current ON public.post_code_history USING btree (post_id) WHERE (((code_type)::text = 'BUSINESS'::text) AND (is_current = true))
- `uq_post_code_history_business_never_reuse`: CREATE UNIQUE INDEX uq_post_code_history_business_never_reuse ON public.post_code_history USING btree (code_value) WHERE ((code_type)::text = 'BUSINESS'::text)

## post_code_sequence_counters

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_code_sequence_counters_id_seq'::regclass) |
| prefix_key | character varying(100) | NO |  |
| current_value | integer | NO | 0 |
| version | bigint | NO | 0 |

Constraints:

- `post_code_sequence_counters_pkey`: PRIMARY KEY (id)
- `post_code_sequence_counters_prefix_key_key`: UNIQUE (prefix_key)

Indexes:

- `post_code_sequence_counters_pkey`: CREATE UNIQUE INDEX post_code_sequence_counters_pkey ON public.post_code_sequence_counters USING btree (id)
- `post_code_sequence_counters_prefix_key_key`: CREATE UNIQUE INDEX post_code_sequence_counters_prefix_key_key ON public.post_code_sequence_counters USING btree (prefix_key)

## post_creation_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_creation_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| request_type | character varying(30) | NO |  |
| status | character varying(25) | NO | 'PENDING_APPROVAL'::character varying |
| target_post_id | bigint | YES |  |
| proposed_title | character varying(150) | YES |  |
| proposed_department_id | bigint | YES |  |
| proposed_designation_id | bigint | YES |  |
| proposed_ro_id | bigint | YES |  |
| proposed_dpc_id | bigint | YES |  |
| proposed_unit_segment | character varying(20) | YES |  |
| proposed_grade_segment | character varying(20) | YES |  |
| proposed_is_budgeted | boolean | NO | true |
| effective_from | date | YES |  |
| order_reference | character varying(200) | YES |  |
| reason | text | NO |  |
| submitted_by | character varying(100) | NO |  |
| submitted_at | timestamp with time zone | NO | now() |
| reviewed_by | character varying(100) | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| proposed_operational_reporting_post_id | bigint | YES |  |
| proposed_administrative_reporting_post_id | bigint | YES |  |
| proposed_accepting_authority_post_id | bigint | YES |  |
| proposed_sanctioned_group_id | bigint | YES |  |
| unmapped_reason_code | character varying(40) | YES |  |
| unmapped_justification | text | YES |  |

Constraints:

- `ck_pcr_request_type`: CHECK (((request_type)::text = ANY ((ARRAY['CREATE_POST'::character varying, 'IDENTITY_CHANGE'::character varying])::text[])))
- `ck_pcr_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING_APPROVAL'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `post_creation_requests_pkey`: PRIMARY KEY (id)
- `post_creation_requests_proposed_accepting_authority_post_i_fkey`: FOREIGN KEY (proposed_accepting_authority_post_id) REFERENCES post_master(id)
- `post_creation_requests_proposed_administrative_reporting_p_fkey`: FOREIGN KEY (proposed_administrative_reporting_post_id) REFERENCES post_master(id)
- `post_creation_requests_proposed_department_id_fkey`: FOREIGN KEY (proposed_department_id) REFERENCES departments(id)
- `post_creation_requests_proposed_designation_id_fkey`: FOREIGN KEY (proposed_designation_id) REFERENCES designations(id)
- `post_creation_requests_proposed_dpc_id_fkey`: FOREIGN KEY (proposed_dpc_id) REFERENCES dpc_master(id)
- `post_creation_requests_proposed_operational_reporting_post_fkey`: FOREIGN KEY (proposed_operational_reporting_post_id) REFERENCES post_master(id)
- `post_creation_requests_proposed_ro_id_fkey`: FOREIGN KEY (proposed_ro_id) REFERENCES ro_master(id)
- `post_creation_requests_proposed_sanctioned_group_id_fkey`: FOREIGN KEY (proposed_sanctioned_group_id) REFERENCES sanctioned_scale_groups(id)
- `post_creation_requests_request_number_key`: UNIQUE (request_number)
- `post_creation_requests_target_post_id_fkey`: FOREIGN KEY (target_post_id) REFERENCES post_master(id)

Indexes:

- `ix_pcr_op_reporting_post`: CREATE INDEX ix_pcr_op_reporting_post ON public.post_creation_requests USING btree (proposed_operational_reporting_post_id) WHERE (proposed_operational_reporting_post_id IS NOT NULL)
- `ix_pcr_proposed_group`: CREATE INDEX ix_pcr_proposed_group ON public.post_creation_requests USING btree (proposed_sanctioned_group_id) WHERE (proposed_sanctioned_group_id IS NOT NULL)
- `ix_pcr_status`: CREATE INDEX ix_pcr_status ON public.post_creation_requests USING btree (status)
- `ix_pcr_submitted_by`: CREATE INDEX ix_pcr_submitted_by ON public.post_creation_requests USING btree (submitted_by)
- `ix_pcr_target_post_id`: CREATE INDEX ix_pcr_target_post_id ON public.post_creation_requests USING btree (target_post_id) WHERE (target_post_id IS NOT NULL)
- `post_creation_requests_pkey`: CREATE UNIQUE INDEX post_creation_requests_pkey ON public.post_creation_requests USING btree (id)
- `post_creation_requests_request_number_key`: CREATE UNIQUE INDEX post_creation_requests_request_number_key ON public.post_creation_requests USING btree (request_number)

## post_incumbency

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_incumbency_id_seq'::regclass) |
| post_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| assignment_type | character varying(20) | NO |  |
| start_date | date | NO |  |
| end_date | date | YES |  |
| order_reference | character varying(100) | YES |  |
| is_active | boolean | NO | true |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| movement_request_id | bigint | YES |  |

Constraints:

- `ck_post_incumbency_assignment_type`: CHECK (((assignment_type)::text = ANY ((ARRAY['SUBSTANTIVE'::character varying, 'ADDITIONAL_CHARGE'::character varying, 'ACTING'::character varying, 'LOOK_AFTER'::character varying])::text[])))
- `ck_post_incumbency_dates`: CHECK (((end_date IS NULL) OR (end_date >= start_date)))
- `post_incumbency_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `post_incumbency_movement_request_id_fkey`: FOREIGN KEY (movement_request_id) REFERENCES post_movement_requests(id)
- `post_incumbency_pkey`: PRIMARY KEY (id)
- `post_incumbency_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)

Indexes:

- `idx_incumbency_emp`: CREATE INDEX idx_incumbency_emp ON public.post_incumbency USING btree (employee_id, is_active)
- `idx_incumbency_post`: CREATE INDEX idx_incumbency_post ON public.post_incumbency USING btree (post_id, is_active)
- `ix_post_incumbency_employee_id`: CREATE INDEX ix_post_incumbency_employee_id ON public.post_incumbency USING btree (employee_id)
- `ix_post_incumbency_post_id`: CREATE INDEX ix_post_incumbency_post_id ON public.post_incumbency USING btree (post_id)
- `post_incumbency_pkey`: CREATE UNIQUE INDEX post_incumbency_pkey ON public.post_incumbency USING btree (id)
- `uq_post_incumbency_emp_substantive_active`: CREATE UNIQUE INDEX uq_post_incumbency_emp_substantive_active ON public.post_incumbency USING btree (employee_id) WHERE (((assignment_type)::text = 'SUBSTANTIVE'::text) AND (is_active = true))
- `uq_post_incumbency_post_substantive_active`: CREATE UNIQUE INDEX uq_post_incumbency_post_substantive_active ON public.post_incumbency USING btree (post_id) WHERE (((assignment_type)::text = 'SUBSTANTIVE'::text) AND (is_active = true))

## post_master

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_master_id_seq'::regclass) |
| post_code | character varying(30) | NO |  |
| title | character varying(150) | NO |  |
| department_id | bigint | NO |  |
| designation_id | bigint | NO |  |
| ro_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| operational_reporting_post_id | bigint | YES |  |
| administrative_reporting_post_id | bigint | YES |  |
| is_active | boolean | NO | true |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| accepting_authority_post_id | bigint | YES |  |
| vacancy_status | character varying(30) | NO | 'VACANT'::character varying |
| is_budgeted | boolean | NO | true |
| post_number | character varying(10) | NO | lpad((nextval('post_number_sequence'::regclass))::text, 10, '0'::text) |
| business_post_code | character varying(50) | NO |  |
| legacy_post_code | character varying(100) | YES |  |
| post_status | character varying(30) | NO |  |
| effective_start_date | date | NO |  |
| effective_end_date | date | YES |  |
| sanction_order_reference | character varying(100) | YES |  |
| sanction_order_date | date | YES |  |
| created_by_user_id | bigint | YES |  |
| approved_by_user_id | bigint | YES |  |
| approved_at | timestamp with time zone | YES |  |
| unit_segment | character varying(20) | YES |  |
| grade_segment | character varying(20) | YES |  |
| active_reconciliation_request_id | bigint | YES |  |

Constraints:

- `chk_post_master_vacancy_status`: CHECK (((vacancy_status)::text = ANY ((ARRAY['VACANT'::character varying, 'OCCUPIED'::character varying, 'FROZEN'::character varying, 'ABOLISHED'::character varying, 'APPROVED_PENDING'::character varying, 'RESERVED_FOR_PROMOTION'::character varying])::text[])))
- `ck_post_master_effective_dates`: CHECK (((effective_end_date IS NULL) OR (effective_end_date >= effective_start_date)))
- `ck_post_master_post_number`: CHECK (((post_number)::text ~ '^[0-9]{10}$'::text))
- `ck_post_master_status`: CHECK (((post_status)::text = ANY ((ARRAY['APPROVED_PENDING'::character varying, 'VACANT'::character varying, 'OCCUPIED'::character varying, 'FROZEN'::character varying, 'ABOLISHED'::character varying])::text[])))
- `fk_pm_active_recon_request`: FOREIGN KEY (active_reconciliation_request_id) REFERENCES post_reconciliation_requests(id) DEFERRABLE INITIALLY DEFERRED
- `post_master_accepting_authority_post_id_fkey`: FOREIGN KEY (accepting_authority_post_id) REFERENCES post_master(id) ON DELETE SET NULL
- `post_master_administrative_reporting_post_id_fkey`: FOREIGN KEY (administrative_reporting_post_id) REFERENCES post_master(id) ON DELETE SET NULL
- `post_master_approved_by_user_id_fkey`: FOREIGN KEY (approved_by_user_id) REFERENCES application_users(id)
- `post_master_created_by_user_id_fkey`: FOREIGN KEY (created_by_user_id) REFERENCES application_users(id)
- `post_master_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id) ON UPDATE CASCADE ON DELETE RESTRICT
- `post_master_designation_id_fkey`: FOREIGN KEY (designation_id) REFERENCES designations(id) ON UPDATE CASCADE ON DELETE RESTRICT
- `post_master_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id) ON UPDATE CASCADE ON DELETE SET NULL
- `post_master_operational_reporting_post_id_fkey`: FOREIGN KEY (operational_reporting_post_id) REFERENCES post_master(id) ON DELETE SET NULL
- `post_master_pkey`: PRIMARY KEY (id)
- `post_master_ro_id_fkey`: FOREIGN KEY (ro_id) REFERENCES ro_master(id) ON UPDATE CASCADE ON DELETE SET NULL

Indexes:

- `idx_post_master_vacancy`: CREATE INDEX idx_post_master_vacancy ON public.post_master USING btree (vacancy_status) WHERE (deleted_at IS NULL)
- `ix_pm_active_recon_request`: CREATE INDEX ix_pm_active_recon_request ON public.post_master USING btree (active_reconciliation_request_id) WHERE (active_reconciliation_request_id IS NOT NULL)
- `ix_post_master_accepting_authority_post_id`: CREATE INDEX ix_post_master_accepting_authority_post_id ON public.post_master USING btree (accepting_authority_post_id)
- `ix_post_master_administrative_reporting_post_id`: CREATE INDEX ix_post_master_administrative_reporting_post_id ON public.post_master USING btree (administrative_reporting_post_id)
- `ix_post_master_business_post_code`: CREATE INDEX ix_post_master_business_post_code ON public.post_master USING btree (business_post_code) WHERE ((business_post_code IS NOT NULL) AND (deleted_at IS NULL))
- `ix_post_master_department_id`: CREATE INDEX ix_post_master_department_id ON public.post_master USING btree (department_id)
- `ix_post_master_designation_id`: CREATE INDEX ix_post_master_designation_id ON public.post_master USING btree (designation_id)
- `ix_post_master_dpc_id`: CREATE INDEX ix_post_master_dpc_id ON public.post_master USING btree (dpc_id)
- `ix_post_master_legacy_post_code`: CREATE INDEX ix_post_master_legacy_post_code ON public.post_master USING btree (legacy_post_code)
- `ix_post_master_operational_reporting_post_id`: CREATE INDEX ix_post_master_operational_reporting_post_id ON public.post_master USING btree (operational_reporting_post_id)
- `ix_post_master_ro_id`: CREATE INDEX ix_post_master_ro_id ON public.post_master USING btree (ro_id)
- `ix_post_master_status_effective`: CREATE INDEX ix_post_master_status_effective ON public.post_master USING btree (post_status, effective_start_date, effective_end_date) WHERE (deleted_at IS NULL)
- `post_master_pkey`: CREATE UNIQUE INDEX post_master_pkey ON public.post_master USING btree (id)
- `uq_post_master_business_post_code`: CREATE UNIQUE INDEX uq_post_master_business_post_code ON public.post_master USING btree (business_post_code)
- `uq_post_master_post_code_active`: CREATE UNIQUE INDEX uq_post_master_post_code_active ON public.post_master USING btree (post_code) WHERE (deleted_at IS NULL)
- `uq_post_master_post_number`: CREATE UNIQUE INDEX uq_post_master_post_number ON public.post_master USING btree (post_number)

## post_master_version

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_master_version_id_seq'::regclass) |
| post_id | bigint | NO |  |
| version_no | integer | NO |  |
| effective_from | date | NO |  |
| effective_to | date | YES |  |
| business_post_code | character varying(50) | NO |  |
| title | character varying(150) | NO |  |
| department_id | bigint | NO |  |
| designation_id | bigint | NO |  |
| ro_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| operational_reporting_post_id | bigint | YES |  |
| administrative_reporting_post_id | bigint | YES |  |
| accepting_authority_post_id | bigint | YES |  |
| post_status | character varying(30) | NO |  |
| is_budgeted | boolean | NO | true |
| sanction_order_reference | character varying(100) | YES |  |
| sanction_order_date | date | YES |  |
| change_reason | character varying(500) | NO |  |
| source_reference | character varying(100) | YES |  |
| approved_by_user_id | bigint | YES |  |
| approved_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| version_number | integer | NO |  |
| snapshot_json | text | NO |  |
| changed_by | character varying(100) | YES |  |
| changed_at | timestamp with time zone | NO |  |
| request_ref | character varying(50) | YES |  |

Constraints:

- `ck_post_master_version_dates`: CHECK (((effective_to IS NULL) OR (effective_to >= effective_from)))
- `ck_post_master_version_status`: CHECK (((post_status)::text = ANY ((ARRAY['APPROVED_PENDING'::character varying, 'VACANT'::character varying, 'OCCUPIED'::character varying, 'FROZEN'::character varying, 'ABOLISHED'::character varying])::text[])))
- `post_master_version_accepting_authority_post_id_fkey`: FOREIGN KEY (accepting_authority_post_id) REFERENCES post_master(id)
- `post_master_version_administrative_reporting_post_id_fkey`: FOREIGN KEY (administrative_reporting_post_id) REFERENCES post_master(id)
- `post_master_version_approved_by_user_id_fkey`: FOREIGN KEY (approved_by_user_id) REFERENCES application_users(id)
- `post_master_version_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `post_master_version_designation_id_fkey`: FOREIGN KEY (designation_id) REFERENCES designations(id)
- `post_master_version_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `post_master_version_operational_reporting_post_id_fkey`: FOREIGN KEY (operational_reporting_post_id) REFERENCES post_master(id)
- `post_master_version_pkey`: PRIMARY KEY (id)
- `post_master_version_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `post_master_version_ro_id_fkey`: FOREIGN KEY (ro_id) REFERENCES ro_master(id)
- `uq_post_master_version_no`: UNIQUE (post_id, version_no)

Indexes:

- `ix_pmv_post_id`: CREATE INDEX ix_pmv_post_id ON public.post_master_version USING btree (post_id)
- `ix_post_master_version_as_of`: CREATE INDEX ix_post_master_version_as_of ON public.post_master_version USING btree (post_id, effective_from DESC)
- `post_master_version_pkey`: CREATE UNIQUE INDEX post_master_version_pkey ON public.post_master_version USING btree (id)
- `uq_post_master_version_no`: CREATE UNIQUE INDEX uq_post_master_version_no ON public.post_master_version USING btree (post_id, version_no)

## post_movement_event_consumptions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_movement_event_consumptions_id_seq'::regclass) |
| movement_event_id | bigint | NO |  |
| consumer_code | character varying(50) | NO |  |
| idempotency_key | character varying(160) | NO |  |
| status | character varying(20) | NO | 'PENDING'::character varying |
| attempt_count | integer | NO | 0 |
| last_error | text | YES |  |
| processed_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_pme_consumption_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PROCESSED'::character varying, 'FAILED'::character varying])::text[])))
- `post_movement_event_consumptions_movement_event_id_fkey`: FOREIGN KEY (movement_event_id) REFERENCES post_movement_events(id)
- `post_movement_event_consumptions_pkey`: PRIMARY KEY (id)
- `uq_pme_consumer`: UNIQUE (movement_event_id, consumer_code)
- `uq_pme_consumption_key`: UNIQUE (idempotency_key)

Indexes:

- `ix_pme_consumption_pending`: CREATE INDEX ix_pme_consumption_pending ON public.post_movement_event_consumptions USING btree (consumer_code, created_at) WHERE ((status)::text = ANY ((ARRAY['PENDING'::character varying, 'FAILED'::character varying])::text[]))
- `post_movement_event_consumptions_pkey`: CREATE UNIQUE INDEX post_movement_event_consumptions_pkey ON public.post_movement_event_consumptions USING btree (id)
- `uq_pme_consumer`: CREATE UNIQUE INDEX uq_pme_consumer ON public.post_movement_event_consumptions USING btree (movement_event_id, consumer_code)
- `uq_pme_consumption_key`: CREATE UNIQUE INDEX uq_pme_consumption_key ON public.post_movement_event_consumptions USING btree (idempotency_key)

## post_movement_events

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_movement_events_id_seq'::regclass) |
| request_id | bigint | NO |  |
| event_type | character varying(20) | NO |  |
| employee_id | bigint | NO |  |
| source_post_id | bigint | YES |  |
| dest_post_id | bigint | YES |  |
| effective_date | date | YES |  |
| actor | character varying(100) | NO |  |
| payload_json | text | YES |  |
| created_at | timestamp with time zone | NO | now() |
| processed_at | timestamp with time zone | YES |  |
| retry_count | integer | NO | 0 |
| last_error | text | YES |  |

Constraints:

- `ck_mvt_event_type`: CHECK (((event_type)::text = ANY ((ARRAY['DRAFTED'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying, 'EFFECTIVE'::character varying, 'CANCELLED'::character varying, 'BLOCKED'::character varying])::text[])))
- `post_movement_events_dest_post_id_fkey`: FOREIGN KEY (dest_post_id) REFERENCES post_master(id)
- `post_movement_events_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `post_movement_events_pkey`: PRIMARY KEY (id)
- `post_movement_events_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_movement_requests(id)
- `post_movement_events_source_post_id_fkey`: FOREIGN KEY (source_post_id) REFERENCES post_master(id)

Indexes:

- `ix_mvt_event_employee`: CREATE INDEX ix_mvt_event_employee ON public.post_movement_events USING btree (employee_id)
- `ix_mvt_event_request`: CREATE INDEX ix_mvt_event_request ON public.post_movement_events USING btree (request_id)
- `ix_mvt_event_unprocessed`: CREATE INDEX ix_mvt_event_unprocessed ON public.post_movement_events USING btree (created_at) WHERE (processed_at IS NULL)
- `post_movement_events_pkey`: CREATE UNIQUE INDEX post_movement_events_pkey ON public.post_movement_events USING btree (id)

## post_movement_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_movement_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| movement_type | character varying(20) | NO |  |
| status | character varying(20) | NO | 'DRAFT'::character varying |
| employee_id | bigint | NO |  |
| source_post_id | bigint | YES |  |
| destination_post_id | bigint | YES |  |
| effective_date | date | YES |  |
| order_reference | character varying(200) | YES |  |
| order_date | date | YES |  |
| reason | text | YES |  |
| remarks | text | YES |  |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| reviewed_by | character varying(100) | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_mvt_req_no_self_approval`: CHECK (((submitted_by IS NULL) OR (reviewed_by IS NULL) OR ((submitted_by)::text <> (reviewed_by)::text)))
- `ck_mvt_req_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying, 'EFFECTIVE'::character varying, 'CANCELLED'::character varying])::text[])))
- `ck_mvt_req_type`: CHECK (((movement_type)::text = ANY ((ARRAY['JOINING_POSTING'::character varying, 'TRANSFER'::character varying, 'PROMOTION'::character varying, 'RELEASE'::character varying, 'ADDITIONAL_CHARGE'::character varying, 'ACTING'::character varying, 'LOOK_AFTER'::character varying])::text[])))
- `post_movement_requests_destination_post_id_fkey`: FOREIGN KEY (destination_post_id) REFERENCES post_master(id)
- `post_movement_requests_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `post_movement_requests_pkey`: PRIMARY KEY (id)
- `post_movement_requests_source_post_id_fkey`: FOREIGN KEY (source_post_id) REFERENCES post_master(id)
- `uq_mvt_req_number`: UNIQUE (request_number)

Indexes:

- `ix_mvt_req_dest_post`: CREATE INDEX ix_mvt_req_dest_post ON public.post_movement_requests USING btree (destination_post_id) WHERE (destination_post_id IS NOT NULL)
- `ix_mvt_req_employee`: CREATE INDEX ix_mvt_req_employee ON public.post_movement_requests USING btree (employee_id)
- `ix_mvt_req_src_post`: CREATE INDEX ix_mvt_req_src_post ON public.post_movement_requests USING btree (source_post_id) WHERE (source_post_id IS NOT NULL)
- `ix_mvt_req_status`: CREATE INDEX ix_mvt_req_status ON public.post_movement_requests USING btree (status)
- `post_movement_requests_pkey`: CREATE UNIQUE INDEX post_movement_requests_pkey ON public.post_movement_requests USING btree (id)
- `uq_mvt_req_active_substantive_per_employee`: CREATE UNIQUE INDEX uq_mvt_req_active_substantive_per_employee ON public.post_movement_requests USING btree (employee_id) WHERE (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying])::text[])) AND ((movement_type)::text = ANY ((ARRAY['JOINING_POSTING'::character varying, 'TRANSFER'::character varying, 'PROMOTION'::character varying, 'RELEASE'::character varying])::text[])))
- `uq_mvt_req_number`: CREATE UNIQUE INDEX uq_mvt_req_number ON public.post_movement_requests USING btree (request_number)

## post_reconciliation_evidences

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_reconciliation_evidences_id_seq'::regclass) |
| request_id | bigint | NO |  |
| ref_type | character varying(30) | NO |  |
| ref_text | text | NO |  |
| ref_date | date | YES |  |
| notes | text | YES |  |
| uploaded_by | character varying(100) | YES |  |
| uploaded_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_pre_ref_type`: CHECK (((ref_type)::text = ANY ((ARRAY['SOURCE_DOC'::character varying, 'CLEARANCE_ORDER'::character varying, 'EVIDENCE'::character varying])::text[])))
- `post_reconciliation_evidences_pkey`: PRIMARY KEY (id)
- `post_reconciliation_evidences_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_reconciliation_requests(id)

Indexes:

- `ix_pre_request_id`: CREATE INDEX ix_pre_request_id ON public.post_reconciliation_evidences USING btree (request_id)
- `post_reconciliation_evidences_pkey`: CREATE UNIQUE INDEX post_reconciliation_evidences_pkey ON public.post_reconciliation_evidences USING btree (id)

## post_reconciliation_outbox

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_reconciliation_outbox_id_seq'::regclass) |
| request_id | bigint | NO |  |
| event_type | character varying(50) | NO |  |
| recipient_code | character varying(100) | YES |  |
| payload_json | text | NO |  |
| created_at | timestamp with time zone | NO | now() |
| processed_at | timestamp with time zone | YES |  |
| retry_count | integer | NO | 0 |
| last_error | text | YES |  |

Constraints:

- `post_reconciliation_outbox_pkey`: PRIMARY KEY (id)
- `post_reconciliation_outbox_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_reconciliation_requests(id)

Indexes:

- `ix_prout_pending`: CREATE INDEX ix_prout_pending ON public.post_reconciliation_outbox USING btree (created_at) WHERE (processed_at IS NULL)
- `ix_prout_request_id`: CREATE INDEX ix_prout_request_id ON public.post_reconciliation_outbox USING btree (request_id)
- `post_reconciliation_outbox_pkey`: CREATE UNIQUE INDEX post_reconciliation_outbox_pkey ON public.post_reconciliation_outbox USING btree (id)

## post_reconciliation_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_reconciliation_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| target_post_id | bigint | NO |  |
| status | character varying(30) | NO | 'DRAFT'::character varying |
| discrepancy_summary | text | YES |  |
| source_doc_refs | text | YES |  |
| requested_effective_date | date | YES |  |
| freeze_reason | character varying(50) | NO | 'UNDER_AUDIT_REVIEW'::character varying |
| clearance_reference | character varying(200) | YES |  |
| clearance_order_date | date | YES |  |
| approved_correction_details | text | YES |  |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| hold_reviewed_by | character varying(100) | YES |  |
| hold_reviewed_at | timestamp with time zone | YES |  |
| hold_review_remarks | text | YES |  |
| clearance_submitted_by | character varying(100) | YES |  |
| clearance_submitted_at | timestamp with time zone | YES |  |
| clearance_reviewed_by | character varying(100) | YES |  |
| clearance_reviewed_at | timestamp with time zone | YES |  |
| clearance_review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_prr_freeze_reason`: CHECK (((freeze_reason)::text = 'UNDER_AUDIT_REVIEW'::text))
- `ck_prr_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'HOLD_APPROVED'::character varying, 'HOLD_REJECTED'::character varying, 'CLEARANCE_SUBMITTED'::character varying, 'CLEARED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `post_reconciliation_requests_pkey`: PRIMARY KEY (id)
- `post_reconciliation_requests_request_number_key`: UNIQUE (request_number)
- `post_reconciliation_requests_target_post_id_fkey`: FOREIGN KEY (target_post_id) REFERENCES post_master(id)

Indexes:

- `ix_prr_request_number`: CREATE INDEX ix_prr_request_number ON public.post_reconciliation_requests USING btree (request_number)
- `ix_prr_status`: CREATE INDEX ix_prr_status ON public.post_reconciliation_requests USING btree (status)
- `ix_prr_submitted_by`: CREATE INDEX ix_prr_submitted_by ON public.post_reconciliation_requests USING btree (submitted_by)
- `ix_prr_target_post_id`: CREATE INDEX ix_prr_target_post_id ON public.post_reconciliation_requests USING btree (target_post_id)
- `post_reconciliation_requests_pkey`: CREATE UNIQUE INDEX post_reconciliation_requests_pkey ON public.post_reconciliation_requests USING btree (id)
- `post_reconciliation_requests_request_number_key`: CREATE UNIQUE INDEX post_reconciliation_requests_request_number_key ON public.post_reconciliation_requests USING btree (request_number)
- `uq_prr_one_active_hold_per_post`: CREATE UNIQUE INDEX uq_prr_one_active_hold_per_post ON public.post_reconciliation_requests USING btree (target_post_id) WHERE ((status)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'HOLD_APPROVED'::character varying, 'CLEARANCE_SUBMITTED'::character varying])::text[]))

## post_roster_mapping_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_roster_mapping_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| post_id | bigint | NO |  |
| roster_category | character varying(10) | YES |  |
| roster_point_reference | character varying(20) | YES |  |
| liaison_officer_reference | character varying(200) | YES |  |
| liaison_officer_employee_id | bigint | YES |  |
| verified_on | date | YES |  |
| effective_from | date | YES |  |
| source_order_reference | character varying(200) | YES |  |
| source_order_date | date | YES |  |
| remarks | text | YES |  |
| status | character varying(20) | NO | 'DRAFT'::character varying |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| reviewed_by | character varying(100) | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_roster_req_category`: CHECK (((roster_category IS NULL) OR ((roster_category)::text = ANY ((ARRAY['SC'::character varying, 'ST'::character varying, 'OBC'::character varying, 'EWS'::character varying, 'UR'::character varying])::text[]))))
- `ck_roster_req_no_self_approval`: CHECK (((submitted_by IS NULL) OR (reviewed_by IS NULL) OR ((submitted_by)::text <> (reviewed_by)::text)))
- `ck_roster_req_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `post_roster_mapping_requests_liaison_officer_employee_id_fkey`: FOREIGN KEY (liaison_officer_employee_id) REFERENCES employees(id)
- `post_roster_mapping_requests_pkey`: PRIMARY KEY (id)
- `post_roster_mapping_requests_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `uq_roster_req_number`: UNIQUE (request_number)

Indexes:

- `ix_roster_req_post_id`: CREATE INDEX ix_roster_req_post_id ON public.post_roster_mapping_requests USING btree (post_id)
- `ix_roster_req_status`: CREATE INDEX ix_roster_req_status ON public.post_roster_mapping_requests USING btree (status)
- `post_roster_mapping_requests_pkey`: CREATE UNIQUE INDEX post_roster_mapping_requests_pkey ON public.post_roster_mapping_requests USING btree (id)
- `uq_roster_req_active_per_post`: CREATE UNIQUE INDEX uq_roster_req_active_per_post ON public.post_roster_mapping_requests USING btree (post_id) WHERE ((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying])::text[]))
- `uq_roster_req_number`: CREATE UNIQUE INDEX uq_roster_req_number ON public.post_roster_mapping_requests USING btree (request_number)

## post_roster_mappings

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_roster_mappings_id_seq'::regclass) |
| post_id | bigint | NO |  |
| request_id | bigint | YES |  |
| roster_category | character varying(10) | NO |  |
| roster_point_reference | character varying(20) | NO |  |
| liaison_officer_reference | character varying(200) | NO |  |
| liaison_officer_employee_id | bigint | YES |  |
| verified_on | date | NO |  |
| effective_from | date | NO |  |
| effective_to | date | YES |  |
| source_order_reference | character varying(200) | NO |  |
| source_order_date | date | NO |  |
| approved_by | character varying(100) | NO |  |
| approved_at | timestamp with time zone | NO |  |
| created_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `ck_roster_map_category`: CHECK (((roster_category)::text = ANY ((ARRAY['SC'::character varying, 'ST'::character varying, 'OBC'::character varying, 'EWS'::character varying, 'UR'::character varying])::text[])))
- `ck_roster_map_date_range`: CHECK (((effective_to IS NULL) OR (effective_to > effective_from)))
- `post_roster_mappings_liaison_officer_employee_id_fkey`: FOREIGN KEY (liaison_officer_employee_id) REFERENCES employees(id)
- `post_roster_mappings_pkey`: PRIMARY KEY (id)
- `post_roster_mappings_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `post_roster_mappings_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_roster_mapping_requests(id)

Indexes:

- `ix_roster_map_post_id`: CREATE INDEX ix_roster_map_post_id ON public.post_roster_mappings USING btree (post_id)
- `post_roster_mappings_pkey`: CREATE UNIQUE INDEX post_roster_mappings_pkey ON public.post_roster_mappings USING btree (id)
- `uq_post_roster_mapping_current`: CREATE UNIQUE INDEX uq_post_roster_mapping_current ON public.post_roster_mappings USING btree (post_id) WHERE ((effective_to IS NULL) AND (deleted_at IS NULL))

## post_rp_audit_event

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_rp_audit_event_id_seq'::regclass) |
| event_type | character varying(50) | NO |  |
| rule_set_id | bigint | YES |  |
| rule_set_code | character varying(30) | YES |  |
| event_at | timestamp with time zone | NO | now() |
| actor | character varying(100) | YES |  |
| request_ref | character varying(50) | YES |  |
| before_state | text | YES |  |
| after_state | text | YES |  |
| remarks | text | YES |  |

Constraints:

- `ck_rp_audit_event_type`: CHECK (((event_type)::text = ANY ((ARRAY['RP_RULE_APPROVED'::character varying, 'RP_RULE_AMENDED'::character varying, 'RP_RULE_ACTIVATED'::character varying, 'RP_RULE_DEACTIVATED'::character varying, 'RP_REQUEST_REJECTED'::character varying, 'RP_REQUEST_RETURNED'::character varying, 'RP_REQUEST_WITHDRAWN'::character varying])::text[])))
- `post_rp_audit_event_pkey`: PRIMARY KEY (id)
- `post_rp_audit_event_rule_set_id_fkey`: FOREIGN KEY (rule_set_id) REFERENCES post_rp_promotion_rule_sets(id)

Indexes:

- `ix_rp_audit_event_at`: CREATE INDEX ix_rp_audit_event_at ON public.post_rp_audit_event USING btree (event_at DESC)
- `ix_rp_audit_rule_set`: CREATE INDEX ix_rp_audit_rule_set ON public.post_rp_audit_event USING btree (rule_set_id)
- `post_rp_audit_event_pkey`: CREATE UNIQUE INDEX post_rp_audit_event_pkey ON public.post_rp_audit_event USING btree (id)

## post_rp_promotion_rule_sets

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_rp_promotion_rule_sets_id_seq'::regclass) |
| rule_set_code | character varying(30) | NO |  |
| title | character varying(200) | NO |  |
| cadre | character varying(20) | NO |  |
| department_id | bigint | YES |  |
| ro_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| feeder_group_id | bigint | NO |  |
| target_group_id | bigint | NO |  |
| promotion_mode | character varying(12) | NO |  |
| effective_from | date | NO |  |
| effective_to | date | YES |  |
| source_reference | character varying(200) | NO |  |
| remarks | text | YES |  |
| status | character varying(12) | NO | 'ACTIVE'::character varying |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |
| predecessor_id | bigint | YES |  |

Constraints:

- `ck_rp_effective_interval`: CHECK (((effective_to IS NULL) OR (effective_to >= effective_from)))
- `ck_rp_insitu_same_group`: CHECK ((((promotion_mode)::text <> 'IN_SITU'::text) OR (feeder_group_id = target_group_id)))
- `ck_rp_rule_set_cadre`: CHECK (((cadre)::text = ANY ((ARRAY['BOARD'::character varying, 'EXECUTIVE'::character varying, 'STAFF'::character varying])::text[])))
- `ck_rp_rule_set_mode`: CHECK (((promotion_mode)::text = ANY ((ARRAY['IN_SITU'::character varying, 'CROSS_GROUP'::character varying])::text[])))
- `ck_rp_rule_set_status`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'INACTIVE'::character varying])::text[])))
- `ck_rp_scope_exclusivity`: CHECK ((((
- `ex_rp_no_overlapping_active_paths`: EXCLUDE USING gist (feeder_group_id WITH =, target_group_id WITH =, COALESCE(department_id, (0)::bigint) WITH =, COALESCE(ro_id, (0)::bigint) WITH =, COALESCE(dpc_id, (0)::bigint) WITH =, daterange(effective_from, (COALESCE((effective_to + '1 day'::interval), ('infinity'::date)::timestamp without time zone))::date, '[)'::text) WITH &&) WHERE ((((status)::text = 'ACTIVE'::text) AND (deleted_at IS NULL)))
- `post_rp_promotion_rule_sets_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `post_rp_promotion_rule_sets_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `post_rp_promotion_rule_sets_feeder_group_id_fkey`: FOREIGN KEY (feeder_group_id) REFERENCES sanctioned_scale_groups(id)
- `post_rp_promotion_rule_sets_pkey`: PRIMARY KEY (id)
- `post_rp_promotion_rule_sets_predecessor_id_fkey`: FOREIGN KEY (predecessor_id) REFERENCES post_rp_promotion_rule_sets(id)
- `post_rp_promotion_rule_sets_ro_id_fkey`: FOREIGN KEY (ro_id) REFERENCES ro_master(id)
- `post_rp_promotion_rule_sets_target_group_id_fkey`: FOREIGN KEY (target_group_id) REFERENCES sanctioned_scale_groups(id)
- `uq_rp_rule_set_code`: UNIQUE (rule_set_code)

Indexes:

- `ex_rp_no_overlapping_active_paths`: CREATE INDEX ex_rp_no_overlapping_active_paths ON public.post_rp_promotion_rule_sets USING gist (feeder_group_id, target_group_id, COALESCE(department_id, (0)::bigint), COALESCE(ro_id, (0)::bigint), COALESCE(dpc_id, (0)::bigint), daterange(effective_from, (COALESCE((effective_to + '1 day'::interval), ('infinity'::date)::timestamp without time zone))::date, '[)'::text)) WHERE (((status)::text = 'ACTIVE'::text) AND (deleted_at IS NULL))
- `ix_rp_rule_cadre`: CREATE INDEX ix_rp_rule_cadre ON public.post_rp_promotion_rule_sets USING btree (cadre)
- `ix_rp_rule_effective`: CREATE INDEX ix_rp_rule_effective ON public.post_rp_promotion_rule_sets USING btree (feeder_group_id, effective_from)
- `ix_rp_rule_feeder_group`: CREATE INDEX ix_rp_rule_feeder_group ON public.post_rp_promotion_rule_sets USING btree (feeder_group_id)
- `ix_rp_rule_predecessor`: CREATE INDEX ix_rp_rule_predecessor ON public.post_rp_promotion_rule_sets USING btree (predecessor_id) WHERE (predecessor_id IS NOT NULL)
- `ix_rp_rule_status`: CREATE INDEX ix_rp_rule_status ON public.post_rp_promotion_rule_sets USING btree (status)
- `ix_rp_rule_target_group`: CREATE INDEX ix_rp_rule_target_group ON public.post_rp_promotion_rule_sets USING btree (target_group_id)
- `post_rp_promotion_rule_sets_pkey`: CREATE UNIQUE INDEX post_rp_promotion_rule_sets_pkey ON public.post_rp_promotion_rule_sets USING btree (id)
- `uq_rp_rule_set_code`: CREATE UNIQUE INDEX uq_rp_rule_set_code ON public.post_rp_promotion_rule_sets USING btree (rule_set_code)

## post_rp_rule_set_feeder_scales

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| rule_set_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `post_rp_rule_set_feeder_scales_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `post_rp_rule_set_feeder_scales_pkey`: PRIMARY KEY (rule_set_id, grade_scale_id)
- `post_rp_rule_set_feeder_scales_rule_set_id_fkey`: FOREIGN KEY (rule_set_id) REFERENCES post_rp_promotion_rule_sets(id)

Indexes:

- `ix_rp_feeder_scales_rule`: CREATE INDEX ix_rp_feeder_scales_rule ON public.post_rp_rule_set_feeder_scales USING btree (rule_set_id)
- `post_rp_rule_set_feeder_scales_pkey`: CREATE UNIQUE INDEX post_rp_rule_set_feeder_scales_pkey ON public.post_rp_rule_set_feeder_scales USING btree (rule_set_id, grade_scale_id)

## post_rp_rule_set_req_feeder_scales

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| request_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `post_rp_rule_set_req_feeder_scales_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `post_rp_rule_set_req_feeder_scales_pkey`: PRIMARY KEY (request_id, grade_scale_id)
- `post_rp_rule_set_req_feeder_scales_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_rp_rule_set_requests(id)

Indexes:

- `post_rp_rule_set_req_feeder_scales_pkey`: CREATE UNIQUE INDEX post_rp_rule_set_req_feeder_scales_pkey ON public.post_rp_rule_set_req_feeder_scales USING btree (request_id, grade_scale_id)

## post_rp_rule_set_req_target_scales

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| request_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `post_rp_rule_set_req_target_scales_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `post_rp_rule_set_req_target_scales_pkey`: PRIMARY KEY (request_id, grade_scale_id)
- `post_rp_rule_set_req_target_scales_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES post_rp_rule_set_requests(id)

Indexes:

- `post_rp_rule_set_req_target_scales_pkey`: CREATE UNIQUE INDEX post_rp_rule_set_req_target_scales_pkey ON public.post_rp_rule_set_req_target_scales USING btree (request_id, grade_scale_id)

## post_rp_rule_set_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_rp_rule_set_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| request_type | character varying(15) | NO |  |
| target_rule_set_id | bigint | YES |  |
| proposed_rule_set_code | character varying(30) | YES |  |
| proposed_title | character varying(200) | YES |  |
| proposed_cadre | character varying(20) | YES |  |
| proposed_department_id | bigint | YES |  |
| proposed_ro_id | bigint | YES |  |
| proposed_dpc_id | bigint | YES |  |
| proposed_feeder_group_id | bigint | YES |  |
| proposed_target_group_id | bigint | YES |  |
| proposed_promotion_mode | character varying(12) | YES |  |
| proposed_effective_from | date | YES |  |
| proposed_effective_to | date | YES |  |
| proposed_source_reference | character varying(200) | YES |  |
| proposed_remarks | text | YES |  |
| status | character varying(12) | NO | 'SUBMITTED'::character varying |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| reviewed_by | character varying(100) | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_rp_req_no_self_approval`: CHECK (((submitted_by IS NULL) OR (reviewed_by IS NULL) OR ((submitted_by)::text <> (reviewed_by)::text)))
- `ck_rp_req_status`: CHECK (((status)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying, 'RETURNED'::character varying])::text[])))
- `ck_rp_req_type`: CHECK (((request_type)::text = ANY ((ARRAY['CREATE_RULE'::character varying, 'AMEND_RULE'::character varying, 'ACTIVATE_RULE'::character varying, 'DEACTIVATE_RULE'::character varying])::text[])))
- `post_rp_rule_set_requests_pkey`: PRIMARY KEY (id)
- `post_rp_rule_set_requests_proposed_department_id_fkey`: FOREIGN KEY (proposed_department_id) REFERENCES departments(id)
- `post_rp_rule_set_requests_proposed_dpc_id_fkey`: FOREIGN KEY (proposed_dpc_id) REFERENCES dpc_master(id)
- `post_rp_rule_set_requests_proposed_feeder_group_id_fkey`: FOREIGN KEY (proposed_feeder_group_id) REFERENCES sanctioned_scale_groups(id)
- `post_rp_rule_set_requests_proposed_ro_id_fkey`: FOREIGN KEY (proposed_ro_id) REFERENCES ro_master(id)
- `post_rp_rule_set_requests_proposed_target_group_id_fkey`: FOREIGN KEY (proposed_target_group_id) REFERENCES sanctioned_scale_groups(id)
- `post_rp_rule_set_requests_target_rule_set_id_fkey`: FOREIGN KEY (target_rule_set_id) REFERENCES post_rp_promotion_rule_sets(id)
- `uq_rp_req_number`: UNIQUE (request_number)

Indexes:

- `ix_rp_req_status`: CREATE INDEX ix_rp_req_status ON public.post_rp_rule_set_requests USING btree (status)
- `ix_rp_req_submitted_by`: CREATE INDEX ix_rp_req_submitted_by ON public.post_rp_rule_set_requests USING btree (submitted_by)
- `ix_rp_req_target_rule`: CREATE INDEX ix_rp_req_target_rule ON public.post_rp_rule_set_requests USING btree (target_rule_set_id)
- `post_rp_rule_set_requests_pkey`: CREATE UNIQUE INDEX post_rp_rule_set_requests_pkey ON public.post_rp_rule_set_requests USING btree (id)
- `uq_rp_req_number`: CREATE UNIQUE INDEX uq_rp_req_number ON public.post_rp_rule_set_requests USING btree (request_number)
- `uq_rp_req_one_active_per_target`: CREATE UNIQUE INDEX uq_rp_req_one_active_per_target ON public.post_rp_rule_set_requests USING btree (target_rule_set_id) WHERE ((target_rule_set_id IS NOT NULL) AND ((status)::text = 'SUBMITTED'::text))

## post_rp_rule_set_target_scales

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| rule_set_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `post_rp_rule_set_target_scales_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `post_rp_rule_set_target_scales_pkey`: PRIMARY KEY (rule_set_id, grade_scale_id)
- `post_rp_rule_set_target_scales_rule_set_id_fkey`: FOREIGN KEY (rule_set_id) REFERENCES post_rp_promotion_rule_sets(id)

Indexes:

- `ix_rp_target_scales_rule`: CREATE INDEX ix_rp_target_scales_rule ON public.post_rp_rule_set_target_scales USING btree (rule_set_id)
- `post_rp_rule_set_target_scales_pkey`: CREATE UNIQUE INDEX post_rp_rule_set_target_scales_pkey ON public.post_rp_rule_set_target_scales USING btree (rule_set_id, grade_scale_id)

## post_scale_group_assignments

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('post_scale_group_assignments_id_seq'::regclass) |
| post_id | bigint | NO |  |
| group_id | bigint | NO |  |
| effective_date | date | NO |  |
| effective_end_date | date | YES |  |
| assigned_by | character varying(100) | NO |  |
| source_request_id | bigint | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_psga_effective_interval`: CHECK (((effective_end_date IS NULL) OR (effective_end_date >= effective_date)))
- `ex_psga_no_overlapping_post_intervals`: EXCLUDE USING gist (post_id WITH =, daterange(effective_date, COALESCE((effective_end_date + 1), 'infinity'::date), '[)'::text) WITH &&)
- `post_scale_group_assignments_group_id_fkey`: FOREIGN KEY (group_id) REFERENCES sanctioned_scale_groups(id)
- `post_scale_group_assignments_pkey`: PRIMARY KEY (id)
- `post_scale_group_assignments_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `post_scale_group_assignments_source_request_id_fkey`: FOREIGN KEY (source_request_id) REFERENCES post_creation_requests(id)
- `uq_post_assignment_date`: UNIQUE (post_id, effective_date)

Indexes:

- `ex_psga_no_overlapping_post_intervals`: CREATE INDEX ex_psga_no_overlapping_post_intervals ON public.post_scale_group_assignments USING gist (post_id, daterange(effective_date, COALESCE((effective_end_date + 1), 'infinity'::date), '[)'::text))
- `ix_psga_eff_date`: CREATE INDEX ix_psga_eff_date ON public.post_scale_group_assignments USING btree (post_id, effective_date DESC)
- `ix_psga_group_id`: CREATE INDEX ix_psga_group_id ON public.post_scale_group_assignments USING btree (group_id)
- `ix_psga_post_id`: CREATE INDEX ix_psga_post_id ON public.post_scale_group_assignments USING btree (post_id)
- `post_scale_group_assignments_pkey`: CREATE UNIQUE INDEX post_scale_group_assignments_pkey ON public.post_scale_group_assignments USING btree (id)
- `uq_post_assignment_date`: CREATE UNIQUE INDEX uq_post_assignment_date ON public.post_scale_group_assignments USING btree (post_id, effective_date)

## privacy_notice_acknowledgements

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('privacy_notice_acknowledgements_id_seq'::regclass) |
| notice_id | bigint | NO |  |
| actor_employee_id | bigint | NO |  |
| subject_employee_id | bigint | NO |  |
| correlation_id | uuid | NO |  |
| source | character varying(20) | NO |  |
| displayed_at | timestamp with time zone | NO |  |
| acknowledged_at | timestamp with time zone | NO | now() |
| consumed_at | timestamp with time zone | YES |  |

Constraints:

- `ck_privacy_ack_source`: CHECK (((source)::text = ANY ((ARRAY['INITIAL'::character varying, 'REPLACEMENT'::character varying])::text[])))
- `privacy_notice_acknowledgements_actor_employee_id_fkey`: FOREIGN KEY (actor_employee_id) REFERENCES employees(id)
- `privacy_notice_acknowledgements_correlation_id_key`: UNIQUE (correlation_id)
- `privacy_notice_acknowledgements_notice_id_fkey`: FOREIGN KEY (notice_id) REFERENCES privacy_notices(id)
- `privacy_notice_acknowledgements_pkey`: PRIMARY KEY (id)
- `privacy_notice_acknowledgements_subject_employee_id_fkey`: FOREIGN KEY (subject_employee_id) REFERENCES employees(id)

Indexes:

- `ix_privacy_ack_actor_subject`: CREATE INDEX ix_privacy_ack_actor_subject ON public.privacy_notice_acknowledgements USING btree (actor_employee_id, subject_employee_id, acknowledged_at DESC)
- `privacy_notice_acknowledgements_correlation_id_key`: CREATE UNIQUE INDEX privacy_notice_acknowledgements_correlation_id_key ON public.privacy_notice_acknowledgements USING btree (correlation_id)
- `privacy_notice_acknowledgements_pkey`: CREATE UNIQUE INDEX privacy_notice_acknowledgements_pkey ON public.privacy_notice_acknowledgements USING btree (id)

## privacy_notices

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('privacy_notices_id_seq'::regclass) |
| code | character varying(80) | NO |  |
| version | character varying(40) | NO |  |
| notice_text | text | NO |  |
| contact_text | character varying(500) | NO |  |
| effective_from | timestamp with time zone | NO |  |
| effective_to | timestamp with time zone | YES |  |
| active | boolean | NO | true |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_privacy_notice_window`: CHECK (((effective_to IS NULL) OR (effective_to > effective_from)))
- `privacy_notices_pkey`: PRIMARY KEY (id)
- `uq_privacy_notice_version`: UNIQUE (code, version)

Indexes:

- `privacy_notices_pkey`: CREATE UNIQUE INDEX privacy_notices_pkey ON public.privacy_notices USING btree (id)
- `uq_privacy_notice_version`: CREATE UNIQUE INDEX uq_privacy_notice_version ON public.privacy_notices USING btree (code, version)

## qualification_change_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('qualification_change_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| employee_id | bigint | NO |  |
| request_type | character varying(10) | NO |  |
| existing_qualification_id | bigint | YES |  |
| current_snapshot | text | YES |  |
| requested_payload | text | NO |  |
| reason | text | NO |  |
| evidence_s3_key | character varying(500) | YES |  |
| evidence_original_filename | character varying(255) | YES |  |
| status | character varying(20) | NO | 'PENDING'::character varying |
| raised_by | bigint | NO |  |
| raised_at | timestamp with time zone | NO | now() |
| reviewed_by | bigint | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| resulting_qualification_id | bigint | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_qcr_correct_has_existing`: CHECK ((((request_type)::text = 'ADD'::text) OR (existing_qualification_id IS NOT NULL)))
- `ck_qcr_request_type`: CHECK (((request_type)::text = ANY ((ARRAY['ADD'::character varying, 'CORRECT'::character varying])::text[])))
- `ck_qcr_status`: CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `qualification_change_requests_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `qualification_change_requests_existing_qualification_id_fkey`: FOREIGN KEY (existing_qualification_id) REFERENCES employee_qualifications(id)
- `qualification_change_requests_pkey`: PRIMARY KEY (id)
- `qualification_change_requests_raised_by_fkey`: FOREIGN KEY (raised_by) REFERENCES employees(id)
- `qualification_change_requests_request_number_key`: UNIQUE (request_number)
- `qualification_change_requests_resulting_qualification_id_fkey`: FOREIGN KEY (resulting_qualification_id) REFERENCES employee_qualifications(id)
- `qualification_change_requests_reviewed_by_fkey`: FOREIGN KEY (reviewed_by) REFERENCES employees(id)

Indexes:

- `idx_qcr_employee`: CREATE INDEX idx_qcr_employee ON public.qualification_change_requests USING btree (employee_id)
- `idx_qcr_status`: CREATE INDEX idx_qcr_status ON public.qualification_change_requests USING btree (status)
- `qualification_change_requests_pkey`: CREATE UNIQUE INDEX qualification_change_requests_pkey ON public.qualification_change_requests USING btree (id)
- `qualification_change_requests_request_number_key`: CREATE UNIQUE INDEX qualification_change_requests_request_number_key ON public.qualification_change_requests USING btree (request_number)

## recruitment_appointments

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| requisition_id | uuid | NO |  |
| candidate_employee_id | bigint | NO |  |
| selected_post_id | bigint | NO |  |
| status | character varying(20) | NO | 'APPROVED'::character varying |
| appointment_reference | character varying(100) | NO |  |
| expires_on | date | NO |  |
| created_by | character varying(100) | NO |  |
| approved_by | character varying(100) | YES |  |
| joining_movement_request_id | bigint | YES |  |
| joining_idempotency_key | character varying(120) | YES |  |
| joined_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |
| approved_at | timestamp with time zone | YES |  |

Constraints:

- `ck_recruitment_appointment_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'JOINED'::character varying, 'CANCELLED'::character varying, 'EXPIRED'::character varying])::text[])))
- `recruitment_appointments_candidate_employee_id_fkey`: FOREIGN KEY (candidate_employee_id) REFERENCES employees(id)
- `recruitment_appointments_joining_movement_request_id_fkey`: FOREIGN KEY (joining_movement_request_id) REFERENCES post_movement_requests(id)
- `recruitment_appointments_pkey`: PRIMARY KEY (id)
- `recruitment_appointments_requisition_id_fkey`: FOREIGN KEY (requisition_id) REFERENCES recruitment_requisitions(id)
- `recruitment_appointments_selected_post_id_fkey`: FOREIGN KEY (selected_post_id) REFERENCES post_master(id)
- `uq_recruitment_appointment_candidate_requisition`: UNIQUE (requisition_id, candidate_employee_id)

Indexes:

- `recruitment_appointments_pkey`: CREATE UNIQUE INDEX recruitment_appointments_pkey ON public.recruitment_appointments USING btree (id)
- `uq_recruitment_active_appointment_seat`: CREATE UNIQUE INDEX uq_recruitment_active_appointment_seat ON public.recruitment_appointments USING btree (selected_post_id) WHERE ((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying])::text[]))
- `uq_recruitment_appointment_candidate_requisition`: CREATE UNIQUE INDEX uq_recruitment_appointment_candidate_requisition ON public.recruitment_appointments USING btree (requisition_id, candidate_employee_id)

## recruitment_audit_events

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('recruitment_audit_events_id_seq'::regclass) |
| requisition_id | uuid | YES |  |
| appointment_id | uuid | YES |  |
| action_code | character varying(50) | NO |  |
| actor | character varying(100) | NO |  |
| actor_role | character varying(80) | NO | 'DATABASE_RBAC'::character varying |
| correlation_key | character varying(120) | YES |  |
| reason_code | character varying(80) | YES |  |
| evidence_json | jsonb | NO | '{}'::jsonb |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `recruitment_audit_events_appointment_id_fkey`: FOREIGN KEY (appointment_id) REFERENCES recruitment_appointments(id)
- `recruitment_audit_events_pkey`: PRIMARY KEY (id)
- `recruitment_audit_events_requisition_id_fkey`: FOREIGN KEY (requisition_id) REFERENCES recruitment_requisitions(id)

Indexes:

- `recruitment_audit_events_pkey`: CREATE UNIQUE INDEX recruitment_audit_events_pkey ON public.recruitment_audit_events USING btree (id)
- `uq_recruitment_join_replay`: CREATE UNIQUE INDEX uq_recruitment_join_replay ON public.recruitment_audit_events USING btree (appointment_id, correlation_key) WHERE ((action_code)::text = 'JOINED'::text)

## recruitment_requisitions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| requisition_number | character varying(80) | NO |  |
| mode | character varying(20) | NO |  |
| status | character varying(20) | NO | 'DRAFT'::character varying |
| requested_post_id | bigint | YES |  |
| sanctioned_group_id | bigint | YES |  |
| controlled_post_request_id | bigint | YES |  |
| approved_post_id | bigint | YES |  |
| business_date | date | NO |  |
| snapshot_json | jsonb | NO | '{}'::jsonb |
| failure_code | character varying(80) | YES |  |
| failure_detail | text | YES |  |
| created_by | character varying(100) | NO |  |
| submitted_by | character varying(100) | YES |  |
| approved_by | character varying(100) | YES |  |
| created_at | timestamp with time zone | NO | now() |
| submitted_at | timestamp with time zone | YES |  |
| approved_at | timestamp with time zone | YES |  |
| version | bigint | NO | 0 |

Constraints:

- `ck_recruitment_requisition_mode`: CHECK (((mode)::text = ANY ((ARRAY['EXISTING_SEAT'::character varying, 'NEW_SEAT'::character varying])::text[])))
- `ck_recruitment_requisition_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'RETURNED'::character varying, 'REJECTED'::character varying, 'CANCELLED'::character varying, 'EXPIRED'::character varying])::text[])))
- `recruitment_requisitions_approved_post_id_fkey`: FOREIGN KEY (approved_post_id) REFERENCES post_master(id)
- `recruitment_requisitions_controlled_post_request_id_fkey`: FOREIGN KEY (controlled_post_request_id) REFERENCES post_creation_requests(id)
- `recruitment_requisitions_pkey`: PRIMARY KEY (id)
- `recruitment_requisitions_requested_post_id_fkey`: FOREIGN KEY (requested_post_id) REFERENCES post_master(id)
- `recruitment_requisitions_requisition_number_key`: UNIQUE (requisition_number)
- `recruitment_requisitions_sanctioned_group_id_fkey`: FOREIGN KEY (sanctioned_group_id) REFERENCES sanctioned_scale_groups(id)

Indexes:

- `ix_recruitment_requisition_status`: CREATE INDEX ix_recruitment_requisition_status ON public.recruitment_requisitions USING btree (status)
- `recruitment_requisitions_pkey`: CREATE UNIQUE INDEX recruitment_requisitions_pkey ON public.recruitment_requisitions USING btree (id)
- `recruitment_requisitions_requisition_number_key`: CREATE UNIQUE INDEX recruitment_requisitions_requisition_number_key ON public.recruitment_requisitions USING btree (requisition_number)

## retention_policies

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('retention_policies_id_seq'::regclass) |
| code | character varying(60) | NO |  |
| name | character varying(150) | NO |  |
| active | boolean | NO | true |
| retention_mode | character varying(20) | NO |  |
| retention_period | integer | YES |  |
| retention_unit | character varying(10) | YES |  |
| retention_basis | character varying(40) | YES |  |
| disposition_behavior | character varying(40) | NO | 'REVIEW_REQUIRED'::character varying |
| legal_hold_applicable | boolean | NO | true |
| effective_from | date | NO | CURRENT_DATE |
| effective_to | date | YES |  |
| description | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_retention_finite`: CHECK (((((retention_mode)::text = 'PERMANENT'::text) AND (retention_period IS NULL) AND (retention_unit IS NULL) AND (retention_basis IS NULL)) OR (((retention_mode)::text = 'FINITE'::text) AND (retention_period > 0) AND ((retention_unit)::text = ANY ((ARRAY['DAYS'::character varying, 'MONTHS'::character varying, 'YEARS'::character varying])::text[])) AND ((retention_basis)::text = ANY ((ARRAY['UPLOAD_DATE'::character varying, 'DOCUMENT_DATE'::character varying, 'EFFECTIVE_DATE'::character varying, 'EMPLOYEE_SEPARATION_DATE'::character varying, 'DOCUMENT_EXPIRY_DATE'::character varying, 'SUPERSEDED_DATE'::character varying])::text[])))))
- `ck_retention_mode`: CHECK (((retention_mode)::text = ANY ((ARRAY['FINITE'::character varying, 'PERMANENT'::character varying])::text[])))
- `retention_policies_code_key`: UNIQUE (code)
- `retention_policies_pkey`: PRIMARY KEY (id)

Indexes:

- `retention_policies_code_key`: CREATE UNIQUE INDEX retention_policies_code_key ON public.retention_policies USING btree (code)
- `retention_policies_pkey`: CREATE UNIQUE INDEX retention_policies_pkey ON public.retention_policies USING btree (id)

## retention_policy_revisions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('retention_policy_revisions_id_seq'::regclass) |
| retention_policy_id | bigint | NO |  |
| revision_number | bigint | NO |  |
| effective_from | date | NO |  |
| effective_to | date | YES |  |
| retention_mode | character varying(20) | NO |  |
| retention_period | integer | YES |  |
| retention_unit | character varying(10) | YES |  |
| retention_basis | character varying(40) | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_retention_revision_window`: CHECK (((effective_to IS NULL) OR (effective_to > effective_from)))
- `retention_policy_revisions_pkey`: PRIMARY KEY (id)
- `retention_policy_revisions_retention_policy_id_fkey`: FOREIGN KEY (retention_policy_id) REFERENCES retention_policies(id)
- `uq_retention_policy_revision`: UNIQUE (retention_policy_id, revision_number)

Indexes:

- `retention_policy_revisions_pkey`: CREATE UNIQUE INDEX retention_policy_revisions_pkey ON public.retention_policy_revisions USING btree (id)
- `uq_retention_policy_revision`: CREATE UNIQUE INDEX uq_retention_policy_revision ON public.retention_policy_revisions USING btree (retention_policy_id, revision_number)

## role_permissions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| role_code | character varying(40) | NO |  |
| permission_code | character varying(60) | NO |  |

Constraints:

- `role_permissions_permission_code_fkey`: FOREIGN KEY (permission_code) REFERENCES permissions(code)
- `role_permissions_pkey`: PRIMARY KEY (role_code, permission_code)
- `role_permissions_role_code_fkey`: FOREIGN KEY (role_code) REFERENCES roles(code)

Indexes:

- `role_permissions_pkey`: CREATE UNIQUE INDEX role_permissions_pkey ON public.role_permissions USING btree (role_code, permission_code)

## roles

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| code | character varying(40) | NO |  |
| description | character varying(255) | NO |  |
| financial_authority | boolean | NO | false |

Constraints:

- `roles_pkey`: PRIMARY KEY (code)

Indexes:

- `roles_pkey`: CREATE UNIQUE INDEX roles_pkey ON public.roles USING btree (code)

## rp_case

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| case_number | character varying(100) | NO |  |
| cadre_code | character varying(50) | NO |  |
| vacancy_year | integer | NO |  |
| cut_off_date | timestamp with time zone | NO |  |
| seniority_version_id | uuid | NO |  |
| case_status | character varying(30) | NO | 'DRAFT'::character varying |
| valid_until | timestamp with time zone | YES |  |
| created_by | character varying(100) | NO |  |
| created_by_role | character varying(50) | NO | 'HR_MAKER_PERS'::character varying |
| recorded_by | character varying(100) | YES |  |
| recorded_by_role | character varying(50) | YES | 'HR_ADMIN_PERS'::character varying |
| approved_by | character varying(100) | YES |  |
| approved_by_role | character varying(50) | YES | 'HR_ADMIN'::character varying |
| created_at | timestamp with time zone | NO | CURRENT_TIMESTAMP |
| approved_at | timestamp with time zone | YES |  |
| case_type | character varying(30) | NO | 'EXECUTIVE_DPC'::character varying |
| department_id | bigint | YES |  |
| ro_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| feeder_group_id | bigint | YES |  |
| target_group_id | bigint | YES |  |
| frozen_at | timestamp with time zone | YES |  |
| freeze_hash | character varying(128) | YES |  |
| proceedings_reference | character varying(200) | YES |  |
| proceedings_remarks | text | YES |  |
| version | bigint | NO | 0 |

Constraints:

- `ck_rp_case_scope`: CHECK ((((
- `ck_rp_case_status`: CHECK (((case_status)::text = ANY ((ARRAY['DRAFT'::character varying, 'FROZEN'::character varying, 'PROCEEDINGS_RECORDED'::character varying, 'APPROVED'::character varying, 'EXPIRED'::character varying, 'REJECTED'::character varying])::text[])))
- `ck_rp_case_type`: CHECK (((case_type)::text = ANY ((ARRAY['EXECUTIVE_DPC'::character varying, 'NON_EXECUTIVE_SELECTION'::character varying])::text[])))
- `rp_case_case_number_key`: UNIQUE (case_number)
- `rp_case_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `rp_case_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `rp_case_feeder_group_id_fkey`: FOREIGN KEY (feeder_group_id) REFERENCES sanctioned_scale_groups(id)
- `rp_case_pkey`: PRIMARY KEY (id)
- `rp_case_ro_id_fkey`: FOREIGN KEY (ro_id) REFERENCES ro_master(id)
- `rp_case_target_group_id_fkey`: FOREIGN KEY (target_group_id) REFERENCES sanctioned_scale_groups(id)

Indexes:

- `ix_rp_case_scope`: CREATE INDEX ix_rp_case_scope ON public.rp_case USING btree (cadre_code, department_id, ro_id, dpc_id, cut_off_date)
- `ix_rp_case_status`: CREATE INDEX ix_rp_case_status ON public.rp_case USING btree (case_status)
- `rp_case_case_number_key`: CREATE UNIQUE INDEX rp_case_case_number_key ON public.rp_case USING btree (case_number)
- `rp_case_pkey`: CREATE UNIQUE INDEX rp_case_pkey ON public.rp_case USING btree (id)

## rp_case_assessment_scores

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_case_assessment_scores_id_seq'::regclass) |
| case_candidate_snapshot_id | bigint | NO |  |
| component_code | character varying(50) | NO |  |
| raw_score | numeric(8,2) | NO |  |
| moderated_score | numeric(8,2) | YES |  |
| moderation_justification | text | YES |  |
| recorded_by | character varying(100) | NO |  |
| recorded_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_rp_score_moderation`: CHECK (((moderated_score IS NULL) OR (moderation_justification IS NOT NULL)))
- `rp_case_assessment_scores_case_candidate_snapshot_id_compon_key`: UNIQUE (case_candidate_snapshot_id, component_code)
- `rp_case_assessment_scores_case_candidate_snapshot_id_fkey`: FOREIGN KEY (case_candidate_snapshot_id) REFERENCES rp_case_candidate_snapshots(id)
- `rp_case_assessment_scores_pkey`: PRIMARY KEY (id)

Indexes:

- `rp_case_assessment_scores_case_candidate_snapshot_id_compon_key`: CREATE UNIQUE INDEX rp_case_assessment_scores_case_candidate_snapshot_id_compon_key ON public.rp_case_assessment_scores USING btree (case_candidate_snapshot_id, component_code)
- `rp_case_assessment_scores_pkey`: CREATE UNIQUE INDEX rp_case_assessment_scores_pkey ON public.rp_case_assessment_scores USING btree (id)

## rp_case_candidate_snapshots

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_case_candidate_snapshots_id_seq'::regclass) |
| case_id | uuid | NO |  |
| employee_id | bigint | NO |  |
| feeder_post_id | bigint | YES |  |
| eligibility_status | character varying(30) | NO |  |
| exclusion_reason | character varying(100) | YES |  |
| seniority_rank | integer | YES |  |
| snapshot_json | jsonb | NO |  |

Constraints:

- `rp_case_candidate_snapshots_case_id_employee_id_key`: UNIQUE (case_id, employee_id)
- `rp_case_candidate_snapshots_case_id_fkey`: FOREIGN KEY (case_id) REFERENCES rp_case(id)
- `rp_case_candidate_snapshots_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `rp_case_candidate_snapshots_feeder_post_id_fkey`: FOREIGN KEY (feeder_post_id) REFERENCES post_master(id)
- `rp_case_candidate_snapshots_pkey`: PRIMARY KEY (id)

Indexes:

- `ix_rp_case_candidate_case_rank`: CREATE INDEX ix_rp_case_candidate_case_rank ON public.rp_case_candidate_snapshots USING btree (case_id, seniority_rank)
- `rp_case_candidate_snapshots_case_id_employee_id_key`: CREATE UNIQUE INDEX rp_case_candidate_snapshots_case_id_employee_id_key ON public.rp_case_candidate_snapshots USING btree (case_id, employee_id)
- `rp_case_candidate_snapshots_pkey`: CREATE UNIQUE INDEX rp_case_candidate_snapshots_pkey ON public.rp_case_candidate_snapshots USING btree (id)

## rp_case_panel_entries

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_case_panel_entries_id_seq'::regclass) |
| panel_id | uuid | NO |  |
| employee_id | bigint | NO |  |
| target_post_id | bigint | YES |  |
| target_group_id | bigint | YES |  |
| rank_no | integer | NO |  |
| recommendation_status | character varying(30) | NO | 'RECOMMENDED'::character varying |
| assessment_snapshot | jsonb | YES |  |

Constraints:

- `ck_rp_panel_entry_target`: CHECK (((target_post_id IS NOT NULL) OR (target_group_id IS NOT NULL)))
- `rp_case_panel_entries_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `rp_case_panel_entries_panel_id_employee_id_key`: UNIQUE (panel_id, employee_id)
- `rp_case_panel_entries_panel_id_fkey`: FOREIGN KEY (panel_id) REFERENCES rp_case_panels(id)
- `rp_case_panel_entries_panel_id_rank_no_key`: UNIQUE (panel_id, rank_no)
- `rp_case_panel_entries_pkey`: PRIMARY KEY (id)
- `rp_case_panel_entries_target_group_id_fkey`: FOREIGN KEY (target_group_id) REFERENCES sanctioned_scale_groups(id)
- `rp_case_panel_entries_target_post_id_fkey`: FOREIGN KEY (target_post_id) REFERENCES post_master(id)

Indexes:

- `rp_case_panel_entries_panel_id_employee_id_key`: CREATE UNIQUE INDEX rp_case_panel_entries_panel_id_employee_id_key ON public.rp_case_panel_entries USING btree (panel_id, employee_id)
- `rp_case_panel_entries_panel_id_rank_no_key`: CREATE UNIQUE INDEX rp_case_panel_entries_panel_id_rank_no_key ON public.rp_case_panel_entries USING btree (panel_id, rank_no)
- `rp_case_panel_entries_pkey`: CREATE UNIQUE INDEX rp_case_panel_entries_pkey ON public.rp_case_panel_entries USING btree (id)

## rp_case_panels

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| case_id | uuid | NO |  |
| panel_type | character varying(20) | NO |  |
| panel_status | character varying(20) | NO | 'DRAFT'::character varying |
| valid_until | timestamp with time zone | YES |  |
| approved_by | character varying(100) | YES |  |
| approved_at | timestamp with time zone | YES |  |
| approval_remarks | text | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_rp_case_panel_status`: CHECK (((panel_status)::text = ANY ((ARRAY['DRAFT'::character varying, 'APPROVED'::character varying, 'EXPIRED'::character varying, 'SUPERSEDED'::character varying])::text[])))
- `ck_rp_case_panel_type`: CHECK (((panel_type)::text = ANY ((ARRAY['MAIN'::character varying, 'RESERVE'::character varying])::text[])))
- `rp_case_panels_case_id_fkey`: FOREIGN KEY (case_id) REFERENCES rp_case(id)
- `rp_case_panels_pkey`: PRIMARY KEY (id)

Indexes:

- `rp_case_panels_pkey`: CREATE UNIQUE INDEX rp_case_panels_pkey ON public.rp_case_panels USING btree (id)
- `uq_rp_case_one_main_panel`: CREATE UNIQUE INDEX uq_rp_case_one_main_panel ON public.rp_case_panels USING btree (case_id) WHERE (((panel_type)::text = 'MAIN'::text) AND ((panel_status)::text <> 'SUPERSEDED'::text))

## rp_case_vacancy_snapshot

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_case_vacancy_snapshot_id_seq'::regclass) |
| case_id | uuid | NO |  |
| post_id | bigint | NO |  |
| sanctioned_group_id | bigint | YES |  |
| vacancy_status | character varying(30) | NO |  |
| snapshot_at | timestamp with time zone | NO |  |
| snapshot_json | jsonb | NO |  |

Constraints:

- `rp_case_vacancy_snapshot_case_id_fkey`: FOREIGN KEY (case_id) REFERENCES rp_case(id)
- `rp_case_vacancy_snapshot_case_id_post_id_key`: UNIQUE (case_id, post_id)
- `rp_case_vacancy_snapshot_pkey`: PRIMARY KEY (id)
- `rp_case_vacancy_snapshot_post_id_fkey`: FOREIGN KEY (post_id) REFERENCES post_master(id)
- `rp_case_vacancy_snapshot_sanctioned_group_id_fkey`: FOREIGN KEY (sanctioned_group_id) REFERENCES sanctioned_scale_groups(id)

Indexes:

- `ix_rp_case_vacancy_case`: CREATE INDEX ix_rp_case_vacancy_case ON public.rp_case_vacancy_snapshot USING btree (case_id)
- `rp_case_vacancy_snapshot_case_id_post_id_key`: CREATE UNIQUE INDEX rp_case_vacancy_snapshot_case_id_post_id_key ON public.rp_case_vacancy_snapshot USING btree (case_id, post_id)
- `rp_case_vacancy_snapshot_pkey`: CREATE UNIQUE INDEX rp_case_vacancy_snapshot_pkey ON public.rp_case_vacancy_snapshot USING btree (id)

## rp_promotion_order_audit

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_promotion_order_audit_id_seq'::regclass) |
| order_id | uuid | NO |  |
| action_code | character varying(40) | NO |  |
| actor | character varying(100) | NO |  |
| reason_code | character varying(80) | YES |  |
| details_json | jsonb | NO | '{}'::jsonb |
| created_at | timestamp with time zone | NO | now() |
| actor_role | character varying(80) | YES |  |
| idempotency_key | character varying(120) | YES |  |
| case_id | uuid | YES |  |
| correlation_id | character varying(120) | YES |  |

Constraints:

- `rp_promotion_order_audit_order_id_fkey`: FOREIGN KEY (order_id) REFERENCES rp_promotion_orders(id)
- `rp_promotion_order_audit_pkey`: PRIMARY KEY (id)

Indexes:

- `ix_rp_promotion_order_audit_order`: CREATE INDEX ix_rp_promotion_order_audit_order ON public.rp_promotion_order_audit USING btree (order_id, id)
- `rp_promotion_order_audit_pkey`: CREATE UNIQUE INDEX rp_promotion_order_audit_pkey ON public.rp_promotion_order_audit USING btree (id)

## rp_promotion_order_exceptions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_promotion_order_exceptions_id_seq'::regclass) |
| order_id | uuid | NO |  |
| reason_code | character varying(80) | NO |  |
| snapshot_json | jsonb | NO | '{}'::jsonb |
| resolved_at | timestamp with time zone | YES |  |
| resolved_by | character varying(100) | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `rp_promotion_order_exceptions_order_id_fkey`: FOREIGN KEY (order_id) REFERENCES rp_promotion_orders(id)
- `rp_promotion_order_exceptions_pkey`: PRIMARY KEY (id)

Indexes:

- `rp_promotion_order_exceptions_pkey`: CREATE UNIQUE INDEX rp_promotion_order_exceptions_pkey ON public.rp_promotion_order_exceptions USING btree (id)

## rp_promotion_orders

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| order_number | character varying(100) | NO |  |
| panel_entry_id | bigint | NO |  |
| target_post_id | bigint | YES |  |
| effective_date | date | NO |  |
| order_status | character varying(40) | NO | 'DRAFT'::character varying |
| idempotency_key | character varying(100) | NO |  |
| movement_request_id | bigint | YES |  |
| created_by | character varying(100) | NO |  |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| approved_by | character varying(100) | YES |  |
| approved_at | timestamp with time zone | YES |  |
| executed_by | character varying(100) | YES |  |
| executed_at | timestamp with time zone | YES |  |
| execution_attempt_count | integer | NO | 0 |
| last_execution_attempt_at | timestamp with time zone | YES |  |
| execution_error_detail | text | YES |  |
| execution_failure_state | character varying(20) | YES |  |
| processed_at | timestamp with time zone | YES |  |
| cancelled_by | character varying(100) | YES |  |
| cancelled_at | timestamp with time zone | YES |  |
| cancellation_reason | text | YES |  |
| reason_code | character varying(80) | YES |  |
| remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| reserve_draw_reason | character varying(80) | YES |  |
| reserve_authority_reference | character varying(200) | YES |  |
| reserve_drawn_at | timestamp with time zone | YES |  |
| reserve_drawn_by | character varying(100) | YES |  |
| reserve_draw | boolean | NO | false |

Constraints:

- `ck_rp_promotion_order_status`: CHECK (((order_status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'APPROVED_PENDING_MOVEMENT'::character varying, 'EXECUTED'::character varying, 'WITHDRAWN'::character varying, 'CANCELLED'::character varying, 'BLOCKED'::character varying, 'EXPIRED'::character varying])::text[])))
- `rp_promotion_orders_idempotency_key_key`: UNIQUE (idempotency_key)
- `rp_promotion_orders_movement_request_id_fkey`: FOREIGN KEY (movement_request_id) REFERENCES post_movement_requests(id)
- `rp_promotion_orders_order_number_key`: UNIQUE (order_number)
- `rp_promotion_orders_panel_entry_id_fkey`: FOREIGN KEY (panel_entry_id) REFERENCES rp_case_panel_entries(id)
- `rp_promotion_orders_pkey`: PRIMARY KEY (id)
- `rp_promotion_orders_target_post_id_fkey`: FOREIGN KEY (target_post_id) REFERENCES post_master(id)

Indexes:

- `ix_rp_promotion_orders_entry`: CREATE INDEX ix_rp_promotion_orders_entry ON public.rp_promotion_orders USING btree (panel_entry_id)
- `ix_rp_promotion_orders_status`: CREATE INDEX ix_rp_promotion_orders_status ON public.rp_promotion_orders USING btree (order_status)
- `rp_promotion_orders_idempotency_key_key`: CREATE UNIQUE INDEX rp_promotion_orders_idempotency_key_key ON public.rp_promotion_orders USING btree (idempotency_key)
- `rp_promotion_orders_order_number_key`: CREATE UNIQUE INDEX rp_promotion_orders_order_number_key ON public.rp_promotion_orders USING btree (order_number)
- `rp_promotion_orders_pkey`: CREATE UNIQUE INDEX rp_promotion_orders_pkey ON public.rp_promotion_orders USING btree (id)
- `uq_rp_promotion_orders_consumed_reserve_entry`: CREATE UNIQUE INDEX uq_rp_promotion_orders_consumed_reserve_entry ON public.rp_promotion_orders USING btree (panel_entry_id) WHERE (reserve_draw = true)

## rp_promotion_seniority_signals

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('rp_promotion_seniority_signals_id_seq'::regclass) |
| order_id | uuid | NO |  |
| employee_id | bigint | NO |  |
| movement_request_id | bigint | NO |  |
| case_id | uuid | NO |  |
| source_post_id | bigint | YES |  |
| target_post_id | bigint | YES |  |
| seniority_version_id | uuid | NO |  |
| merit_rank | integer | NO |  |
| idempotency_key | character varying(100) | NO |  |
| event_type | character varying(50) | NO | 'PROMOTION_EFFECTIVE'::character varying |
| effective_date | date | NO |  |
| signal_status | character varying(20) | NO | 'PENDING'::character varying |
| payload_json | jsonb | NO | '{}'::jsonb |
| emitted_at | timestamp with time zone | NO | now() |
| processed_at | timestamp with time zone | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `rp_promotion_seniority_signals_case_id_fkey`: FOREIGN KEY (case_id) REFERENCES rp_case(id)
- `rp_promotion_seniority_signals_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `rp_promotion_seniority_signals_idempotency_key_key`: UNIQUE (idempotency_key)
- `rp_promotion_seniority_signals_movement_request_id_fkey`: FOREIGN KEY (movement_request_id) REFERENCES post_movement_requests(id)
- `rp_promotion_seniority_signals_order_id_fkey`: FOREIGN KEY (order_id) REFERENCES rp_promotion_orders(id)
- `rp_promotion_seniority_signals_order_id_key`: UNIQUE (order_id)
- `rp_promotion_seniority_signals_pkey`: PRIMARY KEY (id)
- `rp_promotion_seniority_signals_source_post_id_fkey`: FOREIGN KEY (source_post_id) REFERENCES post_master(id)
- `rp_promotion_seniority_signals_target_post_id_fkey`: FOREIGN KEY (target_post_id) REFERENCES post_master(id)

Indexes:

- `rp_promotion_seniority_signals_idempotency_key_key`: CREATE UNIQUE INDEX rp_promotion_seniority_signals_idempotency_key_key ON public.rp_promotion_seniority_signals USING btree (idempotency_key)
- `rp_promotion_seniority_signals_order_id_key`: CREATE UNIQUE INDEX rp_promotion_seniority_signals_order_id_key ON public.rp_promotion_seniority_signals USING btree (order_id)
- `rp_promotion_seniority_signals_pkey`: CREATE UNIQUE INDEX rp_promotion_seniority_signals_pkey ON public.rp_promotion_seniority_signals USING btree (id)

## rp_promotion_target_reservation

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| order_id | uuid | NO |  |
| target_post_id | bigint | NO |  |
| reservation_status | character varying(20) | NO | 'ACTIVE'::character varying |
| effective_date | date | NO |  |
| idempotency_key | character varying(120) | NO |  |
| correlation_id | character varying(120) | YES |  |
| detail_json | jsonb | NO | '{}'::jsonb |
| created_at | timestamp with time zone | NO | now() |
| created_by | character varying(100) | NO |  |
| created_role | character varying(80) | NO |  |
| consumed_at | timestamp with time zone | YES |  |
| consumed_by | character varying(100) | YES |  |
| consumed_role | character varying(80) | YES |  |
| released_at | timestamp with time zone | YES |  |
| released_by | character varying(100) | YES |  |
| released_role | character varying(80) | YES |  |
| version | bigint | NO | 0 |

Constraints:

- `ck_rp_promotion_target_reservation_status`: CHECK (((reservation_status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'CONSUMED'::character varying, 'RELEASED'::character varying, 'EXPIRED'::character varying, 'CANCELLED'::character varying])::text[])))
- `rp_promotion_target_reservation_idempotency_key_key`: UNIQUE (idempotency_key)
- `rp_promotion_target_reservation_order_id_fkey`: FOREIGN KEY (order_id) REFERENCES rp_promotion_orders(id)
- `rp_promotion_target_reservation_pkey`: PRIMARY KEY (id)
- `rp_promotion_target_reservation_target_post_id_fkey`: FOREIGN KEY (target_post_id) REFERENCES post_master(id)

Indexes:

- `ix_rp_promotion_target_reservation_order`: CREATE INDEX ix_rp_promotion_target_reservation_order ON public.rp_promotion_target_reservation USING btree (order_id)
- `rp_promotion_target_reservation_idempotency_key_key`: CREATE UNIQUE INDEX rp_promotion_target_reservation_idempotency_key_key ON public.rp_promotion_target_reservation USING btree (idempotency_key)
- `rp_promotion_target_reservation_pkey`: CREATE UNIQUE INDEX rp_promotion_target_reservation_pkey ON public.rp_promotion_target_reservation USING btree (id)
- `uq_rp_promotion_active_order_reservation`: CREATE UNIQUE INDEX uq_rp_promotion_active_order_reservation ON public.rp_promotion_target_reservation USING btree (order_id) WHERE ((reservation_status)::text = 'ACTIVE'::text)
- `uq_rp_promotion_active_target_reservation`: CREATE UNIQUE INDEX uq_rp_promotion_active_target_reservation ON public.rp_promotion_target_reservation USING btree (target_post_id) WHERE ((reservation_status)::text = 'ACTIVE'::text)

## sanctioned_scale_group_allowed_combinations

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('sanctioned_scale_group_allowed_combinations_id_seq'::regclass) |
| group_id | bigint | NO |  |
| designation_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `sanctioned_scale_group_allowed_combinations_designation_id_fkey`: FOREIGN KEY (designation_id) REFERENCES designations(id)
- `sanctioned_scale_group_allowed_combinations_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `sanctioned_scale_group_allowed_combinations_group_id_fkey`: FOREIGN KEY (group_id) REFERENCES sanctioned_scale_groups(id)
- `sanctioned_scale_group_allowed_combinations_pkey`: PRIMARY KEY (id)
- `uq_ssg_combination`: UNIQUE (group_id, designation_id, grade_scale_id)

Indexes:

- `ix_ssg_combinations_group`: CREATE INDEX ix_ssg_combinations_group ON public.sanctioned_scale_group_allowed_combinations USING btree (group_id)
- `sanctioned_scale_group_allowed_combinations_pkey`: CREATE UNIQUE INDEX sanctioned_scale_group_allowed_combinations_pkey ON public.sanctioned_scale_group_allowed_combinations USING btree (id)
- `uq_ssg_combination`: CREATE UNIQUE INDEX uq_ssg_combination ON public.sanctioned_scale_group_allowed_combinations USING btree (group_id, designation_id, grade_scale_id)

## sanctioned_scale_group_as_of

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('sanctioned_scale_group_as_of_id_seq'::regclass) |
| group_id | bigint | NO |  |
| effective_start_date | date | NO |  |
| effective_end_date | date | YES |  |
| sanctioned_count | integer | NO |  |
| source_request_id | bigint | NO |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_ssg_as_of_dates`: CHECK (((effective_end_date IS NULL) OR (effective_end_date >= effective_start_date)))
- `sanctioned_scale_group_as_of_group_id_fkey`: FOREIGN KEY (group_id) REFERENCES sanctioned_scale_groups(id)
- `sanctioned_scale_group_as_of_pkey`: PRIMARY KEY (id)
- `sanctioned_scale_group_as_of_sanctioned_count_check`: CHECK ((sanctioned_count >= 0))
- `sanctioned_scale_group_as_of_source_request_id_fkey`: FOREIGN KEY (source_request_id) REFERENCES sanctioned_scale_group_requests(id)
- `uq_ssg_as_of_start`: UNIQUE (group_id, effective_start_date)

Indexes:

- `ix_ssg_as_of_lookup`: CREATE INDEX ix_ssg_as_of_lookup ON public.sanctioned_scale_group_as_of USING btree (group_id, effective_start_date, effective_end_date)
- `sanctioned_scale_group_as_of_pkey`: CREATE UNIQUE INDEX sanctioned_scale_group_as_of_pkey ON public.sanctioned_scale_group_as_of USING btree (id)
- `uq_ssg_as_of_start`: CREATE UNIQUE INDEX uq_ssg_as_of_start ON public.sanctioned_scale_group_as_of USING btree (group_id, effective_start_date)

## sanctioned_scale_group_grade_scales

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('sanctioned_scale_group_grade_scales_id_seq'::regclass) |
| group_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `sanctioned_scale_group_grade_scales_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `sanctioned_scale_group_grade_scales_group_id_fkey`: FOREIGN KEY (group_id) REFERENCES sanctioned_scale_groups(id)
- `sanctioned_scale_group_grade_scales_pkey`: PRIMARY KEY (id)
- `uq_ssg_grade_scale`: UNIQUE (group_id, grade_scale_id)

Indexes:

- `ix_ssg_grade_scales_group`: CREATE INDEX ix_ssg_grade_scales_group ON public.sanctioned_scale_group_grade_scales USING btree (group_id)
- `sanctioned_scale_group_grade_scales_pkey`: CREATE UNIQUE INDEX sanctioned_scale_group_grade_scales_pkey ON public.sanctioned_scale_group_grade_scales USING btree (id)
- `uq_ssg_grade_scale`: CREATE UNIQUE INDEX uq_ssg_grade_scale ON public.sanctioned_scale_group_grade_scales USING btree (group_id, grade_scale_id)

## sanctioned_scale_group_request_combinations

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('sanctioned_scale_group_request_combinations_id_seq'::regclass) |
| request_id | bigint | NO |  |
| designation_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `sanctioned_scale_group_request_combinations_designation_id_fkey`: FOREIGN KEY (designation_id) REFERENCES designations(id)
- `sanctioned_scale_group_request_combinations_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `sanctioned_scale_group_request_combinations_pkey`: PRIMARY KEY (id)
- `sanctioned_scale_group_request_combinations_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES sanctioned_scale_group_requests(id)
- `uq_ssg_req_combination`: UNIQUE (request_id, designation_id, grade_scale_id)

Indexes:

- `ix_ssg_req_combos_request`: CREATE INDEX ix_ssg_req_combos_request ON public.sanctioned_scale_group_request_combinations USING btree (request_id)
- `sanctioned_scale_group_request_combinations_pkey`: CREATE UNIQUE INDEX sanctioned_scale_group_request_combinations_pkey ON public.sanctioned_scale_group_request_combinations USING btree (id)
- `uq_ssg_req_combination`: CREATE UNIQUE INDEX uq_ssg_req_combination ON public.sanctioned_scale_group_request_combinations USING btree (request_id, designation_id, grade_scale_id)

## sanctioned_scale_group_request_grade_scales

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| request_id | bigint | NO |  |
| grade_scale_id | bigint | NO |  |

Constraints:

- `sanctioned_scale_group_request_grade_scales_grade_scale_id_fkey`: FOREIGN KEY (grade_scale_id) REFERENCES grade_scale_master(id)
- `sanctioned_scale_group_request_grade_scales_pkey`: PRIMARY KEY (request_id, grade_scale_id)
- `sanctioned_scale_group_request_grade_scales_request_id_fkey`: FOREIGN KEY (request_id) REFERENCES sanctioned_scale_group_requests(id)

Indexes:

- `sanctioned_scale_group_request_grade_scales_pkey`: CREATE UNIQUE INDEX sanctioned_scale_group_request_grade_scales_pkey ON public.sanctioned_scale_group_request_grade_scales USING btree (request_id, grade_scale_id)

## sanctioned_scale_group_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('sanctioned_scale_group_requests_id_seq'::regclass) |
| request_number | character varying(30) | NO |  |
| request_type | character varying(20) | NO |  |
| target_group_id | bigint | YES |  |
| proposed_group_code | character varying(30) | YES |  |
| proposed_title | character varying(200) | YES |  |
| proposed_cadre | character varying(20) | YES |  |
| proposed_department_id | bigint | YES |  |
| proposed_ro_id | bigint | YES |  |
| proposed_dpc_id | bigint | YES |  |
| proposed_sanctioned_number | integer | YES |  |
| proposed_effective_from | date | YES |  |
| proposed_source_reference | character varying(200) | YES |  |
| proposed_remarks | text | YES |  |
| status | character varying(12) | NO | 'SUBMITTED'::character varying |
| submitted_by | character varying(100) | YES |  |
| submitted_at | timestamp with time zone | YES |  |
| reviewed_by | character varying(100) | YES |  |
| reviewed_at | timestamp with time zone | YES |  |
| review_remarks | text | YES |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_ssg_req_count`: CHECK (((proposed_sanctioned_number IS NULL) OR (proposed_sanctioned_number >= 0)))
- `ck_ssg_req_no_self_approval`: CHECK (((submitted_by IS NULL) OR (reviewed_by IS NULL) OR ((submitted_by)::text <> (reviewed_by)::text)))
- `ck_ssg_req_status`: CHECK (((status)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'RETURNED'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying])::text[])))
- `ck_ssg_req_type`: CHECK (((request_type)::text = ANY ((ARRAY['CREATE_GROUP'::character varying, 'AMEND_GROUP'::character varying, 'ACTIVATE_GROUP'::character varying, 'DEACTIVATE_GROUP'::character varying])::text[])))
- `sanctioned_scale_group_requests_pkey`: PRIMARY KEY (id)
- `sanctioned_scale_group_requests_proposed_department_id_fkey`: FOREIGN KEY (proposed_department_id) REFERENCES departments(id)
- `sanctioned_scale_group_requests_proposed_dpc_id_fkey`: FOREIGN KEY (proposed_dpc_id) REFERENCES dpc_master(id)
- `sanctioned_scale_group_requests_proposed_ro_id_fkey`: FOREIGN KEY (proposed_ro_id) REFERENCES ro_master(id)
- `sanctioned_scale_group_requests_target_group_id_fkey`: FOREIGN KEY (target_group_id) REFERENCES sanctioned_scale_groups(id)
- `uq_ssg_req_number`: UNIQUE (request_number)

Indexes:

- `ix_ssg_req_status`: CREATE INDEX ix_ssg_req_status ON public.sanctioned_scale_group_requests USING btree (status)
- `ix_ssg_req_submitted_by`: CREATE INDEX ix_ssg_req_submitted_by ON public.sanctioned_scale_group_requests USING btree (submitted_by)
- `ix_ssg_req_target_group`: CREATE INDEX ix_ssg_req_target_group ON public.sanctioned_scale_group_requests USING btree (target_group_id)
- `sanctioned_scale_group_requests_pkey`: CREATE UNIQUE INDEX sanctioned_scale_group_requests_pkey ON public.sanctioned_scale_group_requests USING btree (id)
- `uq_ssg_req_number`: CREATE UNIQUE INDEX uq_ssg_req_number ON public.sanctioned_scale_group_requests USING btree (request_number)
- `uq_ssg_req_one_active_per_group`: CREATE UNIQUE INDEX uq_ssg_req_one_active_per_group ON public.sanctioned_scale_group_requests USING btree (target_group_id) WHERE ((target_group_id IS NOT NULL) AND ((status)::text = 'SUBMITTED'::text))

## sanctioned_scale_groups

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('sanctioned_scale_groups_id_seq'::regclass) |
| group_code | character varying(30) | NO |  |
| title | character varying(200) | NO |  |
| cadre | character varying(20) | NO |  |
| department_id | bigint | YES |  |
| ro_id | bigint | YES |  |
| dpc_id | bigint | YES |  |
| sanctioned_number | integer | NO |  |
| effective_from | date | NO |  |
| source_reference | character varying(200) | NO |  |
| remarks | text | YES |  |
| status | character varying(10) | NO | 'ACTIVE'::character varying |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| deleted_at | timestamp with time zone | YES |  |

Constraints:

- `ck_sanctioned_group_cadre`: CHECK (((cadre)::text = ANY ((ARRAY['BOARD'::character varying, 'EXECUTIVE'::character varying, 'STAFF'::character varying])::text[])))
- `ck_sanctioned_group_count`: CHECK ((sanctioned_number >= 0))
- `ck_sanctioned_group_scope`: CHECK ((((
- `ck_sanctioned_group_status`: CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'INACTIVE'::character varying])::text[])))
- `sanctioned_scale_groups_department_id_fkey`: FOREIGN KEY (department_id) REFERENCES departments(id)
- `sanctioned_scale_groups_dpc_id_fkey`: FOREIGN KEY (dpc_id) REFERENCES dpc_master(id)
- `sanctioned_scale_groups_pkey`: PRIMARY KEY (id)
- `sanctioned_scale_groups_ro_id_fkey`: FOREIGN KEY (ro_id) REFERENCES ro_master(id)
- `uq_sanctioned_group_code`: UNIQUE (group_code)

Indexes:

- `ix_sanctioned_groups_cadre`: CREATE INDEX ix_sanctioned_groups_cadre ON public.sanctioned_scale_groups USING btree (cadre)
- `ix_sanctioned_groups_dept`: CREATE INDEX ix_sanctioned_groups_dept ON public.sanctioned_scale_groups USING btree (department_id)
- `ix_sanctioned_groups_dpc`: CREATE INDEX ix_sanctioned_groups_dpc ON public.sanctioned_scale_groups USING btree (dpc_id)
- `ix_sanctioned_groups_ro`: CREATE INDEX ix_sanctioned_groups_ro ON public.sanctioned_scale_groups USING btree (ro_id)
- `ix_sanctioned_groups_status`: CREATE INDEX ix_sanctioned_groups_status ON public.sanctioned_scale_groups USING btree (status)
- `sanctioned_scale_groups_pkey`: CREATE UNIQUE INDEX sanctioned_scale_groups_pkey ON public.sanctioned_scale_groups USING btree (id)
- `uq_sanctioned_group_code`: CREATE UNIQUE INDEX uq_sanctioned_group_code ON public.sanctioned_scale_groups USING btree (group_code)

## seniority_draft_entries

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('seniority_draft_entries_id_seq'::regclass) |
| register_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| seniority_rank | integer | NO |  |
| appointment_type | character varying(30) | NO |  |
| regular_appointment_date | date | NO |  |
| selection_order_reference | character varying(300) | YES |  |
| select_list_reference | character varying(300) | YES |  |
| feeder_seniority_rank | integer | YES |  |
| eligibility_status | character varying(20) | NO | 'ELIGIBLE'::character varying |
| exclusion_reason | character varying(200) | YES |  |
| remarks | text | YES |  |
| created_by | character varying(100) | NO |  |
| updated_by | character varying(100) | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_seniority_draft_appointment_type`: CHECK (((appointment_type)::text = ANY ((ARRAY['DIRECT_RECRUITMENT'::character varying, 'PROMOTION'::character varying])::text[])))
- `ck_seniority_draft_eligibility`: CHECK (((eligibility_status)::text = ANY ((ARRAY['ELIGIBLE'::character varying, 'EXCLUDED'::character varying])::text[])))
- `seniority_draft_entries_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `seniority_draft_entries_pkey`: PRIMARY KEY (id)
- `seniority_draft_entries_register_id_employee_id_key`: UNIQUE (register_id, employee_id)
- `seniority_draft_entries_register_id_fkey`: FOREIGN KEY (register_id) REFERENCES seniority_registers(id)
- `seniority_draft_entries_register_id_seniority_rank_key`: UNIQUE (register_id, seniority_rank)

Indexes:

- `ix_seniority_draft_entries_register`: CREATE INDEX ix_seniority_draft_entries_register ON public.seniority_draft_entries USING btree (register_id, seniority_rank)
- `seniority_draft_entries_pkey`: CREATE UNIQUE INDEX seniority_draft_entries_pkey ON public.seniority_draft_entries USING btree (id)
- `seniority_draft_entries_register_id_employee_id_key`: CREATE UNIQUE INDEX seniority_draft_entries_register_id_employee_id_key ON public.seniority_draft_entries USING btree (register_id, employee_id)
- `seniority_draft_entries_register_id_seniority_rank_key`: CREATE UNIQUE INDEX seniority_draft_entries_register_id_seniority_rank_key ON public.seniority_draft_entries USING btree (register_id, seniority_rank)

## seniority_register_audit

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('seniority_register_audit_id_seq'::regclass) |
| register_id | bigint | NO |  |
| version_id | uuid | YES |  |
| action | character varying(60) | NO |  |
| actor | character varying(100) | NO |  |
| actor_role | character varying(80) | NO |  |
| occurred_at | timestamp with time zone | NO | now() |
| before_snapshot | text | NO | '{}'::text |
| after_snapshot | text | NO | '{}'::text |
| remarks | text | YES |  |
| order_reference | character varying(300) | YES |  |

Constraints:

- `seniority_register_audit_pkey`: PRIMARY KEY (id)
- `seniority_register_audit_register_id_fkey`: FOREIGN KEY (register_id) REFERENCES seniority_registers(id)
- `seniority_register_audit_version_id_fkey`: FOREIGN KEY (version_id) REFERENCES seniority_register_versions(id)

Indexes:

- `ix_seniority_audit_register_timeline`: CREATE INDEX ix_seniority_audit_register_timeline ON public.seniority_register_audit USING btree (register_id, occurred_at)
- `seniority_register_audit_pkey`: CREATE UNIQUE INDEX seniority_register_audit_pkey ON public.seniority_register_audit USING btree (id)

## seniority_register_extensions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('seniority_register_extensions_id_seq'::regclass) |
| register_id | bigint | NO |  |
| old_deadline | timestamp with time zone | NO |  |
| new_deadline | timestamp with time zone | NO |  |
| authorized_by | character varying(100) | NO |  |
| authorized_by_role | character varying(80) | NO |  |
| authorized_at | timestamp with time zone | NO | now() |
| reason | text | NO |  |
| order_reference | character varying(300) | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `seniority_register_extensions_pkey`: PRIMARY KEY (id)
- `seniority_register_extensions_register_id_fkey`: FOREIGN KEY (register_id) REFERENCES seniority_registers(id)

Indexes:

- `ix_seniority_extensions_register`: CREATE INDEX ix_seniority_extensions_register ON public.seniority_register_extensions USING btree (register_id)
- `seniority_register_extensions_pkey`: CREATE UNIQUE INDEX seniority_register_extensions_pkey ON public.seniority_register_extensions USING btree (id)

## seniority_register_versions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | uuid | NO | gen_random_uuid() |
| register_id | bigint | NO |  |
| version_type | character varying(20) | NO |  |
| version_number | integer | NO |  |
| order_reference | character varying(300) | YES |  |
| predecessor_id | uuid | YES |  |
| published_by | character varying(100) | NO |  |
| published_by_role | character varying(80) | NO |  |
| published_at | timestamp with time zone | NO | now() |
| snapshot_hash | character varying(128) | YES |  |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_seniority_version_type`: CHECK (((version_type)::text = ANY ((ARRAY['PROVISIONAL'::character varying, 'FINAL'::character varying])::text[])))
- `seniority_register_versions_pkey`: PRIMARY KEY (id)
- `seniority_register_versions_predecessor_id_fkey`: FOREIGN KEY (predecessor_id) REFERENCES seniority_register_versions(id)
- `seniority_register_versions_register_id_fkey`: FOREIGN KEY (register_id) REFERENCES seniority_registers(id)

Indexes:

- `ix_seniority_version_register`: CREATE INDEX ix_seniority_version_register ON public.seniority_register_versions USING btree (register_id)
- `seniority_register_versions_pkey`: CREATE UNIQUE INDEX seniority_register_versions_pkey ON public.seniority_register_versions USING btree (id)
- `uq_seniority_register_version_number`: CREATE UNIQUE INDEX uq_seniority_register_version_number ON public.seniority_register_versions USING btree (register_id, version_type, version_number)

## seniority_registers

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('seniority_registers_id_seq'::regclass) |
| unit_code | character varying(60) | NO |  |
| cadre_code | character varying(50) | NO |  |
| grade_code | character varying(50) | YES |  |
| description | character varying(300) | NO |  |
| separation_rule_reference | character varying(300) | YES |  |
| representation_period_days | integer | YES |  |
| extension_authority_role | character varying(80) | YES |  |
| status | character varying(40) | NO | 'DRAFT'::character varying |
| representation_deadline | timestamp with time zone | YES |  |
| provisional_version_id | uuid | YES |  |
| final_version_id | uuid | YES |  |
| prepared_by | character varying(100) | YES |  |
| prepared_by_role | character varying(80) | YES |  |
| provisional_published_by | character varying(100) | YES |  |
| provisional_published_by_role | character varying(80) | YES |  |
| provisional_published_at | timestamp with time zone | YES |  |
| approved_by | character varying(100) | YES |  |
| approved_by_role | character varying(80) | YES |  |
| approved_at | timestamp with time zone | YES |  |
| final_published_by | character varying(100) | YES |  |
| final_published_by_role | character varying(80) | YES |  |
| final_published_at | timestamp with time zone | YES |  |
| created_by | character varying(100) | NO |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_seniority_register_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PROVISIONAL_PUBLISHED'::character varying, 'REPRESENTATIONS_CLOSED'::character varying, 'APPROVED'::character varying, 'FINAL_PUBLISHED'::character varying, 'SUPERSEDED'::character varying])::text[])))
- `seniority_registers_final_version_id_fkey`: FOREIGN KEY (final_version_id) REFERENCES seniority_register_versions(id) DEFERRABLE INITIALLY DEFERRED
- `seniority_registers_pkey`: PRIMARY KEY (id)
- `seniority_registers_provisional_version_id_fkey`: FOREIGN KEY (provisional_version_id) REFERENCES seniority_register_versions(id) DEFERRABLE INITIALLY DEFERRED
- `seniority_registers_unit_code_key`: UNIQUE (unit_code)

Indexes:

- `ix_seniority_register_cadre`: CREATE INDEX ix_seniority_register_cadre ON public.seniority_registers USING btree (cadre_code)
- `ix_seniority_register_status`: CREATE INDEX ix_seniority_register_status ON public.seniority_registers USING btree (status)
- `seniority_registers_pkey`: CREATE UNIQUE INDEX seniority_registers_pkey ON public.seniority_registers USING btree (id)
- `seniority_registers_unit_code_key`: CREATE UNIQUE INDEX seniority_registers_unit_code_key ON public.seniority_registers USING btree (unit_code)

## seniority_representations

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('seniority_representations_id_seq'::regclass) |
| version_id | uuid | NO |  |
| version_entry_id | bigint | NO |  |
| employee_id | bigint | NO |  |
| claim | text | NO |  |
| status | character varying(20) | NO | 'SUBMITTED'::character varying |
| decided_by | character varying(100) | YES |  |
| decided_by_role | character varying(80) | YES |  |
| decided_at | timestamp with time zone | YES |  |
| decision_remarks | text | YES |  |
| corrected_entry_json | jsonb | YES |  |
| submitted_at | timestamp with time zone | NO | now() |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_seniority_representation_status`: CHECK (((status)::text = ANY ((ARRAY['SUBMITTED'::character varying, 'ACCEPTED'::character varying, 'REJECTED'::character varying, 'RETURNED'::character varying])::text[])))
- `seniority_representations_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `seniority_representations_pkey`: PRIMARY KEY (id)
- `seniority_representations_version_entry_id_fkey`: FOREIGN KEY (version_entry_id) REFERENCES seniority_version_entries(id)
- `seniority_representations_version_id_employee_id_key`: UNIQUE (version_id, employee_id)
- `seniority_representations_version_id_fkey`: FOREIGN KEY (version_id) REFERENCES seniority_register_versions(id)

Indexes:

- `ix_seniority_representations_version`: CREATE INDEX ix_seniority_representations_version ON public.seniority_representations USING btree (version_id, status)
- `seniority_representations_pkey`: CREATE UNIQUE INDEX seniority_representations_pkey ON public.seniority_representations USING btree (id)
- `seniority_representations_version_id_employee_id_key`: CREATE UNIQUE INDEX seniority_representations_version_id_employee_id_key ON public.seniority_representations USING btree (version_id, employee_id)

## seniority_version_entries

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('seniority_version_entries_id_seq'::regclass) |
| version_id | uuid | NO |  |
| employee_id | bigint | NO |  |
| seniority_rank | integer | NO |  |
| appointment_type | character varying(30) | NO |  |
| regular_appointment_date | date | NO |  |
| selection_order_reference | character varying(300) | YES |  |
| select_list_reference | character varying(300) | YES |  |
| feeder_seniority_rank | integer | YES |  |
| eligibility_status | character varying(20) | NO | 'ELIGIBLE'::character varying |
| exclusion_reason | character varying(200) | YES |  |
| remarks | text | YES |  |
| snapshot_json | jsonb | NO | '{}'::jsonb |
| created_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_seniority_version_entry_eligibility`: CHECK (((eligibility_status)::text = ANY ((ARRAY['ELIGIBLE'::character varying, 'EXCLUDED'::character varying])::text[])))
- `ck_seniority_version_entry_type`: CHECK (((appointment_type)::text = ANY ((ARRAY['DIRECT_RECRUITMENT'::character varying, 'PROMOTION'::character varying])::text[])))
- `seniority_version_entries_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `seniority_version_entries_pkey`: PRIMARY KEY (id)
- `seniority_version_entries_version_id_employee_id_key`: UNIQUE (version_id, employee_id)
- `seniority_version_entries_version_id_fkey`: FOREIGN KEY (version_id) REFERENCES seniority_register_versions(id)
- `seniority_version_entries_version_id_seniority_rank_key`: UNIQUE (version_id, seniority_rank)

Indexes:

- `ix_seniority_version_entries_employee`: CREATE INDEX ix_seniority_version_entries_employee ON public.seniority_version_entries USING btree (employee_id)
- `ix_seniority_version_entries_version`: CREATE INDEX ix_seniority_version_entries_version ON public.seniority_version_entries USING btree (version_id, seniority_rank)
- `seniority_version_entries_pkey`: CREATE UNIQUE INDEX seniority_version_entries_pkey ON public.seniority_version_entries USING btree (id)
- `seniority_version_entries_version_id_employee_id_key`: CREATE UNIQUE INDEX seniority_version_entries_version_id_employee_id_key ON public.seniority_version_entries USING btree (version_id, employee_id)
- `seniority_version_entries_version_id_seniority_rank_key`: CREATE UNIQUE INDEX seniority_version_entries_version_id_seniority_rank_key ON public.seniority_version_entries USING btree (version_id, seniority_rank)

## user_role_assignments

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('user_role_assignments_id_seq'::regclass) |
| user_id | bigint | NO |  |
| role_code | character varying(40) | NO |  |
| scope_type | character varying(20) | NO |  |
| scope_value | bigint | YES |  |
| assigned_by | bigint | YES |  |
| assigned_at | timestamp with time zone | NO | now() |
| revoked_by | bigint | YES |  |
| revoked_at | timestamp with time zone | YES |  |
| reason | character varying(500) | YES |  |

Constraints:

- `ck_user_role_assignments_scope_type`: CHECK (((scope_type)::text = ANY ((ARRAY['SELF'::character varying, 'OFFICE'::character varying, 'REGION'::character varying, 'HO'::character varying, 'ALL_JCI'::character varying])::text[])))
- `ck_user_role_assignments_scope_value`: CHECK (((((scope_type)::text = 'OFFICE'::text) AND (scope_value IS NOT NULL)) OR (((scope_type)::text <> 'OFFICE'::text) AND (scope_value IS NULL))))
- `user_role_assignments_assigned_by_fkey`: FOREIGN KEY (assigned_by) REFERENCES application_users(id)
- `user_role_assignments_pkey`: PRIMARY KEY (id)
- `user_role_assignments_revoked_by_fkey`: FOREIGN KEY (revoked_by) REFERENCES application_users(id)
- `user_role_assignments_role_code_fkey`: FOREIGN KEY (role_code) REFERENCES roles(code)
- `user_role_assignments_user_id_fkey`: FOREIGN KEY (user_id) REFERENCES application_users(id)

Indexes:

- `idx_user_role_assignments_user`: CREATE INDEX idx_user_role_assignments_user ON public.user_role_assignments USING btree (user_id)
- `ix_user_role_assignments_active_scope`: CREATE INDEX ix_user_role_assignments_active_scope ON public.user_role_assignments USING btree (role_code, scope_type, scope_value) WHERE (revoked_at IS NULL)
- `uq_user_role_assignments_active`: CREATE UNIQUE INDEX uq_user_role_assignments_active ON public.user_role_assignments USING btree (user_id, role_code, scope_type, COALESCE(scope_value, ('-1'::integer)::bigint)) WHERE (revoked_at IS NULL)
- `user_role_assignments_pkey`: CREATE UNIQUE INDEX user_role_assignments_pkey ON public.user_role_assignments USING btree (id)

## workforce_planning_exception_audit

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('workforce_planning_exception_audit_id_seq'::regclass) |
| exception_id | bigint | NO |  |
| action | character varying(30) | NO |  |
| actor | character varying(100) | NO |  |
| actor_role | character varying(100) | NO |  |
| occurred_at | timestamp with time zone | NO | now() |
| before_snapshot | text | NO |  |
| after_snapshot | text | NO |  |

Constraints:

- `workforce_planning_exception_audit_exception_id_fkey`: FOREIGN KEY (exception_id) REFERENCES workforce_planning_exceptions(id)
- `workforce_planning_exception_audit_pkey`: PRIMARY KEY (id)

Indexes:

- `ix_workforce_planning_exception_audit_timeline`: CREATE INDEX ix_workforce_planning_exception_audit_timeline ON public.workforce_planning_exception_audit USING btree (exception_id, occurred_at)
- `workforce_planning_exception_audit_pkey`: CREATE UNIQUE INDEX workforce_planning_exception_audit_pkey ON public.workforce_planning_exception_audit USING btree (id)

## workforce_planning_exceptions

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('workforce_planning_exceptions_id_seq'::regclass) |
| reference | character varying(40) | NO |  |
| finding_reference | character varying(200) | NO |  |
| reason | character varying(1000) | NO |  |
| evidence_reference | character varying(500) | NO |  |
| status | character varying(20) | NO | 'DRAFT'::character varying |
| created_by | character varying(100) | NO |  |
| submitted_by | character varying(100) | YES |  |
| decided_by | character varying(100) | YES |  |
| decision_remarks | character varying(1000) | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |
| version | bigint | NO | 0 |

Constraints:

- `ck_workforce_planning_exception_independent`: CHECK (((submitted_by IS NULL) OR (decided_by IS NULL) OR ((submitted_by)::text <> (decided_by)::text)))
- `ck_workforce_planning_exception_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'RETURNED'::character varying, 'REJECTED'::character varying])::text[])))
- `workforce_planning_exceptions_pkey`: PRIMARY KEY (id)
- `workforce_planning_exceptions_reference_key`: UNIQUE (reference)

Indexes:

- `workforce_planning_exceptions_pkey`: CREATE UNIQUE INDEX workforce_planning_exceptions_pkey ON public.workforce_planning_exceptions USING btree (id)
- `workforce_planning_exceptions_reference_key`: CREATE UNIQUE INDEX workforce_planning_exceptions_reference_key ON public.workforce_planning_exceptions USING btree (reference)

## workforce_separation_audit

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('workforce_separation_audit_id_seq'::regclass) |
| separation_request_id | bigint | NO |  |
| action | character varying(30) | NO |  |
| actor | character varying(100) | NO |  |
| actor_role | character varying(100) | NO | 'DB_RESOLVED'::character varying |
| occurred_at | timestamp with time zone | NO | now() |
| reason | character varying(30) | NO |  |
| effective_date | date | NO |  |
| evidence_reference | character varying(500) | NO |  |
| correlation_key | character varying(100) | NO |  |
| employee_id | bigint | NO |  |
| post_id | bigint | NO |  |
| before_snapshot | text | YES |  |
| after_snapshot | text | YES |  |

Constraints:

- `workforce_separation_audit_pkey`: PRIMARY KEY (id)
- `workforce_separation_audit_separation_request_id_fkey`: FOREIGN KEY (separation_request_id) REFERENCES workforce_separation_requests(id)

Indexes:

- `ix_wsa_request`: CREATE INDEX ix_wsa_request ON public.workforce_separation_audit USING btree (separation_request_id, occurred_at)
- `workforce_separation_audit_pkey`: CREATE UNIQUE INDEX workforce_separation_audit_pkey ON public.workforce_separation_audit USING btree (id)

## workforce_separation_requests

| Column | SQL type | Nullable | Default |
|---|---|---|---|
| id | bigint | NO | nextval('workforce_separation_requests_id_seq'::regclass) |
| request_number | character varying(40) | NO |  |
| employee_id | bigint | NO |  |
| substantive_post_id | bigint | NO |  |
| reason | character varying(30) | NO |  |
| effective_date | date | NO |  |
| evidence_reference | character varying(500) | NO |  |
| status | character varying(20) | NO | 'DRAFT'::character varying |
| submitted_by | character varying(100) | YES |  |
| approved_by | character varying(100) | YES |  |
| movement_request_id | bigint | YES |  |
| correlation_key | character varying(100) | NO |  |
| version | bigint | NO | 0 |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

Constraints:

- `ck_wsr_maker_checker`: CHECK (((submitted_by IS NULL) OR (approved_by IS NULL) OR ((submitted_by)::text <> (approved_by)::text)))
- `ck_wsr_reason`: CHECK (((reason)::text = ANY ((ARRAY['RETIREMENT'::character varying, 'RESIGNATION'::character varying, 'TERMINATION'::character varying, 'DEATH'::character varying, 'DEPUTATION_OUT'::character varying])::text[])))
- `ck_wsr_status`: CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'SUBMITTED'::character varying, 'APPROVED'::character varying, 'EFFECTIVE'::character varying, 'COMPLETED'::character varying, 'REJECTED'::character varying, 'WITHDRAWN'::character varying, 'CANCELLED'::character varying])::text[])))
- `workforce_separation_requests_correlation_key_key`: UNIQUE (correlation_key)
- `workforce_separation_requests_employee_id_fkey`: FOREIGN KEY (employee_id) REFERENCES employees(id)
- `workforce_separation_requests_movement_request_id_fkey`: FOREIGN KEY (movement_request_id) REFERENCES post_movement_requests(id)
- `workforce_separation_requests_pkey`: PRIMARY KEY (id)
- `workforce_separation_requests_request_number_key`: UNIQUE (request_number)
- `workforce_separation_requests_substantive_post_id_fkey`: FOREIGN KEY (substantive_post_id) REFERENCES post_master(id)

Indexes:

- `ix_wsr_employee`: CREATE INDEX ix_wsr_employee ON public.workforce_separation_requests USING btree (employee_id, status)
- `workforce_separation_requests_correlation_key_key`: CREATE UNIQUE INDEX workforce_separation_requests_correlation_key_key ON public.workforce_separation_requests USING btree (correlation_key)
- `workforce_separation_requests_pkey`: CREATE UNIQUE INDEX workforce_separation_requests_pkey ON public.workforce_separation_requests USING btree (id)
- `workforce_separation_requests_request_number_key`: CREATE UNIQUE INDEX workforce_separation_requests_request_number_key ON public.workforce_separation_requests USING btree (request_number)

## Reporting views

### v_post_establishment_summary

```sql
 SELECT rm.roster_category,
```

### count(pm.id) AS sanctioned

```sql

```

### count(pm.id) FILTER (WHERE ((pm.vacancy_status)::text = 'OCCUPIED'::text)) AS occupied

```sql

```

### count(pm.id) FILTER (WHERE ((pm.vacancy_status)::text = 'VACANT'::text)) AS assignable_vacant

```sql

```

### count(pm.id) FILTER (WHERE ((pm.vacancy_status)::text = 'FROZEN'::text)) AS frozen

```sql

```

### count(pm.id) FILTER (WHERE ((pm.vacancy_status)::text = 'ABOLISHED'::text)) AS abolished

```sql

```

### FROM (post_master pm

```sql

```

### JOIN post_roster_mappings rm ON ((rm.post_id = pm.id)))

```sql

```

### WHERE ((pm.deleted_at IS NULL) AND (rm.effective_to IS NULL) AND (rm.deleted_at IS NULL))

```sql

```

### GROUP BY rm.roster_category;"

```sql

```

### v_post_group_capacity_diagnostics

```sql
 SELECT g.id AS group_id,
```

### g.group_code

```sql

```

### g.title

```sql

```

### g.cadre

```sql

```

### g.sanctioned_number AS sanctioned_count

```sql

```

### count(pm.id) FILTER (WHERE (pm.deleted_at IS NULL)) AS seats_active

```sql

```

### count(pm.id) FILTER (WHERE ((pm.deleted_at IS NULL) AND ((pm.vacancy_status)::text = 'OCCUPIED'::text))) AS seats_occupied

```sql

```

### count(pm.id) FILTER (WHERE ((pm.deleted_at IS NULL) AND ((pm.vacancy_status)::text = 'VACANT'::text))) AS seats_vacant

```sql

```

### GREATEST((0)::bigint

```sql
(g.sanctioned_number - count(pm.id) FILTER (WHERE (pm.deleted_at IS NULL)))) AS capacity_remaining
```

### CASE

```sql

```

### WHEN (count(pm.id) FILTER (WHERE (pm.deleted_at IS NULL)) > g.sanctioned_number) THEN true

```sql

```

### ELSE false

```sql

```

### END AS capacity_breach

```sql

```

### FROM ((sanctioned_scale_groups g

```sql

```

### LEFT JOIN ( SELECT DISTINCT ON (a.post_id) a.post_id

```sql

```

### a.group_id

```sql

```

### FROM post_scale_group_assignments a

```sql

```

### WHERE ((a.effective_date <= CURRENT_DATE) AND ((a.effective_end_date IS NULL) OR (a.effective_end_date >= CURRENT_DATE)))

```sql

```

### ORDER BY a.post_id

```sql
a.effective_date DESC) cur ON ((cur.group_id = g.id)))
```

### LEFT JOIN post_master pm ON ((pm.id = cur.post_id)))

```sql

```

### GROUP BY g.id

```sql
g.group_code
```

### v_post_roster_current

```sql
 SELECT pm.id AS post_id,
```

### pm.post_code

```sql

```

### pm.post_number

```sql

```

### pm.business_post_code

```sql

```

### pm.legacy_post_code

```sql

```

### pm.title AS post_title

```sql

```

### d.name AS department_name

```sql

```

### desig.title AS designation_name

```sql

```

### pm.vacancy_status

```sql

```

### rm.id AS mapping_id

```sql

```

### rm.roster_category

```sql

```

### rm.roster_point_reference

```sql

```

### rm.liaison_officer_reference

```sql

```

### rm.liaison_officer_employee_id

```sql

```

### rm.verified_on

```sql

```

### rm.effective_from

```sql

```

### rm.source_order_reference

```sql

```

### rm.source_order_date

```sql

```

### rm.approved_by

```sql

```

### rm.approved_at

```sql

```

### FROM (((post_master pm

```sql

```

### JOIN departments d ON ((d.id = pm.department_id)))

```sql

```

### JOIN designations desig ON ((desig.id = pm.designation_id)))

```sql

```

### JOIN post_roster_mappings rm ON ((rm.post_id = pm.id)))

```sql

```

### WHERE ((pm.deleted_at IS NULL) AND (rm.effective_to IS NULL) AND (rm.deleted_at IS NULL));"

```sql

```

### vw_post_current_register

```sql
 SELECT pm.id AS post_id,
```

### pm.post_number

```sql

```

### pm.business_post_code

```sql

```

### pm.legacy_post_code

```sql

```

### pm.title AS post_title

```sql

```

### pm.post_status

```sql

```

### pm.vacancy_status

```sql

```

### pm.is_budgeted

```sql

```

### pm.effective_start_date

```sql

```

### pm.effective_end_date

```sql

```

### pm.sanction_order_reference

```sql

```

### pm.sanction_order_date

```sql

```

### pm.department_id

```sql

```

### d.code AS department_code

```sql

```

### d.name AS department_name

```sql

```

### pm.designation_id

```sql

```

### des.code AS designation_code

```sql

```

### des.title AS designation_title

```sql

```

### pm.ro_id

```sql

```

### ro.ro_code

```sql

```

### ro.ro_name

```sql

```

### pm.dpc_id

```sql

```

### dpc.dpc_code

```sql

```

### dpc.dpc_name

```sql

```

### inc.id AS substantive_incumbency_id

```sql

```

### inc.employee_id AS substantive_employee_id

```sql

```

### e.employee_code AS substantive_employee_code

```sql

```

### e.full_name AS substantive_employee_name

```sql

```

### inc.start_date AS incumbency_start_date

```sql

```

### inc.order_reference AS incumbency_order_reference

```sql

```

### FROM ((((((post_master pm

```sql

```

### JOIN departments d ON ((d.id = pm.department_id)))

```sql

```

### JOIN designations des ON ((des.id = pm.designation_id)))

```sql

```

### LEFT JOIN ro_master ro ON ((ro.id = pm.ro_id)))

```sql

```

### LEFT JOIN dpc_master dpc ON ((dpc.id = pm.dpc_id)))

```sql

```

### LEFT JOIN post_incumbency inc ON (((inc.post_id = pm.id) AND ((inc.assignment_type)::text = 'SUBSTANTIVE'::text) AND (inc.is_active = true) AND (inc.deleted_at IS NULL))))

```sql

```

### LEFT JOIN employees e ON ((e.id = inc.employee_id)))

```sql

```

### WHERE (pm.deleted_at IS NULL);"

```sql

```

### vw_post_vacancy_register

```sql
 SELECT post_id,
```

### post_number

```sql

```

### business_post_code

```sql

```

### legacy_post_code

```sql

```

### post_title

```sql

```

### post_status

```sql

```

### vacancy_status

```sql

```

### is_budgeted

```sql

```

### effective_start_date

```sql

```

### effective_end_date

```sql

```

### sanction_order_reference

```sql

```

### sanction_order_date

```sql

```

### department_id

```sql

```

### department_code

```sql

```

### department_name

```sql

```

### designation_id

```sql

```

### designation_code

```sql

```

### designation_title

```sql

```

### ro_id

```sql

```

### ro_code

```sql

```

### ro_name

```sql

```

### dpc_id

```sql

```

### dpc_code

```sql

```

### dpc_name

```sql

```

### substantive_incumbency_id

```sql

```

### substantive_employee_id

```sql

```

### substantive_employee_code

```sql

```

### substantive_employee_name

```sql

```

### incumbency_start_date

```sql

```

### incumbency_order_reference

```sql

```

### CASE

```sql

```

### WHEN ((post_status)::text = ANY (ARRAY['FROZEN'::text

```sql
'ABOLISHED'::text
```

### WHEN (substantive_employee_id IS NOT NULL) THEN false

```sql

```

### ELSE true

```sql

```

### END AS is_assignable_vacancy

```sql

```

### FROM vw_post_current_register r;"

```sql

```

## Deployed role-to-permission catalogue

These grants are permission catalogue configuration, not proof of an employee active role assignment. Service ownership, actor separation and scope checks still apply.

| Permission | Roles | Definition |
|---|---|---|
| PERSONAL_FILE_CONFIG_VIEW | SYSTEM_ADMIN | View e-Personal File configuration |
| PERSONAL_FILE_DOCUMENT_TYPE_ADMIN | SYSTEM_ADMIN | Administer e-Personal File document types |
| PERSONAL_FILE_RETENTION_ADMIN | SYSTEM_ADMIN | Administer e-Personal File retention policies |
| PERSONAL_FILE_VISIBILITY_ADMIN | SYSTEM_ADMIN | Administer e-Personal File visibility rules |
| PERSONNEL_CHANGE_APPROVE | HR_ADMIN_PERS | Approve or reject a Bank Account/Qualification/Family/Nominee change request (checker) |
| PERSONNEL_CHANGE_PREPARE | HR_MAKER_PERS | Scrutinize a Bank Account/Qualification/Family/Nominee change request (maker) |
| PERSONNEL_CHANGE_VIEW | HR_ADMIN_PERS, HR_MAKER_PERS | View Bank Account/Qualification/Family/Nominee change requests |
| POST_AUDIT_VIEW | AUDITOR, HR_ADMIN | View immutable Post Management audit events and version history. |
| POST_AUTHORITY_APPROVE | HR_ADMIN | Approve, reject, or return a submitted post-based authority configuration or deassignment request. Self-approval is blocked in service logic. |
| POST_AUTHORITY_SUBMIT | HR_ADMIN_PERS | Draft, submit, and withdraw a post-based authority configuration or deassignment request (HR_ADMIN_PERS maker role; does not include approve/reject/return) |
| POST_AUTHORITY_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View post-based authority configurations (HEAD_OF_ORGANISATION, DIRECTOR, HOD, REGIONAL_MANAGER, DPC_MANAGER), their request history, and the current authority resolution (holder derived from post_incumbency) for any configured scope |
| POST_ESTABLISHMENT_APPROVE | HR_ADMIN | Approve or reject a submitted sanctioned-strength request.  Self-approval is blocked in service logic. |
| POST_ESTABLISHMENT_SUBMIT | HR_ADMIN_PERS | Draft and submit a sanctioned-strength request (CREATE_GROUP, AMEND_GROUP, ACTIVATE_GROUP, DEACTIVATE_GROUP).  Does not include approve/reject. |
| POST_ESTABLISHMENT_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View sanctioned scale groups, their grade-scale memberships, allowed designation combinations, and the full sanctioned-strength request history. |
| POST_FREEZE | HR_ADMIN | Approve a FROZEN post status for an approved reconciliation request. |
| POST_MASTER_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View the sanctioned-post catalogue: list, search, incumbency history, and exact lookup by post_number / business_post_code / legacy_post_code |
| POST_MOVEMENT_APPROVE | HR_ADMIN | Approve, reject, cancel, or activate a submitted movement request. Self-approval is blocked in service logic. |
| POST_MOVEMENT_SUBMIT | HR_ADMIN_PERS | Draft, submit, and withdraw a movement request (HR_ADMIN_PERS maker role; does not include approve/reject/cancel) |
| POST_MOVEMENT_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View movement requests, incumbency history, and seat occupancy timeline for sanctioned posts |
| POST_REPORT_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN | View and export Post Management dashboards and compliance reports. |
| POST_REQUEST_APPROVE | HR_ADMIN | Approve or reject Post Management requests as checker/approver. |
| POST_REQUEST_CREATE | HR_ADMIN_PERS | Create Post Management creation, amendment and reconciliation requests. |
| POST_REQUEST_SUBMIT | HR_ADMIN_PERS | Submit a CREATE_POST or IDENTITY_CHANGE request for checker approval (temporary request number allocated; no permanent post_number or business_post_code consumed until approval) |
| POST_REQUEST_VIEW | AUDITOR, HR_ADMIN, HR_ADMIN_PERS | View post creation and identity-change requests and their current status within authorised scope |
| POST_REQUEST_WITHDRAW | HR_ADMIN_PERS | Withdraw a PENDING_APPROVAL post creation or identity-change request that was submitted by the same user |
| POST_ROSTER_APPROVE | HR_ADMIN | Approve or reject a submitted DoPT roster mapping request after verifying Liaison Officer evidence. Self-approval is blocked in service logic. |
| POST_ROSTER_SUBMIT | HR_ADMIN_PERS | Draft, submit, and withdraw a DoPT roster mapping request for a sanctioned seat (HR_ADMIN_PERS maker role; does not include approve/reject) |
| POST_ROSTER_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View the effective-dated DoPT roster register, mapping history, and Liaison Officer verification details for sanctioned posts |
| POST_RP_APPROVE | HR_ADMIN | Approve, reject, or return an R&P rule set request.  Self-approval is blocked in service logic. |
| POST_RP_CASE_APPROVE | HR_ADMIN | Approve and lock R&P panels; self-approval is prohibited. |
| POST_RP_CASE_CREATE | HR_MAKER_PERS | Create and freeze an R&P case; does not permit recording or approval. |
| POST_RP_CASE_RECORD | HR_ADMIN_PERS | Record R&P case proceedings references and non-executive assessments. |
| POST_RP_CASE_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS, HR_MAKER_PERS | View R&P cases, frozen snapshots, proceedings references, and panels. |
| POST_RP_ORDER_APPROVE | HR_ADMIN | Approve or cancel R&P promotion orders. |
| POST_RP_ORDER_CREATE | HR_MAKER_PERS | Create, submit, withdraw R&P promotion orders. |
| POST_RP_ORDER_EXECUTE | HR_ADMIN_PERS | Execute approved R&P promotion orders through POST-07. |
| POST_RP_ORDER_VIEW | AUDITOR, HR_ADMIN, HR_ADMIN_PERS, HR_MAKER_PERS | View R&P promotion orders and execution audit. |
| POST_RP_SUBMIT | HR_ADMIN_PERS | Draft and submit an R&P rule set configuration request (CREATE_RULE, AMEND_RULE, ACTIVATE_RULE, DEACTIVATE_RULE).  Does not include approve/reject. |
| POST_RP_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View R&P promotion rule sets, requests, and read-only path-preview diagnostics. |
| POST_UNFREEZE | HR_ADMIN | Approve clearance and restore an eligible FROZEN post to VACANT or OCCUPIED. |
| POST_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS | View Post Management register and post details within assigned scope. |
| RECRUITMENT_APPOINTMENT_CREATE | HR_ADMIN_PERS | Create and approve recruitment appointments. |
| RECRUITMENT_JOIN_EXECUTE | HR_ADMIN_PERS | Execute approved recruitment joining through POST-07. |
| RECRUITMENT_REQUISITION_APPROVE | HR_ADMIN | Approve, return, reject or cancel recruitment requisitions. |
| RECRUITMENT_REQUISITION_CREATE | HR_MAKER_PERS | Create and submit recruitment requisitions. |
| RECRUITMENT_REQUISITION_VIEW | AUDITOR, HR_ADMIN, HR_ADMIN_PERS, HR_MAKER_PERS | View recruitment requisitions, diagnostics and immutable timeline. |
| SENIORITY_DECIDE_REPRESENTATION | HR_ADMIN_PERS | Decide employee representations and publish final register. |
| SENIORITY_EXTEND | HR_ADMIN_PERS | Extend the representation period deadline. |
| SENIORITY_FINAL_APPROVE | HR_ADMIN | Give independent final approval of a seniority register. |
| SENIORITY_PREPARE | HR_MAKER_PERS | Prepare and edit seniority register draft entries. |
| SENIORITY_PUBLISH_PROVISIONAL | HR_ADMIN_PERS | Publish provisional seniority register snapshot. |
| SENIORITY_VIEW | AUDITOR, CMD, DIRECTOR, HR_ADMIN, HR_ADMIN_PERS, HR_MAKER_PERS | View seniority registers, versions, entries and audit. |
| SERVICE_BOOK_VIEW | HR_ADMIN, HR_ADMIN_PERS, HR_MAKER_PERS | View another employee's Service Book timeline (including Leave-linked entries) within the granted scope |
| WORKFORCE_PLANNING_EXCEPTION_APPROVE | HR_ADMIN | Approve workforce planning exceptions |
| WORKFORCE_PLANNING_EXCEPTION_SUBMIT | HR_ADMIN_PERS | Create and submit workforce planning exceptions |
| WORKFORCE_PLANNING_VIEW | AUDITOR, HR_ADMIN, HR_ADMIN_PERS | View workforce planning |
| WORKFORCE_SEPARATION_APPROVE | HR_ADMIN | Approve and effect workforce separation requests |
| WORKFORCE_SEPARATION_SUBMIT | HR_ADMIN_PERS | Create and submit workforce separation requests |
| WORKFORCE_SEPARATION_VIEW | AUDITOR, HR_ADMIN, HR_ADMIN_PERS | View workforce separation requests and audit |
