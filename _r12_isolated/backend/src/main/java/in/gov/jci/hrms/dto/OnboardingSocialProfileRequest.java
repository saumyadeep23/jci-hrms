package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.SocialCategory;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Onboarding wizard's Personal Details step's reservation/social-profile
 * fields - optional, not one of the 8 required data-bearing steps (see
 * EmployeeOnboardingService - this group isn't counted in
 * OnboardingDraftResponse.completionPercentage and isn't required by
 * finalize()). employeeId is derived at finalize time, not part of this body.
 *
 * <p>isExServiceman/isEws/isPwbd/disabilityPercentage all live under
 * this same step's UI as of PIMS Personal Particulars Phase 2 (V127) -
 * previously isExServiceman/isEws were captured on the wizard's
 * Family step, a UI/domain-boundary defect (Spec Section 74-78) fixed by
 * this phase; the underlying DB column was already employee-level and did
 * not need to move. disabilityTypeId is the new authoritative
 * controlled-vocabulary channel (V127); the legacy free-text disabilityType
 * is still accepted for backward compatibility but the frontend no longer
 * sends it.
 */
public record OnboardingSocialProfileRequest(
        @NotNull SocialCategory socialCategory,
        @Size(max = 100) String subCasteCommunity,
        boolean isPwbd,
        @Size(max = 100) String disabilityType,
        Long disabilityTypeId,
        /** LEGACY input, ignored (V146) - see SocialProfileRequest. */
        @DecimalMin("0.0") @DecimalMax("100.0") BigDecimal disabilityPercentage,
        boolean isExServiceman,
        boolean isEws,
        /** BELOW_40 / AT_LEAST_40 - required when isPwbd. */
        DisabilityBand disabilityBand,
        /** Unique Disability ID (normalised upper-case, ^[A-Z]{2}\d{16}$) - required when isPwbd. */
        @Size(max = 18) String udid
) {
    /** Pre-V146 shape, kept so existing callers, drafts and tests keep compiling / deserialising. */
    public OnboardingSocialProfileRequest(SocialCategory socialCategory, String subCasteCommunity, boolean isPwbd, String disabilityType,
                                          Long disabilityTypeId, BigDecimal disabilityPercentage, boolean isExServiceman, boolean isEws) {
        this(socialCategory, subCasteCommunity, isPwbd, disabilityType, disabilityTypeId, disabilityPercentage,
                isExServiceman, isEws, null, null);
    }
}
