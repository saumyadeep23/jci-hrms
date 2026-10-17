package in.gov.jci.hrms.integration;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.fixture.RpTestFixtureFactory;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;

/** End-to-end Release 08 workflow on the guarded Testcontainers datasource. */
@SpringBootTest @Transactional
class RpCaseWorkflowIntegrationTest {
 @Autowired RpTestFixtureFactory fixture; @Autowired RpCaseService cases; @Autowired RpPanelResultRepository panels; @Autowired RpPanelEntryRepository entries; @Autowired JdbcTemplate jdbc; @Autowired RpNonExecScoringService scoring;
 @Test void frozenCase_enlistsScoresAndApprovesWithoutMutatingSeats() {
  var f=fixture.create(1); long posts=count("post_master"), assignments=count("post_scale_group_assignments"), incumbencies=count("post_incumbency");
  RpCaseResponse c=cases.create(new RpCaseCreateRequest("RP-IT-"+UUID.randomUUID(),"EXEC",2026,LocalDate.of(2026,6,1),f.seniorityVersion(),RpCaseType.NON_EXECUTIVE_SELECTION),f.maker().getEmployeeCode());
  assertThat(cases.freeze(c.id())).isGreaterThanOrEqualTo(1);
  var enlisted=cases.enlistCandidates(c.id()); assertThat(enlisted).hasSizeGreaterThanOrEqualTo(3); assertThat(enlisted).allSatisfy(x -> assertThat(x.snapshotJson()).containsKeys("employeeId","seniorityRank","zoneStatus"));
  var result=cases.recordScores(c.id(),new RpScoreRecordRequestDTO(enlisted.get(0).candidateSnapshotId(),60,60,60,null,null),f.recorder().getEmployeeCode()); assertThat(result.aggregate()).isEqualTo(60); assertThat(result.eligible()).isTrue();
  assertThatThrownBy(() -> cases.recordScores(c.id(),new RpScoreRecordRequestDTO(enlisted.get(1).candidateSnapshotId(),60,60,60,61d,null),f.recorder().getEmployeeCode())).isInstanceOf(IllegalArgumentException.class);
  RpCaseResponse approved=cases.approvePanel(c.id(),new RpPanelApprovalRequestDTO(List.of(new RpPanelApprovalRequestDTO.Entry(enlisted.get(0).employeeId(),1,false))),f.approver().getEmployeeCode());
  assertThat(approved.status()).isEqualTo(RpCaseStatus.APPROVED.name()); assertThat(panels.count()).isPositive(); assertThat(entries.count()).isPositive(); assertThat(count("post_master")).isEqualTo(posts);assertThat(count("post_scale_group_assignments")).isEqualTo(assignments);assertThat(count("post_incumbency")).isEqualTo(incumbencies);
 }
 @Test void scoreMatrixAndZoneRatio_areFailClosed() { assertThat(scoring.score(40,40,40).eligible()).isFalse(); assertThat(scoring.score(50,50,50).aggregate()).isEqualTo(50); var z=new RpZoneOfConsiderationService().calculate(2,List.of(new RpZoneOfConsiderationService.Candidate(1,1,true,null),new RpZoneOfConsiderationService.Candidate(2,2,true,null),new RpZoneOfConsiderationService.Candidate(3,3,true,null),new RpZoneOfConsiderationService.Candidate(4,4,true,null),new RpZoneOfConsiderationService.Candidate(5,5,true,null))); assertThat(z.requiredEligibleCount()).isEqualTo(5); }
 private long count(String table){return jdbc.queryForObject("select count(*) from "+table,Long.class);}
}
