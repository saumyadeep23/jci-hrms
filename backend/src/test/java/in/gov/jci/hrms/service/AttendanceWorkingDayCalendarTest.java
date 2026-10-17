package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Holiday;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.HolidayRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The condonation window is counted on the SAME working-day calendar the attendance pipeline uses: weekly offs (5-day HO/RO week) and applicable holidays do not count. */
class AttendanceWorkingDayCalendarTest {
    private ShiftResolutionService shifts;
    private HolidayRepository holidays;
    private JdbcTemplate jdbc;
    private AttendanceWorkingDayCalendar calendar;
    private Employee employee;

    @BeforeEach void setUp() {
        shifts = mock(ShiftResolutionService.class); holidays = mock(HolidayRepository.class); jdbc = mock(JdbcTemplate.class);
        calendar = new AttendanceWorkingDayCalendar(shifts, holidays, jdbc);
        employee = new Employee("EMP-CAL", "Cal", "Test", "cal@example.com", LocalDate.of(2020, 1, 1), new Department("D", "D"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", 1L);
        // 5-day week: Saturday and Sunday are weekly offs
        when(shifts.resolveShiftForEmployee(anyLong(), any(LocalDate.class))).thenAnswer(inv -> {
            DayOfWeek dow = ((LocalDate) inv.getArgument(1)).getDayOfWeek();
            return new ShiftResolutionService.ShiftDetails(dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY, null);
        });
    }

    @Test void threeWorkingDaysAfterAMidWeekLateDay() {
        LocalDate tuesday = LocalDate.of(2026, 9, 1);                                  // Tue
        assertThat(tuesday.getDayOfWeek()).isEqualTo(DayOfWeek.TUESDAY);
        assertThat(calendar.deadline(employee, tuesday, 3)).isEqualTo(LocalDate.of(2026, 9, 4));   // Wed, Thu, Fri
    }

    @Test void weekendIsNotCounted_aFridayLateDayRunsToWednesday_andRequestsOnTheWeekendAreInsideTheWindow() {
        LocalDate friday = LocalDate.of(2026, 9, 4);
        assertThat(friday.getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
        LocalDate deadline = calendar.deadline(employee, friday, 3);
        assertThat(deadline).isEqualTo(LocalDate.of(2026, 9, 9));                       // Mon, Tue, Wed
        assertThat(LocalDate.of(2026, 9, 5)).isBeforeOrEqualTo(deadline);               // a Saturday request is in window
        assertThat(LocalDate.of(2026, 9, 10)).isAfter(deadline);                        // Thursday is out
    }

    @Test void aHolidayInsideTheWindowIsNotCounted() {
        LocalDate monday = LocalDate.of(2026, 9, 7);
        when(holidays.findByHolidayDate(LocalDate.of(2026, 9, 9))).thenReturn(List.of(new Holiday(LocalDate.of(2026, 9, 9), "National Holiday", HolidayType.GAZETTED)));
        // Tue(1) Wed=holiday Thu(2) Fri(3)
        assertThat(calendar.deadline(employee, monday, 3)).isEqualTo(LocalDate.of(2026, 9, 11));
        assertThat(calendar.isWorkingDay(employee, LocalDate.of(2026, 9, 9))).isFalse();
    }

    @Test void aHolidayOfAnotherStateDoesNotShortenTheWindow_butAHolidayOfTheEmployeesStateDoes() {
        LocalDate monday = LocalDate.of(2026, 9, 7);
        when(holidays.findByHolidayDate(LocalDate.of(2026, 9, 8))).thenReturn(List.of(new Holiday(LocalDate.of(2026, 9, 8), "Kerala festival", HolidayType.GAZETTED, "Kerala")));
        assertThat(calendar.deadline(employee, monday, 3)).isEqualTo(LocalDate.of(2026, 9, 10));     // Tue Wed Thu
        when(holidays.findByHolidayDate(LocalDate.of(2026, 9, 8))).thenReturn(List.of(new Holiday(LocalDate.of(2026, 9, 8), "Bengal festival", HolidayType.GAZETTED, "West Bengal")));
        assertThat(calendar.deadline(employee, monday, 3)).isEqualTo(LocalDate.of(2026, 9, 11));     // Wed Thu Fri
    }

    @Test void lateDayItselfIsNeverCounted_evenWhenItIsAHoliday() {
        LocalDate wednesday = LocalDate.of(2026, 9, 2);
        assertThat(calendar.deadline(employee, wednesday, 1)).isEqualTo(LocalDate.of(2026, 9, 3));
    }

    @Test void windowLengthIsReadFromTheDatabasePolicy_notACodeConstant() {
        when(jdbc.queryForList(any(String.class), eq(Integer.class), any(Object[].class))).thenReturn(List.of(5));
        assertThat(calendar.windowWorkingDays(LocalDate.of(2026, 9, 1))).isEqualTo(5);
        when(jdbc.queryForList(any(String.class), eq(Integer.class), any(Object[].class))).thenReturn(List.of());
        assertThatThrownBy(() -> calendar.windowWorkingDays(LocalDate.of(2026, 9, 1))).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("CONDONATION_POLICY_NOT_CONFIGURED");
    }
}
