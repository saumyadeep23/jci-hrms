package in.gov.jci.hrms.ipr;

import in.gov.jci.hrms.service.EmailService;
import in.gov.jci.hrms.service.LoggingEmailService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IprEmailDispatcher {
    private final JdbcTemplate jdbc;
    private final EmailService email;
    public IprEmailDispatcher(JdbcTemplate jdbc,EmailService email) {this.jdbc=jdbc;this.email=email;}
    @Scheduled(fixedDelayString="${hrms.ipr.email.poll-ms:10000}")
    @Transactional
    public void dispatch() {
        if(email instanceof LoggingEmailService) return;
        var rows=jdbc.queryForList("SELECT id,recipient,subject,body FROM ipr_email_queue WHERE status='PENDING' AND next_attempt_at<=CURRENT_TIMESTAMP ORDER BY id LIMIT 10 FOR UPDATE SKIP LOCKED");
        for(var row:rows) {
            try { email.send((String)row.get("recipient"),(String)row.get("subject"),IprEmailTemplate.render((String)row.get("subject"),(String)row.get("body"))); }
            catch(RuntimeException ex) {
                jdbc.update("UPDATE ipr_email_queue SET attempts=attempts+1,status=CASE WHEN attempts+1>=5 THEN 'FAILED' ELSE 'PENDING' END,next_attempt_at=CURRENT_TIMESTAMP+INTERVAL '5 minutes' WHERE id=?",row.get("id"));
                continue;
            }
            jdbc.update("UPDATE ipr_email_queue SET status='SENT',attempts=attempts+1,sent_at=CURRENT_TIMESTAMP WHERE id=?",row.get("id"));
        }
    }
}
