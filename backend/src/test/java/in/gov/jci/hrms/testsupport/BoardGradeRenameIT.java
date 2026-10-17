package in.gov.jci.hrms.testsupport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class BoardGradeRenameIT {
    @Test void renamesBoardCodesWithoutChangingIdentityPayOrAudit() {
        String serverUrl = IsolatedPostgres.url();
        JdbcTemplate admin = new JdbcTemplate(new DriverManagerDataSource(serverUrl, IsolatedPostgres.username(), IsolatedPostgres.password()));
        String name = "jcihrms_it_grade_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        admin.execute("create database " + name);
        String url = serverUrl.replaceFirst("/jcihrms_it_[a-z0-9_]+", "/" + name);
        try {
            migrate(url, "173");
            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password()));
            var grades = jdbc.queryForList("SELECT id,minimum_basic,maximum_basic,cadre,hierarchy_level FROM grade_scale_master WHERE scale_code IN ('E8','E9') ORDER BY id");
            var audit = jdbc.queryForList("SELECT * FROM audit_logs ORDER BY id");
            jdbc.execute("ALTER TABLE regular_pay_fixations ADD CONSTRAINT test_board_scale_fk FOREIGN KEY (scale_code) REFERENCES grade_scale_master(scale_code)");
            migrate(url, "173.1");
            assertThat(jdbc.queryForList("SELECT id,minimum_basic,maximum_basic,cadre,hierarchy_level FROM grade_scale_master WHERE scale_code IN ('BLC-D','BLC-C') ORDER BY id")).isEqualTo(grades);
            assertThat(jdbc.queryForObject("SELECT scale_code FROM grade_scale_master WHERE id=1", String.class)).isEqualTo("BLC-C");
            assertThat(jdbc.queryForObject("SELECT scale_code FROM grade_scale_master WHERE id=2", String.class)).isEqualTo("BLC-D");
            assertThat(jdbc.queryForList("SELECT * FROM audit_logs ORDER BY id")).isEqualTo(audit);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM grade_scale_master WHERE scale_code IN ('E8','E9')", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT condeferrable FROM pg_constraint WHERE conname='test_board_scale_fk'", Boolean.class)).isFalse();
        } finally { admin.execute("drop database " + name + " with (force)"); }
    }
    private void migrate(String url, String target) {
        Flyway.configure().dataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password()).target(target).cleanDisabled(true).load().migrate();
    }
}
