package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.SupplementaryDisbursement;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface SupplementaryDisbursementRepository extends JpaRepository<SupplementaryDisbursement, Long> {
    Optional<SupplementaryDisbursement> findByIdempotencyKey(String key);
    List<SupplementaryDisbursement> findBySourceTypeAndSourceId(String sourceType, Long sourceId);
    List<SupplementaryDisbursement> findByStatusInOrderByIdDesc(java.util.Collection<SupplementaryDisbursement.Status> statuses);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select d from SupplementaryDisbursement d where d.id = :id")
    Optional<SupplementaryDisbursement> findForUpdate(@Param("id") Long id);
}
