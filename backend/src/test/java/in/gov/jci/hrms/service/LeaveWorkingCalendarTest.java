package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.HolidayRepository;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class LeaveWorkingCalendarTest {
    @Test void restrictedAndOtherStateHolidaysRemainWorking_butApplicableGazettedAndRosterOffDoNot(){
        var shifts=mock(ShiftResolutionService.class);var holidays=mock(HolidayRepository.class);var employee=mock(Employee.class);when(employee.getId()).thenReturn(8L);
        var calendar=new LeaveWorkingCalendar(shifts,holidays);var day=LocalDate.of(2026,11,9);
        when(shifts.resolveShiftForEmployee(8L,day)).thenReturn(new ShiftResolutionService.ShiftDetails(false,null));
        when(holidays.findByHolidayDate(day)).thenReturn(List.of(new Holiday(day,"RH",HolidayType.RESTRICTED),new Holiday(day,"Other state",HolidayType.GAZETTED,"Kerala")));
        assertThat(calendar.nonWorkingReason(employee,day)).isNull();
        when(holidays.findByHolidayDate(day)).thenReturn(List.of(new Holiday(day,"State holiday",HolidayType.GAZETTED,"West Bengal")));
        assertThat(calendar.nonWorkingReason(employee,day)).isEqualTo("State holiday");
        when(holidays.findByHolidayDate(day)).thenReturn(List.of());when(shifts.resolveShiftForEmployee(8L,day)).thenReturn(new ShiftResolutionService.ShiftDetails(true,null));
        assertThat(calendar.nonWorkingReason(employee,day)).isEqualTo("Roster weekly off");
    }
}
