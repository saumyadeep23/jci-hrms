package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CpfApplicationSanctionRequest;
import in.gov.jci.hrms.dto.CpfResolvedRateDto;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CpfSanctionWorkbenchTest {
    @Mock CpfApplicationRepository applications;
    @Mock CpfApplicationLedgerAllocationRepository allocations;
    @Mock CpfLoanApplicationRepository loanRepository;
    @Mock CpfWithdrawalPurposeMasterRepository purposes;
    @Mock CpfWithdrawalRuleService rules;
    @Mock CpfWithdrawalRuleEngine engine;
    @Mock CpfHeadMasterRepository heads;
    @Mock EmployeeRepository employees;
    @Mock CpfTrustMemberLedgerEntryRepository ledger;
    @Mock CpfLoanApplicationService loans;
    @Mock CpfRateResolutionService rates;
    @Mock CpfRuleDocumentRepository documents;
    @Mock RegularPayFixationRepository pay;
    @InjectMocks CpfApplicationService service;
    CpfApplication application;
    CpfWithdrawalRuleDetail detail;
    CpfWithdrawalPurposeMaster purpose;
    Employee employee;
    UUID id = UUID.randomUUID();
    BigDecimal amount = new BigDecimal("10000");

    @BeforeEach
    void setup() {
        employee = mock(Employee.class);
        when(employee.getId()).thenReturn(2811L);
        purpose = mock(CpfWithdrawalPurposeMaster.class);
        var type = mock(CpfWithdrawalTypeMaster.class);
        var version = mock(CpfWithdrawalRuleVersion.class);
        detail = mock(CpfWithdrawalRuleDetail.class);
        when(purpose.getType()).thenReturn(type);
        when(type.isRefundable()).thenReturn(true);
        when(purpose.getCode()).thenReturn("TEMPORARY_HARDSHIP");
        when(purpose.getId()).thenReturn(UUID.randomUUID());
        when(version.getId()).thenReturn(UUID.randomUUID());
        when(detail.getInterestMethod()).thenReturn("JCI_TRUST_PRINCIPAL_FIRST");
        when(detail.getDefaultTenureMonths()).thenReturn(20);
        when(detail.getMinTenureMonths()).thenReturn(12);
        when(detail.getMaxTenureMonths()).thenReturn(60);
        application = new CpfApplication("CPFA/2026/1", "2811", purpose, version, amount, amount, "[]");
        ReflectionTestUtils.setField(application, "id", id);
        when(applications.findById(id)).thenReturn(Optional.of(application));
        when(applications.findByIdForUpdate(id)).thenReturn(Optional.of(application));
        when(employees.findByEmployeeCode("2811")).thenReturn(Optional.of(employee));
        when(purposes.findByCode("TEMPORARY_HARDSHIP")).thenReturn(Optional.of(purpose));
        when(rules.resolveActiveVersion(eq("TEMPORARY_HARDSHIP"), any())).thenReturn(Optional.of(version));
        when(rules.requireDetail(version)).thenReturn(detail);
        when(engine.evaluateCeiling(eq(detail), any())).thenReturn(new CpfWithdrawalRuleEngine.CeilingResult(amount, amount.multiply(BigDecimal.TEN), List.of(), List.of()));
        when(engine.evaluateServiceEligibility(eq(detail), eq(employee), any())).thenReturn(new CpfWithdrawalRuleEngine.ServiceEligibilityResult(true, "Eligible"));
        when(engine.evaluateFrequency(eq(detail), eq("2811"), any(), any(), eq(id))).thenReturn(new CpfWithdrawalRuleEngine.FrequencyResult(true, "Eligible", 0));
        when(engine.allocateDebitAcrossHeads(eq(detail), any(), any())).thenAnswer(call -> new CpfWithdrawalRuleEngine.HeadAllocation(Map.of("HEAD_B", call.getArgument(1)), List.of()));
        var eligibleHeads = new java.util.ArrayList<CpfRuleHeadEligibility>();
        for (String code : List.of("HEAD_A", "HEAD_B", "HEAD_C")) {
            var head = mock(CpfHeadMaster.class);
            when(head.getCode()).thenReturn(code); when(head.getName()).thenReturn(code);
            when(heads.findByCode(code)).thenReturn(Optional.of(head));
            if (!code.equals("HEAD_C")) {
                var eligible = mock(CpfRuleHeadEligibility.class); when(eligible.getHead()).thenReturn(head); eligibleHeads.add(eligible);
            }
        }
        when(engine.resolveEligibleHeadsOrdered(detail)).thenReturn(eligibleHeads);
        var opening = new CpfTrustMemberLedgerEntry(employee, "2026-2027", LocalDate.now(), CpfLedgerEntryType.OPENING_BALANCE,
                new BigDecimal("30000"), new BigDecimal("20000"), new BigDecimal("50000"), new BigDecimal("100000"));
        when(ledger.findFirstByEmployee_IdOrderByValueDateDescIdDesc(2811L)).thenReturn(Optional.of(opening));
        when(rates.resolveStatutoryRate(anyString())).thenReturn(new CpfResolvedRateDto(new BigDecimal("8.25"), new BigDecimal("9.25"), "2026-2027", "2026-2027", false));
        when(loans.computeMonthlyRecovery(any(), anyInt())).thenCallRealMethod();
        when(loans.computeTotalInterest(any(), anyInt(), any())).thenCallRealMethod();
        when(loans.resolveInterestInstallmentsFromPolicy(anyInt())).thenReturn(4);
    }

    private CpfApplicationSanctionRequest request(LocalDate date) { return new CpfApplicationSanctionRequest(amount, 20, null, null, null, null, date); }

    @Test
    void previewShowsCurrentHeadsHistoryAndPrincipalFirstRecoveryWithoutPosting() {
        var withdrawal = new CpfTrustMemberLedgerEntry(employee, "2025-2026", LocalDate.now().minusYears(1), CpfLedgerEntryType.LOAN_WITHDRAWAL,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        ReflectionTestUtils.setField(withdrawal, "id", 1L);
        withdrawal.setReferenceDocNo("OLD/1"); withdrawal.setTotalDebit(new BigDecimal("5000"));
        when(ledger.findByEmployee_IdOrderByValueDateAscIdAsc(2811L)).thenReturn(List.of(withdrawal));
        var result = service.previewSanction(id, request(LocalDate.now().minusYears(1)));
        assertThat(result.canSanction()).isTrue();
        assertThat(result.headBalances()).hasSize(3);
        var vpf = result.headBalances().stream().filter(h -> h.headCode().equals("HEAD_B")).findFirst().orElseThrow();
        assertThat(vpf.availableBalance()).isEqualByComparingTo("50000");
        assertThat(vpf.balanceAfterDebit()).isEqualByComparingTo("40000");
        assertThat(result.previousWithdrawals()).extracting(h -> h.reference()).containsExactly("OLD/1");
        assertThat(result.repaymentPreview().monthlyPrincipalInstallment()).isEqualByComparingTo("500");
        assertThat(result.repaymentPreview().interestPhaseStartInstallment()).isEqualTo(21);
        assertThat(result.recoveryCommencementPeriod()).isEqualTo(java.time.YearMonth.from(LocalDate.now().minusYears(1)).plusMonths(1));
        verify(rates).resolveStatutoryRate(IncomingFundTransferService.financialYearFor(LocalDate.now().minusYears(1)));
        verify(applications, never()).save(any()); verify(ledger, never()).save(any());
    }

    @Test
    void sanctionPreservesActualActionTimestampAndSeparatelyStoresBacklogDate() {
        LocalDate oldDate = LocalDate.now().minusMonths(3);
        Instant before = Instant.now();
        var result = service.sanction(id, request(oldDate));
        assertThat(result.sanctionDate()).isEqualTo(oldDate);
        assertThat(result.sanctionedAt()).isBetween(before, Instant.now());
        assertThat(application.getRecoveryStartDate()).isEqualTo(java.time.YearMonth.from(oldDate).plusMonths(1).atDay(1));
    }

    @Test
    void serverDateModeRejectsBackdatingAndDefaultsToToday() {
        ReflectionTestUtils.setField(service, "backlogSanctionDateEnabled", false);
        assertThatThrownBy(() -> service.previewSanction(id, request(LocalDate.now().minusDays(1)))).hasMessageContaining("disabled");
        assertThat(service.sanction(id, request(null)).sanctionDate()).isEqualTo(LocalDate.now());
    }

    @Test
    void futureDatesAreRejectedBeforeSanction() {
        assertThatThrownBy(() -> service.sanction(id, request(LocalDate.now().plusDays(1)))).hasMessageContaining("future");
        assertThat(application.getStatus()).isEqualTo(CpfApplicationStatus.APPLIED);
    }

    @Test
    void nonRefundableWithdrawalHasNoRecoverySchedule() {
        when(purpose.getType().isRefundable()).thenReturn(false);
        assertThat(service.previewSanction(id, request(null)).repaymentPreview()).isNull();
    }

    private CpfApplicationSanctionRequest split(Map<String, BigDecimal> debits) {
        return new CpfApplicationSanctionRequest(amount, 20, null, null, null, null, null, debits);
    }

    @Test
    void officialSplitIsPersistedAndDisbursementPostsExactlyThatSplit() {
        when(purpose.getType().isRefundable()).thenReturn(false);
        service.sanction(id, split(Map.of("HEAD_A", new BigDecimal("3000"), "HEAD_B", new BigDecimal("7000"))));
        var captor = org.mockito.ArgumentCaptor.forClass(CpfApplicationLedgerAllocation.class);
        verify(allocations, times(2)).save(captor.capture());
        when(allocations.findByApplication_Id(id)).thenReturn(captor.getAllValues());
        var result = service.disburse(id);
        var debit = org.mockito.ArgumentCaptor.forClass(CpfTrustMemberLedgerEntry.class);
        verify(ledger).save(debit.capture());
        assertThat(debit.getValue().getEeShareDebit()).isEqualByComparingTo("3000");
        assertThat(debit.getValue().getVpfDebit()).isEqualByComparingTo("7000");
        assertThat(result.status()).isEqualTo(CpfApplicationStatus.DISBURSED);
        verify(allocations, times(2)).save(any()); // no duplicate allocation rows at disbursement
    }

    @Test
    void mismatchedOrRestrictedOrOverdrawnDebitsAreRejected() {
        assertThatThrownBy(() -> service.sanction(id, split(Map.of("HEAD_A", new BigDecimal("1000")))))
                .hasMessageContaining("must equal");
        assertThatThrownBy(() -> service.sanction(id, split(Map.of("HEAD_C", amount))))
                .hasMessageContaining("not permitted");
        assertThatThrownBy(() -> service.sanction(id, split(Map.of("HEAD_A", new BigDecimal("40000")))))
                .hasMessageContaining("available balance");
        verify(allocations, never()).save(any());
    }

    @Test
    void insufficientFundsAtDisbursementDoNotSilentlyChangeApprovedHeads() {
        when(purpose.getType().isRefundable()).thenReturn(false);
        service.sanction(id, split(Map.of("HEAD_A", amount)));
        var head = heads.findByCode("HEAD_A").orElseThrow();
        when(allocations.findByApplication_Id(id)).thenReturn(List.of(new CpfApplicationLedgerAllocation(application, head, amount)));
        var lowerBalance = new CpfTrustMemberLedgerEntry(employee, "2026-2027", LocalDate.now(), CpfLedgerEntryType.OPENING_BALANCE,
                new BigDecimal("100"), new BigDecimal("20000"), new BigDecimal("50000"), new BigDecimal("70100"));
        when(ledger.findFirstByEmployee_IdOrderByValueDateDescIdDesc(2811L)).thenReturn(Optional.of(lowerBalance));
        assertThatThrownBy(() -> service.disburse(id)).hasMessageContaining("available balance");
        verify(ledger, never()).save(any());
        assertThat(application.getStatus()).isEqualTo(CpfApplicationStatus.SANCTIONED);
    }

    @Test
    void recordedRecoveryCommencementUsesActualDisbursementAndRollsIntoNextYear() {
        application.setSanctionDate(LocalDate.of(2025, 4, 1));
        application.setDisbursedAt(Instant.parse("2026-12-20T12:00:00Z"));
        assertThat(in.gov.jci.hrms.dto.CpfApplicationResponse.from(application).recoveryCommencementPeriod())
                .isEqualTo(java.time.YearMonth.of(2027, 1));
        when(purpose.getType().isRefundable()).thenReturn(false);
        assertThat(in.gov.jci.hrms.dto.CpfApplicationResponse.from(application).recoveryCommencementPeriod()).isNull();
    }

    @Test
    void octoberBacklogSanctionPersistsNovemberStartThroughDisbursementIntoCpfLoanRecord() {
        when(loans.generateLoanApplicationNo()).thenReturn("CPFL/BACKLOG/1");
        when(loanRepository.saveAndFlush(any())).thenAnswer(call -> {
            CpfLoanApplication loan = call.getArgument(0); ReflectionTestUtils.setField(loan, "id", 1L); return loan;
        });
        var request = new CpfApplicationSanctionRequest(amount, 20, null, null, null, null, LocalDate.of(2026, 10, 15));
        var preview = service.previewSanction(id, request);
        assertThat(preview.recoveryCommencementPeriod()).isEqualTo(java.time.YearMonth.of(2026, 11));
        service.sanction(id, request);
        var captured = org.mockito.ArgumentCaptor.forClass(CpfApplicationLedgerAllocation.class);
        verify(allocations).save(captured.capture());
        when(allocations.findByApplication_Id(id)).thenReturn(captured.getAllValues());
        var response = service.disburse(id);
        var loan = org.mockito.ArgumentCaptor.forClass(CpfLoanApplication.class);
        verify(loanRepository).saveAndFlush(loan.capture());
        assertThat(application.getRecoveryStartDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(loan.getValue().getRecoveryStartDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(loan.getValue().auditSnapshot()).containsEntry("recoveryStartDate", LocalDate.of(2026, 11, 1));
        assertThat(response.recoveryCommencementPeriod()).isEqualTo(java.time.YearMonth.of(2026, 11));
        assertThat(loan.getValue().getRecoveredInstallments()).isZero();
        assertThat(loan.getValue().getOutstandingBalance()).isEqualByComparingTo(amount);
        verify(ledger).save(any()); // one withdrawal posting, no manufactured historical recoveries
    }
}
