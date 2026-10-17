package in.gov.jci.hrms.service;

import in.gov.jci.hrms.controller.LeaveEncashmentController;
import in.gov.jci.hrms.controller.LeaveFinancialRevisionController;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** P3/P4 generic arrear engine: cumulative model, idempotency, maker-checker, retired payee, payroll/Service Book, no leave debit. */
@ExtendWith(MockitoExtension.class)
class LeaveFinancialRevisionServiceTest {
    @Mock LeaveFinancialRevisionRepository revisions; @Mock LeaveFinancialEventRepository events; @Mock EmployeeRepository employees;
    @Mock RegularPayFixationRepository fixations; @Mock DaRateHistoryRepository daRates; @Mock EmployeeServiceBookRepository serviceBook;
    @Mock SupplementaryDisbursementService supplementary;

    static final LocalDate ORIGINAL = LocalDate.of(2026, 5, 1);
    LeaveFinancialRevisionService service;
    Employee payee, maker, verifier, approver;
    List<LeaveFinancialRevision> saved = new ArrayList<>();
    GradeScaleMaster scale;

    @BeforeEach void setUp() {
        LeaveRevisionSource source = new LeaveRevisionSource() {
            public String sourceType() { return LeaveFinancialRevision.IN_SERVICE_EL; }
            public String arrearEventKind() { return "EL_ENCASHMENT_ARREAR_PAYABLE"; }
            public String arrearEventSourceType() { return "EL_ENCASHMENT_ARREAR"; }
            public String payrollHeadCode() { return "EL_ENCASHMENT_ARREAR"; }
            public String serviceBookEventType() { return CareerEventType.EARNED_LEAVE_ENCASHABLE.name(); }
            public String sourceReference(Long id) { return "ELE-" + id; }
            public Snapshot lockAndSnapshot(Long id) {
                return new Snapshot(payee, ORIGINAL, new BigDecimal("15.00"), BigDecimal.ZERO, new BigDecimal("60000.00"), new BigDecimal("10.00"),
                        new BigDecimal("33000.00"), LeaveFinancialRevisionService.FORMULA_VERSION);
            }
        };
        service = new LeaveFinancialRevisionService(revisions, events, employees, fixations, daRates, serviceBook, List.of(source));
        service.setSupplementary(supplementary);
        Department d = new Department("D", "D"); Designation g = new Designation("G");
        payee = emp("P", 1L, d, g); maker = emp("M", 2L, d, g); verifier = emp("V", 3L, d, g); approver = emp("A", 4L, d, g);
        scale = new GradeScaleMaster("E1", Cadre.EXECUTIVE, 1, false, new BigDecimal("10000"), new BigDecimal("100000"));
        scale.setScaleType(ScaleType.IDA);
        for (Employee e : List.of(payee, maker, verifier, approver)) lenient().when(employees.findById(e.getId())).thenReturn(Optional.of(e));
        lenient().when(revisions.saveAndFlush(any())).thenAnswer(i -> { LeaveFinancialRevision r = i.getArgument(0); ReflectionTestUtils.setField(r, "id", 100L + saved.size()); saved.add(r); return r; });
        lenient().when(revisions.findBySourceTypeAndSourceIdAndArrearTypeAndRevisionRef(any(), any(), any(), any()))
                .thenAnswer(i -> saved.stream().filter(r -> r.getArrearType().equals(i.getArgument(2)) && r.getRevisionRef().equals(i.getArgument(3))).findFirst());
        lenient().when(revisions.findBySourceTypeAndSourceIdOrderByIdAsc(any(), any())).thenAnswer(i -> new ArrayList<>(saved));
        lenient().when(revisions.findForUpdate(any())).thenAnswer(i -> saved.stream().filter(r -> r.getId().equals(i.getArgument(0))).findFirst());
        lenient().when(events.findBySourceTypeAndSourceIdAndEventKindAndStatusNot(any(), any(), any(), any())).thenReturn(Optional.empty());
        lenient().when(events.saveAndFlush(any())).thenAnswer(i -> { LeaveFinancialEvent e = i.getArgument(0); ReflectionTestUtils.setField(e, "id", 500L + (long) saved.size()); return e; });
        lenient().when(serviceBook.saveAndFlush(any())).thenAnswer(i -> { EmployeeServiceBook s = i.getArgument(0); ReflectionTestUtils.setField(s, "id", 900L); return s; });
        revise("60000.00", "10.00");
    }
    private Employee emp(String c, long id, Department d, Designation g) { Employee e = new Employee("E-" + c, c, c, c + "@x.in", LocalDate.of(2015, 1, 1), d, g); ReflectionTestUtils.setField(e, "id", id); return e; }
    private void revise(String basic, String da) {
        lenient().when(fixations.findByEmployee_IdOrderByEffectiveFromAsc(1L)).thenReturn(List.of(new RegularPayFixation(payee, scale, new BigDecimal(basic), LocalDate.of(2020, 1, 1))));
        lenient().when(daRates.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(any(), any()))
                .thenReturn(Optional.of(new DaRateHistory(ScaleType.IDA, LocalDate.of(2026, 1, 1), new BigDecimal(da), true)));
    }
    private LeaveFinancialRevision calc(String type, String ref) { return service.calculate(LeaveFinancialRevision.IN_SERVICE_EL, 7L, type, ref, LocalDate.of(2026, 1, 1), 2L, null); }

    @Test void retrospectiveDaArrear_isRevisedTotalMinusOriginal() {
        revise("60000.00", "12.00");
        LeaveFinancialRevision r = calc("DA_REVISION", "DA-2026/1");
        assertThat(r.getRevisedCumulativeEntitlement()).isEqualByComparingTo("33600.00"); // 60000*1.12/30*15
        assertThat(r.getOriginalEntitlement()).isEqualByComparingTo("33000.00");
        assertThat(r.getArrearAmount()).isEqualByComparingTo("600.00");
        assertThat(r.getFrozenElDays()).isEqualByComparingTo("15.00");
        assertThat(r.getStatus()).isEqualTo(LeaveFinancialRevisionStatus.CALCULATED); // calculation never authorises payment
    }
    @Test void retrospectivePayRevisionArrear() {
        revise("62000.00", "10.00");
        assertThat(calc("PAY_REVISION", "PAY-2026/1").getArrearAmount()).isEqualByComparingTo("1100.00"); // 62000*1.10/30*15 - 33000
    }
    @Test void twoSuccessiveRevisions_doNotDoublePay() {
        revise("60000.00", "12.00"); LeaveFinancialRevision first = calc("DA_REVISION", "DA-1");
        revise("62000.00", "12.00"); LeaveFinancialRevision second = calc("PAY_REVISION", "PAY-1");
        assertThat(second.getPriorArrears()).isEqualByComparingTo(first.getArrearAmount());
        assertThat(first.getArrearAmount().add(second.getArrearAmount())).isEqualByComparingTo("1720.00"); // 34720 - 33000: total ever owed, paid once
    }
    @Test void rejectedPriorArrearDoesNotCountTowardCumulative() {
        revise("60000.00", "12.00"); LeaveFinancialRevision first = calc("DA_REVISION", "DA-1"); service.reject(first.getId(), 3L, "wrong order");
        revise("62000.00", "12.00");
        assertThat(calc("PAY_REVISION", "PAY-1").getArrearAmount()).isEqualByComparingTo("1720.00");
    }
    @Test void duplicateRevisionRetry_returnsExistingWithoutSecondRow() {
        revise("60000.00", "12.00");
        LeaveFinancialRevision a = calc("DA_REVISION", "DA-1"), b = calc("DA_REVISION", "DA-1");
        assertThat(b).isSameAs(a); verify(revisions, times(1)).saveAndFlush(any());
    }
    @Test void unchangedPayProducesNoArrear() { assertThatThrownBy(() -> calc("DA_REVISION", "DA-0")).hasMessageContaining("NO_ARREAR_DUE"); }
    @Test void revisionMustCoverOriginalEffectiveDate() {
        revise("60000.00", "12.00");
        assertThatThrownBy(() -> service.calculate(LeaveFinancialRevision.IN_SERVICE_EL, 7L, "DA_REVISION", "X", ORIGINAL.plusDays(1), 2L, null))
                .hasMessageContaining("REVISION_DOES_NOT_COVER_ORIGINAL_EFFECTIVE_DATE");
    }
    @Test void unresolvablePay_isControlled_notFabricated() {
        when(fixations.findByEmployee_IdOrderByEffectiveFromAsc(1L)).thenReturn(List.of());
        assertThatThrownBy(() -> calc("DA_REVISION", "DA-1")).hasMessageContaining("PAY_REVISION_NOT_RESOLVED");
    }

    @Test void makerCheckerIsEnforced() {
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1");
        assertThatThrownBy(() -> service.verify(r.getId(), 2L, true)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThatThrownBy(() -> service.approve(r.getId(), 4L)).hasMessageContaining("ARREAR_VERIFICATION_REQUIRED");
        service.verify(r.getId(), 3L, true);
        assertThatThrownBy(() -> service.approve(r.getId(), 2L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThatThrownBy(() -> service.approve(r.getId(), 3L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThat(r.getStatus()).isEqualTo(LeaveFinancialRevisionStatus.VERIFIED);
        verifyNoInteractions(events);
    }

    @Test void arrearAfterRetirement_isEligible_payeeStaysRetired_noLeaveAccountAccess() {
        payee.setStatus(EmployeeStatus.RETIRED);
        revise("60000.00", "12.00");
        LeaveFinancialRevision r = calc("DA_REVISION", "DA-1");                       // no ACTIVE-status precondition
        assertThatThrownBy(() -> service.verify(r.getId(), 3L, false)).hasMessageContaining("PAYEE_PAYMENT_DETAILS_REQUIRE_VERIFICATION");
        service.verify(r.getId(), 3L, true); service.approve(r.getId(), 4L);
        assertThat(r.getStatus()).isEqualTo(LeaveFinancialRevisionStatus.DISBURSEMENT_PENDING);
        assertThat(payee.getStatus()).isEqualTo(EmployeeStatus.RETIRED);              // never reactivated
    }
    @Test void engineHasNoDependencyOnStatutoryLeaveLedgerOrBalances_soArrearCanNeverDebitLeave() {
        for (var f : LeaveFinancialRevisionService.class.getDeclaredFields()) {
            assertThat(f.getType()).isNotIn(StatutoryLeaveLedgerService.class, LeaveBalanceRepository.class, LeaveLedgerEntryRepository.class, LeaveEntitlementBalanceRepository.class);
        }
    }

    @Test void approvalRetryIsIdempotent_singlePayable() {
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1"); service.verify(r.getId(), 3L, true);
        LeaveFinancialRevision a = service.approve(r.getId(), 4L), b = service.approve(r.getId(), 4L);
        assertThat(b).isSameAs(a); verify(events, times(1)).saveAndFlush(any());
        assertThat(a.getFinancialEvent().getEventKind()).isEqualTo("EL_ENCASHMENT_ARREAR_PAYABLE"); // distinguishable from EL_ENCASHMENT_PAYABLE
        assertThat(a.getFinancialEvent().getSourceType()).isEqualTo("EL_ENCASHMENT_ARREAR");
        assertThat(a.getFinancialEvent().getAmount()).isEqualByComparingTo("600.00");
        assertThatThrownBy(() -> service.approve(r.getId(), 2L)).hasMessageContaining("ARREAR_ALREADY_PROCESSED"); // other actor cannot re-approve
    }

    @Test void payrollIngestionAndDisbursementAreIdempotent_serviceBookWrittenOnce_noLeaveDebitInEntry() {
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1"); service.verify(r.getId(), 3L, true); service.approve(r.getId(), 4L);
        LeaveFinancialEvent ev = r.getFinancialEvent();
        when(events.findByEventKindInAndStatusAndPayrollRunIsNull(any(), any())).thenAnswer(i -> ev.getPayrollRun() == null && ev.getStatus() == LeaveFinancialEventStatus.PENDING ? List.of(ev) : List.of());
        assertThat(service.pendingArrearEventsByEmployee()).containsKey(1L);          // retired payee is included
        assertThat(service.payrollHeadCode(ev)).isEqualTo("EL_ENCASHMENT_ARREAR");
        PayrollRun run = mock(PayrollRun.class); lenient().when(run.getId()).thenReturn(9L); lenient().when(run.getCycleYear()).thenReturn(2026); lenient().when(run.getCycleMonth()).thenReturn(7);
        service.ingest(ev, run); service.ingest(ev, run);
        assertThat(ev.getStatus()).isEqualTo(LeaveFinancialEventStatus.INGESTED);
        assertThat(service.pendingArrearEventsByEmployee()).isEmpty();                // a retry of ingestion yields no second payable
        when(events.findByPayrollRunIdAndEventKindIn(any(), any())).thenReturn(List.of(ev));
        when(revisions.findByFinancialEventIdIn(any())).thenReturn(List.of(r));
        service.onRunFinalized(run); service.onRunFinalized(run);
        assertThat(ev.getStatus()).isEqualTo(LeaveFinancialEventStatus.DISBURSED);
        assertThat(r.getStatus()).isEqualTo(LeaveFinancialRevisionStatus.DISBURSED);
        org.mockito.ArgumentCaptor<EmployeeServiceBook> sb = org.mockito.ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBook, times(1)).saveAndFlush(sb.capture());
        assertThat(sb.getValue().getLeaveSourceType()).isEqualTo(LeaveFinancialRevision.IN_SERVICE_EL);
        assertThat(sb.getValue().getLeaveSourceId()).isEqualTo(7L);
        assertThat(sb.getValue().getLeaveRevisionId()).isEqualTo(r.getId());
        assertThat(sb.getValue().getLeaveFinancialEventId()).isEqualTo(ev.getId());
        assertThat(sb.getValue().getLeaveLedgerEntryId()).isNull();                   // an arrear entry never references a leave debit
        assertThat(sb.getValue().getRemarks()).contains("NO leave debit").contains("ELE-7").contains("DA-1");
    }

    // ---- RBAC: SYSTEM_ADMIN holds none of the financial roles (no hierarchy), so role-gated endpoints exclude it ----
    @Test void financialApprovalEndpointsRequireFinanceRoleOnly() {
        for (Method m : LeaveFinancialRevisionController.class.getDeclaredMethods()) {
            PreAuthorize p = m.getAnnotation(PreAuthorize.class);
            if (p != null) assertThat(p.value()).isEqualTo("hasRole('FINANCE_ADMIN')");
        }
        assertThat(LeaveEncashmentController.class.getMethods()).filteredOn(m -> m.getName().equals("financeApprove"))
                .allSatisfy(m -> assertThat(m.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('FINANCE_ADMIN', 'FIN_ADMIN_DISB')"));
        assertThat(LeaveEncashmentController.class.getMethods()).filteredOn(m -> m.getName().equals("hrApprove"))
                .allSatisfy(m -> assertThat(m.getAnnotation(PreAuthorize.class).value()).doesNotContain("SYSTEM_ADMIN"));
    }
    @Test void originalPayableIdentity_isCreatedOnceAndAdvancedOnce() {
        LeaveEncashmentApplication app = new LeaveEncashmentApplication(payee, EncashmentType.IN_SERVICE_EL, new BigDecimal("15"), BigDecimal.ZERO);
        ReflectionTestUtils.setField(app, "id", 7L); app.setGrossAmount(new BigDecimal("33000.00"));
        List<LeaveFinancialEvent> store = new ArrayList<>();
        doAnswer(i -> store.stream().filter(e -> e.getStatus() != LeaveFinancialEventStatus.REVERSED).findFirst()).when(events).findBySourceTypeAndSourceIdAndEventKindAndStatusNot(any(), any(), any(), any());
        doAnswer(i -> { LeaveFinancialEvent e = i.getArgument(0); store.add(e); return e; }).when(events).saveAndFlush(any());
        LeaveFinancialEvent a = service.trackOriginalInService(app, maker), b = service.trackOriginalInService(app, maker);
        assertThat(b).isSameAs(a); assertThat(a.getEventKind()).isEqualTo("EL_ENCASHMENT_PAYABLE"); verify(events, times(1)).saveAndFlush(any());
        PayrollRun run = mock(PayrollRun.class);
        service.advanceOriginalInService(7L, run, false); service.advanceOriginalInService(7L, run, false);
        assertThat(a.getStatus()).isEqualTo(LeaveFinancialEventStatus.INGESTED);
        service.advanceOriginalInService(7L, run, true); service.advanceOriginalInService(7L, run, true);
        assertThat(a.getStatus()).isEqualTo(LeaveFinancialEventStatus.DISBURSED);
        service.reverseOriginalInService(7L);   // DISBURSED events are excluded only if reversed; here it is still live so it reverses
        assertThat(a.getStatus()).isEqualTo(LeaveFinancialEventStatus.REVERSED);
    }
    // ---- CONFIRMED payment routing: ACTIVE -> payroll, non-active -> supplementary disbursement ----
    @Test void activePayeeArrear_isNotRoutedToSupplementary_payrollConsumesTheEvent() {
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1"); service.verify(r.getId(), 3L, false); service.approve(r.getId(), 4L);
        verifyNoInteractions(supplementary);
    }
    @Test void retiredPayeeArrear_isRoutedToSupplementary_maker_isTheApprover_payeeVerificationCarried() {
        payee.setStatus(EmployeeStatus.RETIRED);
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1"); service.verify(r.getId(), 3L, true); service.approve(r.getId(), 4L);
        verify(supplementary).createFor(eq("IN_SERVICE_EL_ENCASHMENT_ARREAR"), eq(r.getId()), any(), eq(r.getFinancialEvent()), eq(payee), eq(r.getArrearAmount()), eq(approver), eq(true));
        assertThat(payee.getStatus()).isEqualTo(EmployeeStatus.RETIRED);
    }
    @Test void payeeWhoSeparatesAfterApproval_isStrandedNoMore_routedAtPayrollTime() {
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1"); service.verify(r.getId(), 3L, true); service.approve(r.getId(), 4L);
        verifyNoInteractions(supplementary);
        payee.setStatus(EmployeeStatus.RESIGNED);
        when(revisions.findByFinancialEventIdIn(any())).thenReturn(List.of(r));
        service.routePendingForNonActive(Map.of(1L, List.of(r.getFinancialEvent())), Set.of(2L, 3L, 4L));       // payee 1 is not payroll-active
        verify(supplementary).createFor(any(), eq(r.getId()), any(), eq(r.getFinancialEvent()), eq(payee), any(), eq(approver), eq(true));
        service.routePendingForNonActive(Map.of(1L, List.of(r.getFinancialEvent())), Set.of(1L));                // an active payee is left to payroll
        verify(supplementary, times(1)).createFor(any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }
    @Test void supplementaryPayment_completesTheArrear_serviceBookOnce() {
        payee.setStatus(EmployeeStatus.RETIRED);
        revise("60000.00", "12.00"); LeaveFinancialRevision r = calc("DA_REVISION", "DA-1"); service.verify(r.getId(), 3L, true); service.approve(r.getId(), 4L);
        when(revisions.findByFinancialEventIdIn(any())).thenReturn(List.of(r));
        Long sb1 = service.onEventDisbursed(r.getFinancialEvent(), "supplementary disbursement UTR-1 on 2026-09-30"), sb2 = service.onEventDisbursed(r.getFinancialEvent(), "retry");
        assertThat(sb1).isEqualTo(900L).isEqualTo(sb2); verify(serviceBook, times(1)).saveAndFlush(any());
        assertThat(r.getStatus()).isEqualTo(LeaveFinancialRevisionStatus.DISBURSED);
    }
}
