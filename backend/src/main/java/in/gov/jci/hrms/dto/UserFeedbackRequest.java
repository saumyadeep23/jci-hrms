package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.*;

public record UserFeedbackRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Email @Size(max = 254) @Pattern(regexp = "^[^\\r\\n]+$") String email,
        @NotBlank @Pattern(regexp = "^\\+?[0-9 ()-]{7,20}$", message = "Enter a valid mobile number") String mobile,
        @NotBlank @Size(max = 100) String module,
        @NotBlank @Size(max = 150) String function,
        @NotBlank @Size(max = 2000) String description) {}
