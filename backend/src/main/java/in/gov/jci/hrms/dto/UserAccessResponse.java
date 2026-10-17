package in.gov.jci.hrms.dto;

import java.util.List;

/** Read-only effective access view. Never contains credentials, tokens, or authentication material. */
public record UserAccessResponse(Long userId, Long employeeId, String employeeCode, String employeeName,
                                 String designation, String officialEmail, String accountStatus,
                                 List<RoleAccess> roles, List<String> effectivePermissions) {
    public record RoleAccess(Long assignmentId, String roleCode, String description, String scopeType, Long scopeValue) {}
}
