package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.SocialCategory;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * employeeId is a path variable on the owning controller - see
 * EmployeeSocialProfileController. Mirrors OnboardingSocialProfileRequest's
 * field set. HR_ADMIN-only (PUT) - direct edit stays available to HR per
 * Spec Section 79-80/91 ("HR: controlled verification/correction"); an
 * employee only ever reaches these three fields through
 * PersonalParticularsChangeRequestService's self-service/HR-approval flow,
 * never this endpoint (see EmployeeSocialProfileController's @PreAuthorize).
 *
 * <p>isExServiceman/isEws are maintained alongside the other profile fields.
 * this DTO omitted both, leaving no post-onboarding write path for them at
 * all (a discovered gap, not an intentional immutability decision).
 * disabilityTypeId is the new authoritative controlled-vocabulary channel
 * (V127); disabilityType (free text) is still accepted for backward
 * compatibility/legacy values but is no longer what the frontend sends -
 * see EmployeeSocialProfileService.upsert.
 */
public record SocialProfileRequest(
        @NotNull SocialCategory socialCategory,
        @Size(max = 100) String subCasteCommunity,
        boolean isPwbd,
        @Size(max = 100) String disabilityType,
        Long disabilityTypeId,
        /** LEGACY input, ignored (V146): the certified percentage is preserved as recorded and is no longer written from this form - send disabilityBand. */
        @DecimalMin("0.0") @DecimalMax("100.0") BigDecimal disabilityPercentage,
        boolean isExServiceman,
        boolean isEws,
        /** BELOW_40 / AT_LEAST_40 - required when isPwbd. Double TA eligibility is derived from it server-side and is not a request field. */
        DisabilityBand disabilityBand,
        /** Unique Disability ID: upper-cased server-side and validated against ^[A-Z]{2}\d{16}$; required when isPwbd. */
        @Size(max = 18) String udid
) {
    /** Pre-V146 shape, kept so existing callers and tests keep compiling. */
    public SocialProfileRequest(SocialCategory socialCategory, String subCasteCommunity, boolean isPwbd, String disabilityType,
                                Long disabilityTypeId, BigDecimal disabilityPercentage, boolean isExServiceman, boolean isEws) {
        this(socialCategory, subCasteCommunity, isPwbd, disabilityType, disabilityTypeId, disabilityPercentage,
                isExServiceman, isEws, null, null);
    }
}
