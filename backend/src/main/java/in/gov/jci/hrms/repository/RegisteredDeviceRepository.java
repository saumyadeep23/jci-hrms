package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.DeviceApprovalStatus;
import in.gov.jci.hrms.entity.RegisteredDevice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RegisteredDeviceRepository extends JpaRepository<RegisteredDevice, Long> {

    List<RegisteredDevice> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);

    Optional<RegisteredDevice> findByEmployeeIdAndDeviceIdentifier(Long employeeId, String deviceIdentifier);

    List<RegisteredDevice> findAllByOrderByCreatedAtDesc();

    /** The employee's active (cap-counting) devices: PENDING_REVIEW + APPROVED. */
    List<RegisteredDevice> findByEmployeeIdAndStatusIn(Long employeeId, Collection<DeviceApprovalStatus> statuses);

    long countByEmployeeIdAndStatusIn(Long employeeId, Collection<DeviceApprovalStatus> statuses);

    /** Used by the mobile-mandatory check: is there at least one other APPROVED mobile device for this employee? */
    boolean existsByEmployeeIdAndStatusAndMobileTrueAndIdNot(Long employeeId, DeviceApprovalStatus status, Long excludedId);

    /** Used by the biometric attendance gate's check #3: does this employee have any approved active mobile device at all? */
    boolean existsByEmployeeIdAndStatusAndMobileTrue(Long employeeId, DeviceApprovalStatus status);

    java.util.Optional<RegisteredDevice> findByEmployeeIdAndDeviceIdentifierAndStatus(Long employeeId, String deviceIdentifier, DeviceApprovalStatus status);
}
