package in.gov.jci.hrms.service;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.util.UUID;

/** Test-only Release 13 adapter. It is never present in a production profile. */
@Component
@Profile("test")
public class TestSeniorityAdapter implements RpSenioritySnapshotVerifier {
    private final java.util.Map<UUID, java.util.List<SeniorityCandidateDTO>> candidates = new java.util.concurrent.ConcurrentHashMap<>();
    @Override public boolean isAuthoritative(UUID versionId) { return versionId != null; }
    @Override public java.util.List<SeniorityCandidateDTO> getActiveCandidates(UUID versionId, java.time.Instant cutOffDate) { return candidates.getOrDefault(versionId, java.util.List.of()); }
    public void register(UUID versionId, java.util.List<SeniorityCandidateDTO> values) { candidates.put(versionId, java.util.List.copyOf(values)); }
}
