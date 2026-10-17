package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.LtcWithdrawal;
import in.gov.jci.hrms.entity.LtcWithdrawalStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LtcWithdrawalRepository extends JpaRepository<LtcWithdrawal, Long> {

    Optional<LtcWithdrawal> findByApplication_IdAndStatus(Long applicationId, LtcWithdrawalStatus status);

    List<LtcWithdrawal> findByStatusOrderByRequestedAtAsc(LtcWithdrawalStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM LtcWithdrawal w WHERE w.id = :id")
    Optional<LtcWithdrawal> findByIdForUpdate(@Param("id") Long id);

    @Query(value = "SELECT nextval('ltc_withdrawal_ref_seq')", nativeQuery = true)
    long nextWithdrawalRefSeq();

    /** Latest withdrawal record per application (for register enrichment). */
    @Query("SELECT w FROM LtcWithdrawal w WHERE w.application.id IN :appIds " +
           "ORDER BY w.requestedAt DESC")
    List<LtcWithdrawal> findLatestByApplicationIds(@Param("appIds") Collection<Long> appIds);

    long countByStatus(LtcWithdrawalStatus status);
}
