package in.gov.jci.hrms.security.onboarding;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Thin startup wiring for SystemAdminBootstrapService - kept separate so the service itself stays unit-testable without a Spring context.
 * On unless {@code hrms.bootstrap.enabled=false} (the {@code schema-validation} profile turns it off: that start must not write to the database).
 */
@Component
@ConditionalOnProperty(name = "hrms.bootstrap.enabled", havingValue = "true", matchIfMissing = true)
public class SystemAdminBootstrapRunner implements CommandLineRunner {

    private final SystemAdminBootstrapService bootstrapService;
    private final long bootstrapEmployeeId;

    public SystemAdminBootstrapRunner(SystemAdminBootstrapService bootstrapService,
                                       @Value("${hrms.bootstrap.system-admin-employee-id:8}") long bootstrapEmployeeId) {
        this.bootstrapService = bootstrapService;
        this.bootstrapEmployeeId = bootstrapEmployeeId;
    }

    @Override
    public void run(String... args) {
        bootstrapService.ensureBootstrapAdmin(bootstrapEmployeeId);
    }
}
