package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveLinkOfficerAssignmentRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRouteStepRepository;
import in.gov.jci.hrms.repository.LeaveApplicationActionRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.PageImpl;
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
    /** One deliberately route-shaped item for both ordinary leave and Station Leave.  Buttons are capabilities, never role-derived UI guesses. */
    public record RouteAuthority(int sequence, String name, String designation, String post, String stepType, String status) {}
    public record InboxItem(Long id, String applicationNumber, String applicationType, Long applicantId, String applicantCode, String applicantName, String applicantDesignation,
                            String applicantPost, String department, String office, String leaveTypeCode, String leaveTypeName,
                            LocalDate startDate, LocalDate endDate, BigDecimal totalDays, String workflowStage, java.time.Instant submittedAt,
                            RouteAuthority currentAuthority, RouteAuthority nextAuthority, int routeSequence, int totalRouteSteps, List<RouteAuthority> frozenRoute,
                            boolean canForward, boolean canSanction, boolean canReject, LinkOfficerView linkOfficer,
                            String reason, String stationAddress, String stationContact, Long linkedLeaveApplicationId) {}
    public record InboxCounts(long pending, Map<String, Long> byStage, long linkOfficerMissing, long linkOfficerRevalidationRequired) {}
    public record OutboxItem(Long actionId, Long applicationId, String applicationNumber, String applicationType, String applicantCode, String applicantName,
                             String leaveTypeCode, LocalDate startDate, LocalDate endDate, BigDecimal totalDays,
                             String action, String forwardedToName, String remarks, java.time.Instant actionedAt) {}

    private final LeaveApplicationRepository leaves;
    private final LeaveLinkOfficerAssignmentRepository assignments;
    private final StationLeaveRequestRepository stationLeaves;
    private final LeaveApplicationRouteStepRepository steps;
    private final LeaveApplicationActionRepository actions;

    public LeaveWorkbenchService(LeaveApplicationRepository leaves, LeaveLinkOfficerAssignmentRepository assignments, StationLeaveRequestRepository stationLeaves, LeaveApplicationRouteStepRepository steps, LeaveApplicationActionRepository actions) { this.leaves = leaves; this.assignments = assignments; this.stationLeaves = stationLeaves; this.steps = steps; this.actions = actions; }

    public List<OutboxItem> outbox(Long employeeId) {
        if (employeeId == null) throw new org.springframework.security.access.AccessDeniedException("No authenticated employee");
        List<OutboxItem> ordinary = actions.findOutboxByActionByEmployeeId(employeeId).stream().filter(a -> CombinedLeaveGroup.leader(a.getApplication()))
                .filter(a -> a.getActionType() == LeaveActionType.RECOMMEND_FORWARD || a.getActionType() == LeaveActionType.SANCTION || a.getActionType() == LeaveActionType.REJECT)
                .map(a -> {
            LeaveApplication app = a.getApplication(); Employee applicant = app.getEmployee();
            return new OutboxItem(a.getId(), app.getId(), "LV-" + app.getId(), "LEAVE", applicant.getEmployeeCode(), applicant.getFullName(),
                    CombinedLeaveGroup.code(app), CombinedLeaveGroup.start(app), CombinedLeaveGroup.end(app), CombinedLeaveGroup.days(app), a.getActionType().name(),
                    a.getForwardedTo() == null ? null : a.getForwardedTo().getFullName(), a.getRemarks(), a.getCreatedAt());
        }).toList();
        List<OutboxItem> station = stationLeaves.findByDecidedByEmployeeIdOrderByUpdatedAtDesc(employeeId).stream()
                .filter(s -> s.getStatus() == StationLeaveStatus.SANCTIONED || s.getStatus() == StationLeaveStatus.REJECTED)
                .map(s -> new OutboxItem(-s.getId(), s.getId(), "SL-" + s.getId(), "STATION_LEAVE", s.getEmployee().getEmployeeCode(), s.getEmployee().getFullName(),
                        "STATION_LEAVE", s.getDepartureAt().atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate(), s.getReturnAt().atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate(),
                        BigDecimal.valueOf(java.time.temporal.ChronoUnit.DAYS.between(s.getDepartureAt(), s.getReturnAt()) / 86400d),
                        s.getStatus() == StationLeaveStatus.SANCTIONED ? "SANCTION" : "REJECT", null, s.getDecisionRemarks(), s.getUpdatedAt())).toList();
        return java.util.stream.Stream.concat(ordinary.stream(), station.stream()).sorted(Comparator.comparing(OutboxItem::actionedAt).reversed()).toList();
    }

    public Page<InboxItem> inbox(Long assigneeEmployeeId, InboxFilter f, int page, int size, String sortBy, boolean descending) {
        if (assigneeEmployeeId == null) throw new org.springframework.security.access.AccessDeniedException("No authenticated employee");
        // The common inbox is intentionally sorted by availing/departure date then creation date.
        var filter = f == null ? new InboxFilter(null, null, null, null, null, null) : f;
        List<LeaveApplication> ordinary = groupHeads(leaves.findAll(spec(assigneeEmployeeId, filter)));
        Map<Long, LeaveLinkOfficerAssignment> live = live(ordinary);
        if(Boolean.TRUE.equals(filter.linkOfficerMissing()))ordinary=ordinary.stream().filter(a->"MISSING".equals(view(a,live.get(a.getId())).state())).toList();
        List<InboxItem> all = new ArrayList<>(ordinary.stream().map(a -> item(a, live.get(a.getId()))).toList());
        stationLeaves.findByCurrentAssignedToIdAndStatusOrderByDepartureAtAscCreatedAtAsc(assigneeEmployeeId, StationLeaveStatus.PENDING_VERIFICATION).stream()
                .filter(s -> filter.search() == null || filter.search().isBlank() || s.getEmployee().getFullName().toLowerCase().contains(filter.search().toLowerCase()) || s.getEmployee().getEmployeeCode().toLowerCase().contains(filter.search().toLowerCase()))
                .forEach(s -> all.add(stationItem(s)));
        all.sort(Comparator.comparing(InboxItem::startDate).thenComparing(InboxItem::submittedAt));
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE), offset = Math.max(page, 0) * pageSize;
        List<InboxItem> slice = offset >= all.size() ? List.of() : all.subList(offset, Math.min(offset + pageSize, all.size()));
        return new PageImpl<>(slice, PageRequest.of(Math.max(page, 0), pageSize), all.size());
    }

    public InboxCounts counts(Long assigneeEmployeeId) {
        if (assigneeEmployeeId == null) throw new org.springframework.security.access.AccessDeniedException("No authenticated employee");
        List<LeaveApplication> all = groupHeads(leaves.findAll(spec(assigneeEmployeeId, new InboxFilter(null, null, null, null, null, null))));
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
            return cb.and(p.toArray(new Predicate[0]));
        };
    }

    private List<LeaveApplication> groupHeads(List<LeaveApplication> applications) {
        Map<Long,LeaveApplication> heads=new LinkedHashMap<>();
        for(var app:applications){Long key=CombinedLeaveGroup.leaderId(app);heads.computeIfAbsent(key,k->CombinedLeaveGroup.leader(app)?app:leaves.findById(k).orElseThrow());}
        return List.copyOf(heads.values());
    }
    private Map<Long, LeaveLinkOfficerAssignment> live(List<LeaveApplication> apps) {
        if (apps.isEmpty()) return Map.of();
        return assignments.findLiveByLeaves(apps.stream().map(LeaveApplication::getId).toList()).stream()
                .collect(Collectors.toMap(a -> a.getLeaveApplication().getId(), a -> a, (x, y) -> x));
    }

    private LinkOfficerView view(LeaveApplication a, LeaveLinkOfficerAssignment n) {
        boolean required = LeaveLinkOfficerService.isRequiredFor(a);
        if (n == null) return new LinkOfficerView(required, required ? "MISSING" : "NOT_REQUIRED", null, null, false, required ? "LINK_OFFICER_REQUIRED" : null);
        boolean valid = n.getStatus() == LeaveLinkOfficerAssignment.Status.ACTIVE && !n.getEffectiveFrom().isAfter(CombinedLeaveGroup.start(a)) && !n.getEffectiveTo().isBefore(CombinedLeaveGroup.end(a));
        return new LinkOfficerView(required, valid ? "ACTIVE" : "REVALIDATION_REQUIRED", n.getLinkOfficer().getId(), n.getLinkOfficer().getFullName(), n.getAcknowledgedAt() != null,
                valid || !required ? null : "LINK_OFFICER_REVALIDATION_REQUIRED");
    }

    private InboxItem item(LeaveApplication a, LeaveLinkOfficerAssignment n) {
        Employee e = a.getEmployee();
        return build(a.getId(), "LV-" + a.getId(), "LEAVE", e, CombinedLeaveGroup.code(a), CombinedLeaveGroup.managed(a)?"Combined CL + RH":a.getLeaveType().getName(), CombinedLeaveGroup.start(a), CombinedLeaveGroup.end(a), CombinedLeaveGroup.days(a), a.getWorkflowStage().name(), a.getCreatedAt(), steps.findByLeaveApplicationIdOrderBySequenceNo(a.getId()), view(a, n), a.getReason(), null, null, null);
    }

    private InboxItem stationItem(StationLeaveRequest s) {
        LocalDate start = s.getDepartureAt().atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate();
        LocalDate end = s.getReturnAt().atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate();
        return build(s.getId(), "SL-" + s.getId(), "STATION_LEAVE", s.getEmployee(), "STATION_LEAVE", "Station Leave", start, end, BigDecimal.valueOf(java.time.temporal.ChronoUnit.DAYS.between(start, end)), s.getStatus().name(), s.getCreatedAt(), steps.findByStationLeaveRequestIdOrderBySequenceNo(s.getId()), new LinkOfficerView(false,"NOT_REQUIRED",null,null,false,null), s.getPurpose(), s.getOutstationAddress(), s.getContactDetails(), s.getLinkedLeaveApplication() == null ? null : s.getLinkedLeaveApplication().getId());
    }

    private InboxItem build(Long id, String number, String type, Employee e, String code, String name, LocalDate start, LocalDate end, BigDecimal days, String stage, java.time.Instant created, List<LeaveApplicationRouteStep> route, LinkOfficerView lo, String reason, String address, String contact, Long linked) {
        List<RouteAuthority> timeline = route.stream().map(x -> new RouteAuthority(x.getSequenceNo(), x.getAuthorityEmployee().getFullName(), x.getAuthorityDesignationTitle(), x.getAuthorityPostCode(), x.getStepType(), x.getStepStatus())).toList();
        // Assignment is the authority whose snapshot step is pending; step statuses are immutable evidence, so derive position from the route's assignee in callers below.
        int currentIndex = route.isEmpty() ? -1 : route.stream().map(LeaveApplicationRouteStep::getAuthorityEmployee).map(Employee::getId).toList().indexOf(type.equals("LEAVE") ? leaves.findById(id).map(a -> a.getCurrentAssignedTo().getId()).orElse(null) : stationLeaves.findById(id).map(s -> s.getCurrentAssignedTo().getId()).orElse(null));
        RouteAuthority current = currentIndex >= 0 ? timeline.get(currentIndex) : null;
        RouteAuthority next = currentIndex >= 0 && currentIndex + 1 < timeline.size() ? timeline.get(currentIndex + 1) : null;
        boolean finalSanction = currentIndex >= 0 && currentIndex == timeline.size()-1 && "SANCTIONING_AUTHORITY".equals(current.stepType());
        return new InboxItem(id, number, type, e.getId(), e.getEmployeeCode(), e.getFullName(), e.getDesignation()==null?null:e.getDesignation().getTitle(), current == null ? null : current.post(), e.getDepartment()==null?null:e.getDepartment().getName(), e.getDepartmentalPurchaseCentre()!=null?e.getDepartmentalPurchaseCentre().getName():e.getRegionalOffice()!=null?e.getRegionalOffice().getName():null, code, name, start, end, days, stage, created, current, next, currentIndex + 1, timeline.size(), timeline, next != null, finalSanction, current != null, lo, reason, address, contact, linked);
    }
}
