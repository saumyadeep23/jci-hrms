package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasicPayEligibleIncrementEntry;
import in.gov.jci.hrms.dto.BasicPayGenerateOrderRequest;
import in.gov.jci.hrms.dto.BasicPayHistoryEntry;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchDetail;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchItemDetail;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSubmitRequest;
import in.gov.jci.hrms.dto.BasicPayIncrementBatchSummary;
import in.gov.jci.hrms.dto.BasicPayRegisterEntry;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.AttendanceStatus;
import in.gov.jci.hrms.entity.BasicPayIncrementBatch;
import in.gov.jci.hrms.entity.BasicPayIncrementBatchItem;
import in.gov.jci.hrms.entity.BasicPayIncrementType;
import in.gov.jci.hrms.entity.DailyAttendance;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeEmploymentCategory;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.FixationReason;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.BasicPayIncrementBatchItemRepository;
import in.gov.jci.hrms.repository.BasicPayIncrementBatchRepository;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Basic Pay Management (PIMS submodule): the regular-employee Basic Pay Register (with an
 * "as on date" historical view), an attendance-aware Annual Increment Batch Run, its tracked
 * post-batch Service Book/Payroll operations and order generation, and Batch Run History.
 *
 * <p><b>Reuse decision</b>: this deliberately writes into the SAME {@code regular_pay_fixations}
 * / {@code employee_service_book} tables that the pre-existing {@link IncrementProcessingService}
 * (/api/v1/increments) already uses, rather than introducing a parallel pay ledger - that keeps
 * payroll, the Service Book, and this module's own "already effected this year" check all reading
 * one source of truth regardless of which UI/endpoint ran the increment. The 3% IDA rate and
 * final-basic rounding rule are reused directly from {@link IncrementProcessingService#incrementedBasic}
 * rather than re-implemented. The old Reporting Hub tab and its endpoint are left fully intact
 * (not touched by this change) so existing automation/links keep working; it now carries a
 * banner pointing users at this module instead (see IncrementDueListTab.tsx).
 *
 * <p>When the due date is a weekly off, qualifying attendance or approved leave on the first
 * subsequent working day preserves the original effective date. Otherwise, held eligibility
 * is based on the first recorded return to duty within the increment month.
 *
 * <p><b>Synchronous processing (assumption)</b>: there is no existing async job-queue
 * infrastructure in this codebase for batch work (IncrementProcessingService's own batch is
 * synchronous-in-request too), so the Service Book/Payroll operations execute within the same
 * transaction as the batch submission rather than a background worker. Their WAITING/PROCESSING/
 * COMPLETED/FAILED columns reflect the final transactional outcome, matching the spec's required
 * states, without introducing new infrastructure this request did not ask for.
 */
@Service
@Transactional(readOnly = true)
public class BasicPayManagementService {

    private static final List<AttendanceStatus> DUTY_STATUSES = List.of(AttendanceStatus.PRESENT, AttendanceStatus.HALF_DAY);

    private static final String ELIGIBLE_BASE_SQL =
            "SELECT e.id, e.employee_code, e.full_name, "
                    + "COALESCE(rpf.scale_code, cat.scale_code) AS grade, "
                    + "COALESCE(gsm.maximum_basic, csm.maximum_basic) AS maximum_basic, "
                    + "COALESCE(rpf.basic_pay, cat.regular_basic_pay) AS current_basic_pay, "
                    + "EXISTS(SELECT 1 FROM disciplinary_cases dc WHERE dc.employee_id = e.id AND dc.is_deleted = false "
                    + "       AND dc.status NOT IN ('CLOSED', 'EXONERATED')) AS has_active_case, "
                    + "EXISTS(SELECT 1 FROM regular_pay_fixations x WHERE x.employee_id = e.id "
                    + "       AND x.fixation_reason = 'ANNUAL_INCREMENT' AND EXTRACT(YEAR FROM x.effective_from)::int = ?) AS already_effected "
                    + "FROM employee_employment_categories cat "
                    + "JOIN employees e ON e.id = cat.employee_id AND e.deleted_at IS NULL "
                    + "LEFT JOIN regular_pay_fixations rpf ON rpf.employee_id = e.id AND rpf.is_current = true "
                    + "LEFT JOIN grade_scale_master gsm ON gsm.scale_code = rpf.scale_code "
                    + "LEFT JOIN grade_scale_master csm ON csm.scale_code = cat.scale_code "
                    + "LEFT JOIN employee_superannuation_details sup ON sup.employee_id = e.id "
                    + "WHERE cat.employment_category = 'REGULAR' AND cat.deleted_at IS NULL AND cat.is_active = true "
                    + "  AND COALESCE(rpf.basic_pay, cat.regular_basic_pay) IS NOT NULL "
                    + "  AND NOT (sup.superannuation_date IS NOT NULL AND sup.superannuation_date <= CURRENT_DATE) "
                    // Recorded cycle takes precedence; joining month is a legacy fallback only.
                    + "  AND COALESCE(array_position(ARRAY['JANUARY','FEBRUARY','MARCH','APRIL','MAY','JUNE',"
                    + "'JULY','AUGUST','SEPTEMBER','OCTOBER','NOVEMBER','DECEMBER']::text[], rpf.increment_cycle), "
                    + "EXTRACT(MONTH FROM e.date_of_joining)::int) = ? "
                    + "  AND (CAST(? AS BIGINT) IS NULL OR e.department_id = CAST(? AS BIGINT)) "
                    + "ORDER BY e.employee_code";

    private final JdbcTemplate jdbcTemplate;
    private final EmployeeRepository employeeRepository;
    private final EmployeeEmploymentCategoryRepository employmentCategoryRepository;
    private final EmployeeServiceBookRepository serviceBookRepository;
    private final RegularPayFixationRepository regularPayFixationRepository;
    private final GradeScaleMasterRepository gradeScaleMasterRepository;
    private final DailyAttendanceRepository dailyAttendanceRepository;
    private final BasicPayIncrementBatchRepository batchRepository;
    private final BasicPayIncrementBatchItemRepository batchItemRepository;
    private final ApplicationUserRepository applicationUserRepository;
    private final ShiftResolutionService shifts;
    private final LeaveWorkingCalendar workingCalendar;
    private final LeaveApplicationRepository leaveApplications;

    public BasicPayManagementService(JdbcTemplate jdbcTemplate, EmployeeRepository employeeRepository,
                                      EmployeeEmploymentCategoryRepository employmentCategoryRepository,
                                      EmployeeServiceBookRepository serviceBookRepository,
                                      RegularPayFixationRepository regularPayFixationRepository,
                                      GradeScaleMasterRepository gradeScaleMasterRepository,
                                      DailyAttendanceRepository dailyAttendanceRepository,
                                      BasicPayIncrementBatchRepository batchRepository,
                                      BasicPayIncrementBatchItemRepository batchItemRepository,
                                    ApplicationUserRepository applicationUserRepository,
                                    ShiftResolutionService shifts, LeaveWorkingCalendar workingCalendar,
                                    LeaveApplicationRepository leaveApplications) {
        this.jdbcTemplate = jdbcTemplate;
        this.employeeRepository = employeeRepository;
        this.employmentCategoryRepository = employmentCategoryRepository;
        this.serviceBookRepository = serviceBookRepository;
        this.regularPayFixationRepository = regularPayFixationRepository;
        this.gradeScaleMasterRepository = gradeScaleMasterRepository;
        this.dailyAttendanceRepository = dailyAttendanceRepository;
        this.batchRepository = batchRepository;
        this.batchItemRepository = batchItemRepository;
        this.applicationUserRepository = applicationUserRepository;
        this.shifts = shifts;
        this.workingCalendar = workingCalendar;
        this.leaveApplications = leaveApplications;
    }

    // ==================================================================== Basic Pay Register

    public Page<BasicPayRegisterEntry> register(String search, Long departmentId, LocalDate asOnDate, Pageable pageable) {
        LocalDate effectiveAsOnDate = asOnDate != null ? asOnDate : LocalDate.now();
        String likeSearch = (search == null || search.isBlank()) ? null : "%" + search.trim() + "%";

        String whereClause =
                "FROM employee_employment_categories cat "
                        + "JOIN employees e ON e.id = cat.employee_id AND e.deleted_at IS NULL "
                        + "LEFT JOIN designations d ON d.id = e.designation_id "
                        + "LEFT JOIN regular_pay_fixations rpf ON rpf.employee_id = e.id "
                        + "     AND rpf.effective_from <= CAST(? AS DATE) "
                        + "     AND (rpf.effective_to IS NULL OR rpf.effective_to >= CAST(? AS DATE)) "
                        + "WHERE cat.employment_category = 'REGULAR' AND cat.deleted_at IS NULL AND cat.is_active = true "
                        + "  AND (CAST(? AS BIGINT) IS NULL OR e.department_id = CAST(? AS BIGINT)) "
                        + "  AND (CAST(? AS TEXT) IS NULL OR e.employee_code ILIKE CAST(? AS TEXT) OR e.full_name ILIKE CAST(? AS TEXT)) ";

        Object[] filterArgs = { effectiveAsOnDate, effectiveAsOnDate, departmentId, departmentId, likeSearch, likeSearch, likeSearch };

        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + whereClause, Long.class, filterArgs);

        String selectSql =
                "SELECT e.id, e.employee_code, e.full_name, d.title AS designation, "
                        + "COALESCE(rpf.scale_code, cat.scale_code) AS grade, "
                        + "COALESCE(rpf.basic_pay, cat.regular_basic_pay) AS basic_pay, "
                        + "COALESCE(rpf.effective_from, e.date_of_joining) AS effective_date, "
                        + "rpf.fixation_reason AS last_event_reason "
                        + whereClause
                        + "ORDER BY e.employee_code LIMIT ? OFFSET ?";

        Object[] args = new Object[filterArgs.length + 2];
        System.arraycopy(filterArgs, 0, args, 0, filterArgs.length);
        args[filterArgs.length] = pageable.getPageSize();
        args[filterArgs.length + 1] = pageable.getOffset();

        List<BasicPayRegisterEntry> content = jdbcTemplate.query(selectSql, (rs, i) -> {
            String reason = rs.getString("last_event_reason");
            return new BasicPayRegisterEntry(
                    rs.getLong("id"), rs.getString("employee_code"), rs.getString("full_name"),
                    rs.getString("designation"), rs.getString("grade"), rs.getBigDecimal("basic_pay"),
                    rs.getObject("effective_date", LocalDate.class),
                    reason != null ? eventLabel(FixationReason.valueOf(reason)) : "No fixation on record",
                    "ACTIVE");
        }, args);

        return new PageImpl<>(content, pageable, total != null ? total : 0);
    }

    // ==================================================================== Chronological history

    public List<BasicPayHistoryEntry> history(Long employeeId) {
        List<RegularPayFixation> fixations = regularPayFixationRepository.findByEmployee_IdOrderByEffectiveFromAsc(employeeId);
        List<BasicPayHistoryEntry> entries = new ArrayList<>();
        BigDecimal previousBasic = null;
        for (RegularPayFixation fixation : fixations) {
            entries.add(new BasicPayHistoryEntry(
                    fixation.getEffectiveFrom(), fixation.getEffectiveFrom(), eventLabel(fixation.getFixationReason()),
                    previousBasic, fixation.getBasicPay(), fixation.getOrderRefNo(), null));
            previousBasic = fixation.getBasicPay();
        }
        entries.sort((a, b) -> b.eventDate().compareTo(a.eventDate()));
        return entries;
    }

    private static String eventLabel(FixationReason reason) {
        return switch (reason) {
            case ANNUAL_INCREMENT -> "Pay Fixation due to Increment";
            case PAY_REVISION -> "Pay Fixation due to Pay Revision";
            case PROMOTION -> "Promotion";
            case FINANCIAL_UPGRADATION -> "Financial Upgradation";
            case DEMOTION -> "Demotion";
            case INITIAL_FIXATION, ONBOARDING -> "Initial Fixation";
            case MIGRATION -> "Legacy Migration";
        };
    }

    // ==================================================================== Annual Increment Batch Run - eligibility

    public List<BasicPayEligibleIncrementEntry> eligibleForBatch(int incrementMonth, int incrementYear, Long departmentId) {
        LocalDate dueDate = LocalDate.of(incrementYear, incrementMonth, 1);
        LocalDate monthEnd = dueDate.withDayOfMonth(dueDate.lengthOfMonth());

        return jdbcTemplate.query(ELIGIBLE_BASE_SQL, (rs, i) -> {
            Long employeeId = rs.getLong("id");
            BigDecimal currentBasic = rs.getBigDecimal("current_basic_pay");
            BigDecimal maxBasic = rs.getBigDecimal("maximum_basic");
            boolean hasActiveCase = rs.getBoolean("has_active_case");
            boolean alreadyEffected = rs.getBoolean("already_effected");

            if (alreadyEffected) {
                return new BasicPayEligibleIncrementEntry(employeeId, rs.getString("employee_code"), rs.getString("full_name"),
                        rs.getString("grade"), null, dueDate, null, currentBasic, BigDecimal.ZERO, currentBasic,
                        "ALREADY_EFFECTED", null, false, "Annual increment already effected for " + incrementYear);
            }
            if (hasActiveCase) {
                return new BasicPayEligibleIncrementEntry(employeeId, rs.getString("employee_code"), rs.getString("full_name"),
                        rs.getString("grade"), null, dueDate, null, currentBasic, null, null,
                        "EXCEPTION", null, false, "Active disciplinary case");
            }

            List<DailyAttendance> monthAttendance = dailyAttendanceRepository.findByEmployeeIdAndAttendanceDateBetween(employeeId, dueDate, monthEnd);
            Optional<DailyAttendance> onDueDate = monthAttendance.stream().filter(a -> a.getAttendanceDate().equals(dueDate)).findFirst();

            LocalDate effectiveDate;
            BasicPayIncrementType incrementType;
            String eligibility;
            String attendanceReference;
            String remarks = null;
            boolean selectable;

            String regularReference = onDueDate.filter(a -> DUTY_STATUSES.contains(a.getStatus()))
                    .map(a -> "Present on " + dueDate)
                    .orElseGet(() -> weeklyOffReference(employeeId, dueDate, monthEnd, monthAttendance, onDueDate));
            if (regularReference != null) {
                effectiveDate = dueDate;
                incrementType = BasicPayIncrementType.REGULAR;
                eligibility = "REGULAR_ELIGIBLE";
                attendanceReference = regularReference;
                selectable = true;
            } else {
                Optional<DailyAttendance> reportedBack = monthAttendance.stream()
                        .filter(a -> !a.getAttendanceDate().isBefore(dueDate) && DUTY_STATUSES.contains(a.getStatus()))
                        .min((a, b) -> a.getAttendanceDate().compareTo(b.getAttendanceDate()));
                if (reportedBack.isPresent()) {
                    effectiveDate = reportedBack.get().getAttendanceDate();
                    incrementType = BasicPayIncrementType.HELD;
                    eligibility = "HELD_ELIGIBLE";
                    attendanceReference = onDueDate.map(a -> a.getStatus() + " on " + dueDate)
                            .orElse("No attendance record for " + dueDate) + "; reported back on " + effectiveDate;
                    selectable = true;
                } else {
                    effectiveDate = null;
                    incrementType = null;
                    eligibility = "EXCEPTION";
                    attendanceReference = onDueDate.map(a -> a.getStatus() + " on " + dueDate).orElse("No attendance record for " + dueDate);
                    remarks = "No attendance evidence of reporting to duty within " + dueDate.getMonth() + " " + incrementYear;
                    selectable = false;
                }
            }

            BigDecimal increment = null;
            BigDecimal newBasic = null;
            if (selectable) {
                newBasic = IncrementProcessingService.incrementedBasic(currentBasic);
                increment = newBasic.subtract(currentBasic);
                if (maxBasic != null && newBasic.compareTo(maxBasic) > 0) {
                    newBasic = maxBasic;
                    increment = newBasic.subtract(currentBasic);
                }
            }

            return new BasicPayEligibleIncrementEntry(employeeId, rs.getString("employee_code"), rs.getString("full_name"),
                    rs.getString("grade"), attendanceReference, dueDate, effectiveDate, currentBasic, increment, newBasic,
                    eligibility, incrementType, selectable, remarks);
        }, incrementYear, incrementMonth, departmentId, departmentId);
    }

    private String weeklyOffReference(Long employeeId, LocalDate dueDate, LocalDate monthEnd,
                                      List<DailyAttendance> attendance, Optional<DailyAttendance> onDueDate) {
        boolean recordedWeeklyOff = onDueDate.map(a -> a.getStatus() == AttendanceStatus.WEEKLY_OFF).orElse(false);
        if (!recordedWeeklyOff && !shifts.resolveShiftForEmployee(employeeId, dueDate).weeklyOff()) {
            return null;
        }

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
        for (LocalDate day = dueDate.plusDays(1); !day.isAfter(monthEnd); day = day.plusDays(1)) {
            if (workingCalendar.nonWorkingReason(employee, day) != null) continue;

            LocalDate firstWorkingDay = day;
            String prefix = "Weekly off on " + dueDate + "; ";
            if (attendance.stream().anyMatch(a -> firstWorkingDay.equals(a.getAttendanceDate())
                    && DUTY_STATUSES.contains(a.getStatus()))) {
                return prefix + "present on " + firstWorkingDay;
            }
            if (!leaveApplications.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                    employeeId, LeaveApplicationStatus.APPROVED, firstWorkingDay, firstWorkingDay).isEmpty()) {
                return prefix + "sanctioned leave on " + firstWorkingDay;
            }
            return null;
        }
        return null;
    }

    // ==================================================================== Annual Increment Batch Run - submission

    /** Recomputes eligibility server-side for exactly the given employee ids; never trusts a client-supplied amount or effective date. */
    @Transactional
    public BasicPayIncrementBatchSummary submitBatch(BasicPayIncrementBatchSubmitRequest request, Long runByUserId) {
        Map<Long, BasicPayEligibleIncrementEntry> eligibleById = eligibleForBatch(request.incrementMonth(), request.incrementYear(), null)
                .stream().collect(java.util.stream.Collectors.toMap(BasicPayEligibleIncrementEntry::employeeId, e -> e));

        List<String> invalid = new ArrayList<>();
        for (Long employeeId : request.employeeIds()) {
            BasicPayEligibleIncrementEntry entry = eligibleById.get(employeeId);
            if (entry == null || !entry.selectable()) {
                invalid.add("Employee " + employeeId + (entry != null ? ": " + entry.eligibility() : ": not eligible this increment month"));
            }
        }
        if (!invalid.isEmpty()) {
            throw new IllegalStateException("One or more selected employees are not eligible for this increment run: " + String.join("; ", invalid));
        }

        // Unique placeholder (batch_number has a UNIQUE constraint) until renumber() assigns the
        // final id-derived number right after insert - nanoTime rather than a fixed literal so two
        // concurrent submissions never collide before either gets to renumber.
        BasicPayIncrementBatch batch = new BasicPayIncrementBatch("PENDING-" + System.nanoTime(), request.incrementMonth(),
                request.incrementYear(), runByUserId, request.employeeIds().size());
        batch = batchRepository.save(batch);
        String batchNumber = "INC-" + request.incrementYear() + "-" + String.format("%02d", request.incrementMonth())
                + "-" + String.format("%06d", batch.getId());
        setBatchNumber(batch, batchNumber);

        int effectedCount = 0;
        int heldCount = 0;
        try {
            for (Long employeeId : request.employeeIds()) {
                BasicPayEligibleIncrementEntry entry = eligibleById.get(employeeId);
                Employee employee = employeeRepository.findById(employeeId)
                        .orElseThrow(() -> new MasterDataNotFoundException("Employee", employeeId));
                EmployeeEmploymentCategory category = employmentCategoryRepository.findByEmployeeId(employeeId)
                        .orElseThrow(() -> new MasterDataNotFoundException("Employment Category", employeeId));
                category.setRegularBasicPay(entry.newBasicPay());

                RegularPayFixation[] newFixationHolder = new RegularPayFixation[1];
                regularPayFixationRepository.findByEmployeeIdAndCurrentTrue(employeeId).ifPresent(previous -> {
                    // Same fix as IncrementProcessingService.processBatch: capture the scale CODE (a plain
                    // value) before closeCurrentFixation's clearAutomatically=true clears the persistence
                    // context, then re-fetch a fresh GradeScaleMaster from it afterwards - see that class's
                    // comment for why carrying the lazy gradeScale proxy across the clear silently nulls
                    // scale_code on insert.
                    String scaleCode = previous.getGradeScale().getScaleCode();
                    var incrementCycle = previous.getIncrementCycle();
                    regularPayFixationRepository.closeCurrentFixation(employeeId, entry.effectiveDate().minusDays(1));

                    GradeScaleMaster scale = gradeScaleMasterRepository.findByScaleCode(scaleCode)
                            .orElseThrow(() -> new MasterDataNotFoundException("Grade Scale", scaleCode));
                    RegularPayFixation newFixation = new RegularPayFixation(employee, scale, entry.newBasicPay(), entry.effectiveDate());
                    newFixation.setFixationReason(FixationReason.ANNUAL_INCREMENT);
                    newFixation.setIncrementCycle(incrementCycle);
                    newFixationHolder[0] = regularPayFixationRepository.save(newFixation);
                });

                EmployeeServiceBook serviceBookEntry = new EmployeeServiceBook(employee, entry.effectiveDate(), "INCREMENT");
                serviceBookEntry.setBasicPay(entry.newBasicPay());
                serviceBookEntry.setEventDescription((entry.incrementType() == BasicPayIncrementType.HELD ? "Held " : "")
                        + "Annual Increment: " + entry.currentBasicPay() + " -> " + entry.newBasicPay());
                serviceBookEntry.setRemarks(entry.attendanceReference());
                serviceBookEntry.setMigrated(false);
                serviceBookEntry = serviceBookRepository.save(serviceBookEntry);

                BasicPayIncrementBatchItem item = new BasicPayIncrementBatchItem(batch, employee, entry.incrementType(),
                        entry.attendanceReference(), entry.incrementDueDate(), entry.effectiveDate(),
                        entry.currentBasicPay(), entry.incrementAmount(), entry.newBasicPay());
                item.setRegularPayFixation(newFixationHolder[0]);
                item.setServiceBookEntry(serviceBookEntry);
                batchItemRepository.save(item);

                if (entry.incrementType() == BasicPayIncrementType.HELD) {
                    heldCount++;
                } else {
                    effectedCount++;
                }
            }
        } catch (RuntimeException exception) {
            batch.fail(exception.getClass().getSimpleName() + ": " + exception.getMessage());
            throw exception;
        }

        batch.complete(effectedCount, heldCount);
        // closeCurrentFixation() is a bulk update with clearAutomatically=true.  It detaches
        // the batch along with the other managed entities, so the completion flags would only
        // exist in the response object unless the now-detached batch is merged explicitly.
        // Persist them before returning: generateOrder() reloads this row in a later request.
        batch = batchRepository.save(batch);
        return toSummary(batch);
    }

    /** batch_number embeds the row's own generated id (INC-2026-09-000042), so it can only be set after the first insert. */
    private void setBatchNumber(BasicPayIncrementBatch batch, String batchNumber) {
        batch.renumber(batchNumber);
        batchRepository.save(batch);
    }

    // ==================================================================== Post-batch: order generation

    @Transactional
    public BasicPayIncrementBatchSummary generateOrder(Long batchId, BasicPayGenerateOrderRequest request) {
        BasicPayIncrementBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Basic Pay Increment Batch", batchId));
        if (batch.getOrderStatus() == in.gov.jci.hrms.entity.BasicPayBatchOperationStatus.COMPLETED) {
            throw new IllegalStateException("Increment orders have already been generated for batch " + batch.getBatchNumber());
        }
        if (batch.getServiceBookStatus() != in.gov.jci.hrms.entity.BasicPayBatchOperationStatus.COMPLETED
                || batch.getPayrollBasicStatus() != in.gov.jci.hrms.entity.BasicPayBatchOperationStatus.COMPLETED) {
            throw new IllegalStateException("Cannot generate increment orders until both the Service Book and Payroll Basic "
                    + "updates have completed for batch " + batch.getBatchNumber());
        }

        batch.generateOrder(request.orderReference());
        batchRepository.save(batch);

        for (BasicPayIncrementBatchItem item : batchItemRepository.findByBatch_IdOrderByEmployee_EmployeeCodeAsc(batchId)) {
            if (item.getRegularPayFixation() != null) {
                item.getRegularPayFixation().setOrderRefNo(request.orderReference());
            }
            if (item.getServiceBookEntry() != null) {
                item.getServiceBookEntry().setOrderNumber(request.orderReference());
                item.getServiceBookEntry().setOrderDate(LocalDate.now());
            }
        }
        return toSummary(batch);
    }

    // ==================================================================== Batch Run History

    public Page<BasicPayIncrementBatchSummary> batchHistory(Integer incrementMonth, Integer incrementYear, String employeeCode, Pageable pageable) {
        return batchRepository.search(incrementMonth, incrementYear, employeeCode, pageable).map(this::toSummary);
    }

    public BasicPayIncrementBatchDetail batchDetail(Long batchId) {
        BasicPayIncrementBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new MasterDataNotFoundException("Basic Pay Increment Batch", batchId));
        List<BasicPayIncrementBatchItemDetail> items = batchItemRepository.findByBatch_IdOrderByEmployee_EmployeeCodeAsc(batchId).stream()
                .map(item -> new BasicPayIncrementBatchItemDetail(
                        item.getEmployee().getEmployeeCode(), item.getEmployee().getFullName(), item.getAttendanceReference(),
                        item.getEffectiveDate(), item.getCurrentBasicPay(), item.getNewBasicPay(), item.getIncrementType(),
                        item.getStatus(), batch.getOrderReference(), item.getRemarks()))
                .toList();
        return new BasicPayIncrementBatchDetail(toSummary(batch), items);
    }

    private BasicPayIncrementBatchSummary toSummary(BasicPayIncrementBatch batch) {
        Employee runBy = batch.getRunByUserId() != null
                ? applicationUserRepository.findById(batch.getRunByUserId()).map(ApplicationUser::getEmployee).orElse(null)
                : null;
        return new BasicPayIncrementBatchSummary(
                batch.getId(), batch.getBatchNumber(), batch.getIncrementMonth(), batch.getIncrementYear(), batch.getRunAt(),
                runBy != null ? runBy.getFullName() : null,
                runBy != null && runBy.getDesignation() != null ? runBy.getDesignation().getTitle() : null,
                batch.getEffectedCount(), batch.getHeldCount(), batch.getOrderReference(),
                batch.getStatus(), batch.getServiceBookStatus(), batch.getPayrollBasicStatus(), batch.getOrderStatus());
    }
}
