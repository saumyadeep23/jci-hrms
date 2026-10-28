package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.*;

/** Immutable, approved office-day attendance policy overlay. It never changes raw punches. */
@Service
@Transactional(readOnly = true)
public class OfficeAttendanceConcessionService {
 public record Applicable(OfficeAttendanceConcession concession) {}
 private final OfficeAttendanceConcessionRepository concessions; private final OfficeAttendanceConcessionTargetRepository targets;
 private final EmployeeRepository employees; private final RegionalOfficeRepository offices; private final EffectivePostingResolver postings; private final EmailService email; private final JdbcTemplate jdbc;
 public OfficeAttendanceConcessionService(OfficeAttendanceConcessionRepository c, OfficeAttendanceConcessionTargetRepository t, EmployeeRepository e, RegionalOfficeRepository o, EffectivePostingResolver p, EmailService mail, JdbcTemplate j){concessions=c;targets=t;employees=e;offices=o;postings=p;email=mail;jdbc=j;}

 @Transactional
 public OfficeAttendanceConcessionResponse create(OfficeAttendanceConcessionRequest request, Long actorId){
  Employee actor=employees.findById(actorId).orElseThrow(()->new BusinessRuleViolationException("Creator employee not found"));
  int late=nonNegative(request.lateGraceMinutes(),"Late grace"); int early=nonNegative(request.earlyDepartureGraceMinutes(),"Early-departure grace");
  if(!request.fullDayRelaxation()&&request.revisedStartTime()==null&&request.revisedEndTime()==null&&late==0&&early==0) throw new BusinessRuleViolationException("At least one concession setting is required");
  if(request.targets()==null||request.targets().isEmpty()) throw new BusinessRuleViolationException("Select at least one office target");
  OfficeAttendanceConcession supersedes=null;
  if(request.supersedesConcessionId()!=null){ supersedes=concessions.findById(request.supersedesConcessionId()).orElseThrow(()->new BusinessRuleViolationException("Superseded concession not found")); if(!supersedes.getAttendanceDate().equals(request.attendanceDate())) throw new BusinessRuleViolationException("A superseding concession must be for the same attendance date"); }
  OfficeAttendanceConcession saved=concessions.saveAndFlush(new OfficeAttendanceConcession(request.attendanceDate(),request.fullDayRelaxation(),request.revisedStartTime(),request.revisedEndTime(),late,early,blankToNull(request.evidenceReference()),actor,supersedes));
  Set<String> unique=new HashSet<>(); for(OfficeAttendanceConcessionRequest.Target raw:request.targets()){ OfficeAttendanceConcessionTargetType type=parseTarget(raw.targetType()); Long id=raw.targetId(); if((type==OfficeAttendanceConcessionTargetType.ALL)!=(id==null)) throw new BusinessRuleViolationException("ALL has no target id; every other target requires one"); if(type!=OfficeAttendanceConcessionTargetType.ALL) validateTarget(type,id); if(!unique.add(type+":"+id)) throw new BusinessRuleViolationException("Duplicate office target"); targets.save(new OfficeAttendanceConcessionTarget(saved,type,id)); }
  return response(saved);
 }

 @Transactional
 public OfficeAttendanceConcessionResponse approve(Long id,Long actorId){
  OfficeAttendanceConcession c=concessions.findById(id).orElseThrow(()->new BusinessRuleViolationException("Concession not found")); if(c.getStatus()!=OfficeAttendanceConcessionStatus.DRAFT) throw new BusinessRuleViolationException("An approved concession cannot be changed or approved again");
  Employee actor=employees.findById(actorId).orElseThrow(()->new BusinessRuleViolationException("Approver employee not found")); c.approve(actor); concessions.saveAndFlush(c);
  for(Employee employee:targetEmployees(c)){ recordAndSend(c,employee); }
  return response(c);
 }

 /** Delivery failure never rolls back approval; HR_ADMIN can retry only the recorded failures. */
 @Transactional
 public int retryFailedDeliveries(Long id){
  OfficeAttendanceConcession c=concessions.findById(id).orElseThrow(()->new BusinessRuleViolationException("Concession not found"));
  if(c.getStatus()!=OfficeAttendanceConcessionStatus.APPROVED) throw new BusinessRuleViolationException("Only an approved concession has notification deliveries");
  List<Long> employeeIds=jdbc.queryForList("select employee_id from office_attendance_concession_email_deliveries where concession_id=? and status='FAILED'",Long.class,id);
  for(Long employeeId:employeeIds) employees.findById(employeeId).ifPresent(employee->recordAndSend(c,employee));
  return employeeIds.size();
 }

 /** Includes drafts so an authorised HR administrator can complete an interrupted create/approve flow. */
 public List<OfficeAttendanceConcessionResponse> list(LocalDate date){return concessions.findByAttendanceDateOrderByIdDesc(date).stream().map(this::response).toList();}
 public List<Map<String,Object>> emailDeliveries(Long id){return jdbc.queryForList("select d.employee_id,e.employee_code,e.full_name,d.email_address,d.status,d.attempts,d.last_error,d.sent_at from office_attendance_concession_email_deliveries d join employees e on e.id=d.employee_id where d.concession_id=? order by e.employee_code",id);}

 /** Applied only after leave/tour/regularization and calendar precedence have been resolved by the aggregation pipeline. */
 public Optional<Applicable> applicableFor(Employee employee,LocalDate date){
  List<OfficeAttendanceConcession> active=concessions.findByAttendanceDateAndStatus(date,OfficeAttendanceConcessionStatus.APPROVED).stream().filter(c->!isSuperseded(c)).filter(c->covers(c,employee,date)).toList();
  if(active.size()>1) throw new BusinessRuleViolationException("Multiple approved office attendance concessions cover employee "+employee.getEmployeeCode()+" on "+date);
  return active.isEmpty()?Optional.empty():Optional.of(new Applicable(active.get(0)));
 }
 public boolean isNormalGeneralShift(String code){return ShiftResolutionService.HO_RO_SHIFT_CODE.equals(code);}
 public List<Employee> targetEmployees(OfficeAttendanceConcession c){return employees.findByStatus(EmployeeStatus.ACTIVE).stream().filter(e->covers(c,e,c.getAttendanceDate())).toList();}
 private boolean isSuperseded(OfficeAttendanceConcession c){return concessions.findByAttendanceDateAndStatus(c.getAttendanceDate(),OfficeAttendanceConcessionStatus.APPROVED).stream().anyMatch(x->x.getSupersedes()!=null&&x.getSupersedes().getId().equals(c.getId()));}
 private boolean covers(OfficeAttendanceConcession c,Employee e,LocalDate date){return targets.findByConcessionId(c.getId()).stream().anyMatch(t->covers(t,e,date));}
 private boolean covers(OfficeAttendanceConcessionTarget t,Employee e,LocalDate date){
  if(t.getTargetType()==OfficeAttendanceConcessionTargetType.ALL)return true;
  EffectivePostingResolver.Posting posting=postings.resolve(e,date); Long ro=posting.regionalOfficeId(); Long dpc=posting.dpcId();
  if(t.getTargetType()==OfficeAttendanceConcessionTargetType.DPC)return Objects.equals(dpc,t.getTargetId());
  if(t.getTargetType()==OfficeAttendanceConcessionTargetType.OFFICE)return Objects.equals(ro,t.getTargetId());
  if(Objects.equals(ro,t.getTargetId()))return true;
  if(dpc!=null&&jdbc.queryForObject("select exists(select 1 from dpc_master where id=? and ro_code=(select ro_code from ro_master where id=?))",Boolean.class,dpc,t.getTargetId()))return true;
  return ro!=null&&jdbc.queryForObject("select exists(select 1 from ro_master where id=? and parent_ro_id=?)",Boolean.class,ro,t.getTargetId());
 }
 private void recordAndSend(OfficeAttendanceConcession c,Employee e){
  String address=blankToNull(e.getOfficialEmail()); if(address==null){jdbc.update("insert into office_attendance_concession_email_deliveries(concession_id,employee_id,email_address,status,attempts,last_error) values (?,?,?, 'SKIPPED_NO_EMAIL',0,?) on conflict(concession_id,employee_id) do nothing",c.getId(),e.getId(),null,"No official email recorded");return;}
  try{email.send(address,"Attendance concession for "+c.getAttendanceDate(),"An office attendance concession has been approved for "+c.getAttendanceDate()+". Please consult HRMS for details.");jdbc.update("insert into office_attendance_concession_email_deliveries(concession_id,employee_id,email_address,status,attempts,sent_at) values (?,?,?,'SENT',1,now()) on conflict(concession_id,employee_id) do update set status='SENT',attempts=office_attendance_concession_email_deliveries.attempts+1,sent_at=now(),last_error=null,updated_at=now()",c.getId(),e.getId(),address);}catch(Exception ex){jdbc.update("insert into office_attendance_concession_email_deliveries(concession_id,employee_id,email_address,status,attempts,last_error) values (?,?,?,'FAILED',1,?) on conflict(concession_id,employee_id) do update set status='FAILED',attempts=office_attendance_concession_email_deliveries.attempts+1,last_error=excluded.last_error,updated_at=now()",c.getId(),e.getId(),address,left(ex.getMessage(),500));}
 }
 private OfficeAttendanceConcessionResponse response(OfficeAttendanceConcession c){return OfficeAttendanceConcessionResponse.from(c,targets.findByConcessionId(c.getId()));}
 private int nonNegative(Integer value,String label){int v=value==null?0:value;if(v<0||v>720)throw new BusinessRuleViolationException(label+" must be between 0 and 720 minutes");return v;}
 private OfficeAttendanceConcessionTargetType parseTarget(String value){try{return OfficeAttendanceConcessionTargetType.valueOf(value.trim().toUpperCase(Locale.ROOT));}catch(Exception ex){throw new BusinessRuleViolationException("Unknown office target type");}}
 private void validateTarget(OfficeAttendanceConcessionTargetType type,Long id){if(type==OfficeAttendanceConcessionTargetType.DPC){if(!jdbc.queryForObject("select exists(select 1 from dpc_master where id=? and deleted_at is null)",Boolean.class,id))throw new BusinessRuleViolationException("DPC target not found");}else if(offices.findById(id).isEmpty())throw new BusinessRuleViolationException("Office target not found");}
 private static String blankToNull(String s){return s==null||s.isBlank()?null:s.trim();} private static String left(String s,int n){return s==null?"Email delivery failed":s.substring(0,Math.min(s.length(),n));}
}
