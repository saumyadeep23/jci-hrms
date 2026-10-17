package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.MobilePunch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface MobilePunchRepository extends JpaRepository<MobilePunch, Long> {

    List<MobilePunch> findByEmployeeId(Long employeeId);

    List<MobilePunch> findByEmployeeIdAndPunchTimeBetweenOrderByPunchTimeAsc(Long employeeId, Instant start, Instant end);

    java.util.Optional<MobilePunch> findByEmployeeIdAndClientUuid(Long employeeId, java.util.UUID clientUuid);

    /** Counted evidence of one business date: rejected events are kept but never counted. */
    List<MobilePunch> findByEmployeeIdAndAttendanceDateAndReviewStatusNotOrderByPunchTimeAsc(Long employeeId, java.time.LocalDate attendanceDate, in.gov.jci.hrms.entity.ReviewStatus excluded);

    /** BAS imports are intentionally one-shot per employee business date, except evidence explicitly superseded for a controlled BAS re-import. */
    boolean existsByEmployeeIdAndAttendanceDateAndReviewStatusNot(Long employeeId, java.time.LocalDate attendanceDate, in.gov.jci.hrms.entity.ReviewStatus excluded);

    List<MobilePunch> findByEmployeeIdAndAttendanceDate(Long employeeId, java.time.LocalDate attendanceDate);

    java.util.Optional<MobilePunch> findFirstByEmployeeIdAndPunchTypeAndReviewStatusNotAndPunchTimeBetweenOrderByPunchTimeDesc(
            Long employeeId, in.gov.jci.hrms.entity.PunchType punchType, in.gov.jci.hrms.entity.ReviewStatus excluded, Instant from, Instant to);

    /** SEQUENCE_REGRESSION probe: a later device sequence that was captured EARLIER than this event. */
    boolean existsByRegisteredDeviceIdAndDeviceSequenceGreaterThanAndClientCapturedAtLessThan(Long registeredDeviceId, Long deviceSequence, Instant capturedAt);
}
