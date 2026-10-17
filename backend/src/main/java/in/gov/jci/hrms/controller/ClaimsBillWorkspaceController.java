package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PaymentReadyItemResponse;
import in.gov.jci.hrms.dto.PayrollReadinessResponse;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.TadaClaim;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.ClaimSupplementaryBillService;
import in.gov.jci.hrms.service.ClaimsBillWorkspaceService;
import in.gov.jci.hrms.service.PayrollReadinessService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Collection;
import java.util.List;

/**
 * Employee Claims &amp; Bill Workspace: the Bill Section's execution surface. Shows only
 * financially-approved, payment-ready items (read-only aggregation across modules that each own
 * their own verify/approve lifecycle) and prepares them for payment via
 * {@link ClaimSupplementaryBillService}. Deliberately exposes no claim-verification, claim-approval,
 * financial-approval, or disbursement-authorization action - those stay on each module's own
 * controller / on ClaimSupplementaryBillController's Finance-only endpoints.
 */
@RestController
@RequestMapping("/api/v1/claims-bill")
public class ClaimsBillWorkspaceController {

    private static final String VIEW = "@rbac.hasPermission(authentication, 'CLAIMS_BILL_VIEW')";
    private static final String PREPARE = "@rbac.hasPermission(authentication, 'CLAIMS_BILL_PREPARE')";

    private final ClaimsBillWorkspaceService workspaceService;
    private final PayrollReadinessService payrollReadinessService;

    public ClaimsBillWorkspaceController(ClaimsBillWorkspaceService workspaceService, PayrollReadinessService payrollReadinessService) {
        this.workspaceService = workspaceService;
        this.payrollReadinessService = payrollReadinessService;
    }

    @GetMapping("/payment-ready")
    @PreAuthorize(VIEW)
    public List<PaymentReadyItemResponse> paymentReady() {
        return workspaceService.listPaymentReady();
    }

    @GetMapping("/payroll-readiness")
    @PreAuthorize(VIEW)
    public PayrollReadinessResponse payrollReadiness(@RequestParam int cycleYear, @RequestParam int cycleMonth) {
        return payrollReadinessService.assess(cycleYear, cycleMonth);
    }

    public record ChannelDecisionRequest(PaymentChannel paymentChannel) {}

    public record ChannelDecisionResponse(Long id, String sourceType, Long sourceId, Long employeeId, String paymentChannel, boolean pickedUpForPayment) {
        static ChannelDecisionResponse of(String sourceType, TadaClaim c) {
            return new ChannelDecisionResponse(c.getId(), sourceType, c.getId(), c.getEmployee().getId(),
                    c.getPaymentChannel() == null ? null : c.getPaymentChannel().name(), c.isPickedUpForPayment());
        }
        static ChannelDecisionResponse of(String sourceType, MedicalClaim c) {
            return new ChannelDecisionResponse(c.getId(), sourceType, c.getId(), c.getEmployee().getId(),
                    c.getPaymentChannel() == null ? null : c.getPaymentChannel().name(), c.isPickedUpForPayment());
        }
    }

    /** requestedChannel may be omitted - defaults to SUPPLEMENTARY_BILL; SALARY_BATCH is rejected outright for a payroll-inactive employee. */
    @PostMapping("/tada/{claimId}/pickup")
    @PreAuthorize(PREPARE)
    public ChannelDecisionResponse pickupTada(@PathVariable Long claimId, @RequestBody(required = false) ChannelDecisionRequest request, Authentication authentication) {
        PaymentChannel requested = request == null ? null : request.paymentChannel();
        TadaClaim claim = workspaceService.decideTadaClaimChannel(claimId, requested, SecurityUtils.currentEmployeeId(authentication));
        return ChannelDecisionResponse.of("TADA_REIMBURSEMENT", claim);
    }

    @PostMapping("/medical/{claimId}/pickup")
    @PreAuthorize(PREPARE)
    public ChannelDecisionResponse pickupMedical(@PathVariable Long claimId, @RequestBody(required = false) ChannelDecisionRequest request, Authentication authentication) {
        PaymentChannel requested = request == null ? null : request.paymentChannel();
        MedicalClaim claim = workspaceService.decideMedicalClaimChannel(claimId, requested, SecurityUtils.currentEmployeeId(authentication));
        return ChannelDecisionResponse.of("MEDICAL_REIMBURSEMENT", claim);
    }
}
