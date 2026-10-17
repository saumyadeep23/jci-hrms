package in.gov.jci.hrms.security.auth;

/**
 * HTML email bodies for the two PasswordCredentialToken purposes. The raw token only ever appears
 * embedded in the returned URL string - callers must pass that straight to EmailService and never
 * separately log/print it (both EmailService implementations already treat the whole body as
 * never-logged, but this class doesn't rely on that alone: nothing here returns the token on its
 * own).
 */
final class PasswordAuthEmails {

    private PasswordAuthEmails() {
    }

    record Content(String subject, String html) {
    }

    static Content initialSetup(String setupUrl) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#14532d">JCI HRMS</h2>
                  <p>An HRMS login account has been provisioned for you. Use the button below to create your password.</p>
                  <p style="text-align:center;margin:32px 0">
                    <a href="%s" style="background:#14532d;color:#ffffff;text-decoration:none;padding:12px 28px;border-radius:6px;font-weight:600;display:inline-block">Create HRMS Password</a>
                  </p>
                  <ul style="font-size:13px;color:#475569">
                    <li>This link is valid for 24 hours.</li>
                    <li>This link can be used only once.</li>
                    <li>You choose your own password - JCI HRMS never assigns or knows it.</li>
                  </ul>
                  <p style="font-size:12px;color:#94a3b8">Did not expect this email? Contact your JCI IT/HRMS administrator - no action is needed if you take no action.</p>
                </div>
                """.formatted(setupUrl);
        return new Content("JCI HRMS — Create Your Login Password", html);
    }

    static Content passwordReset(String resetUrl) {
        String html = """
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:480px;margin:0 auto;color:#1e293b">
                  <h2 style="color:#14532d">JCI HRMS</h2>
                  <p>A password reset was requested for your HRMS account. Use the button below to choose a new password.</p>
                  <p style="text-align:center;margin:32px 0">
                    <a href="%s" style="background:#14532d;color:#ffffff;text-decoration:none;padding:12px 28px;border-radius:6px;font-weight:600;display:inline-block">Reset HRMS Password</a>
                  </p>
                  <ul style="font-size:13px;color:#475569">
                    <li>This link is valid for 24 hours.</li>
                    <li>This link can be used only once.</li>
                  </ul>
                  <p style="font-size:12px;color:#94a3b8">Didn't request this? Contact your JCI IT/HRMS administrator - your password has not been changed.</p>
                </div>
                """.formatted(resetUrl);
        return new Content("JCI HRMS — Reset Your Login Password", html);
    }
}
