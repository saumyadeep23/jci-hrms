package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EsbMaster;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EsbMasterRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EsbServiceBookIdentityServiceTest {
    @Test void allocationPersistsSequentialCollisionFreeNumbersReturnedByTheDatabaseFunction() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EmployeeRepository employees = mock(EmployeeRepository.class);
        EsbMasterRepository masters = mock(EsbMasterRepository.class);
        EsbServiceBookIdentityService service = new EsbServiceBookIdentityService(jdbc, employees, masters);
        when(masters.existsByEmployeeIdAndActiveTrue(anyLong())).thenReturn(false);
        // The entity need not be populated: identity allocation only needs its FK, which JPA resolves on persist.
        when(employees.findById(anyLong())).thenReturn(Optional.of(mock(Employee.class)));
        when(jdbc.queryForObject(eq("select generate_next_esb_number(?)"), eq(String.class), anyInt()))
                .thenReturn("1001/2019", "1002/2019");

        assertThat(service.allocateServiceBookNumber(41L, 2019, "HR_MAKER_PERS")).isEqualTo("1001/2019");
        assertThat(service.allocateServiceBookNumber(42L, 2019, "HR_MAKER_PERS")).isEqualTo("1002/2019");

        var saved = ArgumentCaptor.forClass(EsbMaster.class);
        verify(masters, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(EsbMaster::getServiceBookNumber)
                .containsExactly("1001/2019", "1002/2019").doesNotHaveDuplicates();
        assertThat(saved.getAllValues()).extracting(EsbMaster::getNumericSequence).containsExactly(1001L, 1002L);
    }
}
