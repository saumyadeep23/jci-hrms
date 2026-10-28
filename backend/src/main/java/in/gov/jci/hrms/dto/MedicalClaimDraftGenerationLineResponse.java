package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLine;
import in.gov.jci.hrms.entity.MedicalClaimDraftGenerationLineDecision;

import java.math.BigDecimal;

public record MedicalClaimDraftGenerationLineResponse(
        Long id,
        Long sourceDocumentId,
        String sourceDocumentType,
        Integer sourcePageStart,
        Integer sourcePageEnd,
        String categoryHint,
        String itemName,
        BigDecimal quantity,
        String unit,
        BigDecimal unitAmount,
        BigDecimal discountAmount,
        BigDecimal taxAmount,
        BigDecimal netAmount,
        BigDecimal confidence,
        String warningCodes,
        boolean possibleDeposit,
        boolean requiresReview,
        String decisionStatus,
        String decisionCategory,
        boolean reviewConfirmed,
        Long resultingBillLineId) {

    public static MedicalClaimDraftGenerationLineResponse from(MedicalClaimDraftGenerationLine line,
                                                                 MedicalClaimDraftGenerationLineDecision decision) {
        return new MedicalClaimDraftGenerationLineResponse(
                line.getId(),
                line.getSourceDocument() != null ? line.getSourceDocument().getId() : null,
                line.getSourceDocumentType() != null ? line.getSourceDocumentType().name() : null,
                line.getSourcePageStart(),
                line.getSourcePageEnd(),
                line.getCategoryHint() != null ? line.getCategoryHint().name() : null,
                line.getItemName(),
                line.getQuantity(),
                line.getUnit(),
                line.getUnitAmount(),
                line.getDiscountAmount(),
                line.getTaxAmount(),
                line.getNetAmount(),
                line.getConfidence(),
                line.getWarningCodes(),
                line.isPossibleDeposit(),
                line.isRequiresReview(),
                decision != null ? decision.getDecision().name() : null,
                decision != null && decision.getCategory() != null ? decision.getCategory().name() : null,
                decision != null && decision.isReviewConfirmed(),
                decision != null && decision.getResultingBillLine() != null ? decision.getResultingBillLine().getId() : null);
    }
}
