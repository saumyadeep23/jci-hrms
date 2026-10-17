package in.gov.jci.hrms.service;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Negation of {@link SmtpConfiguredCondition}, kept as its own class so exactly one of {@link SmtpEmailService} / {@link LoggingEmailService} is ever registered as the EmailService bean. */
public final class SmtpNotConfiguredCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return !SmtpConfiguredCondition.isConfigured();
    }
}
