package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.DisabilityPercentageBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.entity.SocialCategory;

import java.math.BigDecimal;

/**
 * isExServiceman/isEws and the disabilityTypeId/Code/Label/
 * disabilityPercentageBand fields were added in V127/Phase 2 - see
 * SocialProfileRequest's javadoc for why. disabilityPercentageBand (five reporting bands) is always
 * DERIVED from the historical disabilityPercentage (never independently stored - Spec
 * Section 85/87) and is unchanged for the self-service screens that read it.
 *
 * <p>V146 additions: {@code disabilityBand} is the authoritative two-value band (Below 40% / 40% and above) chosen on Onboarding /
 * Edit Employee; {@code doubleTaEligible} is derived from it server-side and is read-only; {@code udid} is the sensitive Unique
 * Disability ID (returned only here - the single-employee, HR-authorised read; every other API omits it or masks it);
 * {@code legacyPercentageConflict}, {@code disabilityTypeActive}, {@code suggestedDisabilityTypeCode} and {@code udidMissing}
 * flag legacy data for HR review - nothing is ever auto-corrected.
 */
public record SocialProfileResponse(
        Long id,
        Long employeeId,
        SocialCategory socialCategory,
        String subCasteCommunity,
        boolean isPwbd,
        /** Legacy free-text value - see EmployeeSocialProfile.disabilityType's javadoc. Null for rows recorded after V127 unless disabilityTypeId genuinely didn't match a controlled category. */
        String disabilityType,
        Long disabilityTypeId,
        String disabilityTypeCode,
        String disabilityTypeLabel,
        BigDecimal disabilityPercentage,
        DisabilityPercentageBand disabilityPercentageBand,
        boolean isExServiceman,
        boolean isEws,
        DisabilityBand disabilityBand,
        boolean doubleTaEligible,
        String udid,
        boolean legacyPercentageConflict,
        /** False when the recorded type is a retired (pre-V146) category that HR still has to confirm or replace. */
        boolean disabilityTypeActive,
        /** HR-approved suggested replacement code (VH/HH/MH) for a retired type - shown, never applied automatically. */
        String suggestedDisabilityTypeCode,
        /** True when disability is declared but no UDID is on record yet (HR cleansing). */
        boolean udidMissing
) {
    public static SocialProfileResponse from(EmployeeSocialProfile profile) {
        DisabilityTypeMaster type = profile.getDisabilityTypeMaster();
        return new SocialProfileResponse(
                profile.getId(),
                profile.getEmployee().getId(),
                profile.getSocialCategory(),
                profile.getSubCasteCommunity(),
                profile.isPwbd(),
                profile.getDisabilityType(),
                type != null ? type.getId() : null,
                type != null ? type.getCode() : null,
                type != null ? type.getLabel() : null,
                profile.getDisabilityPercentage(),
                DisabilityPercentageBand.forExact(profile.getDisabilityPercentage()),
                profile.isExServiceman(),
                profile.isEws(),
                profile.effectiveDisabilityBand(),
                profile.isDoubleTaEligible(),
                profile.getUdid(),
                profile.hasLegacyPercentageConflict(),
                type == null || type.isActive(),
                type != null && !type.isActive() ? type.getSupersededByCode() : null,
                profile.isPwbd() && profile.getUdid() == null
        );
    }

    /** Copy without the UDID value, for any consumer that is not the single-employee HR form (the value is replaced by nothing; udidMissing still says whether one exists). */
    public SocialProfileResponse withoutUdid() {
        return new SocialProfileResponse(id, employeeId, socialCategory, subCasteCommunity, isPwbd, disabilityType, disabilityTypeId,
                disabilityTypeCode, disabilityTypeLabel, disabilityPercentage, disabilityPercentageBand, isExServiceman, isEws,
                disabilityBand, doubleTaEligible, null, legacyPercentageConflict, disabilityTypeActive,
                suggestedDisabilityTypeCode, udidMissing);
    }
}
