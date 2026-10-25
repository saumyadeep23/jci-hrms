package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmployeeTaxRegime;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeTaxRegimeRepository;
import in.gov.jci.hrms.security.ScopedAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TdsDeclarationComplianceServiceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Mock private EmployeeRepository employeeRepository;
    @Mock private EmployeeTaxRegimeRepository employeeTaxRegimeRepository;

    private TdsDeclarationComplianceService service;
    private RegionalOffice officeA;
    private RegionalOffice officeB;
    private Employee oldDeclarer;
    private Employee newDeclarer;
    private Employee pendingEmployee;
    private Employee defaultedEmployee;

    @BeforeEach
    void setUp() {
        service = new TdsDeclarationComplianceService(employeeRepository, employeeTaxRegimeRepository);

        officeA = new RegionalOffice("A", "Office A", "West Bengal", in.gov.jci.hrms.entity.CityClass.X, true);
        ReflectionTestUtils.setField(officeA, "id", 1L);
        officeB = new RegionalOffice("B", "Office B", "Assam", in.gov.jci.hrms.entity.CityClass.Y, true);
        ReflectionTestUtils.setField(officeB, "id", 2L);

        Department dept = new Department("ENG", "Engineering");
        Designation desg = new Designation("Manager");

        oldDeclarer = employee("EMP-1", 1L, officeA, dept, desg);
        newDeclarer = employee("EMP-2", 2L, officeA, dept, desg);
        pendingEmployee = employee("EMP-3", 3L, officeB, dept, desg);
        defaultedEmployee = employee("EMP-4", 4L, officeB, dept, desg);

        when(employeeRepository.findByStatus(EmployeeStatus.ACTIVE))
                .thenReturn(List.of(oldDeclarer, newDeclarer, pendingEmployee, defaultedEmployee));

        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2026-2027"))
                .thenReturn(Optional.of(regime(oldDeclarer, TaxRegimeType.OLD)));
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(2L, "2026-2027"))
                .thenReturn(Optional.of(regime(newDeclarer, TaxRegimeType.NEW)));
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(3L, "2026-2027")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(4L, "2026-2027")).thenReturn(Optional.empty());
    }

    @Test
    void complianceSummary_beforeDeadline_bucketsUndeclaredAsPending() {
        service.setClock(Clock.fixed(instant(2026, 4, 10), IST));

        var result = service.complianceSummary("2026-2027", ScopedAccess.allJci());

        assertThat(result.oldCount()).isEqualTo(1);
        assertThat(result.submittedNewCount()).isEqualTo(1);
        assertThat(result.pendingCount()).isEqualTo(2);
        assertThat(result.defaultedNewCount()).isZero();
    }

    @Test
    void complianceSummary_afterRegularDeadline_forANonExtendedFinancialYear_bucketsUndeclaredAsDefaultedNew() {
        // 2025-2026 is NOT the extended FY - its ordinary 15-April deadline has passed by this date.
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2025-2026"))
                .thenReturn(Optional.of(regime(oldDeclarer, TaxRegimeType.OLD)));
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(2L, "2025-2026"))
                .thenReturn(Optional.of(regime(newDeclarer, TaxRegimeType.NEW)));
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(3L, "2025-2026")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(4L, "2025-2026")).thenReturn(Optional.empty());
        service.setClock(Clock.fixed(instant(2025, 5, 1), IST));

        var result = service.complianceSummary("2025-2026", ScopedAccess.allJci());

        assertThat(result.pendingCount()).isZero();
        assertThat(result.defaultedNewCount()).isEqualTo(2);
    }

    @Test
    void complianceSummary_forFy2026_2027_pastOrdinaryDeadline_butBeforeExtendedDeadline_stillBucketsAsPending() {
        // 20 April 2026 is past the ordinary 15-April deadline, but FY 2026-2027's window is extended to 31 Dec 2026.
        service.setClock(Clock.fixed(instant(2026, 4, 20), IST));

        var result = service.complianceSummary("2026-2027", ScopedAccess.allJci());

        assertThat(result.pendingCount()).isEqualTo(2);
        assertThat(result.defaultedNewCount()).isZero();
    }

    @Test
    void complianceSummary_forFy2026_2027_afterExtendedDeadline_bucketsAsDefaultedNew() {
        service.setClock(Clock.fixed(instant(2027, 1, 2), IST));

        var result = service.complianceSummary("2026-2027", ScopedAccess.allJci());

        assertThat(result.defaultedNewCount()).isEqualTo(2);
        assertThat(result.pendingCount()).isZero();
    }

    @Test
    void complianceSummary_officeScoped_onlyCountsEmployeesInThoseOffices() {
        service.setClock(Clock.fixed(instant(2026, 4, 10), IST));

        var result = service.complianceSummary("2026-2027", ScopedAccess.offices(Set.of(1L)));

        assertThat(result.oldCount()).isEqualTo(1);
        assertThat(result.submittedNewCount()).isEqualTo(1);
        assertThat(result.pendingCount()).isZero(); // both pending employees are in office B, out of scope
    }

    @Test
    void complianceSummary_noScope_countsNobody() {
        service.setClock(Clock.fixed(instant(2026, 4, 10), IST));

        var result = service.complianceSummary("2026-2027", ScopedAccess.none());

        assertThat(result.oldCount() + result.submittedNewCount() + result.pendingCount() + result.defaultedNewCount()).isZero();
    }

    private Employee employee(String code, Long id, RegionalOffice office, Department dept, Designation desg) {
        Employee e = new Employee(code, "First", "Last", code.toLowerCase() + "@example.com", LocalDate.of(2015, 1, 1), dept, desg);
        ReflectionTestUtils.setField(e, "id", id);
        e.setStatus(EmployeeStatus.ACTIVE);
        e.setRegionalOffice(office);
        return e;
    }

    private EmployeeTaxRegime regime(Employee employee, TaxRegimeType type) {
        EmployeeTaxRegime regime = new EmployeeTaxRegime(employee, "2026-2027", type, employee.getEmployeeCode(), null);
        return regime;
    }

    private Instant instant(int year, int month, int day) {
        return LocalDate.of(year, month, day).atStartOfDay(IST).toInstant();
    }
}
