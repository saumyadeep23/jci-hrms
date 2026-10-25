package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TdsCancelOverrideRequest;
import in.gov.jci.hrms.dto.TdsOverrideAuditResponse;
import in.gov.jci.hrms.dto.TdsOverrideRequest;
import in.gov.jci.hrms.dto.TdsOverrideResponse;
import in.gov.jci.hrms.dto.TdsYtdResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TdsService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Payroll Workspace TDS tab - employee-wise monthly/YTD tax view, reconciliation, and controlled override. Role strings copied verbatim from PayrollBatchController. */
@RestController
@RequestMapping("/api/v1/payroll/tds")
public class TdsController {

    private static final String VIEW = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_VIEW')";
    private static final String PREPARE = "hasAnyRole('HR_ADMIN', 'HR_ADMIN_BILL', 'HR_MAKER_BILL', 'FINANCE_ADMIN', 'FIN_ADMIN_DISB') or @rbac.hasPermission(authentication, 'PAYROLL_PREPARE')";

    private final TdsService tdsService;
    private final EmployeeRepository employeeRepository;

    public TdsController(TdsService tdsService, EmployeeRepository employeeRepository) {
        this.tdsService = tdsService;
        this.employeeRepository = employeeRepository;
    }

    @GetMapping("/employees/{employeeId}")
    @PreAuthorize(VIEW)
    public TdsYtdResponse monthlyBreakdown(@PathVariable Long employeeId, @RequestParam String financialYear) {
        return tdsService.monthlyBreakdown(employeeId, financialYear);
    }

    @GetMapping("/employees/{employeeId}/overrides")
    @PreAuthorize(VIEW)
    public List<TdsOverrideResponse> overrideHistory(@PathVariable Long employeeId, @RequestParam String financialYear) {
        return tdsService.overrideHistory(employeeId, financialYear);
    }

    @PostMapping("/employees/{employeeId}/override")
    @PreAuthorize(PREPARE)
    public TdsOverrideResponse override(@PathVariable Long employeeId, @Valid @RequestBody TdsOverrideRequest request, Authentication authentication) {
        String appliedByName = resolveAppliedByName(authentication);
        return tdsService.override(employeeId, request, appliedByName);
    }

    /** Reverts a month back to its posted/calculated amount by removing the current override - see TdsService#cancelOverride. Mandatory reason, same validation as override(). */
    @DeleteMapping("/employees/{employeeId}/override")
    @PreAuthorize(PREPARE)
    public void cancelOverride(@PathVariable Long employeeId, @Valid @RequestBody TdsCancelOverrideRequest request, Authentication authentication) {
        String actorName = resolveAppliedByName(authentication);
        tdsService.cancelOverride(employeeId, request.payrollYear(), request.payrollMonth(), request.financialYear(), request.reason(), actorName);
    }

    /** The full, immutable CREATE/REPLACE/CANCEL audit trail for one employee/FY - see TdsService#auditHistory for why this is not the same list as overrideHistory(). */
    @GetMapping("/employees/{employeeId}/override-audit")
    @PreAuthorize(VIEW)
    public List<TdsOverrideAuditResponse> overrideAuditHistory(@PathVariable Long employeeId, @RequestParam String financialYear) {
        return tdsService.auditHistory(employeeId, financialYear);
    }

    private String resolveAppliedByName(Authentication authentication) {
        Long actorEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (actorEmployeeId == null) {
            return "Unknown";
        }
        Employee actor = employeeRepository.findById(actorEmployeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", actorEmployeeId));
        return actor.getFullName();
    }
}
