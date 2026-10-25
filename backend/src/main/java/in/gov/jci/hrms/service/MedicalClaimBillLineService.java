package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimBillLineDocumentLinkRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillLineDocumentResponse;
import in.gov.jci.hrms.dto.MedicalClaimBillLineRequest;
import in.gov.jci.hrms.dto.MedicalClaimBillLineResponse;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimBillLine;
import in.gov.jci.hrms.entity.MedicalClaimBillLineDocument;
import in.gov.jci.hrms.entity.MedicalClaimDocument;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.MedicalClaimBillLineDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimBillLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimDocumentRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * MED-3: itemized bill lines on the employee-portal {@link MedicalClaim}. Mutations are restricted
 * to {@code MedicalClaimPortalService.requireOwnedEditableClaim} (DRAFT-only, own claim); every
 * mutation recomputes {@code claim.totalClaimedAmount} from the live line set so it never drifts
 * from what is actually on the bill.
 */
@Service
public class MedicalClaimBillLineService {

    private final MedicalClaimPortalService claimPortalService;
    private final MedicalClaimBillLineRepository lineRepository;
    private final MedicalClaimBillLineDocumentRepository linkRepository;
    private final MedicalClaimDocumentRepository claimDocumentRepository;
    private final MedicalClaimRepository claimRepository;

    public MedicalClaimBillLineService(MedicalClaimPortalService claimPortalService,
                                        MedicalClaimBillLineRepository lineRepository,
                                        MedicalClaimBillLineDocumentRepository linkRepository,
                                        MedicalClaimDocumentRepository claimDocumentRepository,
                                        MedicalClaimRepository claimRepository) {
        this.claimPortalService = claimPortalService;
        this.lineRepository = lineRepository;
        this.linkRepository = linkRepository;
        this.claimDocumentRepository = claimDocumentRepository;
        this.claimRepository = claimRepository;
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimBillLineResponse> list(Long claimId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        return lineRepository.findByClaim_IdOrderByIdAsc(claimId).stream()
                .map(line -> toResponse(line))
                .toList();
    }

    @Transactional
    public MedicalClaimBillLineResponse add(Long claimId, String employeeCode, MedicalClaimBillLineRequest request) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        if (request.claimedAmount().signum() < 0) {
            throw new BusinessRuleViolationException("claimedAmount cannot be negative");
        }
        MedicalClaimBillLine line = new MedicalClaimBillLine(claim, request.category(), request.itemName(), request.claimedAmount());
        applyRequest(line, request);
        line = lineRepository.save(line);
        recomputeTotal(claim);
        return toResponse(line);
    }

    @Transactional
    public MedicalClaimBillLineResponse update(Long claimId, Long lineId, String employeeCode, MedicalClaimBillLineRequest request) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        if (request.claimedAmount().signum() < 0) {
            throw new BusinessRuleViolationException("claimedAmount cannot be negative");
        }
        MedicalClaimBillLine line = requireLine(claimId, lineId);
        applyRequest(line, request);
        recomputeTotal(claim);
        return toResponse(line);
    }

    @Transactional
    public void remove(Long claimId, Long lineId, String employeeCode) {
        MedicalClaim claim = claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimBillLine line = requireLine(claimId, lineId);
        linkRepository.deleteByBillLine_Id(line.getId());
        lineRepository.delete(line);
        lineRepository.flush();
        recomputeTotal(claim);
    }

    @Transactional
    public MedicalClaimBillLineResponse linkDocument(Long claimId, Long lineId, String employeeCode,
                                                       MedicalClaimBillLineDocumentLinkRequest request) {
        claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimBillLine line = requireLine(claimId, lineId);
        MedicalClaimDocument document = claimDocumentRepository.findByIdAndClaim_Id(request.claimDocumentId(), claimId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Document " + request.claimDocumentId() + " not found on claim " + claimId));
        if (request.pageStart() != null && request.pageEnd() != null && request.pageEnd() < request.pageStart()) {
            throw new BusinessRuleViolationException("pageEnd cannot be before pageStart");
        }
        linkRepository.save(new MedicalClaimBillLineDocument(line, document, request.pageStart(), request.pageEnd()));
        return toResponse(line);
    }

    @Transactional
    public MedicalClaimBillLineResponse unlinkDocument(Long claimId, Long lineId, Long linkId, String employeeCode) {
        claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        MedicalClaimBillLine line = requireLine(claimId, lineId);
        MedicalClaimBillLineDocument link = linkRepository.findByIdAndBillLine_Id(linkId, lineId)
                .orElseThrow(() -> new BusinessRuleViolationException("Link " + linkId + " not found on bill line " + lineId));
        linkRepository.delete(link);
        return toResponse(line);
    }

    private void applyRequest(MedicalClaimBillLine line, MedicalClaimBillLineRequest request) {
        line.setCategory(request.category());
        line.setItemCode(request.itemCode());
        line.setItemName(request.itemName());
        line.setProviderName(request.providerName());
        line.setServiceDate(request.serviceDate());
        line.setClaimedAmount(request.claimedAmount());
        line.setQuantity(request.quantity());
        line.setUnit(request.unit());
        line.setRemarks(request.remarks());
    }

    private MedicalClaimBillLine requireLine(Long claimId, Long lineId) {
        return lineRepository.findByIdAndClaim_Id(lineId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Bill line " + lineId + " not found on claim " + claimId));
    }

    private void recomputeTotal(MedicalClaim claim) {
        BigDecimal total = lineRepository.findByClaim_IdOrderByIdAsc(claim.getId()).stream()
                .map(MedicalClaimBillLine::getClaimedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        claim.setTotalClaimedAmount(total);
        claimRepository.save(claim);
    }

    private MedicalClaimBillLineResponse toResponse(MedicalClaimBillLine line) {
        List<MedicalClaimBillLineDocumentResponse> links = linkRepository.findByBillLine_IdOrderByIdAsc(line.getId()).stream()
                .map(MedicalClaimBillLineDocumentResponse::from)
                .toList();
        return MedicalClaimBillLineResponse.from(line, links);
    }
}
