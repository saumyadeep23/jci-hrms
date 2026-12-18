package in.gov.jci.hrms.testsupport;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Proves the effective Spring test datasource is the disposable database (never 'jcihrms') and that Flyway built the schema there. */
@SpringBootTest
class IsolatedDatabaseIT {
    @Autowired JdbcTemplate jdbc; @Autowired Environment env;

    @Test void persistingTestsRunInTheDisposableDatabase_notTheSharedDevDatabase() {
        assertThat(env.getActiveProfiles()).contains("test");
        String db = jdbc.queryForObject("select current_database()", String.class);
        assertThat(db).matches("jcihrms_it_[a-z0-9_]+").isNotEqualTo("jcihrms");
        // Clean-database path: Flyway applied the authoritative baseline B117 (SQL_BASELINE) and did NOT replay the legacy V1..V116; anything after 117 is a forward migration.
        assertThat(jdbc.queryForList("select version || ':' || type from flyway_schema_history where success and version::int <= 117 order by installed_rank", String.class)).containsExactly("117:SQL_BASELINE");
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where version::int < 117", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from roles", Integer.class)).as("Baseline roles plus the IPR Vigilance Officer and CVO roles (V294)").isEqualTo(23);
    }
}
