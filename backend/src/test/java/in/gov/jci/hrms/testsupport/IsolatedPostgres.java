package in.gov.jci.hrms.testsupport;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

/**
 * The disposable PostgreSQL database of the integration tests. One Testcontainers container per JVM, started lazily on the first datasource request, with a
 * random database name ({@code jcihrms_it_<hex>}), random user and random password - nothing is hard-coded and nothing points at a developer database.
 * Flyway (the application's own, unmodified migration chain) initialises it when the Spring context starts; the container is discarded at JVM exit.
 *
 * Escape hatch for environments without Docker: {@code HRMS_TEST_DATABASE_URL} may name an already provisioned DISPOSABLE database (it must still satisfy
 * {@link TestDatabaseGuard}); {@code HRMS_TEST_DATABASE_USER} / {@code HRMS_TEST_DATABASE_PASSWORD} supply its credentials.
 */
public final class IsolatedPostgres {
    private static PostgreSQLContainer<?> container;
    private static String url, user, password;

    static {
        // Testcontainers' docker-java client defaults to Docker API 1.32; current Docker Engines (min API 1.40) answer 400 to it. 1.44 is understood by Docker 25+.
        if (System.getProperty("api.version") == null) System.setProperty("api.version", "1.44");
    }

    private IsolatedPostgres() { }

    public static synchronized String url() { resolve(); return url; }
    public static synchronized String username() { resolve(); return user; }
    public static synchronized String password() { resolve(); return password; }

    private static void resolve() {
        if (url != null) return;
        String override = System.getenv("HRMS_TEST_DATABASE_URL");
        if (override != null && !override.isBlank()) {
            TestDatabaseGuard.verify(override);                       // an override must itself be a disposable database
            user = System.getenv("HRMS_TEST_DATABASE_USER"); password = System.getenv("HRMS_TEST_DATABASE_PASSWORD");
            if (user == null || user.isBlank() || password == null) {
                throw new IllegalStateException("INTEGRATION TEST SAFETY ABORT: HRMS_TEST_DATABASE_URL requires explicit HRMS_TEST_DATABASE_USER / HRMS_TEST_DATABASE_PASSWORD (no fallback to application.yml credentials).");
            }
            url = override;
            return;
        }
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        container = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16"))
                .withDatabaseName("jcihrms_it_" + suffix).withUsername("it_" + suffix).withPassword(UUID.randomUUID().toString());
        container.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { if (container != null) container.stop(); }));
        url = container.getJdbcUrl() + "&serverTimezone=UTC";
        user = container.getUsername(); password = container.getPassword();
        TestDatabaseGuard.verify(url);
    }
}
