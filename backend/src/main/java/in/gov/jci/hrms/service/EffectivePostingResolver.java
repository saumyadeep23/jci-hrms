package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.EmployeeMovementRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.*;

/** Resolves an employee's posting as of an attendance date from accepted joining history, not merely their current employee-master row. */
@Service
@Transactional(readOnly = true)
public class EffectivePostingResolver {
 public record Posting(Long regionalOfficeId, Long dpcId) {}
 private final EmployeeMovementRecordRepository movements;
 public EffectivePostingResolver(EmployeeMovementRecordRepository m){movements=m;}
 public Posting resolve(Employee employee,LocalDate date){
  List<EmployeeMovementRecord> history=movements.findByEmployeeIdAndMovementStatusAndJoiningStatusOrderByJoiningDateAsc(employee.getId(),MovementStatus.JOINED,JoiningStatus.ACCEPTED);
  EmployeeMovementRecord before=history.stream().filter(m->m.getJoiningDate()!=null&&!m.getJoiningDate().isAfter(date)).reduce((a,b)->b).orElse(null);
  if(before!=null)return new Posting(before.getToOffice()==null?null:before.getToOffice().getId(),before.getToDpc()==null?null:before.getToDpc().getId());
  EmployeeMovementRecord after=history.stream().filter(m->m.getJoiningDate()!=null&&m.getJoiningDate().isAfter(date)).findFirst().orElse(null);
  if(after!=null)return new Posting(after.getFromOffice()==null?null:after.getFromOffice().getId(),after.getFromDpc()==null?null:after.getFromDpc().getId());
  return new Posting(employee.getRegionalOffice()==null?null:employee.getRegionalOffice().getId(),employee.getDepartmentalPurchaseCentre()==null?null:employee.getDepartmentalPurchaseCentre().getId());
 }
}
