package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.JciEccsMonthlyDemandPreviewResponse;
import in.gov.jci.hrms.dto.JciEccsMonthlyDemandRequest;
import in.gov.jci.hrms.dto.JciEccsMonthlyDemandListResponse;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.JciEccsCollectionSnapshotService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Pre-payroll JCIECCS demand workflow: review member/head-wise values, then lock one demand per salary month. */
@RestController
@Validated
@RequestMapping("/api/jcieccs/payroll/demands")
@PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN')")
public class JciEccsMonthlyDemandController {
    private final JciEccsCollectionSnapshotService snapshotService;

    public JciEccsMonthlyDemandController(JciEccsCollectionSnapshotService snapshotService) {
        this.snapshotService = snapshotService;
    }

    @GetMapping("/preview")
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_VIEW')")
    public JciEccsMonthlyDemandPreviewResponse preview(@RequestParam @Min(2000) int salaryYear,
                                                        @RequestParam @Min(1) @Max(12) int salaryMonth) {
        return snapshotService.previewMonthlyDemand(salaryYear, salaryMonth);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_VIEW')")
    public List<JciEccsMonthlyDemandListResponse> list(@RequestParam(required = false) String financialYear,
                                                        @RequestParam(required = false) @Min(2000) Integer salaryYear,
                                                        @RequestParam(required = false) @Min(1) @Max(12) Integer salaryMonth) {
        return snapshotService.listMonthlyDemands(financialYear, salaryYear, salaryMonth);
    }

    @GetMapping("/{demandId}")
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_VIEW')")
    public JciEccsMonthlyDemandPreviewResponse details(@PathVariable Long demandId) {
        return snapshotService.getMonthlyDemand(demandId);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_PREPARE')")
    public JciEccsMonthlyDemandPreviewResponse submit(@Valid @RequestBody JciEccsMonthlyDemandRequest request,
                                                       Authentication authentication) {
        return snapshotService.submitMonthlyDemand(request.salaryYear(), request.salaryMonth(),
                SecurityUtils.currentEmployeeId(authentication));
    }

    @DeleteMapping("/{demandId}")
    @PreAuthorize("hasAnyRole('COOP_ADMIN', 'FINANCE_ADMIN', 'SUPER_ADMIN') or @rbac.hasPermission(authentication, 'JCIECCS_PREPARE')")
    public void withdraw(@PathVariable Long demandId, Authentication authentication) {
        snapshotService.withdrawMonthlyDemand(demandId, SecurityUtils.currentEmployeeId(authentication));
    }
}
