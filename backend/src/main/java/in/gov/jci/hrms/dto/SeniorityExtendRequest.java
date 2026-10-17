package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record SeniorityExtendRequest(
    @NotNull Instant newDeadline,
    @NotBlank String reason,
    String orderReference
) {}
