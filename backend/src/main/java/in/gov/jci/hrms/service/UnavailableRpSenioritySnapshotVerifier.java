package in.gov.jci.hrms.service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import java.util.UUID;
/** Fail-closed stub; superseded by Release 13 SeniorityRegisterAdapterImpl when present. */
@Component
@Profile("!test")
@ConditionalOnMissingBean(name = "seniorityRegisterAdapterImpl")
public class UnavailableRpSenioritySnapshotVerifier implements RpSenioritySnapshotVerifier {
    @Override public boolean isAuthoritative(UUID versionId) { return false; }
    @Override public java.util.List<SeniorityCandidateDTO> getActiveCandidates(UUID versionId, java.time.Instant cutOffDate) { throw new IllegalStateException("Release 13 seniority register is unavailable"); }
}
