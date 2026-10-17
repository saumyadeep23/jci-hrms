package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.EmployeeAddressRequest;
import in.gov.jci.hrms.dto.EmployeeAddressResponse;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.service.EmployeeAddressService;
import in.gov.jci.hrms.service.PimsDomainLockGuard;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** PIMS_SPEC.md Step 2. */
@RestController
@RequestMapping("/api/v1/employees/{employeeId}/addresses")
public class EmployeeAddressController {

    private final EmployeeAddressService addressService;
    private final PimsDomainLockGuard lockGuard;

    public EmployeeAddressController(EmployeeAddressService addressService, PimsDomainLockGuard lockGuard) {
        this.addressService = addressService;
        this.lockGuard = lockGuard;
    }

    @GetMapping
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId) or @employeeSecurity.isSelf(authentication, #employeeId)")
    public List<EmployeeAddressResponse> list(@PathVariable Long employeeId) {
        return addressService.listByEmployee(employeeId);
    }

    @PutMapping
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId) or @employeeSecurity.isSelf(authentication, #employeeId)")
    public EmployeeAddressResponse upsert(@PathVariable Long employeeId, @Valid @RequestBody EmployeeAddressRequest request,
                                          Authentication authentication) {
        boolean employeeRecordEditor = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_HR_ADMIN".equals(a.getAuthority()) || "ROLE_HR_ADMIN_PERS".equals(a.getAuthority()));
        if (!employeeRecordEditor && request.addressType() != AddressType.PRESENT) {
            throw new BusinessRuleViolationException("Only Present Address may be directly changed through self-service.");
        }
        lockGuard.assertGenericEditAllowed(employeeId, PimsVerificationDomain.ADDRESS);
        return addressService.upsert(employeeId, request);
    }
}
