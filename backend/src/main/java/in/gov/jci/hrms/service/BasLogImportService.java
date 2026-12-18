package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasImportAcceptedResult;
import in.gov.jci.hrms.dto.BasManualPunchRequest;
import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.dto.BasRowCorrectionRequest;
import in.gov.jci.hrms.dto.BasBothPunchCorrectionRequest;
import in.gov.jci.hrms.dto.BasRowDispositionRequest;
import in.gov.jci.hrms.dto.BasBulkCorrectionRequest;
import in.gov.jci.hrms.dto.BasBulkDispositionRequest;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.DailyAttendance;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.Holiday;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveSession;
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
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Controlled bridge for physical biometric-attendance-system (BAS) exports, reworked into a staged
 * upload -&gt; review -&gt; submit -&gt; approve -&gt; apply workflow (BAS Import Review &amp; Reconciliation).
 *
 * <p>Nothing touches live evidence (mobile_punches, bas_import_rows, daily_attendance) until a
 * reviewed batch is explicitly applied by someone holding {@code BAS_IMPORT_APPROVE} - this is
 * true for a first-time import exactly as much as for a re-import. {@code bas_staged_rows} is the
 * pre-apply review workspace (one row per employee-day candidate, plus one row per redundant
 * duplicate raw punch within the file); {@code bas_import_rows}/{@code mobile_punches} keep their
 * original V220/V221/V120 shape and role as the POST-APPLY ledger.
 *
 * <p>This replaces the previous {@code prepareForReimport()} action, which used to flip every
 * active punch in a date range to REJECTED before any replacement data had been reviewed -
 * {@code AttendanceAggregationService} excludes REJECTED punches, so that eager supersession made
 * affected employees resolve to Absent until the new file was processed. A re-import is now just
 * an ordinary upload that the review screen flags with CONFLICT rows (replacement candidates);
 * supersession only ever happens inside {@link #apply}'s single atomic transaction.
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
    private static final Set<String> PRE_SUBMIT_STATUSES = Set.of("DRAFT", "VALIDATED", "UNDER_REVIEW");
    private static final Set<String> CANCELLABLE_STATUSES = Set.of("DRAFT", "VALIDATED", "UNDER_REVIEW", "SUBMITTED");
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
    private final BasOfficialDutyService officialDuty;

    public BasLogImportService(EmployeeRepository employees, MobilePunchRepository punches, DailyAttendanceRepository dailyAttendance,
                               LeaveApplicationRepository leaveApplications, TourRequestRepository tourRequests, HolidayRepository holidays,
                               ShiftResolutionService shiftResolution, AttendanceAuditService audit, AttendanceAggregationService aggregation,
                               JdbcTemplate jdbc, BasOfficialDutyService officialDuty) {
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
        this.officialDuty = officialDuty;
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // upload (read synchronously, stage as a background job - never writes mobile_punches/bas_import_rows)
    // ------------------------------------------------------------------------------------------------------------------------------------------

    public BasImportAcceptedResult acceptUpload(MultipartFile file, Long actorEmployeeId) {
        if (file == null || file.isEmpty()) throw new BusinessRuleViolationException("Select a BAS .xls or .xlsx file to import");
        String hash = sha256Hex(file);
        ParsedWorkbook parsed = readWorkbook(file);
        String filename = file.getOriginalFilename() == null ? "BAS upload" : file.getOriginalFilename();
        int totalRows = parsed.rows().size() + parsed.malformed().size();
        Long batchId = jdbc.queryForObject("INSERT INTO bas_import_batches(original_filename, imported_by_employee_id, rows_read, total_rows, status, phase, workflow_status, source_file_hash) "
                + "VALUES (?,?,?,?,'RUNNING','MATCHING_EMPLOYEES','DRAFT',?) RETURNING id", Long.class, filename, actorEmployeeId, totalRows, totalRows, hash);
        for (RowIssue issue : parsed.malformed()) {
            jdbc.update("INSERT INTO bas_staged_rows(batch_id, source_row_number, paycode, validation_status, detail) VALUES (?,?,?,'UNMATCHED',?)",
                    batchId, issue.rowNumber(), issue.paycode(), "Malformed row: " + issue.reason());
        }
        if (!parsed.malformed().isEmpty()) {
            jdbc.update("UPDATE bas_import_batches SET processed_rows = ? WHERE id = ?", parsed.malformed().size(), batchId);
        }
        audit.record("BAS_BATCH_UPLOADED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "DRAFT",
                filename + " (" + totalRows + " row(s), sha256:" + hash + ")");
        Authentication capturedAuth = SecurityContextHolder.getContext().getAuthentication();
        IMPORT_EXECUTOR.submit(() -> runImportJob(batchId, parsed.rows(), actorEmployeeId, capturedAuth));
        return new BasImportAcceptedResult(batchId, filename, totalRows);
    }

    /** Runs on a background worker thread; every DB write below auto-commits immediately (JdbcTemplate with no ambient transaction), specifically
     * so one row/day's failure can never poison the whole job (PostgreSQL aborts an entire transaction on its first error, so grouping unrelated
     * rows into one long transaction would turn one bad row into a stuck batch). Only ever writes bas_staged_rows - mobile_punches/bas_import_rows/
     * daily_attendance are untouched until {@link #apply}. */
    private void runImportJob(Long batchId, List<RawPunch> rows, Long actorEmployeeId, Authentication capturedAuth) {
        try {
            SecurityContextHolder.getContext().setAuthentication(capturedAuth);
            int processed = jdbc.queryForObject("SELECT processed_rows FROM bas_import_batches WHERE id = ?", Integer.class, batchId);
            Map<EmployeeDay, List<RawPunch>> byDay = new LinkedHashMap<>();
            // Employee has no equals()/hashCode() override, so grouping by EmployeeDay(employee, date) only coalesces correctly when every
            // raw for the same paycode shares the SAME Employee instance - this cache is what makes that true.
            Map<String, Employee> employeeCache = new HashMap<>();
            for (RawPunch row : rows) {
                Employee employee = employeeCache.computeIfAbsent(row.paycode(), code -> employees.findByEmployeeCode(code).orElse(null));
                if (employee == null || !ACTIVE_EMPLOYEE_STATUSES.contains(employee.getStatus())) {
                    jdbc.update("INSERT INTO bas_staged_rows(batch_id, source_row_number, paycode, attendance_date, validation_status, detail) VALUES (?,?,?,?,'UNMATCHED',?)",
                            batchId, row.rowNumber(), row.paycode(), java.sql.Date.valueOf(row.attendanceDate()), "Paycode " + row.paycode() + " is not an active HRMS employee");
                    processed++;
                    continue;
                }
                byDay.computeIfAbsent(new EmployeeDay(employee, row.attendanceDate()), ignored -> new ArrayList<>()).add(row);
            }
            jdbc.update("UPDATE bas_import_batches SET processed_rows = ?, phase = 'STAGING_ROWS' WHERE id = ?", processed, batchId);

            for (Map.Entry<EmployeeDay, List<RawPunch>> entry : byDay.entrySet()) {
                EmployeeDay day = entry.getKey();
                List<RawPunch> dayRows = entry.getValue();
                boolean blankPunchDate = dayRows.stream().allMatch(raw -> raw.type() == null);
                if (blankPunchDate) {
                    stageBlankDay(batchId, day, dayRows);
                } else {
                    stagePunchedDay(batchId, day, dayRows);
                }
                processed += dayRows.size();
                jdbc.update("UPDATE bas_import_batches SET processed_rows = ? WHERE id = ?", processed, batchId);
            }

            boolean anyConflict = Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM bas_staged_rows WHERE batch_id = ? AND validation_status = 'CONFLICT')", Boolean.class, batchId));
            jdbc.update("UPDATE bas_import_batches SET processed_rows = total_rows, status = 'COMPLETED', phase = 'DONE', workflow_status = 'VALIDATED', is_reimport = ? WHERE id = ?",
                    anyConflict, batchId);
            audit.record("BAS_BATCH_STAGED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "VALIDATED",
                    "Batch staged for review" + (anyConflict ? " - contains replacement candidates" : ""));
        } catch (Exception e) {
            log.error("BAS import batch {} failed", batchId, e);
            jdbc.update("UPDATE bas_import_batches SET status = 'FAILED', phase = 'FAILED', workflow_status = 'FAILED', error_message = ? WHERE id = ?",
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().substring(0, Math.min(1000, e.getMessage().length())), batchId);
            audit.record("BAS_IMPORT_STAGING_FAILED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "FAILED", e.getMessage());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void stageBlankDay(Long batchId, EmployeeDay day, List<RawPunch> dayRows) {
        RawPunch source = dayRows.get(0);
        Long employeeId = day.employee().getId();
        OrgContext org = resolveOrgContext(day.employee());
        if (isNonWorkingDayByCalendar(day.employee(), day.date())) {
            insertStagedRow(batchId, source.rowNumber(), source.paycode(), employeeId, day.date(), org, null, null, null, null,
                    "SKIPPED_NON_WORKING", null, "Weekly off / gazetted holiday for " + day.employee().getEmployeeCode() + " - no BAS classification needed");
        } else if (protectedDecisionReason(employeeId, day.date()) != null) {
            insertStagedRow(batchId, source.rowNumber(), source.paycode(), employeeId, day.date(), org, null, null, null, null,
                    "SKIPPED_PROTECTED", protectedDecisionReason(employeeId, day.date()),
                    "Protected attendance record for " + day.employee().getEmployeeCode() + " on " + day.date() + " - BAS row excluded");
        } else {
            insertStagedRow(batchId, source.rowNumber(), source.paycode(), employeeId, day.date(), org, null, null, null, null,
                    "INCOMPLETE", null, "No IN/OUT punch supplied by BAS for " + day.employee().getEmployeeCode() + " on " + day.date());
        }
        if (dayRows.size() > 1) {
            for (RawPunch extra : dayRows.subList(1, dayRows.size())) {
                insertStagedRow(batchId, extra.rowNumber(), extra.paycode(), employeeId, day.date(), org, null, null, null, null,
                        "DUPLICATE", null, "Duplicate blank BAS row for " + day.employee().getEmployeeCode() + " on " + day.date() + " within the same file");
            }
        }
    }

    private void stagePunchedDay(Long batchId, EmployeeDay day, List<RawPunch> dayRows) {
        Long employeeId = day.employee().getId();
        LocalDate date = day.date();
        OrgContext org = resolveOrgContext(day.employee());

        RawPunch primaryIn = null;
        RawPunch primaryOut = null;
        List<RawPunch> duplicatesWithinFile = new ArrayList<>();
        for (RawPunch raw : dayRows) {
            if (raw.type() == PunchType.IN) {
                if (primaryIn == null) primaryIn = raw; else duplicatesWithinFile.add(raw);
            } else if (raw.type() == PunchType.OUT) {
                if (primaryOut == null) primaryOut = raw; else duplicatesWithinFile.add(raw);
            }
        }
        Instant proposedIn = primaryIn != null ? primaryIn.punchTime() : null;
        Instant proposedOut = primaryOut != null ? primaryOut.punchTime() : null;
        int representativeRow = primaryIn != null ? primaryIn.rowNumber() : primaryOut.rowNumber();
        String paycode = primaryIn != null ? primaryIn.paycode() : primaryOut.paycode();

        Instant[] current = currentEvidence(employeeId, date);
        RowClassification classification = classifyAgainstLiveEvidence(employeeId, date, proposedIn, proposedOut, current[0], current[1]);
        String detail = classification.status().equals("INCOMPLETE")
                ? "Missing " + (proposedIn == null ? "IN" : "OUT") + " punch for " + day.employee().getEmployeeCode() + " on " + date
                : null;

        insertStagedRow(batchId, representativeRow, paycode, employeeId, date, org, proposedIn, proposedOut, current[0], current[1],
                classification.status(), classification.diffReason(), detail);

        for (RawPunch dup : duplicatesWithinFile) {
            insertStagedRow(batchId, dup.rowNumber(), dup.paycode(), employeeId, date, org,
                    dup.type() == PunchType.IN ? dup.punchTime() : null, dup.type() == PunchType.OUT ? dup.punchTime() : null, null, null,
                    "DUPLICATE", null, "Duplicate " + dup.type() + " row for " + day.employee().getEmployeeCode() + " on " + date + " within the same file");
        }
    }

    private void insertStagedRow(Long batchId, int sourceRowNumber, String paycode, Long employeeId, LocalDate date, OrgContext org,
                                  Instant proposedIn, Instant proposedOut, Instant currentIn, Instant currentOut,
                                  String validationStatus, String diffReason, String detail) {
        jdbc.update("INSERT INTO bas_staged_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, region, location, device_id, "
                        + "proposed_in_time, proposed_out_time, current_in_time, current_out_time, validation_status, diff_reason, detail) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                batchId, sourceRowNumber, paycode, employeeId, date == null ? null : java.sql.Date.valueOf(date),
                org == null ? null : org.region(), org == null ? null : org.location(), "BAS-EXCEL",
                toTimestamp(proposedIn), toTimestamp(proposedOut), toTimestamp(currentIn), toTimestamp(currentOut),
                validationStatus, diffReason, detail);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // revalidate - re-snapshot staged rows against the latest live evidence (used on opening the review screen, and again before submit)
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public void revalidate(Long batchId) {
        lockWorkflowBatch(batchId);
        requireWorkflowStatus(batchId, PRE_SUBMIT_STATUSES, "revalidated");
        try {
            revalidateInternal(batchId);
        } catch (DataIntegrityViolationException ex) {
            throw explainBasRevalidationIntegrityFailure(ex);
        }
    }

    /** Only VALID/CONFLICT/INCOMPLETE rows depend on live evidence; DUPLICATE/UNMATCHED/SKIPPED_* are terminal classifications. */
    private void revalidateInternal(Long batchId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, employee_id, attendance_date, proposed_in_time, proposed_out_time FROM bas_staged_rows "
                        + "WHERE batch_id = ? AND validation_status IN ('VALID','CONFLICT','INCOMPLETE')", batchId);
        boolean anyConflict = false;
        for (Map<String, Object> row : rows) {
            Long employeeId = ((Number) row.get("employee_id")).longValue();
            LocalDate date = ((java.sql.Date) row.get("attendance_date")).toLocalDate();
            Instant proposedIn = toInstant(row.get("proposed_in_time"));
            Instant proposedOut = toInstant(row.get("proposed_out_time"));
            Instant[] current = currentEvidence(employeeId, date);
            RowClassification classification = classifyAgainstLiveEvidence(employeeId, date, proposedIn, proposedOut, current[0], current[1]);
            // A row may have had a preparer's incomplete-row disposition before its
            // current evidence changed (for example, an approved leave was sanctioned
            // or another valid attendance source arrived). The database correctly allows
            // a disposition only while the row remains INCOMPLETE. Preserve append-only
            // correction/audit records, but clear this transient review disposition for
            // every terminal/replacement status; otherwise one changed row aborts the
            // complete batch revalidation with a check-constraint failure.
            boolean noLongerIncomplete = !"INCOMPLETE".equals(classification.status());
            jdbc.update("UPDATE bas_staged_rows SET current_in_time = ?, current_out_time = ?, validation_status = ?, diff_reason = ?, "
                            + "disposition = CASE WHEN ? THEN NULL ELSE disposition END, "
                            + "disposition_reason = CASE WHEN ? THEN NULL ELSE disposition_reason END, updated_at = now() WHERE id = ?",
                    toTimestamp(current[0]), toTimestamp(current[1]), classification.status(), classification.diffReason(),
                    noLongerIncomplete, noLongerIncomplete, row.get("id"));
            if ("CONFLICT".equals(classification.status())) anyConflict = true;
        }
        if (anyConflict) {
            jdbc.update("UPDATE bas_import_batches SET workflow_status = 'UNDER_REVIEW', is_reimport = true WHERE id = ? AND workflow_status IN ('DRAFT','VALIDATED')", batchId);
        }
    }

    private Instant[] currentEvidence(Long employeeId, LocalDate date) {
        List<MobilePunch> active = punches.findByEmployeeIdAndAttendanceDate(employeeId, date).stream()
                .filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED).toList();
        Instant in = active.stream().filter(p -> p.getPunchType() == PunchType.IN).map(MobilePunch::getPunchTime).min(Instant::compareTo).orElse(null);
        Instant out = active.stream().filter(p -> p.getPunchType() == PunchType.OUT).map(MobilePunch::getPunchTime).max(Instant::compareTo).orElse(null);
        return new Instant[]{in, out};
    }

    private record RowClassification(String status, String diffReason) { }

    private RowClassification classifyAgainstLiveEvidence(Long employeeId, LocalDate date, Instant proposedIn, Instant proposedOut, Instant currentIn, Instant currentOut) {
        String protectedReason = protectedDecisionReason(employeeId, date);
        if (protectedReason != null) {
            // An approved leave (or other protected decision) is never a BAS replacement
            // candidate.  It must be visibly excluded before submit/apply, even where the
            // employee has no existing mobile punch for the date.
            return new RowClassification("SKIPPED_PROTECTED", protectedReason);
        }
        boolean hasExisting = currentIn != null || currentOut != null;
        boolean missing = proposedIn == null || proposedOut == null;
        if (!hasExisting) {
            return missing ? new RowClassification("INCOMPLETE", null) : new RowClassification("VALID", null);
        }
        boolean inMatches = proposedIn == null || proposedIn.equals(currentIn);
        boolean outMatches = proposedOut == null || proposedOut.equals(currentOut);
        if (inMatches && outMatches) {
            return new RowClassification("DUPLICATE", "Identical to existing active evidence for this employee-date");
        }
        return new RowClassification("CONFLICT", "Differs from existing active evidence for this employee-date - replacement candidate");
    }

    /**
     * Returns a human-readable reason where BAS must never append or replace attendance.
     * The approved-leave lookup is deliberately independent of DailyAttendance: a newly
     * sanctioned leave may not yet have been aggregated into a daily-attendance row.
     */
    private String protectedDecisionReason(Long employeeId, LocalDate date) {
        if (hasApprovedFullDayLeave(employeeId, date)) {
            return "Protected by approved full-day leave for this employee-date - BAS import is excluded";
        }
        DailyAttendance existingDecision = dailyAttendance.findByEmployeeIdAndAttendanceDate(employeeId, date).orElse(null);
        if (existingDecision == null) return null;
        if ("HR_OFFICIAL_DUTY".equals(existingDecision.getResultSource())) return "Protected by HR-recorded official duty for this employee-date - BAS import is excluded";
        if (existingDecision.getFinalisedVersion() != null) return "Protected by a finalised attendance decision - BAS import is excluded";
        if (existingDecision.getTourRequest() != null) return "Protected by approved official duty/tour for this employee-date - BAS import is excluded";
        if (existingDecision.isRegularized()) return "Protected by an approved regularisation for this employee-date - BAS import is excluded";
        return null;
    }

    /** A partial-day sanctioned leave governs only its leave session; valid evidence for the working session remains admissible. */
    private boolean hasApprovedFullDayLeave(Long employeeId, LocalDate date) {
        return leaveApplications.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        employeeId, LeaveApplicationStatus.APPROVED, date, date)
                .stream().anyMatch(leave -> leave.getLeaveSession() == LeaveSession.FULL_DAY);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // manual correction / disposition on staged rows
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public void addCorrection(Long stagedRowId, BasRowCorrectionRequest request, Long actorEmployeeId) {
        Map<String, Object> row = loadStagedRowForUpdate(stagedRowId);
        if (Set.of("UNMATCHED", "SKIPPED_NON_WORKING", "SKIPPED_PROTECTED").contains(String.valueOf(row.get("validation_status")))) {
            throw new BusinessRuleViolationException("A manual correction cannot be added to an unmatched, protected, or non-working-day BAS row");
        }
        String type = request.correctionType() == null ? "" : request.correctionType().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ADD_MISSING_IN", "ADD_MISSING_OUT", "OVERRIDE_IN", "OVERRIDE_OUT").contains(type)) {
            throw new BusinessRuleViolationException("Correction type must add a missing or override an IN/OUT punch");
        }
        if (request.reason() == null || request.reason().isBlank()) {
            throw new BusinessRuleViolationException("A reason is required for a manual correction");
        }
        Long employeeId = row.get("employee_id") == null ? null : ((Number) row.get("employee_id")).longValue();
        LocalDate attendanceDate = row.get("attendance_date") == null ? null : ((java.sql.Date) row.get("attendance_date")).toLocalDate();
        requireCorrectionOnAttendanceDate(request.correctedValue(), attendanceDate);
        if (employeeId != null && attendanceDate != null && !leaveApplications
                .findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                        employeeId, LeaveApplicationStatus.APPROVED, attendanceDate, attendanceDate)
                .isEmpty()) {
            throw new BusinessRuleViolationException("BAS_OVERRIDE_BLOCKED_APPROVED_LEAVE: an approved leave record covers this employee-date");
        }
        Long batchId = ((Number) row.get("batch_id")).longValue();
        requireWorkflowStatus(batchId, PRE_SUBMIT_STATUSES, "corrected");
        boolean inPunch = type.endsWith("_IN");
        boolean addMissing = type.startsWith("ADD_MISSING_");
        Object original = inPunch ? row.get("proposed_in_time") : row.get("proposed_out_time");
        if (addMissing && original != null) {
            throw new BusinessRuleViolationException("This row already carries a proposed " + (inPunch ? "IN" : "OUT") + " punch; use an override correction instead");
        }
        if (!addMissing && original == null) {
            throw new BusinessRuleViolationException("This BAS row has no proposed " + (inPunch ? "IN" : "OUT") + " punch to override; add the missing punch instead");
        }
        jdbc.update("INSERT INTO bas_row_corrections(staged_row_id, correction_type, original_value, corrected_value, reason, created_by_employee_id) VALUES (?,?,?,?,?,?)",
                stagedRowId, type, original, java.sql.Timestamp.valueOf(request.correctedValue()), request.reason().trim(), actorEmployeeId);
        // A disposition belongs only to an INCOMPLETE row.  A correction can also
        // override an otherwise VALID/CONFLICT BAS punch, where setting the
        // INCOMPLETE-only MANUAL_CORRECTION disposition violates the DB guard.
        jdbc.update("UPDATE bas_staged_rows SET has_manual_correction = true, disposition = CASE WHEN validation_status = 'INCOMPLETE' THEN 'MANUAL_CORRECTION' ELSE disposition END, disposition_reason = NULL, updated_at = now() WHERE id = ?", stagedRowId);
        jdbc.update("UPDATE bas_import_batches SET workflow_status = 'UNDER_REVIEW' WHERE id = ? AND workflow_status IN ('DRAFT','VALIDATED')", batchId);
        audit.record("BAS_ROW_MANUAL_CORRECTION", actorEmployeeId, (Long) row.get("employee_id"),
                ((java.sql.Date) row.get("attendance_date")).toLocalDate(), "BAS_STAGED_ROW", String.valueOf(stagedRowId), type, request.reason());
    }

    /** A fully blank BAS row must capture IN and OUT together, so preparers never have to reopen the same correction modal. */
    @Transactional
    public void addBothMissingPunchCorrections(Long stagedRowId, BasBothPunchCorrectionRequest request, Long actorEmployeeId) {
        Map<String, Object> row = loadStagedRowForUpdate(stagedRowId);
        if (row.get("proposed_in_time") != null || row.get("proposed_out_time") != null) {
            throw new BusinessRuleViolationException("Both IN and OUT must be missing to correct them together");
        }
        LocalDate attendanceDate = row.get("attendance_date") == null ? null : ((java.sql.Date) row.get("attendance_date")).toLocalDate();
        requireCorrectionOnAttendanceDate(request.correctedInTime(), attendanceDate);
        requireCorrectionOnAttendanceDate(request.correctedOutTime(), attendanceDate);
        addCorrection(stagedRowId, new BasRowCorrectionRequest("ADD_MISSING_IN", request.correctedInTime(), request.reason()), actorEmployeeId);
        addCorrection(stagedRowId, new BasRowCorrectionRequest("ADD_MISSING_OUT", request.correctedOutTime(), request.reason()), actorEmployeeId);
    }

    /** A BAS staged row represents one employee-day; a correction may adjust its clock time but never move it to another date. */
    private void requireCorrectionOnAttendanceDate(LocalDateTime correctedValue, LocalDate attendanceDate) {
        if (attendanceDate == null || correctedValue == null || !attendanceDate.equals(correctedValue.toLocalDate())) {
            throw new BusinessRuleViolationException("Corrected punch time must be on the BAS attendance date " + attendanceDate);
        }
    }

    @Transactional
    public void setDisposition(Long stagedRowId, BasRowDispositionRequest request, Long actorEmployeeId) {
        Map<String, Object> row = loadStagedRowForUpdate(stagedRowId);
        if (!"INCOMPLETE".equals(row.get("validation_status"))) {
            throw new BusinessRuleViolationException("A disposition can only be set on an INCOMPLETE BAS row");
        }
        String disposition = request.disposition() == null ? "" : request.disposition().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PENDING_CLASSIFICATION", "EXCLUDED", "UNDECIDED").contains(disposition)) {
            throw new BusinessRuleViolationException("Disposition must be PENDING_CLASSIFICATION, EXCLUDED, or UNDECIDED");
        }
        boolean undo = "UNDECIDED".equals(disposition);
        if (Boolean.TRUE.equals(row.get("has_manual_correction"))) {
            throw new BusinessRuleViolationException("This row has a manual punch correction");
        }
        String previousDisposition = (String) row.get("disposition");
        if (!undo && previousDisposition != null) {
            throw new BusinessRuleViolationException("Undo the existing BAS decision before choosing another");
        }
        String reason = request.reason() == null ? null : request.reason().trim();
        if ("EXCLUDED".equals(disposition) && (reason == null || reason.isEmpty())) {
            throw new BusinessRuleViolationException("A reason is required to exclude a BAS row from this batch");
        }
        Long batchId = ((Number) row.get("batch_id")).longValue();
        requireWorkflowStatus(batchId, PRE_SUBMIT_STATUSES, "updated");
        if (undo && previousDisposition == null) return;
        jdbc.update("UPDATE bas_staged_rows SET has_manual_correction = false, disposition = ?, disposition_reason = ?, updated_at = now() WHERE id = ?", undo ? null : disposition, undo ? null : reason, stagedRowId);
        jdbc.update("UPDATE bas_import_batches SET workflow_status = 'UNDER_REVIEW' WHERE id = ? AND workflow_status IN ('DRAFT','VALIDATED')", batchId);
        audit.record(undo ? "BAS_ROW_DISPOSITION_UNDONE" : "BAS_ROW_DISPOSITION_SET", actorEmployeeId, (Long) row.get("employee_id"),
                ((java.sql.Date) row.get("attendance_date")).toLocalDate(), "BAS_STAGED_ROW", String.valueOf(stagedRowId),
                undo ? previousDisposition : disposition, undo ? (String) row.get("disposition_reason") : reason);
    }

    /** Bulk actions are deliberately limited to still-undecided incomplete rows. Each row keeps its own date and audit event. */
    @Transactional
    public Map<String, Object> bulkSetDisposition(BasBulkDispositionRequest request, Long actorEmployeeId) {
        String disposition = request.disposition() == null ? "" : request.disposition().trim().toUpperCase(Locale.ROOT);
        if (!"PENDING_CLASSIFICATION".equals(disposition)) throw new BusinessRuleViolationException("Bulk disposition supports PENDING_CLASSIFICATION only");
        List<Long> ids = distinctIds(request.rowIds()); int updated = 0; List<Map<String,Object>> skipped = new ArrayList<>();
        for (Long id : ids) {
            try { setDisposition(id, new BasRowDispositionRequest(disposition, request.reason()), actorEmployeeId); updated++; }
            catch (BusinessRuleViolationException ex) { skipped.add(Map.of("rowId", id, "reason", ex.getMessage())); }
        }
        audit.record("BAS_ROWS_BULK_PENDING_CLASSIFICATION", actorEmployeeId, null, null, "BAS_STAGED_ROWS", ids.toString(), disposition, "updated="+updated+", skipped="+skipped.size());
        return bulkResult(ids.size(), updated, skipped);
    }

    @Transactional
    public Map<String, Object> bulkAddMissingPunchCorrections(BasBulkCorrectionRequest request, Long actorEmployeeId) {
        if (request.correctedInTime() == null && request.correctedOutTime() == null) throw new BusinessRuleViolationException("Provide an IN time, OUT time, or both for the bulk correction");
        List<Long> ids = distinctIds(request.rowIds()); int updated = 0; List<Map<String,Object>> skipped = new ArrayList<>();
        for (Long id : ids) {
            try {
                Map<String,Object> row = loadStagedRowForUpdate(id);
                if (!"INCOMPLETE".equals(row.get("validation_status")) || row.get("disposition") != null) throw new BusinessRuleViolationException("Row is no longer an undecided incomplete BAS row");
                LocalDate day = ((java.sql.Date) row.get("attendance_date")).toLocalDate(); boolean changed = false;
                if (row.get("proposed_in_time") == null && request.correctedInTime() != null) { addCorrection(id, new BasRowCorrectionRequest("ADD_MISSING_IN", LocalDateTime.of(day, request.correctedInTime()), request.reason()), actorEmployeeId); changed = true; }
                if (row.get("proposed_out_time") == null && request.correctedOutTime() != null) { addCorrection(id, new BasRowCorrectionRequest("ADD_MISSING_OUT", LocalDateTime.of(day, request.correctedOutTime()), request.reason()), actorEmployeeId); changed = true; }
                if (!changed) throw new BusinessRuleViolationException("Selected correction does not fill a missing punch on this row");
                updated++;
            } catch (BusinessRuleViolationException ex) { skipped.add(Map.of("rowId", id, "reason", ex.getMessage())); }
        }
        audit.record("BAS_ROWS_BULK_MANUAL_CORRECTION", actorEmployeeId, null, null, "BAS_STAGED_ROWS", ids.toString(), "MANUAL_CORRECTION", "updated="+updated+", skipped="+skipped.size());
        return bulkResult(ids.size(), updated, skipped);
    }

    private List<Long> distinctIds(List<Long> rowIds) {
        if (rowIds == null || rowIds.isEmpty()) throw new BusinessRuleViolationException("Select at least one BAS row");
        return rowIds.stream().filter(Objects::nonNull).distinct().toList();
    }
    private Map<String,Object> bulkResult(int selected, int updated, List<Map<String,Object>> skipped) {
        return Map.of("selected", selected, "updated", updated, "skipped", skipped.size(), "skippedRows", skipped);
    }

    private Map<String, Object> loadStagedRowForUpdate(Long stagedRowId) {
        try {
            jdbc.queryForObject("SELECT b.id FROM bas_import_batches b JOIN bas_staged_rows r ON r.batch_id = b.id WHERE r.id = ? FOR UPDATE OF b",
                    Long.class, stagedRowId);
            return jdbc.queryForMap("SELECT * FROM bas_staged_rows WHERE id = ? FOR UPDATE", stagedRowId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such BAS staged row: " + stagedRowId);
        }
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // review listing / submission summary
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Map<String, Object>> review(Long batchId, String status, String search, LocalDate dateFrom, LocalDate dateTo,
                                             String region, String location, String deviceId) {
        StringBuilder sql = new StringBuilder("SELECT r.id, r.batch_id, b.original_filename, r.source_row_number, r.paycode, e.employee_code, e.full_name, "
                + "r.attendance_date, r.region, r.location, r.device_id, r.proposed_in_time, r.proposed_out_time, r.current_in_time, r.current_out_time, "
                + "r.validation_status, r.has_manual_correction, r.disposition, r.disposition_reason, r.diff_reason, r.detail, r.created_at, r.updated_at, "
                + "approved_leave.id AS leave_application_id, approved_leave.code AS leave_type_code, approved_leave.name AS leave_type_name, approved_leave.leave_session, "
                + "(approved_leave.id IS NOT NULL) AS has_approved_leave "
                + "FROM bas_staged_rows r JOIN bas_import_batches b ON b.id = r.batch_id LEFT JOIN employees e ON e.id = r.employee_id "
                + "LEFT JOIN LATERAL (SELECT la.id, lt.code, lt.name, la.leave_session FROM leave_applications la JOIN leave_types lt ON lt.id = la.leave_type_id "
                + "WHERE la.employee_id = r.employee_id AND la.status = 'APPROVED' AND la.deleted_at IS NULL "
                + "AND la.start_date <= r.attendance_date AND la.end_date >= r.attendance_date ORDER BY la.id DESC LIMIT 1) approved_leave ON TRUE WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (batchId != null) { sql.append(" AND r.batch_id = ?"); args.add(batchId); }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            if ("MANUAL_CORRECTION".equalsIgnoreCase(status)) {
                sql.append(" AND r.has_manual_correction = true");
            } else {
                sql.append(" AND r.validation_status = ?");
                args.add(status.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (search != null && !search.isBlank()) {
            sql.append(" AND (r.paycode ILIKE ? OR e.employee_code ILIKE ? OR e.full_name ILIKE ?)");
            String like = "%" + search.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        if (dateFrom != null) { sql.append(" AND r.attendance_date >= ?"); args.add(java.sql.Date.valueOf(dateFrom)); }
        if (dateTo != null) { sql.append(" AND r.attendance_date <= ?"); args.add(java.sql.Date.valueOf(dateTo)); }
        if (region != null && !region.isBlank()) { sql.append(" AND r.region = ?"); args.add(region.trim()); }
        if (location != null && !location.isBlank()) { sql.append(" AND r.location = ?"); args.add(location.trim()); }
        if (deviceId != null && !deviceId.isBlank()) { sql.append(" AND r.device_id = ?"); args.add(deviceId.trim()); }
        // The reconciliation workbench supports a deliberate select-all action for incomplete rows.
        // Keep a practical safety cap while allowing a normal monthly device upload (for example 1,148 rows) to be reviewed as one set.
        sql.append(" ORDER BY r.attendance_date DESC NULLS LAST, r.id DESC LIMIT 5000");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> reviewSummary(Long batchId) {
        return jdbc.queryForMap("SELECT "
                + "COUNT(*) FILTER (WHERE validation_status='VALID') AS new_punches, "
                + "COUNT(*) FILTER (WHERE validation_status='CONFLICT') AS replacement_candidates, "
                + "COUNT(*) FILTER (WHERE validation_status='DUPLICATE') AS duplicates_ignored, "
                + "COUNT(*) FILTER (WHERE validation_status='UNMATCHED') AS unmatched_rows, "
                + "COUNT(*) FILTER (WHERE validation_status='INCOMPLETE') AS incomplete_total, "
                + "COUNT(*) FILTER (WHERE validation_status='INCOMPLETE' AND disposition='MANUAL_CORRECTION') AS incomplete_manual_correction, "
                + "COUNT(*) FILTER (WHERE validation_status='INCOMPLETE' AND disposition='PENDING_CLASSIFICATION') AS incomplete_pending_classification, "
                + "COUNT(*) FILTER (WHERE validation_status='INCOMPLETE' AND disposition='EXCLUDED') AS incomplete_excluded, "
                + "COUNT(*) FILTER (WHERE validation_status='INCOMPLETE' AND disposition IS NULL) AS incomplete_undecided, "
                + "COUNT(*) FILTER (WHERE has_manual_correction) AS manual_corrections, "
                + "COUNT(DISTINCT employee_id) FILTER (WHERE validation_status IN ('VALID','CONFLICT','INCOMPLETE')) AS affected_employees, "
                + "COUNT(DISTINCT attendance_date) FILTER (WHERE validation_status IN ('VALID','CONFLICT','INCOMPLETE')) AS affected_days "
                + "FROM bas_staged_rows WHERE batch_id = ?", batchId);
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // lifecycle: submit / approve / reject / cancel / apply / rollback
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public Map<String, Object> submit(Long batchId, boolean acknowledged, Long actorEmployeeId) {
        // Serialise the review refresh and submit transition for this batch. A submit always
        // performs its own final revalidation, so a concurrent browser refresh is unnecessary.
        lockWorkflowBatch(batchId);
        requireWorkflowStatus(batchId, PRE_SUBMIT_STATUSES, "submitted");
        try {
            revalidateInternal(batchId);
        } catch (DataIntegrityViolationException ex) {
            throw explainBasRevalidationIntegrityFailure(ex);
        }
        Map<String, Object> summary = reviewSummary(batchId);
        long undecided = ((Number) summary.get("incomplete_undecided")).longValue();
        if (undecided > 0) {
            throw new BusinessRuleViolationException("BAS_INCOMPLETE_ROWS_UNDECIDED: " + undecided
                    + " incomplete row(s) still need a disposition (manual correction, pending classification, or excluded) before this batch can be submitted");
        }
        if (!acknowledged) {
            throw new BusinessRuleViolationException("Acknowledge the review summary before submitting this batch");
        }
        LocalDate[] range = batchDateRange(batchId);
        if (range[0] != null && hasFinalisedAttendanceInRange(range[0], range[1])) {
            throw new BusinessRuleViolationException("BAS_SUBMIT_BLOCKED_FINALISED_ATTENDANCE: reopen the affected payroll attendance period through its maker-checker workflow first");
        }
        jdbc.update("UPDATE bas_import_batches SET workflow_status = 'SUBMITTED', submitted_by_employee_id = ?, submitted_at = now(), submission_acknowledged = true WHERE id = ?",
                actorEmployeeId, batchId);
        audit.record("BAS_BATCH_SUBMITTED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "SUBMITTED", summarize(summary));
        return summary;
    }

    /**
     * A new terminal review status must exist in the database before the code which
     * produces it is deployed.  Without this translation PostgreSQL's check constraint
     * is exposed to HR as the unrelated generic "record conflict" response.
     */
    private BusinessRuleViolationException explainBasRevalidationIntegrityFailure(DataIntegrityViolationException ex) {
        String cause = String.valueOf(NestedExceptionUtils.getMostSpecificCause(ex).getMessage());
        if (cause.contains("ck_bas_staged_row_validation_status")) {
            return new BusinessRuleViolationException("BAS_SCHEMA_MIGRATION_REQUIRED: the protected-attendance review update is not installed. Apply database migration V278 and restart the backend, then refresh this batch. No punches or leave records were changed.");
        }
        return new BusinessRuleViolationException("BAS_REVIEW_SAVE_FAILED: review could not be saved. No punches or leave records were changed. "
                + "Please contact HRMS support with batch reference and time of this attempt.");
    }

    /** Self-approval by the same HR_ADMIN who prepared the batch is explicitly permitted - this is an ordinary HR_ADMIN action, not a maker-checker workflow. */
    @Transactional
    public void approve(Long batchId, Long actorEmployeeId) {
        int updated = jdbc.update("UPDATE bas_import_batches SET workflow_status = 'APPROVED', approved_by_employee_id = ?, approved_at = now() WHERE id = ? AND workflow_status = 'SUBMITTED'",
                actorEmployeeId, batchId);
        if (updated == 0) throw new BusinessRuleViolationException("BAS batch " + batchId + " is not awaiting approval");
        audit.record("BAS_BATCH_APPROVED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "APPROVED", "Self-approval is permitted for HR_ADMIN");
    }

    @Transactional
    public void reject(Long batchId, String reason, Long actorEmployeeId) {
        if (reason == null || reason.isBlank()) throw new BusinessRuleViolationException("A reason is required to reject a BAS import batch");
        int updated = jdbc.update("UPDATE bas_import_batches SET workflow_status = 'REJECTED', rejected_by_employee_id = ?, rejected_at = now(), rejection_reason = ? WHERE id = ? AND workflow_status = 'SUBMITTED'",
                actorEmployeeId, reason.trim(), batchId);
        if (updated == 0) throw new BusinessRuleViolationException("BAS batch " + batchId + " is not awaiting approval");
        audit.record("BAS_BATCH_REJECTED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "REJECTED", reason);
    }

    /** The batch's own preparer, or anyone holding BAS_IMPORT_APPROVE, may cancel it before it is applied. */
    @Transactional
    public void cancel(Long batchId, String reason, Long actorEmployeeId, boolean callerMayOverride) {
        Map<String, Object> batch;
        try {
            batch = jdbc.queryForMap("SELECT workflow_status, imported_by_employee_id FROM bas_import_batches WHERE id = ?", batchId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such BAS import batch: " + batchId);
        }
        String status = (String) batch.get("workflow_status");
        if (!CANCELLABLE_STATUSES.contains(status)) throw new BusinessRuleViolationException("BAS batch " + batchId + " cannot be cancelled from status " + status);
        Long preparerId = batch.get("imported_by_employee_id") == null ? null : ((Number) batch.get("imported_by_employee_id")).longValue();
        if (!callerMayOverride && (preparerId == null || !preparerId.equals(actorEmployeeId))) {
            throw new AccessDeniedException("Only the batch's own preparer, or someone who may approve BAS imports, can cancel it");
        }
        jdbc.update("UPDATE bas_import_batches SET workflow_status = 'CANCELLED', cancelled_by_employee_id = ?, cancelled_at = now() WHERE id = ?", actorEmployeeId, batchId);
        audit.record("BAS_BATCH_CANCELLED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "CANCELLED", reason);
    }

    /** Wraps {@link #applyInternal} so a transaction rollback (any exception) still leaves a visible FAILED marker + audit trail,
     * mirroring how {@link #runImportJob}'s own catch block marks the parse job FAILED. */
    public void apply(Long batchId, Long actorEmployeeId) {
        try {
            applyInternal(batchId, actorEmployeeId);
        } catch (BusinessRuleViolationException e) {
            // A lifecycle refusal (such as a stale browser apply) is not a processing failure.
            // Preserve the real workflow status instead of incorrectly marking the batch FAILED.
            throw e;
        } catch (RuntimeException e) {
            jdbc.update("UPDATE bas_import_batches SET workflow_status = 'FAILED', error_message = ? WHERE id = ?",
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().substring(0, Math.min(1000, e.getMessage().length())), batchId);
            audit.record("BAS_BATCH_APPLY_FAILED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "FAILED", e.getMessage());
            throw e;
        }
    }

    /** Atomic over the whole batch - Postgres aborts the whole transaction on the first error, which is exactly the desired
     * "if apply fails, active attendance must remain unchanged" behaviour here (unlike the additive original import job). */
    @Transactional
    void applyInternal(Long batchId, Long actorEmployeeId) {
        Map<String, Object> batch = jdbc.queryForMap("SELECT workflow_status FROM bas_import_batches WHERE id = ? FOR UPDATE", batchId);
        if (!"APPROVED".equals(batch.get("workflow_status"))) throw new BusinessRuleViolationException("BAS batch " + batchId + " is not approved");
        LocalDate[] range = batchDateRange(batchId);
        if (range[0] != null && hasFinalisedAttendanceInRange(range[0], range[1])) {
            throw new BusinessRuleViolationException("BAS_APPLY_BLOCKED_FINALISED_ATTENDANCE: reopen the affected payroll attendance period through its maker-checker workflow first");
        }

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM bas_staged_rows WHERE batch_id = ?", batchId);
        Set<EmployeeDay> recheck = new LinkedHashSet<>();
        int imported = 0, pending = 0, skipped = 0, reconciled = 0;
        for (Map<String, Object> row : rows) {
            String status = (String) row.get("validation_status");
            Long employeeId = row.get("employee_id") == null ? null : ((Number) row.get("employee_id")).longValue();
            LocalDate date = row.get("attendance_date") == null ? null : ((java.sql.Date) row.get("attendance_date")).toLocalDate();
            Employee employee = employeeId == null ? null : employees.findById(employeeId).orElseThrow(() -> new BusinessRuleViolationException("Employee no longer exists"));

            switch (status) {
                case "VALID" -> {
                    imported += applyPunchRow(batchId, row, employee, date, actorEmployeeId);
                    recheck.add(new EmployeeDay(employee, date));
                }
                case "CONFLICT" -> {
                    supersedeExistingEvidence(batchId, employeeId, date);
                    imported += applyPunchRow(batchId, row, employee, date, actorEmployeeId);
                    recheck.add(new EmployeeDay(employee, date));
                }
                case "INCOMPLETE" -> {
                    String disposition = (String) row.get("disposition");
                    if (disposition == null) throw new IllegalStateException("BAS staged row " + row.get("id") + " reached apply with no disposition - submit() should have blocked this");
                    switch (disposition) {
                        case "MANUAL_CORRECTION" -> {
                            imported += applyPunchRow(batchId, row, employee, date, actorEmployeeId);
                            recheck.add(new EmployeeDay(employee, date));
                        }
                        case "PENDING_CLASSIFICATION" -> {
                            insertPendingClassification(batchId, row, employeeId, date);
                            pending++;
                        }
                        case "EXCLUDED" -> {
                            insertSkippedLedger(batchId, row, "Excluded by preparer: " + row.get("disposition_reason"));
                            skipped++;
                        }
                        default -> throw new IllegalStateException("BAS staged row " + row.get("id") + " has unknown disposition " + disposition);
                    }
                }
                default -> { // DUPLICATE, UNMATCHED, SKIPPED_NON_WORKING
                    String detail = row.get("detail") != null ? (String) row.get("detail") : (String) row.get("diff_reason");
                    insertSkippedLedger(batchId, row, detail);
                    skipped++;
                }
            }
            // A later file can legitimately supply the IN/OUT pair that was absent from an
            // earlier BAS extract.  Once this batch has a complete active pair, close only
            // the older blank-date ledger rows for that exact employee-date; never infer a
            // resolution for a date without actual evidence.
            if (employeeId != null && date != null && Set.of("VALID", "CONFLICT", "DUPLICATE").contains(status)) {
                reconciled += reconcileEarlierPendingRows(batchId, employeeId, date, actorEmployeeId);
            }
        }

        jdbc.update("UPDATE bas_import_batches SET workflow_status = 'APPLIED', applied_at = now(), punches_imported = ?, pending_dates = ?, skipped_rows = ? WHERE id = ?",
                imported, pending, skipped, batchId);
        audit.record("BAS_BATCH_APPLIED", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "APPLIED",
                imported + " imported, " + pending + " pending classification, " + reconciled + " earlier pending row(s) reconciled, " + skipped + " skipped across " + recheck.size() + " employee-day(s)");
        scheduleRecalculation(recheck, "BAS_APPLY");
    }

    /** Resolves only older blank BAS rows once a complete active IN/OUT pair exists for their identical employee-date. */
    private int reconcileEarlierPendingRows(Long laterBatchId, Long employeeId, LocalDate date, Long actorEmployeeId) {
        Boolean completeEvidence = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM mobile_punches p WHERE p.employee_id = ? AND p.attendance_date = ? "
                        + "AND p.review_status <> 'REJECTED' GROUP BY p.employee_id, p.attendance_date "
                        + "HAVING COUNT(*) FILTER (WHERE p.punch_type = 'IN') > 0 AND COUNT(*) FILTER (WHERE p.punch_type = 'OUT') > 0)",
                Boolean.class, employeeId, java.sql.Date.valueOf(date));
        if (!Boolean.TRUE.equals(completeEvidence)) return 0;
        List<Long> pendingIds = jdbc.query("SELECT id FROM bas_import_rows WHERE employee_id = ? AND attendance_date = ? "
                        + "AND status = 'PENDING_CLASSIFICATION' AND batch_id <> ? FOR UPDATE",
                (rs, rowNum) -> rs.getLong(1), employeeId, java.sql.Date.valueOf(date), laterBatchId);
        for (Long pendingId : pendingIds) {
            jdbc.update("UPDATE bas_import_rows SET status = 'RESOLVED', resolution_type = 'LATER_BAS_EVIDENCE', resolution_reference_id = ?, "
                            + "resolution_remarks = ?, resolved_by_employee_id = ?, resolved_at = now(), "
                            + "detail = ? WHERE id = ? AND status = 'PENDING_CLASSIFICATION'",
                    laterBatchId, "Automatically reconciled after complete IN/OUT evidence arrived in BAS batch " + laterBatchId,
                    actorEmployeeId, "Resolved by later BAS evidence from batch " + laterBatchId, pendingId);
            audit.record("BAS_PENDING_RECONCILED_BY_LATER_EVIDENCE", actorEmployeeId, employeeId, date,
                    "BAS_IMPORT_ROW", String.valueOf(pendingId), "LATER_BAS_EVIDENCE", "Later BAS batch " + laterBatchId + " supplied a complete active IN/OUT pair");
        }
        return pendingIds.size();
    }

    /** @return how many MobilePunch rows this staged row actually produced (0-2) - what punches_imported counts. */
    private int applyPunchRow(Long batchId, Map<String, Object> row, Employee employee, LocalDate date, Long actorEmployeeId) {
        DailyAttendance existingDecision = dailyAttendance.findByEmployeeIdAndAttendanceDate(employee.getId(), date).orElse(null);
        boolean protectedDecision = existingDecision != null && ("HR_OFFICIAL_DUTY".equals(existingDecision.getResultSource()) || existingDecision.getFinalisedVersion() != null
                || hasApprovedFullDayLeave(employee.getId(), date) || existingDecision.getTourRequest() != null || existingDecision.isRegularized());
        if (protectedDecision) {
            throw new BusinessRuleViolationException("BAS_APPLY_BLOCKED_PROTECTED_DECISION: " + employee.getEmployeeCode() + " on " + date
                    + " is protected by a finalised, full-day leave, tour, or regularised decision - exclude this row and retry");
        }
        Instant proposedIn = toInstant(row.get("proposed_in_time"));
        Instant proposedOut = toInstant(row.get("proposed_out_time"));
        if (Boolean.TRUE.equals(row.get("has_manual_correction"))) {
            List<Map<String, Object>> corrections = jdbc.queryForList(
                    "SELECT correction_type, corrected_value FROM bas_row_corrections WHERE staged_row_id = ? ORDER BY created_at DESC", row.get("id"));
            for (Map<String, Object> c : corrections) {
                Instant value = toInstant(c.get("corrected_value"));
                if ("ADD_MISSING_IN".equals(c.get("correction_type")) && proposedIn == null) proposedIn = value;
                if ("ADD_MISSING_OUT".equals(c.get("correction_type")) && proposedOut == null) proposedOut = value;
                if ("OVERRIDE_IN".equals(c.get("correction_type"))) proposedIn = value;
                if ("OVERRIDE_OUT".equals(c.get("correction_type"))) proposedOut = value;
            }
        }
        int count = 0;
        if (proposedIn != null) { insertAppliedPunch(batchId, employee, date, proposedIn, PunchType.IN, actorEmployeeId, row); count++; }
        if (proposedOut != null) { insertAppliedPunch(batchId, employee, date, proposedOut, PunchType.OUT, actorEmployeeId, row); count++; }
        return count;
    }

    private void insertAppliedPunch(Long batchId, Employee employee, LocalDate date, Instant at, PunchType type, Long actorEmployeeId, Map<String, Object> row) {
        MobilePunch punch = new MobilePunch(employee, at, type, BAS_COORDINATE, BAS_COORDINATE, true, ReviewStatus.VALID);
        punch.setAttendanceDate(date);
        // Scoped to this batch (not just employee/type/time, unlike the general stableKey()) so a re-import whose corrected
        // punch coincidentally shares a time with older - even REJECTED, still constraint-occupying - evidence never collides
        // with uq_mobile_punches_client_uuid.
        punch.setClientUuid(UUID.nameUUIDFromBytes(("BAS-APPLY|" + batchId + "|" + employee.getId() + "|" + type + "|" + at).getBytes(StandardCharsets.UTF_8)));
        punch.setClientCapturedAt(at);
        punch.setServerReceivedAt(Instant.now());
        punch.setSource("BAS_IMPORT");
        punch.setDeviceId("BAS-EXCEL");
        punch.setVerificationResult("NOT_PERFORMED");
        MobilePunch saved = punches.saveAndFlush(punch);
        jdbc.update("UPDATE mobile_punches SET bas_import_batch_id = ? WHERE id = ?", batchId, saved.getId());
        jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, in_time, out_time, status, detail) "
                        + "VALUES (?,?,?,?,?,?,?,'IMPORTED',?)",
                batchId, row.get("source_row_number"), row.get("paycode"), employee.getId(), java.sql.Date.valueOf(date),
                type == PunchType.IN ? java.sql.Timestamp.from(at) : null, type == PunchType.OUT ? java.sql.Timestamp.from(at) : null,
                "BAS punch applied from batch " + batchId);
        audit.record("BAS_PUNCH_APPLIED", actorEmployeeId, employee.getId(), date, "MOBILE_PUNCH", String.valueOf(saved.getId()), "APPLIED", "BAS batch " + batchId + " " + type);
    }

    private void supersedeExistingEvidence(Long batchId, Long employeeId, LocalDate date) {
        jdbc.update("UPDATE mobile_punches SET review_status = 'REJECTED', rejection_code = 'BAS_REIMPORT_SUPERSEDED', superseded_by_batch_id = ? "
                + "WHERE employee_id = ? AND attendance_date = ? AND review_status <> 'REJECTED'", batchId, employeeId, date);
    }

    private void insertPendingClassification(Long batchId, Map<String, Object> row, Long employeeId, LocalDate date) {
        jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, status, detail) VALUES (?,?,?,?,?,'PENDING_CLASSIFICATION',?)",
                batchId, row.get("source_row_number"), row.get("paycode"), employeeId, java.sql.Date.valueOf(date), "No IN/OUT punch supplied by BAS - routed to pending classification at apply");
        audit.record("BAS_DATE_PENDING_CLASSIFICATION", null, employeeId, date, "BAS_IMPORT_ROW", null, "PENDING_CLASSIFICATION", "Routed from batch " + batchId + " at apply");
    }

    private void insertSkippedLedger(Long batchId, Map<String, Object> row, String detail) {
        jdbc.update("INSERT INTO bas_import_rows(batch_id, source_row_number, paycode, employee_id, attendance_date, status, detail) VALUES (?,?,?,?,?,'SKIPPED',?)",
                batchId, row.get("source_row_number"), row.get("paycode"), row.get("employee_id"), row.get("attendance_date"), detail);
    }

    /** Never un-rejects the superseded rows (the immutability trigger has no backward transition) - instead inserts a fresh clone
     * of each one's historical evidence as new, active evidence, and rejects the rows this batch itself created. */
    @Transactional
    public void rollback(Long batchId, String reason, String confirmation, Long actorEmployeeId) {
        if (reason == null || reason.isBlank()) throw new BusinessRuleViolationException("A reason is required to roll back a BAS import batch");
        if (!"ROLLBACK BAS APPLY".equals(confirmation == null ? null : confirmation.trim())) {
            throw new BusinessRuleViolationException("Type ROLLBACK BAS APPLY to confirm this controlled action");
        }
        Map<String, Object> batch = jdbc.queryForMap("SELECT workflow_status FROM bas_import_batches WHERE id = ? FOR UPDATE", batchId);
        if (!"APPLIED".equals(batch.get("workflow_status"))) throw new BusinessRuleViolationException("BAS batch " + batchId + " is not applied");

        LocalDate[] range = batchDateRange(batchId);
        if (range[0] != null && hasFinalisedAttendanceInRange(range[0], range[1])) {
            throw new BusinessRuleViolationException("BAS_ROLLBACK_BLOCKED_FINALISED_ATTENDANCE: reopen the affected payroll attendance period through its maker-checker workflow first");
        }

        List<Map<String, Object>> created = jdbc.queryForList(
                "SELECT id, employee_id, attendance_date FROM mobile_punches WHERE bas_import_batch_id = ? AND review_status <> 'REJECTED'", batchId);
        List<Map<String, Object>> superseded = jdbc.queryForList("SELECT * FROM mobile_punches WHERE superseded_by_batch_id = ?", batchId);

        jdbc.update("UPDATE mobile_punches SET review_status = 'REJECTED', rejection_code = 'BAS_APPLY_ROLLED_BACK' WHERE bas_import_batch_id = ? AND review_status <> 'REJECTED'", batchId);

        Set<EmployeeDay> recheck = new LinkedHashSet<>();
        for (Map<String, Object> old : superseded) {
            Employee employee = employees.findById(((Number) old.get("employee_id")).longValue()).orElse(null);
            if (employee == null) continue;
            LocalDate date = ((java.sql.Date) old.get("attendance_date")).toLocalDate();
            MobilePunch clone = new MobilePunch(employee, ((java.sql.Timestamp) old.get("punch_time")).toInstant(), PunchType.valueOf((String) old.get("punch_type")),
                    (BigDecimal) old.get("latitude"), (BigDecimal) old.get("longitude"), (boolean) old.get("is_within_geofence"), ReviewStatus.VALID);
            clone.setAttendanceDate(date);
            clone.setClientUuid(UUID.randomUUID()); // the original client_uuid stays with the (still-REJECTED) superseded row
            clone.setClientCapturedAt(old.get("client_captured_at") == null ? null : ((java.sql.Timestamp) old.get("client_captured_at")).toInstant());
            clone.setServerReceivedAt(Instant.now());
            clone.setSource((String) old.get("source"));
            clone.setDeviceId((String) old.get("device_id"));
            clone.setVerificationResult((String) old.get("verification_result"));
            MobilePunch saved = punches.saveAndFlush(clone);
            audit.record("BAS_ROLLBACK_RESTORED", actorEmployeeId, employee.getId(), date, "MOBILE_PUNCH", String.valueOf(saved.getId()), "RESTORED",
                    "Restored evidence originally from punch id " + old.get("id") + ", superseded by batch " + batchId);
            recheck.add(new EmployeeDay(employee, date));
        }
        for (Map<String, Object> c : created) {
            Employee employee = employees.findById(((Number) c.get("employee_id")).longValue()).orElse(null);
            if (employee != null) recheck.add(new EmployeeDay(employee, ((java.sql.Date) c.get("attendance_date")).toLocalDate()));
        }

        jdbc.update("UPDATE bas_import_batches SET workflow_status = 'ROLLED_BACK', rolled_back_by_employee_id = ?, rolled_back_at = now(), rollback_reason = ? WHERE id = ?",
                actorEmployeeId, reason.trim(), batchId);
        audit.record("BAS_BATCH_ROLLED_BACK", actorEmployeeId, null, null, "BAS_IMPORT_BATCH", String.valueOf(batchId), "ROLLED_BACK",
                reason + " (" + created.size() + " applied punch(es) rejected, " + superseded.size() + " prior punch(es) restored)");
        scheduleRecalculation(recheck, "BAS_ROLLBACK");
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // standalone manual punch (recorded before any BAS import exists for the day - not tied to a staged/pending row) - unchanged behaviour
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

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // pending-date resolution (post-apply blank-day classification queue) - unchanged behaviour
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
            remarks = officialDuty.validateAndDescribe(employeeId, date, actorEmployeeId, remarks, request.approvalReference());
            if (!leaveApplications.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                    employeeId, LeaveApplicationStatus.APPROVED, date, date).isEmpty()
                    || !leaveApplications.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                    employeeId, LeaveApplicationStatus.PENDING_APPROVAL, date, date).isEmpty()) {
                throw new BusinessRuleViolationException("Resolve the conflicting leave application before recording full-day official duty");
            }
            referenceId = null; // The BAS row itself is the HR official-duty record, not a tour ID.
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
        if (type.equals("OFFICIAL_DUTY")) {
            // Same transaction: never resolve the queue without persisting the attendance consequence.
            aggregation.evaluateRecordedOfficialDuty(employeeId, date);
            String recordedRemarks = remarks;
            recordAfterCommit(() -> audit.record("BAS_PENDING_RESOLVED", actorEmployeeId, employeeId, date, "BAS_IMPORT_ROW", String.valueOf(rowId), type, recordedRemarks));
        } else {
            audit.record("BAS_PENDING_RESOLVED", actorEmployeeId, employeeId, date, "BAS_IMPORT_ROW", String.valueOf(rowId), type, remarks);
            scheduleRecalculation(Set.of(new EmployeeDay(employee, date)), "BAS_RESOLUTION_" + type);
        }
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
        // Audit only after the enclosing punch transaction commits.  AttendanceAuditService deliberately
        // uses REQUIRES_NEW, so recording here would otherwise leave a misleading "recorded" audit row
        // if a later database constraint rolls the punch back.
        recordAfterCommit(() -> audit.record("BAS_MANUAL_PUNCH", actorEmployeeId, employee.getId(), date, "MOBILE_PUNCH", String.valueOf(saved.getId()), "RECORDED",
                remarks == null ? "Manual BAS entry" : remarks));
        return saved.getId();
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // reads
    // ------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Map<String, Object>> batches() {
        return jdbc.queryForList("SELECT b.id, b.original_filename, b.imported_at, COALESCE(e.employee_code, b.imported_by_name, 'SYSTEM') AS importer, b.rows_read, "
                + "b.total_rows, b.processed_rows, b.punches_imported, b.pending_dates, b.skipped_rows, b.status, b.phase, b.error_message, "
                + "b.workflow_status, b.is_reimport, b.source_file_hash, b.submitted_at, b.approved_at, b.applied_at, b.rejected_at, b.cancelled_at, b.rolled_back_at "
                + "FROM bas_import_batches b LEFT JOIN employees e ON e.id = b.imported_by_employee_id "
                + "WHERE b.history_hidden = FALSE ORDER BY b.imported_at DESC, b.id DESC");
    }

    @Transactional(readOnly = true)
    public Map<String, Object> progress(Long batchId) {
        Map<String, Object> b;
        try {
            b = jdbc.queryForMap("SELECT id, original_filename, status, phase, total_rows, processed_rows, punches_imported, pending_dates, skipped_rows, error_message, workflow_status "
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

    /** General row listing behind both the pending-date queue (status=PENDING_CLASSIFICATION) and a batch's expandable post-apply row history. */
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

    private void recordAfterCommit(Runnable auditWrite) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            auditWrite.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { auditWrite.run(); }
        });
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // shared lifecycle/validation helpers
    // ------------------------------------------------------------------------------------------------------------------------------------------

    private void requireWorkflowStatus(Long batchId, Set<String> allowed, String actionPastTense) {
        Map<String, Object> batch;
        try {
            batch = jdbc.queryForMap("SELECT workflow_status FROM bas_import_batches WHERE id = ?", batchId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such BAS import batch: " + batchId);
        }
        String status = (String) batch.get("workflow_status");
        if (!allowed.contains(status)) {
            throw new BusinessRuleViolationException("BAS batch " + batchId + " cannot be " + actionPastTense + " from status " + status);
        }
    }

    private void lockWorkflowBatch(Long batchId) {
        try {
            jdbc.queryForObject("SELECT id FROM bas_import_batches WHERE id = ? FOR UPDATE", Long.class, batchId);
        } catch (EmptyResultDataAccessException e) {
            throw new BusinessRuleViolationException("No such BAS import batch: " + batchId);
        }
    }

    private LocalDate[] batchDateRange(Long batchId) {
        Map<String, Object> range = jdbc.queryForMap(
                "SELECT MIN(attendance_date) AS min_date, MAX(attendance_date) AS max_date FROM bas_staged_rows WHERE batch_id = ? AND attendance_date IS NOT NULL", batchId);
        java.sql.Date min = (java.sql.Date) range.get("min_date");
        java.sql.Date max = (java.sql.Date) range.get("max_date");
        return new LocalDate[]{min == null ? null : min.toLocalDate(), max == null ? null : max.toLocalDate()};
    }

    private boolean hasFinalisedAttendanceInRange(LocalDate from, LocalDate to) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM daily_attendance WHERE attendance_date BETWEEN ? AND ? AND finalised_version IS NOT NULL",
                Integer.class, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
        return count != null && count > 0;
    }

    private static String summarize(Map<String, Object> summary) {
        return "new=" + summary.get("new_punches") + " replacement=" + summary.get("replacement_candidates") + " duplicate=" + summary.get("duplicates_ignored")
                + " unmatched=" + summary.get("unmatched_rows") + " incomplete=" + summary.get("incomplete_total")
                + " (manual=" + summary.get("incomplete_manual_correction") + " pending=" + summary.get("incomplete_pending_classification")
                + " excluded=" + summary.get("incomplete_excluded") + ") affected=" + summary.get("affected_employees") + "emp/" + summary.get("affected_days") + "day";
    }

    private static Instant toInstant(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant();
        if (value instanceof Instant instant) return instant;
        throw new IllegalStateException("Unexpected timestamp value type: " + value.getClass());
    }

    private static java.sql.Timestamp toTimestamp(Instant instant) {
        return instant == null ? null : java.sql.Timestamp.from(instant);
    }

    private static String sha256Hex(MultipartFile file) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(file.getBytes());
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        } catch (IOException e) {
            throw new BusinessRuleViolationException("Could not read the uploaded file: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------------------------------------------------------------------------------
    // region/location (denormalized onto bas_staged_rows for filtering) - minimal duplicate of resolveEmployeeState's own logic, same rationale
    // as that method's javadoc: a small, stable lookup is not worth a cross-service dependency into the authoritative attendance pipeline.
    // ------------------------------------------------------------------------------------------------------------------------------------------

    private record OrgContext(String region, String location) { }

    private OrgContext resolveOrgContext(Employee employee) {
        DepartmentalPurchaseCentre dpc = employee.getDepartmentalPurchaseCentre();
        if (dpc != null) return new OrgContext(dpc.getState(), dpc.getName());
        RegionalOffice ro = employee.getRegionalOffice();
        if (ro != null) return new OrgContext(ro.getState(), ro.getName());
        return new OrgContext(HO_STATE, "Head Office");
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
    // workbook parsing - a malformed row is recorded and skipped, never aborts the whole file - UNCHANGED from the pre-review-gate version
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
