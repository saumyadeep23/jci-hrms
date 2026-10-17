package in.gov.jci.hrms.dto;

/**
 * Minimal id + label projection of a master-data row (department, designation, regional office, DPC) for the
 * Post Management request forms. Deliberately nothing else from the master record.
 */
public record PostMasterDataOption(Long id, String label) {
}
