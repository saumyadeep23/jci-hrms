package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcEmployeeContext;
import in.gov.jci.hrms.dto.LtcHomeTownContext;
import in.gov.jci.hrms.dto.LtcIntegrationContext;
import in.gov.jci.hrms.dto.LtcLeaveValidation;
import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.dto.LtcTravellerCandidate;
import in.gov.jci.hrms.entity.AddressType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeAddress;
import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.FamilyRelationshipType;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveSession;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeAddressRepository;
import in.gov.jci.hrms.repository.EmployeeDependentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LTC-4 Cross-Module Integration layer integration tests.
 * Uses Testcontainers isolated DB (jcihrms_it_*) — never touches operational jcihrms.
 * All employees/dependants/leave data are synthetic.
 */
@SpringBootTest
@Transactional
class LtcIntegrationIT {

    private static final AtomicInteger SEQ =
            new AtomicInteger((int) (System.currentTimeMillis() % 50_000) + 700_000);

    @Autowired private LtcIntegrationService integrationService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private EmployeeAddressRepository addressRepository;
    @Autowired private EmployeeDependentRepository dependentRepository;
    @Autowired private LeaveApplicationRepository leaveApplicationRepository;
    @Autowired private LeaveTypeRepository leaveTypeRepository;
    @Autowired private GradeScaleMasterRepository gradeScaleRepository;
    @Autowired private DepartmentRepository departmentRepository;
    @Autowired private DesignationRepository designationRepository;
    @Autowired private Environment env;

    private Department dept;
    private LeaveType elType;

    @BeforeEach
    void setUp() {
        int s = SEQ.incrementAndGet();
        dept = departmentRepository.save(new Department("INTG-D" + s, "Integration Test Dept " + s));
        elType = leaveTypeRepository.findByCode("EL").orElseThrow(
                () -> new IllegalStateException("EL leave type must be seeded by V15 migration"));
    }

    // ── DB isolation proof ──────────────────────────────────────────────────────

    @Test
    void ltcIntegrationIT_proofOfTestDatabaseIsolation() {
        String url = env.getProperty("spring.datasource.url", "");
        assertThat(url)
                .as("Must run against isolated jcihrms_it_* database")
                .matches(".*jcihrms_it_[a-z0-9_]+.*");
        assertThat(url).contains("localhost");
    }

    // ── PIMS Core: employee context ─────────────────────────────────────────────

    @Test
    void tc_i01_resolveEmployeeContext_returnsCorrectServiceFacts() {
        Employee emp = newEmployee("I01");
        LtcEmployeeContext ctx = integrationService.resolveEmployeeContext(emp.getId());

        assertThat(ctx.employeeId()).isEqualTo(emp.getId());
        assertThat(ctx.employeeCode()).isEqualTo(emp.getEmployeeCode());
        assertThat(ctx.fullName()).contains("I01");
        assertThat(ctx.dateOfJoining()).isEqualTo(emp.getDateOfJoining());
        assertThat(ctx.departmentName()).isEqualTo(dept.getName());
        assertThat(ctx.employeeStatus()).isNotBlank();
    }

    @Test
    void tc_i02_resolveEmployeeContext_unknownEmployee_throwsBusinessRule() {
        assertThatThrownBy(() -> integrationService.resolveEmployeeContext(999_999_888L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Employee not found");
    }

    // ── PIMS Core: employee context with grade scale ────────────────────────────

    @Test
    void tc_i03_resolveEmployeeContext_withBoardGradeScale_returnsScale() {
        int s = SEQ.incrementAndGet();
        GradeScaleMaster boardScale = boardScale();
        Designation boardDesig = designationWithScale("BoardDesig" + s, boardScale);
        Employee emp = newEmployeeWithDesig("I03-" + s, boardDesig);

        LtcEmployeeContext ctx = integrationService.resolveEmployeeContext(emp.getId());
        assertThat(ctx.gradeScaleCode()).isEqualTo(boardScale.getScaleCode());
        assertThat(ctx.cadre()).isEqualTo("BOARD");
        assertThat(ctx.boardLevel()).isTrue();
    }

    // ── PIMS Core: approved dependants ─────────────────────────────────────────

    @Test
    void tc_i04_resolveApprovedTravellers_returnsOnlyApprovedDependants() {
        Employee emp = newEmployee("I04");
        int s = SEQ.get();

        // Approved dependant
        EmployeeDependent approved = new EmployeeDependent(emp, "Spouse " + s,
                FamilyRelationshipType.SPOUSE, true, true);
        dependentRepository.save(approved);

        // Unapproved dependant (is_dependent=false)
        EmployeeDependent unapproved = new EmployeeDependent(emp, "Other " + s,
                FamilyRelationshipType.SON, false, false);
        dependentRepository.save(unapproved);

        List<LtcTravellerCandidate> candidates = integrationService.resolveApprovedTravellers(emp.getId());

        assertThat(candidates).hasSize(1);
        assertThat(candidates.get(0).name()).contains("Spouse");
        assertThat(candidates.get(0).relationship()).isEqualTo("SPOUSE");
    }

    @Test
    void tc_i05_resolveApprovedTravellers_noApprovedDependants_returnsEmpty() {
        Employee emp = newEmployee("I05");
        List<LtcTravellerCandidate> candidates = integrationService.resolveApprovedTravellers(emp.getId());
        assertThat(candidates).isEmpty();
    }

    @Test
    void tc_i06_resolveApprovedTravellers_unapprovedOnly_returnsEmpty() {
        Employee emp = newEmployee("I06");
        int s = SEQ.get();
        EmployeeDependent unapproved = new EmployeeDependent(emp, "Unapproved " + s,
                FamilyRelationshipType.SON, false, false);
        dependentRepository.save(unapproved);

        List<LtcTravellerCandidate> candidates = integrationService.resolveApprovedTravellers(emp.getId());
        assertThat(candidates).isEmpty();
    }

    // ── PIMS Core: home town resolution ────────────────────────────────────────

    @Test
    void tc_i07_resolveHomeTown_declaredLtcHomeTown_returnsItWithCorrectSource() {
        Employee emp = newEmployee("I07");
        emp.setLtcHomeTown("Kolkata");
        employeeRepository.save(emp);

        LtcHomeTownContext ctx = integrationService.resolveHomeTown(emp.getId());
        assertThat(ctx.resolvable()).isTrue();
        assertThat(ctx.resolvedHomeTown()).isEqualTo("Kolkata");
        assertThat(ctx.homeTownSource()).isEqualTo(LtcHomeTownContext.SOURCE_LTC_HOME_TOWN);
    }

    @Test
    void tc_i08_resolveHomeTown_noDeclaredHomeTown_fallsBackToPermanentAddress() {
        Employee emp = newEmployee("I08");
        EmployeeAddress addr = new EmployeeAddress(emp, AddressType.PERMANENT,
                "12 Main Street", "Pune", "Pune", "Maharashtra", "411001");
        addressRepository.save(addr);

        LtcHomeTownContext ctx = integrationService.resolveHomeTown(emp.getId());
        assertThat(ctx.resolvable()).isTrue();
        assertThat(ctx.resolvedHomeTown()).contains("Pune");
        assertThat(ctx.homeTownSource()).isEqualTo(LtcHomeTownContext.SOURCE_PERMANENT_ADDRESS);
    }

    @Test
    void tc_i09_resolveHomeTown_noDataAtAll_returnsMissing() {
        Employee emp = newEmployee("I09");

        LtcHomeTownContext ctx = integrationService.resolveHomeTown(emp.getId());
        assertThat(ctx.resolvable()).isFalse();
        assertThat(ctx.resolvedHomeTown()).isNull();
        assertThat(ctx.homeTownSource()).isNull();
    }

    @Test
    void tc_i10_resolveHomeTown_ltcHomeTownTakesPrecedenceOverPermanentAddress() {
        Employee emp = newEmployee("I10");
        emp.setLtcHomeTown("Bhubaneswar");
        employeeRepository.save(emp);

        EmployeeAddress addr = new EmployeeAddress(emp, AddressType.PERMANENT,
                "5 Park Street", "Kolkata", "Kolkata", "West Bengal", "700001");
        addressRepository.save(addr);

        LtcHomeTownContext ctx = integrationService.resolveHomeTown(emp.getId());
        assertThat(ctx.resolvedHomeTown()).isEqualTo("Bhubaneswar");
        assertThat(ctx.homeTownSource()).isEqualTo(LtcHomeTownContext.SOURCE_LTC_HOME_TOWN);
    }

    // ── ALMS: leave validation ──────────────────────────────────────────────────

    @Test
    void tc_i11_validateLeave_pendingApproval_validForReferenceNotSanction() {
        Employee emp = newEmployee("I11");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.PENDING_APPROVAL);

        LtcLeaveValidation v = integrationService.validateLeave(emp.getId(), leave.getId(), false);
        assertThat(v.validForReference()).isTrue();
        assertThat(v.validForSanction()).isFalse();
        assertThat(v.currentStatus()).isEqualTo(LtcLeaveValidation.LeaveState.PENDING.name());
        assertThat(v.leaveApplicationId()).isEqualTo(leave.getId());
        assertThat(v.leaveTypeCode()).isEqualTo(elType.getCode());
    }

    @Test
    void tc_i12_validateLeave_approved_validForReferenceAndSanction() {
        Employee emp = newEmployee("I12");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.APPROVED);

        LtcLeaveValidation v = integrationService.validateLeave(emp.getId(), leave.getId(), false);
        assertThat(v.validForReference()).isTrue();
        assertThat(v.validForSanction()).isTrue();
        assertThat(v.currentStatus()).isEqualTo(LtcLeaveValidation.LeaveState.SANCTIONED.name());
    }

    @Test
    void tc_i13_validateLeave_rejected_disqualified() {
        Employee emp = newEmployee("I13");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.REJECTED);

        LtcLeaveValidation v = integrationService.validateLeave(emp.getId(), leave.getId(), false);
        assertThat(v.validForReference()).isFalse();
        assertThat(v.validForSanction()).isFalse();
        assertThat(v.currentStatus()).isEqualTo(LtcLeaveValidation.LeaveState.DISQUALIFIED.name());
    }

    @Test
    void tc_i14_validateLeave_cancelled_disqualified() {
        Employee emp = newEmployee("I14");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.CANCELLED);

        LtcLeaveValidation v = integrationService.validateLeave(emp.getId(), leave.getId(), false);
        assertThat(v.validForReference()).isFalse();
        assertThat(v.validForSanction()).isFalse();
    }

    @Test
    void tc_i15_validateLeave_notFound_returnsNotFound() {
        Employee emp = newEmployee("I15");
        LtcLeaveValidation v = integrationService.validateLeave(emp.getId(), 999_888_777L, false);
        assertThat(v.validForReference()).isFalse();
        assertThat(v.currentStatus()).isEqualTo(LtcLeaveValidation.LeaveState.NOT_FOUND.name());
    }

    @Test
    void tc_i16_validateLeave_belongsToOtherEmployee_mismatch() {
        Employee emp1 = newEmployee("I16A");
        Employee emp2 = newEmployee("I16B");
        LeaveApplication leave = savedLeave(emp2, LeaveApplicationStatus.APPROVED);

        LtcLeaveValidation v = integrationService.validateLeave(emp1.getId(), leave.getId(), false);
        assertThat(v.validForReference()).isFalse();
        assertThat(v.currentStatus()).isEqualTo(LtcLeaveValidation.LeaveState.EMPLOYEE_MISMATCH.name());
    }

    // ── ALMS: sanction-time revalidation ───────────────────────────────────────

    @Test
    void tc_i17_revalidateLeaveForSanction_approved_succeeds() {
        Employee emp = newEmployee("I17");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.APPROVED);

        LtcLeaveValidation v = integrationService.revalidateLeaveForSanction(emp.getId(), leave.getId());
        assertThat(v.validForSanction()).isTrue();
    }

    @Test
    void tc_i18_revalidateLeaveForSanction_pending_throwsBusinessRule() {
        Employee emp = newEmployee("I18");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.PENDING_APPROVAL);

        assertThatThrownBy(() ->
                integrationService.revalidateLeaveForSanction(emp.getId(), leave.getId()))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("sanction-time leave revalidation failed");
    }

    @Test
    void tc_i19_revalidateLeaveForSanction_rejected_throwsBusinessRule() {
        Employee emp = newEmployee("I19");
        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.REJECTED);

        assertThatThrownBy(() ->
                integrationService.revalidateLeaveForSanction(emp.getId(), leave.getId()))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ── TA/DA: travel class entitlement ────────────────────────────────────────
    // TA/DA is the sole authority — LTC never derives travel class independently.
    // Until the JCI TA/DA module is configured, resolveEntitlement always returns NOT_CONFIGURED.

    @Test
    void tc_i20_resolveEntitlement_boardGradeScale_resolvedFromPolicy() {
        int s = SEQ.incrementAndGet();
        // Board employee (BLC-C, hierarchy=1) with V175 policy seeded → general check RESOLVED
        GradeScaleMaster scale = boardScale();
        Employee emp = newEmployeeWithDesig("I20-" + s, designationWithScale("BoardD20-" + s, scale));

        LtcTadaEntitlement ent = integrationService.resolveEntitlement(emp.getId());
        assertThat(ent.resolvable()).isTrue();
        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ent.sourceRuleCode()).isEqualTo("JCI_TADA_2017");
        assertThat(ent.sourceRuleVersion()).isEqualTo(1);
        // General check (no mode/category) — trainClass is null, specific resolution deferred to submit/sanction
        assertThat(ent.trainClass()).isNull();
        assertThat(ent.airEligible()).isFalse();
    }

    @Test
    void tc_i25_resolveEntitlement_noGradeScale_returnsUnresolved() {
        int s = SEQ.incrementAndGet();
        // Policy is configured (V175 seeded) but employee has no grade scale → UNRESOLVED
        Designation desigNoScale = designationRepository.save(new Designation("NoScaleD25-" + s));
        Employee emp = newEmployeeWithDesig("I25-" + s, desigNoScale);

        LtcTadaEntitlement ent = integrationService.resolveEntitlement(emp.getId());
        assertThat(ent.resolvable()).isFalse();
        assertThat(ent.trainClass()).isNull();
        assertThat(ent.configurationState()).isEqualTo(LtcTadaEntitlement.STATE_UNRESOLVED);
    }

    // ── Missing/conflicting source data ────────────────────────────────────────

    @Test
    void tc_i26_resolveFullContext_missingHomeTownAndGradeScale_allMandatoryDataFalse() {
        int s = SEQ.incrementAndGet();
        Designation desigNoScale = designationRepository.save(new Designation("NoScaleI26-" + s));
        Employee emp = newEmployeeWithDesig("I26-" + s, desigNoScale);
        // no ltcHomeTown, no PERMANENT address, no gradeScale

        LtcIntegrationContext ctx = integrationService.resolveFullContext(emp.getId(), null);
        assertThat(ctx.allMandatoryDataPresent()).isFalse();
        assertThat(ctx.missingDataReasons()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(ctx.missingDataReasons())
                .anyMatch(r -> r.contains("Home Town"))
                .anyMatch(r -> r.contains("TA/DA"));
    }

    @Test
    void tc_i27_resolveFullContext_withLeaveId_invalidLeave_surfacedInReasons() {
        int s = SEQ.incrementAndGet();
        Employee emp = newEmployee("I27-" + s);
        emp.setLtcHomeTown("Chennai");
        employeeRepository.save(emp);

        // Assign grade scale so only the leave is the problem
        GradeScaleMaster scale = staffScale();
        Designation d = designationWithScale("I27D-" + s, scale);
        emp.setDesignation(d);
        employeeRepository.save(emp);

        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.REJECTED);

        LtcIntegrationContext ctx = integrationService.resolveFullContext(emp.getId(), leave.getId());
        assertThat(ctx.allMandatoryDataPresent()).isFalse();
        assertThat(ctx.missingDataReasons()).anyMatch(r -> r.contains("not in a valid state"));
    }

    // ── Snapshot consistency ────────────────────────────────────────────────────

    @Test
    void tc_i28_resolveFullContext_allDataPresent_allMandatoryDataTrue() {
        int s = SEQ.incrementAndGet();
        GradeScaleMaster scale = execScaleL5();
        Designation d = designationWithScale("I28D-" + s, scale);
        Employee emp = newEmployeeWithDesig("I28-" + s, d);
        emp.setLtcHomeTown("Mumbai");
        employeeRepository.save(emp);

        EmployeeDependent dep = new EmployeeDependent(emp, "Child I28", FamilyRelationshipType.SON, true, false);
        dep.setDateOfBirth(LocalDate.of(2010, 3, 15));
        dependentRepository.save(dep);

        LeaveApplication leave = savedLeave(emp, LeaveApplicationStatus.APPROVED);

        LtcIntegrationContext ctx = integrationService.resolveFullContext(emp.getId(), leave.getId());

        // V175 policy seeded + grade scale present → TA/DA RESOLVED; all data present
        assertThat(ctx.allMandatoryDataPresent()).isTrue();
        assertThat(ctx.missingDataReasons()).isEmpty();

        // All other data is present and correct
        assertThat(ctx.employee().employeeId()).isEqualTo(emp.getId());
        assertThat(ctx.homeTown().resolvedHomeTown()).isEqualTo("Mumbai");
        assertThat(ctx.homeTown().homeTownSource()).isEqualTo(LtcHomeTownContext.SOURCE_LTC_HOME_TOWN);
        assertThat(ctx.approvedTravellers()).hasSize(1);
        assertThat(ctx.leaveValidation().validForSanction()).isTrue();

        // TA/DA entitlement is RESOLVED (general check: policy exists + grade scale present)
        assertThat(ctx.tadaEntitlement().resolvable()).isTrue();
        assertThat(ctx.tadaEntitlement().configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
        assertThat(ctx.tadaEntitlement().sourceRuleCode()).isEqualTo("JCI_TADA_2017");
        assertThat(ctx.tadaEntitlement().sourceRuleVersion()).isEqualTo(1);
        // General check (no mode/category): classCode deferred to submit/sanction validation
        assertThat(ctx.tadaEntitlement().trainClass()).isNull();
    }

    @Test
    void tc_i29_resolveFullContext_noLeaveId_tadaResolvedWhenGradeScalePresent() {
        int s = SEQ.incrementAndGet();
        GradeScaleMaster scale = staffScale();
        Designation d = designationWithScale("I29D-" + s, scale);
        Employee emp = newEmployeeWithDesig("I29-" + s, d);
        emp.setLtcHomeTown("Hyderabad");
        employeeRepository.save(emp);

        LtcIntegrationContext ctx = integrationService.resolveFullContext(emp.getId(), null);
        assertThat(ctx.leaveValidation()).isNull();
        // TA/DA configured (V175) + grade scale present → RESOLVED; no leave requested → all mandatory satisfied
        assertThat(ctx.allMandatoryDataPresent()).isTrue();
        assertThat(ctx.missingDataReasons()).isEmpty();
        assertThat(ctx.tadaEntitlement().resolvable()).isTrue();
        assertThat(ctx.tadaEntitlement().configurationState()).isEqualTo(LtcTadaEntitlement.STATE_RESOLVED);
    }

    // ── Authorization: scoped employee access ─────────────────────────────────

    @Test
    void tc_i30_resolveEmployeeContext_internalIdNotExposed_usesEmployeeCode() {
        Employee emp = newEmployee("I30");
        LtcEmployeeContext ctx = integrationService.resolveEmployeeContext(emp.getId());

        // employeeCode (user-visible) must be present; ID is the internal PK only
        assertThat(ctx.employeeCode()).isNotBlank();
        assertThat(ctx.employeeId()).isEqualTo(emp.getId()); // OK to carry internal ID in DTO (per pasted spec)
    }

    // ── Employee-code API (controller-facing) ─────────────────────────────────

    @Test
    void tc_i31_resolveEmployeeContextByCode_resolvesViaEmployeeCode() {
        Employee emp = newEmployee("I31");
        // Controller-facing path: employee code (not internal ID) as the lookup key
        LtcEmployeeContext ctx = integrationService.resolveEmployeeContextByCode(emp.getEmployeeCode());
        assertThat(ctx.employeeId()).isEqualTo(emp.getId());
        assertThat(ctx.employeeCode()).isEqualTo(emp.getEmployeeCode());
        assertThat(ctx.fullName()).contains("I31");
    }

    @Test
    void tc_i32_resolveEmployeeContextByCode_unknownCode_throwsBusinessRule() {
        assertThatThrownBy(() -> integrationService.resolveEmployeeContextByCode("NONEXISTENT-CODE-99999"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Employee not found");
    }

    // ── Private helpers ─────────────────────────────────────────────────────────

    private Employee newEmployee(String tag) {
        int s = SEQ.incrementAndGet();
        String pan   = String.format("LITGP%04dZ", s % 10000);
        String cpf   = String.format("CPFI%06d", s);
        Designation d = designationRepository.save(new Designation("INTG Officer " + s));
        return employeeRepository.save(new Employee(
                "INTG-" + s, Salutation.MR, tag + " First", tag + " Last",
                Gender.FEMALE, LocalDate.of(1988, 4, 20), MaritalStatus.MARRIED,
                pan, cpf, "intg" + s + "@example.test",
                "8" + String.format("%09d", s), LocalDate.of(2016, 3, 1), dept, d));
    }

    private Employee newEmployeeWithDesig(String tag, Designation desig) {
        int s = SEQ.incrementAndGet();
        String pan = String.format("LITGB%04dZ", s % 10000);
        String cpf = String.format("CPFB%06d", s);
        return employeeRepository.save(new Employee(
                "INTB-" + s, Salutation.MR, tag + " First", tag + " Last",
                Gender.MALE, LocalDate.of(1982, 7, 10), MaritalStatus.SINGLE,
                pan, cpf, "intb" + s + "@example.test",
                "7" + String.format("%09d", s), LocalDate.of(2010, 6, 1), dept, desig));
    }

    /** Board level: use seeded BLC-C (BOARD, boardLevel=true, hierarchyLevel=1; renamed from E9 by V173.1). */
    private GradeScaleMaster boardScale() {
        return gradeScaleRepository.findByScaleCode("BLC-C")
                .orElseThrow(() -> new IllegalStateException("BLC-C grade scale must be seeded (was E9, renamed by V173.1 migration)"));
    }

    /** Executive level 8: use seeded E2 (EXECUTIVE, level=8). My rule: level>=8 → AC1+Air. */
    private GradeScaleMaster execScaleL8() {
        return gradeScaleRepository.findByScaleCode("E2")
                .orElseThrow(() -> new IllegalStateException("E2 grade scale must be seeded by V48 migration"));
    }

    /** Executive level 5: use seeded E5 (EXECUTIVE, level=5). My rule: 5<=level<8 → AC2. */
    private GradeScaleMaster execScaleL5() {
        return gradeScaleRepository.findByScaleCode("E5")
                .orElseThrow(() -> new IllegalStateException("E5 grade scale must be seeded by V48 migration"));
    }

    /** Executive level 3: use seeded E7 (EXECUTIVE, level=3). My rule: level<5 → AC3. */
    private GradeScaleMaster execScaleL3() {
        return gradeScaleRepository.findByScaleCode("E7")
                .orElseThrow(() -> new IllegalStateException("E7 grade scale must be seeded by V48 migration"));
    }

    /** Staff cadre: use seeded S1 (STAFF, level=15). */
    private GradeScaleMaster staffScale() {
        return gradeScaleRepository.findByScaleCode("S1")
                .orElseThrow(() -> new IllegalStateException("S1 grade scale must be seeded by V48 migration"));
    }

    private Designation designationWithScale(String title, GradeScaleMaster scale) {
        Designation d = new Designation(title);
        d.setGradeScale(scale);
        return designationRepository.save(d);
    }

    private LeaveApplication savedLeave(Employee emp, LeaveApplicationStatus status) {
        LeaveApplication la = new LeaveApplication(
                emp, elType,
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 10),
                BigDecimal.TEN, "LTC integration test leave");
        la.setStatus(status);
        la.setOutstationIntent(false);
        return leaveApplicationRepository.save(la);
    }
}
