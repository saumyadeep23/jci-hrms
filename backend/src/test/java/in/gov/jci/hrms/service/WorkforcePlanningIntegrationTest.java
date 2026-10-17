package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.WorkforceForecastResponse;
import in.gov.jci.hrms.dto.WorkforcePlanningResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.fixture.RpTestFixtureFactory;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Disposable PostgreSQL integration admission for the Release 12 read model. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WorkforcePlanningIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger(920000);

    @Autowired WorkforcePlanningService planning;
    @Autowired RpTestFixtureFactory fixture;
    @Autowired PostMasterRepository posts;
    @Autowired PostIncumbencyRepository incumbencies;
    @Autowired RpPromotionTargetReservationRepository reservations;
    @Autowired PostScaleGroupAssignmentRepository assignments;
    @Autowired DepartmentRepository depts;
    @Autowired DesignationRepository designations;
    @Autowired EmployeeRepository employees;
    @Autowired SanctionedScaleGroupRepository groups;
    @Autowired SanctionedScaleGroupAsOfRepository asOfRepo;
    @Autowired SanctionedScaleGroupRequestRepository requestRepo;
    @Autowired WorkforceSeparationRequestRepository separationRepo;
    @Autowired JdbcTemplate jdbc;

    // ----------------------------------------------------------------- existing (gate 1)

    @Test
    void persistedGroupFixtures_areReadWithoutMutatingOperationalRecords() {
        fixture.create(2);
        long postCount = posts.count(), incumbentCount = incumbencies.count(), reservationCount = reservations.count();
        var view = planning.position(null);
        assertThat(view.groups()).anyMatch(g -> g.groupCode().startsWith("RPG") && g.sanctioned() == 2
                && g.allocated() == 2 && g.vacant() == 2 && g.unallocated() == 0);
        assertThat(posts.count()).isEqualTo(postCount);
        assertThat(incumbencies.count()).isEqualTo(incumbentCount);
        assertThat(reservations.count()).isEqualTo(reservationCount);
    }

    // ----------------------------------------------------------------- authoritative counts (gate 2)

    @Test
    void occupiedVacantCounts_matchPostVacancyStatus() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPI" + n, "WP Int " + n));
        Designation des = designations.save(new Designation("WP Off " + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPG" + n, "WP group " + n, Cadre.EXECUTIVE, d, null, null,
                4, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        PostMaster occ1 = posts.saveAndFlush(mkPost("WPO1-" + n, d, des, VacancyStatus.OCCUPIED));
        PostMaster occ2 = posts.saveAndFlush(mkPost("WPO2-" + n, d, des, VacancyStatus.OCCUPIED));
        PostMaster vac  = posts.saveAndFlush(mkPost("WPV-" + n, d, des, VacancyStatus.VACANT));
        PostMaster frz  = posts.saveAndFlush(mkPost("WPF-" + n, d, des, VacancyStatus.FROZEN));

        for (PostMaster p : List.of(occ1, occ2, vac, frz)) {
            assignments.save(new PostScaleGroupAssignment(p, g, LocalDate.of(2025, 1, 1), "test", null));
        }

        var gr = grFor(g.getId(), LocalDate.of(2026, 1, 1));
        assertThat(gr.sanctioned()).isEqualTo(4);
        assertThat(gr.allocated()).isEqualTo(4);
        assertThat(gr.occupied()).isEqualTo(2);
        assertThat(gr.vacant()).isEqualTo(1);
        assertThat(gr.reserved()).isEqualTo(0);
        assertThat(gr.unallocated()).isEqualTo(0);
        assertThat(gr.excessSeats()).isEqualTo(0);
        assertThat(gr.excessIncumbents()).isEqualTo(0);
    }

    @Test
    void excessSeats_whenAllocatedExceedsSanctioned() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPE" + n, "WP Exc " + n));
        Designation des = designations.save(new Designation("WPExOff" + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPX" + n, "WP excess " + n, Cadre.EXECUTIVE, d, null, null,
                2, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        PostMaster p1 = posts.saveAndFlush(mkPost("WPXP1-" + n, d, des, VacancyStatus.OCCUPIED));
        PostMaster p2 = posts.saveAndFlush(mkPost("WPXP2-" + n, d, des, VacancyStatus.OCCUPIED));
        PostMaster p3 = posts.saveAndFlush(mkPost("WPXP3-" + n, d, des, VacancyStatus.VACANT));

        for (PostMaster p : List.of(p1, p2, p3)) {
            assignments.save(new PostScaleGroupAssignment(p, g, LocalDate.of(2025, 1, 1), "test", null));
        }

        var gr = grFor(g.getId(), LocalDate.of(2026, 1, 1));
        assertThat(gr.sanctioned()).isEqualTo(2);
        assertThat(gr.allocated()).isEqualTo(3);
        assertThat(gr.occupied()).isEqualTo(2);
        assertThat(gr.excessSeats()).isEqualTo(1);
        assertThat(gr.excessIncumbents()).isEqualTo(0);
        assertThat(gr.unallocated()).isEqualTo(0);
    }

    @Test
    void excessIncumbents_whenOccupiedExceedsSanctioned() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPII" + n, "WP IncExc " + n));
        Designation des = designations.save(new Designation("WPIEOff" + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPIE" + n, "WP incexc " + n, Cadre.EXECUTIVE, d, null, null,
                1, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        PostMaster p1 = posts.saveAndFlush(mkPost("WPIE1-" + n, d, des, VacancyStatus.OCCUPIED));
        PostMaster p2 = posts.saveAndFlush(mkPost("WPIE2-" + n, d, des, VacancyStatus.OCCUPIED));

        for (PostMaster p : List.of(p1, p2)) {
            assignments.save(new PostScaleGroupAssignment(p, g, LocalDate.of(2025, 1, 1), "test", null));
        }

        var gr = grFor(g.getId(), LocalDate.of(2026, 1, 1));
        assertThat(gr.excessIncumbents()).isEqualTo(1);
        assertThat(gr.excessSeats()).isEqualTo(1);
    }

    @Test
    void unallocated_whenFewerSeatsThanSanctioned() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPAL" + n, "WP Alloc " + n));
        Designation des = designations.save(new Designation("WPAOff" + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPA" + n, "WP alloc " + n, Cadre.EXECUTIVE, d, null, null,
                5, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        PostMaster p1 = posts.saveAndFlush(mkPost("WPAL1-" + n, d, des, VacancyStatus.VACANT));
        assignments.save(new PostScaleGroupAssignment(p1, g, LocalDate.of(2025, 1, 1), "test", null));

        var gr = grFor(g.getId(), LocalDate.of(2026, 1, 1));
        assertThat(gr.sanctioned()).isEqualTo(5);
        assertThat(gr.allocated()).isEqualTo(1);
        assertThat(gr.unallocated()).isEqualTo(4);
        assertThat(gr.excessSeats()).isEqualTo(0);
    }

    // ----------------------------------------------------------------- effective-date / diagnostics (gate 2)

    @Test
    void missingEffectiveStrength_diagnostic_emittedWhenNoAsOfRecord() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPMD" + n, "WP MissDiag " + n));
        Designation des = designations.save(new Designation("WPMDOff" + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPMD" + n, "WP missdiag " + n, Cadre.EXECUTIVE, d, null, null,
                3, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        var view = planning.position(LocalDate.of(2026, 6, 1));
        assertThat(view.diagnostics()).anyMatch(diag -> diag.startsWith("MISSING_EFFECTIVE_STRENGTH:WPMD" + n));
        var gr = view.groups().stream().filter(x -> x.groupId().equals(g.getId())).findFirst().orElseThrow();
        assertThat(gr.sanctioned()).isEqualTo(3); // falls back to sanctionedNumber
    }

    @Test
    void effectiveDateBoundary_asOfStrengthApplied_withinRange() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPEF" + n, "WP Eff " + n));
        Designation des = designations.save(new Designation("WPEFOff" + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPEF" + n, "WP effective " + n, Cadre.EXECUTIVE, d, null, null,
                3, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        SanctionedScaleGroupRequest req = requestRepo.save(
                new SanctionedScaleGroupRequest("WPREQ" + n, SanctionedGroupRequestType.AMEND_GROUP, g));
        asOfRepo.save(new SanctionedScaleGroupAsOf(g, LocalDate.of(2026, 1, 1), 10, req));

        // On 2026-06-01: effective → sanctioned=10, no MISSING diagnostic
        var onView = planning.position(LocalDate.of(2026, 6, 1));
        var grOn = onView.groups().stream().filter(x -> x.groupId().equals(g.getId())).findFirst().orElseThrow();
        assertThat(grOn.sanctioned()).isEqualTo(10);
        assertThat(onView.diagnostics()).noneMatch(diag -> diag.contains("WPEF" + n));

        // On 2025-12-31: before effective date → fallback to sanctionedNumber=3 + MISSING diagnostic
        var beforeView = planning.position(LocalDate.of(2025, 12, 31));
        var grBefore = beforeView.groups().stream().filter(x -> x.groupId().equals(g.getId())).findFirst().orElseThrow();
        assertThat(grBefore.sanctioned()).isEqualTo(3);
        assertThat(beforeView.diagnostics()).anyMatch(diag -> diag.contains("WPEF" + n));
    }

    @Test
    void effectiveDateBoundary_asOfExpiresAfterEndDate() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPEX" + n, "WP ExpAsOf " + n));
        Designation des = designations.save(new Designation("WPEXOff" + n));
        SanctionedScaleGroup g = groups.save(new SanctionedScaleGroup(
                "WPEX" + n, "WP expiry " + n, Cadre.EXECUTIVE, d, null, null,
                3, LocalDate.of(2025, 1, 1), "TEST", "fixture"));

        SanctionedScaleGroupRequest req = requestRepo.save(
                new SanctionedScaleGroupRequest("WPEXRQ" + n, SanctionedGroupRequestType.AMEND_GROUP, g));
        SanctionedScaleGroupAsOf asOf = new SanctionedScaleGroupAsOf(g, LocalDate.of(2026, 1, 1), 8, req);
        asOf.setEffectiveEndDate(LocalDate.of(2026, 3, 31));
        asOfRepo.save(asOf);

        // On end date (inclusive): effective
        assertThat(grFor(g.getId(), LocalDate.of(2026, 3, 31)).sanctioned()).isEqualTo(8);
        // Day after end: no longer effective → fallback
        assertThat(grFor(g.getId(), LocalDate.of(2026, 4, 1)).sanctioned()).isEqualTo(3);
    }

    // ----------------------------------------------------------------- retirement / separation forecast (gate 3)

    @Test
    void retirementForecast_withinWindow_includedWithCorrectFields() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPRF" + n, "WP Ret " + n));
        Designation des = designations.save(new Designation("WPRFOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 50, d, des));
        PostMaster post = posts.saveAndFlush(mkPost("WPRF-" + n, d, des, VacancyStatus.VACANT));

        LocalDate retDate = LocalDate.of(2027, 6, 15);
        jdbc.update("UPDATE employee_superannuation_details SET superannuation_date=?,retirement_order_no=? WHERE employee_id=?",
                retDate, "RO-TEST-" + n, emp.getId());

        incumbencies.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2025, 1, 1)));

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));

        assertThat(forecast.diagnostics()).noneMatch(diag -> diag.contains(String.valueOf(emp.getId())));
        assertThat(forecast.projections()).anyMatch(p ->
                p.employeeId().equals(emp.getId()) &&
                p.postId().equals(post.getId()) &&
                p.expectedDate().equals(retDate) &&
                "RECORDED_RETIREMENT_DATE".equals(p.source()) &&
                "PROJECTED".equals(p.status()));
    }

    @Test
    void retirementForecast_outsideWindow_excluded() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPRFO" + n, "WP RetOut " + n));
        Designation des = designations.save(new Designation("WPRFOOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 51, d, des));
        PostMaster post = posts.saveAndFlush(mkPost("WPRFO-" + n, d, des, VacancyStatus.VACANT));

        jdbc.update("UPDATE employee_superannuation_details SET superannuation_date=? WHERE employee_id=?",
                LocalDate.of(2030, 6, 15), emp.getId());
        incumbencies.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2025, 1, 1)));

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        assertThat(forecast.projections()).noneMatch(p -> p.employeeId().equals(emp.getId()));
    }

    @Test
    void approvedSeparationForecast_withinWindow_included() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPASF" + n, "WP Sep " + n));
        Designation des = designations.save(new Designation("WPASFOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 52, d, des));
        PostMaster post = posts.saveAndFlush(mkPost("WPASF-" + n, d, des, VacancyStatus.OCCUPIED));

        LocalDate effDate = LocalDate.of(2027, 3, 1);
        WorkforceSeparationRequest sep = new WorkforceSeparationRequest(
                "WS-IT-" + n, emp, post, WorkforceSeparationReason.RESIGNATION, effDate,
                "EV-IT-" + n, "CK-IT-" + n);
        sep.setStatus(WorkforceSeparationStatus.APPROVED);
        separationRepo.save(sep);

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        assertThat(forecast.projections()).anyMatch(p ->
                p.employeeId().equals(emp.getId()) &&
                p.postId().equals(post.getId()) &&
                p.expectedDate().equals(effDate) &&
                "APPROVED_SEPARATION".equals(p.source()));
    }

    @Test
    void nonApprovedSeparation_notIncludedInForecast() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPNAS" + n, "WP NoSep " + n));
        Designation des = designations.save(new Designation("WPNASOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 53, d, des));
        PostMaster post = posts.saveAndFlush(mkPost("WPNAS-" + n, d, des, VacancyStatus.VACANT));

        WorkforceSeparationRequest sep = new WorkforceSeparationRequest(
                "WSNA-IT-" + n, emp, post, WorkforceSeparationReason.RESIGNATION,
                LocalDate.of(2027, 3, 1), "EV-NA-" + n, "CK-NA-" + n);
        // status stays DRAFT — not APPROVED
        separationRepo.save(sep);

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        assertThat(forecast.projections()).noneMatch(p -> p.employeeId().equals(emp.getId()));
    }

    @Test
    void forecastDeduplication_retirementEarlier_retirementWins() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPDD" + n, "WP Dedup " + n));
        Designation des = designations.save(new Designation("WPDDOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 54, d, des));
        PostMaster post = posts.saveAndFlush(mkPost("WPDD-" + n, d, des, VacancyStatus.OCCUPIED));

        LocalDate retDate = LocalDate.of(2027, 5, 1);
        jdbc.update("UPDATE employee_superannuation_details SET superannuation_date=? WHERE employee_id=?",
                retDate, emp.getId());
        incumbencies.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2025, 1, 1)));

        // Approved separation AFTER retirement date → dedup keeps retirement (earlier)
        WorkforceSeparationRequest sep = new WorkforceSeparationRequest(
                "WSDED-" + n, emp, post, WorkforceSeparationReason.RETIREMENT,
                LocalDate.of(2027, 9, 1), "EV-D-" + n, "CK-D-" + n);
        sep.setStatus(WorkforceSeparationStatus.APPROVED);
        separationRepo.save(sep);

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        List<WorkforceForecastResponse.Entry> projections = forecast.projections().stream()
                .filter(p -> p.employeeId().equals(emp.getId()) && p.postId().equals(post.getId()))
                .toList();
        assertThat(projections).hasSize(1);
        assertThat(projections.get(0).expectedDate()).isEqualTo(retDate);
        assertThat(projections.get(0).source()).isEqualTo("RECORDED_RETIREMENT_DATE");
    }

    @Test
    void forecastDeduplication_separationEarlier_separationWins() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPDDS" + n, "WP DedupSep " + n));
        Designation des = designations.save(new Designation("WPDDSOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 55, d, des));
        PostMaster post = posts.saveAndFlush(mkPost("WPDDS-" + n, d, des, VacancyStatus.OCCUPIED));

        LocalDate retDate = LocalDate.of(2027, 9, 1);
        jdbc.update("UPDATE employee_superannuation_details SET superannuation_date=? WHERE employee_id=?",
                retDate, emp.getId());
        incumbencies.save(new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2025, 1, 1)));

        LocalDate sepDateEarlier = LocalDate.of(2027, 5, 1);
        WorkforceSeparationRequest sep = new WorkforceSeparationRequest(
                "WSDE2-" + n, emp, post, WorkforceSeparationReason.RESIGNATION, sepDateEarlier,
                "EV-DE-" + n, "CK-DE-" + n);
        sep.setStatus(WorkforceSeparationStatus.APPROVED);
        separationRepo.save(sep);

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        List<WorkforceForecastResponse.Entry> projections = forecast.projections().stream()
                .filter(p -> p.employeeId().equals(emp.getId()) && p.postId().equals(post.getId()))
                .toList();
        assertThat(projections).hasSize(1);
        assertThat(projections.get(0).expectedDate()).isEqualTo(sepDateEarlier);
        assertThat(projections.get(0).source()).isEqualTo("APPROVED_SEPARATION");
    }

    @Test
    void forecastMissingSubstantiveSeat_emitsDiagnostic() {
        int n = SEQ.incrementAndGet();
        Department d = depts.save(new Department("WPMSS" + n, "WP MissSubst " + n));
        Designation des = designations.save(new Designation("WPMSSOff" + n));

        Employee emp = employees.saveAndFlush(mkEmployee(n, 56, d, des));
        // No PostIncumbency with SUBSTANTIVE type → MISSING_SUBSTANTIVE_SEAT

        LocalDate retDate = LocalDate.of(2027, 6, 1);
        jdbc.update("UPDATE employee_superannuation_details SET superannuation_date=? WHERE employee_id=?",
                retDate, emp.getId());

        var forecast = planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31));
        assertThat(forecast.diagnostics()).anyMatch(diag ->
                diag.contains(String.valueOf(emp.getId())));
        assertThat(forecast.projections()).noneMatch(p -> p.employeeId().equals(emp.getId()));
    }

    @Test
    void forecast_invalidRange_throwsIllegalArgument() {
        assertThatThrownBy(() -> planning.forecast(LocalDate.of(2027, 6, 1), LocalDate.of(2027, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> planning.forecast(null, LocalDate.of(2027, 12, 31)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ----------------------------------------------------------------- no-mutation snapshot (gate 4)

    @Test
    void snapshotProvesMultiplePlanningReadsDoNotMutateOperationalRecords() {
        fixture.create(3);
        long pc = posts.count(), ic = incumbencies.count(), rc = reservations.count(), gc = groups.count();

        planning.position(null);
        planning.position(LocalDate.of(2025, 1, 1));
        planning.forecast(LocalDate.of(2027, 1, 1), LocalDate.of(2028, 1, 1));

        assertThat(posts.count()).isEqualTo(pc);
        assertThat(incumbencies.count()).isEqualTo(ic);
        assertThat(reservations.count()).isEqualTo(rc);
        assertThat(groups.count()).isEqualTo(gc);
    }

    // ----------------------------------------------------------------- helpers

    private WorkforcePlanningResponse.Group grFor(Long groupId, LocalDate on) {
        return planning.position(on).groups().stream()
                .filter(x -> x.groupId().equals(groupId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Group " + groupId + " not found in position view"));
    }

    private Employee mkEmployee(int n, int suffix, Department d, Designation des) {
        Employee e = new Employee("WP-E" + n + "-" + suffix, "WPFirst", "WPLast" + suffix,
                suffix + "wp" + n + "@example.test", LocalDate.of(1968, 6, 1), d, des);
        e.setCpfAcNo("WPC" + n + suffix);
        e.setPanNumber(String.format("WPXYZ%04dQ", (n * 10 + suffix) % 10000));
        return e;
    }

    private PostMaster mkPost(String code, Department d, Designation des, VacancyStatus status) {
        PostMaster p = new PostMaster(code, "WP seat " + code, d, des, true);
        p.setVacancyStatus(status);
        return p;
    }
}
