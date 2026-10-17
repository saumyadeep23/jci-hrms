package in.gov.jci.hrms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import in.gov.jci.hrms.audit.AuditLogRecorder;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.security.CurrentEmployeeResolver;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.testsupport.PersonalFileFixture;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

/**
 * P2 verification of a REPLACEMENT through the one and only P1 verification path (no second service): supersession on Verify, V1 untouched on Reject, ordering of the
 * two writes, audit attribution, self-decision. The transactional/DB proof (no double-current, rollback) is PersonalFileLifecycleIT on PostgreSQL 16.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PersonalFileReplacementVerificationTest {
    @Mock EmployeeDocumentRepository documents; @Mock EmployeeRepository employees; @Mock RbacSecurity rbac; @Mock AuditLogRecorder audit; @Mock CurrentEmployeeResolver resolver; @Mock Authentication auth;
    PersonalFileVerificationService service;
    Employee subject, verifier; DocumentType type; UUID chain; EmployeeDocument v1, v2;

    @BeforeEach void setUp() {
        service = new PersonalFileVerificationService(documents, employees, rbac, audit, resolver);
        subject = PersonalFileFixture.employee(2801L, "SUBJECT"); verifier = PersonalFileFixture.employee(2802L, "VERIFIER");
        type = PersonalFileFixture.type(5L, true); chain = UUID.randomUUID();
        v1 = PersonalFileFixture.version(11L, 7L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, true, verifier);
        v2 = PersonalFileFixture.version(12L, 3L, subject, type, chain, 2, DocumentVerificationStatus.PENDING, false, verifier);
        when(documents.findById(11L)).thenReturn(Optional.of(v1)); when(documents.findById(12L)).thenReturn(Optional.of(v2));
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(v1, v2)));
        when(documents.saveAndFlush(any(EmployeeDocument.class))).thenAnswer(i -> i.getArgument(0));
        when(resolver.currentEmployeeId(auth)).thenReturn(2802L); when(employees.findById(2802L)).thenReturn(Optional.of(verifier));
        when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VERIFY, 2801L)).thenReturn(true);
    }

    // ---------- C. verify replacement => supersession ----------
    @Test void verifyingV2_makesV2CurrentVerified_andSupersedesV1_inOneOrderedTransaction() {
        String v1Key = v1.getFileS3Key(); String v1Sha = v1.getSha256();
        service.verifyDocument(12L, 3L, "ok", auth);
        assertThat(v2.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED); assertThat(v2.isCurrentVersion()).isTrue(); assertThat(v2.isSuperseded()).isFalse();
        assertThat(v1.isCurrentVersion()).isFalse(); assertThat(v1.isSuperseded()).isTrue(); assertThat(v1.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED);   // history retained
        assertThat(v1.getFileS3Key()).isEqualTo(v1Key); assertThat(v1.getSha256()).isEqualTo(v1Sha);
        assertThat(java.util.stream.Stream.of(v1, v2).filter(EmployeeDocument::isCurrentVersion)).hasSize(1);
        // the partial unique index admits one current version: V1's current flag must be cleared and flushed BEFORE V2 is promoted
        InOrder order = inOrder(documents);
        order.verify(documents).lockChain(chain);
        order.verify(documents).saveAndFlush(v1);
        order.verify(documents).saveAndFlush(v2);
    }

    @Test void verifyingV2_locksTheChainBeforeAnyStateChange_andStillHonoursTheStaleCheck() {
        assertThatThrownBy(() -> service.verifyDocument(12L, 2L, null, auth)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_STALE_DECISION");
        verify(documents).lockChain(chain);
        assertThat(v1.isCurrentVersion()).isTrue(); assertThat(v2.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.PENDING);
        verify(documents, never()).saveAndFlush(any());
    }

    // ---------- D. reject replacement => V1 preserved ----------
    @Test void rejectingV2_marksItRejectedNonCurrent_andLeavesV1VerifiedCurrentUntouched() {
        long v1VersionBefore = v1.getVersion();
        service.rejectDocument(12L, 3L, "photocopy is not legible", auth);
        assertThat(v2.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.REJECTED); assertThat(v2.isCurrentVersion()).isFalse(); assertThat(v2.isVerified()).isFalse();
        assertThat(v1.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED); assertThat(v1.isCurrentVersion()).isTrue(); assertThat(v1.isSuperseded()).isFalse();
        assertThat(v1.getVersion()).isEqualTo(v1VersionBefore);
        verify(documents, never()).saveAndFlush(v1);                   // V1 is not even written
        verify(audit, never()).record(any(), eq(11L), any(), any(), any());
    }

    // ---------- Q. audit ----------
    @Test void verifyAndSupersession_areAuditedWithActorSubjectAndAction() {
        service.verifyDocument(12L, 3L, "ok", auth);
        verify(audit).record(eq("EmployeeDocument"), eq(12L), eq(AuditAction.UPDATE),
                argThat((Map<String, Object> before) -> "DOCUMENT_VERIFY".equals(before.get("action")) && Long.valueOf(2801L).equals(before.get("subjectEmployeeId"))),
                argThat((Map<String, Object> after) -> "VERIFIED".equals(after.get("status")) && Long.valueOf(2802L).equals(after.get("actorEmployeeId")) && Long.valueOf(11L).equals(after.get("supersededDocumentId"))
                        && !after.containsKey("fileS3Key") && !after.containsKey("sha256")));
        verify(audit).record(eq("EmployeeDocument"), eq(11L), eq(AuditAction.UPDATE),
                argThat((Map<String, Object> before) -> "DOCUMENT_SUPERSEDE".equals(before.get("action")) && Long.valueOf(2801L).equals(before.get("subjectEmployeeId"))),
                argThat((Map<String, Object> after) -> Long.valueOf(2802L).equals(after.get("actorEmployeeId")) && Long.valueOf(12L).equals(after.get("supersededByDocumentId")) && Boolean.FALSE.equals(after.get("currentVersion"))));
    }

    @Test void rejection_isAuditedAsReject_withNoSupersessionRecord() {
        service.rejectDocument(12L, 3L, "wrong person", auth);
        verify(audit).record(eq("EmployeeDocument"), eq(12L), eq(AuditAction.UPDATE), argThat((Map<String, Object> b) -> "DOCUMENT_REJECT".equals(b.get("action"))),
                argThat((Map<String, Object> a) -> "REJECTED".equals(a.get("status")) && !a.containsKey("supersededDocumentId")));
        verify(audit, times(1)).record(any(), any(), any(), any(), any());
    }

    // ---------- M. self-decision / J. SYSTEM_ADMIN / L. scope ----------
    @Test void subjectCannotVerifyOrRejectTheirOwnReplacement_evenIfTheyUploadedIt() {
        when(resolver.currentEmployeeId(auth)).thenReturn(2801L); when(employees.findById(2801L)).thenReturn(Optional.of(subject));
        assertThatThrownBy(() -> service.verifyDocument(12L, 3L, null, auth)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.rejectDocument(12L, 3L, "x", auth)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any()); verify(documents, never()).lockChain(any());
        assertThat(v1.isCurrentVersion()).isTrue();
    }

    @Test void outOfScope_andSystemAdminWithoutVerifyGrant_cannotVerifyOrRejectReplacements() {
        when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VERIFY, 2801L)).thenReturn(false);
        assertThatThrownBy(() -> service.verifyDocument(12L, 3L, null, auth)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.rejectDocument(12L, 3L, "x", auth)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any()); assertThat(v1.isCurrentVersion()).isTrue();
    }

    @Test void verifyAuthorisationUsesTheDocumentsRealSubject_notTheEmployeeIdInTheUrl() {
        // BOLA: possessing a documentId of another employee grants nothing - scope is evaluated on EmployeeDocument.employee
        Employee stranger = PersonalFileFixture.employee(3000L, "STRANGER");
        EmployeeDocument foreign = PersonalFileFixture.version(41L, 1L, stranger, type, UUID.randomUUID(), 2, DocumentVerificationStatus.PENDING, false, verifier);
        when(documents.findById(41L)).thenReturn(Optional.of(foreign));
        when(rbac.hasPermissionInScope(auth, RbacPermission.PERSONAL_FILE_VERIFY, 3000L)).thenReturn(false);
        assertThatThrownBy(() -> service.verifyDocument(41L, 1L, null, auth)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.rejectDocument(41L, 1L, "no", auth)).isInstanceOf(AccessDeniedException.class);
    }

    // ---------- lifecycle guards ----------
    @Test void anAlreadyDecidedVersion_cannotBeDecidedAgain_andCausesNoSupersession() {
        service.rejectDocument(12L, 3L, "bad", auth);
        assertThatThrownBy(() -> service.verifyDocument(12L, 3L, null, auth)).isInstanceOf(IllegalStateException.class);
        assertThat(v1.isCurrentVersion()).isTrue(); assertThat(v1.isSuperseded()).isFalse();
    }

    @Test void olderPendingVersionCannotDisplaceANewerCurrentVersion() {
        EmployeeDocument newerCurrent = PersonalFileFixture.version(13L, 1L, subject, type, chain, 3, DocumentVerificationStatus.VERIFIED, true, verifier);
        when(documents.findByLogicalDocumentIdOrderByVersionNumberAsc(chain)).thenReturn(new ArrayList<>(List.of(v2, newerCurrent)));   // V1 was already superseded by V3
        when(documents.findById(13L)).thenReturn(Optional.of(newerCurrent));
        assertThatThrownBy(() -> service.verifyDocument(12L, 3L, null, auth)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_VERSION_OUT_OF_ORDER");
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void supersedeRefusesAnythingButTheCurrentVerifiedVersion() {
        assertThatThrownBy(() -> v2.supersede(java.time.Instant.now())).isInstanceOf(IllegalStateException.class);
        EmployeeDocument superseded = PersonalFileFixture.version(21L, 1L, subject, type, chain, 1, DocumentVerificationStatus.VERIFIED, false, verifier);
        assertThatThrownBy(() -> superseded.supersede(java.time.Instant.now())).isInstanceOf(IllegalStateException.class);   // cannot be superseded twice / revived
    }

    @Test void rejectionStillRequiresAReason() {
        assertThatThrownBy(() -> service.rejectDocument(12L, 3L, " ", auth)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_REJECTION_REASON_REQUIRED");
        verifyNoInteractions(audit);
    }
}
