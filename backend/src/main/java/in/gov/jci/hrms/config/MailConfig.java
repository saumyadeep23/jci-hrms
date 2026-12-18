package in.gov.jci.hrms.config;

import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Builds the {@link JavaMailSender} used by {@code SmtpEmailService}. Host/port/username/
 * from-address are non-secret and come from hrms.mail.* (application.yml, overridable via the
 * usual {@code ${VAR:default}} env-var pattern used throughout this file). The SMTP password is
 * deliberately read straight from the OS environment via {@link System#getenv(String)} instead -
 * it never passes through Spring's Environment/property-placeholder machinery, so it can't be
 * exposed via {@code /actuator/env}, never gets resolved into application.yml, and is never
 * logged. Building this bean is cheap and side-effect-free (JavaMailSenderImpl doesn't connect
 * until {@code send()} is called), so it's created unconditionally; whether it's actually used is
 * decided by {@code SmtpConfiguredCondition}, which governs which EmailService bean
 * (SmtpEmailService vs. the LoggingEmailService fallback) gets registered.
 */
@Configuration
public class MailConfig {

    @Bean
    JavaMailSender javaMailSender(
            @Value("${hrms.mail.host}") String host,
            @Value("${hrms.mail.port}") int port,
            @Value("${hrms.mail.username}") String username) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setUsername(username);
        sender.setPassword(System.getenv("HRMS_SMTP_PASSWORD"));
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());

        Properties mailProperties = sender.getJavaMailProperties();
        mailProperties.put("mail.transport.protocol", "smtp");
        mailProperties.put("mail.smtp.auth", "true");
        mailProperties.put("mail.smtp.starttls.enable", "true");
        mailProperties.put("mail.smtp.starttls.required", "true");
        mailProperties.put("mail.smtp.connectiontimeout", "10000");
        mailProperties.put("mail.smtp.timeout", "10000");
        mailProperties.put("mail.smtp.writetimeout", "10000");
        return sender;
    }
}
