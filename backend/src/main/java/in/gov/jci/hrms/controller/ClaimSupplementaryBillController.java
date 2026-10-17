package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.ClaimSupplementaryBill;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.ClaimSupplementaryBillService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Employee Claims &amp; Bill Workspace's supplementary-bill payment route (TA/DA, Medical, CEA
 * correction, Arrear Bill Ledger - see {@link ClaimSupplementaryBill}). Uses the SAME disbursement
 * permission architecture as {@code SupplementaryDisbursementController}: FIN_MAKER_DISB
 * (DISBURSEMENT_PREPARE) verifies the payee, FIN_ADMIN_DISB (DISBURSEMENT_AUTHORIZE /
 * DISBURSEMENT_REVERSE) authorizes, records payment and reverses. HR_ADMIN/HR_ADMIN_BILL hold
 * none of these permissions - every action here is Finance/Disbursement authority, deliberately
 * excluded from the workspace's own CLAIMS_BILL_* permissions.
 */
@RestController
@RequestMapping("/api/v1/claims-bill/supplementary-bills")
public class ClaimSupplementaryBillController {

    private final ClaimSupplementaryBillService service;

    public ClaimSupplementaryBillController(ClaimSupplementaryBillService service) {
        this.service = service;
    }

    public record PayRequest(@NotBlank String paymentReference, @NotNull LocalDate paymentDate) {}
    public record ReasonRequest(@NotBlank String reason) {}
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
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE') or @rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public List<Response> list(@RequestParam(required = false) List<ClaimSupplementaryBill.Status> status) {
        return service.list(status).stream().map(Response::of).toList();
    }

    @PatchMapping("/{id}/verify-payee")
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE')")
    public Response verifyPayee(@PathVariable Long id, Authentication authentication) {
        return Response.of(service.verifyPayee(id, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PatchMapping("/{id}/authorize")
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public Response authorize(@PathVariable Long id, Authentication authentication) {
        return Response.of(service.authorize(id, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PatchMapping("/{id}/pay")
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public Response pay(@PathVariable Long id, @Valid @RequestBody PayRequest request, Authentication authentication) {
        return Response.of(service.markPaid(id, request.paymentReference(), request.paymentDate(), SecurityUtils.currentEmployeeId(authentication)));
    }

    @PatchMapping("/{id}/fail")
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public Response fail(@PathVariable Long id, @Valid @RequestBody ReasonRequest request, Authentication authentication) {
        return Response.of(service.markFailed(id, request.reason(), SecurityUtils.currentEmployeeId(authentication)));
    }

    @PatchMapping("/{id}/reverse")
    @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_REVERSE')")
    public Response reverse(@PathVariable Long id, @Valid @RequestBody ReasonRequest request, Authentication authentication) {
        return Response.of(service.reverse(id, request.reason(), SecurityUtils.currentEmployeeId(authentication)));
    }
}
