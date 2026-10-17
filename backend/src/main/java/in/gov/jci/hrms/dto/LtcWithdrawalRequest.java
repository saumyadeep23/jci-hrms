package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LtcWithdrawalRequest(
        @NotBlank @Size(max = 2000) String reason,
        @Size(max = 500) String reviewRemarks
) {}
