package in.gov.jci.hrms.testsupport;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

/**
 * Supplies the datasource of every Spring test context from {@link IsolatedPostgres} (highest precedence, so application.yml, environment variables and profiles
 * cannot redirect the tests to the shared development database) and activates the 'test' profile. The container is started LAZILY - only when a context actually
 * asks for a datasource - so web/unit slices never start Docker. Registered in the test META-INF/spring.factories.
 */
public class IsolatedDatabaseEnvironmentPostProcessor implements EnvironmentPostProcessor {
    static final String SOURCE_NAME = "isolatedPostgresTestDatasource";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        // SmtpEmailService is switched on by this OS variable (MailConfig reads it straight from the environment): a test run must never be able to send real mail.
        String smtp = System.getenv("HRMS_SMTP_PASSWORD");
        if (smtp != null && !smtp.isBlank()) {
            throw new IllegalStateException("INTEGRATION TEST SAFETY ABORT: HRMS_SMTP_PASSWORD is set, which would switch the tests to the real SMTP sender. Unset it for test runs.");
        }
        environment.addActiveProfile("test");
        environment.getPropertySources().addFirst(new PropertySource<Object>(SOURCE_NAME, new Object()) {
            @Override public Object getProperty(String name) {
                return switch (name) {
                    case "spring.datasource.url" -> IsolatedPostgres.url();
                    case "spring.datasource.username" -> IsolatedPostgres.username();
                    case "spring.datasource.password" -> IsolatedPostgres.password();
                    default -> null;
                };
            }
        });
    }
}
