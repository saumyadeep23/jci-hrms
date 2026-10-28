package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PastServiceRecordRequest;
import in.gov.jci.hrms.dto.PastServiceRecordResponse;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.service.EmployeePastServiceRecordService;
import in.gov.jci.hrms.service.PimsDomainLockGuard;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/employees/{employeeId}/past-service-records")
public class EmployeePastServiceRecordController {

    private final EmployeePastServiceRecordService pastServiceRecordService;
    private final PimsDomainLockGuard lockGuard;

    public EmployeePastServiceRecordController(EmployeePastServiceRecordService pastServiceRecordService, PimsDomainLockGuard lockGuard) {
        this.pastServiceRecordService = pastServiceRecordService;
        this.lockGuard = lockGuard;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasHrDirectoryRoleInScope(authentication, #employeeId) or @employeeSecurity.isSelf(authentication, #employeeId)")
    public List<PastServiceRecordResponse> list(@PathVariable Long employeeId) {
        return pastServiceRecordService.listByEmployee(employeeId);
    }

    @PostMapping
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId)")
    public ResponseEntity<PastServiceRecordResponse> create(@PathVariable Long employeeId,
                                                              @Valid @RequestBody PastServiceRecordRequest request) {
        lockGuard.assertGenericEditAllowed(employeeId, PimsVerificationDomain.PAST_SERVICE);
        PastServiceRecordResponse created = pastServiceRecordService.create(employeeId, request);
        return ResponseEntity.created(URI.create("/api/employees/" + employeeId + "/past-service-records/" + created.id()))
                .body(created);
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId)")
    public PastServiceRecordResponse update(@PathVariable Long employeeId, @PathVariable Long id,
                                             @Valid @RequestBody PastServiceRecordRequest request) {
        lockGuard.assertGenericEditAllowed(employeeId, PimsVerificationDomain.PAST_SERVICE);
        return pastServiceRecordService.update(employeeId, id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId)")
    public ResponseEntity<Void> delete(@PathVariable Long employeeId, @PathVariable Long id) {
        lockGuard.assertGenericEditAllowed(employeeId, PimsVerificationDomain.PAST_SERVICE);
        pastServiceRecordService.delete(employeeId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/verify")
    @PreAuthorize("@rbac.mayEditAnotherEmployeeRecord(authentication, #employeeId)")
    public PastServiceRecordResponse verify(@PathVariable Long employeeId, @PathVariable Long id,
                                             @RequestHeader(value = "X-Acting-User", required = false) String actingUser) {
        return pastServiceRecordService.verify(employeeId, id, actingUser);
    }
}
