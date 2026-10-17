package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CandidateEligibilityEntry;
import in.gov.jci.hrms.dto.EmployeeEligibilityResponse;
import in.gov.jci.hrms.dto.GroupVacancyDiagnosticResponse;
import in.gov.jci.hrms.service.RpEligibilityService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Post Management R7: R&P Vacancy and Eligibility Diagnostics.
 *
 * <p><b>All endpoints are read-only diagnostics.</b> They never create a promotion,
 * modify post incumbency, change payroll, update seniority, or reserve a vacancy.
 * DPC committee, meeting, minutes, and sealed-cover processing are out of scope.
 */
@RestController
@RequestMapping("/api/v1/post-management/rp-eligibility")
public class RpEligibilityController {

    private final RpEligibilityService service;

    public RpEligibilityController(RpEligibilityService service) {
        this.service = service;
    }

    /** Vacancy and capacity breakdown for a sanctioned scale group as-of a business date. */
    @GetMapping("/vacancy")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public GroupVacancyDiagnosticResponse getGroupVacancy(
            @RequestParam Long groupId,
            @RequestParam(required = false) LocalDate asOf) {
        return service.getGroupVacancyDiagnostic(groupId, asOf);
    }

    /** Promotion eligibility preview for one employee to a target group as-of a business date. */
    @GetMapping("/employee-preview")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public EmployeeEligibilityResponse getEmployeeEligibility(
            @RequestParam Long employeeId,
            @RequestParam Long targetGroupId,
            @RequestParam(required = false) LocalDate asOf) {
        return service.getEmployeeEligibilityPreview(employeeId, targetGroupId, asOf);
    }

    /** Candidate diagnostic list for an approved rule as-of a business date. */
    @GetMapping("/candidates")
    @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_VIEW')")
    public Page<CandidateEligibilityEntry> getCandidates(
            @RequestParam Long ruleSetId,
            @RequestParam(required = false) LocalDate asOf,
            Pageable pageable) {
        return service.getEligibleCandidates(ruleSetId, asOf, pageable);
    }
}
