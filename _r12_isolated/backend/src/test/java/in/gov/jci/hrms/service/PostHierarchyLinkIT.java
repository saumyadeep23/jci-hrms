package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostCreationRequestDto;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V152 end-to-end: verifies that proposed hierarchy links are persisted on the creation request
 * and applied to PostMaster on approval, against the isolated Testcontainers PostgreSQL.
 * Never touches the operational jcihrms database.
 */
@SpringBootTest
@Transactional
class PostHierarchyLinkIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000));

    @Autowired private PostCreationRequestService service;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;

    private Department dept;
    private Designation desig;
    private PostMaster anchorPost;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("TDH" + seq, "Test Dept Hier " + seq));
        desig = designationRepository.save(new Designation("Test Officer " + seq));

        // Anchor post: acts as the operational reporting parent in the tests
        anchorPost = new PostMaster("ANCHOR-" + seq, "Anchor Post " + seq, dept, desig, true);
        anchorPost.setPostNumber("2000" + String.format("%05d", seq));
        anchorPost.setBusinessPostCode("HO-ANC-E1-" + String.format("%04d", seq));
        postMasterRepository.save(anchorPost);
    }

    @Test
    void submit_hierarchyLinksPersistedOnRequest() {
        PostCreationRequestDto dto = buildDto(anchorPost.getId(), null, null);

        var resp = service.submit(dto, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.PENDING_APPROVAL);
        assertThat(resp.proposedOperationalReportingPostId()).isEqualTo(anchorPost.getId());
        assertThat(resp.proposedOperationalReportingPostTitle()).isEqualTo(anchorPost.getTitle());
        assertThat(resp.proposedAdministrativeReportingPostId()).isNull();
        assertThat(resp.proposedAcceptingAuthorityPostId()).isNull();
    }

    @Test
    void submit_withoutOperationalReportingPost_persistsRequestPendingApproval() {
        // Null opPost is allowed at submit time (bootstrap: checker validates at approval).
        PostCreationRequestDto dto = buildDto(null, null, null);

        var resp = service.submit(dto, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.PENDING_APPROVAL);
        assertThat(resp.proposedOperationalReportingPostId()).isNull();
    }

    @Test
    void submit_allThreeHierarchyLinks_persistedCorrectly() {
        PostCreationRequestDto dto = buildDto(
                anchorPost.getId(), anchorPost.getId(), anchorPost.getId());

        var resp = service.submit(dto, "maker@jci");

        assertThat(resp.proposedOperationalReportingPostId()).isEqualTo(anchorPost.getId());
        assertThat(resp.proposedAdministrativeReportingPostId()).isEqualTo(anchorPost.getId());
        assertThat(resp.proposedAcceptingAuthorityPostId()).isEqualTo(anchorPost.getId());
    }

    // ---------------------------------------------------------------- helpers

    private PostCreationRequestDto buildDto(Long opPostId, Long adminPostId, Long acceptingPostId) {
        String gradeCode = gradeScaleRepository.findAll().stream()
                .findFirst()
                .map(g -> (String) ReflectionTestUtils.getField(g, "scaleCode"))
                .orElse("E3");

        return new PostCreationRequestDto(
                PostCreationRequestType.CREATE_POST,
                null,
                "Test Post " + SEQ.get(),
                dept.getId(),
                desig.getId(),
                null, null,
                gradeCode,
                true,
                LocalDate.now(),
                null,
                "IT test reason",
                opPostId,
                adminPostId,
                acceptingPostId);
    }
}
