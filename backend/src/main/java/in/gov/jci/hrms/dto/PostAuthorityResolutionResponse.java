package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.service.PostAuthorityResolver;

import java.time.LocalDate;

/**
 * Non-mutating GET response for {@code PostAuthorityResolver.resolve} - used by the Post
 * Authority Management screen's read-only resolution status and, for other modules, a
 * preview of what {@code resolveOrThrow} would return, without ever committing to a route.
 * {@code status} is always RESOLVED, VACANT or AMBIGUOUS.
 */
public record PostAuthorityResolutionResponse(
        PostAuthorityType authorityType,
        Long departmentId,
        Long regionalOfficeId,
        Long dpcId,
        LocalDate businessDate,
        PostAuthorityResolver.ResolutionStatus status,
        Long configuredPostId,
        String configuredPostCode,
        String configuredBusinessPostCode,
        String configuredPostTitle,
        Long holderEmployeeId,
        String holderEmployeeCode,
        String holderEmployeeName,
        AssignmentType holderAssignmentType,
        String reasonCode,
        String message
) {
    public static PostAuthorityResolutionResponse from(PostAuthorityResolver.Resolution r) {
        return new PostAuthorityResolutionResponse(
                r.authorityType(),
                r.scope().departmentId(),
                r.scope().regionalOfficeId(),
                r.scope().dpcId(),
                r.businessDate(),
                r.status(),
                r.post() != null ? r.post().getId() : null,
                r.post() != null ? r.post().getPostCode() : null,
                r.post() != null ? r.post().getBusinessPostCode() : null,
                r.post() != null ? r.post().getTitle() : null,
                r.holder() != null ? r.holder().getId() : null,
                r.holder() != null ? r.holder().getEmployeeCode() : null,
                r.holder() != null ? r.holder().getFullName() : null,
                r.holderAssignmentType(),
                r.reasonCode(),
                r.message()
        );
    }
}
