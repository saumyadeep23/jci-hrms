package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.SupplementaryDisbursement;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.SupplementaryDisbursementService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * Supplementary disbursement RECORD (non-active payees / terminal leave liabilities) and its
 * upstream preparation step (verify-payee). The payment-execution mutations - authorize/pay/fail/
 * reverse - are RETIRED here: the Payments &amp; Remittance Workspace ({@code
 * RemittanceWorkspaceController}, source type {@code LEAVE_SUPPLEMENTARY_DISBURSEMENT}) is now the
 * sole caller of {@code SupplementaryDisbursementService.authorize/markPaid/markFailed}, inside its
 * own maker/checker/bank-submission/reconciliation controls - see the approved plan at
 * curious-cooking-ocean.md. {@code reverse()} is likewise now only reachable through Remittance's
 * duplicate-payment-exception resolution flow.
 */
@RestController
@RequestMapping("/api/v1/admin/supplementary-disbursements")
public class SupplementaryDisbursementController {
    private final SupplementaryDisbursementService service;
    public SupplementaryDisbursementController(SupplementaryDisbursementService service) { this.service = service; }

    public record Response(Long id, String sourceType, Long sourceId, Long payeeEmployeeId, String employmentStatusSnapshot, BigDecimal amount, String status, String paymentReference, int attempts, String sourceReference, boolean payeeVerified, Long makerEmployeeId, Long authorizerEmployeeId, String payeeName) {
        static Response of(SupplementaryDisbursement d) {
            return new Response(d.getId(), d.getSourceType(), d.getSourceId(), d.getEmployee().getId(), d.getEmploymentStatusSnapshot(), d.getAmount(), d.getStatus().name(), d.getPaymentReference(), d.getAttemptCount(), d.getSourceReference(), d.isPayeeVerified(), d.getMaker().getId(), d.getAuthorizer() == null ? null : d.getAuthorizer().getId(), d.getEmployee().getFullName());
        }
    }

    @GetMapping @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE') or @rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE') "
            + "or @rbac.hasPermission(authentication, 'REMITTANCE_VIEW')")
    public java.util.List<Response> list(@RequestParam(required = false) java.util.List<SupplementaryDisbursement.Status> status) { return service.list(status).stream().map(Response::of).toList(); }

    @PatchMapping("/{id}/verify-payee") @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE')")
    public Response verifyPayee(@PathVariable Long id, Authentication a) { return Response.of(service.verifyPayee(id, SecurityUtils.currentEmployeeId(a))); }
}
