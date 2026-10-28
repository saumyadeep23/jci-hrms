package in.gov.jci.hrms.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Stateless JWT resource-server security. Method-level authorization
 * (@PreAuthorize on controllers) is where the real access-control decisions
 * live - see the six ROLE_* constants documented on each controller. This
 * class only establishes: no HTTP session, JWT bearer-token authentication,
 * and how a JWT's roles/employee identity map onto Spring Security types.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final String issuerUri;
    private final String localDevSecret;
    private final String authMode;
    private final List<String> corsAllowedOrigins;
    private final Environment environment;
    private final CookieBearerTokenResolver bearerTokenResolver;
    private final TokenValidAfterValidator tokenValidAfterValidator;
    private final AuthSessionValidator authSessionValidator;

    public SecurityConfig(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuerUri,
                           @Value("${security.jwt.local-dev-secret}") String localDevSecret,
                           @Value("${security.auth.mode:local-dev}") String authMode,
                           @Value("#{'${hrms.cors.allowed-origins}'.split(',')}") List<String> corsAllowedOrigins,
                           Environment environment,
                           CookieBearerTokenResolver bearerTokenResolver,
                           TokenValidAfterValidator tokenValidAfterValidator,
                           AuthSessionValidator authSessionValidator) {
        this.issuerUri = issuerUri;
        this.localDevSecret = localDevSecret;
        this.authMode = authMode;
        this.corsAllowedOrigins = corsAllowedOrigins.stream().map(String::trim).filter(value -> !value.isEmpty()).toList();
        this.environment = environment;
        this.bearerTokenResolver = bearerTokenResolver;
        this.tokenValidAfterValidator = tokenValidAfterValidator;
        this.authSessionValidator = authSessionValidator;
        // VAPT remediation (RVAPT-M5/SEC-023): corsConfigurationSource() below always sets
        // allowCredentials(true), which browsers refuse to honor alongside a wildcard origin anyway -
        // but fail fast at startup rather than relying on that browser-side refusal as the only
        // backstop against a future misconfigured HRMS_CORS_ALLOWED_ORIGINS in a real deployment.
        if (this.corsAllowedOrigins.contains("*")) {
            throw new IllegalStateException(
                    "hrms.cors.allowed-origins must not be '*' - this app always sets allowCredentials(true), "
                            + "and a wildcard origin combined with credentialed CORS is a cross-origin credential-theft risk.");
        }
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // Customizer.withDefaults() has Spring Security look up the sole
                // CorsConfigurationSource bean in the context (below) itself.
                .cors(Customizer.withDefaults())
                // CSRF stays disabled: the auth cookie is SameSite=Strict (AuthCookies) and this API is
                // never called cross-site by design (every legitimate caller goes through the same-origin
                // proxy/reverse-proxy - see AuthCookies javadoc) - a double-submit CSRF token would add
                // frontend complexity for a gap SameSite=Strict already closes. See
                // VAPT_REMEDIATION_SUMMARY.md for the explicit decision record (RVAPT-M10/SEC-018).
                .csrf(csrf -> csrf.disable())
                // VAPT remediation (RVAPT-M4/SEC-018): this backend only ever serves JSON, but still sets
                // these so that any HTML the servlet container itself might render (a raw error page, for
                // instance) can't be scripted/framed. default-src 'none' is deliberately the strictest
                // starting point for an API-only origin - widen it only if this app ever starts serving
                // HTML itself.
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(referrer -> referrer.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        // This backend never itself renders a page that would use any of these features
                        // (the frontend SPA - where the mobile punch flow's own camera/geolocation use
                        // actually happens - is served from its own separate origin, governed by its own
                        // headers, not this one) - so every feature is denied outright here.
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "geolocation=(), camera=(), microphone=(), payment=(), usb=()")))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // CorsFilter (registered by .cors() above) already intercepts and
                        // completes preflight requests before they'd reach here, but that
                        // relies on filter ordering nobody explicitly guarantees - permit
                        // OPTIONS outright so a preflight can never be rejected as
                        // unauthenticated even if something upstream changes.
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/ping", "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        // ONBOARDING_IMPLEMENTATION.md: pre-auth activation endpoint - there is no
                        // authenticated principal yet at this point in the onboarding flow by
                        // design. Token validity/expiry/single-use is enforced entirely inside
                        // UserOnboardingService.activate(), not by authentication.
                        .requestMatchers(HttpMethod.POST, "/api/public/activation", "/api/public/feedback").permitAll()
                        // Password login/logout and the setup/reset flow are all pre-auth by design -
                        // see AuthController and PublicPasswordController's own class javadoc.
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/public/password/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenResolver(bearerTokenResolver)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    /**
     * NETWORK/TLS closure (docs/DEPLOYMENT.md): normal browser traffic no longer needs this. The
     * frontend's apiClient requests a relative '/api/...' (frontend/src/api/client.ts) which, in dev, is
     * proxied server-side by Vite (frontend/vite.config.ts's server.proxy) to this backend - a Node-to-
     * Node HTTP call, never a browser fetch, so it is not subject to CORS at all; in production it is
     * same-origin behind the reverse proxy. This bean remains as a fallback for anyone who bypasses the
     * proxy and calls this API directly from browser JS on a different origin (e.g. ad-hoc testing
     * against a raw http://localhost:8080 target) - it is no longer load-bearing for the primary dev/
     * prod request path. Origins are supplied as environment configuration and are exact (not "*")
     * because allowCredentials(true) requires it. The local default is localhost only; LAN/device
     * testing should use the proxy rather than broadening a backend allowlist.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(corsAllowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Origin", "X-Requested-With"));
        // Without this, the browser JS can't read these response headers cross-origin -
        // Location matters for every 201 Created (e.g. POST /api/attendance/punch).
        configuration.setExposedHeaders(List.of("Location", "Authorization"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new JwtRoleConverter());
        return converter;
    }

    /**
     * SEC-001 fail-closed remediation (docs/security/SEC_001_002_REMEDIATION.md):
     * which decoder gets built is now a positive, explicit choice
     * (security.auth.mode=oidc|local-dev) rather than being inferred from
     * issuer-uri being blank - and {@link AuthenticationModeGuard} refuses to
     * let a production-like Spring profile (staging/prod - see
     * AuthenticationModeGuard.PRODUCTION_LIKE_PROFILES) end up on local-dev
     * HS256 auth or a missing/default configuration, throwing
     * IllegalStateException to abort application startup instead. No IdP
     * (Keycloak/Auth0/etc.) is provisioned for any environment yet, so
     * security.auth.mode defaults to local-dev and issuer-uri defaults to
     * blank - fine for local development, CI, and this app's own test suite
     * (which mints its own tokens), but this guard is what stops that
     * default from ever reaching a real deployment silently.
     */
    @Bean
    public JwtDecoder jwtDecoder() {
        JwtAuthMode mode = JwtAuthMode.parse(authMode);
        boolean productionLike = AuthenticationModeGuard.isProductionLike(environment.getActiveProfiles());
        AuthenticationModeGuard.validate(mode, productionLike, issuerUri, localDevSecret);

        // VAPT remediation (RVAPT-H4) + single-active-session policy (V248): every decoder path
        // gets the same combined validator - the framework's own default (exp/nbf) plus
        // tokenValidAfterValidator (logout invalidation) plus authSessionValidator (per-session
        // revocation) - applying uniformly regardless of auth mode.
        OAuth2TokenValidator<Jwt> validator = new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(), tokenValidAfterValidator, authSessionValidator);

        if (mode == JwtAuthMode.OIDC) {
            NimbusJwtDecoder decoder = (NimbusJwtDecoder) JwtDecoders.fromIssuerLocation(issuerUri);
            decoder.setJwtValidator(validator);
            return decoder;
        }
        SecretKeySpec key = new SecretKeySpec(localDevSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(validator);
        return decoder;
    }
}
