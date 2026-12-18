package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Read-only workflow tracking for the HR attendance-period exception desk. */
@Service
public class AttendanceApprovalAuditService {
    public record Event(String action, String actor, String forwardedTo, String remarks, Instant at) {}
    public record Request(long id, String status, String stage, LocalDate from, LocalDate to,
                          String pendingWith, String designation, List<Event> events) {}
    private final JdbcTemplate jdbc;

    public AttendanceApprovalAuditService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public List<Request> history(int year, int month, String employeeCode, LocalDate date, String type) {
        if (!PayrollAttendancePeriod.of(year, month).contains(date)) {
            throw new BusinessRuleViolationException("The selected date is outside the attendance period.");
        }
        if ("LEAVE".equals(type)) {
            return jdbc.query("""
                    SELECT l.id, l.status, l.workflow_stage, l.start_date, l.end_date,
                           a.full_name AS pending_name, d.title AS designation
                    FROM leave_applications l JOIN employees e ON e.id = l.employee_id
                    LEFT JOIN employees a ON a.id = COALESCE(l.current_assigned_to, l.approver_employee_id)
                    LEFT JOIN designations d ON d.id = a.designation_id
                    WHERE e.employee_code = ? AND e.deleted_at IS NULL AND l.deleted_at IS NULL
                      AND ? BETWEEN l.start_date AND l.end_date
                    ORDER BY l.created_at DESC, l.id DESC
                    """, (rs, row) -> new Request(rs.getLong("id"), rs.getString("status"), rs.getString("workflow_stage"),
                    rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate(),
                    rs.getString("pending_name"), rs.getString("designation"), leaveEvents(rs.getLong("id"))), employeeCode, date);
        }
        if (!"REGULARIZATION".equals(type)) throw new BusinessRuleViolationException("Unknown approval type.");
        return jdbc.query("""
                SELECT r.id, r.approval_status, r.attendance_date, a.full_name AS pending_name, d.title AS designation
                FROM attendance_regularization_applications r JOIN employees e ON e.id = r.employee_id
                LEFT JOIN employees a ON a.id = r.designated_approver_id
                LEFT JOIN designations d ON d.id = a.designation_id
                WHERE e.employee_code = ? AND e.deleted_at IS NULL AND r.attendance_date = ?
                ORDER BY r.created_at DESC, r.id DESC
                """, (rs, row) -> new Request(rs.getLong("id"), rs.getString("approval_status"), null,
                rs.getDate("attendance_date").toLocalDate(), rs.getDate("attendance_date").toLocalDate(),
                rs.getString("pending_name"), rs.getString("designation"), regularizationEvents(rs.getLong("id"))), employeeCode, date);
    }

    private List<Event> leaveEvents(long id) {
        return jdbc.query("""
                SELECT h.action_type, a.full_name AS actor, f.full_name AS forwarded_to, h.remarks, h.created_at
                FROM leave_application_actions h LEFT JOIN employees a ON a.id = h.action_by
                LEFT JOIN employees f ON f.id = h.forwarded_to
                WHERE h.application_id = ? ORDER BY h.created_at, h.id
                """, (rs, row) -> new Event(rs.getString("action_type"), rs.getString("actor"),
                rs.getString("forwarded_to"), rs.getString("remarks"), rs.getTimestamp("created_at").toInstant()), id);
    }

    private List<Event> regularizationEvents(long id) {
        return jdbc.query("""
                SELECT h.event_type, COALESCE(a.full_name, h.actor_name) AS actor, h.detail, h.occurred_at
                FROM attendance_audit_events h LEFT JOIN employees a ON a.id = h.actor_employee_id
                WHERE h.reference_type = 'REGULARIZATION' AND h.reference_id = ?
                ORDER BY h.occurred_at, h.id
                """, (rs, row) -> new Event(rs.getString("event_type"), rs.getString("actor"), null,
                rs.getString("detail"), rs.getTimestamp("occurred_at").toInstant()), String.valueOf(id));
    }
}
