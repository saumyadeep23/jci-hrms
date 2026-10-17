package in.gov.jci.hrms.dto;

import java.util.List;

/** GET /api/admin/users row (USER_VIEW) - backs the SYSTEM_ADMIN user administration page. */
public record AdminUserSummaryResponse(Long userId, Long employeeId, String employeeCode, String name,
                                        String username, String status, boolean hasPasswordCredential, List<String> roles) {
}
