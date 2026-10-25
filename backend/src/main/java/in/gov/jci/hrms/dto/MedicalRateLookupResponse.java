package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MedicalRateCategory;
import in.gov.jci.hrms.entity.MedicalRateMaster;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Employee-facing view of a single applicable ACTIVE rate - never exposes maker/checker/review fields. */
public record MedicalRateLookupResponse(
        MedicalRateCategory category,
        String itemCode,
        String itemName,
        String gradeScaleCode,
        String unit,
        BigDecimal rateAmount,
        Integer recurrenceMonths,
        String conditions,
        String providerConditions,
        String sourceDocument,
        String sourcePage,
        LocalDate effectiveFrom) {

    public static MedicalRateLookupResponse from(MedicalRateMaster m) {
        return new MedicalRateLookupResponse(
                m.getCategory(),
                m.getItemCode(),
                m.getItemName(),
                m.getGradeScale() != null ? m.getGradeScale().getScaleCode() : "ALL_GRADES",
                m.getUnit(),
                m.getRateAmount(),
                m.getRecurrenceMonths(),
                m.getConditions(),
                m.getProviderConditions(),
                m.getSourceDocument(),
                m.getSourcePage(),
                m.getEffectiveFrom());
    }
}
