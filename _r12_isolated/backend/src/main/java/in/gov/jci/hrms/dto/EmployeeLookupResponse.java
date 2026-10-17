package in.gov.jci.hrms.dto;

/**
 * Narrow employee projection for the searchable employee-code selector: identity for display plus the
 * internal key the UI sends back. Deliberately nothing else from the Employee record (no personal,
 * statutory, bank or contact data). {@code currentPost} is only populated for the MOVEMENT purpose, so the
 * form can prefill the source seat.
 */
public record EmployeeLookupResponse(
        Long id,
        String employeeCode,
        String fullName,
        String designationTitle,
        CurrentPost currentPost
) {

    public record CurrentPost(Long postId, String businessPostCode, String title) {
    }
}
