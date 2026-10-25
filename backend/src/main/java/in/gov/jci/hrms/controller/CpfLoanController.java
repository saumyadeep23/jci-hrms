package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CpfLoanApplicationRequest;
import in.gov.jci.hrms.dto.CpfLoanApplicationResponse;
import in.gov.jci.hrms.dto.CpfLoanEligibilityResponse;
import in.gov.jci.hrms.dto.CpfLoanProjectedScheduleResponse;
import in.gov.jci.hrms.dto.CpfLoanRecoveryHistoryEntryResponse;
import in.gov.jci.hrms.dto.CpfLoanSanctionRequest;
import in.gov.jci.hrms.dto.CpfLoanSettlementQuoteResponse;
import in.gov.jci.hrms.dto.CpfLoanSettlementRequest;
import in.gov.jci.hrms.dto.CpfLoanSettlementResponse;
import in.gov.jci.hrms.dto.RejectRemarksRequest;
import in.gov.jci.hrms.entity.CpfLoanApplicationStatus;
import in.gov.jci.hrms.entity.CpfLoanType;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.CpfLoanApplicationService;
import in.gov.jci.hrms.service.CpfLoanSettlementService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/** CPF Trust loan/withdrawal origination lifecycle - same authorization convention as CpfTrustController/PfLedgerController. */
@RestController
@RequestMapping("/api/v1/payroll/trust/loans")
public class CpfLoanController {

    private final CpfLoanApplicationService cpfLoanApplicationService;
    private final CpfLoanSettlementService cpfLoanSettlementService;

    public CpfLoanController(CpfLoanApplicationService cpfLoanApplicationService, CpfLoanSettlementService cpfLoanSettlementService) {
        this.cpfLoanApplicationService = cpfLoanApplicationService;
        this.cpfLoanSettlementService = cpfLoanSettlementService;
    }

    @GetMapping("/eligibility/{employeeId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW')")
    public CpfLoanEligibilityResponse eligibility(@PathVariable Long employeeId, @RequestParam CpfLoanType loanType,
                                                    @RequestParam(required = false) String purpose) {
        return cpfLoanApplicationService.checkEligibility(employeeId, loanType, purpose);
    }

    @PostMapping("/apply")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_PREPARE')")
    public ResponseEntity<CpfLoanApplicationResponse> apply(@Valid @RequestBody CpfLoanApplicationRequest request, Authentication authentication) {
        Long applicantUserId = SecurityUtils.currentEmployeeId(authentication);
        CpfLoanApplicationResponse created = cpfLoanApplicationService.applyLoan(request, applicantUserId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/payroll/trust/loans/" + created.id()))
                .body(created);
    }

    @GetMapping("/pending")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW')")
    public List<CpfLoanApplicationResponse> pending() {
        return cpfLoanApplicationService.findPending();
    }

    /** Also self-accessible (merged Loans & Advances dashboard's My Loans tab) - @cpfLoanSec.isSelf
     * mirrors LoanController/JciEccsLoanController's own employee self-access convention. */
    @GetMapping("/employee/{employeeId}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW') or @cpfLoanSec.isSelf(authentication, #employeeId)")
    public List<CpfLoanApplicationResponse> byEmployee(@PathVariable Long employeeId) {
        return cpfLoanApplicationService.findByEmployee(employeeId);
    }

    /** Org-wide, any-status listing (not in the original endpoint spec) - see CpfLoanApplicationService.findAll()'s own javadoc for why the queue table/metric cards need this beyond /pending and /employee/{id}. */
    @GetMapping("/all")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW')")
    public Page<CpfLoanApplicationResponse> all(@RequestParam(required = false) CpfLoanApplicationStatus status, Pageable pageable) {
        return cpfLoanApplicationService.findAll(status, pageable);
    }

    // SEC-010 (docs/security/RBAC_MIGRATION_REPORT.md): sanction/disburse/reject/settle-cash are the
    // CPF financial checker-only approval actions SEC-003's requireDifferentFromApplicant() enforces
    // maker!=checker on - narrowed off the class-level SUPER_ADMIN grant so the legacy god-role cannot
    // provide an authorization path around that same boundary. FINANCE_ADMIN/CPF_ADMIN (the class-level's
    // functional roles) are unaffected.
    @PutMapping("/{id}/sanction")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_SANCTION')")
    public CpfLoanApplicationResponse sanction(@PathVariable Long id, @Valid @RequestBody CpfLoanSanctionRequest request,
                                                 Authentication authentication) {
        Long approvingOfficerId = SecurityUtils.currentEmployeeId(authentication);
        return cpfLoanApplicationService.sanctionLoan(id, request, approvingOfficerId);
    }

    @PutMapping("/{id}/disburse")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_DISBURSE')")
    public CpfLoanApplicationResponse disburse(@PathVariable Long id, Authentication authentication) {
        Long disburseOfficerId = SecurityUtils.currentEmployeeId(authentication);
        return cpfLoanApplicationService.disburseLoan(id, disburseOfficerId);
    }

    @PutMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_REJECT')")
    public CpfLoanApplicationResponse reject(@PathVariable Long id, @Valid @RequestBody RejectRemarksRequest request,
                                               Authentication authentication) {
        Long rejectingOfficerId = SecurityUtils.currentEmployeeId(authentication);
        return cpfLoanApplicationService.rejectLoan(id, request.remarks(), rejectingOfficerId);
    }

    @GetMapping("/{id}/recovery-history")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW') or @cpfLoanSec.isSelfLoan(authentication, #id)")
    public List<CpfLoanRecoveryHistoryEntryResponse> recoveryHistory(@PathVariable Long id) {
        return cpfLoanApplicationService.findRecoveryHistory(id);
    }

    /** Merged Loans & Advances dashboard (section 5 verification) - a REMAINING-installment projection
     * built from this loan's own live state, not a generic EMI recalculation. See
     * CpfLoanApplicationService.projectRemainingSchedule's own javadoc for the exact rule and its one
     * stated assumption. Self-accessible, mirroring recovery-history above. */
    @GetMapping("/{id}/projected-schedule")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW') or @cpfLoanSec.isSelfLoan(authentication, #id)")
    public CpfLoanProjectedScheduleResponse projectedSchedule(@PathVariable Long id) {
        return cpfLoanApplicationService.projectRemainingSchedule(id);
    }

    /** CPF Trust Reports & Registers - the Settlement Register's org-wide feed (every direct cash/instrument settlement across every loan). */
    @GetMapping("/settlements/all")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW')")
    public Page<CpfLoanSettlementResponse> allSettlements(Pageable pageable) {
        return cpfLoanSettlementService.findAllSettlements(pageable);
    }

    @GetMapping("/{id}/settlement-quote")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_VIEW')")
    public CpfLoanSettlementQuoteResponse settlementQuote(@PathVariable Long id) {
        return cpfLoanSettlementService.calculateEarlySettlementQuote(id);
    }

    @PostMapping("/{id}/settle-cash")
    @PreAuthorize("@rbac.hasPermission(authentication, 'CPF_SETTLEMENT_APPROVE')")
    public CpfLoanSettlementResponse settleCash(@PathVariable Long id, @Valid @RequestBody CpfLoanSettlementRequest request,
                                                  Authentication authentication) {
        Long receivedByOfficerId = SecurityUtils.currentEmployeeId(authentication);
        return cpfLoanSettlementService.processCashSettlement(id, request, receivedByOfficerId);
    }
}
