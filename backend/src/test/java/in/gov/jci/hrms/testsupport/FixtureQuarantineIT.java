package in.gov.jci.hrms.testsupport;

import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import in.gov.jci.hrms.repository.LateCondonationCycleRepository;
import in.gov.jci.hrms.service.AlmsReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the OPERATIONAL exclusion of quarantined test fixtures (data_classification = TEST_FIXTURE) in the disposable test database, after
 * docs/data-maintenance/pims_fixture_quarantine.sql has been applied to it. Read-only: it changes nothing. Skipped when no fixture has been quarantined yet.
 */
@SpringBootTest
class FixtureQuarantineIT {
    @Autowired JdbcTemplate jdbc; @Autowired EmployeeRepository employees; @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations;
    @Autowired LeaveLedgerEntryRepository ledger; @Autowired LateCondonationCycleRepository cycles; @Autowired AlmsReportService alms;

    Set<String> fixtureCodes; Set<Long> fixtureIds;

    @BeforeEach void load() {
        fixtureIds = jdbc.queryForList("select id from employees where data_classification = 'TEST_FIXTURE'", Long.class).stream().collect(Collectors.toSet());
        fixtureCodes = jdbc.queryForList("select employee_code from employees where data_classification = 'TEST_FIXTURE'", String.class).stream().collect(Collectors.toSet());
        assumeTrue(!fixtureIds.isEmpty(), "quarantine has not been applied to this disposable database");
    }

    @Test void fixtureEmployeesAreNotOperational_genuineEmployeesRemainSo() {
        assertThat(jdbc.queryForObject("select count(*) from employees where data_classification='TEST_FIXTURE' and status in ('ACTIVE','ON_PROBATION','ON_LEAVE')", Integer.class)).isZero();
        assertThat(employees.findByStatus(EmployeeStatus.ACTIVE)).noneMatch(e -> fixtureIds.contains(e.getId()));            // Payroll population + every ACTIVE lookup
        assertThat(jdbc.queryForObject("select count(*) from employees where data_classification='GENUINE' and employee_code !~ '^EMP-' and status='ACTIVE'", Integer.class)).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from employees where employee_code !~ '^EMP-' and data_classification <> 'GENUINE'", Integer.class)).as("no genuine employee is ever quarantined").isZero();
    }

    @Test void databaseInvariantKeepsAFixtureFromBecomingOperationalAgain() {
        assertThatThrownBy(() -> jdbc.update("update employees set status = 'ACTIVE' where id = ?", fixtureIds.iterator().next())).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_employees_fixture_not_operational");
    }

    @Test void payrollAuthorityAndLinkOfficerPoolsContainNoFixture() {
        // Payroll: PayrollBatchComputationService selects employeeRepository.findByStatus(ACTIVE) (above). Link Officer / authority: ACTIVE + ON_PROBATION only.
        assertThat(jdbc.queryForObject("select count(*) from employees where data_classification='TEST_FIXTURE' and status in ('ACTIVE','ON_PROBATION')", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from employee_functional_role_assignment f join employees e on e.id=f.employee_id where e.data_classification='TEST_FIXTURE' and f.is_active", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from user_role_assignments u join application_users a on a.id=u.user_id join employees e on e.id=a.employee_id where e.data_classification='TEST_FIXTURE' and u.revoked_at is null", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from application_users a join employees e on e.id=a.employee_id where e.data_classification='TEST_FIXTURE' and a.status <> 'DISABLED'", Integer.class)).isZero();
    }

    @Test void fixtureMastersLeaveTheOperationalSelectors_genuineMastersStay() {
        Set<Long> fixtureDepts = jdbc.queryForList("select id from departments where data_classification='TEST_FIXTURE'", Long.class).stream().collect(Collectors.toSet());
        Set<Long> fixtureDesigs = jdbc.queryForList("select id from designations where data_classification='TEST_FIXTURE'", Long.class).stream().collect(Collectors.toSet());
        assertThat(departments.findAll()).noneMatch(d -> fixtureDepts.contains(d.getId()));
        assertThat(designations.findAll()).noneMatch(g -> fixtureDesigs.contains(g.getId()));
        assertThat(departments.findAll()).extracting(d -> d.getName()).contains("RETAIL OUTLET", "MANAGEMENT", "HUMAN RESOURCE", "FINANCE & ACCOUNTS", "OPERATION / MARKETING", "LEGAL", "DIRECTOR", "INFORMATION TECHNOLOGY");   // RETAIL OUTLET is unreferenced but genuine
        assertThat(jdbc.queryForObject("select count(*) from designations where id between 150 and 203 and data_classification='GENUINE'", Integer.class)).as("the 54 genuine designations, used or not").isEqualTo(54);
        assertThat(jdbc.queryForObject("select count(*) from departments where id in (41,42,43,44,45,46,49,50) and data_classification='GENUINE' and deleted_at is null", Integer.class)).isEqualTo(8);
    }

    @Test void v115PopulationExcludesFixturePenalties_butTheyStayStored_andNoCycleIsOpened() {
        LocalDate start = LocalDate.of(2026, 8, 26), end = LocalDate.of(2026, 9, 25);
        assertThat(ledger.findLatePenaltiesInPeriod(start, end)).noneMatch(l -> fixtureIds.contains(l.getEmployee().getId()));
        assertThat(ledger.findLatePenalties(start, end, PageRequest.of(0, 5000))).noneMatch(l -> fixtureIds.contains(l.getEmployee().getId()));
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries l join employees e on e.id=l.employee_id where e.data_classification='TEST_FIXTURE' and l.source='AUTO_LATE_DEDUCTION' and l.entry_date between ? and ?",
                Integer.class, java.sql.Date.valueOf(start), java.sql.Date.valueOf(end))).as("immutable fixture penalties are physically retained").isPositive();
        assertThat(cycles.findByPayrollYearAndPayrollMonth(2026, 9)).isEmpty();
    }

    @Test void almsOperationalReportsExcludeFixtures_historyRemainsRetrievable() {
        LocalDate start = LocalDate.of(2026, 8, 26), end = LocalDate.of(2026, 9, 25);
        assertThat(alms.generatePayrollFeed(start, end, null)).noneMatch(r -> fixtureCodes.contains(r.employeeCode()));
        assertThat(alms.generateMusterRoll(start, end, null, null, PageRequest.of(0, 5000)).getContent()).noneMatch(r -> fixtureCodes.contains(r.employeeCode()));
        assertThat(alms.generateCircular53Report(java.time.YearMonth.of(2026, 9), null)).noneMatch(r -> fixtureCodes.contains(r.employeeCode()));
        // audit / historical trace is untouched and still retrievable directly
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries l join employees e on e.id=l.employee_id where e.data_classification='TEST_FIXTURE'", Integer.class)).isPositive();
        assertThat(ledger.findByEmployeeId(fixtureIds.iterator().next())).isNotNull();
    }
}
