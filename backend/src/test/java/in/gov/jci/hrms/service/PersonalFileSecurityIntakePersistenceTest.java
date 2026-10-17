package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.PersonalFileSecurityIntakeRepository;
import jakarta.persistence.EntityManager;
import java.lang.reflect.Method;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.*;

/** V137 intake evidence is metadata-only and uses the consumed acknowledgement UUID as its correlation. */
class PersonalFileSecurityIntakePersistenceTest {
    private final PersonalFileSecurityIntakeRepository repository=mock(PersonalFileSecurityIntakeRepository.class);
    private final EntityManager entities=mock(EntityManager.class);
    private final PersonalFileSecurityIntakeService service=new PersonalFileSecurityIntakeService(repository,entities);
    private final UUID acknowledgement=UUID.fromString("00000000-0000-0000-0000-000000000811");

    private void references() {
        when(entities.getReference(eq(Employee.class), anyLong())).thenAnswer(i -> mock(Employee.class));
        when(entities.getReference(eq(DocumentType.class), anyLong())).thenAnswer(i -> mock(DocumentType.class));
        when(entities.getReference(eq(EmployeeDocument.class), anyLong())).thenAnswer(i -> mock(EmployeeDocument.class));
    }

    @Test void refusalPersistsSafeTerminalEvidenceInANewTransaction() throws Exception {
        references();
        SecurityAdmissionResult result=new SecurityAdmissionResult(SecurityAdmissionOutcome.REJECTED_SECURITY,null,null,null,
            "SCANNER_TIMEOUT",null,"scanner","engine-7");
        service.recordRefusal(acknowledgement,101L,202L,303L,404L,SecurityAdmissionSource.REPLACEMENT,result);

        ArgumentCaptor<PersonalFileSecurityIntake> saved=ArgumentCaptor.forClass(PersonalFileSecurityIntake.class);
        verify(repository).save(saved.capture());
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"correlationId")).isEqualTo(acknowledgement);
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"state")).isEqualTo("REJECTED_SECURITY");
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"reasonCode")).isEqualTo("SCANNER_TIMEOUT");
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"scanProvider")).isEqualTo("scanner");
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"scanEngineVersion")).isEqualTo("engine-7");
        Method method=PersonalFileSecurityIntakeService.class.getMethod("recordRefusal",UUID.class,Long.class,Long.class,Long.class,Long.class,SecurityAdmissionSource.class,SecurityAdmissionResult.class);
        assertThat(method.getAnnotation(Transactional.class).propagation()).isEqualTo(Propagation.REQUIRES_NEW);
    }

    @Test void admissionLinksTheAuthoritativeDocumentInTheCallerTransaction() {
        references();
        SecurityAdmissionResult result=new SecurityAdmissionResult(SecurityAdmissionOutcome.ADMITTED,"safe".getBytes(),"application/pdf","safe.pdf",null,"MASK-2","scanner","engine-7");
        service.recordAdmission(acknowledgement,101L,202L,null,404L,SecurityAdmissionSource.INITIAL,505L,result);

        ArgumentCaptor<PersonalFileSecurityIntake> saved=ArgumentCaptor.forClass(PersonalFileSecurityIntake.class);
        verify(repository).save(saved.capture());
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"correlationId")).isEqualTo(acknowledgement);
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"state")).isEqualTo("ADMITTED");
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"redactionPolicyVersion")).isEqualTo("MASK-2");
        assertThat(ReflectionTestUtils.getField(saved.getValue(),"admittedDocument")).isNotNull();
    }
}
