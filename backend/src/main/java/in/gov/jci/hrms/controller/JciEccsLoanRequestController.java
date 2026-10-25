package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.JciEccsLoanPreviewResponse;
import in.gov.jci.hrms.dto.JciEccsLoanRequestApprovalRequest;
import in.gov.jci.hrms.dto.JciEccsLoanRequestResponse;
import in.gov.jci.hrms.dto.JciEccsNewLoanRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsRestructureRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsTopUpRequestSubmission;
import in.gov.jci.hrms.dto.PersonnelChangeReviewRequest;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.JciEccsLoanRequestStatus;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.JciEccsLoanRequestService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

/**
 * Employee self-service JCIECCS loan/restructure/top-up requests, plus the admin approval queue - the
 * merged "Loans & Advances" dashboard's JCIECCS half of Check Eligibility &amp; Apply / My Applications.
 * Submission/preview/mine/withdraw always resolve the caller's own employeeId from the authentication
 * (never a client-supplied id - spec section 6's "derive employee identity from authentication on the
 * server").
 *
 * <p>approve/reject require JCIECCS_APPROVE (or the legacy COOP_ADMIN role) - the checker-tier permission
 * V94 grants to JCIECCS_ADMIN, deliberately NOT JCIECCS_PREPARE (V94: "Prepare/initiate... (maker)",
 * held by JCIECCS_MAKER alone). This is narrower than the authority the pre-existing, single-step
 * createLoan/restructure/topUp endpoints require directly (JCIECCS_PREPARE or SUPER_ADMIN/FINANCE_ADMIN) -
 * that is an established, unrelated design predating this review queue (no separate sanction/disburse
 * step exists for a direct admin submission either, per JciEccsLoanService's own javadoc) and is left
 * unchanged here, but it means a maker who could call those endpoints directly still cannot approve a
 * *request* someone else submitted through this queue. EMPLOYEE never holds JCIECCS_APPROVE or COOP_ADMIN,
 * so an applicant can never approve their own submission through role alone - and
 * JciEccsLoanRequestService.approve/reject additionally reject a reviewer who is the request's own
 * submitter even if they independently hold JCIECCS_APPROVE (self-review bypass via an administrative
 * role on your own request).
 */
@RestController
@RequestMapping("/api/jcieccs/loan-requests")
public class JciEccsLoanRequestController {

    private final JciEccsLoanRequestService service;

    public JciEccsLoanRequestController(JciEccsLoanRequestService service) {
        this.service = service;
    }

    // ---------------------------------------------------------------- employee self-service

    @PostMapping("/new-loan")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public ResponseEntity<JciEccsLoanRequestResponse> submitNewLoan(@Valid @RequestBody JciEccsNewLoanRequestSubmission submission,
                                                                      Authentication authentication) {
        JciEccsLoanRequestResponse created = service.submitNewLoan(SecurityUtils.currentEmployeeId(authentication), submission);
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/api/jcieccs/loan-requests/" + created.id())).body(created);
    }

    @PostMapping("/restructure")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public ResponseEntity<JciEccsLoanRequestResponse> submitRestructure(@Valid @RequestBody JciEccsRestructureRequestSubmission submission,
                                                                          Authentication authentication) {
        JciEccsLoanRequestResponse created = service.submitRestructure(SecurityUtils.currentEmployeeId(authentication), submission);
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/api/jcieccs/loan-requests/" + created.id())).body(created);
    }

    @PostMapping("/topup")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public ResponseEntity<JciEccsLoanRequestResponse> submitTopUp(@Valid @RequestBody JciEccsTopUpRequestSubmission submission,
                                                                    Authentication authentication) {
        JciEccsLoanRequestResponse created = service.submitTopUp(SecurityUtils.currentEmployeeId(authentication), submission);
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/api/jcieccs/loan-requests/" + created.id())).body(created);
    }

    @GetMapping("/mine")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public List<JciEccsLoanRequestResponse> mine(Authentication authentication) {
        return service.listByEmployee(SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/withdraw")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public JciEccsLoanRequestResponse withdraw(@PathVariable Long id, @RequestParam(required = false) Long expectedVersion,
                                                 Authentication authentication) {
        return service.withdraw(id, SecurityUtils.currentEmployeeId(authentication), expectedVersion);
    }

    // ---------------------------------------------------------------- preview (read-only, no persistence)

    @GetMapping("/preview/new-loan")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public JciEccsLoanPreviewResponse previewNewLoan(@RequestParam JciEccsLoanProductCode productCode,
                                                       @RequestParam(required = false) BigDecimal requestedAmount,
                                                       @RequestParam(required = false) Integer requestedTenureMonths,
                                                       Authentication authentication) {
        return service.previewNewLoan(SecurityUtils.currentEmployeeId(authentication), productCode, requestedAmount, requestedTenureMonths);
    }

    @GetMapping("/preview/restructure")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public JciEccsLoanPreviewResponse previewRestructure(@RequestParam Long loanId,
                                                           @RequestParam(required = false) Integer requestedTenureMonths,
                                                           Authentication authentication) {
        return service.previewRestructure(SecurityUtils.currentEmployeeId(authentication), loanId, requestedTenureMonths);
    }

    @GetMapping("/preview/topup")
    @PreAuthorize("@employeeSelfService.isEmployee(authentication)")
    public JciEccsLoanPreviewResponse previewTopUp(@RequestParam Long loanId, @RequestParam(required = false) BigDecimal topUpAmount,
                                                     @RequestParam(required = false) Integer requestedTenureMonths,
                                                     Authentication authentication) {
        return service.previewTopUp(SecurityUtils.currentEmployeeId(authentication), loanId, topUpAmount, requestedTenureMonths);
    }

    // ---------------------------------------------------------------- admin review queue

    @GetMapping
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_VIEW')")
    public List<JciEccsLoanRequestResponse> search(@RequestParam(required = false) JciEccsLoanRequestStatus status) {
        return service.search(status);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_VIEW') "
            + "or @jciEccsSec.isSelfRequest(authentication, #id)")
    public JciEccsLoanRequestResponse get(@PathVariable Long id) {
        return service.getById(id);
    }

    // Checker-tier only (V94: JCIECCS_PREPARE is explicitly maker/"prepare-initiate" - JCIECCS_MAKER holds
    // it and nothing else; JCIECCS_APPROVE is the checker permission JCIECCS_ADMIN holds). Approving one of
    // these requests is a review/checker action, even though the direct createLoan/restructure/topUp
    // endpoints below are themselves prepare-gated (that single-step design predates this review queue and
    // is unchanged here) - a JCIECCS_MAKER (prepare-only) must not be able to approve what someone else
    // submitted. COOP_ADMIN (not SUPER_ADMIN/FINANCE_ADMIN) is kept as the legacy checker-role fallback,
    // mirroring JciEccsMemberController.changeStatus's own identical convention for a checker-tier action.
    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('COOP_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_APPROVE')")
    public JciEccsLoanRequestResponse approve(@PathVariable Long id, @Valid @RequestBody JciEccsLoanRequestApprovalRequest request,
                                                Authentication authentication) {
        Long reviewerId = SecurityUtils.currentEmployeeId(authentication);
        String reviewerUsername = SecurityUtils.currentUsername(authentication);
        return service.approve(id, reviewerId, reviewerUsername != null ? reviewerUsername : "system", request);
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('COOP_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_APPROVE')")
    public JciEccsLoanRequestResponse reject(@PathVariable Long id, @Valid @RequestBody PersonnelChangeReviewRequest request,
                                               Authentication authentication) {
        return service.reject(id, SecurityUtils.currentEmployeeId(authentication), request.remarks(), request.expectedVersion());
    }
}
