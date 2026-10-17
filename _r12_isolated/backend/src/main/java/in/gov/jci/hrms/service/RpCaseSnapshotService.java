package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.RpCaseVacancySnapshotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Captures only active VACANT post seats, evaluated as of the IST case cut-off date. */
@Service
public class RpCaseSnapshotService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final PostScaleGroupAssignmentRepository assignments;
    private final RpCaseVacancySnapshotRepository snapshots;
    public RpCaseSnapshotService(PostScaleGroupAssignmentRepository assignments, RpCaseVacancySnapshotRepository snapshots) { this.assignments=assignments; this.snapshots=snapshots; }
    @Transactional
    public int freeze(RpCase c) {
        if (snapshots.existsByCaseRecord_Id(c.getId())) throw new IllegalStateException("Case snapshot is already immutable");
        LocalDate date = c.getCutOffDate().atZone(IST).toLocalDate();
        List<RpCaseVacancySnapshot> rows = new ArrayList<>();
        for (PostScaleGroupAssignment a : assignments.findAllActiveEffectiveOn(date)) {
            PostMaster p = a.getPost();
            if (p.getVacancyStatus() != VacancyStatus.VACANT) continue;
            Map<String,Object> facts = new LinkedHashMap<>();
            facts.put("postId", p.getId()); facts.put("postCode", p.getPostCode());
            facts.put("vacancyStatus", p.getVacancyStatus().name()); facts.put("groupId", a.getGroup().getId());
            facts.put("cutOffDate", date.toString());
            rows.add(new RpCaseVacancySnapshot(c, p, a.getGroup(), c.getCutOffDate(), facts));
        }
        snapshots.saveAll(rows);
        c.freeze(hash(rows));
        return rows.size();
    }
    private String hash(List<RpCaseVacancySnapshot> rows) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("vacancies:" + rows.size()).getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("Cannot seal snapshot", e); }
    }
}
