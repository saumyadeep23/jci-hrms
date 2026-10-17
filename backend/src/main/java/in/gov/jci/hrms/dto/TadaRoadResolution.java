package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Output #2 of the shared TA/DA resolver — road entitlement, from {@code tada_road_entitlement}. */
public record TadaRoadResolution(
        TadaPolicyResolutionState state,
        String reason,
        Long policyId,
        String policyCode,
        Integer policyVersion,
        LocalDate policyEffectiveFrom,
        LocalDate policyEffectiveTo,
        Long roadRowId,
        Long gradeScaleId,
        String gradeScaleCode,
        String vehicleType,
        boolean admissible,
        String fareBasis,
        BigDecimal ratePerKm,
        BigDecimal maxAmount,
        String conditions,
        LocalDate businessDate
) implements TadaPolicyResolution {

    public static TadaRoadResolution notConfigured(LocalDate businessDate) {
        return new TadaRoadResolution(TadaPolicyResolutionState.NOT_CONFIGURED,
                "No active Tour TA/DA policy effective as of " + businessDate,
                null, null, null, null, null, null, null, null, null, false, null, null, null, null, businessDate);
    }

    public static TadaRoadResolution unresolved(String reason, LocalDate businessDate) {
        return new TadaRoadResolution(TadaPolicyResolutionState.UNRESOLVED, reason,
                null, null, null, null, null, null, null, null, null, false, null, null, null, null, businessDate);
    }

    public static TadaRoadResolution nonAdmissible(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long rowId, Long gradeScaleId, String gradeScaleCode, String vehicleType, LocalDate businessDate) {
        return new TadaRoadResolution(TadaPolicyResolutionState.NON_ADMISSIBLE,
                "Grade " + gradeScaleCode + " is not entitled to road conveyance by " + vehicleType
                        + " under policy " + policyCode,
                policyId, policyCode, policyVersion, effFrom, effTo, rowId, gradeScaleId, gradeScaleCode,
                vehicleType, false, null, null, null, null, businessDate);
    }

    public static TadaRoadResolution resolved(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long rowId, Long gradeScaleId, String gradeScaleCode, String vehicleType,
            String fareBasis, BigDecimal ratePerKm, BigDecimal maxAmount, String conditions, LocalDate businessDate) {
        return new TadaRoadResolution(TadaPolicyResolutionState.RESOLVED, null,
                policyId, policyCode, policyVersion, effFrom, effTo, rowId, gradeScaleId, gradeScaleCode,
                vehicleType, true, fareBasis, ratePerKm, maxAmount, conditions, businessDate);
    }
}
