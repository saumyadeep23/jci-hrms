package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostMovementRequestStatus;
import in.gov.jci.hrms.entity.PostMovementType;

import java.time.Instant;
import java.time.LocalDate;

public record MovementRequestResponse(
        Long id,
        String requestNumber,
        PostMovementType movementType,
        PostMovementRequestStatus status,

        Long employeeId,
        String employeeCode,
        String employeeName,

        Long sourcePostId,
        String sourcePostCode,
        String sourcePostTitle,

        Long destinationPostId,
        String destinationPostCode,
        String destinationPostTitle,

        LocalDate effectiveDate,
        String orderReference,
        LocalDate orderDate,
        String reason,
        String remarks,

        String submittedBy,
        Instant submittedAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewRemarks,

        Long version,
        Instant createdAt,
        Instant updatedAt,

        /** Business identifiers for display; the numeric ids above are payload plumbing only. */
        String sourceBusinessPostCode,
        String destinationBusinessPostCode
) {
    /** Pre-business-code shape, kept so existing callers and tests keep compiling. */
    public MovementRequestResponse(
            Long id, String requestNumber, PostMovementType movementType, PostMovementRequestStatus status,
            Long employeeId, String employeeCode, String employeeName,
            Long sourcePostId, String sourcePostCode, String sourcePostTitle,
            Long destinationPostId, String destinationPostCode, String destinationPostTitle,
            LocalDate effectiveDate, String orderReference, LocalDate orderDate, String reason, String remarks,
            String submittedBy, Instant submittedAt, String reviewedBy, Instant reviewedAt, String reviewRemarks,
            Long version, Instant createdAt, Instant updatedAt) {
        this(id, requestNumber, movementType, status, employeeId, employeeCode, employeeName,
                sourcePostId, sourcePostCode, sourcePostTitle, destinationPostId, destinationPostCode,
                destinationPostTitle, effectiveDate, orderReference, orderDate, reason, remarks,
                submittedBy, submittedAt, reviewedBy, reviewedAt, reviewRemarks,
                version, createdAt, updatedAt, null, null);
    }
}
