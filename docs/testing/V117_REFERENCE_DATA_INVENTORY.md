# B117 baseline - reference data inventory

Rule applied: a table is **seeded** only when its rows are (a) application/structural configuration and (b) already produced by the legacy migrations themselves (so version control is their authority), verified by row-for-row equality with the clean `jcihrms` database (row-text md5 per table, identical). Everything that exists only in the live database (imported or hand-entered) is NOT invented into the baseline; it is marked for business confirmation. Source column = the legacy migration that INSERTs the data.

## Seeded by B117 (21 tables, 435 rows)
| Table | Rows | Purpose | Source / authority | Business confirmation |
|---|---|---|---|---|
| roles / permissions / role_permissions | 18 / 63 / 78 | DB-backed RBAC catalogue (no users, no assignments) | V94, V97, V99, V102-V103, V114-V115 | NO |
| leave_types / leave_type_cadre_eligibility | 9 / 17 | leave type definitions & eligibility | V15-V16, V37 | NO |
| shift_master / office_timing_config | 7 / 1 | attendance shifts / timings (codes referenced by code) | V43-V44, V36 | NO |
| functional_role_master | 13 | HOD, CVO, RM, MD ... (UUIDs are per-install identifiers; business key `role_code`) | V40, V103 | NO |
| grade_scale_master | 15 | grade/hierarchy scales | V48 | NO |
| late_penalty_condonation_policy | 1 | condonation window (3 working days) | V114 | NO |
| loan_type_master | 7 | loan types | V10 | NO |
| jcieccs_loan_product / jcieccs_loan_interest_rate | 2 / 2 | JCIECCS product & rate configuration | V87 | NO |
| salary_head_master / payroll_salary_heads / payroll_statutory_heads / payroll_statutory_parameters / payroll_hra_rates / payroll_tax_slabs | 10 / 66 / 15 / 18 / 6 / 20 | payroll configuration (some figures are documented PLACEHOLDERS in code) | V8, V64-V69, V72, V109 | YES - values are as legacy-seeded; confirm before production payroll |
| cpf_loan_recovery_policy / cpf_payroll_deduction_cap | 1 / 1 | CPF recovery policy | V84, V82 | YES (same reason) |

## NOT seeded - REQUIRES_BUSINESS_CONFIRMATION (live-only data with no version-controlled source)
| Table | Rows | Why not seeded |
|---|---|---|
| cpf_head_master, cpf_rule_ceiling_component, cpf_rule_document, cpf_rule_head_eligibility, cpf_statutory_interest_rates, cpf_withdrawal_purpose_master, cpf_withdrawal_rule_detail, cpf_withdrawal_rule_version, cpf_withdrawal_type_master | 3, 14, 11, 21, 21, 8, 7, 7, 3 | CPF withdrawal/loan rule engine configuration used by implemented rules; provenance unknown (no migration inserts it). A fresh DB has the tables empty until JCI confirms and a V118+ migration seeds them. |
| state_master | 12 | contains JCI allowance flags/percentages, edited after import (e.g. Meghalaya 10.01); business data |
| payroll_ptax_slabs (23), payroll_transport_allowance_rates (42) | | legacy-seeded but FK to state_master - cannot be seeded without it |
| district_master (45), holidays (11), da_rate_history (20), cpf_annual_interest_runs, jcieccs_loan (1 row), other transactional CPF/JCIECCS | | imported or transactional business data |

## NOT seeded - organisational masters (owner's Oracle migration; business data, not application configuration)
ro_master (16), dpc_master (179), departments (8), designations (54), pay_scale_master (85), post_master (10), post_incumbency (10), leave_authority_post_assignments (3), leave_sanction_rules (8, reference department ids), employee_functional_role_assignment (4), department_master (8, unused). They are loaded by the JCI import, never by the baseline.

## Excluded schema and data
- Import staging (schema and rows): `stg_oracle_*` (7), `stg_emp_uan_details`, `stg_jci_monthly_pf_ac_details`, `staging_employees`, `staging_emp_scale_details` - no code, view or function depends on them (verified). Data preserved untouched in `jcihrms`.
- `staging_legacy_*` (5): kept as SCHEMA (used by `LegacyMigrationService`), no rows.
- `cpf_ledger_backup_pre_interest` (backup artefact), `department_master`, `employee_tax_declarations`, `employee_tax_opening_balances` (no entity/code/view/function reference; classification F, not material): schema excluded.
- All operational data: employees (201) and their child tables, users/credentials/tokens/invitations, attendance, leave, payroll runs/payslips, CPF/JCIECCS member data, audit logs, fixtures.

## First-admin bootstrap
No users are seeded. `SystemAdminBootstrapRunner` / `SystemAdminPasswordSetupRunner` provision the first administrator through the application's onboarding flow (invitation / password setup); there is no hard-coded administrator or password.
