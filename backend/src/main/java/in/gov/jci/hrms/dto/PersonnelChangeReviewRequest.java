package in.gov.jci.hrms.dto;

/**
 * Shared scrutinize/approve/reject body for the Bank Account/Qualification/
 * Family/Nominee HR review actions (PIMS Phase 2B-2) - remarks + the
 * optimistic-locking expectedVersion, same convention as
 * PersonalParticularsChangeRequestReviewRequest.
 */
public record PersonnelChangeReviewRequest(String remarks, Long expectedVersion) {
}
