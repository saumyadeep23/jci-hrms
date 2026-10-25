package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PayrollSalarySlipDispatchJobResponse;
import in.gov.jci.hrms.dto.PayrollSalarySlipDispatchRecipientResponse;
import in.gov.jci.hrms.dto.PayrollSalarySlipDispatchStartRequest;
import in.gov.jci.hrms.dto.ReportActivityType;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollBatchStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchJob;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchJobRepository;
import in.gov.jci.hrms.repository.PayrollSalarySlipDispatchRecipientRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PayrollSalarySlipDispatchOrchestrator;
import in.gov.jci.hrms.service.PayrollSalarySlipDispatchService;
import in.gov.jci.hrms.service.ReportActivityLogService;
import in.gov.jci.hrms.service.pdf.SalarySlipJasperReportService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Payroll Workspace Reports & Distribution tab: per-employee salary slip download for HR/Finance
 * staff (not self-service), and the bulk salary-slip email dispatch job lifecycle. Role gates copied
 * verbatim from PayrollBatchController's own VIEW/PREPARE SpEL strings, so this stays in lockstep with
 * that controller's RBAC rather than drifting.
 *
 * <p>start()/retryFailed()/retryJob() all return the job immediately (QUEUED, or IN_PROGRESS for a
 * retry) and fire the actual send loop onto {@link PayrollSalarySlipDispatchOrchestrator}'s bounded
 * executor - see that class's own javadoc. retryFailed() and retryJob() are intentionally the same
 * operation today (both reprocess exactly the job's currently-FAILED recipients); they are exposed as
 * two distinctly-named endpoints because the Reports & Distribution tab offers them as two distinct
 * actions ("retry failed recipients" vs "retry the whole failed/partial job"), but there is currently
 * only one way to retry a recipient in this model, so both call the same service method.
 */
@RestController
@RequestMapping("/api/v1/payroll/batches/{batchId}")
public class PayrollSalarySlipDispatchController {

    private static final String VIEW = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_VIEW')";
    private static final String PREPARE = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_PREPARE')";

    private final SalarySlipJasperReportService salarySlipJasperReportService;
    private final PayrollSalarySlipDispatchService dispatchService;
    private final PayrollSalarySlipDispatchOrchestrator dispatchOrchestrator;
    private final PayrollSalarySlipDispatchJobRepository jobRepository;
    private final PayrollSalarySlipDispatchRecipientRepository recipientRepository;
    private final PayrollBatchRepository payrollBatchRepository;
    private final ReportActivityLogService reportActivityLogService;

    public PayrollSalarySlipDispatchController(SalarySlipJasperReportService salarySlipJasperReportService,
                                                PayrollSalarySlipDispatchService dispatchService,
                                                PayrollSalarySlipDispatchOrchestrator dispatchOrchestrator,
                                                PayrollSalarySlipDispatchJobRepository jobRepository,
                                                PayrollSalarySlipDispatchRecipientRepository recipientRepository,
                                                PayrollBatchRepository payrollBatchRepository,
                                                ReportActivityLogService reportActivityLogService) {
        this.salarySlipJasperReportService = salarySlipJasperReportService;
        this.dispatchService = dispatchService;
        this.dispatchOrchestrator = dispatchOrchestrator;
        this.jobRepository = jobRepository;
        this.recipientRepository = recipientRepository;
        this.payrollBatchRepository = payrollBatchRepository;
        this.reportActivityLogService = reportActivityLogService;
    }

    @GetMapping("/employees/{employeeId}/salary-slip.pdf")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> salarySlip(@PathVariable Long batchId, @PathVariable Long employeeId, Authentication authentication) {
        Long actorId = SecurityUtils.currentEmployeeId(authentication);
        PayrollBatch batch = payrollBatchRepository.findById(batchId).orElse(null);
        try {
            byte[] pdf = salarySlipJasperReportService.generateForBatchEmployee(batchId, employeeId);
            String filename = "salary-slip-batch-" + batchId + "-employee-" + employeeId + ".pdf";
            reportActivityLogService.recordSuccess(ReportActivityType.SALARY_SLIP_SINGLE, batch != null ? batch.getFinancialYear() : null,
                    batch != null ? batch.getSalMonth() : null, batch != null ? batch.getSalYear() : null, batchId, null, actorId, filename);
            ContentDisposition disposition = ContentDisposition.attachment().filename(filename).build();
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .body(pdf);
        } catch (RuntimeException e) {
            reportActivityLogService.recordFailure(ReportActivityType.SALARY_SLIP_SINGLE, batch != null ? batch.getFinancialYear() : null,
                    batch != null ? batch.getSalMonth() : null, batch != null ? batch.getSalYear() : null, batchId, null, actorId, e.getMessage());
            throw e;
        }
    }

    @PostMapping("/salary-slip-dispatch/start")
    @PreAuthorize(PREPARE)
    public PayrollSalarySlipDispatchJobResponse start(@PathVariable Long batchId, @RequestBody(required = false) PayrollSalarySlipDispatchStartRequest request,
                                                        @RequestParam(required = false) Long startedByEmployeeId) {
        PayrollBatch batch = payrollBatchRepository.findById(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch", batchId));
        if (batch.getStatus() != PayrollBatchStatus.DISBURSED) {
            throw new BusinessRuleViolationException("Email dispatch is only permitted for DISBURSED payroll batches.");
        }
        var employeeIds = request != null ? request.employeeIds() : null;
        PayrollSalarySlipDispatchJob job = dispatchService.startDispatch(batchId, employeeIds, startedByEmployeeId);
        dispatchOrchestrator.processAsync(job.getId());
        return PayrollSalarySlipDispatchJobResponse.from(job);
    }

    @GetMapping("/salary-slip-dispatch/{jobId}")
    @PreAuthorize(VIEW)
    public Map<String, Object> jobStatus(@PathVariable Long batchId, @PathVariable Long jobId, Pageable pageable) {
        PayrollSalarySlipDispatchJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Salary Slip Dispatch Job", jobId));
        Page<PayrollSalarySlipDispatchRecipientResponse> recipients =
                recipientRepository.findByJob_Id(jobId, pageable).map(PayrollSalarySlipDispatchRecipientResponse::from);
        return Map.of("job", PayrollSalarySlipDispatchJobResponse.from(job), "recipients", recipients);
    }

    @GetMapping("/salary-slip-dispatch/history")
    @PreAuthorize(VIEW)
    public List<PayrollSalarySlipDispatchJobResponse> history(@PathVariable Long batchId) {
        return jobRepository.findByBatch_IdOrderByCreatedAtDesc(batchId).stream()
                .map(PayrollSalarySlipDispatchJobResponse::from).toList();
    }

    /** Retries only the job's currently-FAILED recipients. Validates/transitions the job synchronously (so an invalid retry - e.g. the job is still IN_PROGRESS - fails the request immediately, not silently on a background thread) then fires the actual sends asynchronously. */
    @PostMapping("/salary-slip-dispatch/{jobId}/retry-failed")
    @PreAuthorize(PREPARE)
    public PayrollSalarySlipDispatchJobResponse retryFailed(@PathVariable Long batchId, @PathVariable Long jobId) {
        return retry(jobId);
    }

    /** Same operation as retry-failed - see this controller's own class javadoc for why both endpoints exist and do the same thing. */
    @PostMapping("/salary-slip-dispatch/{jobId}/retry")
    @PreAuthorize(PREPARE)
    public PayrollSalarySlipDispatchJobResponse retryJob(@PathVariable Long batchId, @PathVariable Long jobId) {
        return retry(jobId);
    }

    private PayrollSalarySlipDispatchJobResponse retry(Long jobId) {
        List<Long> failedRecipientIds = dispatchService.prepareRetry(jobId);
        dispatchOrchestrator.retryAsync(jobId, failedRecipientIds);
        return PayrollSalarySlipDispatchJobResponse.from(jobRepository.findById(jobId).orElseThrow());
    }

    @GetMapping("/salary-slip-dispatch/{jobId}/errors/export")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> exportErrors(@PathVariable Long batchId, @PathVariable Long jobId) {
        byte[] csv = dispatchService.renderErrorCsv(jobId);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename("salary-slip-dispatch-errors-" + jobId + ".csv")
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(csv);
    }
}
