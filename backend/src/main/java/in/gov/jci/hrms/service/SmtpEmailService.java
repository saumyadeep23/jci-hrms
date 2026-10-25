package in.gov.jci.hrms.service;

import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Real SMTP-backed EmailService, active only when HRMS_SMTP_PASSWORD is set (see
 * {@link SmtpConfiguredCondition}) - otherwise {@link LoggingEmailService} remains the default so
 * the app keeps starting with zero mail setup. Sends HTML email via the JavaMailSender that
 * {@code MailConfig} builds from hrms.mail.* (Google Workspace SMTP, smtp.gmail.com:587,
 * STARTTLS); the password itself never passes through this class - MailConfig reads it straight
 * from the OS environment into the JavaMailSender bean.
 */
@Service
@Conditional(SmtpConfiguredCondition.class)
public class SmtpEmailService implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailService.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public SmtpEmailService(JavaMailSender mailSender, @Value("${hrms.mail.from-address}") String fromAddress) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Override
    public void send(String toAddress, String subject, String body) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress);
            helper.setTo(toAddress);
            helper.setSubject(subject);
            helper.setText(body, true);
        } catch (jakarta.mail.MessagingException e) {
            throw new MailPreparationException("Failed to build email to " + toAddress, e);
        }
        try {
            mailSender.send(message);
        } catch (MailException e) {
            // Never log the body (may carry an onboarding activation link - see
            // LoggingEmailService's equivalent rule); MailException's own message is safe to log,
            // it surfaces host/recipient/protocol errors from JavaMail, never the SMTP password.
            log.error("Failed to send email to={}, subject={}", toAddress, subject, e);
            throw e;
        }
    }

    @Override
    public void sendWithAttachment(String toAddress, String subject, String body, byte[] attachmentBytes,
                                    String attachmentFilename, String attachmentContentType) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress);
            helper.setTo(toAddress);
            helper.setSubject(subject);
            helper.setText(body, true);
            helper.addAttachment(attachmentFilename, new ByteArrayResource(attachmentBytes), attachmentContentType);
        } catch (jakarta.mail.MessagingException e) {
            throw new MailPreparationException("Failed to build email with attachment to " + toAddress, e);
        }
        try {
            mailSender.send(message);
        } catch (MailException e) {
            // Never log the body - see send()'s own rule.
            log.error("Failed to send email with attachment to={}, subject={}, attachment={}", toAddress, subject, attachmentFilename, e);
            throw e;
        }
    }
}
