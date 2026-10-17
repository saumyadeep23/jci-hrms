package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.service.RpCaseService;
import in.gov.jci.hrms.service.RpPostDriftService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.List;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/post-management/rp-cases")
public class RpCaseController {
    private final RpCaseService service;
    private final RpPostDriftService driftService;
    public RpCaseController(RpCaseService service, RpPostDriftService driftService) { this.service=service; this.driftService=driftService; }
    @PostMapping @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_CREATE')")
    public RpCaseResponse create(@Valid @RequestBody RpCaseCreateRequest r, Authentication a) { return service.create(r, a.getName()); }
    @PostMapping("/{id}/freeze") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_CREATE')")
    public Map<String,Object> freeze(@PathVariable UUID id) { return Map.of("vacancySnapshotCount", service.freeze(id)); }
    @PostMapping("/{id}/enlist-candidates") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_CREATE')")
    public List<RpZoneCandidateDTO> enlistCandidates(@PathVariable UUID id) { return service.enlistCandidates(id); }
    @PostMapping("/{id}/proceedings") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_RECORD')")
    public RpCaseResponse proceedings(@PathVariable UUID id, @RequestBody Map<String,String> r, Authentication a) { return service.recordProceedings(id, a.getName(), r.get("reference"), r.get("remarks")); }
    @PostMapping("/{id}/scores") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_RECORD')")
    public Object scores(@PathVariable UUID id, @Valid @RequestBody RpScoreRecordRequestDTO request, Authentication a) { return service.recordScores(id, request, a.getName()); }
    @PostMapping("/{id}/approve-panel") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_APPROVE')")
    public RpCaseResponse approvePanel(@PathVariable UUID id, @Valid @RequestBody RpPanelApprovalRequestDTO request, Authentication a) { return service.approvePanel(id, request, a.getName()); }
    @PostMapping("/{id}/approve") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_APPROVE')")
    public RpCaseResponse approve(@PathVariable UUID id, Authentication a) { return service.approve(id, a.getName()); }
    @GetMapping("/{id}") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_VIEW')")
    public RpCaseResponse get(@PathVariable UUID id) { return service.get(id); }
    /** Read-only warning for Release 09: no seat is allocated or changed here. */
    @GetMapping("/{id}/drift-report") @PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_RP_CASE_VIEW')")
    public List<RpPostDriftService.Drift> drift(@PathVariable UUID id) { return driftService.detect(id); }
}
