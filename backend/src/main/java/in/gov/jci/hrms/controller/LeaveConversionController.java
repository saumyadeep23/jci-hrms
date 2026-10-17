package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.UploadCategory;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.DocumentUploadService;
import in.gov.jci.hrms.service.LeaveConversionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * Leave Conversion (Policy 14). The applicant requests (self only, service-enforced), the ORIGINAL sanctioning authority decides (LEAVE_APPROVE + assignment recorded from the
 * original route snapshot). Nothing here takes an employee id from the browser.
 */
@RestController
@RequestMapping("/api/leave-conversions")
public class LeaveConversionController {
    public record ConversionRequest(@NotNull Long originalApplicationId, @NotNull Long targetLeaveTypeId, @NotBlank String reason, Map<String, Object> categoryDetails, Map<String, Long> evidenceDocuments) { }
    public record DecisionRequest(String remarks) { }
    public record UploadedDocument(Long documentId) { }

    private final LeaveConversionService conversions;
    private final EmployeeRepository employees;
    private final EmployeeDocumentRepository documents;
    private final DocumentUploadService uploads;

    public LeaveConversionController(LeaveConversionService conversions, EmployeeRepository employees, EmployeeDocumentRepository documents, DocumentUploadService uploads) {
        this.conversions = conversions; this.employees = employees; this.documents = documents; this.uploads = uploads;
    }

    @PostMapping
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY')")
    public LeaveConversionService.View request(@Valid @RequestBody ConversionRequest r, Authentication authentication) {
        return conversions.request(SecurityUtils.currentEmployeeId(authentication), r.originalApplicationId(), r.targetLeaveTypeId(), r.reason(), r.categoryDetails(), r.evidenceDocuments());
    }

    /** Uploads a supporting file as one of the caller's own documents; the returned document id is then named in the request's evidenceDocuments. */
    @PostMapping(value = "/evidence-upload", consumes = "multipart/form-data")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY')")
    @Transactional
    public UploadedDocument uploadEvidence(@RequestParam("file") MultipartFile file, @RequestParam("title") String title, Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        var stored = uploads.upload(file, UploadCategory.OTHER);
        EmployeeDocument doc = new EmployeeDocument(employees.getReferenceById(employeeId), DocumentCategory.OTHER, "Leave conversion evidence " + title, stored.fileS3Key());
        doc.setMimeType(stored.mimeType());
        return new UploadedDocument(documents.saveAndFlush(doc).getId());
    }

    @GetMapping("/mine")
    public List<LeaveConversionService.View> mine(Authentication authentication) { return conversions.mine(SecurityUtils.currentEmployeeId(authentication)); }

    @GetMapping("/awaiting-my-decision")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_APPROVE')")
    public List<LeaveConversionService.View> awaiting(Authentication authentication) { return conversions.awaiting(SecurityUtils.currentEmployeeId(authentication)); }

    @GetMapping("/{id}")
    public LeaveConversionService.View get(@PathVariable Long id, Authentication authentication) { return conversions.get(id, SecurityUtils.currentEmployeeId(authentication)); }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_APPROVE')")
    public LeaveConversionService.View approve(@PathVariable Long id, @RequestBody(required = false) DecisionRequest r, Authentication authentication) {
        return conversions.approve(id, SecurityUtils.currentEmployeeId(authentication), r == null ? null : r.remarks());
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_APPROVE')")
    public LeaveConversionService.View reject(@PathVariable Long id, @RequestBody DecisionRequest r, Authentication authentication) {
        return conversions.reject(id, SecurityUtils.currentEmployeeId(authentication), r.remarks());
    }

    @PostMapping("/{id}/cancel")
    public LeaveConversionService.View cancel(@PathVariable Long id, Authentication authentication) { return conversions.cancel(id, SecurityUtils.currentEmployeeId(authentication)); }
}
