package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.security.ClaimAuthorization;
import org.springframework.security.core.context.SecurityContextHolder;
import in.gov.jci.hrms.service.ClaimSupplementaryBillService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * Employee Claims &amp; Bill Workspace's supplementary-bill RECORD (TA/DA, Medical, CEA correction,
 * Arrear Bill Ledger - see {@link ClaimSupplementaryBill}) and its upstream preparation step
 * (verify-payee). The payment-execution mutations - authorize/pay/fail/reverse - are RETIRED here:
 * the Payments &amp; Remittance Workspace ({@code RemittanceWorkspaceController}) is now the sole
 * caller of {@code ClaimSupplementaryBillService.authorize/markPaid/markFailed}, inside its own
 * maker/checker/bank-submission/reconciliation controls - see the approved plan at
 * curious-cooking-ocean.md. {@code reverse()} (controlled accounting reversal) is likewise now only
 * reachable through Remittance's duplicate-payment-exception resolution flow.
 */
@RestController
@RequestMapping("/api/v1/claims-bill/supplementary-bills")
public class ClaimSupplementaryBillController {

    private final ClaimAuthorization claimAuthorization;
    private final ClaimSupplementaryBillService service;

    public ClaimSupplementaryBillController(ClaimSupplementaryBillService service, ClaimAuthorization claimAuthorization) {
        this.claimAuthorization = claimAuthorization;
        this.service = service;
    }

    public record Response(Long id, String sourceType, Long sourceId, Long employeeId, String employeeName,
                            BigDecimal amount, String status, String paymentReference, int attempts,
                            boolean payeeVerified, Long makerEmployeeId, Long authorizerEmployeeId) {
        static Response of(ClaimSupplementaryBill b) {
            return new Response(b.getId(), b.getSourceType(), b.getSourceId(), b.getEmployee().getId(), b.getEmployee().getFullName(),
                    b.getAmount(), b.getStatus().name(), b.getPaymentReference(), b.getAttemptCount(), b.isPayeeVerified(),
                    b.getMaker().getId(), b.getAuthorizer() == null ? null : b.getAuthorizer().getId());
        }
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE') or @rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE') "
            + "or @rbac.hasPermission(authentication, 'REMITTANCE_VIEW')")
    public List<Response> list(@RequestParam(required = false) List<ClaimSupplementaryBill.Status> status) {
        return service.list(status, claimAuthorization.supplementaryScope(SecurityContextHolder.getContext().getAuthentication(), "DISBURSEMENT_PREPARE", "DISBURSEMENT_AUTHORIZE")).stream().map(Response::of).toList();
    }

    @PatchMapping("/{id}/verify-payee")
    @PreAuthorize("@claimAuthorization.supplementaryBill(authentication, #id, 'DISBURSEMENT_PREPARE')")
    public Response verifyPayee(@PathVariable Long id, Authentication authentication) {
        throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("Payee verification has moved to Payments & Remittance / Payment Preparation. Review the bank details and confirm verification there.");
    }
}
