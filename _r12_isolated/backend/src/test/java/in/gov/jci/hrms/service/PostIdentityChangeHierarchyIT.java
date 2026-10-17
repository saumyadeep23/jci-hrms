package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostCreationRequestDto;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostCodeSequenceCounter;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostCodeSequenceCounterRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMasterVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Release 2: verifies Identity Change hierarchy assignment against the isolated
 * Testcontainers PostgreSQL. Never touches operational jcihrms.
 *
 * <p>Schema: V152 stores proposed hierarchy links on post_creation_requests for both
 * CREATE_POST and IDENTITY_CHANGE — no additional migration is required for Release 2.
 */
@SpringBootTest
@Transactional
class PostIdentityChangeHierarchyIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000));

    @Autowired private PostCreationRequestService service;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private PostMasterVersionRepository versionRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;
    @Autowired private PostAuthorityConfigurationRepository authorityConfigRepository;
    @Autowired private PostCodeSequenceCounterRepository counterRepository;

    private Department dept;
    private Designation desig;
    private PostMaster existingPost;
    private PostMaster parentPost;
    private String gradeCode;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("ICD" + seq, "IC Dept " + seq));
        desig = designationRepository.save(new Designation("IC Officer " + seq));

        gradeCode = gradeScaleRepository.findAll().stream()
                .findFirst()
                .map(g -> {
                    // GradeScaleMaster.scaleCode is a field — access via getter via reflection fallback
                    try {
                        var f = g.getClass().getDeclaredField("scaleCode");
                        f.setAccessible(true);
                        return (String) f.get(g);
                    } catch (Exception e) {
                        return "E3";
                    }
                })
                .orElse("E3");

        // A parent post that will be the operational reporting target
        parentPost = new PostMaster("PAR-" + seq, "Parent Post " + seq, dept, desig, true);
        parentPost.setPostNumber("1000" + String.format("%05d", seq));
        parentPost.setBusinessPostCode("HO-ICD-E1-" + String.format("%04d", seq + 1));
        postMasterRepository.save(parentPost);

        // The subject post — an existing post for IDENTITY_CHANGE
        existingPost = new PostMaster("SUB-" + seq, "Subject Post " + seq, dept, desig, true);
        existingPost.setPostNumber("2000" + String.format("%05d", seq));
        existingPost.setBusinessPostCode("HO-ICD-E1-" + String.format("%04d", seq + 2));
        postMasterRepository.save(existingPost);

        // Ensure the counter row for the grade exists to avoid saveAndFlush deadlock during approve
        String prefixKey = "HO-ICD-" + gradeCode;
        if (counterRepository.findByPrefixKeyForUpdate(prefixKey).isEmpty()) {
            counterRepository.saveAndFlush(new PostCodeSequenceCounter(prefixKey));
        }
    }

    // ---------------------------------------------------------------- submit tests

    @Test
    void submit_identityChange_hierarchyLinksPersistedOnRequest() {
        var dto = icDto(existingPost.getId(), parentPost.getId(), null, null);

        var resp = service.submit(dto, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.PENDING_APPROVAL);
        assertThat(resp.requestType()).isEqualTo(PostCreationRequestType.IDENTITY_CHANGE);
        assertThat(resp.targetPostId()).isEqualTo(existingPost.getId());
        assertThat(resp.proposedOperationalReportingPostId()).isEqualTo(parentPost.getId());
        assertThat(resp.proposedOperationalReportingPostTitle()).isEqualTo(parentPost.getTitle());
        assertThat(resp.proposedAdministrativeReportingPostId()).isNull();
        assertThat(resp.proposedAcceptingAuthorityPostId()).isNull();
    }

    @Test
    void submit_identityChange_allThreeHierarchyLinks_persistedOnRequest() {
        var dto = icDto(existingPost.getId(), parentPost.getId(), parentPost.getId(), parentPost.getId());

        var resp = service.submit(dto, "maker@jci");

        assertThat(resp.proposedOperationalReportingPostId()).isEqualTo(parentPost.getId());
        assertThat(resp.proposedAdministrativeReportingPostId()).isEqualTo(parentPost.getId());
        assertThat(resp.proposedAcceptingAuthorityPostId()).isEqualTo(parentPost.getId());
    }

    @Test
    void submit_identityChange_withNullOpPost_persistsRequestPendingApproval() {
        // Null opPost is allowed at submit time; backend enforces at approval.
        var dto = icDto(existingPost.getId(), null, null, null);

        var resp = service.submit(dto, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.PENDING_APPROVAL);
        assertThat(resp.proposedOperationalReportingPostId()).isNull();
    }

    // ---------------------------------------------------------------- approval tests

    @Test
    void approve_identityChange_appliesHierarchyLinksToPostMaster() {
        var dto = icDto(existingPost.getId(), parentPost.getId(), null, null);
        var submitted = service.submit(dto, "maker@jci");

        var approved = service.approve(submitted.id(), submitted.version(), "looks good", "checker@jci");

        assertThat(approved.status()).isEqualTo(PostCreationRequestStatus.APPROVED);

        // Reload and verify the PostMaster was updated
        PostMaster updated = postMasterRepository.findById(existingPost.getId()).orElseThrow();
        assertThat(updated.getOperationalReportingPost()).isNotNull();
        assertThat(updated.getOperationalReportingPost().getId()).isEqualTo(parentPost.getId());
        assertThat(updated.getAdministrativeReportingPost()).isNull();
        assertThat(updated.getAcceptingAuthorityPost()).isNull();
    }

    @Test
    void approve_identityChange_nullOpPost_nonHoO_throwsAtApproval() {
        // Subject post is NOT the HoO; null opPost is rejected at approval time.
        var dto = icDto(existingPost.getId(), null, null, null);
        var submitted = service.submit(dto, "maker@jci");

        assertThatThrownBy(() -> service.approve(submitted.id(), submitted.version(), "ok", "checker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("HEAD_OF_ORGANISATION");
    }

    @Test
    void reject_identityChange_leavesPostMasterHierarchyUnchanged() {
        // Set an initial hierarchy on the existing post
        existingPost.setOperationalReportingPost(parentPost);
        postMasterRepository.save(existingPost);

        // Submit a request proposing a different hierarchy (null opPost — will be rejected by checker)
        var dto = icDto(existingPost.getId(), parentPost.getId(), null, null);
        var submitted = service.submit(dto, "maker@jci");

        service.reject(submitted.id(), submitted.version(), "not justified", "checker@jci");

        // PostMaster hierarchy must not have changed
        PostMaster unchanged = postMasterRepository.findById(existingPost.getId()).orElseThrow();
        assertThat(unchanged.getOperationalReportingPost()).isNotNull();
        assertThat(unchanged.getOperationalReportingPost().getId()).isEqualTo(parentPost.getId());
    }

    @Test
    void approve_identityChange_hoO_allLinksNull_succeeds() {
        // Seed an authority configuration marking existingPost as the HoO
        PostAuthorityConfiguration hoOConfig = new PostAuthorityConfiguration(
                existingPost, PostAuthorityType.HEAD_OF_ORGANISATION,
                null, null, null, null,
                LocalDate.now(), "IT-SEED-REF", "seeded for IT test", null, "IT-SEED");
        authorityConfigRepository.save(hoOConfig);

        var dto = icDto(existingPost.getId(), null, null, null);
        var submitted = service.submit(dto, "maker@jci");

        var approved = service.approve(submitted.id(), submitted.version(), "HoO no parents", "checker@jci");

        assertThat(approved.status()).isEqualTo(PostCreationRequestStatus.APPROVED);
        PostMaster updated = postMasterRepository.findById(existingPost.getId()).orElseThrow();
        assertThat(updated.getOperationalReportingPost()).isNull();
    }

    @Test
    void approve_identityChange_versioningCreatesNewPostMasterVersion() {
        var dto = icDto(existingPost.getId(), parentPost.getId(), null, null);
        var submitted = service.submit(dto, "maker@jci");
        int versionsBefore = versionRepository.findByPost_IdOrderByVersionNumberDesc(existingPost.getId()).size();

        service.approve(submitted.id(), submitted.version(), "approved", "checker@jci");

        int versionsAfter = versionRepository.findByPost_IdOrderByVersionNumberDesc(existingPost.getId()).size();
        assertThat(versionsAfter).isEqualTo(versionsBefore + 1);
    }

    // ---------------------------------------------------------------- helpers

    private PostCreationRequestDto icDto(Long targetPostId, Long opPostId, Long adminPostId, Long acceptingPostId) {
        return new PostCreationRequestDto(
                PostCreationRequestType.IDENTITY_CHANGE,
                targetPostId,
                existingPost.getTitle() + " (changed)",
                dept.getId(),
                desig.getId(),
                null, null,
                gradeCode,
                true,
                LocalDate.now(),
                "ORD-IC-TEST",
                "IT test identity change",
                opPostId,
                adminPostId,
                acceptingPostId);
    }
}
