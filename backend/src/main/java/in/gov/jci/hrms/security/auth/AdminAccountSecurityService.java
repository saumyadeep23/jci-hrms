package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.security.onboarding.OfficialEmailValidator;
import in.gov.jci.hrms.service.EmailService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/**
 * Backs the HR_ADMIN/SYSTEM_ADMIN account-security actions (USER_UNLOCK) - see
 * AdminAccountSecurityController. The acting administrator is the authenticated principal, so
 * every audit entry here uses the normal {@code AuditLogRecorder.record} (not {@code recordAs}),
 * same as every other admin action in this app (e.g. PasswordResetRequestService).
 */
@Service
public class AdminAccountSecurityService {

    private final ApplicationUserRepository userRepository;
    private final LoginAuthService loginAuthService;
    private final AuditLogRecorder auditLogRecorder;
    private final EmailService emailService;

    public AdminAccountSecurityService(ApplicationUserRepository userRepository, LoginAuthService loginAuthService,
                                        AuditLogRecorder auditLogRecorder, EmailService emailService) {
        this.userRepository = userRepository;
        this.loginAuthService = loginAuthService;
        this.auditLogRecorder = auditLogRecorder;
        this.emailService = emailService;
    }

    @Transactional
    public void unlock(Long userId, Long actingAdminUserId, String reason) {
        ApplicationUser user = findUser(userId);
        if (user.getStatus() != UserAccountStatus.LOCKED) {
            throw new BusinessRuleViolationException("This account is not locked");
        }
        user.unlock();
        auditLogRecorder.record("ApplicationUser", user.getId(), AuditAction.UPDATE, null,
                Map.of("event", "ACCOUNT_UNLOCKED", "method", "ADMIN", "reason", reason, "unlockedByUserId", actingAdminUserId));

        String officialEmail = user.getEmployee().getOfficialEmail();
        if (OfficialEmailValidator.validate(officialEmail) == OfficialEmailValidator.Result.VALID || user.getEmployee().isVerifiedExternalOfficialEmail(officialEmail)) {
            LoginSecurityEmails.Content email = LoginSecurityEmails.accountUnlocked(Instant.now(), "administrator action");
            emailService.send(officialEmail, email.subject(), email.html());
        }
    }

    @Transactional
    public void revokeActiveSession(Long userId) {
        ApplicationUser user = findUser(userId);
        loginAuthService.invalidateActiveSessions(user.getUsername(), "ADMIN_FORCED");
    }

    private ApplicationUser findUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new MasterDataNotFoundException("Application User", userId));
    }
}
