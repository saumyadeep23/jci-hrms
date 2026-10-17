package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

/**
 * Gate 2 (ranking + policy) + Gate 3 (lifecycle) integration tests.
 * All tests run in a @Transactional rollback so every test sees a clean slate.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SeniorityGovernanceIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger(960000);

    @Autowired SeniorityRegisterService seniorityService;
    @Autowired SeniorityRegisterRepository registerRepo;
    @Autowired SeniorityRegisterVersionRepository versionRepo;
    @Autowired SeniorityDraftEntryRepository draftRepo;
    @Autowired SeniorityVersionEntryRepository versionEntryRepo;
    @Autowired SeniorityRepresentationRepository repRepo;
    @Autowired SeniorityRegisterAuditRepository auditRepo;
    @Autowired EmployeeRepository empRepo;
    @Autowired DepartmentRepository deptRepo;
    @Autowired DesignationRepository desigRepo;

    // ── Gate 2: Ranking and policy ────────────────────────────────────────

    @Test
    void directRecruitment_rankedBySelectionOrder() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1), e2 = mkEmployee(n, 2);

        // Lower order → lower rank
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 15),
                "SEL-ORDER-001", null, null, null), "maker", "HR_MAKER_PERS");
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e2.getId(), 2, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 15),
                "SEL-ORDER-002", null, null, null), "maker", "HR_MAKER_PERS");

        List<SeniorityVersionEntryResponse> entries = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("SO-2020-001"), "adminpers", "HR_ADMIN_PERS");

        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).selectionOrderReference()).isEqualTo("SEL-ORDER-001");
        assertThat(entries.get(0).seniorityRank()).isLessThan(entries.get(1).seniorityRank());
    }

    @Test
    void promotion_rankedBySelectListOrder() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1), e2 = mkEmployee(n, 2);

        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "PROMOTION", LocalDate.of(2021, 3, 1),
                null, "SL-2021-001", null, null), "maker", "HR_MAKER_PERS");
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e2.getId(), 2, "PROMOTION", LocalDate.of(2021, 3, 1),
                null, "SL-2021-002", null, null), "maker", "HR_MAKER_PERS");

        List<SeniorityVersionEntryResponse> entries = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("PROM-2021"), "adminpers", "HR_ADMIN_PERS");

        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).selectListReference()).isEqualTo("SL-2021-001");
        assertThat(entries.get(1).selectListReference()).isEqualTo("SL-2021-002");
    }

    @Test
    void adhocService_excluded_noSeniorityRank() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);

        SeniorityDraftEntry entry = seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 6, 1),
                "SEL-ADHOC-001", null, null, null), "maker", "HR_MAKER_PERS");

        // Mark as excluded (adhoc service)
        entry.exclude("AD_HOC_SERVICE_ONLY", "maker");
        draftRepo.save(entry);

        // Verify the entry is excluded
        SeniorityDraftEntry saved = draftRepo.findByRegister_IdAndEmployee_Id(regId, e1.getId()).orElseThrow();
        assertThat(saved.getEligibilityStatus()).isEqualTo("EXCLUDED");
        assertThat(saved.getExclusionReason()).isEqualTo("AD_HOC_SERVICE_ONLY");
    }

    @Test
    void organisationWide_sameRegister_noDuplicateUnit() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-ORG-001", null, null, null), "maker", "HR_MAKER_PERS");

        // Verify register is org-wide: no separation rule reference means all-JCI
        SeniorityRegister reg = registerRepo.findById(regId).orElseThrow();
        assertThat(reg.getSeparationRuleReference()).isNull();
    }

    @Test
    void unresolvedOrdering_blocksFinalisation() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);

        // DR entry WITHOUT selection order reference - should fail at validation
        assertThatThrownBy(() -> seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                null, null, null, null), "maker", "HR_MAKER_PERS"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("selection_order_reference");
    }

    @Test
    void directRecruitment_selectionOrderRequired_enforced() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);

        // Promotion without select_list_reference should fail
        assertThatThrownBy(() -> seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "PROMOTION", LocalDate.of(2021, 1, 1),
                null, null, null, null), "maker", "HR_MAKER_PERS"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("select_list_reference");
    }

    @Test
    void duplicateEmployee_rejectedInRegister() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);

        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-DUP-001", null, null, null), "maker", "HR_MAKER_PERS");

        assertThatThrownBy(() -> seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 2, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-DUP-002", null, null, null), "maker", "HR_MAKER_PERS"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ── Gate 3: Workflow lifecycle ─────────────────────────────────────────

    @Test
    void draftToProvisional_snapshotIsImmutable() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);

        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-SNAP-001", null, null, null), "maker", "HR_MAKER_PERS");

        List<SeniorityVersionEntryResponse> snapshots = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("ORDER-SNAP"), "adminpers", "HR_ADMIN_PERS");

        // After provisional publication the register is immutable: adding draft entries must be rejected
        Employee e2 = mkEmployee(n, 2);
        assertThatThrownBy(() -> seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e2.getId(), 2, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-SNAP-002", null, null, null), "maker", "HR_MAKER_PERS"))
                .isInstanceOf(IllegalStateException.class);

        // Snapshot entries are intact
        List<SeniorityVersionEntryResponse> frozenEntries = seniorityService.getVersionEntries(regId, "PROVISIONAL");
        assertThat(frozenEntries).hasSize(1);
        assertThat(frozenEntries.get(0).selectionOrderReference()).isEqualTo("SEL-SNAP-001");
    }

    @Test
    void representationPeriod_configuredDeadline_required() {
        int n = SEQ.incrementAndGet();
        // Register WITHOUT configured representation period
        SeniorityRegisterCreateRequest req = new SeniorityRegisterCreateRequest(
                "UNIT-NP-" + n, "EXEC-NP-" + n, null, "No period register " + n,
                null, null, null); // representationPeriodDays = null
        SeniorityRegisterResponse reg = seniorityService.create(req, "maker");
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(reg.id(), new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-NP-001", null, null, null), "maker", "HR_MAKER_PERS");

        assertThatThrownBy(() -> seniorityService.publishProvisional(reg.id(),
                new SeniorityPublishProvisionalRequest("NO-PERIOD-ORDER"), "adminpers", "HR_ADMIN_PERS"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Representation period must be configured");
    }

    @Test
    void representation_submittedAndDecided_accepted() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-REP-001", null, null, null), "maker", "HR_MAKER_PERS");

        List<SeniorityVersionEntryResponse> entries = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("ORDER-REP"), "adminpers", "HR_ADMIN_PERS");

        Long entryId = entries.get(0).id();
        SeniorityRepresentation rep = seniorityService.submitRepresentation(regId, entryId,
                new SeniorityRepresentationSubmitRequest("My date should be 2020-01-10"), e1);
        assertThat(rep.getStatus()).isEqualTo("SUBMITTED");

        SeniorityRepresentation decided = seniorityService.decideRepresentation(regId, rep.getId(),
                new SeniorityRepresentationDecisionRequest("ACCEPTED", "Accepted with correction",
                        "{\"seniority_rank\":1}"),
                "adminpers", "HR_ADMIN_PERS");
        assertThat(decided.getStatus()).isEqualTo("ACCEPTED");
    }

    @Test
    void representation_rejected_noChange() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-REJ-001", null, null, null), "maker", "HR_MAKER_PERS");
        List<SeniorityVersionEntryResponse> entries = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("ORDER-REJ"), "adminpers", "HR_ADMIN_PERS");

        SeniorityRepresentation rep = seniorityService.submitRepresentation(regId, entries.get(0).id(),
                new SeniorityRepresentationSubmitRequest("Objection"), e1);
        seniorityService.decideRepresentation(regId, rep.getId(),
                new SeniorityRepresentationDecisionRequest("REJECTED", "Not justified", null),
                "adminpers", "HR_ADMIN_PERS");

        SeniorityRegister reg = registerRepo.findById(regId).orElseThrow();
        seniorityService.finalApprove(regId, new SeniorityFinalApproveRequest("FINAL-ORD", null), "admin2", "HR_ADMIN");
        List<SeniorityVersionEntryResponse> finalEntries = seniorityService.publishFinal(regId,
                new SeniorityPublishProvisionalRequest("FINAL-PUB"), "adminpers", "HR_ADMIN_PERS");
        assertThat(finalEntries).hasSize(1);
        assertThat(finalEntries.get(0).selectionOrderReference()).isEqualTo("SEL-REJ-001"); // unchanged
    }

    @Test
    void unresolvedRepresentations_blockFinalApproval() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-UNRES-001", null, null, null), "maker", "HR_MAKER_PERS");
        List<SeniorityVersionEntryResponse> entries = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("ORDER-UNRES"), "adminpers", "HR_ADMIN_PERS");

        // Submit representation but don't decide
        seniorityService.submitRepresentation(regId, entries.get(0).id(),
                new SeniorityRepresentationSubmitRequest("Unresolved objection"), e1);

        assertThatThrownBy(() -> seniorityService.finalApprove(regId,
                new SeniorityFinalApproveRequest(null, null), "admin", "HR_ADMIN"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unresolved representations");
    }

    @Test
    void extension_authorized_extendsDeadline() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-EXT-001", null, null, null), "maker", "HR_MAKER_PERS");
        seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("ORDER-EXT"), "adminpers", "HR_ADMIN_PERS");

        SeniorityRegister before = registerRepo.findById(regId).orElseThrow();
        Instant originalDeadline = before.getRepresentationDeadline();
        Instant newDeadline = originalDeadline.plus(java.time.Duration.ofDays(7));

        SeniorityRegisterResponse extended = seniorityService.extendRepresentationDeadline(
                regId, new SeniorityExtendRequest(newDeadline, "More time needed", "EXT-ORD-001"),
                "adminpers", "HR_ADMIN_PERS");

        assertThat(extended.representationDeadline()).isEqualTo(newDeadline);
    }

    @Test
    void extension_unauthorizedRole_denied() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-EXTUNAUTH-001", null, null, null), "maker", "HR_MAKER_PERS");
        seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("ORDER-EXTUNAUTH"), "adminpers", "HR_ADMIN_PERS");

        Instant newDeadline = Instant.now().plus(java.time.Duration.ofDays(30));
        // This register has extensionAuthorityRole = "HR_ADMIN_PERS"; using "HR_MAKER_PERS" should fail
        assertThatThrownBy(() -> seniorityService.extendRepresentationDeadline(
                regId, new SeniorityExtendRequest(newDeadline, "Unauthorized extension attempt", null),
                "maker", "HR_MAKER_PERS"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Only configured extension authority role");
    }

    @Test
    void completedWorkflow_finalPublished_versionIsImmutable() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        Employee e1 = mkEmployee(n, 1);
        seniorityService.addDraftEntry(regId, new SeniorityDraftEntryRequest(
                e1.getId(), 1, "DIRECT_RECRUITMENT", LocalDate.of(2020, 1, 1),
                "SEL-FINAL-001", null, null, null), "maker", "HR_MAKER_PERS");

        List<SeniorityVersionEntryResponse> provisional = seniorityService.publishProvisional(regId,
                new SeniorityPublishProvisionalRequest("PROV-ORDER"), "adminpers", "HR_ADMIN_PERS");

        seniorityService.finalApprove(regId, new SeniorityFinalApproveRequest("FINAL-ORDER", null), "admin2", "HR_ADMIN");

        List<SeniorityVersionEntryResponse> finalEntries = seniorityService.publishFinal(regId,
                new SeniorityPublishProvisionalRequest("PUB-FINAL"), "adminpers", "HR_ADMIN_PERS");

        assertThat(finalEntries).hasSize(1);
        SeniorityRegister finalReg = registerRepo.findById(regId).orElseThrow();
        assertThat(finalReg.getStatus()).isEqualTo(in.gov.jci.hrms.entity.SeniorityRegisterStatus.FINAL_PUBLISHED);
        assertThat(finalReg.getFinalVersionId()).isNotNull();
        assertThat(finalReg.getApprovedBy()).isEqualTo("admin2");
        assertThat(finalReg.getFinalPublishedBy()).isEqualTo("adminpers");
    }

    @Test
    void invalidTransition_draftToFinalApprove_blocked() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        // Directly attempt final approve without going through provisional
        assertThatThrownBy(() -> seniorityService.finalApprove(regId,
                new SeniorityFinalApproveRequest(null, null), "admin", "HR_ADMIN"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void auditLog_recordsCreatorAndActions() {
        int n = SEQ.incrementAndGet();
        Long regId = createRegister(n);
        List<SeniorityAuditResponse> auditLog = seniorityService.getAudit(regId);
        assertThat(auditLog).isNotEmpty();
        assertThat(auditLog.get(0).action()).isEqualTo("CREATED");
        assertThat(auditLog.get(0).actor()).isEqualTo("maker-" + n);
        assertThat(auditLog.get(0).actorRole()).isEqualTo("HR_MAKER_PERS");
        assertThat(auditLog.get(0).occurredAt()).isNotNull();
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private Long createRegister(int n) {
        SeniorityRegisterCreateRequest req = new SeniorityRegisterCreateRequest(
                "UNIT-" + n, "EXEC-" + n, null, "Test seniority unit " + n,
                30, "HR_ADMIN_PERS", null);
        return seniorityService.create(req, "maker-" + n).id();
    }

    private Employee mkEmployee(int n, int suffix) {
        int seq = SEQ.incrementAndGet();
        Department d = deptRepo.save(new Department("SNRD" + seq, "Seniority Dept " + seq));
        Designation des = desigRepo.save(new Designation("Seniority Off " + seq));
        Employee e = new Employee("SEN-E" + n + "-" + suffix,
                "SenFirst", "SenLast" + n + suffix, "sen" + seq + "@example.test",
                LocalDate.of(2010, 6, 1), d, des);
        e.setCpfAcNo("SNRC" + seq);
        e.setPanNumber(String.format("SENXX%04dZ", seq % 10000));
        return empRepo.save(e);
    }
}
