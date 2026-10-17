package in.gov.jci.hrms.integration;

import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.RpCaseType;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.fixture.RpPromotionIntegrationFixtureFactory;
import in.gov.jci.hrms.fixture.RpTestFixtureFactory;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.RpPromotionTargetReservationRepository;
import in.gov.jci.hrms.repository.RpPanelEntryRepository;
import in.gov.jci.hrms.repository.RpCaseRepository;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.service.RpCaseService;
import in.gov.jci.hrms.service.RpPromotionOrderService;
import in.gov.jci.hrms.service.RpPromotionTargetResolver;
import in.gov.jci.hrms.service.RpPostDriftService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;

/** Foundation Testcontainers scenario: verifies fixture-backed substantive source state is isolated. */
@SpringBootTest @ActiveProfiles("test") @Transactional
class RpPromotionOrderWorkflowIntegrationTest {
 @Autowired RpPromotionIntegrationFixtureFactory fixture; @Autowired PostIncumbencyRepository incumbencies; @Autowired RpTestFixtureFactory rpFixture; @Autowired RpCaseService cases; @Autowired RpPromotionOrderService promotions; @Autowired RpPromotionTargetResolver resolver; @Autowired RpPromotionTargetReservationRepository reservations; @Autowired RpPanelEntryRepository panelEntries; @Autowired RpCaseRepository caseRecords; @Autowired PostScaleGroupAssignmentRepository groupAssignments; @Autowired RpPostDriftService drift;
 @Test void fixtureProvidesDbBackedActorAndSubstantiveSourceForPromotionWorkflow(){var s=fixture.create();assertThat(s.identities().maker()).isNotNull();assertThat(incumbencies.findByPostIdAndActiveTrue(s.source().getId())).anyMatch(i->i.getEmployee().getId().equals(s.employee().getId())&&i.getAssignmentType()==AssignmentType.SUBSTANTIVE);}
 @Test void futureApproval_persistsOwnedReservation_andResolverFailsClosedForAnotherOrder(){
  var f=rpFixture.create(1); var c=cases.create(new RpCaseCreateRequest("RP-R09-"+UUID.randomUUID(),"EXEC",2026,LocalDate.now().minusDays(1),f.seniorityVersion(),RpCaseType.NON_EXECUTIVE_SELECTION),f.maker().getEmployeeCode());
  cases.freeze(c.id()); var candidates=cases.enlistCandidates(c.id()); cases.recordScores(c.id(),new RpScoreRecordRequestDTO(candidates.get(0).candidateSnapshotId(),60,60,60,null,null),f.recorder().getEmployeeCode());
  cases.approvePanel(c.id(),new RpPanelApprovalRequestDTO(List.of(new RpPanelApprovalRequestDTO.Entry(candidates.get(0).employeeId(),1,false))),f.approver().getEmployeeCode());
  var panelEntry=panelEntries.findAll().stream().filter(e->e.getPanel().getCaseRecord().getId().equals(c.id())).findFirst().orElseThrow(); var effective=LocalDate.now().plusDays(3); var target=panelEntry.getTargetPost(); var record=caseRecords.findById(c.id()).orElseThrow(); var group=groupAssignments.findEffectiveForPost(target.getId(),effective).orElseThrow().getGroup(); record.setScope(null,null,null,null,group);
  var draft=promotions.draft(new RpPromotionOrderRequest(panelEntry.getId(),target.getId(),effective,"RP-ORDER-"+UUID.randomUUID(),"RP-KEY-"+UUID.randomUUID()),f.maker().getEmployeeCode());
  promotions.submit(draft.getId(),f.maker().getEmployeeCode()); var approved=promotions.approve(draft.getId(),f.approver().getEmployeeCode());
  var reservation=reservations.findByOrder_IdAndStatus(approved.getId(),"ACTIVE").orElseThrow(); assertThat(reservation.getTargetPost().getId()).isEqualTo(target.getId()); assertThat(resolver.resolve(approved).eligible()).isTrue();
  assertThat(resolver.resolve(approved.getPanelEntry().getPanel().getCaseRecord(),target.getId(),effective,UUID.randomUUID()).reasonCode()).isEqualTo("RESERVED_BY_OTHER_ORDER");
 }
 @Test void immediateOrder_executesThroughPost07Once_andTransfersSubstantiveIncumbency(){
  var scenario=fixture.create(); var f=scenario.identities(); var effective=LocalDate.now();
  var c=cases.create(new RpCaseCreateRequest("RP-R09-IMM-"+UUID.randomUUID(),"EXEC",2026,effective.minusDays(1),f.seniorityVersion(),RpCaseType.NON_EXECUTIVE_SELECTION),f.maker().getEmployeeCode());
  cases.freeze(c.id()); var candidates=cases.enlistCandidates(c.id()); cases.recordScores(c.id(),new RpScoreRecordRequestDTO(candidates.get(0).candidateSnapshotId(),60,60,60,null,null),f.recorder().getEmployeeCode());
  cases.approvePanel(c.id(),new RpPanelApprovalRequestDTO(List.of(new RpPanelApprovalRequestDTO.Entry(candidates.get(0).employeeId(),1,false))),f.approver().getEmployeeCode());
  var entry=panelEntries.findAll().stream().filter(e->e.getPanel().getCaseRecord().getId().equals(c.id())).findFirst().orElseThrow(); var target=entry.getTargetPost(); assertThat(target.getId()).as("panel target must not be the seeded occupied source").isNotEqualTo(scenario.source().getId()); var record=caseRecords.findById(c.id()).orElseThrow(); record.setScope(null,null,null,null,fixture.effectiveTargetGroup(target,effective));
  assertThat(drift.detectTarget(c.id(),target,false)).as("exact frozen target must remain unchanged before approval").isEmpty(); var draft=promotions.draft(new RpPromotionOrderRequest(entry.getId(),target.getId(),effective,"RP-IMM-"+UUID.randomUUID(),"RP-IMM-KEY-"+UUID.randomUUID()),f.maker().getEmployeeCode()); promotions.submit(draft.getId(),f.maker().getEmployeeCode()); var approved=promotions.approve(draft.getId(),f.approver().getEmployeeCode()); assertThat(drift.detectTarget(c.id(),target,false)).as("approval must not drift the target").isEmpty(); assertThat(resolver.resolve(record,target.getId(),effective,approved.getId()).reasonCode()).isEqualTo(resolver.resolve(approved).reasonCode()); assertThat(resolver.resolve(approved).eligible()).isTrue();
  var executed=promotions.execute(approved.getId(),f.recorder().getEmployeeCode()); assertThat(executed.getOrderStatus().name()).isEqualTo("EXECUTED"); assertThat(incumbencies.findByPostIdAndActiveTrue(target.getId())).anyMatch(i->i.getEmployee().getId().equals(scenario.employee().getId())&&i.getAssignmentType()==AssignmentType.SUBSTANTIVE); assertThat(incumbencies.findByPostId(scenario.source().getId())).anyMatch(i->i.getEmployee().getId().equals(scenario.employee().getId())&&effective.minusDays(1).equals(i.getEndDate()));
 }
}
