package in.gov.jci.hrms.security.auth;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * HTML email bodies for the session-concurrency/account-lockout security notifications (distinct
 * from PasswordAuthEmails, which is scoped to the two PasswordCredentialToken link emails). IP
 * address and user-agent are attacker-influenced request data embedded into an HTML email body -
 * always passed through {@link #escape} first, never interpolated raw.
 */
final class LoginSecurityEmails {

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter
            .ofPattern("dd MMM yyyy, hh:mm:ss a 'IST'")
            .withZone(ZoneId.of("Asia/Kolkata"));

    private LoginSecurityEmails() {
    }

    record Content(String subject, String html) {
    }

    static Content concurrentSessionAttempt(Instant at, String ipAddress, String deviceLocation, String userAgent) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#14532d">JCI HRMS — Security Notice</h2>
                  <p>A sign-in attempt for your HRMS account was made while you already have an active session elsewhere.</p>
                  <table style="font-size:13px;color:#475569;margin:16px 0">
                    <tr><td style="padding:2px 8px 2px 0">Time</td><td>%s</td></tr>
                    <tr><td style="padding:2px 8px 2px 0">IP address</td><td>%s</td></tr>
                    <tr><td style="padding:2px 8px 2px 0">Device location</td><td>%s</td></tr>
                    <tr><td style="padding:2px 8px 2px 0">Browser/device</td><td>%s</td></tr>
                  </table>
                  <p>If this was you on another device, no action is needed - sign out of the other session first, then sign in again.</p>
                  <p style="font-size:12px;color:#94a3b8">If you do not recognize this activity, reset your password immediately using "Forgot Password" on the HRMS sign-in page, or contact your JCI IT/HRMS administrator.</p>
                </div>
                """.formatted(TIMESTAMP_FORMAT.format(at), escape(ipAddress), escape(deviceLocation), escape(userAgent));
        return new Content("JCI HRMS — Sign-in attempted while your session is active", html);
    }

    static Content failedAttemptWarning(Instant at, String ipAddress, int remainingAttemptsBeforeLock) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#b45309">JCI HRMS — Security Warning</h2>
                  <p>There have been several unsuccessful sign-in attempts on your HRMS account.</p>
                  <table style="font-size:13px;color:#475569;margin:16px 0">
                    <tr><td style="padding:2px 8px 2px 0">Time</td><td>%s</td></tr>
                    <tr><td style="padding:2px 8px 2px 0">IP address</td><td>%s</td></tr>
                  </table>
                  <p><strong>%d more unsuccessful attempt(s) will lock your account.</strong></p>
                  <p style="font-size:12px;color:#94a3b8">If this was not you, reset your password now using "Forgot Password" on the HRMS sign-in page, or contact your JCI IT/HRMS administrator.</p>
                </div>
                """.formatted(TIMESTAMP_FORMAT.format(at), escape(ipAddress), remainingAttemptsBeforeLock);
        return new Content("JCI HRMS — Repeated unsuccessful sign-in attempts on your account", html);
    }

    static Content accountLocked(Instant at) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#b91c1c">JCI HRMS — Account Locked</h2>
                  <p>Your HRMS account was locked after repeated unsuccessful sign-in attempts.</p>
                  <table style="font-size:13px;color:#475569;margin:16px 0">
                    <tr><td style="padding:2px 8px 2px 0">Locked at</td><td>%s</td></tr>
                  </table>
                  <p>To regain access, use "Forgot Password" on the HRMS sign-in page - completing a password reset also unlocks your account. You can also contact your JCI IT/HRMS administrator for assistance.</p>
                </div>
                """.formatted(TIMESTAMP_FORMAT.format(at));
        return new Content("JCI HRMS — Your account has been locked", html);
    }

    static Content accountUnlocked(Instant at, String method) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#14532d">JCI HRMS — Account Unlocked</h2>
                  <p>Your HRMS account has been unlocked and you can sign in again.</p>
                  <table style="font-size:13px;color:#475569;margin:16px 0">
                    <tr><td style="padding:2px 8px 2px 0">Time</td><td>%s</td></tr>
                    <tr><td style="padding:2px 8px 2px 0">Unlocked via</td><td>%s</td></tr>
                  </table>
                  <p style="font-size:12px;color:#94a3b8">Did not expect this? Contact your JCI IT/HRMS administrator.</p>
                </div>
                """.formatted(TIMESTAMP_FORMAT.format(at), escape(method));
        return new Content("JCI HRMS — Your account has been unlocked", html);
    }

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
