package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimAboveCeilingDeclarationRequest;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingDeclarationResponse;
import in.gov.jci.hrms.dto.TravelClaimAboveCeilingExceedance;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.TravelClaimAboveCeilingService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * TA3: above-ceiling exceedance preview and declaration. Consumes only the claim's latest TA2
 * calculation snapshot plus TA1/TA3-captured claimed amounts - never recomputes eligibility itself.
 */
@RestController
@RequestMapping("/api/v1/travel-claims/portal/employee/{employeeCode}/claims/{id}/above-ceiling")
public class TravelClaimAboveCeilingController {

    private final TravelClaimAboveCeilingService aboveCeilingService;

    public TravelClaimAboveCeilingController(TravelClaimAboveCeilingService aboveCeilingService) {
        this.aboveCeilingService = aboveCeilingService;
    }

    @GetMapping("/exceedances")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimAboveCeilingExceedance>> exceedances(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(aboveCeilingService.evaluate(id));
    }

    @GetMapping("/declarations")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimAboveCeilingDeclarationResponse>> declarations(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(aboveCeilingService.listDeclarations(id, employeeCode));
    }

    @PostMapping("/declarations")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimAboveCeilingDeclarationResponse> declare(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody TravelClaimAboveCeilingDeclarationRequest req, Authentication auth) {
        return ResponseEntity.ok(aboveCeilingService.declare(id, employeeCode, req));
    }
}
