package in.gov.jci.hrms.service;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * True only when HRMS_SMTP_PASSWORD is set in the OS environment. Checked directly via
 * {@link System#getenv(String)} rather than through Spring's {@code Environment}, so the value
 * never flows through property-placeholder resolution (no {@code /actuator/env} exposure, never
 * resolvable from application.yml) - see MailConfig javadoc for the same reasoning. Governs which
 * EmailService bean is active: {@link SmtpEmailService} here, {@link LoggingEmailService} (via
 * {@link SmtpNotConfiguredCondition}) otherwise.
 */
public final class SmtpConfiguredCondition implements Condition {

    static boolean isConfigured() {
        String password = System.getenv("HRMS_SMTP_PASSWORD");
        return password != null && !password.isBlank();
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return isConfigured();
    }
}
