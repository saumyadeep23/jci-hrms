package in.gov.jci.hrms.service;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import java.util.UUID;
/** Fail closed until Release 13 supplies its authoritative seniority-register adapter. */
@Component
@Profile("!test")
public class UnavailableRpSenioritySnapshotVerifier implements RpSenioritySnapshotVerifier {
    @Override public boolean isAuthoritative(UUID versionId) { return false; }
    @Override public java.util.List<SeniorityCandidateDTO> getActiveCandidates(UUID versionId, java.time.Instant cutOffDate) { throw new IllegalStateException("Release 13 seniority register is unavailable"); }
}
