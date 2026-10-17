package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Output #5 of the shared TA/DA resolver — DA duration-slab match, from
 * {@code tada_da_duration_slab}. Zero matching slabs for a fully-described (duration, applicable-to)
 * pair is a {@code POLICY_CONFIGURATION_GAP} (the known exact-3h/6h/8h boundary gaps), not an
 * {@code UNRESOLVED} — the input is complete, the policy table just doesn't cover it.
 */
public record TadaDaDurationResolution(
        TadaPolicyResolutionState state,
        String reason,
        Long policyId,
        String policyCode,
        Integer policyVersion,
        LocalDate policyEffectiveFrom,
        LocalDate policyEffectiveTo,
        Long slabRowId,
        String applicableTo,
        Integer minMinutes,
        Boolean minInclusive,
        Integer maxMinutes,
        Boolean maxInclusive,
        BigDecimal ratePercent,
        String sourceCondition,
        int durationMinutesRequested,
        LocalDate businessDate
) implements TadaPolicyResolution {

    public static TadaDaDurationResolution notConfigured(int durationMinutesRequested, LocalDate businessDate) {
        return new TadaDaDurationResolution(TadaPolicyResolutionState.NOT_CONFIGURED,
                "No active Tour TA/DA policy effective as of " + businessDate,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                durationMinutesRequested, businessDate);
    }

    public static TadaDaDurationResolution unresolved(String reason, int durationMinutesRequested, LocalDate businessDate) {
        return new TadaDaDurationResolution(TadaPolicyResolutionState.UNRESOLVED, reason,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                durationMinutesRequested, businessDate);
    }

    public static TadaDaDurationResolution policyConfigurationGap(String reason, int durationMinutesRequested, LocalDate businessDate) {
        return new TadaDaDurationResolution(TadaPolicyResolutionState.POLICY_CONFIGURATION_GAP, reason,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                durationMinutesRequested, businessDate);
    }

    public static TadaDaDurationResolution resolved(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long slabRowId, String applicableTo, Integer minMinutes, boolean minInclusive,
            Integer maxMinutes, boolean maxInclusive, BigDecimal ratePercent, String sourceCondition,
            int durationMinutesRequested, LocalDate businessDate) {
        return new TadaDaDurationResolution(TadaPolicyResolutionState.RESOLVED, null,
                policyId, policyCode, policyVersion, effFrom, effTo, slabRowId, applicableTo,
                minMinutes, minInclusive, maxMinutes, maxInclusive, ratePercent, sourceCondition,
                durationMinutesRequested, businessDate);
    }
}
