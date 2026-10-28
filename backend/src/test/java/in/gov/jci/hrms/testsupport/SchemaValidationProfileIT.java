package in.gov.jci.hrms.testsupport;

import in.gov.jci.hrms.HrmsApplication;
import in.gov.jci.hrms.config.SchedulingConfig;
import in.gov.jci.hrms.security.auth.SystemAdminPasswordSetupRunner;
import in.gov.jci.hrms.security.onboarding.SystemAdminBootstrapRunner;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.web.context.WebApplicationContext;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves the {@code schema-validation} profile does what its header promises, against a DISPOSABLE database only (created here inside the
 * Testcontainers server as {@code jcihrms_it_val_*}; the test guard refuses any other datasource, so nothing here can reach the shared
 * jcihrms database): no web layer, no bootstrap runners, no scheduling, Hibernate validate, Flyway validate-only - and that validation really
 * fails (and changes nothing) when a checksum is wrong or a migration is missing from the history.
 *
 * <p>Two separate version numbers are in play here, deliberately not the same thing:
 * <ul>
 *   <li>The DISPOSABLE database's own migration level, set up in {@link #prepareDisposableDatabaseAtExactly275()} - bumped 274 -&gt; 275 for
 *       the Payments &amp; Remittance Workspace's liability-wide investigation-freeze migration (V275: {@code remittance_items.under_investigation},
 *       and {@code source_type}/{@code source_id} on {@code remittance_duplicate_payment_exceptions}), the same code-only test update this
 *       file's history already shows for every batch of migrations since (e.g. V146-&gt;V147, V154-&gt;V156). It must track the current
 *       migration-file head so that "nothing is pending" holds.</li>
 *   <li>The {@code schema-validation} PROFILE's own configured target, {@code spring.flyway.target} in
 *       {@code application-schema-validation.yml} (currently {@code "215"}) - the release-gated, explicitly-approved validated baseline for
 *       whatever real database this profile is ever pointed at. Its own header comment is explicit that raising it is a release decision, not
 *       a code change tied to how many migrations exist - this task's new V272-V275 do NOT bump it, and this test's own assertion of it stays
 *       at 215 accordingly.</li>
 * </ul>
 */
class SchemaValidationProfileIT {

    private static String validationUrl;
    private static String validationDbName;
    private static JdbcTemplate jdbc;
    private static JdbcTemplate serverAdmin;

    @BeforeAll
    static void prepareDisposableDatabaseAtExactly275() {
        String url = IsolatedPostgres.url();
        serverAdmin = new JdbcTemplate(new DriverManagerDataSource(url, IsolatedPostgres.username(), IsolatedPostgres.password()));
        validationDbName = "jcihrms_it_val_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        serverAdmin.execute("create database " + validationDbName);
        validationUrl = url.replaceFirst("/jcihrms_it_[a-z0-9_]+", "/" + validationDbName);
        Flyway.configure().dataSource(validationUrl, IsolatedPostgres.username(), IsolatedPostgres.password())
                .target("275").cleanDisabled(true).load().migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(validationUrl, IsolatedPostgres.username(), IsolatedPostgres.password()));
    }

    @AfterAll
    static void dropDisposableDatabase() {
        if (serverAdmin != null && validationDbName != null) {
            serverAdmin.execute("drop database if exists " + validationDbName + " with (force)");
        }
    }

    @AfterEach
    void restoreHistory() {
        if (Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass('fsh_backup') is not null", Boolean.class))) {
            jdbc.execute("delete from flyway_schema_history");
            jdbc.execute("insert into flyway_schema_history select * from fsh_backup");
            jdbc.execute("drop table fsh_backup");
        }
    }

    private ConfigurableApplicationContext startValidationContext() {
        return new SpringApplicationBuilder(HrmsApplication.class)
                .profiles("schema-validation")
                // wins over the test post-processor's datasource url: this profile is exercised against its own disposable database at 151
                .initializers(ctx -> ctx.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("validationDatabase", Map.of("spring.datasource.url", validationUrl))))
                .run();
    }

    private void backupHistory() {
        jdbc.execute("create table fsh_backup as select * from flyway_schema_history");
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    @Test
    void startsAsANonWebContext_withoutBootstrapRunnersOrScheduling_pinnedToFlyway215_andWritesNothing() {
        long history = count("flyway_schema_history"), users = count("application_users"),
                assignments = count("user_role_assignments"), audit = count("audit_logs");

        try (ConfigurableApplicationContext ctx = startValidationContext()) {
            assertThat(ctx).isNotInstanceOf(WebApplicationContext.class);
            assertThat(ctx.getEnvironment().getProperty("spring.main.web-application-type")).isEqualTo("none");

            assertThat(ctx.getBeanNamesForType(SystemAdminBootstrapRunner.class)).isEmpty();
            assertThat(ctx.getBeanNamesForType(SystemAdminPasswordSetupRunner.class)).isEmpty();
            assertThat(ctx.getBeanNamesForType(SchedulingConfig.class)).isEmpty();
            assertThat(ctx.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();

            assertThat(ctx.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
            assertThat(ctx.getEnvironment().getProperty("spring.flyway.validate-on-migrate")).isEqualTo("true");
            // The PROFILE's own release-gated pin (application-schema-validation.yml), not the disposable
            // database's migration level above - see this class's own javadoc for why these differ.
            assertThat(ctx.getBean(Flyway.class).getConfiguration().getTarget()).isEqualTo(MigrationVersion.fromVersion("215"));
            assertThat(ctx.getBean(Flyway.class).getConfiguration().isCleanDisabled()).isTrue();
        }

        assertThat(count("flyway_schema_history")).isEqualTo(history);
        assertThat(count("application_users")).isEqualTo(users);
        assertThat(count("user_role_assignments")).isEqualTo(assignments);
        assertThat(count("audit_logs")).isEqualTo(audit);
    }

    @Test
    void theProfileNeverMigrates_theHistoryIsLeftExactlyAsFound() {
        Flyway unpinned = Flyway.configure().dataSource(validationUrl, IsolatedPostgres.username(), IsolatedPostgres.password()).load();
        // the disposable database is at 275 (this build's schema): nothing is pending for an unpinned Flyway ...
        assertThat(Arrays.stream(unpinned.info().pending()).map(MigrationInfo::getVersion).map(MigrationVersion::getVersion)).isEmpty();

        // ... and the pinned, validate-only profile starts and leaves the history untouched
        long history = count("flyway_schema_history");
        try (ConfigurableApplicationContext ctx = startValidationContext()) {
            assertThat(ctx.isActive()).isTrue();
        }
        assertThat(count("flyway_schema_history")).isEqualTo(history);
        assertThat(jdbc.queryForObject("select max(version::int) from flyway_schema_history where version ~ '^[0-9]+$'", Integer.class)).isEqualTo(275);
    }

    @Test
    void failsWhenAnAppliedMigrationsChecksumDoesNotMatchItsFile() {
        backupHistory();
        jdbc.update("update flyway_schema_history set checksum = checksum + 1 where version = '145'");

        assertThatThrownBy(this::startValidationContext)
                .hasStackTraceContaining("Validate failed")
                .hasStackTraceContaining("checksum");
    }

    @Test
    void reportsRatherThanAppliesAMigrationMissingFromTheHistory() {
        backupHistory();
        jdbc.update("delete from flyway_schema_history where version = '145'");

        assertThatThrownBy(this::startValidationContext)
                .hasStackTraceContaining("Validate failed");

        // validate-only: the profile must not have re-applied V145 by itself
        assertThat(jdbc.queryForList("select version from flyway_schema_history where version = '145'", String.class)).isEmpty();
    }

    @Test
    void failsOnAFailedMigrationRecordedInTheHistory() {
        backupHistory();
        jdbc.update("update flyway_schema_history set success = false where version = '145'");

        assertThatThrownBy(this::startValidationContext).hasStackTraceContaining("Validate failed");
    }
}
