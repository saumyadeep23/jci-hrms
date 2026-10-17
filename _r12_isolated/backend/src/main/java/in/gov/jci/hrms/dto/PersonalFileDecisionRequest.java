package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
public final class PersonalFileDecisionRequest {
    private PersonalFileDecisionRequest() { }
    public record Verify(@NotNull Long expectedVersion, String remarks) { }
    public record Reject(@NotNull Long expectedVersion, @NotBlank String reason) { }
}
