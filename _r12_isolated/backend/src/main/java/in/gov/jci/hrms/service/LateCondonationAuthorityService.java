package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static in.gov.jci.hrms.entity.LateCondonationRecord.Status.*;

/**
 * The competent authority's side (HoD / CVO / Regional Manager). Access is by ASSIGNMENT to the frozen batch, never by a role or a generic permission: an
 * authority sees and decides only the batches whose authority snapshot is them. A decision only records the authority's view - it never touches the ledger
 * or a balance (HR posts approved cases afterwards through the central reversal).
 */
@Service
public class LateCondonationAuthorityService {
    public enum Decision { APPROVE, RETAIN, RETURN }

    public record BatchSummary(Long batchId, String payrollLabel, LocalDate periodStart, LocalDate periodEnd, String cycleStatus, String authorityType, String scope, String routingRule,
                               int total, int decided, int outstanding, int approved, int retained, int returned, Instant forwardedAt) { }
    public record CaseView(Long recordId, String employeeCode, String employeeName, String designation, String department, String posting, String region, LocalDate attendanceDate,
                           int lateInstance, String leaveHead, java.math.BigDecimal penaltyDays, Long penaltyLedgerRef, String preparationRemarks, boolean preparationFlagged,
                           String status, String decisionRemark, String clarificationResponse, boolean selfCase, boolean canDecide) { }
    public record EmployeeGroup(String employeeCode, String employeeName, String designation, String department, String posting, String region, List<CaseView> cases) { }
    public record BatchDetail(BatchSummary summary, String authorityName, String authorityDesignation, List<EmployeeGroup> employees) { }
    public record HistoryItem(LocalDate date, String kind, String head, java.math.BigDecimal days, String status, String detail) { }
    public record DecisionResult(int decided, int approved, int retained, int returned, String cycleStatus) { }

    private final LateCondonationCycleRepository cycles;
    private final LateCondonationBatchRepository batches;
    private final LateCondonationRecordRepository records;
    private final EmployeeRepository employees;
    private final LateCondonationCycleService cycleService;
    private final LateCondonationAudit audit;
    private final JdbcTemplate jdbc;

    public LateCondonationAuthorityService(LateCondonationCycleRepository cycles, LateCondonationBatchRepository batches, LateCondonationRecordRepository records, EmployeeRepository employees,
            LateCondonationCycleService cycleService, LateCondonationAudit audit, JdbcTemplate jdbc) {
        this.cycles = cycles; this.batches = batches; this.records = records; this.employees = employees; this.cycleService = cycleService; this.audit = audit; this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<BatchSummary> myBatches(Long callerId) {
        return batches.findByAuthorityEmployeeIdOrderByIdDesc(callerId).stream().map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public BatchDetail batch(Long batchId, Long callerId) {
        LateCondonationBatch b = assigned(batchId, callerId);
        LateCondonationCycle c = cycles.findById(b.getCycleId()).orElseThrow();
        List<LateCondonationRecord> recs = records.findByBatchIdOrderByEmployeeIdAscAttendanceDateAsc(b.getId());
        Map<Long, Employee> emps = employees.findAllById(recs.stream().map(LateCondonationRecord::getEmployeeId).collect(Collectors.toSet())).stream().collect(Collectors.toMap(Employee::getId, e -> e));
        boolean open = c.getStatus() == LateCondonationCycle.Status.FORWARDED_TO_AUTHORITIES || c.getStatus() == LateCondonationCycle.Status.PARTIALLY_DECIDED;
        Map<Long, EmployeeGroup> groups = new LinkedHashMap<>();
        for (LateCondonationRecord r : recs) {
            Employee e = emps.get(r.getEmployeeId());
            boolean self = r.getEmployeeId().equals(callerId);
            CaseView v = new CaseView(r.getId(), e.getEmployeeCode(), e.getFullName(), r.getSnapDesignation(), r.getSnapDepartment(), r.getSnapPosting(), r.getSnapRegion(), r.getAttendanceDate(),
                    r.getLateInstance(), r.getLeaveTypeCode(), r.getPenaltyDays(), r.getPenaltyLedgerEntryId(), r.getPrepRemarks(), r.isPrepFlagged(), r.getStatus().name(), r.getDecisionRemark(),
                    r.getClarificationResponse(), self, open && r.getStatus() == PENDING_DECISION);
            groups.computeIfAbsent(r.getEmployeeId(), id -> new EmployeeGroup(e.getEmployeeCode(), e.getFullName(), r.getSnapDesignation(), r.getSnapDepartment(), r.getSnapPosting(), r.getSnapRegion(), new ArrayList<>())).cases().add(v);
        }
        return new BatchDetail(summary(b), b.getAuthorityName(), b.getAuthorityDesignation(), new ArrayList<>(groups.values()));
    }

    /**
     * Employee / record-wise decision. Requires the caller to be the frozen authority of EVERY selected case; RETAIN and RETURN need a reason; an approval of an LWP case
     * is refused (salary matter). Nobody decides their own case except the designated HoD deciding as HoD (the database trigger enforces the same rule).
     */
    @Transactional
    public DecisionResult decide(List<Long> recordIds, Decision decision, String remarks, Long callerId) {
        if (recordIds == null || recordIds.isEmpty()) throw new BusinessRuleViolationException("NOTHING_SELECTED: select at least one case");
        List<LateCondonationRecord> probe = records.findAllById(new HashSet<>(recordIds));
        if (probe.size() != new HashSet<>(recordIds).size()) throw new BusinessRuleViolationException("CASE_NOT_FOUND: an unknown case was selected");
        Set<Long> cycleIds = probe.stream().map(LateCondonationRecord::getCycleId).collect(Collectors.toSet());
        if (cycleIds.size() != 1) throw new BusinessRuleViolationException("MIXED_CYCLES: decide the cases of one monthly cycle at a time");
        // Assignment first, whatever the cycle state: a caller who is not the frozen authority of a case learns nothing else about it.
        for (LateCondonationRecord p : probe) {
            if (p.getBatchId() == null || batches.findById(p.getBatchId()).map(b -> !b.getAuthorityEmployeeId().equals(callerId)).orElse(true)) throw new AccessDeniedException("NOT_ASSIGNED: this case is not assigned to you");
        }
        LateCondonationCycle c = cycleService.lock(cycleIds.iterator().next());
        LateCondonationCycleService.requireStatus(c, LateCondonationCycle.Status.FORWARDED_TO_AUTHORITIES, LateCondonationCycle.Status.PARTIALLY_DECIDED);
        String note = remarks == null ? null : remarks.trim();
        if (decision != Decision.APPROVE) note = LateCondonationCycleService.requireText(note, "REASON_REQUIRED: a reason is required to retain a penalty or return a case for clarification");
        int approved = 0, retained = 0, returned = 0;
        Employee actor = employees.findById(callerId).orElseThrow();
        for (LateCondonationRecord r : records.lockAll(new HashSet<>(recordIds))) {
            LateCondonationBatch b = batches.findById(r.getBatchId()).orElseThrow();
            if (!b.getAuthorityEmployeeId().equals(callerId)) throw new AccessDeniedException("NOT_ASSIGNED: this case is not assigned to you");
            if (r.getEmployeeId().equals(callerId) && b.getAuthorityType() != LateCondonationBatch.Type.HOD) {
                throw new AccessDeniedException("SELF_DECISION_FORBIDDEN: only a designated HoD may decide their own case, as HoD");
            }
            if (r.getStatus() != PENDING_DECISION) throw new BusinessRuleViolationException("NOT_PENDING: case " + r.getId() + " is " + r.getStatus() + " and cannot be decided");
            LateCondonationRecord.Status old = r.getStatus();
            switch (decision) {
                case APPROVE -> {
                    if (r.isRequiresPayrollCorrection()) throw new BusinessRuleViolationException("PAYROLL_CORRECTION_REQUIRED: a penalty that fell to Leave Without Pay cannot be condoned through the leave ledger");
                    r.decide(APPROVED_FOR_CONDONATION, callerId, note); approved++;
                }
                case RETAIN -> { r.decide(PENALTY_RETAINED, callerId, note); retained++; }
                case RETURN -> { r.decide(RETURNED_FOR_CLARIFICATION, callerId, note); returned++; }
            }
            audit.record(c.getId(), b.getId(), r.getId(), decision == Decision.RETURN ? "RETURNED_FOR_CLARIFICATION" : "AUTHORITY_DECISION", callerId, old, r.getStatus(), note);
        }
        records.flush();
        recompute(c);
        return new DecisionResult(approved + retained + returned, approved, retained, returned, c.getStatus().name());
    }

    /** Employee-specific factual history (no labels): recent automatic penalties, reversals, monthly cases, legacy requests and regularizations. */
    @Transactional(readOnly = true)
    public List<HistoryItem> history(Long batchId, Long employeeId, Long callerId) {
        LateCondonationBatch b = assigned(batchId, callerId);
        boolean inBatch = records.findByBatchIdOrderByEmployeeIdAscAttendanceDateAsc(b.getId()).stream().anyMatch(r -> r.getEmployeeId().equals(employeeId));
        if (!inBatch) throw new AccessDeniedException("NOT_ASSIGNED: the employee has no case in your batch");
        LocalDate since = cycles.findById(b.getCycleId()).orElseThrow().getPeriodEnd().minusMonths(12);   // recent = the 12 months up to the cycle's period end, and anything after it
        List<HistoryItem> out = new ArrayList<>();
        jdbc.query("select e.entry_date, e.source, t.code, e.delta_days, e.description from leave_ledger_entries e join leave_types t on t.id = e.leave_type_id "
                        + "where e.employee_id = ? and e.source in ('AUTO_LATE_DEDUCTION','ATTENDANCE_PENALTY_REFUND') and e.entry_date >= ? order by e.entry_date desc, e.id desc",
                (rs, i) -> out.add(new HistoryItem(rs.getDate(1).toLocalDate(), "AUTO_LATE_DEDUCTION".equals(rs.getString(2)) ? "AUTOMATIC_PENALTY" : "REVERSAL", rs.getString(3), rs.getBigDecimal(4), null, rs.getString(5))),
                employeeId, since);
        jdbc.query("select r.attendance_date, r.leave_type_code, r.penalty_days, r.status, r.decision_remark, c.period_start, c.period_end from late_condonation_records r join late_condonation_cycles c on c.id = r.cycle_id "
                        + "where r.employee_id = ? and r.attendance_date >= ? order by r.attendance_date desc",
                (rs, i) -> out.add(new HistoryItem(rs.getDate(1).toLocalDate(), "MONTHLY_CASE", rs.getString(2), rs.getBigDecimal(3), rs.getString(4),
                        "Payroll period " + rs.getDate(6).toLocalDate() + " to " + rs.getDate(7).toLocalDate() + (rs.getString(5) == null ? "" : " - " + rs.getString(5)))), employeeId, since);
        jdbc.query("select attendance_date, request_type, status, reason from late_penalty_reversal_requests where employee_id = ? and attendance_date >= ? order by attendance_date desc",
                (rs, i) -> out.add(new HistoryItem(rs.getDate(1).toLocalDate(), rs.getString(2).equals("CONDONATION") ? "EARLIER_CONDONATION_REQUEST" : "ADMINISTRATIVE_CORRECTION", null, null, rs.getString(3), rs.getString(4))), employeeId, since);
        jdbc.query("select attendance_date, approval_status, reason_code from attendance_regularization_applications where employee_id = ? and attendance_date >= ? order by attendance_date desc",
                (rs, i) -> out.add(new HistoryItem(rs.getDate(1).toLocalDate(), "REGULARIZATION", null, null, rs.getString(2), rs.getString(3))), employeeId, since);
        out.sort(Comparator.comparing(HistoryItem::date).reversed());
        return out;
    }

    // ---- internals -----------------------------------------------------------------------------------------

    private LateCondonationBatch assigned(Long batchId, Long callerId) {
        LateCondonationBatch b = batches.findById(batchId).orElseThrow(() -> new AccessDeniedException("NOT_ASSIGNED: no such batch assigned to you"));
        if (!b.getAuthorityEmployeeId().equals(callerId)) throw new AccessDeniedException("NOT_ASSIGNED: no such batch assigned to you");
        return b;
    }

    private BatchSummary summary(LateCondonationBatch b) {
        LateCondonationCycle c = cycles.findById(b.getCycleId()).orElseThrow();
        List<LateCondonationRecord> recs = records.findByBatchIdOrderByEmployeeIdAscAttendanceDateAsc(b.getId());
        int approved = 0, retained = 0, returned = 0, outstanding = 0;
        for (LateCondonationRecord r : recs) {
            switch (r.getStatus()) {
                case APPROVED_FOR_CONDONATION, POSTED, NOT_POSTED_ALREADY_REVERSED -> approved++;
                case PENALTY_RETAINED -> retained++;
                case RETURNED_FOR_CLARIFICATION, CLARIFICATION_PROVIDED -> { returned++; outstanding++; }
                default -> outstanding++;
            }
        }
        return new BatchSummary(b.getId(), monthLabel(c), c.getPeriodStart(), c.getPeriodEnd(), c.getStatus().name(), b.getAuthorityType().name(), b.getScopeLabel(), b.getRoutingRule(),
                recs.size(), approved + retained, outstanding, approved, retained, returned, b.getForwardedAt());
    }

    static String monthLabel(LateCondonationCycle c) {
        return java.time.Month.of(c.getPayrollMonth()).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + c.getPayrollYear();
    }

    /** Backend-derived cycle and batch progress (PARTIALLY_DECIDED / DECISION_COMPLETE) - never inferred by the client. */
    void recompute(LateCondonationCycle c) {
        List<LateCondonationRecord> all = records.findByCycleIdOrderByEmployeeIdAscAttendanceDateAsc(c.getId());
        boolean anyDecided = all.stream().anyMatch(r -> r.getStatus() == APPROVED_FOR_CONDONATION || r.getStatus() == PENALTY_RETAINED);
        boolean unresolved = all.stream().anyMatch(r -> LateCondonationCycleService.isUnresolved(r.getStatus()));
        LateCondonationCycle.Status old = c.getStatus();
        LateCondonationCycle.Status next = !unresolved ? LateCondonationCycle.Status.DECISION_COMPLETE : anyDecided ? LateCondonationCycle.Status.PARTIALLY_DECIDED : LateCondonationCycle.Status.FORWARDED_TO_AUTHORITIES;
        if (next != old) {
            c.setStatus(next);
            if (next == LateCondonationCycle.Status.DECISION_COMPLETE) c.setDecisionCompletedAt(Instant.now());
            cycles.saveAndFlush(c);
            audit.record(c.getId(), null, null, next == LateCondonationCycle.Status.DECISION_COMPLETE ? "DECISIONS_COMPLETE" : "DECISIONS_PARTIAL", null, old, next, null);
        }
        for (LateCondonationBatch b : batches.findByCycleIdOrderByIdAsc(c.getId())) {
            List<LateCondonationRecord> mine = all.stream().filter(r -> b.getId().equals(r.getBatchId())).toList();
            boolean bu = mine.stream().anyMatch(r -> LateCondonationCycleService.isUnresolved(r.getStatus()));
            boolean bd = mine.stream().anyMatch(r -> r.getStatus() == APPROVED_FOR_CONDONATION || r.getStatus() == PENALTY_RETAINED);
            LateCondonationBatch.Status s = !bu ? LateCondonationBatch.Status.DECIDED : bd ? LateCondonationBatch.Status.PARTIALLY_DECIDED : LateCondonationBatch.Status.FORWARDED;
            if (s != b.getStatus()) { b.setStatus(s); batches.save(b); }
        }
    }
}
