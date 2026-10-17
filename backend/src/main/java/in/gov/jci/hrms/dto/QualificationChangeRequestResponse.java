package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.entity.QualificationChangeRequest;
import in.gov.jci.hrms.entity.QualificationChangeRequestType;

import java.time.Instant;

public record QualificationChangeRequestResponse(
        Long id,
        String requestNumber,
        Long employeeId,
        String employeeName,
        QualificationChangeRequestType requestType,
        Long existingQualificationId,
        QualificationResponse currentSnapshot,
        QualificationRequest requestedPayload,
        String reason,
        String evidenceS3Key,
        String evidenceOriginalFilename,
        PersonnelChangeRequestStatus status,
        Long raisedById,
        Instant raisedAt,
        Long reviewedById,
        Instant reviewedAt,
        String reviewRemarks,
        Long resultingQualificationId,
        Long version
) {
    public static QualificationChangeRequestResponse from(QualificationChangeRequest request, QualificationResponse currentSnapshot,
                                                            QualificationRequest requestedPayload) {
        return new QualificationChangeRequestResponse(
                request.getId(),
                request.getRequestNumber(),
                request.getEmployee().getId(),
                request.getEmployee().getFullName(),
                request.getRequestType(),
                request.getExistingQualification() != null ? request.getExistingQualification().getId() : null,
                currentSnapshot,
                requestedPayload,
                request.getReason(),
                request.getEvidenceS3Key(),
                request.getEvidenceOriginalFilename(),
                request.getStatus(),
                request.getRaisedBy().getId(),
                request.getRaisedAt(),
                request.getReviewedBy() != null ? request.getReviewedBy().getId() : null,
                request.getReviewedAt(),
                request.getReviewRemarks(),
                request.getResultingQualification() != null ? request.getResultingQualification().getId() : null,
                request.getVersion()
        );
    }
}
