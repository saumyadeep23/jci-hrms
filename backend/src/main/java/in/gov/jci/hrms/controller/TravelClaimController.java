package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimActionHistoryEntry;
import in.gov.jci.hrms.dto.TravelClaimActionRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimJourneyLegResponse;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayRequest;
import in.gov.jci.hrms.dto.TravelClaimOvernightStayResponse;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.TravelClaimJourneyLegService;
import in.gov.jci.hrms.service.TravelClaimOvernightStayService;
import in.gov.jci.hrms.service.TravelClaimService;
import in.gov.jci.hrms.service.TravelClaimTourLocationService;
import in.gov.jci.hrms.service.TravelClaimBillService;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.dto.TravelClaimTourLocationRequest;
import in.gov.jci.hrms.dto.TravelClaimTourLocationResponse;
import in.gov.jci.hrms.dto.TravelClaimCityLookupResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * TA1: TA/DA &amp; LTC Claims employee portal - TA/DA guided-submission claim (Step 1), Journey
 * Event Log (Step 1A), and Overnight Stay Intimation (Step 1B).
 *
 * <p>LTC-type claims continue via the existing {@code LtcApplicationController} pipeline; this
 * controller covers the new TA/DA claim aggregate only. The HR Bill Section workbench and Finance
 * approval endpoints are added in later phases (TA4/TA5).
 *
 * <p>Employee ownership is enforced via {@code @rbac.hasPermissionInScopeByEmployeeCode} - a User
 * can only reach claims under their own {@code employeeCode} path segment; the service layer
 * additionally re-checks ownership on every mutating call.
 */
@RestController
@RequestMapping("/api/v1/travel-claims/portal/employee/{employeeCode}")
public class TravelClaimController {

    private final TravelClaimService claimService;
    private final TravelClaimJourneyLegService journeyLegService;
    private final TravelClaimOvernightStayService overnightStayService;
    private final TravelClaimTourLocationService tourLocationService;
    private final TravelClaimBillService billService;

    public TravelClaimController(
            TravelClaimService claimService,
            TravelClaimJourneyLegService journeyLegService,
            TravelClaimOvernightStayService overnightStayService, TravelClaimTourLocationService tourLocationService,
            TravelClaimBillService billService) {
        this.claimService = claimService;
        this.journeyLegService = journeyLegService;
        this.overnightStayService = overnightStayService;
        this.tourLocationService = tourLocationService;
        this.billService = billService;
    }

    // ============================================================
    @GetMapping("/claims/{id}/tour-locations")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimTourLocationResponse>> listTourLocations(@PathVariable String employeeCode,@PathVariable Long id){return ResponseEntity.ok(tourLocationService.list(id,employeeCode));}
    @PostMapping("/claims/{id}/tour-locations")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimTourLocationResponse> addTourLocation(@PathVariable String employeeCode,@PathVariable Long id,@RequestBody TravelClaimTourLocationRequest r){return ResponseEntity.ok(tourLocationService.add(id,employeeCode,r));}
    @DeleteMapping("/claims/{id}/tour-locations/{locationId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<Void> removeTourLocation(@PathVariable String employeeCode,@PathVariable Long id,@PathVariable Long locationId){tourLocationService.remove(id,locationId,employeeCode);return ResponseEntity.noContent().build();}

    /** Read-only canonical city master lookup (cityId/cityName/stateCode/derived class only) - never the rate master, never a free-text station. */
    @GetMapping("/cities")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimCityLookupResponse>> listCities(@PathVariable String employeeCode){return ResponseEntity.ok(tourLocationService.listCities());}

    // ============================================================
    // Claim (Step 1)
    // ============================================================

    @PostMapping("/claims")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimResponse> createDraft(
            @PathVariable String employeeCode,
            @RequestBody TravelClaimRequest req,
            Authentication auth) {
        return ResponseEntity.ok(claimService.createDraft(req, employeeCode));
    }

    @PutMapping("/claims/{id}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimResponse> updateDraft(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestBody TravelClaimRequest req,
            Authentication auth) {
        return ResponseEntity.ok(claimService.updateDraft(id, req, employeeCode));
    }

    @GetMapping("/claims")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimResponse>> getMyClaims(
            @PathVariable String employeeCode, Authentication auth) {
        return ResponseEntity.ok(claimService.getMyClaims(employeeCode));
    }

    @PostMapping("/claims/{id}/submit")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimResponse> submit(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            Authentication auth) {
        return ResponseEntity.ok(claimService.submit(id, employeeCode, idempotencyKey));
    }

    @PostMapping("/claims/{id}/cancel")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<TravelClaimResponse> cancel(
            @PathVariable String employeeCode,
            @PathVariable Long id,
            @RequestBody(required = false) TravelClaimActionRequest body,
            Authentication auth) {
        String reason = body != null ? body.reason() : null;
        return ResponseEntity.ok(claimService.cancel(id, employeeCode, reason));
    }

    /** A claimant-owned, non-editable print/signature artifact; never an HR Bill action. */
    @GetMapping(value = "/claims/{id}/submitted-bill", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<byte[]> downloadSubmittedBill(@PathVariable String employeeCode, @PathVariable Long id,
                                                         Authentication auth) {
        byte[] pdf = billService.download(id, employeeCode, SecurityUtils.currentUsername(auth));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=TA-DA-Claim-Bill-" + id + ".pdf")
                .body(pdf);
    }

    @GetMapping("/claims/{id}/history")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimActionHistoryEntry>> getHistory(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(claimService.getHistory(id));
    }

    // ============================================================
    // Journey Event Log (Step 1A)
    // ============================================================

    @GetMapping("/claims/{id}/legs")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimJourneyLegResponse>> listLegs(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.listLegs(id));
    }

    @PostMapping("/claims/{id}/legs")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimJourneyLegResponse>> addLeg(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody TravelClaimJourneyLegRequest req, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.addLeg(id, employeeCode, req));
    }

    @PutMapping("/claims/{id}/legs/{legId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimJourneyLegResponse>> updateLeg(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long legId,
            @RequestBody TravelClaimJourneyLegRequest req, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.updateLeg(id, legId, employeeCode, req));
    }

    @DeleteMapping("/claims/{id}/legs/{legId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimJourneyLegResponse>> removeLeg(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long legId,
            Authentication auth) {
        return ResponseEntity.ok(journeyLegService.removeLeg(id, legId, employeeCode));
    }

    @PostMapping("/claims/{id}/legs/reorder")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimJourneyLegResponse>> reorderLegs(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody List<Long> orderedLegIds, Authentication auth) {
        return ResponseEntity.ok(journeyLegService.reorderLegs(id, employeeCode, orderedLegIds));
    }

    // ============================================================
    // Overnight Stay Intimation (Step 1B)
    // ============================================================

    @GetMapping("/claims/{id}/overnight-stays")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimOvernightStayResponse>> listStays(
            @PathVariable String employeeCode, @PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(overnightStayService.listStays(id));
    }

    @PostMapping("/claims/{id}/overnight-stays")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimOvernightStayResponse>> addStay(
            @PathVariable String employeeCode, @PathVariable Long id,
            @RequestBody TravelClaimOvernightStayRequest req, Authentication auth) {
        return ResponseEntity.ok(overnightStayService.addStay(id, employeeCode, req));
    }

    @PutMapping("/claims/{id}/overnight-stays/{stayId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimOvernightStayResponse>> updateStay(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long stayId,
            @RequestBody TravelClaimOvernightStayRequest req, Authentication auth) {
        return ResponseEntity.ok(overnightStayService.updateStay(id, stayId, employeeCode, req));
    }

    @DeleteMapping("/claims/{id}/overnight-stays/{stayId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '"
            + RbacPermission.TRAVEL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<List<TravelClaimOvernightStayResponse>> removeStay(
            @PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long stayId,
            Authentication auth) {
        return ResponseEntity.ok(overnightStayService.removeStay(id, stayId, employeeCode));
    }
}
