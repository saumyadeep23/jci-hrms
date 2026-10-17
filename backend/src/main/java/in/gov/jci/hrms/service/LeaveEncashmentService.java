package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EncashmentGateDecisionRequest;
import in.gov.jci.hrms.dto.LeaveEncashmentHistoryResponse;
import in.gov.jci.hrms.dto.LeaveEncashmentRequest;
import in.gov.jci.hrms.dto.LeaveEncashmentResponse;
import in.gov.jci.hrms.entity.ApprovalStatus;
import in.gov.jci.hrms.entity.CareerEventType;
import in.gov.jci.hrms.entity.DaRateHistory;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.EncashmentType;
import in.gov.jci.hrms.entity.EncashmentPaymentRoute;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.LeaveEncashmentApplication;
import in.gov.jci.hrms.entity.LeaveFinancialEvent;
import in.gov.jci.hrms.entity.SupplementaryDisbursement;
import in.gov.jci.hrms.entity.LeaveEntitlementBalance;
import in.gov.jci.hrms.entity.LeaveLedgerEntry;
import in.gov.jci.hrms.entity.LeaveLedgerSource;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DaRateHistoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.LeaveEncashmentApplicationRepository;
import in.gov.jci.hrms.repository.LeaveEntitlementBalanceRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * In-service EL encashment two-gate workflow (PIMS ALMS Phase 2, Section 4):
 * apply() reserves encashable_reserved; hrApprove() (Gate 1) and
 * financeApprove() (Gate 2) must both APPROVE, in that order, before the
 * final debit/payroll-eligible/service-book write happens. Rejecting at
 * either gate releases the reservation - the application itself is never
 * deleted, only marked REJECTED at whichever gate declined it.
 */
@Service
@Transactional(readOnly = true)
public class LeaveEncashmentService {

    private static final String EL_CODE = "EL";
    private static final BigDecimal IN_SERVICE_MINIMUM_DAYS = new BigDecimal("15.00");
    /** CONFIRMED JCI rule: maximum 50% of the authoritative available EL balance, per request, exact fraction (no invented rounding). */
    private static final BigDecimal MAXIMUM_ENCASHMENT_FRACTION = new BigDecimal("0.50");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DAYS_PER_MONTH = new BigDecimal("30");
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter NARRATIVE_DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final LeaveEncashmentApplicationRepository encashmentRepository;
    private final LeaveEntitlementBalanceRepository entitlementBalanceRepository;
    private final LeaveLedgerEntryRepository leaveLedgerEntryRepository;
    private final EmployeeServiceBookRepository serviceBookRepository;
    private final EmployeeRepository employeeRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final RegularPayFixationRepository regularPayFixationRepository;
    private final DaRateHistoryRepository daRateHistoryRepository;
    private StatutoryLeaveLedgerService statutoryLeaveLedgerService;
    private LeaveFinancialRevisionService revisionService;
    private SupplementaryDisbursementService supplementaryService;
    private LeaveServiceBookPostingService serviceBookPosting;
    @Autowired(required = false) void setSupplementaryDisbursementService(SupplementaryDisbursementService value) { this.supplementaryService = value; }
    @Autowired(required = false) void setLeaveServiceBookPostingService(LeaveServiceBookPostingService value) { this.serviceBookPosting = value; }

    public LeaveEncashmentService(LeaveEncashmentApplicationRepository encashmentRepository,
                                   LeaveEntitlementBalanceRepository entitlementBalanceRepository,
                                   LeaveLedgerEntryRepository leaveLedgerEntryRepository,
                                   EmployeeServiceBookRepository serviceBookRepository,
                                   EmployeeRepository employeeRepository,
                                   LeaveTypeRepository leaveTypeRepository,
                                   RegularPayFixationRepository regularPayFixationRepository,
                                   DaRateHistoryRepository daRateHistoryRepository) {
        this.encashmentRepository = encashmentRepository;
        this.entitlementBalanceRepository = entitlementBalanceRepository;
        this.leaveLedgerEntryRepository = leaveLedgerEntryRepository;
        this.serviceBookRepository = serviceBookRepository;
        this.employeeRepository = employeeRepository;
        this.leaveTypeRepository = leaveTypeRepository;
        this.regularPayFixationRepository = regularPayFixationRepository;
        this.daRateHistoryRepository = daRateHistoryRepository;
    }

    @Autowired void setStatutoryLeaveLedgerService(StatutoryLeaveLedgerService value) { this.statutoryLeaveLedgerService=value; }
    @Autowired(required = false) void setLeaveFinancialRevisionService(LeaveFinancialRevisionService value) { this.revisionService = value; }

    /**
     * Admin review (Gate 1/Gate 2 queues): one query for every application (with employee +
     * designation JOIN FETCHed), plus one batched query for every employee's current basic pay -
     * never one query per row for either.
     */
    public List<LeaveEncashmentResponse> listForAdminReview() {
        List<LeaveEncashmentApplication> applications = encashmentRepository.findAllWithEmployeeAndDesignation();
        List<Long> employeeIds = applications.stream().map(a -> a.getEmployee().getId()).distinct().toList();
        Map<Long, BigDecimal> basicPayByEmployeeId = regularPayFixationRepository.findByEmployeeIdInAndCurrentTrue(employeeIds).stream()
                .collect(Collectors.toMap(rpf -> rpf.getEmployee().getId(), RegularPayFixation::getBasicPay, (first, second) -> first));
        return applications.stream()
                // The repository excludes these rows, but retain this guard for alternate repository
                // implementations and mocks: a withdrawn claim must never enter an approval queue.
                .filter(a -> !a.isWithdrawn())
                .map(a -> LeaveEncashmentResponse.from(a, basicPayByEmployeeId.get(a.getEmployee().getId())))
                .toList();
    }

    /**
     * Every encashment application (any gate status) for one employee, enriched with their current
     * basic pay - used both by the EL ledger modal's "under process" hold rows (which don't display
     * basic pay, but there's no harm resolving it) and by mine()/self-service, whose claim cards
     * need it for the "Gross Amount (Basic: ... | DA: ...%)" pill. A single lookup, not the batched
     * one listForAdminReview() uses, since this is already scoped to one employee.
     */
    public List<LeaveEncashmentResponse> listByEmployee(Long employeeId) {
        BigDecimal basicPay = regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(employeeId)
                .map(RegularPayFixation::getBasicPay)
                .orElse(null);
        return encashmentRepository.findByEmployeeId(employeeId).stream()
                .map(a -> LeaveEncashmentResponse.from(a, basicPay))
                .toList();
    }

    /**
     * Month/year-wise sanction history for HR/Finance audit - only applications whose two-gate
     * workflow has actually finished (either fully approved - "SANCTIONED" - or rejected at either
     * gate), filtered on the decision date (Finance's decision, or HR's if HR itself rejected) in
     * IST, matching this codebase's other date-in-IST conventions. month null/0 returns the whole
     * year. There is no separate voucher-numbering system in this schema, so voucherRefNo is a
     * synthesized "ELE-{id}" display value, not a persisted field - flagged here so it's never
     * mistaken for a real finance-issued reference.
     */
    public List<LeaveEncashmentHistoryResponse> listHistory(int year, Integer month) {
        List<LeaveEncashmentApplication> applications = encashmentRepository.findAllWithEmployeeAndDesignation();
        List<Long> employeeIds = applications.stream().map(a -> a.getEmployee().getId()).distinct().toList();
        Map<Long, BigDecimal> basicPayByEmployeeId = regularPayFixationRepository.findByEmployeeIdInAndCurrentTrue(employeeIds).stream()
                .collect(Collectors.toMap(rpf -> rpf.getEmployee().getId(), RegularPayFixation::getBasicPay, (first, second) -> first));

        return applications.stream()
                // A recalled sanction is absent from history only while it is back with Finance.
                // Keep the recall timestamp as immutable audit evidence after a valid re-concurrence;
                // excluding every row with that timestamp would hide the new sanctioned payable.
                .filter(a -> a.getFinanceRecalledAt() == null || a.getFinanceApprovalStatus() != ApprovalStatus.PENDING)
                .filter(this::isFinalized)
                .filter(a -> matchesYearMonth(decisionDate(a), year, month))
                .map(a -> LeaveEncashmentHistoryResponse.from(a, basicPayByEmployeeId.get(a.getEmployee().getId()), resolveStatus(a)))
                .toList();
    }

    private boolean isFinalized(LeaveEncashmentApplication application) {
        if (application.getHrApprovalStatus() == ApprovalStatus.PENDING) {
            return false;
        }
        if (application.getHrApprovalStatus() == ApprovalStatus.REJECTED) {
            return true;
        }
        return application.getFinanceApprovalStatus() != ApprovalStatus.PENDING;
    }

    private String resolveStatus(LeaveEncashmentApplication application) {
        if (application.getHrApprovalStatus() == ApprovalStatus.REJECTED
                || application.getFinanceApprovalStatus() == ApprovalStatus.REJECTED) {
            return "REJECTED";
        }
        return "SANCTIONED";
    }

    private Instant decisionDate(LeaveEncashmentApplication application) {
        return application.getFinanceApprovedAt() != null ? application.getFinanceApprovedAt() : application.getHrApprovedAt();
    }

    private boolean matchesYearMonth(Instant decisionInstant, int year, Integer month) {
        if (decisionInstant == null) {
            return false;
        }
        LocalDate decisionDate = decisionInstant.atZone(IST).toLocalDate();
        if (decisionDate.getYear() != year) {
            return false;
        }
        return month == null || month == 0 || decisionDate.getMonthValue() == month;
    }

    /** SEC-006 remediation (docs/security/SEC_001_002_REMEDIATION.md pattern): same defense-in-depth shape as MobilePunchService.create()/AttendanceRegularizationService.submit(). */
    @Transactional
    public LeaveEncashmentResponse apply(LeaveEncashmentRequest request, Long callerEmployeeId, boolean onBehalfOfOthersPermitted) {
        if (!onBehalfOfOthersPermitted && !request.employeeId().equals(callerEmployeeId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Not authorized to apply for leave encashment for employee " + request.employeeId() + " on behalf of another employee");
        }
        Employee employee = employeeRepository.findById(request.employeeId())
                .orElseThrow(() -> new EmployeeNotFoundException(request.employeeId()));

        if (request.encashmentType() == EncashmentType.IN_SERVICE_EL) {
            enforceOncePerCalendarYear(employee, LocalDate.now().getYear());

            // CONFIRMED JCI rule: minimum 15 days PER REQUEST. There is no cumulative mode and no residual EL reserve: post-encashment EL is simply
            // the locked pre-encashment balance minus the days encashed (non-negative, reservation-aware).
            if (request.elDaysClaimed().compareTo(IN_SERVICE_MINIMUM_DAYS) < 0) {
                throw new BusinessRuleViolationException(
                        "In-service EL encashment requires at least " + IN_SERVICE_MINIMUM_DAYS + " days claimed");
            }
            if (request.hplDaysClaimed() != null && request.hplDaysClaimed().compareTo(BigDecimal.ZERO) != 0) {
                throw new BusinessRuleViolationException("In-service EL encashment cannot include HPL days");
            }
        }

        LeaveEncashmentApplication application = new LeaveEncashmentApplication(
                employee, request.encashmentType(), request.elDaysClaimed(), request.hplDaysClaimed());
        applyEmolumentsSnapshot(application, employee, request.elDaysClaimed(), LocalDate.now());
        LeaveType el=leaveTypeRepository.findByCode(EL_CODE).orElseThrow(()->new BusinessRuleViolationException("EL leave type is not configured"));
        int year=LocalDate.now().getYear();
        if(statutoryLeaveLedgerService!=null && statutoryLeaveLedgerService.isReconciliationRequired(employee.getId(),el.getId(),year)) throw new BusinessRuleViolationException("LEAVE_RECONCILIATION_REQUIRED");
        if(statutoryLeaveLedgerService!=null && statutoryLeaveLedgerService.isActive(employee.getId(),el.getId(),year)) {
            if (request.encashmentType() == EncashmentType.IN_SERVICE_EL) {
                // Sufficiency first, cap second: a genuinely insufficient balance must still surface as
                // InsufficientLeaveBalanceException, not be masked by the 50% cap (which is always <= the
                // balance itself, so it would otherwise fire first for every insufficient-balance case).
                BigDecimal available = statutoryLeaveLedgerService.unifiedAvailable(employee.getId(), el.getId(), year);
                if (request.elDaysClaimed().compareTo(available) > 0) {
                    throw new InsufficientLeaveBalanceException("Insufficient unified EL balance: available " + available + ", claimed " + request.elDaysClaimed());
                }
                enforceMaximumEncashment(available, request.elDaysClaimed());
            }
            statutoryLeaveLedgerService.reserveEncashment(application,el,year,request.elDaysClaimed());
        } else {
            LeaveEntitlementBalance balance = resolveElBalance(employee.getId(), year);
            if (request.elDaysClaimed().compareTo(balance.getAvailableBalance()) > 0) throw new InsufficientLeaveBalanceException("Insufficient EL balance: available " + balance.getAvailableBalance() + ", claimed " + request.elDaysClaimed());
            if (request.encashmentType() == EncashmentType.IN_SERVICE_EL) {
                enforceMaximumEncashment(balance.getAvailableBalance(), request.elDaysClaimed());
            }
            balance.setEncashableReserved(balance.getEncashableReserved().add(request.elDaysClaimed()));balance.setEncashableAvailable(balance.getEncashableAvailable().subtract(request.elDaysClaimed()));balance.setAvailableBalance(balance.getAvailableBalance().subtract(request.elDaysClaimed()));entitlementBalanceRepository.saveAndFlush(balance);
        }
        return LeaveEncashmentResponse.from(encashmentRepository.saveAndFlush(application));
    }

    /**
     * Statutory once-per-calendar-year rule for in-service EL encashment: an employee may not have
     * more than one not-yet-rejected, not-validly-withdrawn IN_SERVICE_EL application in the same
     * calendar year (by created_at, in IST - there is no separate "applied date" column). A
     * validly withdrawn application (withdrawn while still PENDING at both gates - see withdraw())
     * frees up the year exactly like a rejection does; it was never sanctioned and never decided.
     * SUPERANNUATION/SEPARATION encashments are one-time terminal events tied to leaving service,
     * not a recurring yearly claim, so this rule is scoped to IN_SERVICE_EL only - see the caller.
     */
    private void enforceOncePerCalendarYear(Employee employee, int year) {
        encashmentRepository.findByEmployeeId(employee.getId()).stream()
                .filter(a -> a.getEncashmentType() == EncashmentType.IN_SERVICE_EL)
                .filter(a -> a.getHrApprovalStatus() != ApprovalStatus.REJECTED)
                .filter(a -> a.getFinanceApprovalStatus() != ApprovalStatus.REJECTED)
                .filter(a -> !a.isWithdrawn())
                .filter(a -> a.getCreatedAt().atZone(IST).getYear() == year)
                .findFirst()
                .ifPresent(existing -> {
                    throw new BusinessRuleViolationException(String.format(
                            "In-service Earned Leave encashment can only be availed once in a calendar year. "
                                    + "A claim (ELE-%d) is already active or sanctioned for %d.",
                            existing.getId(), year));
                });
    }

    /**
     * CONFIRMED JCI rule (E3): an in-service EL encashment request may not exceed 50% of the
     * authoritative available EL ledger balance at the point of application (frozen at apply() time,
     * same as the pay snapshot - see applyEmolumentsSnapshot()). Exact fraction, no rounding.
     */
    private void enforceMaximumEncashment(BigDecimal availableEl, BigDecimal requestedDays) {
        BigDecimal maximumEncashable = availableEl.multiply(MAXIMUM_ENCASHMENT_FRACTION);
        if (requestedDays.compareTo(maximumEncashable) > 0) {
            throw new BusinessRuleViolationException(
                    "In-service EL encashment cannot exceed 50% of the authoritative available EL balance: "
                            + "available " + availableEl + ", maximum encashable " + maximumEncashable
                            + ", claimed " + requestedDays);
        }
    }

    /**
     * CPSE formula: Monthly Emoluments = Basic + DA; Daily Emoluments = that / 30; Gross = Daily *
     * days claimed. Snapshotted once here (apply() time) rather than recomputed on every read, so
     * a later DA revision doesn't silently change what an already-submitted claim quotes - see
     * checkForRetroactiveArrear() for how a genuine retroactive hike is handled instead.
     */
    private void applyEmolumentsSnapshot(LeaveEncashmentApplication application, Employee employee,
                                          BigDecimal daysClaimed, LocalDate asOfDate) {
        RegularPayFixation fixation = regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(employee.getId())
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Employee " + employee.getId() + " has no current pay fixation; cannot compute encashment emoluments"));
        GradeScaleMaster gradeScale = fixation.getGradeScale();
        DaRateHistory daRate = daRateHistoryRepository
                .findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(gradeScale.getScaleType(), asOfDate)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No active DA rate configured for scale type " + gradeScale.getScaleType() + " as of " + asOfDate));

        application.setDaRateApplied(daRate.getDaPercentage());
        application.setDaEffectiveDate(daRate.getEffectiveFrom());
        application.setGrossAmount(computeGrossAmount(fixation.getBasicPay(), daRate.getDaPercentage(), daysClaimed));
        // Frozen pay snapshot: the retrospective-arrear engine and the Service Book read THIS, never the current fixation.
        application.freezePaySnapshot(fixation.getBasicPay(),
                fixation.getBasicPay().multiply(daRate.getDaPercentage()).divide(HUNDRED, 2, RoundingMode.HALF_UP),
                DAYS_PER_MONTH.intValue(), LeaveFinancialRevisionService.FORMULA_VERSION, asOfDate);
    }

    private BigDecimal computeGrossAmount(BigDecimal basicPay, BigDecimal daPercentage, BigDecimal daysClaimed) {
        BigDecimal monthlyEmoluments = basicPay.add(basicPay.multiply(daPercentage).divide(HUNDRED, 10, RoundingMode.HALF_UP));
        BigDecimal dailyEmoluments = monthlyEmoluments.divide(DAYS_PER_MONTH, 10, RoundingMode.HALF_UP);
        return dailyEmoluments.multiply(daysClaimed).setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional
    public LeaveEncashmentResponse hrApprove(Long id, EncashmentGateDecisionRequest decision, Long approverEmployeeId) {
        LeaveEncashmentApplication application = findOrThrow(id);
        requireNotWithdrawn(application);
        requireGateStatus(application.getHrApprovalStatus(), "HR");
        requireNotApplicant(application, approverEmployeeId);

        if (Boolean.TRUE.equals(decision.approve())) {
            application.setHrApprovalStatus(ApprovalStatus.APPROVED);
        } else {
            application.setHrApprovalStatus(ApprovalStatus.REJECTED);
            releaseReservation(application);
        }
        application.setHrApprovedBy(resolveApprover(approverEmployeeId));
        application.setHrApprovedAt(Instant.now());
        application.setHrRemarks(decision.remarks());
        return LeaveEncashmentResponse.from(application);
    }

    @Transactional
    public LeaveEncashmentResponse financeApprove(Long id, EncashmentGateDecisionRequest decision, Long approverEmployeeId) {
        LeaveEncashmentApplication application = findOrThrow(id);
        requireNotWithdrawn(application);
        if (application.getHrApprovalStatus() != ApprovalStatus.APPROVED) {
            throw new BusinessRuleViolationException(
                    "Encashment application " + id + " requires HR (Gate 1) approval before Finance (Gate 2) can act");
        }
        requireGateStatus(application.getFinanceApprovalStatus(), "Finance");
        requireNotApplicant(application, approverEmployeeId);
        if (approverEmployeeId != null && application.getHrApprovedBy() != null && approverEmployeeId.equals(application.getHrApprovedBy().getId())) {
            throw new BusinessRuleViolationException("FINANCIAL_APPROVAL_CONFLICT: the Finance approver must differ from the HR verifier");
        }
        // Finalisation writes related financial and service-book records. They must see the
        // complete Finance decision (officer, timestamp and remarks), rather than a half-built
        // application which is only stamped after those records have been created.
        application.setFinanceApprovedBy(resolveApprover(approverEmployeeId));
        application.setFinanceApprovedAt(Instant.now());
        application.setFinanceRemarks(decision.remarks());

        if (Boolean.TRUE.equals(decision.approve())) {
            if (application.getFinanceRecalledAt() != null) application.reopenForFinanceReview();
            ensurePendingReservation(application);
            recordFinanceSanction(application, decision);
            application.setFinanceApprovalStatus(ApprovalStatus.APPROVED);
            try {
                finalizeEncashment(application);
                // Flush inside this governed operation. This makes a constraint or linked-record
                // failure rollback here and return a usable Finance message instead of an opaque
                // HTTP 500 after the controller has already returned.
                encashmentRepository.saveAndFlush(application);
            } catch (BusinessRuleViolationException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                throw new BusinessRuleViolationException("Finance concurrence could not be posted; no EL or payment change was saved. " + conciseFailure(ex));
            }
        } else {
            application.setFinanceApprovalStatus(ApprovalStatus.REJECTED);
            releaseReservation(application);
        }
        return LeaveEncashmentResponse.from(application);
    }

    private void recordFinanceSanction(LeaveEncashmentApplication application, EncashmentGateDecisionRequest decision) {
        BigDecimal calculated = application.getGrossAmount();
        BigDecimal gross = decision.sanctionedGrossAmount() == null ? calculated : decision.sanctionedGrossAmount();
        BigDecimal tds = decision.tdsAmount() == null ? BigDecimal.ZERO : decision.tdsAmount();
        if (gross == null || gross.signum() <= 0) throw new BusinessRuleViolationException("FINANCE_SANCTIONED_AMOUNT_REQUIRED");
        if (tds.signum() < 0 || tds.compareTo(gross) > 0) throw new BusinessRuleViolationException("TDS must be between zero and the sanctioned gross amount.");
        if (decision.paymentRoute() == null) throw new BusinessRuleViolationException("FINANCE_PAYMENT_ROUTE_REQUIRED");
        if (decision.paymentRoute() == EncashmentPaymentRoute.PAYROLL && (decision.payrollYear() == null || decision.payrollMonth() == null || decision.payrollMonth() < 1 || decision.payrollMonth() > 12))
            throw new BusinessRuleViolationException("A valid payroll month and year are required for the payroll payment route.");
        application.recordFinanceSanction(gross, tds, decision.paymentRoute(), decision.payrollYear(), decision.payrollMonth());
    }

    /** Gate 2 approval: debit encashable_current, mark payroll-eligible, and write the digital-service-book entry - all in the same transaction as the Finance decision itself. */
    private void finalizeEncashment(LeaveEncashmentApplication application) {
        LeaveType el=leaveTypeRepository.findByCode(EL_CODE).orElseThrow(()->new BusinessRuleViolationException("EL leave type is not configured"));
        if(application.getUnifiedReservedBufferDays()!=null || application.getUnifiedReservedPermanentDays()!=null) {
            statutoryLeaveLedgerService.finalizeEncashment(application,el,LocalDate.now().getYear(),application.getFinanceApprovedBy());
            // P3: unified-account arrears are NOT auto-topped-up here; a retrospective revision goes through LeaveFinancialRevisionService (verify/approve/disburse, cumulative, never a leave debit).
            application.setPayrollEligible(application.getFinancePaymentRoute() == EncashmentPaymentRoute.PAYROLL);
            if (revisionService != null) revisionService.trackOriginalInService(application, application.getFinanceApprovedBy());
            application.setServiceBookEntry(writeSanctionServiceBookEntry(application));
            routeSelectedPayment(application);return;
        }
        LeaveEntitlementBalance balance = resolveElBalance(application.getEmployee().getId(), LocalDate.now().getYear());
        BigDecimal amount = application.getElDaysClaimed();

        balance.setEncashableReserved(balance.getEncashableReserved().subtract(amount));
        balance.setEncashableCurrent(balance.getEncashableCurrent().subtract(amount));
        balance.setEncashableEncashed(balance.getEncashableEncashed().add(amount));
        balance.setEncashedDays(balance.getEncashedDays().add(amount));
        balance.setCurrentBalance(balance.getCurrentBalance().subtract(amount));
        entitlementBalanceRepository.saveAndFlush(balance);

        checkForRetroactiveArrear(application);

        LeaveLedgerEntry entry = new LeaveLedgerEntry(application.getEmployee(), balance.getLeaveType(), LocalDate.now(),
                amount.negate(), "EL encashment debit (" + application.getEncashmentType() + ") - application " + application.getId(),
                LeaveLedgerSource.EL_ENCASHMENT_DEBIT);
        application.setStatutoryDebitEntry(leaveLedgerEntryRepository.saveAndFlush(entry));

        application.setPayrollEligible(application.getFinancePaymentRoute() == EncashmentPaymentRoute.PAYROLL);
        application.setServiceBookEntry(writeSanctionServiceBookEntry(application));
        routeSelectedPayment(application);
    }

    private void routeSelectedPayment(LeaveEncashmentApplication application) {
        if (application.getFinancePaymentRoute() == EncashmentPaymentRoute.SUPPLEMENTARY_BILL && supplementaryService != null && revisionService != null) {
            LeaveFinancialEvent event = revisionService.trackOriginalInService(application, application.getFinanceApprovedBy());
            supplementaryService.createFor(SupplementaryDisbursement.IN_SERVICE_ORIGINAL, application.getId(), "ELE-" + application.getId(), event,
                    application.getEmployee(), application.getFinanceNetAmount(), application.getFinanceApprovedBy(), false);
            application.setPayrollEligible(false);
            return;
        }
        routeToSupplementaryIfNonActive(application);
    }

    /**
     * Structured statutory e-Service Book record for the sanction itself (a second, separate entry
     * gets written later - see recordArrearClearance() - only if/when an arrear is actually disbursed
     * through payroll). event_type is kept as the pre-existing EARNED_LEAVE_ENCASHABLE label, not a
     * new "LEAVE_ENCASHMENT" one, deliberately: event_type is free-text (no enum/CHECK constraint - see
     * that entity's own javadoc), and introducing a second label for the same event would fragment any
     * future report that filters or groups on it.
     */
    private EmployeeServiceBook writeSanctionServiceBookEntry(LeaveEncashmentApplication application) {
        Employee employee = application.getEmployee();
        LocalDate sanctionDate = LocalDate.now();
        String sanctionRef = "ELE-" + application.getId();
        // Frozen snapshot first (V109); the live fixation is only a fallback for pre-V109 rows.
        BigDecimal basicPay = application.getBasicPayApplied() != null ? application.getBasicPayApplied()
                : regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(employee.getId()).map(RegularPayFixation::getBasicPay).orElse(null);
        BigDecimal daRate = application.getDaRateApplied();
        BigDecimal daAmount = basicPay != null && daRate != null
                ? basicPay.multiply(daRate).divide(HUNDRED, 2, RoundingMode.HALF_UP)
                : null;

        String narrative = String.format(
                "Sanctioned in-service encashment of %s days of Earned Leave. Gross Amount: Rs.%s "
                        + "(Basic Pay: Rs.%s, DA @ %s%%: Rs.%s). Sanction Ref: %s dated %s.",
                application.getElDaysClaimed(), application.getGrossAmount(), basicPay, daRate, daAmount,
                sanctionRef, NARRATIVE_DATE_FORMAT.format(sanctionDate));

        EmployeeServiceBook serviceBookEntry = new EmployeeServiceBook(employee, sanctionDate, CareerEventType.EARNED_LEAVE_ENCASHABLE.name());
        serviceBookEntry.setOrderNumber(sanctionRef);
        serviceBookEntry.setOrderDate(sanctionDate);
        serviceBookEntry.setBasicPay(basicPay);
        serviceBookEntry.setDaysEncashed(application.getElDaysClaimed());
        serviceBookEntry.setDaRate(daRate);
        serviceBookEntry.setGrossAmount(application.getGrossAmount());
        // eventDescription is left null (not the old "Leave Account / Encashments" placeholder) -
        // both service-book views derive a dynamic "{days} Days Earned Leave Encashment" title from
        // daysEncashed instead, and render this structured narrative from remarks in full.
        serviceBookEntry.setRemarks(narrative);
        serviceBookEntry.setMigrated(false);
        Long ledgerEntryId = application.getStatutoryDebitEntry() != null ? application.getStatutoryDebitEntry().getId() : null;
        Long originalEventId = revisionService != null ? revisionService.trackOriginalInService(application, application.getFinanceApprovedBy()).getId() : null;
        serviceBookEntry.linkLeaveSource("IN_SERVICE_EL_ENCASHMENT", application.getId(), ledgerEntryId, originalEventId, null);
        return serviceBookRepository.saveAndFlush(serviceBookEntry);
    }

    /** Written once an arrear actually clears payroll (PayrollRunService.finalizeRun()) - references the original sanction so the two entries read as one continuous record. */
    void recordArrearClearance(LeaveEncashmentApplication application, int payrollCycleYear, int payrollCycleMonth) {
        String sanctionRef = "ELE-" + application.getId();
        LocalDate clearanceDate = LocalDate.now();
        String narrative = String.format(
                "DA arrear of Rs.%s cleared against Sanction Ref: %s (in-service EL encashment, %s days) - disbursed in payroll cycle %d-%02d.",
                application.getArrearAmount(), sanctionRef, application.getElDaysClaimed(), payrollCycleYear, payrollCycleMonth);

        EmployeeServiceBook entry = new EmployeeServiceBook(application.getEmployee(), clearanceDate, CareerEventType.EARNED_LEAVE_ENCASHABLE.name());
        entry.setOrderNumber(sanctionRef);
        entry.setOrderDate(clearanceDate);
        entry.setDaysEncashed(application.getElDaysClaimed());
        entry.setGrossAmount(application.getArrearAmount());
        entry.setEventDescription("Leave Account / Encashments - Arrear Clearance");
        entry.setRemarks(narrative);
        entry.setMigrated(false);
        serviceBookRepository.saveAndFlush(entry);
    }

    /**
     * A DA rate revised upward with retroactive effect between apply() and Finance's sanction is a
     * real, expected occurrence (DA hikes are routinely notified after their effective date) - this
     * tops up what the claim owes rather than silently paying the stale, now-understated rate.
     * Never fires backward (a lower current rate than daRateApplied is left alone - the employee
     * keeps the rate they were quoted, they're never charged a retroactive cut).
     */
    private void checkForRetroactiveArrear(LeaveEncashmentApplication application) {
        if (application.getDaRateApplied() == null) {
            return; // pre-V63 rows with no snapshot to compare against
        }
        RegularPayFixation fixation = regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(application.getEmployee().getId())
                .orElse(null);
        if (fixation == null) {
            return;
        }
        Optional<DaRateHistory> currentDaRate = daRateHistoryRepository
                .findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        fixation.getGradeScale().getScaleType(), LocalDate.now());
        if (currentDaRate.isEmpty() || currentDaRate.get().getDaPercentage().compareTo(application.getDaRateApplied()) <= 0) {
            return;
        }

        BigDecimal rateDelta = currentDaRate.get().getDaPercentage().subtract(application.getDaRateApplied());
        BigDecimal dailyDelta = fixation.getBasicPay().multiply(rateDelta).divide(HUNDRED, 10, RoundingMode.HALF_UP)
                .divide(DAYS_PER_MONTH, 10, RoundingMode.HALF_UP);
        application.setArrearAmount(dailyDelta.multiply(application.getElDaysClaimed()).setScale(2, RoundingMode.HALF_UP));
        application.setArrearDaRateDiff(rateDelta);
        application.setArrearSettled(false);
    }

    private void releaseReservation(LeaveEncashmentApplication application) {
        if(application.getUnifiedReservedBufferDays()!=null || application.getUnifiedReservedPermanentDays()!=null) {
            LeaveType el=leaveTypeRepository.findByCode(EL_CODE).orElseThrow(()->new BusinessRuleViolationException("EL leave type is not configured"));statutoryLeaveLedgerService.releaseEncashment(application,el,LocalDate.now().getYear());return;
        }
        LeaveEntitlementBalance balance = resolveElBalance(application.getEmployee().getId(), LocalDate.now().getYear());
        balance.setEncashableReserved(balance.getEncashableReserved().subtract(application.getElDaysClaimed()));
        balance.setEncashableAvailable(balance.getEncashableAvailable().add(application.getElDaysClaimed()));
        balance.setAvailableBalance(balance.getAvailableBalance().add(application.getElDaysClaimed()));
        entitlementBalanceRepository.saveAndFlush(balance);
    }

    /**
     * Post-approval correction (P3): only while nothing has been paid or attached to a payroll run. Posts a linked immutable EL_ENCASHMENT_REVERSAL
     * (reversal_of = the original debit; the debit row is never touched), returns the days to the same unified pool, withdraws payroll eligibility and
     * reverses the original payable identity. Once disbursed, correction is a financial recovery, not a leave reversal, and is refused here.
     */
    @Transactional
    public LeaveEncashmentResponse reverseApproved(Long id, String reason, Long actorEmployeeId) {
        LeaveEncashmentApplication application = findOrThrow(id);
        if (application.isReversed()) return LeaveEncashmentResponse.from(application);
        if (application.getFinanceApprovalStatus() != ApprovalStatus.APPROVED || application.getStatutoryDebitEntry() == null) throw new BusinessRuleViolationException("ENCASHMENT_NOT_POSTED");
        if (application.isPayrollProcessed() || application.getPayrollRun() != null) throw new BusinessRuleViolationException("ENCASHMENT_ALREADY_IN_PAYROLL_REVERSAL_REQUIRES_FINANCIAL_RECOVERY");
        if (supplementaryService != null && supplementaryService.hasPaidInServiceEncashment(application.getId())) throw new BusinessRuleViolationException("ENCASHMENT_ALREADY_PAID_BY_SUPPLEMENTARY_BILL_REVERSAL_REQUIRES_FINANCIAL_RECOVERY");
        requireNotApplicant(application, actorEmployeeId);
        if (application.getFinanceApprovedBy() == null || !application.getFinanceApprovedBy().getId().equals(actorEmployeeId)) throw new BusinessRuleViolationException("Only the Finance official who sanctioned this encashment may recall it.");
        LeaveType el = leaveTypeRepository.findByCode(EL_CODE).orElseThrow(() -> new BusinessRuleViolationException("EL leave type is not configured"));
        Employee actor = resolveApprover(actorEmployeeId);
        LeaveLedgerEntry reversalEntry = (application.getUnifiedReservedBufferDays() != null || application.getUnifiedReservedPermanentDays() != null)
                ? statutoryLeaveLedgerService.reverseEncashment(application, el, actor) : reverseLegacyEncashment(application, el);
        application.markReversed(reversalEntry, reason);
        application.markFinanceRecalled(reason);
        application.reopenForFinanceReview();
        // A recalled sanction returns to Finance as an active claim. Recreate its reservation
        // immediately so the UI's "Under Process (Hold)" and the persisted EL balance agree.
        // Without this, the next concurrence attempts to consume a zero reservation.
        reserveForReopenedFinanceReview(application, el);
        if (revisionService != null) revisionService.reverseOriginalInService(application.getId());
        // Service Book keeps the original sanction entry and records the reversal as its own compensating entry (same transaction; once per application).
        if (serviceBookPosting != null && application.getServiceBookEntry() != null) {
            serviceBookPosting.postEncashmentReversal(application.getServiceBookEntry(), "In-service Earned Leave encashment",
                    LeaveServiceBookPostingService.IN_SERVICE_ENCASHMENT_REVERSAL_SOURCE, application.getId(), reversalEntry == null ? null : reversalEntry.getId(), reason,
                    actor == null ? null : actor.getEmployeeCode());
        }
        return LeaveEncashmentResponse.from(application);
    }

    private LeaveLedgerEntry reverseLegacyEncashment(LeaveEncashmentApplication application, LeaveType el) {
        LeaveEntitlementBalance balance = resolveElBalance(application.getEmployee().getId(), application.getStatutoryDebitEntry().getEntryDate().getYear());
        BigDecimal amount = application.getElDaysClaimed();
        balance.setCurrentBalance(balance.getCurrentBalance().add(amount)); balance.setAvailableBalance(balance.getAvailableBalance().add(amount));
        balance.setEncashableCurrent(balance.getEncashableCurrent().add(amount)); balance.setEncashableAvailable(balance.getEncashableAvailable().add(amount));
        balance.setEncashableEncashed(balance.getEncashableEncashed().subtract(amount)); balance.setEncashedDays(balance.getEncashedDays().subtract(amount));
        entitlementBalanceRepository.saveAndFlush(balance);
        LeaveLedgerEntry reversal = new LeaveLedgerEntry(application.getEmployee(), el, LocalDate.now(), amount, "EL encashment reversal - application " + application.getId(), LeaveLedgerSource.EL_ENCASHMENT_REVERSAL);
        reversal.setReversalOf(application.getStatutoryDebitEntry());
        return leaveLedgerEntryRepository.saveAndFlush(reversal);
    }

    private void reserveForReopenedFinanceReview(LeaveEncashmentApplication application, LeaveType el) {
        int year = LocalDate.now().getYear();
        BigDecimal amount = application.getElDaysClaimed();
        if (application.getUnifiedReservedBufferDays() != null || application.getUnifiedReservedPermanentDays() != null) {
            statutoryLeaveLedgerService.reserveEncashment(application, el, year, amount);
            return;
        }
        LeaveEntitlementBalance balance = resolveElBalance(application.getEmployee().getId(), year);
        if (balance.getAvailableBalance().compareTo(amount) < 0) {
            throw new InsufficientLeaveBalanceException("Insufficient EL balance to hold recalled encashment: available "
                    + balance.getAvailableBalance() + ", required " + amount);
        }
        balance.setEncashableReserved(balance.getEncashableReserved().add(amount));
        balance.setEncashableAvailable(balance.getEncashableAvailable().subtract(amount));
        balance.setAvailableBalance(balance.getAvailableBalance().subtract(amount));
        entitlementBalanceRepository.saveAndFlush(balance);
    }

    /**
     * Defensive repair for a claim recalled by an earlier deployment: those rows were returned to
     * Finance without recreating their EL reservation. New recalls are fixed at recall time above;
     * this check makes the repair idempotent and lets already-pending claims be concurred safely.
     */
    private void ensurePendingReservation(LeaveEncashmentApplication application) {
        if (application.getUnifiedReservedBufferDays() != null || application.getUnifiedReservedPermanentDays() != null) return;
        LeaveEntitlementBalance balance = resolveElBalance(application.getEmployee().getId(), LocalDate.now().getYear());
        BigDecimal amount = application.getElDaysClaimed();
        BigDecimal reserved = balance.getEncashableReserved();
        int comparison = reserved.compareTo(amount);
        if (comparison == 0) return;
        if (comparison > 0) throw new BusinessRuleViolationException("EL reservation exceeds the encashment claim for application " + application.getId());
        BigDecimal shortfall = amount.subtract(reserved);
        if (balance.getAvailableBalance().compareTo(shortfall) < 0) {
            throw new InsufficientLeaveBalanceException("Insufficient EL balance to restore the pending encashment hold: available "
                    + balance.getAvailableBalance() + ", required " + shortfall);
        }
        balance.setEncashableReserved(reserved.add(shortfall));
        balance.setEncashableAvailable(balance.getEncashableAvailable().subtract(shortfall));
        balance.setAvailableBalance(balance.getAvailableBalance().subtract(shortfall));
        entitlementBalanceRepository.saveAndFlush(balance);
    }

    /**
     * Employee-initiated withdrawal (rules E7/E8): only while BOTH gates are still PENDING - once
     * either HR or Finance has decided it, it's a sanction or a rejection, not a pending request, and
     * the employee has no unilateral undo (they must ask HR/Finance to reject it instead). Releases
     * the reserved EL back to the balance/unified pool exactly like a rejection does. Unlike a merely
     * "active" application, a validly withdrawn one does not block a fresh application in the same
     * calendar year - see enforceOncePerCalendarYear(). Only the applicant themselves may withdraw
     * their own application - there is no on-behalf-of-others withdrawal.
     */
    @Transactional
    public LeaveEncashmentResponse withdraw(Long id, String reason, Long callerEmployeeId) {
        LeaveEncashmentApplication application = findOrThrow(id);
        if (callerEmployeeId == null || !callerEmployeeId.equals(application.getEmployee().getId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Not authorized to withdraw another employee's encashment application");
        }
        if (application.isWithdrawn()) {
            return LeaveEncashmentResponse.from(application);
        }
        if (application.getHrApprovalStatus() != ApprovalStatus.PENDING
                || application.getFinanceApprovalStatus() != ApprovalStatus.PENDING) {
            throw new BusinessRuleViolationException(
                    "Encashment application " + id + " can no longer be withdrawn - "
                            + "it has already been decided at the HR or Finance gate");
        }
        releaseReservation(application);
        application.markWithdrawn(reason);
        return LeaveEncashmentResponse.from(application);
    }

    /**
     * CONFIRMED routing: an ACTIVE employee's approved in-service encashment is paid by salary payroll (payroll consumes the approved financial event and
     * never recalculates leave); a non-active (retired/separated) payee goes to the supplementary disbursement route - no reactivation, no leave effect,
     * no salary payroll. Idempotent; also called by payroll compute for a payee who separated after approval.
     */
    @Transactional
    public void routeToSupplementaryIfNonActive(LeaveEncashmentApplication application) {
        if (supplementaryService == null || revisionService == null || application.getGrossAmount() == null
                || SupplementaryDisbursementService.isPayrollActive(application.getEmployee())) return;
        LeaveFinancialEvent original = revisionService.trackOriginalInService(application, application.getFinanceApprovedBy());
        supplementaryService.createFor(SupplementaryDisbursement.IN_SERVICE_ORIGINAL, application.getId(), "ELE-" + application.getId(), original,
                application.getEmployee(), application.getGrossAmount(), application.getFinanceApprovedBy(), false);
        application.setPayrollEligible(false);
    }

    private void requireNotApplicant(LeaveEncashmentApplication application, Long approverEmployeeId) {
        if (approverEmployeeId != null && approverEmployeeId.equals(application.getEmployee().getId())) {
            throw new BusinessRuleViolationException("FINANCIAL_APPROVAL_CONFLICT: an employee cannot approve their own encashment claim");
        }
    }

    private void requireGateStatus(ApprovalStatus status, String gateName) {
        if (status != ApprovalStatus.PENDING) {
            throw new BusinessRuleViolationException(gateName + " gate has already been decided (" + status + ")");
        }
    }

    private void requireNotWithdrawn(LeaveEncashmentApplication application) {
        if (application.isWithdrawn()) {
            throw new BusinessRuleViolationException(
                    "Encashment application " + application.getId() + " was withdrawn and cannot be approved or rejected");
        }
    }

    private Employee resolveApprover(Long approverEmployeeId) {
        if (approverEmployeeId == null) {
            return null;
        }
        return employeeRepository.findById(approverEmployeeId).orElse(null);
    }

    private String conciseFailure(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage();
        if (message == null || message.isBlank()) return "Please contact the system administrator with application reference ELE.";
        return message.length() > 400 ? message.substring(0, 400) : message;
    }

    private LeaveEntitlementBalance resolveElBalance(Long employeeId, int year) {
        LeaveType el = leaveTypeRepository.findByCode(EL_CODE)
                .orElseThrow(() -> new BusinessRuleViolationException("EL leave type is not configured"));
        return entitlementBalanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId, el.getId(), year)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No EL entitlement balance provisioned for employee " + employeeId + ", year " + year));
    }

    private LeaveEncashmentApplication findOrThrow(Long id) {
        return encashmentRepository.findForUpdate(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Leave Encashment Application", id));
    }
}
