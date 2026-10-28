package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.EmployeeMovementRecordRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EffectivePostingResolverTest {
 @Mock EmployeeMovementRecordRepository movements;
 @InjectMocks EffectivePostingResolver resolver;

 @Test void resolvesPostingBeforeFirstDailyAttendanceFromTheFutureJoiningRecordSourceOffice() {
  Employee employee=mock(Employee.class); when(employee.getId()).thenReturn(2803L);
  RegionalOffice oldOffice=mock(RegionalOffice.class); when(oldOffice.getId()).thenReturn(7L);
  DepartmentalPurchaseCentre oldDpc=mock(DepartmentalPurchaseCentre.class); when(oldDpc.getId()).thenReturn(70L);
  RegionalOffice newOffice=mock(RegionalOffice.class); when(newOffice.getId()).thenReturn(9L);
  EmployeeMovementRecord movement=mock(EmployeeMovementRecord.class);
  when(movement.getJoiningDate()).thenReturn(LocalDate.of(2026,10,15)); when(movement.getFromOffice()).thenReturn(oldOffice); when(movement.getFromDpc()).thenReturn(oldDpc); when(movement.getToOffice()).thenReturn(newOffice);
  when(movements.findByEmployeeIdAndMovementStatusAndJoiningStatusOrderByJoiningDateAsc(2803L,MovementStatus.JOINED,JoiningStatus.ACCEPTED)).thenReturn(List.of(movement));

  EffectivePostingResolver.Posting posting=resolver.resolve(employee,LocalDate.of(2026,10,1));
  assertEquals(7L,posting.regionalOfficeId()); assertEquals(70L,posting.dpcId());
 }

 @Test void resolvesPostingAfterJoiningToTheAcceptedDestination() {
  Employee employee=mock(Employee.class); when(employee.getId()).thenReturn(2803L);
  RegionalOffice newOffice=mock(RegionalOffice.class); when(newOffice.getId()).thenReturn(9L);
  DepartmentalPurchaseCentre newDpc=mock(DepartmentalPurchaseCentre.class); when(newDpc.getId()).thenReturn(90L);
  EmployeeMovementRecord movement=mock(EmployeeMovementRecord.class);
  when(movement.getJoiningDate()).thenReturn(LocalDate.of(2026,10,15)); when(movement.getToOffice()).thenReturn(newOffice); when(movement.getToDpc()).thenReturn(newDpc);
  when(movements.findByEmployeeIdAndMovementStatusAndJoiningStatusOrderByJoiningDateAsc(2803L,MovementStatus.JOINED,JoiningStatus.ACCEPTED)).thenReturn(List.of(movement));

  EffectivePostingResolver.Posting posting=resolver.resolve(employee,LocalDate.of(2026,10,16));
  assertEquals(9L,posting.regionalOfficeId()); assertEquals(90L,posting.dpcId());
 }
}
