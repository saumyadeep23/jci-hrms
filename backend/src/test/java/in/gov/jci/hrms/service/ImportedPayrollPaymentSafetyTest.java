package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.security.ScopedAccess;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.*;

class ImportedPayrollPaymentSafetyTest {
    @SuppressWarnings("unchecked")
    private static <T> T repo(Class<T> type, Function<String, Object> answer) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> answer.apply(method.getName()));
    }
    private PayrollBatch batch() {
        PayrollBatch batch = new PayrollBatch("HIST-2026-11", 11, 2026, "2026-2027");
        ReflectionTestUtils.setField(batch, "id", 2402L); ReflectionTestUtils.setField(batch, "historicalImportId", 4L);
        batch.setStatus(PayrollBatchStatus.HR_FINALIZED); return batch;
    }
    private CpfLedgerSyncService finance(PayrollBatch batch) {
        return new CpfLedgerSyncService(repo(PayrollBatchRepository.class, name -> Optional.of(batch)), null, null, null, null, null, null, null, null);
    }

    @Test void importedUnpaidPayrollRequiresHrFinalisationBeforeFinanceApproval() {
        PayrollBatch batch = batch(); batch.setStatus(PayrollBatchStatus.CALCULATED);
        assertThatThrownBy(() -> finance(batch).financeApprove(2402L, null, "Review")).hasMessageContaining("HR_FINALIZED");
        batch.setStatus(PayrollBatchStatus.HR_FINALIZED);
        finance(batch).financeApprove(2402L, null, "Imported salary approved");
        assertThat(batch.getStatus()).isEqualTo(PayrollBatchStatus.FINANCE_APPROVED);
        assertThat(batch.getFinanceApprovedAt()).isNotNull();
        assertThat(batch.getPaymentStatus()).isEqualTo(PayrollBatchPaymentStatus.PENDING);
        assertThat(batch.getDisbursedAt()).isNull();
        assertThat(batch.isHistoricalImport()).isTrue();
    }

    @Test void paymentAlreadyRecordedBlocksFinanceApprovalEvenWithAnInconsistentLifecycleStatus() {
        PayrollBatch batch = batch(); batch.setPaymentStatus(PayrollBatchPaymentStatus.PAID);
        assertThatThrownBy(() -> finance(batch).financeApprove(2402L, null, null)).hasMessageContaining("already recorded");
        assertThat(batch.getStatus()).isEqualTo(PayrollBatchStatus.HR_FINALIZED);
    }

    @Test void onlyFinanceApprovedUnpaidImportedNetPayAppearsInThePaymentInbox() {
        PayrollBatch batch = batch(); batch.setStatus(PayrollBatchStatus.FINANCE_APPROVED);
        Employee employee = new Employee("2820", "Test", "Employee", "test@example.invalid", LocalDate.of(2020, 1, 1), null, null);
        ReflectionTestUtils.setField(employee, "id", 10L);
        PayrollMonthlyRecord record = new PayrollMonthlyRecord(batch, employee, "2820", 11, 2026, "HO", "M", "X", "IDA", 30);
        ReflectionTestUtils.setField(record, "tranId", 100L); record.setNetAmount(new BigDecimal("8000"));
        RemittanceEligibilityService inbox = new RemittanceEligibilityService(
                repo(PayrollBatchRepository.class, name -> batch.getStatus() == PayrollBatchStatus.FINANCE_APPROVED ? List.of(batch) : List.of()),
                repo(PayrollMonthlyRecordRepository.class, name -> List.of(record)),
                repo(ClaimSupplementaryBillRepository.class, name -> List.of()),
                repo(SupplementaryDisbursementRepository.class, name -> List.of()),
                repo(TerminalSettlementBeneficiaryRepository.class, name -> List.of()),
                repo(RemittanceAllocationRepository.class, name -> List.of()));
        assertThat(inbox.listReadyForPayment(ScopedAccess.allJci())).hasSize(1);
        batch.setPaymentStatus(PayrollBatchPaymentStatus.PAID);
        assertThat(inbox.listReadyForPayment(ScopedAccess.allJci())).isEmpty();
        batch.setPaymentStatus(PayrollBatchPaymentStatus.PENDING); batch.setStatus(PayrollBatchStatus.HR_FINALIZED);
        assertThat(inbox.listReadyForPayment(ScopedAccess.allJci())).isEmpty();
    }
}
