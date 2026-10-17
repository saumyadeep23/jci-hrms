package in.gov.jci.hrms.controller;
import in.gov.jci.hrms.dto.EsbHrWorkspaceDtos.*;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.EsbHrWorkspaceService;
import in.gov.jci.hrms.service.EsbLegacyDigitisationService;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
@RestController @RequestMapping("/api/v1/esb/hr") @PreAuthorize("hasAnyRole('HR_PERS_MAKER', 'HR_PERS_CHECKER', 'HR_PERS_ADMIN', 'HR_MAKER_PERS', 'HR_ADMIN_PERS', 'HR_ADMIN')")
public class EsbHrWorkspaceController {
 private final EsbHrWorkspaceService workspace; private final EsbLegacyDigitisationService legacy;
 public EsbHrWorkspaceController(EsbHrWorkspaceService workspace, EsbLegacyDigitisationService legacy){this.workspace=workspace;this.legacy=legacy;}
 @GetMapping("/workspace/summary/{employeeCode}") public EmployeeSummary summary(@PathVariable String employeeCode){return workspace.getEmployeeSummary(employeeCode);}
 @GetMapping("/workbench/approvals") public List<ApprovalItem> approvals(Authentication auth){return workspace.getApprovalQueue(SecurityUtils.currentUsername(auth));}
 @PostMapping("/workbench/approvals/{id}/approve") public void approve(@PathVariable Long id, Authentication auth){legacy.approveLegacyDraft(id,SecurityUtils.currentUsername(auth));}
 @PostMapping("/workbench/approvals/{id}/return") public void returnForCorrection(@PathVariable Long id,@RequestBody ReturnRequest request,Authentication auth){legacy.returnLegacyDraft(id,SecurityUtils.currentUsername(auth),request.reason());}
 @GetMapping("/workbench/reconciliation") public List<ReconciliationItem> reconciliation(@RequestParam(required=false) String issueType,@RequestParam(required=false) String status){return workspace.getReconciliationQueue(issueType,status);}
 @PostMapping("/workbench/reconciliation/{id}/resolve") public void resolve(@PathVariable Long id,@RequestBody ResolveRequest request,Authentication auth){workspace.resolveReconciliationItem(id,request.resolutionNotes(),SecurityUtils.currentUsername(auth));}
 public record ResolveRequest(@NotBlank String resolutionNotes){}
 public record ReturnRequest(@NotBlank String reason){}
}
