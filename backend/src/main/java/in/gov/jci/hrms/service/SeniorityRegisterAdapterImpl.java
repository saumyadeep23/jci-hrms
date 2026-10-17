package in.gov.jci.hrms.service;

import in.gov.jci.hrms.repository.SeniorityRegisterRepository;
import in.gov.jci.hrms.repository.SeniorityRegisterVersionRepository;
import in.gov.jci.hrms.repository.SeniorityVersionEntryRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Release 13 authoritative seniority register adapter. Replaces the unavailable stub for !test profile. */
@Component
@Primary
@Profile("!test")
public class SeniorityRegisterAdapterImpl implements RpSenioritySnapshotVerifier {

    private final SeniorityRegisterVersionRepository versionRepo;
    private final SeniorityVersionEntryRepository entryRepo;

    public SeniorityRegisterAdapterImpl(SeniorityRegisterVersionRepository versionRepo,
                                        SeniorityVersionEntryRepository entryRepo) {
        this.versionRepo = versionRepo; this.entryRepo = entryRepo;
    }

    @Override
    public boolean isAuthoritative(UUID versionId) {
        if (versionId == null) return false;
        return versionRepo.findById(versionId)
                .filter(v -> "FINAL".equals(v.getVersionType()))
                .filter(v -> {
                    var reg = v.getRegister();
                    return versionId.equals(reg.getFinalVersionId()) &&
                           reg.getStatus() == in.gov.jci.hrms.entity.SeniorityRegisterStatus.FINAL_PUBLISHED;
                })
                .isPresent();
    }

    @Override
    public List<SeniorityCandidateDTO> getActiveCandidates(UUID versionId, Instant cutOffDate) {
        if (!isAuthoritative(versionId))
            throw new IllegalStateException("Version " + versionId + " is not a final-published authoritative seniority register");
        return entryRepo.findByVersion_IdOrderBySeniorityRank(versionId).stream()
                .filter(e -> "ELIGIBLE".equals(e.getEligibilityStatus()))
                .filter(e -> !e.getRegularAppointmentDate().isAfter(cutOffDate.atZone(ZoneId.of("Asia/Kolkata")).toLocalDate()))
                .map(e -> new SeniorityCandidateDTO(
                        e.getEmployee().getId(), e.getEmployee().getEmployeeCode(),
                        e.getEmployee().getFullName(), e.getSeniorityRank(),
                        "ELIGIBLE", e.getRegularAppointmentDate()))
                .toList();
    }
}
