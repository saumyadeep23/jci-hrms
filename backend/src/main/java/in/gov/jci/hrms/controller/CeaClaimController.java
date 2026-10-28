package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.CeaClaimActionResponse;
import in.gov.jci.hrms.dto.CeaClaimBillPassRequest;
import in.gov.jci.hrms.dto.CeaClaimDashboardResponse;
import in.gov.jci.hrms.dto.CeaClaimDocumentResponse;
import in.gov.jci.hrms.dto.CeaClaimRegisterResponse;
import in.gov.jci.hrms.dto.CeaClaimRejectRequest;
import in.gov.jci.hrms.dto.CeaClaimResponse;
import in.gov.jci.hrms.dto.CeaClaimSubmitRequest;
import in.gov.jci.hrms.dto.CeaClaimVerifyRequest;
import in.gov.jci.hrms.dto.CeaEligibilityItemResponse;
import in.gov.jci.hrms.dto.CeaProvisionalAdmissibilityResponse;
import in.gov.jci.hrms.entity.CeaClaimStatus;
import in.gov.jci.hrms.entity.CeaClaimType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.CeaClaimService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import in.gov.jci.hrms.security.ClaimAuthorization;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * CEA/Hostel Subsidy claim lifecycle: employee self-service submit -&gt; HR verify -&gt; Finance
 * sanction, then PayrollBatchComputationService picks up BILL_PASSED claims on its own next run
 * (see CeaClaimService's own javadoc). Paths mirror LeaveEncashmentController's real, established
 * self-service/admin split (`/api/v1/self-service/...` + `/api/v1/admin/...`).
 *
 * <p>V265: permission-based {@code @rbac.hasPermission(...)} checks replace the former
 * {@code hasRole('FINANCE_ADMIN')}/{@code hasRole('HR_ADMIN')} gates - FINANCE_ADMIN was never a
 * seeded role, so Finance bill-passing was effectively unreachable in production before this.
 */
@RestController
public class CeaClaimController {

    private final ClaimAuthorization claimAuthorization;

    private static final String SUBMIT = "@rbac.hasPermission(authentication, '" + RbacPermission.CEA_CLAIM_SUBMIT + "')";
    private static final String SELF_VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.CEA_CLAIM_VIEW + "')";
    private static final String HR_VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.CEA_HR_VIEW + "')";
    private static final String FINANCE_VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.CEA_FINANCE_VIEW + "')";
    private static final String REGISTER_VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.CEA_REGISTER_VIEW + "')";
    private static final String ANY_ADMIN_VIEW = HR_VIEW + " or " + FINANCE_VIEW + " or " + REGISTER_VIEW;

    private final CeaClaimService ceaClaimService;

    public CeaClaimController(CeaClaimService ceaClaimService, ClaimAuthorization claimAuthorization) {
        this.claimAuthorization = claimAuthorization;
        this.ceaClaimService = ceaClaimService;
    }

    // ---- Employee self-service ----

    @PostMapping(value = "/api/v1/self-service/cea-claims", consumes = "multipart/form-data")
    @PreAuthorize(SUBMIT)
    public ResponseEntity<CeaClaimResponse> submitClaim(
            @RequestPart("request") @Valid CeaClaimSubmitRequest request,
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam("documentTypes") List<String> documentTypes,
            Authentication authentication) {
        Long employeeId = requireCurrentEmployeeId(authentication);
        return ResponseEntity.status(HttpStatus.CREATED).body(ceaClaimService.submitClaim(employeeId, request, files, documentTypes));
    }

    @GetMapping("/api/v1/self-service/cea-claims/my-claims")
    @PreAuthorize(SELF_VIEW)
    public List<CeaClaimResponse> myClaims(Authentication authentication) {
        return ceaClaimService.listByEmployee(requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/api/v1/self-service/cea-claims/dashboard")
    @PreAuthorize(SELF_VIEW)
    public CeaClaimDashboardResponse myDashboard(Authentication authentication) {
        return ceaClaimService.dashboardForEmployee(requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/api/v1/self-service/cea-claims/eligibility")
    @PreAuthorize(SELF_VIEW)
    public List<CeaEligibilityItemResponse> myEligibility(@RequestParam String academicYear, Authentication authentication) {
        return ceaClaimService.eligibility(requireCurrentEmployeeId(authentication), academicYear);
    }

    @GetMapping("/api/v1/self-service/cea-claims/provisional-admissibility")
    @PreAuthorize(SELF_VIEW)
    public CeaProvisionalAdmissibilityResponse myProvisionalAdmissibility(
            @RequestParam Long dependentId, @RequestParam CeaClaimType claimType,
            @RequestParam LocalDate periodFrom, @RequestParam LocalDate periodTo,
            @RequestParam BigDecimal claimedAmount, Authentication authentication) {
        return ceaClaimService.provisionalAdmissibility(requireCurrentEmployeeId(authentication), dependentId, claimType, periodFrom, periodTo, claimedAmount);
    }

    @GetMapping("/api/v1/self-service/cea-claims/{id}")
    @PreAuthorize(SELF_VIEW)
    public CeaClaimResponse myClaim(@PathVariable Long id, Authentication authentication) {
        return ceaClaimService.getOwnedById(id, requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/api/v1/self-service/cea-claims/{id}/history")
    @PreAuthorize(SELF_VIEW)
    public List<CeaClaimActionResponse> myClaimHistory(@PathVariable Long id, Authentication authentication) {
        return ceaClaimService.historyOwned(id, requireCurrentEmployeeId(authentication));
    }

    @GetMapping("/api/v1/self-service/cea-claims/{id}/documents/{documentId}/download")
    @PreAuthorize(SELF_VIEW)
    public ResponseEntity<byte[]> downloadMyDocument(@PathVariable Long id, @PathVariable Long documentId, Authentication authentication) {
        return documentDownloadResponse(ceaClaimService.documentMetadata(id, documentId),
                ceaClaimService.downloadDocumentOwned(id, documentId, requireCurrentEmployeeId(authentication)));
    }

    // ---- HR gate ----

    @GetMapping("/api/v1/admin/cea-claims/pending-verification")
    @PreAuthorize(HR_VIEW)
    public List<CeaClaimResponse> pendingVerification() {
        return ceaClaimService.pendingVerification(claimAuthorization.ceaScope(SecurityContextHolder.getContext().getAuthentication(), "CEA_HR_VIEW"));
    }

    @PutMapping("/api/v1/admin/cea-claims/{id}/verify")
    @PreAuthorize("@claimAuthorization.ceaAction(authentication, #id, 'CEA_HR_VERIFY')")
    public CeaClaimResponse verify(@PathVariable Long id, @Valid @RequestBody CeaClaimVerifyRequest request, Authentication authentication) {
        return ceaClaimService.verifyClaim(id, requireCurrentEmployeeId(authentication), request);
    }

    // ---- Finance gate ----

    @GetMapping("/api/v1/admin/cea-claims/pending-bill-passing")
    @PreAuthorize(FINANCE_VIEW)
    public List<CeaClaimResponse> pendingBillPassing() {
        return ceaClaimService.pendingBillPassing(claimAuthorization.ceaScope(SecurityContextHolder.getContext().getAuthentication(), "CEA_FINANCE_VIEW"));
    }

    @PutMapping("/api/v1/admin/cea-claims/{id}/pass-bill")
    @PreAuthorize("@claimAuthorization.ceaAction(authentication, #id, 'CEA_FINANCE_SANCTION')")
    public CeaClaimResponse passBill(@PathVariable Long id, @Valid @RequestBody CeaClaimBillPassRequest request, Authentication authentication) {
        return ceaClaimService.passBill(id, requireCurrentEmployeeId(authentication), request);
    }

    // ---- Either gate ----

    /** Either gate (HR at SUBMITTED, Finance at VERIFIED) may reject - CeaClaimService.rejectClaim() itself enforces which statuses are actually rejectable. */
    @PutMapping("/api/v1/admin/cea-claims/{id}/reject")
    @PreAuthorize("@claimAuthorization.ceaReject(authentication, #id)")
    public CeaClaimResponse reject(@PathVariable Long id, @Valid @RequestBody CeaClaimRejectRequest request, Authentication authentication) {
        return ceaClaimService.rejectClaim(id, requireCurrentEmployeeId(authentication), request.reason());
    }

    // ---- Shared read surfaces: HR Verification / Finance Sanction / Claim Log & Trail / Claim Register / Dashboard ----

    @GetMapping("/api/v1/admin/cea-claims")
    @PreAuthorize(ANY_ADMIN_VIEW)
    public List<CeaClaimResponse> listAll() {
        return ceaClaimService.listAll(claimAuthorization.ceaScope(SecurityContextHolder.getContext().getAuthentication(), ClaimAuthorization.CEA_REVIEW));
    }

    @GetMapping("/api/v1/admin/cea-claims/{id}")
    @PreAuthorize("@claimAuthorization.ceaRead(authentication, #id)")
    public CeaClaimResponse getById(@PathVariable Long id) {
        return ceaClaimService.getById(id);
    }

    @GetMapping("/api/v1/admin/cea-claims/{id}/history")
    @PreAuthorize("@claimAuthorization.ceaRead(authentication, #id)")
    public List<CeaClaimActionResponse> history(@PathVariable Long id) {
        return ceaClaimService.history(id);
    }

    @GetMapping("/api/v1/admin/cea-claims/{id}/documents/{documentId}/download")
    @PreAuthorize("@claimAuthorization.ceaRead(authentication, #id)")
    public ResponseEntity<byte[]> downloadDocumentAsReviewer(@PathVariable Long id, @PathVariable Long documentId) {
        return documentDownloadResponse(ceaClaimService.documentMetadata(id, documentId), ceaClaimService.downloadDocumentAsReviewer(id, documentId));
    }

    @GetMapping("/api/v1/admin/cea-claims/dashboard")
    @PreAuthorize(ANY_ADMIN_VIEW)
    public CeaClaimDashboardResponse dashboard() {
        return ceaClaimService.dashboard(claimAuthorization.ceaScope(SecurityContextHolder.getContext().getAuthentication(), ClaimAuthorization.CEA_REVIEW));
    }

    @GetMapping("/api/v1/admin/cea-claims/register")
    @PreAuthorize(REGISTER_VIEW)
    public CeaClaimRegisterResponse register(
            @RequestParam(required = false) String academicYear,
            @RequestParam(required = false) Long regionalOfficeId,
            @RequestParam(required = false) CeaClaimStatus status,
            @RequestParam(required = false) String search) {
        return ceaClaimService.register(academicYear, regionalOfficeId, status, search, claimAuthorization.ceaScope(SecurityContextHolder.getContext().getAuthentication(), "CEA_REGISTER_VIEW"));
    }

    private ResponseEntity<byte[]> documentDownloadResponse(CeaClaimDocumentResponse meta, byte[] content) {
        String mimeType = meta.mimeType() != null ? meta.mimeType() : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + sanitize(meta.originalFilename()) + "\"")
                .contentType(MediaType.parseMediaType(mimeType))
                .body(content);
    }

    private String sanitize(String filename) {
        return filename == null ? "document" : filename.replaceAll("[\"\\r\\n]", "_");
    }

    private Long requireCurrentEmployeeId(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) {
            throw new BusinessRuleViolationException("Your token has no employee_id claim - cannot resolve whose CEA claim this is");
        }
        return employeeId;
    }
}
