package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.MedicalRateMaster;
import in.gov.jci.hrms.entity.MedicalRateMasterStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record MedicalRateMasterResponse(
        Long id,
        MedicalRateCategory category,
        String itemCode,
        String itemName,
        Long gradeScaleId,
        String gradeScaleCode,
        String unit,
        BigDecimal rateAmount,
        Integer recurrenceMonths,
        String conditions,
        String providerConditions,
        String sourceDocument,
        String sourcePage,
        String amendmentReference,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        MedicalRateMasterStatus status,
        int version,
        Long submittedById,
        String submittedByCode,
        Instant submittedAt,
        Long reviewedById,
        String reviewedByCode,
        Instant reviewedAt,
        String reviewRemarks,
        Long supersededById,
        Instant supersededAt) {

    public static MedicalRateMasterResponse from(MedicalRateMaster m) {
        return new MedicalRateMasterResponse(
                m.getId(),
                m.getCategory(),
                m.getItemCode(),
                m.getItemName(),
                m.getGradeScale() != null ? m.getGradeScale().getId() : null,
                m.getGradeScale() != null ? m.getGradeScale().getScaleCode() : null,
                m.getUnit(),
                m.getRateAmount(),
                m.getRecurrenceMonths(),
                m.getConditions(),
                m.getProviderConditions(),
                m.getSourceDocument(),
                m.getSourcePage(),
                m.getAmendmentReference(),
                m.getEffectiveFrom(),
                m.getEffectiveTo(),
                m.getStatus(),
                m.getVersion(),
                m.getSubmittedBy() != null ? m.getSubmittedBy().getId() : null,
                m.getSubmittedBy() != null ? m.getSubmittedBy().getEmployeeCode() : null,
                m.getSubmittedAt(),
                m.getReviewedBy() != null ? m.getReviewedBy().getId() : null,
                m.getReviewedBy() != null ? m.getReviewedBy().getEmployeeCode() : null,
                m.getReviewedAt(),
                m.getReviewRemarks(),
                m.getSupersededBy() != null ? m.getSupersededBy().getId() : null,
                m.getSupersededAt());
    }
}
