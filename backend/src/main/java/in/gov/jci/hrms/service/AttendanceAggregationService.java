package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.DailyAttendanceDetailResponse;
import in.gov.jci.hrms.entity.ApprovalStatus;
import in.gov.jci.hrms.entity.AttendanceDetailStatus;
import in.gov.jci.hrms.entity.AttendanceRegularizationApplication;
import in.gov.jci.hrms.entity.ReviewStatus;
import in.gov.jci.hrms.repository.AttendanceRegularizationApplicationRepository;
import in.gov.jci.hrms.entity.AttendanceStatus;
import in.gov.jci.hrms.entity.DailyAttendance;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Holiday;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.entity.MobilePunch;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ShiftMaster;
import in.gov.jci.hrms.entity.TourRequest;
import in.gov.jci.hrms.entity.TourRequestStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.HolidayRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import in.gov.jci.hrms.repository.TourRequestRepository;
import in.gov.jci.hrms.service.ShiftResolutionService.ShiftDetails;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Evaluates one employee-day at a time against JCI Circular JCI/HO/Pers/2024-25/53
 * (office timing/grace/concession rules) and sanctioned leave/holiday data,
 * persisting the result to daily_attendance. Unlike MobilePunchService's
 * getMyHistory (which stays exactly as-is - a non-persisted, purely
 * descriptive on-the-fly view), this is the authoritative engine: it writes
 * daily_attendance rows for the first time in this codebase's history.
 *
 * Payroll (PayrollComputationService/PayrollReportingService) keeps reading
 * only the coarse AttendanceStatus column - see DailyAttendance.toCoarseStatus()
 * for the deterministic mapping every detail status collapses to, so this
 * service introduces no payroll behavior change on its own. LATE_SHORT_HOURS
 * and UNAUTHORIZED_LATE days instead trigger AttendanceLeaveDeductionService
 * inline (see evaluateAndPersist) - REQUIRES_REGULARIZATION does not, since
 * it's still within the monthly concession allowance and pending, not yet a
 * confirmed violation.
 */
@Service
@Transactional(readOnly = true)
public class AttendanceAggregationService {

    private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Kolkata");

    /**
     * "Max 1 hr late concession, limit 2/month" - literal spec pseudocode is
     * "occurrences <= 2 -> REQUIRES_REGULARIZATION", so a 3rd occurrence
     * this month is still eligible; only the 4th+ becomes UNAUTHORIZED_LATE.
     */
    private static final int MONTHLY_CONCESSION_LIMIT = 2;
    private static final LocalTime FIRST_HALF_PUNCH_WINDOW_START = LocalTime.of(14, 0);
    private static final LocalTime FIRST_HALF_PUNCH_WINDOW_END = LocalTime.of(14, 30);

    /** Statuses decided by leave / tour / calendar / no evidence - late & early minutes do not apply to them. */
    private static final Set<AttendanceDetailStatus> NON_PUNCH_STATUSES =
            Set.of(AttendanceDetailStatus.ON_LEAVE, AttendanceDetailStatus.ON_TOUR, AttendanceDetailStatus.HOLIDAY, AttendanceDetailStatus.WEEKOFF,
                    AttendanceDetailStatus.WORKED_HOLIDAY, AttendanceDetailStatus.WORKED_WEEKOFF, AttendanceDetailStatus.ABSENT);
    /** A PENDING regularization only blocks a day that regularization can actually change. */
    private static final Set<AttendanceDetailStatus> REGULARIZABLE_FOR_PENDING = Set.of(AttendanceDetailStatus.REQUIRES_REGULARIZATION, AttendanceDetailStatus.UNAUTHORIZED_LATE,
            AttendanceDetailStatus.ABSENT, AttendanceDetailStatus.HALF_DAY_ABSENT, AttendanceDetailStatus.MISSED_PUNCH);
    private static final Set<AttendanceDetailStatus> CONCESSION_STATUSES =
            Set.of(AttendanceDetailStatus.REQUIRES_REGULARIZATION, AttendanceDetailStatus.UNAUTHORIZED_LATE);
    /** Days whose consequence is a leave-ledger debit, not extra loss-of-pay - see AttendanceLeaveDeductionService. */
    private static final Set<AttendanceDetailStatus> AUTO_DEBIT_TRIGGER_STATUSES =
            Set.of(AttendanceDetailStatus.LATE_SHORT_HOURS, AttendanceDetailStatus.UNAUTHORIZED_LATE);
    /** JCI's Head Office is in Kolkata - mirrors HolidayService.HO_STATE. */
    private static final String HO_STATE = "West Bengal";
    /** Holiday.state values meaning "applies everywhere" - mirrors HolidayService.isApplicable, plus "ALL" (the Holiday & RH Publisher's literal national marker, translated to Holiday.state == null at persistence time, but tolerated here too in case of legacy data). */
    private static final Set<String> NATIONAL_STATE_MARKERS = Set.of("CENTRAL", "ALL");

    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final LeaveApplicationRepository leaveApplicationRepository;
    private final HolidayRepository holidayRepository;
    private final MobilePunchRepository mobilePunchRepository;
    private final EmployeeRepository employeeRepository;
    private final TourRequestRepository tourRequestRepository;
    private final AttendanceLeaveDeductionService attendanceLeaveDeductionService;
    private final ShiftResolutionService shiftResolutionService;
    private final AttendanceRegularizationApplicationRepository regularizationRepository;
    private final LatePenaltyReversalService latePenaltyReversalService;
    private final AttendanceCorrectionService correctionService;
    private final AttendanceDayLock dayLock;
    private final Clock clock;
    /** Optional only for direct unit construction; Spring always injects the approved office-day policy overlay. */
    @Autowired(required = false) private OfficeAttendanceConcessionService officeAttendanceConcessionService;
    @Autowired private BasOfficialDutyService basOfficialDutyService;

    @Autowired
    public AttendanceAggregationService(DailyAttendanceRepository dailyAttendanceRepository,
                                         LeaveApplicationRepository leaveApplicationRepository,
                                         HolidayRepository holidayRepository,
                                         MobilePunchRepository mobilePunchRepository,
                                         EmployeeRepository employeeRepository,
                                         TourRequestRepository tourRequestRepository,
                                         AttendanceLeaveDeductionService attendanceLeaveDeductionService,
                                         ShiftResolutionService shiftResolutionService,
                                         AttendanceRegularizationApplicationRepository regularizationRepository,
                                         LatePenaltyReversalService latePenaltyReversalService,
                                         AttendanceCorrectionService correctionService,
                                         AttendanceDayLock dayLock) {
        this(dailyAttendanceRepository, leaveApplicationRepository, holidayRepository, mobilePunchRepository,
                employeeRepository, tourRequestRepository, attendanceLeaveDeductionService, shiftResolutionService,
                regularizationRepository, latePenaltyReversalService, correctionService, dayLock, Clock.system(DISPLAY_ZONE));
    }

    /** Package-visible so tests can pin "today" - the today-is-still-open check is otherwise genuinely wall-clock-dependent. */
    AttendanceAggregationService(DailyAttendanceRepository dailyAttendanceRepository,
                                  LeaveApplicationRepository leaveApplicationRepository,
                                  HolidayRepository holidayRepository,
                                  MobilePunchRepository mobilePunchRepository,
                                  EmployeeRepository employeeRepository,
                                  TourRequestRepository tourRequestRepository,
                                  AttendanceLeaveDeductionService attendanceLeaveDeductionService,
                                  ShiftResolutionService shiftResolutionService,
                                  AttendanceRegularizationApplicationRepository regularizationRepository,
                                  LatePenaltyReversalService latePenaltyReversalService,
                                  AttendanceCorrectionService correctionService,
                                  AttendanceDayLock dayLock,
                                  Clock clock) {
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.leaveApplicationRepository = leaveApplicationRepository;
        this.holidayRepository = holidayRepository;
        this.mobilePunchRepository = mobilePunchRepository;
        this.employeeRepository = employeeRepository;
        this.tourRequestRepository = tourRequestRepository;
        this.attendanceLeaveDeductionService = attendanceLeaveDeductionService;
        this.shiftResolutionService = shiftResolutionService;
        this.regularizationRepository = regularizationRepository;
        this.latePenaltyReversalService = latePenaltyReversalService;
        this.correctionService = correctionService;
        this.dayLock = dayLock;
        this.clock = clock;
    }

    /**
     * Evaluates and persists every day of the month from day 1 through
     * today (a future month/day hasn't happened yet, so it's simply not
     * included). A "today" with an IN punch but no OUT yet is persisted as
     * IN_PROGRESS (see evaluatePipelineOrNull) rather than skipped; only a
     * today with zero punches at all is skipped, since it's not yet
     * possible to say the day is ABSENT while it's still ongoing.
     *
     * The whole month is one transaction: if AttendanceLeaveDeductionService
     * hits a genuine configuration error (e.g. CL/EL/LWP leave types not
     * seeded), the entire month's evaluation rolls back rather than leaving
     * some days persisted and others not - a deliberate all-or-nothing unit
     * of work, not a bug.
     */
    @Transactional
    public List<DailyAttendanceDetailResponse> evaluateMonth(Long employeeId, int year, int month) {
        YearMonth yearMonth;
        try {
            yearMonth = YearMonth.of(year, month);
        } catch (DateTimeException e) {
            throw new BusinessRuleViolationException("Invalid year/month: " + year + "-" + month);
        }

        LocalDate today = LocalDate.now(clock);
        YearMonth currentYearMonth = YearMonth.from(today);
        if (yearMonth.isAfter(currentYearMonth)) {
            return List.of();
        }
        LocalDate lastDayToEvaluate = yearMonth.equals(currentYearMonth) ? today : yearMonth.atEndOfMonth();

        Employee employee = resolveEmployee(employeeId);
        List<DailyAttendanceDetailResponse> results = new ArrayList<>();
        for (LocalDate date = yearMonth.atDay(1); !date.isAfter(lastDayToEvaluate); date = date.plusDays(1)) {
            evaluateAndPersist(employee, date, today, "MONTH_EVALUATION").ifPresent(results::add);
        }
        return results;
    }

    /**
     * Reads already-persisted authoritative decisions without starting a new
     * evaluation. This keeps attendance history available if a refresh is
     * temporarily blocked by a separate data-integrity issue.
     */
    @Transactional(readOnly = true)
    public List<DailyAttendanceDetailResponse> persistedMonth(Long employeeId, int year, int month) {
        YearMonth yearMonth;
        try {
            yearMonth = YearMonth.of(year, month);
        } catch (DateTimeException e) {
            throw new BusinessRuleViolationException("Invalid year/month: " + year + "-" + month);
        }
        resolveEmployee(employeeId);
        return dailyAttendanceRepository.findByEmployeeIdAndAttendanceDateBetween(
                        employeeId, yearMonth.atDay(1), yearMonth.atEndOfMonth()).stream()
                .sorted(Comparator.comparing(DailyAttendance::getAttendanceDate))
                .map(DailyAttendanceDetailResponse::from)
                .toList();
    }

    /**
     * Evaluates and persists a single day - e.g. to re-run after HR corrects
     * a punch or sanctions a leave application retroactively, or immediately
     * after a punch is saved (see MobilePunchService.create). Throws if the
     * date is in the future, or if it's today with zero punches at all yet
     * (a day with no attendance signal at all can't be finalized into
     * PRESENT/ABSENT/etc. while it's still ongoing) - but succeeds, returning
     * an IN_PROGRESS result, for today with an IN punch and no OUT yet.
     *
     * REQUIRES_NEW rather than the default REQUIRED: MobilePunchService.
     * syncDailyAttendance() calls this from inside its own punch-creation
     * transaction and deliberately catches any RuntimeException from it so a
     * sync failure can never fail the punch itself - but catching the
     * exception in Java doesn't undo Spring marking a shared (REQUIRED)
     * transaction rollback-only the moment it propagates through this
     * method's transactional boundary, which surfaced as an
     * UnexpectedRollbackException on the punch commit regardless of that
     * catch block. Running in its own transaction means a failure here
     * rolls back only this method's own work, leaving the punch's
     * transaction free to commit as intended.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DailyAttendanceDetailResponse evaluateDay(Long employeeId, LocalDate date) {
        return evaluateDay(employeeId, date, "RECOMPUTE");
    }

    /**
     * {@code reason} names what triggered the recomputation (LATE_PUNCH, REGULARIZATION, LEAVE_CANCELLED, CONDONATION, ...). If the date lies in an already FINALISED payroll
     * period and the day's amounts now differ from the frozen snapshot, the reason is recorded on the single canonical correction requirement (see AttendanceCorrectionService);
     * the snapshot itself is never modified.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DailyAttendanceDetailResponse evaluateDay(Long employeeId, LocalDate date, String reason) {
        LocalDate today = LocalDate.now(clock);
        if (date.isAfter(today)) {
            throw new BusinessRuleViolationException("Cannot evaluate a future date: " + date);
        }
        Employee employee = resolveEmployee(employeeId);
        return evaluateAndPersist(employee, date, today, reason)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Cannot evaluate " + date + " yet - no punches recorded for today"));
    }

    /** Joins the HR resolution transaction so evidence and attendance commit or roll back together. */
    @Transactional
    public void evaluateRecordedOfficialDuty(Long employeeId, LocalDate date) {
        LocalDate today = LocalDate.now(clock);
        if (date.isAfter(today)) throw new BusinessRuleViolationException("Cannot evaluate a future date: " + date);
        evaluateAndPersist(resolveEmployee(employeeId), date, today, "BAS_HR_OFFICIAL_DUTY")
                .orElseThrow(() -> new BusinessRuleViolationException("Official-duty attendance could not be evaluated"));
    }

    private Optional<DailyAttendanceDetailResponse> evaluateAndPersist(Employee employee, LocalDate date, LocalDate today, String reason) {
        dayLock.lock(employee.getId(), date);   // serialise this employee-day: every evaluation sees ALL committed evidence and never races the row creation
        List<AttendanceRegularizationApplication> regularizations = regularizationRepository.findByEmployeeIdAndAttendanceDate(employee.getId(), date);
        PipelineResult result = evaluatePipelineOrNull(employee, date, today, regularizations);
        if (result == null) {
            return Optional.empty();
        }

        Optional<DailyAttendance> existing = dailyAttendanceRepository.findByEmployeeIdAndAttendanceDate(employee.getId(), date);
        boolean isNew = existing.isEmpty();
        DailyAttendance record = existing.orElseGet(() -> new DailyAttendance(employee, date, AttendanceStatus.ABSENT));
        AttendanceDetailStatus previous = record.getDetailStatus();
        Instant previousIn = record.getInTime();
        Instant previousOut = record.getOutTime();
        record.applyDetail(result.detailStatus(), result.remarks(), result.leaveApplication(), result.tourRequest());
        record.setInTime(result.inTime());
        record.setOutTime(result.outTime());
        record.setTotalWorkingHours(result.totalWorkingHours());
        DailyAttendance saved = dailyAttendanceRepository.saveAndFlush(record);

        if (AUTO_DEBIT_TRIGGER_STATUSES.contains(saved.getDetailStatus())) {
            attendanceLeaveDeductionService.debitForUnauthorizedAttendance(employee, saved);
        }

        boolean changed = stampResult(saved, employee, date, result, regularizations);
        boolean evidenceChanged = previous != saved.getDetailStatus() || !java.util.Objects.equals(previousIn, saved.getInTime()) || !java.util.Objects.equals(previousOut, saved.getOutTime());
        if (!isNew && (changed || evidenceChanged)) {
            saved.bumpRevision();
        }
        saved = dailyAttendanceRepository.saveAndFlush(saved);
        correctionService.onDailyResult(saved, reason);
        return Optional.of(DailyAttendanceDetailResponse.from(saved));
    }

    /** Derives shift context, lateness/early departure, the source of the decision and the pay consequence of the day and stamps them on the row. Returns true when the result changed. */
    private boolean stampResult(DailyAttendance saved, Employee employee, LocalDate date, PipelineResult result, List<AttendanceRegularizationApplication> regularizations) {
        ShiftDetails shiftDetails = shiftResolutionService.resolveShiftForEmployee(employee.getId(), date);
        ShiftMaster shift = shiftDetails == null ? null : shiftDetails.shift();
        AttendanceDetailStatus status = saved.getDetailStatus();
        boolean punchEvaluated = !NON_PUNCH_STATUSES.contains(status);

        Instant scheduledStart = null;
        Instant scheduledEnd = null;
        Integer late = null;
        Integer early = null;
        String shiftCode = null;
        if (shift != null) {
            shiftCode = shift.getShiftCode();
            PunchAttributionService.ShiftWindow window = PunchAttributionService.ShiftWindow.of(date, shift);
            scheduledStart = window.start();
            scheduledEnd = window.end();
            if (punchEvaluated && result.inTime() != null) {
                late = (int) Math.max(0, Duration.between(window.start(), result.inTime()).toMinutes());
            }
            if (punchEvaluated && result.outTime() != null) {
                early = (int) Math.max(0, Duration.between(result.outTime(), window.end()).toMinutes());
            }
        }

        boolean regularizationApproved = regularizations.stream().anyMatch(r -> r.getApprovalStatus() == ApprovalStatus.APPROVED);
        boolean regularizationRejected = regularizations.stream().anyMatch(r -> r.getApprovalStatus() == ApprovalStatus.REJECTED)
                && regularizations.stream().noneMatch(r -> r.getApprovalStatus() == ApprovalStatus.APPROVED);
        boolean regularizationPending = regularizations.stream().anyMatch(r -> r.getApprovalStatus() == ApprovalStatus.PENDING);
        String leavePay = saved.getLeaveApplication() == null ? null : payOf(saved.getLeaveApplication());
        boolean lwpPenalty = AUTO_DEBIT_TRIGGER_STATUSES.contains(status) && latePenaltyReversalService.lwpPenaltyStands(saved.getId());
        DailyConsequence consequence = DailyConsequence.resolve(status, leavePay, lwpPenalty, regularizationRejected);

        String unresolved = result.conflict();
        if (unresolved == null && regularizationPending && REGULARIZABLE_FOR_PENDING.contains(status)) {
            unresolved = "REGULARIZATION_PENDING";
        }
        String source = regularizationApproved && status == AttendanceDetailStatus.PRESENT ? "REGULARIZATION"
                : saved.getLeaveApplication() != null ? "LEAVE"
                : saved.getTourRequest() != null ? "TOUR"
                : status == AttendanceDetailStatus.ON_TOUR ? "HR_OFFICIAL_DUTY"
                : status == AttendanceDetailStatus.HOLIDAY || status == AttendanceDetailStatus.WEEKOFF ? "CALENDAR"
                : status == AttendanceDetailStatus.WORKED_HOLIDAY || status == AttendanceDetailStatus.WORKED_WEEKOFF ? "CALENDAR_WORK"
                : result.inTime() == null && result.outTime() == null ? "NONE" : "PUNCH";
        Long roId = employee.getRegionalOffice() == null ? null : employee.getRegionalOffice().getId();
        Long dpcId = employee.getDepartmentalPurchaseCentre() == null ? null : employee.getDepartmentalPurchaseCentre().getId();
        return saved.applyResult(shiftCode, scheduledStart, scheduledEnd, late, early, roId, dpcId, source, consequence, unresolved);
    }

    /** Leave OWNS the pay consequence of a sanctioned application; a legacy application without one takes the single documented default. */
    private static String payOf(LeaveApplication application) {
        String pay = application.getPayConsequence();
        if (pay != null) {
            return pay;
        }
        return DailyConsequence.legacyDefault(application.getLeaveType() == null ? null : application.getLeaveType().getCode());
    }

    private record PipelineResult(AttendanceDetailStatus detailStatus, String remarks, LeaveApplication leaveApplication,
                                   TourRequest tourRequest, Instant inTime, Instant outTime, BigDecimal totalWorkingHours, String conflict) {

        PipelineResult(AttendanceDetailStatus detailStatus, String remarks, LeaveApplication leaveApplication,
                       TourRequest tourRequest, Instant inTime, Instant outTime, BigDecimal totalWorkingHours) {
            this(detailStatus, remarks, leaveApplication, tourRequest, inTime, outTime, totalWorkingHours, null);
        }

        PipelineResult withConflict(String reason) {
            return new PipelineResult(detailStatus, remarks, leaveApplication, tourRequest, inTime, outTime, totalWorkingHours, reason);
        }
    }

    private PipelineResult evaluatePipelineOrNull(Employee employee, LocalDate date, LocalDate today, List<AttendanceRegularizationApplication> regularizations) {
        List<MobilePunch> punches = punchesForDate(employee.getId(), date);
        // First-In / Last-Out over the SHIFT-ATTRIBUTED, non-rejected evidence: the earliest IN, and the latest OUT that comes AFTER it. An OUT that precedes every IN is an orphan
        // (it never becomes the day's Last-Out) - the day is then a missed punch, not a guess.
        Optional<Instant> firstIn = punches.stream().filter(p -> p.getPunchType() == PunchType.IN)
                .map(MobilePunch::getPunchTime).findFirst();
        Optional<Instant> lastOut = firstIn.isEmpty() ? Optional.empty() : punches.stream().filter(p -> p.getPunchType() == PunchType.OUT)
                .map(MobilePunch::getPunchTime).filter(t -> t.isAfter(firstIn.get())).reduce((first, second) -> second);

        // Resolved once per day: HO/RO 5-day week vs. DPC 6-day week, and
        // (via employee_shift_schedule) any explicit roster override - see
        // ShiftResolutionService's javadoc. Needed by Step 1 (half-day leave
        // window), Step 2 (weekly-off), and Step 3 (on-time/late/hours
        // thresholds) below.
        ShiftDetails shiftDetails = shiftResolutionService.resolveShiftForEmployee(employee.getId(), date);

        // Step 1: sanctioned leave (CCS 1972 Rules) - resolved regardless of
        // punches/today-openness, since a day on leave has no "still open"
        // notion the way a working day's OUT punch does. Leave keeps
        // precedence over tour: an employee can't be simultaneously
        // sanctioned for leave and on tour for the same day.
        Optional<PipelineResult> leaveResult = evaluateLeave(employee, date, firstIn, lastOut, shiftDetails);
        if (leaveResult.isPresent()) {
            return leaveResult.get();
        }

        // A submitted leave request is a pending HR decision. It must be resolved before the
        // payroll snapshot is frozen; until then the day is provisionally absent, never silently
        // treated as sanctioned leave.
        if (!leaveApplicationRepository.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                employee.getId(), LeaveApplicationStatus.PENDING_APPROVAL, date, date).isEmpty()) {
            return new PipelineResult(AttendanceDetailStatus.ABSENT, "Leave application awaiting sanction", null, null,
                    firstIn.orElse(null), lastOut.orElse(null), null).withConflict("LEAVE_PENDING_APPROVAL");
        }

        // Step 1b: approved tour/official duty - also resolved regardless of
        // punches (a punch on a tour day is expected/allowed, not a
        // conflict - it just adds a "Tour + Punched" note to the remarks).
        Optional<PipelineResult> tourResult = evaluateTour(employee, date, firstIn, lastOut, shiftDetails, regularizations);
        if (tourResult.isPresent()) {
            return tourResult.get();
        }

        // HR-recorded official duty is attendance evidence, independent of a tour request.
        if (basOfficialDutyService != null && basOfficialDutyService.covers(employee.getId(), date)) {
            return new PipelineResult(AttendanceDetailStatus.ON_TOUR, "Official duty recorded by HR (BAS resolution)", null, null,
                    firstIn.orElse(null), lastOut.orElse(null), null);
        }

        // Step 1c: an APPROVED regularization is the authoritative correction of the punch evidence - a later re-evaluation must never undo it.
        Optional<AttendanceRegularizationApplication> approved = regularizations.stream().filter(r -> r.getApprovalStatus() == ApprovalStatus.APPROVED).findFirst();
        if (approved.isPresent()) {
            AttendanceRegularizationApplication r = approved.get();
            long minutes = Duration.between(r.getCorrectedInTime(), r.getCorrectedOutTime()).toMinutes();
            return new PipelineResult(AttendanceDetailStatus.PRESENT, "Regularized by HoD approval - corrected punches applied", null, null,
                    r.getCorrectedInTime(), r.getCorrectedOutTime(), toHours(minutes));
        }

        // Step 2: calendar days. A weekly off or applicable gazetted holiday with no punch, or
        // merely an incomplete punch, remains a non-working day and must not resolve to an
        // absence or block payroll finalisation with an open exception - it stays the calendar
        // result (WEEKOFF/HOLIDAY). A complete IN/OUT pair is instead recorded below as work
        // performed on that calendar day, without normal working-day penalties or approval.
        boolean incompletePunch = firstIn.isEmpty() || lastOut.isEmpty();
        if (punches.isEmpty() || incompletePunch) {
            Optional<PipelineResult> calendarResult = evaluateCalendar(employee, date, shiftDetails);
            if (calendarResult.isPresent()) {
                PipelineResult calendar = calendarResult.get();
                if (punches.isEmpty()) {
                    return calendar;
                }
                return new PipelineResult(calendar.detailStatus(), calendar.remarks() + " (incomplete punch ignored for attendance finalisation)",
                        null, null, null, null, null);
            }
        }

        // Complete evidence on a non-working day is attendance actually performed. Preserve the
        // calendar identity in the detail status, record hours, and deliberately bypass normal
        // late/early/short-hours penalties and any approval workflow.
        Optional<PipelineResult> calendarResult = evaluateCalendar(employee, date, shiftDetails);
        if (calendarResult.isPresent()) {
            PipelineResult calendar = calendarResult.get();
            AttendanceDetailStatus workedStatus = calendar.detailStatus() == AttendanceDetailStatus.HOLIDAY
                    ? AttendanceDetailStatus.WORKED_HOLIDAY : AttendanceDetailStatus.WORKED_WEEKOFF;
            long workedMinutes = workedMinutes(firstIn, lastOut);
            return new PipelineResult(workedStatus, "Worked on " + calendar.remarks(), null, null,
                    firstIn.orElse(null), lastOut.orElse(null), toHours(workedMinutes));
        }

        // An approved office concession is below leave/tour/regularization and calendar precedence:
        // it cannot turn a weekly off or gazetted holiday into attendance, and it never alters raw punches.
        Optional<OfficeAttendanceConcessionService.Applicable> officeConcession = officeAttendanceConcessionService == null
                ? Optional.empty() : officeAttendanceConcessionService.applicableFor(employee, date);
        if (officeConcession.isPresent() && officeConcession.get().concession().isFullDayRelaxation()) {
            long minutes = firstIn.isPresent() && lastOut.isPresent() ? workedMinutes(firstIn, lastOut) : 0;
            return new PipelineResult(AttendanceDetailStatus.PRESENT, "Approved office full-day attendance relaxation", null, null,
                    firstIn.orElse(null), lastOut.orElse(null), firstIn.isPresent() && lastOut.isPresent() ? toHours(minutes) : null);
        }

        // Step 3 needs a closed day if it's today - can't judge lateness/
        // short-hours against a day that hasn't finished yet. But an IN
        // punch with no OUT yet is not "nothing happened" either - persist
        // a live IN_PROGRESS row (superseded once OUT is punched and this
        // branch stops applying) rather than silently skipping the day, so
        // a punch is reflected in daily_attendance/the history table right
        // away instead of only after the day closes.
        if (date.equals(today) && lastOut.isEmpty()) {
            if (firstIn.isEmpty()) {
                return null;
            }
            return new PipelineResult(AttendanceDetailStatus.IN_PROGRESS, "Punched in - day not yet closed out",
                    null, null, firstIn.get(), null, null);
        }
        return evaluatePunches(employee, date, firstIn, lastOut, shiftDetails.shift(), !punches.isEmpty(), officeConcession.orElse(null));
    }

    /**
     * The counted evidence of one BUSINESS date: punches are looked up over a three-day window and kept when their stored, shift-attributed attendance_date is this date (a legacy
     * punch without one falls back to its own IST calendar date). Rejected punches are evidence only and are never counted. An overnight shift's after-midnight OUT therefore
     * belongs to the date the shift started.
     */
    private List<MobilePunch> punchesForDate(Long employeeId, LocalDate date) {
        Instant start = date.minusDays(1).atStartOfDay(DISPLAY_ZONE).toInstant();
        Instant end = date.plusDays(2).atStartOfDay(DISPLAY_ZONE).toInstant();
        return mobilePunchRepository.findByEmployeeIdAndPunchTimeBetweenOrderByPunchTimeAsc(employeeId, start, end).stream()
                .filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED)
                .filter(p -> (p.getAttendanceDate() != null ? p.getAttendanceDate() : p.getPunchTime().atZone(DISPLAY_ZONE).toLocalDate()).equals(date))
                .toList();
    }

    private Optional<PipelineResult> evaluateLeave(Employee employee, LocalDate date, Optional<Instant> firstIn,
                                                     Optional<Instant> lastOut, ShiftDetails shiftDetails) {
        List<LeaveApplication> applications = leaveApplicationRepository
                .findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        employee.getId(), LeaveApplicationStatus.APPROVED, date, date);
        if (applications.isEmpty()) {
            return Optional.empty();
        }
        LeaveApplication application = applications.get(0);
        ShiftMaster shift = shiftDetails.shift();

        if (application.getLeaveSession() == LeaveSession.FULL_DAY) {
            // Leave decides which days of its range it counts. A leave whose counted days are fewer than its calendar span excluded its non-working days (holiday / weekly off):
            // such a day is not a leave day and falls through to the calendar - Attendance neither re-debits nor re-decides admissibility.
            if (application.getTotalDays() != null && application.getStartDate() != null && application.getEndDate() != null
                    && application.getTotalDays().compareTo(BigDecimal.valueOf(application.getEndDate().toEpochDay() - application.getStartDate().toEpochDay() + 1)) < 0
                    && evaluateCalendar(employee, date, shiftDetails).isPresent()) {
                return Optional.empty();
            }
            String remarks = "Sanctioned " + application.getLeaveType().getName();
            PipelineResult leave = new PipelineResult(AttendanceDetailStatus.ON_LEAVE, remarks, application, null,
                    firstIn.orElse(null), lastOut.orElse(null), null);
            // Contradictory evidence is reported, never silently resolved: two overlapping sanctions, a sanctioned tour on the same day, or work punched on a full-day leave.
            if (applications.size() > 1) {
                return Optional.of(leave.withConflict("LEAVE_OVERLAP"));
            }
            if (!tourRequestRepository.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                    employee.getId(), TourRequestStatus.APPROVED, date, date).isEmpty()) {
                return Optional.of(leave.withConflict("LEAVE_TOUR_CONFLICT"));
            }
            if (firstIn.isPresent() || lastOut.isPresent()) {
                return Optional.of(leave.withConflict("PUNCH_ON_FULL_DAY_LEAVE"));
            }
            return Optional.of(leave);
        }
        int leaveMask = application.getLeaveSession() == LeaveSession.FIRST_HALF ? 1 : 2;
        var matchingTours = tourRequestRepository.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                employee.getId(), TourRequestStatus.APPROVED, date, date);
        for (TourRequest tour : matchingTours) {
            if ((tour.sessionsOn(date) & leaveMask) == 0) {
                return Optional.of(new PipelineResult(AttendanceDetailStatus.HALF_DAY_PRESENT,
                    "Half-day sanctioned leave + " + tour.getRequestNumber() + " (official tour)", application, tour,
                    firstIn.orElse(null), lastOut.orElse(null), null));
            }
        }
        PipelineResult halfLeave = evaluateHalfDayLeave(application, firstIn, lastOut, shift);
        if (!matchingTours.isEmpty()) halfLeave = halfLeave.withConflict("LEAVE_TOUR_CONFLICT");
        return Optional.of(halfLeave);
    }

    /**
     * 1st Half CL requires a punch 14:00-14:30 (afternoon attendance, a
     * fixed org-wide window independent of shift); 2nd Half CL requires a
     * punch within the resolved shift's own start-to-grace-cutoff window.
     * Only meaningful once Phase D lets leaveSession actually be set to
     * FIRST_HALF/SECOND_HALF when creating a leave application - this
     * branch is unreachable in practice until then, but implemented now so
     * the pipeline is complete rather than a stub.
     */
    private PipelineResult evaluateHalfDayLeave(LeaveApplication application, Optional<Instant> firstIn,
                                                 Optional<Instant> lastOut, ShiftMaster shift) {
        String leaveCode = application.getLeaveType().getCode();
        LocalTime windowStart = application.getLeaveSession() == LeaveSession.FIRST_HALF
                ? FIRST_HALF_PUNCH_WINDOW_START : shift.getStartTime();
        LocalTime windowEnd = application.getLeaveSession() == LeaveSession.FIRST_HALF
                ? FIRST_HALF_PUNCH_WINDOW_END : graceCutoff(shift);

        boolean punchedWithinRequiredWindow = firstIn.map(this::localTime)
                .map(time -> !time.isBefore(windowStart) && !time.isAfter(windowEnd))
                .orElse(false);
        long workedMinutes = workedMinutes(firstIn, lastOut);
        BigDecimal hours = toHours(workedMinutes);

        if (punchedWithinRequiredWindow && workedMinutes >= halfDayMinutes(shift)) {
            return new PipelineResult(AttendanceDetailStatus.HALF_DAY_PRESENT,
                    "Half Day Leave (0.5 " + leaveCode + ")", application, null, firstIn.orElse(null), lastOut.orElse(null), hours);
        }
        return new PipelineResult(AttendanceDetailStatus.HALF_DAY_SHORT,
                "Half Day Leave (0.5 " + leaveCode + ") - required punch session not met", application, null,
                firstIn.orElse(null), lastOut.orElse(null), hours);
    }

    private Optional<PipelineResult> evaluateTour(Employee employee, LocalDate date,
            Optional<Instant> firstIn, Optional<Instant> lastOut, ShiftDetails shiftDetails,
            List<AttendanceRegularizationApplication> regularizations) {
        List<TourRequest> tours = tourRequestRepository
                .findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        employee.getId(), TourRequestStatus.APPROVED, date, date);
        if (tours.isEmpty()) return Optional.empty();
        TourRequest tour = tours.get(0);
        int mask = 0;
        boolean overlap = false;
        for (TourRequest t : tours) {
            int next = t.sessionsOn(date);
            if ((mask & next) != 0) overlap = true;
            mask |= next;
        }
        String remarks = "Official Tour / OD - Sanctioned to " + tour.getDestination()
                + (firstIn.isPresent() || lastOut.isPresent() ? " (Tour + Punched)" : "");
        if (tour.getDetailsJson() != null) remarks += " [" + tour.getRequestNumber() + "]";
        Optional<PipelineResult> calendar = evaluateCalendar(employee, date, shiftDetails);
        if (calendar.isPresent()) {
            PipelineResult c = calendar.get();
            return Optional.of(new PipelineResult(c.detailStatus(), c.remarks() + "; " + remarks, null, tour,
                    firstIn.orElse(null), lastOut.orElse(null), null));
        }
        long worked = workedMinutes(firstIn, lastOut);
        AttendanceDetailStatus status = AttendanceDetailStatus.ON_TOUR;
        if (mask != 3) {
            ShiftMaster shift = shiftDetails.shift();
            LocalTime windowStart = mask == 1 ? FIRST_HALF_PUNCH_WINDOW_START : shift.getStartTime();
            LocalTime windowEnd = mask == 1 ? FIRST_HALF_PUNCH_WINDOW_END : graceCutoff(shift);
            boolean oppositeSessionWorked = firstIn.map(this::localTime)
                    .map(time -> !time.isBefore(windowStart) && !time.isAfter(windowEnd)).orElse(false)
                    && worked >= halfDayMinutes(shift);
            boolean regularized = regularizations.stream().anyMatch(r -> r.getApprovalStatus() == ApprovalStatus.APPROVED);
            remarks += mask == 1 ? " (First Half)" : " (Second Half)";
            if (!oppositeSessionWorked && !regularized) {
                status = AttendanceDetailStatus.HALF_DAY_ABSENT;
                remarks += "; other half attendance not established";
            } else remarks += "; other half present";
        }
        PipelineResult result = new PipelineResult(status, remarks, null, tour,
                firstIn.orElse(null), lastOut.orElse(null), firstIn.isPresent() && lastOut.isPresent() ? toHours(worked) : null);
        return Optional.of(overlap ? result.withConflict("TOUR_OVERLAP") : result);
    }

    /**
     * V39 lets more than one Holiday row share a date (one per state, plus at
     * most one national/CENTRAL row) - a state-specific row only counts for
     * an employee actually posted in that state. See HolidayService's own
     * (independently-maintained) resolveState/isApplicable for the same
     * national-vs-state-match logic used by the ESS "my calendar" widget;
     * duplicated in miniature here rather than introducing a cross-service
     * dependency into this already-heavily-depended-on pipeline.
     */
    private Optional<PipelineResult> evaluateCalendar(Employee employee, LocalDate date, ShiftDetails shiftDetails) {
        List<Holiday> holidaysOnDate = holidayRepository.findByHolidayDate(date);
        String employeeState = resolveEmployeeState(employee);
        // A Gazette holiday has the same attendance effect as a weekly off: no punch is
        // required and it cannot create an absence/finalisation exception. It remains a
        // distinct HOLIDAY result for statutory muster and audit reporting. A Restricted
        // Holiday is elective and therefore is not an automatic non-working day.
        Optional<Holiday> holiday = holidaysOnDate.stream()
                .filter(h -> h.getHolidayType() == HolidayType.GAZETTED)
                .filter(h -> isApplicableToState(h, employeeState))
                .findFirst();
        if (holiday.isPresent()) {
            return Optional.of(new PipelineResult(AttendanceDetailStatus.HOLIDAY, holiday.get().getName(), null,
                    null, null, null, null));
        }
        if (shiftDetails.weeklyOff()) {
            return Optional.of(new PipelineResult(AttendanceDetailStatus.WEEKOFF, "Weekly off", null, null, null, null, null));
        }
        return Optional.empty();
    }

    private PipelineResult evaluatePunches(Employee employee, LocalDate date, Optional<Instant> firstInOpt,
                                            Optional<Instant> lastOutOpt, ShiftMaster shift, boolean anyPunch, OfficeAttendanceConcessionService.Applicable officeConcession) {
        if (!anyPunch) {
            return new PipelineResult(AttendanceDetailStatus.ABSENT, "No punches recorded", null, null, null, null, null);
        }
        if (firstInOpt.isEmpty() || lastOutOpt.isEmpty()) {
            // Without a pending regularization, incomplete evidence is an absence for payroll
            // finalisation, not an open exception. A submitted regularization remains a blocker
            // through stampResult's REGULARIZATION_PENDING rule.
            String which = firstInOpt.isEmpty() ? "IN" : "OUT";
            return new PipelineResult(AttendanceDetailStatus.ABSENT, "Missing " + which + " punch - treated as absence unless regularized", null, null,
                    firstInOpt.orElse(null), lastOutOpt.orElse(null), null);
        }

        long workedMinutes = workedMinutes(firstInOpt, lastOutOpt);
        BigDecimal hours = toHours(workedMinutes);
        Instant firstIn = firstInOpt.orElse(null);
        Instant lastOut = lastOutOpt.orElse(null);
        // Second-of-business-day offsets from the shift's date midnight (an overnight shift's end lies beyond 24:00), so overnight shifts compare correctly.
        long firstInSec = secondsFromDayStart(firstIn, date);
        long lastOutSec = secondsFromDayStart(lastOut, date);

        boolean overnight = shift.isCrossesMidnight() || !shift.getEndTime().isAfter(shift.getStartTime());
        long standardStartSec = shift.getStartTime().toSecondOfDay();
        long standardEndSec = shift.getEndTime().toSecondOfDay() + (overnight ? 86_400L : 0L);
        boolean normalGeneralShift = officeConcession != null && officeAttendanceConcessionService.isNormalGeneralShift(shift.getShiftCode());
        int configuredLateGrace = officeConcession == null ? 0 : officeConcession.concession().getLateGraceMinutes();
        int configuredEarlyGrace = officeConcession == null ? 0 : officeConcession.concession().getEarlyDepartureGraceMinutes();
        if (normalGeneralShift && officeConcession.concession().getRevisedStartTime() != null) { standardStartSec = officeConcession.concession().getRevisedStartTime().toSecondOfDay(); configuredLateGrace = 0; }
        if (normalGeneralShift && officeConcession.concession().getRevisedEndTime() != null) { standardEndSec = officeConcession.concession().getRevisedEndTime().toSecondOfDay() + (overnight ? 86_400L : 0L); configuredEarlyGrace = 0; }
        long graceCutoffSec = standardStartSec + 60L * (shift.getGracePeriodMinutes() + configuredLateGrace);
        long lateMaxLimitSec = standardStartSec + 120L * shift.getGracePeriodMinutes() + 60L * configuredLateGrace;
        long earlyDepartureMinSec = standardEndSec - 120L * shift.getGracePeriodMinutes() - 60L * configuredEarlyGrace;
        int fullDayMinutes = fullDayMinutes(shift);
        long originalEndSec = shift.getEndTime().toSecondOfDay() + (overnight ? 86_400L : 0L);
        int earlyReduction = (int)Math.max(0, (originalEndSec - standardEndSec) / 60L) + configuredEarlyGrace;
        fullDayMinutes = Math.max(0, fullDayMinutes - earlyReduction);
        int halfDayMinutes = halfDayMinutes(shift);

        boolean fullyCompliant = firstInSec <= standardStartSec && lastOutSec >= standardEndSec && workedMinutes >= fullDayMinutes;
        if (fullyCompliant) {
            return new PipelineResult(AttendanceDetailStatus.PRESENT, officeConcession == null ? null : "Approved office attendance concession applied", null, null, firstIn, lastOut, hours);
        }

        boolean inFlexGraceWindow = firstInSec > standardStartSec && firstInSec <= graceCutoffSec;
        if (inFlexGraceWindow) {
            if (workedMinutes >= fullDayMinutes) {
                return new PipelineResult(AttendanceDetailStatus.GRACE_APPLIED, officeConcession == null ? "Grace applied (full day met)" : "Approved office attendance concession applied", null, null,
                        firstIn, lastOut, hours);
            }
            return new PipelineResult(AttendanceDetailStatus.LATE_SHORT_HOURS, "Grace window used but full day not met",
                    null, null, firstIn, lastOut, hours);
        }

        boolean lateArrivalConcessionWindow = firstInSec > graceCutoffSec && firstInSec <= lateMaxLimitSec;
        boolean earlyDepartureConcessionWindow = lastOutSec >= earlyDepartureMinSec && lastOutSec < standardEndSec;
        if (lateArrivalConcessionWindow || earlyDepartureConcessionWindow) {
            return concessionResult(employee, date, firstIn, lastOut, hours);
        }

        boolean severelyOutOfWindow = firstInSec > lateMaxLimitSec || lastOutSec < earlyDepartureMinSec;
        if (severelyOutOfWindow) {
            AttendanceDetailStatus status = workedMinutes >= halfDayMinutes
                    ? AttendanceDetailStatus.HALF_DAY_ABSENT : AttendanceDetailStatus.ABSENT;
            return new PipelineResult(status, "Outside permitted attendance window", null, null, firstIn, lastOut, hours);
        }

        // Only reachable when clock times looked compliant/near-compliant but
        // total worked minutes couldn't be computed or fell short (e.g. a
        // missing OUT punch on a past day, or an unusually long unaccounted
        // gap between first-in and last-out) - the same ABSENT/HALF_DAY_ABSENT
        // bucket used above, since compliance can't be positively confirmed.
        AttendanceDetailStatus fallbackStatus = workedMinutes >= halfDayMinutes
                ? AttendanceDetailStatus.HALF_DAY_ABSENT : AttendanceDetailStatus.ABSENT;
        return new PipelineResult(fallbackStatus, "Insufficient working hours or incomplete punches", null, null,
                firstIn, lastOut, hours);
    }

    private PipelineResult concessionResult(Employee employee, LocalDate date, Instant firstIn, Instant lastOut, BigDecimal hours) {
        LocalDate monthStart = date.withDayOfMonth(1);
        long priorOccurrences = dailyAttendanceRepository.countByEmployeeIdAndAttendanceDateBetweenAndDetailStatusIn(
                employee.getId(), monthStart, date.minusDays(1), CONCESSION_STATUSES);
        if (priorOccurrences <= MONTHLY_CONCESSION_LIMIT) {
            return new PipelineResult(AttendanceDetailStatus.REQUIRES_REGULARIZATION,
                    "Concession eligible (prior occurrences this month: " + priorOccurrences + ") - requires HoD approval",
                    null, null, firstIn, lastOut, hours);
        }
        return new PipelineResult(AttendanceDetailStatus.UNAUTHORIZED_LATE,
                "Exceeded " + MONTHLY_CONCESSION_LIMIT + " monthly concessions (prior occurrences: " + priorOccurrences
                        + ") - marked for auto-debit", null, null, firstIn, lastOut, hours);
    }

    /** Mirrors HolidayService.resolveState (same JCI HO-in-Kolkata fallback), duplicated rather than shared - see evaluateCalendar's javadoc. */
    private String resolveEmployeeState(Employee employee) {
        DepartmentalPurchaseCentre dpc = employee.getDepartmentalPurchaseCentre();
        if (dpc != null) {
            return dpc.getState();
        }
        RegionalOffice ro = employee.getRegionalOffice();
        if (ro != null) {
            return ro.getState();
        }
        return HO_STATE;
    }

    private boolean isApplicableToState(Holiday holiday, String employeeState) {
        String state = holiday.getState();
        if (state == null || NATIONAL_STATE_MARKERS.contains(state.toUpperCase(Locale.ROOT))) {
            return true;
        }
        return state.equalsIgnoreCase(employeeState);
    }

    private LocalTime localTime(Instant instant) {
        return instant.atZone(DISPLAY_ZONE).toLocalTime();
    }

    private long secondsFromDayStart(Instant instant, LocalDate date) {
        return Duration.between(date.atStartOfDay(DISPLAY_ZONE).toInstant(), instant).getSeconds();
    }

    /**
     * Derives evaluatePunches' five time thresholds and two day-length
     * thresholds from one shift_master row, generalizing JCI Circular
     * JCI/HO/Pers/2024-25/53's own fixed HO/RO numbers (09:45 start, 30 min
     * grace -> 10:15 cutoff, a further 30 min late-arrival/early-departure
     * concession window -> 10:45/17:15, 18:15 end) into a formula every
     * shift shares: grace cutoff = start + grace; the concession window
     * extends another `grace` minutes past that on both ends. Verified to
     * reproduce the circular's own HO/RO numbers exactly at grace=30.
     */
    private LocalTime graceCutoff(ShiftMaster shift) {
        return shift.getStartTime().plusMinutes(shift.getGracePeriodMinutes());
    }

    private LocalTime lateMaxLimit(ShiftMaster shift) {
        return shift.getStartTime().plusMinutes(2L * shift.getGracePeriodMinutes());
    }

    private LocalTime earlyDepartureMin(ShiftMaster shift) {
        return shift.getEndTime().minusMinutes(2L * shift.getGracePeriodMinutes());
    }

    /** Falls back to the shift's own duration when full/half day minutes aren't configured (e.g. a watchmen rotation with no such policy defined yet). */
    private int fullDayMinutes(ShiftMaster shift) {
        return shift.getFullDayMinutes() != null ? shift.getFullDayMinutes() : shiftDurationMinutes(shift);
    }

    private int halfDayMinutes(ShiftMaster shift) {
        return shift.getHalfDayMinutes() != null ? shift.getHalfDayMinutes() : shiftDurationMinutes(shift) / 2;
    }

    private int shiftDurationMinutes(ShiftMaster shift) {
        long minutes = Duration.between(shift.getStartTime(), shift.getEndTime()).toMinutes();
        return (int) (minutes >= 0 ? minutes : minutes + Duration.ofDays(1).toMinutes());
    }

    private long workedMinutes(Optional<Instant> firstIn, Optional<Instant> lastOut) {
        if (firstIn.isEmpty() || lastOut.isEmpty()) {
            return 0;
        }
        return Duration.between(firstIn.get(), lastOut.get()).toMinutes();
    }

    private BigDecimal toHours(long minutes) {
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private Employee resolveEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }
}
