package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.security.SecurityUtils;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class LeaveApplicationLogService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Set<String> GLOBAL_ROLES = Set.of("ROLE_CMD", "ROLE_DF", "ROLE_DIRECTOR_FINANCE",
            "ROLE_HR_ADMIN", "ROLE_HR_ADMIN_PERS");

    private static final String REPORT = """
            WITH applications AS (
                SELECT a.*, e.employee_code, e.full_name AS employee_name,
                       e.department_id, dept.name AS department,
                       CASE WHEN dpc.id IS NOT NULL THEN 'DPC-' || dpc.id ELSE 'RO-' || ro.id END AS posting_id,
                       coalesce(dpc.dpc_name, ro.ro_name) AS posting, lt.code AS leave_code,
                       coalesce(a.group_application_id::text, 'LV-' || a.id) AS application_key
                FROM leave_applications a
                JOIN employees e ON e.id = a.employee_id
                JOIN departments dept ON dept.id = e.department_id
                JOIN leave_types lt ON lt.id = a.leave_type_id
                LEFT JOIN dpc_master dpc ON dpc.id = e.dpc_id
                LEFT JOIN ro_master ro ON ro.id = e.ro_id
                LEFT JOIN ro_master controlling ON controlling.ro_code = dpc.ro_code
                WHERE a.deleted_at IS NULL AND a.status NOT IN ('DRAFT', 'CANCELLED') AND (%s)
            )
            SELECT coalesce(max((a.category_details ->> 'combinedLeaderId')::bigint)
                        FILTER (WHERE a.category_details ->> 'combinedWorkflow' = 'CL_RH_PERIOD_V1'), min(a.id)) AS application_id,
                   a.employee_id, a.employee_code, a.employee_name,
                   a.department_id, a.department, a.posting_id, a.posting,
                   string_agg(DISTINCT a.leave_code, ', ' ORDER BY a.leave_code) AS leave_types,
                   min(a.start_date) AS start_date, max(a.end_date) AS end_date, sum(a.total_days) AS leave_days,
                   (array_agg(a.status ORDER BY (a.id::text = a.category_details ->> 'combinedLeaderId') DESC NULLS LAST, a.id))[1] AS status,
                   (min(coalesce(sl.departure_at, a.outstation_departure_at)) AT TIME ZONE 'Asia/Kolkata')::date AS station_start,
                   (max(coalesce(sl.return_at, a.outstation_return_at)) AT TIME ZONE 'Asia/Kolkata')::date AS station_end,
                   string_agg(DISTINCT officer.name, ', ' ORDER BY officer.name) AS link_officer
            FROM applications a
            LEFT JOIN station_leave_requests sl ON sl.linked_leave_application_id = a.id AND sl.deleted_at IS NULL
            LEFT JOIN LATERAL (
                SELECT link.full_name AS name
                FROM leave_link_officer_assignments lo
                JOIN employees link ON link.id = lo.link_officer_employee_id
                WHERE lo.leave_application_id = a.id
                ORDER BY lo.id DESC LIMIT 1
            ) officer ON true
            GROUP BY a.application_key, a.employee_id, a.employee_code, a.employee_name,
                     a.department_id, a.department, a.posting_id, a.posting
            ORDER BY start_date DESC, application_id DESC
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final PostAuthorityResolver authorities;

    public LeaveApplicationLogService(NamedParameterJdbcTemplate jdbc, PostAuthorityResolver authorities) {
        this.jdbc = jdbc;
        this.authorities = authorities;
    }

    public record Row(long applicationId, long employeeId, String employeeCode, String employeeName,
                      long departmentId, String department, String postingId, String posting,
                      String leaveTypes, LocalDate startDate, LocalDate endDate, BigDecimal leaveDays,
                      String status, LocalDate stationStart, LocalDate stationEnd, Long stationDays,
                      String linkOfficer, boolean canWithdraw) {}

    public record AuditEvent(long id, long segmentId, Instant at, String action, String actor,
                             String forwardedTo, String remarks) {}

    public Row visibleApplication(Authentication authentication, long id) {
        return rows(authentication).stream().filter(row -> row.applicationId() == id).findFirst()
                .orElseThrow(() -> new AccessDeniedException("Leave application is outside your report scope"));
    }

    public List<AuditEvent> audit(Authentication authentication, long id) {
        Row visible = visibleApplication(authentication, id);
        return jdbc.query("""
                SELECT event.id, event.application_id, event.created_at, event.action_type, actor.full_name AS actor,
                       forwarded.full_name AS forwarded_to, event.remarks
                FROM leave_applications selected
                JOIN leave_applications segment ON segment.employee_id = selected.employee_id
                    AND (segment.id = selected.id OR segment.group_application_id = selected.group_application_id)
                JOIN leave_application_actions event ON event.application_id = segment.id
                JOIN employees actor ON actor.id = event.action_by
                LEFT JOIN employees forwarded ON forwarded.id = event.forwarded_to
                WHERE selected.id = :id AND selected.employee_id = :employee
                ORDER BY event.created_at, event.id
                """, Map.of("id", id, "employee", visible.employeeId()), (rs, index) ->
                new AuditEvent(rs.getLong("id"), rs.getLong("application_id"), rs.getTimestamp("created_at").toInstant(),
                        rs.getString("action_type"), rs.getString("actor"), rs.getString("forwarded_to"), rs.getString("remarks")));
    }

    public record Filters(List<Long> departments, List<String> postings, List<Long> employees,
                          List<YearMonth> months, List<String> leaveTypes, List<String> statuses) {
        public boolean matches(Row row) {
            return includes(departments, row.departmentId()) && includes(postings, row.postingId())
                    && includes(employees, row.employeeId()) && includes(statuses, row.status())
                    && (empty(leaveTypes) || Arrays.stream(row.leaveTypes().split(", ")).anyMatch(leaveTypes::contains))
                    && (empty(months) || months.stream().anyMatch(month ->
                    !row.startDate().isAfter(month.atEndOfMonth()) && !row.endDate().isBefore(month.atDay(1))));
        }

        private static boolean empty(List<?> values) { return values == null || values.isEmpty(); }
        private static <T> boolean includes(List<T> values, T value) { return empty(values) || values.contains(value); }
    }

    private record Scope(boolean global, List<Long> departments, List<Long> regions) {
        boolean allowed() { return global || !departments.isEmpty() || !regions.isEmpty(); }
    }

    public boolean canView(Authentication authentication) {
        return scope(authentication).allowed();
    }

    public List<Row> rows(Authentication authentication) {
        Scope scope = scope(authentication);
        if (!scope.allowed()) throw new AccessDeniedException("Leave Application Log access is required");

        List<String> predicates = new ArrayList<>();
        Map<String, Object> parameters = new HashMap<>();
        if (!scope.departments().isEmpty()) {
            predicates.add("e.department_id IN (:departments)");
            parameters.put("departments", scope.departments());
        }
        if (!scope.regions().isEmpty()) {
            predicates.add("(CASE WHEN dpc.id IS NOT NULL THEN controlling.id ELSE ro.id END) IN (:regions)");
            parameters.put("regions", scope.regions());
        }
        String visibility = scope.global() ? "true" : String.join(" OR ", predicates);
        return jdbc.query(REPORT.formatted(visibility), parameters, this::mapRow);
    }

    private Scope scope(Authentication authentication) {
        if (authentication.getAuthorities().stream().anyMatch(a -> GLOBAL_ROLES.contains(a.getAuthority()))) {
            return new Scope(true, List.of(), List.of());
        }
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        if (employeeId == null) return new Scope(false, List.of(), List.of());
        LocalDate today = LocalDate.now(IST);
        List<Long> departments = jdbc.queryForList("SELECT id FROM departments WHERE deleted_at IS NULL", Map.of(), Long.class);
        boolean executive = holds(employeeId, PostAuthorityType.HEAD_OF_ORGANISATION, PostAuthorityResolver.ScopeKey.NONE, today)
                || jdbc.queryForList("SELECT id FROM departments WHERE deleted_at IS NULL AND upper(name) LIKE '%FINANCE%'",
                Map.of(), Long.class).stream().anyMatch(id -> holds(employeeId, PostAuthorityType.DIRECTOR,
                PostAuthorityResolver.ScopeKey.department(id), today));
        if (executive) return new Scope(true, List.of(), List.of());

        List<Long> headedDepartments = departments.stream().filter(id -> holds(employeeId, PostAuthorityType.HOD,
                PostAuthorityResolver.ScopeKey.department(id), today)).toList();
        List<Long> regions = jdbc.queryForList("SELECT id FROM ro_master WHERE deleted_at IS NULL AND office_type <> 'HEAD_OFFICE'",
                Map.of(), Long.class).stream().filter(id -> holds(employeeId, PostAuthorityType.REGIONAL_MANAGER,
                PostAuthorityResolver.ScopeKey.regionalOffice(id), today)).toList();
        return new Scope(false, headedDepartments, regions);
    }

    private boolean holds(Long employeeId, PostAuthorityType type, PostAuthorityResolver.ScopeKey key, LocalDate date) {
        var resolution = authorities.resolve(type, key, date);
        return resolution.isResolved() && Objects.equals(employeeId, resolution.holder().getId());
    }

    private Row mapRow(ResultSet rs, int index) throws SQLException {
        LocalDate start = rs.getObject("start_date", LocalDate.class);
        String status = rs.getString("status");
        LocalDate stationStart = rs.getObject("station_start", LocalDate.class);
        LocalDate stationEnd = rs.getObject("station_end", LocalDate.class);
        Long stationDays = stationStart == null || stationEnd == null ? null : ChronoUnit.DAYS.between(stationStart, stationEnd);
        return new Row(rs.getLong("application_id"), rs.getLong("employee_id"), rs.getString("employee_code"),
                rs.getString("employee_name"), rs.getLong("department_id"), rs.getString("department"),
                rs.getString("posting_id"), rs.getString("posting"), rs.getString("leave_types"),
                start, rs.getObject("end_date", LocalDate.class), rs.getBigDecimal("leave_days"),
                status, stationStart, stationEnd, stationDays, rs.getString("link_officer"),
                "APPROVED".equals(status) && start.isAfter(LocalDate.now(IST)));
    }
}
