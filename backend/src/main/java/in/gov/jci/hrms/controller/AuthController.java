package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CurrentUserResponse;
import in.gov.jci.hrms.dto.ChangePasswordRequest;
import in.gov.jci.hrms.dto.LoginRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.security.auth.AuthCookies;
import in.gov.jci.hrms.security.auth.AuthenticatedPasswordChangeService;
import in.gov.jci.hrms.security.auth.CurrentUserResponseFactory;
import in.gov.jci.hrms.security.auth.LoginAuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Password-based login (production mechanism) alongside the existing OIDC bearer-token path -
 * see LoginAuthService/LocalJwtMinter/CookieBearerTokenResolver javadoc for how a successful
 * login rides the same stateless JWT resource-server pipeline as everything else in this app. The
 * JWT itself is never returned in a response body - only as the HttpOnly cookie
 * CookieBearerTokenResolver.COOKIE_NAME, so frontend JS never sees it.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final LoginAuthService loginAuthService;
    private final AuthCookies authCookies;
    private final CurrentUserResponseFactory currentUserResponseFactory;
    private final AuthenticatedPasswordChangeService passwordChangeService;

    public AuthController(LoginAuthService loginAuthService, AuthCookies authCookies,
                           CurrentUserResponseFactory currentUserResponseFactory,
                           AuthenticatedPasswordChangeService passwordChangeService) {
        this.loginAuthService = loginAuthService;
        this.authCookies = authCookies;
        this.currentUserResponseFactory = currentUserResponseFactory;
        this.passwordChangeService = passwordChangeService;
    }

    @PostMapping("/login")
    public ResponseEntity<CurrentUserResponse> login(@Valid @RequestBody LoginRequest request) {
        LoginAuthService.LoginResult result = loginAuthService.login(request.email(), request.password());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, authCookies.build(result.jwt(), loginAuthService.sessionTtl()).toString())
                .body(currentUserResponseFactory.buildForEmployee(result.employeeId()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, authCookies.clear().toString())
                .build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request, Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated principal has no employee identity");
        }
        passwordChangeService.change(employeeId, request.currentPassword(), request.newPassword(), request.confirmPassword());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public CurrentUserResponse me(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated principal has no employee_id claim");
        }
        return currentUserResponseFactory.buildForEmployee(employeeId);
    }
}
