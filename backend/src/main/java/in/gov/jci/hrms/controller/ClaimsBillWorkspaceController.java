package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PaymentReadyItemResponse;
import in.gov.jci.hrms.dto.PayrollReadinessResponse;
import in.gov.jci.hrms.entity.EmployeeCeaClaim;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.TadaClaim;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.security.ClaimAuthorization;
import org.springframework.security.core.context.SecurityContextHolder;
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

    private final ClaimAuthorization claimAuthorization;
    private final ClaimsBillWorkspaceService workspaceService;
    private final PayrollReadinessService payrollReadinessService;

    public ClaimsBillWorkspaceController(ClaimsBillWorkspaceService workspaceService, PayrollReadinessService payrollReadinessService, ClaimAuthorization claimAuthorization) {
        this.claimAuthorization = claimAuthorization;
        this.workspaceService = workspaceService;
        this.payrollReadinessService = payrollReadinessService;
    }

    @GetMapping("/payment-ready")
    @PreAuthorize(VIEW)
    public List<PaymentReadyItemResponse> paymentReady() {
        return workspaceService.listPaymentReady(claimAuthorization.medicalScope(SecurityContextHolder.getContext().getAuthentication(), "CLAIMS_BILL_VIEW"), claimAuthorization.ceaScope(SecurityContextHolder.getContext().getAuthentication(), "CLAIMS_BILL_VIEW"));
    }

    @GetMapping("/payroll-readiness")
    @PreAuthorize("@rbac.hasPermissionAllJci(authentication, 'CLAIMS_BILL_VIEW')")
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
        // EmployeeCeaClaim has no paymentChannel column (see ClaimsBillWorkspaceService.decideCeaClaimChannel) -
        // payrollProcessed is reported as the pickedUpForPayment-equivalent flag instead.
        static ChannelDecisionResponse of(String sourceType, EmployeeCeaClaim c) {
            return new ChannelDecisionResponse(c.getId(), sourceType, c.getId(), c.getEmployee().getId(), null, c.isPayrollProcessed());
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
    @PreAuthorize("@claimAuthorization.medicalAction(authentication, #claimId, 'CLAIMS_BILL_PREPARE')")
    public ChannelDecisionResponse pickupMedical(@PathVariable Long claimId, @RequestBody(required = false) ChannelDecisionRequest request, Authentication authentication) {
        PaymentChannel requested = request == null ? null : request.paymentChannel();
        MedicalClaim claim = workspaceService.decideMedicalClaimChannel(claimId, requested, SecurityUtils.currentEmployeeId(authentication));
        return ChannelDecisionResponse.of("MEDICAL_REIMBURSEMENT", claim);
    }

    /** Closes the CEA inactive-employee gap - see ClaimsBillWorkspaceService.decideCeaClaimChannel()'s own javadoc. */
    @PostMapping("/cea/{claimId}/pickup")
    @PreAuthorize("@claimAuthorization.ceaAction(authentication, #claimId, 'CLAIMS_BILL_PREPARE')")
    public ChannelDecisionResponse pickupCea(@PathVariable Long claimId, @RequestBody(required = false) ChannelDecisionRequest request, Authentication authentication) {
        PaymentChannel requested = request == null ? null : request.paymentChannel();
        EmployeeCeaClaim claim = workspaceService.decideCeaClaimChannel(claimId, requested, SecurityUtils.currentEmployeeId(authentication));
        return ChannelDecisionResponse.of("CEA_REIMBURSEMENT", claim);
    }
}
