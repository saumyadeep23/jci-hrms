package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.ReconciliationApprovalDto;
import in.gov.jci.hrms.dto.ReconciliationClearanceSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationDraftDto;
import in.gov.jci.hrms.dto.ReconciliationHoldSubmitDto;
import in.gov.jci.hrms.dto.ReconciliationRequestResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostReconciliationRequest;
import in.gov.jci.hrms.entity.ReconciliationRequestStatus;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMasterVersionRepository;
import in.gov.jci.hrms.repository.PostReconciliationEvidenceRepository;
import in.gov.jci.hrms.repository.PostReconciliationOutboxRepository;
import in.gov.jci.hrms.repository.PostReconciliationRequestRepository;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostReconciliationServiceTest {

    @Mock private PostReconciliationRequestRepository requestRepository;
    @Mock private PostReconciliationEvidenceRepository evidenceRepository;
    @Mock private PostReconciliationOutboxRepository outboxRepository;
    @Mock private PostMasterRepository postMasterRepository;
    @Mock private PostMasterVersionRepository versionRepository;
    @Mock private PostAuditEventRepository auditEventRepository;
    @Mock private PostIncumbencyRepository incumbencyRepository;

    private PostReconciliationService service;

    private PostMaster vacantPost;
    private PostMaster frozenPost;
    private PostMaster abolishedPost;

    @BeforeEach
    void setUp() {
        service = new PostReconciliationService(
                requestRepository, evidenceRepository, outboxRepository,
                postMasterRepository, versionRepository, auditEventRepository,
                incumbencyRepository, new ObjectMapper());

        Department dept = new Department("FIN", "Finance");
        ReflectionTestUtils.setField(dept, "id", 10L);
        Designation desig = new Designation("Manager");
        ReflectionTestUtils.setField(desig, "id", 20L);

        vacantPost = new PostMaster("HO-FIN-E3-0001", "Finance Manager", dept, desig, true);
        ReflectionTestUtils.setField(vacantPost, "id", 1L);

        frozenPost = new PostMaster("HO-FIN-E3-0002", "Senior Manager", dept, desig, true);
        ReflectionTestUtils.setField(frozenPost, "id", 2L);
        frozenPost.setVacancyStatus(VacancyStatus.FROZEN);

        abolishedPost = new PostMaster("HO-FIN-E3-0003", "Old Post", dept, desig, false);
        ReflectionTestUtils.setField(abolishedPost, "id", 3L);
        abolishedPost.setVacancyStatus(VacancyStatus.ABOLISHED);
    }

    // ---------------------------------------------------------------- createDraft

    @Test
    void createDraft_vacantPost_returnsDraft() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByTargetPost_IdAndStatusIn(anyLong(), any())).thenReturn(false);
        when(requestRepository.countByRequestNumberStartingWith(anyString())).thenReturn(0L);
        when(requestRepository.save(any())).thenAnswer(inv -> {
            PostReconciliationRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 100L);
            ReflectionTestUtils.setField(r, "version", 0L);
            return r;
        });

        ReconciliationRequestResponse resp = service.createDraft(new ReconciliationDraftDto(1L), "maker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.DRAFT);
        assertThat(resp.requestNumber()).startsWith("CR-RECON-");
    }

    @Test
    void createDraft_abolishedPost_throwsBusinessRule() {
        when(postMasterRepository.findById(3L)).thenReturn(Optional.of(abolishedPost));

        assertThatThrownBy(() -> service.createDraft(new ReconciliationDraftDto(3L), "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void createDraft_duplicateActiveHold_throwsConflict() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByTargetPost_IdAndStatusIn(anyLong(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.createDraft(new ReconciliationDraftDto(1L), "maker@jci"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("active reconciliation hold");
    }

    // ---------------------------------------------------------------- submitHold

    @Test
    void submitHold_draft_becomesSubmitted() {
        PostReconciliationRequest draft = buildRequest(ReconciliationRequestStatus.DRAFT);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));
        when(requestRepository.existsByTargetPost_IdAndStatusIn(anyLong(), any())).thenReturn(false);
        when(requestRepository.saveAndFlush(any())).thenReturn(draft);

        ReconciliationHoldSubmitDto dto = new ReconciliationHoldSubmitDto(
                "Discrepancy found", "DOC-2026-001", LocalDate.now().plusDays(7));
        ReconciliationRequestResponse resp = service.submitHold(100L, dto, "maker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.SUBMITTED);
        assertThat(resp.submittedBy()).isEqualTo("maker@jci");
    }

    @Test
    void submitHold_notDraft_throwsValidation() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        assertThatThrownBy(() -> service.submitHold(100L, holdDto(), "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be submitted");
    }

    @Test
    void submitHold_abolishedPost_throwsBusinessRule() {
        PostReconciliationRequest draft = new PostReconciliationRequest("CR-RECON-2026-000001", abolishedPost);
        ReflectionTestUtils.setField(draft, "id", 100L);
        ReflectionTestUtils.setField(draft, "version", 0L);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.submitHold(100L, holdDto(), "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    // ---------------------------------------------------------------- approveHold

    @Test
    void approveHold_submitted_freezesPostAndCreatesAuditRecords() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        submitted.setSubmittedBy("maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));
        when(postMasterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenReturn(submitted);
        when(versionRepository.findMaxVersionNumber(anyLong())).thenReturn(1);
        when(versionRepository.findByPost_IdAndEffectiveToIsNull(anyLong())).thenReturn(Optional.empty());

        ReconciliationRequestResponse resp = service.approveHold(
                100L, new ReconciliationApprovalDto(0L, "Approved"), "checker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.HOLD_APPROVED);
        assertThat(vacantPost.getVacancyStatus()).isEqualTo(VacancyStatus.FROZEN);
        verify(auditEventRepository).save(any());
        verify(outboxRepository).save(any());
    }

    @Test
    void approveHold_selfApproval_throwsBusinessRule() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        submitted.setSubmittedBy("same@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        assertThatThrownBy(() -> service.approveHold(
                100L, new ReconciliationApprovalDto(0L, "ok"), "same@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void approveHold_makerCannotApprove_throwsBusinessRule() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        submitted.setSubmittedBy("maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        // Maker trying to approve their own hold
        assertThatThrownBy(() -> service.approveHold(
                100L, new ReconciliationApprovalDto(0L, "ok"), "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    // ---------------------------------------------------------------- rejectHold

    @Test
    void rejectHold_submitted_doesNotChangePostStatus() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        submitted.setSubmittedBy("maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        ReconciliationRequestResponse resp = service.rejectHold(
                100L, new ReconciliationApprovalDto(0L, "Insufficient evidence"), "checker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.HOLD_REJECTED);
        // Post status must remain unchanged (VACANT)
        assertThat(vacantPost.getVacancyStatus()).isEqualTo(VacancyStatus.VACANT);
        verify(postMasterRepository, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- submitClearance

    @Test
    void submitClearance_holdApproved_becomesClearanceSubmitted() {
        PostReconciliationRequest holdApproved = buildRequest(ReconciliationRequestStatus.HOLD_APPROVED);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(holdApproved));

        ReconciliationClearanceSubmitDto dto = new ReconciliationClearanceSubmitDto(
                "CLEAR-2026-001", LocalDate.now(), "Correction approved");
        ReconciliationRequestResponse resp = service.submitClearance(100L, dto, "maker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.CLEARANCE_SUBMITTED);
        assertThat(resp.clearanceReference()).isEqualTo("CLEAR-2026-001");
    }

    @Test
    void submitClearance_notHoldApproved_throwsValidation() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        assertThatThrownBy(() -> service.submitClearance(
                100L,
                new ReconciliationClearanceSubmitDto("REF", LocalDate.now(), null),
                "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be clearance-submitted");
    }

    // ---------------------------------------------------------------- approveClearance

    @Test
    void approveClearance_withActiveIncumbent_setsOccupied() {
        PostReconciliationRequest clearancePending = buildRequest(ReconciliationRequestStatus.CLEARANCE_SUBMITTED);
        clearancePending.setSubmittedBy("maker@jci");
        clearancePending.setClearanceOrderDate(LocalDate.now());
        frozenPost.setVacancyStatus(VacancyStatus.FROZEN);
        ReflectionTestUtils.setField(clearancePending, "targetPost", frozenPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(clearancePending));
        when(incumbencyRepository.existsByPostIdAndActiveTrue(2L)).thenReturn(true);
        when(postMasterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenReturn(clearancePending);
        when(versionRepository.findMaxVersionNumber(anyLong())).thenReturn(1);
        when(versionRepository.findByPost_IdAndEffectiveToIsNull(anyLong())).thenReturn(Optional.empty());

        ReconciliationRequestResponse resp = service.approveClearance(
                100L, new ReconciliationApprovalDto(0L, "cleared"), "checker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.CLEARED);
        assertThat(frozenPost.getVacancyStatus()).isEqualTo(VacancyStatus.OCCUPIED);
        assertThat(frozenPost.getActiveReconciliationRequestId()).isNull();
    }

    @Test
    void approveClearance_withoutActiveIncumbent_setsVacant() {
        PostReconciliationRequest clearancePending = buildRequest(ReconciliationRequestStatus.CLEARANCE_SUBMITTED);
        clearancePending.setSubmittedBy("maker@jci");
        clearancePending.setClearanceOrderDate(LocalDate.now());
        frozenPost.setVacancyStatus(VacancyStatus.FROZEN);
        ReflectionTestUtils.setField(clearancePending, "targetPost", frozenPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(clearancePending));
        when(incumbencyRepository.existsByPostIdAndActiveTrue(2L)).thenReturn(false);
        when(postMasterRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
        when(requestRepository.saveAndFlush(any())).thenReturn(clearancePending);
        when(versionRepository.findMaxVersionNumber(anyLong())).thenReturn(1);
        when(versionRepository.findByPost_IdAndEffectiveToIsNull(anyLong())).thenReturn(Optional.empty());

        service.approveClearance(100L, new ReconciliationApprovalDto(0L, "cleared"), "checker@jci");

        assertThat(frozenPost.getVacancyStatus()).isEqualTo(VacancyStatus.VACANT);
    }

    @Test
    void approveClearance_selfApproval_throwsBusinessRule() {
        PostReconciliationRequest clearancePending = buildRequest(ReconciliationRequestStatus.CLEARANCE_SUBMITTED);
        clearancePending.setSubmittedBy("same@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(clearancePending));

        assertThatThrownBy(() -> service.approveClearance(
                100L, new ReconciliationApprovalDto(0L, "ok"), "same@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    // ---------------------------------------------------------------- rejectClearance

    @Test
    void rejectClearance_returnsToHoldApproved_postRemainsFragezon() {
        PostReconciliationRequest clearancePending = buildRequest(ReconciliationRequestStatus.CLEARANCE_SUBMITTED);
        clearancePending.setSubmittedBy("maker@jci");
        ReflectionTestUtils.setField(clearancePending, "targetPost", frozenPost);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(clearancePending));

        ReconciliationRequestResponse resp = service.rejectClearance(
                100L, new ReconciliationApprovalDto(0L, "Insufficient clearance"), "checker@jci");

        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.HOLD_APPROVED);
        // Post must remain FROZEN
        assertThat(frozenPost.getVacancyStatus()).isEqualTo(VacancyStatus.FROZEN);
        verify(postMasterRepository, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- withdraw

    @Test
    void withdraw_draft_becomesWithdrawn() {
        PostReconciliationRequest draft = buildRequest(ReconciliationRequestStatus.DRAFT);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(draft));

        ReconciliationRequestResponse resp = service.withdraw(100L, "maker@jci");
        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.WITHDRAWN);
    }

    @Test
    void withdraw_submitted_becomesWithdrawnPostUnchanged() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        submitted.setSubmittedBy("maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        ReconciliationRequestResponse resp = service.withdraw(100L, "maker@jci");
        assertThat(resp.status()).isEqualTo(ReconciliationRequestStatus.WITHDRAWN);
        assertThat(vacantPost.getVacancyStatus()).isEqualTo(VacancyStatus.VACANT);
        verify(postMasterRepository, never()).saveAndFlush(any());
    }

    @Test
    void withdraw_holdApproved_throwsValidation() {
        PostReconciliationRequest holdApproved = buildRequest(ReconciliationRequestStatus.HOLD_APPROVED);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(holdApproved));

        assertThatThrownBy(() -> service.withdraw(100L, "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be withdrawn");
    }

    @Test
    void withdraw_differentUser_throwsBusinessRule() {
        PostReconciliationRequest submitted = buildRequest(ReconciliationRequestStatus.SUBMITTED);
        submitted.setSubmittedBy("maker@jci");
        when(requestRepository.findById(100L)).thenReturn(Optional.of(submitted));

        assertThatThrownBy(() -> service.withdraw(100L, "other@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Only the original submitter");
    }

    // ---------------------------------------------------------------- getById not found

    @Test
    void getById_notFound_throwsNotFound() {
        when(requestRepository.findById(999L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getById(999L))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    // ---------------------------------------------------------------- helpers

    private PostReconciliationRequest buildRequest(ReconciliationRequestStatus status) {
        PostReconciliationRequest r = new PostReconciliationRequest("CR-RECON-2026-000001", vacantPost);
        ReflectionTestUtils.setField(r, "id", 100L);
        ReflectionTestUtils.setField(r, "version", 0L);
        r.setStatus(status);
        if (status != ReconciliationRequestStatus.DRAFT) {
            r.setDiscrepancySummary("Test discrepancy");
            r.setSourceDocRefs("DOC-001");
            r.setRequestedEffectiveDate(LocalDate.now().plusDays(7));
            r.setSubmittedAt(java.time.Instant.now());
        }
        return r;
    }

    private ReconciliationHoldSubmitDto holdDto() {
        return new ReconciliationHoldSubmitDto("Discrepancy", "DOC-001", LocalDate.now().plusDays(5));
    }
}
