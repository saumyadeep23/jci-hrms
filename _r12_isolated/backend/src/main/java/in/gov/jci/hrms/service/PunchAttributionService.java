package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.ShiftMaster;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.function.Function;

/**
 * Decides which BUSINESS DATE a punch belongs to - the shift attribution that makes First-In / Last-Out more than MIN/MAX of a calendar day.
 *
 * A punch belongs to the shift instance whose [start - margin, end + margin] window contains it, where an overnight shift instance belongs to the date it STARTED. So a
 * 02:10 OUT after a 22:00 -> 06:00 shift is the previous date's Last-Out, not the next date's First-In. Outside every window the punch keeps its own calendar date.
 * The decision is made once, at write time, and stored on the punch (mobile_punches.attendance_date) - history is therefore reproducible even when the roster later changes.
 * The margin is DB-configured (SHIFT_ATTRIBUTION_MARGIN_MINUTES).
 */
@Service
@Transactional(readOnly = true)
public class PunchAttributionService {

    static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    public record ShiftWindow(Instant start, Instant end) {
        public static ShiftWindow of(LocalDate date, ShiftMaster shift) {
            LocalTime s = shift.getStartTime();
            LocalTime e = shift.getEndTime();
            boolean overnight = shift.isCrossesMidnight() || !e.isAfter(s);
            Instant start = date.atTime(s).atZone(ZONE).toInstant();
            Instant end = (overnight ? date.plusDays(1) : date).atTime(e).atZone(ZONE).toInstant();
            return new ShiftWindow(start, end);
        }
    }

    private final ShiftResolutionService shiftResolutionService;

    public PunchAttributionService(ShiftResolutionService shiftResolutionService) {
        this.shiftResolutionService = shiftResolutionService;
    }

    public LocalDate attribute(Long employeeId, Instant punchTime, int marginMinutes) {
        return attribute(punchTime, marginMinutes, date -> ShiftWindow.of(date, shiftResolutionService.resolveShiftForEmployee(employeeId, date).shift()));
    }

    /** Pure and unit-tested: {@code windowFor} supplies the shift window of a date. */
    public static LocalDate attribute(Instant punchTime, int marginMinutes, Function<LocalDate, ShiftWindow> windowFor) {
        LocalDate own = punchTime.atZone(ZONE).toLocalDate();
        Duration margin = Duration.ofMinutes(marginMinutes);
        LocalDate best = null;
        long bestDistance = Long.MAX_VALUE;
        for (LocalDate candidate : new LocalDate[]{own, own.minusDays(1)}) {
            ShiftWindow w = windowFor.apply(candidate);
            if (w == null || punchTime.isBefore(w.start().minus(margin)) || punchTime.isAfter(w.end().plus(margin))) {
                continue;
            }
            long distance = Math.abs(Duration.between(w.start(), punchTime).toMinutes());
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best != null ? best : own;
    }
}
