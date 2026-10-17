# PIMS Master Data Forensic Audit

Read-only investigation. No data, schema, migration or source file was changed; this report is the only file added.

## 1. Executive Summary

| | |
|---|---|
| **DEPARTMENT STATUS** | 494 rows: **8 genuine** (owner-imported 2026-08-28) and **486 automated-test fixtures** (485 generated + the 1 JCIECCS test row). **No true duplicates** (0 duplicate names, codes, case- or whitespace-variants). The "proliferation" is unique-named test fixtures, not duplicated masters. |
| **DESIGNATION STATUS** | 503 rows: **54 genuine** (owner import, 2026-08-28) and **449 fixtures** (447 generated + the 2 JCIECCS rows). One real duplicate title exists (`JCIECCS Concurrency Test Officer`, ids 5288/6758) - itself a test artefact - possible only because the DB has **no unique index on designation title** (see §4, §13). |
| **ADJACENT MASTER STATUS** | `ro_master`, `dpc_master`, `grade_scale_master`, `pay_scale_master`, `functional_role_master`, `department_master`, `post_master`, `post_incumbency`: **CLEAN** (no fixture rows, no created-since-fixture-period growth except legitimately versioned data). **`employees` is heavily polluted: 2,495 of 2,696 rows are fixtures.** |
| **ROOT CAUSE** | **Integration-test fixture leakage (H7): STRONGLY SUPPORTED / effectively confirmed.** Every fixture family in the DB maps 1:1 to a `departments.save(new Department(...))` line in an integration test that runs against the shared dev database, commits (no rollback), and never cleans up. The tests are the ones written during this ALMS/Leave engagement (all **uncommitted, untracked**). Aggravating condition: `uq_designations_title_active`, created by V3, is **absent from the live DB** although no migration drops it. |
| **ALMS IMPACT** | Routing is **not** currently dependent on polluted masters (sanctioned posts and sanction rules point only to genuine rows). But: (a) **132 fixture late-attendance penalties sit in the real payroll period 26-Aug -> 25-Sep-2026**, so opening the real September V115 cycle would populate it with fixture cases only and `forward` would fail closed; (b) headcount/reports/directories/inboxes see 2,481 fake ACTIVE employees next to 200 real ones. |
| **DATA LOSS OBSERVED** | **None.** Genuine masters and the 201 genuine employees are intact and untouched. |
| **REMEDIATION REQUIRED** | Yes - stop the recurrence first (tests must stop writing to the shared DB), then quarantine (not delete) the fixtures, then restore uniqueness. Business decision needed on reset-vs-quarantine. |

**Was the original migration responsible? NO** (evidence: the 8 departments / 54 designations created on 2026-08-28 in one statement are clean, uniquely coded and match the owner's structure; every polluted row was created on 2026-09-20 or, for one test family, 2026-09-15, weeks after).

## 2. Database / Snapshot Context

- Database: PostgreSQL `jcihrms` on localhost (the shared dev DB the app and the integration tests both use - there is no `src/test/resources`, so tests inherit `application.yml`). Credentials not reproduced.
- Flyway: 115 applied, 0 failed; latest V115 (2026-09-20 08:36 UTC).
- Snapshot time: 2026-09-20 ~09:17 UTC (last fixture row 09:08 UTC).
- Git HEAD `244b163`; working tree: 396 status entries, 150 modified files (+4358/-784), the rest untracked - all fixture-producing ITs are **untracked**.
- Method: scratch JDBC runner outside the repo, `SELECT`/`WITH` only (anything else refused), `SET TRANSACTION READ ONLY`, always `ROLLBACK`.

## 3. Department Findings

Table `departments` - PK `id`; business key `code` (NOT NULL); `name` (NOT NULL); `is_active`; `created_at`, `updated_at`, `deleted_at` (soft delete, `@SQLRestriction`); no `created_by`, no source/import marker, no normalized-name column, no version column. Unique: `uq_departments_code` (exact), `uq_departments_code_active`, `uq_departments_name_active` (both partial on `deleted_at IS NULL`, **exact-case, exact-whitespace**).

| Metric | Value |
|---|---|
| Total / active / inactive / soft-deleted | 494 / 494 / 0 / 1 |
| Distinct exact code / exact name | 494 / 494 |
| Distinct UPPER(TRIM(name)) / whitespace-collapsed UPPER | 494 / 494 |
| Classification A-E (duplicate name, case, whitespace, same code, same normalized name) | **none** |
| G (unique) | 494 |

Composition (by shape of name):

| Family | Rows | ID range | Created (UTC) | Source (test class -> source line) |
|---|---|---|---|---|
| Genuine (`MANAGEMENT`, `HUMAN RESOURCE`, `FINANCE & ACCOUNTS`, `OPERATION / MARKETING`, `LEGAL`, `RETAIL OUTLET`, `DIRECTOR`, `INFORMATION TECHNOLOGY`) | 8 | 41-50 | 2026-08-28 08:26:08 (single statement, identical timestamp) | owner import (no Flyway/main-code writer exists) |
| `JCIECCS Concurrency Test Dept` (soft-deleted, code `JECCSCONC-STALE-6627`) | 1 | 6627 | 2026-09-15 10:56 | `JciEccsConcurrencyHardeningTest.java:122` (committed 6067227, 2026-09-15) |
| `P2 Concurrency Dept #` | part of 118 "P" | 7998-... | from 2026-09-20 02:34 | `CommutedLeaveHplConcurrencyAndLedgerIT.java:60` |
| `P3 Concurrency Dept #` | part of 118 | | | `LeaveEncashmentP3ConcurrencyIT.java:47` |
| `P4 Dept #`, `P4 Rev Dept #` | part of 118 | | | `TerminalLeaveP4IT.java:52,146` |
| `LO Dept #` / `LO Other #` | 32 + 32 | 8086-8482 | from 05:05 | `LeaveLinkOfficerIT.java:42` |
| `LP Dept #` | 133 | 8140-8462 | from 07:51 | `LatePenaltyCondonationIT.java:47` |
| `E2E Dept #` | 9 | 8217-8419 | from 08:00 | `LatePenaltyEndToEndIT.java:55` |
| `LC Dept #` | 155 | 8242-8443 | from 08:38 | `LateCondonationFixture.java:45` |
| `No HoD Dept #` | 6 | 8267-8433 | from 08:39 | `LateCondonationMonthlyIT.java:144` |

Every generated name embeds the test's `seq` (`System.currentTimeMillis() % N` + increment), so each run creates *new, distinct* rows - exactly why no uniqueness rule ever fired.

**Timeline (departments created per hour, UTC, 2026-09-20):** 02h 21, 03h 32, 04h 35, 05h 54, 07h 77, 08h 198, 09h 68 (+1 on 09-15). The bursts coincide with test-suite runs, not with any import. Sequence: `departments_id_seq` last value 8482 vs 494 surviving rows - ids 1-40, 47-48 and ~1,370 ids between 6627 and 7998 were consumed without surviving rows (rolled-back/failed inserts or earlier deletion) - **inference only; no audit table exists to prove which**.

## 4. Designation Findings

Table `designations` - PK `id`; `code` (nullable, unique - NULLs are not constrained); `title`; `department_id` (nullable FK, ON DELETE SET NULL); `grade_scale_id`; `is_active`; `created_at/updated_at/deleted_at`; no source marker.

| Metric | Value |
|---|---|
| Total / active / inactive / soft-deleted | 503 / 502 / 1 (`CASUAL`, genuine) / 1 |
| Distinct code / rows with NULL code | 54 / 449 |
| Distinct exact title / UPPER(TRIM) / whitespace-collapsed | 502 / 502 / 502 |
| Duplicate group | 1: `JCIECCS Concurrency Test Officer` x2 (ids 5288, 6758; codes NULL; 2026-09-15 04:00 and 10:00) - class A (exact duplicate), test-generated |

Genuine: 54 rows, ids 150-203, created 2026-08-28, all with 4-digit codes (`0100`...`9901`). Do **not** treat `MANAGER (O/M)` vs `MANAGER (IT)` etc. as duplicates - they are distinct (different codes, different departments). Fixtures: 449 rows in the same families as §3 (`P# Concurrency Officer`, `P# Officer`, `P# Rev Officer`, `LO/LP/LC/E2E Officer`), all with NULL code and NULL department.

**Missing invariant:** V3 (`V3__create_departments_and_designations.sql:23`) creates `uq_designations_title_active` (unique title where not deleted). It is **not present in the live database** and no Flyway migration drops it (grep of all migrations). It was therefore removed outside Flyway (e.g. during the bulk import) - **who/when is unprovable** (no DDL audit); it was absent by 2026-09-15 04:00 because the duplicate title 5288/6758 could be inserted. `DesignationService.save` still reports "title already in use" but can no longer rely on the DB.

## 5. Adjacent Master Findings

| Master | Total | Distinct business keys | Suspicious groups | Status |
|---|---|---|---|---|
| `ro_master` | 16 | 16 | 0 | CLEAN (0 created after 2026-08-26) |
| `dpc_master` | 179 | 179 codes | 2 same-name pairs (Kaliganj, Nazirpur under ROs 07/08 - different codes/ROs; migrated 2026-08-26) | CLEAN (legitimate homonyms) |
| `grade_scale_master` | 15 | 15 | 0 | CLEAN |
| `pay_scale_master` | 85 | 74 distinct (designation, grade, type, effective) | designation codes with 2 effective dates (2016/2017) | CLEAN (versioned) |
| `functional_role_master` | 13 | 13 | 0 | CLEAN |
| `department_master` (separate legacy table) | 8 | 8 | 0 | CLEAN |
| `post_master` | 10 | 10 | 0 | CLEAN |
| `post_incumbency` | 10 | 10 | 0 | CLEAN |
| `employee_functional_role_assignment` | 4 (HOD) | | 0 | CLEAN (fixture assignments were deleted by the tests) |
| **`employees`** | **2,696** | | **2,495 fixture rows (2,481 ACTIVE, 14 RETIRED)** | **LIKELY_POLLUTED** |
| `leave_ledger_entries` | 984 | | **984 (100 %) fixture** | LIKELY_POLLUTED (immutable) |

## 6. Writer Inventory

| Master | Writer | File | Method | Trigger | Duplicate Risk | Evidence |
|---|---|---|---|---|---|---|
| Department | DepartmentService | `service/DepartmentService.java:43,98` | `create`, `update` | Admin API/GUI (`DepartmentController`) | LOW - DB unique on code and name (exact); case/whitespace variants not caught | committed 042115d (2026-09-05); no find-or-create |
| Designation | DesignationService | `service/DesignationService.java:47,107` | `create`, `update` | Admin API/GUI | **MEDIUM - no DB title uniqueness** (index missing); app relies on catching a constraint that no longer exists | same commit |
| both | Flyway | none inserts departments/designations (grep of all `V*.sql` for `INSERT INTO departments/designations`: none; V103/V104 only *read* them) | - | - | none | owner import 2026-08-28 was outside Flyway |
| both | Startup runners | `SystemAdminBootstrapRunner`, `SystemAdminPasswordSetupRunner` | - | startup | none (no Department/Designation code) | grep |
| both | Import / find-or-create | **none exist** in `src/main` (`new Department(`/`new Designation(` appear only in the two services) | - | - | none | grep |
| both | **Integration tests (persisting, shared DB)** | `LeaveLinkOfficerIT:42`, `LatePenaltyCondonationIT:47`, `LatePenaltyEndToEndIT:55`, `LateCondonationFixture:45`, `LateCondonationMonthlyIT:144`, `LeaveEncashmentP3ConcurrencyIT:47`, `TerminalLeaveP4IT:52,146`, `CommutedLeaveHplConcurrencyAndLedgerIT:60`, `JciEccsConcurrencyHardeningTest:122` | `@BeforeEach` | every test method | **CERTAIN** (new unique rows per method) | see §7 |

## 7. Test Pollution Analysis

- All listed ITs are `@SpringBootTest`, use the application's own datasource (no `src/test/resources`, no Testcontainers / embedded DB) and create fixtures in `@BeforeEach` through **committed** `TransactionTemplate` / repository calls. None is `@Transactional` at class level; none deletes Department/Designation/Employee rows afterwards.
- Cleanup is impossible in practice: fixture employees carry immutable `leave_ledger_entries` (984, protected by update/delete triggers), balances (790), attendance (579), leave applications (92), late-condonation cases (345), V114 requests (121), 69 application users. `LateCondonationFixture` / `LateCondonationEndToEndIT` do revoke role assignments and delete functional-role assignments (verified: 0 active fixture role assignments, 0 fixture functional assignments remain) but deliberately leave masters and employees.
- Repeated runs accumulate: `LC` 155 departments = 155 test methods executed; `LP` 133; `LO` 32 (x2 masters).
- Names/codes in the DB match the generators exactly (`"P3C"+seq` / `"P3 Concurrency Dept "+seq` etc.); employee codes `EMP-<prefix>-<seq>` (LCH/LCM/LCA..., LPW/LPA..., P4S/P4V/P4A/P4P, P3*, LO*, P2*).
- Employee fixtures: 2,494 created 2026-09-20 + 1 on 2026-09-15.
- Per-employee hypothesis (H3): fixture departments referenced by 0/1/2-5/>5 employees = 8 / 43 / 263 / 171; designations = 8 / 6 / 263 / 170. This is **not** the "one master per import row" pattern; it is one master per *test method* shared by that method's ~5-9 fixture employees.
- Authorship: these are the ITs written in this engagement (all untracked, not committed). **UNCOMMITTED WRITERS**; `JciEccsConcurrencyHardeningTest` (committed 6067227, 2026-09-15) is the only committed persisting writer and leaves 1 dept + 1-2 designations.

## 8. Flyway Analysis

115 migrations, 0 failed. `V3` created both tables (+ `uq_designations_title_active`); `V4/V6/V12/V32/V40/V46/V51/V57/V60/V103/V104` reference departments only via FK/lookups. **No migration inserts departments or designations.** V103 inserts `leave_sanction_rules` by *selecting* existing departments by code/name at 2026-09-18 - before any fixture existed (fixtures begin 2026-09-20 02:34); all 4 department-scoped rules point to genuine departments 42/43/44/50. V103-V115 are not responsible. H1/H2 ruled out. **Drift finding:** live DB lacks the V3 designation-title unique index.

## 9. FK Dependency Analysis (from `pg_constraint`)

Referencing **departments**: employees.department_id (2,696 rows; 2,494 -> fixture depts, 477 distinct), designations.department_id (43, all genuine), post_master (10, genuine), employee_service_book (2), employee_functional_role_assignment (4), employee_movement_records (to/from; 0 rows), leave_sanction_rules (4, genuine).
Referencing **designations**: employees.designation_id (2,696; 2,487 -> fixture, 439 distinct), pay_scale_master (72 genuine), post_master (10), tada_rate_master, employee_service_book (2), employee_movement_records (from/to; 0), payroll_procurement_allowance_rates.
Text snapshots (no FK): `late_condonation_records.snap_*`, `leave_application_route_steps.*_title`, `employee_past_service_records.designation_held`, staging tables, `terminal_leave_verification_certificates.verifier_designation`.

Classification: fixture masters -> referenced only by fixture employees (**ONLY_TEST_REFERENCED**, but those employees own immutable ledger rows -> **HISTORICAL_REFERENCE - DO NOT DELETE BLINDLY**). Fully unreferenced across all FKs: **9 departments** (8 fixture `P2 Concurrency Dept` rows + genuine `RETAIL OUTLET`, id 46) and **16 designations** (8 fixture + 8 genuine, not yet used by any employee/post/scale). Genuine unreferenced rows must not be treated as pollution.

## 10. Current PIMS Integrity (genuine data)

Sanctioned posts 10 / incumbencies 10: 0 posts with >1 active substantive incumbent, 0 employees with >1 active incumbency, 0 dangling operational-reporting references, 0 posts on inactive departments, 9 active incumbents all agree with their post's department and designation, 1 post never occupied. One employee references the soft-deleted `JCIECCS Concurrency Test Dept` (fixture). Active HoD functional assignments: 4 (genuine, created 2026-09-04/05). No integrity defect in the genuine PIMS chain.

## 11. ALMS Impact

| Consumer | Uses | Impact |
|---|---|---|
| `LeaveSanctionAuthorityResolver` (V103) | applicant's *sanctioned post* department + designation grade-scale level, `leave_sanction_rules` | NONE today - all 10 posts and 8 rules reference genuine rows |
| Link Officer / Workbench | employee department for candidate eligibility, inbox by assignee | DISPLAY_ONLY / low - fixture employees appear only within fixture departments; 59 fixture leave applications are PENDING but assigned to fixture officers |
| **V115 `LateCondonationAuthorityResolver` / cycle population** | employee department, functional-role assignments by department/office, all `AUTO_LATE_DEDUCTION` rows in the period | **ROUTING_RISK**: the real period 26-Aug -> 25-Sep-2026 contains **132 fixture penalties (125 fixture employees, dated 18/19-Sep)** and **no genuine penalty**. `open()` for Sept 2026 would import only fixtures and `forward` would fail closed (`AUTHORITY_NOT_CONFIGURED`, fixture departments have no HoD). No real V115 cycle exists yet (0 cycles for 2000+). |
| ALMS reports / muster / payroll feed | all ACTIVE employees | HISTORICAL_REPORTING_RISK: 2,481 fake ACTIVE employees vs 200 real inflate headcount, muster, and feeds |
| Payroll | employees | FINANCIAL_RISK: any payroll run over ACTIVE employees would include fixtures - **verify before the next run** (not tested here) |

## 12. Root-Cause Assessment

| Hypothesis | Status | Evidence |
|---|---|---|
| H1 Original migration duplicates | **RULED OUT** | 8 depts / 54 designations from 2026-08-28 are unique, coded, distinct; every polluted row is later |
| H2 Flyway seed duplication | **RULED OUT** | no migration inserts departments/designations |
| H3 Import creates master per employee | NOT SUPPORTED | no import code; masters shared by 5-9 employees per test method |
| H4 Runtime find-or-create defect | NOT SUPPORTED | no find-or-create in `src/main` |
| H5 Case/whitespace normalization defect | NOT SUPPORTED | 0 normalized duplicates among departments; 1 exact duplicate designation (test) |
| H6 Missing DB uniqueness | **CONFIRMED (designation title)** | `uq_designations_title_active` absent in DB despite V3; departments are protected (exact-match only) |
| H7 Integration-test fixture leakage | **CONFIRMED / STRONGLY SUPPORTED** | 100 % of 485 departments / 449 designations / 2,495 employees / 984 ledger rows map to test generators; timestamps match test runs |
| H8 Startup/bootstrap repeated inserts | RULED OUT | runners contain no Department/Designation writes |
| H9 Department/location conflation | NOT SUPPORTED | fixture names carry a number, not an office; genuine departments have no location |
| H10 Designation/department conflation | NOT SUPPORTED | genuine designation carries `(O/M)`, `(FINANCE)` as *title text with its own code* (owner's structure), not generated |
| H11 Manual GUI/API creation | NOT SUPPORTED | no row fits a human-created pattern beyond the owner import |
| H12 Concurrency race during creation | POSSIBLE (latent) | only the DB unique indexes prevent it; designation has none; not observed |

## 13. Canonicalization Considerations (no mutation)

- There is nothing to canonicalize among genuine masters: no duplicate group needs a `duplicate_id -> canonical_id` map, except designation 5288/6758 (both fixture).
- Fixture masters must **not** be repointed to genuine ones: their employees are fake people with real immutable ledger history in this DB.
- Text snapshots (`snap_department`, route-step titles) are already self-contained and need no change.

## 14. Recommended Remediation Plan (not executed)

- **A - Stop recurrence (first):** make persisting ITs stop targeting the shared dev DB (dedicated throw-away schema/database or Testcontainers; or `@Transactional` rollback where the ledger triggers permit); until then, do not run them.
- **B - Baseline decision (business):** either (1) restore the shared dev DB from a snapshot taken after the owner's 2026-08-28 import + genuine work (cleanest; loses only fixtures), or (2) quarantine in place.
- **C - Identify fixtures deterministically:** employee codes `EMP-<prefix>-<digits>`, department/designation names/codes generated by the seven patterns in §3, plus `JCIECCS`; cross-check by FK (only fixture employees reference them).
- **D - Quarantine, do not delete:** set `is_active=false`/soft-delete the fixture departments and designations, mark fixture employees non-ACTIVE (status change, not delete), so reports, directories, payroll and V115 population exclude them; immutable ledger rows stay.
- **E - Protect the real period before HR opens it:** fixture penalties dated 18/19-Sep must be excluded from V115 population (via D, or a controlled exclusion) - otherwise the September cycle cannot be forwarded.
- **F - Restore invariants:** re-create the designation title unique index (partial, after the duplicate 5288/6758 is resolved) via a **new** migration; add case/whitespace-insensitive uniqueness (`lower(btrim(...))`) for both masters; add `created_by`/`source` markers.
- **G - Regression controls:** a test guard that fails when a test run increases `departments/designations/employees` counts in a non-disposable DB; repeated-run test that creating the same master value twice is rejected.
- Historical rows: keep original ids; never rewrite ledger/snapshot references.

## 15. Recurrence Prevention

Isolated test database; no persistent fixtures against the shared DB; DB-level uniqueness on normalized names/titles; a source/`created_by` column on masters; a CI check on master-table row counts; do not edit or re-run the migration set to "fix" data.

## 16. Business Decisions Required

1. Reset the dev DB to the post-import baseline, or quarantine fixtures in place?
2. Should any of the 2,495 fixture employees / 984 ledger rows be kept for audit of the ALMS development, or discarded on reset?
3. Confirm the designation-title unique index was intentionally removed (e.g. for the import); if intentional, what replaces it?

## 17. Evidence Appendix (representative results, 2026-09-20)

```
departments: total 494 | active 494 | soft_deleted 1 | dist code 494 | dist name 494 | dist UPPER(TRIM) 494 | dist ws-collapsed 494
designations: total 503 | active 502 | null_code 449 | dist code 54 | dist title 502 | dist UPPER(TRIM) 502
dept dup groups (UPPER(TRIM(name))): 0     dept dup codes (case-insens): 0     desig dup codes: 0
desig dup groups: JCIECCS CONCURRENCY TEST OFFICER -> ids {5288,6758}, codes {NULL,NULL}
dept buckets: 361 'prefix+digits', 124 'other digits>=4', 9 'normal-looking' (ids 41-46,49,50 + 6627)
fixture dept families: LC 155 | LP 133 | P(2/3/4) 118 | LO 32 | LO Other 32 | E2E 9 | No HoD 6
created/hour (2026-09-20 UTC): 02h 21 | 03h 32 | 04h 35 | 05h 54 | 07h 77 | 08h 198 | 09h 68
seed rows: dept ids 41-50 (8), desig ids 150-203 (54), all created 2026-08-28 08:26/10:27 in a single statement each
indexes on designations (live): pkey, uq_designations_code, idx_designations_department_id, idx_designations_code   [uq_designations_title_active MISSING; V3:23 creates it]
employees: real 201 (200 ACTIVE + 1 RETIRED) | fixture 2,495 (2,481 ACTIVE + 14 RETIRED); fixture created 2026-09-20 (2,494) / 2026-09-15 (1)
employees.department_id refs: 2,696 rows -> 2,494 fixture depts (477 distinct) | 202 genuine
references of fixture depts by employee count: 0:8  1:43  2-5:263  >5:171
fixture employee dependents: ledger 984 | balances 790 | attendance 579 | leave apps 92 | app users 69 (0 active role grants) | late cases 345 | V114 requests 121 | functional assignments 0
AUTO_LATE_DEDUCTION in 26-Aug..25-Sep-2026: 132 rows, 125 employees, ALL fixture (dates 2026-09-18/19); genuine penalties in period: 0
V115 cycles for payroll year >= 2000: 0
Flyway: 115 applied, 0 failed. No migration contains INSERT INTO departments/designations.
Source: DepartmentService.java:43,98 ; DesignationService.java:47,107 (only main-code writers); tests: see §3 table.
```
Scratch query runner and SQL files live outside the repository (session scratchpad) and were SELECT-only inside a READ ONLY transaction.

## Appendix R - Remediation status (2026-09-20)

Findings above are unchanged. Remediation carried out: persisting tests moved to a disposable `jcihrms_test` database behind a fail-closed guard; the 2,495 fixture employees, 486 fixture departments and 449 fixture designations were quarantined in place (classified `TEST_FIXTURE`, deactivated; no history deleted, ledger unmodified); V116 adds the classification columns/checks, V117 restores `uq_designations_title_active`. Details: `docs/data-maintenance/PIMS_FIXTURE_QUARANTINE_REPORT.md`.
