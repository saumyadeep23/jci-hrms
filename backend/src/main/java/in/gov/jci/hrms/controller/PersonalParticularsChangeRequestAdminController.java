package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestResponse;
import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestReviewRequest;
import in.gov.jci.hrms.entity.PersonalParticularType;
import in.gov.jci.hrms.entity.PersonalParticularsChangeRequestStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PersonalParticularsChangeRequestService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HR review console for EWS / Ex-Servicemen / Disability
 * Particulars change requests (PIMS Personal Particulars Phase 2, V127) -
 * hasRole('HR_ADMIN'), the same sole write-role every other
 * EmployeeSocialProfile-adjacent controller in this app already uses
 * (EmployeeSocialProfileController/EmployeeDependentController/
 * EmployeeFamilyNomineeCompositeController) - this app has no separate
 * reviewer role distinct from HR_ADMIN for this domain, so DIS32
 * ("out-of-scope HR cannot approve") collapses onto that same role, not a
 * new one, per this app's own reuse-existing-RBAC convention.
 */
@RestController
@RequestMapping("/api/v1/hr/personal-particulars/change-requests")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'HR_ADMIN_PERS')")
public class PersonalParticularsChangeRequestAdminController {

    private final PersonalParticularsChangeRequestService changeRequestService;

    public PersonalParticularsChangeRequestAdminController(PersonalParticularsChangeRequestService changeRequestService) {
        this.changeRequestService = changeRequestService;
    }

    @GetMapping
    public Page<PersonalParticularsChangeRequestResponse> search(@RequestParam(required = false) String requestNumber,
                                                                    @RequestParam(required = false) Long employeeId,
                                                                    @RequestParam(required = false) PersonalParticularType particularType,
                                                                    @RequestParam(required = false) PersonalParticularsChangeRequestStatus status,
                                                                    Pageable pageable) {
        return changeRequestService.search(requestNumber, employeeId, particularType, status, pageable);
    }

    @GetMapping("/{id}")
    public PersonalParticularsChangeRequestResponse get(@PathVariable Long id) {
        return changeRequestService.getForAdmin(id);
    }

    @PostMapping("/{id}/approve")
    public PersonalParticularsChangeRequestResponse approve(@PathVariable Long id, @Valid @RequestBody PersonalParticularsChangeRequestReviewRequest request,
                                                              Authentication authentication) {
        return changeRequestService.approve(id, request.remarks(), request.expectedVersion(), actorId(authentication));
    }

    @PostMapping("/{id}/reject")
    public PersonalParticularsChangeRequestResponse reject(@PathVariable Long id, @Valid @RequestBody PersonalParticularsChangeRequestReviewRequest request,
                                                             Authentication authentication) {
        return changeRequestService.reject(id, request.remarks(), request.expectedVersion(), actorId(authentication));
    }

    private Long actorId(Authentication authentication) {
        return SecurityUtils.currentEmployeeId(authentication);
    }
}
