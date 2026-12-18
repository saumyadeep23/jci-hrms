package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveApplicationPreviewRequest;
import in.gov.jci.hrms.dto.LeaveApplicationPreviewResponse;
import in.gov.jci.hrms.dto.LeaveApplicationRequest;
import in.gov.jci.hrms.dto.LeaveApplicationResponse;
import in.gov.jci.hrms.dto.LeaveRoutingActionResponse;
import in.gov.jci.hrms.dto.LeaveSanctionHistoryResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.CombinedLeaveGroup;
import in.gov.jci.hrms.entity.LeaveActionType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationAction;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveAuthorityState;
import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.entity.LeaveWorkflowStage;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationActionRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Implements the FR-LV.5 leave-balance-reservation workflow:
 * create() -> DRAFT (no balance impact; CCS 1972 validation and the
 * authoritative debitable-days figure come from LeaveValidationService)
 * submit() -> PENDING_APPROVAL: verifies available balance
 * (credited - used - reserved >= requested), reserves it, and resolves an
 * approver via SupervisorResolutionService (FR-DOA.5/6)
 * approve() -> APPROVED: moves the reservation into used_days
 * reject()/cancel() -> REJECTED/CANCELLED: releases the reservation
 *
 * Commuted Leave is a special case throughout submit/approve/reject/cancel:
 * the application itself keeps its own Commuted LeaveType (for correct
 * display/audit), but every balance touch actually debits 2x the
 * application's totalDays from the HPL balance instead - see
 * resolveDebitTarget().
 */
@Service
@Transactional(readOnly = true)
public class LeaveApplicationService {

    private static final String ENTITY_NAME = "Leave Application";
    private static final String COMMUTED_LEAVE_CODE = "COMMUTED";
    private static final String HPL_LEAVE_CODE = "HPL";
    private static final String RESTRICTED_HOLIDAY_CODE = "RH";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final LeaveApplicationRepository leaveApplicationRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final LeaveBalanceRepository leaveBalanceRepository;
    private final EmployeeRepository employeeRepository;
    private final SupervisorResolutionService supervisorResolutionService;
    private final LeaveValidationService leaveValidationService;
    private final LeaveApplicationActionRepository leaveApplicationActionRepository;
    private StationLeaveService stationLeaveService;
    private RhApplicationWindowService rhApplicationWindowService;
    private AbsenceConflictService absenceConflictService;
    private StatutoryLeaveLedgerService statutoryLeaveLedgerService;
    private LeaveSanctionAuthorityResolver sanctionAuthorityResolver;
    private EmployeeDocumentRepository employeeDocumentRepository;
    private CommutedLeaveLifecycleService commutedLeaveLifecycleService;
    private LeaveForwardingNotificationService forwardingNotifications;

    @Autowired
    void setForwardingNotifications(LeaveForwardingNotificationService value) { forwardingNotifications = value; }

    public LeaveApplicationService(LeaveApplicationRepository leaveApplicationRepository,
                                    LeaveTypeRepository leaveTypeRepository,
                                    LeaveBalanceRepository leaveBalanceRepository,
                                    EmployeeRepository employeeRepository,
                                    SupervisorResolutionService supervisorResolutionService,
                                    LeaveValidationService leaveValidationService,
                                    LeaveApplicationActionRepository leaveApplicationActionRepository) {
        this.leaveApplicationRepository = leaveApplicationRepository;
        this.leaveTypeRepository = leaveTypeRepository;
        this.leaveBalanceRepository = leaveBalanceRepository;
        this.employeeRepository = employeeRepository;
        this.supervisorResolutionService = supervisorResolutionService;
        this.leaveValidationService = leaveValidationService;
        this.leaveApplicationActionRepository = leaveApplicationActionRepository;
    }

    @Autowired
    void setStationLeaveService(StationLeaveService stationLeaveService) {
        this.stationLeaveService = stationLeaveService;
    }

    @Autowired
    void setRhApplicationWindowService(RhApplicationWindowService rhApplicationWindowService) {
        this.rhApplicationWindowService = rhApplicationWindowService;
    }

    @Autowired
    void setAbsenceConflictService(AbsenceConflictService absenceConflictService) {
        this.absenceConflictService = absenceConflictService;
    }

    @Autowired
    void setSanctionAuthorityResolver(LeaveSanctionAuthorityResolver value) { sanctionAuthorityResolver = value; }

    @Autowired
    void setStatutoryLeaveLedgerService(StatutoryLeaveLedgerService value) { statutoryLeaveLedgerService = value; }

    @Autowired
    void setEmployeeDocumentRepository(EmployeeDocumentRepository value) { employeeDocumentRepository = value; }
    @Autowired void setCommutedLeaveLifecycleService(CommutedLeaveLifecycleService value){commutedLeaveLifecycleService=value;}

    // ---- Attendance boundary: Leave PUBLISHES the fact that a sanctioned leave ended / changed; Attendance recomputes its daily results from evidence and, when a FINALISED
    //      payroll period is touched, raises the single canonical correction requirement. Leave never edits Attendance or Payroll data itself.
    private AttendanceCorrectionService attendanceCorrectionService;
    private AttendanceRecomputeService attendanceRecomputeService;
    @Autowired void setAttendanceCorrectionService(AttendanceCorrectionService value) { attendanceCorrectionService = value; }
    @Autowired void setAttendanceRecomputeService(AttendanceRecomputeService value) { attendanceRecomputeService = value; }

    private void publishAttendanceImpact(LeaveApplication application, String reason) {
        Long employeeId = application.getEmployee().getId();
        if (attendanceCorrectionService != null) {
            attendanceCorrectionService.raiseForLeaveChange(employeeId, application.getStartDate(), application.getEndDate(), reason);
        }
        if (attendanceRecomputeService != null) {
            attendanceRecomputeService.recomputeAfterCommit(employeeId, application.getStartDate(), application.getEndDate(), reason);
        }
    }
    private LeaveLinkOfficerService linkOfficerService;
    private LeavePolicyService policyService;
    private LeavePolicyRepository policyRepository;
    private LeaveAdvanceLiabilityService advanceLiabilityService;
    private LeaveServiceBookPostingService serviceBookPosting;
    @Autowired(required = false) void setLeavePolicyService(LeavePolicyService value){policyService=value;}
    @Autowired(required = false) void setLeavePolicyRepository(LeavePolicyRepository value){policyRepository=value;}
    @Autowired(required = false) void setLeaveAdvanceLiabilityService(LeaveAdvanceLiabilityService value){advanceLiabilityService=value;}
    @Autowired(required = false) void setLeaveServiceBookPostingService(LeaveServiceBookPostingService value){serviceBookPosting=value;}
    /** Link Officer is enforced at the forwarding and sanction stages only (leave > 3 days); it is NOT part of the route, so nothing route-related reads it. */
    @Autowired void setLeaveLinkOfficerService(LeaveLinkOfficerService value){linkOfficerService=value;}

    /** SEC-007 remediation (docs/security/SEC_001_002_REMEDIATION.md pattern). */
    @Transactional
    public LeaveApplicationResponse create(LeaveApplicationRequest request, Long callerEmployeeId, boolean onBehalfOfOthersPermitted) {
        if (!onBehalfOfOthersPermitted && !request.employeeId().equals(callerEmployeeId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Not authorized to create a leave application for employee " + request.employeeId() + " on behalf of another employee");
        }
        Employee employee = resolveEmployee(request.employeeId());
        if(employee.isExternalOfficer()) throw new BusinessRuleViolationException("JCI leave is not applicable to external officers on additional charge");
        LeaveType leaveType = resolveLeaveType(request.leaveTypeId());
        rejectRhOutsideDedicatedFlow(leaveType);
        LeaveSession session = resolveSession(request.leaveSession());

        BigDecimal debitableDays = validateDays(employee, leaveType, request.startDate(), request.endDate(), session, request.categoryDetails());
        leaveValidationService.validateTotalDaysMatches(debitableDays, request.totalDays());
        LeavePolicyService.Outcome policy = evaluatePolicy(employee, leaveType, request.startDate(), request.endDate(), debitableDays, request.categoryDetails(), null, false, null);

        // The server-computed figure is what's persisted, not the client's -
        // they're validated to match within a small tolerance, but the
        // server's own arithmetic is the authoritative one.
        LeaveApplication application = new LeaveApplication(employee, leaveType, request.startDate(),
                request.endDate(), debitableDays, request.reason(), session);
        applyOutstationDetails(application, request);
        applyCommutedDetails(application, request);
        applyPolicyOutcome(application, request.categoryDetails(), policy);

        application=leaveApplicationRepository.saveAndFlush(application);
        if(commutedLeaveLifecycleService!=null)commutedLeaveLifecycleService.recordMedicalSubmission(application);
        return LeaveApplicationResponse.from(application);
    }

    /**
     * Edits a DRAFT in place - only a DRAFT can be edited (mirrors every
     * other lifecycle method's status guard). Re-runs the same CCS
     * validation create() applies, so an edit can't sneak past a rule a
     * fresh application would have been rejected for. No explicit save() -
     * the entity is already managed within this transaction, same as
     * submit()/approve()/reject()/cancel() below.
     */
    @Transactional
    public LeaveApplicationResponse update(Long id, LeaveApplicationRequest request) {
        LeaveApplication application = findForUpdateOrThrow(id);
        requireStatus(application, LeaveApplicationStatus.DRAFT);
        if (CombinedLeaveGroup.managed(application)) throw new BusinessRuleViolationException("Withdraw and recreate the complete combined request instead of editing one segment");

        LeaveType leaveType = resolveLeaveType(request.leaveTypeId());
        rejectRhOutsideDedicatedFlow(leaveType);
        LeaveSession session = resolveSession(request.leaveSession());

        BigDecimal debitableDays = validateDays(application.getEmployee(), leaveType, request.startDate(), request.endDate(), session, request.categoryDetails());
        leaveValidationService.validateTotalDaysMatches(debitableDays, request.totalDays());
        LeavePolicyService.Outcome policy = evaluatePolicy(application.getEmployee(), leaveType, request.startDate(), request.endDate(), debitableDays, request.categoryDetails(), application.getId(), false, null);

        application.setLeaveType(leaveType);
        application.setStartDate(request.startDate());
        application.setEndDate(request.endDate());
        application.setTotalDays(debitableDays);
        application.setReason(request.reason());
        application.setLeaveSession(session);
        applyOutstationDetails(application, request);
        applyCommutedDetails(application, request);
        applyPolicyOutcome(application, request.categoryDetails(), policy);

        return LeaveApplicationResponse.from(application);
    }

    /** Dry-run: runs the same CCS validation as create() and reports calendar-days vs. debitable-days, without persisting anything. */
    public LeaveApplicationPreviewResponse preview(LeaveApplicationPreviewRequest request) {
        Employee employee = resolveEmployee(request.employeeId());
        LeaveType leaveType = resolveLeaveType(request.leaveTypeId());
        LeaveSession session = resolveSession(request.leaveSession());
        BigDecimal calendarDays = BigDecimal.valueOf(ChronoUnit.DAYS.between(request.startDate(), request.endDate()) + 1);

        try {
            rejectRhOutsideDedicatedFlow(leaveType);
            BigDecimal debitableDays = validateDays(employee, leaveType, request.startDate(), request.endDate(), session, request.categoryDetails());
            LeavePolicyService.Outcome policy = evaluatePolicy(employee, leaveType, request.startDate(), request.endDate(), debitableDays, request.categoryDetails(), null, true, null);
            return LeaveApplicationPreviewResponse.valid(calendarDays, debitableDays, policy);
        } catch (LeavePolicyService.PolicyViolation e) {
            return new LeaveApplicationPreviewResponse(calendarDays, null, false, e.getMessage(), e.code(), null, null, false, List.of(), e.facts());
        } catch (BusinessRuleViolationException e) {
            return new LeaveApplicationPreviewResponse(calendarDays, null, false, e.getMessage());
        }
    }

    /** Structural CCS-style validation; the applicant's category details (only EL 'preparatoryToRetirement' is read there) are passed on when present. */
    private BigDecimal validateDays(Employee employee, LeaveType leaveType, java.time.LocalDate start, java.time.LocalDate end, LeaveSession session, java.util.Map<String, Object> details) {
        return details == null || details.isEmpty()
                ? leaveValidationService.validateAndComputeDebitableDays(employee, leaveType, start, end, session)
                : leaveValidationService.validateAndComputeDebitableDays(employee, leaveType, start, end, session, details);
    }

    /** What an approved conversion produced (the compensating accounting and the new application). */
    public record ConversionOutcome(LeaveApplication converted, Long reversalLedgerEntryId, Long newDebitLedgerEntryId, String accountingNote) { }

    /**
     * Dry run of Policy 14 for a target category over the original period: the same structural validation and policy rules a fresh application meets (eligibility, service,
     * limits, combination, evidence types), with the ORIGINAL application excluded from the usage / limit counts. Returns the policy outcome; throws on any violation.
     */
    @Transactional(readOnly = true)
    public LeavePolicyService.Outcome validateConversionTarget(LeaveApplication original, LeaveType target, java.util.Map<String, Object> details) {
        if(CombinedLeaveGroup.managed(original))throw new BusinessRuleViolationException("A segment of a combined CL+RH request cannot be converted independently");
        if (List.of("RH", "LWP", COMMUTED_LEAVE_CODE).contains(target.getCode())) {
            throw new BusinessRuleViolationException("CONVERSION_TARGET_NOT_SUPPORTED: " + target.getCode() + " cannot be the target of a conversion (dedicated flow / system generated)");
        }
        BigDecimal days = validateDays(original.getEmployee(), target, original.getStartDate(), original.getEndDate(), original.getLeaveSession(), details);
        return policyService == null ? LeavePolicyService.Outcome.none()
                : policyService.evaluate(original.getEmployee(), target, original.getStartDate(), original.getEndDate(), days, details, original.getId(), java.time.LocalDate.now(IST), false, null);
    }

    /**
     * Policy 14 - executed by the approving original authority. Immutable, compensating accounting: the original sanction is reversed (the original application / ledger rows are
     * never edited or deleted), the original is closed as CONVERTED, and the converted leave is validated afresh and debited exactly once. Serialised on the original row.
     */
    @Transactional
    public ConversionOutcome convertSanctioned(Long originalId, Long targetTypeId, java.util.Map<String, Object> details, String reason, Employee approver, java.util.Map<String, Long> evidenceDocuments) {
        LeaveApplication original = findForUpdateOrThrow(originalId);
        requireStatus(original, LeaveApplicationStatus.APPROVED);
        if (leaveApplicationRepository.existsByConvertedFromApplicationId(original.getId())) throw new BusinessRuleViolationException("CONVERSION_ALREADY_DONE: this leave has already been converted");
        LeaveType target = resolveLeaveType(targetTypeId);
        LeavePolicyService.Outcome policy = validateConversionTarget(original, target, details);
        BigDecimal days = validateDays(original.getEmployee(), target, original.getStartDate(), original.getEndDate(), original.getLeaveSession(), details);

        Long reversalEntry = null;
        if (original.getStatutoryDebitEntry() != null) reversalEntry = original.getStatutoryDebitEntry().getId();
        reverseSanctionedAccounting(original, "converted to " + target.getName());
        if (reversalEntry != null) reversalEntry = policyRepository == null ? null : policyRepository.reversalEntryOf(reversalEntry);
        original.setStatus(LeaveApplicationStatus.CONVERTED);
        logAction(original, approver, LeaveActionType.CONVERSION_APPROVED, null, "Converted to " + target.getCode() + ": " + reason);
        leaveApplicationRepository.saveAndFlush(original);   // frees the period for the converted application (overlap exclusion covers PENDING / APPROVED only)

        LeaveApplication converted = new LeaveApplication(original.getEmployee(), target, original.getStartDate(), original.getEndDate(), days,
                "Conversion of LV-" + original.getId() + ": " + reason, original.getLeaveSession());
        converted.setConvertedFromApplicationId(original.getId());
        applyPolicyOutcome(converted, details, policy);
        converted.setStatus(LeaveApplicationStatus.APPROVED); converted.setWorkflowStage(LeaveWorkflowStage.SANCTIONED);
        converted.setApproverEmployee(approver); converted.setCurrentAssignedTo(approver);
        converted = leaveApplicationRepository.saveAndFlush(converted);
        if (policyRepository != null && evidenceDocuments != null) {
            for (var doc : evidenceDocuments.entrySet()) {
                policyRepository.insertEvidence(converted.getId(), doc.getKey(), doc.getValue(), original.getEmployee().getId());
            }
            for (var ev : policyRepository.evidence(converted.getId())) policyRepository.decideEvidence(ev.id(), true, approver.getId(), "Accepted by the sanctioning authority with the conversion");
        }
        if (policyService != null) policyService.assertEvidence(converted, "SANCTION");

        String note;
        if (isBalanceBearing(converted)) {
            DebitTarget dt = resolveDebitTarget(converted);
            ensurePolicyBalance(converted);
            LeaveBalance balance = resolveBalance(converted.getEmployee().getId(), dt.leaveType().getId(), converted.getStartDate().getYear());
            if (balance.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE && statutoryLeaveLedgerService != null) {
                statutoryLeaveLedgerService.reserve(converted, dt.leaveType(), dt.amount());
                statutoryLeaveLedgerService.sanction(converted, dt.leaveType(), dt.amount(), approver);
                note = "LEDGER";
            } else {
                grantAdvanceEnjoymentIfPermitted(converted, balance, dt.amount());
                if (balance.getAvailableDays().compareTo(dt.amount()) < 0) {
                    throw new InsufficientLeaveBalanceException("Insufficient leave balance for the converted leave: available " + balance.getAvailableDays() + ", required " + dt.amount());
                }
                balance.setUsedDays(balance.getUsedDays().add(dt.amount()));
                note = "BALANCE_ROW";
            }
        } else {
            note = "ADVANCE_HPL".equals(converted.getAccountingMode()) ? "ADVANCE_HPL_LIABILITY" : "NON_DEBIT";
            if ("ADVANCE_HPL".equals(converted.getAccountingMode()) && advanceLiabilityService != null) advanceLiabilityService.recordOnSanction(converted);
        }
        logAction(converted, approver, LeaveActionType.CONVERTED_FROM, null, "Converted from LV-" + original.getId());
        postServiceBookIfRequired(converted, false, approver.getEmployeeCode(), null);
        Long newEntry = converted.getStatutoryDebitEntry() == null ? null : converted.getStatutoryDebitEntry().getId();
        publishAttendanceImpact(converted, "LEAVE_CONVERTED");
        return new ConversionOutcome(converted, reversalEntry, newEntry, note);
    }

    /**
     * The one Leave -> Service Book trigger: called at final sanction, at conversion and at cancellation - never at draft / submit / reject. Posts only when the rule the
     * application was sanctioned under (its policy snapshot, so a later rule version never changes it) marks the category a Service Book event; the posting service makes
     * each (application, sanction|cancellation) pair exactly-once.
     */
    private void postServiceBookIfRequired(LeaveApplication application, boolean cancellation, String actor, String reason) {
        if (serviceBookPosting == null || application.getPolicySnapshot() == null || !Boolean.TRUE.equals(application.getPolicySnapshot().get("serviceBookEvent"))) return;
        serviceBookPosting.post(application, cancellation, actor, reason);
    }

    /** Reverses the accounting of a SANCTIONED application exactly once (compensating entries only): shared by cancellation-style flows. */
    private void reverseSanctionedAccounting(LeaveApplication application, String serviceBookReason) {
        if (!isBalanceBearing(application)) {
            if ("ADVANCE_HPL".equals(application.getAccountingMode()) && advanceLiabilityService != null) advanceLiabilityService.cancel(application);
            postServiceBookIfRequired(application, true, application.getEmployee().getEmployeeCode(), serviceBookReason);
            return;
        }
        DebitTarget debitTarget = resolveDebitTarget(application);
        LeaveBalance balance = resolveBalance(application.getEmployee().getId(), debitTarget.leaveType().getId(), application.getStartDate().getYear());
        if (balance.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE && statutoryLeaveLedgerService != null) {
            statutoryLeaveLedgerService.reverseSanction(application, debitTarget.leaveType(), application.getEmployee());
        } else if (balance.getUsedDays().compareTo(debitTarget.amount()) < 0) {
            throw new BusinessRuleViolationException("Approved leave reversal would make the used balance negative");
        } else {
            balance.setUsedDays(balance.getUsedDays().subtract(debitTarget.amount()));
            revertAdvanceEnjoyment(application, balance);
        }
        postServiceBookIfRequired(application, true, application.getEmployee().getEmployeeCode(), serviceBookReason);
    }

    /** Runs the JCI leave-policy rules (no-op for categories without a rule). */
    private LeavePolicyService.Outcome evaluatePolicy(Employee employee, LeaveType leaveType, java.time.LocalDate start, java.time.LocalDate end, BigDecimal days,
                                                     java.util.Map<String, Object> details, Long excludeId, boolean atSubmission, Long forcedRuleId) {
        if (policyService == null) return LeavePolicyService.Outcome.none();
        return policyService.evaluate(employee, leaveType, start, end, days, details, excludeId, java.time.LocalDate.now(IST), atSubmission, forcedRuleId);
    }

    private void applyPolicyOutcome(LeaveApplication application, java.util.Map<String, Object> details, LeavePolicyService.Outcome policy) {
        application.setCategoryDetails(details == null || details.isEmpty() ? null : new java.util.LinkedHashMap<>(details));
        application.setAbroadVisit(policy.abroadVisit());
        application.applyPolicy(policy.rule() == null ? null : policy.rule().id(), policy.snapshot().isEmpty() ? null : new java.util.LinkedHashMap<>(policy.snapshot()), policy.accountingMode(), policy.payConsequence());
    }

    private static boolean isBalanceBearing(LeaveApplication application) {
        return LeaveDebitCalculation.balanceBearing(application);
    }

    /** Balance-bearing categories whose entitlement the policy defines (contractual / outsourced / casual leave, medical leave): the balance row is provisioned from the rule. */
    private void ensurePolicyBalance(LeaveApplication application) {
        if (policyService == null || policyRepository == null || application.getPolicyRuleId() == null) return;
        var rule = policyRepository.findRule(application.getPolicyRuleId()).orElse(null);
        BigDecimal credit = policyService.entitlementCredit(application.getEmployee(), rule, application.getStartDate());
        if (credit == null) return;
        int year = application.getStartDate().getYear();
        Long employeeId = application.getEmployee().getId(), typeId = application.getLeaveType().getId();
        LeaveBalance balance = leaveBalanceRepository.findForUpdate(employeeId, typeId, year).orElseGet(() ->
                leaveBalanceRepository.saveAndFlush(new LeaveBalance(application.getEmployee(), application.getLeaveType(), year, BigDecimal.ZERO)));
        if ("MONTHLY_ACCRUAL_CARRY".equals(rule.entitlementMode())) credit = credit.subtract(policyRepository.consumedInOtherYears(employeeId, typeId, year)).max(BigDecimal.ZERO);
        if (credit.compareTo(balance.getCreditedDays()) > 0) balance.setCreditedDays(credit);
    }

    /** Contractual leave: "advance enjoyment of leave is allowed subject to approval of the sanctioning authority" - the shortfall is booked (and recorded) only when the applicant asked for it. */
    private void grantAdvanceEnjoymentIfPermitted(LeaveApplication application, LeaveBalance balance, BigDecimal amount) {
        if (policyRepository == null || application.getPolicyRuleId() == null || balance.getAvailableDays().compareTo(amount) >= 0) return;
        var rule = policyRepository.findRule(application.getPolicyRuleId()).orElse(null);
        Map<String, Object> d = application.getCategoryDetails();
        if (rule == null || !rule.advanceEnjoymentAllowed() || d == null || !Boolean.TRUE.equals(d.get("advanceEnjoyment"))) return;
        BigDecimal shortfall = amount.subtract(balance.getAvailableDays());
        balance.setCreditedDays(balance.getCreditedDays().add(shortfall));
        Map<String, Object> snap = application.getPolicySnapshot() == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(application.getPolicySnapshot());
        snap.put("advanceEnjoymentDays", shortfall);
        application.applyPolicy(application.getPolicyRuleId(), snap, application.getAccountingMode(), application.getPayConsequence());
    }

    private void revertAdvanceEnjoyment(LeaveApplication application, LeaveBalance balance) {
        Object advance = application.getPolicySnapshot() == null ? null : application.getPolicySnapshot().get("advanceEnjoymentDays");
        if (advance == null) return;
        BigDecimal days = new BigDecimal(String.valueOf(advance));
        balance.setCreditedDays(balance.getCreditedDays().subtract(days).max(balance.getUsedDays().add(balance.getReservedDays())));
        Map<String, Object> snap = new java.util.LinkedHashMap<>(application.getPolicySnapshot());
        snap.remove("advanceEnjoymentDays");
        application.applyPolicy(application.getPolicyRuleId(), snap, application.getAccountingMode(), application.getPayConsequence());
    }

    public LeaveApplicationResponse getById(Long id) {
        return LeaveApplicationResponse.from(findOrThrow(id));
    }

    public Page<LeaveApplicationResponse> list(Pageable pageable) {
        return leaveApplicationRepository.findAll(pageable).map(LeaveApplicationResponse::from);
    }

    @Transactional
    public LeaveApplicationResponse submit(Long id) {
        var group = lockLifecycleGroup(id);
        for (var application : group) submitOne(application);
        if (group.size()>1 && sanctionAuthorityResolver!=null) sanctionAuthorityResolver.assertCommonRoute(group);
        return LeaveApplicationResponse.from(group.getFirst());
    }

    private LeaveApplicationResponse submitOne(LeaveApplication application) {
        requireStatus(application, LeaveApplicationStatus.DRAFT);
        application.setWorkflowStage(LeaveWorkflowStage.PENDING_VERIFICATION);

        if (absenceConflictService != null) {
            absenceConflictService.assertLeaveMayReserve(application.getEmployee().getId(),
                    application.getStartDate(), application.getEndDate(), application.getId());
        }

        if (policyService != null && application.getPolicyRuleId() != null) {
            // the rule snapshotted at creation governs (a later policy change never reinterprets it); date-relative rules (advance notice) are checked as of today
            policyService.evaluate(application.getEmployee(), application.getLeaveType(), application.getStartDate(), application.getEndDate(), application.getTotalDays(),
                    application.getCategoryDetails(), application.getId(), java.time.LocalDate.now(IST), true, application.getPolicyRuleId());
        }
        if (policyService != null) {
            policyService.assertRoutable(application);
            policyService.assertEvidence(application, "SUBMISSION");
        }
        if (isBalanceBearing(application)) {
            DebitTarget debitTarget = resolveDebitTarget(application);
            ensurePolicyBalance(application);
            LeaveBalance balance = resolveBalance(application.getEmployee().getId(), debitTarget.leaveType().getId(),
                    application.getStartDate().getYear());
            validateCommutedEligibility(application, balance);
            // The balance row lock serializes annual-cap and duplicate checks for RH
            // submissions belonging to the same employee/year.
            validateRhAtSubmission(application);

            if (balance.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE && statutoryLeaveLedgerService != null) {
                statutoryLeaveLedgerService.reserve(application, debitTarget.leaveType(), debitTarget.amount());
            } else {
                grantAdvanceEnjoymentIfPermitted(application, balance, debitTarget.amount());
                if (balance.getAvailableDays().compareTo(debitTarget.amount()) < 0) {
                    throw new InsufficientLeaveBalanceException(
                            "Insufficient leave balance: available " + balance.getAvailableDays()
                                    + ", requested " + debitTarget.amount());
                }
                balance.setReservedDays(balance.getReservedDays().add(debitTarget.amount()));
            }
        }

        if (sanctionAuthorityResolver != null) {
            LeaveSanctionAuthorityResolver.Resolution route = sanctionAuthorityResolver.snapshot(application);
            LeaveSanctionAuthorityResolver.RouteNode first = route.route().get(0);
            application.setApproverEmployee(first.employee());
            application.setApproverPost(first.post());
            application.setCurrentAssignedTo(first.employee());
        } else {
            supervisorResolutionService.resolveSupervisor(application.getEmployee().getId())
                    .ifPresentOrElse(resolution -> {
                        application.setApproverEmployee(resolution.employee()); application.setApproverPost(resolution.post());
                        application.setCurrentAssignedTo(resolution.employee());
                    }, () -> { throw new BusinessRuleViolationException("AUTHORITY_CONFIGURATION_MISSING: Reporting Authority is not configured"); });
        }

        application.setStatus(LeaveApplicationStatus.PENDING_APPROVAL);
        // PENDING_VERIFICATION -> BALANCE_HELD is atomic in the present workflow:
        // a successful submit emerges with its verified amount reserved; any failure
        // rolls the transaction back to DRAFT with no partial hold.
        application.setWorkflowStage(LeaveWorkflowStage.BALANCE_HELD);
        logAction(application, application.getEmployee(), LeaveActionType.SUBMIT, null, null);
        return LeaveApplicationResponse.from(application);
    }

    @Transactional
    public LeaveApplicationResponse approve(Long id) {
        return sanction(id, null, null);
    }

    /** The multi-tier routing counterpart of approve() - identical balance-debit logic, plus workflow_stage/action-log bookkeeping. Both exist because approve() (no actor/remarks) is still used by the pre-existing single-tier controller/frontend. */
    @Transactional
    public LeaveApplicationResponse sanction(Long id, String remarks, Long actingEmployeeId) {
        var group=lockLifecycleGroup(id);
        for (var application:group) doSanction(application, remarks, actingEmployeeId);
        return LeaveApplicationResponse.from(group.getFirst());
    }

    private LeaveApplicationResponse doSanction(LeaveApplication application, String remarks, Long actingEmployeeId) {
        requireStatus(application, LeaveApplicationStatus.PENDING_APPROVAL);

        requireCurrentAuthority(application, actingEmployeeId);
        if (linkOfficerService != null) linkOfficerService.requireValidForLeave(application);
        if (sanctionAuthorityResolver != null && actingEmployeeId != null
                && !sanctionAuthorityResolver.isFinalLeaveAuthority(application.getId(), actingEmployeeId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only the snapshotted final sanctioning authority may sanction this application");
        }

        if (policyService != null) {
            policyService.assertSanctionable(application);
            policyService.assertEvidence(application, "SANCTION");
        }
        Employee actor = actingEmployeeId != null ? resolveEmployee(actingEmployeeId) : application.getCurrentAssignedTo();
        if (isBalanceBearing(application)) {
            DebitTarget debitTarget = resolveDebitTarget(application);
            LeaveBalance balance = resolveBalance(application.getEmployee().getId(), debitTarget.leaveType().getId(),
                    application.getStartDate().getYear());
            if (balance.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE && statutoryLeaveLedgerService != null) {
                statutoryLeaveLedgerService.sanction(application, debitTarget.leaveType(), debitTarget.amount(), actor);
            } else {
                balance.setReservedDays(balance.getReservedDays().subtract(debitTarget.amount()));
                balance.setUsedDays(balance.getUsedDays().add(debitTarget.amount()));
            }
        } else if ("ADVANCE_HPL".equals(application.getAccountingMode()) && advanceLiabilityService != null) {
            advanceLiabilityService.recordOnSanction(application);   // HPL taken in advance: settled against HPL credited later; no balance row is debited
        }
        postServiceBookIfRequired(application, false, actor == null ? null : actor.getEmployeeCode(), null);

        application.setStatus(LeaveApplicationStatus.APPROVED);
        application.setWorkflowStage(LeaveWorkflowStage.SANCTIONED);
        if (actor != null) {
            logAction(application, actor, LeaveActionType.SANCTION, null, remarks);
        }
        if (stationLeaveService != null) {
            stationLeaveService.grantDeemedPermission(application, actor);
        }
        return LeaveApplicationResponse.from(application);
    }

    @Transactional
    public LeaveApplicationResponse reject(Long id) {
        var group=lockLifecycleGroup(id);
        for (var application:group) doReject(application, null, null);
        return LeaveApplicationResponse.from(group.getFirst());
    }

    /** The multi-tier routing counterpart of reject() - same balance-release logic, plus mandatory remarks and action-log bookkeeping. */
    @Transactional
    public LeaveApplicationResponse rejectWithRemarks(Long id, String remarks, Long actingEmployeeId) {
        if (remarks == null || remarks.isBlank()) {
            throw new BusinessRuleViolationException("Remarks are mandatory when rejecting a leave application");
        }
        var group=lockLifecycleGroup(id);
        for (var application:group) doReject(application, remarks, actingEmployeeId);
        return LeaveApplicationResponse.from(group.getFirst());
    }

    private LeaveApplicationResponse doReject(LeaveApplication application, String remarks, Long actingEmployeeId) {
        requireStatus(application, LeaveApplicationStatus.PENDING_APPROVAL);

        requireCurrentAuthority(application, actingEmployeeId);

        releaseReservation(application);
        application.setStatus(LeaveApplicationStatus.REJECTED);
        application.setWorkflowStage(LeaveWorkflowStage.REJECTED);
        Employee actor = actingEmployeeId != null ? resolveEmployee(actingEmployeeId) : application.getCurrentAssignedTo();
        if (actor != null) {
            logAction(application, actor, LeaveActionType.REJECT, null, remarks);
        }
        if (linkOfficerService != null) linkOfficerService.onLeaveEnded(application, actor, "leave rejected");
        if (stationLeaveService != null) {
            stationLeaveService.revokeDeemedPermission(application, "Linked leave application rejected");
        }
        return LeaveApplicationResponse.from(application);
    }

    /**
     * Reassigns the file to a new current desk without deciding it - the application stays
     * PENDING_APPROVAL throughout (status only ever moves at sanction()/reject()). Caller
     * authorization (current assignee or admin) is enforced at the controller via
     * @leaveSec.isCurrentAssignee, not here.
     */
    @Transactional
    public LeaveApplicationResponse forward(Long id, Long forwardedToEmployeeId, String remarks, Long actingEmployeeId) {
        var group=lockLifecycleGroup(id);
        for(var application:group) forwardOne(application,remarks,actingEmployeeId);
        if (forwardingNotifications != null) {
            forwardingNotifications.enqueue(group, resolveEmployee(actingEmployeeId), remarks);
        }
        return LeaveApplicationResponse.from(group.getFirst());
    }
    private LeaveApplicationResponse forwardOne(LeaveApplication application,String remarks,Long actingEmployeeId) {
        requireStatus(application, LeaveApplicationStatus.PENDING_APPROVAL);

        requireCurrentAuthority(application, actingEmployeeId);
        if (linkOfficerService != null) linkOfficerService.requireValidForLeave(application);

        if (sanctionAuthorityResolver == null) throw new BusinessRuleViolationException(
                "AUTHORITY_CONFIGURATION_MISSING: Competent Authority routing is not configured");
        Employee forwardedTo = sanctionAuthorityResolver.nextLeaveAssignee(application.getId(), actingEmployeeId);
        Employee actor = resolveEmployee(actingEmployeeId);
        application.setCurrentAssignedTo(forwardedTo);
        application.setWorkflowStage(LeaveWorkflowStage.RECOMMENDED);
        logAction(application, actor, LeaveActionType.RECOMMEND_FORWARD, forwardedTo, remarks);
        return LeaveApplicationResponse.from(application);
    }

    public List<LeaveRoutingActionResponse> getRoutingHistory(Long applicationId) {
        findOrThrow(applicationId);
        return leaveApplicationActionRepository.findByApplicationIdOrderByCreatedAtAsc(applicationId).stream()
                .map(LeaveRoutingActionResponse::from)
                .toList();
    }

    /**
     * Month/year-wise sanction history register - every finalized (APPROVED/REJECTED) application
     * in the period, month null/0 returns the whole year, status "ALL" (or null) applies no filter.
     * forwardedByName is the last RECOMMEND_FORWARD actor in the application's own action log, null
     * if it was decided without ever being forwarded.
     */
    public List<LeaveSanctionHistoryResponse> getSanctionsHistory(int year, Integer month, String status) {
        LocalDate periodStart = LocalDate.of(year, month != null && month > 0 ? month : 1, 1);
        LocalDate periodEnd = month != null && month > 0 ? periodStart.withDayOfMonth(periodStart.lengthOfMonth()) : LocalDate.of(year, 12, 31);

        return leaveApplicationRepository.findAll().stream().filter(CombinedLeaveGroup::leader)
                .filter(a -> a.getStatus() == LeaveApplicationStatus.APPROVED || a.getStatus() == LeaveApplicationStatus.REJECTED)
                .filter(a -> !a.getUpdatedAt().atZone(IST).toLocalDate().isBefore(periodStart)
                        && !a.getUpdatedAt().atZone(IST).toLocalDate().isAfter(periodEnd))
                .filter(a -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)
                        || a.getStatus().name().equalsIgnoreCase(status))
                .map(a -> {
                    List<LeaveApplicationAction> actions = leaveApplicationActionRepository.findByApplicationIdOrderByCreatedAtAsc(a.getId());
                    String forwardedByName = actions.stream()
                            .filter(action -> action.getActionType() == LeaveActionType.RECOMMEND_FORWARD)
                            .reduce((first, second) -> second)
                            .map(action -> action.getActionBy().getFullName())
                            .orElse(null);
                    String sanctionedByName = actions.stream()
                            .filter(action -> action.getActionType() == LeaveActionType.SANCTION || action.getActionType() == LeaveActionType.REJECT)
                            .findFirst()
                            .map(action -> action.getActionBy().getFullName())
                            .orElse(null);
                    return LeaveSanctionHistoryResponse.from(a, forwardedByName, sanctionedByName, a.getUpdatedAt());
                })
                .toList();
    }

    private void logAction(LeaveApplication application, Employee actionBy, LeaveActionType actionType, Employee forwardedTo, String remarks) {
        leaveApplicationActionRepository.save(new LeaveApplicationAction(application, actionBy, actionType, forwardedTo, remarks));
    }

    @Transactional
    public LeaveApplicationResponse cancel(Long id) {
        var group=lockLifecycleGroup(id);
        for(var application:group) cancelOne(application, application.getEmployee(), null);
        return LeaveApplicationResponse.from(group.getFirst());
    }

    @Transactional
    public String withdrawSanction(Long id, Long actorId, String reason) {
        var group = lockLifecycleGroup(id);
        Employee actor = employeeRepository.findById(actorId)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Employee identity is required"));
        for (var application : group) {
            if (application.getStatus() != LeaveApplicationStatus.APPROVED) {
                throw new BusinessRuleViolationException("Only approved leave sanctions can be withdrawn");
            }
            cancelOne(application, actor, reason);
        }
        return group.getFirst().getEmployee().getOfficialEmail();
    }

    private LeaveApplicationResponse cancelOne(LeaveApplication application, Employee actor, String reason) {
        if (application.getStatus() != LeaveApplicationStatus.DRAFT
                && application.getStatus() != LeaveApplicationStatus.PENDING_APPROVAL
                && application.getStatus() != LeaveApplicationStatus.APPROVED) {
            throw new BusinessRuleViolationException(
                    ENTITY_NAME + " " + application.getId() + " cannot be cancelled from status " + application.getStatus());
        }
        if (application.getStatus() == LeaveApplicationStatus.APPROVED
                && !CombinedLeaveGroup.start(application).isAfter(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")))) {
            throw new BusinessRuleViolationException("Leave can be withdrawn only before its start date");
        }

        final boolean wasApprovedBeforeCancel = application.getStatus() == LeaveApplicationStatus.APPROVED;
        if (application.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL) {
            releaseReservation(application);
        } else if (application.getStatus() == LeaveApplicationStatus.APPROVED && !isBalanceBearing(application)) {
            if ("ADVANCE_HPL".equals(application.getAccountingMode()) && advanceLiabilityService != null) advanceLiabilityService.cancel(application);
            postServiceBookIfRequired(application, true, actor.getEmployeeCode(), reason);
        } else if (application.getStatus() == LeaveApplicationStatus.APPROVED) {
            DebitTarget debitTarget = resolveDebitTarget(application);
            LeaveBalance balance = resolveBalance(application.getEmployee().getId(), debitTarget.leaveType().getId(),
                    application.getStartDate().getYear());
            if (balance.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE && statutoryLeaveLedgerService != null) {
                statutoryLeaveLedgerService.reverseSanction(application, debitTarget.leaveType(), actor);
            } else if (balance.getUsedDays().compareTo(debitTarget.amount()) < 0) {
                throw new BusinessRuleViolationException("Approved leave reversal would make the used balance negative");
            } else {
                balance.setUsedDays(balance.getUsedDays().subtract(debitTarget.amount()));
                revertAdvanceEnjoyment(application, balance);
            }
            postServiceBookIfRequired(application, true, actor.getEmployeeCode(), reason);
        }
        boolean wasSanctioned = wasApprovedBeforeCancel;
        application.setStatus(LeaveApplicationStatus.CANCELLED);
        application.setWorkflowStage(LeaveWorkflowStage.CANCELLED);
        if (wasSanctioned) publishAttendanceImpact(application, "LEAVE_CANCELLED");
        if (linkOfficerService != null) linkOfficerService.onLeaveEnded(application, actor, "leave cancelled");
        logAction(application, actor, LeaveActionType.CANCEL, null, reason == null
                ? "Cancelled by employee; any held/used balance reversed exactly once"
                : "Sanction withdrawn: " + reason);
        if (stationLeaveService != null) {
            stationLeaveService.revokeDeemedPermission(application, "Linked leave application cancelled");
        }
        return LeaveApplicationResponse.from(application);
    }

    private void releaseReservation(LeaveApplication application) {
        if (!isBalanceBearing(application)) return;
        DebitTarget debitTarget = resolveDebitTarget(application);
        LeaveBalance balance = resolveBalance(application.getEmployee().getId(), debitTarget.leaveType().getId(),
                application.getStartDate().getYear());
        if (balance.getAuthorityState() == LeaveAuthorityState.UNIFIED_ACTIVE && statutoryLeaveLedgerService != null) {
            statutoryLeaveLedgerService.release(application, debitTarget.leaveType());
        } else {
            balance.setReservedDays(balance.getReservedDays().subtract(debitTarget.amount()));
            revertAdvanceEnjoyment(application, balance);
        }
    }

    private record DebitTarget(LeaveType leaveType, BigDecimal amount) {
    }

    /**
     * Commuted Leave debits 2x its own totalDays from HPL's balance instead
     * of its own (CCS 1972 Rules) - every other leave type debits its own
     * balance for exactly totalDays. The application row itself always keeps
     * displaying its real leaveType (Commuted, not HPL).
     */
    private DebitTarget resolveDebitTarget(LeaveApplication application) {
        if (COMMUTED_LEAVE_CODE.equals(application.getLeaveType().getCode())) {
            LeaveType hpl = leaveTypeRepository.findByCode(HPL_LEAVE_CODE)
                    .orElseThrow(() -> new BusinessRuleViolationException(
                            HPL_LEAVE_CODE + " leave type is not configured - Commuted Leave cannot be processed"));
            return new DebitTarget(hpl, LeaveDebitCalculation.target(application).amount());
        }
        return new DebitTarget(application.getLeaveType(), application.getTotalDays());
    }

    private void applyCommutedDetails(LeaveApplication application, LeaveApplicationRequest request) {
        if (!COMMUTED_LEAVE_CODE.equals(application.getLeaveType().getCode())) {
            if (request.commutedCategory()!=null || request.medicalDocumentId()!=null || request.qualifyingParentLeaveId()!=null)
                throw new BusinessRuleViolationException("Commuted Leave evidence is only valid for COMMUTED applications");
            application.setCommutedCategory(null); application.setMedicalDocument(null); application.setQualifyingParentLeave(null); return;
        }
        if (request.commutedCategory()==null) throw new BusinessRuleViolationException("COMMUTED_LEAVE_CATEGORY_REQUIRED");
        application.setCommutedCategory(request.commutedCategory());
        application.setMedicalAuthority(request.medicalAuthority()); application.setMedicalDocumentDate(request.medicalDocumentDate());
        if(request.medicalDocumentId()!=null){
            if(employeeDocumentRepository==null) throw new BusinessRuleViolationException("MEDICAL_DOCUMENT_REPOSITORY_UNAVAILABLE");
            var doc=employeeDocumentRepository.findById(request.medicalDocumentId()).orElseThrow(()->new BusinessRuleViolationException("MEDICAL_CERTIFICATE_NOT_FOUND"));
            if(!doc.getEmployee().getId().equals(application.getEmployee().getId())) throw new org.springframework.security.access.AccessDeniedException("Medical certificate does not belong to applicant");
            application.setMedicalDocument(doc); application.setMedicalSubmittedAt(java.time.Instant.now());
            application.setMedicalVerificationStatus(in.gov.jci.hrms.entity.DocumentVerificationStatus.PENDING);
        }
        if(request.qualifyingParentLeaveId()!=null){
            LeaveApplication parent=findOrThrow(request.qualifyingParentLeaveId());
            if(!parent.getEmployee().getId().equals(application.getEmployee().getId())) throw new org.springframework.security.access.AccessDeniedException("Parent leave does not belong to applicant");
            application.setQualifyingParentLeave(parent);
        }
    }

    private void validateCommutedEligibility(LeaveApplication application, LeaveBalance hplBalance) {
        if(!COMMUTED_LEAVE_CODE.equals(application.getLeaveType().getCode())) return;
        if(application.getCommutedCategory()==null) throw new BusinessRuleViolationException("COMMUTED_LEAVE_CATEGORY_REQUIRED");
        switch(application.getCommutedCategory()){
            case MEDICAL -> {
                if(application.getTotalDays().compareTo(new BigDecimal("3")) > 0 && application.getMedicalDocument()==null)
                    throw new BusinessRuleViolationException("MEDICAL_CERTIFICATE_REQUIRED");
            }
            case STUDY_PUBLIC_INTEREST -> {
                if(hplBalance.getAuthorityState()!=LeaveAuthorityState.UNIFIED_ACTIVE)
                    throw new BusinessRuleViolationException("LEAVE_BALANCE_RECONCILIATION_REQUIRED");
                BigDecimal used=leaveApplicationRepository.sumSanctionedStudyCommutedDays(application.getEmployee().getId());
                if(used.add(application.getTotalDays()).compareTo(new BigDecimal("180"))>0)
                    throw new BusinessRuleViolationException("COMMUTED_STUDY_LIMIT_EXCEEDED");
            }
            case MATERNITY_ADOPTION_CONTINUATION -> {
                LeaveApplication parent=application.getQualifyingParentLeave();
                if(parent==null) throw new BusinessRuleViolationException("QUALIFYING_PARENT_LEAVE_NOT_AVAILABLE");
                String code=parent.getLeaveType().getCode();
                if(parent.getStatus()!=LeaveApplicationStatus.APPROVED || !("MATERNITY".equals(code)||"ADOPTION".equals(code))
                        || !parent.getEndDate().plusDays(1).equals(application.getStartDate()))
                    throw new BusinessRuleViolationException("QUALIFYING_PARENT_LEAVE_NOT_AVAILABLE");
                if(application.getTotalDays().compareTo(new BigDecimal("60"))>0)
                    throw new BusinessRuleViolationException("COMMUTED_MATERNITY_CONTINUATION_LIMIT_EXCEEDED");
            }
        }
    }

    private LeaveSession resolveSession(LeaveSession requested) {
        return requested != null ? requested : LeaveSession.FULL_DAY;
    }

    private void rejectRhOutsideDedicatedFlow(LeaveType leaveType) {
        if (RESTRICTED_HOLIDAY_CODE.equals(leaveType.getCode())) {
            throw new BusinessRuleViolationException(
                    "Restricted Holiday must be applied through the dedicated full-day RH application path");
        }
    }

    private void applyOutstationDetails(LeaveApplication application, LeaveApplicationRequest request) {
        boolean outstation = Boolean.TRUE.equals(request.outstationIntent());
        application.setOutstationIntent(outstation);
        if (!outstation) {
            application.setOutstationDepartureAt(null);
            application.setOutstationReturnAt(null);
            application.setOutstationAddress(null);
            application.setOutstationContact(null);
            return;
        }
        if (request.outstationDepartureAt() == null || request.outstationReturnAt() == null
                || request.outstationAddress() == null || request.outstationAddress().isBlank()
                || request.outstationContact() == null || request.outstationContact().isBlank()) {
            throw new BusinessRuleViolationException(
                    "Outstation departure, return, address and contact details are required for Station Leave permission");
        }
        if (!request.outstationReturnAt().isAfter(request.outstationDepartureAt())) {
            throw new BusinessRuleViolationException("Outstation return must be after departure");
        }
        application.setOutstationDepartureAt(request.outstationDepartureAt());
        application.setOutstationReturnAt(request.outstationReturnAt());
        application.setOutstationAddress(request.outstationAddress().trim());
        application.setOutstationContact(request.outstationContact().trim());
    }

    private void validateRhAtSubmission(LeaveApplication application) {
        if (!RESTRICTED_HOLIDAY_CODE.equals(application.getLeaveType().getCode())) return;
        if (rhApplicationWindowService != null) {
            rhApplicationWindowService.validate(application.getEmployee().getId(), application.getStartDate());
        }
        if (application.getLeaveSession() != LeaveSession.FULL_DAY
                || application.getTotalDays().compareTo(BigDecimal.ONE) != 0
                || application.getRhEntry() == null
                || !application.getStartDate().equals(application.getEndDate())
                || !application.getStartDate().equals(application.getRhEntry().getHolidayDate())) {
            throw new BusinessRuleViolationException(
                    "Restricted Holiday must be one full day on the selected notified RH date");
        }
        long committed = leaveApplicationRepository.findByEmployeeId(application.getEmployee().getId()).stream()
                .filter(other -> !other.getId().equals(application.getId()))
                .filter(other -> RESTRICTED_HOLIDAY_CODE.equals(other.getLeaveType().getCode()))
                .filter(other -> other.getStartDate().getYear() == application.getStartDate().getYear())
                .filter(other -> other.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL
                        || other.getStatus() == LeaveApplicationStatus.APPROVED)
                .count();
        if (committed >= 2) {
            throw new BusinessRuleViolationException("The annual entitlement of 2 Restricted Holidays is exhausted");
        }
        boolean duplicate = leaveApplicationRepository.findByEmployeeId(application.getEmployee().getId()).stream()
                .filter(other -> !other.getId().equals(application.getId()))
                .anyMatch(other -> RESTRICTED_HOLIDAY_CODE.equals(other.getLeaveType().getCode())
                        && other.getStartDate().equals(application.getStartDate())
                        && (other.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL
                            || other.getStatus() == LeaveApplicationStatus.APPROVED));
        if (duplicate) throw new BusinessRuleViolationException("An active RH application already exists for this date");
    }

    private void requireStatus(LeaveApplication application, LeaveApplicationStatus expected) {
        if (application.getStatus() != expected) {
            throw new BusinessRuleViolationException(
                    ENTITY_NAME + " " + application.getId() + " must be " + expected
                            + " but is " + application.getStatus());
        }
    }

    private void requireCurrentAuthority(LeaveApplication application, Long actingEmployeeId) {
        Long effectiveActor = actingEmployeeId != null ? actingEmployeeId
                : application.getCurrentAssignedTo() != null ? application.getCurrentAssignedTo().getId() : null;
        if (effectiveActor == null || application.getCurrentAssignedTo() == null
                || !effectiveActor.equals(application.getCurrentAssignedTo().getId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Only the authority currently assigned to this application may perform this action");
        }
        if (effectiveActor.equals(application.getEmployee().getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Self-approval is not permitted");
        }
    }

    private LeaveBalance resolveBalance(Long employeeId, Long leaveTypeId, int year) {
        return leaveBalanceRepository.findForUpdate(employeeId, leaveTypeId, year)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No leave balance provisioned for employee " + employeeId
                                + ", leave type " + leaveTypeId + ", year " + year));
    }

    private Employee resolveEmployee(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new EmployeeNotFoundException(id));
    }

    private LeaveType resolveLeaveType(Long id) {
        return leaveTypeRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Leave Type", id));
    }

    private LeaveApplication findOrThrow(Long id) {
        return leaveApplicationRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException(ENTITY_NAME, id));
    }

    /** Every new-group mutation locks all legs in canonical ID order and validates group integrity. */
    private List<LeaveApplication> lockLifecycleGroup(Long id) {
        LeaveApplication selected=findOrThrow(id);
        if(!CombinedLeaveGroup.managed(selected))return List.of(findForUpdateOrThrow(id));
        var group=leaveApplicationRepository.lockCombinedGroup(selected.getGroupApplicationId());
        if(group.isEmpty())throw new BusinessRuleViolationException("Combined application is missing");
        var head=group.getFirst();
        int expected=((java.util.List<?>)head.getCategoryDetails().get("combinedSegments")).size();
        if(group.size()!=expected || !CombinedLeaveGroup.leader(head) || group.stream().anyMatch(a->
                !CombinedLeaveGroup.managed(a) || !a.getEmployee().getId().equals(head.getEmployee().getId())
                || !CombinedLeaveGroup.leaderId(a).equals(head.getId()) || a.getStatus()!=head.getStatus()
                || !java.util.Objects.equals(a.getCurrentAssignedTo()==null?null:a.getCurrentAssignedTo().getId(),head.getCurrentAssignedTo()==null?null:head.getCurrentAssignedTo().getId())))
            throw new BusinessRuleViolationException("Combined application segments are inconsistent; no partial action is permitted");
        return group;
    }
    private LeaveApplication findForUpdateOrThrow(Long id) {
        return leaveApplicationRepository.findForUpdate(id)
                .orElseThrow(() -> new MasterDataNotFoundException(ENTITY_NAME, id));
    }
}
