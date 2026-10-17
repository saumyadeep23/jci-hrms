package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DeviceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * POST /api/v1/attendance/devices/register - employeeId is never trusted from the body, always
 * resolved from the caller's JWT (see RegisteredDeviceController). {@code replacesDeviceId} names
 * an existing active device of this same employee to replace; it is mandatory when the employee
 * is already at the 2-active-device cap (DeviceRegistrationService enforces this), and optional
 * otherwise. The replaced device stays usable until the new one is APPROVED.
 *
 * {@code publicKeyBase64}/{@code keyAlgorithm} are the device-generated keypair's PUBLIC key only
 * (X.509 SubjectPublicKeyInfo DER, base64) - the private key never leaves the device. Optional:
 * a device registered without one can never pass the biometric attendance gate's challenge-
 * signature check (DeviceCredentialService), but can still be approved for the general punch
 * pipeline exactly as before this field existed.
 */
public record DeviceRegistrationRequest(
        @NotBlank @Size(max = 150) String deviceName,
        @NotNull DeviceType deviceType,
        @NotBlank @Size(max = 150) String deviceIdentifier,
        @Size(max = 100) String platform,
        Long replacesDeviceId,
        @Size(max = 4000) String publicKeyBase64,
        @Size(max = 20) String keyAlgorithm
) {
    public DeviceRegistrationRequest(String deviceName, DeviceType deviceType, String deviceIdentifier, String platform, Long replacesDeviceId) {
        this(deviceName, deviceType, deviceIdentifier, platform, replacesDeviceId, null, null);
    }
}
