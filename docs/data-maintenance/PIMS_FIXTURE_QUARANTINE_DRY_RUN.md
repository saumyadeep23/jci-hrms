# PIMS Fixture Quarantine - Dry Run

- Shared dev DB: PostgreSQL `jcihrms` (container `jci-hrms-local-db`), Flyway version **116** (V116 = schema only; applied 2026-09-20 13:02 UTC)
- Dry run executed: 2026-09-20 ~13:05 UTC with `docs/data-maintenance/pims_fixture_quarantine.sql -v execute=0` (transaction rolled back; nothing changed)
- Backup gate: pre-quarantine custom-format dump `jcihrms_pre_quarantine_20260920T094737Z.dump` (2.4 MB, 2,061 TOC entries verified readable with `pg_restore -l`, sha256 `9d128202a9910ae7...`) stored OUTSIDE the repository (`C:\Users\Saumyadeep\jci-hrms-backups\`, contains personal data). Restore: `pg_restore -d <db> --clean --no-owner`.

## Classification (deterministic: code/name/regex families + FK cross-checks + explicit genuine allow-list; never dates or ids alone)

| | GENUINE (protected) | CONFIRMED_FIXTURE | AMBIGUOUS |
|---|---|---|---|
| Employees | 201 | **2,495** (2,481 ACTIVE-like, 14 RETIRED) | **0** |
| Departments | 8 (ids 41-46, 49, 50 - includes unreferenced `RETAIL OUTLET`) | **486** | **0** |
| Designations | 54 (ids 150-203, codes 0100-9901 - includes the 8 unused genuine ones) | **449** (incl. duplicate JCIECCS 5288/6758) | **0** |

The counts equal the forensic audit exactly (2,495 / 486 / 449 / 201). Fail-closed was proven on the disposable clone: 7 `EMP-LPN-*` employees (attached by `LatePenaltyCondonationIT` to the first existing department/designation) were reported AMBIGUOUS and aborted the run until an explicit, documented rule was added.

## References of the fixture population (all kept; none deleted, updated or repointed)

| Reference | Rows |
|---|---|
| leave_ledger_entries (immutable) | 984 fixture / **0 genuine** |
| leave_balances | 790 |
| daily_attendance | 579 |
| V114 requests | 121 |
| V115 monthly cases | 345 |
| V115 eligible penalties in 26-Aug..25-Sep-2026 | 132 (all fixture) - excluded operationally after quarantine |
| ACTIVE role assignments / functional-role assignments / post incumbencies | 0 / 0 / 0 |
| Fixture application users (PENDING_INVITATION, no pending invitation) | 69 -> DISABLED |
| Payroll tables (`payroll_monthly_records`, adjustments, edit logs, movement inputs, tax overrides) | 0 fixture rows |

## Mutations proposed (exactly)

- `employees`: `data_classification='TEST_FIXTURE'`; `status` ACTIVE/ON_PROBATION/ON_LEAVE -> `INACTIVE` (existing status; RETIRED left as is) - 2,495 rows
- `departments`: `data_classification='TEST_FIXTURE'`, `is_active=false`, `deleted_at=now()` (existing deactivation semantics) - 486 rows
- `designations`: same - 449 rows
- `application_users`: `status='DISABLED'` - 69 rows

Immutable / never modified: `leave_ledger_entries`, `leave_balances`, `daily_attendance`, `late_penalty_reversal_*`, `late_condonation_*`, payroll tables, post_master, post_incumbency, functional-role assignments, all genuine rows, all triggers/FKs. Fingerprints (row counts + md5 of the ledger and of the genuine employee/department/designation rows) are taken before and re-checked inside the same transaction; any difference rolls everything back.

## Verified on the disposable clone (`jcihrms_test`) first

Execute run 1: 2,720 employees / 528 departments / 482 designations quarantined, assertions passed. Run 2: **0** newly quarantined (idempotent).

**SAFE_TO_EXECUTE = YES**
