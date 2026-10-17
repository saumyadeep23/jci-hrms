package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SeniorityRegisterCreateRequest(
    @NotBlank @Size(max=60) String unitCode,
    @NotBlank @Size(max=50) String cadreCode,
    @Size(max=50) String gradeCode,
    @NotBlank @Size(max=300) String description,
    Integer representationPeriodDays,
    @Size(max=80) String extensionAuthorityRole,
    @Size(max=300) String separationRuleReference
) {}
