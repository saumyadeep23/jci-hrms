package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PersonalParticularType;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequest;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequestStatus;

import java.time.Instant;

/**
 * Used for both ESS's own view and HR's review console - HR-only fields
 * (reviewedBy/reviewedAt/reviewRemarks) are simply null until reviewed, no
 * separate admin-only response type is needed (this DTO carries no field an
 * employee shouldn't see about their own request).
 */
public record PersonalParticularsChangeRequestResponse(
        Long id,
        String requestNumber,
        Long employeeId,
        String employeeName,
        PersonalParticularType particularType,
        PersonalParticularsChangeRequestStatus status,
        PersonalParticularsSnapshot currentSnapshot,
        PersonalParticularsSnapshot requestedValues,
        String reason,
        String attachmentS3Key,
        String attachmentOriginalFilename,
        Long raisedById,
        Instant raisedAt,
        Long reviewedById,
        Instant reviewedAt,
        String reviewRemarks,
        Long version
) {
    public static PersonalParticularsChangeRequestResponse from(PersonalParticularsChangeRequest request,
                                                                  PersonalParticularsSnapshot currentSnapshot,
                                                                  PersonalParticularsSnapshot requestedValues) {
        return new PersonalParticularsChangeRequestResponse(
                request.getId(),
                request.getRequestNumber(),
                request.getEmployee().getId(),
                request.getEmployee().getFullName(),
                request.getParticularType(),
                request.getStatus(),
                currentSnapshot,
                requestedValues,
                request.getReason(),
                request.getAttachmentS3Key(),
                request.getAttachmentOriginalFilename(),
                request.getRaisedBy().getId(),
                request.getRaisedAt(),
                request.getReviewedBy() != null ? request.getReviewedBy().getId() : null,
                request.getReviewedAt(),
                request.getReviewRemarks(),
                request.getVersion()
        );
    }
}
