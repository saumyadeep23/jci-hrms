package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MobilePunchRequest;
import in.gov.jci.hrms.dto.MobilePunchResponse;
import in.gov.jci.hrms.security.AttendanceAggregationSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MobilePunchService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/attendance/punch")
public class MobilePunchController {

    private final MobilePunchService mobilePunchService;
    private final AttendanceAggregationSecurity attendanceAggSec;

    public MobilePunchController(MobilePunchService mobilePunchService, AttendanceAggregationSecurity attendanceAggSec) {
        this.mobilePunchService = mobilePunchService;
        this.attendanceAggSec = attendanceAggSec;
    }

    /**
     * SEC-002 remediation (docs/security/SEC_001_002_REMEDIATION.md): a
     * caller may only ever punch their OWN attendance - the server derives
     * identity from the JWT's employee_id claim (SecurityUtils.currentEmployeeId),
     * never trusting a client-supplied employeeId. There is no on-behalf path
     * on this endpoint for any role (HR_ADMIN/SUPER_ADMIN included): a body
     * employeeId that is present and differs from the principal's own is
     * rejected with 403, and a principal with no employee identity is rejected
     * with 400. Privileged corrections go through regularization, never through
     * a punch. MobilePunchService.create() independently re-checks the same
     * rule - defense in depth so another caller of the service cannot bypass it.
     */
    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<MobilePunchResponse> create(@Valid @RequestBody MobilePunchRequest request, Authentication authentication) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        if (callerEmployeeId == null) {
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("Authenticated principal has no employee identity for attendance punching");
        }
        if (request.employeeId() != null && !request.employeeId().equals(callerEmployeeId)) {
            throw new org.springframework.security.access.AccessDeniedException("A punch can only be recorded for the authenticated employee");
        }
        MobilePunchResponse created = mobilePunchService.create(request, callerEmployeeId, false);
        return ResponseEntity.created(URI.create("/api/attendance/punch/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_PERS', 'HR_ADMIN_EST')")
    public MobilePunchResponse getById(@PathVariable Long id) {
        return mobilePunchService.getById(id);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_PERS', 'HR_ADMIN_EST')")
    public Page<MobilePunchResponse> list(Pageable pageable) {
        return mobilePunchService.list(pageable);
    }
}
