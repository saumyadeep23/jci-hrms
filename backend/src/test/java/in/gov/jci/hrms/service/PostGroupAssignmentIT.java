package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostGroupAssignmentResponse;
import in.gov.jci.hrms.dto.PostGroupCapacityResponse;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestDto;
import in.gov.jci.hrms.dto.SanctionedStrengthRequestResponse;
import in.gov.jci.hrms.entity.Cadre;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.SanctionedGroupRequestType;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Release 5: end-to-end assignment of PostMaster seats to SanctionedScaleGroups.
 * Never touches operational jcihrms (Testcontainers isolated DB).
 */
@SpringBootTest
@Transactional
class PostGroupAssignmentIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000));

    @Autowired private PostGroupCapacityService service;
    @Autowired private SanctionedStrengthService strengthService;
    @Autowired private SanctionedScaleGroupRepository groupRepository;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private PostScaleGroupAssignmentRepository assignmentRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;

    private Department department;
    private Designation designation;
    private GradeScaleMaster gradeScale;
    private PostMaster post;
    private Long groupId;
    private String groupCode;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        groupCode = "PGA-IT-" + seq;
        department = departmentRepository.save(new Department("PGA-DEPT" + seq, "PGA IT Dept " + seq));
        designation = designationRepository.save(new Designation("PGA Officer " + seq));
        gradeScale = gradeScaleRepository.findAll(Sort.by("hierarchyLevel")).get(0);
        post = postMasterRepository.save(
                new PostMaster("POST-IT-" + seq, "IT Post " + seq, department, designation, true));

        SanctionedStrengthRequestDto dto = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.CREATE_GROUP,
                groupCode, "IT Group " + seq, Cadre.EXECUTIVE,
                null, null, null,
                5, LocalDate.of(2026, 1, 1), "ORD/PGA/001", null,
                List.of(gradeScale.getId()),
                List.of(new SanctionedStrengthRequestDto.AllowedCombinationDto(
                        designation.getId(), gradeScale.getId())),
                null);
        SanctionedStrengthRequestResponse req = strengthService.submit(dto, "pga_maker");
        strengthService.approve(req.id(), req.version(), "ok", "pga_checker");
        groupId = groupRepository.findByGroupCode(groupCode).orElseThrow().getId();
    }

    @Test
    void assignmentHistory_exposesApprovedAssignment() {
        PostGroupAssignmentResponse resp = seedAssignment(LocalDate.of(2026, 4, 1));
        assertThat(resp.postId()).isEqualTo(post.getId());
        assertThat(resp.groupId()).isEqualTo(groupId);
        assertThat(resp.effectiveDate()).isEqualTo(LocalDate.of(2026, 4, 1));
        assertThat(resp.groupCode()).isEqualTo(groupCode);
    }

    @Test
    void getAssignmentHistory_returnsCorrectRows() {
        seedAssignment(LocalDate.of(2026, 4, 1));
        List<PostGroupAssignmentResponse> history = service.getAssignmentHistory(post.getId());
        assertThat(history).hasSize(1);
        assertThat(history.get(0).groupCode()).isEqualTo(groupCode);
    }

    @Test
    void getCapacity_afterAssignment_showsSeatsActive() {
        seedAssignment(LocalDate.of(2026, 4, 1));
        PostGroupCapacityResponse cap = service.getCapacity(groupId, LocalDate.of(2026, 4, 1));
        assertThat(cap.sanctionedCount()).isEqualTo(5);
        assertThat(cap.seatsActive()).isEqualTo(1L);
        assertThat(cap.capacityBreach()).isFalse();
        assertThat(cap.capacityRemaining()).isEqualTo(4L);
    }

    @Test
    void getCapacity_beforeEffectiveDate_showsZeroSeats() {
        seedAssignment(LocalDate.of(2026, 4, 1));
        PostGroupCapacityResponse cap = service.getCapacity(groupId, LocalDate.of(2026, 3, 31));
        assertThat(cap.seatsActive()).isEqualTo(0L);
    }

    @Test
    void inactiveGroup_preservesHistoricDiagnostic() {
        seedAssignment(LocalDate.of(2026, 4, 1));
        SanctionedStrengthRequestDto deactivate = new SanctionedStrengthRequestDto(
                SanctionedGroupRequestType.DEACTIVATE_GROUP,
                null, null, null, null, null, null,
                null, null, null, null,
                List.of(), List.of(), groupId);
        SanctionedStrengthRequestResponse req = strengthService.submit(deactivate, "pga_maker");
        strengthService.approve(req.id(), req.version(), "ok", "pga_checker");

        assertThat(service.getCapacity(groupId, LocalDate.of(2026, 4, 1)).seatsActive()).isEqualTo(1L);
    }

    @Test
    void getCapacity_unknownGroup_throwsNotFound() {
        assertThatThrownBy(() -> service.getCapacity(Long.MAX_VALUE, null))
                .isInstanceOf(in.gov.jci.hrms.exception.MasterDataNotFoundException.class);
    }

    private PostGroupAssignmentResponse seedAssignment(LocalDate effectiveDate) {
        var assignment = assignmentRepository.save(new in.gov.jci.hrms.entity.PostScaleGroupAssignment(
                post, groupRepository.findById(groupId).orElseThrow(), effectiveDate, "checker", null));
        return PostGroupAssignmentResponse.from(assignment);
    }
}
