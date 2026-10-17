package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * PATCH /api/v1/attendance/devices/{id}/status - status must be APPROVED, REJECTED, SUSPENDED, or
 * REVOKED (see RegisteredDeviceService.updateStatus); PENDING_REVIEW is only ever the auto-assigned
 * default on registration, never a target of this endpoint. {@code reason} is mandatory for
 * REJECTED/SUSPENDED and ignored otherwise.
 */
public record DeviceStatusUpdateRequest(
        @NotNull DeviceApprovalStatus status,
        @Size(max = 500) String reason
) {
}
