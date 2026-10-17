package in.gov.jci.hrms.security.onboarding;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** HTML email content only; tokenized URLs are supplied by ApplicationUrlBuilder and never logged. */
final class OnboardingEmails {
    private static final ZoneId JCI_TIME_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter ACTIVATION_TIME = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss 'Hours'");
    private OnboardingEmails() { }

    record Content(String subject, String html) { }

    static Content activation(String activationUrl, long validityHours) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#14532d">JCI HRMS</h2>
                  <p>Your HRMS account is ready for activation. Use the button below to continue securely.</p>
                  <p style="text-align:center;margin:32px 0"><a href="%s" style="background:#14532d;color:#ffffff;text-decoration:none;padding:12px 28px;border-radius:6px;font-weight:600;display:inline-block">Activate HRMS Account</a></p>
                  <ul style="font-size:13px;color:#475569"><li>This link is valid for %d hours.</li><li>This link can be used only once.</li></ul>
                  <p style="font-size:12px;color:#94a3b8">Did not expect this email? Contact your JCI IT/HRMS administrator.</p>
                </div>
                """.formatted(activationUrl, validityHours);
        return new Content("JCI HRMS — Activate Your Account", html);
    }

    static Content activationConfirmation(String officialEmail, String employeeName, String designation, Instant activatedAt) {
        String safeDesignation = designation == null || designation.isBlank() ? "Designation unavailable" : designation;
        String when = ACTIVATION_TIME.format(activatedAt.atZone(JCI_TIME_ZONE));
        String sentence = "The HRMS account associated with " + officialEmail + ", which you provisioned for "
                + employeeName + ", " + safeDesignation + ", was activated at " + when + ".";
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:560px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#14532d">JCI HRMS</h2>
                  <p>%s</p>
                  <p style="font-size:12px;color:#64748b">This is an automated activation confirmation.</p>
                </div>
                """.formatted(escape(sentence));
        return new Content("JCI HRMS — Account Activation Confirmed", html);
    }

    private static String escape(String text) { return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
}
