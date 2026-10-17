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
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PersonalFileVerificationServiceTest {
    @Mock EmployeeDocumentRepository documents;
    @Mock EmployeeRepository employees;
    @Mock RbacSecurity rbac;
    @Mock AuditLogRecorder audit;
    @Mock CurrentEmployeeResolver resolver;
    @Mock Authentication authentication;
    PersonalFileVerificationService service;
    Employee subject;
    Employee actor;
    EmployeeDocument document;

    @BeforeEach void setUp() {
        service = new PersonalFileVerificationService(documents, employees, rbac, audit, resolver);
        subject = employee(2801L, "SUBJECT"); actor = employee(2802L, "ACTOR");
        document = PersonalFileFixture.pendingDocument(71L, 4L, subject);
        when(documents.findById(71L)).thenReturn(Optional.of(document));
        when(resolver.currentEmployeeId(authentication)).thenReturn(actor.getId());
        when(employees.findById(actor.getId())).thenReturn(Optional.of(actor));
        when(rbac.hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_VERIFY, subject.getId())).thenReturn(true);
        when(documents.saveAndFlush(any(EmployeeDocument.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test void verify_derivesActorChecksScopeAndWritesSafeAudit() {
        EmployeeDocument result = service.verifyDocument(71L, 4L, "looks valid", authentication);
        assertThat(result.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.VERIFIED);
        assertThat(result.isVerified()).isTrue();
        verify(rbac).hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_VERIFY, 2801L);
        verify(audit).record(eq("EmployeeDocument"), eq(71L), eq(AuditAction.UPDATE), any(), argThat((Map<String, Object> after) ->
                "VERIFIED".equals(after.get("status")) && "2802".equals(String.valueOf(after.get("actorEmployeeId"))) && !after.containsKey("fileS3Key")));
    }

    @Test void reject_recordsReasonAndDoesNotMarkDocumentVerified() {
        service.rejectDocument(71L, 4L, "illegible", authentication);
        assertThat(document.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.REJECTED);
        assertThat(document.isVerified()).isFalse();
    }

    @Test void reject_requiresReasonBeforeAnyPersistence() {
        assertThatThrownBy(() -> service.rejectDocument(71L, 4L, " ", authentication)).isInstanceOf(BusinessRuleViolationException.class).hasMessage("PERSONAL_FILE_REJECTION_REASON_REQUIRED");
        verifyNoInteractions(documents, audit);
    }

    @Test void deniesSelfDecisionEvenWhenRbacWouldPermit() {
        when(resolver.currentEmployeeId(authentication)).thenReturn(subject.getId());
        when(employees.findById(subject.getId())).thenReturn(Optional.of(subject));
        assertThatThrownBy(() -> service.verifyDocument(71L, 4L, null, authentication)).isInstanceOf(AccessDeniedException.class);
        verify(rbac, never()).hasPermissionInScope(any(), any(), any()); verify(documents, never()).saveAndFlush(any());
    }

    @Test void deniesMissingActorMappingFailClosed() {
        when(resolver.currentEmployeeId(authentication)).thenReturn(null);
        assertThatThrownBy(() -> service.verifyDocument(71L, 4L, null, authentication)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void unauthenticatedRejectFailsClosed() {
        when(resolver.currentEmployeeId(authentication)).thenReturn(null);
        assertThatThrownBy(() -> service.rejectDocument(71L, 4L, "missing", authentication)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void deniesOutOfScopeActor() {
        when(rbac.hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_VERIFY, subject.getId())).thenReturn(false);
        assertThatThrownBy(() -> service.verifyDocument(71L, 4L, null, authentication)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void rejectsActorWithoutVerifyPermission() {
        when(rbac.hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_VERIFY, subject.getId())).thenReturn(false);
        assertThatThrownBy(() -> service.rejectDocument(71L, 4L, "missing seal", authentication)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void systemAdminAuthorityWithoutExplicitVerifyGrantIsDenied() {
        when(rbac.hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_VERIFY, subject.getId())).thenReturn(false);
        assertThatThrownBy(() -> service.verifyDocument(71L, 4L, null, authentication)).isInstanceOf(AccessDeniedException.class);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void rejectsStaleDecisionBeforeMutation() {
        assertThatThrownBy(() -> service.verifyDocument(71L, 3L, null, authentication)).isInstanceOf(ConcurrencyConflictException.class).hasMessage("PERSONAL_FILE_STALE_DECISION");
        assertThat(document.getVerificationStatus()).isEqualTo(DocumentVerificationStatus.PENDING);
        verify(documents, never()).saveAndFlush(any());
    }

    @Test void rejectsRepeatedDecision() {
        service.verifyDocument(71L, 4L, null, authentication);
        assertThatThrownBy(() -> service.rejectDocument(71L, 4L, "late", authentication)).isInstanceOf(IllegalStateException.class);
    }

    @Test void rejectedDocumentRemainsNonCurrentAndAuditUsesAuthenticatedActor() {
        service.rejectDocument(71L, 4L, "wrong document", authentication);
        assertThat(document.isCurrentVersion()).isFalse();
        assertThat(document.getVerifiedBy()).isEqualTo("ACTOR");
        verify(audit).record(eq("EmployeeDocument"), eq(71L), eq(AuditAction.UPDATE), any(), argThat((Map<String, Object> after) ->
                "REJECTED".equals(after.get("status")) && "2802".equals(String.valueOf(after.get("actorEmployeeId"))) &&
                        !after.containsKey("fileS3Key") && !after.containsKey("sha256")));
    }

    @Test void documentIdentifierDoesNotChangeAuthenticatedActor() {
        EmployeeDocument otherSubjectDocument = PersonalFileFixture.pendingDocument(999L, 4L, employee(9009L, "OTHER"));
        when(documents.findById(999L)).thenReturn(Optional.of(otherSubjectDocument));
        when(rbac.hasPermissionInScope(authentication, RbacPermission.PERSONAL_FILE_VERIFY, 9009L)).thenReturn(true);

        service.verifyDocument(999L, 4L, null, authentication);

        assertThat(otherSubjectDocument.getVerifiedBy()).isEqualTo("ACTOR");
        verify(employees).findById(2802L);
    }

    private Employee employee(long id, String code) {
        Employee employee = new Employee(code, "Test", "Employee", code + "@example.test", LocalDate.of(2020, 1, 1), new Department("HR", "HR"), new Designation("Officer"));
        ReflectionTestUtils.setField(employee, "id", id);
        return employee;
    }
}
