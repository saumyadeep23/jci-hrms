package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcApplicationRequest;
import in.gov.jci.hrms.dto.LtcApplicationResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcEntitlementLedger;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LTC-3 employee portal service integration tests.
 * Uses Testcontainers isolated DB — never touches operational jcihrms.
 */
@SpringBootTest
@Transactional
class LtcApplicationIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 800_000);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    // Block 2026-2029: validity start 2026-01-01; 3-month advance window opens 2025-10-01.
    // Use today (2026-10-05) which is within the 2026-2029 block → AVAILABLE.
    private static final LocalDate EVAL_DATE = LocalDate.of(2026, 1, 1);
    // Advance window test: set clock to 2025-11-01 (3 months before 2026-01-01)
    private static final LocalDate ADVANCE_DATE = LocalDate.of(2025, 11, 1);

    @Autowired private LtcApplicationService applicationService;
    @Autowired private LtcEntitlementService entitlementService;
    @Autowired private LtcApplicationRepository applicationRepository;
    @Autowired private LtcEntitlementLedgerRepository entitlementRepository;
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
        dept = departmentRepository.save(new Department("LTCA-D" + s, "LTC App Test Dept " + s));
        desig = designationRepository.save(new Designation("LTCA Officer " + s));
    }

    // ---- DB isolation proof ----

    @Test
    void dbIsTestContainer() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url).matches(".*jcihrms_it_[a-z0-9_]+.*");
    }

    @Test
    void idempotentReplayCannotReturnAnotherEmployeesApplication() {
        Employee first=freshEmployee(); Employee second=freshEmployee();
        var firstEnt=availableEntitlement(first); var secondEnt=availableEntitlement(second);
        var a=applicationService.createDraft(draftReq(firstEnt),first.getEmployeeCode());
        var b=applicationService.createDraft(draftReq(secondEnt),second.getEmployeeCode());
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(),IST));
        String key=UUID.randomUUID().toString();
        applicationService.submit(a.id(),first.getEmployeeCode(),key);
        assertThatThrownBy(()->applicationService.submit(b.id(),second.getEmployeeCode(),key))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("different application");
    }

    // ---- Fixtures -----------------------------------------------------------

    private Employee freshEmployee() {
        int n = SEQ.incrementAndGet();
        Employee e = new Employee("LTCA" + n, "First" + n, "Last" + n,
                n + "@ltca.test", LocalDate.of(2000, 1, 1), dept, desig);
        e.setCpfAcNo("CPFA" + n);
        e.setPanNumber("ABCLT" + String.format("%04d", n % 10000) + "A");
        return employeeRepository.save(e);
    }

    private LtcEntitlementLedger availableEntitlement(Employee emp) {
        // LTC-1 eligibility requires a home town or permanent address.
        addressRepository.save(new EmployeeAddress(emp, AddressType.PERMANENT,
                "123 Test St", "Patna", "Patna", "Bihar", "800001"));
        entitlementService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        entitlementService.generateOrRefresh(emp.getId(), EVAL_DATE);
        entitlementService.setClock(Clock.system(IST));
        return entitlementRepository.findByEmployee_IdOrderByOriginalValidityStartAsc(emp.getId())
                .stream().filter(e -> e.getStatus() == LtcEntitlementStatus.AVAILABLE).findFirst()
                .orElseThrow(() -> new IllegalStateException("No AVAILABLE entitlement for test setup"));
    }

    private LtcApplicationRequest draftReq(LtcEntitlementLedger ent) {
        return new LtcApplicationRequest(
                ent.getId(), "New Delhi", "Patna",
                null, null, null, null, null, null, null, "Annual LTC", null, null);
    }

    // ---- tc_a01: create draft -----------------------------------------------

    @Test
    void tc_a01_createDraft_status_DRAFT() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse resp = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        assertThat(resp.status()).isEqualTo("DRAFT");
        assertThat(resp.employeeCode()).isEqualTo(emp.getEmployeeCode());
        assertThat(resp.entitlementId()).isEqualTo(ent.getId());
        assertThat(resp.id()).isPositive();
    }

    // ---- tc_a02: submit reserves entitlement --------------------------------

    @Test
    void tc_a02_submit_reservesEntitlement_statusSUBMITTED() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        // Use a clock within the entitlement validity period
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        LtcApplicationResponse submitted = applicationService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        assertThat(submitted.status()).isEqualTo("SUBMITTED");
        assertThat(submitted.applicationRef()).startsWith("LTC-APP/");

        // Entitlement must now be RESERVED
        LtcEntitlementLedger reloaded = entitlementRepository.findById(ent.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(LtcEntitlementStatus.RESERVED);
    }

    // ---- tc_a03: submit outside advance window rejected ---------------------

    @Test
    void tc_a03_submit_beforeAdvanceWindow_rejected() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        // Set clock to more than 3 months before validity start (validity start = 2026-01-01)
        LocalDate tooEarly = LocalDate.of(2025, 9, 1); // > 3 months before 2026-01-01
        applicationService.setClock(Clock.fixed(tooEarly.atStartOfDay(IST).toInstant(), IST));

        assertThatThrownBy(() -> applicationService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Application window opens on");
    }

    // ---- tc_a04: advance window submit sets is_advance flag -----------------

    @Test
    void tc_a04_submit_inAdvanceWindow_isAdvanceTrue() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        // 2025-11-01 is within 3-month advance window before 2026-01-01
        applicationService.setClock(Clock.fixed(ADVANCE_DATE.atStartOfDay(IST).toInstant(), IST));

        LtcApplicationResponse submitted = applicationService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.status()).isEqualTo("SUBMITTED");
        assertThat(submitted.advance()).isTrue();
    }

    // ---- tc_a05: submit within validity period sets is_advance=false --------

    @Test
    void tc_a05_submit_duringValidityPeriod_isAdvanceFalse() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));

        LtcApplicationResponse submitted = applicationService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());
        assertThat(submitted.advance()).isFalse();
    }

    // ---- tc_a06: submit idempotency -----------------------------------------

    @Test
    void tc_a06_submit_idempotent_sameKeyReturnsSameApp() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        String key = UUID.randomUUID().toString();

        LtcApplicationResponse s1 = applicationService.submit(draft.id(), emp.getEmployeeCode(), key);
        LtcApplicationResponse s2 = applicationService.submit(draft.id(), emp.getEmployeeCode(), key);

        assertThat(s1.id()).isEqualTo(s2.id());
        assertThat(s1.applicationRef()).isEqualTo(s2.applicationRef());
    }

    // ---- tc_a07: submit with wrong employee code blocked --------------------

    @Test
    void tc_a07_submit_differentEmployee_blocked() {
        Employee emp = freshEmployee();
        Employee other = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));

        assertThatThrownBy(() -> applicationService.submit(draft.id(), other.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong to");
    }

    // ---- tc_a08: entitlement for wrong employee blocked ---------------------

    @Test
    void tc_a08_entitlement_wrongEmployee_blocked() {
        Employee emp = freshEmployee();
        Employee other = freshEmployee();
        LtcEntitlementLedger otherEnt = availableEntitlement(other);

        assertThatThrownBy(() -> applicationService.createDraft(draftReq(otherEnt), emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("does not belong to");
    }

    // ---- tc_a09: my applications list ---------------------------------------

    @Test
    void tc_a09_myApplications_returnsOwnApplications() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);
        applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());

        List<LtcApplicationResponse> apps = applicationService.getMyApplications(emp.getEmployeeCode());
        assertThat(apps).hasSize(1);
        assertThat(apps.get(0).employeeCode()).isEqualTo(emp.getEmployeeCode());
    }

    // ---- tc_a10: scrutiny route NORMAL for regular employee -----------------

    @Test
    void tc_a10_scrutinyRoute_normalEmployee_isNORMAL() {
        Employee emp = freshEmployee();
        String route = applicationService.computeScrutinyRoute(emp.getId());
        assertThat(route).isEqualTo("NORMAL");
    }

    // ---- tc_a11: submit missing journeyFrom blocked -------------------------

    @Test
    void tc_a11_submit_missingJourneyFrom_blocked() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationRequest noFrom = new LtcApplicationRequest(
                ent.getId(), null, "Patna", null, null, null, null, null, null, null, null, null, null);
        LtcApplicationResponse draft = applicationService.createDraft(noFrom, emp.getEmployeeCode());
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));

        assertThatThrownBy(() -> applicationService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("journeyFrom");
    }

    // ---- tc_a12: update draft allowed, updates fields -----------------------

    @Test
    void tc_a12_updateDraft_updatesFields() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        LtcApplicationRequest update = new LtcApplicationRequest(
                null, "Mumbai", "Delhi", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10),
                null, null, null, null, null, "Updated remarks", null, null);
        LtcApplicationResponse updated = applicationService.updateDraft(draft.id(), update, emp.getEmployeeCode());

        assertThat(updated.journeyFrom()).isEqualTo("Mumbai");
        assertThat(updated.journeyTo()).isEqualTo("Delhi");
    }

    // ---- tc_a13: update submitted app is blocked ----------------------------

    @Test
    void tc_a13_updateDraft_afterSubmit_blocked() {
        Employee emp = freshEmployee();
        LtcEntitlementLedger ent = availableEntitlement(emp);

        LtcApplicationResponse draft = applicationService.createDraft(draftReq(ent), emp.getEmployeeCode());
        applicationService.setClock(Clock.fixed(EVAL_DATE.atStartOfDay(IST).toInstant(), IST));
        applicationService.submit(draft.id(), emp.getEmployeeCode(), UUID.randomUUID().toString());

        LtcApplicationRequest update = new LtcApplicationRequest(
                null, "Mumbai", "Delhi", null, null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> applicationService.updateDraft(draft.id(), update, emp.getEmployeeCode()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot be edited");
    }

    // ---- tc_a14: get non-existent application --------------------------------

    @Test
    void tc_a14_getApplication_notFound() {
        assertThatThrownBy(() -> applicationService.getApplication(999_999_999L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not found");
    }
}
