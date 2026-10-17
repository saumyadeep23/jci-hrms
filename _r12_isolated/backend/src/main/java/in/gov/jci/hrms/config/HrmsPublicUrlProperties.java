package in.gov.jci.hrms.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.Locale;

/** Canonical browser-facing HRMS origin. It is configuration, never business data. */
@Component
@ConfigurationProperties(prefix = "hrms")
public class HrmsPublicUrlProperties implements InitializingBean {
    private static final Logger log = LoggerFactory.getLogger(HrmsPublicUrlProperties.class);
    private String publicUrl;
    private final Environment environment;
    private URI normalizedPublicUrl;

    @Autowired
    public HrmsPublicUrlProperties(Environment environment) {
        this.environment = environment;
    }

    public String getPublicUrl() { return publicUrl; }
    public void setPublicUrl(String publicUrl) { this.publicUrl = publicUrl; }
    public URI publicUrl() { return normalizedPublicUrl; }

    @Override
    public void afterPropertiesSet() {
        normalizedPublicUrl = validate(publicUrl, isLocalDevelopment(environment), isProduction(environment));
        log.info("HRMS public origin resolved to {}", normalizedPublicUrl);
    }

    static URI validate(String configured, boolean localDevelopment, boolean production) {
        if (configured == null || configured.isBlank()) {
            // Vite's zero-setup local development server is HTTP on localhost:5173. Browsers treat
            // localhost as trustworthy for development secure-context APIs; LAN/device testing is the
            // explicit HTTPS mode documented in DEPLOYMENT.md.
            if (localDevelopment) return URI.create("http://localhost:5173");
            throw new IllegalStateException("HRMS_PUBLIC_URL must be configured outside local development. Refusing to start.");
        }
        final URI uri;
        try { uri = URI.create(configured.trim()); }
        catch (IllegalArgumentException ex) { throw new IllegalStateException("HRMS_PUBLIC_URL must be a valid absolute HTTP(S) origin.", ex); }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!uri.isAbsolute() || uri.getHost() == null || !(scheme.equals("http") || scheme.equals("https"))
                || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null
                || (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !uri.getRawPath().equals("/"))) {
            throw new IllegalStateException("HRMS_PUBLIC_URL must be an absolute HTTP(S) origin without path, query, fragment, or user-info.");
        }
        if (production && !scheme.equals("https")) {
            throw new IllegalStateException("HRMS_PUBLIC_URL must use HTTPS in a production profile. Refusing to start.");
        }
        return URI.create(scheme + "://" + uri.getAuthority());
    }

    private static boolean isProduction(Environment environment) {
        for (String profile : environment.getActiveProfiles()) {
            String normalized = profile.trim().toLowerCase(Locale.ROOT);
            if (normalized.equals("prod") || normalized.equals("production")) return true;
        }
        return false;
    }

    private static boolean isLocalDevelopment(Environment environment) {
        String[] profiles = environment.getActiveProfiles();
        if (profiles.length == 0) return true;
        for (String profile : profiles) {
            String normalized = profile.trim().toLowerCase(Locale.ROOT);
            if (!(normalized.equals("local") || normalized.equals("dev") || normalized.equals("test"))) return false;
        }
        return true;
    }
}
