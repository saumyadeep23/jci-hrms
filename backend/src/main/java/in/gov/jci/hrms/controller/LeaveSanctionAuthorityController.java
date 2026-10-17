package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LeaveSanctionRoutePreview;
import in.gov.jci.hrms.dto.LeaveSanctionRouteDiagnosticsResponse;
import in.gov.jci.hrms.dto.LeaveSanctionRuleResponse;
import in.gov.jci.hrms.service.LeaveSanctionAuthorityDiagnosticsService;
import in.gov.jci.hrms.service.LeaveSanctionAuthorityResolver;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

/** Read/preview only. Authority-rule mutation remains deferred to a maker-checker configuration workflow. */
@RestController
@RequestMapping("/api/admin/leave-sanction-authority")
public class LeaveSanctionAuthorityController {
    private final LeaveSanctionAuthorityResolver resolver;
    private final LeaveSanctionAuthorityDiagnosticsService diagnosticsService;
    public LeaveSanctionAuthorityController(LeaveSanctionAuthorityResolver resolver, LeaveSanctionAuthorityDiagnosticsService diagnosticsService){this.resolver=resolver;this.diagnosticsService=diagnosticsService;}
    @GetMapping("/rules")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_AUTHORITY_RULE_VIEW')")
    public List<LeaveSanctionRuleResponse> rules(){return resolver.listRules();}
    @GetMapping("/rules/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_AUTHORITY_RULE_VIEW')")
    public LeaveSanctionRuleResponse rule(@PathVariable Long id){return resolver.rule(id);}
    @GetMapping("/preview/{employeeId}")
    @PreAuthorize("@rbac.hasPermissionInScope(authentication, 'LEAVE_AUTHORITY_RULE_VIEW', #employeeId)")
    public LeaveSanctionRoutePreview preview(@PathVariable Long employeeId,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date){
        return resolver.preview(employeeId,date!=null?date:LocalDate.now());
    }
    /** Employee-facing route-preview input. Internal database ids stay server-side. */
    @GetMapping("/preview/by-employee-code/{employeeCode}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, 'LEAVE_AUTHORITY_RULE_VIEW', #employeeCode)")
    public LeaveSanctionRoutePreview previewByEmployeeCode(@PathVariable String employeeCode,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date){
        return resolver.previewByEmployeeCode(employeeCode, date != null ? date : LocalDate.now());
    }
    @GetMapping("/diagnostics/active-employees")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_AUTHORITY_RULE_VIEW')")
    public LeaveSanctionRouteDiagnosticsResponse validateActiveEmployees(org.springframework.security.core.Authentication authentication,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date) {
        return diagnosticsService.validateActiveEmployees(authentication, date != null ? date : LocalDate.now());
    }
}
