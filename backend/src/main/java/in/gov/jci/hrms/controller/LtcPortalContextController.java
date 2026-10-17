package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.service.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.time.LocalDate;
import java.util.List;

/** Self-scoped GUI supporting reads. Employee Code is the only employee path identifier. */
@RestController
@RequestMapping("/api/v1/ltc/portal/employee/{employeeCode}")
@PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, 'LTC_APPLICATION_SUBMIT', #employeeCode)")
public class LtcPortalContextController {
    private final EmployeeRepository employees;
    private final LeaveApplicationRepository leaves;
    private final LtcEntitlementService entitlements;
    private final LtcIntegrationService integrations;
    private final LtcWorkflowService workflow;
    private final LtcApplicationService applications;
    private final LtcSanctionService sanctions;
    public LtcPortalContextController(EmployeeRepository employees, LeaveApplicationRepository leaves,
            LtcEntitlementService entitlements, LtcIntegrationService integrations, LtcWorkflowService workflow,
            LtcApplicationService applications, LtcSanctionService sanctions) {
        this.employees=employees; this.leaves=leaves; this.entitlements=entitlements;
        this.integrations=integrations; this.workflow=workflow; this.applications=applications; this.sanctions=sanctions;
    }
    private Long employee(String code) { return employees.findByEmployeeCode(code).orElseThrow(() -> new IllegalArgumentException("Employee Code not found")).getId(); }
    @GetMapping("/entitlements")
    public LtcEntitlementSummary entitlements(@PathVariable String employeeCode) {
        var summary = entitlements.buildSummary(employee(employeeCode));
        // Employee presentation only. Full HR ledger/audit and stored statuses are unchanged.
        return new LtcEntitlementSummary(summary.employeeId(), summary.availableCount(), summary.reservedCount(),
                summary.consumedCount(), summary.expiredCount(), summary.unavailableCount(),
                summary.entries().stream().filter(entry -> !"UNAVAILABLE".equals(entry.status())).toList());
    }
    @GetMapping("/context")
    public LtcIntegrationContext context(@PathVariable String employeeCode, @RequestParam(required=false) String journeyMode,
            @RequestParam(required=false) String travelCategory, @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate businessDate,
            @RequestParam(required=false) Long leaveId) {
        return integrations.resolveFullContext(employee(employeeCode), leaveId, journeyMode, travelCategory,
                businessDate == null ? LocalDate.now(LtcEntitlementService.IST) : businessDate);
    }
    public record LeaveChoice(Long id, String label, String status) {}
    @GetMapping("/leaves")
    public List<LeaveChoice> leaves(@PathVariable String employeeCode) {
        return leaves.findByEmployeeId(employee(employeeCode)).stream()
                .filter(a -> a.getStatus() == LeaveApplicationStatus.APPROVED
                        || a.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL)
                .map(a -> new LeaveChoice(a.getId(),
                a.getLeaveType().getCode()+" · "+a.getStartDate()+" — "+a.getEndDate(), a.getStatus().name())).toList();
    }
    private LtcApplicationResponse owned(String code, Long id) {
        return applications.getMyApplications(code).stream().filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Application does not belong to employee"));
    }
    @GetMapping("/applications/{id}/history")
    public List<LtcActionHistoryEntry> history(@PathVariable String employeeCode, @PathVariable Long id) {
        owned(employeeCode,id); return workflow.getApplicationHistory(id);
    }
    @GetMapping("/applications/{id}/sanction")
    public LtcSanctionResponse sanction(@PathVariable String employeeCode, @PathVariable Long id) {
        var application = owned(employeeCode,id);
        if (application.sanctionId() == null) throw new IllegalArgumentException("Application is not sanctioned");
        return sanctions.getSanction(application.sanctionId());
    }

    /** Own sanction history — "Previous LTC" section of the My LTC proforma. */
    @GetMapping("/sanctions")
    public List<LtcSanctionResponse> sanctionHistory(@PathVariable String employeeCode) {
        return sanctions.getSanctionHistory(employee(employeeCode));
    }
}
