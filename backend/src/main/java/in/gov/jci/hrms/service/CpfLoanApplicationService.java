package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CpfLoanApplicationRequest;
import in.gov.jci.hrms.dto.CpfLoanApplicationResponse;
import in.gov.jci.hrms.dto.CpfLoanEligibilityResponse;
import in.gov.jci.hrms.dto.CpfLoanProjectedScheduleResponse;
import in.gov.jci.hrms.dto.CpfLoanProjectedScheduleResponse.CpfLoanProjectedInstallmentRow;
import in.gov.jci.hrms.dto.CpfLoanRecoveryHistoryEntryResponse;
import in.gov.jci.hrms.dto.CpfLoanSanctionRequest;
import in.gov.jci.hrms.dto.CpfResolvedRateDto;
import in.gov.jci.hrms.entity.CpfLedgerEntryType;
import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.entity.CpfLoanApplicationStatus;
import in.gov.jci.hrms.entity.CpfLoanRecoveryPhase;
import in.gov.jci.hrms.entity.CpfLoanType;
import in.gov.jci.hrms.entity.CpfTrustMemberLedgerEntry;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import in.gov.jci.hrms.repository.CpfLoanBatchRecoveryRepository;
import in.gov.jci.hrms.repository.CpfLoanSettlementRepository;
import in.gov.jci.hrms.repository.CpfTrustMemberLedgerEntryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * CPF Trust loan/withdrawal origination - applyLoan() (APPLIED) -> sanctionLoan() (SANCTIONED) ->
 * disburseLoan() (DISBURSED, debits the Trust ledger) - the write side of the cpf_loan_applications
 * lifecycle CpfLedgerSyncService already reads from for monthly payroll recovery (Head 30/51). See
 * CpfLoanApplication's own javadoc for why this is a separate table/lifecycle from the general-purpose
 * employee_loans.
 *
 * Statutory Cap Rule: a member may never be permitted more than 75% of their own running EE+VPF Trust
 * balance (employer JCPF share is deliberately excluded - it isn't the member's own money to borrow
 * against). Refundable Guard: a second REFUNDABLE_LOAN cannot be applied for while an earlier one (any of
 * APPLIED/SANCTIONED/DISBURSED) still carries a positive outstanding_balance - NON_REFUNDABLE_WITHDRAWAL
 * has no such one-at-a-time restriction, since it isn't a loan to be repaid.
 */
@Service
@Transactional(readOnly = true)
public class CpfLoanApplicationService {

    private static final BigDecimal SEVENTY_FIVE_PERCENT = new BigDecimal("0.75");
    private static final BigDecimal TWENTY_FOUR_HUNDRED = new BigDecimal("2400");
    private static final List<CpfLoanApplicationStatus> ACTIVE_STATUSES =
            List.of(CpfLoanApplicationStatus.APPLIED, CpfLoanApplicationStatus.SANCTIONED, CpfLoanApplicationStatus.DISBURSED);
    private static final List<CpfLoanApplicationStatus> PENDING_STATUSES =
            List.of(CpfLoanApplicationStatus.APPLIED, CpfLoanApplicationStatus.SANCTIONED);

    private final CpfLoanApplicationRepository loanRepository;
    private final CpfTrustMemberLedgerEntryRepository ledgerRepository;
    private final EmployeeRepository employeeRepository;
    private final CpfRateResolutionService rateResolutionService;
    private final CpfLoanRecoveryPolicyService recoveryPolicyService;
    private final CpfLoanBatchRecoveryRepository batchRecoveryRepository;
    private final CpfLoanSettlementRepository settlementRepository;

    public CpfLoanApplicationService(CpfLoanApplicationRepository loanRepository, CpfTrustMemberLedgerEntryRepository ledgerRepository,
                                      EmployeeRepository employeeRepository, CpfRateResolutionService rateResolutionService,
                                      CpfLoanRecoveryPolicyService recoveryPolicyService, CpfLoanBatchRecoveryRepository batchRecoveryRepository,
                                      CpfLoanSettlementRepository settlementRepository) {
        this.loanRepository = loanRepository;
        this.ledgerRepository = ledgerRepository;
        this.employeeRepository = employeeRepository;
        this.rateResolutionService = rateResolutionService;
        this.recoveryPolicyService = recoveryPolicyService;
        this.batchRecoveryRepository = batchRecoveryRepository;
        this.settlementRepository = settlementRepository;
    }

    public CpfLoanEligibilityResponse checkEligibility(Long employeeId, CpfLoanType loanType, String purpose) {
        Employee employee = employeeRepository.findById(employeeId).orElseThrow(() -> new EmployeeNotFoundException(employeeId));

        BigDecimal eeBalance = BigDecimal.ZERO;
        BigDecimal vpfBalance = BigDecimal.ZERO;
        var latest = ledgerRepository.findFirstByEmployee_IdOrderByValueDateDescIdDesc(employeeId);
        if (latest.isPresent()) {
            eeBalance = latest.get().getRunningEeBalance();
            vpfBalance = latest.get().getRunningVpfBalance();
        }
        BigDecimal totalCorpus = eeBalance.add(vpfBalance);
        BigDecimal maxPermissible = totalCorpus.multiply(SEVENTY_FIVE_PERCENT).setScale(2, RoundingMode.HALF_UP);

        List<CpfLoanApplication> activeLoans = loanRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId).stream()
                .filter(loan -> ACTIVE_STATUSES.contains(loan.getStatus()) && loan.getOutstandingBalance().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        boolean activeLoanExists = !activeLoans.isEmpty();
        BigDecimal outstandingActiveBalance = activeLoans.stream()
                .map(CpfLoanApplication::getOutstandingBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        String reason;
        if (loanType == CpfLoanType.REFUNDABLE_LOAN && activeLoanExists) {
            reason = "Not eligible for a new refundable loan - an existing loan with outstanding balance "
                    + outstandingActiveBalance + " is still active.";
        } else if (maxPermissible.compareTo(BigDecimal.ZERO) <= 0) {
            reason = "Not eligible - no CPF Trust corpus on record for this employee.";
        } else {
            reason = "Eligible for up to " + maxPermissible + " (75% of EE+VPF corpus " + totalCorpus + ").";
        }

        return new CpfLoanEligibilityResponse(employeeId, eeBalance, vpfBalance, totalCorpus, maxPermissible,
                activeLoanExists, outstandingActiveBalance, reason);
    }

    @Transactional
    public CpfLoanApplicationResponse applyLoan(CpfLoanApplicationRequest request, Long applicantUserId) {
        Employee employee = employeeRepository.findById(request.employeeId())
                .orElseThrow(() -> new EmployeeNotFoundException(request.employeeId()));

        CpfLoanEligibilityResponse eligibility = checkEligibility(request.employeeId(), request.loanType(), request.purpose());
        if (request.loanType() == CpfLoanType.REFUNDABLE_LOAN && eligibility.activeLoanExists()) {
            throw new BusinessRuleViolationException(eligibility.eligibilityReason());
        }
        if (request.appliedAmount().compareTo(eligibility.maxPermissibleAmount()) > 0) {
            throw new BusinessRuleViolationException(
                    "Applied amount " + request.appliedAmount() + " exceeds the maximum permissible amount of "
                            + eligibility.maxPermissibleAmount() + " (75% of EE+VPF corpus)");
        }

        CpfLoanApplication loan = new CpfLoanApplication(generateLoanApplicationNo(), employee, request.loanType(),
                request.purpose(), request.appliedAmount());
        loan.setApplicationReason(request.reason());
        loan.setTotalInstallments(request.totalInstallments());
        loan.setMonthlyRecoveryPrincipal(computeMonthlyRecovery(request.appliedAmount(), request.totalInstallments()));
        loan.setOutstandingBalance(BigDecimal.ZERO);
        loan.setStatus(CpfLoanApplicationStatus.APPLIED);
        loan.setApplicantEmployeeId(applicantUserId);

        return CpfLoanApplicationResponse.from(loanRepository.saveAndFlush(loan));
    }

    /**
     * Interest is computed with the standard GPF/CPF advance formula - total interest = (installments+1) *
     * sanctionedAmount * loanRate / 2400 (equivalent to applying the monthly rate to the average
     * outstanding balance over the repayment schedule) - using whichever rate CpfRateResolutionService
     * resolves for the sanction date's FY (applying the Para 60(2) preceding-FY fallback itself if this
     * FY's rate isn't notified yet), not a hardcoded "+1.00%": the loan markup is whatever
     * cpf_statutory_interest_rates.loan_markup_rate was actually notified for that FY.
     */
    @Transactional
    public CpfLoanApplicationResponse sanctionLoan(Long loanId, CpfLoanSanctionRequest request, Long approvingOfficerId) {
        CpfLoanApplication loan = findOrThrow(loanId);
        if (loan.getStatus() != CpfLoanApplicationStatus.APPLIED) {
            throw new BusinessRuleViolationException("CPF Loan Application " + loanId + " must be APPLIED to sanction but is " + loan.getStatus());
        }
        requireDifferentFromApplicant(loan, approvingOfficerId, "sanction");

        CpfLoanEligibilityResponse eligibility = checkEligibility(loan.getEmployee().getId(), loan.getLoanType(), loan.getPurpose());
        if (request.sanctionedAmount().compareTo(eligibility.maxPermissibleAmount()) > 0) {
            throw new BusinessRuleViolationException(
                    "Sanctioned amount " + request.sanctionedAmount() + " exceeds the maximum permissible amount of "
                            + eligibility.maxPermissibleAmount() + " (75% of EE+VPF corpus)");
        }

        BigDecimal sancNrwEe = BigDecimal.ZERO;
        BigDecimal sancNrwEr = BigDecimal.ZERO;
        BigDecimal sancNrwVpf = BigDecimal.ZERO;
        if (loan.getLoanType() == CpfLoanType.NON_REFUNDABLE_WITHDRAWAL) {
            sancNrwEe = request.sancNrwEe() != null ? request.sancNrwEe() : BigDecimal.ZERO;
            sancNrwEr = request.sancNrwEr() != null ? request.sancNrwEr() : BigDecimal.ZERO;
            sancNrwVpf = request.sancNrwVpf() != null ? request.sancNrwVpf() : BigDecimal.ZERO;
            BigDecimal splitTotal = sancNrwEe.add(sancNrwEr).add(sancNrwVpf);
            if (splitTotal.compareTo(request.sanctionedAmount()) != 0) {
                throw new BusinessRuleViolationException(
                        "Non-Refundable Withdrawal head-wise split (EE " + sancNrwEe + " + ER " + sancNrwEr + " + VPF " + sancNrwVpf
                                + " = " + splitTotal + ") must equal the sanctioned amount " + request.sanctionedAmount());
            }
        }

        String finYear = IncomingFundTransferService.financialYearFor(request.sanctionDate());
        CpfResolvedRateDto resolvedRate = rateResolutionService.resolveStatutoryRate(finYear);
        BigDecimal totalInterest = computeTotalInterest(request.sanctionedAmount(), request.totalInstallments(), resolvedRate.loanRate());
        int interestInstallments = request.interestInstallments() != null
                ? request.interestInstallments()
                : resolveInterestInstallmentsFromPolicy(request.totalInstallments());
        BigDecimal monthlyInterest = totalInterest.divide(BigDecimal.valueOf(interestInstallments), 2, RoundingMode.HALF_UP);

        loan.setSanctionedAmount(request.sanctionedAmount());
        loan.setSanctionOrderNo(request.sanctionOrderNo());
        loan.setSanctionDate(request.sanctionDate());
        loan.setSancNrwEe(sancNrwEe);
        loan.setSancNrwEr(sancNrwEr);
        loan.setSancNrwVpf(sancNrwVpf);
        loan.setBaseCpfRate(resolvedRate.baseRate());
        loan.setInterestRate(resolvedRate.loanRate());
        loan.setTotalInterestAmount(totalInterest);
        loan.setOutstandingBalance(request.sanctionedAmount());
        loan.setOutstandingInterest(totalInterest);
        loan.setTotalInstallments(request.totalInstallments());
        loan.setTotalInterestInstallments(interestInstallments);
        loan.setRecoveredInstallments(0);
        loan.setRecoveredInterestInstallments(0);
        loan.setMonthlyRecoveryPrincipal(computeMonthlyRecovery(request.sanctionedAmount(), request.totalInstallments()));
        loan.setMonthlyRecoveryInterest(monthlyInterest);
        loan.setRecoveryPhase(CpfLoanRecoveryPhase.PRINCIPAL);
        loan.setStatus(CpfLoanApplicationStatus.SANCTIONED);
        loan.setSanctionedByEmployeeId(approvingOfficerId);

        return CpfLoanApplicationResponse.from(loan);
    }

    /**
     * Part 19: "12 principal installments -&gt; 1 interest installment" etc., with the ratio itself
     * (principalInstallmentsPerInterestInstallment) read from CpfLoanRecoveryPolicy rather than
     * hardcoded - ceiling division so a non-exact multiple (e.g. 30 principal installments at ratio 12)
     * still yields a whole number of interest installments (3, not 2.5) that fully recovers the
     * interest total.
     */
    int resolveInterestInstallmentsFromPolicy(int totalPrincipalInstallments) {
        int ratio = recoveryPolicyService.currentOrThrow().getPrincipalInstallmentsPerInterestInstallment();
        return (totalPrincipalInstallments + ratio - 1) / ratio;
    }

    /** Package-visible (not private) so CpfApplicationService's rule-driven flow can reuse this exact formula (Part 17: "do NOT create a second CPF interest engine") rather than duplicating it. */
    BigDecimal computeTotalInterest(BigDecimal sanctionedAmount, int principalInstallments, BigDecimal loanRate) {
        return BigDecimal.valueOf(principalInstallments + 1L)
                .multiply(sanctionedAmount)
                .multiply(loanRate)
                .divide(TWENTY_FOUR_HUNDRED, 2, RoundingMode.HALF_UP);
    }

    /**
     * REFUNDABLE_LOAN debits EE only (spilling into VPF if EE is insufficient - unchanged, tested
     * behavior). NON_REFUNDABLE_WITHDRAWAL instead debits exactly the officer-allocated sanc_nrw_ee/er/vpf
     * split recorded at sanction time - see sanctionLoan()'s validation that this split sums to
     * sanctionedAmount. ER is only ever touched by the NRW path; a refundable loan never draws on the
     * employer's own JCPF share (see this class's own javadoc).
     */
    @Transactional
    public CpfLoanApplicationResponse disburseLoan(Long loanId, Long disburseOfficerId) {
        CpfLoanApplication loan = findOrThrow(loanId);
        if (loan.getStatus() != CpfLoanApplicationStatus.SANCTIONED) {
            throw new BusinessRuleViolationException("CPF Loan Application " + loanId + " must be SANCTIONED to disburse but is " + loan.getStatus());
        }
        requireDifferentFromApplicant(loan, disburseOfficerId, "disburse");

        loan.setStatus(CpfLoanApplicationStatus.DISBURSED);
        loan.setDisbursedAt(Instant.now());
        loan.setDisbursedByEmployeeId(disburseOfficerId);
        loan.setOutstandingBalance(loan.getSanctionedAmount());
        loan.setRecoveredInstallments(0);

        Employee employee = loan.getEmployee();
        BigDecimal priorEe = BigDecimal.ZERO;
        BigDecimal priorEr = BigDecimal.ZERO;
        BigDecimal priorVpf = BigDecimal.ZERO;
        BigDecimal priorLoanCpfBalance = BigDecimal.ZERO;
        BigDecimal priorNrwEeBalance = BigDecimal.ZERO;
        BigDecimal priorNrwErBalance = BigDecimal.ZERO;
        BigDecimal priorNrwVpfBalance = BigDecimal.ZERO;
        var priorEntry = ledgerRepository.findFirstByEmployee_IdOrderByValueDateDescIdDesc(employee.getId());
        if (priorEntry.isPresent()) {
            priorEe = priorEntry.get().getRunningEeBalance();
            priorEr = priorEntry.get().getRunningErBalance();
            priorVpf = priorEntry.get().getRunningVpfBalance();
            priorLoanCpfBalance = priorEntry.get().getRunningLoanCpfBalance();
            priorNrwEeBalance = priorEntry.get().getRunningNrwEeBalance();
            priorNrwErBalance = priorEntry.get().getRunningNrwErBalance();
            priorNrwVpfBalance = priorEntry.get().getRunningNrwVpfBalance();
        }

        BigDecimal eeShareDebit;
        BigDecimal erShareDebit;
        BigDecimal vpfDebit;
        BigDecimal sancCpfLoan = BigDecimal.ZERO;
        BigDecimal sancNrwEe = BigDecimal.ZERO;
        BigDecimal sancNrwEr = BigDecimal.ZERO;
        BigDecimal sancNrwVpf = BigDecimal.ZERO;
        BigDecimal newLoanCpfBalance = priorLoanCpfBalance;
        BigDecimal newNrwEeBalance = priorNrwEeBalance;
        BigDecimal newNrwErBalance = priorNrwErBalance;
        BigDecimal newNrwVpfBalance = priorNrwVpfBalance;

        if (loan.getLoanType() == CpfLoanType.NON_REFUNDABLE_WITHDRAWAL) {
            sancNrwEe = loan.getSancNrwEe();
            sancNrwEr = loan.getSancNrwEr();
            sancNrwVpf = loan.getSancNrwVpf();
            eeShareDebit = sancNrwEe;
            erShareDebit = sancNrwEr;
            vpfDebit = sancNrwVpf;
            newNrwEeBalance = priorNrwEeBalance.add(sancNrwEe);
            newNrwErBalance = priorNrwErBalance.add(sancNrwEr);
            newNrwVpfBalance = priorNrwVpfBalance.add(sancNrwVpf);
        } else {
            sancCpfLoan = loan.getSanctionedAmount();
            eeShareDebit = sancCpfLoan.min(priorEe);
            erShareDebit = BigDecimal.ZERO;
            vpfDebit = sancCpfLoan.subtract(eeShareDebit).max(BigDecimal.ZERO);
            newLoanCpfBalance = priorLoanCpfBalance.add(sancCpfLoan);
        }

        LocalDate valueDate = LocalDate.now();
        String finYear = IncomingFundTransferService.financialYearFor(valueDate);
        BigDecimal newEe = priorEe.subtract(eeShareDebit);
        BigDecimal newEr = priorEr.subtract(erShareDebit);
        BigDecimal newVpf = priorVpf.subtract(vpfDebit);
        CpfTrustMemberLedgerEntry entry = new CpfTrustMemberLedgerEntry(employee, finYear, valueDate, CpfLedgerEntryType.LOAN_WITHDRAWAL,
                newEe, newEr, newVpf, newEe.add(newEr).add(newVpf));
        entry.setEeShareDebit(eeShareDebit);
        entry.setErShareDebit(erShareDebit);
        entry.setVpfDebit(vpfDebit);
        entry.setTotalDebit(eeShareDebit.add(erShareDebit).add(vpfDebit));
        entry.setSancCpfLoan(sancCpfLoan);
        entry.setSancNrwEe(sancNrwEe);
        entry.setSancNrwEr(sancNrwEr);
        entry.setSancNrwVpf(sancNrwVpf);
        entry.setRunningLoanCpfBalance(newLoanCpfBalance);
        entry.setRunningNrwEeBalance(newNrwEeBalance);
        entry.setRunningNrwErBalance(newNrwErBalance);
        entry.setRunningNrwVpfBalance(newNrwVpfBalance);
        entry.setLoan(loan);
        entry.setReferenceDocNo(loan.getSanctionOrderNo());
        entry.setRemarks("CPF loan/withdrawal disbursed against application " + loan.getLoanApplicationNo());
        ledgerRepository.save(entry);

        return CpfLoanApplicationResponse.from(loan);
    }

    @Transactional
    public CpfLoanApplicationResponse rejectLoan(Long loanId, String remarks, Long rejectingOfficerId) {
        CpfLoanApplication loan = findOrThrow(loanId);
        if (loan.getStatus() != CpfLoanApplicationStatus.APPLIED) {
            throw new BusinessRuleViolationException("CPF Loan Application " + loanId + " must be APPLIED to reject but is " + loan.getStatus());
        }
        loan.setStatus(CpfLoanApplicationStatus.REJECTED);
        loan.setRejectionRemarks(remarks);
        loan.setRejectedByEmployeeId(rejectingOfficerId);
        return CpfLoanApplicationResponse.from(loan);
    }

    private CpfLoanApplicationResponse reconciledResponse(CpfLoanApplication loan) {
        var response = CpfLoanApplicationResponse.from(loan);
        if (response.recoveryStatus() != in.gov.jci.hrms.entity.CpfLoanRecoveryStatus.OVERDUE) return response;
        // Calendar counters alone cannot establish a missed salary deduction on a legacy loan.
        // If the last completed salary month was recovered, expose the disagreement for reconciliation.
        var lastCompleted = java.time.YearMonth.now().minusMonths(1);
        boolean recentReceipt = batchRecoveryRepository.findByLoan_IdOrderByCreatedAtDesc(loan.getId()).stream()
                .anyMatch(r -> r.getOutcome() == in.gov.jci.hrms.entity.CpfLoanBatchRecoveryOutcome.RECOVERED
                    && java.time.YearMonth.of(r.getPayrollBatch().getSalYear(), r.getPayrollBatch().getSalMonth()).equals(lastCompleted)
                    && r.getAmountRecovered().signum() > 0);
        return recentReceipt ? CpfLoanApplicationResponse.from(loan,
                in.gov.jci.hrms.entity.CpfLoanRecoveryStatus.RECONCILIATION_REQUIRED) : response;
    }

    public List<CpfLoanApplicationResponse> findPending() {
        return loanRepository.findByStatusInOrderByCreatedAtDesc(PENDING_STATUSES).stream()
                .map(this::reconciledResponse).toList();
    }

    public List<CpfLoanApplicationResponse> findByEmployee(Long employeeId) {
        return loanRepository.findByEmployeeIdOrderByCreatedAtDesc(employeeId).stream()
                .map(this::reconciledResponse).toList();
    }

    /** CpfLoansQueueTable's 4-tab filter (Pending Sanction/Pending Disbursement/Active Recoveries/Closed) and the hub page's metric cards - not part of the original spec's own CpfLoanController endpoint list, but both need an org-wide, any-status listing that /pending (APPLIED+SANCTIONED only) and /employee/{id} (one employee only) don't provide. */
    public org.springframework.data.domain.Page<CpfLoanApplicationResponse> findAll(CpfLoanApplicationStatus status,
                                                                                       org.springframework.data.domain.Pageable pageable) {
        var page = status != null ? loanRepository.findByStatus(status, pageable) : loanRepository.findAll(pageable);
        return page.map(this::reconciledResponse);
    }

    /** Loan & Recovery Desk's Recovery History tab - merged payroll-batch-recovery + cash-settlement feed, newest first. */
    public List<CpfLoanRecoveryHistoryEntryResponse> findRecoveryHistory(Long loanId) {
        findOrThrow(loanId);
        List<CpfLoanRecoveryHistoryEntryResponse> history = new java.util.ArrayList<>();
        batchRecoveryRepository.findByLoan_IdOrderByCreatedAtDesc(loanId).stream()
                .map(CpfLoanRecoveryHistoryEntryResponse::fromBatchRecovery).forEach(history::add);
        settlementRepository.findByLoanIdOrderByCreatedAtDesc(loanId).stream()
                .map(CpfLoanRecoveryHistoryEntryResponse::fromSettlement).forEach(history::add);
        history.sort((a, b) -> b.postingDate().compareTo(a.postingDate()));
        return history;
    }

    private CpfLoanApplication findOrThrow(Long id) {
        return loanRepository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("CPF Loan Application", id));
    }

    /**
     * Projects a DISBURSED loan's REMAINING installments from its own live state - never a recomputation
     * from scratch, never a generic reducing-balance EMI formula. Each row applies the identical
     * {@code standardInstallment.min(outstanding)} rule {@link in.gov.jci.hrms.service.CpfLedgerSyncService
     * #applyTwoPhaseLoanRecovery} already uses when a real payroll recovery posts (principal phase fully
     * recovers {@code outstandingBalance} via {@code monthlyRecoveryPrincipal}-sized installments, final
     * one capped to whatever remains; interest phase then does the same against {@code outstandingInterest}
     * via {@code monthlyRecoveryInterest}) - so a projection computed here can never silently diverge from
     * what actually posts later. The one necessary assumption - every future payroll cycle deducts exactly
     * the standard installment amount, with no missed cycle, no cash settlement, and no rate/policy change
     * in between - is stated explicitly in the response rather than left implicit, per this projection's own
     * accuracy limits; a missed cycle or interim settlement is not reflected here and only becomes visible
     * in the actual posted recovery history afterwards.
     */
    public CpfLoanProjectedScheduleResponse projectRemainingSchedule(Long loanId) {
        CpfLoanApplication loan = findOrThrow(loanId);

        if (loan.getStatus() != CpfLoanApplicationStatus.DISBURSED) {
            return CpfLoanProjectedScheduleResponse.unavailable(
                    "This loan is " + loan.getStatus() + " - a recovery schedule only exists once a loan is DISBURSED");
        }
        if (loan.getRecoveryPhase() == CpfLoanRecoveryPhase.CLOSED) {
            return new CpfLoanProjectedScheduleResponse(true, null,
                    "This loan is fully recovered - no installments remain.", List.of());
        }
        boolean needsPrincipalData = loan.getRecoveryPhase() == CpfLoanRecoveryPhase.PRINCIPAL && loan.getOutstandingBalance().signum() > 0;
        if (needsPrincipalData && (loan.getMonthlyRecoveryPrincipal() == null || loan.getMonthlyRecoveryPrincipal().signum() <= 0)) {
            return CpfLoanProjectedScheduleResponse.unavailable(
                    "No standard principal installment amount is recorded for this loan - its sanction/migration data is incomplete");
        }
        if (loan.getOutstandingInterest().signum() > 0 && (loan.getMonthlyRecoveryInterest() == null || loan.getMonthlyRecoveryInterest().signum() <= 0)) {
            return CpfLoanProjectedScheduleResponse.unavailable(
                    "No standard interest installment amount is recorded for this loan - its sanction/migration data is incomplete");
        }

        List<CpfLoanProjectedInstallmentRow> rows = new java.util.ArrayList<>();
        BigDecimal remainingPrincipal = loan.getOutstandingBalance();
        int principalInstallmentNo = loan.getRecoveredInstallments();
        if (loan.getRecoveryPhase() == CpfLoanRecoveryPhase.PRINCIPAL) {
            while (remainingPrincipal.signum() > 0) {
                principalInstallmentNo++;
                BigDecimal amount = loan.getMonthlyRecoveryPrincipal().min(remainingPrincipal);
                remainingPrincipal = remainingPrincipal.subtract(amount);
                rows.add(new CpfLoanProjectedInstallmentRow(principalInstallmentNo, "PRINCIPAL", amount, remainingPrincipal));
            }
        }

        BigDecimal remainingInterest = loan.getOutstandingInterest();
        int interestInstallmentNo = loan.getRecoveredInterestInstallments();
        while (remainingInterest.signum() > 0) {
            interestInstallmentNo++;
            BigDecimal amount = loan.getMonthlyRecoveryInterest().min(remainingInterest);
            remainingInterest = remainingInterest.subtract(amount);
            rows.add(new CpfLoanProjectedInstallmentRow(interestInstallmentNo, "INTEREST", amount, remainingInterest));
        }

        return new CpfLoanProjectedScheduleResponse(true, null,
                "Projected assuming every future payroll cycle recovers exactly the standard installment amount shown, with no missed cycle, "
                        + "cash settlement, or policy change in between - the actual posted recovery history is authoritative once each cycle runs.",
                rows);
    }

    /**
     * SEC-003 maker != checker (docs/security/MAKER_CHECKER_IMPLEMENTATION.md): the officer who applied
     * for the loan (applicantEmployeeId) may not be the one who sanctions or disburses it, even if that
     * officer holds a role/permission that would otherwise authorize the checker action. Historical loans
     * with no recorded applicantEmployeeId (pre-migration rows) are not retroactively blocked - there is
     * nothing to compare against.
     */
    private void requireDifferentFromApplicant(CpfLoanApplication loan, Long actingOfficerId, String action) {
        Long applicantId = loan.getApplicantEmployeeId();
        if (applicantId != null && applicantId.equals(actingOfficerId)) {
            throw new AccessDeniedException(
                    "CPF Loan Application " + loan.getId() + ": " + action + " cannot be performed by the same employee who applied for it");
        }
    }

    /** Package-visible so CpfApplicationService's bridge (Part 4) can compute the same monthly-recovery figure for a rule-engine-originated loan without re-deriving the formula. */
    BigDecimal computeMonthlyRecovery(BigDecimal amount, int totalInstallments) {
        return amount.divide(BigDecimal.valueOf(totalInstallments), 2, RoundingMode.HALF_UP);
    }

    /**
     * "CPFL/{finYear}/{seq, 4 digits}" - same low-volume, human-paced-workflow rationale as
     * IncomingFundTransferService's own voucher generator for why this isn't advisory-lock-guarded.
     * Package-visible so CpfApplicationService's bridge (Part 4) numbers a rule-engine-originated loan
     * identically to one applied directly through this service, rather than inventing a second scheme.
     */
    String generateLoanApplicationNo() {
        String finYear = IncomingFundTransferService.financialYearFor(LocalDate.now());
        String prefix = "CPFL/" + finYear + "/";
        long seq = loanRepository.countByLoanApplicationNoStartingWith(prefix) + 1;
        return prefix + String.format("%04d", seq);
    }
}
