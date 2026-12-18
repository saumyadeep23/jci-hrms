package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ClaimSupplementaryBillRepository extends JpaRepository<ClaimSupplementaryBill, Long>, JpaSpecificationExecutor<ClaimSupplementaryBill> {
    Optional<ClaimSupplementaryBill> findByIdempotencyKey(String key);
    List<ClaimSupplementaryBill> findByParentBillIdOrderByIdAsc(Long parentBillId);
    List<ClaimSupplementaryBill> findBySourceTypeAndSourceId(String sourceType, Long sourceId);
    List<ClaimSupplementaryBill> findByStatusInOrderByIdDesc(Collection<ClaimSupplementaryBill.Status> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ClaimSupplementaryBill b where b.id = :id")
    Optional<ClaimSupplementaryBill> findForUpdate(@Param("id") Long id);
}
