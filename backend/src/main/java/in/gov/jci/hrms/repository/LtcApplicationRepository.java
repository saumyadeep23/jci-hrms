package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface LtcApplicationRepository extends JpaRepository<LtcApplication, Long> {

    List<LtcApplication> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);

    List<LtcApplication> findByStatusInOrderBySubmittedAtAsc(List<LtcApplicationStatus> statuses);

    Optional<LtcApplication> findBySubmitIdempotencyKey(String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM LtcApplication a WHERE a.id = :id")
    Optional<LtcApplication> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT nextval('ltc_application_ref_seq')", nativeQuery = true)
    long nextApplicationRefSeq();
}
