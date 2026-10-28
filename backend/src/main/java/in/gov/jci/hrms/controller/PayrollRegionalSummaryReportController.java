package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TabularReportResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PayrollRegionalSummaryReportService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Paginated screen view and PDF delivery for the Regional Office-wise payroll summary sheet.
 *
 * <p>Office-access scope enforcement (VAPT VRA-H1): admission to this controller requires only the
 * PAYROLL_VIEW permission - the old flat hasAnyRole(...) list (including the dead, never-seeded
 * FINANCE_ADMIN role name) is gone. Which offices' rows a caller actually sees is resolved and
 * filtered inside {@link PayrollRegionalSummaryReportService}, not here.
 */
@RestController
@RequestMapping("/api/v1/payroll/reports/regional-summary")
public class PayrollRegionalSummaryReportController {
    private static final String VIEW = "@rbac.hasPermission(authentication, 'PAYROLL_VIEW')";
    private final PayrollRegionalSummaryReportService reports;
    private final EmployeeRepository employees;

    public PayrollRegionalSummaryReportController(PayrollRegionalSummaryReportService reports, EmployeeRepository employees) {
        this.reports = reports;
        this.employees = employees;
    }

    @GetMapping
    @PreAuthorize(VIEW)
    public Page<Map<String, Object>> view(@RequestParam @Min(2000) @Max(2100) int year,
                                           @RequestParam @Min(1) @Max(12) int month,
                                           @RequestParam(required = false) Long regionalOfficeId,
                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                           Authentication authentication) {
        return reports.view(year, month, regionalOfficeId, PageRequest.of(page, size), authentication);
    }

    @GetMapping("/pdf")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> pdf(@RequestParam @Min(2000) @Max(2100) int year,
                                      @RequestParam @Min(1) @Max(12) int month,
                                      @RequestParam(required = false) Long regionalOfficeId, Authentication authentication) {
        String filename = "regional-payroll-summary-" + year + String.format("-%02d", month) + ".pdf";
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(reports.pdf(year, month, regionalOfficeId, downloadedBy(authentication), authentication));
    }

    @GetMapping("/data")
    @PreAuthorize(VIEW)
    public TabularReportResponse data(@RequestParam int year, @RequestParam int month,
                                       @RequestParam(required = false) Long regionalOfficeId, Authentication authentication) {
        return reports.tabular(year, month, regionalOfficeId, authentication);
    }

    private String downloadedBy(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        Employee employee = employeeId == null ? null : employees.findById(employeeId).orElse(null);
        String name = employee == null ? (SecurityUtils.currentUsername(authentication) == null ? "Authorised user" : SecurityUtils.currentUsername(authentication)) : employee.getFullName();
        String designation = employee == null || employee.getDesignation() == null ? "" : ", " + employee.getDesignation().getTitle();
        String timestamp = ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'IST'"));
        return "Downloaded from JCI HRMS | By " + name + designation + " | On " + timestamp;
    }
}
