package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.security.auth.ApplicationUrlBuilder;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

/** Queue insertion participates in forwarding's transaction; rolled-back forwards cannot send mail. */
@Service
public class LeaveForwardingNotificationService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private final JdbcTemplate jdbc;
    private final ApplicationUrlBuilder urls;

    public LeaveForwardingNotificationService(JdbcTemplate jdbc, ApplicationUrlBuilder urls) {
        this.jdbc = jdbc;
        this.urls = urls;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(List<LeaveApplication> applications, Employee actor, String remarks) {
        LeaveApplication first = applications.getFirst();
        Employee recipient = first.getCurrentAssignedTo();
        String address = recipient.getOfficialEmail();
        if (address == null || address.isBlank()) address = recipient.getPersonalEmail();
        if (address != null) address = address.trim();
        String subject = "JCI HRMS - Leave forwarded for action - LV-" + first.getId();
        String body = body(applications, actor, remarks, urls.leaveForwardingUrl());
        jdbc.update("""
                INSERT INTO leave_forwarding_email_queue(application_id, recipient, subject, body, status)
                VALUES (?, ?, ?, ?, ?)
                """, first.getId(), address, subject, body,
                address == null || address.isBlank() ? "NO_ADDRESS" : "PENDING");
    }

    static String body(List<LeaveApplication> applications, Employee actor, String remarks, String url) {
        LeaveApplication first = applications.getFirst();
        StringBuilder rows = new StringBuilder();
        for (LeaveApplication a : applications) {
            rows.append("<tr><td>LV-").append(a.getId()).append("</td><td>")
                    .append(escape(a.getLeaveType().getName())).append("</td><td>")
                    .append(DATE.format(a.getStartDate())).append("</td><td>")
                    .append(DATE.format(a.getEndDate())).append("</td><td>")
                    .append(escape(a.getTotalDays())).append("</td><td>")
                    .append(escape(a.getLeaveSession())).append("</td></tr>");
        }
        return """
                <div style="font-family:Arial,Helvetica,sans-serif;color:#1e293b;max-width:760px">
                <h2>JCI HRMS — Leave forwarded for action</h2>
                <p>Dear %s,</p>
                <p>A leave application has been recommended and forwarded to you by %s.
                Please review it and take the action available to you in HRMS.</p>
                <p><strong>Applicant:</strong> %s (%s)</p>
                <table border="1" cellpadding="8" cellspacing="0" style="border-collapse:collapse">
                <tr><th>Reference</th><th>Leave type</th><th>From</th><th>To</th><th>Days</th><th>Session</th></tr>
                %s</table>
                <p><strong>Forwarding remarks:</strong><br>%s</p>
                <p><a href="%s">Open Sanction / Forwarding Workbench</a></p>
                <p>Sign in to HRMS and open Leave Management → Sanction / Forwarding Workbench.
                Access is subject to your current assignment. For office-network access, connect to the office network.</p>
                <p>This email is an intimation of forwarding. The application remains pending until a decision is recorded in HRMS.</p>
                <p>Regards,<br>The Jute Corporation of India Ltd.<br>HRMS — Automated Notification</p>
                </div>
                """.formatted(escape(first.getCurrentAssignedTo().displayName()), escape(actor.displayName()),
                escape(first.getEmployee().displayName()), escape(first.getEmployee().getEmployeeCode()), rows,
                escape(remarks == null || remarks.isBlank() ? "No remarks recorded." : remarks)
                        .replace("\n", "<br>"), escape(url));
    }

    private static String escape(Object value) {
        return HtmlUtils.htmlEscape(value == null ? "—" : value.toString());
    }
}
