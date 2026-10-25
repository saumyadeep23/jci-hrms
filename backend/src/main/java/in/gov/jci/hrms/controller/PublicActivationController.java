package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ActivationRequest;
import in.gov.jci.hrms.exception.TooManyAttemptsException;
import in.gov.jci.hrms.security.ClientIpResolver;
import in.gov.jci.hrms.security.auth.AuthRateLimiter;
import in.gov.jci.hrms.security.onboarding.UserOnboardingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Public, pre-auth (permitAll in SecurityConfig - see its comment). Never returns anything more
 * specific than SUCCESS/EXPIRED/INVALID (ONBOARDING_SECURITY_REQUIREMENTS.md: never reveal
 * whether an unrelated employee/invitation exists, never echo the token back).
 */
@RestController
@RequestMapping("/api/public/activation")
public class PublicActivationController {

    /** VAPT remediation (RVAPT-H1/SEC-015): same rationale as PublicPasswordController.forgot - a token guess attempt is not bound to an existing, lockable account. */
    private static final int ACTIVATION_ATTEMPTS_PER_WINDOW = 10;
    private static final Duration ACTIVATION_WINDOW = Duration.ofHours(1);

    private final UserOnboardingService onboardingService;
    private final AuthRateLimiter rateLimiter;

    public PublicActivationController(UserOnboardingService onboardingService, AuthRateLimiter rateLimiter) {
        this.onboardingService = onboardingService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping
    public ResponseEntity<String> activate(@Valid @RequestBody ActivationRequest request, HttpServletRequest httpRequest) {
        String key = rateLimiter.windowedKey("activation", ClientIpResolver.resolve(httpRequest), ACTIVATION_WINDOW);
        if (!rateLimiter.tryAcquire(key, ACTIVATION_ATTEMPTS_PER_WINDOW)) {
            throw new TooManyAttemptsException();
        }
        UserOnboardingService.ActivationOutcome outcome = onboardingService.activate(request.token());
        return switch (outcome) {
            case SUCCESS -> ResponseEntity.ok("SUCCESS");
            case EXPIRED -> ResponseEntity.status(HttpStatus.GONE).body("EXPIRED");
            case INVALID -> ResponseEntity.status(HttpStatus.BAD_REQUEST).body("INVALID");
        };
    }
}
