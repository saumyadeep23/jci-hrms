package in.gov.jci.hrms.testsupport;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V207 (TA/DA rate master governance). Migrates only to V199 - the official chain's V200+ "esb
 * legacy compatibility" migrations assume a pre-Flyway legacy esb_master shape that a from-scratch
 * clean install never has, which breaks a full clean replay independently of this change (see
 * CleanDatabaseBootstrapIT's own stale "138" head assertion - the same pre-existing gap). V207
 * itself only touches tada_rate_master/permissions/role_permissions, all present well before
 * V199, so its own SQL is applied directly here and verified against a real Postgres.
 */
class TadaRateMasterGovernanceMigrationIT {
    static { if (System.getProperty("api.version") == null) System.setProperty("api.version", "1.44"); }

    @Test void cleanInstallReachesV207WithGovernanceSchemaAndPermissions() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16")).withDatabaseName("jcihrms_it_" + suffix)
                .withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString())) {
            pg.start();
            TestDatabaseGuard.verify(pg.getJdbcUrl());
            Flyway to199 = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").target("199").load();
            assertThat(to199.migrate().success).isTrue();

            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
            String v207;
            try (var stream = getClass().getResourceAsStream("/db/migration/V207__tada_rate_master_governance.sql")) {
                v207 = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
            jdbc.execute(v207);

            try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()); Statement st = c.createStatement()) {
                assertThat(queryLong(st, "select count(*) from information_schema.columns where table_name = 'tada_rate_master' "
                        + "and column_name in ('version','effective_from','effective_to','status','submitted_by','verified_by','published_by','published_at','superseded_at')"))
                        .isEqualTo(9);
                assertThat(queryLong(st, "select count(*) from information_schema.tables where table_name = 'tada_master_change_requests'")).isEqualTo(1);
                assertThat(queryLong(st, "select count(*) from permissions where code in "
                        + "('TADA_MASTER_VIEW','TADA_MASTER_SUBMIT','TADA_MASTER_VERIFY','TADA_MASTER_PUBLISH')")).isEqualTo(4);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code like 'TADA_MASTER_%'")).isEqualTo(8);
                assertThat(queryLong(st, "select count(*) from role_permissions where permission_code like 'TADA_MASTER_%' and role_code not in ('HR_ADMIN','HR_ADMIN_BILL')"))
                        .as("no other role, especially no Finance role, gets TA/DA master-edit rights").isZero();
                assertThat(queryLong(st, "select count(*) from pg_indexes where indexname = 'uq_tada_rate_master_designation_city_published'")).isEqualTo(1);
                assertThat(queryLong(st, "select count(*) from pg_indexes where indexname = 'uq_tada_rate_master_designation_city_active'")).as("old index replaced").isZero();

                // History preservation: a SUPERSEDED row and its PUBLISHED replacement may coexist for the same designation+city_class...
                st.execute("insert into designations(title) values ('Test Designation')");
                long designationId = queryLong(st, "select id from designations where title = 'Test Designation'");
                st.execute("insert into tada_rate_master(designation_id, city_class, room_rent_ceiling, daily_allowance_ceiling, is_active, effective_from, status) "
                        + "values (" + designationId + ", 'X', 1000, 500, false, DATE '2017-01-01', 'SUPERSEDED')");
                st.execute("insert into tada_rate_master(designation_id, city_class, room_rent_ceiling, daily_allowance_ceiling, is_active, effective_from, status, version) "
                        + "values (" + designationId + ", 'X', 1200, 600, true, DATE '2027-01-01', 'PUBLISHED', 2)");
                assertThat(queryLong(st, "select count(*) from tada_rate_master where designation_id = " + designationId + " and city_class = 'X'"))
                        .as("both rows remain queryable").isEqualTo(2);

                // ...but two simultaneously PUBLISHED rows for the same pair are rejected.
                assertThatThrownBy(() -> st.execute("insert into tada_rate_master(designation_id, city_class, room_rent_ceiling, daily_allowance_ceiling, is_active, effective_from, status, version) "
                        + "values (" + designationId + ", 'X', 1300, 700, true, DATE '2028-01-01', 'PUBLISHED', 3)"))
                        .hasMessageContaining("uq_tada_rate_master_designation_city_published");
            }
        }
    }

    private static long queryLong(Statement st, String sql) throws Exception {
        try (var r = st.executeQuery(sql)) { r.next(); return r.getLong(1); }
    }
}
