package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PayrollBatchRepository extends JpaRepository<PayrollBatch, Long> {

    Optional<PayrollBatch> findBySalMonthAndSalYear(int salMonth, int salYear);

    /** Payments & Remittance Workspace's Ready-for-Payment source query. */
    List<PayrollBatch> findByStatus(PayrollBatchStatus status);

    /**
     * Fetch-for-update: every batch-total-mutating operation (calculation-attempt claim,
     * processBatch, SalaryTdsEntry prepare/approve/reopen, finalizeBatch, and the legacy
     * TdsService override guard) calls this FIRST, inside its own transaction, before reading or
     * writing run_version/status/totals - one coordinating lock instead of each operation racing
     * independently.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from PayrollBatch b where b.id = :id")
    Optional<PayrollBatch> lockForUpdate(Long id);
}
