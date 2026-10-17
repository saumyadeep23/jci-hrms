package in.gov.jci.hrms.security.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Thin startup wiring for SystemAdminPasswordSetupService - same split as
 * SystemAdminBootstrapRunner/SystemAdminBootstrapService, for the same reason (keep the actual
 * logic unit-testable without a Spring context). Ordered after the default (SystemAdminBootstrapRunner
 * has no explicit @Order) so the bootstrap admin's ApplicationUser/role assignments are as fresh as
 * possible before this runs - though SystemAdminPasswordSetupService also calls
 * SystemAdminBootstrapService itself first, so correctness never actually depends on this ordering.
 *
 * <p>On unless {@code hrms.bootstrap.enabled=false} (the {@code schema-validation} profile turns it off: that start must neither write
 * to the database nor send mail).
 */
@Component
@Order(100)
@ConditionalOnProperty(name = "hrms.bootstrap.enabled", havingValue = "true", matchIfMissing = true)
public class SystemAdminPasswordSetupRunner implements CommandLineRunner {

    private final SystemAdminPasswordSetupService passwordSetupService;
    private final long bootstrapEmployeeId;
    /** Opt-in, one-shot override for "the previously-issued token is known-compromised, resend now" - see SystemAdminPasswordSetupService#ensureInitialPasswordSetupEmailSent(Long, boolean). Defaults false so an ordinary restart stays idempotent/silent, exactly as before. */
    private final boolean forceReissue;

    public SystemAdminPasswordSetupRunner(SystemAdminPasswordSetupService passwordSetupService,
                                           @Value("${hrms.bootstrap.system-admin-employee-id:8}") long bootstrapEmployeeId,
                                           @Value("${hrms.bootstrap.force-password-setup-reissue:false}") boolean forceReissue) {
        this.passwordSetupService = passwordSetupService;
        this.bootstrapEmployeeId = bootstrapEmployeeId;
        this.forceReissue = forceReissue;
    }

    @Override
    public void run(String... args) {
        passwordSetupService.ensureInitialPasswordSetupEmailSent(bootstrapEmployeeId, forceReissue);
    }
}
