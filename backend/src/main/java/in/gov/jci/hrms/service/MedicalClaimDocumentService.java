package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DocumentUploadResponse;
import in.gov.jci.hrms.dto.MedicalClaimDocumentIdentifyRequest;
import in.gov.jci.hrms.dto.MedicalClaimDocumentResponse;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimDocument;
import in.gov.jci.hrms.entity.MedicalClaimDocumentType;
import in.gov.jci.hrms.entity.MedicalDocumentExtractionStatus;
import in.gov.jci.hrms.entity.UploadCategory;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;

/**
 * MED-2: links evidence documents to a {@link MedicalClaim}, mirroring
 * {@code TravelClaimDocumentService}'s "reuse DocumentUploadService/DocumentStorageService/
 * EmployeeDocument for storage, this service only creates the link row" shape. Upload and removal
 * are restricted to the editable window (DRAFT) - once a claim is submitted (MED-3), documents
 * cannot be removed; returns/resubmission is a MED-3 concern, not this one.
 *
 * <p>Every upload immediately attempts extraction via {@link MedicalDocumentExtractionProvider}
 * and records whatever comes back (currently always {@code UNAVAILABLE} - see that interface's
 * Javadoc) so the UI can truthfully show "extraction unavailable, enter manually" rather than
 * leaving the document in an ambiguous NOT_ATTEMPTED state.
 */
@Service
public class MedicalClaimDocumentService {

    private final MedicalClaimPortalService claimPortalService;
    private final MedicalClaimDocumentRepository documentRepository;
    private final EmployeeDocumentRepository employeeDocumentRepository;
    private final DocumentUploadService uploadService;
    private final DocumentStorageService storageService;
    private final MedicalDocumentExtractionProvider extractionProvider;
    private final MedicalInvoiceIdentityService invoiceIdentityService;

    public MedicalClaimDocumentService(MedicalClaimPortalService claimPortalService,
                                        MedicalClaimDocumentRepository documentRepository,
                                        EmployeeDocumentRepository employeeDocumentRepository,
                                        DocumentUploadService uploadService,
                                        DocumentStorageService storageService,
                                        MedicalDocumentExtractionProvider extractionProvider,
                                        MedicalInvoiceIdentityService invoiceIdentityService) {
        this.claimPortalService = claimPortalService;
        this.documentRepository = documentRepository;
        this.employeeDocumentRepository = employeeDocumentRepository;
        this.uploadService = uploadService;
        this.storageService = storageService;
        this.extractionProvider = extractionProvider;
        this.invoiceIdentityService = invoiceIdentityService;
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimDocumentResponse> list(Long claimId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        return documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId).stream()
                .map(MedicalClaimDocumentResponse::from)
                .toList();
    }

    @Transactional
    public MedicalClaimDocumentResponse upload(Long claimId, String employeeCode, String documentType,
                                                Integer pageStart, Integer pageEnd, MultipartFile file) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimDocumentType type;
        try {
            type = MedicalClaimDocumentType.valueOf(documentType);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BusinessRuleViolationException("documentType must be one of "
                    + List.of(MedicalClaimDocumentType.values()));
        }
        if (pageStart != null && pageEnd != null && pageEnd < pageStart) {
            throw new BusinessRuleViolationException("pageEnd cannot be before pageStart");
        }

        DocumentUploadResponse stored = uploadService.upload(file, UploadCategory.OTHER);
        Employee employee = claim.getEmployee();
        EmployeeDocument employeeDocument = new EmployeeDocument(
                employee, DocumentCategory.OTHER, "Medical claim evidence: " + type, stored.fileS3Key());
        employeeDocument.setMimeType(stored.mimeType());
        employeeDocument.setFileSizeBytes(stored.fileSizeBytes());
        employeeDocument.recordUploader(employee);
        employeeDocument = employeeDocumentRepository.saveAndFlush(employeeDocument);

        MedicalClaimDocument doc = new MedicalClaimDocument(claim, employeeDocument, type, employee);
        doc.setPageStart(pageStart);
        doc.setPageEnd(pageEnd);
        doc = documentRepository.save(doc);

        attemptExtraction(doc);
        return MedicalClaimDocumentResponse.from(doc);
    }

    @Transactional
    public MedicalClaimDocumentResponse identify(Long claimId, Long documentId, String employeeCode,
                                                  MedicalClaimDocumentIdentifyRequest request) {
        claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        doc.identify(request.documentType(), request.pageStart(), request.pageEnd(), request.providerName(),
                request.documentDate(), request.invoiceNumber(), request.amount());
        // MED-9: reserves the canonical invoice identity now that provider/invoice-number/date/amount are known.
        invoiceIdentityService.reserve(doc, request.providerName(), request.invoiceNumber(), request.documentDate(), request.amount());
        return MedicalClaimDocumentResponse.from(doc);
    }

    @Transactional
    public void remove(Long claimId, Long documentId, String employeeCode) {
        claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        invoiceIdentityService.releaseForDocument(doc.getId(), "Document removed from DRAFT claim " + claimId);
        documentRepository.delete(doc);
        documentRepository.flush();
    }

    @Transactional(readOnly = true)
    public byte[] download(Long claimId, Long documentId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        MedicalClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        try {
            return storageService.read(doc.getEmployeeDocument().getFileS3Key());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read stored document", e);
        }
    }

    @Transactional(readOnly = true)
    public MedicalClaimDocumentResponse metadata(Long claimId, Long documentId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        MedicalClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        return MedicalClaimDocumentResponse.from(doc);
    }

    private void attemptExtraction(MedicalClaimDocument doc) {
        byte[] fileBytes;
        try {
            fileBytes = storageService.read(doc.getEmployeeDocument().getFileS3Key());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read stored document for extraction", e);
        }
        MedicalDocumentExtractionProvider.ExtractionResult result = extractionProvider.extract(
                new MedicalDocumentExtractionProvider.ExtractionRequest(
                        doc.getClaim().getId(), doc.getId(), doc.getDocumentType().name(), fileBytes,
                        doc.getEmployeeDocument().getMimeType(), doc.getPageStart(), doc.getPageEnd()));

        MedicalDocumentExtractionStatus status = result.available()
                ? (result.overallConfidence() != null && result.overallConfidence() < 0.6
                        ? MedicalDocumentExtractionStatus.LOW_CONFIDENCE : MedicalDocumentExtractionStatus.EXTRACTED)
                : MedicalDocumentExtractionStatus.UNAVAILABLE;

        doc.recordExtraction(status, result.providerCode(), result.reasonCode(), result.providerName(),
                result.documentDate(), result.invoiceNumber(), result.amount(),
                result.overallConfidence() != null ? BigDecimal.valueOf(result.overallConfidence()) : null);
    }
}
