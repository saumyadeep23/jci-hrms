package in.gov.jci.hrms.dto;
import java.time.LocalDate;
import java.util.List;
public record LeaveSanctionRoutePreview(Long employeeId, String employeeCode, String employeeName,
        String posting, String postingCode, String sanctionedPost,
        String designation, String scaleCode, int hierarchyLevel, String department, List<String> functionalRoles,
        Long ruleId, String ruleCode, int ruleVersion, LocalDate effectiveFrom, LocalDate effectiveTo,
        String sourceReference, String finalAuthorityPosition, String finalAuthorityEmployeeCode,
        String finalAuthorityName, String finalAuthorityDesignation, String finalAuthorityPost,
        List<String> functionalRouting, List<RouteStep> route) {
    public record RouteStep(int sequence, String employeeCode, String employeeName,
                            String postCode, String designation, String stepType) {}
}
