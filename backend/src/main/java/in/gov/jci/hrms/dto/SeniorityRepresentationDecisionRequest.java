package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotBlank;
public record SeniorityRepresentationDecisionRequest(
    @NotBlank String decision,
    @NotBlank String remarks,
    String correctedEntryJson
) {}
