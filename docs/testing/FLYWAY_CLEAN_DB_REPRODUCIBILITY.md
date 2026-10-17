# Flyway clean-database reproducibility - findings (decision required)

**Status: REQUIRES MIGRATION-HISTORY / BASELINE DECISION.** No migration, source or database was changed for this finding. The shared `jcihrms` database was only read (catalog SELECTs). Scratch databases used for the investigation were dropped.

## Result of replaying the chain on an empty PostgreSQL 16 (psql, one transaction per migration, in version order)
1. **V32** `apar_routing_and_employee_360_views` fails: `column des.code does not exist` (V32:123 `des.code AS designation_code`, :125 `des.scale_grade`). `designations` is created by V3 with only `id, title, description, created_at, updated_at, deleted_at`; later migrations add only `grade_scale_id` (V48), `category_type` (V53) and, from this work, `data_classification` (V116). The live table also has `code, short_name, department_id, grade, scale_grade, scale_code, is_active` - added outside Flyway. (V32 succeeded on the dev DB on 2026-08-31 because those columns already existed there.)
2. With those 7 columns compensated, **V57** `employee_360_view_reads_current_pay_fixation` fails: `cannot change name of view column "daily_wage_rate" to "entry_basic_pay"`. V57's own header states it "captures the already-applied definition of a view hand-edited outside Flyway"; `CREATE OR REPLACE VIEW` cannot reorder/rename the V32 view's columns. (Same pattern as V56's `personnel_no -> cpf_ac_no`.)
3. With the view dropped before V57, **V84, V85, V86, V89** fail: `relation "cpf_application" / "cpf_rule_ceiling_component" does not exist`. The CPF rule-engine tables are created by no migration.
4. Every other migration succeeds (all 117 files, 4 failures).

## Wider drift: 34 tables exist in the live DB but are created by no migration
- CPF rule engine (14): `cpf_application`, `cpf_application_ledger_allocation`, `cpf_head_master` (3 rows), `cpf_rule_ceiling_component` (14), `cpf_rule_document` (11), `cpf_rule_head_eligibility` (21), `cpf_statutory_interest_rates` (21), `cpf_withdrawal_purpose_master` (8), `cpf_withdrawal_rule_detail` (7), `cpf_withdrawal_rule_version` (7), `cpf_withdrawal_type_master` (3), `cpf_rule_audit_log`, `cpf_loan_settlement_transactions`, `cpf_ledger_backup_pre_interest` - **reference DATA with no source in the repository**.
- JPA entities without DDL: `da_projection_*` (3), `employee_deputation_records`, `employee_suspension_records/_nec`, `employee_ida_arrear_breakups`, `employee_cea_claims` (V72 alters it), `employee_tax_declarations/opening_balances`, `department_master`.
- Owner's Oracle migration staging (`stg_oracle_*`, `staging_*`, `stg_emp_uan_details`): 946/201/201/18/54/103/93/179/18/36 rows - data, not schema.
Hibernate `ddl-auto: validate` would also fail on any fresh database that lacks these tables/columns even after the four failing migrations are fixed.

## Why a forward migration cannot repair it
Flyway stops at V32 before it can reach any later file. A lower-numbered migration (e.g. V31.1) would be "out of order" for every existing installation (validation error unless `outOfOrder` is enabled). Only (a) editing applied migrations, (b) Flyway callbacks, or (c) a baseline can make an empty database pass.

## Options (decision needed)
| | Approach | Historical files | Existing DB | Fresh DB | Risk |
|---|---|---|---|---|---|
| A | **Baseline for fresh installs / tests**: a schema+reference-data snapshot (generated from the clean dev DB, incl. CPF masters) loaded first, Flyway history stamped at 117 (`baseline-version=117`), then normal `migrate` for V118+ | untouched | untouched | works; chain V1-V117 no longer replayed | snapshot must be regenerated/curated; the V1-V117 chain remains non-reproducible (documented) |
| B | **Callbacks** (`beforeEachMigrate`, state-guarded, no-ops on existing DBs because callbacks do not run for applied migrations): add designations columns before V32, drop the view before V57, create the CPF tables (+ seed rows) before V84 | untouched | untouched (no checksum change) | works | hidden baseline in callbacks; needs the CPF DDL **and reference data** authored from the live DB - business sign-off |
| C | **Correct the historical files** (V32 add columns `IF NOT EXISTS`; V57 `DROP VIEW IF EXISTS` first; V84 create CPF tables `IF NOT EXISTS`) | 3-4 files edited | `flyway repair` (checksum update) on every existing DB, incl. shared dev | works | changes applied migrations; must be approved separately |
Recommendation: **A now** (unblocks disposable test databases with a faithful schema, zero risk to existing history), then decide B/C for true from-scratch deployability, together with the CPF reference-data question.

## Exact SQL involved
- V32:123-125 references `des.code`, `des.scale_grade` (missing on a fresh chain).
- V57: `CREATE OR REPLACE VIEW vw_jci_employee_master_360 ...` with `current_basic_pay`/`entry_basic_pay` at positions occupied by `regular_basic_pay`/`daily_wage_rate` in V32's view.
- V84:10 `... REFERENCES cpf_application (id)`; V85, V86, V89 alter/insert into `cpf_application`, `cpf_rule_ceiling_component`.
