package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptRecipient;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRecipientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A SEPARATE bean from PayrollTdsNotificationDispatchService, for the same AOP-proxy reason
 * PayrollSalarySlipDispatchOrchestrator is separate from PayrollSalarySlipDispatchService:
 * self-invocation would bypass @Async. dispatchAsync() is the post-claim-commit fire from
 * PayrollBatchController; retrySweep() is the durable recovery path for anything that fire missed
 * (executor rejection, a stranded PENDING row, a backed-off FAILED row whose window has elapsed).
 */
@Service
public class PayrollTdsNotificationOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(PayrollTdsNotificationOrchestrator.class);
    private static final int MAX_ATTEMPTS = 5;

    private final PayrollTdsNotificationDispatchService dispatchService;
    private final PayrollBatchCalculationAttemptRecipientRepository recipientRepository;

    public PayrollTdsNotificationOrchestrator(PayrollTdsNotificationDispatchService dispatchService,
                                                PayrollBatchCalculationAttemptRecipientRepository recipientRepository) {
        this.dispatchService = dispatchService;
        this.recipientRepository = recipientRepository;
    }

    @Async("tdsNotificationExecutor")
    public void dispatchAsync(Long attemptId) {
        try {
            List<PayrollBatchCalculationAttemptRecipient> recipients = recipientRepository.findByAttempt_Id(attemptId);
            for (PayrollBatchCalculationAttemptRecipient recipient : recipients) {
                dispatchService.processOneRecipient(recipient.getId());
            }
            dispatchService.finalizeAttemptNotificationStatus(attemptId);
        } catch (Exception e) {
            // Orchestration-level failure only - processOneRecipient already isolates per-recipient failures.
            log.error("Salary TDS notification dispatch failed for attempt {}: {}", attemptId, e.getMessage(), e);
        }
    }

    /** Durable recovery sweep - PENDING rows an executor rejection stranded, or FAILED rows under the attempt cap whose backoff window has elapsed. */
    @Scheduled(fixedDelayString = "${hrms.tds.notification-retry-interval-ms:300000}", initialDelayString = "${hrms.tds.notification-retry-initial-delay-ms:120000}")
    public void retrySweep() {
        List<PayrollBatchCalculationAttemptRecipient> due = recipientRepository.findDueForRetry(MAX_ATTEMPTS, Instant.now());
        if (due.isEmpty()) {
            return;
        }
        var affectedAttemptIds = due.stream().map(r -> r.getAttempt().getId()).distinct().collect(Collectors.toList());
        for (PayrollBatchCalculationAttemptRecipient recipient : due) {
            dispatchService.processOneRecipient(recipient.getId());
        }
        for (Long attemptId : affectedAttemptIds) {
            dispatchService.finalizeAttemptNotificationStatus(attemptId);
        }
    }
}
