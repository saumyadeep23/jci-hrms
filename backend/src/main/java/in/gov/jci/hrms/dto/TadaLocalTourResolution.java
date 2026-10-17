package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Output #3 of the shared TA/DA resolver — local-tour entitlement, from
 * {@code tada_local_tour_entitlement}. The table carries no admissibility flag, so
 * {@code NON_ADMISSIBLE} never occurs here — only {@code NOT_CONFIGURED}/{@code UNRESOLVED}/
 * {@code RESOLVED}.
 */
public record TadaLocalTourResolution(
        TadaPolicyResolutionState state,
        String reason,
        Long policyId,
        String policyCode,
        Integer policyVersion,
        LocalDate policyEffectiveFrom,
        LocalDate policyEffectiveTo,
        Long localTourRowId,
        Long gradeScaleId,
        String gradeScaleCode,
        BigDecimal minimumDistanceKm,
        String rateBasis,
        BigDecimal dailyRate,
        String conditions,
        LocalDate businessDate
) implements TadaPolicyResolution {

    public static TadaLocalTourResolution notConfigured(LocalDate businessDate) {
        return new TadaLocalTourResolution(TadaPolicyResolutionState.NOT_CONFIGURED,
                "No active Tour TA/DA policy effective as of " + businessDate,
                null, null, null, null, null, null, null, null, null, null, null, null, businessDate);
    }

    public static TadaLocalTourResolution unresolved(String reason, LocalDate businessDate) {
        return new TadaLocalTourResolution(TadaPolicyResolutionState.UNRESOLVED, reason,
                null, null, null, null, null, null, null, null, null, null, null, null, businessDate);
    }

    public static TadaLocalTourResolution resolved(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long rowId, Long gradeScaleId, String gradeScaleCode,
            BigDecimal minimumDistanceKm, String rateBasis, BigDecimal dailyRate, String conditions,
            LocalDate businessDate) {
        return new TadaLocalTourResolution(TadaPolicyResolutionState.RESOLVED, null,
                policyId, policyCode, policyVersion, effFrom, effTo, rowId, gradeScaleId, gradeScaleCode,
                minimumDistanceKm, rateBasis, dailyRate, conditions, businessDate);
    }
}
