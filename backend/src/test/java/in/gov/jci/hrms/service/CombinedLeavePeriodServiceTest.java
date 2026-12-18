package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class CombinedLeavePeriodServiceTest {
    @Mock EmployeeRepository employees; @Mock LeaveTypeRepository types; @Mock HolidayRepository holidays;
    @Mock HolidayService holidayService; @Mock LeaveApplicationRepository applications; @Mock LeaveBalanceRepository balances;
    @Mock LeaveWorkingCalendar calendar; @Mock RhApplicationWindowService window; @Mock LeaveApplicationService lifecycle;
    @Mock StandaloneRhApplicationService rhService; @Mock StationLeaveService station;
    CombinedLeavePeriodService service; Employee employee; LeaveType cl,rh; Holiday holiday;
    LocalDate start=LocalDate.of(2026,11,6),end=LocalDate.of(2026,11,10);
    @BeforeEach void setup(){
        service=new CombinedLeavePeriodService(employees,types,holidays,holidayService,applications,balances,calendar,window,lifecycle,rhService,station);
        employee=new Employee("TEST-COMB","Test","Person","fixture@example.com",LocalDate.of(2020,1,1),new Department("FX","Fixture"),new Designation("Officer"));ReflectionTestUtils.setField(employee,"id",8L);
        cl=new LeaveType("CL","Casual Leave",BigDecimal.valueOf(8),false,true);ReflectionTestUtils.setField(cl,"id",1L);
        rh=new LeaveType("RH","Restricted Holiday",BigDecimal.valueOf(2),false,true);ReflectionTestUtils.setField(rh,"id",2L);
        holiday=new Holiday(LocalDate.of(2026,11,9),"Govardhan Puja",HolidayType.RESTRICTED);ReflectionTestUtils.setField(holiday,"id",28L);
        lenient().when(employees.findById(8L)).thenReturn(Optional.of(employee));lenient().when(holidays.findById(28L)).thenReturn(Optional.of(holiday));
        lenient().when(holidayService.getMyRestrictedHolidays(8L,2026)).thenReturn(List.of(HolidayResponse.from(holiday)));
        lenient().when(types.findByCode("CL")).thenReturn(Optional.of(cl));lenient().when(types.findByCode("RH")).thenReturn(Optional.of(rh));
        lenient().when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(8L,1L,2026)).thenReturn(Optional.of(new LeaveBalance(employee,cl,2026,BigDecimal.valueOf(2))));
        lenient().when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(8L,2L,2026)).thenReturn(Optional.of(new LeaveBalance(employee,rh,2026,BigDecimal.ONE)));
        lenient().when(calendar.nonWorkingReason(eq(employee),any())).thenAnswer(inv->{LocalDate d=inv.getArgument(1);return d.getDayOfWeek()==DayOfWeek.SATURDAY||d.getDayOfWeek()==DayOfWeek.SUNDAY?"Roster weekly off":null;});
    }
    CombinedLeavePeriodRequest request(){return new CombinedLeavePeriodRequest(start,end,28L,"Family event",false,null,null,null,null);}
    @Test void derivesClRhClWithTwoClAndOneRh_andDoesNotMutateAtPreview(){
        var result=service.preview(request(),8L);
        assertThat(result.clDays()).isEqualByComparingTo("2");assertThat(result.rhDays()).isEqualByComparingTo("1");assertThat(result.sufficient()).isTrue();
        assertThat(result.segments()).extracting(CombinedLeavePeriodService.Segment::leaveType).containsExactly("CL","RH","CL");
        assertThat(result.days()).extracting(CombinedLeavePeriodService.Day::kind).containsExactly("CL","NON_WORKING","NON_WORKING","RH","CL");
        verifyNoInteractions(lifecycle,rhService,applications,station);
    }
    @Test void rejectsOutsideOrUnnotifiedRh(){
        end=LocalDate.of(2026,11,8);assertThatThrownBy(()->service.preview(request(),8L)).hasMessageContaining("within the absence");
    }
    @Test void rejectsRhOnWeeklyOff_andCrossYearOrOversizedPeriods(){
        doReturn("weekly off").when(calendar).nonWorkingReason(employee,holiday.getHolidayDate());
        assertThatThrownBy(()->service.preview(request(),8L)).hasMessageContaining("weekly off");
        start=LocalDate.of(2026,12,30);end=LocalDate.of(2027,1,3);assertThatThrownBy(()->service.preview(request(),8L)).hasMessageContaining("one leave year");
        start=LocalDate.of(2026,10,1);end=LocalDate.of(2026,11,10);assertThatThrownBy(()->service.preview(request(),8L)).hasMessageContaining("1–31");
    }
    @Test void insufficientCombinedBalanceDoesNotCreateAnyLeg(){
        when(employees.findForWorkflowUpdate(8L)).thenReturn(Optional.of(employee));
        when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(8L,1L,2026)).thenReturn(Optional.of(new LeaveBalance(employee,cl,2026,BigDecimal.ONE)));
        assertThatThrownBy(()->service.submit(request(),8L)).hasMessageContaining("Insufficient CL or RH");verifyNoInteractions(lifecycle,rhService);
    }
    @Test void submitsAllSegmentsOnceWithStableReferenceAndGroupMetadata(){
        when(employees.findForWorkflowUpdate(8L)).thenReturn(Optional.of(employee));
        List<LeaveApplication> saved=new ArrayList<>();
        var r=new LeaveApplication(employee,rh,holiday.getHolidayDate(),holiday.getHolidayDate(),BigDecimal.ONE,"Family event");ReflectionTestUtils.setField(r,"id",100L);saved.add(r);
        when(rhService.create(any(),eq(8L))).thenReturn(LeaveApplicationResponse.from(r));
        when(applications.findById(anyLong())).thenAnswer(inv->saved.stream().filter(a->a.getId().equals(inv.getArgument(0))).findFirst());
        when(lifecycle.create(any(),eq(8L),eq(false))).thenAnswer(inv->{LeaveApplicationRequest req=inv.getArgument(0);var a=new LeaveApplication(employee,cl,req.startDate(),req.endDate(),req.totalDays(),req.reason());ReflectionTestUtils.setField(a,"id",100L+saved.size());saved.add(a);return LeaveApplicationResponse.from(a);});
        var response=service.submit(request(),8L);
        assertThat(saved).hasSize(3);assertThat(saved).allMatch(CombinedLeaveGroup::managed);assertThat(saved).allMatch(a->CombinedLeaveGroup.leaderId(a)==100L);
        assertThat(response.startDate()).isEqualTo(start);assertThat(response.endDate()).isEqualTo(end);assertThat(response.totalDays()).isEqualByComparingTo("3");assertThat(response.leaveTypeCode()).isEqualTo("CL+RH");
        verify(lifecycle).submit(100L);verify(station).applyOutstationDetails(r,false,null,null,null,null);
    }
}
