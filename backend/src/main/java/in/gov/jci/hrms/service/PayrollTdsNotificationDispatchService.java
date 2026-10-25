package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttempt;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptRecipient;
import in.gov.jci.hrms.entity.PayrollTdsNotificationRecipientStatus;
import in.gov.jci.hrms.entity.PayrollTdsNotificationStatus;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRecipientRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.security.auth.ApplicationUrlBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Per-recipient delivery for one PayrollBatchCalculationAttempt's "Action required: Salary TDS
 * preparation" email. One recipient = one transaction, isolated try/catch, absolute recount of
 * sent/failed from the DB (never a delta) - same shape as PayrollSalarySlipDispatchService. The
 * atomic claim (PayrollBatchCalculationAttemptRecipientRepository.claim) is what lets the
 * PayrollTdsNotificationOrchestrator's async fire and the scheduled retry sweep safely call this on
 * overlapping recipient sets without ever double-sending.
 */
@Service
public class PayrollTdsNotificationDispatchService {

    private static final Logger log = LoggerFactory.getLogger(PayrollTdsNotificationDispatchService.class);
    private static final int MAX_ATTEMPTS = 5;

    private final PayrollBatchCalculationAttemptRecipientRepository recipientRepository;
    private final PayrollBatchCalculationAttemptRepository attemptRepository;
    private final EmailService emailService;
    private final ApplicationUrlBuilder urlBuilder;

    public PayrollTdsNotificationDispatchService(PayrollBatchCalculationAttemptRecipientRepository recipientRepository,
                                                   PayrollBatchCalculationAttemptRepository attemptRepository,
                                                   EmailService emailService, ApplicationUrlBuilder urlBuilder) {
        this.recipientRepository = recipientRepository;
        this.attemptRepository = attemptRepository;
        this.emailService = emailService;
        this.urlBuilder = urlBuilder;
    }

    @Transactional
    public void processOneRecipient(Long recipientId) {
        if (recipientRepository.claim(recipientId) == 0) {
            return; // already claimed/sent by a concurrent sweep/retry - nothing to do
        }
        PayrollBatchCalculationAttemptRecipient recipient = recipientRepository.findById(recipientId).orElse(null);
        if (recipient == null) {
            return;
        }
        try {
            send(recipient);
            recipient.setStatus(PayrollTdsNotificationRecipientStatus.SENT);
            recipient.setSentAt(Instant.now());
        } catch (Exception e) {
            log.warn("Failed to send Salary TDS preparation notification to recipient {} (attempt {}): {}",
                    recipientId, recipient.getAttempt().getId(), e.getMessage());
            int attemptCount = recipient.getAttemptCount() + 1;
            recipient.setAttemptCount(attemptCount);
            recipient.setLastError(e.getMessage());
            recipient.setStatus(PayrollTdsNotificationRecipientStatus.FAILED);
            if (attemptCount < MAX_ATTEMPTS) {
                recipient.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds(attemptCount)));
            }
        }
    }

    private void send(PayrollBatchCalculationAttemptRecipient recipient) {
        PayrollBatchCalculationAttempt attempt = recipient.getAttempt();
        PayrollBatch batch = attempt.getPayrollBatch();
        String actorName = attempt.getInitiatedBy() != null ? attempt.getInitiatedBy().getFullName() : "Unknown";
        String reviewUrl = urlBuilder.tdsReviewUrl(batch.getId());
        PayrollTdsNotificationEmails.Content content = PayrollTdsNotificationEmails.salaryTdsPreparationRequired(
                batch.getSalMonth(), batch.getSalYear(), batch.getBatchNo(), actorName, attempt.getInitiatedAt(), reviewUrl);
        emailService.send(recipient.getRecipientEmailNormalized(), content.subject(), content.html());
    }

    private long backoffSeconds(int attemptCount) {
        return Math.min(3600L, 60L * (1L << Math.min(attemptCount, 6)));
    }

    /** Absolute recount from the DB, never a running delta - same convention as PayrollSalarySlipDispatchService.finalizeJob. Loads its own managed attempt rather than taking a possibly-detached one from the caller. */
    @Transactional
    public void finalizeAttemptNotificationStatus(Long attemptId) {
        PayrollBatchCalculationAttempt attempt = attemptRepository.findById(attemptId).orElse(null);
        if (attempt == null) {
            return;
        }
        List<PayrollBatchCalculationAttemptRecipient> recipients = recipientRepository.findByAttempt_Id(attempt.getId());
        if (recipients.isEmpty()) {
            attempt.setNotificationStatus(PayrollTdsNotificationStatus.NOT_APPLICABLE);
            attempt.setNotificationDispatchedAt(Instant.now());
            return;
        }
        long sent = recipients.stream().filter(r -> r.getStatus() == PayrollTdsNotificationRecipientStatus.SENT).count();
        long terminallyFailed = recipients.stream()
                .filter(r -> r.getStatus() == PayrollTdsNotificationRecipientStatus.FAILED && r.getNextRetryAt() == null)
                .count();
        long pending = recipients.size() - sent - terminallyFailed;

        PayrollTdsNotificationStatus status;
        if (pending > 0) {
            status = PayrollTdsNotificationStatus.RUNNING;
        } else if (sent == recipients.size()) {
            status = PayrollTdsNotificationStatus.COMPLETED;
        } else if (sent == 0) {
            status = PayrollTdsNotificationStatus.FAILED;
        } else {
            status = PayrollTdsNotificationStatus.PARTIALLY_COMPLETED;
        }
        attempt.setNotificationStatus(status);
        attempt.setNotificationDispatchedAt(Instant.now());
    }
}
