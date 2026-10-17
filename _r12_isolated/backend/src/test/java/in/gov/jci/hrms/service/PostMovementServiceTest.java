package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.MovementApprovalDto;
import in.gov.jci.hrms.dto.MovementSubmitDto;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMovementRequest;
import in.gov.jci.hrms.entity.PostMovementRequestStatus;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import in.gov.jci.hrms.repository.PostMovementRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostMovementServiceTest {

    @Mock private PostMovementRequestRepository requestRepository;
    @Mock private PostMovementEventRepository eventRepository;
    @Mock private PostMasterRepository postMasterRepository;
    @Mock private PostIncumbencyRepository incumbencyRepository;
    @Mock private EmployeeRepository employeeRepository;
    @Mock private Post09MovementEventProcessor post09Processor;
    @Mock private Post10ServiceBookEventProcessor post10Processor;

    private PostMovementService service;

    @BeforeEach
    void setup() {
        service = new PostMovementService(requestRepository, eventRepository,
                postMasterRepository, incumbencyRepository, employeeRepository,
                new ObjectMapper(), post09Processor, post10Processor);
    }

    // ---- helpers ----

    private Employee employee(Long id) {
        Employee e = mock(Employee.class);
        lenient().when(e.getId()).thenReturn(id);
        lenient().when(e.getEmployeeCode()).thenReturn("EMP" + String.format("%03d", id));
        lenient().when(e.getFullName()).thenReturn("Test Employee " + id);
        return e;
    }

    private PostMaster post(Long id, VacancyStatus status) {
        PostMaster pm = new PostMaster("PC-" + id, "Test Post " + id, null, null, true);
        try {
            var f = PostMaster.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(pm, id);
        } catch (Exception ex) { throw new RuntimeException(ex); }
        pm.setVacancyStatus(status);
        return pm;
    }

    private PostMovementRequest draftRequest(Long id, PostMovementType type, Employee emp,
                                               PostMaster src, PostMaster dest) {
        PostMovementRequest req = new PostMovementRequest("CR-MVT-2026-000001", type, emp, src, dest);
        try {
            var f = PostMovementRequest.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(req, id);
            var vf = PostMovementRequest.class.getDeclaredField("version");
            vf.setAccessible(true);
            vf.set(req, 0L);
        } catch (Exception ex) { throw new RuntimeException(ex); }
        return req;
    }

    // ================================================================ createDraft

    @Test
    void createDraft_joiningToVacantPost_returnsDraft() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
        when(requestRepository.findByEmployee_IdAndStatusIn(anyLong(), any())).thenReturn(List.of());
        when(requestRepository.countByRequestNumberStartingWith(anyString())).thenReturn(0L);
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.createDraft(PostMovementType.JOINING_POSTING, 1L, null, 10L, "maker");

        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.DRAFT);
        assertThat(result.movementType()).isEqualTo(PostMovementType.JOINING_POSTING);
    }

    @Test
    void createDraft_abolishedDestinationPost_throwsBusinessRule() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.ABOLISHED);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
        lenient().when(requestRepository.findByEmployee_IdAndStatusIn(anyLong(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.createDraft(PostMovementType.JOINING_POSTING, 1L, null, 10L, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void createDraft_missingEmployee_throwsNotFound() {
        when(employeeRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createDraft(PostMovementType.JOINING_POSTING, 99L, null, 10L, "maker"))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    @Test
    void createDraft_joiningWithoutDestination_throwsBusinessRule() {
        Employee emp = employee(1L);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        // validatePostRefs throws before assertNoActiveSubstantiveRequest, so use lenient
        lenient().when(requestRepository.findByEmployee_IdAndStatusIn(anyLong(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.createDraft(PostMovementType.JOINING_POSTING, 1L, null, null, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("destination post");
    }

    // ---- P7 usability correction (D2): non-substantive assignments may target an OCCUPIED or VACANT seat ----

    @Test
    void createDraft_nonSubstantiveOnOccupiedOrVacantPost_isAllowed() {
        for (PostMovementType type : List.of(PostMovementType.ACTING, PostMovementType.ADDITIONAL_CHARGE, PostMovementType.LOOK_AFTER)) {
            for (VacancyStatus status : List.of(VacancyStatus.OCCUPIED, VacancyStatus.VACANT)) {
                Employee emp = employee(1L);
                PostMaster dest = post(10L, status);
                when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
                when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
                when(requestRepository.countByRequestNumberStartingWith(anyString())).thenReturn(0L);
                when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
                when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

                var result = service.createDraft(type, 1L, null, 10L, "maker");

                assertThat(result.status()).as(type + " on " + status).isEqualTo(PostMovementRequestStatus.DRAFT);
            }
        }
    }

    @Test
    void createDraft_nonSubstantiveOnFrozenOrApprovedPendingPost_isBlocked() {
        for (PostMovementType type : List.of(PostMovementType.ACTING, PostMovementType.ADDITIONAL_CHARGE, PostMovementType.LOOK_AFTER)) {
            for (VacancyStatus status : List.of(VacancyStatus.FROZEN, VacancyStatus.APPROVED_PENDING)) {
                Employee emp = employee(1L);
                PostMaster dest = post(10L, status);
                when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
                when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));

                assertThatThrownBy(() -> service.createDraft(type, 1L, null, 10L, "maker"))
                        .as(type + " on " + status)
                        .isInstanceOf(BusinessRuleViolationException.class)
                        .hasMessageContaining(status.name());
            }
        }
    }

    @Test
    void createDraft_nonSubstantiveOnAbolishedPost_isBlocked() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.ABOLISHED);
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));

        assertThatThrownBy(() -> service.createDraft(PostMovementType.ACTING, 1L, null, 10L, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void submit_nonSubstantiveOnFrozenPost_isBlocked_evenIfDraftedBefore() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.FROZEN);
        PostMovementRequest req = draftRequest(1L, PostMovementType.ACTING, emp, null, dest);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));

        MovementSubmitDto dto = new MovementSubmitDto(
                PostMovementType.ACTING, 1L, null, 10L,
                LocalDate.now(), "ORD/2026/01", LocalDate.now().minusDays(1), "Acting", null);

        assertThatThrownBy(() -> service.submit(1L, dto, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("FROZEN");
    }

    @Test
    void submit_actingOnOccupiedPost_isAllowed() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.OCCUPIED);
        PostMovementRequest req = draftRequest(1L, PostMovementType.ACTING, emp, null, dest);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        MovementSubmitDto dto = new MovementSubmitDto(
                PostMovementType.ACTING, 1L, null, 10L,
                LocalDate.now(), "ORD/2026/01", LocalDate.now().minusDays(1), "Acting", null);

        assertThat(service.submit(1L, dto, "maker").status()).isEqualTo(PostMovementRequestStatus.SUBMITTED);
    }

    // ---- P7 usability correction: responses carry business identifiers so screens never show numeric ids ----

    @Test
    void responses_carryBusinessPostCodes_forSourceAndDestination() {
        Employee emp = employee(1L);
        PostMaster src = post(5L, VacancyStatus.OCCUPIED);
        src.setBusinessPostCode("HO-HR-E2-001");
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        dest.setBusinessPostCode("HO-IT-E3-004");
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        when(postMasterRepository.findById(5L)).thenReturn(Optional.of(src));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
        when(requestRepository.findByEmployee_IdAndStatusIn(anyLong(), any())).thenReturn(List.of());
        when(requestRepository.countByRequestNumberStartingWith(anyString())).thenReturn(0L);
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.createDraft(PostMovementType.TRANSFER, 1L, 5L, 10L, "maker");

        assertThat(result.sourceBusinessPostCode()).isEqualTo("HO-HR-E2-001");
        assertThat(result.destinationBusinessPostCode()).isEqualTo("HO-IT-E3-004");
        assertThat(result.employeeCode()).isEqualTo("EMP001");
        assertThat(result.employeeName()).isEqualTo("Test Employee 1");
    }

    @Test
    void incumbencyHistory_carriesBusinessPostCode_andTheMovementRequestNumberNotJustItsId() {
        Employee emp = employee(1L);
        PostMaster post = post(10L, VacancyStatus.OCCUPIED);
        post.setBusinessPostCode("HO-IT-E3-004");
        PostIncumbency inc = new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2024, 1, 1));
        inc.setMovementRequestId(77L);
        when(incumbencyRepository.findByPostIdOrderByStartDateDesc(10L)).thenReturn(List.of(inc));
        when(requestRepository.findById(77L)).thenReturn(Optional.of(draftRequest(77L, PostMovementType.JOINING_POSTING, emp, null, post)));

        var history = service.getIncumbencyByPost(10L);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).businessPostCode()).isEqualTo("HO-IT-E3-004");
        assertThat(history.get(0).movementRequestNumber()).isEqualTo("CR-MVT-2026-000001");
        assertThat(history.get(0).employeeName()).isEqualTo("Test Employee 1");
    }

    @Test
    void incumbencyHistory_withoutMovementRequest_hasNoRequestNumber() {
        Employee emp = employee(1L);
        PostMaster post = post(10L, VacancyStatus.OCCUPIED);
        PostIncumbency inc = new PostIncumbency(post, emp, AssignmentType.SUBSTANTIVE, LocalDate.of(2024, 1, 1));
        when(incumbencyRepository.findByPostIdOrderByStartDateDesc(10L)).thenReturn(List.of(inc));

        var history = service.getIncumbencyByPost(10L);

        assertThat(history.get(0).movementRequestNumber()).isNull();
    }

    // ================================================================ submit

    @Test
    void submit_validRequest_transitions_to_SUBMITTED() {
        Employee emp = employee(1L);
        PostMaster src = post(5L, VacancyStatus.OCCUPIED);
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        PostMovementRequest req = draftRequest(1L, PostMovementType.TRANSFER, emp, src, dest);

        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.findById(5L)).thenReturn(Optional.of(src));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
        PostIncumbency inc = new PostIncumbency(src, emp, AssignmentType.SUBSTANTIVE, LocalDate.now().minusYears(1));
        when(incumbencyRepository.findByPostIdAndActiveTrue(5L)).thenReturn(List.of(inc));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        MovementSubmitDto dto = new MovementSubmitDto(
                PostMovementType.TRANSFER, 1L, 5L, 10L,
                LocalDate.now(), "ORD/2026/01", LocalDate.now().minusDays(1), "Transfer", null);

        var result = service.submit(1L, dto, "maker");
        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.SUBMITTED);
    }

    @Test
    void submit_frozenDestination_throwsBusinessRule() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.FROZEN);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);

        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));

        MovementSubmitDto dto = new MovementSubmitDto(
                PostMovementType.JOINING_POSTING, 1L, null, 10L,
                LocalDate.now(), "ORD/2026/01", LocalDate.now().minusDays(1), "Join", null);

        assertThatThrownBy(() -> service.submit(1L, dto, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible");
    }

    @Test
    void submit_occupiedDestination_throwsBusinessRule() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.OCCUPIED);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);

        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));

        MovementSubmitDto dto = new MovementSubmitDto(
                PostMovementType.JOINING_POSTING, 1L, null, 10L,
                LocalDate.now(), "ORD/2026/01", LocalDate.now().minusDays(1), "Join", null);

        assertThatThrownBy(() -> service.submit(1L, dto, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("not eligible");
    }

    // ================================================================ withdraw

    @Test
    void withdraw_submittedRequest_transitions_to_WITHDRAWN() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);

        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.withdraw(1L, "maker");
        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.WITHDRAWN);
    }

    @Test
    void withdraw_approvedRequest_throwsBusinessRule() {
        Employee emp = employee(1L);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, post(10L, VacancyStatus.APPROVED_PENDING));
        req.setStatus(PostMovementRequestStatus.APPROVED);

        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.withdraw(1L, "maker"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    // ================================================================ approve

    @Test
    void approve_immediateEffective_transitions_to_EFFECTIVE() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");
        req.setEffectiveDate(LocalDate.now().minusDays(1)); // past date → immediate
        req.setOrderReference("ORD/2026/01");

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(incumbencyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(postMasterRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.approve(1L, new MovementApprovalDto(0L, "OK"), "checker");
        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.EFFECTIVE);
    }

    @Test
    void approve_futureDate_transitions_to_APPROVED_and_marks_dest_pending() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");
        req.setEffectiveDate(LocalDate.now().plusMonths(2)); // future date

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.approve(1L, new MovementApprovalDto(0L, "OK"), "checker");
        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.APPROVED);
        assertThat(dest.getVacancyStatus()).isEqualTo(VacancyStatus.APPROVED_PENDING);
    }

    @Test
    void approve_selfApproval_throwsBusinessRule() {
        Employee emp = employee(1L);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, post(10L, VacancyStatus.VACANT));
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(1L, new MovementApprovalDto(0L, null), "maker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void approve_frozenDestination_atActivation_emitsBlockedAndThrows() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.FROZEN);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");
        req.setEffectiveDate(LocalDate.now()); // today → immediate activation attempted

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> service.approve(1L, new MovementApprovalDto(0L, "OK"), "checker"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("no longer eligible");
    }

    // ================================================================ reject

    @Test
    void reject_submittedRequest_transitions_to_REJECTED() {
        Employee emp = employee(1L);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, post(10L, VacancyStatus.VACANT));
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");

        when(requestRepository.findById(1L)).thenReturn(Optional.of(req));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.reject(1L, new MovementApprovalDto(0L, "Reason"), "checker");
        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.REJECTED);
    }

    // ================================================================ transfer

    @Test
    void approve_transfer_closesSourceAndOpensDestination() {
        Employee emp = employee(1L);
        PostMaster src = post(5L, VacancyStatus.OCCUPIED);
        PostMaster dest = post(10L, VacancyStatus.VACANT);
        PostMovementRequest req = draftRequest(1L, PostMovementType.TRANSFER, emp, src, dest);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");
        req.setEffectiveDate(LocalDate.now().minusDays(1));
        req.setOrderReference("ORD/2026/01");

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(incumbencyRepository.closeActiveIncumbency(anyLong(), any())).thenReturn(1);
        when(postMasterRepository.findById(5L)).thenReturn(Optional.of(src));
        when(postMasterRepository.findById(10L)).thenReturn(Optional.of(dest));
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        when(incumbencyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(postMasterRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.approve(1L, new MovementApprovalDto(0L, "Approved"), "checker");

        // source becomes VACANT, destination becomes OCCUPIED
        assertThat(src.getVacancyStatus()).isEqualTo(VacancyStatus.VACANT);
        assertThat(dest.getVacancyStatus()).isEqualTo(VacancyStatus.OCCUPIED);
    }

    // ================================================================ release

    @Test
    void approve_release_fromFrozenSeat_preservesFrozen() {
        Employee emp = employee(1L);
        PostMaster src = post(5L, VacancyStatus.FROZEN);
        PostMovementRequest req = draftRequest(1L, PostMovementType.RELEASE, emp, src, null);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");
        req.setEffectiveDate(LocalDate.now().minusDays(1));
        req.setOrderReference("ORD/2026/01");

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(incumbencyRepository.closeActiveIncumbency(anyLong(), any())).thenReturn(1);
        when(postMasterRepository.findById(5L)).thenReturn(Optional.of(src));
        when(employeeRepository.findById(1L)).thenReturn(Optional.of(emp));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.approve(1L, new MovementApprovalDto(0L, "Approved"), "checker");

        // Frozen source must remain FROZEN, not become VACANT
        assertThat(src.getVacancyStatus()).isEqualTo(VacancyStatus.FROZEN);
    }

    // ================================================================ cancel

    @Test
    void cancel_approvedRequest_transitions_to_CANCELLED_and_reverses_pending() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.APPROVED_PENDING);
        PostMovementRequest req = draftRequest(1L, PostMovementType.JOINING_POSTING, emp, null, dest);
        req.setStatus(PostMovementRequestStatus.APPROVED);

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(postMasterRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = service.cancel(1L, "Cancelled by checker", "checker");
        assertThat(result.status()).isEqualTo(PostMovementRequestStatus.CANCELLED);
        assertThat(dest.getVacancyStatus()).isEqualTo(VacancyStatus.VACANT);
    }

    // ================================================================ additional charge

    @Test
    void approve_additionalCharge_doesNotChangeVacancyStatus() {
        Employee emp = employee(1L);
        PostMaster dest = post(10L, VacancyStatus.OCCUPIED); // already occupied
        PostMovementRequest req = draftRequest(1L, PostMovementType.ADDITIONAL_CHARGE, emp, null, dest);
        req.setStatus(PostMovementRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker");
        req.setEffectiveDate(LocalDate.now().minusDays(1));
        req.setOrderReference("ORD/2026/01");

        when(requestRepository.findByIdWithLock(1L)).thenReturn(Optional.of(req));
        when(incumbencyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(eventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.approve(1L, new MovementApprovalDto(0L, "OK"), "checker");

        // Non-substantive: vacancy status unchanged
        assertThat(dest.getVacancyStatus()).isEqualTo(VacancyStatus.OCCUPIED);
    }
}
