package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.ReportActivityType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchJob;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchRecipient;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchStatus;
import in.gov.jci.hrms.entity.PayrollSalarySlipRecipientStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchJobRepository;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchRecipientRepository;
import in.gov.jci.hrms.service.pdf.SalarySlipJasperReportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Payroll Workspace Reports & Distribution tab: bulk salary-slip email dispatch for every employee in
 * a batch (or an explicit subset).
 *
 * <h2>Async rework (2026-10-18)</h2>
 * The original cut ran the whole dispatch synchronously inside the starting HTTP request (no
 * @Async/@EnableAsync convention existed anywhere in this codebase at the time). This class now only
 * holds the short, synchronous, @Transactional steps (create job+recipients, process exactly one
 * recipient, finalize a job's terminal status); the actual multi-recipient LOOP that drives those
 * steps lives in {@link PayrollSalarySlipDispatchOrchestrator}, a separate bean, specifically so each
 * step goes through the Spring AOP proxy as a real, separately-committed transaction rather than a
 * same-class self-invocation (which would silently run outside any transaction and outside @Async,
 * one of the most common correctness bugs with this pattern). The controller calls
 * {@link #startDispatch} (fast, synchronous - creates the job and returns immediately) and then the
 * orchestrator's {@code processAsync}/{@code retryAsync} (fire-and-forget) as two separate calls on
 * two separate beans - never one calling the other internally.
 *
 * <p>Per-employee isolation: {@link #processOneRecipient} wraps PDF generation and the email send in
 * its own try/catch and its own transaction, so one employee's failure (bad email, Jasper error, SMTP
 * timeout) never aborts the recipients after it, and that recipient's own failure is durably recorded
 * even if a later recipient in the same job crashes the JVM mid-loop.
 */
@Service
public class PayrollSalarySlipDispatchService {

    private static final Logger log = LoggerFactory.getLogger(PayrollSalarySlipDispatchService.class);
    private static final Set<PayrollSalarySlipDispatchStatus> ACTIVE_STATUSES =
            Set.of(PayrollSalarySlipDispatchStatus.QUEUED, PayrollSalarySlipDispatchStatus.IN_PROGRESS);
    private static final Set<PayrollSalarySlipDispatchStatus> RETRYABLE_STATUSES =
            Set.of(PayrollSalarySlipDispatchStatus.FAILED, PayrollSalarySlipDispatchStatus.PARTIALLY_COMPLETED);

    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollMonthlyRecordRepository payrollMonthlyRecordRepository;
    private final PayrollSalarySlipDispatchJobRepository jobRepository;
    private final PayrollSalarySlipDispatchRecipientRepository recipientRepository;
    private final EmployeeRepository employeeRepository;
    private final SalarySlipJasperReportService salarySlipJasperReportService;
    private final EmailService emailService;
    private final ReportActivityLogService reportActivityLogService;

    public PayrollSalarySlipDispatchService(PayrollBatchRepository payrollBatchRepository,
                                             PayrollMonthlyRecordRepository payrollMonthlyRecordRepository,
                                             PayrollSalarySlipDispatchJobRepository jobRepository,
                                             PayrollSalarySlipDispatchRecipientRepository recipientRepository,
                                             EmployeeRepository employeeRepository,
                                             SalarySlipJasperReportService salarySlipJasperReportService,
                                             EmailService emailService, ReportActivityLogService reportActivityLogService) {
        this.payrollBatchRepository = payrollBatchRepository;
        this.payrollMonthlyRecordRepository = payrollMonthlyRecordRepository;
        this.jobRepository = jobRepository;
        this.recipientRepository = recipientRepository;
        this.employeeRepository = employeeRepository;
        this.salarySlipJasperReportService = salarySlipJasperReportService;
        this.emailService = emailService;
        this.reportActivityLogService = reportActivityLogService;
    }

    /** Fast + synchronous: creates the job/recipient rows and returns immediately (status QUEUED) - the caller fires the orchestrator's async processing right after. */
    @Transactional
    public PayrollSalarySlipDispatchJob startDispatch(Long batchId, List<Long> employeeIds, Long startedByEmployeeId) {
        PayrollBatch batch = payrollBatchRepository.findById(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));

        if (jobRepository.existsByBatch_IdAndJobTypeAndStatusIn(batchId, "SALARY_SLIP_BULK", ACTIVE_STATUSES)) {
            throw new MasterDataConflictException(
                    "A salary-slip dispatch job is already QUEUED or IN_PROGRESS for payroll batch " + batchId + " - wait for it to finish before starting another");
        }

        List<Long> targetEmployeeIds = (employeeIds == null || employeeIds.isEmpty())
                ? payrollMonthlyRecordRepository.findByBatch_Id(batchId).stream().map(r -> r.getEmployee().getId()).distinct().toList()
                : employeeIds;

        if (targetEmployeeIds.isEmpty()) {
            throw new BusinessRuleViolationException("Payroll batch " + batchId + " has no employees to dispatch slips to");
        }

        Employee startedBy = startedByEmployeeId != null ? employeeRepository.findById(startedByEmployeeId).orElse(null) : null;
        PayrollSalarySlipDispatchJob job = jobRepository.save(new PayrollSalarySlipDispatchJob(batch, targetEmployeeIds.size(), startedBy));

        for (Long employeeId : targetEmployeeIds) {
            Employee employee = employeeRepository.findById(employeeId).orElse(null);
            String emailAddress = employee != null ? resolveEmail(employee) : null;
            recipientRepository.save(new PayrollSalarySlipDispatchRecipient(job, employee, emailAddress));
        }
        return job;
    }

    /** Validates the job is actually retryable and flips it back to IN_PROGRESS; returns the FAILED recipients' ids for the orchestrator to reprocess. */
    @Transactional
    public List<Long> prepareRetry(Long jobId) {
        PayrollSalarySlipDispatchJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Salary Slip Dispatch Job", jobId));
        if (!RETRYABLE_STATUSES.contains(job.getStatus())) {
            throw new BusinessRuleViolationException(
                    "Dispatch job " + jobId + " is " + job.getStatus() + " - only a FAILED or PARTIALLY_COMPLETED job can be retried");
        }
        job.setStatus(PayrollSalarySlipDispatchStatus.IN_PROGRESS);
        job.setCompletedAt(null);
        return recipientRepository.findByJob_IdAndStatus(jobId, PayrollSalarySlipRecipientStatus.FAILED)
                .stream().map(PayrollSalarySlipDispatchRecipient::getId).toList();
    }

    @Transactional
    public void markRunning(Long jobId) {
        PayrollSalarySlipDispatchJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Salary Slip Dispatch Job", jobId));
        job.setStatus(PayrollSalarySlipDispatchStatus.IN_PROGRESS);
    }

    /**
     * One employee, one transaction - a PDF/email failure here never touches any other recipient's
     * row. The job's own sentCount/failedCount are always an ABSOLUTE recompute from the recipient
     * rows (countByJob_IdAndStatus), never a +1/-1 delta - a retry can flip a previously-FAILED
     * recipient to SENT (or leave it FAILED again), and a delta would double-count or under-count
     * across repeated retries in a way an absolute recount never can.
     */
    @Transactional
    public void processOneRecipient(Long recipientId) {
        PayrollSalarySlipDispatchRecipient recipient = recipientRepository.findById(recipientId).orElse(null);
        if (recipient == null) {
            return;
        }
        PayrollSalarySlipDispatchJob job = recipient.getJob();
        Long jobId = job.getId();
        Long batchId = job.getBatch().getId();
        recipient.setAttemptCount(recipient.getAttemptCount() + 1);
        try {
            if (recipient.getEmployee() == null) {
                throw new IllegalStateException("No employee record resolved for this recipient");
            }
            if (recipient.getEmailAddress() == null || recipient.getEmailAddress().isBlank()) {
                throw new IllegalStateException("Employee " + recipient.getEmployee().getEmployeeCode() + " has no email address on file");
            }
            byte[] pdf = salarySlipJasperReportService.generateForBatchEmployee(batchId, recipient.getEmployee().getId());
            String filename = "salary-slip-" + recipient.getEmployee().getEmployeeCode() + ".pdf";
            String monthYear = formatMonthYear(job.getBatch());
            String employeeName = recipient.getEmployee().getFullName();
            emailService.sendWithAttachment(recipient.getEmailAddress(),
                    "Payslip for " + monthYear + " - " + employeeName,
                    "Dear " + employeeName + ",\n\n"
                            + "Please find attached your payslip for the month of " + monthYear + ".\n\n"
                            + "If you have any questions regarding your salary breakdown, taxes, or deductions, "
                            + "please feel free to reach out to the HR / Payroll department.\n\n"
                            + "Best regards,",
                    pdf, filename, "application/pdf");
            recipient.setStatus(PayrollSalarySlipRecipientStatus.SENT);
            recipient.setErrorMessage(null);
            recipient.setSentAt(Instant.now());
            recipient.setAttachmentName(filename);
        } catch (Exception e) {
            log.warn("Salary slip dispatch failed for recipient {} (employee {})", recipient.getId(),
                    recipient.getEmployee() != null ? recipient.getEmployee().getEmployeeCode() : "unknown", e);
            recipient.setStatus(PayrollSalarySlipRecipientStatus.FAILED);
            recipient.setErrorMessage(e.getMessage());
        }
        job.setSentCount((int) countByStatus(jobId, PayrollSalarySlipRecipientStatus.SENT));
        job.setFailedCount((int) countByStatus(jobId, PayrollSalarySlipRecipientStatus.FAILED));
    }

    private String formatMonthYear(PayrollBatch batch) {
        return Month.of(batch.getSalMonth()).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                + ", " + batch.getSalYear();
    }

    /** Recomputes the job's sent/failed counts straight from its recipient rows (never trusts an incrementally-maintained counter that a retry could desync) and sets the terminal status. */
    @Transactional
    public PayrollSalarySlipDispatchJob finalizeJob(Long jobId) {
        PayrollSalarySlipDispatchJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Salary Slip Dispatch Job", jobId));
        int sent = (int) countByStatus(jobId, PayrollSalarySlipRecipientStatus.SENT);
        int failed = (int) countByStatus(jobId, PayrollSalarySlipRecipientStatus.FAILED);
        job.setSentCount(sent);
        job.setFailedCount(failed);
        job.setStatus(sent == 0 ? PayrollSalarySlipDispatchStatus.FAILED
                : failed == 0 ? PayrollSalarySlipDispatchStatus.COMPLETED
                : PayrollSalarySlipDispatchStatus.PARTIALLY_COMPLETED);
        job.setCompletedAt(Instant.now());

        PayrollBatch batch = job.getBatch();
        reportActivityLogService.recordSuccess(ReportActivityType.SALARY_SLIP_BULK_DISPATCH, batch.getFinancialYear(),
                batch.getSalMonth(), batch.getSalYear(), batch.getId(), null, job.getCreatedBy() != null ? job.getCreatedBy().getId() : null,
                "dispatch-job-" + jobId + " (" + sent + " sent, " + failed + " failed)");
        return job;
    }

    private long countByStatus(Long jobId, PayrollSalarySlipRecipientStatus status) {
        return recipientRepository.countByJob_IdAndStatus(jobId, status);
    }

    private String resolveEmail(Employee employee) {
        return employee.getOfficialEmail() != null && !employee.getOfficialEmail().isBlank()
                ? employee.getOfficialEmail() : employee.getPersonalEmail();
    }

    public byte[] renderErrorCsv(Long jobId) {
        PayrollSalarySlipDispatchJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Salary Slip Dispatch Job", jobId));
        List<PayrollSalarySlipDispatchRecipient> failed = recipientRepository.findByJob_IdAndStatus(job.getId(), PayrollSalarySlipRecipientStatus.FAILED);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PrintWriter writer = new PrintWriter(out, false, StandardCharsets.UTF_8)) {
            writer.println("EmpCode,Name,Email,RetryCount,Error");
            for (PayrollSalarySlipDispatchRecipient recipient : failed) {
                String empCode = recipient.getEmployee() != null ? recipient.getEmployee().getEmployeeCode() : "";
                String name = recipient.getEmployee() != null ? recipient.getEmployee().getFullName() : "";
                writer.println(String.join(",",
                        csvEscape(empCode), csvEscape(name), csvEscape(recipient.getEmailAddress()),
                        csvEscape(String.valueOf(recipient.getAttemptCount())), csvEscape(recipient.getErrorMessage())));
            }
        }
        return out.toByteArray();
    }

    private static String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
