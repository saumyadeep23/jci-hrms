package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimActionHistoryEntry;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillForwardRequest;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptRequest;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptResponse;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillRevokeRequest;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillWorkspaceItem;
import in.gov.jci.hrms.entity.TravelClaimPhysicalBillStatus;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TravelClaimBillService;
import in.gov.jci.hrms.service.TravelClaimPhysicalBillReceiptService;
import in.gov.jci.hrms.service.TravelClaimService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * TA4: HR Bill Receipt and Verification workspace. Physical-document custody checkpoint for
 * submitted TA/DA claims - deliberately separate from claim verification/approval/sanction, which
 * stays out of scope here. Maker/checker split, enforced server-side:
 *
 * <ul>
 *   <li>{@code TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW}/{@code _RECORD} - HR_MAKER_BILL (+ HR_ADMIN_BILL/HR_ADMIN).</li>
 *   <li>{@code TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE}/{@code _CONFIRM}, {@code TRAVEL_CLAIM_FORWARD_TO_FINANCE}
 *       - HR_ADMIN_BILL/HR_ADMIN only.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/travel-claims/hr")
public class TravelClaimPhysicalBillReceiptController {

    private static final String VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_PHYSICAL_RECEIPT_VIEW + "')";
    private static final String RECORD = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_PHYSICAL_RECEIPT_RECORD + "')";
    private static final String REVOKE = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_PHYSICAL_RECEIPT_REVOKE + "')";
    private static final String CONFIRM = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_PHYSICAL_RECEIPT_CONFIRM + "')";
    private static final String FORWARD = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_FORWARD_TO_FINANCE + "')";

    private final TravelClaimPhysicalBillReceiptService receiptService;
    private final TravelClaimBillService billService;
    private final TravelClaimService claimService;

    public TravelClaimPhysicalBillReceiptController(
            TravelClaimPhysicalBillReceiptService receiptService,
            TravelClaimBillService billService,
            TravelClaimService claimService) {
        this.receiptService = receiptService;
        this.billService = billService;
        this.claimService = claimService;
    }

    @GetMapping("/physical-bill-receipts")
    @PreAuthorize(VIEW)
    public ResponseEntity<List<TravelClaimPhysicalBillWorkspaceItem>> listWorkspace(
            @RequestParam(required = false) String claimRef,
            @RequestParam(required = false) String employeeCode,
            @RequestParam(required = false) String employeeName,
            @RequestParam(required = false) String officeName,
            @RequestParam(required = false) TravelClaimPhysicalBillStatus physicalBillStatus) {
        return ResponseEntity.ok(receiptService.listWorkspace(claimRef, employeeCode, employeeName, officeName, physicalBillStatus));
    }

    @GetMapping("/claims/{id}/physical-bill-receipt")
    @PreAuthorize(VIEW)
    public ResponseEntity<TravelClaimPhysicalBillReceiptResponse> getReceipt(@PathVariable Long id) {
        return ResponseEntity.ok(receiptService.getReceipt(id));
    }

    @GetMapping("/claims/{id}/history")
    @PreAuthorize(VIEW)
    public ResponseEntity<List<TravelClaimActionHistoryEntry>> getHistory(@PathVariable Long id) {
        return ResponseEntity.ok(claimService.getHistory(id));
    }

    /** The exact generated Claim Bill PDF over the claim's pinned calculation snapshot - never a newly recalculated preview. */
    @GetMapping(value = "/claims/{id}/physical-bill-receipt/bill", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> downloadBill(@PathVariable Long id, Authentication auth) {
        byte[] pdf = billService.downloadForHr(id, SecurityUtils.currentUsername(auth));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=TA-DA-Claim-Bill-" + id + ".pdf")
                .body(pdf);
    }

    @PostMapping("/claims/{id}/physical-bill-receipt")
    @PreAuthorize(RECORD)
    public ResponseEntity<TravelClaimPhysicalBillReceiptResponse> record(
            @PathVariable Long id, @RequestBody TravelClaimPhysicalBillReceiptRequest req, Authentication auth) {
        return ResponseEntity.ok(receiptService.record(id, SecurityUtils.currentEmployeeId(auth), req));
    }

    @PostMapping("/claims/{id}/physical-bill-receipt/revoke")
    @PreAuthorize(REVOKE)
    public ResponseEntity<TravelClaimPhysicalBillReceiptResponse> revoke(
            @PathVariable Long id, @RequestBody TravelClaimPhysicalBillRevokeRequest req, Authentication auth) {
        return ResponseEntity.ok(receiptService.revoke(id, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.reason()));
    }

    @PostMapping("/claims/{id}/physical-bill-receipt/confirm")
    @PreAuthorize(CONFIRM)
    public ResponseEntity<TravelClaimPhysicalBillReceiptResponse> confirm(@PathVariable Long id, Authentication auth) {
        return ResponseEntity.ok(receiptService.confirmCheckComplete(id, SecurityUtils.currentEmployeeId(auth)));
    }

    @PostMapping("/claims/{id}/physical-bill-receipt/forward")
    @PreAuthorize(FORWARD)
    public ResponseEntity<TravelClaimPhysicalBillReceiptResponse> forward(
            @PathVariable Long id, @RequestBody(required = false) TravelClaimPhysicalBillForwardRequest req, Authentication auth) {
        return ResponseEntity.ok(receiptService.forwardToFinance(id, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.remarks()));
    }
}
