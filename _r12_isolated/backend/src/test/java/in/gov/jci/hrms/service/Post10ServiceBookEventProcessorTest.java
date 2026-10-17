package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMovementEvent;
import in.gov.jci.hrms.entity.PostMovementEventConsumption;
import in.gov.jci.hrms.entity.PostMovementRequest;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMovementEventConsumptionRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Post10ServiceBookEventProcessorTest {

    private final PostMovementEventRepository events = mock(PostMovementEventRepository.class);
    private final PostMovementEventConsumptionRepository consumptions = mock(PostMovementEventConsumptionRepository.class);
    private final EmployeeRepository employeeRepository = mock(EmployeeRepository.class);
    private final EmployeeServiceBookRepository serviceBookRepository = mock(EmployeeServiceBookRepository.class);
    private final PostMasterRepository postMasterRepository = mock(PostMasterRepository.class);

    private final Post10ServiceBookEventProcessor processor =
            new Post10ServiceBookEventProcessor(events, consumptions, employeeRepository, serviceBookRepository,
                    postMasterRepository);

    // ---------------------------------------------------------------- helpers

    private PostMovementEvent effectiveEvent(PostMovementType movementType, Long sourcePostId, Long destPostId) {
        PostMovementRequest req = mock(PostMovementRequest.class);
        when(req.getMovementType()).thenReturn(movementType);
        when(req.getOrderReference()).thenReturn("ORD-2026-001");
        when(req.getOrderDate()).thenReturn(LocalDate.of(2026, 1, 1));

        PostMovementEvent event = mock(PostMovementEvent.class);
        when(event.getId()).thenReturn(77L);
        when(event.getEventType()).thenReturn("EFFECTIVE");
        when(event.getEmployeeId()).thenReturn(5L);
        when(event.getEffectiveDate()).thenReturn(LocalDate.of(2026, 3, 1));
        when(event.getRequest()).thenReturn(req);
        when(event.getSourcePostId()).thenReturn(sourcePostId);
        when(event.getDestPostId()).thenReturn(destPostId);
        return event;
    }

    // Creates a PostMaster mock with department/designation/regionalOffice pre-stubbed.
    // All mock objects are created BEFORE any when() calls to avoid UnfinishedStubbingException.
    private PostMaster post(Long id, String code, String businessCode, String title) {
        PostMaster pm = mock(PostMaster.class);
        Department dept = mock(Department.class);
        Designation desig = mock(Designation.class);
        RegionalOffice ro = mock(RegionalOffice.class);
        when(pm.getId()).thenReturn(id);
        when(pm.getPostCode()).thenReturn(code);
        when(pm.getBusinessPostCode()).thenReturn(businessCode);
        when(pm.getTitle()).thenReturn(title);
        when(pm.getDepartment()).thenReturn(dept);
        when(pm.getDesignation()).thenReturn(desig);
        when(pm.getRegionalOffice()).thenReturn(ro);
        return pm;
    }

    // Must be called BEFORE when(employeeRepository.findById(...)) to avoid UnfinishedStubbingException:
    // employee() itself calls when() internally, which is unsafe inside a thenReturn() argument.
    private Employee employee() {
        Employee e = mock(Employee.class);
        when(e.getId()).thenReturn(5L);
        return e;
    }

    private void stubFreshConsumption() {
        when(consumptions.findByMovementEvent_IdAndConsumerCode(77L, Post10ServiceBookEventProcessor.CONSUMER_CODE))
                .thenReturn(Optional.empty());
        when(consumptions.save(any())).thenAnswer(i -> i.getArgument(0));
        when(consumptions.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
    }

    // ---------------------------------------------------------------- tests

    @Test
    void joiningPosting_writesSbEntryWithDestinationPost() {
        PostMaster dest = post(200L, "PC-1", "HO-IT-E3-0001", "IT Manager");
        PostMovementEvent event = effectiveEvent(PostMovementType.JOINING_POSTING, null, 200L);
        stubFreshConsumption();
        when(events.findById(77L)).thenReturn(Optional.of(event));
        when(postMasterRepository.findByIdWithAssociations(200L)).thenReturn(Optional.of(dest));
        Employee emp = employee();
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(emp));
        when(serviceBookRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        PostMovementEventConsumption result = processor.process(77L);

        assertThat(result.getStatus()).isEqualTo("PROCESSED");
        ArgumentCaptor<EmployeeServiceBook> sbCaptor = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBookRepository).save(sbCaptor.capture());
        EmployeeServiceBook entry = sbCaptor.getValue();
        assertThat(entry.getEventType()).isEqualTo("POST_APPOINTMENT");
        assertThat(entry.getEventDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(entry.getOrderNumber()).isEqualTo("ORD-2026-001");
        assertThat(entry.getEventDescription()).contains("HO-IT-E3-0001");
        assertThat(entry.getEventDescription()).contains("IT Manager");
        assertThat(entry.isMigrated()).isFalse();
    }

    @Test
    void release_writesSbEntryWithSourcePost() {
        PostMaster source = post(100L, "PC-SRC", "HO-FIN-E2-0005", "Finance Officer");
        PostMovementEvent event = effectiveEvent(PostMovementType.RELEASE, 100L, null);
        stubFreshConsumption();
        when(events.findById(77L)).thenReturn(Optional.of(event));
        when(postMasterRepository.findByIdWithAssociations(100L)).thenReturn(Optional.of(source));
        Employee emp = employee();
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(emp));
        when(serviceBookRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        processor.process(77L);

        ArgumentCaptor<EmployeeServiceBook> cap = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBookRepository).save(cap.capture());
        assertThat(cap.getValue().getEventType()).isEqualTo("POST_RELEASE");
        assertThat(cap.getValue().getEventDescription()).contains("HO-FIN-E2-0005");
    }

    @Test
    void transfer_writesSbEntryWithDestinationPost() {
        PostMaster dest = post(201L, "PC-2", null, "Transfer Post");
        PostMovementEvent event = effectiveEvent(PostMovementType.TRANSFER, 101L, 201L);
        stubFreshConsumption();
        when(events.findById(77L)).thenReturn(Optional.of(event));
        when(postMasterRepository.findByIdWithAssociations(201L)).thenReturn(Optional.of(dest));
        Employee emp = employee();
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(emp));
        when(serviceBookRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        processor.process(77L);

        ArgumentCaptor<EmployeeServiceBook> cap = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBookRepository).save(cap.capture());
        assertThat(cap.getValue().getEventType()).isEqualTo("POST_TRANSFER");
        // Falls back to internal post code when businessPostCode is null
        assertThat(cap.getValue().getEventDescription()).contains("PC-2");
    }

    @Test
    void promotion_writesPostPromotionEntry() {
        PostMaster dest = post(202L, "PC-3", "HO-HR-E4-0002", "Sr HR Manager");
        PostMovementEvent event = effectiveEvent(PostMovementType.PROMOTION, 102L, 202L);
        stubFreshConsumption();
        when(events.findById(77L)).thenReturn(Optional.of(event));
        when(postMasterRepository.findByIdWithAssociations(202L)).thenReturn(Optional.of(dest));
        Employee emp = employee();
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(emp));
        when(serviceBookRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        processor.process(77L);

        ArgumentCaptor<EmployeeServiceBook> cap = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBookRepository).save(cap.capture());
        assertThat(cap.getValue().getEventType()).isEqualTo("POST_PROMOTION");
    }

    @Test
    void additionalCharge_writesPostAdditionalChargeEntry() {
        PostMaster dest = post(203L, "PC-4", "HO-IT-E3-0003", "Additional Post");
        PostMovementEvent event = effectiveEvent(PostMovementType.ADDITIONAL_CHARGE, null, 203L);
        stubFreshConsumption();
        when(events.findById(77L)).thenReturn(Optional.of(event));
        when(postMasterRepository.findByIdWithAssociations(203L)).thenReturn(Optional.of(dest));
        Employee emp = employee();
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(emp));
        when(serviceBookRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        processor.process(77L);

        ArgumentCaptor<EmployeeServiceBook> cap = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBookRepository).save(cap.capture());
        assertThat(cap.getValue().getEventType()).isEqualTo("POST_ADDITIONAL_CHARGE");
    }

    @Test
    void idempotentReplay_doesNotWriteSecondEntry() {
        PostMovementEvent event = effectiveEvent(PostMovementType.JOINING_POSTING, null, 204L);
        PostMovementEventConsumption alreadyDone = new PostMovementEventConsumption(event, Post10ServiceBookEventProcessor.CONSUMER_CODE);
        alreadyDone.markProcessed();
        when(events.findById(77L)).thenReturn(Optional.of(event));
        when(consumptions.findByMovementEvent_IdAndConsumerCode(77L, Post10ServiceBookEventProcessor.CONSUMER_CODE))
                .thenReturn(Optional.of(alreadyDone));

        PostMovementEventConsumption result = processor.process(77L);

        assertThat(result).isSameAs(alreadyDone);
        verify(serviceBookRepository, never()).save(any());
    }

    @Test
    void nonEffectiveEvent_isRejected() {
        PostMovementEvent event = mock(PostMovementEvent.class);
        when(event.getEventType()).thenReturn("APPROVED");
        when(events.findById(77L)).thenReturn(Optional.of(event));

        assertThatThrownBy(() -> processor.process(77L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("EFFECTIVE");
    }

    @Test
    void noRelevantPost_writesEntryWithNullPostFields() {
        // ADDITIONAL_CHARGE with null destPostId (degenerate: processor is defensive)
        PostMovementRequest req = mock(PostMovementRequest.class);
        when(req.getMovementType()).thenReturn(PostMovementType.ADDITIONAL_CHARGE);
        when(req.getOrderReference()).thenReturn(null);
        when(req.getOrderDate()).thenReturn(null);

        PostMovementEvent event = mock(PostMovementEvent.class);
        when(event.getId()).thenReturn(99L);
        when(event.getEventType()).thenReturn("EFFECTIVE");
        when(event.getEmployeeId()).thenReturn(5L);
        when(event.getEffectiveDate()).thenReturn(LocalDate.of(2026, 4, 1));
        when(event.getRequest()).thenReturn(req);
        when(event.getSourcePostId()).thenReturn(null);
        when(event.getDestPostId()).thenReturn(null);

        when(events.findById(99L)).thenReturn(Optional.of(event));
        when(consumptions.findByMovementEvent_IdAndConsumerCode(99L, Post10ServiceBookEventProcessor.CONSUMER_CODE))
                .thenReturn(Optional.empty());
        when(consumptions.save(any())).thenAnswer(i -> i.getArgument(0));
        when(consumptions.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        Employee emp = employee();
        when(employeeRepository.findById(5L)).thenReturn(Optional.of(emp));
        when(serviceBookRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        PostMovementEventConsumption result = processor.process(99L);

        assertThat(result.getStatus()).isEqualTo("PROCESSED");
        ArgumentCaptor<EmployeeServiceBook> cap = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBookRepository).save(cap.capture());
        assertThat(cap.getValue().getDepartment()).isNull();
        assertThat(cap.getValue().getEventDescription()).isNull();
    }
}
