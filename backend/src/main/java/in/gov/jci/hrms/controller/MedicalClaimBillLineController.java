package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimBillLineDocumentLinkRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillLineResponse;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.service.MedicalClaimBillLineService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MED-3: itemized bill lines on the employee-portal {@code MedicalClaim}. Ownership-scoped via the
 * same {@code MEDICAL_CLAIM_SUBMIT} permission as the rest of the portal - no new RBAC permission
 * for this sub-resource, mirroring {@code MedicalClaimDocumentController}.
 */
@RestController
@RequestMapping("/api/v1/medical-claims/portal/employee/{employeeCode}/claims/{id}/bill-lines")
public class MedicalClaimBillLineController {

    private final MedicalClaimBillLineService service;

    public MedicalClaimBillLineController(MedicalClaimBillLineService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public List<MedicalClaimBillLineResponse> list(@PathVariable String employeeCode, @PathVariable Long id) {
        return service.list(id, employeeCode);
    }

    @PostMapping
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<MedicalClaimBillLineResponse> add(@PathVariable String employeeCode, @PathVariable Long id,
                                                              @Valid @RequestBody MedicalClaimBillLineRequest request) {
        return ResponseEntity.ok(service.add(id, employeeCode, request));
    }

    @PutMapping("/{lineId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public MedicalClaimBillLineResponse update(@PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long lineId,
                                                 @Valid @RequestBody MedicalClaimBillLineRequest request) {
        return service.update(id, lineId, employeeCode, request);
    }

    @DeleteMapping("/{lineId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public ResponseEntity<Void> remove(@PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long lineId) {
        service.remove(id, lineId, employeeCode);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{lineId}/documents")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public MedicalClaimBillLineResponse linkDocument(@PathVariable String employeeCode, @PathVariable Long id, @PathVariable Long lineId,
                                                        @Valid @RequestBody MedicalClaimBillLineDocumentLinkRequest request) {
        return service.linkDocument(id, lineId, employeeCode, request);
    }

    @DeleteMapping("/{lineId}/documents/{linkId}")
    @PreAuthorize("@rbac.hasPermissionInScopeByEmployeeCode(authentication, '" + RbacPermission.MEDICAL_CLAIM_SUBMIT + "', #employeeCode)")
    public MedicalClaimBillLineResponse unlinkDocument(@PathVariable String employeeCode, @PathVariable Long id,
                                                          @PathVariable Long lineId, @PathVariable Long linkId) {
        return service.unlinkDocument(id, lineId, linkId, employeeCode);
    }
}
