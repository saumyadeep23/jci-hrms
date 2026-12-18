package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LeaveReviewContextServiceTest {
    @Mock LeaveApplicationRepository applications;
    @Mock EmployeeRepository employees;
    @Mock LeaveBalanceRepository balances;
    @Mock HolidayRepository holidays;
    @Mock ShiftResolutionService shifts;
    LeaveReviewContextService service;
    Employee applicant;
    LeaveType el;
    LeaveApplication app;
    LocalDate monday = LocalDate.of(2026, 11, 9);
    Department department;
    @BeforeEach void setup() {
        service = new LeaveReviewContextService(applications, employees, balances, holidays, shifts, 1);
        department = new Department("FIN", "Finance"); ReflectionTestUtils.setField(department, "id", 8L);
        applicant = employee(1L); el = type("EL", 10L);
        app = leave(100L, applicant, el, LeaveApplicationStatus.PENDING_APPROVAL, LeaveSession.FULL_DAY, new BigDecimal("3"));
        when(applications.findById(100L)).thenReturn(Optional.of(app));
        lenient().when(employees.findByDepartmentIdAndStatusIn(eq(8L), any())).thenReturn(List.of(applicant));
        lenient().when(holidays.findByHolidayDateBetween(any(), any())).thenReturn(List.of());
        lenient().when(shifts.weeklyOffCalendar(any(), any(), any())).thenReturn((employee, date) ->
                date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY);
    }
    Employee employee(Long id) { Employee e = new Employee("E"+id, "Test", "Person", "test@example.com", LocalDate.of(2020,1,1), department, new Designation("Officer")); ReflectionTestUtils.setField(e,"id",id); return e; }
    LeaveType type(String code, Long id) { LeaveType t = new LeaveType(code,code,BigDecimal.valueOf(30),false,true); ReflectionTestUtils.setField(t,"id",id); return t; }
    LeaveApplication leave(Long id, Employee e, LeaveType t, LeaveApplicationStatus status, LeaveSession session, BigDecimal days) {
        LeaveApplication a = new LeaveApplication(e,t,monday,monday.plusDays(2),days,"Private reason",session); ReflectionTestUtils.setField(a,"id",id); a.setStatus(status); return a;
    }
    @Test void pendingReservationIsNotDeductedTwice_andReadDoesNotMutate() {
        LeaveBalance b = new LeaveBalance(applicant,el,2026,new BigDecimal("30")); b.setUsedDays(new BigDecimal("5")); b.setReservedDays(new BigDecimal("3"));
        when(balances.findByEmployeeIdAndYear(1L,2026)).thenReturn(List.of(b));
        var row = service.get(100L,null).balances().getFirst();
        assertThat(row.available()).isEqualByComparingTo("22"); assertThat(row.remainingPostApproval()).isEqualByComparingTo("22"); assertThat(row.appliedNow()).isEqualByComparingTo("3");
        assertThat(b.getReservedDays()).isEqualByComparingTo("3"); verify(balances,never()).save(any());
    }
    @Test void commutedTargetsDoubleHplIncludingBuffer_andDetectsMissingReservation() {
        app = leave(100L,applicant,type("COMMUTED",11L),LeaveApplicationStatus.PENDING_APPROVAL,LeaveSession.FULL_DAY,new BigDecimal("3"));
        when(applications.findById(100L)).thenReturn(Optional.of(app));
        LeaveBalance b = new LeaveBalance(applicant,type("HPL",12L),2026,new BigDecimal("20")); b.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE); b.setReservedDays(new BigDecimal("6"));
        app.setDebitedPermanentDays(new BigDecimal("6"));
        when(balances.findByEmployeeIdAndYear(1L,2026)).thenReturn(List.of(b));
        var row = service.get(100L,null).balances().getFirst(); assertThat(row.appliedNow()).isEqualByComparingTo("6"); assertThat(row.remainingPostApproval()).isEqualByComparingTo("14");
        app.setDebitedPermanentDays(BigDecimal.ZERO); assertThat(service.get(100L,null).balances().getFirst().remainingPostApproval()).isNull();
    }
    @Test void reconciliationAndNonDebitDoNotInventAvailableBalance() {
        LeaveBalance b = new LeaveBalance(applicant,el,2026,new BigDecimal("20")); b.setAuthorityState(LeaveAuthorityState.RECONCILIATION_REQUIRED);
        when(balances.findByEmployeeIdAndYear(1L,2026)).thenReturn(List.of(b));
        assertThat(service.get(100L,null).balances().getFirst().available()).isNull();
        app.applyPolicy(null,Map.of(),"NON_DEBIT","FULL_PAY"); assertThat(service.get(100L,null).balances().getFirst().appliedNow()).isZero();
    }
    @Test void holidaysUseGazettedStateAndRoster_notRestrictedOrOtherStates() {
        when(holidays.findByHolidayDateBetween(any(),any())).thenReturn(List.of(
            new Holiday(monday.minusDays(3),"State holiday",HolidayType.GAZETTED,"West Bengal"),
            new Holiday(monday.plusDays(3),"Optional RH",HolidayType.RESTRICTED,"West Bengal"),
            new Holiday(monday.plusDays(3),"Other state",HolidayType.GAZETTED,"Kerala")));
        var context = service.get(100L,null);
        assertThat(context.holidays().prefix()).extracting(LeaveReviewContextService.HolidayDay::date).containsExactly(monday.minusDays(3),monday.minusDays(2),monday.minusDays(1));
        assertThat(context.holidays().suffix()).isEmpty();
    }
    @Test void teamUsesUniqueEmployeesHalfDaysAndPendingScenario() {
        Employee other = employee(2L); Employee third = employee(3L);
        when(employees.findByDepartmentIdAndStatusIn(eq(8L),any())).thenReturn(List.of(applicant,other,third));
        var first = leave(101L,other,el,LeaveApplicationStatus.APPROVED,LeaveSession.FIRST_HALF,new BigDecimal("0.5"));
        var duplicate = leave(102L,other,el,LeaveApplicationStatus.APPROVED,LeaveSession.FIRST_HALF,new BigDecimal("0.5"));
        var pending = leave(103L,other,el,LeaveApplicationStatus.PENDING_APPROVAL,LeaveSession.SECOND_HALF,new BigDecimal("0.5"));
        when(applications.findTeamOverlaps(any(),any(),any(),any())).thenReturn(List.of(app,first,duplicate,pending));
        var day = service.get(100L,null).team().days().getFirst();
        assertThat(day.scheduled()).isEqualTo(3); assertThat(day.approved()).isEqualTo(1); assertThat(day.pending()).isEqualTo(1);
        assertThat(day.availableAfterApproval()).isEqualByComparingTo("1.5"); assertThat(day.availableIfAllPendingApproved()).isEqualByComparingTo("1"); assertThat(day.thresholdExceeded()).isFalse();
    }
    @Test void enforcesDateWindowBeforeReadingTeamData() {
        assertThatThrownBy(() -> service.get(100L,monday.minusDays(367))).hasMessageContaining("within one year"); verifyNoInteractions(employees,balances,holidays,shifts);
    }
    @Test void officeScopeExcludesColleaguesAtAnotherOffice() {
        Employee remote = employee(2L);
        RegionalOffice office = mock(RegionalOffice.class); when(office.getId()).thenReturn(900L); remote.setRegionalOffice(office);
        when(employees.findByDepartmentIdAndStatusIn(eq(8L),any())).thenReturn(List.of(applicant,remote));
        assertThat(service.get(100L,null).team().members()).isEqualTo(1);
        verify(applications).findTeamOverlaps(eq(List.of(1L)),any(),any(),any());
    }
    @Test void weeklyOffUsesRoster_notAssumedSaturdayWeekend() {
        when(shifts.weeklyOffCalendar(any(), any(), any())).thenReturn((employee, date) -> date.getDayOfWeek() == DayOfWeek.SUNDAY);
        assertThat(service.get(100L,null).holidays().prefix()).extracting(LeaveReviewContextService.HolidayDay::date).containsExactly(monday.minusDays(1));
    }}


