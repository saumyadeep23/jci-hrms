package in.gov.jci.hrms.security;

import org.springframework.core.env.Environment;

/** Public entry point to AuthenticationModeGuard's (package-private) "is this a real deployment" signal, for callers outside this package - e.g. AuthCookies. */
public final class EnvironmentProfiles {

    private EnvironmentProfiles() {
    }

    public static boolean isProductionLike(Environment environment) {
        return AuthenticationModeGuard.isProductionLike(environment.getActiveProfiles());
    }
}
