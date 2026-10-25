package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CurrentUserResponse;
import in.gov.jci.hrms.dto.ChangePasswordRequest;
import in.gov.jci.hrms.dto.LoginRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.TooManyAttemptsException;
import in.gov.jci.hrms.security.ClientIpResolver;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.security.auth.AuthCookies;
import in.gov.jci.hrms.security.auth.AuthRateLimiter;
import in.gov.jci.hrms.security.auth.AuthenticatedPasswordChangeService;
import in.gov.jci.hrms.security.auth.CurrentUserResponseFactory;
import in.gov.jci.hrms.security.auth.LoginAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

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

    /** VAPT remediation (RVAPT-H1/SEC-015): IP-level backstop on top of LoginAuthService's own per-account lockout - see AuthRateLimiter javadoc for why this layer is IP-keyed. */
    private static final int LOGIN_ATTEMPTS_PER_IP_PER_WINDOW = 20;
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);

    private final LoginAuthService loginAuthService;
    private final AuthCookies authCookies;
    private final CurrentUserResponseFactory currentUserResponseFactory;
    private final AuthenticatedPasswordChangeService passwordChangeService;
    private final AuthRateLimiter rateLimiter;

    public AuthController(LoginAuthService loginAuthService, AuthCookies authCookies,
                           CurrentUserResponseFactory currentUserResponseFactory,
                           AuthenticatedPasswordChangeService passwordChangeService,
                           AuthRateLimiter rateLimiter) {
        this.loginAuthService = loginAuthService;
        this.authCookies = authCookies;
        this.currentUserResponseFactory = currentUserResponseFactory;
        this.passwordChangeService = passwordChangeService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    public ResponseEntity<CurrentUserResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        String clientIp = ClientIpResolver.resolve(httpRequest);
        String key = rateLimiter.windowedKey("login", clientIp, LOGIN_WINDOW);
        if (!rateLimiter.tryAcquire(key, LOGIN_ATTEMPTS_PER_IP_PER_WINDOW)) {
            throw new TooManyAttemptsException();
        }
        LoginAuthService.LoginResult result = loginAuthService.login(request.email(), request.password(), clientIp, httpRequest.getHeader("User-Agent"), deviceLocation(request));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, authCookies.build(result.jwt(), loginAuthService.sessionTtl()).toString())
                .body(currentUserResponseFactory.buildForEmployee(result.employeeId()));
    }

    /** VAPT remediation (RVAPT-H4): invalidates every outstanding token for this account (not just this browser's cookie) via LoginAuthService.invalidateActiveSessions - see TokenValidAfterValidator. authentication is null if no valid session cookie/token was presented, in which case there is nothing to invalidate. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Authentication authentication) {
        loginAuthService.invalidateActiveSessions(SecurityUtils.currentUsername(authentication));
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, authCookies.clear().toString())
                .build();
    }

    /** Keeps an open browser session alive; pagehide sends logout, while this is the crash/close fallback. */
    @PostMapping("/session/heartbeat")
    public ResponseEntity<Void> heartbeat() {
        return ResponseEntity.noContent().build();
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

    private static String deviceLocation(LoginRequest request) {
        if (request.latitude() == null || request.longitude() == null || request.latitude() < -90 || request.latitude() > 90 || request.longitude() < -180 || request.longitude() > 180) {
            return "Unavailable (location permission not granted)";
        }
        String accuracy = request.locationAccuracyMeters() == null ? "" : String.format(" (±%.0f m)", Math.max(0, request.locationAccuracyMeters()));
        return String.format("GPS %.5f, %.5f%s", request.latitude(), request.longitude(), accuracy);
    }
}
