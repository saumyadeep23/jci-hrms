package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationApprovalDto;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationRequestResponse;
import in.gov.jci.hrms.dto.PostAuthorityConfigurationSubmitDto;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.PostAuthorityConfiguration;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequest;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestStatus;
import in.gov.jci.hrms.entity.PostAuthorityConfigurationRequestType;
import in.gov.jci.hrms.entity.PostAuthorityType;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRepository;
import in.gov.jci.hrms.repository.PostAuthorityConfigurationRequestRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostAuthorityConfigurationServiceTest {

    @Mock private PostAuthorityConfigurationRequestRepository requestRepository;
    @Mock private PostAuthorityConfigurationRepository configurationRepository;
    @Mock private PostMasterRepository postMasterRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private RegionalOfficeRepository regionalOfficeRepository;
    @Mock private DepartmentalPurchaseCentreRepository dpcRepository;
    @Mock private PostAuditEventRepository auditEventRepository;
    @Mock private PostAuthorityResolver resolver;

    private PostAuthorityConfigurationService service;

    private PostMaster vacantPost;
    private PostMaster abolishedPost;
    private Department dept;
    private RegionalOffice ro;

    @BeforeEach
    void setUp() {
        service = new PostAuthorityConfigurationService(requestRepository, configurationRepository, postMasterRepository,
                departmentRepository, regionalOfficeRepository, dpcRepository, auditEventRepository, resolver,
                new ObjectMapper());

        dept = new Department("HRD", "HR Division");
        ReflectionTestUtils.setField(dept, "id", 10L);
        ro = new RegionalOffice("MUM", "Mumbai", "MH", in.gov.jci.hrms.entity.CityClass.X, true);
        ReflectionTestUtils.setField(ro, "id", 20L);
        Designation desig = new Designation("Officer");
        ReflectionTestUtils.setField(desig, "id", 30L);

        vacantPost = new PostMaster("HO-HRD-E3-0001", "HR Officer", dept, desig, true);
        ReflectionTestUtils.setField(vacantPost, "id", 1L);
        vacantPost.setVacancyStatus(VacancyStatus.OCCUPIED);

        abolishedPost = new PostMaster("HO-HRD-E3-0002", "Old Post", dept, desig, false);
        ReflectionTestUtils.setField(abolishedPost, "id", 2L);
        abolishedPost.setVacancyStatus(VacancyStatus.ABOLISHED);
    }

    // ---------------------------------------------------------------- createDraft

    @Test
    void createDraft_create_occupiedPost_returnsDraft() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByPost_IdAndAuthorityTypeAndStatusIn(anyLong(), any(), any())).thenReturn(false);
        when(requestRepository.countByRequestNumberStartingWith(any())).thenReturn(0L);
        when(requestRepository.save(any())).thenAnswer(inv -> {
            PostAuthorityConfigurationRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 100L);
            ReflectionTestUtils.setField(r, "version", 0L);
            return r;
        });

        PostAuthorityConfigurationRequestResponse resp =
                service.createDraft(PostAuthorityType.HOD, PostAuthorityConfigurationRequestType.CREATE, 1L, null, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.DRAFT);
        assertThat(resp.requestNumber()).startsWith("CR-AUTHORITY-");
        assertThat(resp.authorityType()).isEqualTo(PostAuthorityType.HOD);
    }

    @Test
    void createDraft_create_vacantPost_throwsBusinessRule() {
        PostMaster vacant = new PostMaster("HO-HRD-E3-0003", "Vacant HR Officer", dept, vacantPost.getDesignation(), true);
        ReflectionTestUtils.setField(vacant, "id", 3L);
        vacant.setVacancyStatus(VacancyStatus.VACANT);
        when(postMasterRepository.findById(3L)).thenReturn(Optional.of(vacant));

        assertThatThrownBy(() -> service.createDraft(PostAuthorityType.HOD, PostAuthorityConfigurationRequestType.CREATE, 3L, null, "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Only an OCCUPIED post");
    }

    @Test
    void createDraft_create_abolishedPost_throwsBusinessRule() {
        when(postMasterRepository.findById(2L)).thenReturn(Optional.of(abolishedPost));

        assertThatThrownBy(() -> service.createDraft(PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.CREATE, 2L, null, "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void createDraft_activeRequestAlreadyExists_throwsConflict() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByPost_IdAndAuthorityTypeAndStatusIn(anyLong(), any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.createDraft(PostAuthorityType.HOD, PostAuthorityConfigurationRequestType.CREATE, 1L, null, "maker@jci"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("active");
    }

    @Test
    void createDraft_deassign_withoutTarget_throwsValidation() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByPost_IdAndAuthorityTypeAndStatusIn(anyLong(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.createDraft(PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.DEASSIGN, 1L, null, "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("targetConfigurationId");
    }

    @Test
    void createDraft_deassign_mismatchedPost_throwsValidation() {
        when(postMasterRepository.findById(1L)).thenReturn(Optional.of(vacantPost));
        when(requestRepository.existsByPost_IdAndAuthorityTypeAndStatusIn(anyLong(), any(), any())).thenReturn(false);
        PostMaster otherPost = new PostMaster("OTHER", "Other Post", dept, vacantPost.getDesignation(), true);
        ReflectionTestUtils.setField(otherPost, "id", 99L);
        PostAuthorityConfiguration target = configuration(500L, otherPost, PostAuthorityType.DIRECTOR, dept, null, null);
        when(configurationRepository.findByIdAndDeletedAtIsNull(500L)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> service.createDraft(PostAuthorityType.DIRECTOR, PostAuthorityConfigurationRequestType.DEASSIGN, 1L, 500L, "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("does not match");
    }

    // ---------------------------------------------------------------- submit (CREATE scope validation)

    @Test
    void submit_headOfOrganisation_withScopeGiven_rejected() {
        PostAuthorityConfigurationRequest draft = buildDraft(PostAuthorityType.HEAD_OF_ORGANISATION, vacantPost);

        assertThatThrownBy(() -> service.submit(100L, submitDto(10L, null, null, null, LocalDate.of(2026, 1, 1), null), "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class);
    }

    @Test
    void submit_director_withoutDepartment_rejected() {
        buildDraft(PostAuthorityType.DIRECTOR, vacantPost);

        assertThatThrownBy(() -> service.submit(100L, submitDto(null, null, null, null, LocalDate.of(2026, 1, 1), null), "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("departmentId");
    }

    @Test
    void submit_hod_valid_becomesSubmitted() {
        buildDraft(PostAuthorityType.HOD, vacantPost);
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(dept));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        PostAuthorityConfigurationRequestResponse resp =
                service.submit(100L, submitDto(10L, null, null, 1, LocalDate.of(2026, 1, 1), null), "maker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.SUBMITTED);
        assertThat(resp.departmentId()).isEqualTo(10L);
        assertThat(resp.hodPrecedence()).isEqualTo(1);
    }

    @Test
    void submit_abolishedPost_throwsBusinessRule() {
        buildDraft(PostAuthorityType.DIRECTOR, abolishedPost);

        assertThatThrownBy(() -> service.submit(100L, submitDto(10L, null, null, null, LocalDate.of(2026, 1, 1), null), "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("ABOLISHED");
    }

    @Test
    void submit_notDraftOrReturned_throwsValidation() {
        PostAuthorityConfigurationRequest req = buildDraft(PostAuthorityType.DIRECTOR, vacantPost);
        req.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);

        assertThatThrownBy(() -> service.submit(100L, submitDto(10L, null, null, null, LocalDate.of(2026, 1, 1), null), "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be submitted");
    }

    @Test
    void submit_returned_canBeResubmitted() {
        PostAuthorityConfigurationRequest req = buildDraft(PostAuthorityType.DIRECTOR, vacantPost);
        req.setStatus(PostAuthorityConfigurationRequestStatus.RETURNED);
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(dept));
        when(requestRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        PostAuthorityConfigurationRequestResponse resp =
                service.submit(100L, submitDto(10L, null, null, null, LocalDate.of(2026, 1, 1), null), "maker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.SUBMITTED);
    }

    @Test
    void submit_deassign_effectiveToNotAfterTargetStart_rejected() {
        PostAuthorityConfiguration target = configuration(500L, vacantPost, PostAuthorityType.DIRECTOR, dept, null, null);
        ReflectionTestUtils.setField(target, "effectiveFrom", LocalDate.of(2026, 1, 1));
        PostAuthorityConfigurationRequest req = new PostAuthorityConfigurationRequest(
                "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.DEASSIGN, PostAuthorityType.DIRECTOR, vacantPost);
        req.setTargetConfiguration(target);
        ReflectionTestUtils.setField(req, "id", 100L);
        ReflectionTestUtils.setField(req, "version", 0L);
        req.setStatus(PostAuthorityConfigurationRequestStatus.DRAFT);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.submit(100L,
                submitDto(null, null, null, null, null, LocalDate.of(2026, 1, 1)), "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("effectiveFrom");
    }

    // ---------------------------------------------------------------- withdraw

    @Test
    void withdraw_byOriginalMaker_becomesWithdrawn() {
        PostAuthorityConfigurationRequest req = buildDraft(PostAuthorityType.DIRECTOR, vacantPost);
        req.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);
        req.setSubmittedBy("maker@jci");

        PostAuthorityConfigurationRequestResponse resp = service.withdraw(100L, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.WITHDRAWN);
    }

    @Test
    void withdraw_differentUser_throwsBusinessRule() {
        PostAuthorityConfigurationRequest req = buildDraft(PostAuthorityType.DIRECTOR, vacantPost);
        req.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);
        req.setSubmittedBy("original@jci");

        assertThatThrownBy(() -> service.withdraw(100L, "other@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("original submitter");
    }

    // ---------------------------------------------------------------- approve (CREATE)

    @Test
    void approve_create_noConflict_createsConfiguration() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));
        when(configurationRepository.findCurrentOpenEnded(any(), any(), any(), any(), any())).thenReturn(List.of());
        when(configurationRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        PostAuthorityConfigurationRequestResponse resp =
                service.approve(100L, new PostAuthorityConfigurationApprovalDto(0L, "ok"), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.APPROVED);
    }

    @Test
    void approve_create_scopeAlreadyConfigured_throwsConflict() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));
        when(configurationRepository.findCurrentOpenEnded(any(), any(), any(), any(), any()))
                .thenReturn(List.of(configuration(900L, vacantPost, PostAuthorityType.DIRECTOR, dept, null, null)));

        assertThatThrownBy(() -> service.approve(100L, new PostAuthorityConfigurationApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("already exists");
    }

    @Test
    void approve_selfApproval_throwsBusinessRule() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "same@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new PostAuthorityConfigurationApprovalDto(0L, null), "same@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval");
    }

    @Test
    void approve_notSubmitted_throwsValidation() {
        PostAuthorityConfigurationRequest req = new PostAuthorityConfigurationRequest(
                "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, PostAuthorityType.DIRECTOR, vacantPost);
        ReflectionTestUtils.setField(req, "id", 100L);
        ReflectionTestUtils.setField(req, "version", 0L);
        req.setStatus(PostAuthorityConfigurationRequestStatus.DRAFT);
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new PostAuthorityConfigurationApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be approved");
    }

    // ---------------------------------------------------------------- approve (DEASSIGN)

    @Test
    void approve_deassign_setsEffectiveToOnTarget_neverDeletes() {
        PostAuthorityConfiguration target = configuration(500L, vacantPost, PostAuthorityType.DIRECTOR, dept, null, null);
        PostAuthorityConfigurationRequest req = new PostAuthorityConfigurationRequest(
                "CR-AUTHORITY-2026-000002", PostAuthorityConfigurationRequestType.DEASSIGN, PostAuthorityType.DIRECTOR, vacantPost);
        req.setTargetConfiguration(target);
        req.setEffectiveTo(LocalDate.of(2026, 6, 1));
        req.setSubmittedBy("maker@jci");
        req.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);
        ReflectionTestUtils.setField(req, "id", 100L);
        ReflectionTestUtils.setField(req, "version", 0L);
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));
        when(configurationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PostAuthorityConfigurationRequestResponse resp =
                service.approve(100L, new PostAuthorityConfigurationApprovalDto(0L, "confirmed"), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.APPROVED);
        assertThat(target.getEffectiveTo()).isEqualTo(LocalDate.of(2026, 6, 1));
        assertThat(target.getDeassignedByRequest()).isSameAs(req);
        assertThat(target.getDeletedAt()).isNull();
    }

    @Test
    void approve_deassign_alreadyDeassignedTarget_throwsConflict() {
        PostAuthorityConfiguration target = configuration(500L, vacantPost, PostAuthorityType.DIRECTOR, dept, null, null);
        target.setEffectiveTo(LocalDate.of(2026, 3, 1));
        PostAuthorityConfigurationRequest req = new PostAuthorityConfigurationRequest(
                "CR-AUTHORITY-2026-000003", PostAuthorityConfigurationRequestType.DEASSIGN, PostAuthorityType.DIRECTOR, vacantPost);
        req.setTargetConfiguration(target);
        req.setEffectiveTo(LocalDate.of(2026, 6, 1));
        req.setSubmittedBy("maker@jci");
        req.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);
        ReflectionTestUtils.setField(req, "id", 100L);
        ReflectionTestUtils.setField(req, "version", 0L);
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.approve(100L, new PostAuthorityConfigurationApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(MasterDataConflictException.class)
                .hasMessageContaining("already deassigned");
    }

    // ---------------------------------------------------------------- reject / return

    @Test
    void reject_withoutRemarks_throwsValidation() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reject(100L, new PostAuthorityConfigurationApprovalDto(0L, ""), "checker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("remarks");
    }

    @Test
    void reject_withRemarks_becomesRejected() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        PostAuthorityConfigurationRequestResponse resp =
                service.reject(100L, new PostAuthorityConfigurationApprovalDto(0L, "Not compliant"), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.REJECTED);
    }

    @Test
    void returnToMaker_withRemarks_becomesReturned() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        PostAuthorityConfigurationRequestResponse resp =
                service.returnToMaker(100L, new PostAuthorityConfigurationApprovalDto(0L, "Please attach order copy"), "checker@jci");

        assertThat(resp.status()).isEqualTo(PostAuthorityConfigurationRequestStatus.RETURNED);
    }

    @Test
    void returnToMaker_withoutRemarks_throwsValidation() {
        PostAuthorityConfigurationRequest req = submittedCreateRequest(PostAuthorityType.DIRECTOR, vacantPost, "maker@jci");
        when(requestRepository.findByIdWithLock(100L)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.returnToMaker(100L, new PostAuthorityConfigurationApprovalDto(0L, null), "checker@jci"))
                .isInstanceOf(MasterDataValidationException.class);
    }

    // ---------------------------------------------------------------- unknown request

    @Test
    void getRequestById_unknown_throwsNotFound() {
        when(requestRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getRequestById(999L))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    // ---------------------------------------------------------------- helpers

    private PostAuthorityConfigurationRequest buildDraft(PostAuthorityType type, PostMaster post) {
        PostAuthorityConfigurationRequest r = new PostAuthorityConfigurationRequest(
                "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, type, post);
        ReflectionTestUtils.setField(r, "id", 100L);
        ReflectionTestUtils.setField(r, "version", 0L);
        r.setStatus(PostAuthorityConfigurationRequestStatus.DRAFT);
        when(requestRepository.findById(100L)).thenReturn(Optional.of(r));
        return r;
    }

    private PostAuthorityConfigurationRequest submittedCreateRequest(PostAuthorityType type, PostMaster post, String submittedBy) {
        PostAuthorityConfigurationRequest r = new PostAuthorityConfigurationRequest(
                "CR-AUTHORITY-2026-000001", PostAuthorityConfigurationRequestType.CREATE, type, post);
        ReflectionTestUtils.setField(r, "id", 100L);
        ReflectionTestUtils.setField(r, "version", 0L);
        r.setStatus(PostAuthorityConfigurationRequestStatus.SUBMITTED);
        r.setDepartment(dept);
        r.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        r.setSourceReference("ORDER/2026/1");
        r.setSubmittedBy(submittedBy);
        return r;
    }

    private PostAuthorityConfigurationSubmitDto submitDto(Long departmentId, Long regionalOfficeId, Long dpcId,
                                                            Integer hodPrecedence, LocalDate effectiveFrom, LocalDate effectiveTo) {
        return new PostAuthorityConfigurationSubmitDto(departmentId, regionalOfficeId, dpcId, hodPrecedence,
                effectiveFrom, effectiveTo, "ORDER/2026/1", "remarks");
    }

    private PostAuthorityConfiguration configuration(long id, PostMaster post, PostAuthorityType type,
                                                       Department department, RegionalOffice regionalOffice, Integer hodPrecedence) {
        PostAuthorityConfiguration c = new PostAuthorityConfiguration(post, type, department, regionalOffice, null,
                hodPrecedence, LocalDate.of(2025, 1, 1), "ORDER/OLD", null, null, "checker@jci");
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }
}
