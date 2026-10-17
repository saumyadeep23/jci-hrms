package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EsbEventLedger;
import in.gov.jci.hrms.entity.EsbMaster;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EsbEventLedgerRepository;
import in.gov.jci.hrms.repository.EsbMasterRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EsbViewServiceTest {
 @Test void permitsSelfButBlocksAnotherEmployeeWithoutPersonnelRole(){var employees=mock(EmployeeRepository.class);var masters=mock(EsbMasterRepository.class);var ledger=mock(EsbEventLedgerRepository.class);var employee=mock(Employee.class);when(employees.findById(8L)).thenReturn(Optional.of(employee));when(masters.findByEmployeeIdAndActiveTrue(8L)).thenReturn(Optional.empty());var service=new EsbViewService(employees,masters,ledger);assertThatCode(()->service.getEmployeeServiceBook(8L,"8",Set.of())).doesNotThrowAnyException();assertThatThrownBy(()->service.getEmployeeServiceBook(8L,"9",Set.of())).isInstanceOf(AccessDeniedException.class);}
 @Test void resolvesEmployeeCodeForPersonnelViewerAndFormatsDateAndIstTimestamp(){var employees=mock(EmployeeRepository.class);var masters=mock(EsbMasterRepository.class);var ledger=mock(EsbEventLedgerRepository.class);var employee=mock(Employee.class);var master=mock(EsbMaster.class);var event=mock(EsbEventLedger.class);when(employee.getId()).thenReturn(8L);when(employee.getEmployeeCode()).thenReturn("E-008");when(employee.getFullName()).thenReturn("Asha Rao");when(employee.getDateOfBirth()).thenReturn(LocalDate.of(1990,1,2));when(employee.getDateOfJoining()).thenReturn(LocalDate.of(2019,7,3));when(employees.findByEmployeeCode("E-008")).thenReturn(Optional.of(employee));when(employees.findById(8L)).thenReturn(Optional.of(employee));when(masters.findByEmployeeIdAndActiveTrue(8L)).thenReturn(Optional.of(master));when(master.getId()).thenReturn(91L);when(master.getServiceBookNumber()).thenReturn("1001/2019");when(event.getId()).thenReturn(3L);when(event.getEventType()).thenReturn("PROMOTION");when(event.getEventRank()).thenReturn(3);when(event.getEffectiveDate()).thenReturn(LocalDate.of(2020,2,3));when(event.getCreatedAt()).thenReturn(Instant.parse("2020-02-03T06:30:00Z"));when(event.getEventSnapshot()).thenReturn(Map.of());when(ledger.findByEsbMasterIdAndPartNumberOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(eq(91L),anyString())).thenAnswer(i->"III".equals(i.getArgument(1))?List.of(event):List.of());var service=new EsbViewService(employees,masters,ledger);var book=service.getEmployeeServiceBookByCode("E-008","99",Set.of("HR_PERS_VIEW"));assertThat(book.employeeCode()).isEqualTo("E-008");assertThat(book.partI().dateOfJoining()).isEqualTo("03-07-2019");assertThat(book.partIII().events().getFirst().effectiveDate()).isEqualTo("03-02-2020");assertThat(book.partIII().events().getFirst().createdAtIst()).isEqualTo("03-02-2020 12:00:00");}
}
