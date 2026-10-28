package in.gov.jci.hrms.service;

import in.gov.jci.hrms.controller.TerminalSettlementController;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.TerminalLeaveBalanceChangedException;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** P4 Leave Account verification certificate, competent-verifier policy, stale-boundary protection, endpoint authorization annotations. */
@ExtendWith(MockitoExtension.class)
class TerminalLeaveVerificationServiceTest {
    @Mock TerminalLeaveVerificationCertificateRepository certificates; @Mock TerminalSettlementRepository settlements; @Mock LeaveTypeRepository leaveTypes;
    @Mock LeaveBalanceRepository balances; @Mock LeaveLedgerEntryRepository ledger; @Mock EmployeeRepository employees;
    @Mock LeaveFinancialEventRepository events; @Mock EmployeeServiceBookRepository serviceBook;

    TerminalLeaveVerificationService service; TerminalSettlement settlement; Employee subject, preparer, verifier; LeaveBalance elBalance;

    @BeforeEach void setUp() {
        service = new TerminalLeaveVerificationService(certificates, settlements, leaveTypes, balances, ledger, employees, events, serviceBook);
        Department d = new Department("D", "D");
        subject = emp("S", 1L, d, new Designation("Officer")); preparer = emp("P", 2L, d, new Designation("Officer")); verifier = emp("V", 3L, d, new Designation("Accounts Officer"));
        LeaveType el = new LeaveType("EL", "EL", new BigDecimal("30"), true, true); ReflectionTestUtils.setField(el, "id", 10L);
        LeaveType hpl = new LeaveType("HPL", "HPL", new BigDecimal("20"), false, true); ReflectionTestUtils.setField(hpl, "id", 11L);
        elBalance = new LeaveBalance(subject, el, 2027, new BigDecimal("100")); elBalance.setAuthorityState(LeaveAuthorityState.UNIFIED_ACTIVE);
        settlement = new TerminalSettlement(subject, null, SeparationType.SUPERANNUATION, LocalDate.of(2027, 6, 30), new BigDecimal("60000"), new BigDecimal("10"), new BigDecimal("6000"), 30, 0,
                new BigDecimal("100"), BigDecimal.ZERO, new BigDecimal("100"), BigDecimal.ZERO, new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"), BigDecimal.ZERO, false,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"));
        ReflectionTestUtils.setField(settlement, "id", 5L);
        settlement.recordPreparation(preparer, 42L, 0L, null);
        lenient().when(leaveTypes.findByCode("EL")).thenReturn(Optional.of(el)); lenient().when(leaveTypes.findByCode("HPL")).thenReturn(Optional.of(hpl));
        lenient().when(balances.findForUpdate(1L, 10L, 2027)).thenReturn(Optional.of(elBalance));
        lenient().when(balances.findForUpdate(1L, 11L, 2027)).thenReturn(Optional.empty());
        lenient().when(ledger.maxEntryId(any(), any())).thenReturn(42L);
        lenient().when(settlements.findForUpdate(5L)).thenReturn(Optional.of(settlement));
        lenient().when(employees.findById(3L)).thenReturn(Optional.of(verifier));
        lenient().when(certificates.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        lenient().when(certificates.findFirstBySettlementIdAndStatusInOrderByIdDesc(any(), any())).thenReturn(Optional.empty());
    }
    private Employee emp(String c, long id, Department d, Designation g) { Employee e = new Employee("E-" + c, c, c, c + "@x.in", LocalDate.of(2000, 1, 1), d, g); ReflectionTestUtils.setField(e, "id", id); return e; }

    @Test void certificateCapturesVerifierBoundaryBalancesAndDays_andMarksCompetenceRuleUnconfirmed() {
        TerminalLeaveVerificationCertificate c = service.verify(5L, 3L, "checked");
        assertThat(c.getVerifier()).isSameAs(verifier); assertThat(c.getVerifierDesignation()).isEqualTo("Accounts Officer");
        assertThat(c.getBoundaryLedgerEntryId()).isEqualTo(42L); assertThat(c.getVerifiedElDays()).isEqualByComparingTo("100"); assertThat(c.getVerifiedElBalance()).isEqualByComparingTo("100");
        assertThat(c.getCompetentVerifierRule()).isEqualTo("REQUIRES_BUSINESS_CONFIRMATION");   // no rank is hard-coded
        assertThat(c.getStatus()).isEqualTo(TerminalLeaveVerificationCertificate.Status.VERIFIED);
    }
    @Test void competentVerifierPolicyIsConfigurationDriven() {
        ReflectionTestUtils.setField(service, "competentDesignations", "Section Officer, Deputy Manager");
        assertThatThrownBy(() -> service.verify(5L, 3L, null)).hasMessageContaining("TERMINAL_LEAVE_VERIFIER_NOT_COMPETENT");
        ReflectionTestUtils.setField(service, "competentDesignations", "accounts officer");
        assertThat(service.verify(5L, 3L, null).getCompetentVerifierRule()).isEqualTo("CONFIGURED");
    }
    @Test void staleBoundaryAtVerification_isDetected_noCertificate() {
        when(ledger.maxEntryId(any(), any())).thenReturn(43L);      // a statutory posting after the candidate was frozen
        assertThatThrownBy(() -> service.verify(5L, 3L, null)).isInstanceOf(TerminalLeaveBalanceChangedException.class);
        verify(certificates, never()).saveAndFlush(any());
    }
    @Test void projectionVersionChangeAlsoCountsAsStale() {
        ReflectionTestUtils.setField(elBalance, "projectionVersion", 1L);   // e.g. a reservation: no ledger row, but the projection moved
        assertThatThrownBy(() -> service.verify(5L, 3L, null)).isInstanceOf(TerminalLeaveBalanceChangedException.class);
    }
    @Test void approvalRequiresLiveCertificate_andStaleOneIsRevokedNotReused() {
        assertThatThrownBy(() -> service.requireValidVerification(settlement)).hasMessageContaining("TERMINAL_LEAVE_VERIFICATION_REQUIRED");
        TerminalLeaveVerificationCertificate c = service.verify(5L, 3L, null);
        when(certificates.findFirstBySettlementIdAndStatusInOrderByIdDesc(any(), any())).thenReturn(Optional.of(c));
        assertThat(service.requireValidVerification(settlement)).isSameAs(c);
        when(ledger.maxEntryId(any(), any())).thenReturn(50L);
        assertThatThrownBy(() -> service.requireValidVerification(settlement)).isInstanceOf(TerminalLeaveBalanceChangedException.class);
        assertThat(c.getStatus()).isEqualTo(TerminalLeaveVerificationCertificate.Status.REVOKED);
    }
    @Test void verifierMustDifferFromSubjectAndPreparer() {
        assertThatThrownBy(() -> service.verify(5L, 1L, null)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        assertThatThrownBy(() -> service.verify(5L, 2L, null)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
    }

    // ---- authorization annotations: financial actions are DB-permission gated, verification is HR, SYSTEM_ADMIN is named nowhere ----
    // disburse/reverse are retired from this controller (Payments & Remittance Workspace, V272-V275) -
    // disbursement now happens per-beneficiary through RemittancePostingService, and there is no
    // Remittance equivalent for reverse (a deliberate, flagged scope decision, not an oversight).
    @Test void terminalEndpointsAreGatedAndNeverImplyAuthorityForSystemAdmin() {
        for (Method m : TerminalSettlementController.class.getDeclaredMethods()) {
            PreAuthorize p = m.getAnnotation(PreAuthorize.class);
            if (p == null) continue;
            assertThat(p.value()).as(m.getName()).doesNotContain("SYSTEM_ADMIN").doesNotContain("SUPER_ADMIN");
            if (m.getName().equals("approve")) assertThat(p.value()).contains("DISBURSEMENT_AUTHORIZE");
            if (m.getName().equals("verifyLeaveAccount")) assertThat(p.value()).isEqualTo("hasRole('HR_ADMIN')");
        }
        assertThat(TerminalSettlementController.class.getDeclaredMethods()).extracting(Method::getName)
                .contains("verifyLeaveAccount")
                .doesNotContain("disburse", "reverse");
    }
}
