package in.gov.jci.hrms.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.Map;

/**
 * Mints a JWT identical in shape to the ones this app's own {@code jwtDecoder()} (SecurityConfig)
 * already accepts from a hand-crafted local-dev token (realm_access.roles, employee_id claim,
 * HS256 signed with the same security.jwt.local-dev-secret) - so a password-login session rides
 * through the exact same, already-battle-tested JwtAuthenticationToken / JwtRoleConverter /
 * SecurityUtils.currentEmployeeId / RbacSecurity pipeline as every other authenticated request in
 * this app, with zero changes to any of it. Deliberately only available in local-dev auth mode
 * (see AuthenticationModeGuard): under OIDC mode a real external IdP is the only party that can
 * legitimately mint a token for its own issuer, so password login self-minting is refused there -
 * see LoginAuthService.
 */
@Component
public class LocalJwtMinter {

    private final String localDevSecret;
    private final String authMode;

    public LocalJwtMinter(@Value("${security.jwt.local-dev-secret}") String localDevSecret,
                           @Value("${security.auth.mode:local-dev}") String authMode) {
        this.localDevSecret = localDevSecret;
        this.authMode = authMode;
    }

    /** True only when this app is configured to trust its own HS256 signature for authentication - see class javadoc. */
    public boolean isAvailable() {
        return JwtAuthMode.parse(authMode) == JwtAuthMode.LOCAL_DEV;
    }

    /**
     * {@code sessionTokenId} becomes the JWT's standard "jti" claim - AuthSessionValidator reads
     * it back on every authenticated request to decide whether this specific session is still
     * ACTIVE (see V248/AuthSession). Callers must mint with the same id they persisted via
     * AuthSessionService.createSession.
     */
    public String mint(String subject, Long employeeId, Collection<String> roleCodes, Duration ttl, String sessionTokenId) {
        if (!isAvailable()) {
            throw new IllegalStateException("Password-login JWT minting is only available when security.auth.mode=local-dev "
                    + "(active mode: " + authMode + "); an external OIDC IdP is authoritative otherwise.");
        }
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .claim(SecurityUtils.EMPLOYEE_ID_CLAIM, employeeId)
                .claim("realm_access", Map.of("roles", roleCodes))
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)))
                .jwtID(sessionTokenId)
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(localDevSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new IllegalStateException("Failed to mint local-dev password-login JWT", e);
        }
    }
}
