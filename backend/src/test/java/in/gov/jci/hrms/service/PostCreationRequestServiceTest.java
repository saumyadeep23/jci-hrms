package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.PostCreationRequestDto;
import in.gov.jci.hrms.dto.PostCreationRequestResponse;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.PostCodeSequenceCounter;
import in.gov.jci.hrms.entity.PostCreationRequest;
import in.gov.jci.hrms.entity.PostCreationRequestStatus;
import in.gov.jci.hrms.entity.PostCreationRequestType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.PostAuditEventRepository;
import in.gov.jci.hrms.repository.PostCodeHistoryRepository;
import in.gov.jci.hrms.repository.PostCodeSequenceCounterRepository;
import in.gov.jci.hrms.repository.PostCreationRequestRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMasterVersionRepository;
import in.gov.jci.hrms.repository.PostScaleGroupAssignmentRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.SanctionedScaleGroupRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostCreationRequestServiceTest {

    @Mock private PostCreationRequestRepository requestRepository;
    @Mock private PostMasterRepository postMasterRepository;
    @Mock private PostCodeHistoryRepository codeHistoryRepository;
    @Mock private PostMasterVersionRepository versionRepository;
    @Mock private PostAuditEventRepository auditEventRepository;
    @Mock private PostCodeSequenceCounterRepository counterRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private DesignationRepository designationRepository;
    @Mock private RegionalOfficeRepository regionalOfficeRepository;
    @Mock private DepartmentalPurchaseCentreRepository dpcRepository;
    @Mock private GradeScaleMasterRepository gradeScaleRepository;
    @Mock private PostHierarchyLinkValidator hierarchyLinkValidator;
    @Mock private PostScaleGroupAssignmentRepository groupAssignmentRepository;
    @Mock private SanctionedScaleGroupRepository sanctionedScaleGroupRepository;
    @Mock private EntityManager entityManager;

    private PostCreationRequestService service;

    private Department dept;
    private Designation desig;
    private GradeScaleMaster grade;

    @BeforeEach
    void setUp() {
        service = new PostCreationRequestService(
                requestRepository, postMasterRepository, codeHistoryRepository,
                versionRepository, auditEventRepository, counterRepository,
                departmentRepository, designationRepository, regionalOfficeRepository,
                dpcRepository, gradeScaleRepository, hierarchyLinkValidator,
                groupAssignmentRepository, sanctionedScaleGroupRepository, new ObjectMapper());
        ReflectionTestUtils.setField(service, "entityManager", entityManager);

        dept = new Department("FIN", "Finance");
        ReflectionTestUtils.setField(dept, "id", 10L);

        desig = new Designation("Manager");
        ReflectionTestUtils.setField(desig, "id", 20L);

        grade = new GradeScaleMaster("E3", null, 3, false, null, null);
        ReflectionTestUtils.setField(grade, "id", 5L);
    }

    // ---------------------------------------------------------------- submit

    @Test
    void submit_createPost_returnsPendingRequest() {
        PostCreationRequestDto dto = createPostDto();
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(dept));
        when(designationRepository.findById(20L)).thenReturn(Optional.of(desig));
        when(gradeScaleRepository.findByScaleCode("E3")).thenReturn(Optional.of(grade));
        when(requestRepository.countByRequestNumberStartingWith(anyString())).thenReturn(0L);
        when(requestRepository.save(any())).thenAnswer(inv -> {
            PostCreationRequest r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 1L);
            ReflectionTestUtils.setField(r, "version", 0L);
            return r;
        });

        PostCreationRequestResponse resp = service.submit(dto, "maker@jci");

        assertThat(resp.requestNumber()).startsWith("PCRQ-");
        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.PENDING_APPROVAL);
        assertThat(resp.submittedBy()).isEqualTo("maker@jci");
    }

    @Test
    void submit_identityChange_withoutTargetPostId_throwsValidation() {
        PostCreationRequestDto dto = new PostCreationRequestDto(
                PostCreationRequestType.IDENTITY_CHANGE, null,
                "Updated Title", 10L, 20L, null, null, "E3", true,
                LocalDate.now(), null, "reason", null, null, null);

        assertThatThrownBy(() -> service.submit(dto, "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("targetPostId is required");
    }

    @Test
    void submit_createPost_withTargetPostId_throwsValidation() {
        PostCreationRequestDto dto = new PostCreationRequestDto(
                PostCreationRequestType.CREATE_POST, 99L,
                "Title", 10L, 20L, null, null, "E3", true,
                LocalDate.now(), null, "reason", null, null, null);

        // validateRequestType throws before any repo call, no stubs needed
        assertThatThrownBy(() -> service.submit(dto, "maker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("must be null");
    }

    @Test
    void submit_invalidGradeSegment_throwsNotFound() {
        PostCreationRequestDto dto = createPostDto();
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(dept));
        when(designationRepository.findById(20L)).thenReturn(Optional.of(desig));
        when(gradeScaleRepository.findByScaleCode("INVALID")).thenReturn(Optional.empty());

        PostCreationRequestDto badGrade = new PostCreationRequestDto(
                PostCreationRequestType.CREATE_POST, null, "Title", 10L, 20L,
                null, null, "INVALID", true, LocalDate.now(), null, "r", null, null, null);

        assertThatThrownBy(() -> service.submit(badGrade, "maker@jci"))
                .isInstanceOf(MasterDataNotFoundException.class);
    }

    // ---------------------------------------------------------------- approve

    @Test
    void approve_selfApproval_throwsBusinessRule() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.approve(1L, 0L, "remarks", "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("Self-approval is not permitted");

        verify(postMasterRepository, never()).save(any());
    }

    @Test
    void approve_wrongVersion_throwsConcurrencyConflict() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.approve(1L, 99L, "remarks", "checker@jci"))
                .isInstanceOf(ConcurrencyConflictException.class);
    }

    @Test
    void approve_alreadyApproved_throwsValidation() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        request.setStatus(PostCreationRequestStatus.APPROVED);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.approve(1L, 0L, "remarks", "checker@jci"))
                .isInstanceOf(MasterDataValidationException.class)
                .hasMessageContaining("cannot be approved");
    }

    @Test
    void approve_createPost_allocatesPostNumberAndCode() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        Query seqQuery = mock(Query.class);
        when(entityManager.createNativeQuery("SELECT nextval('post_number_seq')")).thenReturn(seqQuery);
        // PostgreSQL/Hibernate exposes nextval as a Long, not BigInteger.
        when(seqQuery.getSingleResult()).thenReturn(1000000001L);

        PostCodeSequenceCounter counter = new PostCodeSequenceCounter("HO-FIN-E3");
        when(counterRepository.findByPrefixKeyForUpdate("HO-FIN-E3")).thenReturn(Optional.of(counter));
        // saveAndFlush is only used in the orElseGet path (counter absent); omit that stub here
        when(counterRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        when(codeHistoryRepository.existsByCodeValueAndCodeType(any(), eq("BUSINESS"))).thenReturn(false);
        when(postMasterRepository.saveAndFlush(any())).thenAnswer(inv -> {
            var post = inv.getArgument(0, in.gov.jci.hrms.entity.PostMaster.class);
            assertThat(post.getPostStatus()).isEqualTo("VACANT");
            assertThat(post.getEffectiveStartDate()).isEqualTo(request.getEffectiveFrom());
            ReflectionTestUtils.setField(post, "id", 42L);
            return post;
        });
        when(versionRepository.findMaxVersionNumber(42L)).thenReturn(0);
        when(versionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(codeHistoryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(auditEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PostCreationRequestResponse resp = service.approve(1L, 0L, "approved", "checker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.APPROVED);
        assertThat(resp.reviewedBy()).isEqualTo("checker@jci");
    }

    // ---------------------------------------------------------------- reject

    @Test
    void reject_selfRejection_throwsBusinessRule() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.reject(1L, 0L, "remarks", "maker@jci"))
                .isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test
    void reject_pendingRequest_setsRejectedStatus() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        PostCreationRequestResponse resp = service.reject(1L, 0L, "not valid", "checker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.REJECTED);
        assertThat(resp.reviewRemarks()).isEqualTo("not valid");
        verify(postMasterRepository, never()).save(any());
    }

    // ---------------------------------------------------------------- withdraw

    @Test
    void withdraw_byNonSubmitter_throwsBusinessRule() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.withdraw(1L, "otheruser@jci"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("original submitter");
    }

    @Test
    void withdraw_bySubmitter_setsWithdrawnStatus() {
        PostCreationRequest request = buildPendingRequest(PostCreationRequestType.CREATE_POST);
        when(requestRepository.findById(1L)).thenReturn(Optional.of(request));

        PostCreationRequestResponse resp = service.withdraw(1L, "maker@jci");

        assertThat(resp.status()).isEqualTo(PostCreationRequestStatus.WITHDRAWN);
    }

    // ---------------------------------------------------------------- helpers

    private PostCreationRequestDto createPostDto() {
        return new PostCreationRequestDto(
                PostCreationRequestType.CREATE_POST, null,
                "Chief Manager Finance", 10L, 20L, null, null, "E3", true,
                LocalDate.now(), "ORDER-2026-001", "New sanctioned post required",
                null, null, null, null, "TEMPORARY_UNALLOCATED",
                "Test fixture: sanctioned-group reconciliation is pending.");
    }

    private PostCreationRequest buildPendingRequest(PostCreationRequestType type) {
        PostCreationRequest r = new PostCreationRequest(
                "PCRQ-2026-000001", type, null, "Finance Manager",
                dept, desig, null, null, "HO", "E3",
                true, LocalDate.now(), "ORD-001", "Needed", "maker@jci");
        ReflectionTestUtils.setField(r, "id", 1L);
        ReflectionTestUtils.setField(r, "version", 0L);
        return r;
    }
}
