package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TaxRegimeDeclarationRequest;
import in.gov.jci.hrms.dto.TaxRegimeDeclarationStatusResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.EmployeeTaxRegimeDeclarationService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Employee self-service Tax Regime Declaration - the TDS Workspace's first function. Employee
 * identity always comes from the authenticated JWT's employee_id claim (never from a request
 * body), so an employee can only ever read or change their own declaration - see
 * RhSelfServiceOwnershipTest-style unit tests for this pattern elsewhere in the app.
 */
@RestController
@RequestMapping("/api/v1/self-service/tax-regime-declaration")
@PreAuthorize("isAuthenticated()")
public class EssTaxRegimeDeclarationController {

    private final EmployeeTaxRegimeDeclarationService service;

    public EssTaxRegimeDeclarationController(EmployeeTaxRegimeDeclarationService service) {
        this.service = service;
    }

    @GetMapping("/status")
    public TaxRegimeDeclarationStatusResponse status(Authentication authentication) {
        return service.status(requireCurrentEmployeeId(authentication));
    }

    @PostMapping
    public TaxRegimeDeclarationStatusResponse declare(@Valid @RequestBody TaxRegimeDeclarationRequest request, Authentication authentication) {
        return service.declare(requireCurrentEmployeeId(authentication), request);
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot resolve whose tax regime declaration this is");
        }
        return employeeId;
    }
}
