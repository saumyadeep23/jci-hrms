package in.gov.jci.hrms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Durable, bounded retry. Row locks prevent competing instances sending the same queued row. */
@Service
public class LeaveForwardingEmailDispatcher {
    private static final Logger log = LoggerFactory.getLogger(LeaveForwardingEmailDispatcher.class);
    private final JdbcTemplate jdbc;
    private final EmailService email;

    public LeaveForwardingEmailDispatcher(JdbcTemplate jdbc, EmailService email) {
        this.jdbc = jdbc;
        this.email = email;
    }

    @Scheduled(fixedDelayString = "${hrms.leave.forwarding-email.poll-ms:60000}")
    @Transactional
    public void dispatch() {
        // Suppression is not delivery: keep queued messages until SMTP is configured.
        if (email instanceof LoggingEmailService) return;
        var pending = jdbc.query("""
                SELECT id, recipient, subject, body FROM leave_forwarding_email_queue
                WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (rs, row) -> new Message(rs.getLong("id"), rs.getString("recipient"),
                rs.getString("subject"), rs.getString("body")));
        for (Message message : pending) {
            try {
                email.send(message.recipient(), message.subject(), message.body());
            } catch (RuntimeException ex) {
                jdbc.update("""
                        UPDATE leave_forwarding_email_queue SET attempts = attempts + 1,
                        status = CASE WHEN attempts + 1 >= 5 THEN 'FAILED' ELSE 'PENDING' END,
                        next_attempt_at = CURRENT_TIMESTAMP + INTERVAL '5 minutes' WHERE id = ?
                        """, message.id());
                log.warn("Leave forwarding email delivery failed; queue id={}", message.id());
                continue;
            }
            jdbc.update("""
                    UPDATE leave_forwarding_email_queue SET status = 'SENT', attempts = attempts + 1,
                    sent_at = CURRENT_TIMESTAMP WHERE id = ?
                    """, message.id());
        }
    }

    private record Message(long id, String recipient, String subject, String body) { }
}
