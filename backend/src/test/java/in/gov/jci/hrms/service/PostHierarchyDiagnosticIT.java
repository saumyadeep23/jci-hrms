package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostHierarchyIssueCode;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Release 3: end-to-end diagnostics against the isolated Testcontainers PostgreSQL.
 * Never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class PostHierarchyDiagnosticIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 100_000));

    @Autowired private PostHierarchyDiagnosticService service;
    @Autowired private PostMasterRepository postMasterRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private in.gov.jci.hrms.repository.RegionalOfficeRepository regionalOfficeRepository;
    private in.gov.jci.hrms.entity.RegionalOffice office;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private PostAuthorityConfigurationRepository authorityConfigRepository;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int seq = SEQ.incrementAndGet();
        office = regionalOfficeRepository.save(new in.gov.jci.hrms.entity.RegionalOffice("DIAG" + seq, "Diagnostic Office", "West Bengal", in.gov.jci.hrms.entity.CityClass.X, true));
        dept = departmentRepository.save(new Department("DIAG" + seq, "Diagnostics Dept " + seq));
        desig = designationRepository.save(new Designation("Diag Officer " + seq));
    }

    // ---------------------------------------------------------------- helpers

    private PostMaster savedPost(String codeSuffix, boolean active) {
        int seq = SEQ.incrementAndGet();
        var p = new PostMaster("DIAG-" + codeSuffix + "-" + seq, "Diag Post " + codeSuffix + " " + seq, dept, desig, active);
        p.setRegionalOffice(office);
        return postMasterRepository.save(p);
    }

    private PostAuthorityConfiguration hooConfig(PostMaster p) {
        return authorityConfigRepository.save(new PostAuthorityConfiguration(
                p, PostAuthorityType.HEAD_OF_ORGANISATION,
                null, null, null, null,
                LocalDate.now(), "DIAG-IT-REF", "IT test HoO seed", null, "IT-DIAG"));
    }

    // ---------------------------------------------------------------- MISSING_OP_REPORTING

    @Test
    void activePostWithNoOpParent_notHoO_isFlaggedMissingOpReporting() {
        var orphan = savedPost("ORPHAN", true);
        // No HoO configured — this post should get MISSING_OP_REPORTING

        var result = service.diagnose();

        assertThat(result.issues())
                .anyMatch(i -> i.issueCode() == PostHierarchyIssueCode.MISSING_OP_REPORTING
                        && i.postId().equals(orphan.getId()));
    }

    @Test
    void hooPostWithNoOpParent_notFlaggedMissingOpReporting() {
        var hooPost = savedPost("HOO", true);
        hooConfig(hooPost);

        var result = service.diagnose();

        assertThat(result.issues())
                .noneMatch(i -> i.issueCode() == PostHierarchyIssueCode.MISSING_OP_REPORTING
                        && i.postId().equals(hooPost.getId()));
    }

    // ---------------------------------------------------------------- HOO_HAS_PARENT

    @Test
    void hooPostWithOpParent_flaggedHooHasParent() {
        var parent = savedPost("PARENT", true);
        var hooPost = savedPost("HOO", true);
        hooPost.setOperationalReportingPost(parent);
        postMasterRepository.save(hooPost);
        hooConfig(hooPost);

        var result = service.diagnose();

        assertThat(result.issues())
                .anyMatch(i -> i.issueCode() == PostHierarchyIssueCode.HOO_HAS_PARENT
                        && i.postId().equals(hooPost.getId()));
    }

    // ---------------------------------------------------------------- CYCLE_DETECTED

    @Test
    void directCycle_bothPostsFlaggedCycleDetected() {
        var postA = savedPost("CY-A", true);
        var postB = savedPost("CY-B", true);
        postA.setOperationalReportingPost(postB);
        postMasterRepository.save(postA);
        postB.setOperationalReportingPost(postA);
        postMasterRepository.save(postB);

        var result = service.diagnose();

        assertThat(result.issues())
                .filteredOn(i -> i.issueCode() == PostHierarchyIssueCode.CYCLE_DETECTED
                        && (i.postId().equals(postA.getId()) || i.postId().equals(postB.getId())))
                .hasSizeGreaterThanOrEqualTo(2);
    }

    // ---------------------------------------------------------------- VACANT_TARGET

    @Test
    void opParentVacant_flaggedVacantTarget() {
        var vacantParent = savedPost("VACANT-PAR", true);
        // default VacancyStatus is VACANT (PostMaster constructor sets it to VACANT)

        var child = savedPost("CHILD", true);
        child.setOperationalReportingPost(vacantParent);
        postMasterRepository.save(child);
        // make vacantParent a HoO so it doesn't get MISSING_OP_REPORTING itself
        hooConfig(vacantParent);

        var result = service.diagnose();

        assertThat(result.issues())
                .anyMatch(i -> i.issueCode() == PostHierarchyIssueCode.VACANT_TARGET
                        && i.postId().equals(child.getId()));
    }

    // ---------------------------------------------------------------- scannedAt and counts

    @Test
    void scannedAt_isPopulated() {
        var result = service.diagnose();
        assertThat(result.scannedAt()).isNotNull();
    }

    @Test
    void totalActiveScanned_countsOnlyActivePosts() {
        var active1 = savedPost("ACT1", true);
        var active2 = savedPost("ACT2", true);
        var inactive = savedPost("INACT", false);

        // Register active1 as HoO so it doesn't get a MISSING_OP_REPORTING
        hooConfig(active1);
        active2.setOperationalReportingPost(active1);
        postMasterRepository.save(active2);

        var result = service.diagnose();

        // There may be other posts from other tests (all @Transactional so they share the same connection
        // within the transaction — but SEQ ensures no collisions). At minimum, we check count >= 2.
        assertThat(result.totalActiveScanned()).isGreaterThanOrEqualTo(2);
        // Confirm the inactive post was NOT scanned (issueCount should not include it)
        assertThat(result.issues())
                .noneMatch(i -> i.postId().equals(inactive.getId()));
    }
}
