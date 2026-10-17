package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.PimsDataVerificationDtos.*;
import in.gov.jci.hrms.entity.PimsVerificationDomain;
import in.gov.jci.hrms.entity.PimsVerificationState;
import in.gov.jci.hrms.service.PimsDataVerificationService;
import in.gov.jci.hrms.service.PimsFieldGovernanceCatalogue;
import in.gov.jci.hrms.service.PimsVerificationDashboardService;
import in.gov.jci.hrms.service.PimsVerificationDashboardService.WorklistFilter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * PIMS P6 Data Verification workspace. The annotations here are only a coarse any-scope gate; every service call re-checks the
 * authenticated actor, the DB-backed permission and the personnel scope over the subject employee (BOLA/IDOR). The request bodies
 * never carry verifier, timestamp, lock owner or authority - those come from the token.
 */
@RestController
@RequestMapping("/api/v1/pims")
public class PimsDataVerificationController {

    private static final String VIEW = "@rbac.hasPermission(authentication, 'PIMS_DATA_VERIFY_VIEW')";
    private static final String PREPARE = "@rbac.hasPermission(authentication, 'PIMS_DATA_VERIFY_PREPARE')";
    private static final String LOCK = "@rbac.hasPermission(authentication, 'PIMS_DATA_VERIFY_LOCK')";
    private static final String CONFIG = "@rbac.hasPermission(authentication, 'PIMS_DATA_VERIFY_CONFIG')";

    private final PimsDataVerificationService service;
    private final PimsVerificationDashboardService dashboard;

    public PimsDataVerificationController(PimsDataVerificationService service, PimsVerificationDashboardService dashboard) {
        this.service = service;
        this.dashboard = dashboard;
    }

    // ---- HR workspace ------------------------------------------------------------------------------------------------

    @GetMapping("/data-verification/dashboard")
    @PreAuthorize(VIEW)
    public DashboardView dashboard(Authentication authentication) {
        return dashboard.dashboard(authentication);
    }

    @GetMapping("/data-verification/worklist")
    @PreAuthorize(VIEW)
    public WorklistPage worklist(@RequestParam(required = false) String q, @RequestParam(required = false) Long officeId,
                                 @RequestParam(required = false) PimsVerificationDomain domain, @RequestParam(required = false) PimsVerificationState state,
                                 @RequestParam(required = false) String exceptionState, @RequestParam(required = false) Integer minAgeingDays,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size, Authentication authentication) {
        return dashboard.worklist(authentication, new WorklistFilter(q, officeId, domain, state, exceptionState, minAgeingDays), page, size);
    }

    @GetMapping("/data-verification/employees/{employeeId}")
    @PreAuthorize(VIEW)
    public EmployeeVerificationView employee(@PathVariable Long employeeId, Authentication authentication) {
        return service.view(authentication, employeeId);
    }

    @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/start")
    @PreAuthorize(PREPARE)
    public DomainView start(@PathVariable Long employeeId, @PathVariable PimsVerificationDomain domain, Authentication authentication) {
        return service.start(authentication, employeeId, domain);
    }

    @PutMapping("/data-verification/employees/{employeeId}/domains/{domain}/draft")
    @PreAuthorize(PREPARE)
    public DomainView saveDraft(@PathVariable Long employeeId, @PathVariable PimsVerificationDomain domain, @Valid @RequestBody DraftRequest request, Authentication authentication) {
        return service.saveDraft(authentication, employeeId, domain, request);
    }

    @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/evidence")
    @PreAuthorize(PREPARE)
    public DomainView linkEvidence(@PathVariable Long employeeId, @PathVariable PimsVerificationDomain domain, @Valid @RequestBody LinkEvidenceRequest request, Authentication authentication) {
        return service.linkEvidence(authentication, employeeId, domain, request);
    }

    @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/evidence/{linkId}/unlink")
    @PreAuthorize(PREPARE)
    public DomainView unlinkEvidence(@PathVariable Long employeeId, @PathVariable PimsVerificationDomain domain, @PathVariable Long linkId,
                                     @Valid @RequestBody VersionRequest request, Authentication authentication) {
        return service.unlinkEvidence(authentication, employeeId, domain, linkId, request);
    }

    @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/verify")
    @PreAuthorize(LOCK)
    public DomainView verify(@PathVariable Long employeeId, @PathVariable PimsVerificationDomain domain, @Valid @RequestBody VerifyRequest request, Authentication authentication) {
        return service.verifyAndLock(authentication, employeeId, domain, request);
    }

    @PostMapping("/data-verification/employees/{employeeId}/domains/{domain}/issues")
    @PreAuthorize(PREPARE)
    @ResponseStatus(HttpStatus.CREATED)
    public IssueView raiseIssue(@PathVariable Long employeeId, @PathVariable PimsVerificationDomain domain, @Valid @RequestBody RaiseIssueRequest request, Authentication authentication) {
        return service.raiseIssue(authentication, employeeId, domain, request);
    }

    @PostMapping("/data-verification/employees/{employeeId}/issues/{issueId}/resolve")
    @PreAuthorize(PREPARE)
    public IssueView resolveIssue(@PathVariable Long employeeId, @PathVariable Long issueId, @Valid @RequestBody ResolveIssueRequest request, Authentication authentication) {
        return service.resolveIssue(authentication, employeeId, issueId, request);
    }

    @GetMapping("/data-verification/configuration")
    @PreAuthorize(VIEW)
    public List<DomainConfigView> configuration(Authentication authentication) {
        return service.configuration(authentication);
    }

    @PutMapping("/data-verification/configuration/{domain}")
    @PreAuthorize(CONFIG)
    public DomainConfigView updateConfiguration(@PathVariable PimsVerificationDomain domain, @Valid @RequestBody DomainConfigRequest request, Authentication authentication) {
        return service.updateConfiguration(authentication, domain, request);
    }

    // ---- governance routes (read-only reference, any authenticated user) ---------------------------------------------

    @GetMapping("/governance/routes")
    public GovernanceMatrixView governanceMatrix() {
        return new GovernanceMatrixView(PimsFieldGovernanceCatalogue.MATRIX_STATUS, PimsFieldGovernanceCatalogue.all().stream()
                .map(r -> new GovernedFieldView(r.fieldCode(), r.domain(), r.label(), r.route(), r.implemented(), r.serviceSignificant(), r.owner())).toList());
    }

    // ---- employee self-service: REPORT_DISCREPANCY -------------------------------------------------------------------

    @PostMapping("/ess/discrepancies")
    @ResponseStatus(HttpStatus.CREATED)
    public IssueView reportDiscrepancy(@Valid @RequestBody DiscrepancyRequest request, Authentication authentication) {
        return service.reportDiscrepancy(authentication, request);
    }

    @GetMapping("/ess/discrepancies")
    public List<IssueView> myDiscrepancies(Authentication authentication) {
        return service.myDiscrepancies(authentication);
    }
}
