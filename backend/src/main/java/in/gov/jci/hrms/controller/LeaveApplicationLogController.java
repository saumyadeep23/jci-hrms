package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TabularReportResponse;
import in.gov.jci.hrms.service.AlmsReportExportService;
import in.gov.jci.hrms.service.AlmsReportExportService.ExportFormat;
import in.gov.jci.hrms.service.LeaveApplicationLogService;
import in.gov.jci.hrms.service.LeaveApplicationLogService.Filters;
import in.gov.jci.hrms.service.LeaveApplicationLogService.Row;
import in.gov.jci.hrms.service.XlsxExportService;
import in.gov.jci.hrms.service.EmailService;
import in.gov.jci.hrms.service.LoggingEmailService;
import in.gov.jci.hrms.service.LeaveApplicationService;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.util.HtmlUtils;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequestMapping("/api/v1/leave/application-log")
@PreAuthorize("isAuthenticated()")
public class LeaveApplicationLogController {
    private static final List<String> COLUMNS = List.of("Sl. No.", "Place of Posting", "Emp. Code", "Full Name",
            "Leave Application No.", "Leave Type(s)", "Leave Period", "Station Leave Period",
            "No. of Days on Leave", "No. of Days on Station Leave", "Link Officer", "Status");
    private static final int PAGE_SIZE = 50;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private final LeaveApplicationLogService report;
    private final XlsxExportService xlsx;
    private final LeaveApplicationService applications;
    private final EmailService email;

    public LeaveApplicationLogController(LeaveApplicationLogService report, XlsxExportService xlsx,
                                         LeaveApplicationService applications, EmailService email) {
        this.report = report;
        this.xlsx = xlsx;
        this.applications = applications;
        this.email = email;
    }

    public record Option(String value, String label) {}
    public record Options(List<Option> departments, List<Option> postings, List<Option> employees,
                          List<Option> months, List<Option> leaveTypes, List<Option> statuses) {}
    public record Result(List<Row> rows, int total, int pageSize) {}
    public record Search(Filters filters, int page) {}
    public record Withdrawal(@NotBlank @Size(max = 1000) String reason) {}
    public record WithdrawalResult(String emailStatus) {}

    @GetMapping("/{id}/audit")
    public List<LeaveApplicationLogService.AuditEvent> audit(Authentication authentication, @PathVariable long id) {
        return report.audit(authentication, id);
    }

    @PostMapping("/{id}/withdraw-sanction")
    public WithdrawalResult withdraw(Authentication authentication, @PathVariable long id,
                                     @Valid @RequestBody Withdrawal request) {
        var row = report.visibleApplication(authentication, id);
        if (!row.canWithdraw()) throw new BusinessRuleViolationException("Only future approved leave can be withdrawn");
        Long actor = SecurityUtils.currentEmployeeId(authentication);
        if (actor == null) throw new AccessDeniedException("Employee identity is required");
        String reason = request.reason().strip();
        String address = applications.withdrawSanction(id, actor, reason);
        if (address == null || address.isBlank()) return new WithdrawalResult("MISSING_ADDRESS");
        if (email instanceof LoggingEmailService) return new WithdrawalResult("NOT_CONFIGURED");
        try {
            email.send(address, "Leave sanction withdrawn – LV-" + id,
                    "<p>The sanction for your leave application LV-" + id + " for " +
                            period(row.startDate(), row.endDate()) + " has been withdrawn.</p><p>Reason: " +
                            HtmlUtils.htmlEscape(reason) + "</p>");
            return new WithdrawalResult("SENT");
        } catch (org.springframework.mail.MailException e) {
            return new WithdrawalResult("FAILED");
        }
    }

    @GetMapping("/access")
    public boolean access(Authentication authentication) {
        return report.canView(authentication);
    }

    @GetMapping("/options")
    public Options options(Authentication authentication) {
        Set<Option> departments = new HashSet<>();
        Set<Option> postings = new HashSet<>();
        Set<Option> employees = new HashSet<>();
        Set<Option> months = new HashSet<>();
        Set<Option> types = new HashSet<>();
        Set<Option> statuses = new HashSet<>();
        for (Row row : report.rows(authentication)) {
            departments.add(new Option(String.valueOf(row.departmentId()), row.department()));
            if (row.postingId() != null) postings.add(new Option(row.postingId(), row.posting()));
            employees.add(new Option(String.valueOf(row.employeeId()), row.employeeCode() + " – " + row.employeeName()));
            YearMonth last = YearMonth.from(row.endDate());
            for (YearMonth month = YearMonth.from(row.startDate()); !month.isAfter(last); month = month.plusMonths(1)) {
                months.add(new Option(month.toString(), month.format(DateTimeFormatter.ofPattern("MM-yyyy"))));
            }
            for (String type : row.leaveTypes().split(", ")) types.add(new Option(type, type));
            statuses.add(new Option(row.status(), row.status()));
        }
        return new Options(sorted(departments), sorted(postings), sorted(employees),
                months.stream().sorted(Comparator.comparing(Option::value).reversed()).toList(),
                sorted(types), sorted(statuses));
    }

    @PostMapping("/search")
    public Result search(Authentication authentication, @RequestBody Search search) {
        List<Row> rows = filtered(authentication, search.filters());
        int start = (int) Math.min((long) Math.max(0, search.page()) * PAGE_SIZE, rows.size());
        return new Result(rows.subList(start, Math.min(start + PAGE_SIZE, rows.size())), rows.size(), PAGE_SIZE);
    }

    @PostMapping("/export/{format}")
    public ResponseEntity<byte[]> export(Authentication authentication, @PathVariable ExportFormat format,
                                         @RequestBody Filters filters) {
        List<Row> rows = filtered(authentication, filters);
        List<Map<String, Object>> data = new ArrayList<>(rows.size());
        for (Row row : rows) {
            List<?> values = Arrays.asList(data.size() + 1, row.posting(), row.employeeCode(), row.employeeName(),
                    "LV-" + row.applicationId(), row.leaveTypes(), period(row.startDate(), row.endDate()),
                    period(row.stationStart(), row.stationEnd()), row.leaveDays(), row.stationDays(), row.linkOfficer(), row.status());
            Map<String, Object> cells = new LinkedHashMap<>();
            for (int i = 0; i < COLUMNS.size(); i++) {
                Object value = values.get(i);
                if (format == ExportFormat.CSV && value instanceof String text
                        && text.stripLeading().matches("(?s)^[=+@-].*")) {
                    value = "'" + text;
                }
                cells.put(COLUMNS.get(i), value);
            }
            data.add(cells);
        }
        var table = new TabularReportResponse(COLUMNS, data, rows.size());
        boolean excel = format == ExportFormat.XLSX;
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(excel ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("leave-application-log." + (excel ? "xlsx" : "csv")).build().toString())
                .body(excel ? xlsx.export("Leave Application Log", table) : AlmsReportExportService.toCsv(table));
    }

    private List<Row> filtered(Authentication authentication, Filters filters) {
        List<Row> rows = report.rows(authentication);
        return filters == null ? rows : rows.stream().filter(filters::matches).toList();
    }

    private static List<Option> sorted(Set<Option> options) {
        return options.stream().sorted(Comparator.comparing(Option::label, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Option::value)).toList();
    }

    private static String period(java.time.LocalDate start, java.time.LocalDate end) {
        if (start == null || end == null) return "";
        return start.equals(end) ? start.format(DATE) : start.format(DATE) + " to " + end.format(DATE);
    }
}
