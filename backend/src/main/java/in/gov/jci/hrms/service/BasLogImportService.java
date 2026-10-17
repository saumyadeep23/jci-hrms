package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasImportAcceptedResult;
import in.gov.jci.hrms.dto.BasManualPunchRequest;
import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.dto.BasReimportPreparationRequest;
import in.gov.jci.hrms.dto.BasReimportPreparationResult;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.DailyAttendance;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Holiday;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.MobilePunch;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ReviewStatus;
import in.gov.jci.hrms.entity.TourRequest;
import in.gov.jci.hrms.entity.TourRequestStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.HolidayRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import in.gov.jci.hrms.repository.TourRequestRepository;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Controlled bridge for physical biometric-attendance-system (BAS) exports.
 * Imported punches are marked BAS_IMPORT and are deliberately not passed through mobile-device, face, or geofence checks.
 * The spreadsheet is evidence; employee/day idempotency prevents a later upload from changing an already-derived attendance day.
 *
 * The upload itself reads the workbook synchronously (cheap) but runs the per-row matching/import/staging as a
 * background job so a large file never ties up the HTTP request - the controller returns a batch id immediately and
 * the frontend polls {@link #progress(Long)}. Every source row - imported, staged pending, or skipped for any reason
 * (unknown/inactive paycode, malformed cell, duplicate within the file, weekly-off/holiday, already-classified day) -
 * gets exactly one immutable bas_import_rows entry, so the batch history can show a row-level reason for every row read.
 */
@Service
public class BasLogImportService {
    private static final Logger log = LoggerFactory.getLogger(BasLogImportService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal BAS_COORDINATE = BigDecimal.ZERO;
    private static final Set<EmployeeStatus> ACTIVE_EMPLOYEE_STATUSES = Set.of(EmployeeStatus.ACTIVE, EmployeeStatus.ON_PROBATION);
    private static final String HO_STATE = "West Bengal";
    private static final Set<String> NATIONAL_STATE_MARKERS = Set.of("CENTRAL", "ALL");
    private static final Set<String> LEAVE_RESOLUTION_TYPES = Set.of("CL", "EL", "COMMUTED", "RH");
    private static final Set<String> RESOLUTION_TYPES = Set.of("MANUAL_PUNCH", "OFFICIAL_DUTY", "CL", "EL", "COMMUTED", "RH", "CONFIRMED_ABSENT");
    /** Two workers: BAS uploads are an occasional HR-admin action, not a high-throughput path. */
    private static final ExecutorService IMPORT_EXECUTOR = Executors.newFixedThreadPool(2, runnable -> {
        Thread t = new Thread(runnable, "bas-import-worker");
        t.setDaemon(true);
        return t;
    });

    private final EmployeeRepository employees;
    private final MobilePunchRepository punches;
    private final DailyAttendanceRepository dailyAttendance;
    private final LeaveApplicationRepository leaveApplications;
    private final TourRequestRepository tourRequests;
    private final HolidayRepository holidays;
    private final ShiftResolutionService shiftResolution;
    private final AttendanceAuditService audit;
    private final AttendanceAggregationService aggregation;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public BasLogImportService(EmployeeRepository employees, MobilePunchRepository punches, DailyAttendanceRepository dailyAttendance,
                               LeaveApplicationRepository leaveApplications, TourRequestRepository tourRequests, HolidayRepository holidays,
                               ShiftResolutionService shiftResolution, AttendanceAuditService audit, AttendanceAggregationService aggregation,
                               JdbcTemplate jdbc, PlatformTransactionManager txManager) {
        this.employees = employees;
        this.punches = punches;
        this.dailyAttendance = dailyAttendance;
        this.leaveApplications = leaveApplications;
        this.tourRequests = tourRequests;
        this.holidays = holidays;
        this.shiftResolution = shiftResolution;
        this.audit = audit;
        this.aggregation = aggregation;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // upload (read synchronously, process as a background job)
    // ------------------------------------------------------------------------------------------------------------------------------------------

    public BasImportAcceptedResult acceptUpload(MultipartFile file, Long actorEmployeeId) {
        if (file == null || file.isEmpty()) throw new BusinessRuleViolationException("Select a BAS .xls or .xlsx file to import");
        ParsedWorkbook parsed = readWorkbook(file);
        String filename = file.getOriginalFilename() == null ? "BAS upload" : file.getOriginalFilename();
        int totalRows = parsed.rows().size() + parsed.malformed().size();
        Long batchId = jdbc.queryForObject("INSERT INTO bas_import_batches(original_filename, imported_by_employee_id, rows_read, total_rows, status, phase) "
                + "VALUES (?,?,?,?,'RUNNING','MATCHING_EMPLOYEES') RETURNING id", Long.class, filename, actorEmployeeId, totalRows, totalRows);
        for (RowIssue issue : parsed.malformed()) {
            jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, status, detail) VALUES (?,?,?,'SKIPPED',?)",
                    batchId, issue.rowNumber(), issue.paycode(), "Malformed row: " + issue.reason());
        }
        if (!parsed.malformed().isEmpty()) {
            jdbc.update("UPDATE bas_import_batches SET processed_rows = ? WHERE id = ?", parsed.malformed().size(), batchId);
        }
        Authentication capturedAuth = SecurityContextHolder.getContext().getAuthentication();
        IMPORT_EXECUTOR.submit(() -> runImportJob(batchId, parsed.rows(), actorEmployeeId, capturedAuth));
        return new BasImportAcceptedResult(batchId, filename, totalRows);
    }

    /** Runs on a background worker thread; every DB write below either auto-commits immediately (JdbcTemplate with no ambient transaction) or
     * is its own short-lived TransactionTemplate block, specifically so one row/day's failure can never poison the whole job (PostgreSQL aborts
     * an entire transaction on its first error, so grouping unrelated rows into one long transaction would turn one bad row into a stuck batch). */
    private void runImportJob(Long batchId, List<RawPunch> rows, Long actorEmployeeId, Authentication capturedAuth) {
        try {
            SecurityContextHolder.getContext().setAuthentication(capturedAuth);
            int processed = jdbc.queryForObject("SELECT processed_rows FROM bas_import_batches WHERE id = ?", Integer.class, batchId);
            Map<EmployeeDay, List<RawPunch>> byDay = new LinkedHashMap<>();
            // Employee has no equals()/hashCode() override, so grouping by EmployeeDay(employee, date) only coalesces correctly when every
            // raw for the same paycode shares the SAME Employee instance - this cache is what makes that true (a fresh findByEmployeeCode()
            // per row would otherwise return a distinct instance each time and silently explode one employee-day into several single-row "days").
            Map<String, Employee> employeeCache = new HashMap<>();
            for (RawPunch row : rows) {
                Employee employee = employeeCache.computeIfAbsent(row.paycode(), code -> employees.findByEmployeeCode(code).orElse(null));
                if (employee == null || !ACTIVE_EMPLOYEE_STATUSES.contains(employee.getStatus())) {
                    jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, attendance_date, status, detail) VALUES (?,?,?,?,'SKIPPED',?)",
                            batchId, row.rowNumber(), row.paycode(), java.sql.Date.valueOf(row.attendanceDate()), "Paycode " + row.paycode() + " is not an active HRMS employee");
                    processed++;
                    continue;
                }
                byDay.computeIfAbsent(new EmployeeDay(employee, row.attendanceDate()), ignored -> new ArrayList<>()).add(row);
            }
            jdbc.update("UPDATE bas_import_batches SET processed_rows = ?, phase = 'IMPORTING_ROWS' WHERE id = ?", processed, batchId);

            Set<EmployeeDay> recheck = new LinkedHashSet<>();
            for (Map.Entry<EmployeeDay, List<RawPunch>> entry : byDay.entrySet()) {
                EmployeeDay day = entry.getKey();
                List<RawPunch> dayRows = entry.getValue();
                boolean blankPunchDate = dayRows.stream().allMatch(raw -> raw.type() == null);
                if (blankPunchDate) {
                    processBlankDay(batchId, day, dayRows);
                } else {
                    processPunchedDay(batchId, day, dayRows, actorEmployeeId, recheck);
                }
                processed += dayRows.size();
                jdbc.update("UPDATE bas_import_batches SET processed_rows = ? WHERE id = ?", processed, batchId);
            }

            for (EmployeeDay day : recheck) {
                try {
                    aggregation.evaluateDay(day.employee().getId(), day.date(), "BAS_IMPORT");
                } catch (RuntimeException e) {
                    log.warn("BAS import batch {}: could not recompute {} on {}: {}", batchId, day.employee().getEmployeeCode(), day.date(), e.getMessage());
                }
            }

            Map<String, Object> counts = jdbc.queryForMap("SELECT "
                    + "COUNT(*) FILTER (WHERE status = 'IMPORTED') AS imported, "
                    + "COUNT(*) FILTER (WHERE status = 'PENDING_CLASSIFICATION') AS pending, "
                    + "COUNT(*) FILTER (WHERE status = 'SKIPPED') AS skipped FROM bas_import_rows WHERE batch_id = ?", batchId);
            jdbc.update("UPDATE bas_import_batches SET punches_imported = ?, pending_dates = ?, skipped_rows = ?, processed_rows = total_rows, status = 'COMPLETED', phase = 'DONE' WHERE id = ?",
                    counts.get("imported"), counts.get("pending"), counts.get("skipped"), batchId);
            audit.record("BAS_IMPORT_COMPLETED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "COMPLETED",
                    counts.get("imported") + " imported, " + counts.get("pending") + " pending, " + counts.get("skipped") + " skipped");
        } catch (Exception e) {
            log.error("BAS import batch {} failed", batchId, e);
            jdbc.update("UPDATE bas_import_batches SET status = 'FAILED', phase = 'FAILED', error_message = ? WHERE id = ?",
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().substring(0, Math.min(1000, e.getMessage().length())), batchId);
            audit.record("BAS_IMPORT_FAILED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "FAILED", e.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void processBlankDay(Long batchId, EmployeeDay day, List<RawPunch> dayRows) {
        RawPunch source = dayRows.get(0);
        Long employeeId = day.employee().getId();
        if (isNonWorkingDayByCalendar(day.employee(), day.date())) {
            insertSkipped(batchId, employeeId, dayRows, "Weekly off / gazetted holiday for " + day.employee().getEmployeeCode() + " - no BAS classification needed");
            return;
        }
        Integer existingPending = jdbc.queryForObject("SELECT COUNT(*) FROM bas_import_rows WHERE employee_id = ? AND attendance_date = ? AND status = 'PENDING_CLASSIFICATION'",
                Integer.class, employeeId, java.sql.Date.valueOf(day.date()));
        if (existingPending != null && existingPending > 0) {
            insertSkipped(batchId, employeeId, dayRows, "Employee " + day.employee().getEmployeeCode() + " on " + day.date() + " already has a pending BAS classification");
            return;
        }
        try {
            tx.executeWithoutResult(status -> jdbc.update(
                    "INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, status, detail) VALUES (?,?,?,?,?,'PENDING_CLASSIFICATION',?)",
                    batchId, source.rowNumber(), source.paycode(), employeeId, java.sql.Date.valueOf(day.date()), "No IN/OUT punch supplied by BAS"));
        } catch (DataIntegrityViolationException raced) {
            insertSkipped(batchId, employeeId, dayRows, "Employee " + day.employee().getEmployeeCode() + " on " + day.date() + " already has a pending BAS classification");
            return;
        }
        audit.record("BAS_DATE_PENDING_CLASSIFICATION", null, employeeId, day.date(), "BAS_IMPORT_ROW", null, "PENDING_CLASSIFICATION", "BAS row " + source.rowNumber());
        if (dayRows.size() > 1) {
            insertSkipped(batchId, employeeId, dayRows.subList(1, dayRows.size()), "Duplicate blank BAS row for " + day.employee().getEmployeeCode() + " on " + day.date() + " within the same file");
        }
    }

    private void processPunchedDay(Long batchId, EmployeeDay day, List<RawPunch> dayRows, Long actorEmployeeId, Set<EmployeeDay> recheck) {
        Long employeeId = day.employee().getId();
        DailyAttendance existingDecision = dailyAttendance.findByEmployeeIdAndAttendanceDate(employeeId, day.date()).orElse(null);
        boolean protectedDecision = existingDecision != null && (existingDecision.getFinalisedVersion() != null
                || existingDecision.getLeaveApplication() != null || existingDecision.getTourRequest() != null || existingDecision.isRegularized());
        if (punches.existsByEmployeeIdAndAttendanceDateAndReviewStatusNot(employeeId, day.date(), ReviewStatus.REJECTED) || protectedDecision) {
            insertSkipped(batchId, employeeId, dayRows, "Employee " + day.employee().getEmployeeCode() + " on " + day.date() + " already has attendance evidence");
            return;
        }
        boolean anyImported = false;
        for (RawPunch raw : dayRows) {
            try {
                tx.executeWithoutResult(status -> {
                    MobilePunch punch = new MobilePunch(day.employee(), raw.punchTime(), raw.type(), BAS_COORDINATE, BAS_COORDINATE, true, ReviewStatus.VALID);
                    punch.setAttendanceDate(day.date());
                    punch.setClientUuid(stableKey(day.employee().getId(), raw));
                    punch.setClientCapturedAt(raw.punchTime());
                    punch.setServerReceivedAt(Instant.now());
                    punch.setSource("BAS_IMPORT");
                    punch.setDeviceId("BAS-EXCEL");
                    punch.setVerificationResult("NOT_PERFORMED");
                    punches.saveAndFlush(punch);
                    jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, in_time, out_time, status, detail) "
                                    + "VALUES (?,?,?,?,?,?,?,'IMPORTED',?)",
                            batchId, raw.rowNumber(), raw.paycode(), day.employee().getId(), java.sql.Date.valueOf(day.date()),
                            raw.type() == PunchType.IN ? java.sql.Timestamp.from(raw.punchTime()) : null,
                            raw.type() == PunchType.OUT ? java.sql.Timestamp.from(raw.punchTime()) : null, "BAS punch imported");
                });
                audit.record("BAS_PUNCH_IMPORTED", actorEmployeeId, day.employee().getId(), day.date(), "MOBILE_PUNCH", null, "IMPORTED",
                        "BAS Excel row " + raw.rowNumber() + " " + raw.type());
                anyImported = true;
            } catch (DataIntegrityViolationException duplicate) {
                insertSkipped(batchId, employeeId, List.of(raw), "Duplicate punch evidence for " + day.employee().getEmployeeCode() + " at " + raw.punchTime() + " (" + raw.type() + ")");
            }
        }
        if (anyImported) {
            recheck.add(day);
        }
    }

    private void insertSkipped(Long batchId, Long employeeId, List<RawPunch> rows, String reason) {
        for (RawPunch raw : rows) {
            jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, status, detail) VALUES (?,?,?,?,?,'SKIPPED',?)",
                    batchId, raw.rowNumber(), raw.paycode(), employeeId, java.sql.Date.valueOf(raw.attendanceDate()), reason);
        }
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // standalone manual punch (recorded before any BAS import exists for the day - not tied to a pending row)
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public void addManualPunch(BasManualPunchRequest request, Long actorEmployeeId) {
        Employee employee = employees.findByEmployeeCode(request.paycode().trim()).orElseThrow(() ->
                new BusinessRuleViolationException("Paycode " + request.paycode() + " does not match an HRMS employee"));
        if (!ACTIVE_EMPLOYEE_STATUSES.contains(employee.getStatus())) throw new BusinessRuleViolationException("Only active employees can receive BAS attendance entries");
        LocalDate date = request.punchTime().toLocalDate();
        ensureNoConflictingEvidence(employee, date);
        createManualPunch(employee, date, request.punchTime(), request.punchType(), actorEmployeeId, request.remarks());
        scheduleRecalculation(Set.of(new EmployeeDay(employee, date)), "BAS_MANUAL");
    }

    /** Explicit, audited preparation before replacing a period from a BAS workbook. */
    @Transactional
    public BasReimportPreparationResult prepareForReimport(BasReimportPreparationRequest request, Long actorEmployeeId) {
        LocalDate from = request.fromDate();
        LocalDate to = request.toDate();
        if (to.isBefore(from)) throw new BusinessRuleViolationException("The end date must not be before the start date");
        if (!"PREPARE BAS REIMPORT".equals(request.confirmation().trim())) {
            throw new BusinessRuleViolationException("Type PREPARE BAS REIMPORT to confirm this controlled action");
        }
        Integer finalised = jdbc.queryForObject("SELECT COUNT(*) FROM daily_attendance WHERE attendance_date BETWEEN ? AND ? AND finalised_version IS NOT NULL",
                Integer.class, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        if (finalised != null && finalised > 0) throw new BusinessRuleViolationException(
                "BAS_REIMPORT_BLOCKED_FINALISED_ATTENDANCE: reopen the affected payroll attendance period through its maker-checker workflow first");
        List<Map<String, Object>> affected = jdbc.queryForList("SELECT DISTINCT employee_id, attendance_date FROM mobile_punches WHERE attendance_date BETWEEN ? AND ? AND review_status <> 'REJECTED'",
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        int removed = jdbc.update("UPDATE mobile_punches SET review_status = 'REJECTED', rejection_code = 'BAS_REIMPORT_SUPERSEDED' "
                        + "WHERE attendance_date BETWEEN ? AND ? AND review_status <> 'REJECTED'",
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        audit.record("BAS_REIMPORT_PREPARED", actorEmployeeId, null, null, "BAS_REIMPORT_PERIOD", from + ".." + to, "RAW_PUNCHES_SUPERSEDED",
                removed + " raw punches superseded across " + affected.size() + " employee-date(s); immutable source evidence is retained, while protected leave, duty and regularisation decisions remain intact");
        return new BasReimportPreparationResult(from, to, removed, affected.size());
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // pending-date resolution
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public void resolvePending(Long rowId, BasPendingResolutionRequest request, Long actorEmployeeId) {
        String type = request.resolutionType() == null ? "" : request.resolutionType().trim().toUpperCase(Locale.ROOT);
        if (!RESOLUTION_TYPES.contains(type)) {
            throw new BusinessRuleViolationException("Unknown BAS resolution type: " + request.resolutionType());
        }
        Map<String, Object> row;
        try {
            row = jdbc.queryForMap("SELECT employee_id, attendance_date, status FROM bas_import_rows WHERE id = ? FOR UPDATE", rowId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such BAS pending row: " + rowId);
        }
        if (!"PENDING_CLASSIFICATION".equals(row.get("status"))) {
            throw new BusinessRuleViolationException("BAS_ROW_ALREADY_RESOLVED: row " + rowId + " is already " + row.get("status"));
        }
        Long employeeId = ((Number) row.get("employee_id")).longValue();
        LocalDate date = ((java.sql.Date) row.get("attendance_date")).toLocalDate();
        Employee employee = employees.findById(employeeId).orElseThrow(() -> new BusinessRuleViolationException("Employee no longer exists"));

        String remarks = request.remarks() == null ? null : request.remarks().trim();
        boolean remarksRequired = "MANUAL_PUNCH".equals(type) || "CONFIRMED_ABSENT".equals(type);
        if (remarksRequired && (remarks == null || remarks.isEmpty())) {
            throw new BusinessRuleViolationException("Remarks are required to " + (type.equals("CONFIRMED_ABSENT") ? "confirm an absence" : "record a manual punch")
                    + " for " + employee.getEmployeeCode() + " on " + date);
        }

        Long referenceId;
        if (type.equals("MANUAL_PUNCH")) {
            referenceId = resolveManualPunch(employee, date, request, actorEmployeeId, remarks);
        } else if (type.equals("OFFICIAL_DUTY")) {
            referenceId = resolveOfficialDuty(employee, date);
        } else if (LEAVE_RESOLUTION_TYPES.contains(type)) {
            referenceId = resolveLeave(employee, date, type);
        } else {
            referenceId = null; // CONFIRMED_ABSENT
        }

        int updated = jdbc.update("UPDATE bas_import_rows SET status = 'RESOLVED', resolution_type = ?, resolution_reference_id = ?, resolution_remarks = ?, "
                + "resolved_by_employee_id = ?, resolved_at = now() WHERE id = ? AND status = 'PENDING_CLASSIFICATION'", type, referenceId, remarks, actorEmployeeId, rowId);
        if (updated == 0) {
            throw new BusinessRuleViolationException("BAS_ROW_ALREADY_RESOLVED: row " + rowId + " was resolved concurrently");
        }
        audit.record("BAS_PENDING_RESOLVED", actorEmployeeId, employeeId, date, "BAS_IMPORT_ROW", String.valueOf(rowId), type, remarks);
        scheduleRecalculation(Set.of(new EmployeeDay(employee, date)), "BAS_RESOLUTION_" + type);
    }

    private Long resolveManualPunch(Employee employee, LocalDate date, BasPendingResolutionRequest request, Long actorEmployeeId, String remarks) {
        if (request.manualInTime() == null && request.manualOutTime() == null) {
            throw new BusinessRuleViolationException("Provide at least one of the manual IN or OUT time");
        }
        ensureNoConflictingEvidence(employee, date);
        Long lastId = null;
        if (request.manualInTime() != null) {
            lastId = createManualPunch(employee, date, request.manualInTime(), PunchType.IN, actorEmployeeId, remarks);
        }
        if (request.manualOutTime() != null) {
            lastId = createManualPunch(employee, date, request.manualOutTime(), PunchType.OUT, actorEmployeeId, remarks);
        }
        return lastId;
    }

    /** Official duty is never fabricated here - this only links to an ALREADY-approved tour/official-duty record. */
    private Long resolveOfficialDuty(Employee employee, LocalDate date) {
        List<TourRequest> approved = tourRequests.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                employee.getId(), TourRequestStatus.APPROVED, date, date);
        if (approved.isEmpty()) {
            throw new BusinessRuleViolationException("NO_APPROVED_OFFICIAL_DUTY: no approved tour/official duty covers " + employee.getEmployeeCode() + " on " + date
                    + ". Raise and approve it through the Tour/Official Duty workflow, then resolve this BAS date.");
        }
        return approved.get(0).getId();
    }

    /** CL / EL / COMMUTED / RH all resolve against an ALREADY-sanctioned leave application - never a bypass insert. */
    private Long resolveLeave(Employee employee, LocalDate date, String leaveTypeCode) {
        List<LeaveApplication> approved = leaveApplications.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        employee.getId(), LeaveApplicationStatus.APPROVED, date, date).stream()
                .filter(a -> a.getLeaveType() != null && leaveTypeCode.equals(a.getLeaveType().getCode()))
                .toList();
        if (approved.isEmpty()) {
            throw new BusinessRuleViolationException("NO_APPROVED_LEAVE: no approved " + leaveTypeCode + " leave application covers " + employee.getEmployeeCode() + " on " + date
                    + ". Submit and sanction the leave application through the Leave workflow, then resolve this BAS date.");
        }
        return approved.get(0).getId();
    }

    private void ensureNoConflictingEvidence(Employee employee, LocalDate date) {
        List<MobilePunch> existing = punches.findByEmployeeIdAndAttendanceDate(employee.getId(), date);
        if (existing.stream().anyMatch(p -> !"BAS_MANUAL".equals(p.getSource()))) {
            throw new BusinessRuleViolationException("Attendance evidence already exists for " + employee.getEmployeeCode() + " on " + date + ". Use regularization/correction instead.");
        }
    }

    private Long createManualPunch(Employee employee, LocalDate date, LocalDateTime localDateTime, PunchType type, Long actorEmployeeId, String remarks) {
        Instant at = localDateTime.atZone(IST).toInstant();
        RawPunch raw = new RawPunch(0, employee.getEmployeeCode(), date, at, type);
        UUID key = stableKey(employee.getId(), raw);
        List<MobilePunch> existing = punches.findByEmployeeIdAndAttendanceDate(employee.getId(), date);
        if (existing.stream().anyMatch(p -> key.equals(p.getClientUuid()))) {
            throw new BusinessRuleViolationException("This manual BAS punch was already recorded.");
        }
        MobilePunch punch = new MobilePunch(employee, at, type, BAS_COORDINATE, BAS_COORDINATE, true, ReviewStatus.VALID);
        punch.setAttendanceDate(date);
        punch.setClientUuid(key);
        punch.setClientCapturedAt(at);
        punch.setServerReceivedAt(Instant.now());
        punch.setSource("BAS_MANUAL");
        punch.setDeviceId("BAS-MANUAL");
        punch.setVerificationResult("NOT_PERFORMED");
        MobilePunch saved = punches.saveAndFlush(punch);
        audit.record("BAS_MANUAL_PUNCH", actorEmployeeId, employee.getId(), date, "MOBILE_PUNCH", String.valueOf(saved.getId()), "RECORDED",
                remarks == null ? "Manual BAS entry" : remarks);
        return saved.getId();
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // reads
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Map<String, Object>> batches() {
        return jdbc.queryForList("SELECT b.id, b.original_filename, b.imported_at, COALESCE(e.employee_code, b.imported_by_name, 'SYSTEM') AS importer, b.rows_read, "
                + "b.total_rows, b.processed_rows, b.punches_imported, b.pending_dates, b.skipped_rows, b.status, b.phase, b.error_message "
                + "FROM bas_import_batches b LEFT JOIN employees e ON e.id = b.imported_by_employee_id ORDER BY b.imported_at DESC, b.id DESC");
    }

    @Transactional(readOnly = true)
    public Map<String, Object> progress(Long batchId) {
        Map<String, Object> b;
        try {
            b = jdbc.queryForMap("SELECT id, original_filename, status, phase, total_rows, processed_rows, punches_imported, pending_dates, skipped_rows, error_message "
                    + "FROM bas_import_batches WHERE id = ?", batchId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such BAS import batch: " + batchId);
        }
        int total = ((Number) b.get("total_rows")).intValue();
        int processed = ((Number) b.get("processed_rows")).intValue();
        Map<String, Object> out = new LinkedHashMap<>(b);
        out.put("percentComplete", total == 0 ? 100 : Math.min(100, (int) Math.round(processed * 100.0 / total)));
        return out;
    }

    /** General row listing behind both the pending-date queue (status=PENDING_CLASSIFICATION) and a batch's expandable row-level errors (status=SKIPPED). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> rows(Long batchId, String status, String search, LocalDate dateFrom, LocalDate dateTo, String resolutionType) {
        StringBuilder sql = new StringBuilder("SELECT r.id, r.batch_id, r.source_row_number, r.paycode, e.employee_code, e.full_name, r.attendance_date, b.original_filename, "
                + "r.in_time, r.out_time, r.status, r.detail, r.resolution_type, r.resolution_reference_id, r.resolution_remarks, ru.employee_code AS resolved_by, r.resolved_at, r.created_at "
                + "FROM bas_import_rows r JOIN bas_import_batches b ON b.id = r.batch_id LEFT JOIN employees e ON e.id = r.employee_id LEFT JOIN employees ru ON ru.id = r.resolved_by_employee_id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (batchId != null) { sql.append(" AND r.batch_id = ?"); args.add(batchId); }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) { sql.append(" AND r.status = ?"); args.add(status.trim().toUpperCase(Locale.ROOT)); }
        if (resolutionType != null && !resolutionType.isBlank()) { sql.append(" AND r.resolution_type = ?"); args.add(resolutionType.trim().toUpperCase(Locale.ROOT)); }
        if (search != null && !search.isBlank()) { sql.append(" AND (r.paycode ILIKE ? OR e.employee_code ILIKE ? OR e.full_name ILIKE ?)"); String like = "%" + search.trim() + "%"; args.add(like); args.add(like); args.add(like); }
        if (dateFrom != null) { sql.append(" AND r.attendance_date >= ?"); args.add(java.sql.Date.valueOf(dateFrom)); }
        if (dateTo != null) { sql.append(" AND r.attendance_date <= ?"); args.add(java.sql.Date.valueOf(dateTo)); }
        sql.append(" ORDER BY r.attendance_date DESC NULLS LAST, r.id DESC LIMIT 500");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    private void scheduleRecalculation(Collection<EmployeeDay> days, String reason) {
        Runnable work = () -> days.forEach(day -> aggregation.evaluateDay(day.employee().getId(), day.date(), reason));
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { work.run(); return; }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { work.run(); }
        });
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // calendar (weekly off / gazetted holiday) - minimal duplicate of AttendanceAggregationService's own logic, same rationale as that class's
    // javadoc for not sharing it: a small, stable check is not worth a cross-service dependency into the authoritative attendance pipeline.
    // ------------------------------------------------------------------------------------------------------------------------------------------

    private boolean isNonWorkingDayByCalendar(Employee employee, LocalDate date) {
        ShiftResolutionService.ShiftDetails shiftDetails = shiftResolution.resolveShiftForEmployee(employee.getId(), date);
        if (shiftDetails.weeklyOff()) {
            return true;
        }
        String state = resolveEmployeeState(employee);
        return holidays.findByHolidayDate(date).stream()
                .anyMatch(h -> h.getHolidayType() == HolidayType.GAZETTED && isApplicableToState(h, state));
    }

    private String resolveEmployeeState(Employee employee) {
        DepartmentalPurchaseCentre dpc = employee.getDepartmentalPurchaseCentre();
        if (dpc != null) return dpc.getState();
        RegionalOffice ro = employee.getRegionalOffice();
        if (ro != null) return ro.getState();
        return HO_STATE;
    }

    private boolean isApplicableToState(Holiday holiday, String employeeState) {
        String state = holiday.getState();
        if (state == null || NATIONAL_STATE_MARKERS.contains(state.toUpperCase(Locale.ROOT))) return true;
        return state.equalsIgnoreCase(employeeState);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // workbook parsing - a malformed row is recorded and skipped, never aborts the whole file
    // ------------------------------------------------------------------------------------------------------------------------------------------

    private record ParsedWorkbook(List<RawPunch> rows, List<RowIssue> malformed) { }
    private record RowIssue(int rowNumber, String paycode, String reason) { }

    private ParsedWorkbook readWorkbook(MultipartFile file) {
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            Header header = findHeader(sheet);
            if (header == null) return readMonthlyPerformanceWorkbook(sheet);
            List<RawPunch> out = new ArrayList<>();
            List<RowIssue> malformed = new ArrayList<>();
            DataFormatter formatter = new DataFormatter(Locale.UK);
            for (int rowNumber = header.row() + 1; rowNumber <= sheet.getLastRowNum(); rowNumber++) {
                Row row = sheet.getRow(rowNumber);
                if (row == null || isBlank(row, formatter)) continue;
                String paycodeForIssue = value(row, header.paycode(), formatter);
                try {
                    String paycode = paycodeForIssue;
                    if (paycode.isBlank()) throw new BusinessRuleViolationException("Paycode is blank");
                    LocalDate date = readDate(row.getCell(header.date()), formatter);
                    if (header.punchTime() != null) {
                        Instant at = combine(date, readTime(row.getCell(header.punchTime()), formatter));
                        PunchType type = PunchType.valueOf(value(row, header.punchType(), formatter).trim().toUpperCase(Locale.ROOT));
                        out.add(new RawPunch(rowNumber + 1, paycode.trim(), date, at, type));
                    } else {
                        boolean hasIn = row.getCell(header.inTime()) != null && !formatter.formatCellValue(row.getCell(header.inTime())).isBlank();
                        boolean hasOut = row.getCell(header.outTime()) != null && !formatter.formatCellValue(row.getCell(header.outTime())).isBlank();
                        addIfPresent(out, rowNumber + 1, paycode, date, row.getCell(header.inTime()), PunchType.IN, formatter);
                        addIfPresent(out, rowNumber + 1, paycode, date, row.getCell(header.outTime()), PunchType.OUT, formatter);
                        if (!hasIn && !hasOut) out.add(new RawPunch(rowNumber + 1, paycode.trim(), date, null, null));
                    }
                } catch (Exception e) {
                    malformed.add(new RowIssue(rowNumber + 1, paycodeForIssue.isBlank() ? null : paycodeForIssue, e.getMessage()));
                }
            }
            if (out.isEmpty() && malformed.isEmpty()) throw new BusinessRuleViolationException("The BAS workbook contains no employee-date rows");
            return new ParsedWorkbook(out, malformed);
        } catch (IOException e) {
            throw new BusinessRuleViolationException("Could not read BAS workbook: " + e.getMessage());
        }
    }

    private void addIfPresent(List<RawPunch> out, int row, String paycode, LocalDate date, Cell cell, PunchType type, DataFormatter formatter) {
        if (cell == null || formatter.formatCellValue(cell).isBlank()) return;
        out.add(new RawPunch(row, paycode.trim(), date, combine(date, readTime(cell, formatter)), type));
    }

    private Header findHeader(Sheet sheet) {
        DataFormatter formatter = new DataFormatter(Locale.UK);
        for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getLastRowNum(), 25); r++) {
            Row row = sheet.getRow(r); if (row == null) continue;
            Map<String, Integer> fields = new HashMap<>();
            for (Cell c : row) fields.put(normalize(formatter.formatCellValue(c)), c.getColumnIndex());
            Integer paycode = first(fields, "paycode", "pay code", "employee code", "emp code");
            Integer date = first(fields, "date", "attendance date", "punch date");
            Integer in = first(fields, "in time", "intime", "time in", "in");
            Integer out = first(fields, "out time", "outtime", "time out", "out");
            Integer timestamp = first(fields, "punch time", "timestamp", "date time", "datetime");
            Integer type = first(fields, "punch type", "type", "direction");
            if (paycode != null && date != null && ((in != null || out != null) || (timestamp != null && type != null))) return new Header(r, paycode, date, in, out, timestamp, type);
        }
        return null;
    }

    /**
     * The physical BAS device's "Monthly Performance" export is a report layout rather than a flat data file:
     * Paycode is printed in an employee-information row and the following detail rows expose Date, In and Out.
     * Support that vendor layout without using its Status/Hours fields to infer an attendance decision.
     */
    private ParsedWorkbook readMonthlyPerformanceWorkbook(Sheet sheet) {
        DataFormatter formatter = new DataFormatter(Locale.UK);
        List<RawPunch> out = new ArrayList<>();
        List<RowIssue> malformed = new ArrayList<>();
        String paycode = null;
        Header detailHeader = null;

        for (int rowNumber = sheet.getFirstRowNum(); rowNumber <= sheet.getLastRowNum(); rowNumber++) {
            Row row = sheet.getRow(rowNumber);
            if (row == null || isBlank(row, formatter)) continue;

            String foundPaycode = monthlyPerformancePaycode(row, formatter);
            if (foundPaycode != null) {
                paycode = foundPaycode;
                detailHeader = null;
                continue;
            }

            Header candidate = detailHeader(row, formatter, rowNumber);
            if (candidate != null) {
                detailHeader = candidate;
                continue;
            }
            if (paycode == null || detailHeader == null) continue;

            String dateValue = value(row, detailHeader.date(), formatter);
            if (dateValue.isBlank()) continue;
            try {
                LocalDate date = readDate(row.getCell(detailHeader.date()), formatter);
                boolean hasIn = hasValue(row.getCell(detailHeader.inTime()), formatter);
                boolean hasOut = hasValue(row.getCell(detailHeader.outTime()), formatter);
                addIfPresent(out, rowNumber + 1, paycode, date, row.getCell(detailHeader.inTime()), PunchType.IN, formatter);
                addIfPresent(out, rowNumber + 1, paycode, date, row.getCell(detailHeader.outTime()), PunchType.OUT, formatter);
                if (!hasIn && !hasOut) out.add(new RawPunch(rowNumber + 1, paycode, date, null, null));
            } catch (Exception e) {
                malformed.add(new RowIssue(rowNumber + 1, paycode, e.getMessage()));
            }
        }
        if (out.isEmpty() && malformed.isEmpty()) {
            throw new BusinessRuleViolationException("Template must contain Paycode and Date, plus In Time/Out Time or Punch Time/Punch Type columns");
        }
        return new ParsedWorkbook(out, malformed);
    }

    private Header detailHeader(Row row, DataFormatter formatter, int rowNumber) {
        Map<String, Integer> fields = new HashMap<>();
        for (Cell cell : row) fields.put(normalize(formatter.formatCellValue(cell)), cell.getColumnIndex());
        Integer date = first(fields, "date", "attendance date", "punch date");
        Integer in = first(fields, "in time", "intime", "time in", "in");
        Integer out = first(fields, "out time", "outtime", "time out", "out");
        return date != null && (in != null || out != null) ? new Header(rowNumber, -1, date, in, out, null, null) : null;
    }

    private String monthlyPerformancePaycode(Row row, DataFormatter formatter) {
        for (Cell cell : row) {
            if (!"paycode".equals(normalize(formatter.formatCellValue(cell)))) continue;
            for (int column = cell.getColumnIndex() + 1; column < row.getLastCellNum(); column++) {
                String candidate = value(row, column, formatter);
                if (!candidate.isBlank()) return candidate.trim();
            }
        }
        return null;
    }

    private static Integer first(Map<String, Integer> fields, String... names) { for (String name : names) if (fields.containsKey(normalize(name))) return fields.get(normalize(name)); return null; }
    private static String normalize(String text) { return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", " ").replaceAll("\\s+", " ").trim(); }
    private static String value(Row row, int index, DataFormatter formatter) { Cell c = row.getCell(index); return c == null ? "" : formatter.formatCellValue(c).trim(); }
    private static boolean hasValue(Cell cell, DataFormatter formatter) { return cell != null && !formatter.formatCellValue(cell).isBlank(); }
    private static boolean isBlank(Row row, DataFormatter formatter) { for (Cell c : row) if (!formatter.formatCellValue(c).isBlank()) return false; return true; }
    private static Instant combine(LocalDate date, LocalTime time) { return LocalDateTime.of(date, time).atZone(IST).toInstant(); }
    private static UUID stableKey(Long employeeId, RawPunch row) { return UUID.nameUUIDFromBytes(("BAS|" + employeeId + "|" + row.type() + "|" + row.punchTime()).getBytes(StandardCharsets.UTF_8)); }

    /** A BAS export may give a date/time as a genuine Excel date cell OR as plain text - DateUtil.isCellDateFormatted() assumes a numeric cell and throws on a STRING one, so that check only runs for cell types it can actually answer. */
    private static boolean isDateCell(Cell cell) {
        return (cell.getCellType() == CellType.NUMERIC || cell.getCellType() == CellType.FORMULA) && DateUtil.isCellDateFormatted(cell);
    }

    private static LocalDate readDate(Cell cell, DataFormatter formatter) {
        if (cell == null) throw new BusinessRuleViolationException("Date is blank");
        if (isDateCell(cell)) return cell.getLocalDateTimeCellValue().toLocalDate();
        String value = formatter.formatCellValue(cell).trim();
        for (DateTimeFormatter f : List.of(DateTimeFormatter.ISO_LOCAL_DATE, DateTimeFormatter.ofPattern("dd-MM-uuuu"), DateTimeFormatter.ofPattern("dd/MM/uuuu"), DateTimeFormatter.ofPattern("d/M/uuuu"))) try { return LocalDate.parse(value, f); } catch (DateTimeParseException ignored) { }
        throw new BusinessRuleViolationException("Date '" + value + "' is invalid");
    }
    private static LocalTime readTime(Cell cell, DataFormatter formatter) {
        if (cell == null) throw new BusinessRuleViolationException("Punch time is blank");
        if (isDateCell(cell)) return cell.getLocalDateTimeCellValue().toLocalTime();
        String value = formatter.formatCellValue(cell).trim().toUpperCase(Locale.ROOT);
        for (DateTimeFormatter f : List.of(DateTimeFormatter.ofPattern("H:mm"), DateTimeFormatter.ofPattern("H:mm:ss"), DateTimeFormatter.ofPattern("h:mm a"), DateTimeFormatter.ofPattern("h:mm:ss a"))) try { return LocalTime.parse(value, f); } catch (DateTimeParseException ignored) { }
        throw new BusinessRuleViolationException("Punch time '" + value + "' is invalid");
    }
    private record Header(int row, int paycode, int date, Integer inTime, Integer outTime, Integer punchTime, Integer punchType) { }
    private record RawPunch(int rowNumber, String paycode, LocalDate attendanceDate, Instant punchTime, PunchType type) { }
    private record EmployeeDay(Employee employee, LocalDate date) { }
}
