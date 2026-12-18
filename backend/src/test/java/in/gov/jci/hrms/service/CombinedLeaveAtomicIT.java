package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

/** Runs only against the guarded disposable jcihrms_it_* PostgreSQL datasource. */
@SpringBootTest(properties={"spring.flyway.enabled=false","spring.jpa.hibernate.ddl-auto=validate"})
class CombinedLeaveAtomicIT {
    @Autowired CombinedLeavePeriodService periods; @Autowired LeaveApplicationService lifecycle;
    @Autowired LeaveApplicationRepository applications; @Autowired LeaveBalanceRepository balances;
    @Autowired EmployeeRepository employees; @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations;
    @Autowired LeaveTypeRepository types; @Autowired HolidayRepository holidays; @Autowired PlatformTransactionManager txm;
    @Autowired LeaveWorkbenchService workbench; @Autowired LeaveReviewContextService context;
    @MockBean LeaveSanctionAuthorityResolver routes;
    @MockBean LeavePolicyService policy;
    @MockBean ShiftResolutionService shifts;
    private static final AtomicInteger SEQ=new AtomicInteger((int)(System.currentTimeMillis()%8000));
    TransactionTemplate tx; Employee employee,officer,next; LeaveType cl,rh; Holiday holiday;
    @BeforeEach void setup(){
        tx=new TransactionTemplate(txm);int seq=SEQ.incrementAndGet();
        tx.executeWithoutResult(status->{
            var department=departments.save(new Department("COMB"+seq,"Combined fixture "+seq));
            var designation=designations.save(new Designation("Combined fixture officer "+seq));
            employee=employee("A",seq,department,designation);officer=employee("B",seq,department,designation);next=employee("C",seq,department,designation);
            cl=types.findByCode("CL").orElseGet(()->types.save(new LeaveType("CL","Casual Leave",BigDecimal.valueOf(8),false,true)));
            rh=types.findByCode("RH").orElseGet(()->types.save(new LeaveType("RH","Restricted Holiday",BigDecimal.valueOf(2),false,true)));
            balances.save(new LeaveBalance(employee,cl,2026,BigDecimal.valueOf(2)));balances.save(new LeaveBalance(employee,rh,2026,BigDecimal.ONE));
            holiday=holidays.save(new Holiday(LocalDate.of(2026,11,9),"Combined RH fixture "+seq,HolidayType.RESTRICTED));
        });
        when(shifts.resolveShiftForEmployee(anyLong(),any())).thenAnswer(inv->{LocalDate date=inv.getArgument(1);return new ShiftResolutionService.ShiftDetails(date.getDayOfWeek()==DayOfWeek.SATURDAY||date.getDayOfWeek()==DayOfWeek.SUNDAY,null);});
        when(policy.evaluate(any(),any(),any(),any(),any(),any(),any(),any(),anyBoolean(),any())).thenReturn(LeavePolicyService.Outcome.none());
        when(routes.snapshot(any(LeaveApplication.class))).thenAnswer(inv->{var resolution=mock(LeaveSanctionAuthorityResolver.Resolution.class);when(resolution.route()).thenReturn(List.of(new LeaveSanctionAuthorityResolver.RouteNode(officer,null,"SANCTIONING_AUTHORITY")));return resolution;});
        when(routes.isFinalLeaveAuthority(anyLong(),anyLong())).thenReturn(true);
        when(routes.nextLeaveAssignee(anyLong(),anyLong())).thenReturn(next);
    }
    Employee employee(String suffix,int seq,Department d,Designation g){var e=new Employee("COMB"+suffix+seq,"Fixture",suffix,"combined"+suffix+seq+"@example.com",LocalDate.of(2020,1,1),d,g);e.setCpfAcNo("COMB"+suffix+seq);e.setPanNumber("TSTA"+suffix+String.format("%04d",seq)+"Z");return employees.save(e);}
    CombinedLeavePeriodRequest request(){return new CombinedLeavePeriodRequest(LocalDate.of(2026,11,6),LocalDate.of(2026,11,10),holiday.getId(),"Combined fixture",false,null,null,null,null);}
    BigDecimal available(LeaveType type){return tx.execute(s->balances.findByEmployeeIdAndLeaveTypeIdAndYear(employee.getId(),type.getId(),2026).orElseThrow().getAvailableDays());}
    List<LeaveApplicationStatus> statuses(UUID group){return tx.execute(s->applications.findByGroupApplicationIdOrderByIdAsc(group).stream().map(LeaveApplication::getStatus).toList());}
    @Test void submitsOneInboxItem_andSanctionsAllSegmentsWithSeparateBalances(){
        var response=periods.submit(request(),employee.getId());
        assertThat(available(cl)).isZero();assertThat(available(rh)).isZero();assertThat(statuses(response.groupApplicationId())).containsOnly(LeaveApplicationStatus.PENDING_APPROVAL);
        var inbox=workbench.inbox(officer.getId(),null,0,20,null,false);assertThat(inbox.getTotalElements()).isEqualTo(1);assertThat(inbox.getContent().getFirst().totalDays()).isEqualByComparingTo("3");
        lifecycle.sanction(response.id(),"Reviewed",officer.getId());assertThat(statuses(response.groupApplicationId())).containsOnly(LeaveApplicationStatus.APPROVED);
        tx.executeWithoutResult(s->{var b=balances.findByEmployeeIdAndLeaveTypeIdAndYear(employee.getId(),cl.getId(),2026).orElseThrow();assertThat(b.getUsedDays()).isEqualByComparingTo("2");assertThat(b.getReservedDays()).isZero();});
    }
    @Test void failureDuringLastSegmentSubmissionRollsBackAllRowsAndReservations(){
        doAnswer(inv->{LeaveApplication a=inv.getArgument(0);if(a.getLeaveType().getCode().equals("CL")&&a.getStartDate().equals(LocalDate.of(2026,11,10)))throw new IllegalStateException("Injected final-leg failure");return null;}).when(policy).assertRoutable(any());
        assertThatThrownBy(()->periods.submit(request(),employee.getId())).hasMessageContaining("final-leg failure");
        assertThat(applications.findByEmployeeId(employee.getId())).isEmpty();assertThat(available(cl)).isEqualByComparingTo("2");assertThat(available(rh)).isEqualByComparingTo("1");
    }
    @Test void failureDuringLastSanctionRollsBackEarlierSegmentDebitsAndStatuses(){
        var response=periods.submit(request(),employee.getId());
        doAnswer(inv->{LeaveApplication a=inv.getArgument(0);if(a.getLeaveType().getCode().equals("CL")&&a.getStartDate().equals(LocalDate.of(2026,11,10)))throw new IllegalStateException("Injected sanction failure");return null;}).when(policy).assertSanctionable(any());
        assertThatThrownBy(()->lifecycle.sanction(response.id(),"Reviewed",officer.getId())).hasMessageContaining("sanction failure");
        assertThat(statuses(response.groupApplicationId())).containsOnly(LeaveApplicationStatus.PENDING_APPROVAL);
        tx.executeWithoutResult(s->{var b=balances.findByEmployeeIdAndLeaveTypeIdAndYear(employee.getId(),cl.getId(),2026).orElseThrow();assertThat(b.getUsedDays()).isZero();assertThat(b.getReservedDays()).isEqualByComparingTo("2");});
    }
    @Test void rejectionFromAnyLegReleasesBothBalances_andCannotRepeat(){
        var response=periods.submit(request(),employee.getId());Long child=applications.findByGroupApplicationIdOrderByIdAsc(response.groupApplicationId()).getLast().getId();
        lifecycle.rejectWithRemarks(child,"Not approved",officer.getId());assertThat(statuses(response.groupApplicationId())).containsOnly(LeaveApplicationStatus.REJECTED);
        assertThat(available(cl)).isEqualByComparingTo("2");assertThat(available(rh)).isEqualByComparingTo("1");
        assertThatThrownBy(()->lifecycle.rejectWithRemarks(response.id(),"Again",officer.getId())).isInstanceOf(RuntimeException.class);
    }
    @Test void forwardingMovesEverySegment_thenWithdrawalReleasesAllReservations(){
        var response=periods.submit(request(),employee.getId());lifecycle.forward(response.id(),null,"Recommended",officer.getId());
        tx.executeWithoutResult(s->assertThat(applications.findByGroupApplicationIdOrderByIdAsc(response.groupApplicationId())).allMatch(a->a.getCurrentAssignedTo().getId().equals(next.getId())));
        lifecycle.cancel(response.id());assertThat(statuses(response.groupApplicationId())).containsOnly(LeaveApplicationStatus.CANCELLED);
        assertThat(available(cl)).isEqualByComparingTo("2");assertThat(available(rh)).isEqualByComparingTo("1");
    }
    @Test void failedForwardRollsBackEveryDeskChange(){
        var response=periods.submit(request(),employee.getId());
        var ids=applications.findByGroupApplicationIdOrderByIdAsc(response.groupApplicationId()).stream().map(LeaveApplication::getId).toList();
        when(routes.nextLeaveAssignee(ids.getLast(),officer.getId())).thenThrow(new IllegalStateException("Injected route failure"));
        assertThatThrownBy(()->lifecycle.forward(response.id(),null,"Recommended",officer.getId())).hasMessageContaining("route failure");
        tx.executeWithoutResult(s->assertThat(applications.findByGroupApplicationIdOrderByIdAsc(response.groupApplicationId())).allMatch(a->a.getCurrentAssignedTo().getId().equals(officer.getId())));
    }
    @Test void accountProjectionIncludesBothClSegmentsAndRhOnce(){
        var response=periods.submit(request(),employee.getId());
        var view=context.get(response.id(),null);
        assertThat(view.balances().stream().filter(b->b.leaveType().equals("CL")).findFirst().orElseThrow().appliedNow()).isEqualByComparingTo("2");
        assertThat(view.balances().stream().filter(b->b.leaveType().equals("RH")).findFirst().orElseThrow().appliedNow()).isEqualByComparingTo("1");
    }}

