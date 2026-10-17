package in.gov.jci.hrms.testsupport;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Database reproducibility: a COMPLETELY EMPTY PostgreSQL 16 (its own throw-away container, independent of the shared test container and of every other test)
 * reaches the current schema through Flyway alone - the authoritative baseline B117 is applied instead of the legacy V1..V116/V117, later versions continue as normal,
 * and no operational data, user or credential is created. Hibernate schema validation of the same schema is proven by every @SpringBootTest (IsolatedDatabaseIT).
 * REQUIRED CI TEST: a clean database must bootstrap.
 */
class CleanDatabaseBootstrapIT {
    static { if (System.getProperty("api.version") == null) System.setProperty("api.version", "1.44"); }   // Docker Engine 29 rejects the Testcontainers default API 1.32; must not depend on test order (see IsolatedPostgres)

    /** Reference data the baseline seeds (everything else must be empty). */
    private static final Set<String> SEEDED = new TreeSet<>(Arrays.asList("roles", "permissions", "role_permissions", "leave_types", "leave_type_cadre_eligibility", "shift_master",
            "office_timing_config", "functional_role_master", "grade_scale_master", "late_penalty_condonation_policy", "jcieccs_loan_product", "jcieccs_loan_interest_rate",
            "loan_type_master", "salary_head_master", "payroll_salary_heads", "payroll_statutory_heads", "payroll_statutory_parameters", "payroll_hra_rates", "payroll_tax_slabs",
            "cpf_loan_recovery_policy", "cpf_payroll_deduction_cap",
            "leave_category_rules", "leave_category_evidence_requirements", "leave_combination_allowlist",   // V118 leave-policy configuration
            "attendance_engine_policy",   // V120 attendance engine thresholds (DB-driven policy; no operational rows)
            "religion_master", "language_master", "disability_type_master",   // V126/V127 PIMS Personal Particulars controlled masters
            "pims_verification_domain_config")); // V135 PIMS governance's eight configurable, non-operational defaults

    /** An installation already at V119 advances through V120 (backfilling punch evidence) and ends with the immutability triggers, unique idempotency indexes and permissions in place. */
    @Test void anExistingV119InstallationAdvancesThroughV120() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to119 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("119").load();
            assertThat(to119.migrate().success).isTrue();
            assertThat(to119.info().current().getVersion().getVersion()).isEqualTo("119");
            Flyway to120 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("120").load();
            var result = to120.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(to120.info().current().getVersion().getVersion()).isEqualTo("120");
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                try (ResultSet r = st.executeQuery("select (select count(*) from pg_trigger where tgname in ('trg_mobile_punches_protect','trg_apsd_protect','trg_apf_protect','trg_aae_protect')), "
                        + "(select count(*) from pg_indexes where indexname in ('uq_mobile_punches_client_uuid','uq_mobile_punches_natural','uq_apf_one_active')), "
                        + "(select count(*) from permissions where code like 'ATTENDANCE_PERIOD_%'), (select count(*) from role_permissions where permission_code like 'ATTENDANCE_PERIOD_%' and role_code in ('SYSTEM_ADMIN','SUPER_ADMIN'))")) {
                    r.next();
                    assertThat(r.getInt(1)).isEqualTo(4);
                    assertThat(r.getInt(2)).isEqualTo(3);
                    assertThat(r.getInt(3)).isEqualTo(5);
                    assertThat(r.getInt(4)).as("SYSTEM_ADMIN / SUPER_ADMIN receive no attendance business permission").isZero();
                }
            }
        }
    }

    /** V121 (leave accrual engine closure) advances an installation at V120: the ledger accepts the new sources, the authoritative posting key and the audit are immutable, permissions are seeded. */
    @Test void anExistingV120InstallationAdvancesThroughV121() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to120 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("120").load();
            assertThat(to120.migrate().success).isTrue();
            Flyway latest = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("121").load();
            var result = latest.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(latest.info().current().getVersion().getVersion()).isEqualTo("121");
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                try (ResultSet r = st.executeQuery("select (select count(*) from pg_trigger where tgname in ('trg_lcp_protect','trg_laae_protect')), "
                        + "(select count(*) from information_schema.tables where table_name in ('leave_credit_postings','leave_initialization_requests','leave_credit_correction_requirements','leave_accrual_audit_events')), "
                        + "(select count(*) from permissions where code like 'LEAVE_ACCRUAL_%'), (select count(*) from role_permissions where permission_code like 'LEAVE_ACCRUAL_%' and role_code in ('SYSTEM_ADMIN','SUPER_ADMIN')), "
                        + "(select pg_get_constraintdef(oid) like '%INITIAL_JOINING_CREDIT%' and pg_get_constraintdef(oid) like '%BALANCE_YEAR_CARRY_FORWARD%' from pg_constraint where conname = 'ck_leave_ledger_entries_source')")) {
                    r.next();
                    assertThat(r.getInt(1)).isEqualTo(2);
                    assertThat(r.getInt(2)).isEqualTo(4);
                    assertThat(r.getInt(3)).isEqualTo(3);
                    assertThat(r.getInt(4)).as("SYSTEM_ADMIN / SUPER_ADMIN receive no leave accrual permission").isZero();
                    assertThat(r.getBoolean(5)).isTrue();
                }
            }
        }
    }

    /**
     * V122 (historical Leave balance reconciliation) advances an installation at V121 that already holds reconciliation rows in the OLD status vocabulary: every row is mapped, the old CHECKs no longer
     * reject the new states, maker != checker is enforced by the database, the audit is append-only and the permissions are granted to the maker / checker roles only.
     */
    @Test void anExistingV121InstallationAdvancesThroughV122_mappingOldStatuses() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to121 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("121").load();
            assertThat(to121.migrate().success).isTrue();
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                st.execute("set session_replication_role = replica");   // foreign keys off (no employees are created); every CHECK constraint stays enforced
                long el = queryLong(st, "select id from leave_types where code = 'EL'");
                String[] old = {"PENDING", "RECONCILED", "EXCEPTION", "VERIFIED", "MIGRATED", "OUT_OF_SCOPE"};
                for (int i = 0; i < old.length; i++) {
                    boolean certified = old[i].equals("VERIFIED") || old[i].equals("MIGRATED");
                    st.execute("insert into leave_balance_reconciliations(employee_id, leave_type_id, balance_year, status, verified_at, proposed_opening_balance) values (9001, " + el + ", " + (2001 + i) + ", '" + old[i] + "', "
                            + (certified ? "now(), 12.5" : "null, null") + ")");
                }
                st.execute("set session_replication_role = origin");
            }
            Flyway to122 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("122").load();
            var result = to122.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(to122.info().current().getVersion().getVersion()).isEqualTo("122");
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                String[] expected = {"RECONCILIATION_REQUIRED", "RECONCILIATION_REQUIRED", "RECONCILIATION_REQUIRED", "VERIFIED", "UNIFIED_ACTIVE", "LEGACY"};
                for (int i = 0; i < expected.length; i++)
                    assertThat(queryString(st, "select status from leave_balance_reconciliations where balance_year = " + (2001 + i))).as("old status " + i).isEqualTo(expected[i]);
                assertThat(queryLong(st, "select count(*) from leave_balance_reconciliations where source_type is null and take_on_as_of_date is null and certified_at is null")).isEqualTo(6);

                assertThat(queryString(st, "select data_type from information_schema.columns where table_name = 'leave_balance_reconciliations' and column_name = 'status'")).as("still a varchar (Hibernate STRING)").isEqualTo("character varying");
                st.execute("set session_replication_role = replica");
                long el = queryLong(st, "select id from leave_types where code = 'EL'");
                // the new states are accepted, the old vocabulary is rejected
                st.execute("insert into leave_balance_reconciliations(employee_id, leave_type_id, balance_year, status) values (9001, " + el + ", 2010, 'RECONCILIATION_REQUIRED')");
                assertThatSqlFails(st, "insert into leave_balance_reconciliations(employee_id, leave_type_id, balance_year, status) values (9001, " + el + ", 2011, 'PENDING')", "ck_leave_reconciliation_status");
                // certification needs the take-on date and an independent checker (maker != checker) - enforced by the database as well
                assertThatSqlFails(st, "insert into leave_balance_reconciliations(employee_id, leave_type_id, balance_year, status, verified_at, proposed_opening_balance, certified_at, prepared_by_employee_id, verified_by_employee_id) "
                        + "values (9001, " + el + ", 2012, 'VERIFIED', now(), 5, now(), 9002, 9002)", "ck_leave_reconciliation");
                assertThatSqlFails(st, "insert into leave_balance_reconciliations(employee_id, leave_type_id, balance_year, status, verified_at, proposed_opening_balance, certified_at, prepared_by_employee_id, verified_by_employee_id) "
                        + "values (9001, " + el + ", 2013, 'VERIFIED', now(), 5, now(), 9002, 9003)", "ck_leave_reconciliation_take_on");
                st.execute("insert into leave_balance_reconciliations(employee_id, leave_type_id, balance_year, status, verified_at, proposed_opening_balance, certified_at, prepared_by_employee_id, verified_by_employee_id, take_on_as_of_date) "
                        + "values (9001, " + el + ", 2014, 'VERIFIED', now(), 5, now(), 9002, 9003, DATE '2014-01-01')");

                // append-only audit (replica mode also disables triggers, so it is switched off before the trigger is exercised)
                st.execute("set session_replication_role = origin");
                long id = queryLong(st, "select id from leave_balance_reconciliations where balance_year = 2010");
                st.execute("insert into leave_reconciliation_audit(reconciliation_id, action, new_status) values (" + id + ", 'PREPARED', 'RECONCILIATION_REQUIRED')");
                assertThatSqlFails(st, "update leave_reconciliation_audit set reason = 'x'", "LEAVE_RECONCILIATION_AUDIT_IMMUTABLE");
                assertThatSqlFails(st, "delete from leave_reconciliation_audit", "LEAVE_RECONCILIATION_AUDIT_IMMUTABLE");

                assertThat(queryLong(st, "select count(*) from permissions where code like 'LEAVE_RECONCILIATION_%'")).isEqualTo(4);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code like 'LEAVE_RECONCILIATION_%' and role_code in ('SYSTEM_ADMIN','SUPER_ADMIN')")).as("no implicit certification authority").isZero();
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_MAKER_PERS' and permission_code in ('LEAVE_RECONCILIATION_VIEW','LEAVE_RECONCILIATION_PREPARE')")).isEqualTo(2);
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_MAKER_PERS' and permission_code in ('LEAVE_RECONCILIATION_VERIFY','LEAVE_RECONCILIATION_ACTIVATE')")).as("the maker cannot certify or activate").isZero();
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_ADMIN_PERS' and permission_code in ('LEAVE_RECONCILIATION_VIEW','LEAVE_RECONCILIATION_VERIFY','LEAVE_RECONCILIATION_ACTIVATE')")).isEqualTo(3);
            }
        }
    }

    /**
     * V123 (Gate B, controlled Leave policy governance) advances an accepted V122 installation: the V118 rule data is preserved untouched, a rule version becomes immutable (only its lifecycle can move),
     * proposals enforce maker != checker and a one-way lifecycle, the audit is append-only, and the permissions are granted to the HR maker / checker only (never SYSTEM_ADMIN / SUPER_ADMIN).
     */
    @Test void anExistingV122InstallationAdvancesThroughV123_preservingRulesAndEnforcingGovernance() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to122 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("122").load();
            assertThat(to122.migrate().success).isTrue();
            long rulesBefore, evidenceBefore, activeBefore;
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                rulesBefore = queryLong(st, "select count(*) from leave_category_rules");
                evidenceBefore = queryLong(st, "select count(*) from leave_category_evidence_requirements");
                activeBefore = queryLong(st, "select count(*) from leave_category_rules where status = 'ACTIVE'");
                assertThat(rulesBefore).isGreaterThan(0);
            }
            Flyway to123 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("123").load();
            var result = to123.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(to123.info().current().getVersion().getVersion()).isEqualTo("123");
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                assertThat(queryLong(st, "select count(*) from leave_category_rules")).as("V118/V119 rule rows preserved").isEqualTo(rulesBefore);
                assertThat(queryLong(st, "select count(*) from leave_category_evidence_requirements")).isEqualTo(evidenceBefore);
                assertThat(queryLong(st, "select count(*) from leave_category_rules where status = 'ACTIVE'")).isEqualTo(activeBefore);
                assertThat(queryLong(st, "select count(*) from pg_trigger where tgname in ('trg_lcrule_version_protect','trg_lcer_protect','trg_lpcp_protect','trg_lpca_protect')")).isEqualTo(4);
                assertThat(queryLong(st, "select count(*) from information_schema.tables where table_name in ('leave_policy_change_proposals','leave_policy_change_audit')")).isEqualTo(2);
                assertThat(queryLong(st, "select count(*) from leave_policy_change_proposals") + queryLong(st, "select count(*) from leave_policy_change_audit")).as("no governance data is invented").isZero();

                // a rule version is history: values cannot be edited or deleted; the lifecycle can move (ACTIVE -> RETIRED) but never back
                long id = queryLong(st, "select id from leave_category_rules where status = 'ACTIVE' order by id limit 1");
                assertThatSqlFails(st, "update leave_category_rules set accounting_mode = 'BALANCE', pay_consequence = 'PAID', max_spell_days = coalesce(max_spell_days, 0) + 1 where id = " + id, "LEAVE_RULE_VERSION_IMMUTABLE");
                assertThatSqlFails(st, "delete from leave_category_rules where id = " + id, "LEAVE_RULE_VERSION_IMMUTABLE");
                assertThatSqlFails(st, "delete from leave_category_evidence_requirements", "LEAVE_RULE_VERSION_IMMUTABLE");
                st.execute("update leave_category_rules set status = 'RETIRED' where id = " + id);
                assertThatSqlFails(st, "update leave_category_rules set status = 'ACTIVE' where id = " + id, "cannot be reactivated");

                // proposals: maker != checker at the database, a decided proposal is immutable, the audit is append-only (foreign keys off - no employees are created)
                st.execute("set session_replication_role = replica");
                st.execute("insert into leave_policy_change_proposals(proposal_ref, rule_key, leave_type_id, employment_category, base_rule_id, base_version, proposed_version, proposed_changes, previous_values, effective_from, reason, reference, maker_employee_id) "
                        + "values ('LPC-T-1', 'X:REGULAR', 1, 'REGULAR', " + id + ", 1, 2, '{}'::jsonb, '{}'::jsonb, DATE '2041-01-01', 'r', 'ref', 9001)");
                assertThatSqlFails(st, "update leave_policy_change_proposals set status = 'REJECTED', checker_employee_id = 9001, decided_at = now(), decision_remarks = 'x' where proposal_ref = 'LPC-T-1'", "ck_lpcp_maker_checker");
                assertThatSqlFails(st, "update leave_policy_change_proposals set status = 'APPROVED', checker_employee_id = 9002, decided_at = now() where proposal_ref = 'LPC-T-1'", "ck_lpcp_decision");
                st.execute("update leave_policy_change_proposals set status = 'REJECTED', checker_employee_id = 9002, decided_at = now(), decision_remarks = 'no' where proposal_ref = 'LPC-T-1'");
                st.execute("set session_replication_role = origin");
                assertThatSqlFails(st, "update leave_policy_change_proposals set status = 'PROPOSED' where proposal_ref = 'LPC-T-1'", "LEAVE_POLICY_PROPOSAL_IMMUTABLE");
                assertThatSqlFails(st, "delete from leave_policy_change_proposals", "LEAVE_POLICY_PROPOSAL_IMMUTABLE");
                st.execute("set session_replication_role = replica");
                st.execute("insert into leave_policy_change_audit(proposal_id, proposal_ref, rule_key, action, status_after, previous_version, new_version, previous_snapshot, new_snapshot, changed_fields, effective_from, maker_employee_id, proposed_at, scope, correlation_id) "
                        + "select id, 'LPC-T-1', 'X:REGULAR', 'REJECTED', 'REJECTED', 1, 2, '{}'::jsonb, '{}'::jsonb, '[]'::jsonb, DATE '2041-01-01', 9001, now(), 'JCI-wide', 'LPC-T-1' from leave_policy_change_proposals");
                st.execute("set session_replication_role = origin");
                assertThatSqlFails(st, "update leave_policy_change_audit set reason = 'x'", "LEAVE_POLICY_AUDIT_IMMUTABLE");
                assertThatSqlFails(st, "delete from leave_policy_change_audit", "LEAVE_POLICY_AUDIT_IMMUTABLE");

                assertThat(queryLong(st, "select count(*) from permissions where code like 'LEAVE_POLICY_%'")).isEqualTo(3);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code like 'LEAVE_POLICY_%' and role_code in ('SYSTEM_ADMIN','SUPER_ADMIN','USER')")).as("no implicit HR policy authority").isZero();
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_MAKER_PERS' and permission_code in ('LEAVE_POLICY_VIEW','LEAVE_POLICY_PROPOSE')")).isEqualTo(2);
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_MAKER_PERS' and permission_code = 'LEAVE_POLICY_APPROVE'")).as("the maker cannot approve").isZero();
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_ADMIN_PERS' and permission_code in ('LEAVE_POLICY_VIEW','LEAVE_POLICY_APPROVE')")).isEqualTo(2);
                assertThat(queryLong(st, "select count(*) from role_permissions where role_code = 'HR_ADMIN_PERS' and permission_code = 'LEAVE_POLICY_PROPOSE'")).as("the checker cannot propose").isZero();
            }
        }
    }

    /**
     * V124 (Gate C, Leave -> Service Book) advances an accepted V123 installation: it only adds the SERVICE_BOOK_VIEW permission and its HR / Personnel grants. Nothing in the accepted V121-V123 objects is
     * touched, the Service Book's exactly-once index is still in place, and SYSTEM_ADMIN / SUPER_ADMIN / USER receive no Service Book authority.
     */
    @Test void anExistingV123InstallationAdvancesThroughV124_seedingServiceBookViewToHrOnly() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to123 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("123").load();
            assertThat(to123.migrate().success).isTrue();
            long rulesBefore, permissionsBefore;
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                rulesBefore = queryLong(st, "select count(*) from leave_category_rules");
                permissionsBefore = queryLong(st, "select count(*) from permissions");
                assertThat(queryLong(st, "select count(*) from permissions where code = 'SERVICE_BOOK_VIEW'")).isZero();
            }
            Flyway to124 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("124").load();
            var result = to124.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(to124.info().current().getVersion().getVersion()).isEqualTo("124");
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                assertThat(queryLong(st, "select count(*) from permissions")).as("exactly one permission added").isEqualTo(permissionsBefore + 1);
                assertThat(queryLong(st, "select count(*) from permissions where code = 'SERVICE_BOOK_VIEW'")).isEqualTo(1);
                assertThat(queryLong(st, "select count(*) from leave_category_rules")).as("accepted rule data untouched").isEqualTo(rulesBefore);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code = 'SERVICE_BOOK_VIEW' and role_code in ('HR_ADMIN','HR_ADMIN_PERS','HR_MAKER_PERS')")).isEqualTo(3);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code = 'SERVICE_BOOK_VIEW'")).as("no other role").isEqualTo(3);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code = 'SERVICE_BOOK_VIEW' and role_code in ('SYSTEM_ADMIN','SUPER_ADMIN','USER')")).as("no implicit Service Book authority").isZero();
                assertThat(queryLong(st, "select count(*) from pg_indexes where indexname = 'uq_service_book_leave_source'")).as("exactly-once index of the Service Book still in place").isEqualTo(1);
            }
        }
    }

    /**
     * V126 (PIMS Personal Particulars enhancement) advances an accepted V125 installation: the two new
     * controlled masters are seeded exactly once each (9 religions / 22 languages, minority classification
     * mapped per Spec Section 5), the six new employees columns are nullable (no legacy data fabricated),
     * the Service Book Number partial-unique index is in place and actually enforces uniqueness, and the
     * Height Feet/Inches CHECK constraints reject out-of-range/half-set values.
     */
    @Test void anExistingV125InstallationAdvancesThroughV126_seedingReligionAndLanguageMasters() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to125 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("125").load();
            assertThat(to125.migrate().success).isTrue();
            long employeesBefore;
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                employeesBefore = queryLong(st, "select count(*) from information_schema.columns where table_name = 'employees'");
                assertThat(queryLong(st, "select count(*) from information_schema.tables where table_name in ('religion_master','language_master')")).isZero();
            }
            Flyway to126 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("126").load();
            var result = to126.migrate();
            assertThat(result.success).isTrue();
            assertThat(result.migrationsExecuted).isEqualTo(1);
            assertThat(to126.info().current().getVersion().getVersion()).isEqualTo("126");
            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                assertThat(queryLong(st, "select count(*) from religion_master")).isEqualTo(9);
                assertThat(queryLong(st, "select count(*) from religion_master where minority_classification = 'MINORITY'")).isEqualTo(6);
                assertThat(queryLong(st, "select count(*) from religion_master where code = 'HINDU' and minority_classification = 'NON_MINORITY'")).isEqualTo(1);
                assertThat(queryLong(st, "select count(*) from religion_master where code in ('OTHER','UNDISCLOSED') and minority_classification = 'NOT_DETERMINABLE'")).isEqualTo(2);
                assertThat(queryLong(st, "select count(*) from language_master")).as("the 22 Eighth Schedule languages").isEqualTo(22);
                assertThat(queryLong(st, "select count(*) from information_schema.columns where table_name = 'employees'")).isEqualTo(employeesBefore + 6);
                assertThat(queryLong(st, "select count(*) from information_schema.columns where table_name = 'employees' "
                        + "and column_name in ('religion_id','height_feet','height_inches','service_book_number','mother_language_id','personal_mark_of_identification') and is_nullable = 'YES'"))
                        .as("no legacy employee data fabricated - every new column stays nullable").isEqualTo(6);
                assertThat(queryLong(st, "select count(*) from pg_indexes where indexname = 'uq_employees_service_book_number'")).isEqualTo(1);

                // foreign keys off (no employees are created) to exercise the CHECK/unique constraints directly
                st.execute("set session_replication_role = replica");
                st.execute("insert into employees (id, employee_code, cpf_ac_no, salutation, first_name, last_name, gender, date_of_birth, marital_status, nationality, "
                        + "pan_number, personal_email, phone, date_of_joining, department_id, designation_id, service_book_number) "
                        + "values (900001, 'PIMS-T-1', 'CPFT1', 'Mr.', 'Test', 'One', 'MALE', DATE '1990-01-01', 'SINGLE', 'Indian', 'ABCDE1234F', 't1@example.com', '9000000001', DATE '2020-01-01', 1, 1, 5001)");
                assertThatSqlFails(st, "insert into employees (id, employee_code, cpf_ac_no, salutation, first_name, last_name, gender, date_of_birth, marital_status, nationality, "
                        + "pan_number, personal_email, phone, date_of_joining, department_id, designation_id, service_book_number) "
                        + "values (900002, 'PIMS-T-2', 'CPFT2', 'Mr.', 'Test', 'Two', 'MALE', DATE '1990-01-01', 'SINGLE', 'Indian', 'FGHIJ5678K', 't2@example.com', '9000000002', DATE '2020-01-01', 1, 1, 5001)",
                        "uq_employees_service_book_number");
                assertThatSqlFails(st, "insert into employees (id, employee_code, cpf_ac_no, salutation, first_name, last_name, gender, date_of_birth, marital_status, nationality, "
                        + "pan_number, personal_email, phone, date_of_joining, department_id, designation_id, height_feet, height_inches) "
                        + "values (900003, 'PIMS-T-3', 'CPFT3', 'Mr.', 'Test', 'Three', 'MALE', DATE '1990-01-01', 'SINGLE', 'Indian', 'KLMNO9012P', 't3@example.com', '9000000003', DATE '2020-01-01', 1, 1, 5, 12)",
                        "ck_employees_height_inches_range");
                assertThatSqlFails(st, "insert into employees (id, employee_code, cpf_ac_no, salutation, first_name, last_name, gender, date_of_birth, marital_status, nationality, "
                        + "pan_number, personal_email, phone, date_of_joining, department_id, designation_id, height_feet) "
                        + "values (900004, 'PIMS-T-4', 'CPFT4', 'Mr.', 'Test', 'Four', 'MALE', DATE '1990-01-01', 'SINGLE', 'Indian', 'QRSTU3456V', 't4@example.com', '9000000004', DATE '2020-01-01', 1, 1, 5)",
                        "ck_employees_height_feet_inches_together");
                st.execute("set session_replication_role = origin");
            }
        }
    }

    private static long queryLong(Statement st, String sql) throws Exception { try (ResultSet r = st.executeQuery(sql)) { r.next(); return r.getLong(1); } }
    private static String queryString(Statement st, String sql) throws Exception { try (ResultSet r = st.executeQuery(sql)) { r.next(); return r.getString(1); } }
    private static void assertThatSqlFails(Statement st, String sql, String messagePart) {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> st.execute(sql)).hasMessageContaining(messagePart);
    }

    @Test void anEmptyDatabaseBootstrapsFromTheBaseline_withoutReplayingLegacyHistory_andWithoutOperationalData() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway flyway = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").load();
            var result = flyway.migrate();
            assertThat(result.success).isTrue();
            assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("138");

            List<String> applied = new ArrayList<>();
            for (MigrationInfo i : flyway.info().all()) if (i.getState().isApplied()) applied.add(i.getVersion() + ":" + i.getType());
            assertThat(applied.get(0)).as("the baseline, not V1").isEqualTo("117:SQL_BASELINE");
            assertThat(flyway.info().all()).filteredOn(i -> i.getVersion() != null && i.getVersion().getMajorAsString().matches("\\d+") && Integer.parseInt(i.getVersion().getMajorAsString()) < 117)
                    .allSatisfy(i -> assertThat(i.getState()).isIn(MigrationState.BELOW_BASELINE, MigrationState.BASELINE_IGNORED));

            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                Set<String> nonEmpty = new TreeSet<>();
                try (ResultSet tables = st.executeQuery("select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE' and table_name <> 'flyway_schema_history'")) {
                    List<String> names = new ArrayList<>();
                    while (tables.next()) names.add(tables.getString(1));
                    for (String t : names) try (Statement s2 = c.createStatement(); ResultSet r = s2.executeQuery("select count(*) from \"" + t + "\"")) { r.next(); if (r.getLong(1) > 0) nonEmpty.add(t); }
                }
                assertThat(nonEmpty).as("only baseline reference data exists: no employees, users, credentials, transactions, audit or staging rows").isEqualTo(SEEDED);
                assertThat(queryLong(st, "select count(*) from information_schema.tables where table_schema='public' and table_name in ('privacy_notices','privacy_notice_acknowledgements','personal_file_security_intakes','security_event_stream_heads','security_events')"))
                        .as("all five V137 security-admission schema definitions exist").isEqualTo(5);
                assertThat(queryLong(st, "select count(*) from information_schema.tables where table_schema='public' and table_name in ('retention_policy_revisions','employee_document_retention_applications','employee_document_holds','employee_document_dispositions','employee_document_purge_attempts')"))
                        .as("all five V138 retention, hold, disposition and purge-governance schema definitions exist").isEqualTo(5);
                assertThat(queryLong(st, "select count(*) from privacy_notices") + queryLong(st, "select count(*) from privacy_notice_acknowledgements") + queryLong(st, "select count(*) from personal_file_security_intakes") + queryLong(st, "select count(*) from security_event_stream_heads") + queryLong(st, "select count(*) from security_events"))
                        .as("clean bootstrap fabricates no V137 operational security activity").isZero();
                assertThat(queryLong(st, "select count(*) from retention_policy_revisions") + queryLong(st, "select count(*) from employee_document_retention_applications") + queryLong(st, "select count(*) from employee_document_holds") + queryLong(st, "select count(*) from employee_document_dispositions") + queryLong(st, "select count(*) from employee_document_purge_attempts"))
                        .as("clean bootstrap fabricates no V138 retention, hold, disposition or purge activity").isZero();
                assertThat(queryLong(st, "select count(*) from permissions where code in ('PERSONAL_FILE_SECURITY_CONFIG','PERSONAL_FILE_SECURITY_REVIEW','PERSONAL_FILE_HOLD_ADMIN','PERSONAL_FILE_DISPOSITION_REQUEST','PERSONAL_FILE_PURGE_APPROVE','PERSONAL_FILE_PURGE_EXECUTE')"))
                        .as("P3/P4 security and governance permissions are seeded but deliberately unassigned").isEqualTo(6);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code in ('PERSONAL_FILE_SECURITY_CONFIG','PERSONAL_FILE_SECURITY_REVIEW','PERSONAL_FILE_HOLD_ADMIN','PERSONAL_FILE_DISPOSITION_REQUEST','PERSONAL_FILE_PURGE_APPROVE','PERSONAL_FILE_PURGE_EXECUTE')")).isZero();
                try (ResultSet r = st.executeQuery("select count(*) from information_schema.tables where table_schema='public' and table_name ~ '^(stg_|staging_(employees|emp_scale))'")) { r.next(); assertThat(r.getInt(1)).as("import staging tables are not part of a fresh install").isZero(); }
            }
        }
    }
}
