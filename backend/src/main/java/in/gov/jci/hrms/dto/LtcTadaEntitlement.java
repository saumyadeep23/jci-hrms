package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * TA/DA travel mode and class entitlement for LTC, sourced exclusively from the TA/DA module.
 *
 * <p>LTC never calculates travel class independently — it consumes whatever the TA/DA
 * module returns. {@code resolvable=false} indicates NOT_CONFIGURED, UNRESOLVED, or NON_ADMISSIBLE.
 *
 * <p>configurationState:
 * <ul>
 *   <li>{@code RESOLVED} — policy found, grade scale found, journey row found, active, LTC-applicable,
 *       and admissible. {@code resolvable=true}.</li>
 *   <li>{@code NON_ADMISSIBLE} — row found but this grade is not entitled to the selected class.
 *       {@code resolvable=false}.</li>
 *   <li>{@code UNRESOLVED} — policy exists but cannot resolve for this employee/mode/category.
 *       {@code resolvable=false}.</li>
 *   <li>{@code NOT_CONFIGURED} — no active LTC TA/DA policy effective as of the business date.
 *       {@code resolvable=false}.</li>
 * </ul>
 */
public record LtcTadaEntitlement(
        // ---- Legacy fields (preserved for backward compat) ----------------
        String trainClass,          // derived from classCode; null when not configured / unresolved
        boolean airEligible,        // derived from journeyMode+admissible; false when not resolved
        String sourceRuleCode,      // policy code; null when not configured
        Integer sourceRuleVersion,  // policy version; null when not configured
        String configurationState,  // "RESOLVED" | "NOT_CONFIGURED" | "UNRESOLVED" | "NON_ADMISSIBLE"
        String derivedFrom,         // resolution reason / source description
        boolean resolvable,         // true only when RESOLVED and admissible

        // ---- Full journey evidence ----------------------------------------
        Long policyId,
        String policyCode,
        Integer policyVersion,
        LocalDate policyEffectiveFrom,
        LocalDate policyEffectiveTo,
        Long journeyRowId,
        Long gradeScaleId,
        String gradeScaleCode,
        String selectedJourneyMode,
        String selectedTravelCategory,
        String classCode,
        String classLabel,
        boolean admissible,
        String fareBasis,
        BigDecimal fareLimit,
        String conditions,
        LocalDate businessDate
) {
    public static final String STATE_RESOLVED       = "RESOLVED";
    public static final String STATE_NOT_CONFIGURED = "NOT_CONFIGURED";
    public static final String STATE_UNRESOLVED     = "UNRESOLVED";
    public static final String STATE_NON_ADMISSIBLE = "NON_ADMISSIBLE";

    /** No active LTC TA/DA policy effective as of the business date. */
    public static LtcTadaEntitlement notConfigured() {
        return new LtcTadaEntitlement(
                null, false, null, null,
                STATE_NOT_CONFIGURED,
                "TA/DA travel class entitlement not yet configured — LTC cannot determine this independently",
                false,
                null, null, null, null, null,
                null, null, null, null, null,
                null, null, false, null, null, null, null);
    }

    /** Policy exists but cannot resolve for this employee/mode/category (with explicit reason). */
    public static LtcTadaEntitlement unresolved(String reason) {
        return new LtcTadaEntitlement(
                null, false, null, null,
                STATE_UNRESOLVED, reason, false,
                null, null, null, null, null,
                null, null, null, null, null,
                null, null, false, null, null, null, null);
    }

    /**
     * Legacy resolved factory (backward compat for tests / old callers).
     * Use the full factory when all evidence is available.
     */
    public static LtcTadaEntitlement resolved(
            String trainClass, boolean airEligible,
            String sourceRuleCode, int sourceRuleVersion, String derivedFrom) {
        return new LtcTadaEntitlement(
                trainClass, airEligible, sourceRuleCode, sourceRuleVersion,
                STATE_RESOLVED, derivedFrom, true,
                null, null, null, null, null,
                null, null, null, null, null,
                null, null, true, null, null, null, null);
    }

    /** Full resolved factory with complete journey evidence. */
    public static LtcTadaEntitlement resolvedJourney(
            Long policyId, String policyCode, int policyVersion,
            LocalDate policyEffectiveFrom, LocalDate policyEffectiveTo,
            Long journeyRowId, Long gradeScaleId, String gradeScaleCode,
            String journeyMode, String travelCategory,
            String classCode, String classLabel,
            String fareBasis, BigDecimal fareLimit, String conditions,
            LocalDate businessDate) {
        boolean air = "AIR".equals(journeyMode);
        return new LtcTadaEntitlement(
                classCode, air,
                policyCode, policyVersion,
                STATE_RESOLVED,
                "Resolved via policy " + policyCode + " v" + policyVersion + " as of " + businessDate,
                true,
                policyId, policyCode, policyVersion, policyEffectiveFrom, policyEffectiveTo,
                journeyRowId, gradeScaleId, gradeScaleCode,
                journeyMode, travelCategory,
                classCode, classLabel,
                true, fareBasis, fareLimit, conditions, businessDate);
    }

    /** Row found but the grade is not entitled to the selected class. */
    public static LtcTadaEntitlement nonAdmissible(
            Long policyId, String policyCode, int policyVersion,
            LocalDate policyEffectiveFrom, LocalDate policyEffectiveTo,
            Long journeyRowId, Long gradeScaleId, String gradeScaleCode,
            String journeyMode, String travelCategory,
            String classCode, String classLabel, LocalDate businessDate) {
        return new LtcTadaEntitlement(
                classCode, false,
                policyCode, policyVersion,
                STATE_NON_ADMISSIBLE,
                "Grade " + gradeScaleCode + " is not entitled to " + journeyMode + "/" + travelCategory
                        + " under policy " + policyCode,
                false,
                policyId, policyCode, policyVersion, policyEffectiveFrom, policyEffectiveTo,
                journeyRowId, gradeScaleId, gradeScaleCode,
                journeyMode, travelCategory,
                classCode, classLabel,
                false, null, null, null, businessDate);
    }
}
