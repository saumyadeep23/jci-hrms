package in.gov.jci.hrms.dto;
import in.gov.jci.hrms.entity.*;
import java.time.*;
import java.util.List;
public record OfficeAttendanceConcessionResponse(Long id, LocalDate attendanceDate, String status, boolean fullDayRelaxation,
 LocalTime revisedStartTime, LocalTime revisedEndTime, int lateGraceMinutes, int earlyDepartureGraceMinutes,
 String evidenceReference, Long supersedesConcessionId, Long createdByEmployeeId, String createdByEmployeeCode, String createdByEmployeeName, Instant createdAt, Long approvedByEmployeeId, Instant approvedAt, List<Target> targets) {
 public record Target(String targetType, Long targetId){}
 public static OfficeAttendanceConcessionResponse from(OfficeAttendanceConcession c,List<OfficeAttendanceConcessionTarget> targets){return new OfficeAttendanceConcessionResponse(c.getId(),c.getAttendanceDate(),c.getStatus().name(),c.isFullDayRelaxation(),c.getRevisedStartTime(),c.getRevisedEndTime(),c.getLateGraceMinutes(),c.getEarlyDepartureGraceMinutes(),c.getEvidenceReference(),c.getSupersedes()==null?null:c.getSupersedes().getId(),c.getCreatedBy().getId(),c.getCreatedBy().getEmployeeCode(),c.getCreatedBy().getFullName(),c.getCreatedAt(),c.getApprovedBy()==null?null:c.getApprovedBy().getId(),c.getApprovedAt(),targets.stream().map(t->new Target(t.getTargetType().name(),t.getTargetId())).toList());}
}
