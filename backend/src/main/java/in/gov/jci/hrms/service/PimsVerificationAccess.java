package in.gov.jci.hrms.service;

import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Authorisation for PIMS data verification: authenticated actor + DB-backed permission + personnel scope over the SUBJECT employee.
 * Possession of an employeeId, requestId or documentId confers nothing. SYSTEM_ADMIN holds no implicit authority - only explicit
 * user_role_assignments rows granting the PIMS_DATA_VERIFY_* permissions count (REGION scope fails closed inside RbacSecurity).
 */
@Component
public class PimsVerificationAccess {

    public static final String VIEW = "PIMS_DATA_VERIFY_VIEW";
    public static final String PREPARE = "PIMS_DATA_VERIFY_PREPARE";
    public static final String LOCK = "PIMS_DATA_VERIFY_LOCK";
    public static final String CONFIG = "PIMS_DATA_VERIFY_CONFIG";

    private final RbacSecurity rbac;

    public PimsVerificationAccess(RbacSecurity rbac) {
        this.rbac = rbac;
    }

    /** The authenticated employee, derived from the token only - never from a request body. */
    public Long requireActor(Authentication authentication) {
        Long actor = authentication == null ? null : SecurityUtils.currentEmployeeId(authentication);
        if (actor == null) {
            throw new AccessDeniedException("Authenticated employee identity is required");
        }
        return actor;
    }

    public void require(Authentication authentication, String permission, Long subjectEmployeeId) {
        requireActor(authentication);
        if (!rbac.hasPermissionInScope(authentication, permission, subjectEmployeeId)) {
            throw new AccessDeniedException("Outside your authorised personnel scope");
        }
    }

    public boolean can(Authentication authentication, String permission, Long subjectEmployeeId) {
        return rbac.hasPermissionInScope(authentication, permission, subjectEmployeeId);
    }

    /** Organisation-wide governance (configuration) needs the permission at ALL_JCI scope. */
    public void requireAllJci(Authentication authentication, String permission) {
        requireActor(authentication);
        if (!rbac.hasPermissionAllJci(authentication, permission)) {
            throw new AccessDeniedException("This action requires organisation-wide (ALL_JCI) authority");
        }
    }
}
