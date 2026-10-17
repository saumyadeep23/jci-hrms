package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.UserAccountStatus;
import in.gov.jci.hrms.exception.InvalidCredentialsException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.security.LocalJwtMinter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * POST /api/auth/login. Every rejection path (unknown email, wrong password, non-ACTIVE account,
 * no credential set up yet) throws the exact same {@link InvalidCredentialsException} with the
 * exact same message - callers must never be able to distinguish "no such account" from "wrong
 * password" from the response (ONBOARDING/AUTH requirement: authentication failures are generic).
 */
@Service
@Transactional(readOnly = true)
public class LoginAuthService {

    private final ApplicationUserRepository userRepository;
    private final UserRoleAssignmentRepository assignmentRepository;
    private final PasswordCredentialService credentialService;
    private final LocalJwtMinter jwtMinter;
    private final Duration sessionTtl;

    public LoginAuthService(ApplicationUserRepository userRepository, UserRoleAssignmentRepository assignmentRepository,
                             PasswordCredentialService credentialService, LocalJwtMinter jwtMinter,
                             @Value("${hrms.auth.session-ttl-hours:12}") long sessionTtlHours) {
        this.userRepository = userRepository;
        this.assignmentRepository = assignmentRepository;
        this.credentialService = credentialService;
        this.jwtMinter = jwtMinter;
        this.sessionTtl = Duration.ofHours(sessionTtlHours);
    }

    /** employeeId is captured here (inside login()'s own transaction) rather than left for the caller to read via user.getEmployee().getId() afterwards - by the time AuthController sees this result, `user`'s persistence context has already closed, and that lazy association is no longer initializable. */
    public record LoginResult(ApplicationUser user, Long employeeId, String jwt) {
    }

    public LoginResult login(String rawEmail, String rawPassword) {
        if (rawEmail == null || rawPassword == null || rawPassword.isEmpty()) {
            throw new InvalidCredentialsException();
        }
        String normalizedEmail = rawEmail.trim().toLowerCase(Locale.ROOT);
        ApplicationUser user = userRepository.findByUsername(normalizedEmail).orElse(null);
        if (user == null || user.getStatus() != UserAccountStatus.ACTIVE) {
            throw new InvalidCredentialsException();
        }
        // Password is passed through byte-for-byte - never trimmed or case-normalized (unlike the email above).
        if (!credentialService.verify(user.getId(), rawPassword)) {
            throw new InvalidCredentialsException();
        }
        if (!jwtMinter.isAvailable()) {
            // A configuration/deployment problem (OIDC mode with no external IdP session to fall back
            // on), not a credentials problem - still 401 via the same generic exception rather than
            // leaking backend config state through a different status/message.
            throw new InvalidCredentialsException();
        }

        Set<String> roleCodes = assignmentRepository.findByUser_IdAndRevokedAtIsNull(user.getId()).stream()
                .map(a -> a.getRoleCode())
                .collect(Collectors.toSet());
        Long employeeId = user.getEmployee().getId();
        String jwt = jwtMinter.mint(user.getUsername(), employeeId, roleCodes, sessionTtl);
        return new LoginResult(user, employeeId, jwt);
    }

    public Duration sessionTtl() {
        return sessionTtl;
    }
}
