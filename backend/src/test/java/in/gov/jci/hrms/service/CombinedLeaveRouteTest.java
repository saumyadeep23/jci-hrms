package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class CombinedLeaveRouteTest {
    @Test void combinedSegmentsRequireIdenticalNonEmptyRoutes(){
        var steps=mock(LeaveApplicationRouteStepRepository.class);
        var resolver=new LeaveSanctionAuthorityResolver(mock(EmployeeRepository.class),mock(PostIncumbencyRepository.class),mock(EmployeeFunctionalRoleAssignmentRepository.class),mock(FunctionalRoleMasterRepository.class),mock(LeaveAuthorityPostAssignmentRepository.class),mock(LeaveSanctionRuleRepository.class),steps,mock(PostAuthorityResolver.class));
        var a=mock(LeaveApplication.class);var b=mock(LeaveApplication.class);when(a.getId()).thenReturn(1L);when(b.getId()).thenReturn(2L);
        var officer=mock(Employee.class);when(officer.getId()).thenReturn(8L);var other=mock(Employee.class);when(other.getId()).thenReturn(9L);
        var rule=mock(LeaveSanctionRule.class);
        var first=new LeaveApplicationRouteStep(a,null,1,officer,null,null,"SANCTIONING_AUTHORITY",rule);
        var same=new LeaveApplicationRouteStep(b,null,1,officer,null,null,"SANCTIONING_AUTHORITY",rule);
        when(steps.findByLeaveApplicationIdOrderBySequenceNo(1L)).thenReturn(List.of(first));when(steps.findByLeaveApplicationIdOrderBySequenceNo(2L)).thenReturn(List.of(same));
        assertThatCode(()->resolver.assertCommonRoute(List.of(a,b))).doesNotThrowAnyException();
        var different=new LeaveApplicationRouteStep(b,null,1,other,null,null,"SANCTIONING_AUTHORITY",rule);
        when(steps.findByLeaveApplicationIdOrderBySequenceNo(2L)).thenReturn(List.of(different));
        assertThatThrownBy(()->resolver.assertCommonRoute(List.of(a,b))).hasMessageContaining("one common authority route");
    }
}

