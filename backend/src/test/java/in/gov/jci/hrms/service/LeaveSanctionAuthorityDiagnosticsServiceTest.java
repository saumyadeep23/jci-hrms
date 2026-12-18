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
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;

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

    @Test void configurationGapThroughTransactionalProxy_doesNotRollbackBulkResults() throws Exception {
        Employee a=employee(1,"1001"), b=employee(2,"1002"), c=employee(3,"1003");
        when(incumbencies.findActiveEmployeesWithEffectiveAssignment(AssignmentType.SUBSTANTIVE,date))
                .thenReturn(List.of(a,b,c));
        for (long id=1; id<=3; id++) {
            when(rbac.hasPermissionInScope(authentication,"LEAVE_AUTHORITY_RULE_VIEW",id)).thenReturn(true);
        }
        // A real Spring transaction interceptor is essential: a plain mocked resolver hides
        // the rollback-only flag that caused the production 500.
        LeaveSanctionAuthorityResolver target=spy(new LeaveSanctionAuthorityResolver(
                null,null,null,null,null,null,null,null));
        doReturn(preview("1001")).when(target).preview(1L,date);
        doThrow(new LeaveRouteConfigurationException("SANCTION_POLICY_NOT_CONFIGURED",
                "No matching rule.","SANCTION_RULE")).when(target).preview(2L,date);
        doReturn(preview("1003")).when(target).preview(3L,date);

        DataSource source=mock(DataSource.class);
        Connection connection=mock(Connection.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        var manager=new DataSourceTransactionManager(source);
        var factory=new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(manager,new AnnotationTransactionAttributeSource()));
        var proxied=(LeaveSanctionAuthorityResolver)factory.getProxy();
        var diagnostics=new LeaveSanctionAuthorityDiagnosticsService(incumbencies,proxied,rbac);
        var transaction=new TransactionTemplate(manager);
        transaction.setReadOnly(true);

        var result=transaction.execute(status -> diagnostics.validateActiveEmployees(authentication,date));

        assertThat(result.totalChecked()).isEqualTo(3);
        assertThat(result.resolvedCount()).isEqualTo(2);
        assertThat(result.unresolvedCount()).isEqualTo(1);
        assertThat(result.unresolved().get(0).employeeCode()).isEqualTo("1002");
        verify(connection).commit();
        verify(connection,never()).rollback();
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
