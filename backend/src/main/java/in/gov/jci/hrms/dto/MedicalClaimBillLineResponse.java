package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimBillLine;
import in.gov.jci.hrms.entity.MedicalRateCategory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record MedicalClaimBillLineResponse(
        Long id,
        Long claimId,
        MedicalRateCategory category,
        String itemCode,
        String itemName,
        String providerName,
        LocalDate serviceDate,
        BigDecimal claimedAmount,
        BigDecimal quantity,
        String unit,
        String remarks,
        List<MedicalClaimBillLineDocumentResponse> linkedDocuments
) {
    public static MedicalClaimBillLineResponse from(MedicalClaimBillLine line, List<MedicalClaimBillLineDocumentResponse> linkedDocuments) {
        return new MedicalClaimBillLineResponse(
                line.getId(),
                line.getClaim().getId(),
                line.getCategory(),
                line.getItemCode(),
                line.getItemName(),
                line.getProviderName(),
                line.getServiceDate(),
                line.getClaimedAmount(),
                line.getQuantity(),
                line.getUnit(),
                line.getRemarks(),
                linkedDocuments);
    }
}
