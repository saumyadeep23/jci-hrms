package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import in.gov.jci.hrms.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RemittanceWorkspaceScopeTest {
    @Mock RemittanceService service;
    @Mock RemittancePostingService postingService;
    @Mock RemittanceEligibilityService eligibilityService;
    @Mock RbacSecurity rbac;
    @Mock RegionalOfficeRepository regionalOffices;
    @Mock RemittanceBatchRepository batches;
    @Mock RemittanceItemRepository items;
    @Mock RemittanceItemInstructionRevisionRepository revisions;
    @Mock RemittanceItemAttemptRepository attempts;
    @Mock RemittanceActionRepository actions;
    @Mock RemittanceDuplicatePaymentExceptionRepository exceptions;
    @Mock Authentication authentication;
    @InjectMocks RemittanceWorkspaceController controller;

    @Test void scopedMakerCannotCreateUnrestrictedOrOtherOfficeBatch() {
        when(rbac.resolveScopedAccess(authentication, "REMITTANCE_PREPARE"))
                .thenReturn(ScopedAccess.offices(Set.of(1L)));
        for (Long officeId : new Long[]{null, 2L}) {
            assertThatThrownBy(() -> controller.createBatch(
                    new RemittanceWorkspaceController.CreateBatchRequest(officeId, RemittancePaymentMethod.NEFT), authentication))
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(service, regionalOffices);
    }

    @Test void scopedMakerCanCreateBatchForAuthorizedOffice() {
        RegionalOffice office = mock(RegionalOffice.class);
        Employee maker = mock(Employee.class);
        when(office.isActive()).thenReturn(true);
        when(regionalOffices.findById(1L)).thenReturn(Optional.of(office));
        when(rbac.resolveScopedAccess(authentication, "REMITTANCE_PREPARE"))
                .thenReturn(ScopedAccess.offices(Set.of(1L)));
        when(service.createDraftBatch(office, RemittancePaymentMethod.NEFT, null))
                .thenReturn(new RemittanceBatch("RB-TEST", office, RemittancePaymentMethod.NEFT, maker));
        assertThat(controller.createBatch(new RemittanceWorkspaceController.CreateBatchRequest(
                1L, RemittancePaymentMethod.NEFT), authentication).batchNo()).isEqualTo("RB-TEST");
    }

    @Test void allJciMakerCanCreateUnrestrictedBatch() {
        Employee maker = mock(Employee.class);
        when(rbac.resolveScopedAccess(authentication, "REMITTANCE_PREPARE"))
                .thenReturn(ScopedAccess.allJci());
        when(service.createDraftBatch(null, RemittancePaymentMethod.NEFT, null))
                .thenReturn(new RemittanceBatch("RB-ALL", null, RemittancePaymentMethod.NEFT, maker));
        assertThat(controller.createBatch(new RemittanceWorkspaceController.CreateBatchRequest(
                null, RemittancePaymentMethod.NEFT), authentication).batchNo()).isEqualTo("RB-ALL");
    }

    @Test void makerCannotAddToBatchOutsidePreparationScope() {
        RemittanceBatch batch = mock(RemittanceBatch.class);
        RegionalOffice office = mock(RegionalOffice.class);
        when(office.getId()).thenReturn(2L);
        when(batch.getOffice()).thenReturn(office);
        when(batches.findById(5L)).thenReturn(Optional.of(batch));
        when(rbac.resolveScopedAccess(authentication, "REMITTANCE_PREPARE"))
                .thenReturn(ScopedAccess.offices(Set.of(1L)));
        assertThatThrownBy(() -> controller.addItem(5L,
                new RemittanceWorkspaceController.AddItemRequest("PAYROLL_NET", 10L), authentication))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }

    @Test void reconcilePermissionCannotActOnUnrestrictedBatchWithOfficeScope() {
        RemittanceItem item = mock(RemittanceItem.class);
        when(item.getBatch()).thenReturn(mock(RemittanceBatch.class));
        when(items.findById(10L)).thenReturn(Optional.of(item));
        when(rbac.resolveScopedAccess(authentication, "REMITTANCE_RECONCILE"))
                .thenReturn(ScopedAccess.offices(Set.of(1L)));
        assertThatThrownBy(() -> controller.retryPosting(10L, authentication))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(postingService);
    }
}

