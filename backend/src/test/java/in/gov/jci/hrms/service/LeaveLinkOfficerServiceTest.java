package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** Link Officer: threshold, eligibility/availability display, explicit selection, intimation, acknowledgement (non-blocking), lifecycle sync, separation from routing. */
@ExtendWith(MockitoExtension.class)
class LeaveLinkOfficerServiceTest {
    @Mock LeaveLinkOfficerAssignmentRepository assignments; @Mock LeaveLinkOfficerEventRepository events; @Mock LeaveApplicationRepository leaves;
    @Mock EmployeeRepository employees; @Mock PostIncumbencyRepository incumbencies; @Mock EmailService email;
    LeaveLinkOfficerService service; Employee applicant, assignee, cand1, cand2, outsider; LeaveApplication app; LeaveType el; final List<LeaveLinkOfficerAssignment> store = new ArrayList<>();

    @BeforeEach void setUp() {
        service = new LeaveLinkOfficerService(assignments, events, leaves, employees, incumbencies, email);
        Department d = new Department("D", "Dept"); Designation g = new Designation("Officer");
        applicant = emp("A", 1L, d, g); assignee = emp("R", 2L, d, g); cand1 = emp("C1", 3L, d, g); cand2 = emp("C2", 4L, d, g);
        el = new LeaveType("EL", "Earned Leave", new BigDecimal("30"), true, true); ReflectionTestUtils.setField(el, "id", 9L);
        app = new LeaveApplication(applicant, el, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 5), new BigDecimal("5"), "private reason");
        ReflectionTestUtils.setField(app, "id", 50L); app.setStatus(LeaveApplicationStatus.PENDING_APPROVAL); app.setCurrentAssignedTo(assignee);
        lenient().when(leaves.findById(50L)).thenReturn(Optional.of(app)); lenient().when(leaves.findForUpdate(50L)).thenReturn(Optional.of(app));
        for (Employee e : List.of(applicant, assignee, cand1, cand2)) lenient().when(employees.findById(e.getId())).thenReturn(Optional.of(e));
        lenient().when(employees.findLinkOfficerPool(any(), any(), any(), anyCollection())).thenReturn(List.of(cand1, cand2));
        lenient().when(leaves.findConflictingForEmployees(any(), any(), any(), any())).thenReturn(List.of());
        lenient().when(assignments.findLiveOverlapping(any(), any(), any(), any())).thenReturn(List.of());
        lenient().when(incumbencies.findActiveByEmployeeIds(any())).thenReturn(List.of());
        lenient().when(assignments.findLiveByLeave(50L)).thenAnswer(i -> store.stream().filter(LeaveLinkOfficerAssignment::isLive).findFirst());
        lenient().when(assignments.saveAndFlush(any())).thenAnswer(i -> { LeaveLinkOfficerAssignment a = i.getArgument(0); if (a.getId() == null) { ReflectionTestUtils.setField(a, "id", 100L + store.size()); store.add(a); } return a; });
        lenient().when(assignments.findForUpdate(any())).thenAnswer(i -> store.stream().filter(a -> a.getId().equals(i.getArgument(0))).findFirst());
    }
    private Employee emp(String c, long id, Department d, Designation g) {
        Employee e = new Employee("E-" + c, c, "Person", c + "@x.in", LocalDate.of(2000, 1, 1), d, g); ReflectionTestUtils.setField(e, "id", id); ReflectionTestUtils.setField(e, "fullName", c + " Person"); e.setOfficialEmail(c.toLowerCase() + "@jci.gov.in"); return e;
    }
    private LeaveApplication leaveOf(Employee e, LeaveApplicationStatus s) {
        LeaveApplication l = new LeaveApplication(e, el, LocalDate.of(2027, 3, 2), LocalDate.of(2027, 3, 3), new BigDecimal("2"), "x"); l.setStatus(s); ReflectionTestUtils.setField(l, "id", 60L + e.getId()); return l;
    }

    @Test void requiredOnlyForLeaveLongerThanThreeDays() {
        app.setTotalDays(new BigDecimal("3")); assertThat(LeaveLinkOfficerService.isRequiredFor(app)).isFalse(); service.requireValidForLeave(app);
        app.setTotalDays(new BigDecimal("3.5")); assertThat(LeaveLinkOfficerService.isRequiredFor(app)).isTrue();
        assertThatThrownBy(() -> service.requireValidForLeave(app)).hasMessageContaining("LINK_OFFICER_REQUIRED");
    }

    @Test void candidatesShowAvailability_andNothingIsAutoSelected() {
        when(leaves.findConflictingForEmployees(any(), any(), any(), any())).thenReturn(List.of(leaveOf(cand1, LeaveApplicationStatus.APPROVED)));
        var list = service.candidates(50L, 2L);
        assertThat(list).hasSize(2);
        var c1 = list.stream().filter(c -> c.employeeId() == 3L).findFirst().orElseThrow(); var c2 = list.stream().filter(c -> c.employeeId() == 4L).findFirst().orElseThrow();
        assertThat(c1.availability()).isEqualTo("UNAVAILABLE"); assertThat(c1.eligible()).isFalse(); assertThat(c1.blockers()).contains("SANCTIONED_LEAVE_OVERLAP"); assertThat(c1.leaveConflicts()).hasSize(1);
        assertThat(c2.availability()).isEqualTo("AVAILABLE"); assertThat(c2.eligible()).isTrue();
        verify(assignments, never()).saveAndFlush(any());                                    // viewing candidates selects nobody
    }
    @Test void pendingLeaveAndOverlappingLinkOfficerAssignmentsAreWarnings() {
        when(leaves.findConflictingForEmployees(any(), any(), any(), any())).thenReturn(List.of(leaveOf(cand1, LeaveApplicationStatus.PENDING_APPROVAL)));
        LeaveApplication other = new LeaveApplication(applicant, el, LocalDate.of(2027, 3, 4), LocalDate.of(2027, 3, 9), new BigDecimal("6"), "x"); ReflectionTestUtils.setField(other, "id", 77L);
        LeaveLinkOfficerAssignment lo = new LeaveLinkOfficerAssignment(other, cand2, assignee, other.getStartDate(), other.getEndDate(), null, false, null, null); ReflectionTestUtils.setField(lo, "id", 5L);
        when(assignments.findLiveOverlapping(any(), any(), any(), any())).thenReturn(List.of(lo));
        var list = service.candidates(50L, 2L);
        assertThat(list).allSatisfy(c -> { assertThat(c.eligible()).isTrue(); assertThat(c.availability()).isEqualTo("CAUTION"); });
        assertThat(list.stream().filter(c -> c.employeeId() == 4L).findFirst().orElseThrow().overlappingLinkOfficerAssignments()).hasSize(1);
    }
    @Test void onlyTheCurrentAssigneeMaySeeCandidatesOrSelect_andOnlyWhilePending() {
        assertThatThrownBy(() -> service.candidates(50L, 1L)).isInstanceOf(AccessDeniedException.class);                    // the applicant cannot pick their own cover
        assertThatThrownBy(() -> service.select(50L, 3L, null, false, 3L)).isInstanceOf(AccessDeniedException.class);       // nor can the candidate
        app.setStatus(LeaveApplicationStatus.APPROVED);
        assertThatThrownBy(() -> service.candidates(50L, 2L)).hasMessageContaining("LINK_OFFICER_SELECTION_NOT_OPEN");
    }

    @Test void selectionIsExplicit_bindsToLeavePeriod_intimates_audits_andIsIdempotent() {
        LeaveLinkOfficerAssignment n = service.select(50L, 3L, "handles procurement desk", false, 2L);
        assertThat(n.getLinkOfficer()).isSameAs(cand1); assertThat(n.getEffectiveFrom()).isEqualTo(app.getStartDate()); assertThat(n.getEffectiveTo()).isEqualTo(app.getEndDate());
        assertThat(n.getStatus()).isEqualTo(LeaveLinkOfficerAssignment.Status.ACTIVE); assertThat(n.getIntimationStatus()).isEqualTo(LeaveLinkOfficerAssignment.Intimation.SENT);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(email).send(eq("c1@jci.gov.in"), any(), body.capture());
        assertThat(body.getValue()).doesNotContain("private reason").contains("does not give you any authority");
        verify(events, atLeastOnce()).save(argThat(e -> e.getEventType().equals("ASSIGNED"))); verify(events).save(argThat(e -> e.getEventType().equals("INTIMATED")));
        assertThat(service.select(50L, 3L, "retry", false, 2L)).isSameAs(n); verify(email, times(1)).send(any(), any(), any());
        service.requireValidForLeave(app);                                                   // valid WITHOUT acknowledgement
    }
    @Test void ineligibleOrUnavailableOrUnacceptedWarningsAreRefused() {
        when(employees.findLinkOfficerPool(any(), any(), any(), anyCollection())).thenReturn(List.of(cand1));
        assertThatThrownBy(() -> service.select(50L, 4L, null, false, 2L)).hasMessageContaining("LINK_OFFICER_NOT_ELIGIBLE");   // not in the department / place-of-posting pool
        assertThatThrownBy(() -> service.select(50L, 1L, null, false, 2L)).hasMessageContaining("LINK_OFFICER_NOT_ELIGIBLE");   // the applicant
        when(leaves.findConflictingForEmployees(any(), any(), any(), any())).thenReturn(List.of(leaveOf(cand1, LeaveApplicationStatus.PENDING_APPROVAL)));
        assertThatThrownBy(() -> service.select(50L, 3L, null, false, 2L)).hasMessageContaining("LINK_OFFICER_WARNINGS_NOT_ACCEPTED");
        assertThat(service.select(50L, 3L, "aware of pending leave", true, 2L).getConflictSummary()).contains("PENDING_LEAVE_OVERLAP");
        when(leaves.findConflictingForEmployees(any(), any(), any(), any())).thenReturn(List.of(leaveOf(cand1, LeaveApplicationStatus.APPROVED)));
        assertThatThrownBy(() -> service.select(50L, 3L, null, true, 2L)).hasMessageContaining("LINK_OFFICER_UNAVAILABLE");
    }
    @Test void replacementSupersedesButKeepsHistory() {
        LeaveLinkOfficerAssignment first = service.select(50L, 3L, null, false, 2L), second = service.select(50L, 4L, null, false, 2L);
        assertThat(first.getStatus()).isEqualTo(LeaveLinkOfficerAssignment.Status.SUPERSEDED); assertThat(first.getSupersededById()).isEqualTo(second.getId());
        assertThat(second.getSupersedesId()).isEqualTo(first.getId()); assertThat(second.isLive()).isTrue(); assertThat(store).hasSize(2);
    }

    @Test void acknowledgementIsRecordedOnlyByTheDesignatedOfficer_idempotent_notASanctionPrerequisite() {
        LeaveLinkOfficerAssignment n = service.select(50L, 3L, null, false, 2L);
        assertThatThrownBy(() -> service.acknowledge(n.getId(), 2L, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.acknowledge(n.getId(), 1L, null)).isInstanceOf(AccessDeniedException.class);
        service.acknowledge(n.getId(), 3L, "noted"); var at = n.getAcknowledgedAt(); service.acknowledge(n.getId(), 3L, "again");
        assertThat(n.getAcknowledgedAt()).isEqualTo(at); verify(events, times(1)).save(argThat(e -> e.getEventType().equals("ACKNOWLEDGED")));
    }

    @Test void rejectionOrCancellationCancelsTheAssignment_historyKept_idempotent() {
        LeaveLinkOfficerAssignment n = service.select(50L, 3L, null, false, 2L);
        service.onLeaveEnded(app, assignee, "leave rejected"); service.onLeaveEnded(app, assignee, "again");
        assertThat(n.getStatus()).isEqualTo(LeaveLinkOfficerAssignment.Status.CANCELLED); assertThat(n.getEndReason()).isEqualTo("leave rejected"); assertThat(store).hasSize(1);
        verify(events, times(1)).save(argThat(e -> e.getEventType().equals("CANCELLED")));
    }
    @Test void curtailmentSupersedesWithAShorterSuccessor_acknowledgementCarried() {
        LeaveLinkOfficerAssignment n = service.select(50L, 3L, null, false, 2L); service.acknowledge(n.getId(), 3L, null);
        app.setEndDate(LocalDate.of(2027, 3, 3));
        service.onLeavePeriodChanged(app, assignee);
        LeaveLinkOfficerAssignment live = store.stream().filter(LeaveLinkOfficerAssignment::isLive).findFirst().orElseThrow();
        assertThat(n.getStatus()).isEqualTo(LeaveLinkOfficerAssignment.Status.SUPERSEDED); assertThat(live.getEffectiveTo()).isEqualTo(LocalDate.of(2027, 3, 3));
        assertThat(live.getLinkOfficer()).isSameAs(cand1); assertThat(live.getAcknowledgedAt()).isNotNull(); assertThat(n.getEffectiveTo()).as("history not rewritten").isEqualTo(LocalDate.of(2027, 3, 5));
    }
    @Test void extensionRevalidatesTheOfficer_available_succeeds_unavailable_blocksUntilReplaced() {
        LeaveLinkOfficerAssignment n = service.select(50L, 3L, null, false, 2L); service.acknowledge(n.getId(), 3L, null);
        app.setEndDate(LocalDate.of(2027, 3, 9));
        service.onLeavePeriodChanged(app, assignee);
        LeaveLinkOfficerAssignment ext = store.stream().filter(LeaveLinkOfficerAssignment::isLive).findFirst().orElseThrow();
        assertThat(ext.getEffectiveTo()).isEqualTo(LocalDate.of(2027, 3, 9)); assertThat(ext.getAcknowledgedAt()).as("re-intimated, acknowledgement reset").isNull(); verify(email, times(2)).send(any(), any(), any());

        app.setEndDate(LocalDate.of(2027, 3, 15));
        when(leaves.findConflictingForEmployees(any(), any(), any(), any())).thenReturn(List.of(leaveOf(cand1, LeaveApplicationStatus.APPROVED)));
        service.onLeavePeriodChanged(app, assignee);
        assertThat(ext.getStatus()).isEqualTo(LeaveLinkOfficerAssignment.Status.REVALIDATION_REQUIRED);
        assertThatThrownBy(() -> service.requireValidForLeave(app)).hasMessageContaining("LINK_OFFICER_REVALIDATION_REQUIRED");
    }
    @Test void periodChangeOnACancelledLeaveCancelsTheAssignment() {
        LeaveLinkOfficerAssignment n = service.select(50L, 3L, null, false, 2L); app.setStatus(LeaveApplicationStatus.CANCELLED);
        service.onLeavePeriodChanged(app, applicant);
        assertThat(n.getStatus()).isEqualTo(LeaveLinkOfficerAssignment.Status.CANCELLED);
    }

    @Test void linkOfficerIsCompletelySeparateFromTheRoutingMachinery() {
        for (var f : LeaveLinkOfficerService.class.getDeclaredFields())
            assertThat(f.getType()).isNotIn(LeaveSanctionAuthorityResolver.class, LeaveRoutingHistoryRepositoryMarker.class);
        assertThat(LeaveLinkOfficerService.class.getDeclaredFields()).extracting(f -> f.getType().getSimpleName()).noneMatch(n -> n.contains("Route") || n.contains("Authority") || n.contains("FunctionalRole"));
    }
    /** placeholder type so the assertion above reads naturally without importing routing internals */
    private interface LeaveRoutingHistoryRepositoryMarker {}
    @Test void workbenchEndpointsAreGated_selectionByTheCurrentAssigneeOnly_noSystemAdminImplication() {
        for (var m : in.gov.jci.hrms.controller.LeaveWorkbenchController.class.getDeclaredMethods()) {
            var p = m.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
            if (p == null) continue;
            assertThat(p.value()).as(m.getName()).doesNotContain("SYSTEM_ADMIN").doesNotContain("SUPER_ADMIN");
            switch (m.getName()) {
                case "inbox", "counts" -> assertThat(p.value()).contains("LEAVE_APPROVE");
                case "candidates", "select" -> assertThat(p.value()).contains("LEAVE_APPROVE").contains("isCurrentAssignee");
                case "current", "history" -> assertThat(p.value()).contains("isSelf").contains("isCurrentAssignee");
                case "mine", "acknowledge" -> assertThat(p.value()).isEqualTo("isAuthenticated()");   // identity is resolved from the principal; ownership is enforced in the service
                default -> { }
            }
        }
    }
}
