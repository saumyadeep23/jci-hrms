package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalFinanceBillStatus;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;

import java.math.BigDecimal;
import java.util.List;

public record MedicalClaimFinanceDetailResponse(
        Long id,
        String claimNumber,
        String employeeCode,
        String employeeName,
        BigDecimal totalClaimedAmount,
        BigDecimal totalAllowedAmount,
        ReimbursementClaimStatus status,
        MedicalFinanceBillStatus financeBillStatus,
        String financeExaminationNote,
        String financeReturnReason,
        boolean paymentReadyFromAuthorityGate,
        List<MedicalClaimAdmissibilityLineResponse> admissibilityLines,
        MedicalClaimFinanceSanctionResponse latestSanction
) {
    public static MedicalClaimFinanceDetailResponse from(MedicalClaim claim,
            List<MedicalClaimAdmissibilityLineResponse> admissibilityLines, MedicalClaimFinanceSanctionResponse latestSanction) {
        return new MedicalClaimFinanceDetailResponse(claim.getId(), claim.getClaimNumber(),
                claim.getEmployee().getEmployeeCode(), claim.getEmployee().getFullName(),
                claim.getTotalClaimedAmount(), claim.getTotalAllowedAmount(), claim.getStatus(),
                claim.getFinanceBillStatus(), claim.getFinanceExaminationNote(), claim.getFinanceReturnReason(),
                claim.isPaymentReadyFromAuthorityGate(), admissibilityLines, latestSanction);
    }
}
