package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimActionHistoryEntry;
import in.gov.jci.hrms.dto.TravelClaimFinanceApproveRequest;
import in.gov.jci.hrms.dto.TravelClaimFinanceDetailResponse;
import in.gov.jci.hrms.dto.TravelClaimFinanceExaminationRequest;
import in.gov.jci.hrms.dto.TravelClaimFinanceReturnRequest;
import in.gov.jci.hrms.dto.TravelClaimFinanceWorkspaceItem;
import in.gov.jci.hrms.entity.TravelClaimFinanceBillStatus;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.TravelClaimBillService;
import in.gov.jci.hrms.service.TravelClaimFinanceApprovalService;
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
 * TA5: Finance Bill Examination, Approval, and Payment Recording workspace. Finance may only
 * reach a claim HR has already cleared and forwarded (status HR_APPROVED); Finance never
 * recalculates TA/DA entitlement or mutates submitted employee data. Maker/checker split,
 * enforced server-side (see {@link in.gov.jci.hrms.service.TravelClaimFinanceApprovalService}):
 *
 * <ul>
 *   <li>{@code TRAVEL_CLAIM_FINANCE_VIEW}/{@code _EXAMINE} - FIN_MAKER_DISB (+ FIN_ADMIN_DISB/FIN_ADMIN).</li>
 *   <li>{@code TRAVEL_CLAIM_FINANCE_RETURN_TO_HR}/{@code _APPROVE} - FIN_ADMIN_DISB/FIN_ADMIN only.</li>
 *   <li>{@code TRAVEL_CLAIM_FINANCE_VIEW} is ALSO granted to HR_ADMIN_BILL/HR_ADMIN (read-only to
 *       them) so HR has a page from which to see a Finance-returned claim and call
 *       {@code /hr-reforward}, gated by their existing {@code TRAVEL_CLAIM_FORWARD_TO_FINANCE}.</li>
 * </ul>
 *
 * <p>Payment preparation/approval/release/correction is deliberately NOT implemented here - on
 * approval this service hands the claim off to the existing {@code ClaimSupplementaryBill}
 * payment route (DISBURSEMENT_PREPARE/AUTHORIZE/REVERSE on {@code ClaimSupplementaryBillController},
 * {@code /api/v1/claims-bill/supplementary-bills}). This controller's detail response surfaces
 * that payment record read-only.
 */
@RestController
@RequestMapping("/api/v1/travel-claims/finance")
public class TravelClaimFinanceApprovalController {

    private static final String VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_FINANCE_VIEW + "')";
    private static final String EXAMINE = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_FINANCE_EXAMINE + "')";
    private static final String RETURN_TO_HR = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_FINANCE_RETURN_TO_HR + "')";
    private static final String APPROVE = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_FINANCE_APPROVE + "')";
    private static final String HR_REFORWARD = "@rbac.hasPermission(authentication, '" + RbacPermission.TRAVEL_CLAIM_FORWARD_TO_FINANCE + "')";

    private final TravelClaimFinanceApprovalService financeService;
    private final TravelClaimBillService billService;
    private final TravelClaimService claimService;

    public TravelClaimFinanceApprovalController(
            TravelClaimFinanceApprovalService financeService,
            TravelClaimBillService billService,
            TravelClaimService claimService) {
        this.financeService = financeService;
        this.billService = billService;
        this.claimService = claimService;
    }

    @GetMapping
    @PreAuthorize(VIEW)
    public ResponseEntity<List<TravelClaimFinanceWorkspaceItem>> listWorkspace(
            @RequestParam(required = false) String claimRef,
            @RequestParam(required = false) String employeeCode,
            @RequestParam(required = false) String employeeName,
            @RequestParam(required = false) String officeName,
            @RequestParam(required = false) TravelClaimFinanceBillStatus financeBillStatus) {
        return ResponseEntity.ok(financeService.listWorkspace(claimRef, employeeCode, employeeName, officeName, financeBillStatus));
    }

    @GetMapping("/{claimId}")
    @PreAuthorize(VIEW)
    public ResponseEntity<TravelClaimFinanceDetailResponse> getDetail(@PathVariable Long claimId) {
        return ResponseEntity.ok(financeService.getDetail(claimId));
    }

    @GetMapping("/{claimId}/history")
    @PreAuthorize(VIEW)
    public ResponseEntity<List<TravelClaimActionHistoryEntry>> getHistory(@PathVariable Long claimId) {
        return ResponseEntity.ok(claimService.getHistory(claimId));
    }

    /** The exact generated Claim Bill PDF over the claim's pinned calculation snapshot - never a newly recalculated preview. */
    @GetMapping(value = "/{claimId}/bill", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize(VIEW)
    public ResponseEntity<byte[]> downloadBill(@PathVariable Long claimId, Authentication auth) {
        byte[] pdf = billService.downloadForFinance(claimId, SecurityUtils.currentUsername(auth));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=TA-DA-Claim-Bill-" + claimId + ".pdf")
                .body(pdf);
    }

    @PostMapping("/{claimId}/examination")
    @PreAuthorize(EXAMINE)
    public ResponseEntity<TravelClaimFinanceDetailResponse> addExamination(
            @PathVariable Long claimId, @RequestBody(required = false) TravelClaimFinanceExaminationRequest req, Authentication auth) {
        return ResponseEntity.ok(financeService.addExamination(claimId, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.note()));
    }

    @PostMapping("/{claimId}/return-to-hr")
    @PreAuthorize(RETURN_TO_HR)
    public ResponseEntity<TravelClaimFinanceDetailResponse> returnToHr(
            @PathVariable Long claimId, @RequestBody TravelClaimFinanceReturnRequest req, Authentication auth) {
        return ResponseEntity.ok(financeService.returnToHr(claimId, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.reason()));
    }

    @GetMapping("/{claimId}/actual-road-options")
    @PreAuthorize(VIEW)
    public ResponseEntity<java.util.List<in.gov.jci.hrms.service.TravelRoadSettlement.ActualOption>> actualRoadOptions(@PathVariable Long claimId) {
        return ResponseEntity.ok(financeService.actualRoadOptions(claimId));
    }

    @PostMapping("/{claimId}/approve")
    @PreAuthorize(APPROVE)
    public ResponseEntity<TravelClaimFinanceDetailResponse> approve(
            @PathVariable Long claimId, @RequestBody TravelClaimFinanceApproveRequest req, Authentication auth) {
        throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("Use line-wise Finance sanction and confirm the mandatory checking declaration");
    }

    @GetMapping("/{claimId}/sanction-detail")
    @PreAuthorize(VIEW)
    public ResponseEntity<in.gov.jci.hrms.dto.TravelClaimFinanceSanction> sanctionDetail(@PathVariable Long claimId) {
        return ResponseEntity.ok(financeService.getSanctionDetail(claimId));
    }

    @PostMapping("/{claimId}/sanction")
    @PreAuthorize(APPROVE)
    public ResponseEntity<TravelClaimFinanceDetailResponse> sanction(
            @PathVariable Long claimId, @RequestBody in.gov.jci.hrms.dto.TravelClaimFinanceSanction.Request request, Authentication auth) {
        return ResponseEntity.ok(financeService.sanction(claimId, SecurityUtils.currentEmployeeId(auth), request));
    }

    /** HR's own action, not Finance's - resolves a Finance return-to-HR and re-forwards. */
    @PostMapping("/{claimId}/hr-reforward")
    @PreAuthorize(HR_REFORWARD)
    public ResponseEntity<TravelClaimFinanceDetailResponse> hrReforward(
            @PathVariable Long claimId, @RequestBody(required = false) TravelClaimFinanceExaminationRequest req, Authentication auth) {
        return ResponseEntity.ok(financeService.hrReforward(claimId, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.note()));
    }
}
