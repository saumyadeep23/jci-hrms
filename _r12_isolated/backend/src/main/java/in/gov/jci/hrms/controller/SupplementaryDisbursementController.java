package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.SupplementaryDisbursement;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.SupplementaryDisbursementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Supplementary disbursement (non-active payees / terminal leave liabilities). Uses the existing disbursement permission architecture:
 * FIN_MAKER_DISB (DISBURSEMENT_PREPARE) prepares/verifies the payee, FIN_ADMIN_DISB (DISBURSEMENT_AUTHORIZE / DISBURSEMENT_REVERSE) authorizes, records payment and
 * reverses. Maker != authorizer is enforced in the service; the acting identity is always the authenticated principal. SYSTEM_ADMIN holds none of these permissions.
 */
@RestController
@RequestMapping("/api/v1/admin/supplementary-disbursements")
public class SupplementaryDisbursementController {
    private final SupplementaryDisbursementService service;
    public SupplementaryDisbursementController(SupplementaryDisbursementService service) { this.service = service; }

    public record PayRequest(@NotBlank String paymentReference, @NotNull LocalDate paymentDate) {}
    public record ReasonRequest(@NotBlank String reason) {}
    public record Response(Long id, String sourceType, Long sourceId, Long payeeEmployeeId, String employmentStatusSnapshot, BigDecimal amount, String status, String paymentReference, int attempts, String sourceReference, boolean payeeVerified, Long makerEmployeeId, Long authorizerEmployeeId, String payeeName) {
        static Response of(SupplementaryDisbursement d) {
            return new Response(d.getId(), d.getSourceType(), d.getSourceId(), d.getEmployee().getId(), d.getEmploymentStatusSnapshot(), d.getAmount(), d.getStatus().name(), d.getPaymentReference(), d.getAttemptCount(), d.getSourceReference(), d.isPayeeVerified(), d.getMaker().getId(), d.getAuthorizer() == null ? null : d.getAuthorizer().getId(), d.getEmployee().getFullName());
        }
    }

    @GetMapping @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE') or @rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public java.util.List<Response> list(@RequestParam(required = false) java.util.List<SupplementaryDisbursement.Status> status) { return service.list(status).stream().map(Response::of).toList(); }

    @PatchMapping("/{id}/verify-payee") @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_PREPARE')")
    public Response verifyPayee(@PathVariable Long id, Authentication a) { return Response.of(service.verifyPayee(id, SecurityUtils.currentEmployeeId(a))); }

    @PatchMapping("/{id}/authorize") @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public Response authorize(@PathVariable Long id, Authentication a) { return Response.of(service.authorize(id, SecurityUtils.currentEmployeeId(a))); }

    @PatchMapping("/{id}/pay") @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public Response pay(@PathVariable Long id, @Valid @RequestBody PayRequest r, Authentication a) {
        return Response.of(service.markPaid(id, r.paymentReference(), r.paymentDate(), SecurityUtils.currentEmployeeId(a)));
    }

    @PatchMapping("/{id}/fail") @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_AUTHORIZE')")
    public Response fail(@PathVariable Long id, @Valid @RequestBody ReasonRequest r, Authentication a) { return Response.of(service.markFailed(id, r.reason(), SecurityUtils.currentEmployeeId(a))); }

    @PatchMapping("/{id}/reverse") @PreAuthorize("@rbac.hasPermission(authentication, 'DISBURSEMENT_REVERSE')")
    public Response reverse(@PathVariable Long id, @Valid @RequestBody ReasonRequest r, Authentication a) { return Response.of(service.reverse(id, r.reason(), SecurityUtils.currentEmployeeId(a))); }
}
