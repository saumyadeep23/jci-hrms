package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ReportActivityType;
import in.gov.jci.hrms.dto.SalaryRegisterFilter;
import in.gov.jci.hrms.dto.SalaryRegisterQueryRequest;
import in.gov.jci.hrms.dto.SalaryRegisterRowResponse;
import in.gov.jci.hrms.dto.TabularReportResponse;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PayrollReportService;
import in.gov.jci.hrms.service.ReportActivityLogService;
import in.gov.jci.hrms.service.SalaryRegisterService;
import in.gov.jci.hrms.service.XlsxExportService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Payroll Workspace Salary Register tab - cross-batch employee/month query and CSV/XLSX export. See SalaryRegisterService for the query itself. */
@RestController
@RequestMapping("/api/v1/payroll/salary-register")
public class SalaryRegisterController {

    private static final String VIEW = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_VIEW')";

    private final SalaryRegisterService salaryRegisterService;
    private final PayrollReportService payrollReportService;
    private final XlsxExportService xlsxExportService;
    private final ReportActivityLogService reportActivityLogService;

    public SalaryRegisterController(SalaryRegisterService salaryRegisterService, PayrollReportService payrollReportService,
                                     XlsxExportService xlsxExportService, ReportActivityLogService reportActivityLogService) {
        this.salaryRegisterService = salaryRegisterService;
        this.payrollReportService = payrollReportService;
        this.xlsxExportService = xlsxExportService;
        this.reportActivityLogService = reportActivityLogService;
    }

    @GetMapping
    @PreAuthorize(VIEW)
    public Page<SalaryRegisterRowResponse> search(
            @RequestParam(required = false) String financialYear,
            @RequestParam(required = false) Integer calendarYear,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Long regionalOfficeId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String batchStatus,
            @RequestParam(required = false) Integer salaryHead,
            Pageable pageable) {
        return salaryRegisterService.search(
                new SalaryRegisterFilter(financialYear, calendarYear, month, regionalOfficeId, employeeId, batchStatus, salaryHead), pageable);
    }

    /** Preferred Salary Register query contract. Page is one-based for the UI. */
    @PostMapping("/query")
    @PreAuthorize(VIEW)
    public Page<SalaryRegisterRowResponse> query(@RequestBody SalaryRegisterQueryRequest request) {
        int page = Math.max(0, (request.page() == null ? 1 : request.page()) - 1);
        int limit = Math.min(200, Math.max(1, request.limit() == null ? 50 : request.limit()));
        return salaryRegisterService.search(request, PageRequest.of(page, limit));
    }

    /** Preferred export contract; it uses the same JSON payload as the on-screen query. */
    @PostMapping("/export")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> export(@RequestBody SalaryRegisterQueryRequest request,
                                         @RequestParam(defaultValue = "CSV") String format,
                                         Authentication authentication) {
        List<SalaryRegisterRowResponse> rows = salaryRegisterService.queryForExport(request);
        boolean includeSelectedHead = request.salaryHeadComponents() != null
                && request.salaryHeadComponents().stream().noneMatch("ALL"::equalsIgnoreCase);
        TabularReportResponse data = toTabular(rows, includeSelectedHead);
        Long actorId = SecurityUtils.currentEmployeeId(authentication);
        if ("XLSX".equalsIgnoreCase(format)) {
            byte[] xlsx = xlsxExportService.export("Salary Register", data);
            reportActivityLogService.recordSuccess(ReportActivityType.SALARY_REGISTER_EXPORT, request.financialYear(), null, null,
                    null, null, actorId, "salary-register.xlsx");
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("salary-register.xlsx").build().toString()).body(xlsx);
        }
        byte[] csv = payrollReportService.renderCsv(data);
        reportActivityLogService.recordSuccess(ReportActivityType.SALARY_REGISTER_EXPORT, request.financialYear(), null, null,
                null, null, actorId, "salary-register.csv");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("salary-register.csv").build().toString()).body(csv);
    }

    @GetMapping("/export")
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) String financialYear,
            @RequestParam(required = false) Integer calendarYear,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Long regionalOfficeId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String batchStatus,
            @RequestParam(required = false) Integer salaryHead,
            @RequestParam(defaultValue = "CSV") String format,
            Authentication authentication) {
        SalaryRegisterFilter filter = new SalaryRegisterFilter(financialYear, calendarYear, month, regionalOfficeId, employeeId, batchStatus, salaryHead);
        List<SalaryRegisterRowResponse> rows = salaryRegisterService.queryForExport(filter);
        TabularReportResponse data = toTabular(rows, salaryHead != null);
        Long actorId = SecurityUtils.currentEmployeeId(authentication);

        if ("XLSX".equalsIgnoreCase(format)) {
            byte[] xlsx = xlsxExportService.export("Salary Register", data);
            reportActivityLogService.recordSuccess(ReportActivityType.SALARY_REGISTER_EXPORT, financialYear, month, calendarYear,
                    null, regionalOfficeId, actorId, "salary-register.xlsx");
            ContentDisposition disposition = ContentDisposition.attachment().filename("salary-register.xlsx").build();
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .body(xlsx);
        }
        byte[] csv = payrollReportService.renderCsv(data);
        reportActivityLogService.recordSuccess(ReportActivityType.SALARY_REGISTER_EXPORT, financialYear, month, calendarYear,
                null, regionalOfficeId, actorId, "salary-register.csv");
        ContentDisposition disposition = ContentDisposition.attachment().filename("salary-register.csv").build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(csv);
    }

    private TabularReportResponse toTabular(List<SalaryRegisterRowResponse> rows, boolean includeSelectedHead) {
        List<String> columns = new ArrayList<>(List.of(
                "Serial No.", "Emp. Code", "Name", "Place of Posting", "Month/Year", "Designation", "Post Held", "Total days", "Penalty days", "Financial Year"));
        List<String> salaryHeadColumns = rows.stream()
                .flatMap(row -> row.salaryHeadAmounts().keySet().stream()).distinct().toList();
        columns.addAll(salaryHeadColumns);
        columns.addAll(List.of("Gross", "Deductions", "Net Payment"));
        if (includeSelectedHead) {
            columns.add("Selected Head Amount");
        }
        List<Map<String, Object>> tableRows = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            SalaryRegisterRowResponse row = rows.get(index);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("Serial No.", index + 1);
            r.put("Emp. Code", row.empCode());
            r.put("Name", row.employeeName());
            r.put("Place of Posting", row.placeOfPosting());
            r.put("Month/Year", String.format("%02d/%d", row.salMonth(), row.salYear()));
            r.put("Designation", row.designation());
            r.put("Post Held", row.postHeld());
            r.put("Total days", row.totalDays());
            r.put("Penalty days", row.penaltyDays());
            r.put("Financial Year", row.financialYear());
            r.put("Batch Status", row.batchStatus());
            salaryHeadColumns.forEach(column -> r.put(column, row.salaryHeadAmounts().getOrDefault(column, BigDecimal.ZERO)));
            r.put("Gross", row.grossAmount());
            r.put("Deductions", row.totalDeductions());
            r.put("Net Payment", row.netAmount());
            if (includeSelectedHead) {
                r.put("Selected Head Amount", row.selectedHeadAmount() != null ? row.selectedHeadAmount() : BigDecimal.ZERO);
            }
            tableRows.add(r);
        }
        if (!tableRows.isEmpty()) {
            Map<String, Object> total = new LinkedHashMap<>();
            columns.forEach(column -> total.put(column, ""));
            total.put("Name", "TOTAL");
            List<String> amountColumns = new ArrayList<>(salaryHeadColumns);
            amountColumns.addAll(List.of("Gross", "Deductions", "Net Payment"));
            if (includeSelectedHead) amountColumns.add("Selected Head Amount");
            amountColumns.forEach(column -> total.put(column, tableRows.stream()
                    .map(row -> row.get(column)).filter(BigDecimal.class::isInstance).map(BigDecimal.class::cast)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)));
            tableRows.add(total);
        }
        return new TabularReportResponse(columns, tableRows, tableRows.size());
    }
}
