package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimActionResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionDetailResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillSectionWorkspaceItem;
import in.gov.jci.hrms.dto.MedicalClaimLineOverrideRequest;
import in.gov.jci.hrms.dto.MedicalClaimPhysicalReceiptRequest;
import in.gov.jci.hrms.dto.MedicalClaimReasonRequest;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.MedicalClaimBillSectionService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MED-5: Bill Section Scrutiny &amp; HR Approval workspace. Maker/checker split enforced server-side
 * (see {@link MedicalClaimBillSectionService}): {@code _RECORD} is the maker's inspection action,
 * {@code _DECIDE} covers every "approval" action (override, revoke, confirm, return, forward, reject)
 * - MEDICAL_WORKFLOW_REQUIREMENTS.md point 5: "Inspection and approval are distinct actions."
 */
@RestController
@RequestMapping("/api/v1/medical-claims/bill-section")
public class MedicalClaimBillSectionController {

    private static final String VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_CLAIM_BILL_SECTION_VIEW + "')";
    private static final String RECORD = "@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_CLAIM_BILL_SECTION_RECORD + "')";
    private static final String DECIDE = "@rbac.hasPermission(authentication, '" + RbacPermission.MEDICAL_CLAIM_BILL_SECTION_DECIDE + "')";

    private final MedicalClaimBillSectionService service;

    public MedicalClaimBillSectionController(MedicalClaimBillSectionService service) {
        this.service = service;
    }

    @GetMapping("/claims")
    @PreAuthorize(VIEW)
    public List<MedicalClaimBillSectionWorkspaceItem> listWorkspace() {
        return service.listWorkspace();
    }

    @GetMapping("/claims/{id}")
    @PreAuthorize(VIEW)
    public MedicalClaimBillSectionDetailResponse getDetail(@PathVariable Long id) {
        return service.getDetail(id);
    }

    @GetMapping("/claims/{id}/history")
    @PreAuthorize(VIEW)
    public List<MedicalClaimActionResponse> history(@PathVariable Long id) {
        return service.history(id);
    }

    @PostMapping("/claims/{id}/physical-receipt")
    @PreAuthorize(RECORD)
    public MedicalClaimBillSectionDetailResponse recordPhysicalReceipt(@PathVariable Long id,
            @RequestBody MedicalClaimPhysicalReceiptRequest req, Authentication auth) {
        return service.recordPhysicalReceipt(id, SecurityUtils.currentEmployeeId(auth), req.decision(), req.remarks());
    }

    @PostMapping("/claims/{id}/physical-receipt/revoke")
    @PreAuthorize(DECIDE)
    public MedicalClaimBillSectionDetailResponse revokePhysicalReceipt(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.revokePhysicalReceipt(id, SecurityUtils.currentEmployeeId(auth), req.reason());
    }

    @PostMapping("/claims/{id}/physical-receipt/confirm")
    @PreAuthorize(DECIDE)
    public MedicalClaimBillSectionDetailResponse confirmCheckComplete(@PathVariable Long id, Authentication auth) {
        return service.confirmCheckComplete(id, SecurityUtils.currentEmployeeId(auth));
    }

    @PostMapping("/claims/{id}/lines/{lineId}/override")
    @PreAuthorize(DECIDE)
    public MedicalClaimBillSectionDetailResponse overrideLine(@PathVariable Long id, @PathVariable Long lineId,
            @Valid @RequestBody MedicalClaimLineOverrideRequest req, Authentication auth) {
        return service.overrideLine(id, lineId, SecurityUtils.currentEmployeeId(auth), req.hrAllowedAmount(), req.reason());
    }

    @PostMapping("/claims/{id}/return-to-employee")
    @PreAuthorize(DECIDE)
    public MedicalClaimBillSectionDetailResponse returnToEmployee(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.returnToEmployee(id, SecurityUtils.currentEmployeeId(auth), req.reason());
    }

    @PostMapping("/claims/{id}/forward-to-finance")
    @PreAuthorize(DECIDE)
    public MedicalClaimBillSectionDetailResponse forwardToFinance(@PathVariable Long id,
            @RequestBody(required = false) MedicalClaimReasonRequest req, Authentication auth) {
        return service.forwardToFinance(id, SecurityUtils.currentEmployeeId(auth), req == null ? null : req.reason());
    }

    @PostMapping("/claims/{id}/reject")
    @PreAuthorize(DECIDE)
    public MedicalClaimBillSectionDetailResponse reject(@PathVariable Long id,
            @RequestBody MedicalClaimReasonRequest req, Authentication auth) {
        return service.reject(id, SecurityUtils.currentEmployeeId(auth), req.reason());
    }
}
