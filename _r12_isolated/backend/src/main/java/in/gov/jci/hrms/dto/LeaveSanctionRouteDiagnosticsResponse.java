package in.gov.jci.hrms.dto;

import java.util.List;

/** Read-only, scope-filtered route-validation results for HR(Pers.) diagnostics. */
public record LeaveSanctionRouteDiagnosticsResponse(
        int totalChecked,
        int resolvedCount,
        int unresolvedCount,
        List<ResolvedRoute> resolved,
        List<UnresolvedRoute> unresolved
) {
    public record ResolvedRoute(String employeeCode, String employeeName, String designation, String posting,
                                String department, String ruleCode, String finalAuthorityName, int routeLength) { }
    public record UnresolvedRoute(String employeeCode, String employeeName, String designation, String posting,
                                  String department, String reasonCode, String reason, String configurationArea) { }
}
