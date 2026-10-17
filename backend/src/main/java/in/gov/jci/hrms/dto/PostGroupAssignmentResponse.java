package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostScaleGroupAssignment;

import java.time.Instant;
import java.time.LocalDate;

public record PostGroupAssignmentResponse(
        Long id,
        Long postId,
        String postCode,
        Long groupId,
        String groupCode,
        LocalDate effectiveDate,
        LocalDate effectiveEndDate,
        String assignedBy,
        Instant createdAt
) {
    public static PostGroupAssignmentResponse from(PostScaleGroupAssignment a) {
        return new PostGroupAssignmentResponse(
                a.getId(),
                a.getPost().getId(),
                a.getPost().getPostCode(),
                a.getGroup().getId(),
                a.getGroup().getGroupCode(),
                a.getEffectiveDate(),
                a.getEffectiveEndDate(),
                a.getAssignedBy(),
                a.getCreatedAt());
    }
}
