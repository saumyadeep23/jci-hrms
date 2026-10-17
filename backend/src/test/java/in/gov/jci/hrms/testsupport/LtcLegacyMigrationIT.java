package in.gov.jci.hrms.testsupport;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class LtcLegacyMigrationIT {
    @Test void preservesEmptyLegacyTableAndDependentForeignKeys() {
        String serverUrl = IsolatedPostgres.url();
        JdbcTemplate admin = new JdbcTemplate(new DriverManagerDataSource(serverUrl, IsolatedPostgres.username(), IsolatedPostgres.password()));
        String name = "jcihrms_it_ltc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        admin.execute("create database " + name);
        String url = serverUrl.replaceFirst("/jcihrms_it_[a-z0-9_]+", "/" + name);
        try {
            FlyDtoMigration(url, "171");
            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password()));
            jdbc.execute("CREATE TABLE ltc_applications (id BIGSERIAL PRIMARY KEY, application_number varchar(60) NOT NULL)");
            jdbc.execute("CREATE TABLE legacy_ltc_child (id bigint PRIMARY KEY, application_id bigint REFERENCES ltc_applications(id))");
            FlyDtoMigration(url, "172");
            assertThat(jdbc.queryForObject("SELECT to_regclass('ltc_applications_legacy') IS NOT NULL", Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name='ltc_applications' AND column_name='entitlement_id'", Integer.class)).isEqualTo(1);
            assert_that_legacy_dependency(jdbc);
        } finally {
            admin.execute("drop database " + name + " with (force)");
        }
    }
    private void assert_that_legacy_dependency(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT confrelid::regclass::text FROM pg_constraint WHERE conrelid='legacy_ltc_child'::regclass AND contype='f'", String.class)).isEqualTo("ltc_applications_legacy");
    }
    private void FlyDtoMigration(String url, String target) {
        Flyway.configure().dataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password()).target(target).cleanDisabled(true).load().migrate();
    }
}
