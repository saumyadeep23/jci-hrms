package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.test.util.ReflectionTestUtils;

class TravelClaimHistoryTest {
    private final TravelClaimRepository claims = mock(TravelClaimRepository.class);
    private final TravelClaimActionRepository actions = mock(TravelClaimActionRepository.class);
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final TravelClaimService service = new TravelClaimService(claims, actions, employees,
            mock(TravelClaimJourneyLegRepository.class), mock(TravelClaimOvernightStayRepository.class),
            mock(TravelClaimDocumentRepository.class), mock(TravelClaimAboveCeilingService.class),
            mock(ClaimSupplementaryBillRepository.class));

    @Test void historyEnrichesActorsWithoutRemovingUnderlyingDraftAuditRecords() {
        when(claims.findById(10L)).thenReturn(Optional.of(new TravelClaim()));
        var create = action(1L, TravelClaimActionType.CREATE, 7L);
        var submit = action(2L, TravelClaimActionType.SUBMIT, 7L);
        when(actions.findByClaim_IdOrderByActedAtAsc(10L)).thenReturn(List.of(create, submit));
        Employee actor = mock(Employee.class);
        when(actor.getId()).thenReturn(7L);
        when(actor.getFullName()).thenReturn("Saumyadeep Ghosh");
        when(actor.getDesignation()).thenReturn(new Designation("Manager (IT)"));
        when(employees.findAllById(List.of(7L))).thenReturn(List.of(actor));
        var result = service.getHistory(10L);
        assertThat(result).hasSize(2);
        assertThat(result.get(0).actionType()).isEqualTo("CREATE");
        assertThat(result.get(1).actorFullName()).isEqualTo("Saumyadeep Ghosh");
        assertThat(result.get(1).actorDesignation()).isEqualTo("Manager (IT)");
        assertThat(result.get(1).actedAt()).isEqualTo(submit.getActedAt());
        verify(employees).findAllById(List.of(7L));
    }

    @Test void unavailableActorProfileDoesNotLoseAuditEntryOrTimestamp() {
        when(claims.findById(10L)).thenReturn(Optional.of(new TravelClaim()));
        var submit = action(2L, TravelClaimActionType.SUBMIT, 99L);
        when(actions.findByClaim_IdOrderByActedAtAsc(10L)).thenReturn(List.of(submit));
        when(employees.findAllById(List.of(99L))).thenReturn(List.of());
        var entry = service.getHistory(10L).getFirst();
        assertThat(entry.actorFullName()).isNull();
        assertThat(entry.actorDesignation()).isNull();
        assertThat(entry.actorEmployeeCode()).isEqualTo("EMP-99");
        assertThat(entry.actedAt()).isEqualTo(submit.getActedAt());
    }

    private TravelClaimAction action(Long id, TravelClaimActionType type, Long actorId) {
        var action = new TravelClaimAction();
        ReflectionTestUtils.setField(action, "id", id);
        ReflectionTestUtils.setField(action, "actedAt", Instant.parse("2026-12-02T10:00:00Z"));
        action.setActionType(type); action.setActorEmployeeId(actorId); action.setActorEmployeeCode("EMP-" + actorId);
        return action;
    }
}
