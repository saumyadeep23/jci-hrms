package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.DeviceType;
import in.gov.jci.hrms.entity.RegisteredDevice;

import java.time.Instant;

/** officeName mirrors AlmsReportService's COALESCE(dpc, ro, 'Head Office') convention - resolved eagerly here from the (lazy) employee/ro/dpc associations, which is fine at this list's scale (one row per registered device, not per attendance day). */
public record RegisteredDeviceResponse(
        Long id,
        Long employeeId,
        String employeeCode,
        String employeeName,
        String officeName,
        String deviceName,
        DeviceType deviceType,
        String deviceIdentifier,
        String platform,
        DeviceApprovalStatus status,
        boolean isMobile,
        Long replacesDeviceId,
        String rejectedReason,
        String suspendedReason,
        String reviewedByName,
        Instant reviewedAt,
        String approvedByName,
        Instant approvedAt,
        boolean credentialIssued,
        String attestationProvider,
        String lastAttestationResult,
        Instant createdAt
) {
    public static RegisteredDeviceResponse from(RegisteredDevice device) {
        var employee = device.getEmployee();
        String officeName = employee.getDepartmentalPurchaseCentre() != null
                ? employee.getDepartmentalPurchaseCentre().getName()
                : employee.getRegionalOffice() != null ? employee.getRegionalOffice().getName() : "Head Office";
        return new RegisteredDeviceResponse(
                device.getId(),
                employee.getId(),
                employee.getEmployeeCode(),
                employee.getFullName(),
                officeName,
                device.getDeviceName(),
                device.getDeviceType(),
                device.getDeviceIdentifier(),
                device.getPlatform(),
                device.getStatus(),
                device.isMobile(),
                device.getReplacesDevice() != null ? device.getReplacesDevice().getId() : null,
                device.getRejectedReason(),
                device.getSuspendedReason(),
                device.getReviewedBy() != null ? device.getReviewedBy().getFullName() : null,
                device.getReviewedAt(),
                device.getApprovedBy() != null ? device.getApprovedBy().getFullName() : null,
                device.getApprovedAt(),
                device.getCredentialId() != null,
                device.getAttestationProvider(),
                device.getLastAttestationResult(),
                device.getCreatedAt()
        );
    }
}
