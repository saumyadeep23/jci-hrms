package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcChangeRequestStatus;
import in.gov.jci.hrms.entity.LtcChangeRequestType;

import java.time.Instant;

public record LtcChangeRequestResponse(
        Long id,
        String requestNumber,
        LtcChangeRequestType requestType,
        LtcChangeRequestStatus status,
        Long targetAuthorityId,
        Long targetRuleId,
        Long targetDispensationId,
        String proposedPayload,
        String justification,
        Long submittedBy,
        Instant submittedAt,
        Long reviewedBy,
        Instant reviewedAt,
        String reviewRemarks
) {}
