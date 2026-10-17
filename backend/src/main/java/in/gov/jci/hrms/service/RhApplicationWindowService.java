package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.HolidayCalendarResponse;
import in.gov.jci.hrms.entity.HolidayType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RhApplicationWindowService {
    static final ZoneId JCI_ZONE = ZoneId.of("Asia/Kolkata");
    static final String EXPIRED_MESSAGE =
            "Application period expired — retrospective RH may be applied for only within 3 working days";

    private final ShiftResolutionService shiftResolutionService;
    private final HolidayService holidayService;
    private final Clock clock;

    @Autowired
    public RhApplicationWindowService(ShiftResolutionService shiftResolutionService, HolidayService holidayService) {
        this(shiftResolutionService, holidayService, Clock.system(JCI_ZONE));
    }

    RhApplicationWindowService(ShiftResolutionService shiftResolutionService, HolidayService holidayService, Clock clock) {
        this.shiftResolutionService = shiftResolutionService;
        this.holidayService = holidayService;
        this.clock = clock;
    }

    public Evaluation evaluate(Long employeeId, LocalDate rhDate) {
        LocalDate today = LocalDate.now(clock);
        if (!rhDate.isBefore(today)) return new Evaluation(true, null, null);

        Map<YearMonth, Set<LocalDate>> gazettedByMonth = new HashMap<>();
        LocalDate cursor = rhDate.plusDays(1);
        int workingDays = 0;
        int safety = 0;
        LocalDate deadline = null;
        while (workingDays < 3 && safety++ < 370) {
            if (isWorkingDay(employeeId, cursor, gazettedByMonth)) {
                workingDays++;
                if (workingDays == 3) deadline = cursor;
            }
            cursor = cursor.plusDays(1);
        }
        if (deadline == null) {
            throw new BusinessRuleViolationException("Unable to resolve the RH retrospective working-day window");
        }
        return today.isAfter(deadline)
                ? new Evaluation(false, EXPIRED_MESSAGE, deadline)
                : new Evaluation(true, null, deadline);
    }

    public void validate(Long employeeId, LocalDate rhDate) {
        Evaluation result = evaluate(employeeId, rhDate);
        if (!result.eligible()) throw new BusinessRuleViolationException(result.reason());
    }

    private boolean isWorkingDay(Long employeeId, LocalDate date,
            Map<YearMonth, Set<LocalDate>> gazettedByMonth) {
        if (shiftResolutionService.resolveShiftForEmployee(employeeId, date).weeklyOff()) return false;
        YearMonth month = YearMonth.from(date);
        Set<LocalDate> gazetted = gazettedByMonth.computeIfAbsent(month, key -> applicableGazetted(employeeId, key));
        return !gazetted.contains(date);
    }

    private Set<LocalDate> applicableGazetted(Long employeeId, YearMonth month) {
        HolidayCalendarResponse calendar = holidayService.getMyCalendar(employeeId, month.getYear(), month.getMonthValue());
        return calendar.holidays().stream()
                .filter(holiday -> holiday.holidayType() == HolidayType.GAZETTED)
                .map(holiday -> holiday.holidayDate())
                .collect(Collectors.toSet());
    }

    public record Evaluation(boolean eligible, String reason, LocalDate retrospectiveDeadline) { }
}
