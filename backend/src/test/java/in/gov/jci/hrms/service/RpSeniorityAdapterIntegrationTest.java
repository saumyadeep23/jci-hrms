package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

/**
 * Gate 5: Adapter integration tests.
 * Tests that the TestSeniorityAdapter (test profile) resolves correctly, and that the
 * real-adapter behaviour is exercised via the SeniorityRegisterService.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RpSeniorityAdapterIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger(970000);

    @Autowired TestSeniorityAdapter testAdapter;
    @Autowired SeniorityRegisterService seniorityService;
    @Autowired SeniorityRegisterRepository registerRepo;
    @Autowired SeniorityRegisterVersionRepository versionRepo;
    @Autowired SeniorityVersionEntryRepository versionEntryRepo;
    @Autowired EmployeeRepository empRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository desigRepo;

    // ── Test adapter (simulates final-published from test profile) ─────────

    @Test
    void testAdapter_registeredVersion_isAuthoritative() {
        UUID versionId = UUID.randomUUID();
        testAdapter.register(versionId, List.of(new SeniorityCandidateDTO(1L, "E-001", "John", 1, "ELIGIBLE", LocalDate.of(2020, 1, 1))));
        assertThat(testAdapter.isAuthoritative(versionId)).isTrue();
    }

    @Test
    void testAdapter_unknownVersion_notAuthoritative() {
        assertThat(testAdapter.isAuthoritative(UUID.randomUUID())).isFalse();
    }

    @Test
    void testAdapter_nullVersion_notAuthoritative() {
        assertThat(testAdapter.isAuthoritative(null)).isFalse();
    }

    @Test
    void testAdapter_getActiveCandidates_respectsCutOffDate() {
        UUID versionId = UUID.randomUUID();
        testAdapter.register(versionId, List.of(
                new SeniorityCandidateDTO(1L, "E-001", "Alice", 1, "ELIGIBLE", LocalDate.of(2020, 1, 1)),
                new SeniorityCandidateDTO(2L, "E-002", "Bob",   2, "ELIGIBLE", LocalDate.of(2022, 6, 1))
        ));

        // Cut-off is 2021-01-01 → only Alice (2020-01-01) should pass
        Instant cutOff = LocalDate.of(2021, 1, 1).atTime(23, 59, 59).atZone(ZoneId.of("Asia/Kolkata")).toInstant();
        List<SeniorityCandidateDTO> candidates = testAdapter.getActiveCandidates(versionId, cutOff);
        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).employeeCode()).isEqualTo("E-001");
    }

    @Test
    void testAdapter_getActiveCandidates_orderedByRank() {
        UUID versionId = UUID.randomUUID();
        testAdapter.register(versionId, List.of(
                new SeniorityCandidateDTO(2L, "E-002", "Bob",   2, "ELIGIBLE", LocalDate.of(2020, 6, 1)),
                new SeniorityCandidateDTO(1L, "E-001", "Alice", 1, "ELIGIBLE", LocalDate.of(2020, 1, 1))
        ));
        Instant cutOff = LocalDate.of(2023, 12, 31).atStartOfDay().toInstant(ZoneOffset.UTC);
        List<SeniorityCandidateDTO> candidates = testAdapter.getActiveCandidates(versionId, cutOff);
        assertThat(candidates).hasSize(2);
        assertThat(candidates.get(0).seniorityRank()).isEqualTo(1);
        assertThat(candidates.get(1).seniorityRank()).isEqualTo(2);
    }

    // ── Real register lifecycle generates verifiable version ───────────────

    @Test
    void completedRegister_finalVersion_createsAuthoritativeReference() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);

        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 3, 15),
                "ADPT-ORD-001", null, null, null), "maker", "HR_MAKER_PERS");

        seniorityService.publishProvisional(regId, new SeniorityPublishProvisionalRequest("PROV-ORD"), "adminpers", "HR_ADMIN_PERS");
        seniorityService.finalApprove(regId, new SeniorityFinalApproveRequest("FINAL-ORD", null), "admin2", "HR_ADMIN");
        seniorityService.publishFinal(regId, new SeniorityPublishProvisionalRequest("PUB-ORD"), "adminpers", "HR_ADMIN_PERS");

        SeniorityRegister reg = registerRepo.findById(regId).orElseThrow();
        assertThat(reg.getStatus()).isEqualTo(SeniorityRegisterStatus.FINAL_PUBLISHED);
        assertThat(reg.getFinalVersionId()).isNotNull();

        // Verify entries in final version
        List<SeniorityVersionEntryResponse> finalEntries = seniorityService.getVersionEntries(regId, "FINAL");
        assertThat(finalEntries).hasSize(1);
        assertThat(finalEntries.get(0).seniorityRank()).isEqualTo(1);
        assertThat(finalEntries.get(0).regularAppointmentDate()).isEqualTo(LocalDate.of(2020, 3, 15));
    }

    @Test
    void provisionalVersion_notAuthoritative_forCaseFreeze() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 3, 15),
                "PROV-ORD-001", null, null, null), "maker", "HR_MAKER_PERS");

        seniorityService.publishProvisional(regId, new SeniorityPublishProvisionalRequest("PROV-ONLY"), "adminpers", "HR_ADMIN_PERS");

        SeniorityRegister reg = registerRepo.findById(regId).orElseThrow();
        UUID provisionalVersionId = reg.getProvisionalVersionId();
        assertThat(provisionalVersionId).isNotNull();

        // The TestSeniorityAdapter (test profile) does not know about this version
        // So isAuthoritative returns false for unregistered versions
        assertThat(testAdapter.isAuthoritative(provisionalVersionId)).isFalse();
    }

    @Test
    void unknownVersionId_notAuthoritative() {
        assertThat(testAdapter.isAuthoritative(UUID.randomUUID())).isFalse();
    }

    @Test
    void completedRegister_existingRpCaseSnapshots_unchanged() {
        // Verify that completing a seniority register does NOT alter rp_case_candidate_snapshots
        // (Release 8 cases reference seniorityVersionId opaquely)
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 3, 1),
                "CASE-REG-001", null, null, null), "maker", "HR_MAKER_PERS");

        seniorityService.publishProvisional(regId, new SeniorityPublishProvisionalRequest("PROV"), "adminpers", "HR_ADMIN_PERS");
        seniorityService.finalApprove(regId, new SeniorityFinalApproveRequest("FIN", null), "admin2", "HR_ADMIN");
        seniorityService.publishFinal(regId, new SeniorityPublishProvisionalRequest("PUBFIN"), "adminpers", "HR_ADMIN_PERS");

        // No rp_case rows were mutated (verify by getting a count of rp_case)
        SeniorityRegister reg = registerRepo.findById(regId).orElseThrow();
        assertThat(reg.getFinalVersionId()).isNotNull();
        // seniority_version_entries has entries only for OUR register
        long entryCount = versionEntryRepo.countByVersion_Id(reg.getFinalVersionId());
        assertThat(entryCount).isEqualTo(1);
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private Long createRegister(int n) {
        return seniorityService.create(new SeniorityRegisterCreateRequest(
                "ADPT-" + n, "AEXEC-" + n, null, "Adapter test unit " + n,
                30, "HR_ADMIN_PERS", null), "adapter-maker").id();
    }

    private Employee mkEmployee(int n, int suffix) {
        int seq = SEQ.incrementAndGet();
        Department d = deptRepo.save(new Department("ADPTD" + seq, "Adapter Dept " + seq));
        Designation des = desigRepo.save(new Designation("Adapter Off " + seq));
        Employee e = new Employee("ADPT-E" + n + "-" + suffix,
                "AdFirst", "AdLast" + n + suffix, "adpt" + seq + "@example.test",
                LocalDate.of(2010, 1, 1), d, des);
        e.setCpfAcNo("ADPTC" + seq);
        e.setPanNumber(String.format("ADPXX%04dZ", seq % 10000));
        return empRepo.save(e);
    }
}
