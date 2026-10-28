package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.RemittanceItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RemittanceItemRepository extends JpaRepository<RemittanceItem, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from RemittanceItem i where i.id = :id")
    Optional<RemittanceItem> findForUpdate(@Param("id") Long id);

    List<RemittanceItem> findByBatch_Id(Long batchId);

    Optional<RemittanceItem> findByAllocationId(Long allocationId);

    /** The full history of items ever created for one liability (V275) - used to freeze every item, including a released-and-recreated allocation's new one, when a duplicate-payment exception opens. */
    List<RemittanceItem> findBySourceTypeAndSourceId(String sourceType, Long sourceId);

    /** Crash-recovery sweep (RemittancePostingRecoveryScheduler) - items whose confirmed payment was never yet posted downstream. */
    List<RemittanceItem> findByPostingStatus(in.gov.jci.hrms.entity.RemittancePostingStatus postingStatus);

    /**
     * Payroll completion check (plan §10) - count of DISTINCT settled source records, never attempts.
     * Excludes any record currently {@code underInvestigation}: a disputed PAID item must not count
     * towards "every required employee payment is confirmed" for the whole-batch CPF posting gate,
     * even though its {@code status} itself is deliberately left untouched by the dispute (V275).
     */
    @Query("select count(i) from RemittanceItem i where i.sourceType = 'PAYROLL_NET' and i.status = 'PAID' "
            + "and i.underInvestigation = false and i.sourceId in :tranIds")
    long countPaidPayrollRecords(@Param("tranIds") List<Long> tranIds);

}
