package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ConfirmUnchangedTdsResponse;
import in.gov.jci.hrms.dto.PrepareSalaryTdsEntryRequest;
import in.gov.jci.hrms.dto.ReopenSalaryTdsEntryRequest;
import in.gov.jci.hrms.dto.SalaryTdsEntriesResponse;
import in.gov.jci.hrms.dto.SalaryTdsEntryAuditResponse;
import in.gov.jci.hrms.dto.SalaryTdsEntryResponse;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.SalaryTdsEntryService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** TDS Workspace's "Salary TDS Review" tab - the governed maker/checker workflow for one payroll batch's current run. */
@RestController
@RequestMapping("/api/v1/tds-workspace/salary-review")
public class SalaryTdsReviewController {

    private final SalaryTdsEntryService service;
    private final RbacSecurity rbacSecurity;

    public SalaryTdsReviewController(SalaryTdsEntryService service, RbacSecurity rbacSecurity) {
        this.service = service;
        this.rbacSecurity = rbacSecurity;
    }

    @GetMapping("/batches/{batchId}/entries")
    @PreAuthorize("@rbac.hasPermission(authentication, 'TDS_SALARY_VIEW')")
    public SalaryTdsEntriesResponse listEntries(@PathVariable Long batchId, Authentication authentication) {
        return service.listForBatch(batchId, rbacSecurity.resolveScopedAccess(authentication, "TDS_SALARY_VIEW"));
    }

    @PostMapping("/batches/{batchId}/employees/{employeeId}/prepare")
    @PreAuthorize("@rbac.hasPermissionInScope(authentication, 'TDS_SALARY_PREPARE', #employeeId)")
    public SalaryTdsEntryResponse prepare(@PathVariable Long batchId, @PathVariable Long employeeId,
                                           @Valid @RequestBody PrepareSalaryTdsEntryRequest request, Authentication authentication) {
        Long actorEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return service.prepare(batchId, employeeId, request.adjustedAmount(), request.reason(), actorEmployeeId);
    }

    @PostMapping("/batches/{batchId}/confirm-unchanged")
    @PreAuthorize("@rbac.hasPermission(authentication, 'TDS_SALARY_PREPARE')")
    public ConfirmUnchangedTdsResponse confirmUnchanged(@PathVariable Long batchId, Authentication authentication) {
        Long actorEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return service.confirmUnchangedForScope(batchId, rbacSecurity.resolveScopedAccess(authentication, "TDS_SALARY_PREPARE"), actorEmployeeId);
    }

    @PostMapping("/entries/{entryId}/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, 'TDS_SALARY_APPROVE')")
    public SalaryTdsEntryResponse approve(@PathVariable Long entryId, Authentication authentication) {
        Long actorEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return service.approve(entryId, actorEmployeeId, authentication);
    }

    @PostMapping("/entries/{entryId}/reopen")
    @PreAuthorize("@rbac.hasPermission(authentication, 'TDS_SALARY_REOPEN')")
    public SalaryTdsEntryResponse reopen(@PathVariable Long entryId, @Valid @RequestBody ReopenSalaryTdsEntryRequest request,
                                          Authentication authentication) {
        Long actorEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        return service.reopen(entryId, request.reason(), actorEmployeeId, authentication);
    }

    @GetMapping("/entries/{entryId}/audit")
    @PreAuthorize("@rbac.hasPermission(authentication, 'TDS_SALARY_VIEW')")
    public List<SalaryTdsEntryAuditResponse> audit(@PathVariable Long entryId, Authentication authentication) {
        return service.auditHistory(entryId, authentication);
    }
}
