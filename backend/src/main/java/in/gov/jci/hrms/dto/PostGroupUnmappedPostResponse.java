package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.VacancyStatus;

/** Read-only reconciliation queue item.  Mapping remains a Post Request approval action. */
public record PostGroupUnmappedPostResponse(
        Long postId, String postNumber, String businessPostCode, String legacyPostCode,
        String title, Long departmentId, String departmentName, Long designationId, String designationTitle,
        Long roId, Long dpcId, String gradeSegment, VacancyStatus vacancyStatus) {
    public static PostGroupUnmappedPostResponse from(PostMaster post) {
        return new PostGroupUnmappedPostResponse(post.getId(), post.getPostNumber(), post.getBusinessPostCode(),
                post.getLegacyPostCode(), post.getTitle(), post.getDepartment().getId(), post.getDepartment().getName(),
                post.getDesignation().getId(), post.getDesignation().getTitle(),
                post.getRegionalOffice() != null ? post.getRegionalOffice().getId() : null,
                post.getDepartmentalPurchaseCentre() != null ? post.getDepartmentalPurchaseCentre().getId() : null,
                post.getGradeSegment(), post.getVacancyStatus());
    }
}
