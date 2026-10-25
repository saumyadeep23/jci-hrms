package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ForgotPasswordRequest;
import in.gov.jci.hrms.dto.PasswordCompleteRequest;
import in.gov.jci.hrms.dto.TokenStatusRequest;
import in.gov.jci.hrms.dto.TokenStatusResponse;
import in.gov.jci.hrms.exception.TooManyAttemptsException;
import in.gov.jci.hrms.security.ClientIpResolver;
import in.gov.jci.hrms.security.auth.AuthRateLimiter;
import in.gov.jci.hrms.security.auth.PasswordCredentialTokenService;
import in.gov.jci.hrms.security.auth.PasswordResetRequestService;
import in.gov.jci.hrms.security.auth.PasswordSetupCompletionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Public, pre-auth (permitAll in SecurityConfig, same as PublicActivationController) - there is no
 * authenticated principal yet at any point in the setup/reset flow by design. Token in the request
 * body (never a query string / path segment) so it never lands in a server or proxy access log.
 */
@RestController
@RequestMapping("/api/public/password")
public class PublicPasswordController {

    /** VAPT remediation (RVAPT-H1/SEC-015): /forgot has no account-bound lockout to fall back on (the email may not match any account), so it is IP-rate-limited directly instead - generous enough for a real user who mistypes, tight enough to stop mail-bombing a target. */
    private static final int FORGOT_PASSWORD_ATTEMPTS_PER_WINDOW = 5;
    private static final Duration FORGOT_PASSWORD_WINDOW = Duration.ofHours(1);

    private final PasswordSetupCompletionService completionService;
    private final PasswordResetRequestService resetRequestService;
    private final AuthRateLimiter rateLimiter;

    public PublicPasswordController(PasswordSetupCompletionService completionService, PasswordResetRequestService resetRequestService,
                                     AuthRateLimiter rateLimiter) {
        this.completionService = completionService;
        this.resetRequestService = resetRequestService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/token-status")
    public TokenStatusResponse tokenStatus(@Valid @RequestBody TokenStatusRequest request) {
        PasswordSetupCompletionService.TokenStatusResult result = completionService.tokenStatus(request.token());
        String purpose = result.purpose() != null ? result.purpose().name() : null;
        return new TokenStatusResponse(mapOutcome(result.outcome()), purpose);
    }

    @PostMapping("/complete")
    public ResponseEntity<Void> complete(@Valid @RequestBody PasswordCompleteRequest request) {
        completionService.complete(request.token(), request.password(), request.confirmPassword());
        return ResponseEntity.noContent().build();
    }

    /** Always 202 regardless of whether the email matches an account - see PasswordResetRequestService javadoc. */
    @PostMapping("/forgot")
    public ResponseEntity<Void> forgot(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest httpRequest) {
        String key = rateLimiter.windowedKey("forgot-password", ClientIpResolver.resolve(httpRequest), FORGOT_PASSWORD_WINDOW);
        if (!rateLimiter.tryAcquire(key, FORGOT_PASSWORD_ATTEMPTS_PER_WINDOW)) {
            throw new TooManyAttemptsException();
        }
        resetRequestService.requestReset(request.email());
        return ResponseEntity.accepted().build();
    }

    private String mapOutcome(PasswordCredentialTokenService.ValidationOutcome outcome) {
        return switch (outcome) {
            case VALID -> "VALID";
            case EXPIRED -> "EXPIRED";
            case USED -> "USED";
            case INVALID -> "INVALID";
        };
    }
}
