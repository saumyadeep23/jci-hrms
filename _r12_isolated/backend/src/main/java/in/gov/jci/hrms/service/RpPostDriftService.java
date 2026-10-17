package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.RpCaseVacancySnapshotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
/** Compares frozen seat facts to current state; it only reports drift and never reallocates a seat. */
@Service @Transactional(readOnly = true)
public class RpPostDriftService {
    private final RpCaseVacancySnapshotRepository snapshots;
    public RpPostDriftService(RpCaseVacancySnapshotRepository snapshots) { this.snapshots=snapshots; }
    public List<Drift> detect(UUID caseId) {
        return snapshots.findByCaseRecord_Id(caseId).stream().map(s -> {
            PostMaster p = s.getPost(); List<String> reasons = new ArrayList<>();
            if (!p.isActive()) reasons.add("ABOLISHED_OR_INACTIVE");
            if (p.getVacancyStatus() == VacancyStatus.FROZEN) reasons.add("FROZEN");
            if (p.getVacancyStatus() == VacancyStatus.OCCUPIED) reasons.add("OCCUPIED");
            if (!Objects.equals(s.getSnapshotJson().get("postCode"), p.getPostCode())) reasons.add("IDENTITY_CHANGED");
            return new Drift(p.getId(), p.getPostCode(), List.copyOf(reasons));
        }).filter(d -> !d.reasons().isEmpty()).toList();
    }
    /** Exact-seat validation for promotion execution.  A completed promotion owns the
     * resulting occupancy; diagnostics must not recast that expected state as drift. */
    public List<Drift> detectTarget(UUID caseId, PostMaster liveTarget, boolean allowExpectedOccupancy) {
        return snapshots.findByCaseRecord_Id(caseId).stream().filter(s -> s.getPost().getId().equals(liveTarget.getId())).map(s -> {
            PostMaster p=liveTarget; List<String> reasons=new ArrayList<>();
            if(!p.isActive()) reasons.add("ABOLISHED_OR_INACTIVE");
            if(p.getVacancyStatus()==VacancyStatus.FROZEN) reasons.add("FROZEN");
            if(!allowExpectedOccupancy && p.getVacancyStatus()==VacancyStatus.OCCUPIED) reasons.add("OCCUPIED");
            if(!Objects.equals(s.getSnapshotJson().get("postCode"),p.getPostCode())) reasons.add("IDENTITY_CHANGED");
            return new Drift(p.getId(),p.getPostCode(),List.copyOf(reasons));
        }).filter(d -> !d.reasons().isEmpty()).toList();
    }
    public record Drift(Long postId, String postCode, List<String> reasons) { }
}
