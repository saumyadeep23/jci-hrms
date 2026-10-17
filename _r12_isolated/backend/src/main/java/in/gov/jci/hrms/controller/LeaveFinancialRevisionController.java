package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.LeaveFinancialRevision;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LeaveFinancialRevisionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Retrospective pay-revision (arrear) workflow for approved leave encashments. Maker (calculate), verifier and approver must be
 * three different FINANCE_ADMIN users; the acting identity is always the authenticated principal, never a request field.
 * SYSTEM_ADMIN holds none of these roles and has no implicit financial authority.
 */
@RestController
@RequestMapping("/api/v1/admin/leave/financial-revisions")
public class LeaveFinancialRevisionController {
    private final LeaveFinancialRevisionService service;
    public LeaveFinancialRevisionController(LeaveFinancialRevisionService service) { this.service = service; }

    public record CalculateRequest(@NotBlank String sourceType, @NotNull Long sourceId, @NotBlank String arrearType,
                                   @NotBlank String revisionRef, @NotNull LocalDate revisionEffectiveDate, String remarks) {}
    public record VerifyRequest(boolean payeeDetailsVerified) {}
    public record RejectRequest(@NotBlank String reason) {}
    public record RevisionResponse(Long id, String sourceType, Long sourceId, Long payeeEmployeeId, String arrearType, String revisionRef,
                                   BigDecimal originalEntitlement, BigDecimal priorArrears, BigDecimal revisedCumulativeEntitlement,
                                   BigDecimal arrearAmount, String status, Long financialEventId, String payeeName, String payeeEmploymentStatus, boolean payeeDetailsVerified) {
        static RevisionResponse of(LeaveFinancialRevision r) {
            return new RevisionResponse(r.getId(), r.getSourceType(), r.getSourceId(), r.getEmployee().getId(), r.getArrearType(), r.getRevisionRef(),
                    r.getOriginalEntitlement(), r.getPriorArrears(), r.getRevisedCumulativeEntitlement(), r.getArrearAmount(), r.getStatus().name(),
                    r.getFinancialEvent() != null ? r.getFinancialEvent().getId() : null, r.getEmployee().getFullName(), r.getEmployee().getStatus().name(), r.isPayeeDetailsVerified());
        }
    }

    @GetMapping @PreAuthorize("hasRole('FINANCE_ADMIN')")
    public java.util.List<RevisionResponse> list(@RequestParam(required = false) java.util.List<in.gov.jci.hrms.entity.LeaveFinancialRevisionStatus> status) {
        return service.list(status).stream().map(RevisionResponse::of).toList();
    }

    @PostMapping @PreAuthorize("hasRole('FINANCE_ADMIN')")
    public ResponseEntity<RevisionResponse> calculate(@Valid @RequestBody CalculateRequest r, Authentication auth) {
        return ResponseEntity.status(HttpStatus.CREATED).body(RevisionResponse.of(service.calculate(r.sourceType(), r.sourceId(), r.arrearType(),
                r.revisionRef(), r.revisionEffectiveDate(), SecurityUtils.currentEmployeeId(auth), r.remarks())));
    }
    @PatchMapping("/{id}/verify") @PreAuthorize("hasRole('FINANCE_ADMIN')")
    public RevisionResponse verify(@PathVariable Long id, @RequestBody VerifyRequest r, Authentication auth) {
        return RevisionResponse.of(service.verify(id, SecurityUtils.currentEmployeeId(auth), r.payeeDetailsVerified()));
    }
    @PatchMapping("/{id}/approve") @PreAuthorize("hasRole('FINANCE_ADMIN')")
    public RevisionResponse approve(@PathVariable Long id, Authentication auth) {
        return RevisionResponse.of(service.approve(id, SecurityUtils.currentEmployeeId(auth)));
    }
    @PatchMapping("/{id}/reject") @PreAuthorize("hasRole('FINANCE_ADMIN')")
    public RevisionResponse reject(@PathVariable Long id, @Valid @RequestBody RejectRequest r, Authentication auth) {
        return RevisionResponse.of(service.reject(id, SecurityUtils.currentEmployeeId(auth), r.reason()));
    }
}
