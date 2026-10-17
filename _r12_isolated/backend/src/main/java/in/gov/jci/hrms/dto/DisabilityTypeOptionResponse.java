package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DisabilityTypeMaster;

/** Read-only, any-authenticated-user projection of DisabilityTypeMaster for dropdown population - mirrors ReligionOptionResponse. */
public record DisabilityTypeOptionResponse(
        Long id,
        String code,
        String label
) {
    public static DisabilityTypeOptionResponse from(DisabilityTypeMaster disabilityType) {
        return new DisabilityTypeOptionResponse(disabilityType.getId(), disabilityType.getCode(), disabilityType.getLabel());
    }
}
