package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class MedicalDraftDeletionService {
    private static final Logger log = LoggerFactory.getLogger(MedicalDraftDeletionService.class);
    private final JdbcTemplate jdbc;
    private final MedicalClaimDocumentRepository documents;
    private final EmployeeDocumentRepository employeeDocuments;
    private final MedicalDraftDocumentCleanupService cleanup;

    public MedicalDraftDeletionService(JdbcTemplate jdbc, MedicalClaimDocumentRepository documents,
            EmployeeDocumentRepository employeeDocuments, MedicalDraftDocumentCleanupService cleanup) {
        this.jdbc = jdbc;
        this.documents = documents;
        this.employeeDocuments = employeeDocuments;
        this.cleanup = cleanup;
    }

    /** Caller holds the claim write lock and has validated ownership, DRAFT and payment state. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeAttachments(MedicalClaim claim) {
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM medical_claim_submissions WHERE claim_id=?)", Boolean.class, claim.getId()))) {
            throw new BusinessRuleViolationException("Previously submitted claims cannot be deleted; their evidence must be retained");
        }
        var attachments = documents.findByClaim_IdOrderByUploadedAtAsc(claim.getId());
        // Delete links first so document and invoice-identity cascades cannot violate evidence FKs.
        jdbc.update("DELETE FROM medical_claim_bill_line_documents WHERE bill_line_id IN "
                + "(SELECT id FROM medical_claim_bill_lines WHERE claim_id=?)", claim.getId());
        for (var document : attachments) {
            var stored = document.getEmployeeDocument();
            // Never purge a storage object another employee-document record also references.
            Integer others = jdbc.queryForObject("SELECT count(*) FROM employee_documents WHERE file_s3_key=? AND id<>?",
                    Integer.class, stored.getFileS3Key(), stored.getId());
            if (others != null && others > 0) {
                throw new BusinessRuleViolationException("Supporting document is shared; contact Bill Section before deletion");
            }
            jdbc.update("INSERT INTO medical_draft_document_cleanup(claim_id,employee_code,storage_key,operation_id) "
                    + "VALUES (?,?,?,?) ON CONFLICT(claim_id,storage_key) DO NOTHING",
                    claim.getId(), claim.getEmployee().getEmployeeCode(), stored.getFileS3Key(), UUID.randomUUID());
            documents.delete(document);
            documents.flush(); // Invoice identities cascade with this unsubmitted document.
            employeeDocuments.delete(stored);
            employeeDocuments.flush(); // Other domain references prevent deletion and roll back the entire operation.
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { cleanup.processPending(); }
                catch (RuntimeException ex) { log.warn("Draft attachment cleanup deferred to durable retry"); }
            }
        });
    }
}
