package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.SeniorityRegister;
import java.time.Instant;
import java.util.UUID;

public record SeniorityRegisterResponse(
    Long id, String unitCode, String cadreCode, String gradeCode, String description,
    String status, Integer representationPeriodDays, String extensionAuthorityRole,
    String separationRuleReference, Instant representationDeadline,
    UUID provisionalVersionId, UUID finalVersionId,
    String preparedBy, String preparedByRole,
    String provisionalPublishedBy, Instant provisionalPublishedAt,
    String approvedBy, String approvedByRole, Instant approvedAt,
    String finalPublishedBy, Instant finalPublishedAt,
    String createdBy, Instant createdAt
) {
    public static SeniorityRegisterResponse from(SeniorityRegister r) {
        return new SeniorityRegisterResponse(
            r.getId(), r.getUnitCode(), r.getCadreCode(), r.getGradeCode(), r.getDescription(),
            r.getStatus().name(), r.getRepresentationPeriodDays(), r.getExtensionAuthorityRole(),
            r.getSeparationRuleReference(), r.getRepresentationDeadline(),
            r.getProvisionalVersionId(), r.getFinalVersionId(),
            r.getPreparedBy(), r.getPreparedByRole(),
            r.getProvisionalPublishedBy(), r.getProvisionalPublishedAt(),
            r.getApprovedBy(), r.getApprovedByRole(), r.getApprovedAt(),
            r.getFinalPublishedBy(), r.getFinalPublishedAt(),
            r.getCreatedBy(), r.getCreatedAt()
        );
    }
}
