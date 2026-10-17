package in.gov.jci.hrms.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Production adapter; keeps JWT claim parsing in the existing security utility. */
@Component
public class SecurityUtilsCurrentEmployeeResolver implements CurrentEmployeeResolver {
    @Override
    public Long currentEmployeeId(Authentication authentication) {
        return SecurityUtils.currentEmployeeId(authentication);
    }
}
