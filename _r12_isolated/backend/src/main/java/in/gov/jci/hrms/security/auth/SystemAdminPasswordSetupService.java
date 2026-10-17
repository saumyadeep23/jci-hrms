package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.security.onboarding.SystemAdminBootstrapService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Startup-time (SystemAdminPasswordSetupRunner) mechanism for getting the bootstrap SYSTEM_ADMIN
 * (employee_id = hrms.bootstrap.system-admin-employee-id, "employee 8") their initial password
 * setup email - deliberately NOT an HTTP endpoint (there is no admin who could call a
 * permission-gated one yet, and this must never become "email anyone an arbitrary setup link").
 * Delegates account existence/ACTIVE-ness to SystemAdminBootstrapService first (idempotent, same
 * as every app restart already does) so this never has to duplicate or race that logic, then hands
 * off to InitialPasswordSetupService - the exact same eligibility/token/email path every future
 * onboarded employee will also go through via UserOnboardingService.activate().
 */
@Service
public class SystemAdminPasswordSetupService {

    private static final Logger log = LoggerFactory.getLogger(SystemAdminPasswordSetupService.class);

    private final SystemAdminBootstrapService bootstrapService;
    private final ApplicationUserRepository userRepository;
    private final InitialPasswordSetupService initialPasswordSetupService;

    public SystemAdminPasswordSetupService(SystemAdminBootstrapService bootstrapService, ApplicationUserRepository userRepository,
                                            InitialPasswordSetupService initialPasswordSetupService) {
        this.bootstrapService = bootstrapService;
        this.userRepository = userRepository;
        this.initialPasswordSetupService = initialPasswordSetupService;
    }

    public void ensureInitialPasswordSetupEmailSent(Long bootstrapEmployeeId) {
        ensureInitialPasswordSetupEmailSent(bootstrapEmployeeId, false);
    }

    /**
     * forceReissue=true supersedes any still-live pending setup token and sends a new one even
     * though one was already issued - for when that prior token is known-compromised (see
     * InitialPasswordSetupService.issueIfEligible's forceReissue overload). Opt-in via
     * hrms.bootstrap.force-password-setup-reissue (SystemAdminPasswordSetupRunner) so a normal
     * restart never re-sends unprompted.
     *
     * @Transactional so the ApplicationUser fetched below (and its lazy Employee association, read
     * by InitialPasswordSetupService) stays attached to an open session across both calls - a
     * plain repository call outside a transaction closes its session immediately, which
     * previously threw LazyInitializationException here.
     */
    @Transactional
    public void ensureInitialPasswordSetupEmailSent(Long bootstrapEmployeeId, boolean forceReissue) {
        bootstrapService.ensureBootstrapAdmin(bootstrapEmployeeId);

        ApplicationUser user = userRepository.findByEmployee_Id(bootstrapEmployeeId).orElse(null);
        if (user == null) {
            log.error("SYSTEM_ADMIN password setup: no application user for employee_id={} after bootstrap - "
                    + "see SystemAdminBootstrapService's own log line for why.", bootstrapEmployeeId);
            return;
        }
        InitialPasswordSetupService.Outcome outcome = initialPasswordSetupService.issueIfEligible(user, null, forceReissue);
        switch (outcome) {
            case SENT -> log.info("SYSTEM_ADMIN password setup email sent for employee_id={}", bootstrapEmployeeId);
            case ALREADY_PENDING -> log.info("SYSTEM_ADMIN password setup: a setup link is already pending for employee_id={} - not re-sent.", bootstrapEmployeeId);
            case ALREADY_HAS_CREDENTIAL -> log.info("SYSTEM_ADMIN password setup: employee_id={} already has a password credential - nothing to do.", bootstrapEmployeeId);
            case NOT_ACTIVE, NO_VALID_OFFICIAL_EMAIL -> log.error("SYSTEM_ADMIN password setup: employee_id={} is not eligible ({}) - no email sent.", bootstrapEmployeeId, outcome);
        }
    }
}
