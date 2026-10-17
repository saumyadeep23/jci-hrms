package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.dto.PersonalFileCapabilities;
import in.gov.jci.hrms.dto.PersonalFileDocumentResponse;
import in.gov.jci.hrms.dto.PersonalFileVersionResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.CurrentEmployeeResolver;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.testsupport.PersonalFileFixture;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

/**
 * P2 lifecycle rules at the service boundary: initial upload (A), replacement upload (B/E/F/G), capability model (I), history (N), historical access (K/L),
 * SYSTEM_ADMIN non-bypass (J). Deterministic, no database: PostgreSQL behaviour is proven separately in PersonalFileLifecycleIT.
 */
@ExtendWith(MockitoExtension.class)
class PersonalFileLifecycleServiceTest {
    static final long SUBJECT_ID = 2801L, HR_ID = 2802L, OTHER_ID = 2900L;
    static final byte[] PDF = "%PDF-1.4 replacement".getBytes();

    @Mock EmployeeRepository employees; @Mock EmployeeDocumentRepository documents; @Mock DocumentTypeRepository types; @Mock DocumentVisibilityRuleRepository rules;
    @Mock DocumentStorageService storage; @Mock RbacSecurity rbac; @Mock AuditLogRecorder audit; @Mock CurrentEmployeeResolver resolver; @Mock PersonalFileSecurityAdmissionService admission; @Mock PersonalFilePrivacyNoticeService privacy; @Mock PersonalFileSecurityIntakeService intakes; @Mock EmployeeDocumentDispositionRepository dispositions; @Mock Authentication auth;
    PersonalFileService service;
    Employee subject, hr, other; DocumentType type; UUID chain;
    EmployeeDocument v1;

    @BeforeEach void setUp() {
        admission = mock(PersonalFileSecurityAdmissionService.class);
        service = new PersonalFileService(employees, documents, types, rules, storage, rbac, audit, resolver, admission, privacy, intakes, dispositions);
        subject = PersonalFileFixture.employee(SUBJECT_ID, "SUBJECT"); hr = PersonalFileFixture.employee(HR_ID, "HR1"); other = PersonalFileFixture.employee(OTHER_ID, "OTHER");
        type = PersonalFileFixture.type(5L, true); chain = UUID.randomUUID();
        v1 = PersonalFileFixture.version(11L, 7L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, true, hr);
    }

    // ---------- helpers ----------
    private EmployeeDocument assign(EmployeeDocument d, long id) { org.springframework.test.util.ReflectionTestUtils.setField(d, "id", id); org.springframework.test.util.ReflectionTestUtils.setField(d, "version", 0L); return d; }
    private void actAs(Long employeeId) { when(resolver.currentEmployeeId(auth)).thenReturn(employeeId); }
    private void allowRule(DocumentActorClass c, boolean m, boolean p, boolean d) { when(rules.findByDocumentTypeIdAndActorClass(5L, c)).thenReturn(Optional.of(new DocumentVisibilityRule(type, c, m, p, d))); }
    /** Complete only the prerequisites for an upload/replacement path; callers add path-specific deviations afterwards. */
    private void replacementAuthorizationAndSource() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(true);
    }
    private void replacementSourceV1() { when(documents.findById(11L)).thenReturn(Optional.of(v1)); allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true); }

    @Test void executedGovernedPurgeDeniesPreviewAndDownloadWhilePreservingMetadata() {
        actAs(SUBJECT_ID); when(documents.findById(11L)).thenReturn(Optional.of(v1));
        when(dispositions.existsByDocumentIdAndStatus(11L, DocumentDispositionStatus.EXECUTED)).thenReturn(true);
        assertThatThrownBy(() -> service.readable(auth, SUBJECT_ID, 11L, DocumentAccessAction.PREVIEW)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_CONTENT_PURGED");
        assertThatThrownBy(() -> service.readable(auth, SUBJECT_ID, 11L, DocumentAccessAction.DOWNLOAD)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_CONTENT_PURGED");
    }
    private void replacementChain(EmployeeDocument source, List<EmployeeDocument> versions) {
        when(documents.findById(source.getId())).thenReturn(Optional.of(source)); when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(source.getLogicalDocumentId())).thenReturn(new ArrayList<>(versions));
    }
    private void validReplacementAcknowledgement() { doNothing().when(privacy).requireAndConsume(eq(auth), eq(SUBJECT_ID), any(UUID.class), eq(SecurityAdmissionSource.REPLACEMENT)); }
    private void successfulAdmission() {
        doAnswer(i -> { SecurityAdmissionRequest r=i.getArgument(0); return new SecurityAdmissionResult(SecurityAdmissionOutcome.ADMITTED,r.content(),r.declaredMimeType(),r.safeFilename(),null,"NONE"); }).when(admission).admit(any());
    }
    private void replacementPersistence() { when(employees.findById(HR_ID)).thenReturn(Optional.of(hr)); when(documents.saveAndFlush(any(EmployeeDocument.class))).thenAnswer(i -> assign(i.getArgument(0), 12L)); }
    private void authorizedInitialUploadPath() {
        when(employees.findById(SUBJECT_ID)).thenReturn(Optional.of(subject)); when(employees.findById(HR_ID)).thenReturn(Optional.of(hr));
        when(types.findByCodeIgnoreCaseAndActiveTrue("ID_PROOF5")).thenReturn(Optional.of(type)); when(documents.save(any(EmployeeDocument.class))).thenAnswer(i -> assign(i.getArgument(0), 20L));
        actAs(HR_ID); doAnswer(i -> { SecurityAdmissionRequest r=i.getArgument(0); return new SecurityAdmissionResult(SecurityAdmissionOutcome.ADMITTED,r.content(),r.declaredMimeType(),r.safeFilename(),null,"NONE"); }).when(admission).admit(any());
    }
    private void authorizedReadPath() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(true);
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
    }
    private MockMultipartFile pdf() { return new MockMultipartFile("file", "new.pdf", "application/pdf", PDF); }
    private PersonalFileDocumentResponse replace(Long asEmployeeUrlId, Long sourceId, Long expected) { return service.replace(auth, asEmployeeUrlId, sourceId, expected, null, pdf(), null, null, null, UUID.randomUUID()); }
    private void successfulReplacementOfV1() { replacementAuthorizationAndSource(); replacementSourceV1(); replacementChain(v1, List.of(v1)); validReplacementAcknowledgement(); successfulAdmission(); replacementPersistence(); }
    private EmployeeDocument v2(DocumentVerificationStatus s) { return PersonalFileFixture.version(12L, 3L, subject, type, chain, 2, s, false, hr); }

    @ParameterizedTest
    @EnumSource(value = SecurityAdmissionOutcome.class, names = {"REJECTED_MALWARE", "REJECTED_SECURITY", "REVIEW_REQUIRED", "PROCESSING_FAILED"})
    void unsafeReplacementAdmission_preservesVerifiedCurrentV1_andNeverCreatesOrdinaryV2(SecurityAdmissionOutcome outcome) throws Exception {
        replacementAuthorizationAndSource(); replacementSourceV1(); replacementChain(v1, List.of(v1)); validReplacementAcknowledgement();
        doReturn(new SecurityAdmissionResult(outcome, null, null, null, "TEST_" + outcome, null)).when(admission).admit(any());

        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessage("PERSONAL_FILE_SECURITY_" + outcome.name());

        assertThat(v1.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED);
        assertThat(v1.isCurrentVersion()).isTrue();
        assertThat(v1.getSupersededAt()).isNull();
        verify(documents, never()).saveAndFlush(argThat(d -> d != v1));
        verify(storage, never()).store(anyString(), any());
    }

    @Test void suspiciousScannerResult_preservesV1() throws Exception { assertUnsafeReplacement(SecurityAdmissionOutcome.REJECTED_SECURITY, "SCANNER_SUSPICIOUS"); }
    @Test void scannerUnavailable_preservesV1() throws Exception { assertUnsafeReplacement(SecurityAdmissionOutcome.REJECTED_SECURITY, "SCANNER_UNAVAILABLE"); }
    @Test void redactionFailure_preservesV1() throws Exception { assertUnsafeReplacement(SecurityAdmissionOutcome.REJECTED_SECURITY, "REDACTION_FAILED"); }
    @Test void redactionReviewRequired_preservesV1() throws Exception { assertUnsafeReplacement(SecurityAdmissionOutcome.REVIEW_REQUIRED, "REDACTION_REVIEW_REQUIRED"); }
    private void assertUnsafeReplacement(SecurityAdmissionOutcome outcome, String reason) throws Exception {
        replacementAuthorizationAndSource(); replacementSourceV1(); replacementChain(v1, List.of(v1)); validReplacementAcknowledgement();
        doReturn(new SecurityAdmissionResult(outcome, null, null, null, reason, null)).when(admission).admit(any());
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(BusinessRuleViolationException.class);
        assertThat(v1.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED); assertThat(v1.isCurrentVersion()).isTrue(); assertThat(v1.getSupersededAt()).isNull();
        verify(documents, never()).saveAndFlush(any(EmployeeDocument.class)); verify(storage, never()).store(anyString(), any());
    }

    // ---------- A. initial version ----------
    @Test void initialUpload_createsServerControlledChainAtVersion1_pendingAndNotCurrent() throws Exception {
        authorizedInitialUploadPath();
        PersonalFileDocumentResponse r = service.upload(auth, SUBJECT_ID, "ID_PROOF5", null, pdf(), null, null, null, UUID.randomUUID());
        ArgumentCaptor<EmployeeDocument> saved = ArgumentCaptor.forClass(EmployeeDocument.class);
        verify(documents).save(saved.capture());
        EmployeeDocument d = saved.getValue();
        assertThat(d.getVersionNumber()).isEqualTo(1);
        assertThat(d.getLogicalDocumentId()).isNotNull().isNotEqualTo(chain);
        assertThat(d.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.PENDING);
        assertThat(d.isCurrentVersion()).isFalse();
        assertThat(d.getUploadedBy().getId()).isEqualTo(HR_ID);   // actor recorded server-side; the subject remains the document's employee
        assertThat(d.getEmployee().getId()).isEqualTo(SUBJECT_ID);
        assertThat(r.lifecycleState()).isEqualTo("PENDING_INITIAL");
        verify(storage).store(anyString(), any(byte[].class));
    }

    // ---------- B. replacement ----------
    @Test void replacement_createsPendingNonCurrentV2_andLeavesV1VerifiedCurrentAndUntouched() throws Exception {
        successfulReplacementOfV1();
        String v1Key = v1.getFileS3Key(); String v1Sha = v1.getSha256();
        PersonalFileDocumentResponse r = replace(SUBJECT_ID, 11L, 7L);
        ArgumentCaptor<EmployeeDocument> saved = ArgumentCaptor.forClass(EmployeeDocument.class);
        verify(documents).saveAndFlush(saved.capture());
        EmployeeDocument v2 = saved.getValue();
        assertThat(v2.getVersionNumber()).isEqualTo(2);
        assertThat(v2.getLogicalDocumentId()).isEqualTo(chain);
        assertThat(v2.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.PENDING);
        assertThat(v2.isCurrentVersion()).isFalse();
        assertThat(v2.getUploadedBy().getId()).isEqualTo(HR_ID);
        assertThat(r.lifecycleState()).isEqualTo("PENDING_REPLACEMENT");
        assertThat(r.replacementPending()).isTrue();
        // V1 stays authoritative and its binary identity is untouched
        assertThat(v1.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED);
        assertThat(v1.isCurrentVersion()).isTrue(); assertThat(v1.isSuperseded()).isFalse();
        assertThat(v1.getFileS3Key()).isEqualTo(v1Key); assertThat(v1.getSha256()).isEqualTo(v1Sha);
        // a NEW storage object through the vault-backed storage service; never V1's key
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storage, times(1)).store(key.capture(), any(byte[].class));
        assertThat(key.getValue()).isNotEqualTo(v1Key).isEqualTo(v2.getFileS3Key());
        verify(storage, never()).read(any());
    }

    @Test void replacement_auditsActorAndSubjectSeparately_withoutBinaryOrStorageDetail() {
        successfulReplacementOfV1();
        replace(SUBJECT_ID, 11L, 7L);
        verify(audit).record(eq("EmployeeDocument"), eq(12L), eq(AuditAction.CREATE), isNull(), argThat((Map<String, Object> after) ->
                "DOCUMENT_REPLACEMENT_UPLOAD".equals(after.get("action")) && Long.valueOf(HR_ID).equals(after.get("actorEmployeeId")) && Long.valueOf(SUBJECT_ID).equals(after.get("subjectEmployeeId"))
                        && Integer.valueOf(2).equals(after.get("versionNumber")) && Long.valueOf(11L).equals(after.get("replacesDocumentId"))
                        && !after.containsKey("fileS3Key") && !after.containsKey("sha256") && !after.containsKey("dek") && !after.containsKey("nonce")));
    }

    @Test void employeeMayReplaceOwnVisibleDocument_asSelf() {
        actAs(SUBJECT_ID); when(documents.findById(11L)).thenReturn(Optional.of(v1)); allowRule(DocumentActorClass.SELF, true, true, true);
        replacementChain(v1, List.of(v1)); validReplacementAcknowledgement(); successfulAdmission();
        when(employees.findById(SUBJECT_ID)).thenReturn(Optional.of(subject));
        when(documents.saveAndFlush(any(EmployeeDocument.class))).thenAnswer(i -> assign(i.getArgument(0), 12L));
        PersonalFileDocumentResponse r = replace(SUBJECT_ID, 11L, 7L);
        assertThat(r.versionNumber()).isEqualTo(2);
        verify(rbac, never()).hasPermissionInScope(any(), eq(RbacPermission.PERSONAL_FILE_UPLOAD), any());   // SELF path does not need HR authority
    }

    // ---------- E. one pending replacement per chain ----------
    @Test void secondConflictingPendingReplacement_isRejectedWith409_andNothingIsStored() throws Exception {
        replacementAuthorizationAndSource();
        EmployeeDocument pending = v2(DocumentVerificationStatus.PENDING);
        when(documents.findById(11L)).thenReturn(Optional.of(v1));
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(v1, pending)));
        when(documents.findById(12L)).thenReturn(Optional.of(pending));
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        assertThatThrownBy(() -> replace(SUBJECT_ID, 12L, 3L)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_PENDING_REPLACEMENT_EXISTS");
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_PENDING_REPLACEMENT_EXISTS");
        verify(documents, never()).saveAndFlush(any()); verify(storage, never()).store(any(), any());
    }

    // ---------- F. version number is server-allocated ----------
    @Test void versionNumberIsAllocatedFromTheChainHead_afterARejectedReplacement() {
        replacementAuthorizationAndSource(); validReplacementAcknowledgement(); successfulAdmission(); replacementPersistence();
        EmployeeDocument rejected = v2(DocumentVerificationStatus.REJECTED);
        when(documents.findById(12L)).thenReturn(Optional.of(rejected));
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(v1, rejected)));
        PersonalFileDocumentResponse r = replace(SUBJECT_ID, 12L, 3L);
        assertThat(r.versionNumber()).isEqualTo(3);
        assertThat(r.logicalDocumentId()).isEqualTo(chain.toString());
        assertThat(v1.isCurrentVersion()).isTrue();   // V1 still current while V3 is pending
    }

    @Test void controllerContractCarriesNoVersionChainOrLifecycleInput() throws Exception {
        // The service signature is the API surface the controller binds: no chain id, version number, current/superseded/status parameters exist.
        var replaceMethod = Arrays.stream(PersonalFileService.class.getDeclaredMethods()).filter(m -> m.getName().equals("replace") && m.getParameterCount() == 10).findFirst().orElseThrow();
        assertThat(Arrays.stream(replaceMethod.getParameterTypes()).map(Class::getSimpleName)).containsExactly("Authentication", "Long", "Long", "Long", "String", "MultipartFile", "LocalDate", "LocalDate", "LocalDate", "UUID");
    }

    // ---------- G. chain identity / BOLA ----------
    @Test void replacementCannotTargetAnotherEmployeesDocument_orMismatchedEmployeePath() throws Exception {
        // First subcase reaches the document-boundary after valid HR scope; second must stop at the exact other-employee scope check.
        replacementAuthorizationAndSource();
        EmployeeDocument foreign = PersonalFileFixture.version(31L, 1L, other, type, UUID.randomUUID(), 1, DocumentVerificationStatus.VERIFIED, true, hr);
        when(documents.findById(31L)).thenReturn(Optional.of(foreign));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 31L, 1L)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_DOCUMENT_NOT_FOUND");
        when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, OTHER_ID)).thenReturn(false);
        assertThatThrownBy(() -> replace(OTHER_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);   // HR has no scope over OTHER: denied before any document lookup
        verify(documents, never()).findById(eq(11L)); verify(documents, never()).saveAndFlush(any()); verify(storage, never()).store(any(), any());
    }

    @Test void chainContainingAForeignEmployeesVersionFailsClosed() {
        replacementAuthorizationAndSource();
        EmployeeDocument poisoned = PersonalFileFixture.version(13L, 1L, other, type, chain, 2, DocumentVerificationStatus.REJECTED, false, hr);
        when(documents.findById(11L)).thenReturn(Optional.of(v1));
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(v1, poisoned)));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_CHAIN_INVALID");
        verify(documents, never()).saveAndFlush(any());
    }

    // ---------- replacement failure modes ----------
    @Test void staleSourceVersion_isAConflict() {
        replacementAuthorizationAndSource();
        EmployeeDocument historicalSource = PersonalFileFixture.version(11L, 7L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, false, hr);
        EmployeeDocument currentHead = PersonalFileFixture.version(12L, 3L, subject, type, chain, 2, DocumentVerificationStatus.VERIFIED, true, hr);
        when(documents.findById(11L)).thenReturn(Optional.of(historicalSource));
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(List.of(historicalSource, currentHead));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 6L)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_STALE_REPLACEMENT");
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, null)).isInstanceOf(ConcurrencyConflictException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void sourceThatIsNotTheLatestVersion_isRefused() {
        replacementAuthorizationAndSource();
        EmployeeDocument historicalSource = PersonalFileFixture.version(11L, 7L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, false, hr);
        EmployeeDocument currentHead = PersonalFileFixture.version(12L, 3L, subject, type, chain, 2, DocumentVerificationStatus.VERIFIED, true, hr);
        when(documents.findById(11L)).thenReturn(Optional.of(historicalSource));
        when(rules.findByDocumentTypeIdAndActorClass(5L, DocumentActorClass.HR_IN_SCOPE)).thenReturn(Optional.of(new DocumentVisibilityRule(type, DocumentActorClass.HR_IN_SCOPE, true, true, true)));
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(historicalSource, currentHead)));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_REPLACEMENT_SOURCE_NOT_LATEST");
    }

    @Test void supersededSourceIsNeverAReplacementBase() {
        replacementAuthorizationAndSource();
        EmployeeDocument superseded = PersonalFileFixture.version(21L, 2L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, false, hr);
        EmployeeDocument head = PersonalFileFixture.version(22L, 2L, subject, type, chain, 2, DocumentVerificationStatus.VERIFIED, true, hr);
        when(documents.findById(21L)).thenReturn(Optional.of(superseded));
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(superseded, head)));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 21L, 2L)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_REPLACEMENT_SOURCE_NOT_LATEST");
    }

    @Test void documentTypePolicyThatForbidsVersioning_blocksReplacement() {
        replacementAuthorizationAndSource();
        DocumentType closed = PersonalFileFixture.type(5L, false);
        EmployeeDocument doc = PersonalFileFixture.version(11L, 7L, subject, closed, chain, 1, DocumentVerificationStatus.VERIFIED, true, hr);
        when(documents.findById(11L)).thenReturn(Optional.of(doc));
        allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_REPLACEMENT_NOT_ALLOWED_FOR_TYPE");
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void legacyDocumentWithoutTypeOrChain_isNotReplaceable() {
        replacementAuthorizationAndSource();
        EmployeeDocument legacy = new EmployeeDocument(subject, DocumentCategory.OTHER, "legacy", "legacy/key");
        org.springframework.test.util.ReflectionTestUtils.setField(legacy, "id", 40L);
        when(documents.findById(40L)).thenReturn(Optional.of(legacy));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 40L, 0L)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_REPLACEMENT_NOT_APPLICABLE");
    }

    @Test void initialPendingDocumentCannotBeReplaced_itMustBeDecidedFirst() {
        replacementAuthorizationAndSource();
        EmployeeDocument pendingV1 = PersonalFileFixture.version(11L, 7L, subject, type, chain, 1, DocumentVerificationStatus.PENDING, false, hr);
        when(documents.findById(11L)).thenReturn(Optional.of(pendingV1)); allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true); when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(pendingV1)));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_PENDING_REPLACEMENT_EXISTS");
    }

    @Test void rejectedInitialVersion_maybeReplacedByACorrectedUpload() {
        replacementAuthorizationAndSource(); validReplacementAcknowledgement(); successfulAdmission(); replacementPersistence();
        EmployeeDocument rejectedV1 = PersonalFileFixture.version(11L, 7L, subject, type, chain, 1, DocumentVerificationStatus.REJECTED, false, hr);
        when(documents.findById(11L)).thenReturn(Optional.of(rejectedV1)); allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true); when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(rejectedV1)));
        assertThat(replace(SUBJECT_ID, 11L, 7L).versionNumber()).isEqualTo(2);
    }

    @Test void storageFailure_abortsAfterTheVersionRowWasAttempted_andWritesNoAudit() throws Exception {
        successfulReplacementOfV1();
        doThrow(new IOException("disk")).when(storage).store(anyString(), any(byte[].class));
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_STORE_FAILED");   // RuntimeException => @Transactional rolls the V2 row back
        verify(audit, never()).record(any(), any(), any(), any(), any());
        assertThat(v1.isCurrentVersion()).isTrue();
    }

    // ---------- J/K/L. authorisation of replacement ----------
    @Test void systemAdminWithoutBusinessGrant_isDeniedReplacement() throws Exception {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(false);   // no SYSTEM_ADMIN bypass
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any()); verify(storage, never()).store(any(), any());
    }

    @Test void outOfScopeHr_andCrossEmployeeEmployee_areDenied() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(false);
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);
        actAs(OTHER_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(false);
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void unresolvedActor_failsClosed() {
        actAs(null);
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.list(SUBJECT_ID, auth)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.history(SUBJECT_ID, 11L, auth)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.readable(auth, SUBJECT_ID, 11L, DocumentAccessAction.PREVIEW)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void selfWithoutMetadataVisibility_cannotReplaceOrSeeHistory() {
        when(documents.findById(11L)).thenReturn(Optional.of(v1));
        actAs(SUBJECT_ID); allowRule(DocumentActorClass.SELF, false, false, false);
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.history(SUBJECT_ID, 11L, auth)).isInstanceOf(AccessDeniedException.class);
        when(rules.findByDocumentTypeIdAndActorClass(5L, DocumentActorClass.SELF)).thenReturn(Optional.empty());   // missing policy => deny
        assertThatThrownBy(() -> replace(SUBJECT_ID, 11L, 7L)).isInstanceOf(AccessDeniedException.class);
    }

    // ---------- I. capability model ----------
    private PersonalFileCapabilities capsOf(long docId) { return service.list(SUBJECT_ID, auth).stream().filter(x -> x.id() == docId).findFirst().orElseThrow().capabilities(); }
    private void listContains(EmployeeDocument... docs) { when(documents.findByEmployeeIdAndDocumentTypeIsNotNullOrderByUploadedAtDesc(SUBJECT_ID)).thenReturn(List.of(docs)); }

    @Test void capabilities_hrInScopeOnCurrentVerifiedHead_canUploadNewVersionButNotVerify() {
        authorizedReadPath(); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(true);
        listContains(v1);
        PersonalFileCapabilities c = capsOf(11L);
        assertThat(c).isEqualTo(new PersonalFileCapabilities(true, true, true, false, false, true, true));
    }

    @Test void capabilities_pendingReplacement_hrWithVerifyPermission_canVerifyAndReject_butCannotUploadAnother_andV1IsNotAHead() {
        authorizedReadPath(); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VERIFY, SUBJECT_ID)).thenReturn(true);
        EmployeeDocument pending = v2(DocumentVerificationStatus.PENDING);
        listContains(pending, v1);
        PersonalFileCapabilities pc = capsOf(12L), v1c = capsOf(11L);
        assertThat(pc.canVerify()).isTrue(); assertThat(pc.canReject()).isTrue(); assertThat(pc.canUploadReplacement()).isFalse();
        assertThat(v1c.canVerify()).isFalse(); assertThat(v1c.canUploadReplacement()).isFalse();
    }

    @Test void capabilities_hrWithoutVerifyPermission_neverCanVerify() {
        authorizedReadPath(); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VERIFY, SUBJECT_ID)).thenReturn(false);
        listContains(v2(DocumentVerificationStatus.PENDING), v1);
        assertThat(capsOf(12L).canVerify()).isFalse(); assertThat(capsOf(12L).canReject()).isFalse();
    }

    @Test void capabilities_hrWithoutUploadPermission_cannotUploadNewVersion() {
        authorizedReadPath(); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(false);
        listContains(v1);
        assertThat(capsOf(11L).canUploadReplacement()).isFalse();
    }

    @Test void capabilities_selfDecisionProhibited_andPreviewDownloadFollowPolicyIndependently() {
        actAs(SUBJECT_ID);
        actAs(SUBJECT_ID); allowRule(DocumentActorClass.SELF, true, true, false);   // metadata + preview, NO download
        listContains(v2(DocumentVerificationStatus.PENDING), v1);
        PersonalFileCapabilities c = capsOf(12L);
        assertThat(c.canVerify()).isFalse(); assertThat(c.canReject()).isFalse();     // employee may never decide their own document
        assertThat(c.canViewMetadata()).isTrue(); assertThat(c.canPreview()).isTrue(); assertThat(c.canDownload()).isFalse();
    }

    @Test void capabilities_metadataDoesNotImplyPreview_previewDoesNotImplyDownload() {
        actAs(SUBJECT_ID);
        actAs(SUBJECT_ID); allowRule(DocumentActorClass.SELF, true, false, false);
        listContains(v1);
        PersonalFileCapabilities c = capsOf(11L);
        assertThat(c.canViewMetadata()).isTrue(); assertThat(c.canPreview()).isFalse(); assertThat(c.canDownload()).isFalse(); assertThat(c.canViewVersionHistory()).isTrue();
    }

    @Test void capabilities_typePolicyClosingVersioning_removesUploadNewVersion() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(true); allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        DocumentType closed = PersonalFileFixture.type(5L, false);
        EmployeeDocument doc = PersonalFileFixture.version(11L, 7L, subject, closed, chain, 1, DocumentVerificationStatus.VERIFIED, true, hr);
        listContains(doc);
        assertThat(capsOf(11L).canUploadReplacement()).isFalse();
    }

    @Test void capabilities_rejectedHead_allowsCorrectedUploadOnlyOnTheHead() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(true); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_UPLOAD, SUBJECT_ID)).thenReturn(true); allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        EmployeeDocument rejected = v2(DocumentVerificationStatus.REJECTED);
        listContains(rejected, v1);
        assertThat(capsOf(12L).canUploadReplacement()).isTrue();
        assertThat(capsOf(11L).canUploadReplacement()).isFalse();
    }

    @Test void capabilities_invisibleVersionsAreNotListedAtAll() {
        authorizedReadPath();
        allowRule(DocumentActorClass.HR_IN_SCOPE, false, false, false);
        listContains(v1);
        assertThat(service.list(SUBJECT_ID, auth)).isEmpty();
    }

    @Test void list_isDeniedToAnActorWithoutScope_evenWithSystemAdminRole() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(false);
        assertThatThrownBy(() -> service.list(SUBJECT_ID, auth)).isInstanceOf(AccessDeniedException.class);
    }

    // ---------- N. version history ----------
    @Test void history_returnsEveryVersionNewestFirst_withUnambiguousCurrent_forHr() {
        authorizedReadPath(); when(documents.findById(11L)).thenReturn(Optional.of(v1));
        EmployeeDocument pending = v2(DocumentVerificationStatus.PENDING);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberDesc(chain)).thenReturn(List.of(pending, v1));
        List<PersonalFileVersionResponse> h = service.history(SUBJECT_ID, 11L, auth);
        assertThat(h).extracting(PersonalFileVersionResponse::versionNumber).containsExactly(2, 1);
        assertThat(h).extracting(PersonalFileVersionResponse::lifecycleState).containsExactly("PENDING_REPLACEMENT", "CURRENT_VERIFIED");
        assertThat(h.stream().filter(PersonalFileVersionResponse::currentVersion)).hasSize(1);
        assertThat(h.get(1).decidedByEmployeeCode()).isEqualTo("HR1");            // HR in scope sees decision identity
        assertThat(h.get(1).sha256()).isEqualTo("sha-11");
        assertThat(h.get(0).decidedAt()).isNull();                                // undecided: nothing to expose
    }

    @Test void history_supersededAndRejectedStatesAreDistinguishable() {
        authorizedReadPath();
        EmployeeDocument superseded = PersonalFileFixture.version(21L, 2L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, false, hr);
        EmployeeDocument current = PersonalFileFixture.version(22L, 2L, subject, type, chain, 2, DocumentVerificationStatus.VERIFIED, true, hr);
        EmployeeDocument rejected = PersonalFileFixture.version(23L, 2L, subject, type, chain, 3, DocumentVerificationStatus.REJECTED, false, hr);
        when(documents.findById(22L)).thenReturn(Optional.of(current));
        when(documents.findByLogicalDocumentIdOrderByVersionNumberDesc(chain)).thenReturn(List.of(rejected, current, superseded));
        assertThat(service.history(SUBJECT_ID, 22L, auth)).extracting(PersonalFileVersionResponse::lifecycleState).containsExactly("REJECTED", "CURRENT_VERIFIED", "SUPERSEDED");
    }

    @Test void history_forTheEmployee_hidesDecisionIdentityRemarksAndFingerprint() {
        actAs(SUBJECT_ID); when(documents.findById(11L)).thenReturn(Optional.of(v1)); allowRule(DocumentActorClass.SELF, true, false, false);
        actAs(SUBJECT_ID);
        EmployeeDocument rejected = v2(DocumentVerificationStatus.REJECTED);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberDesc(chain)).thenReturn(List.of(rejected, v1));
        for (PersonalFileVersionResponse v : service.history(SUBJECT_ID, 11L, auth)) {
            assertThat(v.decidedByEmployeeCode()).isNull(); assertThat(v.decisionRemarks()).isNull(); assertThat(v.sha256()).isNull(); assertThat(v.uploadedByEmployeeCode()).isNull();
        }
    }

    @Test void history_neverExposesStoragePathKeysOrCryptoMaterial() {
        for (RecordComponent c : PersonalFileVersionResponse.class.getRecordComponents()) {
            assertThat(c.getName().toLowerCase()).doesNotContain("s3", "storage", "path", "dek", "kek", "nonce", "secret");
        }
        assertThat(Arrays.stream(PersonalFileVersionResponse.class.getRecordComponents()).map(RecordComponent::getName)).doesNotContain("fileS3Key");
    }

    @Test void history_isDeniedOutOfScope_andForCrossEmployeeDocumentIds() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(true);
        EmployeeDocument foreign = PersonalFileFixture.version(31L, 1L, other, type, UUID.randomUUID(), 1, DocumentVerificationStatus.VERIFIED, true, hr);
        when(documents.findById(31L)).thenReturn(Optional.of(foreign));
        assertThatThrownBy(() -> service.history(SUBJECT_ID, 31L, auth)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_DOCUMENT_NOT_FOUND");
        when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(false);
        assertThatThrownBy(() -> service.history(SUBJECT_ID, 11L, auth)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).findByLogicalDocumentIdOrderByVersionNumberDesc(any());
    }

    @Test void history_policyThatHidesConfidentialMetadataFromTheEmployee_isHonoured() {
        when(documents.findById(11L)).thenReturn(Optional.of(v1));
        actAs(SUBJECT_ID); allowRule(DocumentActorClass.SELF, false, false, false);
        assertThatThrownBy(() -> service.history(SUBJECT_ID, 11L, auth)).isInstanceOf(AccessDeniedException.class);
    }

    // ---------- historical preview / download ----------
    @Test void historicalVersion_previewAndDownload_reapplyPolicyAndScope() {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(true); allowRule(DocumentActorClass.HR_IN_SCOPE, true, true, true);
        EmployeeDocument superseded = PersonalFileFixture.version(21L, 2L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, false, hr);
        when(documents.findById(21L)).thenReturn(Optional.of(superseded));
        assertThat(service.readable(auth, SUBJECT_ID, 21L, DocumentAccessAction.DOWNLOAD)).isSameAs(superseded);   // HR in scope, policy permits
        actAs(SUBJECT_ID); allowRule(DocumentActorClass.SELF, true, false, false);                               // employee: metadata only
        assertThatThrownBy(() -> service.readable(auth, SUBJECT_ID, 21L, DocumentAccessAction.PREVIEW)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.readable(auth, SUBJECT_ID, 21L, DocumentAccessAction.DOWNLOAD)).isInstanceOf(AccessDeniedException.class);
    }

    @Test void historicalVersion_isNotReachableThroughAnotherEmployeesPath_orWithoutScope() throws Exception {
        actAs(HR_ID); when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, OTHER_ID)).thenReturn(false);
        assertThatThrownBy(() -> service.readable(auth, OTHER_ID, 21L, DocumentAccessAction.PREVIEW)).isInstanceOf(AccessDeniedException.class);   // HR has no scope over OTHER
        when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VIEW, SUBJECT_ID)).thenReturn(false);
        assertThatThrownBy(() -> service.readable(auth, SUBJECT_ID, 21L, DocumentAccessAction.PREVIEW)).isInstanceOf(AccessDeniedException.class);
        verify(storage, never()).read(any() );
    }
}
