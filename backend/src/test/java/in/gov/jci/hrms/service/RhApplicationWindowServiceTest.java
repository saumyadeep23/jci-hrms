package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.HolidayCalendarResponse;
import in.gov.jci.hrms.dto.HolidayResponse;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.entity.ShiftMaster;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class RhApplicationWindowServiceTest {
    @Mock ShiftResolutionService shiftResolutionService;
    @Mock HolidayService holidayService;
    @Mock ShiftMaster shift;
    private static final Long EMPLOYEE_ID = 8L;
    private static final LocalDate RH = LocalDate.of(2026, 4, 2); // Thursday

    @BeforeEach
    void calendar() {
        lenient().when(shiftResolutionService.resolveShiftForEmployee(eq(EMPLOYEE_ID), any(LocalDate.class)))
                .thenAnswer(inv -> {
                    LocalDate date = inv.getArgument(1);
                    boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
                    return weekend ? ShiftResolutionService.ShiftDetails.weeklyOff(shift)
                            : ShiftResolutionService.ShiftDetails.workingDay(shift);
                });
        HolidayResponse declaredHoliday = new HolidayResponse(99L, LocalDate.of(2026, 4, 7), "Declared Holiday",
                HolidayType.GAZETTED, "West Bengal", null, null);
        lenient().when(holidayService.getMyCalendar(eq(EMPLOYEE_ID), eq(2026), eq(4)))
                .thenReturn(new HolidayCalendarResponse("HO", "West Bengal", List.of(declaredHoliday), null, null));
    }

    @Test
    void futureAndTodayAreEligible() {
        assertThat(service(LocalDate.of(2026, 4, 1)).evaluate(EMPLOYEE_ID, RH).eligible()).isTrue();
        assertThat(service(RH).evaluate(EMPLOYEE_ID, RH).eligible()).isTrue();
    }

    @Test
    void workingDaysOneAndTwoAreEligible() {
        assertThat(service(LocalDate.of(2026, 4, 3)).evaluate(EMPLOYEE_ID, RH).eligible()).isTrue();
        assertThat(service(LocalDate.of(2026, 4, 6)).evaluate(EMPLOYEE_ID, RH).eligible()).isTrue();
    }

    @Test
    void weekendAndDeclaredHolidayDoNotConsumeAllowance_andThirdWorkingDayIsEligible() {
        RhApplicationWindowService.Evaluation result = service(LocalDate.of(2026, 4, 8)).evaluate(EMPLOYEE_ID, RH);
        assertThat(result.eligible()).isTrue();
        assertThat(result.retrospectiveDeadline()).isEqualTo(LocalDate.of(2026, 4, 8));
    }

    @Test
    void dateAfterThirdWorkingDayIsRejected() {
        RhApplicationWindowService.Evaluation result = service(LocalDate.of(2026, 4, 9)).evaluate(EMPLOYEE_ID, RH);
        assertThat(result.eligible()).isFalse();
        assertThat(result.reason()).contains("within 3 working days");
    }

    @Test
    void combinedRhAfterSixthSkipsSeventhAndEighthWeeklyOffs() {
        when(holidayService.getMyCalendar(EMPLOYEE_ID, 2026, 11))
                .thenReturn(new HolidayCalendarResponse("HO", "West Bengal", List.of(), null, null));
        assertThat(service(RH).adjacentWorkingDate(EMPLOYEE_ID, LocalDate.of(2026, 11, 6), 1))
                .isEqualTo(LocalDate.of(2026, 11, 9));
        assertThat(service(RH).adjacentWorkingDate(EMPLOYEE_ID, LocalDate.of(2026, 11, 9), -1))
                .isEqualTo(LocalDate.of(2026, 11, 6));
    }

    @Test
    void combinedRhSkipsGazettedHolidaysInBothDirections() {
        assertThat(service(RH).adjacentWorkingDate(EMPLOYEE_ID, LocalDate.of(2026, 4, 6), 1))
                .isEqualTo(LocalDate.of(2026, 4, 8));
        assertThat(service(RH).adjacentWorkingDate(EMPLOYEE_ID, LocalDate.of(2026, 4, 8), -1))
                .isEqualTo(LocalDate.of(2026, 4, 6));
    }

    @Test
    void combinedRhDoesNotSkipAnOrdinaryWorkingDay() {
        assertThat(service(RH).adjacentWorkingDate(EMPLOYEE_ID, LocalDate.of(2026, 4, 8), 1))
                .isEqualTo(LocalDate.of(2026, 4, 9));
    }

    private RhApplicationWindowService service(LocalDate today) {
        Clock clock = Clock.fixed(today.atStartOfDay(RhApplicationWindowService.JCI_ZONE).toInstant(),
                RhApplicationWindowService.JCI_ZONE);
        return new RhApplicationWindowService(shiftResolutionService, holidayService, clock);
    }
}
