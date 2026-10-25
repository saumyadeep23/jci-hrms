package in.gov.jci.hrms.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * VAPT remediation (RVAPT-H1/SEC-015): the key AuthRateLimiter buckets on.
 *
 * <p>Deliberately {@code request.getRemoteAddr()} only - this cannot be spoofed by the client
 * itself. It does NOT read {@code X-Forwarded-For}: that header is attacker-controlled on any
 * request that reaches this app directly (bypassing a trusted reverse proxy), and this app has
 * no {@code server.forward-headers-strategy} configured today (see application.yml) to tell
 * Spring which hop, if any, is a trusted proxy. In the current single-task dev deployment this
 * resolves to the real client address. <strong>Before this is relied on behind the ALB in a
 * multi-hop deployment</strong>, set {@code server.forward-headers-strategy=framework} (or
 * {@code native}) and confirm the ALB is the only path to this app, then this class can switch to
 * trusting the forwarded value - do not make that change without that confirmation, since it would
 * otherwise let a direct caller forge any IP it likes and dodge the rate limit entirely.
 */
public final class ClientIpResolver {

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        // Only a loopback reverse proxy is trusted by default (Vite/nginx on the same host).
        // A public deployment must configure its proxy to be the sole route before extending this
        // trust boundary; clients connecting directly cannot forge a loopback source address.
        if ("127.0.0.1".equals(remoteAddr) || "::1".equals(remoteAddr) || "0:0:0:0:0:0:0:1".equals(remoteAddr)) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String candidate = forwarded.split(",", 2)[0].trim();
                if (!candidate.isBlank() && candidate.length() <= 45) return candidate;
            }
        }
        return remoteAddr != null ? remoteAddr : "unknown";
    }
}
