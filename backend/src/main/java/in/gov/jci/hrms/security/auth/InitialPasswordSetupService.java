package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.TokenStatus;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.repository.PasswordCredentialTokenRepository;
import in.gov.jci.hrms.security.onboarding.OfficialEmailValidator;
import in.gov.jci.hrms.service.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Issues the INITIAL_PASSWORD_SETUP email for an already-provisioned, already-ACTIVE user -
 * deliberately separate from UserOnboardingService (account provisioning): this class never
 * touches ApplicationUser.status or UserRoleAssignment. Used by SystemAdminPasswordSetupRunner
 * (employee 8's bootstrap) and by UserOnboardingService.activate() (every future onboarded user,
 * once their invitation is accepted) - same eligibility rule, same email, same token machinery
 * either way.
 */
@Service
@Transactional(readOnly = true)
public class InitialPasswordSetupService {

    private static final Logger log = LoggerFactory.getLogger(InitialPasswordSetupService.class);
    private static final Duration TOKEN_VALIDITY = Duration.ofHours(24);

    private final PasswordCredentialTokenService tokenService;
    private final PasswordCredentialTokenRepository tokenRepository;
    private final PasswordCredentialService credentialService;
    private final EmailService emailService;
    private final AuditLogRecorder auditLogRecorder;
    private final ApplicationUrlBuilder applicationUrlBuilder;

    public InitialPasswordSetupService(PasswordCredentialTokenService tokenService, PasswordCredentialTokenRepository tokenRepository,
                                        PasswordCredentialService credentialService, EmailService emailService,
                                        AuditLogRecorder auditLogRecorder, ApplicationUrlBuilder applicationUrlBuilder) {
        this.tokenService = tokenService;
        this.tokenRepository = tokenRepository;
        this.credentialService = credentialService;
        this.emailService = emailService;
        this.auditLogRecorder = auditLogRecorder;
        this.applicationUrlBuilder = applicationUrlBuilder;
    }

    public enum Outcome {
        SENT, NOT_ACTIVE, NO_VALID_OFFICIAL_EMAIL, ALREADY_HAS_CREDENTIAL, ALREADY_PENDING
    }

    /** initiatedByUserId is null for the bootstrap path (no admin exists yet to attribute it to) and the acting admin's user id for a future admin-triggered issuance. */
    public Outcome issueIfEligible(ApplicationUser user, Long initiatedByUserId) {
        return issueIfEligible(user, initiatedByUserId, false);
    }

    /**
     * forceReissue=true skips the "a live token is already pending" short-circuit - for the case
     * where that pending token is known-compromised (e.g. captured in a screenshot) and must be
     * superseded immediately rather than waiting for it to expire. NOT_ACTIVE/
     * NO_VALID_OFFICIAL_EMAIL/ALREADY_HAS_CREDENTIAL remain hard blockers regardless - forcing
     * only ever bypasses token freshness, never eligibility. tokenService.issue() itself revokes
     * any still-PENDING token of the same purpose as part of issuing the new one (see its
     * javadoc), so this is also how "revoke the old one" happens - there's no separate revoke step.
     */
    @Transactional
    public Outcome issueIfEligible(ApplicationUser user, Long initiatedByUserId, boolean forceReissue) {
        if (user.getStatus() != UserAccountStatus.ACTIVE) {
            return Outcome.NOT_ACTIVE;
        }
        String officialEmail = user.getUsername();
        if (OfficialEmailValidator.validate(officialEmail) != OfficialEmailValidator.Result.VALID
                && !in.gov.jci.hrms.security.onboarding.OnboardingEmailPolicy.validPersonal(officialEmail)) {
            return Outcome.NO_VALID_OFFICIAL_EMAIL;
        }
        if (credentialService.hasCredential(user.getId())) {
            return Outcome.ALREADY_HAS_CREDENTIAL;
        }
        if (!forceReissue) {
            boolean hasLivePendingToken = tokenRepository.findByUser_IdAndPurposeAndStatus(user.getId(), TokenPurpose.INITIAL_PASSWORD_SETUP, TokenStatus.PENDING)
                    .stream().anyMatch(t -> !t.isExpired(Instant.now()));
            if (hasLivePendingToken) {
                return Outcome.ALREADY_PENDING;
            }
        }

        PasswordCredentialTokenService.IssuedToken issued = tokenService.issue(user, TokenPurpose.INITIAL_PASSWORD_SETUP, initiatedByUserId, TOKEN_VALIDITY);
        String setupUrl = applicationUrlBuilder.passwordSetupUrl(issued.rawToken());
        PasswordAuthEmails.Content email = PasswordAuthEmails.initialSetup(setupUrl);
        emailService.send(officialEmail, email.subject(), email.html());

        auditLogRecorder.record("PasswordCredentialToken", issued.entity().getId(), AuditAction.CREATE, null,
                Map.of("event", forceReissue ? "INITIAL_PASSWORD_SETUP_FORCE_REISSUED" : "INITIAL_PASSWORD_SETUP_ISSUED",
                        "userId", user.getId(), "employeeId", user.getEmployee().getId()));
        log.info("Initial password setup email issued for application_user {} (forceReissue={})", user.getId(), forceReissue);
        return Outcome.SENT;
    }
}
