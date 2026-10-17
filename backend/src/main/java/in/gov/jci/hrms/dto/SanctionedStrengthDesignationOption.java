package in.gov.jci.hrms.dto;

/** Minimal designation metadata used to constrain sanctioned-strength combinations in the maker form. */
public record SanctionedStrengthDesignationOption(Long id, String label, Long gradeScaleId, Long departmentId) { }
