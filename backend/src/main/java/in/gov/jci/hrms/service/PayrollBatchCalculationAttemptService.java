package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttempt;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptRecipient;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptStatus;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.exception.CalculationInProgressException;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.RerunConfirmationRequiredException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRecipientRepository;
import in.gov.jci.hrms.repository.PayrollBatchCalculationAttemptRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Claims, completes, and recovers PayrollBatchCalculationAttempt rows - see that entity's own
 * javadoc and the migration header for the full rationale. claim() is deliberately the ONLY place
 * that decides "is this a first calculate or a confirmed rerun" and resolves notification recipients
 * - PayrollBatchController just calls claim(), then fires async dispatch, then calls
 * PayrollBatchComputationService.processBatchForAttempt().
 */
@Service
public class PayrollBatchCalculationAttemptService {

    private static final Logger log = LoggerFactory.getLogger(PayrollBatchCalculationAttemptService.class);
    private static final List<String> RECIPIENT_ROLE_CODES = List.of("FIN_ADMIN", "FIN_ADMIN_DISB");
    private static final java.time.Duration ABANDONED_TIMEOUT = java.time.Duration.ofMinutes(30);

    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollBatchCalculationAttemptRepository attemptRepository;
    private final PayrollBatchCalculationAttemptRecipientRepository recipientRepository;
    private final ApplicationUserRepository applicationUserRepository;
    private final EmployeeRepository employeeRepository;

    public PayrollBatchCalculationAttemptService(PayrollBatchRepository payrollBatchRepository,
                                                   PayrollBatchCalculationAttemptRepository attemptRepository,
                                                   PayrollBatchCalculationAttemptRecipientRepository recipientRepository,
                                                   ApplicationUserRepository applicationUserRepository,
                                                   EmployeeRepository employeeRepository) {
        this.payrollBatchRepository = payrollBatchRepository;
        this.attemptRepository = attemptRepository;
        this.recipientRepository = recipientRepository;
        this.applicationUserRepository = applicationUserRepository;
        this.employeeRepository = employeeRepository;
    }

    /**
     * @param confirmRerun required true (with a mandatory reason) to recompute an already-CALCULATED
     *                      batch - this is what stops a delayed retry of the original (no-confirm)
     *                      request from silently becoming a genuine rerun.
     * @param idempotencyKey optional; a retried request carrying the same key against an
     *                        already-terminal attempt for this batch returns that attempt's recorded
     *                        outcome instead of creating a new one.
     */
    @Transactional
    public PayrollBatchCalculationAttempt claim(Long batchId, Long actorEmployeeId, boolean confirmRerun,
                                                 String rerunReason, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var replay = attemptRepository.findByPayrollBatch_IdAndIdempotencyKey(batchId, idempotencyKey);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        PayrollBatch batch = payrollBatchRepository.lockForUpdate(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));

        if (batch.isHistoricalImport()) {
            throw new BusinessRuleViolationException("Imported payroll figures cannot be recalculated. Review and certify the imported batch instead.");
        }

        if (attemptRepository.existsByPayrollBatch_IdAndStatusIn(batchId,
                List.of(PayrollBatchCalculationAttemptStatus.INITIATED, PayrollBatchCalculationAttemptStatus.RUNNING))) {
            throw new CalculationInProgressException("Payroll batch " + batchId + " already has a calculation in progress");
        }

        int targetRunVersion;
        if (batch.getStatus() == PayrollBatchStatus.CALCULATED) {
            if (!confirmRerun || rerunReason == null || rerunReason.trim().length() < 10) {
                throw new RerunConfirmationRequiredException(
                        "Payroll batch " + batchId + " is already CALCULATED - recomputing it is a rerun and requires "
                                + "{confirmRerun: true, reason: \"...\"} (reason at least 10 characters)");
            }
            targetRunVersion = batch.getRunVersion() + 1;
        } else {
            targetRunVersion = batch.getRunVersion();
        }

        Employee actor = actorEmployeeId != null ? employeeRepository.findById(actorEmployeeId).orElse(null) : null;
        PayrollBatchCalculationAttempt attempt = new PayrollBatchCalculationAttempt(
                batch, targetRunVersion, actor, Instant.now(), (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey);
        attemptRepository.save(attempt);

        resolveAndSaveRecipients(attempt);
        return attempt;
    }

    private void resolveAndSaveRecipients(PayrollBatchCalculationAttempt attempt) {
        Map<String, ApplicationUser> byNormalizedEmail = new LinkedHashMap<>();
        for (String roleCode : RECIPIENT_ROLE_CODES) {
            for (ApplicationUser user : applicationUserRepository.findActiveUsersByRoleCode(roleCode)) {
                String email = resolveEmail(user.getEmployee());
                if (email == null || email.isBlank()) {
                    continue;
                }
                byNormalizedEmail.putIfAbsent(email.trim().toLowerCase(), user);
            }
        }
        if (byNormalizedEmail.isEmpty()) {
            log.warn("No active FIN_ADMIN/FIN_ADMIN_DISB recipient with a usable email for payroll batch {} attempt {}",
                    attempt.getPayrollBatch().getId(), attempt.getId());
        }
        for (Map.Entry<String, ApplicationUser> e : byNormalizedEmail.entrySet()) {
            recipientRepository.save(new PayrollBatchCalculationAttemptRecipient(attempt, e.getValue(), e.getKey()));
        }
    }

    private String resolveEmail(Employee employee) {
        if (employee == null) {
            return null;
        }
        String official = employee.getOfficialEmail();
        return (official != null && !official.isBlank()) ? official : employee.getPersonalEmail();
    }

    /** Runs in its OWN transaction so it survives the rollback of the computation transaction it's reporting on. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Long attemptId, String reason) {
        attemptRepository.findById(attemptId).ifPresent(attempt -> {
            attempt.setStatus(PayrollBatchCalculationAttemptStatus.FAILED);
            attempt.setFailureReason(reason);
            attempt.setCompletedAt(Instant.now());
        });
    }

    /**
     * A process dying between claim()'s commit and processBatch() ever being invoked is the only
     * realistic way an attempt stays stuck INITIATED/RUNNING forever (Postgres itself guarantees a
     * crash mid-transaction can never leave a partially-committed state). Frees the batch for a new
     * attempt.
     */
    @Scheduled(fixedDelayString = "${hrms.tds.attempt-sweep-interval-ms:600000}", initialDelayString = "${hrms.tds.attempt-sweep-initial-delay-ms:300000}")
    @Transactional
    public void sweepAbandonedAttempts() {
        Instant cutoff = Instant.now().minus(ABANDONED_TIMEOUT);
        List<PayrollBatchCalculationAttempt> abandoned = attemptRepository.findByStatusInAndInitiatedAtBefore(
                List.of(PayrollBatchCalculationAttemptStatus.INITIATED, PayrollBatchCalculationAttemptStatus.RUNNING), cutoff);
        for (PayrollBatchCalculationAttempt attempt : abandoned) {
            log.warn("Marking abandoned payroll batch calculation attempt {} (batch {}) as FAILED - no completion recorded within {}",
                    attempt.getId(), attempt.getPayrollBatch().getId(), ABANDONED_TIMEOUT);
            attempt.setStatus(PayrollBatchCalculationAttemptStatus.FAILED);
            attempt.setFailureReason("Abandoned - no completion recorded within " + ABANDONED_TIMEOUT);
            attempt.setCompletedAt(Instant.now());
        }
    }
}
