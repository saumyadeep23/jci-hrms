package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimAdmissibilityLineResponse;
import in.gov.jci.hrms.dto.MedicalClaimSubmissionResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.MedicalClaimBillLine;
import in.gov.jci.hrms.entity.MedicalClaimSubmission;
import in.gov.jci.hrms.entity.MedicalClaimSubmissionLine;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.MedicalClaimBillLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import in.gov.jci.hrms.repository.MedicalClaimAdmissibilityLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionLineRepository;
import in.gov.jci.hrms.repository.MedicalClaimSubmissionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * MED-3: freezes the editable bill into an immutable {@link MedicalClaimSubmission} version
 * (MEDICAL_WORKFLOW_REQUIREMENTS.md point 3: "Freeze a submitted version ... Later corrections
 * require a new version through return/resubmission, not silent edits to the submitted version").
 * Return/resubmission itself (status back to an editable state) is MED-5's concern - this service
 * only guarantees that whenever submit() is called again on a claim, it produces version+1 without
 * touching any earlier submission row.
 */
@Service
public class MedicalClaimSubmissionService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final MedicalClaimPortalService claimPortalService;
    private final MedicalClaimRepository claimRepository;
    private final MedicalClaimBillLineRepository lineRepository;
    private final MedicalClaimSubmissionRepository submissionRepository;
    private final MedicalClaimSubmissionLineRepository submissionLineRepository;
    private final MedicalClaimAdmissibilityService admissibilityService;
    private final MedicalClaimAdmissibilityLineRepository admissibilityLineRepository;

    public MedicalClaimSubmissionService(MedicalClaimPortalService claimPortalService,
                                          MedicalClaimRepository claimRepository,
                                          MedicalClaimBillLineRepository lineRepository,
                                          MedicalClaimSubmissionRepository submissionRepository,
                                          MedicalClaimSubmissionLineRepository submissionLineRepository,
                                          MedicalClaimAdmissibilityService admissibilityService,
                                          MedicalClaimAdmissibilityLineRepository admissibilityLineRepository) {
        this.claimPortalService = claimPortalService;
        this.claimRepository = claimRepository;
        this.lineRepository = lineRepository;
        this.submissionRepository = submissionRepository;
        this.submissionLineRepository = submissionLineRepository;
        this.admissibilityService = admissibilityService;
        this.admissibilityLineRepository = admissibilityLineRepository;
    }

    @Transactional
    public MedicalClaimSubmissionResponse submit(Long claimId, String employeeCode) {
        claimPortalService.requireOwnedEditableClaim(claimId, employeeCode);
        // Re-fetch under PESSIMISTIC_WRITE so two concurrent submit() calls on the same claim cannot
        // both observe DRAFT and both create a submission - mirrors ClaimSupplementaryBillService.createFor.
        MedicalClaim claim = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Medical claim " + claimId + " not found"));
        if (claim.getStatus() != ReimbursementClaimStatus.DRAFT) {
            throw new BusinessRuleViolationException("Medical claim " + claimId + " cannot be submitted while it is " + claim.getStatus());
        }
        List<MedicalClaimBillLine> lines = lineRepository.findByClaim_IdOrderByIdAsc(claimId);
        if (lines.isEmpty()) {
            throw new BusinessRuleViolationException("Cannot submit a medical claim with no bill lines");
        }

        int nextVersion = submissionRepository.findTopByClaim_IdOrderByVersionDesc(claimId)
                .map(s -> s.getVersion() + 1).orElse(1);
        BigDecimal total = lines.stream().map(MedicalClaimBillLine::getClaimedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Employee submittedBy = claim.getEmployee();
        Instant now = Instant.now();

        // Part A fix (V262): treatment episode and beneficiary context must be snapshotted HERE,
        // at freeze time - never read live off `claim`/`claim.getDependent()` later (those can
        // legitimately change after a MED-5 return-to-DRAFT and before the next resubmission).
        in.gov.jci.hrms.entity.EmployeeDependent dependent = claim.getDependent();
        String beneficiaryName = dependent != null ? dependent.getName() : submittedBy.getFullName();
        String beneficiaryRelationship = dependent != null ? dependent.getRelationship().name() : "SELF";
        LocalDate beneficiaryDateOfBirth = dependent != null ? dependent.getDateOfBirth() : submittedBy.getDateOfBirth();
        String gradeScaleCode = submittedBy.getDesignation() != null && submittedBy.getDesignation().getGradeScale() != null
                ? submittedBy.getDesignation().getGradeScale().getScaleCode() : null;

        MedicalClaimSubmission submission = submissionRepository.save(
                new MedicalClaimSubmission(claim, nextVersion, now, submittedBy, total,
                        claim.getTreatmentDescription(), claim.getIllnessLocation(), claim.getTreatmentStartDate(),
                        claim.getTreatmentCompletionDate(), claim.isContinuingTreatment(),
                        dependent, beneficiaryName, beneficiaryRelationship, beneficiaryDateOfBirth, gradeScaleCode));
        List<MedicalClaimSubmissionLine> submissionLines = new java.util.ArrayList<>();
        java.util.Set<Long> generationIds = new java.util.LinkedHashSet<>();
        for (MedicalClaimBillLine line : lines) {
            MedicalClaimSubmissionLine submissionLine = submissionLineRepository.save(new MedicalClaimSubmissionLine(submission, line));
            submissionLines.add(submissionLine);
            // MED-12A: per-line provenance is authoritative (live lines can originate from several
            // generation runs plus manual additions); this is a derived, non-authoritative convenience view.
            if (submissionLine.getSourceGenerationLine() != null) {
                generationIds.add(submissionLine.getSourceGenerationLine().getGeneration().getId());
            }
        }
        if (!generationIds.isEmpty()) {
            submission.setSourceGenerationIds(generationIds.stream().map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(",")));
        }
        // MED-4: admissibility is computed once, now, against the frozen lines - never recomputed
        // later against a possibly-newer rate master version.
        admissibilityService.computeForSubmission(submissionLines, submittedBy);

        claim.setStatus(ReimbursementClaimStatus.SUBMITTED);
        claim.setSubmissionDate(LocalDate.now(IST));
        claim.setCurrentVersion(nextVersion);
        claim.setTotalClaimedAmount(total);
        // MED-7: a resubmission is a material revision - any prior DF/MD gate no longer applies to this version.
        claim.setPaymentReadyFromAuthorityGate(false);
        claim.setCutoffCycleYear(null);
        claim.setCutoffCycleMonth(null);
        claimRepository.save(claim);

        return MedicalClaimSubmissionResponse.from(submission);
    }

    @Transactional(readOnly = true)
    public List<MedicalClaimSubmissionResponse> history(Long claimId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        return submissionRepository.findByClaim_IdOrderByVersionDesc(claimId).stream()
                .map(MedicalClaimSubmissionResponse::from)
                .toList();
    }

    /** MED-4: the employee's own view of the admissibility breakdown for the latest frozen submission. */
    @Transactional(readOnly = true)
    public List<MedicalClaimAdmissibilityLineResponse> latestAdmissibility(Long claimId, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        return admissibilityLineRepository.findBySubmissionLine_Submission_IdOrderByIdAsc(latestSubmissionId(claimId)).stream()
                .map(MedicalClaimAdmissibilityLineResponse::from)
                .toList();
    }

    /** Part A fix: history/review must be able to select a SPECIFIC frozen version's admissibility breakdown, not only the latest. */
    @Transactional(readOnly = true)
    public List<MedicalClaimAdmissibilityLineResponse> admissibilityForVersion(Long claimId, int version, String employeeCode) {
        claimPortalService.requireOwnedClaim(claimId, employeeCode);
        MedicalClaimSubmission submission = submissionRepository.findByClaim_IdAndVersion(claimId, version)
                .orElseThrow(() -> new BusinessRuleViolationException("Claim " + claimId + " has no submission version " + version));
        return admissibilityLineRepository.findBySubmissionLine_Submission_IdOrderByIdAsc(submission.getId()).stream()
                .map(MedicalClaimAdmissibilityLineResponse::from)
                .toList();
    }

    private Long latestSubmissionId(Long claimId) {
        return submissionRepository.findTopByClaim_IdOrderByVersionDesc(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("No frozen submission is available for claim " + claimId))
                .getId();
    }
}
