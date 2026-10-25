package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CalculateBatchRequest;
import in.gov.jci.hrms.dto.EditPayrollLineDto;
import in.gov.jci.hrms.dto.PayrollBatchCreateRequest;
import in.gov.jci.hrms.dto.PayrollBatchDetailsResponse;
import in.gov.jci.hrms.dto.PayrollBatchResponse;
import in.gov.jci.hrms.dto.PayrollDashboardResponse;
import in.gov.jci.hrms.dto.PayrollEditLogResponse;
import in.gov.jci.hrms.dto.PayrollEditResponse;
import in.gov.jci.hrms.dto.PayrollMonthlyRecordResponse;
import in.gov.jci.hrms.dto.ReportActivityType;
import in.gov.jci.hrms.dto.TabularReportResponse;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttempt;
import in.gov.jci.hrms.entity.PayrollBatchCalculationAttemptStatus;
import in.gov.jci.hrms.repository.PayrollEditLogRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.CpfLedgerSyncService;
import in.gov.jci.hrms.service.PayrollBatchCalculationAttemptService;
import in.gov.jci.hrms.service.PayrollBatchComputationService;
import in.gov.jci.hrms.service.PayrollBatchEditService;
import in.gov.jci.hrms.service.PayrollBatchService;
import in.gov.jci.hrms.service.PayrollDashboardService;
import in.gov.jci.hrms.service.PayrollReportService;
import in.gov.jci.hrms.service.PayrollScheduleJasperReportService;
import in.gov.jci.hrms.service.PayrollTdsNotificationOrchestrator;
import in.gov.jci.hrms.service.ReportActivityLogService;
import in.gov.jci.hrms.service.XlsxExportService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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

import java.net.URI;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Lifecycle endpoints for the unified Payroll Computation Engine's batches (payroll_batches) - see
 * {@link PayrollBatchComputationService} for the actual Earnings/Deductions/HRA-suppression/Head
 * 20/Section 192 TDS computation. create()/list() (V78) are new - previously a payroll_batches row had
 * to already exist, by some other means, before /calculate could be called.
 */
@RestController
@RequestMapping("/api/v1/payroll/batches")
public class PayrollBatchController {

    private static final String VIEW = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_VIEW')";
    private static final String PREPARE = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_PREPARE')";
    // HR_MAKER_BILL replaces the obsolete BILL_SUPERVISOR role for maker work, but remains excluded
    // from checker-only finalisation and disbursement actions.
    private static final String FINALIZE = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_FINALIZE')";
    // Payroll Workspace Finance Disbursal tab (2026-10-17): HR_ADMIN_BILL is intentionally excluded from
    // both FINANCE_APPROVE and DISBURSE - HR_ADMIN_BILL may view a batch's disbursal status (VIEW, above)
    // but must not approve or move money. It previously could call /disburse; that gap is fixed here.
    private static final String FINANCE_APPROVE = "hasAnyRole('HR_ADMIN', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_FINALIZE')";
    private static final String DISBURSE = "hasAnyRole('HR_ADMIN', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB')";

    private final PayrollBatchComputationService payrollBatchComputationService;
    private final CpfLedgerSyncService cpfLedgerSyncService;
    private final PayrollBatchService payrollBatchService;
    private final PayrollDashboardService payrollDashboardService;
    private final PayrollBatchEditService payrollBatchEditService;
    private final PayrollReportService payrollReportService;
    private final PayrollScheduleJasperReportService payrollScheduleJasperReportService;
    private final PayrollEditLogRepository payrollEditLogRepository;
    private final EmployeeRepository employeeRepository;
    private final XlsxExportService xlsxExportService;
    private final ReportActivityLogService reportActivityLogService;
    private final PayrollBatchCalculationAttemptService calculationAttemptService;
    private final PayrollTdsNotificationOrchestrator notificationOrchestrator;

    private static final Logger log = LoggerFactory.getLogger(PayrollBatchController.class);

    public PayrollBatchController(PayrollBatchComputationService payrollBatchComputationService, CpfLedgerSyncService cpfLedgerSyncService,
                                   PayrollBatchService payrollBatchService, PayrollBatchEditService payrollBatchEditService,
                                   PayrollDashboardService payrollDashboardService,
                                   PayrollReportService payrollReportService, PayrollScheduleJasperReportService payrollScheduleJasperReportService,
                                   PayrollEditLogRepository payrollEditLogRepository, EmployeeRepository employeeRepository,
                                   XlsxExportService xlsxExportService, ReportActivityLogService reportActivityLogService,
                                   PayrollBatchCalculationAttemptService calculationAttemptService,
                                   PayrollTdsNotificationOrchestrator notificationOrchestrator) {
        this.payrollBatchComputationService = payrollBatchComputationService;
        this.cpfLedgerSyncService = cpfLedgerSyncService;
        this.payrollBatchService = payrollBatchService;
        this.payrollBatchEditService = payrollBatchEditService;
        this.payrollDashboardService = payrollDashboardService;
        this.payrollReportService = payrollReportService;
        this.payrollScheduleJasperReportService = payrollScheduleJasperReportService;
        this.payrollEditLogRepository = payrollEditLogRepository;
        this.employeeRepository = employeeRepository;
        this.xlsxExportService = xlsxExportService;
        this.reportActivityLogService = reportActivityLogService;
        this.calculationAttemptService = calculationAttemptService;
        this.notificationOrchestrator = notificationOrchestrator;
    }

    @PostMapping
    @PreAuthorize(PREPARE)
    public ResponseEntity<PayrollBatchResponse> create(@Valid @RequestBody PayrollBatchCreateRequest request) {
        PayrollBatchResponse created = payrollBatchService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/payroll/batches/" + created.id()))
                .body(created);
    }

    @GetMapping
    @PreAuthorize(VIEW)
    public Page<PayrollBatchResponse> list(Pageable pageable) {
        return payrollBatchService.list(pageable);
    }

    /** Management-level Payroll Workspace dashboard: selected-cycle figures and DISBURSED-only FY-to-date actuals. */
    @GetMapping("/dashboard")
    @PreAuthorize(VIEW)
    public PayrollDashboardResponse dashboard(@RequestParam int cycleYear, @RequestParam int cycleMonth,
                                               @RequestParam(required = false) Long regionalOfficeId,
                                               @RequestParam(required = false) Long batchId) {
        return payrollDashboardService.summary(cycleYear, cycleMonth, regionalOfficeId, batchId);
    }

    /**
     * A first calculate() on a DRAFT batch needs no body. Recomputing an already-CALCULATED batch
     * is a rerun and requires {confirmRerun: true, reason} - PayrollBatchCalculationAttemptService
     * .claim() enforces this, which is what stops a delayed retry of the original (no-confirm)
     * request from silently becoming a genuine rerun. The attempt is claimed and its notification
     * recipients durably recorded BEFORE computation starts; the "Action required" email is then
     * dispatched async, decoupled from whether the computation that follows actually succeeds.
     */
    @PostMapping("/{batchId}/calculate")
    @PreAuthorize(PREPARE)
    public PayrollBatchResponse calculate(@PathVariable Long batchId,
                                           @RequestBody(required = false) CalculateBatchRequest request,
                                           Authentication authentication) {
        boolean confirmRerun = request != null && request.confirmRerun();
        String reason = request != null ? request.reason() : null;
        String idempotencyKey = request != null ? request.idempotencyKey() : null;
        Long actorEmployeeId = SecurityUtils.currentEmployeeId(authentication);

        PayrollBatchCalculationAttempt attempt = calculationAttemptService.claim(batchId, actorEmployeeId, confirmRerun, reason, idempotencyKey);

        if (attempt.getStatus() != PayrollBatchCalculationAttemptStatus.INITIATED) {
            // Idempotency-key replay of an already-resolved attempt - report current state, never recompute.
            return payrollBatchService.getById(batchId);
        }

        try {
            notificationOrchestrator.dispatchAsync(attempt.getId());
        } catch (Exception e) {
            // A full executor queue throws synchronously here - never let that fail a successful
            // claim; the recipient rows stay queued for the scheduled retry sweep regardless.
            log.warn("Could not fire async Salary TDS notification dispatch for attempt {}: {}", attempt.getId(), e.getMessage());
        }

        try {
            return PayrollBatchResponse.from(payrollBatchComputationService.processBatchForAttempt(batchId, attempt));
        } catch (RuntimeException e) {
            calculationAttemptService.markFailed(attempt.getId(), e.getMessage());
            throw e;
        }
    }

    @PostMapping("/{batchId}/finalize")
    @PreAuthorize(FINALIZE)
    public PayrollBatchResponse finalizeBatch(@PathVariable Long batchId,
                                               @RequestParam(required = false) Long finalizedByEmployeeId) {
        return PayrollBatchResponse.from(payrollBatchComputationService.finalizeBatch(batchId, finalizedByEmployeeId));
    }

    @GetMapping("/{batchId}/records")
    @PreAuthorize(VIEW)
    public Page<PayrollMonthlyRecordResponse> records(@PathVariable Long batchId, Pageable pageable) {
        return payrollBatchComputationService.listRecords(batchId, pageable);
    }

    /** Batch summary plus every employee's full zero-filled head matrix - unpaginated by default (Bill Section reviews the whole batch, not a page of it); pass a smaller `size` to page it. */
    @GetMapping("/{batchId}/details")
    @PreAuthorize(VIEW)
    public PayrollBatchDetailsResponse details(@PathVariable Long batchId,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "2000") int size) {
        PayrollBatchResponse batch = payrollBatchService.getById(batchId);
        Page<PayrollMonthlyRecordResponse> records = payrollBatchComputationService.listRecords(batchId, PageRequest.of(page, size));
        return new PayrollBatchDetailsResponse(batch, records.getContent());
    }

    /** Payroll Workspace Finance Disbursal tab: HR_FINALIZED -> FINANCE_APPROVED, recording the Finance reviewer and remarks (financeApprovedBy/At/Remarks, V69 - previously had no writer). Does not move money. */
    @PostMapping("/{batchId}/finance-approve")
    @PreAuthorize(FINANCE_APPROVE)
    public PayrollBatchResponse financeApprove(@PathVariable Long batchId, @RequestParam(required = false) Long approvedByEmployeeId,
                                                @RequestParam(required = false) String remarks) {
        return PayrollBatchResponse.from(cpfLedgerSyncService.financeApprove(batchId, approvedByEmployeeId, remarks));
    }

    /**
     * HR_FINALIZED/FINANCE_APPROVED -> DISBURSED, and syncs the CPF Trust ledger for every employee in
     * the batch - see CpfLedgerSyncService's own javadoc for why this transition didn't already exist.
     * voucherRefNo/remarks (Payroll Workspace Finance Disbursal tab) record the actual bank/voucher
     * reference and payment remarks alongside the lifecycle transition.
     */
    @PostMapping("/{batchId}/disburse")
    @PreAuthorize(DISBURSE)
    public PayrollBatchResponse disburse(@PathVariable Long batchId, @RequestParam(required = false) Long disbursedByEmployeeId,
                                          @RequestParam(required = false) String voucherRefNo, @RequestParam(required = false) String remarks) {
        return PayrollBatchResponse.from(cpfLedgerSyncService.disburse(batchId, disbursedByEmployeeId, voucherRefNo, remarks));
    }

    /** Payroll Workspace Review & Edit / History & Audit tabs' audit trail - PayrollEditLog (V78) previously had no listing endpoint at all, only a per-tranId repository lookup used internally. */
    @GetMapping("/{batchId}/edit-logs")
    @PreAuthorize(VIEW)
    public Page<PayrollEditLogResponse> editLogs(@PathVariable Long batchId, Pageable pageable) {
        return payrollEditLogRepository.findByBatch_IdOrderByEditedAtDesc(batchId, pageable).map(PayrollEditLogResponse::from);
    }

    @GetMapping("/{batchId}/records/{tranId}/edit-preview")
    @PreAuthorize(PREPARE)
    public PayrollEditResponse editPreview(@PathVariable Long batchId, @PathVariable Long tranId,
                                            @RequestParam Integer headCount, @RequestParam java.math.BigDecimal newAmount) {
        return payrollBatchEditService.previewSalaryHead(batchId, tranId, new EditPayrollLineDto(headCount, newAmount, ""));
    }

    @PostMapping("/{batchId}/records/{tranId}/edit")
    @PreAuthorize(PREPARE)
    public PayrollEditResponse edit(@PathVariable Long batchId, @PathVariable Long tranId,
                                     @Valid @RequestBody EditPayrollLineDto dto, @RequestParam(required = false) Long officerId) {
        return payrollBatchEditService.editSalaryHead(batchId, tranId, dto, officerId);
    }

    /** Template-faithful statutory schedule PDF, with the supplied design rendered from HRMS data. */
    @GetMapping("/{batchId}/reports/{reportType}/pdf")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> schedulePdf(@PathVariable Long batchId, @PathVariable PayrollReportService.ReportType reportType,
                                               @RequestParam(defaultValue = "false") boolean inline, Authentication authentication) {
        byte[] pdf = payrollScheduleJasperReportService.pdf(batchId, reportType, downloadedBy(authentication));
        String filename = reportType.name().toLowerCase() + "-batch-" + batchId + ".pdf";
        logReportActivity(batchId, authentication, filename);
        ContentDisposition disposition = inline ? ContentDisposition.inline().filename(filename).build()
                : ContentDisposition.attachment().filename(filename).build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString()).body(pdf);
    }

    /** Excel rendering of the same Jasper template - not a generic grid export. */
    @GetMapping("/{batchId}/reports/{reportType}/template-xlsx")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> scheduleXlsx(@PathVariable Long batchId, @PathVariable PayrollReportService.ReportType reportType,
                                                Authentication authentication) {
        byte[] xlsx = payrollScheduleJasperReportService.xlsx(batchId, reportType, downloadedBy(authentication));
        String filename = reportType.name().toLowerCase() + "-batch-" + batchId + ".xlsx";
        logReportActivity(batchId, authentication, filename);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString()).body(xlsx);
    }

    /** CSV/XLSX calls are logged to report_activity_log (V244, Payroll Workspace enterprise-readiness pass) - JSON is not, since the frontend fetches it as a live view (e.g. rendering a table), not as a generated deliverable. */
    @GetMapping("/{batchId}/reports/{reportType}")
    @PreAuthorize(VIEW)
    public ResponseEntity<?> report(@PathVariable Long batchId, @PathVariable PayrollReportService.ReportType reportType,
                                     @RequestParam(defaultValue = "JSON") PayrollReportService.ExportFormat format,
                                     Authentication authentication) {
        TabularReportResponse data = payrollReportService.generate(batchId, reportType);
        if (format == PayrollReportService.ExportFormat.CSV) {
            byte[] csv = payrollReportService.renderCsv(data);
            String filename = reportType.name().toLowerCase() + "-batch-" + batchId + ".csv";
            logReportActivity(batchId, authentication, filename);
            ContentDisposition disposition = ContentDisposition.attachment().filename(filename).build();
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("text/csv"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .body(csv);
        }
        if (format == PayrollReportService.ExportFormat.XLSX) {
            byte[] xlsx = xlsxExportService.export(reportType.name().replace('_', ' ') + " - Batch " + batchId, data);
            String filename = reportType.name().toLowerCase() + "-batch-" + batchId + ".xlsx";
            logReportActivity(batchId, authentication, filename);
            ContentDisposition disposition = ContentDisposition.attachment().filename(filename).build();
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .body(xlsx);
        }
        return ResponseEntity.ok(data);
    }

    private void logReportActivity(Long batchId, Authentication authentication, String outputReference) {
        PayrollBatchResponse batch = payrollBatchService.getById(batchId);
        reportActivityLogService.recordSuccess(ReportActivityType.STATUTORY_REPORT, batch.financialYear(), batch.salMonth(), batch.salYear(),
                batchId, null, SecurityUtils.currentEmployeeId(authentication), outputReference);
    }

    private String downloadedBy(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        var employee = employeeId == null ? null : employeeRepository.findById(employeeId).orElse(null);
        String name = employee == null ? SecurityUtils.currentUsername(authentication) : employee.getFullName();
        String designation = employee == null || employee.getDesignation() == null ? "" : ", " + employee.getDesignation().getTitle();
        return "Downloaded from JCI HRMS | By " + name + designation + " | On " +
                ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'IST'"));
    }
}
