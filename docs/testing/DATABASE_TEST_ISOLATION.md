# Database test isolation

**Rule: automated tests never touch the shared development database `jcihrms`.** Realistic fixtures (employees, departments, ledgers, payroll batches) are created only in a disposable PostgreSQL database. Immutable ledgers make such fixtures impossible to clean up, so a shared-DB test run permanently pollutes it (this happened once: ~2,500 fixture employees, hundreds of masters, JCIECCS payroll batches).

## How it works (test scope only - `src/main` and normal dev/prod config are untouched)
- `IsolatedPostgres` starts one **Testcontainers PostgreSQL 16** per JVM (lazily - web/unit slices never start Docker) with a random database `jcihrms_it_<hex>`, random user and random password. Discarded at JVM exit.
- `IsolatedDatabaseEnvironmentPostProcessor` (test `META-INF/spring.factories`) feeds `spring.datasource.*` from it at highest precedence and activates the `test` profile (`application-test.properties`). No test needs an annotation or base class - every `@SpringBootTest` is covered.
- Flyway runs the project's real migration chain against that database.
- **Fail-closed guard** (`TestDatabaseGuard` + `TestDataSourceGuardConfiguration`, applied to every DataSource bean): the database name is PARSED from the JDBC URL and must match `jcihrms_it_[a-z0-9_]+`. `jcihrms` (any host, port, parameters, case, credentials in the URL), `jcihrms_test`, `postgres`, unparsable URLs, and dev/staging/prod profiles all abort the context before Flyway or any fixture runs, with `INTEGRATION TEST SAFETY ABORT: Datasource points to protected or non-disposable database '<name>'`. Credentials are never printed. The guard also refuses to run if `HRMS_SMTP_PASSWORD` is set (that variable switches the app to the real SMTP sender).

## Running integration tests
Docker Desktop must be running, then `mvn test -Dtest=<IT>` (unset `HRMS_SMTP_PASSWORD` first). The client pins Docker API 1.44 (`api.version`) because Testcontainers 1.21's default API 1.32 is rejected by current Docker Engines (`Status 400 ... "ID":""`). Diagnose startup failures with `docker info`, the "Could not find a valid Docker environment" log block, and https://java.testcontainers.org/on_failure.html.

Optional (no Docker): `HRMS_TEST_DATABASE_URL` (+ `HRMS_TEST_DATABASE_USER` / `HRMS_TEST_DATABASE_PASSWORD`, mandatory) may name an already provisioned **disposable** database, but it must still be called `jcihrms_it_*`.

## Clean database bootstrap (resolved)
The legacy chain V1-V117 cannot initialise an empty database (see FLYWAY_CLEAN_DB_REPRODUCIBILITY.md). The Flyway 10 baseline migration `B117__authoritative_baseline.sql` solves this: an empty Testcontainers database gets the baseline (history = one row `117 SQL_BASELINE`) and then V118+; existing databases ignore it. `CleanDatabaseBootstrapIT` proves it and Hibernate `validate` passes in every `@SpringBootTest`. See DATABASE_MIGRATION_POLICY.md. `HRMS_TEST_DATABASE_URL` (a `jcihrms_it_*` clone) is no longer needed.
