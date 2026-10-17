# Database migration policy

| Era | Versions | Rule |
|---|---|---|
| **Legacy** | V1-V117 | Historical record of the existing databases. **Never edit** (checksums). Not replayable on an empty database (out-of-Flyway drift, see `FLYWAY_CLEAN_DB_REPRODUCIBILITY.md`). |
| **Baseline** | `B117__authoritative_baseline.sql` | Clean-install schema + legacy-seeded reference data at the V117 boundary. Flyway 10 baseline migration: on an EMPTY database it is applied INSTEAD of V1-V117 (history shows one row `117 SQL_BASELINE`); on a database that already has V117 it is IGNORED (verified on a clone: `migrated=0`, no checksum/validate change, no repair). |
| **Forward** | V118+ | The only place schema or structural reference-data changes may go. |

## Rules from V118
- Every application-owned schema change is a Flyway migration. No manual production/dev DDL, no Hibernate schema mutation (`ddl-auto` stays `validate`).
- Every structural reference-data change (RBAC, leave types, CPF rules ...) is a migration - no unversioned seed edits.
- The baseline is frozen: a change to B117 is a defect. A new fresh-install schema is reached by B117 + V118+.
- Integration tests run only against disposable databases (Testcontainers `jcihrms_it_*`); see `DATABASE_TEST_ISOLATION.md`.
- **Required CI test:** `CleanDatabaseBootstrapIT` (empty PostgreSQL -> Flyway -> baseline + V118+) and any `@SpringBootTest` (Hibernate `validate`) must pass on every change.

## Not in a fresh install (loaded by JCI, not by Flyway)
Organisational masters and the CPF rule-engine / geography / holiday / DA reference data awaiting business confirmation: `V117_REFERENCE_DATA_INVENTORY.md`.
