package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CeaClaimDocumentResponse;
import in.gov.jci.hrms.dto.DocumentUploadResponse;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeCeaClaim;
import in.gov.jci.hrms.entity.EmployeeCeaClaimDocument;
import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.UploadCategory;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeCeaClaimDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeCeaClaimRepository;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;

/**
 * V263: links CEA claim evidence documents. Reuses {@link DocumentUploadService}/
 * {@link DocumentStorageService}/{@link EmployeeDocument} for actual upload/storage/validation -
 * this service only creates the {@link EmployeeCeaClaimDocument} link row, exactly
 * {@code TravelClaimDocumentService}'s "caller links it back" pattern.
 *
 * <p>{@link #attach} is called from {@code CeaClaimService.submitClaim()} inside the same
 * transaction as claim creation (documents are required evidence, attached atomically with
 * submission - there is no separate DRAFT editing window for CEA claims). Once a claim leaves
 * SUBMITTED, documents are immutable: view/download only.
 */
@Service
public class CeaClaimDocumentService {

    public static final Set<String> VALID_DOCUMENT_TYPES = Set.of(
            "SCHOOL_CERTIFICATE", "FEE_RECEIPT", "HOSTEL_CERTIFICATE", "OTHER");

    private final EmployeeCeaClaimRepository claimRepository;
    private final EmployeeCeaClaimDocumentRepository documentRepository;
    private final EmployeeDocumentRepository employeeDocumentRepository;
    private final DocumentUploadService uploadService;
    private final DocumentStorageService storageService;

    public CeaClaimDocumentService(EmployeeCeaClaimRepository claimRepository,
                                    EmployeeCeaClaimDocumentRepository documentRepository,
                                    EmployeeDocumentRepository employeeDocumentRepository,
                                    DocumentUploadService uploadService,
                                    DocumentStorageService storageService) {
        this.claimRepository = claimRepository;
        this.documentRepository = documentRepository;
        this.employeeDocumentRepository = employeeDocumentRepository;
        this.uploadService = uploadService;
        this.storageService = storageService;
    }

    /** Validates, uploads, and links one evidence file to {@code claim} - called within the caller's own transaction. */
    @Transactional
    public EmployeeCeaClaimDocument attach(EmployeeCeaClaim claim, Employee uploader, String documentType, MultipartFile file) {
        if (documentType == null || !VALID_DOCUMENT_TYPES.contains(documentType)) {
            throw new BusinessRuleViolationException("documentType must be one of " + VALID_DOCUMENT_TYPES);
        }
        DocumentUploadResponse stored = uploadService.upload(file, UploadCategory.CEA_CLAIM_DOCUMENT);

        EmployeeDocument employeeDocument = new EmployeeDocument(
                uploader, DocumentCategory.OTHER, "CEA claim evidence: " + documentType, stored.fileS3Key());
        employeeDocument.setMimeType(stored.mimeType());
        employeeDocument.setFileSizeBytes(stored.fileSizeBytes());
        employeeDocument.recordUploader(uploader);
        employeeDocument = employeeDocumentRepository.saveAndFlush(employeeDocument);

        EmployeeCeaClaimDocument doc = new EmployeeCeaClaimDocument(claim, employeeDocument, documentType, uploader);
        return documentRepository.save(doc);
    }

    @Transactional(readOnly = true)
    public List<CeaClaimDocumentResponse> list(Long claimId) {
        return documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId).stream()
                .map(CeaClaimDocumentResponse::from).toList();
    }

    /** Self-service download - verifies the claim belongs to {@code employeeId} before reading. */
    @Transactional(readOnly = true)
    public byte[] downloadOwned(Long claimId, Long documentId, Long employeeId) {
        EmployeeCeaClaim claim = claimRepository.findById(claimId)
                .orElseThrow(() -> new MasterDataNotFoundException("CEA Claim", claimId));
        if (!claim.getEmployee().getId().equals(employeeId)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " does not belong to employee " + employeeId);
        }
        return readDocument(claimId, documentId);
    }

    /** HR/Finance/Register-viewer download - ownership is irrelevant, the controller's permission gate already authorised this scope. */
    @Transactional(readOnly = true)
    public byte[] downloadAsReviewer(Long claimId, Long documentId) {
        return readDocument(claimId, documentId);
    }

    @Transactional(readOnly = true)
    public CeaClaimDocumentResponse metadata(Long claimId, Long documentId) {
        EmployeeCeaClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        return CeaClaimDocumentResponse.from(doc);
    }

    private byte[] readDocument(Long claimId, Long documentId) {
        EmployeeCeaClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        try {
            return storageService.read(doc.getEmployeeDocument().getFileS3Key());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read stored document", e);
        }
    }
}
