package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaClaimRequest;
import in.gov.jci.hrms.dto.TadaClaimResponse;
import in.gov.jci.hrms.dto.TadaClaimVerifyRequest;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.entity.TadaClaim;
import in.gov.jci.hrms.entity.TourRequest;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.TadaLegacyClaimDataInsufficientException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TadaClaimRepository;
import in.gov.jci.hrms.repository.TourRequestRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 4-eyes lifecycle mirroring MedicalClaimService: Draft -> Submit -> HR
 * Verify -> Finance Approve, with Reject at the Submitted or Verified-by-HR
 * checkpoints.
 *
 * <p><b>{@code verifyByHr()} is deliberately, permanently retired</b> (not merely fixed) - see its
 * own Javadoc. {@code submit}/{@code approveByFinance}/{@code reject} are unaffected.
 */
@Service
@Transactional(readOnly = true)
public class TadaClaimService {

    private static final String ENTITY_NAME = "TADA Claim";

    private final TadaClaimRepository tadaClaimRepository;
    private final TourRequestRepository tourRequestRepository;
    private final EmployeeRepository employeeRepository;

    public TadaClaimService(TadaClaimRepository tadaClaimRepository, TourRequestRepository tourRequestRepository,
                             EmployeeRepository employeeRepository) {
        this.tadaClaimRepository = tadaClaimRepository;
        this.tourRequestRepository = tourRequestRepository;
        this.employeeRepository = employeeRepository;
    }

    @Transactional
    public TadaClaimResponse create(TadaClaimRequest request) {
        TourRequest tourRequest = tourRequestRepository.findById(request.tourRequestId())
                .orElseThrow(() -> new MasterDataNotFoundException("Tour Request", request.tourRequestId()));
        Employee employee = employeeRepository.findById(request.employeeId())
                .orElseThrow(() -> new EmployeeNotFoundException(request.employeeId()));

        TadaClaim claim = new TadaClaim(tourRequest, request.claimNumber(), employee, request.outOfPocketClaimed());
        return TadaClaimResponse.from(tadaClaimRepository.saveAndFlush(claim));
    }

    public TadaClaimResponse getById(Long id) {
        return TadaClaimResponse.from(findOrThrow(id));
    }

    public Page<TadaClaimResponse> list(Pageable pageable) {
        return tadaClaimRepository.findAll(pageable).map(TadaClaimResponse::from);
    }

    @Transactional
    public TadaClaimResponse submit(Long id) {
        TadaClaim claim = findOrThrow(id);
        requireStatus(claim, ReimbursementClaimStatus.DRAFT);

        claim.setStatus(ReimbursementClaimStatus.SUBMITTED);
        claim.setSubmissionDate(LocalDate.now());
        return TadaClaimResponse.from(claim);
    }

    /**
     * Permanently retired: always throws {@link TadaLegacyClaimDataInsufficientException}.
     *
     * <p>{@code TadaClaim}/{@code TourRequest} supplies only one HR-entered city class and one
     * hours-away value for the <em>whole</em> tour - no day-wise or multi-city journey/stay
     * structure. Computing a ceiling from that would apply one DA rate across every tour day/city,
     * which is exactly the kind of inaccurate result this module must not produce. This is a
     * deliberate retirement, not a bug fix: every caller receives the identical message regardless
     * of this claim's own status, amount, or grade-scale state - those checks are no longer run
     * because they're irrelevant to a method that always fails the same way. In practice this is not
     * a behavioral regression: {@code tada_rate_master} (the table this method used to depend on) is
     * blank, so it already failed for every real claim; this replaces a misleading failure reason
     * with a correct, actionable one. No frontend screen exists for legacy {@code TadaClaim}
     * creation/verification; historical claims remain readable via the existing {@code getById}/
     * {@code list} endpoints, which this change does not touch.
     *
     * <p>Automated verification becomes available again only once a claim is represented through
     * the structured Travel Claim (TA1/TA2), or a dedicated legacy-detail capture is built - both
     * future work, not part of this change.
     */
    @Transactional
    public TadaClaimResponse verifyByHr(Long id, TadaClaimVerifyRequest request) {
        throw new TadaLegacyClaimDataInsufficientException(
                "TADA Claim " + id + " cannot have an automated ceiling computed: the legacy claim "
              + "model has only one city class and one hours-away value for the whole tour, with no "
              + "day-wise or multi-city journey/stay data. Automated verification is retired for this "
              + "claim type - verify manually outside this workflow, or resubmit once represented "
              + "through the structured Travel Claim (TA1/TA2).");
    }

    @Transactional
    public TadaClaimResponse approveByFinance(Long id, String approvedBy) {
        TadaClaim claim = findOrThrow(id);
        requireStatus(claim, ReimbursementClaimStatus.VERIFIED_BY_HR);

        claim.setApprovedByFinance(approvedBy);
        claim.setStatus(ReimbursementClaimStatus.APPROVED_BY_FINANCE);
        return TadaClaimResponse.from(claim);
    }

    @Transactional
    public TadaClaimResponse reject(Long id) {
        TadaClaim claim = findOrThrow(id);
        if (claim.getStatus() != ReimbursementClaimStatus.SUBMITTED
                && claim.getStatus() != ReimbursementClaimStatus.VERIFIED_BY_HR) {
            throw new BusinessRuleViolationException(
                    ENTITY_NAME + " " + id + " cannot be rejected from status " + claim.getStatus());
        }
        claim.setStatus(ReimbursementClaimStatus.REJECTED);
        return TadaClaimResponse.from(claim);
    }

    private void requireStatus(TadaClaim claim, ReimbursementClaimStatus expected) {
        if (claim.getStatus() != expected) {
            throw new BusinessRuleViolationException(
                    ENTITY_NAME + " " + claim.getId() + " must be " + expected + " but is " + claim.getStatus());
        }
    }

    private TadaClaim findOrThrow(Long id) {
        return tadaClaimRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException(ENTITY_NAME, id));
    }
}
