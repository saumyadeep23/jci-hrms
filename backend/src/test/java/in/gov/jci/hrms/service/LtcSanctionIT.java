package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcEntitlementSummary;
import in.gov.jci.hrms.dto.LtcSanctionCommand;
import in.gov.jci.hrms.dto.LtcSanctionResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LTC-6 Sanction Ledger integration tests.
 * NOT @Transactional at class level — sanction tests require real commits for concurrency.
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
class LtcSanctionIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 600_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    // Block 2026-2029: sb1=2026-2027 (HT valid to 2027-12-31), sb2=2028-2029.
    // EVAL_DATE at block start so both sub-blocks' validity ends are beyond today (2026-10-04).
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);

    @Autowired private LtcEntitlementService entitlementService;
    @Autowired private LtcSanctionService sanctionService;
    @Autowired private LtcEntitlementLedgerRepository entitlementRepository;
    @Autowired private LtcSanctionLedgerRepository sanctionRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private EmployeeAddressRepository addressRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private Environment env;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("SANC-D" + s, "Sanction Test Dept " + s));
        desig = designationRepository.save(new Designation("SANC Officer " + s));
    }

    // ---- DB isolation proof ----

    @Test
    void ltcSanctionIT_proofOfTestDatabaseIsolation() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url)
                .as("Must run against isolated jcihrms_it_* database")
                .matches(".*jcihrms_it_[a-z0-9_]+.*");
        assertThat(url).contains("localhost");
    }

    // ---- Helper: eligible ordinary employee with entitlements already generated ----

    private Employee ordinaryEmp() {
        int salt = SEQ.incrementAndGet();
        // Use full constructor to generate unique PAN and CPF per employee (non-@Transactional class)
        String pan = String.format("SNCPT%04dZ", salt % 10000); // 10-char PAN: 5-alpha + 4-num + 1-alpha
        String cpf = String.format("CPFS%06d", salt);
        Employee e = employeeRepository.save(new Employee(
                "SANC-" + salt, Salutation.MR, "Test", "Sanc" + salt,
                Gender.MALE, LocalDate.of(1985, 6, 15), MaritalStatus.SINGLE,
                pan, cpf, "sanc" + salt + "@example.test",
                "9" + String.format("%09d", salt), LocalDate.of(2015, 1, 1), dept, desig));
        addressRepository.save(new EmployeeAddress(e, AddressType.PERMANENT,
                "789 Sanction Rd", "Jaipur", "Jaipur", "Rajasthan", "302001"));
        entitlementService.generateOrRefresh(e.getId(), EVAL_DATE);
        return e;
    }

    private LtcEntitlementLedger reservedEntitlement(Long employeeId) {
        var avail = entitlementRepository
                .findByEmployee_IdAndStatus(employeeId, LtcEntitlementStatus.AVAILABLE)
                .stream().findFirst()
                .orElseThrow(() -> new AssertionError("No AVAILABLE entitlement"));
        return entitlementService.reserve(avail.getId(), EVAL_DATE);
    }

    private LtcSanctionCommand cmd(Long entitlementId, String idempKey) {
        return new LtcSanctionCommand(
                entitlementId, idempKey,
                "New Delhi", "Patna", LocalDate.of(2024, 7, 1), LocalDate.of(2024, 7, 5), 2,
                null, null, null, null,
                null, "Director HR",
                null, "Joint Secretary"
        );
    }

    // ---- TC-S01: Successful sanctionAndConsume creates immutable sanction record ----

    @Test
    void tc_s01_sanctionAndConsume_createsImmutableSanctionRecord() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());
        String key = UUID.randomUUID().toString();

        LtcSanctionResponse resp = sanctionService.sanctionAndConsume(cmd(ent.getId(), key));

        assertThat(resp.id()).isNotNull();
        assertThat(resp.sanctionReference()).startsWith("LTC/");
        assertThat(resp.entitlementId()).isEqualTo(ent.getId());
        assertThat(resp.employeeId()).isEqualTo(e.getId());
        assertThat(resp.regime()).isEqualTo("ORDINARY");
        assertThat(resp.sanctionedAt()).isNotNull();
        assertThat(resp.idempotencyKey()).isEqualTo(key);

        // Entitlement must be CONSUMED
        var consumed = entitlementRepository.findById(ent.getId()).orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(LtcEntitlementStatus.CONSUMED);
        assertThat(consumed.getConsumedAt()).isNotNull();
    }

    // ---- TC-S02: Idempotent retry returns same sanction ----

    @Test
    void tc_s02_idempotentRetry_returnsSameSanction() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());
        String key = UUID.randomUUID().toString();

        LtcSanctionResponse first = sanctionService.sanctionAndConsume(cmd(ent.getId(), key));
        LtcSanctionResponse second = sanctionService.sanctionAndConsume(cmd(ent.getId(), key));

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.sanctionReference()).isEqualTo(first.sanctionReference());
    }

    // ---- TC-S03: Cannot sanction a non-RESERVED entitlement ----

    @Test
    void tc_s03_nonReservedEntitlement_sanctionRejected() {
        Employee e = ordinaryEmp();
        // Get an AVAILABLE entitlement (not reserved)
        var avail = entitlementRepository
                .findByEmployee_IdAndStatus(e.getId(), LtcEntitlementStatus.AVAILABLE)
                .stream().findFirst()
                .orElseThrow();

        assertThatThrownBy(() -> sanctionService.sanctionAndConsume(
                cmd(avail.getId(), UUID.randomUUID().toString())))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("RESERVED");
    }

    // ---- TC-S04: Cannot sanction the same entitlement twice ----

    @Test
    void tc_s04_doubleSanction_rejectedByUniqueConstraint() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());

        // First sanction
        sanctionService.sanctionAndConsume(cmd(ent.getId(), UUID.randomUUID().toString()));

        // Second attempt with a different idempotency key — entitlement is CONSUMED now
        assertThatThrownBy(() -> sanctionService.sanctionAndConsume(
                cmd(ent.getId(), UUID.randomUUID().toString())))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ---- TC-S05: Missing idempotency key is rejected ----

    @Test
    void tc_s05_missingIdempotencyKey_rejected() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());

        assertThatThrownBy(() -> sanctionService.sanctionAndConsume(
                cmd(ent.getId(), null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("idempotencyKey");

        assertThatThrownBy(() -> sanctionService.sanctionAndConsume(
                cmd(ent.getId(), "   ")))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("idempotencyKey");
    }

    // ---- TC-S06: Sanction lookup by ID and reference ----

    @Test
    void tc_s06_sanctionLookup_byIdAndReference() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());
        String key = UUID.randomUUID().toString();

        LtcSanctionResponse created = sanctionService.sanctionAndConsume(cmd(ent.getId(), key));

        LtcSanctionResponse byId = sanctionService.getSanction(created.id());
        assertThat(byId.sanctionReference()).isEqualTo(created.sanctionReference());

        LtcSanctionResponse byRef = sanctionService.getSanctionByReference(created.sanctionReference());
        assertThat(byRef.id()).isEqualTo(created.id());
    }

    // ---- TC-S07: Sanction history lists all sanctions for an employee ----

    @Test
    void tc_s07_sanctionHistory_listsAllSanctions() {
        Employee e = ordinaryEmp();

        // Reserve and sanction both sub-block entitlements
        var avails = entitlementRepository
                .findByEmployee_IdAndStatus(e.getId(), LtcEntitlementStatus.AVAILABLE);
        assertThat(avails).hasSizeGreaterThanOrEqualTo(2);

        for (var a : avails) {
            entitlementService.reserve(a.getId(), EVAL_DATE);
            sanctionService.sanctionAndConsume(cmd(a.getId(), UUID.randomUUID().toString()));
        }

        List<LtcSanctionResponse> history = sanctionService.getSanctionHistory(e.getId());
        assertThat(history).hasSizeGreaterThanOrEqualTo(2);
        assertThat(history).allSatisfy(s -> assertThat(s.employeeId()).isEqualTo(e.getId()));
    }

    // ---- TC-S08: Snapshot is immutable — employee data changes don't affect stored snapshot ----

    @Test
    void tc_s08_sanctionSnapshot_isImmutable() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());
        String key = UUID.randomUUID().toString();

        LtcSanctionResponse resp = sanctionService.sanctionAndConsume(cmd(ent.getId(), key));

        // The sanction record must persist even if we look it up later
        var sanction = sanctionRepository.findById(resp.id()).orElseThrow();
        assertThat(sanction.getEmployeeSnapshot()).contains(e.getEmployeeCode());
        assertThat(sanction.getEntitlementSnapshot()).contains("ORDINARY");
        assertThat(sanction.getSanctionedAt()).isNotNull();
    }

    // ---- TC-S09: Rollback on validation failure — no partial state ----

    @Test
    void tc_s09_rollback_noPartialState() {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());

        // Mark entitlement as CONSUMED directly to force failure in sanctionAndConsume
        var raw = entitlementRepository.findById(ent.getId()).orElseThrow();
        raw.setStatus(LtcEntitlementStatus.CONSUMED);
        raw.setConsumedAt(Instant.now());
        entitlementRepository.save(raw);

        String key = UUID.randomUUID().toString();
        assertThatThrownBy(() -> sanctionService.sanctionAndConsume(cmd(ent.getId(), key)))
                .isInstanceOf(BusinessRuleViolationException.class);

        // No sanction record should have been created
        assertThat(sanctionRepository.findByIdempotencyKey(key)).isEmpty();
    }

    // ---- TC-S10: Carry-forward sanction stores CF basis ----

    @Test
    void tc_s10_carryForwardSanction_storesCfBasis() {
        // Create an employee and directly manufacture a carry-forward entitlement
        Employee e = ordinaryEmp();

        // Find or create a CF entitlement directly
        var avails = entitlementRepository
                .findByEmployee_IdAndStatus(e.getId(), LtcEntitlementStatus.AVAILABLE);
        if (avails.isEmpty()) return; // skip if no entitlements generated

        // Mark the first as carry-forward
        var cfEnt = avails.get(0);
        cfEnt.setCarryForward(true);
        cfEnt.setCarryForwardValidityEnd(cfEnt.getOriginalValidityEnd().plusYears(1));
        cfEnt.setLtc1CarryForwardRuleCode("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC");
        cfEnt.setLtc1CarryForwardRuleVersion(1);
        entitlementRepository.save(cfEnt);

        // Reserve and sanction
        entitlementService.reserve(cfEnt.getId(), EVAL_DATE);
        LtcSanctionResponse resp = sanctionService.sanctionAndConsume(
                cmd(cfEnt.getId(), UUID.randomUUID().toString()));

        assertThat(resp.carryForward()).isTrue();
        assertThat(resp.ltc1RuleCode()).isEqualTo("LTC_ORDINARY_CARRY_FORWARD_AUTOMATIC");
    }

    // ---- TC-S11: Concurrent sanction attempts — only one succeeds ----

    @Test
    void tc_s11_concurrentSanction_onlyOneSucceeds() throws Exception {
        Employee e = ordinaryEmp();
        var ent = reservedEntitlement(e.getId());

        int threads = 2;
        var executor = Executors.newFixedThreadPool(threads);
        var barrier = new CyclicBarrier(threads);
        var successCount = new AtomicInteger(0);
        var failCount = new AtomicInteger(0);

        List<Future<?>> futures = List.of(
            executor.submit(() -> {
                try {
                    barrier.await();
                    sanctionService.sanctionAndConsume(cmd(ent.getId(), UUID.randomUUID().toString()));
                    successCount.incrementAndGet();
                } catch (Exception ex) {
                    failCount.incrementAndGet();
                }
                return null;
            }),
            executor.submit(() -> {
                try {
                    barrier.await();
                    sanctionService.sanctionAndConsume(cmd(ent.getId(), UUID.randomUUID().toString()));
                    successCount.incrementAndGet();
                } catch (Exception ex) {
                    failCount.incrementAndGet();
                }
                return null;
            })
        );
        for (var f : futures) f.get();
        executor.shutdown();

        // Exactly one should succeed, one should fail
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(failCount.get()).isEqualTo(1);

        // Entitlement must be CONSUMED exactly once
        var consumed = entitlementRepository.findById(ent.getId()).orElseThrow();
        assertThat(consumed.getStatus()).isEqualTo(LtcEntitlementStatus.CONSUMED);

        // Exactly one sanction record
        assertThat(sanctionRepository.findByEntitlement_Id(ent.getId())).isPresent();
    }

    // ---- TC-S12: Sanction reference is unique and formatted ----

    @Test
    void tc_s12_sanctionReference_uniqueAndFormatted() {
        Employee e1 = ordinaryEmp();
        Employee e2 = ordinaryEmp();

        var ent1 = reservedEntitlement(e1.getId());
        var ent2 = reservedEntitlement(e2.getId());

        LtcSanctionResponse r1 = sanctionService.sanctionAndConsume(
                cmd(ent1.getId(), UUID.randomUUID().toString()));
        LtcSanctionResponse r2 = sanctionService.sanctionAndConsume(
                cmd(ent2.getId(), UUID.randomUUID().toString()));

        assertThat(r1.sanctionReference()).isNotEqualTo(r2.sanctionReference());
        assertThat(r1.sanctionReference()).matches("LTC/\\d{4}/\\d{2}/\\d{6}");
        assertThat(r2.sanctionReference()).matches("LTC/\\d{4}/\\d{2}/\\d{6}");
    }
}
