package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveSanctionRoutePreview;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.LeaveRouteConfigurationException;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LeaveSanctionAuthorityDiagnosticsServiceTest {
    @Mock PostIncumbencyRepository incumbencies;
    @Mock LeaveSanctionAuthorityResolver resolver;
    @Mock RbacSecurity rbac;
    @Mock Authentication authentication;
    LocalDate date=LocalDate.of(2026,9,19);

    @Test void mixedResolvedAndControlledUnresolved_continueAndReturnCounts(){
        Employee a=employee(1,"1001"),b=employee(2,"1002");
        when(incumbencies.findActiveEmployeesWithEffectiveAssignment(AssignmentType.SUBSTANTIVE,date)).thenReturn(List.of(a,b));
        when(rbac.hasPermissionInScope(authentication,"LEAVE_AUTHORITY_RULE_VIEW",1L)).thenReturn(true);
        when(rbac.hasPermissionInScope(authentication,"LEAVE_AUTHORITY_RULE_VIEW",2L)).thenReturn(true);
        when(resolver.preview(1L,date)).thenReturn(preview("1001"));
        when(resolver.preview(2L,date)).thenThrow(new LeaveRouteConfigurationException(
                "NO_SANCTIONED_POST","Employee has no sanctioned post.","SANCTIONED_POST"));
        var result=new LeaveSanctionAuthorityDiagnosticsService(incumbencies,resolver,rbac)
                .validateActiveEmployees(authentication,date);
        assertThat(result.totalChecked()).isEqualTo(2);
        assertThat(result.resolvedCount()).isEqualTo(1);
        assertThat(result.unresolvedCount()).isEqualTo(1);
        assertThat(result.unresolved().get(0).reasonCode()).isEqualTo("NO_SANCTIONED_POST");
    }

    @Test void outOfScopeEmployee_isNotLeaked(){
        Employee employee=employee(1,"1001");when(incumbencies.findActiveEmployeesWithEffectiveAssignment(AssignmentType.SUBSTANTIVE,date)).thenReturn(List.of(employee));
        when(rbac.hasPermissionInScope(authentication,"LEAVE_AUTHORITY_RULE_VIEW",1L)).thenReturn(false);
        var result=new LeaveSanctionAuthorityDiagnosticsService(incumbencies,resolver,rbac)
                .validateActiveEmployees(authentication,date);
        assertThat(result.totalChecked()).isZero();verifyNoInteractions(resolver);
    }

    @Test void unexpectedProgrammingFailure_isNotSwallowed(){
        Employee employee=employee(1,"1001");when(incumbencies.findActiveEmployeesWithEffectiveAssignment(AssignmentType.SUBSTANTIVE,date)).thenReturn(List.of(employee));
        when(rbac.hasPermissionInScope(authentication,"LEAVE_AUTHORITY_RULE_VIEW",1L)).thenReturn(true);
        when(resolver.preview(1L,date)).thenThrow(new IllegalStateException("bug"));
        assertThatThrownBy(()->new LeaveSanctionAuthorityDiagnosticsService(incumbencies,resolver,rbac)
                .validateActiveEmployees(authentication,date)).isInstanceOf(IllegalStateException.class);
    }

    private Employee employee(long id,String code){
        Department d=new Department("D","Department");Designation designation=new Designation("Designation");
        Employee e=new Employee(code,"A","B",code+"@test",LocalDate.of(2020,1,1),d,designation);
        ReflectionTestUtils.setField(e,"id",id);return e;
    }
    private LeaveSanctionRoutePreview preview(String code){return new LeaveSanctionRoutePreview(1L,code,"Employee",
            "Head Office","01","POST-1","Designation","E3",7,"Department",List.of(),1L,"RULE",1,date,null,
            "CIRCULAR","Managing Director","3000","Authority","Managing Director","POST-MD",List.of(),
            List.of(new LeaveSanctionRoutePreview.RouteStep(1,"3000","Authority","POST-MD","Managing Director","SANCTIONING_AUTHORITY")));}
}
