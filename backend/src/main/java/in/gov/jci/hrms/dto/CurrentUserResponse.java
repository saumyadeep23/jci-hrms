package in.gov.jci.hrms.dto;

import java.util.List;

/**
 * GET /api/auth/me - the frontend-safe identity/authorization payload (RBAC_SECURITY_REQUIREMENTS.md:
 * frontend authorization is hydrated from here, not from decoding the session token client-side).
 * roles/permissions are the DB-backed values RbacSecurity itself would use, not JWT claims.
 */
public record CurrentUserResponse(Long employeeId, Long userId, String employeeCode, String name, String officialEmail,
                                   String designation, String photoUrl,
                                   List<String> roles, List<ScopeSummary> scopes, List<String> permissions) {

    public record ScopeSummary(String roleCode, String scopeType, Long scopeValue) {
    }
}
