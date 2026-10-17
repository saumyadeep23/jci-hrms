package in.gov.jci.hrms.service;

import in.gov.jci.hrms.controller.SupplementaryDisbursementController;
import in.gov.jci.hrms.entity.*;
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
import static org.mockito.Mockito.*;

/** Supplementary disbursement: creation idempotency, payee verification, maker != authorizer, paid idempotency, retry/failure, reversal, routing predicate, authorization. */
@ExtendWith(MockitoExtension.class)
class SupplementaryDisbursementServiceTest {
    @Mock SupplementaryDisbursementRepository repository; @Mock EmployeeRepository employees; @Mock LeaveFinancialRevisionService revisionService;
    SupplementaryDisbursementService service; Employee payee, maker, authorizer; LeaveFinancialEvent event; final Map<String, SupplementaryDisbursement> store = new HashMap<>();

    @BeforeEach void setUp() {
        service = new SupplementaryDisbursementService(repository, employees); service.setRevisionService(revisionService);
        Department d = new Department("D", "D"); Designation g = new Designation("G");
        payee = emp("P", 1L, d, g); maker = emp("M", 2L, d, g); authorizer = emp("A", 3L, d, g); payee.setStatus(EmployeeStatus.RETIRED);
        event = new LeaveFinancialEvent(payee, "TERMINAL_LEAVE_ARREAR", 9L, "TERMINAL_SETTLEMENT_ARREAR_PAYABLE", new BigDecimal("600.00"), LocalDate.of(2026, 9, 1), 2026, 9, "r", maker);
        ReflectionTestUtils.setField(event, "id", 50L);
        for (Employee e : List.of(payee, maker, authorizer)) lenient().when(employees.findById(e.getId())).thenReturn(Optional.of(e));
        lenient().when(repository.findByIdempotencyKey(any())).thenAnswer(i -> Optional.ofNullable(store.get(i.<String>getArgument(0))));
        lenient().when(repository.saveAndFlush(any())).thenAnswer(i -> { SupplementaryDisbursement s = i.getArgument(0); ReflectionTestUtils.setField(s, "id", 70L); store.put(s.getIdempotencyKey(), s); return s; });
        lenient().when(repository.findForUpdate(70L)).thenAnswer(i -> store.values().stream().findFirst());
    }
    private Employee emp(String c, long id, Department d, Designation g) { Employee e = new Employee("E-" + c, c, c, c + "@x.in", LocalDate.of(2000, 1, 1), d, g); ReflectionTestUtils.setField(e, "id", id); return e; }
    private SupplementaryDisbursement create(boolean payeeVerified) {
        return service.createFor(SupplementaryDisbursement.TERMINAL_ARREAR, 9L, "TSE-4/DA-1", event, payee, new BigDecimal("600.00"), maker, payeeVerified);
    }

    @Test void creationIsIdempotent_snapshotsStatus_andTakesTheEventOutOfPayroll() {
        SupplementaryDisbursement a = create(false), b = create(false);
        assertThat(b).isSameAs(a); verify(repository, times(1)).saveAndFlush(any());
        assertThat(a.getEmploymentStatusSnapshot()).isEqualTo("RETIRED"); assertThat(a.getStatus()).isEqualTo(SupplementaryDisbursement.Status.PENDING_AUTHORIZATION);
        assertThat(event.getStatus()).isEqualTo(LeaveFinancialEventStatus.INGESTED); assertThat(event.getPayrollRun()).isNull();   // owned by the supplementary route, not salary payroll
        assertThat(payee.getStatus()).isEqualTo(EmployeeStatus.RETIRED);                                                             // never reactivated
    }
    @Test void authorizationNeedsVerifiedPayee_andADifferentAuthorizer() {
        SupplementaryDisbursement d = create(false);
        assertThatThrownBy(() -> service.authorize(70L, 3L)).hasMessageContaining("PAYEE_PAYMENT_DETAILS_REQUIRE_VERIFICATION");
        service.verifyPayee(70L, 2L);
        assertThatThrownBy(() -> service.authorize(70L, 2L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        service.authorize(70L, 3L); service.authorize(70L, 3L);                                        // retry by the same authorizer is a no-op
        assertThat(d.getStatus()).isEqualTo(SupplementaryDisbursement.Status.AUTHORIZED); assertThat(d.getAuthorizer()).isSameAs(authorizer);
        assertThatThrownBy(() -> service.authorize(70L, 2L)).hasMessageContaining("SUPPLEMENTARY_ALREADY_PROCESSED");
    }
    @Test void paymentIsIdempotent_completesPayable_serviceBookLinked_makerCannotPay() {
        SupplementaryDisbursement d = create(true);
        assertThatThrownBy(() -> service.markPaid(70L, "UTR-1", LocalDate.of(2026, 9, 30), 3L)).hasMessageContaining("SUPPLEMENTARY_NOT_AUTHORIZED");
        service.authorize(70L, 3L);
        assertThatThrownBy(() -> service.markPaid(70L, "UTR-1", LocalDate.of(2026, 9, 30), 2L)).hasMessageContaining("FINANCIAL_APPROVAL_CONFLICT");
        when(revisionService.onEventDisbursed(any(), any())).thenReturn(900L);
        service.markPaid(70L, "UTR-1", LocalDate.of(2026, 9, 30), 3L); service.markPaid(70L, "UTR-1", LocalDate.of(2026, 9, 30), 3L);
        verify(revisionService, times(1)).onEventDisbursed(any(), any());
        assertThat(d.getStatus()).isEqualTo(SupplementaryDisbursement.Status.PAID); assertThat(event.getStatus()).isEqualTo(LeaveFinancialEventStatus.DISBURSED);
        assertThatThrownBy(() -> service.markPaid(70L, "UTR-2", LocalDate.of(2026, 9, 30), 3L)).hasMessageContaining("SUPPLEMENTARY_ALREADY_PAID");
        assertThatThrownBy(() -> service.reverse(70L, "x", 3L)).hasMessageContaining("REQUIRES_FINANCIAL_RECOVERY");
    }
    @Test void failureThenRetry_countsAttempts_andReversalKeepsTheRowWithACorrectionReference() {
        SupplementaryDisbursement d = create(true); service.authorize(70L, 3L);
        service.markFailed(70L, "bank rejected", 3L); service.markFailed(70L, "again", 3L);
        assertThat(d.getStatus()).isEqualTo(SupplementaryDisbursement.Status.FAILED); assertThat(d.getAttemptCount()).isEqualTo(1);
        service.authorize(70L, 3L);                                                                     // retry: FAILED -> AUTHORIZED
        assertThat(d.getStatus()).isEqualTo(SupplementaryDisbursement.Status.AUTHORIZED);
        assertThatThrownBy(() -> service.reverse(70L, " ", 3L)).hasMessageContaining("CORRECTION_REFERENCE_REQUIRED");
        service.reverse(70L, "wrong payee account", 3L); service.reverse(70L, "retry", 3L);
        assertThat(d.getStatus()).isEqualTo(SupplementaryDisbursement.Status.REVERSED);
    }
    @Test void payrollActivePredicate_separatesSalaryPayrollFromSupplementary() {
        for (EmployeeStatus s : EmployeeStatus.values()) {
            payee.setStatus(s);
            boolean active = s == EmployeeStatus.ACTIVE || s == EmployeeStatus.ON_PROBATION || s == EmployeeStatus.ON_LEAVE || s == EmployeeStatus.SUSPENDED;
            assertThat(SupplementaryDisbursementService.isPayrollActive(payee)).as(s.name()).isEqualTo(active);
        }
    }
    @Test void serviceHasNoLeaveLedgerOrBalanceDependency_andEndpointsUseTheDisbursementPermissions() {
        for (var f : SupplementaryDisbursementService.class.getDeclaredFields())
            assertThat(f.getType()).isNotIn(StatutoryLeaveLedgerService.class, LeaveBalanceRepository.class, LeaveLedgerEntryRepository.class);
        Map<String, String> expected = Map.of("list", "DISBURSEMENT_PREPARE", "verifyPayee", "DISBURSEMENT_PREPARE", "authorize", "DISBURSEMENT_AUTHORIZE", "pay", "DISBURSEMENT_AUTHORIZE", "fail", "DISBURSEMENT_AUTHORIZE", "reverse", "DISBURSEMENT_REVERSE");
        for (Method m : SupplementaryDisbursementController.class.getDeclaredMethods()) {
            PreAuthorize p = m.getAnnotation(PreAuthorize.class);
            if (p == null) continue;
            assertThat(p.value()).contains(expected.get(m.getName())).doesNotContain("SYSTEM_ADMIN").doesNotContain("SUPER_ADMIN");
        }
    }
}
