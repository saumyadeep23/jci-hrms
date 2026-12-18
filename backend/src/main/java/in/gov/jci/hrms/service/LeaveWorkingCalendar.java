package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.HolidayRepository;
import org.springframework.stereotype.Service;
import java.time.LocalDate;

@Service
public class LeaveWorkingCalendar {
    private final ShiftResolutionService shifts;
    private final HolidayRepository holidays;
    public LeaveWorkingCalendar(ShiftResolutionService shifts, HolidayRepository holidays) { this.shifts=shifts; this.holidays=holidays; }
    /** RH is optional leave, never an automatic office closure. */
    public String nonWorkingReason(Employee e, LocalDate day) {
        String state=e.getDepartmentalPurchaseCentre()!=null?e.getDepartmentalPurchaseCentre().getState():e.getRegionalOffice()!=null?e.getRegionalOffice().getState():"West Bengal";
        var holiday=holidays.findByHolidayDate(day).stream().filter(h->h.getHolidayType()==HolidayType.GAZETTED)
                .filter(h->h.getState()==null||"CENTRAL".equalsIgnoreCase(h.getState())||"ALL".equalsIgnoreCase(h.getState())||h.getState().equalsIgnoreCase(state)).findFirst();
        if(holiday.isPresent())return holiday.get().getName();
        return shifts.resolveShiftForEmployee(e.getId(),day).weeklyOff()?"Roster weekly off":null;
    }
}
