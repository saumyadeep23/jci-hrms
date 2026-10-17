package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DocumentUploadResponse;
import in.gov.jci.hrms.dto.TravelClaimDocumentResponse;
import in.gov.jci.hrms.entity.DocumentCategory;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDocument;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimDocument;
import in.gov.jci.hrms.entity.TravelClaimJourneyLeg;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.entity.UploadCategory;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimDocumentRepository;
import in.gov.jci.hrms.repository.TravelClaimJourneyLegRepository;
import in.gov.jci.hrms.repository.TravelClaimOvernightStayRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;

/**
 * TA3: links evidence documents to a {@link TravelClaim}. Reuses {@link DocumentUploadService}/
 * {@link DocumentStorageService}/{@link EmployeeDocument} for actual upload/storage - this service
 * only creates the {@link TravelClaimDocument} link row, exactly the "caller links it back" pattern
 * already used by LeaveConversionController's evidence-upload endpoint.
 *
 * <p>Listing is allowed in any claim status (an employee can always see what they attached);
 * upload and removal are restricted to the editable window (DRAFT/RETURNED_FOR_CORRECTION) - once a
 * claim is submitted, documents cannot be removed unless the claim is returned for correction.
 */
@Service
public class TravelClaimDocumentService {

    public static final Set<String> VALID_CATEGORIES = Set.of(
            "TOUR_PRIOR_APPROVAL", "AIR_TICKET", "RAIL_TICKET", "ROAD_TICKET",
            "ACCOMMODATION_BILL", "LOCAL_CONVEYANCE_RECEIPT", "ABOVE_CEILING_JUSTIFICATION", "OTHER");

    private final TravelClaimRepository claimRepository;
    private final TravelClaimJourneyLegRepository legRepository;
    private final TravelClaimOvernightStayRepository stayRepository;
    private final TravelClaimDocumentRepository documentRepository;
    private final EmployeeDocumentRepository employeeDocumentRepository;
    private final TravelClaimActionRepository actionRepository;
    private final DocumentUploadService uploadService;
    private final DocumentStorageService storageService;

    public TravelClaimDocumentService(
            TravelClaimRepository claimRepository,
            TravelClaimJourneyLegRepository legRepository,
            TravelClaimOvernightStayRepository stayRepository,
            TravelClaimDocumentRepository documentRepository,
            EmployeeDocumentRepository employeeDocumentRepository,
            TravelClaimActionRepository actionRepository,
            DocumentUploadService uploadService,
            DocumentStorageService storageService) {
        this.claimRepository = claimRepository;
        this.legRepository = legRepository;
        this.stayRepository = stayRepository;
        this.documentRepository = documentRepository;
        this.employeeDocumentRepository = employeeDocumentRepository;
        this.actionRepository = actionRepository;
        this.uploadService = uploadService;
        this.storageService = storageService;
    }

    @Transactional(readOnly = true)
    public List<TravelClaimDocumentResponse> list(Long claimId, String employeeCode) {
        requireOwnedClaim(claimId, employeeCode);
        return documentRepository.findByClaim_IdOrderByUploadedAtAsc(claimId)
                .stream().map(TravelClaimDocumentResponse::from).toList();
    }

    @Transactional
    public TravelClaimDocumentResponse upload(
            Long claimId, String employeeCode, String category, Long legId, Long stayId, MultipartFile file) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        if (category == null || !VALID_CATEGORIES.contains(category)) {
            throw new BusinessRuleViolationException("category must be one of " + VALID_CATEGORIES);
        }
        if (legId != null && stayId != null) {
            throw new BusinessRuleViolationException("A document can be linked to a journey leg or an overnight stay, not both");
        }
        TravelClaimJourneyLeg leg = null;
        if (legId != null) {
            leg = legRepository.findByIdAndClaim_Id(legId, claimId)
                    .orElseThrow(() -> new BusinessRuleViolationException("Journey leg " + legId + " not found on claim " + claimId));
        }
        TravelClaimOvernightStay stay = null;
        if (stayId != null) {
            stay = stayRepository.findByIdAndClaim_Id(stayId, claimId)
                    .orElseThrow(() -> new BusinessRuleViolationException("Overnight stay " + stayId + " not found on claim " + claimId));
        }

        DocumentUploadResponse stored = uploadService.upload(file, UploadCategory.OTHER);
        Employee employee = claim.getEmployee();
        EmployeeDocument employeeDocument = new EmployeeDocument(
                employee, DocumentCategory.OTHER, "TA/DA claim evidence: " + category, stored.fileS3Key());
        employeeDocument.setMimeType(stored.mimeType());
        employeeDocument.setFileSizeBytes(stored.fileSizeBytes());
        employeeDocument.recordUploader(employee);
        employeeDocument = employeeDocumentRepository.saveAndFlush(employeeDocument);

        TravelClaimDocument doc = new TravelClaimDocument();
        doc.setClaim(claim);
        doc.setEmployeeDocument(employeeDocument);
        doc.setCategory(category);
        doc.setLeg(leg);
        doc.setStay(stay);
        doc.setUploadedBy(employee);
        doc = documentRepository.save(doc);

        recordAction(claim, TravelClaimActionType.DOCUMENT_ADD,
                "Uploaded " + category + " document" + (leg != null ? " for leg " + leg.getSequenceNo() : "")
                        + (stay != null ? " for overnight stay " + stay.getSequenceNo() : ""));
        return TravelClaimDocumentResponse.from(doc);
    }

    @Transactional
    public void remove(Long claimId, Long documentId, String employeeCode) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        TravelClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        String category = doc.getCategory();
        documentRepository.delete(doc);
        documentRepository.flush();
        recordAction(claim, TravelClaimActionType.DOCUMENT_REMOVE, "Removed " + category + " document");
    }

    @Transactional(readOnly = true)
    public byte[] download(Long claimId, Long documentId, String employeeCode) {
        requireOwnedClaim(claimId, employeeCode);
        TravelClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        try {
            return storageService.read(doc.getEmployeeDocument().getFileS3Key());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read stored document", e);
        }
    }

    @Transactional(readOnly = true)
    public TravelClaimDocumentResponse metadata(Long claimId, Long documentId, String employeeCode) {
        requireOwnedClaim(claimId, employeeCode);
        TravelClaimDocument doc = documentRepository.findByIdAndClaim_Id(documentId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Document " + documentId + " not found on claim " + claimId));
        return TravelClaimDocumentResponse.from(doc);
    }

    private void recordAction(TravelClaim claim, TravelClaimActionType actionType, String detail) {
        TravelClaimAction action = new TravelClaimAction();
        action.setClaim(claim);
        action.setActionType(actionType);
        action.setActorEmployeeId(claim.getEmployee().getId());
        action.setActorEmployeeCode(claim.getEmployeeCode());
        action.setFromStatus(claim.getStatus());
        action.setToStatus(claim.getStatus());
        action.setActionReason(detail);
        actionRepository.save(action);
    }

    private TravelClaim requireOwnedClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findById(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " does not belong to employee " + employeeCode);
        }
        return claim;
    }

    private TravelClaim requireOwnedEditableClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " does not belong to employee " + employeeCode);
        }
        if (claim.getStatus() != TravelClaimStatus.DRAFT && claim.getStatus() != TravelClaimStatus.RETURNED_FOR_CORRECTION) {
            throw new BusinessRuleViolationException("Documents cannot be edited while the claim is " + claim.getStatus());
        }
        return claim;
    }
}
