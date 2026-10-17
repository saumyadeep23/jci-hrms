package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveActionType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationAction;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.UploadCategory;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationActionRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.service.LeavePolicyRepository.Evidence;
import in.gov.jci.hrms.service.LeavePolicyRepository.EvidenceRequirement;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Lifecycle steps the JCI leave policy adds around an application: supporting documents (attach / verify), the Personnel Department's clearance and
 * the return-to-duty record. Every step is attributed to the authenticated actor in the append-only action history.
 */
@Service
public class LeavePolicyWorkflowService {
    public record EvidenceView(List<Requirement> requirements, List<Evidence> attached) { }
    public record Requirement(String evidenceType, String description, String requiredAt, boolean satisfied) { }

    private final LeaveApplicationRepository applications;
    private final LeavePolicyRepository policyRepo;
    private final LeavePolicyService policy;
    private final EmployeeRepository employees;
    private final EmployeeDocumentRepository documents;
    private final LeaveApplicationActionRepository actions;
    private DocumentUploadService uploads;
    @org.springframework.beans.factory.annotation.Autowired(required = false) void setDocumentUploadService(DocumentUploadService value) { this.uploads = value; }

    public LeavePolicyWorkflowService(LeaveApplicationRepository applications, LeavePolicyRepository policyRepo, LeavePolicyService policy, EmployeeRepository employees,
                                      EmployeeDocumentRepository documents, LeaveApplicationActionRepository actions) {
        this.applications = applications; this.policyRepo = policyRepo; this.policy = policy; this.employees = employees; this.documents = documents; this.actions = actions;
    }

    private LeaveApplication lock(Long id) {
        return applications.findForUpdate(id).orElseThrow(() -> new BusinessRuleViolationException("Leave Application " + id + " not found"));
    }

    private Employee employee(Long id) { return employees.findById(id).orElseThrow(() -> new EmployeeNotFoundException(id)); }

    private void log(LeaveApplication a, Employee by, LeaveActionType type, String remarks) {
        actions.save(new LeaveApplicationAction(a, by, type, null, remarks));
    }

    @Transactional(readOnly = true)
    public EvidenceView evidence(Long applicationId) {
        LeaveApplication a = applications.findById(applicationId).orElseThrow(() -> new BusinessRuleViolationException("Leave Application " + applicationId + " not found"));
        List<Evidence> attached = policyRepo.evidence(a.getId());
        List<Requirement> reqs = new java.util.ArrayList<>();
        for (String phase : List.of("SUBMISSION", "SANCTION", "RESUMPTION")) {
            for (EvidenceRequirement r : policy.requiredEvidence(a, phase)) {
                if ("SANCTION".equals(phase) && "SUBMISSION".equals(r.requiredAt())) continue;   // same document; listed once at its own phase
                boolean ok = attached.stream().anyMatch(x -> x.evidenceType().equals(r.evidenceType()) && !"REJECTED".equals(x.verificationStatus()));
                reqs.add(new Requirement(r.evidenceType(), r.description(), r.requiredAt(), ok));
            }
        }
        return new EvidenceView(reqs, attached);
    }

    /** The applicant attaches an already uploaded document of their own as a named piece of evidence. Idempotent for the same (type, document). */
    @Transactional
    public Evidence attachEvidence(Long applicationId, String evidenceType, Long documentId, Long callerEmployeeId) {
        LeaveApplication a = lock(applicationId);
        checkAttachable(a, evidenceType, callerEmployeeId);
        var doc = documents.findById(documentId).orElseThrow(() -> new BusinessRuleViolationException("DOCUMENT_NOT_FOUND: document " + documentId + " does not exist"));
        if (!doc.getEmployee().getId().equals(a.getEmployee().getId())) throw new AccessDeniedException("The document does not belong to the applicant");
        return storeEvidence(a, evidenceType, documentId, callerEmployeeId);
    }

    /** ESS upload: the file goes to the document store, becomes one of the applicant's own documents and is attached as the named evidence - all validated BEFORE anything is stored. */
    @Transactional
    public Evidence uploadEvidence(Long applicationId, String evidenceType, org.springframework.web.multipart.MultipartFile file, Long callerEmployeeId) {
        if (uploads == null) throw new BusinessRuleViolationException("DOCUMENT_STORE_UNAVAILABLE: document upload is not configured");
        LeaveApplication a = lock(applicationId);
        checkAttachable(a, evidenceType, callerEmployeeId);
        var stored = uploads.upload(file, UploadCategory.OTHER);
        EmployeeDocument doc = new EmployeeDocument(a.getEmployee(), DocumentCategory.OTHER, "Leave evidence " + evidenceType + " (LV-" + a.getId() + ")", stored.fileS3Key());
        doc.setMimeType(stored.mimeType());
        return storeEvidence(a, evidenceType, documents.saveAndFlush(doc).getId(), callerEmployeeId);
    }

    private void checkAttachable(LeaveApplication a, String evidenceType, Long callerEmployeeId) {
        if (!a.getEmployee().getId().equals(callerEmployeeId)) throw new AccessDeniedException("Only the applicant may attach evidence to the application");
        if (a.getPolicyRuleId() == null) throw new LeavePolicyService.PolicyViolation("EVIDENCE_TYPE_NOT_APPLICABLE", "This leave category has no policy-prescribed supporting documents");
        List<EvidenceRequirement> all = policyRepo.evidenceRequirements(a.getPolicyRuleId());
        var forType = all.stream().filter(r -> r.evidenceType().equals(evidenceType)).toList();
        if (forType.isEmpty()) throw new LeavePolicyService.PolicyViolation("EVIDENCE_TYPE_NOT_APPLICABLE", evidenceType + " is not a prescribed document for this leave category");
        boolean resumptionOnly = forType.stream().allMatch(r -> "RESUMPTION".equals(r.requiredAt()));
        boolean open = a.getStatus() == LeaveApplicationStatus.DRAFT || a.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL || (resumptionOnly && a.getStatus() == LeaveApplicationStatus.APPROVED);
        if (!open) throw new BusinessRuleViolationException("EVIDENCE_NOT_ACCEPTED_IN_STATUS: documents cannot be attached to an application in status " + a.getStatus());
    }

    private Evidence storeEvidence(LeaveApplication a, String evidenceType, Long documentId, Long callerEmployeeId) {
        boolean created = policyRepo.insertEvidence(a.getId(), evidenceType, documentId, callerEmployeeId);
        if (created) log(a, employee(callerEmployeeId), LeaveActionType.EVIDENCE_ATTACHED, "Attached " + evidenceType + " (document " + documentId + ")");
        return policyRepo.evidence(a.getId()).stream().filter(x -> x.evidenceType().equals(evidenceType) && x.documentId() == documentId).findFirst().orElseThrow();
    }

    /** HR (in scope) or the current authority decides on a document; nobody may decide on their own application's documents. */
    @Transactional
    public Evidence verifyEvidence(Long applicationId, Long evidenceId, boolean approved, String remarks, Long actorEmployeeId) {
        LeaveApplication a = lock(applicationId);
        if (a.getEmployee().getId().equals(actorEmployeeId)) throw new AccessDeniedException("SELF_VERIFICATION_FORBIDDEN: the applicant cannot verify their own documents");
        if (a.getStatus() != LeaveApplicationStatus.PENDING_APPROVAL && a.getStatus() != LeaveApplicationStatus.DRAFT && a.getStatus() != LeaveApplicationStatus.APPROVED) {
            throw new BusinessRuleViolationException("EVIDENCE_NOT_ACCEPTED_IN_STATUS: documents of an application in status " + a.getStatus() + " can no longer be verified");
        }
        if (!approved && (remarks == null || remarks.isBlank())) throw new BusinessRuleViolationException("REMARKS_REQUIRED: remarks are mandatory when a document is rejected");
        Evidence ev = policyRepo.evidenceById(evidenceId).filter(x -> x.applicationId() == a.getId()).orElseThrow(() -> new BusinessRuleViolationException("EVIDENCE_NOT_FOUND: no such document on this application"));
        if (policyRepo.decideEvidence(ev.id(), approved, actorEmployeeId, remarks) == 0) throw new BusinessRuleViolationException("EVIDENCE_ALREADY_DECIDED: this document has already been verified or rejected");
        log(a, employee(actorEmployeeId), approved ? LeaveActionType.EVIDENCE_VERIFIED : LeaveActionType.EVIDENCE_REJECTED, ev.evidenceType() + (remarks == null ? "" : ": " + remarks));
        return policyRepo.evidenceById(evidenceId).orElseThrow();
    }

    /** Head-Personnel clearance / finding (foreign visit, contractual statutory leave). Recorded once; not by the applicant. */
    @Transactional
    public LeaveApplication recordPersonnelClearance(Long applicationId, String remarks, Long actorEmployeeId) {
        LeaveApplication a = lock(applicationId);
        if (a.getEmployee().getId().equals(actorEmployeeId)) throw new AccessDeniedException("SELF_CLEARANCE_FORBIDDEN: the applicant cannot clear their own application");
        boolean required = a.getPolicySnapshot() != null && Boolean.TRUE.equals(a.getPolicySnapshot().get("requiresPersonnelClearance"));
        if (!required) throw new LeavePolicyService.PolicyViolation("PERSONNEL_CLEARANCE_NOT_APPLICABLE", "This leave does not need a Personnel Department clearance");
        if (a.getStatus() != LeaveApplicationStatus.PENDING_APPROVAL) throw new BusinessRuleViolationException("CLEARANCE_NOT_ACCEPTED_IN_STATUS: clearance is recorded while the application is pending sanction");
        if (a.getPersonnelClearedAt() != null) throw new BusinessRuleViolationException("CLEARANCE_ALREADY_RECORDED: the Personnel clearance has already been recorded");
        if (remarks == null || remarks.isBlank()) throw new BusinessRuleViolationException("REMARKS_REQUIRED: the Personnel finding must be recorded");
        Employee actor = employee(actorEmployeeId);
        a.recordPersonnelClearance(actor, remarks.trim());
        log(a, actor, LeaveActionType.PERSONNEL_CLEARANCE, remarks.trim());
        return a;
    }

    /** Return-to-duty: mandatory resumption documents (fitness certificate after medical leave, study report after educational leave) must be attached. */
    @Transactional
    public LeaveApplication recordResumption(Long applicationId, LocalDate actualResumptionDate, Long callerEmployeeId) {
        LeaveApplication a = lock(applicationId);
        if (!a.getEmployee().getId().equals(callerEmployeeId)) throw new AccessDeniedException("Only the applicant may record resumption of duty");
        if (a.getStatus() != LeaveApplicationStatus.APPROVED) throw new BusinessRuleViolationException("RESUMPTION_NOT_ACCEPTED_IN_STATUS: resumption is recorded for a sanctioned leave");
        if (a.getActualResumptionDate() != null) throw new BusinessRuleViolationException("RESUMPTION_ALREADY_RECORDED: resumption of duty has already been recorded");
        if (actualResumptionDate == null || actualResumptionDate.isBefore(a.getStartDate())) throw new BusinessRuleViolationException("INVALID_RESUMPTION_DATE: resumption cannot precede the start of the leave");
        if (actualResumptionDate.isBefore(a.getEndDate().plusDays(1))) {
            throw new LeavePolicyService.PolicyViolation("REJOINING_BEFORE_EXPIRY_NEEDS_PERMISSION", "No member of the staff on leave may return to duty before the expiry of the leave without the permission of the authority who granted it (policy 15)");
        }
        policy.assertEvidence(a, "RESUMPTION");
        a.setActualResumptionDate(actualResumptionDate);
        log(a, employee(callerEmployeeId), LeaveActionType.RESUMPTION, "Resumed duty on " + actualResumptionDate);
        return a;
    }
}
