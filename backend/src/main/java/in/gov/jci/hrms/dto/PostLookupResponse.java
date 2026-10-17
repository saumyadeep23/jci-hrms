package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.VacancyStatus;

/**
 * Narrow Post Master projection for the searchable business post selector. {@code id} is the internal
 * key the UI sends back to the workflow API; every other field is what the user reads. The incumbent is
 * only employee code + name - no other employee data leaves through a lookup.
 */
public record PostLookupResponse(
        Long id,
        String postNumber,
        String businessPostCode,
        String legacyPostCode,
        String title,
        String departmentName,
        String designationTitle,
        VacancyStatus vacancyStatus,
        Incumbent incumbent
) {

    public record Incumbent(String employeeCode, String employeeName) {
    }

    public static PostLookupResponse from(PostMaster post, PostIncumbency substantiveIncumbent) {
        Incumbent incumbent = substantiveIncumbent == null ? null
                : new Incumbent(substantiveIncumbent.getEmployee().getEmployeeCode(),
                        substantiveIncumbent.getEmployee().getFullName());
        return new PostLookupResponse(
                post.getId(),
                post.getPostNumber(),
                post.getBusinessPostCode(),
                post.getLegacyPostCode(),
                post.getTitle(),
                post.getDepartment().getName(),
                post.getDesignation().getTitle(),
                post.getVacancyStatus(),
                incumbent);
    }
}
