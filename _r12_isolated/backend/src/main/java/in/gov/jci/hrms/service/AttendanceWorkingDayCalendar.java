package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Holiday;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.HolidayRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The attendance working-day calendar used to bound the late-attendance condonation window. It reuses the SAME rules the attendance pipeline uses to
 * classify a day: the employee's resolved shift/weekly-off (ShiftResolutionService: 5-day week at HO/RO, Sunday-only at a DPC, explicit weekly-off
 * overrides) and the Holiday master (national rows plus the employee's state). The window length is DB-driven (late_penalty_condonation_policy,
 * latest effective_from on or before the attendance date) - never a constant in code.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = BusinessRuleViolationException.class)   // callers (penalty lists) treat a missing policy as a closed window, not as a failed transaction
public class AttendanceWorkingDayCalendar {
    private static final String HO_STATE = "West Bengal";
    private static final Set<String> NATIONAL_STATE_MARKERS = Set.of("CENTRAL", "ALL");

    private final ShiftResolutionService shifts;
    private final HolidayRepository holidays;
    private final JdbcTemplate jdbc;

    public AttendanceWorkingDayCalendar(ShiftResolutionService shifts, HolidayRepository holidays, JdbcTemplate jdbc) {
        this.shifts = shifts;
        this.holidays = holidays;
        this.jdbc = jdbc;
    }

    /** Configured window (working days) in force for a penalty dated {@code attendanceDate}. */
    public int windowWorkingDays(LocalDate attendanceDate) {
        List<Integer> rows = jdbc.queryForList("select condonation_window_working_days from late_penalty_condonation_policy where effective_from <= ? order by effective_from desc limit 1",
                Integer.class, attendanceDate);
        if (rows.isEmpty()) {
            throw new BusinessRuleViolationException("CONDONATION_POLICY_NOT_CONFIGURED: no late-attendance condonation window is configured for " + attendanceDate);
        }
        return rows.get(0);
    }

    public boolean isWorkingDay(Employee employee, LocalDate date) {
        if (shifts.resolveShiftForEmployee(employee.getId(), date).weeklyOff()) {
            return false;
        }
        String state = stateOf(employee);
        return holidays.findByHolidayDate(date).stream().noneMatch(h -> applicable(h, state));
    }

    /**
     * Last calendar date on which a condonation request may still be raised: the day the {@code windowDays}-th working day AFTER the attendance date
     * ends. The late day itself is not counted; weekly offs and holidays are skipped, and a request may be raised on them (they are inside the window).
     */
    public LocalDate deadline(Employee employee, LocalDate attendanceDate, int windowDays) {
        LocalDate cursor = attendanceDate;
        int counted = 0;
        while (counted < windowDays) {
            cursor = cursor.plusDays(1);
            if (isWorkingDay(employee, cursor)) {
                counted++;
            }
        }
        return cursor;
    }

    private String stateOf(Employee employee) {
        DepartmentalPurchaseCentre dpc = employee.getDepartmentalPurchaseCentre();
        if (dpc != null) return dpc.getState();
        RegionalOffice ro = employee.getRegionalOffice();
        return ro != null ? ro.getState() : HO_STATE;
    }

    private boolean applicable(Holiday holiday, String employeeState) {
        String state = holiday.getState();
        return state == null || NATIONAL_STATE_MARKERS.contains(state.toUpperCase(Locale.ROOT)) || state.equalsIgnoreCase(employeeState);
    }
}
