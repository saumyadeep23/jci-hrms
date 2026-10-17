package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.WorkforcePlanningResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

/** Shared, side-effect-free Release 12 calculation. */
@Service @Transactional(readOnly = true)
public class WorkforcePlanningService {
 private final SanctionedScaleGroupRepository groups; private final SanctionedScaleGroupAsOfRepository strength;
 private final PostScaleGroupAssignmentRepository assignments; private final RpPromotionTargetReservationRepository reservations;
 private final EmployeeSuperannuationDetailsRepository superannuation; private final WorkforceSeparationRequestRepository separations;
 private final PostIncumbencyRepository incumbencies;
 public WorkforcePlanningService(SanctionedScaleGroupRepository g, SanctionedScaleGroupAsOfRepository s, PostScaleGroupAssignmentRepository a, RpPromotionTargetReservationRepository r,EmployeeSuperannuationDetailsRepository u,WorkforceSeparationRequestRepository w,PostIncumbencyRepository i){groups=g;strength=s;assignments=a;reservations=r;superannuation=u;separations=w;incumbencies=i;}
 public WorkforcePlanningResponse position(LocalDate requested) {
  LocalDate on=requested==null?LocalDate.now(ZoneId.of("Asia/Kolkata")):requested; List<String> diagnostics=new ArrayList<>(); List<WorkforcePlanningResponse.Group> out=new ArrayList<>();
  for(SanctionedScaleGroup g:groups.findAll()) { int sanctioned=strength.findEffective(g.getId(),on).map(x->x.getSanctionedCount()).orElse(g.getSanctionedNumber());
   if(strength.findEffective(g.getId(),on).isEmpty()) diagnostics.add("MISSING_EFFECTIVE_STRENGTH:"+g.getGroupCode());
   List<PostScaleGroupAssignment> seats=assignments.findCurrentForGroup(g.getId(),on).stream().filter(a->a.getPost()!=null&&a.getPost().isActive()).toList(); long allocated=seats.size(); long occupied=seats.stream().filter(a->a.getPost().getVacancyStatus()==VacancyStatus.OCCUPIED).count(); long vacant=seats.stream().filter(a->a.getPost().getVacancyStatus()==VacancyStatus.VACANT).count();
   long reserved=seats.stream().filter(a->reservations.findByTargetPost_IdAndStatus(a.getPost().getId(),"ACTIVE").isPresent()).count(); long unavailable=seats.stream().filter(a->a.getPost().getVacancyStatus()!=VacancyStatus.OCCUPIED&&a.getPost().getVacancyStatus()!=VacancyStatus.VACANT).count()+reserved;
   out.add(new WorkforcePlanningResponse.Group(g.getId(),g.getGroupCode(),sanctioned,allocated,occupied,vacant,reserved,unavailable,Math.max(0,sanctioned-allocated),Math.max(0,allocated-sanctioned),Math.max(0,occupied-sanctioned)));
  } return new WorkforcePlanningResponse(on,out,diagnostics);
 }
 public in.gov.jci.hrms.dto.WorkforceForecastResponse forecast(LocalDate from,LocalDate to) {
  if(from==null||to==null||to.isBefore(from)) throw new IllegalArgumentException("A valid forecast range is required"); Map<String,in.gov.jci.hrms.dto.WorkforceForecastResponse.Entry> best=new LinkedHashMap<>(); List<String> d=new ArrayList<>();
  superannuation.findBySuperannuationDateBetween(from,to).forEach(x->{ if(x.getEmployee()==null){d.add("MISSING_RETIREMENT_EMPLOYEE");return;} Long e=x.getEmployee().getId(); var seats=incumbencies.findByEmployeeIdAndActiveTrue(e).stream().filter(i->i.getAssignmentType()==AssignmentType.SUBSTANTIVE).toList(); if(seats.size()!=1){d.add((seats.isEmpty()?"MISSING":"CONFLICTING")+"_SUBSTANTIVE_SEAT:"+e);return;} putEarliest(best,new in.gov.jci.hrms.dto.WorkforceForecastResponse.Entry(e,seats.get(0).getPost().getId(),x.getSuperannuationDate(),"RECORDED_RETIREMENT_DATE","PROJECTED",x.getRetirementOrderNo())); });
  separations.findAll().stream().filter(x->x.getStatus()==WorkforceSeparationStatus.APPROVED).filter(x->!x.getEffectiveDate().isBefore(from)&&!x.getEffectiveDate().isAfter(to)).forEach(x->{if(x.getEmployee()==null||x.getPost()==null){d.add("MISSING_SEPARATION_FACT:"+x.getRequestNumber());return;} putEarliest(best,new in.gov.jci.hrms.dto.WorkforceForecastResponse.Entry(x.getEmployee().getId(),x.getPost().getId(),x.getEffectiveDate(),"APPROVED_SEPARATION","PROJECTED",x.getEvidenceReference()));});
  return new in.gov.jci.hrms.dto.WorkforceForecastResponse(from,to,List.copyOf(best.values()),d);
 }
 private void putEarliest(Map<String,in.gov.jci.hrms.dto.WorkforceForecastResponse.Entry> map,in.gov.jci.hrms.dto.WorkforceForecastResponse.Entry e){String k=e.employeeId()+":"+e.postId();if(!map.containsKey(k)||e.expectedDate().isBefore(map.get(k).expectedDate()))map.put(k,e);}
}
