package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.FamilyNomineeChangeRequestCreateRequest;
import in.gov.jci.hrms.dto.FamilyNomineeChangeRequestResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.FamilyNomineeChangeRequestService;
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

/** PIMS Phase 2B-2 - Family & Nominee composite change request self-service, same IDOR-safe JWT-derived-employeeId pattern used throughout this phase. */
@RestController
@RequestMapping("/api/v1/ess/family-nominees/change-requests")
@PreAuthorize("isAuthenticated()")
public class FamilyNomineeSelfServiceController {

    private final FamilyNomineeChangeRequestService changeRequestService;

    public FamilyNomineeSelfServiceController(FamilyNomineeChangeRequestService changeRequestService) {
        this.changeRequestService = changeRequestService;
    }

    @PostMapping
    public ResponseEntity<FamilyNomineeChangeRequestResponse> raise(@Valid @RequestBody FamilyNomineeChangeRequestCreateRequest request,
                                                                       Authentication authentication) {
        FamilyNomineeChangeRequestResponse created = changeRequestService.raise(requireCurrentEmployeeId(authentication), request);
        return ResponseEntity.created(URI.create("/api/v1/ess/family-nominees/change-requests/" + created.id())).body(created);
    }

    @GetMapping
    public List<FamilyNomineeChangeRequestResponse> myRequests(Authentication authentication) {
        return changeRequestService.myRequests(requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/{id}")
    public FamilyNomineeChangeRequestResponse getMine(@PathVariable Long id, Authentication authentication) {
        return changeRequestService.getMine(requireCurrentEmployeeId(authentication), id);
    }

    @PostMapping("/{id}/withdraw")
    public FamilyNomineeChangeRequestResponse withdraw(@PathVariable Long id, Authentication authentication) {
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
