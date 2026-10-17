package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.SeniorityVersionEntry;
import java.time.LocalDate;

public record SeniorityVersionEntryResponse(
    Long id, Long employeeId, String employeeCode, String fullName, int seniorityRank,
    String appointmentType, LocalDate regularAppointmentDate,
    String selectionOrderReference, String selectListReference,
    Integer feederSeniorityRank, String eligibilityStatus, String exclusionReason, String remarks
) {
    public static SeniorityVersionEntryResponse from(SeniorityVersionEntry e) {
        return new SeniorityVersionEntryResponse(
            e.getId(), e.getEmployee().getId(), e.getEmployee().getEmployeeCode(),
            e.getEmployee().getFullName(), e.getSeniorityRank(), e.getAppointmentType(),
            e.getRegularAppointmentDate(), e.getSelectionOrderReference(),
            e.getSelectListReference(), e.getFeederSeniorityRank(),
            e.getEligibilityStatus(), e.getExclusionReason(), e.getRemarks()
        );
    }
}
