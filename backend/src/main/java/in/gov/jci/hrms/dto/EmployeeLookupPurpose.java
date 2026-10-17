package in.gov.jci.hrms.dto;

/** Why a Post Management screen is asking for an employee; fixes the required permission and the eligibility rules. */
public enum EmployeeLookupPurpose {

    /** Movement subject: an active employee; the response also carries their current substantive post. */
    MOVEMENT("POST_MOVEMENT_SUBMIT", true, false),
    /** Posting-history search: any employee, separated ones included. */
    HISTORY_POSTING("POST_MOVEMENT_VIEW", false, true),
    /** Roster liaison officer: only an active holder of the LIAISON_OFFICER Functional Role. */
    LIAISON_OFFICER("POST_ROSTER_SUBMIT", false, false);

    private final String requiredPermission;
    private final boolean includeCurrentPost;
    private final boolean includeSeparated;

    EmployeeLookupPurpose(String requiredPermission, boolean includeCurrentPost, boolean includeSeparated) {
        this.requiredPermission = requiredPermission;
        this.includeCurrentPost = includeCurrentPost;
        this.includeSeparated = includeSeparated;
    }

    public String requiredPermission() {
        return requiredPermission;
    }

    public boolean includeCurrentPost() {
        return includeCurrentPost;
    }

    public boolean includeSeparated() {
        return includeSeparated;
    }
}
