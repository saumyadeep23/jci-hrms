package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LanguageMaster;

/** Read-only, any-authenticated-user projection of LanguageMaster for dropdown population - mirrors StateOptionResponse. */
public record LanguageOptionResponse(
        Long id,
        String code,
        String label
) {
    public static LanguageOptionResponse from(LanguageMaster language) {
        return new LanguageOptionResponse(language.getId(), language.getCode(), language.getLabel());
    }
}
