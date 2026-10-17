package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Changes a password only after the authenticated account proves knowledge of the current one. */
@Service
public class AuthenticatedPasswordChangeService {
    private final ApplicationUserRepository userRepository;
    private final PasswordCredentialService credentialService;
    private final AuditLogRecorder auditLogRecorder;

    public AuthenticatedPasswordChangeService(ApplicationUserRepository userRepository, PasswordCredentialService credentialService,
                                              AuditLogRecorder auditLogRecorder) {
        this.userRepository = userRepository;
        this.credentialService = credentialService;
        this.auditLogRecorder = auditLogRecorder;
    }

    @Transactional
    public void change(Long employeeId, String currentPassword, String newPassword, String confirmPassword) {
        ApplicationUser user = userRepository.findByEmployee_Id(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("No HRMS account is associated with this session"));
        if (!credentialService.verify(user.getId(), currentPassword)) {
            throw new BusinessRuleViolationException("Current password is incorrect");
        }
        if (currentPassword.equals(newPassword)) {
            throw new BusinessRuleViolationException("New password must be different from the current password");
        }
        if (PasswordPolicy.validate(newPassword, confirmPassword) != PasswordPolicy.Result.VALID) {
            throw new BusinessRuleViolationException("Password does not meet the minimum policy");
        }
        credentialService.setPassword(user, newPassword);
        auditLogRecorder.record("PasswordCredential", user.getId(), AuditAction.UPDATE, null,
                java.util.Map.of("event", "PASSWORD_CHANGED", "userId", user.getId()));
    }
}
