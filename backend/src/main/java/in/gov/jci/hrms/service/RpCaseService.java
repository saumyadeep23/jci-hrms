package in.gov.jci.hrms.service;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.RpCase;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.RpCaseRepository;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.entity.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
@Service
public class RpCaseService {
    private final RpCaseRepository cases; private final RpCaseSnapshotService snapshots; private final RpSeniorityAdapter seniority;
    private final RpZoneCandidateRepository candidates; private final RpCandidateScoreRepository scores; private final RpPanelResultRepository panels; private final RpPanelEntryRepository entries; private final EmployeeRepository employees; private final RpNonExecScoringService scoring; private final RpCaseVacancySnapshotRepository vacancySnapshots; private final RpZoneOfConsiderationService zone; private final RpPostDriftService drift;
    public RpCaseService(RpCaseRepository cases, RpCaseSnapshotService snapshots, RpSeniorityAdapter seniority, RpZoneCandidateRepository candidates, RpCandidateScoreRepository scores, RpPanelResultRepository panels, RpPanelEntryRepository entries, EmployeeRepository employees, RpNonExecScoringService scoring, RpCaseVacancySnapshotRepository vacancySnapshots, RpZoneOfConsiderationService zone, RpPostDriftService drift) { this.cases=cases; this.snapshots=snapshots; this.seniority=seniority; this.candidates=candidates; this.scores=scores; this.panels=panels; this.entries=entries; this.employees=employees; this.scoring=scoring; this.vacancySnapshots=vacancySnapshots; this.zone=zone; this.drift=drift; }
    @Transactional public RpCaseResponse create(RpCaseCreateRequest request, String actor) {
        if (cases.existsByCaseNumber(request.caseNumber().trim())) throw new IllegalArgumentException("R&P case number already exists");
        return RpCaseResponse.from(cases.save(new RpCase(request.caseNumber().trim(), request.cadreCode().trim(), request.vacancyYear(), request.cutOffDate(), request.seniorityVersionId(), request.caseType(), actor)));
    }
    @Transactional public int freeze(UUID id) { RpCase c=find(id); ensureSeniority(c); return snapshots.freeze(c); }
    @Transactional public java.util.List<RpZoneCandidateDTO> enlistCandidates(UUID id) {
        RpCase c=find(id);
        if (c.getCaseStatus()!=RpCaseStatus.FROZEN) throw new IllegalStateException("Candidates can only be enlisted for a FROZEN case");
        if (candidates.existsByCaseRecord_Id(id)) return candidates.findByCaseRecord_IdOrderBySeniorityRank(id).stream().map(RpZoneCandidateDTO::from).toList();
        var vacancies=vacancySnapshots.findByCaseRecord_Id(id);
        if (vacancies.isEmpty()) throw new IllegalStateException("No substantive frozen vacancy is available for this case");
        if (!seniority.isAuthoritative(c.getSeniorityVersionId())) throw new IllegalStateException("Release 13 authoritative seniority snapshot is required before enlistment");
        var ordered=seniority.getActiveCandidates(c.getSeniorityVersionId(),c.getCutOffDate());
        if (ordered==null || ordered.isEmpty()) throw new IllegalStateException("No authoritative seniority candidates are available");
        var source=ordered.stream().sorted(java.util.Comparator.comparingInt(SeniorityCandidateDTO::seniorityRank)).map(s -> new RpZoneOfConsiderationService.Candidate(s.employeeId(),s.seniorityRank(),"ELIGIBLE".equalsIgnoreCase(s.eligibilityStatus()),s.eligibilityStatus())).toList();
        var result=zone.calculate(vacancies.size(),source);
        var rows=new java.util.ArrayList<RpZoneCandidate>();
        for(var candidate:result.zone()) {
            var employee=employees.findById(candidate.employeeId()).orElseThrow(() -> new IllegalStateException("Authoritative seniority candidate does not resolve to an employee: "+candidate.employeeId()));
            var facts=new java.util.LinkedHashMap<String,Object>(); facts.put("employeeId",candidate.employeeId()); facts.put("seniorityRank",candidate.seniorityRank()); facts.put("zoneStatus",candidate.eligible()?"ELIGIBLE":"EXCLUDED"); facts.put("exclusionReason",candidate.exclusionReason()); facts.put("requiredEligibleCount",result.requiredEligibleCount());
            rows.add(new RpZoneCandidate(c,employee,candidate.seniorityRank(),candidate.eligible()?"ELIGIBLE":"EXCLUDED",candidate.exclusionReason(),facts));
        }
        return candidates.saveAll(rows).stream().map(RpZoneCandidateDTO::from).toList();
    }
    @Transactional public RpCaseResponse recordProceedings(UUID id, String actor, String reference, String remarks) { RpCase c=find(id); c.recordProceedings(actor, reference, remarks); return RpCaseResponse.from(c); }
    @Transactional public RpCaseResponse approve(UUID id, String actor) { RpCase c=find(id); ensureSeniority(c); c.approve(actor); return RpCaseResponse.from(c); }
    @Transactional public RpNonExecScoringService.ScoreResult recordScores(UUID id, RpScoreRecordRequestDTO request, String actor) {
        RpCase c=find(id); if (c.getCaseStatus()!=RpCaseStatus.FROZEN && c.getCaseStatus()!=RpCaseStatus.PROCEEDINGS_RECORDED) throw new IllegalStateException("Scores can only be recorded for a frozen case"); RpZoneCandidate candidate=candidates.findById(request.candidateId()).orElseThrow(() -> new MasterDataNotFoundException("RpZoneCandidate", request.candidateId())); if (!candidate.getCaseId().equals(id)) throw new IllegalArgumentException("Candidate snapshot does not belong to this case"); if (!candidate.isEligible()) throw new IllegalArgumentException("Scores cannot be recorded for an excluded candidate snapshot");
        var result=scoring.score(request.written(), request.apar(), request.service());
        if(request.postScore()!=null && (request.moderationReason()==null || request.moderationReason().isBlank())) throw new IllegalArgumentException("Moderation reason is required");
        scores.save(new RpCandidateScore(candidate,"WRITTEN",request.written(),request.postScore(),request.moderationReason(),actor));
        scores.save(new RpCandidateScore(candidate,"APAR",request.apar(),null,null,actor)); scores.save(new RpCandidateScore(candidate,"SERVICE",request.service(),null,null,actor));
        if(c.getCaseStatus()==RpCaseStatus.FROZEN) c.recordProceedings(actor,"ASSESSMENT", "Assessment scores recorded"); return result;
    }
    @Transactional public RpCaseResponse approvePanel(UUID id, RpPanelApprovalRequestDTO request, String actor) {
        RpCase c=find(id); ensureSeniority(c); var driftDetails=drift.detect(id); if (!driftDetails.isEmpty()) throw new IllegalStateException("Frozen target seats have drifted: "+driftDetails); if (!candidates.existsByCaseRecord_Id(id)) throw new IllegalStateException("Candidates must be enlisted from authoritative seniority before panel approval"); if (panels.existsByCaseRecord_IdAndPanelTypeAndPanelStatus(id,"MAIN","APPROVED")) throw new IllegalStateException("An immutable approved panel already exists for this case"); if(c.getCaseStatus()==RpCaseStatus.FROZEN) c.recordProceedings(actor,"PANEL", "Panel submitted");
        RpPanelResult panel=new RpPanelResult(c); panel.approve(actor, java.time.Instant.now().plus(java.time.Duration.ofDays(365))); panels.save(panel);
        var frozen=vacancySnapshots.findByCaseRecord_Id(id); var eligible=candidates.findByCaseRecord_IdOrderBySeniorityRank(id).stream().filter(RpZoneCandidate::isEligible).map(RpZoneCandidate::getEmployeeId).collect(java.util.stream.Collectors.toSet()); for(var line:request.entries()) { if (!eligible.contains(line.employeeId())) throw new IllegalArgumentException("Panel entry is not an enlisted eligible candidate: "+line.employeeId()); var target=frozen.get((line.meritRank()-1)%frozen.size()).getPost(); entries.save(new RpPanelEntry(panel, employees.findById(line.employeeId()).orElseThrow(() -> new MasterDataNotFoundException("Employee", line.employeeId())),target,line.meritRank(),line.reserve())); }
        c.approve(actor); return RpCaseResponse.from(c);
    }
    @Transactional(readOnly=true) public RpCaseResponse get(UUID id) { return RpCaseResponse.from(find(id)); }
    private RpCase find(UUID id) { return cases.findById(id).orElseThrow(() -> new MasterDataNotFoundException("RpCase", id)); }
    private void ensureSeniority(RpCase c) { if (!seniority.isAuthoritative(c.getSeniorityVersionId())) throw new IllegalStateException("Release 13 authoritative seniority snapshot is required before freeze or approval"); }
}
