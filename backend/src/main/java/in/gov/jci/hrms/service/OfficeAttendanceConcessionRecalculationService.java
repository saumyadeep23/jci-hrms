package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.OfficeAttendanceConcession;
import in.gov.jci.hrms.repository.OfficeAttendanceConcessionRepository;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.util.List;

/** Re-evaluates the affected employee-date after approval; AttendanceCorrectionService raises finalised-period requirements. */
@Service
public class OfficeAttendanceConcessionRecalculationService {
 private final OfficeAttendanceConcessionRepository concessions; private final OfficeAttendanceConcessionService scope; private final AttendanceAggregationService aggregation;
 public OfficeAttendanceConcessionRecalculationService(OfficeAttendanceConcessionRepository c,OfficeAttendanceConcessionService s,AttendanceAggregationService a){concessions=c;scope=s;aggregation=a;}
 public int recalculate(Long concessionId){OfficeAttendanceConcession c=concessions.findById(concessionId).orElseThrow(); if(c.getAttendanceDate().isAfter(LocalDate.now())) return 0; List<Long> ids=scope.targetEmployees(c).stream().map(e->e.getId()).toList(); for(Long id:ids) aggregation.evaluateDay(id,c.getAttendanceDate(),"OFFICE_ATTENDANCE_CONCESSION#"+c.getId()); return ids.size();}
}
