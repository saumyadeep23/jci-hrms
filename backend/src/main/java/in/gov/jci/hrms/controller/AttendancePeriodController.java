package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.AttendancePeriodService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.time.LocalDate;

/**
 * Payroll attendance period (26th..25th) finalisation. Authority is DB-backed RBAC permissions only - SYSTEM_ADMIN / SUPER_ADMIN hold none, an employee cannot reopen, and the
 * requester of a reopen can never approve it (also enforced by a database CHECK). The period is addressed by its payroll cycle {year}/{month}; no internal ids in URLs or payloads.
 */
@RestController
@RequestMapping("/api/attendance/periods")
public class AttendancePeriodController {

    public record ReopenRequest(@NotBlank @Size(min = 10, max = 500) String reason) {
    }

    public record DecisionRequest(boolean approve, @Size(max = 500) String remarks) {
    }

    /** Re-runs the authoritative daily-attendance projection for one listed exception. */
    public record ExceptionReevaluateRequest(@NotBlank String employeeCode, @jakarta.validation.constraints.NotNull LocalDate attendanceDate) {
    }

    private final AttendancePeriodService periodService;
    private final in.gov.jci.hrms.service.AttendanceApprovalAuditService approvalAudit;
    private final in.gov.jci.hrms.service.AttendancePeriodCheckJobService checkJobs;

    public AttendancePeriodController(AttendancePeriodService periodService, in.gov.jci.hrms.service.AttendancePeriodCheckJobService checkJobs,
                                      in.gov.jci.hrms.service.AttendanceApprovalAuditService approvalAudit) {
        this.periodService = periodService;
        this.approvalAudit = approvalAudit;
        this.checkJobs = checkJobs;
    }

    @GetMapping("/{year}/{month}/approval-audit")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_VIEW')")
    public List<in.gov.jci.hrms.service.AttendanceApprovalAuditService.Request> approvalAudit(
            @PathVariable int year, @PathVariable int month,
            @org.springframework.web.bind.annotation.RequestParam String employeeCode,
            @org.springframework.web.bind.annotation.RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date,
            @org.springframework.web.bind.annotation.RequestParam String type) {
        return approvalAudit.history(year, month, employeeCode, date, type);
    }

    @GetMapping("/{year}/{month}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_VIEW')")
    public AttendancePeriodService.Status status(@PathVariable int year, @PathVariable int month) {
        return periodService.status(year, month);
    }

    @PostMapping("/{year}/{month}/prepare")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_PREPARE')")
    public AttendancePeriodService.Assessment prepare(@PathVariable int year, @PathVariable int month, Authentication authentication) {
        return periodService.prepare(year, month, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{year}/{month}/exceptions/re-evaluate")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_PREPARE')")
    public AttendancePeriodService.Assessment reEvaluateException(@PathVariable int year, @PathVariable int month,
                                                                   @Valid @RequestBody ExceptionReevaluateRequest request,
                                                                   Authentication authentication) {
        return periodService.reEvaluateException(year, month, request.employeeCode(), request.attendanceDate(),
                SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{year}/{month}/prepare-jobs")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_PREPARE')")
    public Map<String, String> startPrepare(@PathVariable int year, @PathVariable int month, Authentication authentication) {
        return Map.of("jobId", checkJobs.start(year, month, SecurityUtils.currentEmployeeId(authentication)));
    }

    @GetMapping("/prepare-jobs/{jobId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_PREPARE')")
    public in.gov.jci.hrms.service.AttendancePeriodCheckJobService.Status prepareStatus(@PathVariable String jobId) { return checkJobs.status(jobId); }

    @PostMapping("/{year}/{month}/finalise")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_FINALISE')")
    public AttendancePeriodService.Status finalise(@PathVariable int year, @PathVariable int month, Authentication authentication) {
        return periodService.finalise(year, month, SecurityUtils.currentEmployeeId(authentication), SecurityUtils.currentUsername(authentication));
    }

    @GetMapping("/{year}/{month}/totals")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_VIEW')")
    public List<AttendancePeriodService.EmployeeTotals> totals(@PathVariable int year, @PathVariable int month) {
        return periodService.totals(year, month);
    }

    @GetMapping("/{year}/{month}/corrections")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_VIEW')")
    public List<Map<String, Object>> corrections(@PathVariable int year, @PathVariable int month) {
        return periodService.corrections(year, month);
    }

    @PostMapping("/{year}/{month}/reopen-requests")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_REOPEN_REQUEST')")
    public Map<String, Object> requestReopen(@PathVariable int year, @PathVariable int month, @Valid @RequestBody ReopenRequest request, Authentication authentication) {
        return Map.of("requestId", periodService.requestReopen(year, month, SecurityUtils.currentEmployeeId(authentication), request.reason()));
    }

    @PostMapping("/reopen-requests/{requestId}/decision")
    @PreAuthorize("@rbac.hasPermission(authentication, 'ATTENDANCE_PERIOD_REOPEN_APPROVE')")
    public AttendancePeriodService.Status decide(@PathVariable long requestId, @Valid @RequestBody DecisionRequest request, Authentication authentication) {
        return periodService.decideReopen(requestId, request.approve(), SecurityUtils.currentEmployeeId(authentication), request.remarks());
    }
}
