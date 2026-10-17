package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.WorkforceSeparationReason;
import in.gov.jci.hrms.entity.WorkforceSeparationRequest;
import in.gov.jci.hrms.entity.WorkforceSeparationStatus;

import java.time.LocalDate;

public record WorkforceSeparationResponse(
        Long id,
        String requestNumber,
        Long employeeId,
        String employeeCode,
        Long postId,
        String postCode,
        WorkforceSeparationReason reason,
        LocalDate effectiveDate,
        String evidenceReference,
        WorkforceSeparationStatus status,
        String submittedBy,
        String approvedBy,
        Long movementRequestId,
        String correlationKey,
        Long version
) {
    public static WorkforceSeparationResponse from(WorkforceSeparationRequest x) {
        return new WorkforceSeparationResponse(
                x.getId(),
                x.getRequestNumber(),
                x.getEmployee().getId(),
                x.getEmployee().getEmployeeCode(),
                x.getPost().getId(),
                x.getPost().getPostCode(),
                x.getReason(),
                x.getEffectiveDate(),
                x.getEvidenceReference(),
                x.getStatus(),
                x.getSubmittedBy(),
                x.getApprovedBy(),
                x.getMovementRequestId(),
                x.getCorrelationKey(),
                x.getVersion()
        );
    }
}
