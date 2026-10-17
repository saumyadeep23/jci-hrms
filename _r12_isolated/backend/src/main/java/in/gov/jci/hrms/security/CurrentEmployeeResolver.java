package in.gov.jci.hrms.security;

import org.springframework.security.core.Authentication;

/** Resolves the Employee identity represented by an authenticated request. */
@FunctionalInterface
public interface CurrentEmployeeResolver {
    Long currentEmployeeId(Authentication authentication);
}
