package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.PersonalParticularsChangeRequestResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.PersonalParticularsChangeRequestService;
import jakarta.validation.Valid;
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
import java.util.List;

/**
 * EWS / Ex-Servicemen / Disability Particulars change-request
 * self-service (PIMS Personal Particulars Phase 2, V127). Same IDOR-safe
 * pattern as CpfSelfServiceDisputeController - employeeId always comes from
 * the JWT, never a request parameter/path variable (DIS31). Raising,
 * viewing, and withdrawing are the only actions exposed here; approve/reject
 * live on PersonalParticularsChangeRequestAdminController, gated to
 * HR_ADMIN - an ordinary employee can never approve or reject their own
 * request (DIS32).
 */
@RestController
@RequestMapping("/api/v1/ess/personal-particulars/change-requests")
@PreAuthorize("isAuthenticated()")
public class PersonalParticularsSelfServiceController {

    private final PersonalParticularsChangeRequestService changeRequestService;

    public PersonalParticularsSelfServiceController(PersonalParticularsChangeRequestService changeRequestService) {
        this.changeRequestService = changeRequestService;
    }

    @PostMapping
    public ResponseEntity<PersonalParticularsChangeRequestResponse> raise(@Valid @RequestBody PersonalParticularsChangeRequestCreateRequest request,
                                                                            Authentication authentication) {
        PersonalParticularsChangeRequestResponse created = changeRequestService.raise(requireCurrentEmployeeId(authentication), request);
        return ResponseEntity.created(URI.create("/api/v1/ess/personal-particulars/change-requests/" + created.id())).body(created);
    }

    @GetMapping
    public List<PersonalParticularsChangeRequestResponse> myRequests(Authentication authentication) {
        return changeRequestService.myRequests(requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/{id}")
    public PersonalParticularsChangeRequestResponse getMine(@PathVariable Long id, Authentication authentication) {
        return changeRequestService.getMine(requireCurrentEmployeeId(authentication), id);
    }

    @PostMapping("/{id}/withdraw")
    public PersonalParticularsChangeRequestResponse withdraw(@PathVariable Long id, Authentication authentication) {
        return changeRequestService.withdraw(requireCurrentEmployeeId(authentication), id);
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Authenticated token has no employee_id claim");
        }
        return employeeId;
    }
}
