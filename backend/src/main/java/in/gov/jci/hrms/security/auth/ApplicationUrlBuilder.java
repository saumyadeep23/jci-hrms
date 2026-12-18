package in.gov.jci.hrms.security.auth;

import in.gov.jci.hrms.config.HrmsPublicUrlProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/** Builds tokenized browser URLs from the one configured public HRMS origin. */
@Component
public class ApplicationUrlBuilder {
    private final HrmsPublicUrlProperties publicUrl;

    public ApplicationUrlBuilder(HrmsPublicUrlProperties publicUrl) { this.publicUrl = publicUrl; }

    public String passwordSetupUrl(String token) { return tokenUrl("setup-password", token); }
    public String passwordResetUrl(String token) { return tokenUrl("reset-password", token); }
    public String activationUrl(String token) { return tokenUrl("activate", token); }

    public String leaveForwardingUrl() {
        return UriComponentsBuilder.fromUri(publicUrl.publicUrl())
                .pathSegment("leave-approvals").build().encode().toUriString();
    }

    /** An ordinary authenticated in-app link - no token, since the viewer must sign in and the backend re-checks scope/permission anyway. */
    public String tdsReviewUrl(Long batchId) {
        return UriComponentsBuilder.fromUri(publicUrl.publicUrl())
                .pathSegment("tds-workspace")
                .queryParam("tab", "salary-review")
                .queryParam("batchId", batchId)
                .build().encode().toUriString();
    }

    private String tokenUrl(String path, String token) {
        return UriComponentsBuilder.fromUri(publicUrl.publicUrl())
                .pathSegment(path).queryParam("token", token).build().encode().toUriString();
    }
}
