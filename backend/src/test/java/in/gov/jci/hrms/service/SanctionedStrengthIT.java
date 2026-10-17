package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SanctionedStrengthGroupResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.SanctionedGroupRequestStatus;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.entity.SanctionedGroupStatus;
import in.gov.jci.hrms.dto.SanctionedStrengthAsOfResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import org.springframework.data.domain.Sort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Release 4: end-to-end sanctioned-strength workflow against isolated Testcontainers PostgreSQL.
 * Never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class SanctionedStrengthIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000));

    @Autowired private SanctionedStrengthService service;
    @Autowired private SanctionedScaleGroupRepository groupRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;

    private String groupCode;
    private GradeScaleMaster gradeScale;
    private Designation designation;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        groupCode = "SSG-IT-" + seq;
        departmentRepository.save(new Department("SSG-DEPT" + seq, "SSG IT Dept " + seq));
        designation = designationRepository.save(new Designation("SSG Officer " + seq));
        // Use a grade scale seeded by Flyway — never insert into grade_scale_master in tests
        // (uq_grade_scale_master_hierarchy_level prevents new rows with conflicting levels).
        gradeScale = gradeScaleRepository.findAll(Sort.by("hierarchyLevel")).get(0);
    }

    private SanctionedStrengthRequestDto createGroupDto() {
        return new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                groupCode,
                "IT Test Group",
                Cadre.EXECUTIVE,
                null, null, null,
                10,
                LocalDate.of(2026, 4, 1),
                "ORDER/IT/001",
                "IT test",
                List.of(gradeScale.getId()),
                List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(
                        designation.getId(), gradeScale.getId())),
                null
        );
    }

    @Test
    void submitAndApprove_createGroup_createsLiveGroup() {
        SanctionedStrengthRequestResponse request = service.submit(createGroupDto(), "it_maker");
        assertThat(request.status()).isEqualTo(SanctionedGroupRequestStatus.SUBMITTED);

        SanctionedStrengthRequestResponse approved = service.approve(
                request.id(), request.version(), "LGTM", "it_checker");
        assertThat(approved.status()).isEqualTo(SanctionedGroupRequestStatus.APPROVED);

        assertThat(groupRepository.existsByGroupCode(groupCode)).isTrue();
    }

    @Test
    void approvedGroup_hasCorrectSanctionedNumber() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        service.approve(req.id(), req.version(), "", "it_checker");

        SanctionedStrengthGroupResponse group = service.searchGroups(
                SanctionedGroupStatus.ACTIVE, PageRequest.of(0, 100))
                .stream().filter(g -> g.groupCode().equals(groupCode)).findFirst()
                .orElseThrow();
        assertThat(group.sanctionedNumber()).isEqualTo(10);
        assertThat(group.status()).isEqualTo(SanctionedGroupStatus.ACTIVE);
    }

    @Test
    void approvedGroup_hasGradeScaleMembership() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        service.approve(req.id(), req.version(), "", "it_checker");

        SanctionedStrengthGroupResponse group = service.getGroupById(
                groupRepository.findByGroupCode(groupCode).orElseThrow().getId());
        assertThat(group.gradeScales()).hasSize(1);
        assertThat(group.gradeScales().get(0).id()).isEqualTo(gradeScale.getId());
    }

    @Test
    void reject_requestMovesToRejected() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        SanctionedStrengthRequestResponse rejected = service.reject(req.id(), req.version(), "Not approved", "it_checker");

        assertThat(rejected.status()).isEqualTo(SanctionedGroupRequestStatus.REJECTED);
        assertThat(groupRepository.existsByGroupCode(groupCode)).isFalse();
    }

    @Test
    void selfApproval_throwsBusinessRuleViolation() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        assertThatThrownBy(() -> service.approve(req.id(), req.version(), "", "it_maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void duplicateGroupCode_afterApproval_throwsConflict() {
        SanctionedStrengthRequestResponse req1 = service.submit(createGroupDto(), "it_maker");
        service.approve(req1.id(), req1.version(), "", "it_checker");

        // second CREATE_GROUP with same code should fail at submit
        assertThatThrownBy(() -> service.submit(createGroupDto(), "it_maker"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining(groupCode);
    }

    @Test
    void amendGroup_afterApproval_updatesSanctionedNumber() {
        SanctionedStrengthRequestResponse req1 = service.submit(createGroupDto(), "it_maker");
        service.approve(req1.id(), req1.version(), "", "it_checker");

        Long groupId = groupRepository.findByGroupCode(groupCode).orElseThrow().getId();

        SanctionedStrengthRequestDto amendDto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.AMEND_GROUP,
                null, "Updated Title", null, null, null, null,
                20, LocalDate.of(2026, 6, 1), "AMENDED-REF", null,
                List.of(), List.of(), groupId);

        SanctionedStrengthRequestResponse req2 = service.submit(amendDto, "it_maker");
        service.approve(req2.id(), req2.version(), "amendment ok", "it_checker");

        SanctionedStrengthGroupResponse updated = service.getGroupById(groupId);
        assertThat(updated.sanctionedNumber()).isEqualTo(20);
        assertThat(updated.title()).isEqualTo("Updated Title");
    }

    @Test
    void deactivateGroup_changesStatusToInactive() {
        SanctionedStrengthRequestResponse req1 = service.submit(createGroupDto(), "it_maker");
        service.approve(req1.id(), req1.version(), "", "it_checker");
        Long groupId = groupRepository.findByGroupCode(groupCode).orElseThrow().getId();

        SanctionedStrengthRequestDto deactivateDto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.DEACTIVATE_GROUP,
                null, null, null, null, null, null,
                null, null, null, null,
                List.of(), List.of(), groupId);

        SanctionedStrengthRequestResponse req2 = service.submit(deactivateDto, "it_maker");
        service.approve(req2.id(), req2.version(), "deactivate ok", "it_checker");

        SanctionedStrengthGroupResponse group = service.getGroupById(groupId);
        assertThat(group.status()).isEqualTo(SanctionedGroupStatus.INACTIVE);
    }

    @Test
    void getGroupById_notFound_throwsMasterDataNotFound() {
        assertThatThrownBy(() -> service.getGroupById(Long.MAX_VALUE))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    // ── V154 feature tests: RETURNED / resubmit / as-of ──────────────────────

    @Test
    void returnToMaker_movesRequestToReturned() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        SanctionedStrengthRequestResponse returned = service.returnToMaker(
                req.id(), req.version(), "Needs budget reference", "it_checker");
        assertThat(returned.status()).isEqualTo(SanctionedGroupRequestStatus.RETURNED);
        assertThat(returned.reviewRemarks()).isEqualTo("Needs budget reference");
        assertThat(returned.reviewedBy()).isEqualTo("it_checker");
    }

    @Test
    void returnToMaker_withBlankRemarks_throwsValidation() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        assertThatThrownBy(() -> service.returnToMaker(req.id(), req.version(), "", "it_checker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("remarks");
    }

    @Test
    void resubmit_afterReturn_movesBackToSubmitted() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        SanctionedStrengthRequestResponse returned = service.returnToMaker(
                req.id(), req.version(), "Fix it", "it_checker");
        SanctionedStrengthRequestResponse resubmitted = service.resubmit(returned.id(), "it_maker");
        assertThat(resubmitted.status()).isEqualTo(SanctionedGroupRequestStatus.SUBMITTED);
        assertThat(resubmitted.reviewedBy()).isNull();
        assertThat(resubmitted.reviewRemarks()).isNull();
    }

    @Test
    void resubmit_byWrongUser_throwsBusinessRule() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        service.returnToMaker(req.id(), req.version(), "Fix it", "it_checker");
        assertThatThrownBy(() -> service.resubmit(req.id(), "different_user"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("original submitter");
    }

    @Test
    void resubmit_nonReturnedRequest_throwsBusinessRule() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        assertThatThrownBy(() -> service.resubmit(req.id(), "it_maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("RETURNED");
    }

    @Test
    void approve_afterReturnAndResubmit_succeeds() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        SanctionedStrengthRequestResponse returned = service.returnToMaker(
                req.id(), req.version(), "Fix it", "it_checker");
        SanctionedStrengthRequestResponse resubmitted = service.resubmit(returned.id(), "it_maker");
        service.approve(resubmitted.id(), resubmitted.version(), "ok now", "it_checker");
        assertThat(groupRepository.existsByGroupCode(groupCode)).isTrue();
    }

    @Test
    void getSanctionedCountAsOf_afterApproval_returnsCorrectCount() {
        SanctionedStrengthRequestResponse req = service.submit(createGroupDto(), "it_maker");
        service.approve(req.id(), req.version(), "", "it_checker");
        Long groupId = groupRepository.findByGroupCode(groupCode).orElseThrow().getId();

        SanctionedStrengthAsOfResponse asOf = service.getSanctionedCountAsOf(groupId, LocalDate.of(2026, 4, 1));
        assertThat(asOf.sanctionedCount()).isEqualTo(10);
    }

    @Test
    void getSanctionedCountAsOf_unknownGroup_throwsNotFound() {
        assertThatThrownBy(() -> service.getSanctionedCountAsOf(Long.MAX_VALUE, null))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void amendGroup_approval_recordsNewAsOfEntry() {
        SanctionedStrengthRequestResponse req1 = service.submit(createGroupDto(), "it_maker");
        service.approve(req1.id(), req1.version(), "", "it_checker");
        Long groupId = groupRepository.findByGroupCode(groupCode).orElseThrow().getId();

        SanctionedStrengthRequestDto amendDto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.AMEND_GROUP,
                null, "Updated Title", null, null, null, null,
                20, LocalDate.of(2026, 7, 1), "AMENDED-REF", null,
                List.of(), List.of(), groupId);
        SanctionedStrengthRequestResponse req2 = service.submit(amendDto, "it_maker");
        service.approve(req2.id(), req2.version(), "", "it_checker");

        SanctionedStrengthAsOfResponse asOfApril = service.getSanctionedCountAsOf(groupId, LocalDate.of(2026, 6, 30));
        SanctionedStrengthAsOfResponse asOfJuly  = service.getSanctionedCountAsOf(groupId, LocalDate.of(2026, 7, 1));
        assertThat(asOfApril.sanctionedCount()).isEqualTo(10);
        assertThat(asOfJuly.sanctionedCount()).isEqualTo(20);
    }

    @Test
    void amendGroup_withNonMonotonicEffectiveDate_throwsValidation() {
        SanctionedStrengthRequestResponse req1 = service.submit(createGroupDto(), "it_maker");
        service.approve(req1.id(), req1.version(), "", "it_checker");
        Long groupId = groupRepository.findByGroupCode(groupCode).orElseThrow().getId();

        // Same effective date as original — must fail at approve (not AFTER the latest)
        SanctionedStrengthRequestDto amendDto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.AMEND_GROUP,
                null, "Same-date amend", null, null, null, null,
                15, LocalDate.of(2026, 4, 1), "REF-SAME", null,
                List.of(), List.of(), groupId);
        SanctionedStrengthRequestResponse req2 = service.submit(amendDto, "it_maker");
        assertThatThrownBy(() -> service.approve(req2.id(), req2.version(), "", "it_checker"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("Effective date must be after");
    }
}
