package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TaxRegimeDeclarationRequest;
import in.gov.jci.hrms.dto.TaxRegimeDeclarationStatusResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeTaxRegime;
import in.gov.jci.hrms.entity.TaxRegimeType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeTaxRegimeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmployeeTaxRegimeDeclarationServiceImplTest {

    private static final ZoneId IST = EmployeeTaxRegimeDeclarationServiceImpl.IST;

    @Mock
    private EmployeeTaxRegimeRepository employeeTaxRegimeRepository;
    @Mock
    private EmployeeRepository employeeRepository;

    private EmployeeTaxRegimeDeclarationServiceImpl service;
    private Employee employee;

    @BeforeEach
    void setUp() {
        service = new EmployeeTaxRegimeDeclarationServiceImpl(employeeTaxRegimeRepository, employeeRepository);
        Department department = new Department("ENG", "Engineering");
        Designation designation = new Designation("Manager");
        employee = new Employee("EMP-001", "Asha", "Rao", "asha.rao@example.com",
                LocalDate.of(2020, 1, 15), department, designation);
        ReflectionTestUtils.setField(employee, "id", 1L);
        // lenient: assessmentYearFor_followsFinancialYearByOneYear doesn't call declare()/status() at all.
        org.mockito.Mockito.lenient().when(employeeRepository.findById(1L)).thenReturn(Optional.of(employee));
    }

    private void fixClockAt(int year, int month, int day, int hour, int minute, int second) {
        service.setClock(Clock.fixed(ZonedDateTime.of(year, month, day, hour, minute, second, 0, IST).toInstant(), IST));
    }

    // --- NEW-regime fallback ---

    @Test
    void status_noDeclarationForCurrentFy_defaultsToNewAndIsNotMarkedDeclared() {
        fixClockAt(2027, 6, 10, 10, 0, 0);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028")).thenReturn(Optional.empty());

        TaxRegimeDeclarationStatusResponse status = service.status(1L);

        assertThat(status.selectedRegime()).isEqualTo(TaxRegimeType.NEW);
        assertThat(status.declared()).isFalse();
        assertThat(status.declaredAt()).isNull();
        assertThat(status.financialYear()).isEqualTo("2027-2028");
        assertThat(status.assessmentYear()).isEqualTo("2028-2029");
    }

    @Test
    void status_doesNotCarryForwardPriorFinancialYearSelection() {
        // Declared OLD for 2026-2027, but asking "now" (2027-2028) must not see that row at all.
        fixClockAt(2027, 6, 10, 10, 0, 0);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028")).thenReturn(Optional.empty());

        TaxRegimeDeclarationStatusResponse status = service.status(1L);

        assertThat(status.selectedRegime()).isEqualTo(TaxRegimeType.NEW);
        assertThat(status.declared()).isFalse();
        verify(employeeTaxRegimeRepository, org.mockito.Mockito.never())
                .findByEmployee_IdAndFinancialYear(1L, "2026-2027");
    }

    // --- Window boundaries: a regular financial year (2027-2028, no exception) ---

    @Test
    void declare_atWindowOpenInstant_isAccepted() {
        fixClockAt(2027, 4, 1, 0, 0, 0);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TaxRegimeDeclarationStatusResponse result = service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null));

        assertThat(result.declared()).isTrue();
        assertThat(result.selectedRegime()).isEqualTo(TaxRegimeType.OLD);
    }

    @Test
    void declare_atDeadlineInstant_isStillAccepted() {
        fixClockAt(2027, 4, 15, 23, 59, 59);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TaxRegimeDeclarationStatusResponse result = service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.NEW, "on time"));

        assertThat(result.declared()).isTrue();
    }

    @Test
    void declare_oneSecondAfterDeadline_isRejectedAndExplainsNewFallback() {
        fixClockAt(2027, 4, 16, 0, 0, 0);

        assertThatThrownBy(() -> service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null)))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("NEW tax regime applies automatically");
    }

    // --- FY 2026-2027 exception: extended through 31 December 2026 ---

    @Test
    void declare_forExceptionYear_afterNormalFifteenthAprilDeadline_isStillAccepted() {
        // 20 April 2026 would be closed under the regular 15-April rule, but 2026-2027 is extended.
        fixClockAt(2026, 4, 20, 9, 0, 0);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2026-2027")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TaxRegimeDeclarationStatusResponse result = service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null));

        assertThat(result.declared()).isTrue();
        assertThat(result.financialYear()).isEqualTo("2026-2027");
    }

    @Test
    void declare_forExceptionYear_atExtendedDeadlineInstant_isAccepted() {
        fixClockAt(2026, 12, 31, 23, 59, 59);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2026-2027")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TaxRegimeDeclarationStatusResponse result = service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.NEW, null));

        assertThat(result.declared()).isTrue();
    }

    @Test
    void declare_forExceptionYear_oneSecondAfterExtendedDeadline_isRejected() {
        fixClockAt(2027, 1, 1, 0, 0, 0);

        assertThatThrownBy(() -> service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void status_forNextRegularYear_afterExceptionYearEnds_usesOrdinaryFifteenAprilDeadline() {
        // 2027-2028 is not the exception year, so its own window is back to the regular 1-15 April rule.
        fixClockAt(2027, 4, 20, 9, 0, 0);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028")).thenReturn(Optional.empty());

        TaxRegimeDeclarationStatusResponse status = service.status(1L);

        assertThat(status.declarationsOpen()).isFalse();
    }

    // --- Asia/Kolkata handling: instants that straddle a UTC/IST day boundary ---

    @Test
    void declare_justAfterMidnightIst_onSixteenthApril_isRejected_evenThoughStillFifteenthInUtc() {
        // 2027-04-15T18:30:00Z = 2027-04-16T00:00:00+05:30 - already past the 15 April IST deadline.
        java.time.Instant utcInstant = java.time.Instant.parse("2027-04-15T18:30:00Z");
        service.setClock(Clock.fixed(utcInstant, IST));

        assertThatThrownBy(() -> service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void declare_lateEveningUtc_stillFifteenthAprilInIst_isAccepted() {
        // 2027-04-15T15:00:00Z = 2027-04-15T20:30:00+05:30 - still within the IST deadline day.
        java.time.Instant utcInstant = java.time.Instant.parse("2027-04-15T15:00:00Z");
        service.setClock(Clock.fixed(utcInstant, IST));
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028")).thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TaxRegimeDeclarationStatusResponse result = service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, null));

        assertThat(result.declared()).isTrue();
    }

    // --- Revisions ---

    @Test
    void declare_calledTwiceWithinWindow_revisesTheSameRowInstead_ofCreatingASecondOne() {
        fixClockAt(2027, 4, 5, 9, 0, 0);
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028"))
                .thenReturn(Optional.empty());
        when(employeeTaxRegimeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TaxRegimeDeclarationStatusResponse firstSubmission =
                service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.OLD, "initial choice"));
        assertThat(firstSubmission.selectedRegime()).isEqualTo(TaxRegimeType.OLD);

        // Capture the row the first save produced and hand it back as "already on file" for the revision.
        org.mockito.ArgumentCaptor<EmployeeTaxRegime> captor = org.mockito.ArgumentCaptor.forClass(EmployeeTaxRegime.class);
        verify(employeeTaxRegimeRepository).save(captor.capture());
        EmployeeTaxRegime savedRow = captor.getValue();
        when(employeeTaxRegimeRepository.findByEmployee_IdAndFinancialYear(1L, "2027-2028"))
                .thenReturn(Optional.of(savedRow));

        fixClockAt(2027, 4, 10, 9, 0, 0);
        TaxRegimeDeclarationStatusResponse revision =
                service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.NEW, "changed my mind"));

        assertThat(revision.selectedRegime()).isEqualTo(TaxRegimeType.NEW);
        assertThat(revision.remarks()).isEqualTo("changed my mind");
        // Same entity instance was mutated and re-saved - never a second row for the same FY.
        verify(employeeTaxRegimeRepository, org.mockito.Mockito.times(2)).save(savedRow);
        assertThat(savedRow.getSelectedRegime()).isEqualTo(TaxRegimeType.NEW);
    }

    @Test
    void declare_revisionAfterDeadlinePasses_isRejected_regardlessOfAnEarlierDeclaration() {
        // The deadline gate runs before any row lookup, so a revision attempt is refused outright
        // once the window has closed - the employee's earlier choice from within the window stands
        // (payroll keeps reading it via PayrollTdsEngine; it just can no longer be changed).
        fixClockAt(2027, 4, 16, 0, 0, 0);
        assertThatThrownBy(() -> service.declare(1L, new TaxRegimeDeclarationRequest(TaxRegimeType.NEW, null)))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // --- Assessment year label ---

    @Test
    void assessmentYearFor_followsFinancialYearByOneYear() {
        assertThat(EmployeeTaxRegimeDeclarationServiceImpl.assessmentYearFor("2026-2027")).isEqualTo("2027-2028");
        assertThat(EmployeeTaxRegimeDeclarationServiceImpl.assessmentYearFor("2027-2028")).isEqualTo("2028-2029");
    }
}
