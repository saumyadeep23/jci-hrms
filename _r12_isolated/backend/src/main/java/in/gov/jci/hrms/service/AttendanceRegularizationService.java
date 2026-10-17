package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.AttendanceRegularizationRequest;
import in.gov.jci.hrms.dto.AttendanceRegularizationResponse;
import in.gov.jci.hrms.dto.RegularizationDecisionRequest;
import in.gov.jci.hrms.entity.ApprovalStatus;
import in.gov.jci.hrms.entity.AttendanceDetailStatus;
import in.gov.jci.hrms.entity.AttendanceRegularizationApplication;
import in.gov.jci.hrms.entity.DailyAttendance;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveLedgerEntry;
import in.gov.jci.hrms.entity.LeaveLedgerSource;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.DuplicatePendingRegularizationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.AttendanceRegularizationApplicationRepository;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * HoD approval workflow for a REQUIRES_REGULARIZATION/UNAUTHORIZED_LATE day
 * (PIMS ALMS Phase 2, Section 5 - the one genuinely missing piece of the
 * attendance synthesizer/penalty cascade; the order-of-precedence,
 * flex-grace, and 3rd-strike-debit logic already exist in
 * AttendanceAggregationService/AttendanceLeaveDeductionService). Approving a
 * regularization recomputes work duration from the corrected times, resets
 * detail_status to PRESENT, and - only if AttendanceLeaveDeductionService
 * actually debited a 0.5-day penalty for this day (auto_penalty_debited) -
 * refunds it with a reversing ledger entry.
 */
@Service
@Transactional(readOnly = true)
public class AttendanceRegularizationService {

    /** ABSENT/HALF_DAY_ABSENT widened in alongside the original late/short-hours pair - same submit()/applyRegularization() flow handles a missing punch exactly as it handles a wrong one (both just need corrected in/out times and HoD sign-off). */
    private static final Set<AttendanceDetailStatus> REGULARIZABLE_STATUSES = Set.of(
            AttendanceDetailStatus.REQUIRES_REGULARIZATION, AttendanceDetailStatus.UNAUTHORIZED_LATE,
            AttendanceDetailStatus.ABSENT, AttendanceDetailStatus.HALF_DAY_ABSENT, AttendanceDetailStatus.MISSED_PUNCH);

    private final AttendanceRegularizationApplicationRepository regularizationRepository;
    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final EmployeeRepository employeeRepository;
    private final SupervisorResolutionService supervisorResolutionService;
    private final LatePenaltyReversalService latePenaltyReversalService;
    private final AttendanceRecomputeService recomputeService;
    private final AttendanceAuditService auditService;

    public AttendanceRegularizationService(AttendanceRegularizationApplicationRepository regularizationRepository,
                                            DailyAttendanceRepository dailyAttendanceRepository,
                                            EmployeeRepository employeeRepository,
                                            SupervisorResolutionService supervisorResolutionService,
                                            LatePenaltyReversalService latePenaltyReversalService,
                                            AttendanceRecomputeService recomputeService,
                                            AttendanceAuditService auditService) {
        this.recomputeService = recomputeService;
        this.auditService = auditService;
        this.regularizationRepository = regularizationRepository;
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.employeeRepository = employeeRepository;
        this.supervisorResolutionService = supervisorResolutionService;
        this.latePenaltyReversalService = latePenaltyReversalService;
    }

    /**
     * SEC-005 remediation (docs/security/SEC_001_002_REMEDIATION.md pattern, applied here as part
     * of the RBAC implementation): callerEmployeeId/onBehalfOfOthersPermitted are the controller's
     * already-resolved caller identity and authorization decision, re-checked here as
     * defense-in-depth (same pattern as MobilePunchService.create()).
     */
    @Transactional
    public AttendanceRegularizationResponse submit(AttendanceRegularizationRequest request, Long callerEmployeeId, boolean onBehalfOfOthersPermitted) {
        if (!onBehalfOfOthersPermitted && !request.employeeId().equals(callerEmployeeId)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Not authorized to submit an attendance regularization for employee " + request.employeeId() + " on behalf of another employee");
        }
        Employee employee = employeeRepository.findById(request.employeeId())
                .orElseThrow(() -> new EmployeeNotFoundException(request.employeeId()));
        DailyAttendance dailyAttendance = dailyAttendanceRepository
                .findByEmployeeIdAndAttendanceDate(employee.getId(), request.attendanceDate())
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "No attendance record exists for employee " + employee.getId() + " on " + request.attendanceDate()));
        if (!REGULARIZABLE_STATUSES.contains(dailyAttendance.getDetailStatus())) {
            throw new BusinessRuleViolationException(
                    "Attendance date " + request.attendanceDate() + " is not eligible for regularization (status: "
                            + dailyAttendance.getDetailStatus() + ")");
        }
        if (regularizationRepository.existsByEmployeeIdAndAttendanceDateAndApprovalStatus(
                employee.getId(), request.attendanceDate(), ApprovalStatus.PENDING)) {
            throw new DuplicatePendingRegularizationException(
                    "A regularization request for " + request.attendanceDate() + " is already pending approval");
        }

        if (!request.correctedOutTime().isAfter(request.correctedInTime())) {
            throw new BusinessRuleViolationException("CORRECTED_TIMES_INVALID: the corrected OUT time must be after the corrected IN time");
        }
        AttendanceRegularizationApplication application = new AttendanceRegularizationApplication(
                employee, request.attendanceDate(), dailyAttendance, request.reasonCode(), request.remarks(),
                request.correctedInTime(), request.correctedOutTime());
        supervisorResolutionService.resolveSupervisor(employee.getId())
                .ifPresent(resolution -> application.setDesignatedApprover(resolution.employee()));
        AttendanceRegularizationApplication persisted = regularizationRepository.saveAndFlush(application);
        auditService.record("REGULARIZATION_REQUESTED", callerEmployeeId, employee.getId(), request.attendanceDate(), "REGULARIZATION", String.valueOf(persisted.getId()), "PENDING", request.reasonCode().name());
        // a PENDING regularization makes the day unresolved (it blocks finalisation until decided) - refresh the daily result
        recomputeService.recomputeAfterCommit(employee.getId(), request.attendanceDate(), request.attendanceDate(), "REGULARIZATION_REQUESTED");
        return AttendanceRegularizationResponse.from(persisted);
    }

    /**
     * callerId is the specific employee this request was routed to (designatedApprover, resolved via
     * SupervisorResolutionService at submission time) - and only that employee, full stop. HR_ADMIN/SUPER_ADMIN
     * get broader READ access (see findAll()) so they can see every request across the organization, but acting
     * on one (approve/reject) stays restricted to the actual designated approver - an admin browsing the
     * all-requests view is not a substitute for the person whose sign-off the workflow requires.
     */
    @Transactional
    public AttendanceRegularizationResponse approve(Long id, RegularizationDecisionRequest decision, Long callerId) {
        AttendanceRegularizationApplication application = findOrThrow(id);
        Employee designatedApprover = application.getDesignatedApprover();
        boolean isDesignatedApprover = designatedApprover != null && designatedApprover.getId().equals(callerId);
        if (designatedApprover != null && designatedApprover.getId().equals(application.getEmployee().getId())) {
            throw new AccessDeniedException("SELF_APPROVAL_FORBIDDEN: an employee cannot decide their own regularization application");
        }
        if (!isDesignatedApprover) {
            throw new AccessDeniedException("You are not the designated approver for regularization application " + id);
        }
        if (application.getApprovalStatus() != ApprovalStatus.PENDING) {
            throw new BusinessRuleViolationException("Regularization application " + id + " has already been decided");
        }

        if (Boolean.TRUE.equals(decision.approve())) {
            applyRegularization(application);
            application.setApprovalStatus(ApprovalStatus.APPROVED);
        } else {
            application.setApprovalStatus(ApprovalStatus.REJECTED);
        }
        application.setApprovedAt(Instant.now());
        application.setApproverRemarks(decision.remarks());
        auditService.record(application.getApprovalStatus() == ApprovalStatus.APPROVED ? "REGULARIZATION_APPROVED" : "REGULARIZATION_REJECTED", callerId,
                application.getEmployee().getId(), application.getAttendanceDate(), "REGULARIZATION", String.valueOf(application.getId()), application.getApprovalStatus().name(), decision.remarks());
        // the evidence decision changes the daily result (and, inside a finalised period, raises the canonical correction requirement)
        recomputeService.recomputeAfterCommit(application.getEmployee().getId(), application.getAttendanceDate(), application.getAttendanceDate(), "REGULARIZATION");
        return AttendanceRegularizationResponse.from(application);
    }

    private void applyRegularization(AttendanceRegularizationApplication application) {
        DailyAttendance dailyAttendance = application.getDailyAttendance();
        if (dailyAttendance == null) {
            throw new BusinessRuleViolationException(
                    "Regularization application " + application.getId() + " has no linked attendance record");
        }

        long workedMinutes = Duration.between(application.getCorrectedInTime(), application.getCorrectedOutTime()).toMinutes();
        BigDecimal hours = BigDecimal.valueOf(workedMinutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);

        dailyAttendance.applyDetail(AttendanceDetailStatus.PRESENT,
                "Regularized by HoD approval - corrected punches applied", dailyAttendance.getLeaveApplication(),
                dailyAttendance.getTourRequest());
        dailyAttendance.setInTime(application.getCorrectedInTime());
        dailyAttendance.setOutTime(application.getCorrectedOutTime());
        dailyAttendance.setTotalWorkingHours(hours);
        dailyAttendance.setTotalWorkMinutes((int) workedMinutes);
        dailyAttendance.setRegularized(true);

        if (dailyAttendance.isAutoPenaltyDebited()) {
            refundPenalty(application, dailyAttendance);
            dailyAttendance.setAutoPenaltyDebited(false);
        }
        dailyAttendanceRepository.saveAndFlush(dailyAttendance);
    }

    /**
     * Reverses the original AttendanceLeaveDeductionService debit through the ONE central, idempotent reversal (LatePenaltyReversalService): a linked, immutable
     * +0.5 ledger entry carrying the approver, the attendance event and the before/after balance - the original debit is never touched. Nothing is posted when the
     * penalty was already reversed (e.g. by an approved condonation) or never debited.
     */
    private void refundPenalty(AttendanceRegularizationApplication application, DailyAttendance dailyAttendance) {
        LeaveLedgerEntry originalDebit = latePenaltyReversalService.originalDebitFor(dailyAttendance.getId());
        if (originalDebit == null || latePenaltyReversalService.isReversed(originalDebit.getId())) {
            return;
        }
        if (originalDebit.getLeaveType() != null && "LWP".equalsIgnoreCase(originalDebit.getLeaveType().getCode())) {
            // A Leave-ledger refund must never independently undo an LWP consequence that may already have affected salary: fail safely, no silent payroll rewrite.
            throw new BusinessRuleViolationException("PAYROLL_CORRECTION_REQUIRED: the penalty of " + dailyAttendance.getAttendanceDate()
                    + " fell to Leave Without Pay; approving this regularization would need a payroll correction, which is not done through the leave ledger");
        }
        Employee approver = application.getDesignatedApprover();
        latePenaltyReversalService.reverse(originalDebit.getId(), LatePenaltyReversalService.Origin.REGULARIZATION, approver, approver, null,
                "Attendance regularization application " + application.getId() + " approved for " + dailyAttendance.getAttendanceDate());
    }

    private AttendanceRegularizationApplication findOrThrow(Long id) {
        return regularizationRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Attendance Regularization Application", id));
    }

    /** RegularizationApprovalQueuePage's metric cards/status filter - every request ever routed to this approver, any status, newest first. */
    public List<AttendanceRegularizationResponse> findAllDecidedByApprover(Long approverId) {
        return regularizationRepository.findByDesignatedApproverId(approverId).stream()
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .map(AttendanceRegularizationResponse::from)
                .toList();
    }

    /** HR_ADMIN/SUPER_ADMIN organization-wide visibility - every regularization request regardless of designated approver, newest first. View-only: acting on one still requires approve()'s designated-approver check. */
    public List<AttendanceRegularizationResponse> findAll() {
        return regularizationRepository.findAll().stream()
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .map(AttendanceRegularizationResponse::from)
                .toList();
    }
}
