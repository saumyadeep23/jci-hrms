package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Output #1 of the shared TA/DA resolver — Tour-context journey eligibility (mode/class/fare basis),
 * resolved via {@code TadaJourneyEntitlementAdapter.resolveTour(...)}. Deliberately separate from
 * {@code LtcTadaEntitlement} (LTC-shaped, consumed as-is by {@code LtcSanctionLedger}) even though
 * both read {@code tada_journey_entitlement} — this one is scoped to {@code applicable_for_tour}.
 */
public record TadaJourneyResolution(
        TadaPolicyResolutionState state,
        String reason,
        Long policyId,
        String policyCode,
        Integer policyVersion,
        LocalDate policyEffectiveFrom,
        LocalDate policyEffectiveTo,
        Long journeyRowId,
        Long gradeScaleId,
        String gradeScaleCode,
        String journeyMode,
        String travelCategory,
        String classCode,
        String classLabel,
        boolean admissible,
        String fareBasis,
        BigDecimal fareLimit,
        String conditions,
        LocalDate businessDate
) implements TadaPolicyResolution {

    public static TadaJourneyResolution notConfigured(LocalDate businessDate) {
        return new TadaJourneyResolution(TadaPolicyResolutionState.NOT_CONFIGURED,
                "No active Tour TA/DA policy effective as of " + businessDate,
                null, null, null, null, null, null, null, null, null, null, null, null,
                false, null, null, null, businessDate);
    }

    public static TadaJourneyResolution unresolved(String reason, LocalDate businessDate) {
        return new TadaJourneyResolution(TadaPolicyResolutionState.UNRESOLVED, reason,
                null, null, null, null, null, null, null, null, null, null, null, null,
                false, null, null, null, businessDate);
    }

    public static TadaJourneyResolution nonAdmissible(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long rowId, Long gradeScaleId, String gradeScaleCode,
            String journeyMode, String travelCategory, String classCode, String classLabel,
            LocalDate businessDate) {
        return new TadaJourneyResolution(TadaPolicyResolutionState.NON_ADMISSIBLE,
                "Grade " + gradeScaleCode + " is not entitled to " + journeyMode + "/" + travelCategory
                        + " under policy " + policyCode,
                policyId, policyCode, policyVersion, effFrom, effTo,
                rowId, gradeScaleId, gradeScaleCode, journeyMode, travelCategory,
                classCode, classLabel, false, null, null, null, businessDate);
    }

    public static TadaJourneyResolution resolved(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long rowId, Long gradeScaleId, String gradeScaleCode,
            String journeyMode, String travelCategory, String classCode, String classLabel,
            String fareBasis, BigDecimal fareLimit, String conditions, LocalDate businessDate) {
        return new TadaJourneyResolution(TadaPolicyResolutionState.RESOLVED, null,
                policyId, policyCode, policyVersion, effFrom, effTo,
                rowId, gradeScaleId, gradeScaleCode, journeyMode, travelCategory,
                classCode, classLabel, true, fareBasis, fareLimit, conditions, businessDate);
    }
}
