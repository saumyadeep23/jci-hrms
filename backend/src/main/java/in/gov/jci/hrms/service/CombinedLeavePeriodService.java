package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class CombinedLeavePeriodService {
    private final EmployeeRepository employees; private final LeaveTypeRepository types;
    private final HolidayRepository holidays; private final HolidayService holidayService;
    private final LeaveApplicationRepository applications; private final LeaveBalanceRepository balances;
    private final LeaveWorkingCalendar calendar; private final RhApplicationWindowService window;
    private final LeaveApplicationService lifecycle; private final StandaloneRhApplicationService rhService;
    private final StationLeaveService station;
    public CombinedLeavePeriodService(EmployeeRepository employees,LeaveTypeRepository types,HolidayRepository holidays,
            HolidayService holidayService,LeaveApplicationRepository applications,LeaveBalanceRepository balances,
            LeaveWorkingCalendar calendar,RhApplicationWindowService window,LeaveApplicationService lifecycle,
            StandaloneRhApplicationService rhService,StationLeaveService station) {
        this.employees=employees;this.types=types;this.holidays=holidays;this.holidayService=holidayService;
        this.applications=applications;this.balances=balances;this.calendar=calendar;this.window=window;
        this.lifecycle=lifecycle;this.rhService=rhService;this.station=station;
    }
    private LeavePolicyService policy;
    @org.springframework.beans.factory.annotation.Autowired void setPolicy(LeavePolicyService value){policy=value;}
    public record Day(LocalDate date,String kind,String label) {}
    public record Segment(String leaveType,LocalDate startDate,LocalDate endDate,BigDecimal days) {}
    public record Preview(LocalDate startDate,LocalDate endDate,int calendarDays,List<Day> days,List<Segment> segments,
            BigDecimal clDays,BigDecimal rhDays,BigDecimal clAvailable,BigDecimal rhAvailable,boolean sufficient) {}
    public Preview preview(CombinedLeavePeriodRequest request,Long employeeId) {
        if(employeeId==null)throw new org.springframework.security.access.AccessDeniedException("Employee identity required");
        if(request.startDate()==null||request.endDate()==null||request.endDate().isBefore(request.startDate())||request.endDate().isAfter(request.startDate().plusDays(30)))
            throw rule("Choose an absence period of 1–31 calendar days");
        if(request.startDate().getYear()!=request.endDate().getYear())throw rule("Combined CL+RH must be within one leave year");
        var employee=employees.findById(employeeId).orElseThrow(()->rule("Employee not found"));
        var holiday=holidays.findById(request.rhHolidayId()).orElseThrow(()->rule("RH not found"));
        if(holiday.getHolidayType()!=HolidayType.RESTRICTED||holiday.getHolidayDate().isBefore(request.startDate())||holiday.getHolidayDate().isAfter(request.endDate()))throw rule("Choose a notified RH within the absence period");
        if(holidayService.getMyRestrictedHolidays(employeeId,request.startDate().getYear()).stream().noneMatch(h->h.id().equals(holiday.getId())))throw rule("RH does not apply to your posting");
        window.validate(employeeId,holiday.getHolidayDate());
        if(calendar.nonWorkingReason(employee,holiday.getHolidayDate())!=null)throw rule("Selected RH falls on a roster weekly off or gazetted holiday");
        var days=new ArrayList<Day>(); var segments=new ArrayList<Segment>(); LocalDate clStart=null,clEnd=null; int clCount=0,totalCl=0;
        for(LocalDate date=request.startDate();!date.isAfter(request.endDate());date=date.plusDays(1)) {
            if(date.equals(holiday.getHolidayDate())) {
                if(clStart!=null){segments.add(new Segment("CL",clStart,clEnd,BigDecimal.valueOf(clCount)));clStart=null;clCount=0;}
                days.add(new Day(date,"RH",holiday.getName())); segments.add(new Segment("RH",date,date,BigDecimal.ONE));
            } else { String off=calendar.nonWorkingReason(employee,date);
                if(off!=null)days.add(new Day(date,"NON_WORKING",off));
                else {if(clStart==null)clStart=date;clEnd=date;clCount++;totalCl++;days.add(new Day(date,"CL","Casual Leave"));}
            }
        }
        if(clStart!=null)segments.add(new Segment("CL",clStart,clEnd,BigDecimal.valueOf(clCount)));
        if(totalCl==0)throw rule("Use standalone RH when no CL working days are requested");
        var cl=types.findByCode("CL").orElseThrow(()->rule("CL is not configured")); var rh=types.findByCode("RH").orElseThrow(()->rule("RH is not configured"));
        if(policy!=null)policy.evaluate(employee,cl,request.startDate(),request.endDate(),BigDecimal.valueOf(totalCl),Map.of(),null,LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")),true,null);
        var clAvailable=balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId,cl.getId(),request.startDate().getYear()).map(LeaveBalance::getAvailableDays).orElse(BigDecimal.ZERO);
        var rhAvailable=balances.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId,rh.getId(),request.startDate().getYear()).map(LeaveBalance::getAvailableDays).orElse(BigDecimal.ZERO);
        return new Preview(request.startDate(),request.endDate(),days.size(),List.copyOf(days),List.copyOf(segments),BigDecimal.valueOf(totalCl),BigDecimal.ONE,clAvailable,rhAvailable,clAvailable.compareTo(BigDecimal.valueOf(totalCl))>=0&&rhAvailable.compareTo(BigDecimal.ONE)>=0);
    }
    @Transactional
    public LeaveApplicationResponse submit(CombinedLeavePeriodRequest request,Long employeeId) {
        employees.findForWorkflowUpdate(employeeId).orElseThrow(()->rule("Employee not found"));
        Preview plan=preview(request,employeeId);
        if(!plan.sufficient())throw rule("Insufficient CL or RH balance for the complete absence period");
        var clType=types.findByCode("CL").orElseThrow();
        // RH creation checks duplicates/annual cap under its existing balance lock. Everything is in this transaction.
        var rh=rhService.create(new StandaloneRhApplicationRequest(request.rhHolidayId(),request.reason(),false,null,null,null,null),employeeId);
        var legs=new ArrayList<LeaveApplication>(); legs.add(applications.findById(rh.id()).orElseThrow());
        for(Segment segment:plan.segments()) if("CL".equals(segment.leaveType())) {
            var created=lifecycle.create(new LeaveApplicationRequest(employeeId,clType.getId(),segment.startDate(),segment.endDate(),segment.days(),request.reason(),LeaveSession.FULL_DAY),employeeId,false);
            legs.add(applications.findById(created.id()).orElseThrow());
        }
        legs.sort(Comparator.comparing(LeaveApplication::getId));
        // The lowest ID is the stable aggregate reference; all lifecycle mutations lock in this order.
        var leader=legs.getFirst(); UUID group=UUID.randomUUID();
        List<Map<String,Object>> segmentData=legs.stream().sorted(Comparator.comparing(LeaveApplication::getStartDate)).map(a->{Map<String,Object> m=new LinkedHashMap<>();m.put("id",a.getId());m.put("leaveType",a.getLeaveType().getCode());m.put("startDate",a.getStartDate().toString());m.put("endDate",a.getEndDate().toString());m.put("days",a.getTotalDays());return m;}).toList();
        List<Map<String,Object>> dayData=plan.days().stream().map(d->{Map<String,Object> m=new LinkedHashMap<>();m.put("date",d.date().toString());m.put("kind",d.kind());m.put("label",d.label());return m;}).toList();
        for(var leg:legs) {
            leg.setGroupApplicationId(group);Map<String,Object> details=new LinkedHashMap<>(leg.getCategoryDetails()==null?Map.of():leg.getCategoryDetails());
            details.put("combinedWorkflow","CL_RH_PERIOD_V1");details.put("combinedLeaderId",leader.getId());details.put("combinedStart",request.startDate().toString());details.put("combinedEnd",request.endDate().toString());
            details.put("combinedDays",plan.clDays().add(plan.rhDays()));details.put("combinedSegments",segmentData);details.put("combinedCalendar",dayData);leg.setCategoryDetails(details);
        }
        station.applyOutstationDetails(leader,request.outstationIntent(),request.outstationDepartureAt(),request.outstationReturnAt(),request.outstationAddress(),request.outstationContact());
        applications.flush(); lifecycle.submit(leader.getId());
        return LeaveApplicationResponse.from(leader);
    }
    private static BusinessRuleViolationException rule(String text){return new BusinessRuleViolationException(text);}
}

