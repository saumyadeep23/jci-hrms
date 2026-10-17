package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.service.PostAuthorityResolver;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A landed (approved) POST-08 authority configuration row, with a read-only current-incumbent /
 * resolution snapshot attached by the service (never computed or cached on the entity itself -
 * this DTO is a point-in-time view). {@code resolutionStatus} is always one of RESOLVED, VACANT
 * or AMBIGUOUS - the API never silently picks a holder.
 */
public record PostAuthorityConfigurationResponse(
        Long id,
        Long postId,
        String postCode,
        String businessPostCode,
        String postTitle,
        PostAuthorityType authorityType,
        Long requestId,
        String requestNumber,
        Long departmentId,
        String departmentName,
        Long regionalOfficeId,
        String regionalOfficeName,
        Long dpcId,
        String dpcName,
        Integer hodPrecedence,
        LocalDate effectiveFrom,
        LocalDate effectiveTo,
        String sourceReference,
        String remarks,
        String approvedBy,
        Instant approvedAt,
        Instant createdAt,
        Long deassignedByRequestId,
        PostAuthorityResolver.ResolutionStatus resolutionStatus,
        String resolutionHolderEmployeeCode,
        String resolutionHolderEmployeeName,
        String resolutionMessage
) {
    public static PostAuthorityConfigurationResponse from(PostAuthorityConfiguration c) {
        return withResolution(c, null);
    }

    public static PostAuthorityConfigurationResponse withResolution(PostAuthorityConfiguration c,
                                                                      PostAuthorityResolver.Resolution resolution) {
        return new PostAuthorityConfigurationResponse(
                c.getId(),
                c.getPost().getId(),
                c.getPost().getPostCode(),
                c.getPost().getBusinessPostCode(),
                c.getPost().getTitle(),
                c.getAuthorityType(),
                c.getRequest() != null ? c.getRequest().getId() : null,
                c.getRequest() != null ? c.getRequest().getRequestNumber() : null,
                c.getDepartment() != null ? c.getDepartment().getId() : null,
                c.getDepartment() != null ? c.getDepartment().getName() : null,
                c.getRegionalOffice() != null ? c.getRegionalOffice().getId() : null,
                c.getRegionalOffice() != null ? c.getRegionalOffice().getName() : null,
                c.getDpc() != null ? c.getDpc().getId() : null,
                c.getDpc() != null ? c.getDpc().getName() : null,
                c.getHodPrecedence(),
                c.getEffectiveFrom(),
                c.getEffectiveTo(),
                c.getSourceReference(),
                c.getRemarks(),
                c.getApprovedBy(),
                c.getApprovedAt(),
                c.getCreatedAt(),
                c.getDeassignedByRequest() != null ? c.getDeassignedByRequest().getId() : null,
                resolution != null ? resolution.status() : null,
                resolution != null && resolution.holder() != null ? resolution.holder().getEmployeeCode() : null,
                resolution != null && resolution.holder() != null ? resolution.holder().getFullName() : null,
                resolution != null ? resolution.message() : null
        );
    }
}
