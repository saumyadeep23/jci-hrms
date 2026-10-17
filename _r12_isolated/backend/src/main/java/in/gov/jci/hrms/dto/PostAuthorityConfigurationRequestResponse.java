package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequest;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestType;
import in.gov.jci.hrms.entity.PostAuthorityType;

import java.time.Instant;
import java.time.LocalDate;

public record PostAuthorityConfigurationRequestResponse(
        Long id,
        String requestNumber,
        PostAuthorityConfigurationRequestType requestType,
        PostAuthorityType authorityType,
        Long postId,
        String postCode,
        String businessPostCode,
        String postTitle,
        Long targetConfigurationId,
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
        PostAuthorityConfigurationRequestStatus status,
        String submittedBy,
        Instant submittedAt,
        String reviewedBy,
        Instant reviewedAt,
        String reviewRemarks,
        Long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static PostAuthorityConfigurationRequestResponse from(PostAuthorityConfigurationRequest r) {
        return new PostAuthorityConfigurationRequestResponse(
                r.getId(),
                r.getRequestNumber(),
                r.getRequestType(),
                r.getAuthorityType(),
                r.getPost().getId(),
                r.getPost().getPostCode(),
                r.getPost().getBusinessPostCode(),
                r.getPost().getTitle(),
                r.getTargetConfiguration() != null ? r.getTargetConfiguration().getId() : null,
                r.getDepartment() != null ? r.getDepartment().getId() : null,
                r.getDepartment() != null ? r.getDepartment().getName() : null,
                r.getRegionalOffice() != null ? r.getRegionalOffice().getId() : null,
                r.getRegionalOffice() != null ? r.getRegionalOffice().getName() : null,
                r.getDpc() != null ? r.getDpc().getId() : null,
                r.getDpc() != null ? r.getDpc().getName() : null,
                r.getHodPrecedence(),
                r.getEffectiveFrom(),
                r.getEffectiveTo(),
                r.getSourceReference(),
                r.getRemarks(),
                r.getStatus(),
                r.getSubmittedBy(),
                r.getSubmittedAt(),
                r.getReviewedBy(),
                r.getReviewedAt(),
                r.getReviewRemarks(),
                r.getVersion(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }
}
