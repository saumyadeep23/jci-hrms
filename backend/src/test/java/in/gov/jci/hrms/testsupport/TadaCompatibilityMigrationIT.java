package in.gov.jci.hrms.testsupport;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the real migration with clean and already-provisioned TA/DA tables. */
class TadaCompatibilityMigrationIT {
    @Test void cleanInstallationDoesNotInventEntitlements() { exercise(false); }
    @Test void existingPolicyAnd59RowsRemainUnchanged() { exercise(true); }

    private void exercise(boolean existing) {
        String server = IsolatedPostgres.url();
        JdbcTemplate admin = jdbc(server);
        String db = "jcihrms_it_tada_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        admin.execute("create database " + db);
        String url = server.replaceFirst("/jcihrms_it_[a-z0-9_]+", "/" + db);
        try {
            migrate(url, "174");
            JdbcTemplate sql = jdbc(url);
            String before = null;
            if (existing) {
                // Provision the externally-owned schema using only the DDL prefix of V175.
                String source;
                try (var stream = getClass().getResourceAsStream("/db/migration/V175__tada_journey_entitlement.sql")) {
                    source = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) { throw new IllegalStateException(e); }
                sql.execute(source.substring(0, source.indexOf("-- IF NOT EXISTS")));
                sql.execute("insert into tada_policy(policy_code,policy_name,office_order_no,office_order_date,effective_from,status) values ('TEST_EXISTING','Preservation fixture','TEST/ORDER','2017-04-17','2017-04-01','ACTIVE')");
                // Synthetic preservation rows, not a production entitlement policy.
                sql.execute("insert into tada_journey_entitlement(policy_id,grade_scale_id,journey_mode,travel_category,admissible,travel_class_code,travel_class_label) select p.id,g.id,m.mode,m.category,true,'TEST_CLASS','Test class' from tada_policy p cross join grade_scale_master g cross join (values ('RAIL','CONVENTIONAL'),('RAIL','CHAIR_CAR'),('AIR','STANDARD'),('WATER','STANDARD')) m(mode,category) order by g.id,m.mode,m.category limit 59");
                assertThat(sql.queryForObject("select count(*) from tada_journey_entitlement", Integer.class)).isEqualTo(59);
                before = fingerprint(sql);
            }
            migrate(url, "175");
            assertThat(sql.queryForObject("select count(*) from information_schema.columns where table_name='ltc_applications' and column_name in ('journey_mode','travel_category','journey_business_date')", Integer.class)).isEqualTo(3);
            assertThat(sql.queryForObject("select count(*) from information_schema.columns where table_name='ltc_sanction_ledger' and column_name='tada_journey_snapshot'", Integer.class)).isEqualTo(1);
            if (existing) assertThat(fingerprint(sql)).isEqualTo(before);
            else assertThat(sql.queryForObject("select count(*) from tada_policy", Integer.class)).isZero();
        } finally { admin.execute("drop database " + db + " with (force)"); }
    }
    private String fingerprint(JdbcTemplate sql) {
        return sql.queryForObject("select (select jsonb_agg(to_jsonb(p) order by id)::text from tada_policy p) || (select jsonb_agg(to_jsonb(e) order by id)::text from tada_journey_entitlement e)", String.class);
    }
    private JdbcTemplate jdbc(String url) { return new JdbcTemplate(new DriverManagerDataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password())); }
    private void migrate(String url, String target) { Flyway.configure().dataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password()).target(target).cleanDisabled(true).load().migrate(); }
}
