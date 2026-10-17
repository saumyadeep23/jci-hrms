package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcEligibilityDecision;
import in.gov.jci.hrms.entity.LtcEligibilityReasonCode;
import in.gov.jci.hrms.entity.LtcHomeTownSource;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * The authoritative output of one LTC eligibility evaluation.
 *
 * <p>ruleVersions: list of {ruleCode, version, title} for every rule applied.
 * <p>prerequisites: list of PIMS Core facts required but absent (if any).
 * <p>resolvedHomeTown: the home town value actually used; null if not reached.
 * <p>homeTownSource: which PIMS Core source provided the home town; null when resolvedHomeTown is null.
 * <p>blockContext: computed block/sub-block/occasion context; null for INELIGIBLE decisions before block evaluation.
 */
public record LtcEligibilityResult(
        Long employeeId,
        LocalDate evaluationDate,
        LtcEligibilityDecision decision,
        List<LtcEligibilityReasonCode> reasonCodes,
        List<String> explanations,
        List<RuleVersionRef> ruleVersions,
        List<String> prerequisites,
        ZonedDateTime evaluatedAt,
        String resolvedHomeTown,
        LtcHomeTownSource homeTownSource,
        LtcBlockContext blockContext,
        CarryForwardPolicyContext carryForwardPolicy
) {
    public record RuleVersionRef(String ruleCode, int version, String title) {}

    /**
     * Carry-forward policy semantics for ordinary-regime employees (null for fresh recruits).
     * Populated by evaluateCarryForwardPolicy; null when carry-forward does not apply.
     */
    public record CarryForwardPolicyContext(
            boolean permitted,
            boolean automatic,
            boolean manualHrExtensionRequired,
            int permittedDurationCalendarYears,
            String ruleCode,
            int ruleVersion,
            boolean createsAdditionalEntitlement
    ) {}

    /**
     * Computed DoPT block/occasion context for the evaluation date.
     *
     * <p>For ordinary regime: blockStartYear/blockEndYear (4-year block) and
     * subBlockStartYear/subBlockEndYear (2-year sub-block) are set; freshRecruitServiceYear
     * and occasionType are null (engine does not determine which entitlement the employee uses).
     *
     * <p>For fresh-recruit regime: freshRecruitServiceYear (1–8) and occasionType
     * ("HOME_TOWN" or "ANYWHERE_IN_INDIA") are set; block fields are null.
     *
     * <p>Null when blockContext was not reached (INELIGIBLE before home town resolution).
     */
    public record LtcBlockContext(
            String regime,              // "ORDINARY" | "FRESH_RECRUIT"
            Integer blockStartYear,     // ordinary: 4-year block start year; null for fresh recruit
            Integer blockEndYear,       // ordinary: 4-year block end year; null for fresh recruit
            Integer subBlockStartYear,  // ordinary: 2-year sub-block start year; null for fresh recruit
            Integer subBlockEndYear,    // ordinary: 2-year sub-block end year; null for fresh recruit
            Integer freshRecruitServiceYear, // 1–8 for fresh recruits; null for ordinary
            String occasionType         // "HOME_TOWN" | "ANYWHERE_IN_INDIA" | null for ordinary
    ) {}

    public boolean isEligible() { return decision == LtcEligibilityDecision.ELIGIBLE; }
}
