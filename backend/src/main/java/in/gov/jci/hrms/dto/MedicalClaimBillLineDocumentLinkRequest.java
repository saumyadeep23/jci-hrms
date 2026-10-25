package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

public record MedicalClaimBillLineDocumentLinkRequest(
        @NotNull Long claimDocumentId,
        Integer pageStart,
        Integer pageEnd
) {
}
