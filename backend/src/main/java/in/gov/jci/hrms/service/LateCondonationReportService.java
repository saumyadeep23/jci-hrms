package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TabularReportResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static in.gov.jci.hrms.entity.LateCondonationRecord.Status.*;

/**
 * Read side of the monthly cycle: state-driven action list, the BACKEND-computed compilation summary (never totalled in the browser), the case list, and the
 * Monthly Late Attendance & Condonation Register (JSON + the existing XLSX / PDF export engines).
 */
@Service
@Transactional(readOnly = true)
public class LateCondonationReportService {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"));
    public static final String ORGANISATION = "The Jute Corporation of India Limited";
    public static final String REGISTER_TITLE = "Monthly Late Attendance & Condonation Register";

    public record CycleView(Long id, String payrollLabel, int payrollYear, int payrollMonth, LocalDate periodStart, LocalDate periodEnd, String periodLabel, String status,
                            String returnReason, String openedBy, String submittedBy, Instant submittedAt, String reviewedBy, Instant reviewedAt, Instant forwardedAt,
                            Instant decisionCompletedAt, Instant compiledAt, Instant postedAt, Instant closedAt, List<String> actions, int cases, int employees) { }
    public record GroupRow(String key, int cases, int approved, int retained, int returned, int pending) { }
    public record Summary(int totalRecords, int employeesAffected, int authorityBatches, int authorityBatchesCompleted, int authorityBatchesPending,
                          int prepared, int pendingDecision, int approvedForCondonation, int penaltyRetained, int returnedForClarification, int posted, int notPostedAlreadyReversed,
                          BigDecimal grossDeductionDays, BigDecimal approvedDays, BigDecimal restoredDays, boolean payrollBlockingPolicyIntroduced,
                          List<GroupRow> byAuthority, List<GroupRow> byDepartment, List<GroupRow> byRegion) { }
    public record RecordRow(Long recordId, String employeeCode, String employeeName, String designation, String department, String posting, String region, LocalDate attendanceDate,
                            int lateInstance, String leaveHead, BigDecimal penaltyDays, Long penaltyLedgerRef, String preparationRemarks, boolean preparationFlagged, String status,
                            String authority, String authorityType, String decisionRemark, String decidedBy, Instant decidedAt, String clarificationResponse, Long reversalLedgerRef,
                            boolean requiresPayrollCorrection) { }
    public record Register(String organisation, String title, String periodLabel, Instant generatedAt, String cycleStatus, Summary summary, List<Map<String, Object>> rows) { }

    private final LateCondonationCycleRepository cycles;
    private final LateCondonationBatchRepository batches;
    private final LateCondonationRecordRepository records;
    private final EmployeeRepository employees;
    private final LeaveLedgerEntryRepository ledger;
    private final XlsxExportService xlsx;
    private final PdfExportService pdf;
    private final LateCondonationAudit audit;

    public LateCondonationReportService(LateCondonationCycleRepository cycles, LateCondonationBatchRepository batches, LateCondonationRecordRepository records, EmployeeRepository employees,
            LeaveLedgerEntryRepository ledger, XlsxExportService xlsx, PdfExportService pdf, LateCondonationAudit audit) {
        this.cycles = cycles; this.batches = batches; this.records = records; this.employees = employees; this.ledger = ledger; this.xlsx = xlsx; this.pdf = pdf; this.audit = audit;
    }

    public static String periodLabel(LocalDate s, LocalDate e) { return DAY.format(s) + " to " + DAY.format(e); }

    public List<CycleView> cycleList(Long callerId, Set<String> held) {
        return cycles.findAllByOrderByPeriodStartDesc().stream().map(c -> view(c, callerId, held)).toList();
    }

    public CycleView cycle(Long id, Long callerId, Set<String> held) {
        return view(cycles.findById(id).orElseThrow(() -> new BusinessRuleViolationException("CYCLE_NOT_FOUND: no such monthly cycle")), callerId, held);
    }

    /** Which actions the caller may take NOW: the cycle state AND the caller's DB-backed permissions AND maker/checker separation - the React client only renders this list. */
    CycleView view(LateCondonationCycle c, Long callerId, Set<String> held) {
        List<LateCondonationRecord> recs = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId());
        List<String> actions = new ArrayList<>();
        boolean notSubmitter = callerId != null && !callerId.equals(c.getSubmittedBy());
        boolean returnedAny = recs.stream().anyMatch(r -> r.getStatus() == RETURNED_FOR_CLARIFICATION);
        boolean clarifiedAny = recs.stream().anyMatch(r -> r.getStatus() == CLARIFICATION_PROVIDED);
        switch (c.getStatus()) {
            case OPEN, RETURNED_TO_MAKER -> {
                if (held.contains("LATE_CONDONATION_PREPARE")) { actions.add("PREPARE"); actions.add("REFRESH"); }
                if (held.contains("LATE_CONDONATION_SUBMIT") && !recs.isEmpty()) actions.add("SUBMIT");
            }
            case SUBMITTED_TO_HR_ADMIN -> {
                if (held.contains("LATE_CONDONATION_HR_REVIEW") && notSubmitter) actions.add("ACCEPT");
                if (held.contains("LATE_CONDONATION_RETURN_TO_MAKER") && notSubmitter) actions.add("RETURN");
            }
            case READY_FOR_AUTHORITY -> {
                if (held.contains("LATE_CONDONATION_FORWARD") || held.contains("LATE_CONDONATION_HR_REVIEW")) actions.add("PREVIEW_ROUTING");
                if (held.contains("LATE_CONDONATION_FORWARD")) actions.add("FORWARD");
            }
            case FORWARDED_TO_AUTHORITIES, PARTIALLY_DECIDED -> {
                if (returnedAny && (held.contains("LATE_CONDONATION_PREPARE") || held.contains("LATE_CONDONATION_HR_REVIEW"))) actions.add("CLARIFY");
                if (clarifiedAny && held.contains("LATE_CONDONATION_FORWARD")) actions.add("RESUBMIT_CLARIFIED");
            }
            case DECISION_COMPLETE -> {
                if (held.contains("LATE_CONDONATION_COMPILE") && c.getCompiledAt() == null) actions.add("COMPILE");
                if (held.contains("LATE_CONDONATION_POST_REVERSAL") && c.getCompiledAt() != null) actions.add("POST");
            }
            case CONDONATION_POSTED -> { if (held.contains("LATE_CONDONATION_CLOSE_CYCLE")) actions.add("CLOSE"); }
            case CLOSED -> { }
        }
        if (held.contains("LATE_CONDONATION_REPORT")) actions.add("REGISTER");
        Map<Long, String> names = names(Arrays.asList(c.getOpenedBy(), c.getSubmittedBy(), c.getReviewedBy()));
        return new CycleView(c.getId(), LateCondonationAuthorityService.monthLabel(c), c.getPayrollYear(), c.getPayrollMonth(), c.getPeriodStart(), c.getPeriodEnd(), periodLabel(c.getPeriodStart(), c.getPeriodEnd()),
                c.getStatus().name(), c.getReturnReason(), names.get(c.getOpenedBy()), names.get(c.getSubmittedBy()), c.getSubmittedAt(), names.get(c.getReviewedBy()), c.getReviewedAt(), c.getForwardedAt(),
                c.getDecisionCompletedAt(), c.getCompiledAt(), c.getPostedAt(), c.getClosedAt(), actions, recs.size(), (int) recs.stream().map(LateCondonationRecord::getEmployeeId).distinct().count());
    }

    /** The compilation dashboard - every number computed here from the case rows. */
    public Summary summary(Long cycleId) {
        List<LateCondonationRecord> recs = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(cycleId);
        List<LateCondonationBatch> bs = batches.findByCycleIdOrderByIdAsc(cycleId);
        return summarise(recs, bs);
    }

    Summary summarise(List<LateCondonationRecord> recs, List<LateCondonationBatch> bs) {
        int[] c = new int[LateCondonationRecord.Status.values().length];
        BigDecimal gross = BigDecimal.ZERO, approvedDays = BigDecimal.ZERO, restored = BigDecimal.ZERO;
        for (LateCondonationRecord r : recs) {
            c[r.getStatus().ordinal()]++;
            gross = gross.add(r.getPenaltyDays());
            if (r.getStatus() == APPROVED_FOR_CONDONATION || r.getStatus() == POSTED || r.getStatus() == NOT_POSTED_ALREADY_REVERSED) approvedDays = approvedDays.add(r.getPenaltyDays());
            if (r.getStatus() == POSTED) restored = restored.add(r.getPenaltyDays());
        }
        Map<Long, LateCondonationBatch> byId = bs.stream().collect(Collectors.toMap(LateCondonationBatch::getId, b -> b));
        int done = (int) bs.stream().filter(b -> b.getStatus() == LateCondonationBatch.Status.DECIDED).count();
        return new Summary(recs.size(), (int) recs.stream().map(LateCondonationRecord::getEmployeeId).distinct().count(), bs.size(), done, bs.size() - done,
                c[PREPARED.ordinal()], c[PENDING_DECISION.ordinal()] + c[CLARIFICATION_PROVIDED.ordinal()], c[APPROVED_FOR_CONDONATION.ordinal()] + c[POSTED.ordinal()] + c[NOT_POSTED_ALREADY_REVERSED.ordinal()],
                c[PENALTY_RETAINED.ordinal()], c[RETURNED_FOR_CLARIFICATION.ordinal()], c[POSTED.ordinal()], c[NOT_POSTED_ALREADY_REVERSED.ordinal()], gross, approvedDays, restored, false,
                group(recs, r -> { LateCondonationBatch b = byId.get(r.getBatchId()); return b == null ? "Not yet forwarded" : b.getAuthorityName() + " (" + b.getAuthorityType() + ")"; }),
                group(recs, r -> r.getSnapDepartment() == null ? "-" : r.getSnapDepartment()), group(recs, r -> r.getSnapRegion() == null ? "-" : r.getSnapRegion()));
    }

    private static List<GroupRow> group(List<LateCondonationRecord> recs, java.util.function.Function<LateCondonationRecord, String> key) {
        Map<String, List<LateCondonationRecord>> g = recs.stream().collect(Collectors.groupingBy(key, TreeMap::new, Collectors.toList()));
        return g.entrySet().stream().map(e -> new GroupRow(e.getKey(), e.getValue().size(),
                (int) e.getValue().stream().filter(r -> r.getStatus() == APPROVED_FOR_CONDONATION || r.getStatus() == POSTED || r.getStatus() == NOT_POSTED_ALREADY_REVERSED).count(),
                (int) e.getValue().stream().filter(r -> r.getStatus() == PENALTY_RETAINED).count(), (int) e.getValue().stream().filter(r -> r.getStatus() == RETURNED_FOR_CLARIFICATION).count(),
                (int) e.getValue().stream().filter(r -> r.getStatus() == PENDING_DECISION || r.getStatus() == CLARIFICATION_PROVIDED || r.getStatus() == PREPARED).count())).toList();
    }

    public List<RecordRow> records(Long cycleId, String status, String department, String region, Long batchId, String employeeText, Predicate<Long> canView) {
        LateCondonationCycle c = cycles.findById(cycleId).orElseThrow(() -> new BusinessRuleViolationException("CYCLE_NOT_FOUND: no such monthly cycle"));
        List<LateCondonationRecord> recs = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId()).stream()
                .filter(r -> canView.test(r.getEmployeeId()))
                .filter(r -> status == null || status.isBlank() || r.getStatus().name().equalsIgnoreCase(status))
                .filter(r -> department == null || department.isBlank() || department.equalsIgnoreCase(r.getSnapDepartment()))
                .filter(r -> region == null || region.isBlank() || region.equalsIgnoreCase(r.getSnapRegion()))
                .filter(r -> batchId == null || batchId.equals(r.getBatchId())).toList();
        return rows(recs).stream().filter(r -> employeeText == null || employeeText.isBlank()
                || r.employeeCode().toLowerCase().contains(employeeText.trim().toLowerCase()) || r.employeeName().toLowerCase().contains(employeeText.trim().toLowerCase())).toList();
    }

    private List<RecordRow> rows(List<LateCondonationRecord> recs) {
        Map<Long, LateCondonationBatch> bs = batches.findAllById(recs.stream().map(LateCondonationRecord::getBatchId).filter(Objects::nonNull).collect(Collectors.toSet())).stream().collect(Collectors.toMap(LateCondonationBatch::getId, b -> b));
        Set<Long> ids = new HashSet<>();
        recs.forEach(r -> { ids.add(r.getEmployeeId()); ids.add(r.getDecidedBy()); });
        Map<Long, String> names = names(ids); Map<Long, String> codes = codes(ids);
        List<RecordRow> out = new ArrayList<>();
        for (LateCondonationRecord r : recs) {
            LateCondonationBatch b = bs.get(r.getBatchId());
            out.add(new RecordRow(r.getId(), codes.get(r.getEmployeeId()), names.get(r.getEmployeeId()), r.getSnapDesignation(), r.getSnapDepartment(), r.getSnapPosting(), r.getSnapRegion(), r.getAttendanceDate(),
                    r.getLateInstance(), r.getLeaveTypeCode(), r.getPenaltyDays(), r.getPenaltyLedgerEntryId(), r.getPrepRemarks(), r.isPrepFlagged(), r.getStatus().name(),
                    b == null ? null : b.getAuthorityName() + " (" + b.getAuthorityDesignation() + ")", b == null ? null : b.getAuthorityType().name(), r.getDecisionRemark(), names.get(r.getDecidedBy()), r.getDecidedAt(),
                    r.getClarificationResponse(), r.getReversalLedgerEntryId(), r.isRequiresPayrollCorrection()));
        }
        return out;
    }

    // ---- register -------------------------------------------------------------------------------------------------

    @Transactional
    public Register register(Long cycleId, Long callerId, boolean audited) {
        LateCondonationCycle c = cycles.findById(cycleId).orElseThrow(() -> new BusinessRuleViolationException("CYCLE_NOT_FOUND: no such monthly cycle"));
        List<LateCondonationRecord> recs = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId());
        Map<Long, LateCondonationBatch> bs = batches.findByCycleIdOrderByIdAsc(c.getId()).stream().collect(Collectors.toMap(LateCondonationBatch::getId, b -> b));
        Set<Long> ids = new HashSet<>(Arrays.asList(c.getOpenedBy(), c.getReviewedBy()));
        recs.forEach(r -> { ids.add(r.getEmployeeId()); ids.add(r.getPreparedBy()); ids.add(r.getDecidedBy()); ids.add(r.getPostedBy()); });
        Map<Long, String> names = names(ids), codes = codes(ids);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LateCondonationRecord r : recs) {
            LateCondonationBatch b = bs.get(r.getBatchId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("Employee Code", codes.get(r.getEmployeeId())); row.put("Employee Name", names.get(r.getEmployeeId())); row.put("Designation", r.getSnapDesignation());
            row.put("Department", r.getSnapDepartment()); row.put("Place of Posting", r.getSnapPosting()); row.put("Region", r.getSnapRegion());
            row.put("Attendance Date", DAY.format(r.getAttendanceDate())); row.put("Late Instance", r.getLateInstance());
            row.put("Original Penalty", "-" + r.getPenaltyDays().stripTrailingZeros().toPlainString()); row.put("Leave Head", r.getLeaveTypeCode()); row.put("Original Ledger Reference", "LDG-" + r.getPenaltyLedgerEntryId());
            row.put("Prepared By", names.get(r.getPreparedBy() != null ? r.getPreparedBy() : c.getOpenedBy())); row.put("HR Reviewed By", names.get(c.getReviewedBy()));
            row.put("Competent Authority", b == null ? null : b.getAuthorityName() + " (" + b.getAuthorityDesignation() + ")"); row.put("Authority Type", b == null ? null : b.getAuthorityType().name());
            row.put("Decision", decisionLabel(r.getStatus())); row.put("Decision Date", r.getDecidedAt() == null ? null : STAMP.format(r.getDecidedAt())); row.put("Decision Remark", r.getDecisionRemark());
            row.put("Condonation Posted By", names.get(r.getPostedBy()));
            row.put("Reversal Amount", r.getStatus() == POSTED ? "+" + r.getPenaltyDays().stripTrailingZeros().toPlainString() : null);
            row.put("Reversal Reference", r.getReversalLedgerEntryId() == null ? null : "LDG-" + r.getReversalLedgerEntryId());
            row.put("Final Status", r.getStatus().name());
            rows.add(row);
        }
        Summary s = summarise(recs, new ArrayList<>(bs.values()));
        if (audited) audit.record(c.getId(), null, null, "REGISTER_GENERATED", callerId, c.getStatus(), c.getStatus(), rows.size() + " row(s)");
        return new Register(ORGANISATION, REGISTER_TITLE, periodLabel(c.getPeriodStart(), c.getPeriodEnd()), Instant.now(), c.getStatus().name(), s, rows);
    }

    private static String decisionLabel(LateCondonationRecord.Status s) {
        return switch (s) {
            case APPROVED_FOR_CONDONATION, POSTED, NOT_POSTED_ALREADY_REVERSED -> "Approved for condonation";
            case PENALTY_RETAINED -> "Penalty retained";
            case RETURNED_FOR_CLARIFICATION -> "Returned for clarification";
            default -> "Pending";
        };
    }

    /** XLSX / PDF through the EXISTING export engines; the register header and summary travel in the document title. */
    @Transactional
    public byte[] export(Long cycleId, String format, Long callerId) {
        Register r = register(cycleId, callerId, true);
        List<String> columns = r.rows().isEmpty() ? List.of("Employee Code") : new ArrayList<>(r.rows().get(0).keySet());
        Summary s = r.summary();
        String title = r.organisation() + " - " + r.title() + " - Payroll Attendance Period: " + r.periodLabel() + " - Generated: " + STAMP.format(r.generatedAt()) + " - Cycle status: " + r.cycleStatus()
                + " - Employees affected " + s.employeesAffected() + ", late penalty records " + s.totalRecords() + ", gross automatic deduction " + s.grossDeductionDays().stripTrailingZeros().toPlainString()
                + ", approved for condonation " + s.approvedForCondonation() + ", reversal posted " + s.posted() + " (" + s.restoredDays().stripTrailingZeros().toPlainString() + " day(s)), penalty retained "
                + s.penaltyRetained() + ", pending " + s.pendingDecision() + ", returned for clarification " + s.returnedForClarification();
        TabularReportResponse table = new TabularReportResponse(columns, r.rows(), r.rows().size());
        return "pdf".equalsIgnoreCase(format) ? pdf.export(title, table) : xlsx.export(title, table);
    }

    private Map<Long, String> names(Collection<Long> ids) {
        Set<Long> real = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return employees.findAllById(real).stream().collect(Collectors.toMap(Employee::getId, Employee::getFullName));
    }

    private Map<Long, String> codes(Collection<Long> ids) {
        Set<Long> real = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        return employees.findAllById(real).stream().collect(Collectors.toMap(Employee::getId, Employee::getEmployeeCode));
    }
}
