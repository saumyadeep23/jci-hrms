package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.CookieBearerTokenResolver;
import in.gov.jci.hrms.security.SecurityConfig;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/**
 * Reusable @WebMvcTest security wiring: the REAL production SecurityConfig plus the (dependency-free) real CookieBearerTokenResolver bean that
 * SecurityConfig's constructor requires and that a web slice does not component-scan. No authentication or authorization is relaxed.
 */
@TestConfiguration
@Import({SecurityConfig.class, CookieBearerTokenResolver.class})
public class WebMvcSecuritySliceConfig {
}
