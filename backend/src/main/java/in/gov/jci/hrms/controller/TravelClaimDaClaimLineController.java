package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimDaClaimLineRequest;
import in.gov.jci.hrms.dto.TravelClaimDaClaimLineResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.TravelClaimDaClaimLineService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** TA3: the employee-claimed DA register (one row per claim per tour date). */
@RestController
@RequestMapping("/api/v1/travel-claims/portal/employee/{employeeCode}/claims/{id}/da-claim-lines")
public class TravelClaimDaClaimLineController {

    private final TravelClaimDaClaimLineService daClaimLineService;

    public TravelClaimDaClaimLineController(TravelClaimDaClaimLineService daClaimLineService) {
        this.daClaimLineService = daClaimLineService;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimDaClaimLineResponse>> list(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(daClaimLineService.list(id, employeeCode));
    }

    @PostMapping
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimDaClaimLineResponse> set(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody TravelClaimDaClaimLineRequest req, Authentication auth) {
        return ResponseEntity.ok(daClaimLineService.set(id, employeeCode, req.tourDate(), req.claimedAmount()));
    }

    @DeleteMapping("/{lineId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<Void> remove(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long lineId, Authentication auth) {
        daClaimLineService.remove(id, lineId, employeeCode);
        return ResponseEntity.noContent().build();
    }
}
