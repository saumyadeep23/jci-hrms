package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BankAccountChangeRequestSubmission;
import in.gov.jci.hrms.dto.EmployeeBankAccountResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.EmployeeBankAccountService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * PIMS Phase 2B-2 - Bank Account change request self-service. Same IDOR-safe
 * pattern as PersonalParticularsSelfServiceController/CpfSelfServiceDisputeController -
 * employeeId always comes from the JWT, never a path/body parameter.
 * Viewing (including a PENDING_VERIFICATION request's own status) reuses the
 * existing isSelf-gated {@code GET /api/v1/employees/{id}/bank-accounts} -
 * no separate "my requests" endpoint is needed since that list already
 * includes every status.
 */
@RestController
@RequestMapping("/api/v1/ess/bank-account/change-requests")
@PreAuthorize("isAuthenticated()")
public class BankAccountSelfServiceController {

    private final EmployeeBankAccountService bankAccountService;

    public BankAccountSelfServiceController(EmployeeBankAccountService bankAccountService) {
        this.bankAccountService = bankAccountService;
    }

    @PostMapping
    public ResponseEntity<EmployeeBankAccountResponse> submit(@Valid @RequestBody BankAccountChangeRequestSubmission submission,
                                                                Authentication authentication) {
        EmployeeBankAccountResponse created = bankAccountService.submitChangeRequest(requireCurrentEmployeeId(authentication), submission);
        return ResponseEntity.created(URI.create("/api/v1/ess/bank-account/change-requests/" + created.id())).body(created);
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated token has no employee_id claim");
        }
        return employeeId;
    }
}
