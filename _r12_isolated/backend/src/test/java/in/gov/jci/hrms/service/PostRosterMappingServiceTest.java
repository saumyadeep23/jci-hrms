package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.RosterMappingApprovalDto;
import in.gov.jci.hrms.dto.RosterMappingRequestResponse;
import in.gov.jci.hrms.dto.RosterMappingSubmitDto;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostRosterMapping;
import in.gov.jci.hrms.entity.PostRosterMappingRequest;
import in.gov.jci.hrms.entity.PostRosterMappingRequestStatus;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostRosterMappingRepository;
import in.gov.jci.hrms.repository.PostRosterMappingRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostRosterMappingServiceTest {

    @Mock private PostRosterMappingRequestRepository requestRepository;
    @Mock private PostRosterMappingRepository mappingRepository;
    @Mock private PostMasterRepository postMasterRepository;
    @Mock private PostAuditEventRepository auditEventRepository;
    @Mock private LiaisonOfficerValidationService loValidationService;
    @Mock private EmployeeRepository employeeRepository;

    private PostRosterMappingService service;

    private PostMaster vacantPost;
    private PostMaster frozenPost;
    private PostMaster abolishedPost;

    @BeforeEach
    void setUp() {
        service = new PostRosterMappingService(
                requestRepository, mappingRepository, postMasterRepository,
                auditEventRepository, loValidationService, employeeRepository, new ObjectMapper());

        Department dept = new Department("HRD", "HR Division");
        ReflectionTestUtils.setField(dept, "id", 10L);
        Designation desig = new Designation("Officer");
        ReflectionTestUtils.setField(desig, "id", 20L);

        vacantPost = new PostMaster("HO-HRD-E3-0001", "HR Officer", dept, desig, true);
        ReflectionTestUtils.setField(vacantPost, "id", 1L);

        frozenPost = new PostMaster("HO-HRD-E3-0002", "Senior Officer", dept, desig, true);
        ReflectionTestUtils.setField(frozenPost, "id", 2L);
        frozenPost.setVacancyStatus(VacancyStatus.FROZEN);

        abolishedPost = new PostMaster("HO-HRD-E3-0003", "Old Post", dept, desig, false);
        ReflectionTestUtils.setField(abolishedPost, "id", 3L);
        abolishedPost.setVacancyStatus(VacancyStatus.ABOLISHED);
    }

    // ---------------------------------------------------------------- createDraft

    @Test
    void createDraft_vacantPost_returnsDraft() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByPost_IdAndStatusIn(anyLong(), any())).thenReturn(false);
        when(requestRepository.countByRequestNumberStartingWith(anyString())).thenReturn(0L);
        when(requestRepository.save(any())).thenAnswer(inv -> {
            PostRosterMappingRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 100L);
            ReflectionTestUtils.setField(r, "version", 0L);
            return r;
        });

        RosterMappingRequestResponse resp = service.createDraft(1L, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostRosterMappingRequestStatus.DRAFT);
        assertThat(resp.requestNumber()).startsWith("CR-ROSTER-");
    }

    @Test
    void createDraft_abolishedPost_throwsBusinessRule() {
        when(postMasterRepository.findById(3L)).thenReturn(Optional.of(abolishedPost));

        assertThatThrownBy(() -> service.createDraft(3L, "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void createDraft_activeRequestAlreadyExists_throwsConflict() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByPost_IdAndStatusIn(anyLong(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.createDraft(1L, "maker@jci"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("active roster mapping request");
    }

    @Test
    void createDraft_unknownPost_throwsNotFound() {
        when(postMasterRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createDraft(99L, "maker@jci"))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    // ---------------------------------------------------------------- submit

    @Test
    void submit_draftWithLo_becomesSubmitted() {
        PostRosterMappingRequest draft = buildRequest(PostRosterMappingRequestStatus.DRAFT, vacantPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));
        when(requestRepository.saveAndFlush(any())).thenReturn(draft);

        RosterMappingRequestResponse resp = service.submit(100L, validSubmitDto(1L, 42L), "maker@jci");

        assertThat(resp.status()).isEqualTo(PostRosterMappingRequestStatus.SUBMITTED);
        assertThat(resp.submittedBy()).isEqualTo("maker@jci");
        assertThat(resp.rosterCategory()).isEqualTo("SC");
        verify(loValidationService).assertActiveLiaisonOfficer(42L, LocalDate.of(2026, 1, 15));
    }

    @Test
    void submit_responseCarriesLiaisonOfficerCodeAndName_andBusinessPostCode_notJustStoredIds() {
        vacantPost.setBusinessPostCode("HO-HRD-E3-0001");
        PostRosterMappingRequest draft = buildRequest(PostRosterMappingRequestStatus.DRAFT, vacantPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));
        when(requestRepository.saveAndFlush(any())).thenReturn(draft);
        Employee liaison = mock(Employee.class);
        when(liaison.getEmployeeCode()).thenReturn("2801");
        when(liaison.getFullName()).thenReturn("SAUMYADEEP GHOSH");
        when(employeeRepository.findById(42L)).thenReturn(Optional.of(liaison));

        RosterMappingRequestResponse resp = service.submit(100L, validSubmitDto(1L, 42L), "maker@jci");

        assertThat(resp.liaisonOfficerEmployeeCode()).isEqualTo("2801");
        assertThat(resp.liaisonOfficerEmployeeName()).isEqualTo("SAUMYADEEP GHOSH");
        assertThat(resp.businessPostCode()).isEqualTo("HO-HRD-E3-0001");
        assertThat(resp.postTitle()).isEqualTo("HR Officer");
    }

    @Test
    void getRequestById_withoutLiaisonOfficer_doesNotLookUpEmployees() {
        PostRosterMappingRequest draft = buildRequest(PostRosterMappingRequestStatus.DRAFT, vacantPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));

        RosterMappingRequestResponse resp = service.getRequestById(100L);

        assertThat(resp.liaisonOfficerEmployeeCode()).isNull();
        verify(employeeRepository, never()).findById(any());
    }

    @Test
    void submit_noLoEmployeeId_skipsLoValidation() {
        PostRosterMappingRequest draft = buildRequest(PostRosterMappingRequestStatus.DRAFT, vacantPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));
        when(requestRepository.saveAndFlush(any())).thenReturn(draft);

        RosterMappingSubmitDto dto = new RosterMappingSubmitDto(
                1L, "OBC", "RP-2025-042", "LO Reference text", null,
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1),
                "DoPT Order 2026/1", LocalDate.of(2026, 1, 10), null);
        service.submit(100L, dto, "maker@jci");

        verify(loValidationService, never()).assertActiveLiaisonOfficer(anyLong(), any());
    }

    @Test
    void submit_notDraft_throwsValidation() {
        PostRosterMappingRequest submitted = buildRequest(PostRosterMappingRequestStatus.SUBMITTED, vacantPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        assertThatThrownBy(() -> service.submit(100L, validSubmitDto(1L, null), "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be submitted");
    }

    @Test
    void submit_abolishedPost_throwsBusinessRule() {
        PostRosterMappingRequest draft = buildRequest(PostRosterMappingRequestStatus.DRAFT, abolishedPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.submit(100L, validSubmitDto(3L, null), "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    // ---------------------------------------------------------------- withdraw

    @Test
    void withdraw_submittedByMaker_becomesWithdrawn() {
        PostRosterMappingRequest req = buildRequest(PostRosterMappingRequestStatus.SUBMITTED, vacantPost);
        req.setSubmittedBy("maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(req));
        when(auditEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RosterMappingRequestResponse resp = service.withdraw(100L, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostRosterMappingRequestStatus.WITHDRAWN);
    }

    @Test
    void withdraw_differentUser_throwsBusinessRule() {
        PostRosterMappingRequest req = buildRequest(PostRosterMappingRequestStatus.SUBMITTED, vacantPost);
        req.setSubmittedBy("original.maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.withdraw(100L, "other.maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("original submitter");
    }

    @Test
    void withdraw_approvedRequest_throwsValidation() {
        PostRosterMappingRequest req = buildRequest(PostRosterMappingRequestStatus.APPROVED, vacantPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.withdraw(100L, "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be withdrawn");
    }

    // ---------------------------------------------------------------- approve

    @Test
    void approve_submitted_createsMapping_closePrior() {
        PostRosterMappingRequest req = buildSubmittedRequest(vacantPost, "maker@jci");
        PostRosterMapping priorMapping = buildMapping(vacantPost, null);

        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));
        when(mappingRepository.findCurrentByPostId(1L)).thenReturn(Optional.of(priorMapping));
        when(mappingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(auditEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RosterMappingRequestResponse resp = service.approve(
                100L, new RosterMappingApprovalDto(0L, "Verified"), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostRosterMappingRequestStatus.APPROVED);
        assertThat(resp.reviewedBy()).isEqualTo("checker@jci");
        // Prior mapping should have been closed
        assertThat(priorMapping.getEffectiveTo()).isNotNull();
        assertThat(priorMapping.getEffectiveTo()).isEqualTo(LocalDate.of(2026, 3, 31));
    }

    @Test
    void approve_noPriorMapping_stillCreatesNewMapping() {
        PostRosterMappingRequest req = buildSubmittedRequest(vacantPost, "maker@jci");

        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));
        when(mappingRepository.findCurrentByPostId(1L)).thenReturn(Optional.empty());
        when(mappingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(auditEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RosterMappingRequestResponse resp = service.approve(
                100L, new RosterMappingApprovalDto(0L, null), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostRosterMappingRequestStatus.APPROVED);
    }

    @Test
    void approve_selfApproval_throwsBusinessRule() {
        PostRosterMappingRequest req = buildSubmittedRequest(vacantPost, "same.user@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new RosterMappingApprovalDto(0L, null), "same.user@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void approve_frozenPost_throwsBusinessRule() {
        PostRosterMappingRequest req = buildSubmittedRequest(frozenPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new RosterMappingApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("FROZEN");
    }

    @Test
    void approve_abolishedPost_throwsBusinessRule() {
        PostRosterMappingRequest req = buildSubmittedRequest(abolishedPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new RosterMappingApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void approve_notSubmitted_throwsValidation() {
        PostRosterMappingRequest req = buildRequest(PostRosterMappingRequestStatus.DRAFT, vacantPost);
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new RosterMappingApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be approved");
    }

    // ---------------------------------------------------------------- reject

    @Test
    void reject_submitted_becomesRejected() {
        PostRosterMappingRequest req = buildSubmittedRequest(vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));
        when(auditEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RosterMappingRequestResponse resp = service.reject(
                100L, new RosterMappingApprovalDto(0L, "Incorrect roster point"), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostRosterMappingRequestStatus.REJECTED);
        assertThat(resp.reviewedBy()).isEqualTo("checker@jci");
        assertThat(resp.reviewRemarks()).isEqualTo("Incorrect roster point");
    }

    @Test
    void reject_selfApproval_throwsBusinessRule() {
        PostRosterMappingRequest req = buildSubmittedRequest(vacantPost, "same.user@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reject(100L, new RosterMappingApprovalDto(0L, "No"), "same.user@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    // ---------------------------------------------------------------- Helpers

    private PostRosterMappingRequest buildRequest(PostRosterMappingRequestStatus status, PostMaster post) {
        PostRosterMappingRequest r = new PostRosterMappingRequest("CR-ROSTER-2026-000001", post);
        ReflectionTestUtils.setField(r, "id", 100L);
        ReflectionTestUtils.setField(r, "version", 0L);
        r.setStatus(status);
        return r;
    }

    private PostRosterMappingRequest buildSubmittedRequest(PostMaster post, String submittedBy) {
        PostRosterMappingRequest r = buildRequest(PostRosterMappingRequestStatus.SUBMITTED, post);
        r.setRosterCategory("SC");
        r.setRosterPointReference("RP-2025-001");
        r.setLiaisonOfficerReference("Test LO");
        r.setLiaisonOfficerEmployeeId(42L);
        r.setVerifiedOn(LocalDate.of(2026, 1, 15));
        r.setEffectiveFrom(LocalDate.of(2026, 4, 1));
        r.setSourceOrderReference("DoPT Order 2026/1");
        r.setSourceOrderDate(LocalDate.of(2026, 1, 10));
        r.setSubmittedBy(submittedBy);
        return r;
    }

    private PostRosterMapping buildMapping(PostMaster post, LocalDate effectiveTo) {
        PostRosterMapping m = new PostRosterMapping(
                post, null, "UR", "RP-OLD-001", "Old LO", null,
                LocalDate.of(2020, 1, 1), LocalDate.of(2020, 1, 1),
                "Old Order", LocalDate.of(2020, 1, 1), "old.checker@jci");
        ReflectionTestUtils.setField(m, "id", 50L);
        if (effectiveTo != null) m.setEffectiveTo(effectiveTo);
        return m;
    }

    private RosterMappingSubmitDto validSubmitDto(Long postId, Long loEmployeeId) {
        return new RosterMappingSubmitDto(
                postId, "SC", "RP-2025-001", "Liaison Officer Name", loEmployeeId,
                LocalDate.of(2026, 1, 15), LocalDate.of(2026, 4, 1),
                "DoPT Order 2026/1", LocalDate.of(2026, 1, 10), null);
    }
}
