package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class ExternalOfficerChargeEligibilityTest {
    @Test void historicalChargeUsesTenureLedgerButDoesNotRestoreCurrentAuthority() {
        var today=ExternalOfficerService.today(); var on=today.minusDays(10);
        Employee e=new Employee("EXT-0001","Officer","Name","officer@parent.gov.in",on,new Department("VIG","Vigilance"),new Designation("CVO"));
        e.configureExternalOfficer("Parent","Director","ORDER","order.pdf",on.minusDays(1),today.minusDays(1),"E9",null,"HR");
        e.endExternalCharge(today.minusDays(1),null);
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),any(),eq(on),eq(on))).thenReturn(true);
        var eligibility=new ExternalOfficerChargeEligibility(jdbc);
        assertThat(eligibility.eligible(e,on)).isTrue(); assertThat(eligibility.eligible(e,today)).isFalse();
        verify(jdbc,times(1)).queryForObject(anyString(),eq(Boolean.class),any(),eq(on),eq(on));
    }
    @Test void internalEmployeesDoNotRequireExternalLedgerQueries() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        Employee e=new Employee("2800","Officer","Name","officer@jcimail.in",LocalDate.now(),new Department("IT","IT"),new Designation("Manager"));
        assertThat(new ExternalOfficerChargeEligibility(jdbc).eligible(e,ExternalOfficerService.today())).isTrue(); verifyNoInteractions(jdbc);
    }
}
