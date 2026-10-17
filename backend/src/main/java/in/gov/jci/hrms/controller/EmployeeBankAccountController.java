package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeBankAccountRequest;
import in.gov.jci.hrms.dto.EmployeeBankAccountResponse;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.service.EmployeeBankAccountService;
import in.gov.jci.hrms.service.PimsDomainLockGuard;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/** PIMS_SPEC.md Step 3. */
@RestController
@RequestMapping("/api/v1/employees/{employeeId}/bank-accounts")
public class EmployeeBankAccountController {

    private final EmployeeBankAccountService bankAccountService;
    private final PimsDomainLockGuard lockGuard;

    public EmployeeBankAccountController(EmployeeBankAccountService bankAccountService, PimsDomainLockGuard lockGuard) {
        this.bankAccountService = bankAccountService;
        this.lockGuard = lockGuard;
    }

    @GetMapping
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId) or @employeeSecurity.isSelf(authentication, #employeeId)")
    public List<EmployeeBankAccountResponse> list(@PathVariable Long employeeId) {
        return bankAccountService.listByEmployee(employeeId);
    }

    /**
     * PIMS Phase 2B-2: HR-direct only, since this always inserts an
     * immediately-ACTIVE/primary-disbursal account. An employee changing
     * their OWN bank account now goes through the governed
     * {@code /api/v1/ess/bank-account/change-requests} flow instead (see
     * BankAccountSelfServiceController) - this endpoint previously also
     * accepted {@code @employeeSecurity.isSelf(...)}, which is exactly the
     * unrestricted-self-service-bank-mutation defect this phase closes.
     */
    @PostMapping
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId)")
    public ResponseEntity<EmployeeBankAccountResponse> addAccount(@PathVariable Long employeeId,
                                                                    @Valid @RequestBody EmployeeBankAccountRequest request) {
        lockGuard.assertGenericEditAllowed(employeeId, PimsVerificationDomain.BANK);
        EmployeeBankAccountResponse created = bankAccountService.addAccount(employeeId, request);
        return ResponseEntity.created(URI.create("/api/v1/employees/" + employeeId + "/bank-accounts/" + created.id()))
                .body(created);
    }
}
