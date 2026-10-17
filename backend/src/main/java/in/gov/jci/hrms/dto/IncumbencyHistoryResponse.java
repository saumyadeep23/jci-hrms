package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.AssignmentType;

import java.time.Instant;
import java.time.LocalDate;

public record IncumbencyHistoryResponse(
        Long id,
        Long postId,
        String postCode,
        String postTitle,
        Long employeeId,
        String employeeCode,
        String employeeName,
        AssignmentType assignmentType,
        LocalDate startDate,
        LocalDate endDate,
        String orderReference,
        Long movementRequestId,
        boolean active,
        Instant createdAt,
        String businessPostCode,
        String movementRequestNumber
) {
    /** Pre-business-code shape, kept so existing callers and tests keep compiling. */
    public IncumbencyHistoryResponse(
            Long id, Long postId, String postCode, String postTitle,
            Long employeeId, String employeeCode, String employeeName,
            AssignmentType assignmentType, LocalDate startDate, LocalDate endDate, String orderReference,
            Long movementRequestId, boolean active, Instant createdAt) {
        this(id, postId, postCode, postTitle, employeeId, employeeCode, employeeName, assignmentType,
                startDate, endDate, orderReference, movementRequestId, active, createdAt, null, null);
    }
}
