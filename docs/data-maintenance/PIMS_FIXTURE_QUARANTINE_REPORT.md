# PIMS Fixture Quarantine - Execution Report

Executed 2026-09-20 on the shared dev database `jcihrms` (Flyway now at 117), after test isolation was proven (Gate A) and the dry run (`PIMS_FIXTURE_QUARANTINE_DRY_RUN.md`) reported `SAFE_TO_EXECUTE = YES`.

## Test database isolation (Gate A: PASS)
- Persisting tests now run against a disposable database **`jcihrms_test`** (same PostgreSQL container). `src/test/resources/application.properties` overrides the datasource URL; nothing else in `src/main` changed for tests.
- **Fail-closed guard** `in.gov.jci.hrms.testsupport.TestDatabaseGuard` (an `EnvironmentPostProcessor` registered in test `META-INF/spring.factories`) validates the EFFECTIVE JDBC database name for every Spring test context and refuses anything except `jcihrms_test` / `jcihrms_it_*` with `INTEGRATION TEST ABORTED: Refusing to create persistent fixtures in non-disposable database <name>`. It ignores profiles, never prints credentials, and also catches a `SPRING_DATASOURCE_URL` environment override.
- Guard tests (5): disposable accepted; `jcihrms` (every URL shape), prod/testing/postgres names, unknown/H2 rejected; a `test` profile pointing at the shared DB rejected; no password in the message. `IsolatedDatabaseIT` proves `current_database()` is the disposable DB.
- Representative ITs run against `jcihrms_test`: `LeaveLinkOfficerIT` (8), `LateCondonationMonthlyIT` (18), `LeaveEncashmentP3ConcurrencyIT` (4), `CommutedLeaveHplConcurrencyAndLedgerIT`, `JciEccsConcurrencyHardeningTest` (6), plus V114/V115 ITs. Shared-DB counts before/after: employees 2696/2696, departments 494/494, designations 503/503, ledger 984/984, balances 790/790, attendance 676/676, V114 121/121, cycles 104/104, users 72/72 - **unchanged**; the test DB grew instead.
- **How `jcihrms_test` is (re)built:** `docker exec jci-hrms-local-db psql -U jcihrms_admin -d postgres -c "CREATE DATABASE jcihrms_test OWNER jcihrms_admin"` then `pg_dump -Fc jcihrms | pg_restore -d jcihrms_test --no-owner`. Flyway cannot build the schema from an empty database (V32 references `designations.code`, which no earlier migration creates - the dev schema drifted from the migration set), so a clone is the only faithful source. After cloning, the two default-valued fixtures that collide with `JciEccsConcurrencyHardeningTest` (cpf `CPF00001`, PAN `ABCDE1234F`) must be renamed in the clone; drop and re-clone whenever it becomes cluttered.

## Backup (Gate C: PASS)
Custom-format dump `jcihrms_pre_quarantine_20260920T094737Z.dump`, 2.4 MB, 2,061 TOC entries verified with `pg_restore -l`, stored outside the repository at `C:\Users\Saumyadeep\jci-hrms-backups\` (contains personal data - do not commit).

## Classification (Gate B: PASS) and quarantine (Gate D: PASS)
Deterministic classifier in `docs/data-maintenance/pims_fixture_quarantine.sql`: CONFIRMED_FIXTURE 2,495 employees / 486 departments / 449 designations; GENUINE 201 / 8 / 54; **AMBIGUOUS 0**. Executed in one transaction with fingerprints (ledger md5, genuine md5s), then committed. A second run quarantined **0** rows.

| | physical | operational genuine | quarantined |
|---|---|---|---|
| Employees | 2,696 | 200 ACTIVE + 1 RETIRED (genuine) | 2,495 (2,481 -> INACTIVE, 14 RETIRED unchanged) |
| Departments | 494 | 8 | 486 (deactivated) |
| Designations | 503 | 53 active + 1 inactive (`CASUAL`) | 449 (deactivated) |
| Leave ledger | 984 | 0 genuine | 984 fixture history, **0 rows modified** |
| Application users | 72 | 3 ACTIVE | 69 DISABLED |

Not deleted/modified: ledger, balances (790), attendance (676), V114 (121), V115 cases (345), post_master (10), post_incumbency (10), all genuine rows (md5-verified inside the transaction).

## V115 (Gate E: PASS) / Payroll (Gate F: PASS)
- Real period 26-Aug..25-Sep-2026: 132 fixture penalties physically retained; **operationally eligible: 0 fixture, 0 genuine**. V115 population and the V114 queue now exclude `TEST_FIXTURE` employees (`LeaveLedgerEntryRepository`). No cycle was opened (0 for 2026).
- Payroll population (`findByStatus(ACTIVE)`): 200 selected = 200 genuine, **0 fixtures**. No payroll table holds a fixture row; no batch was created.

## ALMS reporting / authority
Muster, Payroll Feed and Circular 53 employee queries now require `data_classification = 'GENUINE'` (status alone did not exclude anyone there). Fixture ledger/attendance history remains queryable directly. Authority resolution requires ACTIVE holders; Link Officer pool = ACTIVE/ON_PROBATION; fixtures in either: 0; active functional-role assignments / role grants of fixtures: 0.

## Schema changes (new migrations; V103-V115 untouched)
- **V116** `test_fixture_classification`: `data_classification` on employees/departments/designations (default GENUINE; no data changed) + CHECKs (a fixture is never ACTIVE/ON_PROBATION/ON_LEAVE and a fixture master is always deactivated).
- **V117** `restore_designation_title_unique_index`: recreates V3's exact `uq_designations_title_active` (`UNIQUE(title) WHERE deleted_at IS NULL`); the only duplicate (JCIECCS 5288/6758) was quarantined first. No case/whitespace folding was added (would risk legitimate titles). Department already has exact-name and exact-code uniqueness; nothing speculative added.

## Verification
62 targeted backend tests pass (guard, isolation, quarantine exclusion, designation invariant, ALMS, V114/V115 ITs). Frontend untouched.

## Remaining risks
1. The Flyway migration set does not rebuild the schema from scratch (dev schema drift); disposable DBs must be cloned.
2. Fixtures continue to accumulate inside `jcihrms_test`; re-clone periodically. New test fixtures are created as GENUINE-classified there.
3. Some fixtures use default `cpf_ac_no`/PAN (JCIECCS vs P2 IT) and one IT attaches an employee to the first existing department; these tests remain order/cleanliness sensitive.
4. Fixture employees reference soft-deleted departments/designations; any view that lazily loads them for a fixture will not resolve them (fixtures only).
5. A running dev backend started before V116/V117 must be restarted.
