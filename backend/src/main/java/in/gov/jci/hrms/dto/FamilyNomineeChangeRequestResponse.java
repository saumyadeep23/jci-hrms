package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.FamilyNomineeChangeRequest;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;

import java.time.Instant;

public record FamilyNomineeChangeRequestResponse(
        Long id,
        String requestNumber,
        Long employeeId,
        String employeeName,
        EmployeeFamilyNomineeCompositeResponse currentSnapshot,
        EmployeeFamilyNomineeCompositeRequest requestedPayload,
        String reason,
        PersonnelChangeRequestStatus status,
        Long raisedById,
        Instant raisedAt,
        Long reviewedById,
        Instant reviewedAt,
        String reviewRemarks,
        Long version
) {
    public static FamilyNomineeChangeRequestResponse from(FamilyNomineeChangeRequest request, EmployeeFamilyNomineeCompositeResponse currentSnapshot,
                                                            EmployeeFamilyNomineeCompositeRequest requestedPayload) {
        return new FamilyNomineeChangeRequestResponse(
                request.getId(),
                request.getRequestNumber(),
                request.getEmployee().getId(),
                request.getEmployee().getFullName(),
                currentSnapshot,
                requestedPayload,
                request.getReason(),
                request.getStatus(),
                request.getRaisedBy().getId(),
                request.getRaisedAt(),
                request.getReviewedBy() != null ? request.getReviewedBy().getId() : null,
                request.getReviewedAt(),
                request.getReviewRemarks(),
                request.getVersion()
        );
    }
}
