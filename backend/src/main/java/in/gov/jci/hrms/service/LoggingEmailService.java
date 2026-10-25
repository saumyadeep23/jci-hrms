package in.gov.jci.hrms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;

/**
 * Default EmailService: logs at INFO instead of sending, active only when HRMS_SMTP_PASSWORD is
 * absent (see SmtpConfiguredCondition) - i.e. whenever no real mail provider is configured, which
 * is every environment except a developer machine that has opted into SmtpEmailService by setting
 * that variable. Never logs the email body (which, for onboarding, may carry an activation link
 * containing a query-string reference - logging it would defeat
 * ONBOARDING_SECURITY_REQUIREMENTS.md's token-never-logged requirement, even though the raw token
 * itself is never passed to this class - only the caller's already-built subject/body are, so
 * this stays a hard rule here too, not just relying on the caller's discipline).
 */
@Service
@Conditional(SmtpNotConfiguredCondition.class)
public class LoggingEmailService implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailService.class);

    @Override
    public void send(String toAddress, String subject, String body) {
        log.info("Email suppressed (no mail provider configured) - to={}, subject={}", toAddress, subject);
    }

    @Override
    public void sendWithAttachment(String toAddress, String subject, String body, byte[] attachmentBytes,
                                    String attachmentFilename, String attachmentContentType) {
        log.info("Email with attachment suppressed (no mail provider configured) - to={}, subject={}, attachment={} ({} bytes, {})",
                toAddress, subject, attachmentFilename, attachmentBytes != null ? attachmentBytes.length : 0, attachmentContentType);
    }
}
