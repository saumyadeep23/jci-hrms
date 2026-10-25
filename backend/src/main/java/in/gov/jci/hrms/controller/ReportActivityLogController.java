package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ReportActivityLogResponse;
import in.gov.jci.hrms.service.ReportActivityLogService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** Payroll Workspace History & Audit tab's report-activity filter view (V244). Role gate copied verbatim from PayrollBatchController's own VIEW SpEL string. */
@RestController
@RequestMapping("/api/v1/payroll/report-activity-log")
public class ReportActivityLogController {

    private static final String VIEW = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_VIEW')";

    private final ReportActivityLogService service;

    public ReportActivityLogController(ReportActivityLogService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(VIEW)
    public Page<ReportActivityLogResponse> search(
            @RequestParam(required = false) String reportType,
            @RequestParam(required = false) Long batchId,
            @RequestParam(required = false) Long actorEmployeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            Pageable pageable) {
        return service.search(reportType, batchId, actorEmployeeId, fromDate, toDate, pageable);
    }
}
