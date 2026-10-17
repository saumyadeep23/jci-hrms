package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Link Officer + Workbench against the real DB and the REAL leave workflow (approve/reject/cancel of LeaveApplicationService): enforcement at sanction for
 * leave > 3 days, explicit selection, candidate exclusion, immutability of history, lifecycle sync, and the assignee inbox. Uniquely named fixtures are
 * left behind because the statutory ledger is immutable.
 */
@SpringBootTest
class LeaveLinkOfficerIT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000));
    private static final int YEAR = 2027;

    @Autowired LeaveLinkOfficerService linkOfficers; @Autowired LeaveWorkbenchService workbench; @Autowired LeaveApplicationService leaveService;
    @Autowired StatutoryLeaveLedgerService statutory; @Autowired LeaveApplicationRepository applications; @Autowired LeaveBalanceRepository balances;
    @Autowired LeaveTypeRepository leaveTypes; @Autowired EmployeeRepository employees; @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations;
    @Autowired PlatformTransactionManager txm; @Autowired JdbcTemplate jdbc;

    TransactionTemplate tx; int seq, slot; Employee applicant, approver, other, a, b, c, outsider; LeaveType el;

    @BeforeEach void setUp() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet(); slot = 0;
        el = leaveTypes.findByCode("EL").orElseThrow();
        Department d = departments.save(new Department("LO" + seq, "LO Dept " + seq)), d2 = departments.save(new Department("LX" + seq, "LO Other " + seq));
        Designation g = designations.save(new Designation("LO Officer " + seq));
        applicant = emp("LOP", d, g); approver = emp("LOR", d, g); other = emp("LOQ", d, g); a = emp("LOA", d, g); b = emp("LOB", d, g); c = emp("LOC", d, g); outsider = emp("LOX", d2, g);
        tx.executeWithoutResult(s -> {
            LeaveBalance bal = new LeaveBalance(applicant, el, YEAR, BigDecimal.ZERO); bal.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE); bal = balances.saveAndFlush(bal);
            statutory.credit(bal, new BigDecimal("300"), BigDecimal.ZERO, LocalDate.of(YEAR, 1, 1), LeaveLedgerSource.EL_SEMI_ANNUAL_ACCRUAL, null, "LO test opening");
        });
    }
    private Employee emp(String prefix, Department d, Designation g) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "Link", prefix, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2010, 1, 1), d, g);
        e.setCpfAcNo(prefix + seq);
        e.setPanNumber("ZT" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z");
        return employees.save(e);
    }
    /** A PENDING_APPROVAL application held by {@code holder} with its statutory reservation in place (exactly what submit() leaves behind). */
    private Long pending(String days, Employee holder) {
        LocalDate start = LocalDate.of(YEAR, 3, 1).plusDays(40L * slot++);
        return tx.execute(s -> {
            LeaveApplication l = new LeaveApplication(applicant, el, start, start.plusDays(new BigDecimal(days).intValue() - 1), new BigDecimal(days), "link officer it");
            l.setStatus(LeaveApplicationStatus.PENDING_APPROVAL); l.setWorkflowStage(LeaveWorkflowStage.BALANCE_HELD); l.setCurrentAssignedTo(holder);
            l = applications.saveAndFlush(l); statutory.reserve(l, el, new BigDecimal(days)); return l.getId();
        });
    }
    private void officerLeave(Employee e, LeaveApplicationStatus status, LocalDate from, LocalDate to) {
        tx.executeWithoutResult(s -> { LeaveApplication l = new LeaveApplication(e, el, from, to, new BigDecimal(to.toEpochDay() - from.toEpochDay() + 1), "officer own leave"); l.setStatus(status); applications.saveAndFlush(l); });
    }
    private LeaveApplication load(Long id) { return applications.findById(id).orElseThrow(); }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
    private String assignmentStatus(Long id) { return jdbc.queryForObject("select status from leave_link_officer_assignments where id=?", String.class, id); }

    @Test void moreThanThreeDays_needsAnExplicitlySelectedLinkOfficerToSanction_acknowledgementNotRequired_routeUntouched() {
        Long id = pending("5", approver);
        assertThatThrownBy(() -> leaveService.approve(id)).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("LINK_OFFICER_REQUIRED");

        var cands = linkOfficers.candidates(id, approver.getId());
        assertThat(cands).extracting(LeaveLinkOfficerService.Candidate::employeeId).contains(a.getId(), b.getId(), c.getId(), other.getId())
                .doesNotContain(outsider.getId(), applicant.getId(), approver.getId());       // other department / the applicant / the selecting officer are never proposed
        assertThat(count("select count(*) from leave_link_officer_assignments where leave_application_id=?", id)).as("candidate lookup selects nobody").isZero();

        var n = linkOfficers.select(id, a.getId(), "covers the accounts desk", false, approver.getId());
        assertThat(jdbc.queryForObject("select current_assigned_to from leave_applications where id=?", Long.class, id)).as("selection never changes routing").isEqualTo(approver.getId());
        assertThat(n.getEffectiveFrom()).isEqualTo(load(id).getStartDate()); assertThat(n.getEffectiveTo()).isEqualTo(load(id).getEndDate());
        assertThat(n.getIntimationStatus()).isEqualTo(LeaveLinkOfficerAssignment.Intimation.SENT);

        leaveService.approve(id);                                                                 // sanction succeeds WITHOUT acknowledgement
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);
        linkOfficers.acknowledge(n.getId(), a.getId(), "noted");
        assertThatThrownBy(() -> linkOfficers.acknowledge(n.getId(), b.getId(), null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(jdbc.queryForList("select event_type from leave_link_officer_events where assignment_id=? order by id", String.class, n.getId())).containsExactly("ASSIGNED", "INTIMATED", "ACKNOWLEDGED");
        assertThat(linkOfficers.assignmentsFor(a.getId())).extracting(LeaveLinkOfficerAssignment::getId).contains(n.getId());
    }

    @Test void upToThreeDays_needsNoLinkOfficer() {
        Long id = pending("3", approver);
        leaveService.approve(id);
        assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED); assertThat(count("select count(*) from leave_link_officer_assignments where leave_application_id=?", id)).isZero();
    }

    @Test void availabilityBlocksAndWarnsAtSelection() {
        Long id = pending("5", approver); LeaveApplication l = load(id);
        officerLeave(b, LeaveApplicationStatus.APPROVED, l.getStartDate().plusDays(1), l.getStartDate().plusDays(2));
        officerLeave(c, LeaveApplicationStatus.PENDING_APPROVAL, l.getStartDate().plusDays(1), l.getStartDate().plusDays(2));
        var byId = linkOfficers.candidates(id, approver.getId());
        assertThat(byId.stream().filter(x -> x.employeeId().equals(b.getId())).findFirst().orElseThrow().availability()).isEqualTo("UNAVAILABLE");
        assertThat(byId.stream().filter(x -> x.employeeId().equals(c.getId())).findFirst().orElseThrow().leaveConflicts()).hasSize(1);
        assertThat(byId.stream().filter(x -> x.employeeId().equals(a.getId())).findFirst().orElseThrow().availability()).isEqualTo("AVAILABLE");
        assertThatThrownBy(() -> linkOfficers.select(id, b.getId(), null, true, approver.getId())).hasMessageContaining("LINK_OFFICER_UNAVAILABLE");
        assertThatThrownBy(() -> linkOfficers.select(id, outsider.getId(), null, true, approver.getId())).hasMessageContaining("LINK_OFFICER_NOT_ELIGIBLE");
        assertThatThrownBy(() -> linkOfficers.select(id, c.getId(), null, false, approver.getId())).hasMessageContaining("LINK_OFFICER_WARNINGS_NOT_ACCEPTED");
        var n = linkOfficers.select(id, c.getId(), "accepted pending-leave overlap", true, approver.getId());
        assertThat(n.getConflictSummary()).contains("PENDING_LEAVE_OVERLAP");
        assertThatThrownBy(() -> linkOfficers.select(id, a.getId(), null, false, other.getId())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);   // not the holder
    }

    @Test void overlappingLinkOfficerAssignmentsAreShownToTheNextSelector() {
        Long main = pending("5", approver); LeaveApplication l = load(main);
        Long otherLeave = tx.execute(s -> {                                                    // a different employee's leave over the same window, already covered by A
            LeaveApplication o = new LeaveApplication(other, el, l.getStartDate(), l.getEndDate(), new BigDecimal("5"), "another leave");
            o.setStatus(LeaveApplicationStatus.PENDING_APPROVAL); o.setWorkflowStage(LeaveWorkflowStage.BALANCE_HELD); o.setCurrentAssignedTo(approver); return applications.saveAndFlush(o).getId();
        });
        var n1 = linkOfficers.select(otherLeave, a.getId(), null, false, approver.getId());
        var c2 = linkOfficers.candidates(main, approver.getId()).stream().filter(x -> x.employeeId().equals(a.getId())).findFirst().orElseThrow();
        assertThat(c2.overlappingLinkOfficerAssignments()).extracting(LeaveLinkOfficerService.OverlappingAssignment::assignmentId).containsExactly(n1.getId());
        assertThat(c2.warnings()).contains("OVERLAPPING_LINK_OFFICER_ASSIGNMENT"); assertThat(c2.availability()).isEqualTo("CAUTION");
    }


    @Test void replacementKeepsImmutableHistory() {
        Long id = pending("5", approver);
        var first = linkOfficers.select(id, a.getId(), null, false, approver.getId()); var second = linkOfficers.select(id, b.getId(), null, false, approver.getId());
        assertThat(assignmentStatus(first.getId())).isEqualTo("SUPERSEDED"); assertThat(assignmentStatus(second.getId())).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select superseded_by_id from leave_link_officer_assignments where id=?", Long.class, first.getId())).isEqualTo(second.getId());
        assertThat(count("select count(*) from leave_link_officer_assignments where leave_application_id=?", id)).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("update leave_link_officer_assignments set effective_to = effective_to + 1 where id=?", first.getId())).hasMessageContaining("immutable");
        assertThatThrownBy(() -> jdbc.update("update leave_link_officer_assignments set status='ACTIVE' where id=?", first.getId())).hasMessageContaining("cannot be reopened");
        assertThatThrownBy(() -> jdbc.update("delete from leave_link_officer_assignments where id=?", first.getId())).hasMessageContaining("cannot be deleted");
        assertThatThrownBy(() -> jdbc.update("update leave_link_officer_events set detail='x' where assignment_id=?", first.getId())).hasMessageContaining("append-only");
        assertThat(linkOfficers.history(id)).hasSize(2); assertThat(linkOfficers.auditTrail(id)).extracting(LeaveLinkOfficerEvent::getEventType).contains("SUPERSEDED", "ASSIGNED");
    }

    @Test void rejectionAndCancellationOfTheLeaveCancelTheAssignment() {
        Long rejected = pending("5", approver); var n1 = linkOfficers.select(rejected, a.getId(), null, false, approver.getId());
        leaveService.rejectWithRemarks(rejected, "not spared", approver.getId());
        assertThat(assignmentStatus(n1.getId())).isEqualTo("CANCELLED");

        Long sanctioned = pending("5", approver); var n2 = linkOfficers.select(sanctioned, b.getId(), null, false, approver.getId());
        leaveService.approve(sanctioned); assertThat(assignmentStatus(n2.getId())).isEqualTo("ACTIVE");
        leaveService.cancel(sanctioned);
        assertThat(assignmentStatus(n2.getId())).isEqualTo("CANCELLED");
        assertThat(count("select count(*) from leave_link_officer_assignments where leave_application_id in (?,?)", rejected, sanctioned)).as("history kept").isEqualTo(2);
    }

    @Test void periodChange_curtailSupersedesShorter_extensionRevalidates_blocksSanctionUntilReplaced() {
        Long id = pending("5", approver); var n = linkOfficers.select(id, a.getId(), null, false, approver.getId()); linkOfficers.acknowledge(n.getId(), a.getId(), null);
        LeaveApplication l = load(id);
        tx.executeWithoutResult(t -> applications.findById(id).orElseThrow().setEndDate(l.getEndDate().minusDays(2)));                 // curtail
        tx.executeWithoutResult(t -> linkOfficers.onLeavePeriodChanged(applications.findById(id).orElseThrow(), approver));
        var live = linkOfficers.current(id).orElseThrow();
        assertThat(assignmentStatus(n.getId())).isEqualTo("SUPERSEDED"); assertThat(live.getEffectiveTo()).isEqualTo(l.getEndDate().minusDays(2));
        assertThat(live.getAcknowledgedAt()).isNotNull(); assertThat(jdbc.queryForObject("select effective_to from leave_link_officer_assignments where id=?", java.sql.Date.class, n.getId()).toLocalDate()).as("history not rewritten").isEqualTo(l.getEndDate());

        LocalDate newEnd = l.getEndDate().plusDays(6);                                                                                 // extend into a window where the officer is on sanctioned leave
        officerLeave(a, LeaveApplicationStatus.APPROVED, l.getEndDate().plusDays(2), l.getEndDate().plusDays(3));
        tx.executeWithoutResult(t -> applications.findById(id).orElseThrow().setEndDate(newEnd));
        tx.executeWithoutResult(t -> linkOfficers.onLeavePeriodChanged(applications.findById(id).orElseThrow(), approver));
        assertThat(assignmentStatus(live.getId())).isEqualTo("REVALIDATION_REQUIRED");
        assertThatThrownBy(() -> leaveService.approve(id)).hasMessageContaining("LINK_OFFICER_REVALIDATION_REQUIRED");
        linkOfficers.select(id, b.getId(), "replacement after extension", false, approver.getId());                                    // replaced -> valid again
        leaveService.approve(id); assertThat(load(id).getStatus()).isEqualTo(LeaveApplicationStatus.APPROVED);
    }

    @Test void workbenchInbox_listsOnlyMyPendingLeaves_filters_pages_countsAndShowsLinkOfficerReadiness() {
        Long mine5 = pending("5", approver), mine2 = pending("2", approver), theirs = pending("6", other);
        var page = workbench.inbox(approver.getId(), null, 0, 1000, "nonsense", false);
        assertThat(page.getSize()).as("page size is capped").isEqualTo(LeaveWorkbenchService.MAX_PAGE_SIZE);
        assertThat(page.getContent()).extracting(LeaveWorkbenchService.InboxItem::id).containsExactlyInAnyOrder(mine5, mine2).doesNotContain(theirs);
        var five = page.getContent().stream().filter(i -> i.id().equals(mine5)).findFirst().orElseThrow();
        assertThat(five.linkOfficer().required()).isTrue(); assertThat(five.linkOfficer().state()).isEqualTo("MISSING"); assertThat(five.linkOfficer().blockedReason()).isEqualTo("LINK_OFFICER_REQUIRED");
        assertThat(page.getContent().stream().filter(i -> i.id().equals(mine2)).findFirst().orElseThrow().linkOfficer().state()).isEqualTo("NOT_REQUIRED");

        assertThat(workbench.inbox(approver.getId(), new LeaveWorkbenchService.InboxFilter(null, null, null, null, null, true), 0, 25, null, false).getContent())
                .extracting(LeaveWorkbenchService.InboxItem::id).containsExactly(mine5);
        assertThat(workbench.inbox(approver.getId(), new LeaveWorkbenchService.InboxFilter("el", null, null, null, applicant.getEmployeeCode().substring(0, 8).toLowerCase(), null), 0, 25, "totalDays", true).getContent())
                .extracting(LeaveWorkbenchService.InboxItem::id).containsExactly(mine5, mine2);                                        // filter + search + sort desc by days
        assertThat(workbench.inbox(approver.getId(), new LeaveWorkbenchService.InboxFilter("CL", null, null, null, null, null), 0, 25, null, false).getContent()).isEmpty();
        assertThat(workbench.counts(approver.getId()).pending()).isEqualTo(2); assertThat(workbench.counts(approver.getId()).linkOfficerMissing()).isEqualTo(1);

        linkOfficers.select(mine5, a.getId(), null, false, approver.getId());
        var after = workbench.inbox(approver.getId(), null, 0, 25, null, false).getContent().stream().filter(i -> i.id().equals(mine5)).findFirst().orElseThrow();
        assertThat(after.linkOfficer().state()).isEqualTo("ACTIVE"); assertThat(after.linkOfficer().employeeId()).isEqualTo(a.getId()); assertThat(after.linkOfficer().blockedReason()).isNull();
        assertThat(workbench.counts(approver.getId()).linkOfficerMissing()).isZero();
        assertThatThrownBy(() -> workbench.inbox(null, null, 0, 25, null, false)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(jdbc.queryForObject("select current_assigned_to from leave_applications where id=?", Long.class, mine5)).as("the inbox is read-only").isEqualTo(approver.getId());
    }
}
