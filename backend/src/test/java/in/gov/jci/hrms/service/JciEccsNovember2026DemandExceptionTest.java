package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class JciEccsNovember2026DemandExceptionTest {
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final JciEccsNovember2026DemandException rule = new JciEccsNovember2026DemandException(jdbc);

    @Test void scopeIsOnlyNovember2026() {
        assertThat(rule.applies(2026, 11)).isTrue();
        assertThat(rule.applies(2026, 10)).isFalse();
        assertThat(rule.applies(2026, 12)).isFalse();
        assertThat(rule.applies(2025, 11)).isFalse();
        assertThatThrownBy(() -> rule.lock(2026, 10)).hasMessageContaining("only to November 2026");
        verifyNoInteractions(jdbc);
    }
    @Test void permitsUnusedExceptionBeforeBatchCreation() {
        rule.lock(2026, 11);
        rule.validateUnusedAndUnrun();
        verify(jdbc).queryForList(contains("FOR UPDATE"));
    }
    @Test void consumedExceptionCannotBeUsedAgainEvenAfterWithdrawal() {
        when(jdbc.queryForObject(contains("jcieccs_lifecycle_event"), eq(Boolean.class), eq(JciEccsNovember2026DemandException.REFERENCE))).thenReturn(true);
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already been used");
        verify(jdbc, never()).queryForList(anyString());
    }
    @Test void permitsUntouchedDraftBatch() {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("id", 7L, "status", "DRAFT")));
        rule.validateUnusedAndUnrun();
        verify(jdbc).queryForObject(contains("payroll_batch_calculation_attempts"), eq(Boolean.class), eq(7L));
    }
    @Test void blocksAlreadyCalculatedPayroll() {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("id", 7L, "status", "CALCULATED")));
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already progressed");
    }
    @Test void blocksCalculationClaimEvenWhileBatchRemainsDraft() {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(Map.of("id", 7L, "status", "DRAFT")));
        when(jdbc.queryForObject(contains("payroll_batch_calculation_attempts"), eq(Boolean.class), eq(7L))).thenReturn(true);
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already been initiated");
    }

    private Map<String,Object> historical() {
        return new java.util.HashMap<>(Map.of("id",2402L,"batch_no","HIST-2026-11","historical_import_id",4L,
                "run_version",1,"status","CALCULATED","payment_status","PENDING"));
    }
    @Test void permitsExactVerifiedHistoricalImportWithoutChangingPayroll() {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(historical()));
        rule.validateUnusedAndUnrun();
        verify(jdbc, never()).update(anyString());
        verify(jdbc).queryForObject(contains("payroll_batch_calculation_attempts"),eq(Boolean.class),eq(2402L));
    }
    @Test void rejectsAnotherHistoricalImportOrBatch() {
        var batch=historical(); batch.put("historical_import_id",5L);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(batch));
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already progressed");
        batch.put("historical_import_id",4L); batch.put("id",2403L);
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already progressed");
    }
    @Test void rejectsHistoricalPayrollAfterApprovalOrPayment() {
        var batch=historical(); batch.put("hr_finalized_at",java.time.Instant.now());
        when(jdbc.queryForList(anyString())).thenReturn(List.of(batch));
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already progressed");
        batch.remove("hr_finalized_at");batch.put("payment_status","PAID");
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already progressed");
    }
    @Test void rejectsHistoricalImportAfterRecalculationStarted() {
        when(jdbc.queryForList(anyString())).thenReturn(List.of(historical()));
        when(jdbc.queryForObject(contains("payroll_batch_calculation_attempts"),eq(Boolean.class),eq(2402L))).thenReturn(true);
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("already been initiated");
    }
    @Test void rejectsLegacyCollectionSnapshotEvenWithoutMonthBasedDemand() {
        when(jdbc.queryForObject(contains("JOIN hrms_payroll_cycle"),eq(Boolean.class))).thenReturn(true);
        assertThatThrownBy(rule::validateUnusedAndUnrun).hasMessageContaining("snapshot already exists");
    }
}
