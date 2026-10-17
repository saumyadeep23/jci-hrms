package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.BankAccountChangeRequestSummaryResponse;
import in.gov.jci.hrms.dto.EmployeeBankAccountResponse;
import in.gov.jci.hrms.dto.PersonnelChangeReviewRequest;
import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.EmployeeBankAccountService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * PIMS Phase 2B-2 - Bank Account change request HR review queue.
 * PERSONNEL_CHANGE_VIEW/PREPARE/APPROVE (V129) - the first live use of the
 * previously-idle HR_MAKER_PERS/HR_ADMIN_PERS role pair (see
 * EmployeeBankAccountService's own javadoc). Deliberately NOT
 * {@code hasRole('HR_ADMIN')} - approval authority here is meant to be
 * narrower than general HR administration.
 */
@RestController
@RequestMapping("/api/v1/hr/bank-account/change-requests")
public class BankAccountChangeRequestAdminController {

    private final EmployeeBankAccountService bankAccountService;
    private final RbacSecurity rbac;

    public BankAccountChangeRequestAdminController(EmployeeBankAccountService bankAccountService, RbacSecurity rbac) {
        this.bankAccountService = bankAccountService;
        this.rbac = rbac;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
    public Page<BankAccountChangeRequestSummaryResponse> search(@RequestParam(required = false) BankAccountStatus status,
                                                                   @RequestParam(required = false) Long employeeId,
                                                                   Pageable pageable, Authentication authentication) {
        requireListScope(authentication, employeeId);
        return bankAccountService.search(status, employeeId, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
    public EmployeeBankAccountResponse get(@PathVariable Long id, Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_VIEW", id);
        return bankAccountService.getForReview(id);
    }

    @PostMapping("/{id}/scrutinize")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_PREPARE')")
    public EmployeeBankAccountResponse scrutinize(@PathVariable Long id, @Valid @RequestBody PersonnelChangeReviewRequest request,
                                                    Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_PREPARE", id);
        return bankAccountService.scrutinize(id, request.remarks(), currentEmployeeId(authentication), request.expectedVersion());
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
    public EmployeeBankAccountResponse approve(@PathVariable Long id, @Valid @RequestBody PersonnelChangeReviewRequest request,
                                                 Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_APPROVE", id);
        return bankAccountService.approve(id, request.remarks(), currentEmployeeId(authentication), request.expectedVersion());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
    public EmployeeBankAccountResponse reject(@PathVariable Long id, @Valid @RequestBody PersonnelChangeReviewRequest request,
                                                Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_APPROVE", id);
        return bankAccountService.reject(id, request.remarks(), currentEmployeeId(authentication), request.expectedVersion());
    }

    private Long currentEmployeeId(Authentication authentication) {
        return SecurityUtils.currentEmployeeId(authentication);
    }

    private void requireScope(Authentication authentication, String permission, Long requestId) {
        if (!rbac.hasPermissionInScope(authentication, permission, bankAccountService.requestEmployeeId(requestId))) {
            throw new AccessDeniedException("Outside your authorised personnel scope");
        }
    }

    private void requireListScope(Authentication authentication, Long employeeId) {
        if (employeeId == null ? !rbac.hasPermissionAllJci(authentication, "PERSONNEL_CHANGE_VIEW")
                : !rbac.hasPermissionInScope(authentication, "PERSONNEL_CHANGE_VIEW", employeeId)) {
            throw new AccessDeniedException("A personnel queue requires an employee in your scope or ALL_JCI authority");
        }
    }
}
