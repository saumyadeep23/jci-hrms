package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TadaJourneyEntitlement;

import java.math.BigDecimal;
import java.time.Instant;

public record TadaJourneyEntitlementResponse(
        Long id,
        Long policyId,
        String policyCode,
        Long gradeScaleId,
        String scaleCode,
        String journeyMode,
        String travelCategory,
        boolean admissible,
        String classCode,
        String classLabel,
        String fareBasis,
        BigDecimal fareLimit,
        String conditions,
        boolean active,
        boolean applicableForLtc,
        boolean applicableForTour,
        Instant createdAt
) {
    public static TadaJourneyEntitlementResponse from(TadaJourneyEntitlement row) {
        return new TadaJourneyEntitlementResponse(
                row.getId(),
                row.getPolicy().getId(),
                row.getPolicy().getPolicyCode(),
                row.getGradeScale().getId(),
                row.getGradeScale().getScaleCode(),
                row.getJourneyMode(),
                row.getTravelCategory(),
                row.isAdmissible(),
                row.getClassCode(),
                row.getClassLabel(),
                row.getFareBasis(),
                row.getFareLimit(),
                row.getConditions(),
                row.isActive(),
                row.isApplicableForLtc(),
                row.isApplicableForTour(),
                row.getCreatedAt());
    }
}
