package in.gov.jci.hrms.service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * "Action required: Salary TDS preparation" email, sent once a PayrollBatchCalculationAttempt is
 * durably claimed (INITIATED), before computation starts - see PayrollBatchCalculationAttemptService.
 * Same convention as LoginSecurityEmails: a non-instantiable static template builder returning
 * {@link Content}, with every interpolated value passed through {@link #escape} since an actor's
 * display name is attacker-influenceable the same way an IP/user-agent is there.
 */
final class PayrollTdsNotificationEmails {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm:ss a 'IST'").withZone(IST);

    private PayrollTdsNotificationEmails() {
    }

    record Content(String subject, String html) {
    }

    static Content salaryTdsPreparationRequired(int salMonth, int salYear, String batchReference,
                                                  String actorName, Instant initiatedAt, String reviewUrl) {
        String monthName = java.time.Month.of(salMonth).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        String subject = "Action required: Salary TDS preparation — %s %d — %s".formatted(monthName, salYear, escape(batchReference));

        String html = """
                <p>Dear Finance Team,</p>
                <p>The payroll batch run for %s %d has been initiated.</p>
                <p>Please complete Salary TDS Preparation in the TDS Workspace once the salary batch run completes successfully, and ensure that TDS approval is completed before salary finalisation.</p>
                <p>
                Batch: %s<br>
                Office/Scope: All JCI<br>
                Salary period: %s %d<br>
                Initiated by: %s<br>
                Initiated at: %s
                </p>
                <p><a href="%s">Open Salary TDS Review</a></p>
                <p>This is an automated HRMS notification.</p>
                """.formatted(monthName, salYear, escape(batchReference), monthName, salYear,
                escape(actorName), TIMESTAMP_FORMAT.format(initiatedAt), reviewUrl);

        return new Content(subject, html);
    }

    /** Attacker/user-influenced fields (actor display name, batch reference) must never be interpolated raw - same rule as LoginSecurityEmails.escape. */
    private static String escape(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        String truncated = value.length() > 200 ? value.substring(0, 200) : value;
        return truncated
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
