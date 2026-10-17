package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimCalculationResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TravelClaimCalculationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * TA2: read-only TA/DA eligibility/calculation preview over a {@code TravelClaim}'s TA1 facts.
 * No sanction or financial action anywhere in this controller - that stays on TA4's Bill Section
 * workbench and Finance approval endpoints (future phases). Every result is an immutable, versioned
 * snapshot ({@code TravelClaimCalculationService} never overwrites a prior version).
 *
 * <p>The claimant's own preview is ownership-scoped via the existing {@code TRAVEL_CLAIM_SUBMIT}
 * permission (same pattern as {@code TravelClaimController}). The separate HR Bill path is
 * role-scoped via the new {@code TRAVEL_CLAIM_CALCULATION_VIEW} permission, granted to
 * {@code HR_ADMIN}/{@code HR_ADMIN_BILL} - read-only inspection of any employee's claim.
 */
@RestController
public class TravelClaimCalculationController {

    private static final String HR_VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_CALCULATION_VIEW + "')";

    private final TravelClaimCalculationService calculationService;

    public TravelClaimCalculationController(TravelClaimCalculationService calculationService) {
        this.calculationService = calculationService;
    }

    @PostMapping("/api/v1/travel-claims/portal/employee/{employeeCode}/claims/{id}/calculation")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimCalculationResponse> calculate(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(calculationService.calculateAndSnapshot(id, employeeCode, SecurityUtils.currentUsername(auth)));
    }

    @GetMapping("/api/v1/travel-claims/portal/employee/{employeeCode}/claims/{id}/calculation/history")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimCalculationResponse>> history(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(calculationService.history(id, employeeCode));
    }

    @GetMapping("/api/v1/travel-claims/hr/employees/{employeeCode}/claims/{id}/calculation/history")
    @PreAuthorize(HR_VIEW)
    public ResponseEntity<List<TravelClaimCalculationResponse>> hrHistory(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(calculationService.history(id, employeeCode));
    }
}
