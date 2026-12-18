package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.*;

class ImportedPayrollFinalisationServiceTest {
    @SuppressWarnings("unchecked")
    private static <T> T repository(Class<T> type, Function<String, Object> response) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> response.apply(method.getName()));
    }
    private static final class Fixture {
        final PayrollBatch batch = new PayrollBatch("HIST-2026-11", 11, 2026, "2026-2027");
        final Employee employee = new Employee("2820", "Test", "Employee", "test@example.invalid", LocalDate.of(2020, 1, 1), null, null);
        final Employee actor = new Employee("2827", "HR", "Official", "hr@example.invalid", LocalDate.of(2020, 1, 1), null, null);
        final PayrollMonthlyRecord record = new PayrollMonthlyRecord(batch, employee, "2820", 11, 2026, "HO", "M", "X", "IDA", 30);
        List<PayrollMonthlyRecord> rows;
        final ImportedPayrollFinalisationService service;
        Fixture() {
            ReflectionTestUtils.setField(batch, "id", 2402L); ReflectionTestUtils.setField(batch, "historicalImportId", 4L);
            ReflectionTestUtils.setField(employee, "id", 1L); ReflectionTestUtils.setField(actor, "id", 100L);
            batch.setStatus(PayrollBatchStatus.CALCULATED); batch.setTotalEmployees(1);
            batch.setTotalGross(new BigDecimal("10000")); batch.setTotalDeductions(new BigDecimal("2000")); batch.setTotalNet(new BigDecimal("8000"));
            record.setGrossAmount(batch.getTotalGross()); record.setTotalDeductions(batch.getTotalDeductions()); record.setNetAmount(batch.getTotalNet());
            rows = List.of(record);
            service = new ImportedPayrollFinalisationService(
                    repository(PayrollBatchRepository.class, method -> Optional.of(batch)),
                    repository(PayrollMonthlyRecordRepository.class, method -> rows),
                    repository(PayrollBatchCalculationAttemptRepository.class, method -> false),
                    repository(EmployeeRepository.class, method -> Optional.of(actor)));
        }
    }

    @Test void certifiesImportedUnpaidFiguresWithoutChangingSalaryOrOrigin() {
        Fixture f = new Fixture();
        f.service.finalise(2402L, 100L, true, "Verified against legacy register");
        assertThat(f.batch.getStatus()).isEqualTo(PayrollBatchStatus.HR_FINALIZED);
        assertThat(f.batch.getHrFinalizedBy()).isSameAs(f.actor);
        assertThat(f.batch.getHrFinalizedAt()).isNotNull();
        assertThat(f.batch.getHrRemarks()).contains("payment remains outstanding", "Verified against legacy register");
        assertThat(f.batch.isHistoricalImport()).isTrue();
        assertThat(f.batch.getTotalNet()).isEqualByComparingTo("8000");
        assertThat(f.record.getNetAmount()).isEqualByComparingTo("8000");
        assertThat(f.batch.getPaymentStatus()).isEqualTo(PayrollBatchPaymentStatus.PENDING);
        assertThat(f.batch.getFinanceApprovedAt()).isNull();
    }

    @Test void rejectsMissingCertificationOrIdentity() {
        Fixture f = new Fixture();
        assertThatThrownBy(() -> f.service.finalise(2402L, 100L, false, null)).isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> f.service.finalise(2402L, null, true, null)).isInstanceOf(BusinessRuleViolationException.class);
        assertThat(f.batch.getStatus()).isEqualTo(PayrollBatchStatus.CALCULATED);
    }

    @Test void refusesAllNonPendingPaymentStatesEvenIfLifecycleStatusStillSaysCalculated() {
        for (PayrollBatchPaymentStatus payment : List.of(PayrollBatchPaymentStatus.PAID, PayrollBatchPaymentStatus.PROCESSING, PayrollBatchPaymentStatus.FAILED)) {
            Fixture f = new Fixture(); f.batch.setPaymentStatus(payment);
            assertThatThrownBy(() -> f.service.finalise(2402L, 100L, true, null)).isInstanceOf(BusinessRuleViolationException.class);
            assertThat(f.batch.getHrFinalizedAt()).isNull();
        }
    }

    @Test void refusesPriorDisbursementOrApprovalAndCannotFinaliseTwice() {
        Fixture paid = new Fixture(); paid.batch.setDisbursedAt(Instant.now());
        assertThatThrownBy(() -> paid.service.finalise(2402L, 100L, true, null)).isInstanceOf(BusinessRuleViolationException.class);
        Fixture approved = new Fixture(); approved.batch.setFinanceApprovedAt(Instant.now());
        assertThatThrownBy(() -> approved.service.finalise(2402L, 100L, true, null)).isInstanceOf(BusinessRuleViolationException.class);
        Fixture f = new Fixture(); f.service.finalise(2402L, 100L, true, null);
        assertThatThrownBy(() -> f.service.finalise(2402L, 100L, true, null)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test void refusesRegularPayrollAndMissingImportedRecords() {
        Fixture normal = new Fixture(); ReflectionTestUtils.setField(normal.batch, "historicalImportId", null);
        assertThatThrownBy(() -> normal.service.finalise(2402L, 100L, true, null)).isInstanceOf(BusinessRuleViolationException.class);
        Fixture empty = new Fixture(); empty.rows = List.of();
        assertThatThrownBy(() -> empty.service.finalise(2402L, 100L, true, null)).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test void requiresBothEmployeeArithmeticAndBatchTotalsToReconcile() {
        Fixture employee = new Fixture(); employee.record.setNetAmount(new BigDecimal("7999"));
        assertThatThrownBy(() -> employee.service.finalise(2402L, 100L, true, null)).hasMessageContaining("do not reconcile");
        Fixture header = new Fixture(); header.batch.setTotalNet(new BigDecimal("7999"));
        assertThatThrownBy(() -> header.service.finalise(2402L, 100L, true, null)).hasMessageContaining("do not match");
        assertThat(employee.batch.getHrFinalizedAt()).isNull(); assertThat(header.batch.getHrFinalizedAt()).isNull();
    }

    @Test void rejectsDuplicateEmployees() {
        Fixture f = new Fixture(); f.rows = List.of(f.record, f.record);
        assertThatThrownBy(() -> f.service.finalise(2402L, 100L, true, null)).hasMessageContaining("duplicate employee");
    }
}
