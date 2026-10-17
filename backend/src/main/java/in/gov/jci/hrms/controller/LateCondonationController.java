package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.LateCondonationCycle;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LateCondonationAuthorityService;
import in.gov.jci.hrms.service.LateCondonationCycleService;
import in.gov.jci.hrms.service.LateCondonationReportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Monthly late-attendance condonation governance API. HR (Maker / Admin) steps are DB-backed granular permissions; the authority (HoD / CVO / Regional Manager)
 * side is ASSIGNMENT based - it needs no role and a permission never widens it beyond the batches frozen to the caller. The caller always comes from the principal.
 */
@RestController
@RequestMapping("/api/v1/attendance/late-condonation")
public class LateCondonationController {
    static final List<String> HR_PERMISSIONS = List.of("LATE_CONDONATION_VIEW", "LATE_CONDONATION_PREPARE", "LATE_CONDONATION_SUBMIT", "LATE_CONDONATION_HR_REVIEW", "LATE_CONDONATION_RETURN_TO_MAKER",
            "LATE_CONDONATION_FORWARD", "LATE_CONDONATION_COMPILE", "LATE_CONDONATION_POST_REVERSAL", "LATE_CONDONATION_CLOSE_CYCLE", "LATE_CONDONATION_REPORT");

    private final LateCondonationCycleService cycles;
    private final LateCondonationAuthorityService authority;
    private final LateCondonationReportService reports;
    private final EmployeeRepository employees;
    private final RbacSecurity rbac;

    public LateCondonationController(LateCondonationCycleService cycles, LateCondonationAuthorityService authority, LateCondonationReportService reports, EmployeeRepository employees, RbacSecurity rbac) {
        this.cycles = cycles; this.authority = authority; this.reports = reports; this.employees = employees; this.rbac = rbac;
    }

    public record OpenRequest(@NotNull Integer year, @NotNull Integer month) {}
    public record PrepareRequest(@Size(max = 500) String remarks, boolean flagged) {}
    public record ReasonRequest(@NotNull @Size(min = 5, max = 500) String reason) {}
    public record ClarifyRequest(@NotNull @Size(min = 5, max = 500) String response) {}
    public record DecisionRequest(@NotEmpty List<Long> recordIds, @NotNull LateCondonationAuthorityService.Decision decision, @Size(max = 500) String remarks) {}
    public record PeriodView(int year, int month, java.time.LocalDate start, java.time.LocalDate end, String label) {}

    private Long caller(Authentication a) { return SecurityUtils.currentEmployeeId(a); }

    private Set<String> held(Authentication a) {
        Set<String> out = new HashSet<>();
        for (String p : HR_PERMISSIONS) if (rbac.hasPermission(a, p)) out.add(p);
        return out;
    }

    // ---- HR: cycles ----------------------------------------------------------------------------------------

    @GetMapping("/period")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_VIEW')")
    public PeriodView period(@RequestParam int year, @RequestParam int month) {
        var d = cycles.period(year, month);
        return new PeriodView(year, month, d.startDate(), d.endDate(), LateCondonationReportService.periodLabel(d.startDate(), d.endDate()));
    }

    @GetMapping("/cycles")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_VIEW')")
    public List<LateCondonationReportService.CycleView> list(Authentication a) { return reports.cycleList(caller(a), held(a)); }

    @PostMapping("/cycles")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_PREPARE')")
    public ResponseEntity<LateCondonationReportService.CycleView> open(@Valid @RequestBody OpenRequest body, Authentication a) {
        LateCondonationCycle c = cycles.open(body.year(), body.month(), caller(a));
        return ResponseEntity.status(HttpStatus.CREATED).body(reports.cycle(c.getId(), caller(a), held(a)));
    }

    @GetMapping("/cycles/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_VIEW')")
    public LateCondonationReportService.CycleView cycle(@PathVariable Long id, Authentication a) { return reports.cycle(id, caller(a), held(a)); }

    @GetMapping("/cycles/{id}/summary")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_VIEW')")
    public LateCondonationReportService.Summary summary(@PathVariable Long id) { return reports.summary(id); }

    @GetMapping("/cycles/{id}/records")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_VIEW')")
    public List<LateCondonationReportService.RecordRow> records(@PathVariable Long id, Authentication a, @RequestParam(required = false) String status, @RequestParam(required = false) String department,
            @RequestParam(required = false) String region, @RequestParam(required = false) Long batchId, @RequestParam(required = false) String employee) {
        Map<Long, Boolean> cache = new HashMap<>();
        return reports.records(id, status, department, region, batchId, employee, emp -> cache.computeIfAbsent(emp, e -> rbac.hasPermissionInScope(a, "LATE_CONDONATION_VIEW", e)));
    }

    @PostMapping("/cycles/{id}/refresh")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_PREPARE')")
    public Map<String, Object> refresh(@PathVariable Long id, Authentication a) { return Map.of("added", cycles.refresh(id, caller(a))); }

    @PatchMapping("/records/{id}/preparation")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_PREPARE')")
    public Map<String, Object> prepare(@PathVariable Long id, @Valid @RequestBody PrepareRequest body, Authentication a) {
        var r = cycles.prepare(id, body.remarks(), body.flagged(), caller(a));
        return Map.of("recordId", r.getId(), "status", r.getStatus().name());
    }

    @PostMapping("/cycles/{id}/submit")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_SUBMIT')")
    public LateCondonationReportService.CycleView submit(@PathVariable Long id, Authentication a) { cycles.submit(id, caller(a)); return reports.cycle(id, caller(a), held(a)); }

    @PostMapping("/cycles/{id}/return")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_RETURN_TO_MAKER')")
    public LateCondonationReportService.CycleView returnToMaker(@PathVariable Long id, @Valid @RequestBody ReasonRequest body, Authentication a) {
        cycles.returnToMaker(id, body.reason(), caller(a)); return reports.cycle(id, caller(a), held(a));
    }

    @PostMapping("/cycles/{id}/accept")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_HR_REVIEW')")
    public LateCondonationReportService.CycleView accept(@PathVariable Long id, Authentication a) { cycles.accept(id, caller(a)); return reports.cycle(id, caller(a), held(a)); }

    @GetMapping("/cycles/{id}/routing-preview")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_FORWARD') or @rbac.hasPermission(authentication, 'LATE_CONDONATION_HR_REVIEW')")
    public List<LateCondonationCycleService.RoutePreview> routing(@PathVariable Long id) { return cycles.routingPreview(id); }

    @PostMapping("/cycles/{id}/forward")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_FORWARD')")
    public LateCondonationReportService.CycleView forward(@PathVariable Long id, Authentication a) { cycles.forward(id, caller(a)); return reports.cycle(id, caller(a), held(a)); }

    @PostMapping("/records/{id}/clarification")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_PREPARE') or @rbac.hasPermission(authentication, 'LATE_CONDONATION_HR_REVIEW')")
    public Map<String, Object> clarify(@PathVariable Long id, @Valid @RequestBody ClarifyRequest body, Authentication a) {
        var r = cycles.clarify(id, body.response(), caller(a)); return Map.of("recordId", r.getId(), "status", r.getStatus().name());
    }

    @PostMapping("/cycles/{id}/resubmit-clarified")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_FORWARD')")
    public Map<String, Object> resubmit(@PathVariable Long id, Authentication a) { return Map.of("resubmitted", cycles.resubmitClarified(id, caller(a))); }

    @PostMapping("/cycles/{id}/compile")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_COMPILE')")
    public LateCondonationReportService.CycleView compile(@PathVariable Long id, Authentication a) { cycles.compile(id, caller(a)); return reports.cycle(id, caller(a), held(a)); }

    @PostMapping("/cycles/{id}/post")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_POST_REVERSAL')")
    public LateCondonationCycleService.PostResult post(@PathVariable Long id, Authentication a) { return cycles.post(id, caller(a)); }

    @PostMapping("/cycles/{id}/close")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_CLOSE_CYCLE')")
    public LateCondonationReportService.CycleView close(@PathVariable Long id, Authentication a) { cycles.close(id, caller(a)); return reports.cycle(id, caller(a), held(a)); }

    @GetMapping("/cycles/{id}/register")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_REPORT')")
    public LateCondonationReportService.Register register(@PathVariable Long id, Authentication a) { return reports.register(id, caller(a), true); }

    @GetMapping("/cycles/{id}/register/export")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LATE_CONDONATION_REPORT')")
    public ResponseEntity<byte[]> export(@PathVariable Long id, @RequestParam(defaultValue = "xlsx") String format, Authentication a) {
        boolean pdf = "pdf".equalsIgnoreCase(format);
        byte[] bytes = reports.export(id, format, caller(a));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=late-attendance-condonation-register-" + id + (pdf ? ".pdf" : ".xlsx"))
                .contentType(pdf ? MediaType.APPLICATION_PDF : MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(bytes);
    }

    // ---- competent authority (assignment based) -------------------------------------------------------------

    @GetMapping("/authority/batches")
    @PreAuthorize("isAuthenticated()")
    public List<LateCondonationAuthorityService.BatchSummary> myBatches(Authentication a) { return authority.myBatches(caller(a)); }

    @GetMapping("/authority/batches/{id}")
    @PreAuthorize("isAuthenticated()")
    public LateCondonationAuthorityService.BatchDetail batch(@PathVariable Long id, Authentication a) { return authority.batch(id, caller(a)); }

    @GetMapping("/authority/batches/{id}/history/{employeeCode}")
    @PreAuthorize("isAuthenticated()")
    public List<LateCondonationAuthorityService.HistoryItem> history(@PathVariable Long id, @PathVariable String employeeCode, Authentication a) {
        Long employeeId = employees.findByEmployeeCode(employeeCode).map(e -> e.getId()).orElseThrow(() -> new BusinessRuleViolationException("EMPLOYEE_NOT_FOUND: unknown employee code"));
        return authority.history(id, employeeId, caller(a));
    }

    @PostMapping("/authority/decisions")
    @PreAuthorize("isAuthenticated()")
    public LateCondonationAuthorityService.DecisionResult decide(@Valid @RequestBody DecisionRequest body, Authentication a) {
        return authority.decide(body.recordIds(), body.decision(), body.remarks(), caller(a));
    }
}
