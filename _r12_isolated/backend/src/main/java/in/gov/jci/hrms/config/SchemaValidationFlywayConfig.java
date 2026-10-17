package in.gov.jci.hrms.config;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * The {@code schema-validation} profile (see {@code application-schema-validation.yml}) is a read-only inspection of
 * a database: Flyway must never migrate it. This replaces Spring Boot's default strategy (clean/migrate) with
 * {@link Flyway#validate()}, which verifies every applied migration's checksum against the migration files on the
 * classpath and fails on failed, missing, out-of-order or pending migrations - and writes nothing.
 *
 * <p>Exists only under that profile; the normal application start is unchanged.
 */
@Configuration
@Profile("schema-validation")
public class SchemaValidationFlywayConfig {

    private static final Logger log = LoggerFactory.getLogger(SchemaValidationFlywayConfig.class);

    @Bean
    public FlywayMigrationStrategy validateOnlyFlywayMigrationStrategy() {
        return (Flyway flyway) -> {
            log.info("schema-validation: Flyway VALIDATE ONLY (target {}); no migration will be applied.",
                    flyway.getConfiguration().getTarget());
            flyway.validate();
            log.info("schema-validation: Flyway validation passed; current version {}.",
                    flyway.info().current() == null ? "none" : flyway.info().current().getVersion());
        };
    }
}
