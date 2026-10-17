package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.StationLeaveRequest;
import in.gov.jci.hrms.entity.StationLeaveStatus;

import java.time.Instant;

public record StationLeaveResponse(Long id, Long employeeId, Long linkedLeaveApplicationId,
        Instant departureAt, Instant returnAt, String outstationAddress, String contactDetails,
        String purpose, StationLeaveStatus status, boolean deemedGranted, Long decidedByEmployeeId,
        String decisionRemarks, Long reportingAuthorityId, String reportingAuthorityName,
        Long currentAssignedToId, String currentAssignedToName,
        Instant returnConfirmedAt, Long returnConfirmedByEmployeeId, String returnConfirmationRemarks,
        Instant createdAt, Instant updatedAt) {
    public static StationLeaveResponse from(StationLeaveRequest request) {
        return new StationLeaveResponse(request.getId(), request.getEmployee().getId(),
                request.getLinkedLeaveApplication() != null ? request.getLinkedLeaveApplication().getId() : null,
                request.getDepartureAt(), request.getReturnAt(), request.getOutstationAddress(),
                request.getContactDetails(), request.getPurpose(), request.getStatus(), request.isDeemedGranted(),
                request.getDecidedByEmployee() != null ? request.getDecidedByEmployee().getId() : null,
                request.getDecisionRemarks(),
                request.getReportingAuthority() != null ? request.getReportingAuthority().getId() : null,
                request.getReportingAuthority() != null ? request.getReportingAuthority().getFullName() : null,
                request.getCurrentAssignedTo() != null ? request.getCurrentAssignedTo().getId() : null,
                request.getCurrentAssignedTo() != null ? request.getCurrentAssignedTo().getFullName() : null,
                request.getReturnConfirmedAt(),
                request.getReturnConfirmedByEmployee() != null ? request.getReturnConfirmedByEmployee().getId() : null,
                request.getReturnConfirmationRemarks(), request.getCreatedAt(), request.getUpdatedAt());
    }
}
