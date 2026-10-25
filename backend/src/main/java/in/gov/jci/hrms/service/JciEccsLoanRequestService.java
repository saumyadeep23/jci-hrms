package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.JciEccsLoanCreateRequest;
import in.gov.jci.hrms.dto.JciEccsLoanInstallmentPreviewResponse;
import in.gov.jci.hrms.dto.JciEccsLoanPreviewResponse;
import in.gov.jci.hrms.dto.JciEccsLoanRequestResponse;
import in.gov.jci.hrms.dto.JciEccsNewLoanRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsRestructureRequest;
import in.gov.jci.hrms.dto.JciEccsRestructureRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsTopUpRequest;
import in.gov.jci.hrms.dto.JciEccsTopUpRequestSubmission;
import in.gov.jci.hrms.dto.JciEccsLoanRequestApprovalRequest;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.ExitClearanceStatus;
import in.gov.jci.hrms.entity.JciEccsLoan;
import in.gov.jci.hrms.entity.JciEccsLoanInterestRate;
import in.gov.jci.hrms.entity.JciEccsLoanProduct;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.JciEccsLoanRequest;
import in.gov.jci.hrms.entity.JciEccsLoanRequestStatus;
import in.gov.jci.hrms.entity.JciEccsLoanRequestType;
import in.gov.jci.hrms.entity.JciEccsLoanStatus;
import in.gov.jci.hrms.entity.JciEccsMember;
import in.gov.jci.hrms.entity.JciEccsMembershipStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.ExitClearanceRequestRepository;
import in.gov.jci.hrms.repository.JciEccsLoanInterestRateRepository;
import in.gov.jci.hrms.repository.JciEccsLoanProductRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRequestRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Employee self-service request/approval layer sitting in front of {@link JciEccsLoanService#createLoan}
 * and {@link JciEccsRestructureService#restructure}/{@link JciEccsRestructureService#topUp} - this class
 * never mutates jcieccs_loan/jcieccs_loan_schedule itself. Submission persists a PENDING
 * {@link JciEccsLoanRequest} after replicating the same up-front checks those services perform (so an
 * employee gets an immediate, accurate rejection rather than waiting for a reviewer to find out the
 * request was always going to fail); approval re-runs those exact services with the REVIEWER as
 * performedBy - never the employee, enforced two ways: the applicant is never granted JCIECCS_APPROVE/
 * COOP_ADMIN by role (see the controller's own javadoc on why that's JCIECCS_APPROVE, not JCIECCS_PREPARE),
 * and {@link #requireDifferentFromApplicant} additionally refuses a reviewer who happens to be the
 * request's own submitter even if they separately hold checker authority. Calling the real services at
 * approval time is also where the request is authoritatively revalidated against whatever has changed
 * since submission (product deactivated, ceiling lowered, membership suspended, etc. all surface as a
 * clean rejection here rather than a silent stale-data execution).
 */
@Service
@Transactional(readOnly = true)
public class JciEccsLoanRequestService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TOPUP_MIN_REPAID_PCT = new BigDecimal("60.00");

    private final JciEccsLoanRequestRepository requestRepository;
    private final JciEccsLoanRepository loanRepository;
    private final JciEccsLoanProductRepository loanProductRepository;
    private final JciEccsLoanInterestRateRepository interestRateRepository;
    private final EmployeeRepository employeeRepository;
    private final ExitClearanceRequestRepository exitClearanceRequestRepository;
    private final JciEccsLoanService loanService;
    private final JciEccsRestructureService restructureService;
    private final JciEccsAmortizationService amortizationService;

    public JciEccsLoanRequestService(JciEccsLoanRequestRepository requestRepository, JciEccsLoanRepository loanRepository,
                                      JciEccsLoanProductRepository loanProductRepository,
                                      JciEccsLoanInterestRateRepository interestRateRepository, EmployeeRepository employeeRepository,
                                      ExitClearanceRequestRepository exitClearanceRequestRepository, JciEccsLoanService loanService,
                                      JciEccsRestructureService restructureService, JciEccsAmortizationService amortizationService) {
        this.requestRepository = requestRepository;
        this.loanRepository = loanRepository;
        this.loanProductRepository = loanProductRepository;
        this.interestRateRepository = interestRateRepository;
        this.employeeRepository = employeeRepository;
        this.exitClearanceRequestRepository = exitClearanceRequestRepository;
        this.loanService = loanService;
        this.restructureService = restructureService;
        this.amortizationService = amortizationService;
    }

    // ---------------------------------------------------------------- submission

    @Transactional
    public JciEccsLoanRequestResponse submitNewLoan(Long employeeId, JciEccsNewLoanRequestSubmission submission) {
        Employee employee = requireEmployee(employeeId);
        JciEccsMember member = requireActiveMembership(employee);

        JciEccsLoanProduct product = loanProductRepository.findByProductCode(submission.productCode())
                .orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Loan Product", submission.productCode()));
        if (!product.isActive()) {
            throw new BusinessRuleViolationException("JCIECCS Loan Product " + product.getProductCode() + " is not active");
        }
        if (loanRepository.existsByMember_IdAndLoanProduct_ProductCodeAndStatus(member.getId(), product.getProductCode(),
                JciEccsLoanStatus.ACTIVE)) {
            throw new BusinessRuleViolationException("You already have an active " + product.getProductName()
                    + ". That loan must be closed, settled, restructured, or topped up before requesting another one.");
        }
        if (submission.requestedAmount().compareTo(product.getMaxAmount()) > 0) {
            throw new BusinessRuleViolationException("Requested amount " + submission.requestedAmount() + " exceeds "
                    + product.getProductCode() + "'s configured ceiling of " + product.getMaxAmount());
        }
        int tenureMonths = submission.requestedTenureMonths() != null ? submission.requestedTenureMonths() : product.getMaxTenureMonths();
        if (tenureMonths <= 0 || tenureMonths > product.getMaxTenureMonths()) {
            throw new BusinessRuleViolationException(
                    "Tenure " + tenureMonths + " months exceeds " + product.getProductCode() + "'s maximum of " + product.getMaxTenureMonths());
        }
        if (requestRepository.existsByMember_IdAndRequestTypeAndProduct_IdAndStatus(member.getId(), JciEccsLoanRequestType.NEW_LOAN,
                product.getId(), JciEccsLoanRequestStatus.PENDING)) {
            throw new BusinessRuleViolationException("You already have a pending " + product.getProductName() + " request awaiting review");
        }

        String requestNo = nextRequestNo();
        JciEccsLoanRequest request = JciEccsLoanRequest.forNewLoan(requestNo, member, employee.getId(), product,
                submission.requestedAmount(), tenureMonths, submission.reason(), employee.getId(), Instant.now());
        return JciEccsLoanRequestResponse.from(saveNew(request), employee);
    }

    @Transactional
    public JciEccsLoanRequestResponse submitRestructure(Long employeeId, JciEccsRestructureRequestSubmission submission) {
        Employee employee = requireEmployee(employeeId);
        JciEccsMember member = requireActiveMembership(employee);
        JciEccsLoan loan = requireOwnedActiveLoan(submission.loanId(), member);

        if (requestRepository.existsByTargetLoan_IdAndStatus(loan.getId(), JciEccsLoanRequestStatus.PENDING)) {
            throw new BusinessRuleViolationException("Loan " + loan.getLoanIssueId() + " already has a pending restructure/top-up request");
        }

        String requestNo = nextRequestNo();
        JciEccsLoanRequest request = JciEccsLoanRequest.forRestructure(requestNo, member, employee.getId(), loan,
                submission.requestedTenureMonths(), submission.reason(), employee.getId(), Instant.now());
        return JciEccsLoanRequestResponse.from(saveNew(request), employee);
    }

    @Transactional
    public JciEccsLoanRequestResponse submitTopUp(Long employeeId, JciEccsTopUpRequestSubmission submission) {
        Employee employee = requireEmployee(employeeId);
        JciEccsMember member = requireActiveMembership(employee);
        JciEccsLoan loan = requireOwnedActiveLoan(submission.loanId(), member);

        if (!loan.getLoanProduct().isTopupAllowed()) {
            throw new BusinessRuleViolationException("Top-up is not allowed for product " + loan.getLoanProduct().getProductCode());
        }
        BigDecimal repaidPct = repaidPercent(loan);
        if (repaidPct.compareTo(TOPUP_MIN_REPAID_PCT) < 0) {
            throw new BusinessRuleViolationException(
                    "Top-up requires at least 60.00% of the sanctioned amount repaid - only " + repaidPct + "% repaid so far");
        }
        BigDecimal newExposure = loan.getOutstandingPrincipal().add(submission.topUpAmount());
        if (newExposure.compareTo(loan.getLoanProduct().getMaxAmount()) > 0) {
            throw new BusinessRuleViolationException("New exposure " + newExposure + " would exceed "
                    + loan.getLoanProduct().getProductCode() + "'s configured ceiling of " + loan.getLoanProduct().getMaxAmount());
        }
        if (requestRepository.existsByTargetLoan_IdAndStatus(loan.getId(), JciEccsLoanRequestStatus.PENDING)) {
            throw new BusinessRuleViolationException("Loan " + loan.getLoanIssueId() + " already has a pending restructure/top-up request");
        }

        String requestNo = nextRequestNo();
        JciEccsLoanRequest request = JciEccsLoanRequest.forTopUp(requestNo, member, employee.getId(), loan, submission.topUpAmount(),
                submission.requestedTenureMonths(), submission.reason(), employee.getId(), Instant.now());
        return JciEccsLoanRequestResponse.from(saveNew(request), employee);
    }

    private JciEccsLoanRequest saveNew(JciEccsLoanRequest request) {
        try {
            return requestRepository.saveAndFlush(request);
        } catch (DataIntegrityViolationException e) {
            // The partial unique index (V252) caught a race the existsBy... checks above missed.
            throw new BusinessRuleViolationException("A pending request for this loan/product already exists");
        }
    }

    // ---------------------------------------------------------------- preview (no persistence)

    public JciEccsLoanPreviewResponse previewNewLoan(Long employeeId, JciEccsLoanProductCode productCode,
                                                       BigDecimal requestedAmount, Integer requestedTenureMonths) {
        Employee employee = requireEmployee(employeeId);
        Optional<JciEccsMember> memberOpt = loanService.findMembership(employee);
        if (memberOpt.isEmpty()) {
            return JciEccsLoanPreviewResponse.ineligible("No JCIECCS membership found for this employee");
        }
        JciEccsMember member = memberOpt.get();
        if (member.getMembershipStatus() != JciEccsMembershipStatus.ACTIVE) {
            return JciEccsLoanPreviewResponse.ineligible("Membership is " + member.getMembershipStatus() + " - inactive members cannot receive loans");
        }
        if (exitClearanceRequestRepository.existsByEmployeeIdAndStatusNot(employee.getId(), ExitClearanceStatus.CANCELLED)) {
            return JciEccsLoanPreviewResponse.ineligible("An open exit clearance request freezes new JCIECCS loans during separation");
        }
        Optional<JciEccsLoanProduct> productOpt = loanProductRepository.findByProductCode(productCode);
        if (productOpt.isEmpty() || !productOpt.get().isActive()) {
            return JciEccsLoanPreviewResponse.ineligible("This loan product is not currently active");
        }
        JciEccsLoanProduct product = productOpt.get();
        if (loanRepository.existsByMember_IdAndLoanProduct_ProductCodeAndStatus(member.getId(), product.getProductCode(),
                JciEccsLoanStatus.ACTIVE)) {
            return JciEccsLoanPreviewResponse.ineligible("You already have an active " + product.getProductName());
        }
        if (requestedAmount == null || requestedAmount.signum() <= 0) {
            return JciEccsLoanPreviewResponse.ineligible("Enter a requested amount to preview the repayment schedule");
        }
        if (requestedAmount.compareTo(product.getMaxAmount()) > 0) {
            return JciEccsLoanPreviewResponse.ineligible(
                    "Requested amount exceeds " + product.getProductCode() + "'s configured ceiling of " + product.getMaxAmount());
        }
        int tenureMonths = requestedTenureMonths != null ? requestedTenureMonths : product.getMaxTenureMonths();
        if (tenureMonths <= 0 || tenureMonths > product.getMaxTenureMonths()) {
            return JciEccsLoanPreviewResponse.ineligible(
                    "Tenure exceeds " + product.getProductCode() + "'s maximum of " + product.getMaxTenureMonths());
        }

        Optional<JciEccsLoanInterestRate> rateOpt = interestRateRepository.findByLoanProduct_IdAndEffectiveToIsNull(product.getId());
        if (rateOpt.isEmpty()) {
            return JciEccsLoanPreviewResponse.ineligible("No active interest rate configured for " + product.getProductCode());
        }

        boolean doubleFirst = product.getProductCode() == JciEccsLoanProductCode.EMERGENCY;
        return buildPreview(requestedAmount, tenureMonths, rateOpt.get().getAnnualInterestRate(), doubleFirst, null);
    }

    public JciEccsLoanPreviewResponse previewRestructure(Long employeeId, Long loanId, Integer requestedTenureMonths) {
        Employee employee = requireEmployee(employeeId);
        JciEccsMember member = requireActiveMembership(employee);
        JciEccsLoan loan = loanRepository.findById(loanId).orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Loan", loanId));
        requireOwnership(loan, member);
        if (loan.getStatus() != JciEccsLoanStatus.ACTIVE) {
            return JciEccsLoanPreviewResponse.ineligible("Loan " + loan.getLoanIssueId() + " must be ACTIVE but is " + loan.getStatus());
        }
        if (requestedTenureMonths == null || requestedTenureMonths <= 0) {
            return JciEccsLoanPreviewResponse.ineligible("Enter a proposed tenure to preview the restructured schedule");
        }
        return buildPreview(loan.getOutstandingPrincipal(), requestedTenureMonths, loan.getAnnualInterestRate(),
                loan.getLoanProduct().getProductCode() == JciEccsLoanProductCode.EMERGENCY,
                loan.getOutstandingPrincipal());
    }

    public JciEccsLoanPreviewResponse previewTopUp(Long employeeId, Long loanId, BigDecimal topUpAmount, Integer requestedTenureMonths) {
        Employee employee = requireEmployee(employeeId);
        JciEccsMember member = requireActiveMembership(employee);
        JciEccsLoan loan = loanRepository.findById(loanId).orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Loan", loanId));
        requireOwnership(loan, member);
        if (loan.getStatus() != JciEccsLoanStatus.ACTIVE) {
            return JciEccsLoanPreviewResponse.ineligible("Loan " + loan.getLoanIssueId() + " must be ACTIVE but is " + loan.getStatus());
        }
        if (!loan.getLoanProduct().isTopupAllowed()) {
            return JciEccsLoanPreviewResponse.ineligible("Top-up is not allowed for product " + loan.getLoanProduct().getProductCode());
        }
        BigDecimal repaidPct = repaidPercent(loan);
        if (repaidPct.compareTo(TOPUP_MIN_REPAID_PCT) < 0) {
            return JciEccsLoanPreviewResponse.ineligible(
                    "Top-up requires at least 60.00% of the sanctioned amount repaid - only " + repaidPct + "% repaid so far");
        }
        if (topUpAmount == null || topUpAmount.signum() <= 0 || requestedTenureMonths == null || requestedTenureMonths <= 0) {
            return JciEccsLoanPreviewResponse.ineligible("Enter a top-up amount and proposed tenure to preview the schedule");
        }
        BigDecimal newExposure = loan.getOutstandingPrincipal().add(topUpAmount);
        if (newExposure.compareTo(loan.getLoanProduct().getMaxAmount()) > 0) {
            return JciEccsLoanPreviewResponse.ineligible("New exposure " + newExposure + " would exceed "
                    + loan.getLoanProduct().getProductCode() + "'s configured ceiling of " + loan.getLoanProduct().getMaxAmount());
        }
        return buildPreview(newExposure, requestedTenureMonths, loan.getAnnualInterestRate(),
                loan.getLoanProduct().getProductCode() == JciEccsLoanProductCode.EMERGENCY,
                loan.getOutstandingPrincipal());
    }

    private JciEccsLoanPreviewResponse buildPreview(BigDecimal principal, int tenureMonths, BigDecimal annualRate, boolean doubleFirst,
                                                       BigDecimal existingOutstanding) {
        var rows = amortizationService.previewInstallments(principal, tenureMonths, annualRate, doubleFirst);
        BigDecimal totalInterest = rows.stream().map(r -> r.interestDue()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalRecovery = principal.add(totalInterest);
        int standardInstallment = amortizationService.computeStandardPrincipalInstallment(principal, tenureMonths);
        List<JciEccsLoanInstallmentPreviewResponse> response = rows.stream().map(JciEccsLoanInstallmentPreviewResponse::from).toList();
        return new JciEccsLoanPreviewResponse(true, null, principal, tenureMonths, annualRate, standardInstallment,
                rows.get(0).interestDue(), totalInterest, totalRecovery, existingOutstanding, response);
    }

    private BigDecimal repaidPercent(JciEccsLoan loan) {
        BigDecimal repaid = loan.getSanctionedAmount().subtract(loan.getOutstandingPrincipal());
        return repaid.multiply(HUNDRED).divide(loan.getSanctionedAmount(), 2, RoundingMode.HALF_UP);
    }

    // ---------------------------------------------------------------- review (admin)

    @Transactional
    public JciEccsLoanRequestResponse approve(Long requestId, Long reviewerId, String reviewerUsername,
                                               JciEccsLoanRequestApprovalRequest body) {
        JciEccsLoanRequest request = lockPending(requestId, body.expectedVersion());
        requireDifferentFromApplicant(request, reviewerId, "approve");

        JciEccsLoan resultingLoan = switch (request.getRequestType()) {
            case NEW_LOAN -> {
                Employee employee = requireEmployee(request.getEmployeeId());
                var createResponse = loanService.createLoan(
                        new JciEccsLoanCreateRequest(employee.getEmployeeCode(), request.getProduct().getProductCode(),
                                request.getRequestedAmount(), request.getRequestedTenureMonths(), body.effectiveDate(),
                                body.effectiveDate(), body.effectiveDate()),
                        reviewerId, reviewerUsername);
                yield loanRepository.getReferenceById(createResponse.id());
            }
            case RESTRUCTURE -> {
                var response = restructureService.restructure(request.getTargetLoan().getId(),
                        new JciEccsRestructureRequest(request.getRequestedTenureMonths(), body.effectiveDate()), reviewerId);
                yield loanRepository.getReferenceById(response.id());
            }
            case TOPUP -> {
                var response = restructureService.topUp(request.getTargetLoan().getId(),
                        new JciEccsTopUpRequest(request.getRequestedAmount(), request.getRequestedTenureMonths(), body.effectiveDate()),
                        reviewerId);
                yield loanRepository.getReferenceById(response.id());
            }
        };

        request.setStatus(JciEccsLoanRequestStatus.APPROVED);
        request.setResultingLoan(resultingLoan);
        request.setReviewedByEmployeeId(reviewerId);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(body.remarks());
        request.setEffectiveDate(body.effectiveDate());
        return JciEccsLoanRequestResponse.from(request, requireEmployee(request.getEmployeeId()));
    }

    @Transactional
    public JciEccsLoanRequestResponse reject(Long requestId, Long reviewerId, String remarks, Long expectedVersion) {
        JciEccsLoanRequest request = lockPending(requestId, expectedVersion);
        requireDifferentFromApplicant(request, reviewerId, "reject");
        request.setStatus(JciEccsLoanRequestStatus.REJECTED);
        request.setReviewedByEmployeeId(reviewerId);
        request.setReviewedAt(Instant.now());
        request.setReviewRemarks(remarks);
        return JciEccsLoanRequestResponse.from(request, requireEmployee(request.getEmployeeId()));
    }

    @Transactional
    public JciEccsLoanRequestResponse withdraw(Long requestId, Long employeeId, Long expectedVersion) {
        JciEccsLoanRequest request = lockPending(requestId, expectedVersion);
        if (!request.getEmployeeId().equals(employeeId)) {
            throw new AccessDeniedException("This request does not belong to you");
        }
        request.setStatus(JciEccsLoanRequestStatus.WITHDRAWN);
        return JciEccsLoanRequestResponse.from(request, requireEmployee(request.getEmployeeId()));
    }

    /** Mirrors CpfLoanApplicationService.requireDifferentFromApplicant's own maker != checker enforcement -
     * the request's own submitter can never be its reviewer, even if they independently hold JCIECCS_APPROVE
     * or the COOP_ADMIN role (e.g. a JCIECCS_ADMIN applying for their own loan through self-service). The
     * @PreAuthorize gate alone cannot catch this: it only proves the caller holds checker authority in
     * general, never that they are a *different* person from the applicant. */
    private void requireDifferentFromApplicant(JciEccsLoanRequest request, Long reviewerId, String action) {
        if (request.getEmployeeId().equals(reviewerId)) {
            throw new AccessDeniedException(
                    "JCIECCS Loan Request " + request.getRequestNo() + ": " + action + " cannot be performed by the same employee who submitted it");
        }
    }

    private JciEccsLoanRequest lockPending(Long requestId, Long expectedVersion) {
        JciEccsLoanRequest request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Loan Request", requestId));
        if (request.getStatus() != JciEccsLoanRequestStatus.PENDING) {
            throw new BusinessRuleViolationException("Request " + request.getRequestNo() + " is already " + request.getStatus());
        }
        if (expectedVersion != null && !expectedVersion.equals(request.getVersion())) {
            throw new BusinessRuleViolationException("This request was changed by someone else - reload and try again");
        }
        return request;
    }

    // ---------------------------------------------------------------- listing

    public List<JciEccsLoanRequestResponse> listByEmployee(Long employeeId) {
        Employee employee = requireEmployee(employeeId);
        return requestRepository.findByEmployeeIdOrderBySubmittedAtDesc(employeeId).stream()
                .map(r -> JciEccsLoanRequestResponse.from(r, employee)).toList();
    }

    public JciEccsLoanRequestResponse getById(Long id) {
        JciEccsLoanRequest request = requestRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Loan Request", id));
        return JciEccsLoanRequestResponse.from(request, employeeRepository.findById(request.getEmployeeId()).orElse(null));
    }

    public List<JciEccsLoanRequestResponse> search(JciEccsLoanRequestStatus status) {
        List<JciEccsLoanRequest> requests = status != null
                ? requestRepository.findByStatusOrderBySubmittedAtDesc(status)
                : requestRepository.findAllByOrderBySubmittedAtDesc();
        return requests.stream()
                .map(r -> JciEccsLoanRequestResponse.from(r, employeeRepository.findById(r.getEmployeeId()).orElse(null)))
                .toList();
    }

    // ---------------------------------------------------------------- helpers

    private Employee requireEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new BusinessRuleViolationException("No employee found with id " + employeeId));
    }

    private JciEccsMember requireActiveMembership(Employee employee) {
        JciEccsMember member = loanService.findMembership(employee)
                .orElseThrow(() -> new BusinessRuleViolationException("No JCIECCS membership found for employee " + employee.getEmployeeCode()));
        if (member.getMembershipStatus() != JciEccsMembershipStatus.ACTIVE) {
            throw new BusinessRuleViolationException(
                    "Membership " + member.getMembershipCode() + " is " + member.getMembershipStatus() + " - inactive members cannot receive loans");
        }
        if (exitClearanceRequestRepository.existsByEmployeeIdAndStatusNot(employee.getId(), ExitClearanceStatus.CANCELLED)) {
            throw new BusinessRuleViolationException(
                    "You have an open exit clearance request - new JCIECCS loans are frozen during separation");
        }
        return member;
    }

    private JciEccsLoan requireOwnedActiveLoan(Long loanId, JciEccsMember member) {
        JciEccsLoan loan = loanRepository.findById(loanId).orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Loan", loanId));
        requireOwnership(loan, member);
        if (loan.getStatus() != JciEccsLoanStatus.ACTIVE) {
            throw new BusinessRuleViolationException("JCIECCS Loan " + loan.getLoanIssueId() + " must be ACTIVE but is " + loan.getStatus());
        }
        return loan;
    }

    private void requireOwnership(JciEccsLoan loan, JciEccsMember member) {
        if (!loan.getMember().getId().equals(member.getId())) {
            throw new AccessDeniedException("This loan does not belong to you");
        }
    }

    private String nextRequestNo() {
        return "JLR-%06d".formatted(requestRepository.nextRequestSequence());
    }
}
