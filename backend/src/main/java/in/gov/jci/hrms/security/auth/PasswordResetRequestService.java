package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.security.onboarding.OfficialEmailValidator;
import in.gov.jci.hrms.service.EmailService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * POST /api/public/password/forgot. Always completes identically from the caller's point of view
 * regardless of whether the email matches an account - see PasswordResetController. RBAC is never
 * touched by any path here (RBAC_SECURITY_REQUIREMENTS.md: password reset is a credential change,
 * not an authorization change).
 */
@Service
@Transactional(readOnly = true)
public class PasswordResetRequestService {

    private static final Duration TOKEN_VALIDITY = Duration.ofHours(24);

    private final ApplicationUserRepository userRepository;
    private final PasswordCredentialTokenService tokenService;
    private final EmailService emailService;
    private final AuditLogRecorder auditLogRecorder;
    private final ApplicationUrlBuilder applicationUrlBuilder;

    public PasswordResetRequestService(ApplicationUserRepository userRepository, PasswordCredentialTokenService tokenService,
                                        EmailService emailService, AuditLogRecorder auditLogRecorder, ApplicationUrlBuilder applicationUrlBuilder) {
        this.userRepository = userRepository;
        this.tokenService = tokenService;
        this.emailService = emailService;
        this.auditLogRecorder = auditLogRecorder;
        this.applicationUrlBuilder = applicationUrlBuilder;
    }

    /** Never throws for "no such account" - that outcome is intentionally indistinguishable from "email sent" to the caller. */
    @Transactional
    public void requestReset(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return;
        }
        String normalizedEmail = rawEmail.trim().toLowerCase(Locale.ROOT);
        // Official email is the public recovery identifier.  Prefer the account username for normal
        // accounts, but support legacy accounts where username and employee officialEmail differ.
        ApplicationUser user = userRepository.findByUsername(normalizedEmail)
                .or(() -> userRepository.findByEmployee_OfficialEmailIgnoreCase(normalizedEmail))
                .orElse(null);
        if (user == null || !isEligibleForReset(user)) {
            return;
        }
        issueResetForEligibleUser(user, null, "PASSWORD_RESET_REQUESTED");
    }

    /** Shared secure PASSWORD_RESET lifecycle; caller has already authenticated and authorized any administrative action. */
    @Transactional
    public void requestAdministrativeReset(ApplicationUser user, Long initiatedByUserId) {
        if (!isEligibleForReset(user)) {
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("This account is not eligible for password reset");
        }
        issueResetForEligibleUser(user, initiatedByUserId, "ADMIN_PASSWORD_RESET_REQUESTED");
    }

    /** ACTIVE accounts, and LOCKED ones too - completing a reset is this app's self-service account-unlock path (see PasswordSetupCompletionService) alongside the explicit administrator unlock action. */
    private static boolean isEligibleForReset(ApplicationUser user) {
        return user.getStatus() == UserAccountStatus.ACTIVE || user.getStatus() == UserAccountStatus.LOCKED;
    }

    private void issueResetForEligibleUser(ApplicationUser user, Long initiatedByUserId, String event) {
        String officialEmail = user.getUsername();
        if (OfficialEmailValidator.validate(officialEmail) != OfficialEmailValidator.Result.VALID
                && !in.gov.jci.hrms.security.onboarding.OnboardingEmailPolicy.validPersonal(officialEmail)) {
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("This account has no valid account email address");
        }

        PasswordCredentialTokenService.IssuedToken issued = tokenService.issue(user, TokenPurpose.PASSWORD_RESET, initiatedByUserId, TOKEN_VALIDITY);
        String resetUrl = applicationUrlBuilder.passwordResetUrl(issued.rawToken());
        PasswordAuthEmails.Content email = PasswordAuthEmails.passwordReset(resetUrl);
        emailService.send(officialEmail, email.subject(), email.html());

        java.util.Map<String, Object> audit = new java.util.HashMap<>();
        audit.put("event", event);
        audit.put("userId", user.getId());
        if (initiatedByUserId != null) audit.put("initiatedByUserId", initiatedByUserId);
        auditLogRecorder.record("PasswordCredentialToken", issued.entity().getId(), AuditAction.CREATE, null, audit);
    }
}
