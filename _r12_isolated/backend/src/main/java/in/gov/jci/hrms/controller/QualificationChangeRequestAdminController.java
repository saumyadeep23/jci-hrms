package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PersonnelChangeReviewRequest;
import in.gov.jci.hrms.dto.QualificationChangeRequestResponse;
import in.gov.jci.hrms.entity.PersonnelChangeRequestStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.service.QualificationChangeRequestService;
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

/** PIMS Phase 2B-2 - HR review console for Qualification change requests. PERSONNEL_CHANGE_VIEW/APPROVE (V129) - same HR_MAKER_PERS/HR_ADMIN_PERS role pair as Bank Account, single-step (no scrutiny) for this simpler domain. */
@RestController
@RequestMapping("/api/v1/hr/qualifications/change-requests")
public class QualificationChangeRequestAdminController {

    private final QualificationChangeRequestService changeRequestService;
    private final RbacSecurity rbac;

    public QualificationChangeRequestAdminController(QualificationChangeRequestService changeRequestService, RbacSecurity rbac) {
        this.changeRequestService = changeRequestService;
        this.rbac = rbac;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
    public Page<QualificationChangeRequestResponse> search(@RequestParam(required = false) PersonnelChangeRequestStatus status,
                                                              @RequestParam(required = false) Long employeeId,
                                                              Pageable pageable, Authentication authentication) {
        requireListScope(authentication, employeeId);
        return changeRequestService.search(status, employeeId, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_VIEW')")
    public QualificationChangeRequestResponse get(@PathVariable Long id, Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_VIEW", id);
        return changeRequestService.getForAdmin(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
    public QualificationChangeRequestResponse approve(@PathVariable Long id, @Valid @RequestBody PersonnelChangeReviewRequest request,
                                                         Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_APPROVE", id);
        return changeRequestService.approve(id, request.remarks(), SecurityUtils.currentEmployeeId(authentication), request.expectedVersion());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, 'PERSONNEL_CHANGE_APPROVE')")
    public QualificationChangeRequestResponse reject(@PathVariable Long id, @Valid @RequestBody PersonnelChangeReviewRequest request,
                                                        Authentication authentication) {
        requireScope(authentication, "PERSONNEL_CHANGE_APPROVE", id);
        return changeRequestService.reject(id, request.remarks(), SecurityUtils.currentEmployeeId(authentication), request.expectedVersion());
    }

    private void requireScope(Authentication authentication, String permission, Long requestId) {
        if (!rbac.hasPermissionInScope(authentication, permission, changeRequestService.requestEmployeeId(requestId))) throw new AccessDeniedException("Outside your authorised personnel scope");
    }
    private void requireListScope(Authentication authentication, Long employeeId) {
        if (employeeId == null ? !rbac.hasPermissionAllJci(authentication, "PERSONNEL_CHANGE_VIEW") : !rbac.hasPermissionInScope(authentication, "PERSONNEL_CHANGE_VIEW", employeeId)) throw new AccessDeniedException("A personnel queue requires an employee in your scope or ALL_JCI authority");
    }
}
