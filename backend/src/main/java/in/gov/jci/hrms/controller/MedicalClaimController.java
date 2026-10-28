package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.MedicalClaimRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.dto.MedicalClaimVerifyRequest;
import in.gov.jci.hrms.service.MedicalClaimService;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import in.gov.jci.hrms.security.ClaimAuthorization;
import org.springframework.security.core.context.SecurityContextHolder;

import java.net.URI;

/** Legacy routes remain disabled pending release review; ownership and scoped permissions are enforced even when enabled. */
@RestController
@RequestMapping("/api/reimbursements/medical")
@PreAuthorize("isAuthenticated()")
@ConditionalOnProperty(name = "hrms.features.medical-claims.enabled", havingValue = "true")
public class MedicalClaimController {

    private final ClaimAuthorization claimAuthorization;

    private final MedicalClaimService medicalClaimService;

    public MedicalClaimController(MedicalClaimService medicalClaimService, ClaimAuthorization claimAuthorization) {
        this.claimAuthorization = claimAuthorization;
        this.medicalClaimService = medicalClaimService;
    }

    @PostMapping
    @PreAuthorize("@claimAuthorization.self(authentication, #request.employeeId(), 'MEDICAL_CLAIM_SUBMIT')")
    public ResponseEntity<MedicalClaimResponse> create(@Valid @RequestBody MedicalClaimRequest request) {
        MedicalClaimResponse created = medicalClaimService.create(request);
        return ResponseEntity.created(URI.create("/api/reimbursements/medical/" + created.id())).body(created);
    }

    @PreAuthorize("@claimAuthorization.medicalRead(authentication, #id)")
    @GetMapping("/{id}")
    public MedicalClaimResponse getById(@PathVariable Long id) {
        return medicalClaimService.getById(id);
    }

    @GetMapping
    public Page<MedicalClaimResponse> list(Pageable pageable) {
        return medicalClaimService.list(pageable, claimAuthorization.legacyScope(SecurityContextHolder.getContext().getAuthentication()));
    }

    @PreAuthorize("@claimAuthorization.legacyOwned(authentication, #id)")
    @PostMapping("/{id}/submit")
    public MedicalClaimResponse submit(@PathVariable Long id) {
        return medicalClaimService.submit(id);
    }

    @PostMapping("/{id}/verify")
    @PreAuthorize("@claimAuthorization.legacyAction(authentication, #id, 'MEDICAL_CLAIM_BILL_SECTION_DECIDE')")
    public MedicalClaimResponse verifyByHr(@PathVariable Long id, @Valid @RequestBody MedicalClaimVerifyRequest request) {
        return medicalClaimService.verifyByHr(id, new MedicalClaimVerifyRequest(SecurityContextHolder.getContext().getAuthentication().getName(), request.items()));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@claimAuthorization.legacyAction(authentication, #id, 'MEDICAL_CLAIM_FINANCE_DECIDE')")
    public MedicalClaimResponse approveByFinance(@PathVariable Long id, @RequestParam String approvedBy) {
        return medicalClaimService.approveByFinance(id, SecurityContextHolder.getContext().getAuthentication().getName());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@claimAuthorization.legacyReject(authentication, #id)")
    public MedicalClaimResponse reject(@PathVariable Long id) {
        return medicalClaimService.reject(id);
    }
}
