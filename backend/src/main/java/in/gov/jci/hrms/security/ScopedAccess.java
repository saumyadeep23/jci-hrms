package in.gov.jci.hrms.security;

import java.util.Set;

/**
 * Result of {@link RbacSecurity#resolveScopedAccess}: "which offices can this caller see for a
 * given permission." Built from the exact same scope switch {@code RbacSecurity.scopeCovers} uses
 * for per-target checks, so SELF and the currently-inert REGION scope contribute nothing here too -
 * consistently, not as a gap some other list/dashboard query forgets about.
 */
public sealed interface ScopedAccess {

    record AllJci() implements ScopedAccess {
    }

    record Offices(Set<Long> officeIds) implements ScopedAccess {
    }

    record None() implements ScopedAccess {
    }

    static ScopedAccess allJci() {
        return new AllJci();
    }

    static ScopedAccess offices(Set<Long> officeIds) {
        return officeIds.isEmpty() ? new None() : new Offices(officeIds);
    }

    static ScopedAccess none() {
        return new None();
    }
}
