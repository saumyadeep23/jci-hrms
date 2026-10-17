package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.ContactSelfUpdateRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.EmployeeService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * PIMS Phase 2B-2 (Spec Section 4) - DIRECT_SELF_UPDATE for Personal Mobile/
 * Personal Email only, IDOR-safe (employeeId from JWT, same pattern as every
 * other ESS self-service controller this phase). No approval/history/
 * evidence concept - this is what DIRECT_SELF_UPDATE means, as opposed to
 * CHANGE_REQUEST (see EmployeeService.updateOwnContact's javadoc for the
 * field-level boundary).
 */
@RestController
@RequestMapping("/api/v1/ess/contact")
@PreAuthorize("isAuthenticated()")
public class ContactSelfServiceController {

    private final EmployeeService employeeService;

    public ContactSelfServiceController(EmployeeService employeeService) {
        this.employeeService = employeeService;
    }

    @PutMapping
    public EmployeeResponse update(@Valid @RequestBody ContactSelfUpdateRequest request, Authentication authentication) {
        return employeeService.updateOwnContact(requireCurrentEmployeeId(authentication), request);
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated token has no employee_id claim");
        }
        return employeeId;
    }
}
