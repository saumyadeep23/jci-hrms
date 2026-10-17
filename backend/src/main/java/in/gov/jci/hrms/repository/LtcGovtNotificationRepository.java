package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcGovtNotification;
import in.gov.jci.hrms.entity.LtcGovtNotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LtcGovtNotificationRepository extends JpaRepository<LtcGovtNotification, Long> {

    Optional<LtcGovtNotification> findByNotificationRef(String notificationRef);

    Page<LtcGovtNotification> findByStatusOrderByCreatedAtDesc(LtcGovtNotificationStatus status, Pageable pageable);

    Page<LtcGovtNotification> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("SELECT n FROM LtcGovtNotification n WHERE n.status = 'APPROVED' " +
           "AND n.effectiveFrom <= :asOf " +
           "AND (n.effectiveTo IS NULL OR n.effectiveTo >= :asOf) " +
           "ORDER BY n.effectiveFrom DESC")
    List<LtcGovtNotification> findEffectiveApproved(@Param("asOf") LocalDate asOf);

    @Query(value = "SELECT nextval('ltc_govt_notification_ref_seq')", nativeQuery = true)
    long nextNotificationRefSeq();

    List<LtcGovtNotification> findByStatusInOrderBySubmittedAtAsc(List<LtcGovtNotificationStatus> statuses);
}
