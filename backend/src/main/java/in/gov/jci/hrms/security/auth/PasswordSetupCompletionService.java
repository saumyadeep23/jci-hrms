package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AuditAction;
import in.gov.jci.hrms.entity.PasswordCredentialToken;
import in.gov.jci.hrms.entity.TokenPurpose;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InvalidOrExpiredTokenException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * Shared completion path for both INITIAL_PASSWORD_SETUP and PASSWORD_RESET tokens - "set this
 * user's password, given a token that proves they received the email" is identical work either
 * way; only the audit event name differs. Backs POST /api/public/password/token-status and
 * POST /api/public/password/complete.
 */
@Service
@Transactional(readOnly = true)
public class PasswordSetupCompletionService {

    private final PasswordCredentialTokenService tokenService;
    private final PasswordCredentialService credentialService;
    private final AuditLogRecorder auditLogRecorder;

    public PasswordSetupCompletionService(PasswordCredentialTokenService tokenService, PasswordCredentialService credentialService,
                                           AuditLogRecorder auditLogRecorder) {
        this.tokenService = tokenService;
        this.credentialService = credentialService;
        this.auditLogRecorder = auditLogRecorder;
    }

    public record TokenStatusResult(PasswordCredentialTokenService.ValidationOutcome outcome, TokenPurpose purpose) {
    }

    public TokenStatusResult tokenStatus(String rawToken) {
        PasswordCredentialTokenService.Validation validation = tokenService.validate(rawToken);
        TokenPurpose purpose = validation.token() != null ? validation.token().getPurpose() : null;
        return new TokenStatusResult(validation.outcome(), purpose);
    }

    @Transactional
    public void complete(String rawToken, String password, String confirmPassword) {
        PasswordPolicy.Result policyResult = PasswordPolicy.validate(password, confirmPassword);
        if (policyResult != PasswordPolicy.Result.VALID) {
            throw new BusinessRuleViolationException("Password does not meet the minimum policy: " + policyResult);
        }

        PasswordCredentialToken token;
        try {
            token = tokenService.consume(rawToken);
        } catch (IllegalStateException e) {
            throw new InvalidOrExpiredTokenException();
        }

        ApplicationUser user = token.getUser();
        credentialService.setPassword(user, password);

        String event = token.getPurpose() == TokenPurpose.INITIAL_PASSWORD_SETUP ? "INITIAL_PASSWORD_SETUP_COMPLETED" : "PASSWORD_RESET_COMPLETED";
        auditLogRecorder.record("PasswordCredential", user.getId(), AuditAction.UPDATE, null,
                Map.of("event", event, "userId", user.getId(), "tokenId", token.getId()));
    }
}
