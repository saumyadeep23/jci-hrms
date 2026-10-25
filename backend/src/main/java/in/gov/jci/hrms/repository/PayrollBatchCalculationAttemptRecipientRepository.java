package in.gov.jci.hrms.repository;

import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptRecipient;
import in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface PayrollBatchCalculationAttemptRecipientRepository extends JpaRepository<PayrollBatchCalculationAttemptRecipient, Long> {

    List<PayrollBatchCalculationAttemptRecipient> findByAttempt_Id(Long attemptId);

    long countByAttempt_IdAndStatus(Long attemptId, PayrollTdsNotificationRecipientStatus status);

    /**
     * Atomic claim: PENDING/FAILED -> CLAIMED in one statement, returning the number of rows it
     * actually changed. A scheduled sweep tick and a manual/async retry calling this on the same row
     * can never both proceed - at most one gets back 1, the other 0 and skips it.
     */
    @Modifying
    @Query("update PayrollBatchCalculationAttemptRecipient r set r.status = in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus.CLAIMED "
            + "where r.id = :id and r.status in ("
            + "in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus.PENDING, "
            + "in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus.FAILED)")
    int claim(@Param("id") Long id);

    /**
     * Scheduled retry sweep: PENDING rows an executor rejection stranded (never got a next_retry_at),
     * or FAILED rows still under the attempt cap whose backoff window has elapsed.
     */
    @Query("select r from PayrollBatchCalculationAttemptRecipient r "
            + "where (r.status = in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus.PENDING and r.nextRetryAt is null) "
            + "or (r.status = in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus.FAILED and r.attemptCount < :maxAttempts "
            + "and r.nextRetryAt is not null and r.nextRetryAt <= :now)")
    List<PayrollBatchCalculationAttemptRecipient> findDueForRetry(@Param("maxAttempts") int maxAttempts, @Param("now") Instant now);
}
