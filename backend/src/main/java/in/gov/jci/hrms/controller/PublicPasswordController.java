package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ForgotPasswordRequest;
import in.gov.jci.hrms.dto.PasswordCompleteRequest;
import in.gov.jci.hrms.dto.TokenStatusRequest;
import in.gov.jci.hrms.dto.TokenStatusResponse;
import in.gov.jci.hrms.security.auth.PasswordCredentialTokenService;
import in.gov.jci.hrms.security.auth.PasswordResetRequestService;
import in.gov.jci.hrms.security.auth.PasswordSetupCompletionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, pre-auth (permitAll in SecurityConfig, same as PublicActivationController) - there is no
 * authenticated principal yet at any point in the setup/reset flow by design. Token in the request
 * body (never a query string / path segment) so it never lands in a server or proxy access log.
 */
@RestController
@RequestMapping("/api/public/password")
public class PublicPasswordController {

    private final PasswordSetupCompletionService completionService;
    private final PasswordResetRequestService resetRequestService;

    public PublicPasswordController(PasswordSetupCompletionService completionService, PasswordResetRequestService resetRequestService) {
        this.completionService = completionService;
        this.resetRequestService = resetRequestService;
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
    public ResponseEntity<Void> forgot(@Valid @RequestBody ForgotPasswordRequest request) {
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
