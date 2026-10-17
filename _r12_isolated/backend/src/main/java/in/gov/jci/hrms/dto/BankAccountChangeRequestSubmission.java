package in.gov.jci.hrms.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * PIMS Phase 2B-2 - ESS self-service submission for
 * POST /api/v1/ess/bank-account/change-requests. Unlike the pre-existing
 * HR-direct {@link EmployeeBankAccountRequest} (unchanged, still used for
 * HR-created rows, e.g. at onboarding), submitting THIS never creates an
 * ACTIVE/primary-disbursal account - see EmployeeBankAccountService.submitChangeRequest.
 */
public record BankAccountChangeRequestSubmission(
        @NotBlank @Size(max = 150) String bankName,
        @NotBlank @Size(max = 150) String bankBranch,
        @NotBlank @Size(max = 35) String bankAccountNumber,
        @NotBlank @Size(max = 35) String reenterBankAccountNumber,
        @NotBlank @Pattern(regexp = "^[A-Z]{4}0[A-Z0-9]{6}$") String bankIfsc,
        @Size(max = 500) String cancelledChequeS3Key,
        @NotBlank String reason
) {
    @AssertTrue(message = "bankAccountNumber and reenterBankAccountNumber must match")
    @JsonIgnore
    public boolean isAccountNumberConfirmed() {
        return bankAccountNumber != null && bankAccountNumber.equals(reenterBankAccountNumber);
    }
}
