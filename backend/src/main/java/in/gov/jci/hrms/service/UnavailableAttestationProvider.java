package in.gov.jci.hrms.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Fail-closed stub - no Play Integrity / App Attest verification is wired in this codebase. ALWAYS
 * denies; never approves. Superseded by a real {@code @Primary} implementation when one is added
 * (name the bean so {@link ConditionalOnMissingBean} here stops matching - see this interface's
 * own javadoc).
 */
@Component
@Profile("!test")
@ConditionalOnMissingBean(name = "realAttestationProviderImpl")
public class UnavailableAttestationProvider implements AttestationProvider {
    @Override
    public AttestationResult verify(AttestationRequest request) {
        return AttestationResult.deny("ATTESTATION_PROVIDER_UNAVAILABLE");
    }
}
