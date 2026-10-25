package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimFinanceSanction;

import java.math.BigDecimal;
import java.time.Instant;

public record MedicalClaimFinanceSanctionResponse(
        Long id,
        Long claimId,
        int submissionVersion,
        String sanctionedByEmployeeCode,
        Instant sanctionedAt,
        BigDecimal grossSanctionedAmount,
        BigDecimal tdsAmount,
        BigDecimal advanceAdjustmentAmount,
        BigDecimal netPayableAmount,
        String remarks
) {
    public static MedicalClaimFinanceSanctionResponse from(MedicalClaimFinanceSanction sanction) {
        return new MedicalClaimFinanceSanctionResponse(sanction.getId(), sanction.getClaim().getId(),
                sanction.getSubmission().getVersion(), sanction.getSanctionedBy().getEmployeeCode(), sanction.getSanctionedAt(),
                sanction.getGrossSanctionedAmount(), sanction.getTdsAmount(), sanction.getAdvanceAdjustmentAmount(),
                sanction.getNetPayableAmount(), sanction.getRemarks());
    }
}
