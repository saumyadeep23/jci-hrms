package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveLinkOfficerAssignmentRepository;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Sanction/Forwarding Workbench - the current assignee's inbox. Read-only: it lists what the authenticated employee currently holds
 * (current_assigned_to = me, PENDING_APPROVAL) and adds Link Officer readiness per row. It never changes routing, ownership or workflow state, and the
 * Link Officer information is display-only (the route stays exactly the frozen proper channel).
 */
@Service
@Transactional(readOnly = true)
public class LeaveWorkbenchService {
    public static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> SORTABLE = Set.of("startDate", "endDate", "createdAt", "totalDays");

    public record InboxFilter(String leaveTypeCode, LeaveWorkflowStage stage, LocalDate from, LocalDate to, String search, Boolean linkOfficerMissing) {}
    public record LinkOfficerView(boolean required, String state, Long employeeId, String name, boolean acknowledged, String blockedReason) {}
    public record InboxItem(Long id, Long applicantId, String applicantCode, String applicantName, String applicantDesignation, String leaveTypeCode, String leaveTypeName,
                            LocalDate startDate, LocalDate endDate, BigDecimal totalDays, String workflowStage, java.time.Instant submittedAt, LinkOfficerView linkOfficer) {}
    public record InboxCounts(long pending, Map<String, Long> byStage, long linkOfficerMissing, long linkOfficerRevalidationRequired) {}

    private final LeaveApplicationRepository leaves;
    private final LeaveLinkOfficerAssignmentRepository assignments;

    public LeaveWorkbenchService(LeaveApplicationRepository leaves, LeaveLinkOfficerAssignmentRepository assignments) { this.leaves = leaves; this.assignments = assignments; }

    public Page<InboxItem> inbox(Long assigneeEmployeeId, InboxFilter f, int page, int size, String sortBy, boolean descending) {
        if (assigneeEmployeeId == null) throw new org.springframework.security.access.AccessDeniedException("No authenticated employee");
        String sortField = sortBy != null && SORTABLE.contains(sortBy) ? sortBy : "startDate";
        var pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE), descending ? Sort.by(sortField).descending() : Sort.by(sortField).ascending());
        Page<LeaveApplication> result = leaves.findAll(spec(assigneeEmployeeId, f == null ? new InboxFilter(null, null, null, null, null, null) : f), pageable);
        Map<Long, LeaveLinkOfficerAssignment> live = live(result.getContent());
        return result.map(a -> item(a, live.get(a.getId())));
    }

    public InboxCounts counts(Long assigneeEmployeeId) {
        if (assigneeEmployeeId == null) throw new org.springframework.security.access.AccessDeniedException("No authenticated employee");
        List<LeaveApplication> all = leaves.findAll(spec(assigneeEmployeeId, new InboxFilter(null, null, null, null, null, null)));
        Map<Long, LeaveLinkOfficerAssignment> live = live(all);
        Map<String, Long> byStage = all.stream().collect(Collectors.groupingBy(a -> a.getWorkflowStage().name(), TreeMap::new, Collectors.counting()));
        long missing = 0, revalidation = 0;
        for (LeaveApplication a : all) {
            LinkOfficerView v = view(a, live.get(a.getId()));
            if ("MISSING".equals(v.state())) missing++; else if ("REVALIDATION_REQUIRED".equals(v.state())) revalidation++;
        }
        return new InboxCounts(all.size(), byStage, missing, revalidation);
    }

    private Specification<LeaveApplication> spec(Long me, InboxFilter f) {
        return (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("currentAssignedTo").get("id"), me));
            p.add(cb.equal(root.get("status"), LeaveApplicationStatus.PENDING_APPROVAL));
            if (f.stage() != null) p.add(cb.equal(root.get("workflowStage"), f.stage()));
            if (f.leaveTypeCode() != null && !f.leaveTypeCode().isBlank()) p.add(cb.equal(root.get("leaveType").get("code"), f.leaveTypeCode().trim().toUpperCase()));
            if (f.from() != null) p.add(cb.greaterThanOrEqualTo(root.get("endDate"), f.from()));
            if (f.to() != null) p.add(cb.lessThanOrEqualTo(root.get("startDate"), f.to()));
            if (f.search() != null && !f.search().isBlank()) {
                String like = "%" + f.search().trim().toLowerCase() + "%";
                Join<LeaveApplication, Employee> e = root.join("employee");
                p.add(cb.or(cb.like(cb.lower(e.get("employeeCode")), like), cb.like(cb.lower(e.get("firstName")), like), cb.like(cb.lower(e.get("lastName")), like)));
            }
            if (Boolean.TRUE.equals(f.linkOfficerMissing())) {
                Subquery<Long> sq = q.subquery(Long.class);
                Root<LeaveLinkOfficerAssignment> lo = sq.from(LeaveLinkOfficerAssignment.class);
                sq.select(lo.get("id")).where(cb.equal(lo.get("leaveApplication"), root), cb.equal(lo.get("status"), LeaveLinkOfficerAssignment.Status.ACTIVE));
                p.add(cb.and(cb.greaterThan(root.<BigDecimal>get("totalDays"), LeaveLinkOfficerService.THRESHOLD_DAYS), cb.not(cb.exists(sq))));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    private Map<Long, LeaveLinkOfficerAssignment> live(List<LeaveApplication> apps) {
        if (apps.isEmpty()) return Map.of();
        return assignments.findLiveByLeaves(apps.stream().map(LeaveApplication::getId).toList()).stream()
                .collect(Collectors.toMap(a -> a.getLeaveApplication().getId(), a -> a, (x, y) -> x));
    }

    private LinkOfficerView view(LeaveApplication a, LeaveLinkOfficerAssignment n) {
        boolean required = LeaveLinkOfficerService.isRequiredFor(a);
        if (n == null) return new LinkOfficerView(required, required ? "MISSING" : "NOT_REQUIRED", null, null, false, required ? "LINK_OFFICER_REQUIRED" : null);
        boolean valid = n.getStatus() == LeaveLinkOfficerAssignment.Status.ACTIVE && !n.getEffectiveFrom().isAfter(a.getStartDate()) && !n.getEffectiveTo().isBefore(a.getEndDate());
        return new LinkOfficerView(required, valid ? "ACTIVE" : "REVALIDATION_REQUIRED", n.getLinkOfficer().getId(), n.getLinkOfficer().getFullName(), n.getAcknowledgedAt() != null,
                valid || !required ? null : "LINK_OFFICER_REVALIDATION_REQUIRED");
    }

    private InboxItem item(LeaveApplication a, LeaveLinkOfficerAssignment n) {
        Employee e = a.getEmployee();
        return new InboxItem(a.getId(), e.getId(), e.getEmployeeCode(), e.getFullName(), e.getDesignation() == null ? null : e.getDesignation().getTitle(), a.getLeaveType().getCode(),
                a.getLeaveType().getName(), a.getStartDate(), a.getEndDate(), a.getTotalDays(), a.getWorkflowStage().name(), a.getCreatedAt(), view(a, n));
    }
}
