package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimActionResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionWorkspaceItem;
import in.gov.jci.hrms.dto.MedicalClaimFinanceDetailResponse;
import in.gov.jci.hrms.dto.MedicalClaimReasonRequest;
import in.gov.jci.hrms.dto.MedicalClaimSanctionRequest;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MedicalClaimBillSectionService;
import in.gov.jci.hrms.service.MedicalClaimFinanceService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import in.gov.jci.hrms.security.ClaimAuthorization;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

/** MED-6: Finance Examination, Sanction &amp; TDS workspace. */
@RestController
@RequestMapping("/api/v1/medical-claims/finance")
public class MedicalClaimFinanceController {

    private final ClaimAuthorization claimAuthorization;

    private static final String VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_CLAIM_FINANCE_VIEW + "')";

    private final MedicalClaimFinanceService financeService;
    private final MedicalClaimBillSectionService billSectionService;

    public MedicalClaimFinanceController(MedicalClaimFinanceService financeService, MedicalClaimBillSectionService billSectionService, ClaimAuthorization claimAuthorization) {
        this.claimAuthorization = claimAuthorization;
        this.financeService = financeService;
        this.billSectionService = billSectionService;
    }

    @GetMapping("/claims")
    @PreAuthorize(VIEW)
    public List<MedicalClaimBillSectionWorkspaceItem> listWorkspace() {
        return financeService.listWorkspace(claimAuthorization.medicalScope(SecurityContextHolder.getContext().getAuthentication(), "MEDICAL_CLAIM_FINANCE_VIEW"));
    }

    @GetMapping("/claims/{id}")
    @PreAuthorize("@claimAuthorization.medical(authentication, #id, 'MEDICAL_CLAIM_FINANCE_VIEW')")
    public MedicalClaimFinanceDetailResponse getDetail(@PathVariable Long id) {
        return financeService.getDetail(id);
    }

    @GetMapping("/claims/{id}/history")
    @PreAuthorize("@claimAuthorization.medical(authentication, #id, 'MEDICAL_CLAIM_FINANCE_VIEW')")
    public List<MedicalClaimActionResponse> history(@PathVariable Long id) {
        return billSectionService.history(id);
    }

    @PostMapping("/claims/{id}/examination")
    @PreAuthorize("@claimAuthorization.medicalAction(authentication, #id, 'MEDICAL_CLAIM_FINANCE_EXAMINE')")
    public MedicalClaimFinanceDetailResponse examine(@PathVariable Long id,
            @RequestBody(required = false) MedicalClaimReasonRequest req, Authentication auth) {
        return financeService.examine(id, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.reason());
    }

    @PostMapping("/claims/{id}/return-to-bill-section")
    @PreAuthorize("@claimAuthorization.medicalAction(authentication, #id, 'MEDICAL_CLAIM_FINANCE_DECIDE')")
    public MedicalClaimFinanceDetailResponse returnToBillSection(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return financeService.returnToBillSection(id, SecurityUtils.currentEmployeeId(auth), req.reason());
    }

    @PostMapping("/claims/{id}/sanction")
    @PreAuthorize("@claimAuthorization.medicalAction(authentication, #id, 'MEDICAL_CLAIM_FINANCE_DECIDE')")
    public MedicalClaimFinanceDetailResponse sanction(@PathVariable Long id,
            @Valid @RequestBody MedicalClaimSanctionRequest req, Authentication auth) {
        return financeService.sanction(id, SecurityUtils.currentEmployeeId(auth), req.grossSanctionedAmount(),
                req.tdsAmount(), req.advanceAdjustmentAmount(), req.remarks());
    }

    @PostMapping("/claims/{id}/reject")
    @PreAuthorize("@claimAuthorization.medicalAction(authentication, #id, 'MEDICAL_CLAIM_FINANCE_DECIDE')")
    public MedicalClaimFinanceDetailResponse reject(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return financeService.reject(id, SecurityUtils.currentEmployeeId(auth), req.reason());
    }
}
