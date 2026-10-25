package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchRecipient;
import in.gov.jci.hrms.entity.PayrollSalarySlipRecipientStatus;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchRecipientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Drives a PayrollSalarySlipDispatchJob's recipient loop off the request thread. Deliberately a
 * separate bean from {@link PayrollSalarySlipDispatchService} - see that class's own javadoc for why
 * a same-class self-invocation would silently defeat both @Async and @Transactional here. Bounded
 * concurrency comes from AsyncConfig's "payrollDispatchExecutor" (a small fixed-size pool): at most a
 * few jobs run at once across the whole application, and each job's own recipients are still sent one
 * at a time within it, never in parallel against the same SMTP relay.
 */
@Service
public class PayrollSalarySlipDispatchOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(PayrollSalarySlipDispatchOrchestrator.class);

    private final PayrollSalarySlipDispatchService dispatchService;
    private final PayrollSalarySlipDispatchRecipientRepository recipientRepository;

    public PayrollSalarySlipDispatchOrchestrator(PayrollSalarySlipDispatchService dispatchService,
                                                  PayrollSalarySlipDispatchRecipientRepository recipientRepository) {
        this.dispatchService = dispatchService;
        this.recipientRepository = recipientRepository;
    }

    @Async("payrollDispatchExecutor")
    public void processAsync(Long jobId) {
        try {
            dispatchService.markRunning(jobId);
            List<Long> pendingIds = recipientRepository.findByJob_IdAndStatus(jobId, PayrollSalarySlipRecipientStatus.PENDING)
                    .stream().map(PayrollSalarySlipDispatchRecipient::getId).toList();
            for (Long recipientId : pendingIds) {
                dispatchService.processOneRecipient(recipientId);
            }
            dispatchService.finalizeJob(jobId);
        } catch (Exception e) {
            // A failure here is this orchestration loop itself breaking (e.g. the job row vanished) -
            // not an individual recipient's send failure, which processOneRecipient already isolates
            // and records per-recipient. Logged so it isn't silently lost on a background thread with
            // no caller to propagate to.
            log.error("Salary slip dispatch job {} orchestration failed", jobId, e);
        }
    }

    /**
     * recipientIds are passed in, already resolved - the "is this job even retryable" guard
     * (PayrollSalarySlipDispatchService#prepareRetry) runs synchronously in the controller, on the
     * caller's own thread, specifically so an invalid retry (e.g. a job that's still IN_PROGRESS or
     * already COMPLETED) surfaces to the HTTP caller as an immediate 4xx rather than failing silently
     * on a background thread with nothing to report the error to.
     */
    @Async("payrollDispatchExecutor")
    public void retryAsync(Long jobId, List<Long> recipientIds) {
        try {
            for (Long recipientId : recipientIds) {
                dispatchService.processOneRecipient(recipientId);
            }
            dispatchService.finalizeJob(jobId);
        } catch (Exception e) {
            log.error("Salary slip dispatch job {} retry orchestration failed", jobId, e);
        }
    }
}
