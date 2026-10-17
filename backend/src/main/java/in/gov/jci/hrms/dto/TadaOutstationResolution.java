package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Output #4 of the shared TA/DA resolver — the raw {@code tada_outstation_entitlement} row
 * (room-rent basis/amount, DA basis/amount, city category). This record only carries the resolved
 * row; interpreting {@code roomRentBasis}/{@code daBasis} (CEILING/ACTUAL, FIXED/ACTUAL_UP_TO_CEILING)
 * into an actual computable amount or a TA3-deferral marker is TA2's job, not this resolver's.
 * The table carries no admissibility flag, so {@code NON_ADMISSIBLE} never occurs here.
 */
public record TadaOutstationResolution(
        TadaPolicyResolutionState state,
        String reason,
        Long policyId,
        String policyCode,
        Integer policyVersion,
        LocalDate policyEffectiveFrom,
        LocalDate policyEffectiveTo,
        Long outstationRowId,
        Long gradeScaleId,
        String gradeScaleCode,
        String cityCategory,
        String roomRentBasis,
        BigDecimal roomRentAmount,
        String daBasis,
        BigDecimal daAmount,
        String conditions,
        LocalDate businessDate
) implements TadaPolicyResolution {

    public static TadaOutstationResolution notConfigured(LocalDate businessDate) {
        return new TadaOutstationResolution(TadaPolicyResolutionState.NOT_CONFIGURED,
                "No active Tour TA/DA policy effective as of " + businessDate,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, businessDate);
    }

    public static TadaOutstationResolution unresolved(String reason, LocalDate businessDate) {
        return new TadaOutstationResolution(TadaPolicyResolutionState.UNRESOLVED, reason,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, businessDate);
    }

    public static TadaOutstationResolution resolved(
            Long policyId, String policyCode, int policyVersion, LocalDate effFrom, LocalDate effTo,
            Long rowId, Long gradeScaleId, String gradeScaleCode, String cityCategory,
            String roomRentBasis, BigDecimal roomRentAmount, String daBasis, BigDecimal daAmount,
            String conditions, LocalDate businessDate) {
        return new TadaOutstationResolution(TadaPolicyResolutionState.RESOLVED, null,
                policyId, policyCode, policyVersion, effFrom, effTo, rowId, gradeScaleId, gradeScaleCode,
                cityCategory, roomRentBasis, roomRentAmount, daBasis, daAmount, conditions, businessDate);
    }
}
