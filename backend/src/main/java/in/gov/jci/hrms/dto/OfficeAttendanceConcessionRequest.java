package in.gov.jci.hrms.dto;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
public record OfficeAttendanceConcessionRequest(
 @NotNull LocalDate attendanceDate, boolean fullDayRelaxation, LocalTime revisedStartTime, LocalTime revisedEndTime,
 Integer lateGraceMinutes, Integer earlyDepartureGraceMinutes, String evidenceReference, Long supersedesConcessionId,
 @NotNull List<Target> targets) {
 public record Target(@NotNull String targetType, Long targetId) { }
}
