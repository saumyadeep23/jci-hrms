package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.util.List;

/**
 * Read-only effective access view. Never contains credentials, tokens, or authentication
 * material - activeSession's ipAddress/userAgent are shown to HR/System Admin only (this is an
 * admin-only endpoint - see AdminRbacReadController's USER_VIEW gate), never to the account's own
 * holder beyond their own security email.
 */
public record UserAccessResponse(Long userId, Long employeeId, String employeeCode, String employeeName,
                                 String designation, String officialEmail, String accountStatus,
                                 int failedLoginAttempts, Instant lockedAt,
                                 List<RoleAccess> roles, List<String> effectivePermissions, ActiveSessionSummary activeSession) {
    public record RoleAccess(Long assignmentId, String roleCode, String description, String scopeType, Long scopeValue) {}

    /** Null when the account has no active session. */
    public record ActiveSessionSummary(String ipAddress, String userAgent, Instant issuedAt, Instant lastActivityAt, Instant expiresAt) {}
}
