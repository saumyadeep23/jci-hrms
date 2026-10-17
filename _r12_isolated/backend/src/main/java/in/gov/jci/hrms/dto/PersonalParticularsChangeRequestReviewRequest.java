package in.gov.jci.hrms.dto;

/** HR approve/reject body - expectedVersion is the optimistic-locking check (same convention as CpfDisputeReviewActionRequest). */
public record PersonalParticularsChangeRequestReviewRequest(String remarks, Long expectedVersion) {
}
