package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EncashmentGateDecisionRequest;
import in.gov.jci.hrms.dto.LeaveEncashmentRequest;
import in.gov.jci.hrms.dto.LeaveEncashmentResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.InsufficientLeaveBalanceException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** P3: in-service EL encashment against the ONE unified statutory EL pool (real StatutoryLeaveLedgerService, mocked persistence). */
@ExtendWith(MockitoExtension.class)
class LeaveEncashmentUnifiedPoolTest {
    @Mock LeaveEncashmentApplicationRepository encashments; @Mock LeaveEntitlementBalanceRepository legacyBalances; @Mock LeaveLedgerEntryRepository legacyLedger;
    @Mock EmployeeServiceBookRepository serviceBook; @Mock EmployeeRepository employees; @Mock LeaveTypeRepository leaveTypes;
    @Mock RegularPayFixationRepository fixations; @Mock DaRateHistoryRepository daRates; @Mock LeaveBalanceRepository balances; @Mock LeaveLedgerEntryRepository ledger;
    @Mock LeaveFinancialRevisionService revisionService;
    @Mock SupplementaryDisbursementService supplementaryService;

    LeaveEncashmentService service; Employee employee, hrOfficer, financeOfficer, otherFinance; LeaveType el; LeaveBalance pool; int year = LocalDate.now().getYear();
    LeaveEncashmentApplication application;

    @BeforeEach void setUp() {
        service = new LeaveEncashmentService(encashments, legacyBalances, legacyLedger, serviceBook, employees, leaveTypes, fixations, daRates);
        StatutoryLeaveLedgerService statutory = new StatutoryLeaveLedgerService(balances, ledger);
        service.setStatutoryLeaveLedgerService(statutory); service.setLeaveFinancialRevisionService(revisionService);
        service.setSupplementaryDisbursementService(supplementaryService);
        Department d = new Department("D", "D"); Designation g = new Designation("G");
        employee = emp("A", 1L, d, g); hrOfficer = emp("H", 98L, d, g); financeOfficer = emp("F", 99L, d, g); otherFinance = emp("O", 100L, d, g);
        el = new LeaveType("EL", "Earned Leave", new BigDecimal("30"), true, true); ReflectionTestUtils.setField(el, "id", 2L);
        // 40, not 20: CONFIRMED rule E3 (50% max cap) makes any balance below 30 unable to satisfy the CONFIRMED 15-day minimum at all
        // (50% of 20 is only 10) - see insufficientUnifiedBalanceIsControlled_andReservesNothing() and noResidualReserve...() below for the
        // cap's own edge cases; every other test here just needs headroom for its "apply 15.00" scenario.
        pool = new LeaveBalance(employee, el, year, new BigDecimal("40")); pool.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        GradeScaleMaster scale = new GradeScaleMaster("E2", Cadre.EXECUTIVE, 2, false, new BigDecimal("40000"), new BigDecimal("80000")); scale.setScaleType(ScaleType.IDA);
        lenient().when(employees.findById(1L)).thenReturn(Optional.of(employee)); lenient().when(employees.findById(98L)).thenReturn(Optional.of(hrOfficer));
        lenient().when(employees.findById(99L)).thenReturn(Optional.of(financeOfficer)); lenient().when(employees.findById(100L)).thenReturn(Optional.of(otherFinance));
        lenient().when(leaveTypes.findByCode("EL")).thenReturn(Optional.of(el));
        lenient().when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(1L, 2L, year)).thenReturn(Optional.of(pool));
        lenient().when(balances.findForUpdate(1L, 2L, year)).thenReturn(Optional.of(pool));
        lenient().when(fixations.findByEmployeeIdAndCurrentTrue(1L)).thenReturn(Optional.of(new RegularPayFixation(employee, scale, new BigDecimal("60000.00"), LocalDate.of(2020, 1, 1))));
        lenient().when(daRates.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(any(), any()))
                .thenReturn(Optional.of(new DaRateHistory(ScaleType.IDA, LocalDate.of(2026, 1, 1), new BigDecimal("50.00"), true)));
        lenient().when(encashments.saveAndFlush(any())).thenAnswer(i -> { LeaveEncashmentApplication a = i.getArgument(0); if (a.getId() == null) ReflectionTestUtils.setField(a, "id", 5L); return a; });
        lenient().when(ledger.saveAndFlush(any())).thenAnswer(i -> { LeaveLedgerEntry e = i.getArgument(0); ReflectionTestUtils.setField(e, "id", 700L); return e; });
        lenient().when(serviceBook.saveAndFlush(any())).thenAnswer(i -> { EmployeeServiceBook s = i.getArgument(0); ReflectionTestUtils.setField(s, "id", 900L); return s; });
        lenient().when(revisionService.trackOriginalInService(any(), any())).thenAnswer(i -> { LeaveFinancialEvent e = new LeaveFinancialEvent(employee, "EL_ENCASHMENT", 5L, "EL_ENCASHMENT_PAYABLE", BigDecimal.ONE, LocalDate.now(), year, 1, "r", null); ReflectionTestUtils.setField(e, "id", 800L); return e; });
    }
    private Employee emp(String c, long id, Department d, Designation g) { Employee e = new Employee("E-" + c, c, c, c + "@x.in", LocalDate.of(2015, 1, 1), d, g); ReflectionTestUtils.setField(e, "id", id); return e; }
    private LeaveEncashmentResponse apply(String days) {
        LeaveEncashmentResponse r = service.apply(new LeaveEncashmentRequest(1L, EncashmentType.IN_SERVICE_EL, new BigDecimal(days), null), 1L, false);
        ArgumentCaptor<LeaveEncashmentApplication> c = ArgumentCaptor.forClass(LeaveEncashmentApplication.class);
        verify(encashments, atLeastOnce()).saveAndFlush(c.capture()); application = c.getValue();
        lenient().when(encashments.findForUpdate(5L)).thenReturn(Optional.of(application));
        return r;
    }
    private void bothGatesApprove() {
        service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 98L);
        service.financeApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 99L);
    }

    @Test void submissionReservesFromTheSingleUnifiedPool_andFreezesThePaySnapshot() {
        apply("15.00");
        assertThat(pool.getReservedDays()).isEqualByComparingTo("15"); assertThat(pool.getUnifiedAvailableDays()).isEqualByComparingTo("25");
        verifyNoInteractions(legacyBalances, legacyLedger);                          // no separate encashable/enjoyable balance is consulted or mutated
        assertThat(application.getBasicPayApplied()).isEqualByComparingTo("60000.00");
        assertThat(application.getDaAmountApplied()).isEqualByComparingTo("30000.00");
        assertThat(application.getPayDivisor()).isEqualTo(30);
        assertThat(application.getCalcFormulaVersion()).isEqualTo(LeaveFinancialRevisionService.FORMULA_VERSION);
        assertThat(application.getCalcEffectiveDate()).isEqualTo(LocalDate.now());
        assertThat(application.getGrossAmount()).isEqualByComparingTo("45000.00");   // (60000 + 50% DA) / 30 x 15
    }
    @Test void physicalElAndEncashmentShareOnePool_secondCannotOverdrawIt() {
        apply("15.00");                                                                    // reserves 15 of 40; 25 remain
        LeaveApplication physical = new LeaveApplication(employee, el, LocalDate.of(year, 3, 1), LocalDate.of(year, 3, 10), new BigDecimal("30"), "x");
        assertThatThrownBy(() -> new StatutoryLeaveLedgerService(balances, ledger).reserve(physical, el, new BigDecimal("30"))).isInstanceOf(InsufficientLeaveBalanceException.class);
        assertThat(pool.getReservedDays()).isEqualByComparingTo("15");
    }
    @Test void insufficientUnifiedBalanceIsControlled_andReservesNothing() {
        pool = new LeaveBalance(employee, el, year, new BigDecimal("10")); pool.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        // The sufficiency check (apply()) short-circuits before ever locking via reserveEncashment(), so findForUpdate is never called here - lenient.
        lenient().when(balances.findForUpdate(1L, 2L, year)).thenReturn(Optional.of(pool)); when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(1L, 2L, year)).thenReturn(Optional.of(pool));
        assertThatThrownBy(() -> apply("15.00")).isInstanceOf(InsufficientLeaveBalanceException.class);
        assertThat(pool.getReservedDays()).isZero();
    }
    @Test void reconciliationRequiredAccountIsReturnedAsControlledState_neverGuessed() {
        pool.setAuthorityState(LeaveAuthorityState.RECONCILIATION_REQUIRED);
        assertThatThrownBy(() -> apply("15.00")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("LEAVE_RECONCILIATION_REQUIRED");
        assertThat(pool.getReservedDays()).isZero(); verifyNoInteractions(legacyBalances);
    }
    @Test void rejectionReleasesTheReservation() {
        apply("15.00");
        service.hrApprove(5L, new EncashmentGateDecisionRequest(false, "no"), 98L);
        assertThat(pool.getReservedDays()).isZero(); assertThat(pool.getUnifiedAvailableDays()).isEqualByComparingTo("40");
        verify(ledger, never()).saveAndFlush(any());
    }
    @Test void financeRejectionAlsoReleasesTheReservation() {
        apply("15.00");
        service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 98L);
        service.financeApprove(5L, new EncashmentGateDecisionRequest(false, "no"), 99L);
        assertThat(pool.getReservedDays()).isZero(); verify(ledger, never()).saveAndFlush(any());
    }
    @Test void approvalPostsExactlyOneImmutableDebit_projectionEqualsLedger_serviceBookTraceable() {
        apply("15.00"); bothGatesApprove();
        ArgumentCaptor<LeaveLedgerEntry> e = ArgumentCaptor.forClass(LeaveLedgerEntry.class);
        verify(ledger, times(1)).saveAndFlush(e.capture());
        LeaveLedgerEntry debit = e.getValue();
        assertThat(debit.getSource()).isEqualTo(LeaveLedgerSource.EL_ENCASHMENT_DEBIT); assertThat(debit.getDeltaDays()).isEqualByComparingTo("-15");
        assertThat(debit.getPreBalance()).isEqualByComparingTo("40"); assertThat(debit.getPostBalance()).isEqualByComparingTo("25");
        assertThat(pool.getPermanentBalance()).isEqualByComparingTo(debit.getPostBalance());             // projection == ledger-derived (40 - 15)
        assertThat(pool.getReservedDays()).isZero(); assertThat(application.getStatutoryDebitEntry()).isSameAs(debit);
        assertThat(application.isPayrollEligible()).isTrue();
        ArgumentCaptor<EmployeeServiceBook> sb = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBook).saveAndFlush(sb.capture());
        assertThat(sb.getValue().getLeaveSourceType()).isEqualTo("IN_SERVICE_EL_ENCASHMENT"); assertThat(sb.getValue().getLeaveSourceId()).isEqualTo(5L);
        assertThat(sb.getValue().getLeaveLedgerEntryId()).isEqualTo(700L); assertThat(sb.getValue().getLeaveFinancialEventId()).isEqualTo(800L);
        assertThat(sb.getValue().getBasicPay()).isEqualByComparingTo("60000.00");                        // frozen snapshot, not the current fixation
        verify(revisionService, atLeastOnce()).trackOriginalInService(any(), any());
    }
    @Test void secondApprovalAttemptIsRejected_noSecondDebit() {
        apply("15.00"); bothGatesApprove();
        assertThatThrownBy(() -> service.financeApprove(5L, new EncashmentGateDecisionRequest(true, "again"), 100L)).isInstanceOf(BusinessRuleViolationException.class);
        verify(ledger, times(1)).saveAndFlush(any());
    }
    @Test void laterDaHikeDoesNotSilentlyTopUpUnifiedClaim_itMustGoThroughArrearWorkflow() {
        apply("15.00");
        lenient().when(daRates.findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(any(), any()))
                .thenReturn(Optional.of(new DaRateHistory(ScaleType.IDA, LocalDate.of(2026, 6, 1), new BigDecimal("60.00"), true)));
        service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 98L);
        LeaveEncashmentResponse r = service.financeApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 99L);
        assertThat(r.arrearSettled()).isTrue(); assertThat(r.arrearAmount()).isEqualByComparingTo("0");
        assertThat(application.getGrossAmount()).isEqualByComparingTo("45000.00");                       // original entitlement untouched
    }
    @Test void makerCheckerOnEncashmentApproval() {
        apply("15.00");
        assertThatThrownBy(() -> service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "self"), 1L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 98L);
        assertThatThrownBy(() -> service.financeApprove(5L, new EncashmentGateDecisionRequest(true, "same"), 98L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThatThrownBy(() -> service.financeApprove(5L, new EncashmentGateDecisionRequest(true, "self"), 1L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        verify(ledger, never()).saveAndFlush(any());
        assertThat(pool.getReservedDays()).isEqualByComparingTo("15");                                    // still held, not debited
    }
    @Test void postApprovalCorrection_postsLinkedImmutableReversal_debitUntouched_retrySafe() {
        apply("15.00"); bothGatesApprove();
        LeaveLedgerEntry debit = application.getStatutoryDebitEntry(); BigDecimal debitDelta = debit.getDeltaDays();
        service.reverseApproved(5L, "posted in error", 100L);
        ArgumentCaptor<LeaveLedgerEntry> all = ArgumentCaptor.forClass(LeaveLedgerEntry.class);
        verify(ledger, times(2)).saveAndFlush(all.capture());
        LeaveLedgerEntry reversal = all.getAllValues().get(1);
        assertThat(reversal.getSource()).isEqualTo(LeaveLedgerSource.EL_ENCASHMENT_REVERSAL); assertThat(reversal.getDeltaDays()).isEqualByComparingTo("15");
        assertThat(reversal.getReversalOf()).isSameAs(debit); assertThat(debit.getDeltaDays()).isEqualByComparingTo(debitDelta);   // original debit immutable
        assertThat(pool.getPermanentBalance()).isEqualByComparingTo("40"); assertThat(reversal.getPostBalance()).isEqualByComparingTo("40"); // 40 - 15 + 15, projection == ledger
        assertThat(application.isReversed()).isTrue(); assertThat(application.isPayrollEligible()).isFalse();
        verify(revisionService).reverseOriginalInService(5L);
        service.reverseApproved(5L, "retry", 100L);
        verify(ledger, times(2)).saveAndFlush(any());                                   // retry posts no second +15
    }
    /** Gate C: the reversal is a NEW compensating Service Book entry (its own source type); the original sanction entry is kept as it was, no money is calculated, and a retry writes nothing. */
    @Test void postApprovalCorrection_writesACompensatingServiceBookEntry_originalKept_noMoney_retrySafe() {
        service.setLeaveServiceBookPostingService(new LeaveServiceBookPostingService(serviceBook, mock(LeaveApplicationRepository.class)));
        apply("15.00"); bothGatesApprove();
        EmployeeServiceBook original = application.getServiceBookEntry();
        assertThat(original.getEventType()).isEqualTo("EARNED_LEAVE_ENCASHABLE"); BigDecimal originalGross = original.getGrossAmount();

        service.reverseApproved(5L, "posted in error", 100L);
        ArgumentCaptor<EmployeeServiceBook> written = ArgumentCaptor.forClass(EmployeeServiceBook.class);
        verify(serviceBook, times(2)).saveAndFlush(written.capture());               // the sanction entry + the compensating entry
        EmployeeServiceBook reversal = written.getAllValues().get(1);
        assertThat(reversal).isNotSameAs(original);
        assertThat(reversal.getEventType()).isEqualTo(LeaveServiceBookPostingService.ENCASHMENT_REVERSED_EVENT_TYPE).isEqualTo("EARNED_LEAVE_ENCASHABLE_REVERSED");
        assertThat(reversal.getLeaveSourceType()).isEqualTo("IN_SERVICE_EL_ENCASHMENT_REVERSAL"); assertThat(reversal.getLeaveSourceId()).isEqualTo(5L);
        assertThat(reversal.getLeaveLedgerEntryId()).as("the linked reversal ledger entry").isEqualTo(700L); assertThat(reversal.getLeaveFinancialEventId()).as("the original payable").isEqualTo(800L);
        assertThat(reversal.getOrderNumber()).isEqualTo("ELE-5"); assertThat(reversal.isMigrated()).isFalse();
        assertThat(reversal.getGrossAmount()).as("Service Book calculates no money").isNull(); assertThat(reversal.getDaysEncashed()).isNull(); assertThat(reversal.getBasicPay()).isNull();
        assertThat(reversal.getRemarks()).contains("In-service Earned Leave encashment ELE-5").contains("was reversed on").contains("posted in error").contains("Reversed by E-").contains("The original entry is retained.");
        assertThat(original.getEventType()).as("the original entry is untouched").isEqualTo("EARNED_LEAVE_ENCASHABLE");
        assertThat(original.getLeaveSourceType()).isEqualTo("IN_SERVICE_EL_ENCASHMENT"); assertThat(original.getGrossAmount()).isEqualByComparingTo(originalGross);

        service.reverseApproved(5L, "retry", 100L);
        verify(serviceBook, times(2)).saveAndFlush(any());                            // retry: no third entry
    }
    @Test void postApprovalCorrectionIsRefusedOnceInPayroll_andByTheApplicant() {
        apply("15.00"); bothGatesApprove();
        assertThatThrownBy(() -> service.reverseApproved(5L, "self", 1L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        ReflectionTestUtils.setField(application, "payrollRun", mock(PayrollRun.class));
        assertThatThrownBy(() -> service.reverseApproved(5L, "late", 100L)).hasMessageContaining("REVERSAL_REQUIRES_FINANCIAL_RECOVERY");
        verify(ledger, times(1)).saveAndFlush(any());
    }
    // ---- CONFIRMED rules: 15 days minimum per request, 50% of available balance maximum per request, payment routing ----
    @Test void minimumIsFifteenDaysPerRequest_fourteenRejected_fifteenAccepted() {
        assertThatThrownBy(() -> apply("14.00")).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("at least 15");
        assertThat(pool.getReservedDays()).isZero();
        apply("15.00");
        assertThat(pool.getReservedDays()).isEqualByComparingTo("15");
    }
    /**
     * E3: claiming exactly the 50% ceiling (20 of the 40-day balance) succeeds with no additional,
     * unstated residual-reserve requirement on top of that explicit cap - e.g. no forced 30-day (or
     * any other) minimum-left-behind rule. Claiming beyond the ceiling is covered by
     * maximumEncashmentCappedAtFiftyPercentOfAvailableBalance() below.
     */
    @Test void noResidualReserveBeyondTheFiftyPercentCap_resultingElIsPreBalanceMinusDays() {
        apply("20.00");                                                                     // exactly 50% of the 40-day balance - the maximum allowed
        service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 98L);
        service.financeApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 99L);
        assertThat(pool.getPermanentBalance()).isEqualByComparingTo("20");                   // 40 - 20
        assertThat(pool.getUnifiedAvailableDays()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
    }
    @Test void maximumEncashmentCappedAtFiftyPercentOfAvailableBalance() {
        // 40-day balance -> 20-day ceiling; 21 days is >=15 (minimum satisfied) but exceeds the 50% cap.
        assertThatThrownBy(() -> apply("21.00"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot exceed 50%").hasMessageContaining("available 40").hasMessageContaining("maximum encashable 20.00");
        assertThat(pool.getReservedDays()).isZero();                                         // nothing reserved on a rejected application
    }
    @Test void balanceBelowThirty_cannotSatisfyBothTheFifteenDayMinimumAndTheFiftyPercentCapTogether() {
        // EL=20: 50% cap is 10, below the 15-day minimum - CONFIRMED as NOT_ELIGIBLE by the business rule's own worked example.
        pool = new LeaveBalance(employee, el, year, new BigDecimal("20")); pool.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        // The cap check short-circuits apply() before reserveEncashment()'s own lock, so findForUpdate is never called here - lenient.
        lenient().when(balances.findForUpdate(1L, 2L, year)).thenReturn(Optional.of(pool)); when(balances.findByEmployeeIdAndLeaveTypeIdAndYear(1L, 2L, year)).thenReturn(Optional.of(pool));
        assertThatThrownBy(() -> apply("15.00"))
                .isInstanceOf(BusinessRuleViolationException.class)
                .hasMessageContaining("cannot exceed 50%").hasMessageContaining("maximum encashable 10.00");
        assertThat(pool.getReservedDays()).isZero();
    }
    @Test void noCumulativeMode_configurationCannotChangeTheRule() {
        for (var f : LeaveEncashmentService.class.getDeclaredFields()) assertThat(f.getName()).isNotEqualTo("minimumDaysMode").isNotEqualTo("minimumDays");
    }
    @Test void activeEmployeeEncashment_isPayrollEligible_notRoutedToSupplementary() {
        apply("15.00"); bothGatesApprove();
        assertThat(application.isPayrollEligible()).isTrue();
        verifyNoInteractions(supplementaryService);
    }
    /** E7/E8, unified-pool path: withdrawal while PENDING releases the reservation back to the shared pool; a repeat application in the same year then succeeds. */
    @Test void withdraw_whilePending_releasesReservation_andFreesUpTheCalendarYearForANewApplication() {
        apply("15.00");
        LeaveEncashmentResponse response = service.withdraw(5L, "changed my mind", 1L);
        assertThat(response.withdrawnAt()).isNotNull();
        assertThat(pool.getReservedDays()).isZero(); assertThat(pool.getUnifiedAvailableDays()).isEqualByComparingTo("40");

        apply("15.00");                                                                     // a fresh application in the same year now succeeds
        assertThat(pool.getReservedDays()).isEqualByComparingTo("15");
    }
    @Test void withdraw_afterHrApproval_throws() {
        apply("15.00");
        service.hrApprove(5L, new EncashmentGateDecisionRequest(true, "ok"), 98L);
        assertThatThrownBy(() -> service.withdraw(5L, "too late", 1L)).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("already been decided");
        assertThat(pool.getReservedDays()).isEqualByComparingTo("15");                       // untouched
    }
    @Test void retiredEmployeeEncashment_goesToSupplementary_notPayroll_andStaysRetired() {
        employee.setStatus(EmployeeStatus.RETIRED);
        apply("15.00"); bothGatesApprove();
        assertThat(application.isPayrollEligible()).isFalse();
        verify(supplementaryService).createFor(eq(SupplementaryDisbursement.IN_SERVICE_ORIGINAL), eq(5L), eq("ELE-5"), any(), eq(employee), eq(application.getGrossAmount()), eq(financeOfficer), eq(false));
        assertThat(employee.getStatus()).isEqualTo(EmployeeStatus.RETIRED);
        verify(ledger, times(1)).saveAndFlush(any());                                        // exactly the one original EL debit, nothing extra for the route
    }
}
