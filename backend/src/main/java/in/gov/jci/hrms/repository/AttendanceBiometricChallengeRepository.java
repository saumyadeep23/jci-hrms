package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.AttendanceBiometricChallenge;
import in.gov.jci.hrms.entity.ChallengeStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AttendanceBiometricChallengeRepository extends JpaRepository<AttendanceBiometricChallenge, Long> {

    Optional<AttendanceBiometricChallenge> findByEmployeeIdAndRegisteredDeviceIdAndSessionRefAndStatus(
            Long employeeId, Long registeredDeviceId, UUID sessionRef, ChallengeStatus status);

    long countByEmployeeIdAndRegisteredDeviceIdAndIssuedAtAfter(Long employeeId, Long registeredDeviceId, Instant since);
}
