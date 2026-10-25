package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.AuthSessionRepository;
import in.gov.jci.hrms.security.AuthSessionValidator;
import in.gov.jci.hrms.security.CookieBearerTokenResolver;
import in.gov.jci.hrms.security.SecurityConfig;
import in.gov.jci.hrms.security.TokenValidAfterValidator;
import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * Reusable @WebMvcTest security wiring: the REAL production SecurityConfig plus the (dependency-free) real CookieBearerTokenResolver bean that
 * SecurityConfig's constructor requires and that a web slice does not component-scan. No authentication or authorization is relaxed.
 *
 * <p>VAPT remediation (RVAPT-H4): SecurityConfig now also needs a TokenValidAfterValidator, whose
 * own constructor needs an ApplicationUserRepository - a JPA repository a web slice does not
 * provide either. A mock repository is enough here: no test in any @WebMvcTest slice exercises
 * TokenValidAfterValidator's own lookup behavior (that is covered directly in
 * TokenValidAfterValidatorTest), this is purely satisfying SecurityConfig's wiring.
 *
 * <p>Single-active-session policy (V248): SecurityConfig now also needs an AuthSessionValidator,
 * whose own constructor needs an AuthSessionRepository - same story, a mock is enough purely to
 * satisfy the wiring (AuthSessionValidator's own behavior is covered in AuthSessionValidatorTest).
 */
@TestConfiguration
@Import({SecurityConfig.class, CookieBearerTokenResolver.class})
public class WebMvcSecuritySliceConfig {

    @Bean
    public ApplicationUserRepository applicationUserRepository() {
        return Mockito.mock(ApplicationUserRepository.class);
    }

    @Bean
    public TokenValidAfterValidator tokenValidAfterValidator(ApplicationUserRepository applicationUserRepository) {
        return new TokenValidAfterValidator(applicationUserRepository);
    }

    @Bean
    public AuthSessionRepository authSessionRepository() {
        return Mockito.mock(AuthSessionRepository.class);
    }

    @Bean
    public AuthSessionValidator authSessionValidator(AuthSessionRepository authSessionRepository) {
        return new AuthSessionValidator(authSessionRepository);
    }
}
